package com.nourtube.app.player

import androidx.compose.material.icons.outlined.BrightnessMedium
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.VolumeOff
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.model.SubtitleTrack
import androidx.compose.ui.res.stringResource

/**
 * GreenTuber-style player settings sheet (Round 5 Task 8), opened from [PlayerControlsTopBar]'s
 * gear icon: Screen (resize mode), Captions, Repeat, Timer (sleep timer), Sound (mute), Brightness
 * gesture, Zoom gesture, and Speed when holding.
 *
 * Every row's *value* and *callback* are plain params, not owned here -- [resizeMode]/
 * [repeatEnabled]/[brightnessGestureEnabled]/[zoomGestureEnabled]/[holdSpeed] ultimately persist via
 * `:library-api`'s `PlayerPrefsRepository` through `:app`'s `PlayerLibraryBridge` (`:player` has no
 * dependency on `:library-api`, so this sheet only ever sees the already-resolved plain
 * values/enums -- see [ResizeMode]/[HoldSpeedOption]'s class doc), while [sleepTimerMinutes]/
 * [isMuted] come straight from [PlayerViewModel] (session-only, never persisted).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(
    onDismissRequest: () -> Unit,
    resizeMode: ResizeMode,
    onSelectResizeMode: (ResizeMode) -> Unit,
    subtitles: List<SubtitleTrack>,
    selectedSubtitleTrack: SubtitleTrack?,
    onSelectSubtitle: (SubtitleTrack?) -> Unit,
    repeatEnabled: Boolean,
    onToggleRepeat: () -> Unit,
    sleepTimerMinutes: Int?,
    onSelectSleepTimer: (Int?) -> Unit,
    isMuted: Boolean,
    onToggleMute: () -> Unit,
    brightnessGestureEnabled: Boolean,
    onToggleBrightnessGesture: () -> Unit,
    zoomGestureEnabled: Boolean,
    onToggleZoomGesture: () -> Unit,
    holdSpeed: HoldSpeedOption,
    onSelectHoldSpeed: (HoldSpeedOption) -> Unit,
    variants: List<com.nourtube.app.core.model.StreamVariant> = emptyList(),
    selectedVariantIndex: Int = 0,
    onSelectVariant: (Int) -> Unit = {},
    speed: Float = 1f,
    onSelectSpeed: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState, modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                text = stringResource(R.string.player_settings_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            if (variants.isNotEmpty()) {
                var qExpanded by remember { mutableStateOf(false) }
                SettingsListItem(
                    icon = Icons.Outlined.AspectRatio,
                    label = stringResource(R.string.player_settings_quality),
                    onClick = { qExpanded = true },
                    trailingContent = {
                        Text(
                            variants.getOrNull(selectedVariantIndex)?.qualityLabel ?: "",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        DropdownMenu(expanded = qExpanded, onDismissRequest = { qExpanded = false }) {
                            variants.forEachIndexed { index, v ->
                                DropdownMenuItem(
                                    text = { Text(v.qualityLabel) },
                                    leadingIcon = if (index == selectedVariantIndex) {
                                        { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onSelectVariant(index)
                                        qExpanded = false
                                    },
                                )
                            }
                        }
                    },
                )
            }
            run {
                var sExpanded by remember { mutableStateOf(false) }
                SettingsListItem(
                    icon = Icons.Outlined.FastForward,
                    label = stringResource(R.string.player_settings_speed),
                    onClick = { sExpanded = true },
                    trailingContent = {
                        Text(formatSpeedLabel(speed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        DropdownMenu(expanded = sExpanded, onDismissRequest = { sExpanded = false }) {
                            PLAYBACK_SPEED_OPTIONS.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(formatSpeedLabel(option)) },
                                    leadingIcon = if (option == speed) {
                                        { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onSelectSpeed(option)
                                        sExpanded = false
                                    },
                                )
                            }
                        }
                    },
                )
            }

            // Tap-to-cycle (Fit -> Fill -> Zoom -> Fit), GreenTuber-style -- unlike every other
            // selectable row below, this one has no menu of its own.
            SettingsListItem(
                icon = Icons.Outlined.AspectRatio,
                label = stringResource(R.string.player_settings_screen),
                onClick = { onSelectResizeMode(resizeMode.next()) },
                trailingText = resizeMode.label(),
            )

            CaptionsSettingsRow(
                subtitles = subtitles,
                selected = selectedSubtitleTrack,
                onSelect = onSelectSubtitle,
            )

            SettingsSwitchRow(
                icon = Icons.Outlined.Repeat,
                label = stringResource(R.string.player_settings_repeat),
                checked = repeatEnabled,
                onToggle = onToggleRepeat,
            )

            SleepTimerSettingsRow(selectedMinutes = sleepTimerMinutes, onSelect = onSelectSleepTimer)

            SettingsSwitchRow(
                icon = if (isMuted) Icons.Outlined.VolumeOff else Icons.Outlined.VolumeUp,
                label = stringResource(R.string.player_settings_sound),
                checked = !isMuted,
                onToggle = onToggleMute,
            )

            SettingsSwitchRow(
                icon = Icons.Outlined.BrightnessMedium,
                label = stringResource(R.string.player_settings_brightness_gesture),
                checked = brightnessGestureEnabled,
                onToggle = onToggleBrightnessGesture,
            )

            SettingsSwitchRow(
                icon = Icons.Outlined.ZoomIn,
                label = stringResource(R.string.player_settings_zoom_gesture),
                checked = zoomGestureEnabled,
                onToggle = onToggleZoomGesture,
            )

            HoldSpeedSettingsRow(selected = holdSpeed, onSelect = onSelectHoldSpeed)
        }
    }
}

/** A single settings row: leading icon, label, and a trailing value/control -- the shared idiom every row below builds on, mirroring [AccountSheet][com.nourtube.app.AccountSheet]'s `ListItem` + `clickable` sheet-row idiom. */
@Composable
private fun SettingsListItem(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailingText: String? = null,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = when {
            trailingContent != null -> trailingContent
            trailingText != null -> {
                { Text(trailingText, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            else -> null
        },
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
    )
}

/** A boolean settings row rendered as a [Switch] -- Repeat/Sound/Brightness gesture/Zoom gesture all share this. */
@Composable
private fun SettingsSwitchRow(icon: ImageVector, label: String, checked: Boolean, onToggle: () -> Unit) {
    SettingsListItem(
        icon = icon,
        label = label,
        onClick = onToggle,
        trailingContent = { Switch(checked = checked, onCheckedChange = { onToggle() }) },
    )
}

/**
 * The "Captions" row: opens the same Off/language menu [PlayerControlsTopBar]'s `CaptionChip`
 * offers, sharing its item list via [SubtitleMenuItems] so both entry points select captions
 * through identical behavior.
 */
@Composable
private fun CaptionsSettingsRow(
    subtitles: List<SubtitleTrack>,
    selected: SubtitleTrack?,
    onSelect: (SubtitleTrack?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    SettingsListItem(
        icon = Icons.Outlined.ClosedCaption,
        label = stringResource(R.string.player_settings_captions),
        onClick = { expanded = true },
        trailingContent = {
            Text(
                selected?.languageName ?: stringResource(R.string.player_off),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                SubtitleMenuItems(subtitles = subtitles, selected = selected, onSelect = onSelect) { expanded = false }
            }
        },
    )
}

/** The "Timer" row: Off/15/30/45-minute menu, showing [SleepTimerOption.label] as the current selection. */
@Composable
private fun SleepTimerSettingsRow(selectedMinutes: Int?, onSelect: (Int?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectedOption = sleepTimerOptionForMinutes(selectedMinutes)
    SettingsListItem(
        icon = Icons.Outlined.Timer,
        label = stringResource(R.string.player_settings_timer),
        onClick = { expanded = true },
        trailingContent = {
            Text(selectedOption.label(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                SleepTimerOption.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label()) },
                        leadingIcon = if (option == selectedOption) {
                            { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                        } else {
                            null
                        },
                        onClick = {
                            onSelect(option.minutes)
                            expanded = false
                        },
                    )
                }
            }
        },
    )
}

/** The "Speed when holding" row: Off/2x/3x menu, showing [HoldSpeedOption.label] as the current selection. */
@Composable
private fun HoldSpeedSettingsRow(selected: HoldSpeedOption, onSelect: (HoldSpeedOption) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    SettingsListItem(
        icon = Icons.Outlined.FastForward,
        label = stringResource(R.string.player_settings_hold_speed),
        onClick = { expanded = true },
        trailingContent = {
            Text(selected.label(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                HoldSpeedOption.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label()) },
                        leadingIcon = if (option == selected) {
                            { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                        } else {
                            null
                        },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        },
    )
}
