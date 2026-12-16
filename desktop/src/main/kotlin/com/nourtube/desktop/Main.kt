package com.nourtube.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.NativeLibrary
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import java.io.File

/**
 * NourTube Desktop entry point. A Compose Multiplatform (JVM) app — the desktop counterpart to the
 * Android build, sharing its look but running natively on Windows/macOS/Linux. The window title
 * reflects the flavor, exactly like the Android label does.
 */
fun main() {
    // Prefer libVLC bundled inside the app (no VLC install needed); fall back to a system VLC in dev.
    val vlcAvailable = setUpBundledVlc() || runCatching { NativeDiscovery().discover() }.getOrDefault(false)
    application {
        val windowState = rememberWindowState(width = 1100.dp, height = 720.dp)
        // Watch for the network changing under a running player. YouTube signs its stream URLs
        // against the exit address that asked for them, so a VPN connecting or dropping kills every
        // link already handed out; without this the ten-minute cache would keep serving them.
        // Started once for the life of the app.
        LaunchedEffect(Unit) {
            NetworkWatcher.start(this) { YouTube.invalidateAll() }
        }
        // Flip the whole window to OS fullscreen when a video requests it, and back on exit.
        LaunchedEffect(FullscreenController.active) {
            windowState.placement =
                if (FullscreenController.active) WindowPlacement.Fullscreen else WindowPlacement.Floating
        }
        Window(
            onCloseRequest = ::exitApplication,
            title = if (BuildFlavor.isShared) "NourTube" else "NourTube — Personal",
            state = windowState,
        ) {
            NourTubeApp(vlcAvailable = vlcAvailable)
        }
    }
}

/**
 * Point VLCJ at the libVLC bundled with the app (packaged under the resources dir as `vlc/`). On
 * Windows, adding the folder to JNA's search path loads our `libvlc.dll`/`libvlccore.dll`, and VLC
 * finds its `plugins/` alongside the DLL automatically. Returns true if the bundled engine is present.
 */
private fun setUpBundledVlc(): Boolean {
    val resourcesDir = System.getProperty("compose.application.resources.dir") ?: return false
    val vlcDir = File(resourcesDir, "vlc")
    if (!File(vlcDir, "libvlc.dll").exists()) return false
    NativeLibrary.addSearchPath("libvlc", vlcDir.absolutePath)
    NativeLibrary.addSearchPath("libvlccore", vlcDir.absolutePath)
    System.setProperty("jna.library.path", vlcDir.absolutePath)
    System.setProperty("VLC_PLUGIN_PATH", File(vlcDir, "plugins").absolutePath)
    return true
}
