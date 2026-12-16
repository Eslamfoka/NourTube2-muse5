package com.nourtube.app

/**
 * Whether [videoId] can safely become the `{videoId}` segment of the `player/{videoId}` route.
 *
 * Every id the app produces — YouTube ids (`dQw4w9WgXcQ`), external-media ids (`ext_…`), phone
 * media ids, IPTV direct ids (URL-safe Base64, no padding) — is a single path-safe token. Anything
 * else came from a broken intent extra, a share payload or a stale notification, and navigating
 * with it either lands on the literal route `player/` (the 2026-12-10 cold-start crash) or matches
 * no destination at all, which makes `NavController.navigate` throw. Such ids are dropped: the tap
 * then simply opens the app instead of killing it.
 */
fun isNavigablePlayerVideoId(videoId: String?): Boolean {
    if (videoId.isNullOrBlank() || videoId.length > MAX_VIDEO_ID_LENGTH) return false
    return videoId.none { it.isWhitespace() || it.isISOControl() || it in ROUTE_BREAKING_CHARS }
}

/** Characters that would split or end the route's path segment (and `%` would be mis-decoded). */
private val ROUTE_BREAKING_CHARS = setOf('/', '?', '#', '&', '%', '{', '}', '\\')

/** Generous: an IPTV direct id is a Base64'd stream URL, the longest id the app makes. */
private const val MAX_VIDEO_ID_LENGTH = 4096
