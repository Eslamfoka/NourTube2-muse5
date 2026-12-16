package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvDivisionsTest {

    @Test
    fun `quality suffix strips from the end repeatedly`() {
        assertEquals("BEIN SPORT" to "MINI 512K", splitQualitySuffix("BEIN SPORT MINI 512K"))
        assertEquals("BEIN SPORT" to "PURE 4/8M", splitQualitySuffix("BEIN SPORT PURE 4/8M"))
        assertEquals("BEIN SPORT" to "H265 HD 2M", splitQualitySuffix("BEIN SPORT H265 HD 2M"))
    }

    @Test
    fun `stripping keeps at least one base token and stops at unknown words`() {
        assertEquals("HD" to "", splitQualitySuffix("HD"))
        assertEquals("BEIN SPORT EXTRA" to "", splitQualitySuffix("BEIN SPORT EXTRA"))
        assertEquals("Al Fajer TV" to "HD", splitQualitySuffix("Al Fajer TV HD"))
    }

    @Test
    fun `multi-quality categories merge into one family, low to high`() {
        val rows = listOf(
            IptvSidebarRow("1", "BEIN SPORT MINI 512K", 9),
            IptvSidebarRow("2", "BEIN SPORT LOW 1M", 9),
            IptvSidebarRow("3", "BEIN SPORT SD 2M", 9),
            IptvSidebarRow("4", "BEIN SPORT HQ 4M", 9),
            IptvSidebarRow("5", "BEIN SPORT PURE 4/8M", 9),
            IptvSidebarRow("6", "MBC CHANNELS", 23),
        )
        val entries = groupDivisions(rows)
        assertEquals(2, entries.size)
        val family = entries[0]
        assertTrue(family.isFamily)
        assertEquals("BEIN SPORT", family.title)
        assertEquals(5, family.badgeCount)
        assertEquals(
            listOf("MINI 512K", "LOW 1M", "SD 2M", "HQ 4M", "PURE 4/8M"),
            family.variants.map { qualityVariantLabel(it.name) },
        )
        // Every variant keeps its own portal category id.
        assertEquals(listOf("1", "2", "3", "4", "5"), family.variants.map { it.id })
        assertFalse(entries[1].isFamily)
        assertEquals("MBC CHANNELS", entries[1].title)
        assertEquals(23, entries[1].badgeCount)
    }

    @Test
    fun `single-category base names are not merged and keep their full name`() {
        val rows = listOf(
            IptvSidebarRow("1", "MBC PLUS H265", 6),
            IptvSidebarRow("2", "KUWAIT CHANNELS", 17),
        )
        val entries = groupDivisions(rows)
        assertEquals(2, entries.size)
        assertTrue(entries.none { it.isFamily })
        assertEquals("MBC PLUS H265", entries[0].title)
    }

    @Test
    fun `merging is case-insensitive on the base name`() {
        val rows = listOf(
            IptvSidebarRow("1", "BeIN Sport SD", 9),
            IptvSidebarRow("2", "BEIN SPORT HD", 9),
        )
        val entries = groupDivisions(rows)
        assertEquals(1, entries.size)
        assertTrue(entries[0].isFamily)
        // The display title keeps the first-seen casing.
        assertEquals("BeIN Sport", entries[0].title)
    }
}
