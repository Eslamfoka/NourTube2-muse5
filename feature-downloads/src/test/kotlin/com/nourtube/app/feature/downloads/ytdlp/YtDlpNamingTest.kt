package com.nourtube.app.feature.downloads.ytdlp

import com.nourtube.app.ytdlp.YtDlpFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YtDlpNamingTest {

    @Test
    fun `file names are sanitized and keep the real extension`() {
        assertEquals("a_b_c.mp3", ytDlpFileName("a/b:c", "mp3"))
        assertEquals("download.mp4", ytDlpFileName("  ", ""))
        assertEquals(200 + 4, ytDlpFileName("x".repeat(500), "mp4").length)
    }

    @Test
    fun `mime follows the extension`() {
        assertEquals("video/mp4", mimeForExtension("MP4"))
        assertEquals("audio/mpeg", mimeForExtension("mp3"))
        assertEquals("video/webm", mimeForExtension("webm"))
        assertEquals("application/octet-stream", mimeForExtension("xyz"))
    }

    @Test
    fun `sizes read naturally and unknown stays unknown`() {
        assertNull(formatBytes(null))
        assertNull(formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.5 MB", formatBytes(1_572_864))
        assertEquals("2.0 GB", formatBytes(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun `failure names round-trip through worker output`() {
        YtDlpFailure.entries.forEach { assertEquals(it, ytDlpFailureOrNull(it.name)) }
        assertNull(ytDlpFailureOrNull("NOPE"))
        assertNull(ytDlpFailureOrNull(null))
    }

    @Test
    fun `links are pulled out of share text without trailing punctuation`() {
        assertEquals("https://x.com/a/status/1", extractFirstUrl("see https://x.com/a/status/1."))
        assertEquals("http://a.b/c?d=1&e=2", extractFirstUrl("(http://a.b/c?d=1&e=2)"))
        assertNull(extractFirstUrl("no link here"))
    }
}
