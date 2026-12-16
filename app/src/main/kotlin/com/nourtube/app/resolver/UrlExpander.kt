package com.nourtube.app.resolver

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Follows a short link to the page it points at (v1.11.9).
 *
 * Needed because cobalt refuses short links outright -- `fb.watch/…` answers
 * `error.api.fetch.short_link` -- while resolving the canonical URL it redirects to works. Probed
 * live 2026-08-13: `fb.watch/<id>/` → `302` → `https://www.facebook.com/…`.
 *
 * Anonymous, plain `GET` with a mobile User-Agent, no cookies, no credentials, and nothing stored.
 * It reads only the redirect chain a browser would follow for the same link, so it obtains no
 * access the person who shared the link did not already have.
 */
@Singleton
open class UrlExpander @Inject constructor() {

    /**
     * Returns the URL [url] finally redirects to, or [url] itself if it does not redirect or
     * anything goes wrong.
     *
     * **Never throws and never returns null**: expansion is an optimisation on the way to a
     * resolver, so a failure here must degrade to "resolve the original URL", not to an error the
     * user sees. Redirects are followed manually rather than via `instanceFollowRedirects` because
     * `HttpURLConnection` silently stops at a cross-protocol hop (https → http), which is exactly
     * where a shortener chain tends to change scheme.
     */
    open suspend fun expand(url: String, maxHops: Int = MAX_HOPS): String = withContext(Dispatchers.IO) {
        var current = url
        repeat(maxHops) {
            val next = singleHop(current) ?: return@withContext current
            if (next == current) return@withContext current
            current = next
        }
        current
    }

    /**
     * One redirect hop, trying each agent in [EXPANSION_USER_AGENTS] until one is given a `Location`.
     */
    private fun singleHop(url: String): String? =
        firstRedirect(url, EXPANSION_USER_AGENTS, ::locationFor)

    /** The `Location` of a 3xx for [url] as seen by [userAgent], resolved absolute, else null. */
    private fun locationFor(url: String, userAgent: String): String? {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            val code = connection.responseCode
            if (code !in 300..399) return null
            val location = connection.getHeaderField("Location") ?: return null
            runCatching { URL(URL(url), location).toString() }.getOrNull()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private companion object {
        /** Enough for a shortener chain, short enough that a redirect loop cannot hang a resolve. */
        const val MAX_HOPS = 5
    }
}

/**
 * Returns the first `Location` any of [userAgents] is given for [url], or null if none is.
 *
 * Pure but for the injected [hop], so the fall-through rule is unit-tested without a network — the
 * rule being the entire fix: one agent getting no redirect must not end the expansion.
 */
fun firstRedirect(url: String, userAgents: List<String>, hop: (String, String) -> String?): String? {
    for (agent in userAgents) {
        hop(url, agent)?.let { return it }
    }
    return null
}

/**
 * The agents a redirect is requested with, in order.
 *
 * ## Why the crawler agent is here
 *
 * Measured against the owner's own live share links on 2026-08-17:
 * `facebook.com/share/v/<id>/` answers **HTTP 400** to mobile Chrome and to desktop Chrome, and
 * **HTTP 302 → `facebook.com/reel/<real id>/`** to `facebookexternalhit/1.1`. The expanded reel URL
 * then resolves to a real `fbcdn.net` MP4 on the default cobalt instance.
 *
 * So Facebook share links were never "permanently unresolvable" as `HANDOFF.md` recorded — the app
 * was asking with an agent Facebook rejects, the expansion failed at the first hop, and every layer
 * below faithfully reported the consequence. That wrong conclusion shaped three releases.
 *
 * ## This is not a bypass of anything
 *
 * `facebookexternalhit` is Facebook's own **public Open Graph crawler** agent — the one behind every
 * link preview in every chat app. It receives public metadata and nothing else: no login, no cookie,
 * no credential, no token, and no access the person who shared the link did not already have. A
 * private or login-walled video is not served to it either and still reports as
 * [ResolveFailure.LoginRequired].
 *
 * The browser agent stays first because it is what ordinary shorteners expect; the crawler agent is
 * the fallback for exactly the case that was failing.
 */
val EXPANSION_USER_AGENTS = listOf(
    "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
    "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)",
)
