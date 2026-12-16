package com.nourtube.app.player

import com.nourtube.app.core.model.StreamVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerControlsUiStateTest {

    @Test
    fun `formatSpeedLabel strips the decimal point for whole numbers`() {
        assertEquals("1x", formatSpeedLabel(1f))
        assertEquals("2x", formatSpeedLabel(2f))
        assertEquals("3x", formatSpeedLabel(3f))
    }

    @Test
    fun `formatSpeedLabel keeps a trimmed decimal for fractional speeds`() {
        assertEquals("0.25x", formatSpeedLabel(0.25f))
        assertEquals("0.5x", formatSpeedLabel(0.5f))
        assertEquals("0.75x", formatSpeedLabel(0.75f))
        assertEquals("1.25x", formatSpeedLabel(1.25f))
        assertEquals("1.5x", formatSpeedLabel(1.5f))
    }

    @Test
    fun `formatSpeedLabel covers every offered playback speed without a trailing zero`() {
        PLAYBACK_SPEED_OPTIONS.forEach { speed ->
            assertEquals(false, formatSpeedLabel(speed).contains(".0"))
        }
    }

    @Test
    fun `selectedVariant returns the variant at selectedVariantIndex`() {
        val variants = listOf(
            StreamVariant("https://example.com/720p.mp4", "720p", 720),
            StreamVariant("https://example.com/360p.mp4", "360p", 360),
        )
        val state = PlayerControlsUiState(variants = variants, selectedVariantIndex = 1)

        assertEquals(variants[1], state.selectedVariant)
    }

    @Test
    fun `selectedVariant is null when there are no variants yet`() {
        assertNull(PlayerControlsUiState().selectedVariant)
    }
}
