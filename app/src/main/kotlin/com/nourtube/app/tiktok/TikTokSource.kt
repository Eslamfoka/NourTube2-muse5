package com.nourtube.app.tiktok

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A list fetch outcome that keeps the failure reason instead of collapsing everything into an
 * empty list (Round 14). [failure] is null on success — so an empty [videos] with a null
 * [failure] is a genuine "no results", while a non-null [failure] tells the UI (and the user)
 * exactly what went wrong (rate limit, network block, resolver error).
 */
data class TikTokListResult(
    val videos: List<TikTokVideo>,
    val failure: String? = null,
)

/**
 * Fetches TikTok videos by scraping the embedded JSON from TikTok's public web pages (Round 10).
 *
 * HONEST CAVEATS (documented, not hidden): TikTok has no public API and actively fights scrapers
 * with signed requests + frequent HTML/JSON changes. This uses a desktop User-Agent to get the
 * server-rendered page that still embeds video data. It works for a specific USER (@handle),
 * HASHTAG, SEARCH, and a single video URL. A true personalized "For You" feed is impossible without
 * a logged-in account, so [trending] falls back to the Explore page and may be empty/limited. When
 * TikTok changes its markup this WILL break and need a parser update — unlike the stable
 * NewPipe/YouTube path.
 *
 * Round 14: tikwm's free tier allows ONE request per second per IP and answers faster calls with
 * `{"code":-1,"msg":"Free Api Limit..."}` — which previous rounds silently rendered as an empty
 * feed (the on-device "search not working"). All tikwm calls now go through [pacedGet]: a mutex
 * serializes them ≥[TIKWM_MIN_INTERVAL_MS] apart, rate-limit answers are retried after a pause,
 * and failures carry their reason up to the UI instead of dissolving into emptiness.
 */
@Singleton
class TikTokSource @Inject constructor() {

    /**
     * A specific creator's recent videos. Round 13: served by the tikwm resolver's list API (the
     * only thing that actually worked on-device — TikTok's own pages are WAF-walled), with the old
     * page scrape kept as a last-ditch fallback.
     */
    suspend fun userVideos(handle: String): TikTokListResult =
        runLookup(TikTokLookup.USER, handle)

    /** Videos under a hashtag. */
    suspend fun hashtagVideos(tag: String): TikTokListResult =
        runLookup(TikTokLookup.HASHTAG, tag)

    /**
     * Keyword search. Round 23: tikwm's `/api/feed/search` is Cloudflare-walled (HTTP 403), so this
     * now leads with the hashtag feed and keeps the search endpoint as a last resort — see
     * [tikwmLookupPaths] for the measurements and why the dead endpoint is kept rather than deleted.
     */
    suspend fun search(query: String): TikTokListResult =
        runLookup(TikTokLookup.KEYWORD, query)

    /**
     * Trending. Not a personalized For-You feed — that needs a logged-in account.
     */
    suspend fun trending(): TikTokListResult =
        runLookup(TikTokLookup.TRENDING, "")

    /**
     * Walks the lookup's endpoints in order, returning the first that yields videos. Round 23: the
     * ordering itself lives in the pure [tikwmLookupPaths] so it can be tested without a network.
     *
     * A failure reason from an earlier endpoint is carried forward, so when everything fails the UI
     * still shows why rather than an empty wall — but a later endpoint succeeding wins outright.
     */
    private suspend fun runLookup(lookup: TikTokLookup, term: String): TikTokListResult {
        var lastFailure: String? = null

        // The hashtag feed goes FIRST for keyword and hashtag lookups, because it is the only one of
        // the two that is not Cloudflare-walled. It takes two calls (name -> id -> posts), which is
        // why it can't live in the flat path plan. v1.11.6 tried to express it as one call with a
        // `challenge_name` parameter that does not exist, so it always failed and always fell
        // through to the walled endpoint — the "TikTok keyword search is blocked" the owner saw.
        val hashtagTerm = tikwmHashtagTerm(lookup, term)
        // For keyword and hashtag the tag feed goes FIRST — it is the only non-walled route. For
        // @user and trending the dedicated endpoint is the better answer, so the tag feed is the
        // backstop and is tried after the plan below.
        val hashtagFirst = lookup == TikTokLookup.KEYWORD || lookup == TikTokLookup.HASHTAG

        if (hashtagFirst && hashtagTerm != null) {
            val result = challengePosts(hashtagTerm)
            if (result.videos.isNotEmpty()) return result
            lastFailure = result.failure ?: lastFailure
        }

        for (path in tikwmLookupPaths(lookup, term)) {
            val result = tikwmList(path)
            if (result.videos.isNotEmpty()) return result
            lastFailure = result.failure ?: lastFailure
        }

        if (!hashtagFirst && hashtagTerm != null) {
            val result = challengePosts(hashtagTerm)
            if (result.videos.isNotEmpty()) return result
            lastFailure = result.failure ?: lastFailure
        }

        return TikTokListResult(emptyList(), lastFailure)
    }

    /**
     * The two-call hashtag feed: resolve the tag name to its numeric id, then fetch that id's posts.
     *
     * Both calls go through the same paced/mirrored transport as everything else, so the pair still
     * respects tikwm's ~1 request/second free tier.
     */
    private suspend fun challengePosts(term: String): TikTokListResult {
        val clean = tikwmCleanTerm(term)
        if (clean.isBlank()) return TikTokListResult(emptyList())
        val info = tikwmRaw(tikwmChallengeInfoPath(clean))
        val challengeId = info.body?.let { parseChallengeId(it) }
            ?: return TikTokListResult(
                emptyList(),
                info.body?.let { parseResolverFailureMessage(it) } ?: info.error ?: "no such hashtag",
            )
        return tikwmList(tikwmChallengePostsPath(challengeId))
    }

    /** A paced GET against each mirror in turn, returning the first body that arrives. */
    private suspend fun tikwmRaw(path: String): HttpResult = withContext(Dispatchers.IO) {
        var last = HttpResult(null, "network error")
        for (host in TIKWM_HOSTS) {
            val response = pacedGet(host + path)
            if (response.body != null) return@withContext response
            last = response
        }
        last
    }

    /**
     * Runs a tikwm list [path] (e.g. "/api/feed/search?...") against each mirror host in turn
     * (Round 20): if the primary host is blocked/down on the user's network, the mirror may still
     * answer. Returns as soon as a host yields videos; a genuine empty (code:0) short-circuits;
     * otherwise keeps the most useful failure reason for the UI.
     */
    private suspend fun tikwmList(path: String): TikTokListResult = withContext(Dispatchers.IO) {
        var lastFailure: String? = null
        for (host in TIKWM_HOSTS) {
            var attempt = 0
            while (attempt < TIKWM_ATTEMPTS) {
                attempt++
                val response = pacedGet(host + path)
                val body = response.body
                if (body == null) {
                    lastFailure = response.error ?: "network error"
                    break // this host is unreachable — fail over to the next mirror
                }
                val videos = parseResolverSearchResponse(body)
                if (videos.isNotEmpty()) return@withContext TikTokListResult(videos)
                val failure = parseResolverFailureMessage(body)
                    ?: return@withContext TikTokListResult(emptyList()) // code:0 = genuinely no results
                lastFailure = failure
                if (isResolverRateLimit(failure) && attempt < TIKWM_ATTEMPTS) {
                    delay(TIKWM_RATE_LIMIT_BACKOFF_MS) // wait out the 1 req/s window, retry same host
                } else {
                    break // not a rate limit (e.g. region-empty) — fail over to the next mirror
                }
            }
        }
        TikTokListResult(emptyList(), lastFailure)
    }

    /**
     * Round 13/20 UNIVERSAL resolver: any non-TikTok video page via its embedded media. Facebook
     * (Round 20) is handled specially — it embeds the mp4 in its page JSON (browser_native_*_url),
     * so we fetch the MOBILE host with a mobile UA (serves more to logged-out visitors) and pull
     * that out, then fall back to Open Graph tags. Login-walled pages (private videos, most
     * `/share/v/` links, Instagram) expose nothing anonymously — those degrade to null and the UI
     * says so honestly.
     */
    suspend fun resolveGenericUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        val clean = Regex("""https?://\S+""").find(url)?.value ?: return@withContext null
        if (clean.contains("facebook.com") || clean.contains("fb.watch")) {
            val mobileUrl = clean
                .replace("://www.facebook.com", "://m.facebook.com")
                .replace("://facebook.com", "://m.facebook.com")
            // Measured 2026-09-27 on the owner's own public reel: Facebook now answers HTTP 400 to
            // any page request without `Sec-Fetch-Mode: navigate`, and even with it only ~35-40% of
            // the 200s carry the video (the rest are a stripped variant with no MP4 anywhere in
            // the HTML). So send the navigation headers and try a few times, alternating hosts.
            // Through OkHttp, not [get]: the JDK's HttpURLConnection silently drops `Sec-Fetch-*`
            // (verified against httpbin), so the request left without the one header that matters.
            repeat(FACEBOOK_SCRAPE_ATTEMPTS) { attempt ->
                val target = if (attempt % 2 == 0) mobileUrl else clean
                val html = facebookPage(target) ?: return@repeat
                parseFacebookVideoUrl(html)?.let { fb ->
                    return@withContext TikTokVideo(
                        id = "fb-" + clean.hashCode().toUInt().toString(16),
                        description = "Facebook video",
                        author = "Facebook",
                        playUrl = fb,
                        coverUrl = null,
                        sourceUrl = clean,
                    )
                }
                parseOgVideo(html, clean)?.let { return@withContext it }
            }
            return@withContext null
        }
        val html = get(clean).body ?: return@withContext null
        parseOgVideo(html, clean)
    }

    /**
     * Resolves a single pasted/shared TikTok video URL to its no-watermark playable video (Round
     * 11). This is the RELIABLE path — TikTok's own site blocks anonymous scraping (WAF), but a
     * public resolver takes a video link and returns the clean mp4. Round 20: tries each mirror
     * host. Best-effort — degrades to null if every resolver is down/rate-limited.
     */
    suspend fun resolveUrl(url: String): TikTokVideo? = withContext(Dispatchers.IO) {
        // Share sheets paste text AROUND the link ("Check this! https://vt.tiktok.com/xyz/ #fun") —
        // extract the URL itself rather than sending the whole blob to the resolver.
        val clean = Regex("""https?://\S*tiktok\.com\S*""").find(url)?.value ?: return@withContext null
        val encoded = URLEncoder.encode(clean, "UTF-8")
        for (host in TIKWM_HOSTS) {
            // hd=1 asks for the no-watermark HD rendition; the plain retry covers videos where the
            // HD variant is missing or the param is rejected.
            val resolved = listOf("$host/api/?url=$encoded&hd=1", "$host/api/?url=$encoded")
                .firstNotNullOfOrNull { api -> pacedGet(api).body?.let { parseResolverResponse(it) } }
            if (resolved != null) return@withContext resolved
        }
        null
    }

    // ---- transport -----------------------------------------------------------------------------

    /** An HTTP response body, or the human-readable reason there isn't one. */
    private data class HttpResult(val body: String?, val error: String? = null)

    private val tikwmMutex = Mutex()
    private var lastTikwmRequestAt = 0L

    /**
     * Serializes tikwm calls and keeps them ≥[TIKWM_MIN_INTERVAL_MS] apart — the free tier allows
     * 1 request/second, and back-to-back calls (trending + search, hd + plain retry) were getting
     * rate-limited into silent emptiness.
     */
    private suspend fun pacedGet(url: String): HttpResult = tikwmMutex.withLock {
        val sinceLast = System.currentTimeMillis() - lastTikwmRequestAt
        if (sinceLast in 0 until TIKWM_MIN_INTERVAL_MS) delay(TIKWM_MIN_INTERVAL_MS - sinceLast)
        val result = get(url)
        lastTikwmRequestAt = System.currentTimeMillis()
        result
    }

    private fun get(url: String, userAgent: String = DESKTOP_UA): HttpResult {
        val connection = runCatching { java.net.URL(url).openConnection() as HttpURLConnection }
            .getOrElse { return HttpResult(null, it.simpleReason()) }
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        }
        return try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) return HttpResult(null, "HTTP $code")
            HttpResult(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            HttpResult(null, e.simpleReason())
        } finally {
            connection.disconnect()
        }
    }

    private val facebookClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /** A Facebook page's HTML as a browser navigation would get it, or null on any failure. */
    private fun facebookPage(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MOBILE_UA)
            .header("Accept-Language", "en-US,en;q=0.9")
            .apply { BROWSER_NAVIGATION_HEADERS.forEach { (name, value) -> header(name, value) } }
            .build()
        return runCatching {
            facebookClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }.getOrNull()
    }

    /** "UnknownHostException: www.tikwm.com" beats a bare null for diagnosing a blocked network. */
    private fun Throwable.simpleReason(): String =
        javaClass.simpleName + (message?.let { ": $it" } ?: "")

    private companion object {
        // Round 20: mirror hosts — if one is blocked on the user's network the other may answer.
        val TIKWM_HOSTS = listOf("https://www.tikwm.com", "https://tikwm.com")
        const val TIKWM_MIN_INTERVAL_MS = 1_100L
        const val TIKWM_RATE_LIMIT_BACKOFF_MS = 1_300L
        const val TIKWM_ATTEMPTS = 3

        /** A real desktop browser UA gets the server-rendered page that embeds the video JSON. */
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Safari/537.36"

        /** A mobile UA gets Facebook's m.facebook.com HTML, which embeds public videos' mp4 URLs. */
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        /**
         * What a browser sends when the user opens a page. Facebook started rejecting page requests
         * without `Sec-Fetch-Mode: navigate` (HTTP 400) — the reason public Facebook links stopped
         * resolving in September 2026. Public page markup only: no cookie, no login.
         */
        val BROWSER_NAVIGATION_HEADERS = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Sec-Fetch-Mode" to "navigate",
            "Sec-Fetch-Dest" to "document",
            "Sec-Fetch-Site" to "none",
            "Upgrade-Insecure-Requests" to "1",
        )

        /** Only ~35-40% of pages carry the video (measured), so 8 tries miss about 2% of the time. */
        const val FACEBOOK_SCRAPE_ATTEMPTS = 8
    }
}
