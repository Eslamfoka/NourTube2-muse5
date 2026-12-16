package com.nourtube.app.feature.downloads

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadRoutingTest {

    @Test
    fun `downloadMediaKind routes audio-only requests to AUDIO and others to VIDEO`() {
        assertEquals(DownloadMediaKind.AUDIO, downloadMediaKind(isAudioOnly = true))
        assertEquals(DownloadMediaKind.VIDEO, downloadMediaKind(isAudioOnly = false))
    }

    @Test
    fun `downloadMimeType is audio for audio-only and video otherwise`() {
        assertEquals("audio/mp4", downloadMimeType(isAudioOnly = true))
        assertEquals("video/mp4", downloadMimeType(isAudioOnly = false))
    }

    @Test
    fun `downloadFileName sanitizes unsafe characters and appends the right extension`() {
        assertEquals("Big_Buck_Bunny.mp4", downloadFileName("Big/Buck:Bunny", isAudioOnly = false))
        assertEquals("Big_Buck_Bunny.m4a", downloadFileName("Big/Buck:Bunny", isAudioOnly = true))
    }

    @Test
    fun `downloadFileName falls back to a default name for blank titles`() {
        assertEquals("download.mp4", downloadFileName("   ", isAudioOnly = false))
    }

    @Test
    fun `downloadFileName trims surrounding whitespace`() {
        assertEquals("Sintel.mp4", downloadFileName("  Sintel  ", isAudioOnly = false))
    }

    @Test
    fun `downloadFileName truncates pathologically long titles to 200 characters`() {
        val longTitle = "a".repeat(500)

        val result = downloadFileName(longTitle, isAudioOnly = false)

        assertEquals("a".repeat(200) + ".mp4", result)
    }

    @Test
    fun `downloadStatusKey distinguishes audio and video jobs for the same video id`() {
        val videoKey = downloadStatusKey("big-buck-bunny", audioOnly = false)
        val audioKey = downloadStatusKey("big-buck-bunny", audioOnly = true)

        assertEquals("big-buck-bunny:video", videoKey)
        assertEquals("big-buck-bunny:audio", audioKey)
    }
}
