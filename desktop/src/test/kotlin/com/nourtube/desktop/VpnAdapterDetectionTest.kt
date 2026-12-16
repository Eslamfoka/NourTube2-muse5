package com.nourtube.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Whether an adapter looks like a VPN tunnel.
 *
 * This decides one thing only: whether a failure message mentions a VPN. Both directions of getting
 * it wrong hurt, which is why the false-positive cases below carry as much weight as the positive
 * ones — the interface's own doc says an unreadable state must read as "no VPN", because a wrongly
 * blamed VPN sends the reader hunting for a setting that isn't on.
 */
class VpnAdapterDetectionTest {

    @Test
    fun `recognises the adapters Windows VPN clients actually install`() {
        val realWorldDisplayNames = listOf(
            "TAP-Windows Adapter V9",
            "TAP-NordVPN Windows Adapter V9",
            "WireGuard Tunnel",
            "Wintun Userspace Tunnel",
            "NordLynx Tunnel",
            "Mullvad",
            "ProtonVPN TUN",
            "ExpressVPN TAP Adapter",
            "Tailscale Tunnel",
            "ZeroTier One",
            "Hamachi Network Interface",
        )

        realWorldDisplayNames.forEach { displayName ->
            assertTrue(displayName, looksLikeVpnAdapter("eth5", displayName))
        }
    }

    @Test
    fun `recognises unix-style tunnel device names`() {
        // The short name is where a Linux or macOS JVM puts the useful string.
        assertTrue(looksLikeVpnAdapter("tun0", null))
        assertTrue(looksLikeVpnAdapter("utun3", null))
        assertTrue(looksLikeVpnAdapter("tun", null))
    }

    @Test
    fun `does not fire on ordinary adapters`() {
        val ordinary = listOf(
            "Intel(R) Wi-Fi 6 AX201 160MHz",
            "Realtek PCIe GbE Family Controller",
            "Bluetooth Device (Personal Area Network)",
            "Hyper-V Virtual Ethernet Adapter",
            "Loopback Pseudo-Interface 1",
        )

        ordinary.forEach { displayName ->
            assertFalse(displayName, looksLikeVpnAdapter("eth0", displayName))
        }
    }

    @Test
    fun `does not treat tun inside another word as a tunnel`() {
        // "tun" as a bare substring matches Tungsten, Fortunet, Neptune and anything else that
        // happens to contain those three letters. Matching it only as a device name or whole word
        // is the difference between a useful hint and a message that blames a VPN at random.
        assertFalse(looksLikeVpnAdapter("eth0", "Tungsten Fabric Adapter"))
        assertFalse(looksLikeVpnAdapter("eth0", "Fortunet Gigabit Controller"))
        assertFalse(looksLikeVpnAdapter("eth0", "Neptune Network Adapter"))
    }

    @Test
    fun `matching is case insensitive`() {
        assertTrue(looksLikeVpnAdapter("ETH5", "TAP-WINDOWS ADAPTER V9"))
        assertTrue(looksLikeVpnAdapter("eth5", "wireguard tunnel"))
    }

    @Test
    fun `both names absent reads as no vpn`() {
        assertFalse(looksLikeVpnAdapter(null, null))
    }
}

/** What [NetworkWatcher] decides on each tick. */
class NetworkChangedTest {

    @Test
    fun `an adapter appearing is a change`() {
        // A VPN connecting adds a tunnel adapter — and invalidates every signed URL already issued.
        assertTrue(networkChanged(setOf("eth0|Intel Wi-Fi"), setOf("eth0|Intel Wi-Fi", "eth5|WireGuard Tunnel")))
    }

    @Test
    fun `an adapter disappearing is a change too`() {
        // A VPN dropping removes one. Same consequence, opposite direction.
        assertTrue(networkChanged(setOf("eth0|Intel Wi-Fi", "eth5|WireGuard Tunnel"), setOf("eth0|Intel Wi-Fi")))
    }

    @Test
    fun `an identical adapter set is not a change`() {
        val adapters = setOf("eth0|Intel Wi-Fi")
        assertFalse(networkChanged(adapters, adapters))
    }

    @Test
    fun `two empty readings are not a change`() {
        // An unreadable adapter list yields an empty set, which must read as "no change" rather
        // than firing an invalidation on every tick.
        assertFalse(networkChanged(emptySet(), emptySet()))
    }
}

/** The one place the shared phone wording is adapted for a machine with no touchscreen. */
class DesktopWordingTest {

    @Test
    fun `tap becomes click`() {
        assertEquals(
            "YouTube didn't answer with the details this time. Click to try again.",
            desktopWording("YouTube didn't answer with the details this time. Tap to try again."),
        )
    }

    @Test
    fun `lower case tap is rewritten too`() {
        assertEquals("please click to retry", desktopWording("please tap to retry"))
    }

    @Test
    fun `a message with no tap is left exactly as it was`() {
        val untouched = "This VPN server is being rejected by YouTube. Try another VPN server/location, or turn off VPN."
        assertEquals(untouched, desktopWording(untouched))
    }
}
