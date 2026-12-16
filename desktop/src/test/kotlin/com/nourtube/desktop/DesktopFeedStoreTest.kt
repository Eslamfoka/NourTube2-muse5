package com.nourtube.desktop

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The feed's on-disk form, and when it is worth refreshing. */
class DesktopFeedStoreTest {

    private fun video(id: String, uploadedAtMillis: Long?) = Video(
        id = id,
        title = "Title $id",
        channelName = "Channel $id",
        thumbnailUrl = "https://example.invalid/$id.jpg",
        durationSeconds = 120,
        channelId = "https://www.youtube.com/channel/UC$id",
        uploadedText = "1 hour ago",
        uploadedAtMillis = uploadedAtMillis,
    )

    @Test
    fun `a round trip keeps the upload time`() {
        val now = 1_700_000_000_000L
        val original = listOf(video("a", now - 1_000), video("b", now - 2_000))

        val restored = parseFeed(encodeFeed(original))

        // The upload time is the load-bearing field: without it every restored video falls straight
        // out of the 24-hour window, which looks exactly like the cache not working at all.
        assertEquals(original.map { it.uploadedAtMillis }, restored.map { it.uploadedAtMillis })
        assertEquals(original.map { it.id }, restored.map { it.id })
        assertEquals(original.map { it.channelId }, restored.map { it.channelId })
        assertEquals(original.map { it.title }, restored.map { it.title })
    }

    @Test
    fun `an unknown upload time survives as unknown rather than becoming zero`() {
        val restored = parseFeed(encodeFeed(listOf(video("a", null))))

        // Zero would mean "1970", which reads as a real, very old timestamp.
        assertNull(restored.single().uploadedAtMillis)
    }

    @Test
    fun `a video with no id is dropped rather than restored blank`() {
        assertTrue(parseFeed("""[{"title":"no id here"}]""").isEmpty())
    }

    @Test
    fun `malformed json yields an empty feed, not an exception`() {
        assertTrue(parseFeed("this is not json").isEmpty())
        assertTrue(parseFeed("").isEmpty())
    }

    @Test
    fun `saving prunes anything outside the cache window`() {
        val now = 1_700_000_000_000L
        val file = File.createTempFile("nourtube-feed-test", ".json").apply { deleteOnExit() }
        val store = DesktopFeedStore(file)
        val old = now - 72L * 60 * 60 * 1000 // 72h — outside the 48h cache window
        store.save(listOf(video("fresh", now - 1_000), video("stale", old)), now)

        val loaded = store.load(now)

        assertEquals(listOf("fresh"), loaded.map { it.id })
    }

    @Test
    fun `a missing file loads as an empty feed`() {
        val missing = File(System.getProperty("java.io.tmpdir"), "nourtube-feed-does-not-exist-${System.nanoTime()}.json")
        assertTrue(DesktopFeedStore(missing).load().isEmpty())
        assertNull(DesktopFeedStore(missing).lastRefreshedAtMillis())
    }
}

/** When a cached feed is old enough to be worth re-fetching 61 channels for. */
class FeedStalenessTest {

    @Test
    fun `a feed that has never been written is stale`() {
        assertTrue(feedIsStale(lastRefreshedAtMillis = null, nowMillis = 1_000L))
    }

    @Test
    fun `a feed refreshed a moment ago is not stale`() {
        val now = 1_700_000_000_000L
        assertFalse(feedIsStale(now - 60_000, now))
    }

    @Test
    fun `a feed older than the window is stale`() {
        val now = 1_700_000_000_000L
        assertTrue(feedIsStale(now - FEED_STALE_AFTER_MS - 1, now))
    }

    @Test
    fun `exactly at the boundary counts as stale`() {
        val now = 1_700_000_000_000L
        assertTrue(feedIsStale(now - FEED_STALE_AFTER_MS, now))
    }
}

/** The watched set that keeps opened videos out of the feed. */
class WatchedStoreTest {

    @Test
    fun `ids round trip`() {
        val file = File.createTempFile("nourtube-watched-test", ".txt").apply { deleteOnExit() }
        val store = WatchedStore(file)
        store.save(setOf("a", "b", "c"))

        assertEquals(setOf("a", "b", "c"), store.load())
    }

    @Test
    fun `a missing file reads as nothing watched`() {
        val missing = File(System.getProperty("java.io.tmpdir"), "nourtube-watched-missing-${System.nanoTime()}.txt")
        assertTrue(WatchedStore(missing).load().isEmpty())
    }

    @Test
    fun `the stored set is capped so it cannot grow forever`() {
        val file = File.createTempFile("nourtube-watched-cap", ".txt").apply { deleteOnExit() }
        val store = WatchedStore(file)
        store.save((1..WatchedStore.MAX_WATCHED_IDS + 500).map { "id$it" }.toSet())

        assertEquals(WatchedStore.MAX_WATCHED_IDS, store.load().size)
    }
}
