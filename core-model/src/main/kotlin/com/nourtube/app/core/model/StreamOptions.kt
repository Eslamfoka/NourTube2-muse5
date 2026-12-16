package com.nourtube.app.core.model

/**
 * A single selectable progressive-muxed (video+audio combined in one file) playback quality for a
 * video, as resolved by [com.nourtube.app.extractor.api.StreamResolver.resolveOptions].
 *
 * [qualityLabel] is a short display string (e.g. `"720p"`) suitable for a quality-selector chip.
 * [heightPx] is the stream's real pixel height when the extractor could determine one (e.g. `720`
 * for `"720p"`) -- used to sort/pick variants best-to-worst; `null` only for a variant whose height
 * is unknown, which should never be preferred over one with a known height.
 */
data class StreamVariant(
    val url: String,
    val qualityLabel: String,
    val heightPx: Int?,
)

/**
 * A single selectable caption/subtitle track for a video, as resolved by
 * [com.nourtube.app.extractor.api.StreamResolver.resolveOptions].
 *
 * [languageName] is a human-readable display name (e.g. `"Arabic"`) suitable for a caption-menu
 * entry; [languageCode] is the (BCP-47) language tag used to actually select the track.
 */
data class SubtitleTrack(
    val url: String,
    val languageCode: String,
    val languageName: String,
    val mimeType: String,
)

/**
 * All playback options [com.nourtube.app.extractor.api.StreamResolver.resolveOptions] resolved for
 * one video: every available progressive-muxed quality ([variants], sorted best-to-worst) plus
 * every available caption track ([subtitles], possibly empty -- most videos have none).
 *
 * [defaultVariantIndex] is a valid index into [variants] pointing at the quality playback should
 * start on. A successfully resolved [StreamOptions] always has a non-empty [variants] list -- a
 * video with zero usable progressive streams is a resolution failure
 * ([com.nourtube.app.core.common.AppResult.Failure]), not an empty [variants] list here.
 *
 * [title] and [channelName] carry the video's human-readable title and uploader/channel name,
 * resolved from the very same extraction call [variants]/[subtitles] come from (no extra network
 * fetch). They exist so the player can stamp real metadata onto the Media3 session/notification
 * (title as the notification's title, channel as its subtitle/artist) instead of the raw videoId --
 * see `MediaControllerPlayerConnection.buildMediaItem`. Both default to `""` for the (test/fake)
 * paths that don't supply them; a genuinely blank [title] should fall back to the videoId at the
 * call site so the notification is never empty.
 */
data class StreamOptions(
    val variants: List<StreamVariant>,
    val subtitles: List<SubtitleTrack>,
    val defaultVariantIndex: Int,
    val title: String = "",
    val channelName: String = "",
    /** v1.16.1: the source itself is an audio file (a phone song / voice note) -- open in Music player mode. */
    val isAudioFile: Boolean = false,
)
