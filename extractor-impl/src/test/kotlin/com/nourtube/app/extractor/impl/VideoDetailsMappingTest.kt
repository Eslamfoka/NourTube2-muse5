package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * [StreamInfo] is a plain `Serializable` POJO (a public constructor plus setters, no
 * Android/network dependency) -- the same "practical to construct directly" precedent
 * [ThumbnailSelectionTest] documents for [Image].
 */
class VideoDetailsMappingTest {

    private fun streamInfo(
        name: String? = "Some Video",
        uploaderName: String = "Some Channel",
        uploaderUrl: String? = "https://www.youtube.com/channel/UC123",
        viewCount: Long = 1_000L,
        likeCount: Long = 50L,
        subscriberCount: Long = 200L,
        durationSeconds: Long = 120L,
        description: Description? = Description("A description", Description.Type.PLAIN_TEXT),
        thumbnails: List<Image> = emptyList(),
        uploaderAvatars: List<Image> = emptyList(),
        relatedItems: List<org.schabi.newpipe.extractor.InfoItem> = emptyList(),
    ): StreamInfo {
        val info = StreamInfo(
            0,
            "https://www.youtube.com/watch?v=v1",
            "https://www.youtube.com/watch?v=v1",
            StreamType.VIDEO_STREAM,
            "v1",
            name,
            0,
        )
        info.uploaderName = uploaderName
        info.uploaderUrl = uploaderUrl
        info.viewCount = viewCount
        info.likeCount = likeCount
        info.uploaderSubscriberCount = subscriberCount
        info.duration = durationSeconds
        // setDescription requires a non-null Description argument (unlike most other setters
        // here) -- a "no description" StreamInfo is modeled by skipping the call entirely, leaving
        // the field at its unset, `null` default, the same pattern CommentMappingTest's
        // `commentsInfoItem` helper uses for `commentText`.
        if (description != null) info.description = description
        info.thumbnails = thumbnails
        info.uploaderAvatars = uploaderAvatars
        info.relatedItems = relatedItems
        return info
    }

    private fun relatedItem(id: String, name: String = "Related $id"): StreamInfoItem {
        val item = StreamInfoItem(0, "https://www.youtube.com/watch?v=$id", name, StreamType.VIDEO_STREAM)
        return item
    }

    @Test
    fun `maps the video identity, channel and counts`() {
        val info = streamInfo(
            name = "Real Title",
            uploaderName = "Real Channel",
            uploaderUrl = "https://www.youtube.com/channel/UCabc",
            viewCount = 1_234L,
            likeCount = 56L,
            subscriberCount = 789L,
        )

        val details = toVideoDetails("v1", info) { null }

        assertEquals("v1", details?.video?.id)
        assertEquals("Real Title", details?.video?.title)
        assertEquals("Real Channel", details?.video?.channelName)
        assertEquals("https://www.youtube.com/channel/UCabc", details?.video?.channelId)
        assertEquals(1_234L, details?.video?.viewCount)
        assertEquals(56L, details?.likeCount)
        assertEquals(789L, details?.channelSubscriberCount)
        assertEquals("https://www.youtube.com/channel/UCabc", details?.channel?.id)
        assertEquals("Real Channel", details?.channel?.name)
        assertEquals("A description", details?.description)
    }

    @Test
    fun `floors negative duration to zero`() {
        val info = streamInfo(durationSeconds = -1L)

        val details = toVideoDetails("v1", info) { null }

        assertEquals(0, details?.video?.durationSeconds)
    }

    @Test
    fun `maps -1 unknown sentinels to null for view, like and subscriber counts`() {
        val info = streamInfo(viewCount = -1L, likeCount = -1L, subscriberCount = -1L)

        val details = toVideoDetails("v1", info) { null }

        assertNull(details?.video?.viewCount)
        assertNull(details?.likeCount)
        assertNull(details?.channelSubscriberCount)
    }

    @Test
    fun `maps a null or empty description to null`() {
        val info = streamInfo(description = null)

        assertNull(toVideoDetails("v1", info) { null }?.description)

        val infoBlank = streamInfo(description = Description("   ", Description.Type.PLAIN_TEXT))
        assertNull(toVideoDetails("v1", infoBlank) { null }?.description)
    }

    @Test
    fun `returns null when the video has no title`() {
        val info = streamInfo(name = null)

        assertNull(toVideoDetails("v1", info) { null })
    }

    @Test
    fun `falls back to an empty channel id when uploaderUrl is null`() {
        val info = streamInfo(uploaderUrl = null)

        val details = toVideoDetails("v1", info) { null }

        assertNull(details?.video?.channelId)
        assertEquals("", details?.channel?.id)
    }

    @Test
    fun `maps related items via the supplied mapper, filtering non-StreamInfoItem entries`() {
        val related1 = relatedItem("r1")
        val related2 = relatedItem("r2")
        val info = streamInfo(relatedItems = listOf(related1, related2))
        val mappedIds = mutableListOf<String>()

        val details = toVideoDetails("v1", info) { item ->
            mappedIds += item.url
            null
        }

        assertEquals(listOf(related1.url, related2.url), mappedIds)
        assertTrue(details?.relatedVideos?.isEmpty() == true)
    }

    @Test
    fun `keeps related videos the mapper successfully maps`() {
        val related = relatedItem("r1")
        val info = streamInfo(relatedItems = listOf(related))

        val details = toVideoDetails("v1", info) { item ->
            com.nourtube.app.core.model.Video(
                id = "r1",
                title = item.name,
                channelName = "",
                thumbnailUrl = "",
                durationSeconds = 0,
            )
        }

        assertEquals(1, details?.relatedVideos?.size)
        assertEquals("r1", details?.relatedVideos?.single()?.id)
    }
}
