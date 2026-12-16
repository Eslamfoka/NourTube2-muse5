package com.nourtube.app.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleConfigurationMappingTest {

    @Test
    fun `toMedia3SubtitleMimeType maps vtt directly`() {
        assertEquals(MimeTypes.TEXT_VTT, toMedia3SubtitleMimeType("text/vtt"))
    }

    @Test
    fun `toMedia3SubtitleMimeType maps ttml directly`() {
        assertEquals(MimeTypes.APPLICATION_TTML, toMedia3SubtitleMimeType("application/ttml+xml"))
    }

    @Test
    fun `toMedia3SubtitleMimeType remaps NewPipeExtractor's srt mime type to Media3's`() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, toMedia3SubtitleMimeType("text/srt"))
    }

    @Test
    fun `toMedia3SubtitleMimeType falls back to vtt for anything unrecognized`() {
        assertEquals(MimeTypes.TEXT_VTT, toMedia3SubtitleMimeType(""))
        assertEquals(MimeTypes.TEXT_VTT, toMedia3SubtitleMimeType("application/x-mystery"))
    }
}
