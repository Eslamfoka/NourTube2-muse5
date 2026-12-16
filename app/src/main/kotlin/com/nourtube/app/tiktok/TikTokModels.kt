package com.nourtube.app.tiktok

import com.nourtube.app.extractor.impl.decodeHtmlEntities
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * A single TikTok video resolved from a page's embedded data (Round 10). [playUrl] is the direct
 * mp4 the app can play + download (TikTok's `playAddr`/`downloadAddr`); [author] is the @handle,
 * [description] the caption, [coverUrl] the poster.
 */
data class TikTokVideo(
    val id: String,
    val description: String,
    val author: String,
    val playUrl: String,
    val coverUrl: String?,
    /** The original page URL for non-TikTok videos (Round 13 universal resolver); null = TikTok. */
    val sourceUrl: String? = null,
    /**
     * v1.11.8, all three defaulted so previously persisted entries still decode: the resolver often
     * reports a duration, the Links & Shared list shows it, and the import time orders that list.
     */
    val durationSeconds: Int? = null,
    val importedAtMillis: Long = 0L,
) {
    /**
     * The canonical web URL for this video (for share + re-open), and -- since v1.11.8 -- the
     * **stable identity** the whole external-media pipeline is keyed on. Unlike [playUrl], which is
     * a signed CDN URL that expires within hours, this does not change, so an id derived from it
     * still points at the right video next week.
     */
    val webUrl: String get() = sourceUrl ?: "https://www.tiktok.com/@$author/video/$id"
}

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Pulls the JSON blob TikTok embeds in its web pages. Modern pages use
 * `<script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">...</script>`; older
 * ones use `<script id="SIGI_STATE" type="application/json">...</script>` (or `window['SIGI_STATE']=`).
 * Returns the raw JSON string, or null if neither is present. Tolerant of attribute ordering.
 */
fun extractTikTokEmbeddedJson(html: String): String? {
    scriptById(html, "__UNIVERSAL_DATA_FOR_REHYDRATION__")?.let { return it }
    scriptById(html, "SIGI_STATE")?.let { return it }
    // window['SIGI_STATE']={...}; assignment form.
    val marker = "window['SIGI_STATE']="
    val start = html.indexOf(marker)
    if (start >= 0) {
        val jsonStart = start + marker.length
        val end = matchingBraceEnd(html, jsonStart)
        if (end > jsonStart) return html.substring(jsonStart, end)
    }
    return null
}

private fun scriptById(html: String, id: String): String? {
    val idIdx = html.indexOf("id=\"$id\"")
    if (idIdx < 0) return null
    val open = html.indexOf('>', idIdx)
    if (open < 0) return null
    val close = html.indexOf("</script>", open)
    if (close < 0) return null
    return html.substring(open + 1, close).trim()
}

/** Returns the index just past the matching '}' for the '{' at or after [from], or -1. */
private fun matchingBraceEnd(text: String, from: Int): Int {
    var depth = 0
    var started = false
    var i = from
    while (i < text.length) {
        when (text[i]) {
            '{' -> { depth++; started = true }
            '}' -> {
                depth--
                if (started && depth == 0) return i + 1
            }
        }
        i++
    }
    return -1
}

/**
 * Parses every TikTok video found anywhere in the embedded [json] (Round 10). Rather than depend on
 * TikTok's exact (and frequently-changing) nesting, this recursively scans for any object shaped
 * like an `itemStruct`: it has a `video` object carrying a play URL, an `author`, and an `id`. That
 * resilience is deliberate — the paths move, the shape doesn't. Deduped by id, page order preserved.
 */
fun parseTikTokItems(json: String): List<TikTokVideo> {
    val root = runCatching { lenientJson.parseToJsonElement(json) }.getOrNull() ?: return emptyList()
    val out = LinkedHashMap<String, TikTokVideo>()
    scanForItems(root, out)
    return out.values.toList()
}

private fun scanForItems(element: JsonElement, out: LinkedHashMap<String, TikTokVideo>) {
    when (element) {
        is JsonObject -> {
            toTikTokVideo(element)?.let { if (it.id.isNotBlank()) out.putIfAbsent(it.id, it) }
            element.values.forEach { scanForItems(it, out) }
        }
        is JsonArray -> element.forEach { scanForItems(it, out) }
        else -> Unit
    }
}

/** Builds a [TikTokVideo] from an itemStruct-shaped object, or null if it isn't one. */
private fun toTikTokVideo(obj: JsonObject): TikTokVideo? {
    val video = obj["video"] as? JsonObject ?: return null
    val playUrl = (video["playAddr"] ?: video["downloadAddr"] ?: video["play_addr"]).str()
        .takeIf { it.startsWith("http") } ?: return null
    val id = obj["id"].str().ifBlank { return null }
    val author = when (val a = obj["author"]) {
        is JsonObject -> a["uniqueId"].str().ifBlank { a["unique_id"].str() }
        is JsonPrimitive -> a.contentOrNull.orEmpty()
        else -> ""
    }
    return TikTokVideo(
        id = id,
        description = obj["desc"].str(),
        author = author,
        playUrl = playUrl,
        coverUrl = (video["cover"] ?: video["originCover"] ?: video["dynamicCover"]).str().takeIf { it.isNotBlank() },
    )
}

/** Convenience: extract the embedded JSON from an HTML page and parse its items in one call. */
fun parseTikTokPage(html: String): List<TikTokVideo> =
    extractTikTokEmbeddedJson(html)?.let(::parseTikTokItems).orEmpty()

/**
 * Parses a public no-watermark resolver response (tikwm-style `{"code":0,"data":{...}}`) into a
 * [TikTokVideo] (Round 11). Prefers the HD no-watermark URL, then the SD no-watermark, then the
 * watermarked play URL. Returns null on any error/non-zero code. This is the reliable path since
 * TikTok's own site blocks anonymous scraping (WAF) — resolving a single pasted/shared link works.
 */
fun parseResolverResponse(json: String): TikTokVideo? {
    val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    if (root["code"].str() != "0" && (root["code"] as? JsonPrimitive)?.contentOrNull != "0") {
        // code may be numeric 0; accept both "0" string and 0 number.
        if ((root["code"] as? JsonPrimitive)?.contentOrNull != "0") return null
    }
    val data = root["data"] as? JsonObject ?: return null
    // tikwm frequently returns RELATIVE media paths ("/video/media/play/….mp4") unless hd=1 —
    // rejecting those was the Round 11 on-device "couldn't resolve any link" bug. Absolute them.
    val playUrl = listOf("hdplay", "play", "wmplay")
        .firstNotNullOfOrNull { key -> data[key].str().absoluteTikwmUrlOrNull() }
        ?: return null
    val author = (data["author"] as? JsonObject)?.let { it["unique_id"].str().ifBlank { it["nickname"].str() } }
        .orEmpty()
    return TikTokVideo(
        id = data["id"].str().ifBlank { "resolved" },
        description = data["title"].str(),
        author = author,
        playUrl = playUrl,
        coverUrl = (data["cover"] ?: data["origin_cover"]).str().absoluteTikwmUrlOrNull(),
    )
}

/** Absolutes tikwm's relative media paths against its host; null for blank/other junk. */
private fun String.absoluteTikwmUrlOrNull(): String? = when {
    startsWith("http") -> this
    startsWith("/") -> "https://www.tikwm.com$this"
    else -> null
}

/**
 * Parses tikwm's LIST responses (keyword search / user / hashtag / trending).
 *
 * **The two shapes are NOT the same, and assuming they were is what made trending return nothing.**
 * `/api/user/posts`, `/api/challenge/posts` and `/api/feed/search` wrap their items:
 * `{"code":0,"data":{"videos":[...]}}` — but `/api/feed/list` puts the array straight on `data`:
 * `{"code":0,"data":[...]}`. This function's KDoc used to claim all four shared the wrapped shape.
 * They don't, so a successful trending response parsed to an empty list and looked like "no results".
 * Both are accepted here rather than at the call sites, so a future endpoint can't reintroduce the
 * bug by picking the wrong one.
 */
fun parseResolverSearchResponse(json: String): List<TikTokVideo> {
    val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return emptyList()
    if ((root["code"] as? JsonPrimitive)?.contentOrNull != "0") return emptyList()
    val videos = when (val data = root["data"]) {
        is JsonArray -> data                                    // /api/feed/list
        is JsonObject -> data["videos"] as? JsonArray ?: return emptyList()
        else -> return emptyList()
    }
    return videos.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val playUrl = listOf("hdplay", "play", "wmplay")
            .firstNotNullOfOrNull { key -> obj[key].str().absoluteTikwmUrlOrNull() }
            ?: return@mapNotNull null
        val id = obj["video_id"].str().ifBlank { obj["id"].str() }
        if (id.isBlank()) return@mapNotNull null
        val author = (obj["author"] as? JsonObject)
            ?.let { it["unique_id"].str().ifBlank { it["nickname"].str() } }
            .orEmpty()
        TikTokVideo(
            id = id,
            description = obj["title"].str(),
            author = author,
            playUrl = playUrl,
            coverUrl = (obj["cover"] ?: obj["origin_cover"]).str().absoluteTikwmUrlOrNull(),
        )
    }
}

/**
 * Round 14: the resolver's own failure reason, so the UI can say WHY a search came back empty
 * instead of a silent blank feed. Returns null when the response is a success (`code:0`) — the
 * caller then knows an empty list is a genuine "no results". tikwm's free tier rate-limits to
 * 1 request/second with `{"code":-1,"msg":"Free Api Limit ..."}` — exactly the shape that used
 * to be swallowed as "empty".
 */
fun parseResolverFailureMessage(json: String): String? {
    val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull()
        ?: return "unexpected response (not JSON)"
    val code = (root["code"] as? JsonPrimitive)?.contentOrNull ?: return "unexpected response (no code)"
    if (code == "0") return null
    return root["msg"].str().ifBlank { "resolver error (code $code)" }
}

/**
 * The numeric challenge id out of `/api/challenge/info?challenge_name=…`, or null.
 *
 * `/api/challenge/posts` takes **`challenge_id`, not `challenge_name`** — passing the name answers
 * `{"code":-1,"msg":"'challenge_id' is required."}`. That is exactly what shipped in v1.11.6: the
 * hashtag fallback was wired with the name, so every hashtag and keyword search failed and fell
 * through to the Cloudflare-walled search endpoint, and the user saw "keyword search is blocked".
 * So a hashtag lookup is inherently two calls: name -> id here, then id -> posts.
 */
fun parseChallengeId(json: String): String? {
    val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    if ((root["code"] as? JsonPrimitive)?.contentOrNull != "0") return null
    val id = (root["data"] as? JsonObject)?.get("id").str()
    // Must be digits: the posts endpoint rejects anything else, and a blank or malformed id would
    // otherwise be interpolated into a URL that fails for a reason nobody could read.
    return id.takeIf { it.isNotBlank() && it.all(Char::isDigit) }
}

/** True when a resolver failure message is the rate-limit kind — worth an automatic paced retry. */
fun isResolverRateLimit(failure: String): Boolean =
    failure.contains("limit", ignoreCase = true) || failure.contains("second", ignoreCase = true)

/**
 * Round 13 UNIVERSAL resolver: pulls a direct video out of ANY page's Open Graph / Twitter meta
 * tags (og:video / og:video:url / og:video:secure_url / twitter:player:stream). Works for many
 * public Facebook and other sites' videos. Sites that hide video behind login (Instagram usually)
 * simply carry no such tag → null, and the caller reports that honestly.
 */
fun parseOgVideo(html: String, pageUrl: String): TikTokVideo? {
    val videoUrl = listOf("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream")
        .firstNotNullOfOrNull { key -> metaContent(html, key)?.takeIf { it.startsWith("http") } }
        ?: return null
    return TikTokVideo(
        id = "og-" + pageUrl.hashCode().toUInt().toString(16),
        description = metaContent(html, "og:title") ?: pageUrl,
        author = metaContent(html, "og:site_name").orEmpty(),
        playUrl = videoUrl,
        coverUrl = metaContent(html, "og:image"),
        sourceUrl = pageUrl,
    )
}

/**
 * Round 20: pulls a playable video URL out of a public Facebook video page's HTML. Facebook embeds
 * the mp4 in its inline JSON as `browser_native_hd_url` / `browser_native_sd_url` /
 * `playable_url(_quality_hd)` or the older `hd_src` / `sd_src`, JSON-escaped (`\/`, `\uXXXX`).
 * Prefers HD. Returns null when the page carries none — private videos and most `/share/v/` links
 * are login-walled and expose nothing anonymously, so the caller reports that honestly.
 */
fun parseFacebookVideoUrl(html: String): String? {
    val keys = listOf(
        "browser_native_hd_url",
        "playable_url_quality_hd",
        "hd_src",
        "browser_native_sd_url",
        "playable_url",
        "sd_src",
    )
    for (key in keys) {
        val match = Regex(""""${Regex.escape(key)}"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""").find(html) ?: continue
        val url = jsonUnescape(match.groupValues[1])
        if (url.startsWith("http")) return url
    }
    return null
}

/** Minimal JSON-string unescape for the FB URLs above: `\uXXXX` then `\/`. */
private fun jsonUnescape(s: String): String {
    val unicoded = Regex("""\\u([0-9a-fA-F]{4})""").replace(s) { it.groupValues[1].toInt(16).toChar().toString() }
    return unicoded.replace("\\/", "/")
}

/** `<meta property|name="key" content="...">` in either attribute order; HTML-entity-decoded. */
private fun metaContent(html: String, key: String): String? {
    val tag = Regex(
        """<meta[^>]+(?:property|name)\s*=\s*["']${Regex.escape(key)}["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    ).find(html)?.value
        // content= may precede property= in the tag.
        ?: return null
    val content = Regex("""content\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        .find(tag)?.groupValues?.get(1) ?: return null
    return decodeMetaText(content).trim().takeIf { it.isNotBlank() }
}

/**
 * Fully decodes an HTML attribute value. Facebook writes every non-ASCII character of `og:title`
 * as a hex reference (`&#x642;&#x647;...`), so the old three-entity replace left Arabic titles as
 * that raw text in the list and the player. Runs at most twice because some pages double-escape
 * (`&amp;#x642;`) -- one pass only gets back to `&#x642;`.
 */
fun decodeMetaText(text: String): String {
    var out = text
    repeat(2) {
        val next = decodeHtmlEntities(out)
        if (next == out) return out
        out = next
    }
    return out
}

private fun JsonElement?.str(): String = when (this) {
    is JsonPrimitive -> contentOrNull ?: ""
    else -> ""
}
