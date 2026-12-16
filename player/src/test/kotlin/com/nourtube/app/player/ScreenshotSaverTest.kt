package com.nourtube.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenshotSaverTest {

    @Test
    fun `combines title and timestamp with a jpg extension`() {
        val result = screenshotFileName("big-buck-bunny", 1_700_000_000_000L)

        assertEquals("big-buck-bunny_1700000000000.jpg", result)
    }

    @Test
    fun `strips characters invalid in filenames`() {
        val result = screenshotFileName("""My*Video?"<Title>|Part\1/2""", 42L)

        assertEquals("My_Video___Title__Part_1_2_42.jpg", result)
    }

    @Test
    fun `trims surrounding whitespace before sanitizing`() {
        val result = screenshotFileName("  Spaced Title  ", 5L)

        assertEquals("Spaced Title_5.jpg", result)
    }

    @Test
    fun `falls back to a default name when the title is blank`() {
        val result = screenshotFileName("   ", 123L)

        assertEquals("screenshot_123.jpg", result)
    }

    @Test
    fun `falls back to a default name when the title is empty`() {
        val result = screenshotFileName("", 999L)

        assertEquals("screenshot_999.jpg", result)
    }

    @Test
    fun `truncates pathologically long titles to 200 characters`() {
        val longTitle = "a".repeat(500)

        val result = screenshotFileName(longTitle, 123L)

        assertEquals("a".repeat(200) + "_123.jpg", result)
    }

    @Test
    fun `does not truncate titles at or under the length cap`() {
        val title = "a".repeat(200)

        val result = screenshotFileName(title, 456L)

        assertEquals("${title}_456.jpg", result)
    }

    @Test
    fun `preserves unicode characters in the title`() {
        val result = screenshotFileName("日本語タイトル 🎬", 7L)

        assertEquals("日本語タイトル 🎬_7.jpg", result)
    }
}
