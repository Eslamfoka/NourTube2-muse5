package com.nourtube.app.links

/**
 * Whether a clip can be cut out of a piece of media, and if not, why not in plain words.
 *
 * The owner asked for partial download "when technically supported" and for the app to *clearly
 * explain* when it is not. A greyed-out button with no reason is the failure mode this exists to
 * avoid.
 */
sealed interface PartialSupport {
    data object Supported : PartialSupport

    /** [reason] is user-facing text, written for someone who is not thinking about containers. */
    data class Unsupported(val reason: String) : PartialSupport
}

/**
 * Decides whether `IptvDownloadManager.enqueueDownload(url, title, startMs, endMs)` can honestly
 * produce a clip of this media.
 *
 * The rule is about **how the media is delivered**, not about the site it came from:
 *
 * - A single progressive file (mp4, webm, mkv, m4v) can be trimmed -- Media3's `Transformer` reads
 *   it, seeks in it and writes the requested window out.
 * - A segmented stream (HLS `.m3u8`, DASH `.mpd`) is a playlist of many small files. The IPTV path
 *   downloads it by concatenating segments, which cannot be cut to an arbitrary second, so a "clip"
 *   would silently be the wrong length. Better to say so.
 *
 * [mimeType] wins when it is meaningful, since a CDN URL often carries no useful extension; the
 * path extension is the fallback. When neither says anything, the answer is Unsupported -- guessing
 * and producing a wrong-length clip is worse than declining.
 */
fun partialDownloadSupport(mimeType: String?, url: String): PartialSupport {
    val type = mimeType?.lowercase().orEmpty()
    val path = runCatching { java.net.URI(url).path }.getOrNull()?.lowercase().orEmpty()

    val segmented = type.contains("mpegurl") || type.contains("dash") ||
        path.endsWith(".m3u8") || path.endsWith(".mpd")
    if (segmented) {
        return PartialSupport.Unsupported(
            "This one arrives in pieces rather than as a single file, so a clip can't be cut from " +
                "it. Downloading the whole thing works.",
        )
    }

    val progressive = type.startsWith("video/") && !type.contains("mpegurl") ||
        path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".mkv") || path.endsWith(".m4v")
    if (progressive) return PartialSupport.Supported

    return PartialSupport.Unsupported(
        "NourTube can't tell what format this is, so it won't guess at a clip and give you the " +
            "wrong part. Downloading the whole thing works.",
    )
}
