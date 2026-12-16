package com.nourtube.app.dashboard

import com.nourtube.app.BuildAudience
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** The `feedback` collection: user-submitted problem reports the owner reads on the dashboard. */
const val FEEDBACK_COLLECTION = "feedback"

/** Largest attached image, base64'd, that fits comfortably under Firestore's ~1 MB document cap. */
private const val MAX_IMAGE_BASE64_CHARS = 700_000

/** Longest edge an attached screenshot is scaled to before compressing — keeps the doc small. */
private const val MAX_IMAGE_EDGE_PX = 1080

/**
 * Lets a user report a problem — a description and, optionally, a screenshot — and delivers it to the
 * owner **without exposing any of the owner's contact details.**
 *
 * The report is written to Firestore's `feedback` collection, which the owner reads on their
 * dashboard (and is notified about). There is no email address, phone number, or any owner identity
 * anywhere in the app or the message — the user just writes, attaches, and submits; it lands in the
 * owner's private Firebase, which only the owner can read (the security rules gate reads to the
 * owner's account). Writes are anonymous, matching the rest of this backend.
 *
 * An attached image is scaled down and JPEG-compressed on device, then base64'd into the document.
 * That keeps everything in one Firestore write with no Firebase Storage bucket to set up; if a photo
 * is still too big after compression it's dropped and the text is sent alone rather than failing the
 * whole report.
 */
@Singleton
class FeedbackRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: FirestoreClient,
) {
    /**
     * Submit [text] with an optional screenshot at [imageUri]. Returns whether it was delivered.
     * Best-effort image: a photo that won't compress small enough is omitted, not fatal.
     */
    suspend fun submit(text: String, imageUri: Uri?): Boolean = withContext(Dispatchers.IO) {
        if (text.isBlank()) return@withContext false
        val imageBase64 = imageUri?.let { runCatching { compressToBase64(it) }.getOrNull() }
        val fields = buildMap<String, Any?> {
            put("text", text.trim().take(4000))
            put("device", "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            put("android", android.os.Build.VERSION.RELEASE.orEmpty())
            put("build", BuildAudience.ID)
            put("createdAtMs", System.currentTimeMillis())
            put("hasImage", imageBase64 != null)
            if (imageBase64 != null) put("imageBase64", imageBase64)
        }
        client.setDocument(FEEDBACK_COLLECTION, UUID.randomUUID().toString(), fields)
    }

    /** Decode, scale to [MAX_IMAGE_EDGE_PX], JPEG-compress and base64. Null if it can't be made small. */
    private fun compressToBase64(uri: Uri): String? {
        val original = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it)
        } ?: return null
        val scaled = scaleDown(original)
        var quality = 70
        while (quality >= 30) {
            val bytes = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            if (b64.length <= MAX_IMAGE_BASE64_CHARS) return b64
            quality -= 15
        }
        return null // even at low quality it's too big — send the text without it
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_IMAGE_EDGE_PX) return bitmap
        val ratio = MAX_IMAGE_EDGE_PX.toFloat() / longest
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt(), (bitmap.height * ratio).toInt(), true)
    }
}
