package com.nourtube.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class AutoMusicModeTest {

    @Before
    fun reset() {
        AutoMusicMode.active = false
    }

    @Test
    fun `an audio file switches Music mode on`() {
        assertEquals(true, AutoMusicMode.videoTrackDisabledFor(isAudioFile = true))
    }

    @Test
    fun `a video after an audio file gets its picture back`() {
        AutoMusicMode.videoTrackDisabledFor(isAudioFile = true)

        assertEquals(false, AutoMusicMode.videoTrackDisabledFor(isAudioFile = false))
    }

    @Test
    fun `a Music mode the user chose is left alone`() {
        // active stays false when the user switched Music mode on themselves.
        assertNull(AutoMusicMode.videoTrackDisabledFor(isAudioFile = false))
    }

    @Test
    fun `two videos in a row after an audio file only switch back once`() {
        AutoMusicMode.videoTrackDisabledFor(isAudioFile = true)
        AutoMusicMode.videoTrackDisabledFor(isAudioFile = false)

        assertNull(AutoMusicMode.videoTrackDisabledFor(isAudioFile = false))
    }
}
