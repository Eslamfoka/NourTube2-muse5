package com.nourtube.app.feature.browse

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Emulator finding (Dec 7): a hardware/injected ENTER on the search screen did not submit the
 * typed query. [isEnterSubmit] is the predicate behind the TextField's explicit Enter handling.
 */
class SearchSubmitKeysTest {

    @Test
    fun `enter key down submits`() {
        assertTrue(isEnterSubmit(android.view.KeyEvent.KEYCODE_ENTER, isKeyDown = true))
    }

    @Test
    fun `numpad enter key down submits`() {
        assertTrue(isEnterSubmit(android.view.KeyEvent.KEYCODE_NUMPAD_ENTER, isKeyDown = true))
    }

    @Test
    fun `enter key up does not submit twice`() {
        assertFalse(isEnterSubmit(android.view.KeyEvent.KEYCODE_ENTER, isKeyDown = false))
    }

    @Test
    fun `other keys do not submit`() {
        assertFalse(isEnterSubmit(android.view.KeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true))
        assertFalse(isEnterSubmit(android.view.KeyEvent.KEYCODE_BACK, isKeyDown = true))
    }
}
