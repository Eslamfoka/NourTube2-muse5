package com.nourtube.app.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ScreenRecordServiceTest {

    @Test
    fun `builds an mp4 filename from the timestamp`() {
        val result = screenRecordingFileName(1_700_000_000_000L)

        assertEquals("NourTube_1700000000000.mp4", result)
    }

    @Test
    fun `different timestamps produce different filenames`() {
        val first = screenRecordingFileName(1L)
        val second = screenRecordingFileName(2L)

        assertNotEquals(first, second)
    }

    @Test
    fun `capped capture scales a tall 1080p screen down to about 720p keeping aspect`() {
        // 1080x2340 (a typical modern phone) -> long edge capped at 1280.
        val (w, h) = cappedCaptureSize(1080, 2340, maxLongEdge = 1280)
        assertEquals(1280, maxOf(w, h))
        // Aspect ratio preserved within rounding (2340/1080 ≈ 2.1667).
        assertEquals(2340.0 / 1080.0, h.toDouble() / w.toDouble(), 0.02)
    }

    @Test
    fun `capped capture keeps dimensions even for H264`() {
        val (w, h) = cappedCaptureSize(1080, 2340)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
    }

    @Test
    fun `capped capture never upscales a small screen`() {
        val (w, h) = cappedCaptureSize(720, 1280, maxLongEdge = 1280)
        assertEquals(720, w)
        assertEquals(1280, h)
    }

    @Test
    fun `capped capture handles a landscape screen`() {
        val (w, h) = cappedCaptureSize(2340, 1080, maxLongEdge = 1280)
        assertEquals(1280, maxOf(w, h))
        assertEquals(1280, w)
    }

    @Test
    fun `capture bitrate is clamped to a sane band`() {
        assertEquals(2_000_000, captureBitrateBps(100, 100))
        assertEquals(8_000_000, captureBitrateBps(4000, 4000))
        val hd = captureBitrateBps(720, 1280)
        assertEquals(true, hd in 2_000_000..8_000_000)
    }
}
