package com.nourtube.app.feature.downloads

import com.nourtube.app.feature.downloads.ytdlp.LinkJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadControlCardTest {
    private fun job(key: String, url: String, saved: String? = null) = LinkJob(key, url, "t", "f", false, null, null, "w$key", savedUri = saved)

    @Test
    fun `the page finds its own download, preferring an unfinished one`() {
        val jobs = listOf(job("1", "http://p/movie/1.mkv", saved = "content://a"), job("2", "http://p/movie/1.mkv"), job("3", "http://p/movie/2.mkv"))
        assertEquals("2", pickJobFor(jobs, "http://p/movie/1.mkv")?.key)
        assertEquals("3", pickJobFor(jobs, "http://p/movie/2.mkv")?.key)
        assertNull(pickJobFor(jobs, "http://p/movie/9.mkv"))
    }

    @Test
    fun `a finished download still shows when nothing else is running`() {
        assertEquals("1", pickJobFor(listOf(job("1", "u", saved = "content://a")), "u")?.key)
    }
}
