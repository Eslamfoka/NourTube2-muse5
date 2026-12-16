package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileBadgeTest {
    @Test
    fun yearAndQuality() {
        assertEquals("26", tileBadgeText("ENGLISH ACTION 2026"))
        assertEquals("CAM", tileBadgeText("CINEMA NOVA - CAM"))
        assertEquals("HEVC+", tileBadgeText("ARABIC MOVIES HEVC+ 720P"))
        assertEquals("25 720P", tileBadgeText("ARABIC MOVIES 2025 720P"))
        assertNull(tileBadgeText("ARABIC COMEDY MOVIES"))
    }

    @Test
    fun classic() {
        assertTrue(isClassicGroup("ARABIC CLASSIC MOVIES"))
        assertFalse(isClassicGroup("ARABIC MOVIES"))
    }
}
