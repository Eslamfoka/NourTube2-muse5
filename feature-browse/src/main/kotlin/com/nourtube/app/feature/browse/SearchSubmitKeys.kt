package com.nourtube.app.feature.browse

/**
 * Emulator finding (Dec 7): on the search screen, a hardware/injected ENTER on a typed query did
 * not submit — the Compose IME action only fires from the SOFT keyboard's action button, and the
 * unhandled key fell through to the window, which the emulator saw as "ENTER closes back to Home".
 * The TextField now intercepts Enter keys explicitly and submits through the same path as the IME
 * action. This pure predicate keeps the decision unit-testable on the JVM (a Compose KeyEvent
 * wraps android.view.KeyEvent, which unit tests cannot construct).
 */
fun isEnterSubmit(keyCode: Int, isKeyDown: Boolean): Boolean =
    isKeyDown && (
        keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
            keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        )
