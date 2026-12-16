package com.nourtube.app.resolver

import java.net.URI

/**
 * Facebook URL handling for the paste/share resolver (v1.11.9).
 *
 * ## Why this file exists
 *
 * The owner reported public Facebook videos being called private. Probing the live resolver on
 * 2026-08-13 found the actual cause, and it is not a privacy check at all:
 *
 * | URL handed to cobalt | answer |
 * |---|---|
 * | `https://www.facebook.com/watch/?v=<public id>` | `status:"redirect"` + a real `fbcdn.net` mp4 |
 * | `https://fb.watch/<id>/` | `{"status":"error","error":{"code":"error.api.fetch.short_link"}}` |
 *
 * **Cobalt refuses to follow short links by design** -- and `fb.watch/…` is precisely what
 * Android's Facebook share sheet produces, as are the newer `facebook.com/share/v/…` links. So the
 * single most common way the owner imports a Facebook video was failing at the first resolver, then
 * failing again at the HTML fallback, and being reported with a message that named "private".
 *
 * `fb.watch/…` answers `302` to `https://www.facebook.com/…`, so expanding the redirect first turns
 * the failing case into the working one. That is what [isFacebookShortLink] exists to trigger.
 *
 * Everything here is pure string work -- no network, no cookies, no credentials, and no attempt to
 * reach anything that is not already public. A genuinely private video still resolves to a
 * login-required outcome; this only stops *public* videos being misfiled as private because their
 * URL arrived in a shape the resolver would not accept.
 */

/** Hosts that are Facebook, including the mobile/legacy/regional fronts and the short-link domains. */
private val FACEBOOK_HOSTS = listOf("facebook.com", "fb.watch", "fb.com", "fb.me", "facebook.net")

/** Short-link *path* prefixes on facebook.com proper -- the share-sheet formats. */
private val FACEBOOK_SHARE_PATH_PREFIXES = listOf("/share/v/", "/share/r/", "/share/p/", "/share/")

/** Query parameters that are pure tracking and change per share, so they must not reach the resolver. */
private val TRACKING_PARAMS = setOf(
    "fbclid", "wtsid", "mibextid", "rdid", "share_url", "_rdr", "extid",
    "__tn__", "__cft__", "ref", "refsrc", "hrc", "sfnsn", "idorvanity",
)

/** The host of [url], lowercased with `www.` stripped, or null when it will not parse. */
private fun hostOf(url: String): String? =
    runCatching { URI(url).host }.getOrNull()?.lowercase()?.removePrefix("www.")

/**
 * Whether [url] points at Facebook.
 *
 * Host-suffix matching rather than `contains`, so `https://example.com/?next=facebook.com` is not
 * misfiled as Facebook -- the same rule `mediaSourceFor` already applies, kept consistent so the
 * chip a row shows and the path it resolves through cannot disagree.
 */
fun isFacebookUrl(url: String): Boolean {
    val host = hostOf(url) ?: return false
    return FACEBOOK_HOSTS.any { host == it || host.endsWith(".$it") }
}

/**
 * Whether [url] is a Facebook **short link** that must be expanded before any resolver sees it.
 *
 * Two families, both confirmed to redirect:
 *  - `fb.watch/<id>/` and `fb.me/<id>` -- the classic share shortener (`302` → `www.facebook.com/…`).
 *  - `facebook.com/share/v/<id>/`, `/share/r/<id>/`, `/share/p/<id>/` -- the current share-sheet
 *    format (`302` → `m.facebook.com/share/…`, which redirects on to the canonical video page).
 *
 * These are the shapes cobalt rejects outright with `error.api.fetch.short_link`.
 */
fun isFacebookShortLink(url: String): Boolean {
    val host = hostOf(url) ?: return false
    if (host == "fb.watch" || host.endsWith(".fb.watch")) return true
    if (host == "fb.me" || host.endsWith(".fb.me")) return true
    if (!isFacebookUrl(url)) return false
    val path = runCatching { URI(url).path }.getOrNull().orEmpty()
    return FACEBOOK_SHARE_PATH_PREFIXES.any { path.startsWith(it) }
}

/**
 * Rewrites a Facebook URL into the canonical form the resolvers handle best.
 *
 * Three transformations, each for a measured reason:
 *  1. **`m.` / `web.` / `mbasic.` / `free.` → `www.`** -- these fronts serve different markup, and a
 *     redirect chain that ends on one of them (share links land on `m.facebook.com`) otherwise
 *     reaches the resolver in a shape it handles worse.
 *  2. **`l.facebook.com/l.php?u=<encoded>` is unwrapped** -- Facebook's outbound link wrapper. The
 *     video is at the wrapped target, never at the wrapper.
 *  3. **Tracking parameters are stripped** ([TRACKING_PARAMS]) while `v` and every other meaningful
 *     parameter is preserved. A share URL carries a per-share `wtsid`/`fbclid`, so two shares of the
 *     same public video used to look like two different videos to anything keyed on the URL --
 *     including [com.nourtube.app.extractor.impl.ExternalVideoRegistry]'s `sha1(page URL)` id, which
 *     means the same video could be saved twice and hold two separate watched states.
 *
 * Returns [url] unchanged when it is not a Facebook URL or will not parse -- this is a
 * normalization, never a gate.
 */
fun canonicalFacebookUrl(url: String): String {
    if (!isFacebookUrl(url)) return url
    val uri = runCatching { URI(url) }.getOrNull() ?: return url
    val host = uri.host?.lowercase() ?: return url

    // 2. Unwrap the outbound-link redirector before anything else -- the real URL is inside it, and
    //    it need not even be a Facebook one.
    if (host.removePrefix("www.") == "l.facebook.com" || host.endsWith(".l.facebook.com")) {
        val target = queryPairs(uri.rawQuery).firstOrNull { it.first == "u" }?.second
        if (target != null) {
            val decoded = runCatching { java.net.URLDecoder.decode(target, "UTF-8") }.getOrNull()
            if (decoded != null && decoded.startsWith("http")) {
                return if (isFacebookUrl(decoded)) canonicalFacebookUrl(decoded) else decoded
            }
        }
    }

    // 1. Normalize the front.
    val bare = host.removePrefix("www.")
    val canonicalHost = when {
        bare == "facebook.com" -> "www.facebook.com"
        bare.endsWith(".facebook.com") &&
            bare.substringBefore(".facebook.com") in setOf("m", "web", "mbasic", "free", "d", "touch") ->
            "www.facebook.com"
        else -> host
    }

    // 3. Strip tracking, keep everything else in its original order.
    val kept = queryPairs(uri.rawQuery).filterNot { it.first.lowercase() in TRACKING_PARAMS }
    val query = kept.joinToString("&") { (key, value) -> if (value == null) key else "$key=$value" }

    val scheme = uri.scheme ?: "https"
    val path = uri.rawPath.orEmpty()
    return buildString {
        append(scheme).append("://").append(canonicalHost).append(path)
        if (query.isNotEmpty()) append('?').append(query)
    }
}

/**
 * The full pre-resolver normalization: expand a Facebook short link, then canonicalize it.
 *
 * Takes [expand] as a function rather than calling [UrlExpander] directly so the whole rule -- which
 * links get a network round trip and what the resolver finally sees -- is testable without a
 * network. `ResolverEngine` passes the real expander.
 *
 * Non-Facebook URLs are returned untouched and cost **no** round trip: TikTok, Instagram, X and
 * every other site keep exactly the behaviour they had.
 */
suspend fun normalizeForResolvers(url: String, expand: suspend (String) -> String): String {
    if (!isFacebookUrl(url)) return url
    val expanded = if (isFacebookShortLink(url)) expand(url) else url
    return canonicalFacebookUrl(expanded)
}

/** Splits a raw query string into ordered key/value pairs, keeping values raw (already encoded). */
private fun queryPairs(rawQuery: String?): List<Pair<String, String?>> =
    rawQuery.orEmpty()
        .split('&')
        .filter { it.isNotBlank() }
        .map { part ->
            val index = part.indexOf('=')
            if (index < 0) part to null else part.substring(0, index) to part.substring(index + 1)
        }
