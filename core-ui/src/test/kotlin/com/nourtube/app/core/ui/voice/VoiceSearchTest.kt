package com.nourtube.app.core.ui.voice

import com.nourtube.app.core.ui.StringsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Voice search: the decisions that are not Android APIs, tested without a device.
 *
 * ## The constraint this is shaped around
 *
 * Android's speech recognition is normally provided by the Google app, which is part of the Play
 * Services family — and **the owner's Huawei has none**. This is the third time that constraint has
 * decided a design here (ML Kit for the QR scanner, Google Cast for the TV feature), so voice search
 * is built to *degrade honestly* rather than to assume:
 *
 *  - it asks the system whether any recognizer exists, instead of assuming one does;
 *  - when none does, it says what actually works on that phone — the keyboard's own mic button —
 *    rather than showing a dead mic or a shrug;
 *  - it never crashes on a device with no recognizer, which is the default behaviour of firing the
 *    intent blindly (`ActivityNotFoundException`).
 *
 * The recognizer, where one exists, runs under the system's own permission and UI: this app never
 * records audio itself and holds no `RECORD_AUDIO` permission.
 */
class VoiceSearchTest {

    // --- language ---------------------------------------------------------------------------------

    /**
     * The recognizer is told which language to expect. Getting this wrong is the difference between
     * usable Arabic dictation and gibberish, and the app is Arabic-first for its owner.
     */
    @Test
    fun `arabic ui asks the recognizer for arabic`() {
        assertEquals("ar-EG", voiceSearchLanguageTag("ar"))
    }

    @Test
    fun `english ui asks for english`() {
        assertEquals("en-US", voiceSearchLanguageTag("en"))
    }

    /** Any other UI language falls back to the device default rather than forcing English. */
    @Test
    fun `an unknown language leaves the choice to the device`() {
        assertNull(voiceSearchLanguageTag("fr"))
        assertNull(voiceSearchLanguageTag(""))
    }

    // --- results ----------------------------------------------------------------------------------

    /** The recognizer returns candidates best-first; the first is the one to search for. */
    @Test
    fun `the best result is taken from the candidate list`() {
        assertEquals("مباراة مصر", bestVoiceResult(listOf("مباراة مصر", "مباراة مصرية")))
        assertEquals("cat videos", bestVoiceResult(listOf("cat videos", "cad videos")))
    }

    @Test
    fun `no results means no search`() {
        assertNull(bestVoiceResult(emptyList()))
        assertNull(bestVoiceResult(null))
    }

    /**
     * A blank or whitespace-only result must not run a search: an empty query would clear the
     * screen the user was looking at and look like the app had broken.
     */
    @Test
    fun `a blank result is ignored`() {
        assertNull(bestVoiceResult(listOf("   ")))
        assertNull(bestVoiceResult(listOf("")))
    }

    @Test
    fun `surrounding whitespace is trimmed`() {
        assertEquals("nour", bestVoiceResult(listOf("  nour  ")))
    }

    /** Some recognizers put a blank first candidate before a real one. */
    @Test
    fun `a blank first candidate falls through to the next`() {
        assertEquals("real query", bestVoiceResult(listOf("", "real query")))
    }

    // --- the unavailable case ------------------------------------------------------------------------

    /**
     * The message shown when the phone has no recognizer must name the thing that DOES work there.
     * "Not supported" alone would leave the owner with a dead button and no way forward, when their
     * keyboard's mic can type into the very same field.
     */
    @Test
    fun `the unavailable message points at the keyboard mic`() {
        // The hint is a string resource now (it has to follow the app language), so this reads the
        // English value out of values/strings.xml rather than out of a Kotlin constant. The
        // guarantee is unchanged: whatever that text says, it must point at the keyboard mic.
        val message = StringsXml.english("cui_voice_unavailable").lowercase()
        assertTrue(message, message.contains("keyboard"))
        assertTrue(message, message.contains("mic"))
    }
}
