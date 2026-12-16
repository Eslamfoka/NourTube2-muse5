package com.nourtube.app.player

import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack

/** The playback speeds the speed selector menu offers, in display order. */
val PLAYBACK_SPEED_OPTIONS: List<Float> = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

/**
 * State backing [PlayerScreen]'s GreenTuber-style top overlay row: the quality/speed/caption chips
 * plus what the queue/settings icons need to know. Owned by [PlayerViewModel] -- `:player` has no
 * dependency on `:app`, so this (like [com.nourtube.app.core.model.VideoDetails] etc.) is a plain
 * value type, not a shared cross-module sealed UI-state.
 *
 * [selectedSubtitleTrack] is `null` when captions are off (this app's default -- see
 * [PlayerViewModel]'s class doc), matching [PlayerConnection.selectSubtitle]'s `null` = off
 * contract.
 */
data class PlayerControlsUiState(
    val variants: List<StreamVariant> = emptyList(),
    val selectedVariantIndex: Int = 0,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val selectedSubtitleTrack: SubtitleTrack? = null,
    val speed: Float = 1f,
)

/** The currently selected [StreamVariant], or `null` before any options have resolved. */
val PlayerControlsUiState.selectedVariant: StreamVariant?
    get() = variants.getOrNull(selectedVariantIndex)

/**
 * Formats [speed] for the speed chip/menu, e.g. `1f` -> `"1x"`, `1.5f` -> `"1.5x"`,
 * `0.25f` -> `"0.25x"` -- trailing zeroes (and the decimal point itself, for whole numbers) are
 * stripped so `"1x"` never renders as `"1.0x"`.
 */
fun formatSpeedLabel(speed: Float): String {
    val trimmed = if (speed == speed.toLong().toFloat()) {
        speed.toLong().toString()
    } else {
        speed.toString().trimEnd('0').trimEnd('.')
    }
    return "${trimmed}x"
}
