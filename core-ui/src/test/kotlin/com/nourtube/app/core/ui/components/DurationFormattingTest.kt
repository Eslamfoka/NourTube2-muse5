package com.nourtube.app.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationFormattingTest {

    @Test
    fun `formats zero as 00-colon-00`() {
        assertEquals("00:00", formatVideoDuration(0))
    }

    @Test
    fun `formats sub-minute duration as mm-colon-ss`() {
        assertEquals("00:07", formatVideoDuration(7))
    }

    @Test
    fun `formats multi-minute duration correctly`() {
        assertEquals("02:15", formatVideoDuration(135))
    }

    @Test
    fun `clamps negative values to zero`() {
        assertEquals("00:00", formatVideoDuration(-5))
    }

    @Test
    fun `formats durations over an hour using accumulated minutes`() {
        assertEquals("75:00", formatVideoDuration(75 * 60))
    }
}
