package com.nourtube.app.library.impl

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Test

class StoredVideoTest {

    @Test
    fun `fromVideo then toVideo round-trips every field`() {
        val video = sampleVideo(id = "v1")

        val roundTripped = StoredVideo.fromVideo(video).toVideo()

        assertEquals(video, roundTripped)
    }

    @Test
    fun `fromVideo then toVideo round-trips null optional fields`() {
        val video = sampleVideo(
            id = "v2",
            channelId = null,
            channelAvatarUrl = null,
            viewCount = null,
            uploadedText = null,
            uploadedAtMillis = null,
        )

        val roundTripped = StoredVideo.fromVideo(video).toVideo()

        assertEquals(video, roundTripped)
    }

    @Test
    fun `encoding then decoding through JSON round-trips a video`() {
        val video = sampleVideo(id = "v3")

        val json = libraryJson.encodeToString(StoredVideo.fromVideo(video))
        val decoded = libraryJson.decodeFromString<StoredVideo>(json).toVideo()

        assertEquals(video, decoded)
    }
}
