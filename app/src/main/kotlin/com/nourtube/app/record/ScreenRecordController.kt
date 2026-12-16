package com.nourtube.app.record

import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide flag reflecting whether [ScreenRecordService] currently has an active screen
 * recording in progress.
 *
 * [ScreenRecordService] runs in a foreground-service lifecycle independent of any Compose
 * screen/ViewModel (recording can keep running after the Player screen is navigated away from),
 * so this `@Singleton` is the shared point both the service (writer, on start/stop/error) and
 * `com.nourtube.app.PlayerLibraryBridge` (reader, exposed to [com.nourtube.app.player.PlayerScreen]
 * as its `isRecording` param) go through — the same decoupling role
 * [com.nourtube.app.player.PlayerConnection] plays between the player UI and
 * [com.nourtube.app.player.PlaybackService].
 */
@Singleton
class ScreenRecordController @Inject constructor() {
    val isRecording = MutableStateFlow(false)

    /**
     * On-screen bounds (absolute display pixels) of the video surface on the player page that is
     * currently visible, or null when no player page is on screen. Published by the player screens
     * via their `onVideoRectChanged` callbacks and read by [ScreenRecordService] when a recording
     * starts (and once per captured frame) so the recording can be cropped to just the playing
     * video instead of mirroring the whole screen, UI included.
     */
    val videoRect = MutableStateFlow<android.graphics.Rect?>(null)
}
