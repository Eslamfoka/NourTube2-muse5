package com.nourtube.app.localization

import com.nourtube.app.core.ui.locale.AppLocaleWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The language setting's own decisions, tested without an Android runtime.
 *
 * [AppLocaleWrapper.wrap] itself needs a real `Context`, so what is pinned here is the part that
 * decides *what* it does: which tag counts as "leave the phone alone", and which languages lay out
 * right-to-left. The wiring — that the Activity, the Application and each Service actually call it —
 * is pinned by `LocalizedScreensTest`.
 */
class AppLocaleTest {

    @Test
    fun `Arabic is right-to-left and English is not`() {
        assertTrue(AppLocaleWrapper.isRtlLanguage("ar"))
        assertFalse(AppLocaleWrapper.isRtlLanguage("en"))
    }

    /**
     * The other RTL scripts are here so the predicate is honest rather than a special case for the
     * one language the picker offers today.
     */
    @Test
    fun `the other right-to-left scripts are recognised too`() {
        listOf("fa", "he", "iw", "ur", "ps").forEach {
            assertTrue("$it should be RTL", AppLocaleWrapper.isRtlLanguage(it))
        }
        listOf("fr", "de", "tr", "id", "").forEach {
            assertFalse("$it should not be RTL", AppLocaleWrapper.isRtlLanguage(it))
        }
    }

    /**
     * `:app` and `:player` must agree on where the language lives.
     *
     * `:player`'s notification service reads the setting straight out of SharedPreferences and
     * cannot see `:app`'s constants, so the file name and key are declared once in `:core-ui` and
     * aliased by `:app`. Two spellings would not fail to compile — the service would simply keep
     * showing English, silently.
     */
    @Test
    fun `the language setting is stored under one shared file and key`() {
        assertEquals(com.nourtube.app.SETTINGS_PREFS, AppLocaleWrapper.PREFS)
        assertEquals(com.nourtube.app.KEY_LANGUAGE, AppLocaleWrapper.KEY_LANGUAGE)
        assertEquals(com.nourtube.app.AppLanguage.SYSTEM.tag, AppLocaleWrapper.SYSTEM_TAG)
    }

    /** The three values the picker can store, and the tags they persist as. */
    @Test
    fun `the language options are system, English and Arabic`() {
        assertEquals(
            listOf("system", "en", "ar"),
            com.nourtube.app.AppLanguage.entries.map { it.tag },
        )
    }
}
