package com.nourtube.app.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kids mode: which parts of the app a child can reach, and how a parent gets back out.
 *
 * The owner hands NourTube to family and friends through the shared and plus builds. Kids mode is
 * the "give the phone to a child" state: the browser and Live TV are gone, and leaving needs the
 * parent's PIN.
 *
 * ## What this is, and is not
 *
 * It is a **local convenience lock**, not a security boundary, and the code says so rather than
 * implying otherwise. The PIN is stored hashed so it is not sitting in plain text in preferences,
 * but anyone who can reinstall the app or clear its data can leave kids mode. Pretending otherwise
 * would be the dishonest part; a parent should know what they are relying on.
 */
class KidsModeRulesTest {

    // --- what is reachable -------------------------------------------------------------------------

    /** The browser is the whole open internet — the first thing that must go. */
    @Test
    fun `the browser is blocked in kids mode`() {
        assertFalse(isRouteAllowedInKidsMode("browser"))
    }

    /** Live TV carries adult categories from the provider, which cannot be filtered reliably. */
    @Test
    fun `live tv is blocked in kids mode`() {
        assertFalse(isRouteAllowedInKidsMode("iptv"))
        assertFalse(isRouteAllowedInKidsMode("iptvLive"))
        assertFalse(isRouteAllowedInKidsMode("iptvBrowse/live"))
    }

    /** Links & Shared holds whatever an adult pasted, so it is not a child's shelf. */
    @Test
    fun `links and shared is blocked in kids mode`() {
        assertFalse(isRouteAllowedInKidsMode("links"))
    }

    /** Settings must be unreachable, or the child can simply switch kids mode off. */
    @Test
    fun `settings and services are blocked in kids mode`() {
        assertFalse(isRouteAllowedInKidsMode("settings"))
        assertFalse(isRouteAllowedInKidsMode("services"))
        assertFalse(isRouteAllowedInKidsMode("settingsSection/Appearance"))
    }

    @Test
    fun `home subscriptions library and the player stay available`() {
        assertTrue(isRouteAllowedInKidsMode("home"))
        assertTrue(isRouteAllowedInKidsMode("subscriptions"))
        assertTrue(isRouteAllowedInKidsMode("library"))
        assertTrue(isRouteAllowedInKidsMode("player/abc123"))
    }

    /**
     * An unknown route defaults to **blocked**. A screen added later must be reviewed before a child
     * can reach it; defaulting the other way would silently open every future feature.
     */
    @Test
    fun `an unknown route is blocked by default`() {
        assertFalse(isRouteAllowedInKidsMode("someFutureScreen"))
        assertFalse(isRouteAllowedInKidsMode(""))
    }

    @Test
    fun `the kids bottom bar shows only the allowed tabs`() {
        val tabs = kidsModeTabs(listOf("home", "tiktok", "subscriptions", "library", "browser", "iptv", "services"))
        assertEquals(listOf("home", "subscriptions", "library"), tabs)
    }

    // --- the PIN -----------------------------------------------------------------------------------

    @Test
    fun `the correct pin unlocks`() {
        val stored = hashKidsPin("1234")
        assertTrue(verifyKidsPin("1234", stored))
    }

    @Test
    fun `a wrong pin does not unlock`() {
        val stored = hashKidsPin("1234")
        assertFalse(verifyKidsPin("9999", stored))
        assertFalse(verifyKidsPin("", stored))
        assertFalse(verifyKidsPin("12345", stored))
    }

    /** The PIN must not be recoverable by reading preferences. */
    @Test
    fun `the stored form is not the pin itself`() {
        val stored = hashKidsPin("1234")
        assertNotEquals("1234", stored)
        assertFalse(stored.contains("1234"))
        assertTrue(stored.isNotBlank())
    }

    /** Same PIN, same hash — otherwise a parent could never unlock what they set. */
    @Test
    fun `hashing is deterministic`() {
        assertEquals(hashKidsPin("4321"), hashKidsPin("4321"))
        assertNotEquals(hashKidsPin("4321"), hashKidsPin("1234"))
    }

    /** With no PIN ever set, nothing can unlock — the caller must handle "not configured". */
    @Test
    fun `no stored pin never verifies`() {
        assertFalse(verifyKidsPin("1234", null))
        assertFalse(verifyKidsPin("1234", ""))
    }

    @Test
    fun `a pin must be four to eight digits`() {
        assertTrue(isValidKidsPin("1234"))
        assertTrue(isValidKidsPin("12345678"))
        assertFalse(isValidKidsPin("123"))
        assertFalse(isValidKidsPin("123456789"))
        assertFalse(isValidKidsPin("12a4"))
        assertFalse(isValidKidsPin(""))
    }
}
