package com.nourtube.app.links

import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.tiktok.TikTokVideo
import com.nourtube.app.tiktok.encodeTikTokVideos
import com.nourtube.app.tiktok.parseTikTokVideos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Links & Shared model (v1.11.8). `toVideo` is the single conversion that lets external media
 * reuse the shared player, the queue, watch history, watched state and the downloader instead of
 * growing parallel copies of each -- so its id contract is worth pinning hard.
 */
class SharedMediaTest {

    private fun item(
        id: String = "123",
        author: String = "someone",
        description: String = "A clip",
        playUrl: String = "https://cdn.example/signed.mp4",
        sourceUrl: String? = null,
        durationSeconds: Int? = null,
        importedAtMillis: Long = 0L,
    ) = TikTokVideo(
        id = id,
        description = description,
        author = author,
        playUrl = playUrl,
        coverUrl = "https://cdn.example/cover.jpg",
        sourceUrl = sourceUrl,
        durationSeconds = durationSeconds,
        importedAtMillis = importedAtMillis,
    )

    // --- mediaSourceFor ---------------------------------------------------------------------

    @Test
    fun `tiktok hosts are recognised, including the short link domains`() {
        assertEquals(MediaSource.TikTok, mediaSourceFor("https://www.tiktok.com/@a/video/1"))
        assertEquals(MediaSource.TikTok, mediaSourceFor("https://vm.tiktok.com/ZMabc/"))
        assertEquals(MediaSource.TikTok, mediaSourceFor("https://vt.tiktok.com/ZSxyz/"))
    }

    @Test
    fun `facebook and instagram hosts are recognised`() {
        assertEquals(MediaSource.Facebook, mediaSourceFor("https://www.facebook.com/watch/?v=1"))
        assertEquals(MediaSource.Facebook, mediaSourceFor("https://fb.watch/abc/"))
        assertEquals(MediaSource.Instagram, mediaSourceFor("https://www.instagram.com/reel/xyz/"))
    }

    @Test
    fun `x and twitter both map to X`() {
        assertEquals(MediaSource.Twitter, mediaSourceFor("https://x.com/a/status/1"))
        assertEquals(MediaSource.Twitter, mediaSourceFor("https://twitter.com/a/status/1"))
    }

    @Test
    fun `an unrecognised public site is a plain Link, not an error`() {
        assertEquals(MediaSource.Link, mediaSourceFor("https://example.com/watch/1"))
    }

    @Test
    fun `a host is not matched from a query parameter`() {
        // `contains("tiktok.com")` would misfile this; host matching does not.
        assertEquals(MediaSource.Link, mediaSourceFor("https://example.com/go?next=tiktok.com"))
    }

    @Test
    fun `local device media is recognised from its uri scheme`() {
        assertEquals(MediaSource.Local, mediaSourceFor("content://media/external/video/media/42"))
        assertEquals(MediaSource.Local, mediaSourceFor("file:///storage/emulated/0/WhatsApp/x.mp4"))
    }

    @Test
    fun `a malformed url does not throw`() {
        assertEquals(MediaSource.Link, mediaSourceFor("not a url at all"))
    }

    // --- toVideo ----------------------------------------------------------------------------

    @Test
    fun `the id is stable across conversions`() {
        val video = item()

        assertEquals(video.toVideo().id, video.toVideo().id)
    }

    @Test
    fun `the id is derived from the page url, NOT the expiring media url`() {
        // The whole reason a saved link still works next week.
        val first = item(playUrl = "https://cdn.example/signed-monday.mp4")
        val second = item(playUrl = "https://cdn.example/signed-friday.mp4")

        assertEquals(first.toVideo().id, second.toVideo().id)
    }

    @Test
    fun `the id matches what the registry would issue for the same page`() {
        val video = item(sourceUrl = "https://fb.watch/abc/")

        assertEquals(ExternalVideoRegistry.idFor("https://fb.watch/abc/"), video.toVideo().id)
    }

    @Test
    fun `different links get different ids`() {
        val a = item(sourceUrl = "https://fb.watch/aaa/")
        val b = item(sourceUrl = "https://fb.watch/bbb/")

        assertTrue(a.toVideo().id != b.toVideo().id)
    }

    @Test
    fun `a blank description falls back to the source name rather than an empty title`() {
        val video = item(description = "", sourceUrl = "https://www.instagram.com/reel/x/")

        assertEquals("Instagram video", video.toVideo().title)
    }

    @Test
    fun `the author becomes the channel line, falling back to the source`() {
        assertEquals("@someone", item().toVideo().channelName)
        assertEquals(
            "Facebook",
            item(author = "", sourceUrl = "https://fb.watch/abc/").toVideo().channelName,
        )
    }

    @Test
    fun `a known duration carries through`() {
        assertEquals(34, item(durationSeconds = 34).toVideo().durationSeconds)
        assertEquals(0, item(durationSeconds = null).toVideo().durationSeconds)
    }

    // --- persistence back-compat ------------------------------------------------------------

    @Test
    fun `the new fields survive a save and reload`() {
        val original = item(durationSeconds = 34, importedAtMillis = 1_700_000_000_000L)

        val reloaded = parseTikTokVideos(encodeTikTokVideos(listOf(original))).single()

        assertEquals(34, reloaded.durationSeconds)
        assertEquals(1_700_000_000_000L, reloaded.importedAtMillis)
    }

    @Test
    fun `an entry written by an older build still decodes`() {
        // An existing user's saved Reels list must not vanish on upgrade.
        val legacy = """[{"id":"1","desc":"Old","author":"a","playUrl":"https://cdn/x.mp4"}]"""

        val decoded = parseTikTokVideos(legacy).single()

        assertEquals("Old", decoded.description)
        assertEquals(null, decoded.durationSeconds)
        assertEquals(0L, decoded.importedAtMillis)
    }
}
