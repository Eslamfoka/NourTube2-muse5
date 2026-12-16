package com.nourtube.app.extractor.impl

/** Matches the short-link form, e.g. `https://youtu.be/dQw4w9WgXcQ?t=30`. */
private val YOUTU_BE_SHORT_LINK = Regex("""youtu\.be/([^/?&#]+)""")

/** Matches the `v` query parameter of the canonical watch-page form. */
private val WATCH_V_QUERY_PARAM = Regex("""[?&]v=([^&#]+)""")

/**
 * Extracts the YouTube video id (the `v` query parameter) from a watch URL as returned by
 * NewPipeExtractor's `StreamInfoItem.getUrl()` / `InfoItem.getUrl()`.
 *
 * This is the single most important pure-logic unit in the NewPipeExtractor integration: a
 * wrong/absent id here breaks stream resolution downstream, since [com.nourtube.app.core.model.Video.id]
 * becomes the `videoId` handed to [com.nourtube.app.extractor.api.StreamResolver.resolveStream].
 *
 * Handles both URL shapes YouTube uses: the canonical `https://www.youtube.com/watch?v=ID` and
 * the `https://youtu.be/ID` short-link form. Verified against the resolved NewPipeExtractor
 * dependency (`YoutubeStreamLinkHandlerFactory.getUrl`, v0.26.3) that `StreamInfoItem.getUrl()`
 * only ever returns the `watch?v=` form in practice -- the `youtu.be` handling here is purely
 * defensive, in case a URL from another source is ever passed through this same helper.
 *
 * Returns `null` (rather than throwing) for malformed URLs or ones missing the id, e.g. a bare
 * `youtube.com` URL with no `v` parameter and no `youtu.be` path segment, or one where `v` is
 * present but empty. Callers should treat `null` as "this item can't be mapped to a `Video`" and
 * skip it rather than propagate a broken id.
 */
fun videoIdFromYoutubeUrl(url: String): String? {
    YOUTU_BE_SHORT_LINK.find(url)?.let { match ->
        return match.groupValues[1].takeIf { it.isNotEmpty() }
    }
    WATCH_V_QUERY_PARAM.find(url)?.let { match ->
        return match.groupValues[1].takeIf { it.isNotEmpty() }
    }
    return null
}
