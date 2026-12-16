package com.nourtube.app.library.api

import kotlinx.coroutines.flow.Flow

/** How the video surface fills its bounds -- mirrors Media3's `AspectRatioFrameLayout.RESIZE_MODE_*` constants 1:1. */
enum class PlayerResizeMode { FIT, FILL, ZOOM }

/**
 * "Speed when holding" -- long-pressing the video surface while playing temporarily jumps to this
 * speed, restoring the prior speed on release. `OFF` disables the gesture entirely.
 */
enum class HoldSpeed { OFF, X2, X3 }

/**
 * Persisted player settings (Round 5 Task 8's GreenTuber-style settings sheet): screen resize mode,
 * repeat-current-video, the brightness/zoom gesture toggles, and the long-press "hold speed".
 * [autoQueueEnabled] (Round 5 Task 10) is the GreenTuber-style "Auto-queue" toggle shown on the
 * player info panel's related-videos header: when on and playback ends with the user's play queue
 * empty, the player auto-advances to the top related video instead of just stopping -- see
 * `com.nourtube.app.PlayerLibraryBridge.advanceToNext`'s doc for the full precedence rule (the
 * explicit play queue always wins over this).
 *
 * Deliberately excludes the sleep timer and mute state -- both are session-only by design (see the
 * feature's task doc): a sleep timer that silently survived an app restart, or a video that stayed
 * muted forever after one session, would surprise the user far more than it would help them. Both
 * live entirely in `:player`'s `PlayerViewModel` instead. [autoQueueEnabled] is *not* session-only
 * like those -- GreenTuber's own Auto-queue toggle persists across sessions, and a user who turns
 * it on expects every future video to keep auto-advancing, not just the current one.
 */
data class PlayerPrefs(
    val resizeMode: PlayerResizeMode = PlayerResizeMode.FIT,
    val repeatEnabled: Boolean = false,
    val brightnessGestureEnabled: Boolean = true,
    val zoomGestureEnabled: Boolean = true,
    val holdSpeed: HoldSpeed = HoldSpeed.X3,
    val autoQueueEnabled: Boolean = false,
)

/**
 * Reads/writes [PlayerPrefs] from persistent storage. Lives in `:library-api` (not `:player`) so
 * `:player` stays free of any dependency on `:library-api` -- `:app`'s `PlayerLibraryBridge` is what
 * actually injects this and exposes it to `com.nourtube.app.player.PlayerScreen` as plain
 * values/callbacks, the same isolation already used for watch history/likes/watch-later.
 */
interface PlayerPrefsRepository {
    /** Emits the current [PlayerPrefs] on every change; corrupt/unrecognized stored values fall back to their field's default rather than crashing. */
    val prefs: Flow<PlayerPrefs>

    /** Atomically applies [transform] to the current [PlayerPrefs] and persists the result. */
    suspend fun update(transform: (PlayerPrefs) -> PlayerPrefs)
}
