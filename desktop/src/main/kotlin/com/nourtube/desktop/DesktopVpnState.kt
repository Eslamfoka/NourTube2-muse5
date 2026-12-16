package com.nourtube.desktop

import com.nourtube.app.core.common.VpnState
import java.net.NetworkInterface

/**
 * Whether a VPN currently carries this PC's traffic — the desktop half of the phone's
 * `AndroidVpnState`.
 *
 * **Read-only, exactly like the interface it implements.** Nothing here binds a socket, sets a
 * proxy, picks a route, or asks for a non-VPN network. All it answers is *"should the failure
 * message mention a VPN?"*, because [com.nourtube.app.core.common.networkFailureMessage] gives
 * different advice depending on the answer: with a tunnel up, "try another server" is a real
 * remedy; without one, naming a VPN sends the owner hunting for a setting that isn't on.
 *
 * Two sources, either sufficient:
 *
 * 1. [VpnController] — NourTube's own VPN, which drives `openvpn.exe` itself. When the app started
 *    the tunnel it does not need to guess.
 * 2. A scan of the machine's network adapters — an **external** VPN app (the owner runs one; that
 *    is what the whole v1.15.0 round was about), which [VpnController] knows nothing about.
 */
object DesktopVpnState : VpnState {
    override fun isActive(): Boolean =
        VpnController.state == VpnConnectionState.Connected || hasActiveVpnAdapter()

    /**
     * True when at least one live, non-loopback adapter looks like a VPN tunnel.
     *
     * Never throws: enumerating interfaces can fail on a locked-down machine, and the interface
     * contract says an unreadable state must read as "no VPN" — a wrongly-blamed VPN is worse than
     * a slightly vaguer message.
     */
    fun hasActiveVpnAdapter(): Boolean = runCatching {
        NetworkInterface.getNetworkInterfaces()
            ?.toList()
            ?.any { nif ->
                runCatching { nif.isUp && !nif.isLoopback }.getOrDefault(false) &&
                    looksLikeVpnAdapter(nif.name, nif.displayName)
            }
            ?: false
    }.getOrDefault(false)
}

/**
 * Whether an adapter's name or display name looks like a VPN tunnel.
 *
 * Windows reports adapters twice over: [NetworkInterface.getName] is a short synthetic handle
 * (`eth5`, `net12`) that says nothing, while [NetworkInterface.getDisplayName] carries the real
 * product string — "TAP-Windows Adapter V9", "WireGuard Tunnel", "ProtonVPN TUN". The display name
 * is what actually decides this; the short name is still checked because a Linux/macOS JVM puts
 * `tun0`/`utun3` there instead, and this function is the kind of thing that gets reused.
 *
 * Tokens are deliberately specific. A bare `"vpn"` substring is included — it is what most vendors
 * put in the product string — but `"tun"` is not: it would match "**Tun**gsten", "For**tun**et" and
 * any adapter whose vendor name happens to contain those three letters. `tun` is matched only as a
 * whole word or a `tun<digits>` device name.
 */
fun looksLikeVpnAdapter(name: String?, displayName: String?): Boolean {
    val haystacks = listOfNotNull(name, displayName).map { it.lowercase() }
    if (haystacks.isEmpty()) return false
    return haystacks.any { text ->
        VPN_ADAPTER_TOKENS.any { text.contains(it) } || TUN_DEVICE.containsMatchIn(text)
    }
}

/**
 * Substrings observed in the display names of VPN adapters on Windows. Vendor names are listed
 * explicitly because several ship an adapter whose string contains none of the generic tokens —
 * NordVPN's is "NordLynx", Mullvad's is a bare "Mullvad" WireGuard device.
 */
private val VPN_ADAPTER_TOKENS = listOf(
    "vpn", // covers OpenVPN, ProtonVPN, ExpressVPN, "VPN Client", …
    "tap-windows",
    "tap-nordvpn",
    "wireguard",
    "wintun",
    "nordlynx",
    "mullvad",
    "tailscale",
    "zerotier",
    "hamachi",
)

/** `tun`/`utun` as a device name (`tun0`, `utun3`) or a standalone word — never inside another word. */
private val TUN_DEVICE = Regex("""\bu?tun\d*\b""")
