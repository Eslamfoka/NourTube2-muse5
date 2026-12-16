package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IptvProfileNameTest {

    @Test
    fun `a google address becomes a readable name`() {
        assertEquals("Eslam Kwit22", prettifyEmailLocalPart("eslam.kwit22@gmail.com"))
        assertEquals("Ahmed", prettifyEmailLocalPart("ahmed@gmail.com"))
    }

    @Test
    fun `every separator is handled, not just the dot`() {
        assertEquals("Abd Elrahman", prettifyEmailLocalPart("abd_elrahman@gmail.com"))
        assertEquals("Mo Salah", prettifyEmailLocalPart("mo-salah@x.com"))
        assertEquals("User Tag", prettifyEmailLocalPart("user+tag@x.com"))
    }

    @Test
    fun `nothing usable gives nothing, rather than an empty greeting`() {
        assertNull(prettifyEmailLocalPart("@gmail.com"))
        assertNull(prettifyEmailLocalPart(""))
        assertNull(prettifyEmailLocalPart("...@x.com"))
    }
}
