package com.nourtube.app.player

/**
 * Local, `:player`-owned option types backing [PlayerSettingsSheet]'s rows (Round 5 Task 8's
 * GreenTuber-style settings sheet). Deliberately separate from `:library-api`'s
 * `PlayerResizeMode`/`HoldSpeed` enums that back the persisted `PlayerPrefs` -- `:player` has no
 * dependency on `:library-api` (the same isolation [PlayerControlsUiState]/
 * [com.nourtube.app.core.model.VideoDetails] already maintain across this same boundary; see their
 * class docs). `PlayerLibraryBridge` (`:app`) maps between the two, by name, entirely outside this
 * module.
 */

/** How the video surface fills its bounds -- maps 1:1 to Media3's `AspectRatioFrameLayout.RESIZE_MODE_*` constants. */
enum class ResizeMode { FIT, FILL, ZOOM }

/** Cycles Fit -> Fill -> Zoom -> Fit -- the "Screen" row is tap-to-cycle, GreenTuber-style, rather than a menu. */
fun ResizeMode.next(): ResizeMode = when (this) {
    ResizeMode.FIT -> ResizeMode.FILL
    ResizeMode.FILL -> ResizeMode.ZOOM
    ResizeMode.ZOOM -> ResizeMode.FIT
}

/** Display label for the "Screen" row's trailing text, e.g. `"Fit"`. */
fun ResizeMode.label(): String = when (this) {
    ResizeMode.FIT -> "Fit"
    ResizeMode.FILL -> "Fill"
    ResizeMode.ZOOM -> "Zoom"
}

/**
 * The "Speed when holding" row's menu options: long-pressing the video surface while playing
 * temporarily jumps to [multiplier], restoring the prior speed on release -- see [PlayerScreen]'s
 * hold-to-fast-forward `pointerInput`. `OFF` disables the gesture entirely ([multiplier] is `null`).
 */
enum class HoldSpeedOption { OFF, X2, X3 }

/** The playback-speed multiplier applied while holding, or `null` when the gesture is off. */
val HoldSpeedOption.multiplier: Float?
    get() = when (this) {
        HoldSpeedOption.OFF -> null
        HoldSpeedOption.X2 -> 2f
        HoldSpeedOption.X3 -> 3f
    }

/** Display label for the "Speed when holding" row/menu, e.g. `"Off"`, `"2x"`, `"3x"` -- reuses [formatSpeedLabel]'s trimming for the non-`OFF` cases. */
fun HoldSpeedOption.label(): String = multiplier?.let(::formatSpeedLabel) ?: "Off"

/**
 * The sleep-timer row's menu options -- Off/15/30/45 minutes. Session-only, unlike every other
 * settings-sheet row: see [PlayerViewModel.selectSleepTimer]'s class doc for why it's never
 * persisted.
 */
enum class SleepTimerOption(val minutes: Int?) {
    OFF(null), MIN_15(15), MIN_30(30), MIN_45(45),
}

/** Display label for the sleep-timer row/menu, e.g. `"Off"`, `"15 min"`. */
fun SleepTimerOption.label(): String = minutes?.let { "$it min" } ?: "Off"

/** The [SleepTimerOption] matching [minutes] (`null` => [SleepTimerOption.OFF]); falls back to [SleepTimerOption.OFF] for an unrecognized value. */
fun sleepTimerOptionForMinutes(minutes: Int?): SleepTimerOption =
    SleepTimerOption.entries.firstOrNull { it.minutes == minutes } ?: SleepTimerOption.OFF
