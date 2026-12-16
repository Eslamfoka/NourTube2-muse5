package com.nourtube.app.browser

import java.net.URI

/**
 * What kind of video, if any, a URL browsed in the External Browser tab points at (Part B / B2).
 * Pure classification -- no network -- so [detectVideo] is unit-testable and the browser UI can
 * cheaply react to every page navigation.
 */
sealed interface DetectedVideo {
    /**
     * A YouTube video whose [videoId] can be opened straight into NourTube's existing player,
     * which gives it the full feature set (download / audio / clip / screenshot / enqueue) for free.
     */
    data class YouTube(val videoId: String) : DetectedVideo

    /**
     * A direct media file URL (mp4/m3u8/webm/...) -- playable/downloadable as-is. Wired into the
     * player in B3; for now the browser recognizes it so the "Open in NourTube" affordance can be
     * offered.
     */
    data class DirectMedia(val url: String) : DetectedVideo

    /**
     * A page on a site we recognize as a video host but can't yet extract from ([site] = display
     * name, e.g. "Instagram"). Surfaced so the UI can say so honestly rather than silently doing
     * nothing -- see the feasibility note in PROGRESS.md. A real extractor per site slots in here.
     */
    data class UnsupportedSite(val site: String) : DetectedVideo
}

private val DIRECT_MEDIA_EXTENSIONS = setOf("mp4", "m3u8", "webm", "mkv", "mov", "m4v", "mp3", "m4a", "ogg")

/** host (already `www.`-stripped) -> display name, for sites we detect but can't extract yet. */
private val UNSUPPORTED_SITES = mapOf(
    "facebook.com" to "Facebook",
    "fb.watch" to "Facebook",
    "instagram.com" to "Instagram",
    "tiktok.com" to "TikTok",
    "twitter.com" to "X (Twitter)",
    "x.com" to "X (Twitter)",
)

/**
 * Extracts an 11-char YouTube video id from any of YouTube's URL shapes (`youtu.be/ID`,
 * `youtube.com/watch?v=ID`, `/shorts/ID`, `/embed/ID`, `/live/ID`), or `null` if [url] isn't a
 * YouTube video link. Pure (B2).
 */
fun youtubeVideoIdOrNull(url: String): String? {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    val host = uri.host?.removePrefix("www.")?.removePrefix("m.")?.lowercase() ?: return null
    val path = uri.path ?: ""
    val candidate = when {
        host == "youtu.be" -> path.trim('/').substringBefore('/')
        host.endsWith("youtube.com") -> when {
            path == "/watch" -> queryParam(uri.query, "v")
            path.startsWith("/shorts/") -> path.removePrefix("/shorts/").substringBefore('/')
            path.startsWith("/embed/") -> path.removePrefix("/embed/").substringBefore('/')
            path.startsWith("/live/") -> path.removePrefix("/live/").substringBefore('/')
            else -> null
        }
        else -> null
    }
    return candidate?.takeIf { it.matches(YOUTUBE_ID_REGEX) }
}

private val YOUTUBE_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")

/**
 * Classifies [url] as a [DetectedVideo], or `null` if it isn't a recognizable video link. YouTube
 * wins first (fully supported), then direct media files, then known-but-unsupported hosts. Pure (B2).
 */
fun detectVideo(url: String): DetectedVideo? {
    youtubeVideoIdOrNull(url)?.let { return DetectedVideo.YouTube(it) }

    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    val host = uri.host?.removePrefix("www.")?.lowercase() ?: return null
    val ext = (uri.path ?: "").lowercase().substringAfterLast('.', "")
    if (ext in DIRECT_MEDIA_EXTENSIONS) return DetectedVideo.DirectMedia(url.trim())

    UNSUPPORTED_SITES.entries
        .firstOrNull { host == it.key || host.endsWith("." + it.key) }
        ?.let { return DetectedVideo.UnsupportedSite(it.value) }
    return null
}

/**
 * Turns raw URL-bar input into something loadable: converts a known app-scheme link (e.g. the
 * `fb://…` links the Facebook app copies) to its web URL, adds `https://` when a scheme is missing,
 * and treats input with no dot (or with spaces) as a web search rather than a bad URL.
 */
fun normalizeBrowserInput(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return trimmed
    resolveAppSchemeUrl(trimmed)?.let { return it }
    val looksLikeUrl = !trimmed.contains(' ') && trimmed.contains('.')
    return when {
        trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
        looksLikeUrl -> "https://$trimmed"
        else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(trimmed, "UTF-8")
    }
}

/**
 * Converts a non-http(s) **app-scheme** link into an equivalent web URL a WebView can actually load,
 * or `null` if it isn't a scheme we can rewrite. Fixes the `net::ERR_UNKNOWN_URL_SCHEME` you get
 * pasting a link copied from the Facebook app (`fb://fullscreen_video/<id>…`). Pure/testable.
 */
fun resolveAppSchemeUrl(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return null
    facebookVideoIdOrNull(trimmed)?.let { return "https://www.facebook.com/watch/?v=$it" }
    return null
}

private val FB_APP_VIDEO_PATH = Regex("""fb://(?:fullscreen_video|video|watch)/(\d+)""", RegexOption.IGNORE_CASE)

/**
 * Extracts a Facebook numeric video id from either the app-scheme link the Facebook app copies
 * (`fb://fullscreen_video/<id>`) or a web watch URL (`facebook.com/watch/?v=<id>`, `.../videos/<id>`),
 * or `null`. Pure. (Extraction of the actual stream still isn't supported — see PROGRESS.md — but
 * this at least lets the page load and play in the in-app browser.)
 */
fun facebookVideoIdOrNull(url: String): String? {
    val trimmed = url.trim()
    FB_APP_VIDEO_PATH.find(trimmed)?.let { return it.groupValues[1] }
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
    val host = uri.host?.removePrefix("www.")?.removePrefix("m.")?.lowercase() ?: return null
    if (host != "facebook.com" && host != "fb.watch" && !host.endsWith(".facebook.com")) return null
    queryParam(uri.query, "v")?.takeIf { it.all(Char::isDigit) }?.let { return it }
    Regex("""/videos/(\d+)""").find(uri.path ?: "")?.let { return it.groupValues[1] }
    return null
}

/**
 * Parses the JSON-encoded string a `WebView.evaluateJavascript` callback returns into a plain
 * string (`"null"`/`null` -> `""`). Pure.
 */
internal fun parseEvaluatedJsString(raw: String?): String {
    if (raw == null || raw == "null") return ""
    var s = raw
    if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length - 1)
    return s.replace("\\\"", "\"").replace("\\/", "/").replace("\\\\", "\\")
}

/**
 * Whether a grabbed `<video>` source is a real, pullable direct URL. A `blob:`/`data:`/MSE source
 * (what Facebook/Instagram/TikTok/YouTube-web use) is NOT pullable -- it can't be fetched or fed to
 * the player, which is why those sites need screen record instead. Pure.
 */
fun isPullableVideoSrc(src: String): Boolean = src.startsWith("http://") || src.startsWith("https://")

/**
 * Whether a network request URL looks like a real video media stream (Round 10 browser download):
 * used to CAPTURE the actual media URL a page fetches when its DOM only exposes a `blob:` source
 * (TikTok/FB/IG). Matches common video file extensions and CDN patterns, and deliberately EXCLUDES
 * images/thumbnails and tiny non-video assets so the captured URL is the video, not a poster. Pure.
 */
fun isLikelyVideoMediaUrl(url: String): Boolean {
    if (!url.startsWith("http://") && !url.startsWith("https://")) return false
    val lower = url.lowercase()
    // Exclude obvious non-video assets even if a query string mentions video.
    if (lower.substringBefore('?').let {
            it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".png") ||
                it.endsWith(".webp") || it.endsWith(".gif") || it.endsWith(".css") || it.endsWith(".js")
        }
    ) {
        return false
    }
    return lower.contains(".mp4") ||
        lower.contains(".m3u8") ||
        lower.contains(".webm") ||
        lower.contains("mime_type=video") ||
        // TikTok / Douyin CDN media paths.
        lower.contains("/video/tos/") ||
        lower.contains("tiktokcdn") && lower.contains("/video/")
}

private fun queryParam(query: String?, key: String): String? =
    query?.split('&')?.firstNotNullOfOrNull { pair ->
        val (k, v) = (pair.split('=', limit = 2) + "").let { it[0] to it.getOrElse(1) { "" } }
        if (k == key && v.isNotEmpty()) v else null
    }
