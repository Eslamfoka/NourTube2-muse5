package com.nourtube.app.player

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val SCREENSHOTS_SUBDIRECTORY = "NourTube"

/**
 * Cap on the sanitized-title portion of the generated filename. Without this, a pathologically
 * long title (e.g. hundreds/thousands of characters) could produce a filename that exceeds
 * filesystem limits and cause the MediaStore insert to fail unnecessarily.
 */
private const val MAX_SANITIZED_TITLE_LENGTH = 200

/** Characters that are invalid (or awkward) in a filename across common filesystems. */
private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

/**
 * Builds the display filename for a screenshot, combining a filesystem-safe version of
 * [videoTitle] with [timestampMillis] so repeated captures of the same video don't collide.
 *
 * Extracted as a pure function so the sanitization/formatting logic is unit-testable without
 * touching MediaStore or any Android runtime API.
 */
fun screenshotFileName(videoTitle: String, timestampMillis: Long): String {
    val sanitizedTitle = videoTitle
        .trim()
        .replace(INVALID_FILENAME_CHARS, "_")
        .ifBlank { "screenshot" }
        .take(MAX_SANITIZED_TITLE_LENGTH)
    return "${sanitizedTitle}_$timestampMillis.jpg"
}

/**
 * Persists captured video frames as JPEGs under the shared Pictures/NourTube directory via
 * [MediaStore], following scoped-storage conventions.
 *
 * No `WRITE_EXTERNAL_STORAGE` permission is required: inserting through
 * [MediaStore.Images.Media.EXTERNAL_CONTENT_URI] with a `RELATIVE_PATH` is the scoped-storage
 * compliant approach on API 29+, which covers this app's targetSdk (34). Devices on this
 * module's minSdk floor (26-28, pre-scoped-storage) are treated as unsupported for this feature
 * rather than adding a legacy `WRITE_EXTERNAL_STORAGE` file-write fallback — see the report for
 * the rationale.
 */
class ScreenshotSaver @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    suspend fun save(bitmap: Bitmap, videoTitle: String): Uri? = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext null
        }

        // The whole body (including the MediaStore `insert` call) is wrapped so that any
        // ContentResolver/MediaStore exception (e.g. a rejected insert) results in the same
        // "null = failure, show error Snackbar" contract as the pre-API-29 case above, instead
        // of propagating up through PlayerViewModel.captureScreenshot's viewModelScope.launch
        // and crashing the app.
        runCatching {
            val contentValues = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, screenshotFileName(videoTitle, System.currentTimeMillis()))
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$SCREENSHOTS_SUBDIRECTORY")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: return@withContext null

            runCatching {
                val stream = resolver.openOutputStream(uri) ?: error("Unable to open output stream for $uri")
                stream.use { output -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output) }
            }.fold(
                onSuccess = { uri },
                onFailure = {
                    resolver.delete(uri, null, null)
                    null
                },
            )
        }.getOrNull()
    }
}
