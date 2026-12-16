package com.nourtube.app.core.ui.components

/**
 * Formats [totalSeconds] as a zero-padded `mm:ss` label for display next to a video's thumbnail,
 * e.g. in [VideoCard]'s duration badge. Negative values are clamped to zero.
 *
 * A small local equivalent of `:player`'s `ClipTrimming.kt`'s `formatClipTimeLabel(ms: Long)`
 * (same zero-padded `mm:ss` behavior), rather than adding a cross-module dependency on `:player`
 * just for one formatting function -- `:core-ui` has no other reason to depend on `:player`, and
 * [com.nourtube.app.core.model.Video.durationSeconds] is already whole seconds (not
 * milliseconds), so the signature differs slightly too.
 */
fun formatVideoDuration(totalSeconds: Int): String {
    val clamped = totalSeconds.coerceAtLeast(0)
    val minutes = clamped / 60
    val seconds = clamped % 60
    return "%02d:%02d".format(minutes, seconds)
}
