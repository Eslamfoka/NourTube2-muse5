package com.nourtube.app.popup

/**
 * Pure geometry/decision helpers for [PopupPlayerService]'s floating overlay window -- kept free of
 * any `android.*` type so they're unit-testable from a plain JVM test, the same "extract the math,
 * leave the `WindowManager`/`View` glue compile-verified-only" split this codebase already follows
 * for [com.nourtube.app.record.screenRecordingFileName] and its siblings (`ScreenshotSaver`'s/
 * `ClipExporter`'s filename builders, `ClipTrimming`'s range math).
 */

/** The popup window's height for a 16:9 aspect ratio, given its (fixed) [widthPx]. */
fun popupHeightPx(widthPx: Int): Int = widthPx * 9 / 16

/**
 * Clamps a candidate top-left window position ([x], [y]) so a [popupWidth]x[popupHeight] window
 * never ends up positioned off either edge of a [screenWidth]x[screenHeight] screen. A screen
 * smaller than the popup itself (degenerate, but not impossible on a tiny or rotated display) still
 * returns a valid `(0, 0)` rather than a negative range, via [Int.coerceAtLeast] on the upper bound.
 */
fun clampPopupPosition(
    x: Int,
    y: Int,
    popupWidth: Int,
    popupHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): Pair<Int, Int> {
    val maxX = (screenWidth - popupWidth).coerceAtLeast(0)
    val maxY = (screenHeight - popupHeight).coerceAtLeast(0)
    return x.coerceIn(0, maxX) to y.coerceIn(0, maxY)
}

/**
 * The popup's new top-left position after a drag gesture: [initialWindowX]/[initialWindowY] (the
 * window's position when the drag's `ACTION_DOWN` landed) offset by however far the pointer has
 * moved in raw screen coordinates since then ([downRawX]/[downRawY] to [currentRawX]/[currentRawY]),
 * then clamped on-screen via [clampPopupPosition]. Using the *raw* down-to-current delta (rather
 * than accumulating a running total across every `ACTION_MOVE`) avoids drift from clamping: a drag
 * that pushes the window against an edge and keeps going doesn't "wind up" slack that would
 * otherwise cause a jump once the drag later reverses direction.
 */
fun draggedPopupPosition(
    initialWindowX: Int,
    initialWindowY: Int,
    downRawX: Float,
    downRawY: Float,
    currentRawX: Float,
    currentRawY: Float,
    popupWidth: Int,
    popupHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): Pair<Int, Int> {
    val candidateX = initialWindowX + (currentRawX - downRawX).toInt()
    val candidateY = initialWindowY + (currentRawY - downRawY).toInt()
    return clampPopupPosition(candidateX, candidateY, popupWidth, popupHeight, screenWidth, screenHeight)
}

/**
 * Whether [PopupPlayerService.onStartCommand] should actually show the popup window: only when the
 * "draw over other apps" permission is currently granted ([hasOverlayPermission] --
 * `Settings.canDrawOverlays`, checked at the call site since this file stays framework-free) and no
 * popup is already showing or in the process of starting ([alreadyShowing]) -- the double-start
 * guard, mirroring `ScreenRecordService.beginRecording`'s guard against a second concurrent start
 * silently leaking/overwriting the first one's resources.
 */
fun shouldShowPopup(hasOverlayPermission: Boolean, alreadyShowing: Boolean): Boolean =
    hasOverlayPermission && !alreadyShowing

/**
 * Whether `NourTubeScaffold`'s `requestOverlayPermission` (in `NourTubeApp.kt`) should actually
 * call `ActivityResultLauncher.launch(ACTION_MANAGE_OVERLAY_PERMISSION)`: only when the permission
 * isn't already granted ([hasOverlayPermission]) and no request is already in flight from an
 * earlier tap ([isRequestInFlight]) -- guards a rapid repeat tap on the player panel's "Popup"
 * button (or the options sheet's "Start playing in a popup" entry) from firing `launch()` twice
 * back-to-back, which isn't guaranteed safe on `ActivityResultLauncher`. Same guard-flag shape as
 * `ScreenRecordService`'s `isStartingScreenRecord` (screen-capture consent launcher) and
 * `PlayerDownloadBridge.isDownloadingFullVideo` (the "Download full video" button, commit
 * `1eeb9a2`) -- both close the identical rapid-repeat-tap bug class for their own
 * `ActivityResultLauncher`/enqueue call.
 */
fun shouldRequestOverlayPermission(hasOverlayPermission: Boolean, isRequestInFlight: Boolean): Boolean =
    !hasOverlayPermission && !isRequestInFlight

/**
 * Whether [PopupPlayerService] should tear itself down (same clean path as its Close button)
 * because the shared [com.nourtube.app.player.PlayerConnection]'s underlying [PlaybackService]
 * session just died ([isConnected] went `false`) while the popup was showing.
 *
 * Reachable, not hypothetical: [PlaybackService] (`:player`'s `MediaSessionService`) doesn't
 * override `onTaskRemoved()`, so Media3's default `pauseAllPlayersAndStopSelf()` applies if no
 * session is playing when the app's task is swiped from Recents -- e.g. pause via
 * `PlaybackService`'s own media notification (the popup's `PlayerView` has `useController =
 * false`, so that's the only way to pause without hitting the popup's own Close button), then
 * swipe the app off Recents. Without reacting to this, the popup's already-attached `PlayerView`
 * keeps referencing the old, now-dead `MediaController` and freezes silently on its last frame.
 *
 * A trivial negation on its own, but extracted (rather than inlined as `!connected` at the call
 * site) so the actual decision is unit-testable independent of [PopupPlayerService]'s
 * `Service`/`WindowManager` framework glue, the same "extract the decision, compile-verify the
 * glue" split [shouldShowPopup] follows.
 */
fun shouldTearDownOnSessionDisconnect(isConnected: Boolean): Boolean = !isConnected
