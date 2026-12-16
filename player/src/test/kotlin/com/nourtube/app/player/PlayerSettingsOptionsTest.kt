package com.nourtube.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerSettingsOptionsTest {

    // ---- ResizeMode ----

    @Test
    fun `next cycles Fit to Fill to Zoom back to Fit`() {
        assertEquals(ResizeMode.FILL, ResizeMode.FIT.next())
        assertEquals(ResizeMode.ZOOM, ResizeMode.FILL.next())
        assertEquals(ResizeMode.FIT, ResizeMode.ZOOM.next())
    }

    @Test
    fun `ResizeMode label matches its display name`() {
        assertEquals("Fit", ResizeMode.FIT.label())
        assertEquals("Fill", ResizeMode.FILL.label())
        assertEquals("Zoom", ResizeMode.ZOOM.label())
    }

    // ---- HoldSpeedOption ----

    @Test
    fun `HoldSpeedOption OFF has no multiplier`() {
        assertNull(HoldSpeedOption.OFF.multiplier)
    }

    @Test
    fun `HoldSpeedOption X2 and X3 map to their multiplier`() {
        assertEquals(2f, HoldSpeedOption.X2.multiplier)
        assertEquals(3f, HoldSpeedOption.X3.multiplier)
    }

    @Test
    fun `HoldSpeedOption label formats Off and speeds`() {
        assertEquals("Off", HoldSpeedOption.OFF.label())
        assertEquals("2x", HoldSpeedOption.X2.label())
        assertEquals("3x", HoldSpeedOption.X3.label())
    }

    // ---- SleepTimerOption ----

    @Test
    fun `SleepTimerOption label formats Off and minutes`() {
        assertEquals("Off", SleepTimerOption.OFF.label())
        assertEquals("15 min", SleepTimerOption.MIN_15.label())
        assertEquals("30 min", SleepTimerOption.MIN_30.label())
        assertEquals("45 min", SleepTimerOption.MIN_45.label())
    }

    @Test
    fun `sleepTimerOptionForMinutes finds the matching option`() {
        assertEquals(SleepTimerOption.OFF, sleepTimerOptionForMinutes(null))
        assertEquals(SleepTimerOption.MIN_15, sleepTimerOptionForMinutes(15))
        assertEquals(SleepTimerOption.MIN_30, sleepTimerOptionForMinutes(30))
        assertEquals(SleepTimerOption.MIN_45, sleepTimerOptionForMinutes(45))
    }

    @Test
    fun `sleepTimerOptionForMinutes falls back to OFF for an unrecognized value`() {
        assertEquals(SleepTimerOption.OFF, sleepTimerOptionForMinutes(99))
    }
}
