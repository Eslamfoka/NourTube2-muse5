package com.nourtube.app.feature.downloads.ytdlp

/**
 * Starts and stops the floating download bubble. The service lives in :app (next to the popup
 * player, which uses the same overlay permission), so this module only sees the interface.
 */
interface FloatingBubbleControl {
    /** Whether the app may draw over other apps ("Display over other apps"). */
    fun canDrawOverlays(): Boolean
    fun start()
    fun stop()
}
