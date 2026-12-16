package com.nourtube.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanProviderNameTest {

    @Test
    fun `owner example loses every tech tag but keeps the name`() {
        assertEquals("BEIN SPORT 2", cleanProviderName("BEIN+SPORT+2+H265+POWER+8M"))
    }

    @Test
    fun `owner build-1050 strings - spaced tags drop too`() {
        // Exact strings from the owner's Live list screenshot (Dec 3, build 1050).
        assertEquals("BEIN SPORT 2", cleanProviderName("BEIN SPORT 2 H265 POWER 8M"))
        assertEquals("BEIN SPORT 3", cleanProviderName("BEIN SPORT 3 H265 POWER 8M"))
        assertEquals("BEIN SPORT", cleanProviderName("BEIN SPORT POWER 8M"))
    }

    @Test
    fun `clean names pass through untouched`() {
        assertEquals("Al Jazeera", cleanProviderName("Al Jazeera"))
        assertEquals("MBC 1", cleanProviderName("MBC 1"))
    }

    @Test
    fun `resolution and fps tokens drop`() {
        assertEquals("OSN Movies", cleanProviderName("OSN+Movies+4K+50FPS"))
        assertEquals("beIN Sports", cleanProviderName("beIN Sports 1080p"))
    }

    @Test
    fun `a name that is nothing but tags falls back to the original`() {
        assertEquals("HD+VIP", cleanProviderName("HD+VIP"))
    }

    @Test
    fun `blank stays blank`() {
        assertEquals("", cleanProviderName(""))
    }
}
