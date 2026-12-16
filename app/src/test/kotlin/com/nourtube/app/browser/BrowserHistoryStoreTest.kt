package com.nourtube.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserHistoryStoreTest {

    @Test
    fun `encode then decode round-trips entries in order`() {
        val entries = listOf(
            BrowserHistoryEntry("https://a.com", "Site A"),
            BrowserHistoryEntry("https://b.com/watch?v=1", "B Title with spaces"),
        )
        assertEquals(entries, decodeHistory(encodeHistory(entries)))
    }

    @Test
    fun `decode handles null, blank, and a missing title`() {
        assertEquals(emptyList<BrowserHistoryEntry>(), decodeHistory(null))
        assertEquals(emptyList<BrowserHistoryEntry>(), decodeHistory(""))
        assertEquals(
            listOf(BrowserHistoryEntry("https://a.com", "https://a.com")),
            decodeHistory("https://a.com"),
        )
    }
}
