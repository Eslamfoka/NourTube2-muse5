package com.nourtube.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserShortcutsTest {

    @Test
    fun `faviconUrl builds the favicon-service url from the site host`() {
        assertEquals(
            "https://www.google.com/s2/favicons?domain=www.facebook.com&sz=64",
            faviconUrl("https://www.facebook.com"),
        )
    }

    @Test
    fun `shortcuts are non-empty and all https`() {
        assertTrue(BROWSER_SHORTCUTS.isNotEmpty())
        assertTrue(BROWSER_SHORTCUTS.all { it.url.startsWith("https://") })
    }
}
