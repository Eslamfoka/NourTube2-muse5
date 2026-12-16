package com.nourtube.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which destinations a child may reach.
 *
 * The rule itself is the phone's `isRouteAllowedInKidsMode`, already covered by the inherited
 * `KidsModeRulesTest`. What is tested here is the desktop's half: that each [Dest] is handed the
 * route name that makes the shared rule reach the right verdict. Getting that mapping wrong would
 * pass every inherited test and still put a browser in front of a child.
 */
class DesktopKidsModeTest {

    @Test
    fun `a child sees YouTube, Library and Downloads`() {
        val allowed = DesktopKidsMode.allowedDestinations(Dest.entries.toList())

        assertTrue(Dest.YouTube in allowed)
        assertTrue(Dest.Library in allowed)
        assertTrue(Dest.Downloads in allowed)
    }

    @Test
    fun `a child does not see the browser, Live TV, TikTok or Settings`() {
        val allowed = DesktopKidsMode.allowedDestinations(Dest.entries.toList())

        // The browser is the one that matters most: it is the open internet with the guard removed.
        assertFalse(Dest.Browser in allowed)
        assertFalse(Dest.LiveTv in allowed)
        assertFalse(Dest.Movies in allowed)
        assertFalse(Dest.Series in allowed)
        assertFalse(Dest.TikTok in allowed)
        assertFalse(Dest.Settings in allowed)
        assertFalse(Dest.Vpn in allowed)
        assertFalse(Dest.QrShare in allowed)
        assertFalse(Dest.Football in allowed)
    }

    @Test
    fun `every destination has a route name, and no two share one`() {
        val names = Dest.entries.map { kidsRouteName(it) }

        // A duplicate would silently give one destination another's verdict.
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.none { it.isBlank() })
    }

    @Test
    fun `the allowed set is a strict subset -- kids mode never adds a destination`() {
        val all = Dest.entries.toList()
        val allowed = DesktopKidsMode.allowedDestinations(all)

        assertTrue(allowed.size < all.size)
        assertTrue(all.containsAll(allowed))
    }

    @Test
    fun `an unknown destination name is refused, so a new tab is closed by default`() {
        // The phone's rule is default-closed and this is the desktop leaning on that: a Dest added
        // later without a deliberate route name cannot quietly become reachable by a child.
        assertFalse(com.nourtube.app.kids.isRouteAllowedInKidsMode("somethingAddedNextRelease"))
    }
}
