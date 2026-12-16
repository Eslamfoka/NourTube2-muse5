package com.nourtube.app.phonemedia

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A file handed to NourTube from another app ("Open with" / "Share"), ready to register. */
data class IncomingMedia(val playUri: String, val title: String, val isAudio: Boolean)

/**
 * Reads the phone's video and audio files from MediaStore (v1.16.0, Library › On this phone) and
 * prepares files that other apps open with NourTube.
 *
 * MediaStore rather than walking the filesystem: it is already indexed, it hands out stable
 * `content://media/...` URIs, and it carries duration and size, so listing thousands of files is a
 * couple of queries. Access reuses the permission the WhatsApp saver already asks for ("All files
 * access" on Android 11+); Android 8-10 use the old storage-read permission instead.
 */
@Singleton
class PhoneMediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val resolver get() = context.contentResolver

    /** Whether the list can be read. */
    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** True when access is granted on a settings screen (Android 11+) rather than a runtime prompt. */
    val usesSettingsScreenForAccess: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** The "All files access" settings screen for this app (Android 11+). */
    fun allFilesAccessIntent(): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            .setData(Uri.parse("package:${context.packageName}"))

    /** Every video and audio file MediaStore knows about. Empty without access. */
    suspend fun loadAll(): List<PhoneMediaItem> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext emptyList()
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isAudio = false) +
            query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, isAudio = true)
    }

    @Suppress("DEPRECATION") // DATA is the only folder column below Android 10.
    private fun query(collection: Uri, isAudio: Boolean): List<PhoneMediaItem> {
        val hasRelativePath = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val folderColumn = if (hasRelativePath) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val durationColumn = if (isAudio) MediaStore.Audio.AudioColumns.DURATION else MediaStore.Video.VideoColumns.DURATION
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.SIZE,
            durationColumn,
            folderColumn,
        )
        val storageRoot = Environment.getExternalStorageDirectory().absolutePath
        val items = mutableListOf<PhoneMediaItem>()
        runCatching {
            resolver.query(collection, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val durationCol = cursor.getColumnIndexOrThrow(durationColumn)
                val folderCol = cursor.getColumnIndexOrThrow(folderColumn)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    if (name.startsWith(".")) continue // hidden files (.trashed-..., .pending-...)
                    val rawFolder = cursor.getString(folderCol).orEmpty()
                    val folder = if (hasRelativePath) rawFolder else relativeFolderOf(rawFolder, storageRoot)
                    items += PhoneMediaItem(
                        uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol)).toString(),
                        fileName = name,
                        folderPath = folder,
                        isAudio = isAudio,
                        // DATE_MODIFIED is in SECONDS.
                        modifiedAtMillis = cursor.getLong(modifiedCol) * 1000L,
                        durationMs = cursor.getLong(durationCol),
                        sizeBytes = cursor.getLong(sizeCol),
                    )
                }
            }
        }
        return items
    }

    /** Sized in bytes, not entries: 200 bitmaps of 240 px would be ~45 MB. */
    private val thumbnails = object : LruCache<String, Bitmap>(THUMBNAIL_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** A small preview frame (video) or album art (audio, Android 10+), or null when there is none. */
    @Suppress("DEPRECATION")
    suspend fun thumbnail(item: PhoneMediaItem): Bitmap? {
        thumbnails.get(item.uri)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(item.uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    resolver.loadThumbnail(uri, Size(THUMBNAIL_PX, THUMBNAIL_PX), null)
                } else if (!item.isAudio) {
                    MediaStore.Video.Thumbnails.getThumbnail(
                        resolver, ContentUris.parseId(uri), MediaStore.Video.Thumbnails.MINI_KIND, null,
                    )
                } else {
                    null
                }
            }.getOrNull()
        }
        if (bitmap != null) thumbnails.put(item.uri, bitmap)
        return bitmap
    }

    /**
     * Prepares a file another app opened with NourTube.
     *
     * The URI the other app grants is usually temporary: it dies with the activity, so a queued
     * file would stop playing after a restart. In order of preference:
     * 1. keep the grant, when the sender allowed it to be kept;
     * 2. with storage access, swap it for the same file's MediaStore URI (matched on name + size),
     *    which NourTube can always read;
     * 3. otherwise use it as-is -- it plays now, just not necessarily after a restart.
     */
    suspend fun prepareIncoming(uri: Uri, flags: Int, mimeType: String?): IncomingMedia = withContext(Dispatchers.IO) {
        val (name, size) = nameAndSize(uri)
        val title = titleFromFileName(name ?: uri.lastPathSegment.orEmpty()).ifBlank { uri.toString() }
        val isAudio = isAudioType(mimeType, uri, name)
        if (uri.scheme == "file") return@withContext IncomingMedia(uri.toString(), title, isAudio)
        val persisted = (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0 && runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.isSuccess
        val playUri = when {
            persisted || uri.authority == MediaStore.AUTHORITY -> uri.toString()
            name != null && hasAccess() -> findInMediaStore(name, size) ?: uri.toString()
            else -> uri.toString()
        }
        IncomingMedia(playUri, title, isAudio)
    }

    /**
     * Audio or video? The sender's MIME type first, then the provider's, then the file extension
     * (some file managers send a generic type).
     */
    private fun isAudioType(intentType: String?, uri: Uri, name: String?): Boolean {
        val type = intentType?.takeIf { it.startsWith("audio/") || it.startsWith("video/") }
            ?: runCatching { resolver.getType(uri) }.getOrNull()
        if (type != null && (type.startsWith("audio/") || type.startsWith("video/"))) return type.startsWith("audio/")
        val ext = (name ?: uri.lastPathSegment.orEmpty()).substringAfterLast('.', "").lowercase()
        return ext in AUDIO_EXTENSIONS
    }

    private fun nameAndSize(uri: Uri): Pair<String?, Long?> {
        if (uri.scheme == "file") {
            val file = File(uri.path.orEmpty())
            return file.name to file.length()
        }
        return runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null to null
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else null
                    name to size
                }
        }.getOrNull() ?: (null to null)
    }

    private fun findInMediaStore(name: String, size: Long?): String? {
        val collections = listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
        for (collection in collections) {
            val selection = buildString {
                append("${MediaStore.MediaColumns.DISPLAY_NAME} = ?")
                if (size != null) append(" AND ${MediaStore.MediaColumns.SIZE} = ?")
            }
            val args = listOfNotNull(name, size?.toString()).toTypedArray()
            val found = runCatching {
                resolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), selection, args, null)?.use { cursor ->
                    if (cursor.moveToFirst()) ContentUris.withAppendedId(collection, cursor.getLong(0)).toString() else null
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private companion object {
        const val THUMBNAIL_PX = 240
        val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "wma", "mid", "midi", "3ga")
        const val THUMBNAIL_CACHE_BYTES = 16 * 1024 * 1024
    }
}
