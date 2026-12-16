package com.nourtube.app.ytdlp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToInt

/**
 * Muse 5: direct playback data read by yt-dlp, used when the primary extractor is refused.
 *
 * Why this exists: with a VPN whose exit address YouTube distrusts, the player endpoint answers
 * `LOGIN_REQUIRED` / "Sign in to confirm that you're not a bot" and the primary path has nothing
 * playable. yt-dlp can ask YouTube as several different clients (see [YOUTUBE_PLAYER_CLIENTS]);
 * a client whose requests are not judged the same way often still returns real stream URLs from
 * the very same exit address. This file turns one such answer (`--dump-single-json`) into the
 * smallest shape the player needs. It is pure Kotlin so the selection rules are unit-testable.
 *
 * The original-audio rule is the same one the primary path follows: an Arabic-original video
 * must never come back with an English dub just because the dub has a higher bitrate. yt-dlp
 * marks the source track in `format_note` ("… original") and reports the video's own language
 * in the top-level `language` field; both signals are used, in that order.
 */

/** One playable quality. [audioUrl] is non-null when video and audio are separate files. */
data class YtDlpPlaybackVariant(
    val videoUrl: String,
    val audioUrl: String?,
    val qualityLabel: String,
    val heightPx: Int?,
)

/** One manual caption track in WebVTT form (the format the player already consumes). */
data class YtDlpPlaybackSubtitle(
    val url: String,
    val languageCode: String,
    val languageName: String,
    val mimeType: String = "text/vtt",
)

/** Everything one yt-dlp answer can tell the player and the info panel. */
data class YtDlpPlaybackInfo(
    val title: String,
    val channelName: String,
    val channelUrl: String?,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val description: String?,
    val viewCount: Long?,
    val likeCount: Long?,
    /** Best first. Never empty on success. */
    val variants: List<YtDlpPlaybackVariant>,
    /** Best original-language audio-only URL, or null when the answer had none. */
    val audioUrl: String?,
    val audioMimeType: String?,
    /**
     * A single-file (muxed) URL for consumers that cannot merge two files (cast, direct
     * download), or null. Only set when that file is safe to use: on a multi-language video the
     * muxed file's one baked-in track can be a dub, so it is withheld there.
     */
    val muxedUrl: String?,
    val subtitles: List<YtDlpPlaybackSubtitle>,
    val isLive: Boolean,
)

/**
 * YouTube clients yt-dlp tries, in order, when the default answer is a bot/login refusal.
 *
 * Embedded/TV clients are first: their requests are judged differently and they are the ones
 * that most often still return formats from a distrusted (VPN/datacenter) exit address without
 * any sign-in. Mobile clients follow; the web clients are last because they are the most likely
 * to demand a proof-of-origin token this app does not have. Every attempt that fails simply
 * moves to the next client, so a client that stops working degrades to a longer wait, not to
 * a broken feature.
 */
/**
 * Playback tries only the strongest clients: a person is staring at a spinner, and each extra
 * client is another bounded wait. Downloads/analysis keep the full list below.
 */
val YOUTUBE_PLAYBACK_CLIENTS: List<String> = listOf("tv_embedded", "tv", "ios", "android_vr")

val YOUTUBE_PLAYER_CLIENTS: List<String> = listOf(
    "tv_embedded",
    "tv",
    "ios",
    "android_vr",
    "mweb",
    "web_safari",
    "android",
    "web",
)

/** True for youtube.com / youtu.be links — the only ones player-client rotation applies to. */
fun isYoutubeUrl(url: String): Boolean {
    val host = Regex("""^https?://([^/?#]+)""", RegexOption.IGNORE_CASE)
        .find(url.trim())?.groupValues?.get(1)?.lowercase() ?: return false
    return host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
}

private val playbackJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** One yt-dlp format, reduced to the fields playback selection needs. */
private data class PlaybackFormat(
    val url: String,
    val ext: String?,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val height: Int?,
    val fps: Double?,
    val bitrateKbps: Double?,
    val language: String?,
    val formatNote: String?,
    val protocol: String?,
    val needsCustomHeaders: Boolean = false,
)

/**
 * Parses `--dump-single-json` output into [YtDlpPlaybackInfo].
 * Throws [YtDlpException] ([YtDlpFailure.NO_VIDEO]) when the answer carries nothing playable,
 * so the caller can move on to the next client instead of showing an empty player.
 */
fun parseYtDlpPlaybackInfo(json: String): YtDlpPlaybackInfo {
    val root = runCatching { playbackJson.parseToJsonElement(json) as? JsonObject }.getOrNull()
        ?: throw YtDlpException(YtDlpFailure.NO_VIDEO, "yt-dlp returned no JSON object")

    val formats = (root["formats"] as? JsonArray)
        ?.mapNotNull { (it as? JsonObject)?.toPlaybackFormat() }
        // Muse 5 (team review): only progressive https formats the player can actually
        // fetch. DASH-segment / m3u8-native entries and formats bound to custom request
        // headers used to reach the player and stall in buffering with no clear error.
        // Live HLS is the one exception, handled by liveVariants via protocol.
        ?.filter { it.isProgressive() || it.isHls() }
        .orEmpty()
        .ifEmpty { listOfNotNull(root.toPlaybackFormat()) }

    val originalLanguage = root.str("language")?.takeIf { it.isNotBlank() }
    // Separate tracks must be progressive files; an HLS audio/video track paired into a
    // merged source stalls. HLS only plays as the live manifest (muxed pool below).
    val audioOnly = formats.filter { it.isProgressive() && it.hasAudio && !it.hasVideo }
    val videoOnly = formats.filter { it.isProgressive() && it.hasVideo && !it.hasAudio }
    val muxed = formats.filter { it.hasVideo && it.hasAudio }
    val bestAudio = bestOriginalAudio(audioOnly, originalLanguage)
    val alternateTracks = hasAlternateAudio(audioOnly, originalLanguage)
    val isLive = root.bool("is_live") == true || root.str("live_status") == "is_live"

    val variants = when {
        isLive -> liveVariants(muxed).ifEmpty { mergedVariants(videoOnly, bestAudio) }
            .ifEmpty { muxedVariants(muxed) }
        else -> mergedVariants(videoOnly, bestAudio).ifEmpty { muxedVariants(muxed) }
    }
    if (variants.isEmpty() && bestAudio == null) {
        throw YtDlpException(YtDlpFailure.NO_VIDEO, "yt-dlp returned no playable formats")
    }

    return YtDlpPlaybackInfo(
        title = root.str("title")?.takeIf { it.isNotBlank() } ?: "",
        channelName = root.str("channel") ?: root.str("uploader") ?: "",
        channelUrl = root.str("channel_url") ?: root.str("uploader_url"),
        thumbnailUrl = root.str("thumbnail"),
        durationSeconds = root.num("duration")?.toLong()?.takeIf { it > 0 },
        description = root.str("description")?.takeIf { it.isNotBlank() },
        viewCount = root.num("view_count")?.toLong()?.takeIf { it >= 0 },
        likeCount = root.num("like_count")?.toLong()?.takeIf { it >= 0 },
        variants = variants,
        audioUrl = bestAudio?.url,
        audioMimeType = bestAudio?.let { audioMimeType(it.ext) },
        muxedUrl = if (alternateTracks) {
            null
        } else {
            muxed.filter { (it.height ?: Int.MAX_VALUE) <= 720 }
                .maxByOrNull { it.height ?: 0 }?.url
                ?: muxed.maxByOrNull { it.height ?: 0 }?.url
        },
        subtitles = parseSubtitles(root),
        isLive = isLive,
    )
}

/**
 * How strongly an audio format looks like the source's original track (0 = certainly original).
 * Mirrors the primary path's ranking so both paths make the same choice for the same video.
 */
internal fun ytDlpOriginalAudioRank(
    language: String?,
    formatNote: String?,
    originalLanguage: String?,
): Int {
    val note = formatNote?.lowercase().orEmpty()
    return when {
        "original" in note -> 0
        language != null && originalLanguage != null &&
            (language.equals(originalLanguage, ignoreCase = true) ||
                language.startsWith("$originalLanguage-", ignoreCase = true) ||
                originalLanguage.startsWith("$language-", ignoreCase = true)) -> 0
        "dubbed" in note || "descriptive" in note || "secondary" in note -> 3
        language != null && originalLanguage != null -> 2
        else -> 1
    }
}

private fun hasAlternateAudio(audioOnly: List<PlaybackFormat>, originalLanguage: String?): Boolean {
    val languages = audioOnly.mapNotNull { it.language?.takeIf(String::isNotBlank) }.toSet()
    if (languages.size > 1) return true
    return audioOnly.any {
        ytDlpOriginalAudioRank(it.language, it.formatNote, originalLanguage) >= 2
    }
}

/**
 * The audio half of a pairing: original language first, bitrate inside that rank, then an
 * M4A/AAC copy of that same track when one exists (every phone decodes AAC; a WebM/Opus
 * original must still beat an M4A dub, so language is decided before container).
 */
private fun bestOriginalAudio(
    audioOnly: List<PlaybackFormat>,
    originalLanguage: String?,
): PlaybackFormat? {
    val chosen = audioOnly.minWithOrNull(
        compareBy<PlaybackFormat> {
            ytDlpOriginalAudioRank(it.language, it.formatNote, originalLanguage)
        }.thenByDescending { it.bitrateKbps ?: 0.0 },
    ) ?: return null
    val sameTrack = audioOnly.filter {
        it.language == chosen.language &&
            ytDlpOriginalAudioRank(it.language, it.formatNote, originalLanguage) ==
            ytDlpOriginalAudioRank(chosen.language, chosen.formatNote, originalLanguage)
    }
    val m4a = sameTrack.filter { it.ext.equals("m4a", ignoreCase = true) }
        .maxByOrNull { it.bitrateKbps ?: 0.0 }
    return m4a ?: chosen
}

/** Video-only heights paired with [bestAudio], best first, one entry per height. */
private fun mergedVariants(
    videoOnly: List<PlaybackFormat>,
    bestAudio: PlaybackFormat?,
): List<YtDlpPlaybackVariant> {
    if (bestAudio == null) return emptyList()
    val byHeight = videoOnly.filter { it.height != null }.groupBy { it.height!! }
    return byHeight.keys.sortedDescending().map { height ->
        val candidates = byHeight.getValue(height)
        // MP4/H.264 first (every phone decodes it), then frame rate, then bitrate.
        val best = candidates.maxWithOrNull(
            compareBy<PlaybackFormat> { if (it.ext.equals("mp4", ignoreCase = true)) 1 else 0 }
                .thenBy { it.fps ?: 0.0 }
                .thenBy { it.bitrateKbps ?: 0.0 },
        )!!
        YtDlpPlaybackVariant(
            videoUrl = best.url,
            audioUrl = bestAudio.url,
            qualityLabel = qualityLabel(height, best.fps),
            heightPx = height,
        )
    }
}

/** Single-file formats, best first, one entry per height. */
private fun muxedVariants(muxed: List<PlaybackFormat>): List<YtDlpPlaybackVariant> {
    val byHeight = muxed.filter { it.height != null }.groupBy { it.height!! }
    val sized = byHeight.keys.sortedDescending().map { height ->
        val best = byHeight.getValue(height)
            .maxWithOrNull(
                compareBy<PlaybackFormat> { if (it.ext.equals("mp4", ignoreCase = true)) 1 else 0 }
                    .thenBy { it.fps ?: 0.0 }
                    .thenBy { it.bitrateKbps ?: 0.0 },
            )!!
        YtDlpPlaybackVariant(best.url, null, qualityLabel(height, best.fps), height)
    }
    if (sized.isNotEmpty()) return sized
    val best = muxed.maxByOrNull { it.bitrateKbps ?: 0.0 } ?: return emptyList()
    return listOf(YtDlpPlaybackVariant(best.url, null, "Auto", null))
}

/** Live broadcasts play their HLS manifest; separate live tracks cannot be merged progressively. */
private fun liveVariants(muxed: List<PlaybackFormat>): List<YtDlpPlaybackVariant> {
    val hls = muxed.filter {
        it.protocol?.contains("m3u8", ignoreCase = true) == true ||
            it.ext.equals("m3u8", ignoreCase = true)
    }
    val best = hls.maxByOrNull { it.height ?: 0 } ?: return emptyList()
    return listOf(YtDlpPlaybackVariant(best.url, null, "Auto", best.height))
}

private fun qualityLabel(height: Int, fps: Double?): String =
    if (fps != null && fps > 30.5) "${height}p${fps.roundToInt()}" else "${height}p"

private fun audioMimeType(ext: String?): String = when (ext?.lowercase()) {
    "webm" -> "audio/webm"
    "opus" -> "audio/opus"
    "mp3" -> "audio/mpeg"
    "ogg" -> "audio/ogg"
    else -> "audio/mp4"
}

/** Manual caption tracks only; automatic captions are a huge translated list the player cannot use well. */
private fun parseSubtitles(root: JsonObject): List<YtDlpPlaybackSubtitle> {
    val subs = root["subtitles"] as? JsonObject ?: return emptyList()
    return subs.entries.mapNotNull { (language, entries) ->
        val list = entries as? JsonArray ?: return@mapNotNull null
        val vtt = list.mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("ext").equals("vtt", ignoreCase = true) && it.str("url") != null }
            ?: return@mapNotNull null
        YtDlpPlaybackSubtitle(
            url = vtt.str("url")!!,
            languageCode = language,
            languageName = vtt.str("name")?.takeIf { it.isNotBlank() } ?: language,
        )
    }.sortedBy { it.languageName.lowercase() }
}

/** Direct https file the player's HTTP stack can fetch as-is. */
private fun PlaybackFormat.isProgressive(): Boolean =
    url.startsWith("https://") &&
        (protocol == null || protocol.equals("https", true) || protocol.equals("http", true)) &&
        !needsCustomHeaders

private fun PlaybackFormat.isHls(): Boolean =
    protocol?.contains("m3u8", ignoreCase = true) == true ||
        ext.equals("m3u8", ignoreCase = true)

private fun JsonObject.toPlaybackFormat(): PlaybackFormat? {
    val url = str("url")?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        ?: return null
    val ext = str("ext")
    if (ext.equals("mhtml", ignoreCase = true)) return null // storyboard thumbnails
    val note = str("format_note")
    if (note?.contains("storyboard", ignoreCase = true) == true) return null
    val vcodec = str("vcodec")
    val acodec = str("acodec")
    val height = num("height")?.toInt()?.takeIf { it > 0 }
    val hasVideo = when (vcodec) {
        null -> height != null
        else -> vcodec != "none"
    }
    val hasAudio = when (acodec) {
        null -> !hasVideo
        else -> acodec != "none"
    }
    if (!hasVideo && !hasAudio) return null
    return PlaybackFormat(
        url = url,
        ext = ext,
        hasVideo = hasVideo,
        hasAudio = hasAudio,
        height = height,
        fps = num("fps"),
        bitrateKbps = num("abr") ?: num("tbr"),
        language = str("language")?.takeIf { it.isNotBlank() },
        formatNote = note,
        protocol = str("protocol"),
        // Headers beyond the ones the player's HTTP stack sends itself mean this URL only
        // works for yt-dlp's own requests; handing it to the player stalls playback.
        needsCustomHeaders = (this["http_headers"] as? JsonObject)?.keys
            ?.map { it.lowercase() }
            ?.any { it !in setOf("user-agent", "accept", "accept-language", "accept-encoding") }
            ?: false,
    )
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.num(key: String): Double? {
    val element: JsonElement = this[key] ?: return null
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return null
    return primitive.doubleOrNull ?: primitive.longOrNull?.toDouble()
}
