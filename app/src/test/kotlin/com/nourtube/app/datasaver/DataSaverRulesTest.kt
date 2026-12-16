package com.nourtube.app.datasaver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Data saver: what the app is allowed to do on a metered connection.
 *
 * The owner watches and downloads on Egyptian mobile data, where a stray 1080p stream or a
 * background download is money. Nothing in the app knew the difference between Wi-Fi and mobile
 * before this, so every rule here is new behaviour and every one of them is a decision the user can
 * turn off.
 *
 * The rules are pure so they can be trusted without a device: "would this have downloaded on mobile
 * data?" is exactly the question that is impossible to answer by hand once it is buried in a worker.
 */
class DataSaverRulesTest {

    // --- downloads ---------------------------------------------------------------------------------

    @Test
    fun `wifi-only downloads are blocked on a metered network`() {
        assertTrue(shouldBlockDownload(isMetered = true, wifiOnlyDownloads = true))
    }

    @Test
    fun `wifi-only downloads are allowed on wifi`() {
        assertFalse(shouldBlockDownload(isMetered = false, wifiOnlyDownloads = true))
    }

    /** With the setting off, nothing changes from how the app behaved before — the safe default. */
    @Test
    fun `downloads are never blocked when the setting is off`() {
        assertFalse(shouldBlockDownload(isMetered = true, wifiOnlyDownloads = false))
        assertFalse(shouldBlockDownload(isMetered = false, wifiOnlyDownloads = false))
    }

    // --- quality cap -------------------------------------------------------------------------------

    /** On Wi-Fi the cap never applies: data saver is about *data*, not about limiting the app. */
    @Test
    fun `no height cap applies on wifi`() {
        assertNull(maxHeightForNetwork(isMetered = false, mobileQuality = MobileQuality.SD_480))
        assertNull(maxHeightForNetwork(isMetered = false, mobileQuality = MobileQuality.LOW_360))
    }

    @Test
    fun `the chosen cap applies on mobile data`() {
        assertEquals(480, maxHeightForNetwork(isMetered = true, mobileQuality = MobileQuality.SD_480))
        assertEquals(360, maxHeightForNetwork(isMetered = true, mobileQuality = MobileQuality.LOW_360))
        assertEquals(720, maxHeightForNetwork(isMetered = true, mobileQuality = MobileQuality.HD_720))
    }

    @Test
    fun `unlimited means no cap even on mobile data`() {
        assertNull(maxHeightForNetwork(isMetered = true, mobileQuality = MobileQuality.UNLIMITED))
    }

    // --- picking a stream --------------------------------------------------------------------------

    private val variants = listOf(240, 360, 480, 720, 1080)

    @Test
    fun `the best variant within the cap is chosen`() {
        assertEquals(480, pickHeightWithinCap(variants, maxHeight = 480))
        assertEquals(360, pickHeightWithinCap(variants, maxHeight = 400))
    }

    @Test
    fun `no cap means the best available`() {
        assertEquals(1080, pickHeightWithinCap(variants, maxHeight = null))
    }

    /**
     * A cap below everything on offer must still play *something*. Returning nothing would turn
     * "save data" into "this video will not open", which is not what the user asked for.
     */
    @Test
    fun `a cap below every variant falls back to the smallest`() {
        assertEquals(240, pickHeightWithinCap(variants, maxHeight = 144))
    }

    @Test
    fun `an empty variant list yields nothing to pick`() {
        assertNull(pickHeightWithinCap(emptyList(), maxHeight = 480))
    }

    /** Heights are not guaranteed sorted or unique coming from an extractor. */
    @Test
    fun `unsorted variants are handled`() {
        assertEquals(480, pickHeightWithinCap(listOf(1080, 240, 480, 360), maxHeight = 500))
    }

    // --- labels -------------------------------------------------------------------------------------

    @Test
    fun `every mobile quality has its own label resource`() {
        // A string resource now, so the picker follows the app language. Same split as
        // `BottomBarTest.every settings section has its own label resource`: the id and its
        // uniqueness here, the translations in `StringResourcesTest`.
        MobileQuality.entries.forEach { assertTrue(it.name, it.labelRes != 0) }
        val ids = MobileQuality.entries.map { it.labelRes }
        assertEquals("two qualities share a label resource", ids.size, ids.distinct().size)
    }
}
