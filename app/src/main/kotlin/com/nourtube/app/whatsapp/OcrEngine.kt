package com.nourtube.app.whatsapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device OCR — pulls the text out of a status **photo** so it can be copied. Uses Tesseract with
 * the Arabic **and** English models (`ara+eng`) bundled in assets, so it reads the mixed AR/EN text
 * common in WhatsApp statuses, fully offline (nothing leaves the phone). ML Kit was not used because
 * its on-device text recognition has no Arabic model.
 *
 * The `.traineddata` files ship in `assets/tessdata/` and are copied once into the app's files dir
 * (Tesseract needs a real filesystem path). Best-effort: returns null if the image can't be read or
 * OCR fails, so the UI can say "couldn't read any text" rather than crash.
 */
object OcrEngine {
    private const val LANGUAGES = "ara+eng"
    private const val MAX_EDGE = 2200 // upscale small crops helps; cap huge ones for speed/memory

    /** Extract text from the image at [uri]; null on failure, blank-trimmed empty means "no text". */
    suspend fun extractText(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val decoded = decode(context, uri) ?: return@withContext null
        val bitmap = preprocess(decoded) // grayscale + contrast + upscale — better on photo-ish text
        val dataPath = ensureTessData(context) ?: return@withContext null
        val tess = TessBaseAPI()
        try {
            if (!tess.init(dataPath, LANGUAGES)) return@withContext null
            // Assume a block of text (a status is one paragraph), which reads better than the default.
            tess.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            tess.setImage(bitmap)
            tess.utF8Text?.trim()
        } catch (e: Exception) {
            null
        } finally {
            runCatching { tess.recycle() }
            runCatching { if (bitmap != decoded) bitmap.recycle() }
            runCatching { decoded.recycle() }
        }
    }

    /** Grayscale + contrast boost, and upscale small images — the cheap wins that help Tesseract. */
    private fun preprocess(src: Bitmap): Bitmap {
        val longest = maxOf(src.width, src.height)
        val scale = when {
            longest < 900 -> 2.0f   // upscale small crops so glyphs are big enough to segment
            longest > MAX_EDGE -> MAX_EDGE.toFloat() / longest
            else -> 1.0f
        }
        val w = (src.width * scale).toInt().coerceAtLeast(1)
        val h = (src.height * scale).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // Desaturate, then push contrast so text separates from a busy background.
        val gray = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.6f
        val t = (-0.5f * contrast + 0.5f) * 255f
        val cm = ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, t,
            0f, contrast, 0f, 0f, t,
            0f, 0f, contrast, 0f, t,
            0f, 0f, 0f, 1f, 0f,
        ))
        gray.postConcat(cm)
        paint.colorFilter = ColorMatrixColorFilter(gray)
        canvas.drawBitmap(src, android.graphics.Rect(0, 0, src.width, src.height), android.graphics.Rect(0, 0, w, h), paint)
        return out
    }

    private fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    /** Copy the bundled `tessdata` into files dir once; return the parent path Tesseract expects. */
    private fun ensureTessData(context: Context): String? = runCatching {
        val base = File(context.filesDir, "tesseract")
        val tessdata = File(base, "tessdata").apply { mkdirs() }
        listOf("eng.traineddata", "ara.traineddata").forEach { name ->
            val out = File(tessdata, name)
            if (!out.exists() || out.length() == 0L) {
                context.assets.open("tessdata/$name").use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
            }
        }
        base.absolutePath
    }.getOrNull()
}
