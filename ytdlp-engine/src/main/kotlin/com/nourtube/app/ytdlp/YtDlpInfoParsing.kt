package com.nourtube.app.ytdlp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * Turns yt-dlp's `--dump-single-json` output into an [AnalyzedMedia].
 *
 * Pure Kotlin (no `android.*`), so the whole "what qualities does this link offer" decision is
 * unit-tested against recorded JSON. Throws [YtDlpException] ([YtDlpFailure.NO_VIDEO]) when the
 * JSON has no usable format. That is a playlist-only page or a page with nothing downloadable.
 */
fun parseAnalyzedMedia(json: String, sourceUrl: String, infoJsonPath: String?): AnalyzedMedia {
    val root = runCatching { lenientJson.parseToJsonElement(json) as? JsonObject }.getOrNull()
        ?: throw YtDlpException(YtDlpFailure.NO_VIDEO, "yt-dlp returned no JSON object")

    val formats = (root["formats"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.toFormat() }
        .orEmpty()
        // A site that exposes one direct file has no `formats` array: the top level IS the format.
        .ifEmpty { listOfNotNull(root.toFormat()?.takeIf { root.str("url") != null }) }

    val options = buildQualityOptions(formats, root.str("language"))
    if (options.isEmpty()) throw YtDlpException(YtDlpFailure.NO_VIDEO, "no downloadable formats")

    return AnalyzedMedia(
        sourceUrl = root.str("webpage_url") ?: sourceUrl,
        title = root.str("title")?.takeIf { it.isNotBlank() } ?: sourceUrl,
        thumbnailUrl = root.str("thumbnail"),
        durationSeconds = root.num("duration")?.toLong(),
        uploader = root.str("uploader") ?: root.str("channel"),
        site = root.str("extractor_key") ?: root.str("extractor"),
        options = options,
        infoJsonPath = infoJsonPath,
    )
}

/** The fields of one yt-dlp format that the quality sheet needs. */
data class YtDlpFormat(
    val formatId: String?,
    val ext: String?,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val height: Int?,
    val fps: Double?,
    val sizeBytes: Long?,
    val bitrateKbps: Double?,
    /** Audio language code when the site reports one (YouTube multi-language videos). */
    val language: String? = null,
    /** yt-dlp's format note; on YouTube it marks the source track ("… original"). */
    val formatNote: String? = null,
)

private fun JsonObject.toFormat(): YtDlpFormat? {
    val vcodec = str("vcodec")
    val acodec = str("acodec")
    val height = num("height")?.toInt()?.takeIf { it > 0 }
    // yt-dlp writes "none" for an absent stream and leaves the field out when unknown. Unknown plus a
    // height means video. Unknown with no height and an audio-ish ext means audio.
    val hasVideo = when (vcodec) {
        null -> height != null || str("ext") in VIDEO_EXTS
        else -> vcodec != "none"
    }
    val hasAudio = when (acodec) {
        null -> !hasVideo || str("ext") in VIDEO_EXTS // muxed progressive files usually carry audio
        else -> acodec != "none"
    }
    if (!hasVideo && !hasAudio) return null // storyboards / thumbnails "formats"
    return YtDlpFormat(
        formatId = str("format_id"),
        ext = str("ext"),
        hasVideo = hasVideo,
        hasAudio = hasAudio,
        height = height,
        fps = num("fps"),
        sizeBytes = (num("filesize") ?: num("filesize_approx"))?.toLong()?.takeIf { it > 0 },
        bitrateKbps = num("abr") ?: num("tbr"),
        language = str("language")?.takeIf { it.isNotBlank() },
        formatNote = str("format_note"),
    )
}

/**
 * The sheet: one row per distinct video height (best first) plus one MP3 row.
 *
 * Every video row's selector falls back to the best overall format. Sites lie about heights, and
 * a strict `[height<=720]` with no match would otherwise fail the whole download.
 */
fun buildQualityOptions(
    formats: List<YtDlpFormat>,
    originalLanguage: String? = null,
): List<QualityOption> {
    val video = formats.filter { it.hasVideo }
    val audio = formats.filter { it.hasAudio && !it.hasVideo }
    // Muse 5: size estimates must describe the track that will actually be downloaded —
    // the original language, not whichever dub happens to carry the highest bitrate.
    val bestAudioBytes = audio.minWithOrNull(
        compareBy<YtDlpFormat> { ytDlpOriginalAudioRank(it.language, it.formatNote, originalLanguage) }
            .thenByDescending { it.bitrateKbps ?: 0.0 },
    )?.sizeBytes

    val options = mutableListOf<QualityOption>()
    val byHeight = video.filter { it.height != null }.groupBy { it.height!! }
    for (height in byHeight.keys.sortedDescending()) {
        val candidates = byHeight.getValue(height)
        val best = candidates.maxByOrNull { it.bitrateKbps ?: 0.0 }!!
        val highFps = candidates.any { (it.fps ?: 0.0) > 30.5 }
        val needsAudio = !best.hasAudio
        val size = best.sizeBytes?.let { v -> if (needsAudio) bestAudioBytes?.let { v + it } ?: v else v }
        options += QualityOption(
            kind = QualityOption.Kind.VIDEO,
            label = if (highFps) "${height}p60" else "${height}p",
                // Muse 5: prefer the original-language audio track explicitly. Plain "ba"
                // can pick an AI dub on multi-language videos; the filter falls back to "ba"
                // when no track is marked original, so single-language downloads are unchanged.
                formatSelector = "bv*[height<=$height]+ba[format_note*=original]" +
                    "/bv*[height<=$height]+ba/b[height<=$height]/bv*+ba/b",
            extension = "mp4",
            estimatedBytes = size,
            height = height,
        )
    }
    if (options.isEmpty() && video.isNotEmpty()) {
        // Video with no height information (common for direct files): offer just "best".
        options += QualityOption(
            kind = QualityOption.Kind.VIDEO,
            label = "Best",
            formatSelector = "bv*+ba[format_note*=original]/bv*+ba/b",
            extension = "mp4",
            estimatedBytes = video.maxByOrNull { it.bitrateKbps ?: 0.0 }?.sizeBytes,
        )
    }
    if (formats.any { it.hasAudio }) {
        options += QualityOption(
            kind = QualityOption.Kind.AUDIO,
            label = "MP3",
            formatSelector = "ba[format_note*=original]/ba/b",
            extension = "mp3",
            estimatedBytes = bestAudioBytes,
        )
    }
    return options
}

private val VIDEO_EXTS = setOf("mp4", "webm", "mkv", "mov", "flv", "3gp", "m3u8", "ts")

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.num(key: String): Double? {
    val element: JsonElement = this[key] ?: return null
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.doubleOrNull ?: primitive.longOrNull?.toDouble()
}
