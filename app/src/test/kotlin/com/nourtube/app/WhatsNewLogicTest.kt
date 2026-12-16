package com.nourtube.app

import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsNewLogicTest {
    private fun show(last: Int, cur: Int, items: Boolean = true, welcome: Boolean = false, updated: Boolean = false) =
        shouldShowWhatsNew(last, cur, items, welcome, updated)

    @Test fun `existing user upgrading into the feature sees it once`() {
        assertEquals(true, show(last = 0, cur = 1034, welcome = true))
        assertEquals(true, show(last = 0, cur = 1034, updated = true))
    }

    @Test fun `fresh install sees only the welcome`() {
        assertEquals(false, show(last = 0, cur = 1034, welcome = false, updated = false))
    }

    @Test fun `shows on each later update and not twice`() {
        assertEquals(true, show(last = 1032, cur = 1034))
        assertEquals(false, show(last = 1034, cur = 1034))
    }

    @Test fun `empty list never shows`() {
        assertEquals(false, show(last = 1032, cur = 1034, items = false))
    }
}
