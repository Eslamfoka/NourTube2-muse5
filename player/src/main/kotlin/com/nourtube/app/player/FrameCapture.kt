package com.nourtube.app.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import kotlin.coroutines.resume

/**
 * Captures the frame currently rendered on a [SurfaceView] — such as the one backing
 * [androidx.media3.ui.PlayerView] during video playback — into a [Bitmap] using [PixelCopy].
 */
class FrameCapture @Inject constructor() {

    /**
     * Requests a copy of the pixels currently displayed on [surfaceView] into a new
     * [width]x[height] [Bitmap]. Returns `null` if the copy could not be performed (e.g. the
     * surface isn't ready or [width]/[height] are non-positive).
     */
    suspend fun captureFrame(surfaceView: SurfaceView, width: Int, height: Int): Bitmap? {
        if (width <= 0 || height <= 0) return null

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return suspendCancellableCoroutine { continuation ->
            try {
                PixelCopy.request(
                    surfaceView,
                    bitmap,
                    { copyResult ->
                        if (continuation.isActive) {
                            continuation.resume(if (copyResult == PixelCopy.SUCCESS) bitmap else null)
                        }
                    },
                    Handler(Looper.getMainLooper()),
                )
            } catch (error: IllegalArgumentException) {
                // Thrown by PixelCopy.request when the surface isn't in a valid state to copy from.
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }
}
