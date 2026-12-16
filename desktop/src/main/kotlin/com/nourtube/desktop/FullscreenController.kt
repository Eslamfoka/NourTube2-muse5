package com.nourtube.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether a video is in fullscreen. Held globally so the control-bar button, the window (which flips
 * to OS fullscreen), the app shell (which hides the top/bottom bars) and the players (which hide side
 * lists) all react to one flag.
 */
object FullscreenController {
    var active by mutableStateOf(false)
        private set

    fun toggle() { active = !active }
    fun exit() { active = false }
}
