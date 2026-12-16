package com.nourtube.app.iptv

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * Shared catch-up time presets (redesign T7): used by the Nova browse grid's per-channel history
 * menu and the dedicated Catch Up screen (T16). Ported verbatim from the pre-redesign IptvScreen.
 */
/**
 * A catch-up offset. The label is NOT stored here any more: it is a string resource looked up from
 * [offsetMinutes] by `catchupPresetLabelRes` at draw time, so the menu follows the app language.
 */
data class CatchupPreset(val offsetMinutes: Int)

val CATCHUP_PRESETS = listOf(
    CatchupPreset(30),
    CatchupPreset(60),
    CatchupPreset(3 * 60),
    CatchupPreset(6 * 60),
    CatchupPreset(24 * 60),
)

/** Generous fixed playback window so catch-up isn't cut off early (no EPG program-boundary data wired). */
const val CATCHUP_PLAYBACK_DURATION_MINUTES = 120

/** Only offer presets within the channel's actual archive retention window ([IptvChannel.tvArchiveDurationDays]). */
fun catchupPresetsFor(retentionDays: Int): List<CatchupPreset> =
    CATCHUP_PRESETS.filter { it.offsetMinutes <= retentionDays * 24 * 60 }

/**
 * The preset dropdown itself, shared between browse rows and the Catch Up screen. [onPick] receives
 * the computed start time and the fixed playback window.
 */
@Composable
fun CatchupPresetMenu(
    expanded: Boolean,
    retentionDays: Int,
    onDismiss: () -> Unit,
    onPick: (startUnixSeconds: Long, durationMinutes: Int) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        catchupPresetsFor(retentionDays).forEach { preset ->
            DropdownMenuItem(
                text = { Text(stringResource(catchupPresetLabelRes(preset.offsetMinutes))) },
                onClick = {
                    onDismiss()
                    val startUnixSeconds = System.currentTimeMillis() / 1000 - preset.offsetMinutes * 60L
                    // Never request a window past the live edge (review finding: "30 min ago" with
                    // a fixed 120-min window asked the portal for 90 future minutes, which some
                    // panels reject) — the window is capped at "from the offset up to now".
                    onPick(startUnixSeconds, minOf(CATCHUP_PLAYBACK_DURATION_MINUTES, preset.offsetMinutes))
                },
            )
        }
    }
}
