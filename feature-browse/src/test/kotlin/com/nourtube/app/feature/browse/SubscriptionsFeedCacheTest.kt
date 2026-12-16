package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionsFeedCacheTest {

    private fun video(uploadedAtMillis: Long?) = Video(
        id = "v",
        title = "t",
        channelName = "c",
        thumbnailUrl = "",
        durationSeconds = 1,
        uploadedAtMillis = uploadedAtMillis,
    )

    @Test
    fun `starts at zero`() {
        assertEquals(0L, SubscriptionsFeedCache().newestUploadMillis.value)
    }

    @Test
    fun `recordFeed raises newestUploadMillis to the max uploadedAtMillis seen, ignoring nulls`() {
        val cache = SubscriptionsFeedCache()

        cache.recordFeed(listOf(video(100), video(null), video(500), video(300)))

        assertEquals(500L, cache.newestUploadMillis.value)
    }

    @Test
    fun `recordFeed never lowers newestUploadMillis`() {
        val cache = SubscriptionsFeedCache()
        cache.recordFeed(listOf(video(900)))

        cache.recordFeed(listOf(video(100), video(200)))

        assertEquals(900L, cache.newestUploadMillis.value)
    }

    @Test
    fun `recordFeed with an empty list or all-null uploadedAtMillis leaves the value untouched`() {
        val cache = SubscriptionsFeedCache()
        cache.recordFeed(listOf(video(400)))

        cache.recordFeed(emptyList())
        cache.recordFeed(listOf(video(null), video(null)))

        assertEquals(400L, cache.newestUploadMillis.value)
    }
}
