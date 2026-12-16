package com.nourtube.app.player

import androidx.media3.common.MimeTypes

/**
 * Maps a NewPipeExtractor-derived subtitle MIME type
 * ([com.nourtube.app.core.model.SubtitleTrack.mimeType], e.g. `"text/vtt"`,
 * `"application/ttml+xml"`, `"text/srt"`) to the exact MIME string Media3's subtitle decoders
 * recognize ([MimeTypes]).
 *
 * Only SRT needs remapping: NewPipeExtractor's `MediaFormat.SRT.getMimeType()` reports
 * `"text/srt"`, while Media3 expects [MimeTypes.APPLICATION_SUBRIP]
 * (`"application/x-subrip"`) -- VTT and TTML already match Media3's constants byte-for-byte
 * (verified against the NewPipeExtractor v0.26.3 jar; see the Round 5 Task 7 report). Falls back
 * to [MimeTypes.TEXT_VTT] for anything else (blank, or a format this app hasn't seen from
 * YouTube's caption endpoint), since VTT is overwhelmingly what YouTube actually serves.
 */
fun toMedia3SubtitleMimeType(mimeType: String): String = when (mimeType) {
    "text/srt" -> MimeTypes.APPLICATION_SUBRIP
    "application/ttml+xml" -> MimeTypes.APPLICATION_TTML
    else -> MimeTypes.TEXT_VTT
}
