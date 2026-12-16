package com.nourtube.desktop

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

/**
 * Headless test of the REAL VPN connect flow: fetch a VPN Gate server, run the app's
 * [VpnController.connect] (which launches openvpn.exe and parses its output), and report the outcome.
 * Point `NOURTUBE_OPENVPN` at an openvpn.exe first. Run: `./gradlew.bat runVpnTest`.
 */
fun main() = runBlocking {
    println("== VPN connect test ==")
    val exe = VpnController.openvpnPath()
    println("openvpn.exe: ${exe ?: "NOT FOUND (set NOURTUBE_OPENVPN)"}")
    if (exe == null) return@runBlocking

    print("fetching a VPN Gate server… ")
    val servers = VpnGate.fetchServers()
    println("${servers.size} servers")
    val server = servers.firstOrNull() ?: run { println("no servers — aborting"); return@runBlocking }
    println("connecting to: ${server.country} · ${server.hostName} (${"%.1f".format(server.speedMbps)} Mbps)")

    VpnController.connect("${server.country} · ${server.hostName}", server.ovpnConfig)

    // Watch the state for up to 40s: Connecting -> Connected, or Failed with a reason.
    repeat(80) {
        when (VpnController.state) {
            VpnConnectionState.Connected -> { println("RESULT: CONNECTED to ${VpnController.serverLabel}"); VpnController.disconnect(); return@runBlocking }
            VpnConnectionState.Failed -> { println("RESULT: FAILED — ${VpnController.message}"); return@runBlocking }
            else -> {}
        }
        delay(500)
    }
    println("RESULT: still ${VpnController.state} after 40s — ${VpnController.message ?: "(no message)"}")
    VpnController.disconnect()
}
