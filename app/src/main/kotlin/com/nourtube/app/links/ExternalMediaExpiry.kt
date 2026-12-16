package com.nourtube.app.links

/**
 * Whether a saved Facebook / Instagram media URL has expired (v1.11.9).
 *
 * ## Why this exists
 *
 * Facebook and Instagram serve video from `fbcdn.net` / `cdninstagram.com` behind **signed** URLs
 * that carry their own expiry in the query string, typically a few hours out. `TikTokImportedStore`
 * persists the whole item, so a link saved today is opened tomorrow with a URL the CDN now rejects
 * -- the video simply fails to start, and before this release the app had no way to tell that from
 * a video that was never playable, so it reported the generic failure.
 *
 * That is the dedicated part of the Facebook/Instagram playback path: the *player* stays the shared
 * NourTube one (resume, notification, background, PiP, speed, subtitles, queue -- none of it
 * reimplemented), and what is dedicated is knowing that these two sites' URLs rot and re-resolving
 * from the stable page URL when they do.
 *
 * ## The signature parameters
 *
 * Meta's CDNs put the expiry in **`oe`** as lowercase **hexadecimal epoch seconds** (`oh` is the
 * accompanying HMAC, which tells us nothing about time). `_nc_exp` appears on some newer URLs as
 * decimal **milliseconds**. Both are read; whichever is present and parses wins.
 *
 * Everything here is pure and offline -- it reads a URL the app already holds. No request is made,
 * and no signature is inspected, altered or forged: an expired URL is simply re-fetched through the
 * ordinary public resolver, exactly as a fresh share would be.
 */

/**
 * The expiry instant encoded in [url], in epoch millis, or `null` when the URL carries none.
 *
 * `null` means "no opinion", never "expired" -- most URLs in the app (TikTok, direct media, local
 * `content://` files) carry no expiry at all and must keep working untouched.
 */
fun externalMediaExpiryMillis(url: String): Long? {
    val query = url.substringAfter('?', "").takeIf { it.isNotEmpty() } ?: return null
    val params = query.split('&').mapNotNull { part ->
        val index = part.indexOf('=')
        if (index <= 0) null else part.substring(0, index).lowercase() to part.substring(index + 1)
    }.toMap()

    // `oe` — hex epoch SECONDS. The dominant form on fbcdn.net and cdninstagram.com.
    params["oe"]?.let { raw ->
        raw.trim().toLongOrNull(16)?.let { seconds ->
            if (seconds in PLAUSIBLE_EPOCH_SECONDS) return seconds * 1000L
        }
    }
    // `_nc_exp` — decimal epoch MILLIS on some newer URLs.
    params["_nc_exp"]?.let { raw ->
        raw.trim().toLongOrNull()?.let { millis ->
            if (millis / 1000L in PLAUSIBLE_EPOCH_SECONDS) return millis
        }
    }
    return null
}

/**
 * Whether [url] is a signed media URL that has already expired at [nowMillis].
 *
 * A [SKEW_MS] margin is applied so a URL expiring in the next minute is treated as already expired:
 * re-resolving costs one request, whereas starting playback on a URL that dies mid-handshake costs
 * the user a failed open and a retry.
 *
 * Returns `false` when the URL carries no expiry -- the conservative direction. A URL we cannot date
 * is played as-is, which is exactly what happened before this function existed, so nothing that
 * worked can start failing because of it.
 */
fun isExternalMediaExpired(url: String, nowMillis: Long): Boolean {
    val expiry = externalMediaExpiryMillis(url) ?: return false
    return expiry - SKEW_MS <= nowMillis
}

/**
 * Epoch seconds we will believe as an expiry: 2020-01-01 to 2100-01-01.
 *
 * Guards against a coincidence rather than a hypothetical -- `oe` is hex, so an unrelated parameter
 * of a few hex digits parses happily into a number. Requiring the result to land in this century is
 * what stops a stray value being read as "expired in 1970" and forcing a needless re-resolve on
 * every open.
 */
private val PLAUSIBLE_EPOCH_SECONDS = 1_577_836_800L..4_102_444_800L

/** Treat a URL expiring within this window as already expired. */
private const val SKEW_MS = 60_000L
