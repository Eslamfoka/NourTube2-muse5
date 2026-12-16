package com.nourtube.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipTrimmingTest {

    // ---- formatClipTimeLabel ----

    @Test
    fun `formats sub-minute duration as mm-colon-ss`() {
        assertEquals("00:07", formatClipTimeLabel(7_000L))
    }

    @Test
    fun `formats multi-minute duration correctly`() {
        assertEquals("02:15", formatClipTimeLabel(135_000L))
    }

    @Test
    fun `truncates partial seconds rather than rounding`() {
        assertEquals("00:01", formatClipTimeLabel(1_999L))
    }

    @Test
    fun `clamps negative values to zero`() {
        assertEquals("00:00", formatClipTimeLabel(-5_000L))
    }

    @Test
    fun `formats durations over an hour using accumulated minutes`() {
        assertEquals("75:00", formatClipTimeLabel(75 * 60 * 1000L))
    }

    // ---- clipFileName ----

    @Test
    fun `combines sanitized title, time range and timestamp with an mp4 extension`() {
        val result = clipFileName("big-buck-bunny", 135_000L, 220_000L, 1_700_000_000_000L)

        assertEquals("big-buck-bunny_02-15_03-40_1700000000000.mp4", result)
    }

    @Test
    fun `strips characters invalid in filenames`() {
        val result = clipFileName("""My*Video?"<Title>|Part\1/2""", 0L, 1_000L, 42L)

        assertEquals("My_Video___Title__Part_1_2_00-00_00-01_42.mp4", result)
    }

    @Test
    fun `trims surrounding whitespace before sanitizing`() {
        val result = clipFileName("  Spaced Title  ", 0L, 1_000L, 5L)

        assertEquals("Spaced Title_00-00_00-01_5.mp4", result)
    }

    @Test
    fun `falls back to a default name when the title is blank`() {
        val result = clipFileName("   ", 0L, 1_000L, 123L)

        assertEquals("clip_00-00_00-01_123.mp4", result)
    }

    @Test
    fun `falls back to a default name when the title is empty`() {
        val result = clipFileName("", 0L, 1_000L, 999L)

        assertEquals("clip_00-00_00-01_999.mp4", result)
    }

    @Test
    fun `truncates pathologically long titles to 200 characters`() {
        val longTitle = "a".repeat(500)

        val result = clipFileName(longTitle, 0L, 1_000L, 123L)

        assertEquals("a".repeat(200) + "_00-00_00-01_123.mp4", result)
    }

    @Test
    fun `preserves unicode characters in the title`() {
        val result = clipFileName("日本語タイトル 🎬", 0L, 1_000L, 7L)

        assertEquals("日本語タイトル 🎬_00-00_00-01_7.mp4", result)
    }

    // ---- isValidClipRange ----

    @Test
    fun `accepts a range strictly within duration`() {
        assertTrue(isValidClipRange(startMs = 1_000L, endMs = 5_000L, durationMs = 10_000L))
    }

    @Test
    fun `accepts a range ending exactly at duration`() {
        assertTrue(isValidClipRange(startMs = 1_000L, endMs = 10_000L, durationMs = 10_000L))
    }

    @Test
    fun `rejects start equal to end`() {
        assertFalse(isValidClipRange(startMs = 5_000L, endMs = 5_000L, durationMs = 10_000L))
    }

    @Test
    fun `rejects start after end`() {
        assertFalse(isValidClipRange(startMs = 6_000L, endMs = 5_000L, durationMs = 10_000L))
    }

    @Test
    fun `rejects end beyond duration`() {
        assertFalse(isValidClipRange(startMs = 1_000L, endMs = 10_001L, durationMs = 10_000L))
    }

    @Test
    fun `rejects a negative start`() {
        assertFalse(isValidClipRange(startMs = -1L, endMs = 5_000L, durationMs = 10_000L))
    }

    @Test
    fun `rejects a negative end`() {
        assertFalse(isValidClipRange(startMs = 0L, endMs = -1L, durationMs = 10_000L))
    }

    @Test
    fun `rejects a zero or negative duration`() {
        assertFalse(isValidClipRange(startMs = 0L, endMs = 1_000L, durationMs = 0L))
        assertFalse(isValidClipRange(startMs = 0L, endMs = 1_000L, durationMs = -1L))
    }

    @Test
    fun `accepts start at zero`() {
        assertTrue(isValidClipRange(startMs = 0L, endMs = 1_000L, durationMs = 10_000L))
    }

    // ---- shouldShowClipEditor (Round 6 Task 3: the clip/segment RangeSlider + "Download
    // segment" button used to render unconditionally over the video whenever the duration was
    // known, permanently overlapping the seek bar and blocking normal seeking -- user complaint,
    // screenshots 18/19. It's now hidden by default and only shown once the user explicitly picks
    // "Download part" from the download chooser.) ----

    @Test
    fun `hidden when showClipEditor is false even once duration is known`() {
        assertFalse(shouldShowClipEditor(showClipEditor = false, durationMs = 10_000L))
    }

    @Test
    fun `hidden when duration is not yet known, even if showClipEditor was requested`() {
        assertFalse(shouldShowClipEditor(showClipEditor = true, durationMs = 0L))
    }

    @Test
    fun `hidden when duration is negative, even if showClipEditor was requested`() {
        assertFalse(shouldShowClipEditor(showClipEditor = true, durationMs = -1L))
    }

    @Test
    fun `shown once both showClipEditor is requested and duration is known`() {
        assertTrue(shouldShowClipEditor(showClipEditor = true, durationMs = 10_000L))
    }

    // ---- N5: clip min:sec numeric-field helpers ----

    @Test
    fun `clip min-sec parts split milliseconds into minutes and seconds`() {
        assertEquals(2, clipMinutesPart(125_000L))
        assertEquals(5, clipSecondsPart(125_000L))
        assertEquals(0, clipMinutesPart(7_000L))
        assertEquals(7, clipSecondsPart(7_000L))
    }

    @Test
    fun `clipTimeToMs builds millis from minutes and seconds, clamping negatives`() {
        assertEquals(125_000L, clipTimeToMs(2, 5))
        assertEquals(0L, clipTimeToMs(-1, -3))
        assertEquals(127_000L, clipTimeToMs(2, 7))
    }
}
