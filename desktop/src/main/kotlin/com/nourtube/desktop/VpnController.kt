package com.nourtube.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import kotlin.concurrent.thread

/**
 * NourTube's OWN VPN connection state (the app driving `openvpn.exe`).
 *
 * Named `VpnConnectionState`, not `VpnState`, because `com.nourtube.app.core.common.VpnState` is a
 * different thing entirely — the shared read-only "is a tunnel up?" interface used to word failure
 * messages. Two same-named types in one package shadowed each other in confusing ways.
 */
enum class VpnConnectionState { Disconnected, Connecting, Connected, Failed }

/**
 * Drives a Windows OpenVPN client to bring up a tunnel — the desktop counterpart to the phone app's
 * bundled ics-openvpn. It launches the installed `openvpn.exe` with a server's `.ovpn` config and
 * watches its output for the connection state.
 *
 * **Honest requirements** (the same ones any Windows VPN has): OpenVPN must be installed (it ships the
 * TAP/Wintun network driver), and bringing a tunnel up needs administrator rights — so NourTube must
 * be run as administrator. Without either, connecting reports why rather than failing silently. A
 * singleton so the tunnel survives switching tabs.
 */
object VpnController {
    var state by mutableStateOf(VpnConnectionState.Disconnected)
        private set
    var serverLabel by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    private var process: Process? = null

    /** The path to a usable `openvpn.exe`, or null if OpenVPN isn't installed. */
    fun openvpnPath(): String? {
        // Explicit override (a portable OpenVPN, or a non-standard install) wins.
        System.getenv("NOURTUBE_OPENVPN")?.takeIf { File(it).exists() }?.let { return it }
        val candidates = listOf(
            "C:\\Program Files\\OpenVPN\\bin\\openvpn.exe",
            "C:\\Program Files (x86)\\OpenVPN\\bin\\openvpn.exe",
        )
        candidates.firstOrNull { File(it).exists() }?.let { return it }
        return runCatching {
            val p = ProcessBuilder("openvpn", "--version").redirectErrorStream(true).start()
            p.waitFor()
            "openvpn"
        }.getOrNull()
    }

    fun connect(label: String, ovpnConfig: String) {
        disconnect()
        val exe = openvpnPath()
        if (exe == null) {
            state = VpnConnectionState.Failed
            message = "OpenVPN isn't installed. Install it free from openvpn.net, then restart NourTube."
            return
        }
        val configFile = runCatching {
            File.createTempFile("nourtube-", ".ovpn").apply { writeText(ovpnConfig); deleteOnExit() }
        }.getOrNull()
        if (configFile == null) {
            state = VpnConnectionState.Failed
            message = "Couldn't write the VPN config."
            return
        }
        state = VpnConnectionState.Connecting
        serverLabel = label
        message = null
        val proc = runCatching {
            ProcessBuilder(exe, "--config", configFile.absolutePath).redirectErrorStream(true).start()
        }.getOrNull()
        if (proc == null) {
            state = VpnConnectionState.Failed
            message = "Couldn't start OpenVPN. Try running NourTube as administrator."
            return
        }
        process = proc
        thread(isDaemon = true, name = "openvpn-watch") {
            runCatching {
                proc.inputStream.bufferedReader().forEachLine { line ->
                    when {
                        line.contains("Initialization Sequence Completed") -> state = VpnConnectionState.Connected
                        line.contains("AUTH_FAILED", ignoreCase = true) -> message = "Authentication failed."
                        // No network adapter (driver not installed) — the most common real failure.
                        line.contains("tap-windows6 adapters", ignoreCase = true) ||
                            line.contains("There are no TAP", ignoreCase = true) ->
                            message = "The VPN connected but couldn't create a network adapter. Install OpenVPN " +
                                "from openvpn.net (it installs the adapter), then run NourTube as administrator."
                        // Can't reach the OpenVPN service — needs administrator.
                        line.contains("could not talk to service", ignoreCase = true) ->
                            message = "Run NourTube as administrator to let the VPN configure the network."
                    }
                }
            }
            // The reader ends when the process exits.
            when (state) {
                VpnConnectionState.Connected -> state = VpnConnectionState.Disconnected
                VpnConnectionState.Connecting -> {
                    state = VpnConnectionState.Failed
                    if (message == null) message = "Connection failed. On Windows a VPN needs administrator rights — run NourTube as administrator."
                }
                else -> Unit
            }
            process = null
        }
    }

    fun disconnect() {
        process?.destroy()
        process = null
        if (state != VpnConnectionState.Failed) {
            state = VpnConnectionState.Disconnected
        }
        serverLabel = null
    }
}
