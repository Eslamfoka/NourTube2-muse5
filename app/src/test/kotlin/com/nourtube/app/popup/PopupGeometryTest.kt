package com.nourtube.app.popup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupGeometryTest {

    @Test
    fun `popupHeightPx keeps a 16 by 9 aspect ratio`() {
        assertEquals(135, popupHeightPx(240))
        assertEquals(1080, popupHeightPx(1920))
    }

    @Test
    fun `clampPopupPosition leaves an in-bounds position untouched`() {
        val (x, y) = clampPopupPosition(100, 200, popupWidth = 240, popupHeight = 135, screenWidth = 1080, screenHeight = 2280)

        assertEquals(100, x)
        assertEquals(200, y)
    }

    @Test
    fun `clampPopupPosition clamps a negative position to zero`() {
        val (x, y) = clampPopupPosition(-50, -10, popupWidth = 240, popupHeight = 135, screenWidth = 1080, screenHeight = 2280)

        assertEquals(0, x)
        assertEquals(0, y)
    }

    @Test
    fun `clampPopupPosition clamps a position past the far edge`() {
        val (x, y) = clampPopupPosition(2000, 3000, popupWidth = 240, popupHeight = 135, screenWidth = 1080, screenHeight = 2280)

        assertEquals(1080 - 240, x)
        assertEquals(2280 - 135, y)
    }

    @Test
    fun `clampPopupPosition never goes negative when the screen is smaller than the popup`() {
        val (x, y) = clampPopupPosition(10, 10, popupWidth = 240, popupHeight = 135, screenWidth = 100, screenHeight = 50)

        assertEquals(0, x)
        assertEquals(0, y)
    }

    @Test
    fun `draggedPopupPosition offsets by the raw pointer delta since down`() {
        val (x, y) = draggedPopupPosition(
            initialWindowX = 100,
            initialWindowY = 200,
            downRawX = 50f,
            downRawY = 60f,
            currentRawX = 80f,
            currentRawY = 45f,
            popupWidth = 240,
            popupHeight = 135,
            screenWidth = 1080,
            screenHeight = 2280,
        )

        assertEquals(130, x) // 100 + (80 - 50)
        assertEquals(185, y) // 200 + (45 - 60)
    }

    @Test
    fun `draggedPopupPosition clamps a drag past the screen edge`() {
        val (x, y) = draggedPopupPosition(
            initialWindowX = 900,
            initialWindowY = 0,
            downRawX = 0f,
            downRawY = 0f,
            currentRawX = 5000f,
            currentRawY = -5000f,
            popupWidth = 240,
            popupHeight = 135,
            screenWidth = 1080,
            screenHeight = 2280,
        )

        assertEquals(1080 - 240, x)
        assertEquals(0, y)
    }

    @Test
    fun `shouldShowPopup is true only with permission and nothing already showing`() {
        assertTrue(shouldShowPopup(hasOverlayPermission = true, alreadyShowing = false))
        assertFalse(shouldShowPopup(hasOverlayPermission = false, alreadyShowing = false))
        assertFalse(shouldShowPopup(hasOverlayPermission = true, alreadyShowing = true))
        assertFalse(shouldShowPopup(hasOverlayPermission = false, alreadyShowing = true))
    }

    @Test
    fun `shouldRequestOverlayPermission is true only when missing and no request is already in flight`() {
        assertTrue(shouldRequestOverlayPermission(hasOverlayPermission = false, isRequestInFlight = false))
        assertFalse(shouldRequestOverlayPermission(hasOverlayPermission = true, isRequestInFlight = false))
        assertFalse(shouldRequestOverlayPermission(hasOverlayPermission = false, isRequestInFlight = true))
        assertFalse(shouldRequestOverlayPermission(hasOverlayPermission = true, isRequestInFlight = true))
    }

    @Test
    fun `shouldTearDownOnSessionDisconnect mirrors the connected flag`() {
        assertTrue(shouldTearDownOnSessionDisconnect(isConnected = false))
        assertFalse(shouldTearDownOnSessionDisconnect(isConnected = true))
    }
}
