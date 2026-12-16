package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The v1.11.8 subscriptions feed: everything the user's channels published in the last 48 hours,
 * with no per-channel or overall cap, ordered by the user's own channel ordering.
 *
 * This replaces an assembly that took 3 videos per channel and 50 overall. Those caps are the
 * reason the owner could not see everything their channels posted, so the tests that matter most
 * here are the ones proving nothing is being silently dropped.
 */
class SubscriptionsFeedAssemblyTest {

    private val now = 1_700_000_000_000L
    private val hour = 60L * 60L * 1000L

    private fun video(
        id: String,
        channelId: String? = "https://www.youtube.com/channel/UCa",
        uploadedAtMillis: Long? = now - hour,
    ) = Video(
        id = id,
        title = "Title $id",
        channelName = "Channel",
        thumbnailUrl = "https://example.com/$id.jpg",
        durationSeconds = 120,
        channelId = channelId,
        uploadedAtMillis = uploadedAtMillis,
    )

    // --- v1.11.9: two windows over one cache ------------------------------------------------

    /**
     * The change the owner asked for: the main feed is 24 hours, the New category is 48.
     *
     * A 30-hour-old upload is the one that proves they are genuinely different windows rather than
     * two names for the same list -- it must be in New and absent from the feed.
     */
    @Test
    fun `a 30-hour-old upload is in the New category but not the main feed`() {
        val videos = listOf(video("a", uploadedAtMillis = now - 30 * hour))
        assertEquals(listOf("a"), newCategoryWindow(videos, now).map { it.id })
        assertEquals(emptyList<String>(), subscriptionsWindow(videos, now).map { it.id })
    }

    @Test
    fun `a 6-hour-old upload is in both windows`() {
        val videos = listOf(video("a", uploadedAtMillis = now - 6 * hour))
        assertEquals(listOf("a"), subscriptionsWindow(videos, now).map { it.id })
        assertEquals(listOf("a"), newCategoryWindow(videos, now).map { it.id })
    }

    @Test
    fun `an upload older than 48 hours is in neither window`() {
        val videos = listOf(video("a", uploadedAtMillis = now - 49 * hour))
        assertEquals(emptyList<String>(), subscriptionsWindow(videos, now).map { it.id })
        assertEquals(emptyList<String>(), newCategoryWindow(videos, now).map { it.id })
    }

    @Test
    fun `an unknown upload time is excluded from both windows`() {
        val videos = listOf(video("a", uploadedAtMillis = null))
        assertEquals(emptyList<String>(), subscriptionsWindow(videos, now).map { it.id })
        assertEquals(emptyList<String>(), newCategoryWindow(videos, now).map { it.id })
    }

    /**
     * The invariant that keeps "in the feed" and "in New" one coherent story rather than two lists
     * a user has to reconcile: New is a superset, so a video can never vanish from both by being
     * shown in neither.
     */
    @Test
    fun `the main feed is always a subset of the New category`() {
        val videos = (0..60).map { video("v$it", uploadedAtMillis = now - it * hour) }
        val feedIds = subscriptionsWindow(videos, now).map { it.id }.toSet()
        val newIds = newCategoryWindow(videos, now).map { it.id }.toSet()
        assertTrue(newIds.containsAll(feedIds))
        assertTrue(newIds.size > feedIds.size)
    }

    /** No arbitrary cap in either window -- the whole point of the v1.11.8 uncapping, preserved. */
    @Test
    fun `neither window applies a video-count cap`() {
        val videos = (1..100).map { video("v$it", uploadedAtMillis = now - hour) }
        assertEquals(100, subscriptionsWindow(videos, now).size)
        assertEquals(100, newCategoryWindow(videos, now).size)
    }

    // --- withinFeedWindow ------------------------------------------------------------------

    @Test
    fun `an upload inside the window is kept`() {
        val videos = listOf(video("a", uploadedAtMillis = now - 47 * hour))

        assertEquals(listOf("a"), withinFeedWindow(videos, now).map { it.id })
    }

    @Test
    fun `an upload older than the window is dropped`() {
        val videos = listOf(video("a", uploadedAtMillis = now - 49 * hour))

        assertEquals(emptyList<String>(), withinFeedWindow(videos, now).map { it.id })
    }

    @Test
    fun `an upload exactly at the window edge is kept`() {
        val videos = listOf(video("a", uploadedAtMillis = now - FEED_WINDOW_MS))

        assertEquals(listOf("a"), withinFeedWindow(videos, now).map { it.id })
    }

    @Test
    fun `an upload with an unknown time is excluded`() {
        // We cannot confirm it is recent, and this feed is defined by recency. Same call
        // recentUploadsWithin already makes for notifications.
        val videos = listOf(video("a", uploadedAtMillis = null))

        assertEquals(emptyList<String>(), withinFeedWindow(videos, now).map { it.id })
    }

    @Test
    fun `there is no cap on how many uploads the window keeps`() {
        // The whole point of v1.11.8: the old assembly took 3 per channel and 50 overall.
        val videos = (1..100).map { video("v$it", uploadedAtMillis = now - hour) }

        assertEquals(100, withinFeedWindow(videos, now).size)
    }

    // --- orderFeed -------------------------------------------------------------------------

    @Test
    fun `the user's channel order beats recency`() {
        val order = listOf("chan-first", "chan-second")
        val videos = listOf(
            video("newer", channelId = "chan-second", uploadedAtMillis = now - hour),
            video("older", channelId = "chan-first", uploadedAtMillis = now - 10 * hour),
        )

        assertEquals(listOf("older", "newer"), orderFeed(videos, order).map { it.id })
    }

    @Test
    fun `within one channel the newest upload comes first`() {
        val order = listOf("chan-first")
        val videos = listOf(
            video("old", channelId = "chan-first", uploadedAtMillis = now - 10 * hour),
            video("new", channelId = "chan-first", uploadedAtMillis = now - hour),
        )

        assertEquals(listOf("new", "old"), orderFeed(videos, order).map { it.id })
    }

    @Test
    fun `a channel absent from the order sorts after every ordered one`() {
        val order = listOf("chan-first")
        val videos = listOf(
            video("unordered", channelId = "chan-unknown", uploadedAtMillis = now),
            video("ordered", channelId = "chan-first", uploadedAtMillis = now - 20 * hour),
        )

        assertEquals(listOf("ordered", "unordered"), orderFeed(videos, order).map { it.id })
    }

    @Test
    fun `with no order at all the feed is newest-first`() {
        val videos = listOf(
            video("old", channelId = "chan-a", uploadedAtMillis = now - 10 * hour),
            video("new", channelId = "chan-b", uploadedAtMillis = now - hour),
        )

        assertEquals(listOf("new", "old"), orderFeed(videos, emptyList()).map { it.id })
    }

    @Test
    fun `the same video surfacing twice appears once`() {
        val videos = listOf(
            video("dup", channelId = "chan-a"),
            video("dup", channelId = "chan-a"),
        )

        assertEquals(listOf("dup"), orderFeed(videos, listOf("chan-a")).map { it.id })
    }

    @Test
    fun `a null channelId does not crash the ordering`() {
        val videos = listOf(video("a", channelId = null))

        assertEquals(listOf("a"), orderFeed(videos, listOf("chan-a")).map { it.id })
    }

    // --- mayHaveMoreInWindow ---------------------------------------------------------------

    @Test
    fun `a page whose oldest upload is still inside the window may have been truncated`() {
        // Every returned video is recent, so nothing proves we reached the end of the channel.
        val videos = (1..30).map { video("v$it", uploadedAtMillis = now - hour) }

        assertTrue(mayHaveMoreInWindow(videos, now))
    }

    @Test
    fun `a page reaching past the window is complete`() {
        val videos = listOf(
            video("recent", uploadedAtMillis = now - hour),
            video("ancient", uploadedAtMillis = now - 100 * hour),
        )

        assertFalse(mayHaveMoreInWindow(videos, now))
    }

    @Test
    fun `a channel that returned nothing is not reported as truncated`() {
        assertFalse(mayHaveMoreInWindow(emptyList(), now))
    }
}
