package com.nourtube.app.notify

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Test

class NewVideoNotificationsTest {

    private fun video(id: String, uploadedAtMillis: Long?) = Video(
        id = id,
        title = "T$id",
        channelName = "C",
        thumbnailUrl = "",
        durationSeconds = 1,
        uploadedAtMillis = uploadedAtMillis,
    )

    private val now = 1_000_000_000_000L
    private val cutoff = now - 24L * 60 * 60 * 1000 // 24h ago

    @Test
    fun `keeps only uploads at or after the cutoff, newest first`() {
        val result = recentUploadsWithin(
            listOf(
                video("old", cutoff - 1),          // just outside the window -> excluded
                video("edge", cutoff),             // exactly on the cutoff -> included
                video("recent", now - 60_000),     // 1 min ago -> included
                video("newest", now),              // now -> included, sorts first
            ),
            cutoff,
        )
        assertEquals(listOf("newest", "recent", "edge"), result.map { it.id })
    }

    @Test
    fun `excludes videos with an unknown upload time`() {
        val result = recentUploadsWithin(listOf(video("unknown", null), video("known", now)), cutoff)
        assertEquals(listOf("known"), result.map { it.id })
    }

    @Test
    fun `de-duplicates by id (same video surfaced by two channels)`() {
        val result = recentUploadsWithin(
            listOf(video("dup", now - 10_000), video("dup", now - 10_000), video("other", now)),
            cutoff,
        )
        assertEquals(listOf("other", "dup"), result.map { it.id })
    }
}
