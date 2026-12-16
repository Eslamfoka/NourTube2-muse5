package com.nourtube.app.record

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * JVM tests for the pure crop math behind [VideoRegionRenderer] + the crop-sized encoder
 * dimensions in `regionEncodeSize`. The GL/EGL pipeline itself needs a device; what these pin
 * down is the rect -> UV-region mapping (incl. the bottom-up v-axis convention documented on
 * [VideoRegionRenderer]) and the even/clamped encoder sizes.
 */
class VideoRegionCropTest {

    @Test
    fun `full-display rect maps to the whole texture`() {
        val r = VideoRegionRenderer.cropUvRegionInts(0, 0, 1080, 2400, 1080, 2400)!!
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 1f), r, 1e-6f)
    }

    @Test
    fun `centered rect maps with bottom-up v axis`() {
        // Display 1000x2000; rect = (100,200)-(500,1000): u 0.1..0.5, v = 1-1000/2000 .. 1-200/2000 = 0.5..0.9
        val r = VideoRegionRenderer.cropUvRegionInts(100, 200, 500, 1000, 1000, 2000)!!
        assertArrayEquals(floatArrayOf(0.1f, 0.5f, 0.4f, 0.4f), r, 1e-6f)
    }

    @Test
    fun `top strip rect sits high in v space`() {
        // Top 25% of a 1000x2000 display: v = 1-500/2000 .. 1 = 0.75..1.0
        val r = VideoRegionRenderer.cropUvRegionInts(0, 0, 1000, 500, 1000, 2000)!!
        assertArrayEquals(floatArrayOf(0f, 0.75f, 1f, 0.25f), r, 1e-6f)
    }

    @Test
    fun `out-of-bounds rect is clamped to the display`() {
        val r = VideoRegionRenderer.cropUvRegionInts(-50, -100, 1200, 2600, 1080, 2400)!!
        assertArrayEquals(floatArrayOf(0f, 0f, 1f, 1f), r, 1e-6f)
    }

    @Test
    fun `null and degenerate rects produce no crop`() {
        assertNull(VideoRegionRenderer.cropUvRegionInts(0, 0, 0, 0, 1080, 2400))
        assertNull(VideoRegionRenderer.cropUvRegionInts(10, 10, 11, 500, 1080, 2400)) // width 1 < 2
        assertNull(VideoRegionRenderer.cropUvRegionInts(0, 0, 500, 500, 0, 2400))
    }

    @Test
    fun `region encode size scales with the capture and stays even`() {
        // Display 1080x2400 captured at 720x1600 (2/3 scale); a 1080x600 region -> 720x400.
        assertEquals(720 to 400, regionEncodeSize(0, 0, 1080, 600, 1080, 2400, 720, 1600))
        // Odd results round down to even: 541px wide region on a 1080 display at 720 capture.
        val (w, _) = regionEncodeSize(0, 0, 541, 600, 1080, 2400, 720, 1600)
        assertEquals(0, w % 2)
        // Tiny regions clamp to the 16px floor, oversize to the capture size.
        assertEquals(16 to 16, regionEncodeSize(0, 0, 10, 10, 1080, 2400, 720, 1600))
        assertEquals(720 to 1600, regionEncodeSize(0, 0, 1080, 2400, 1080, 2400, 720, 1600))
    }
}
