package com.nourtube.app.core.common

/**
 * Whether Android is currently routing this app's traffic through a device-level VPN.
 *
 * **Read-only, by design.** Nothing behind this interface binds a socket, picks a network, sets a
 * proxy, or asks for a non-VPN route. The app must keep following whatever tunnel the user has
 * chosen; leaking around it would be a privacy failure, and the owner asked explicitly that traffic
 * stay inside the VPN. All this answers is *"should the failure message mention a VPN?"* — see
 * [networkFailureMessage], whose advice is only useful when a tunnel is actually up.
 *
 * This is about the **system** VPN (any third-party VPN app, or a platform one), not about
 * NourTube's own browser VPN feature in `com.nourtube.app.vpn`, which is a separate thing and is
 * not consulted here.
 *
 * The interface lives in `:core-common` so `:extractor-impl` and `:player` can depend on it without
 * either depending on `:app`, where the Android implementation lives.
 */
interface VpnState {
    /**
     * `true` when a VPN transport currently carries this app's default network.
     *
     * Implementations must never throw and must default to `false` when the state cannot be read:
     * a wrongly-blamed VPN sends the reader hunting for a setting that isn't on, which is worse
     * than a slightly vaguer message.
     */
    fun isActive(): Boolean
}

/** A [VpnState] that always reports "no VPN" — the default for tests and for pure-JVM callers. */
object NoVpnState : VpnState {
    override fun isActive(): Boolean = false
}
