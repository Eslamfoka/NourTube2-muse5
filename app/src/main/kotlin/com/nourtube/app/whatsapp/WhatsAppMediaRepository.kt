package com.nourtube.app.whatsapp

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Where saved copies land, alongside the app's other downloads. */
private const val SAVE_SUBDIRECTORY = "NourTubeDownloads"

private val KEY_GRANTS = stringPreferencesKey("whatsapp_tree_grants")

/** One file WhatsApp has written to the device, as the UI sees it. */
data class WhatsAppMediaItem(
    /** The document URI to read bytes from. Also the stable list key. */
    val uri: Uri,
    val name: String,
    val isVideo: Boolean,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
)

/** What went wrong saving one item, or null on success. */
sealed interface SaveOutcome {
    data class Saved(val displayName: String) : SaveOutcome
    data class Failed(val reason: String) : SaveOutcome
}

/**
 * Reads the media WhatsApp has already written to this phone, and copies it into the gallery.
 *
 * **What this does and doesn't touch.** It reads files WhatsApp itself saved to shared storage —
 * statuses you have already viewed (WhatsApp caches them for about a day, then deletes them) and
 * photos/videos received in chats that WhatsApp wrote to disk. It reads nothing from WhatsApp's
 * private data, opens no database, and never touches view-once media, which WhatsApp deliberately
 * does not persist.
 *
 * **Why it's built on SAF.** Since Android 11 an app can't reach another app's folders by file path;
 * `Android/media/<package>/` is readable only through a folder grant the user makes themselves in
 * the system picker. That's a feature, not an obstacle to route around: the permission dialog is
 * where the user actually consents, so the flow is "tap Grant, pick the folder, we remember it"
 * ([rememberGrant] persists it across restarts).
 */
@Singleton
class WhatsAppMediaRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    @WhatsAppDataStore private val dataStore: DataStore<Preferences>,
) {

    /** Storage-relative paths the user has granted, newest first. */
    val grants: Flow<List<String>> = dataStore.data.map { decodeGrants(it[KEY_GRANTS]) }

    /**
     * The picker intent for [folderPath], opened at that folder so the user isn't asked to navigate
     * to `Android/media/com.whatsapp/WhatsApp/Media/.Statuses` by hand.
     */
    fun folderPickerIntent(folderPath: String): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, documentUriForPath(folderPath))
        }

    /**
     * Persist a grant the user just made. Takes the persistable read permission so it survives a
     * reboot — without that the user would be re-picking the folder every launch.
     *
     * Returns the storage-relative path granted, or null if the URI wasn't an external-storage tree
     * this can use (so the caller can say so rather than silently listing nothing).
     */
    suspend fun rememberGrant(treeUri: Uri): String? {
        val path = pathOfTreeUri(treeUri) ?: return null
        runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        dataStore.edit { prefs ->
            val current = decodeGrants(prefs[KEY_GRANTS])
            prefs[KEY_GRANTS] = encodeGrants(listOf(path) + current.filterNot { it == path })
        }
        return path
    }

    suspend fun forgetGrants() {
        dataStore.edit { it[KEY_GRANTS] = "" }
    }

    /**
     * Whether the app holds "All files access" (`MANAGE_EXTERNAL_STORAGE`).
     *
     * 0.23.x auto-folder: with this permission the app reads WhatsApp's status folder DIRECTLY by
     * path, so the user never has to find and grant a folder in the system picker — the one thing
     * that stumped people. It's a single toggle in system settings instead of navigating six levels
     * to a hidden `.Statuses` folder. Always false below Android 11, where the old storage model
     * applies and the SAF path is used instead.
     */
    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    /** The system screen where the user flips the "All files access" toggle for this app. */
    fun allFilesAccessIntent(): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            .setData(android.net.Uri.parse("package:${context.packageName}"))

    /** Whether [folderPath] can be read — via All-files-access (any folder) or a held SAF grant. */
    suspend fun hasAccessTo(folderPath: String): Boolean =
        hasAllFilesAccess() || currentGrants().any { grantCovers(it, folderPath) }

    /**
     * List a folder directly from the filesystem, used when All-files-access is held. Reads
     * `<external storage>/<folderPath>` with the plain `File` API — no SAF, no picker, no grant.
     * Empty if the folder doesn't exist (WhatsApp not installed, or no statuses right now).
     */
    private fun listMediaDirect(folderPath: String): List<WhatsAppMediaItem> {
        val dir = File(Environment.getExternalStorageDirectory(), folderPath)
        val files = runCatching { dir.listFiles() }.getOrNull() ?: return emptyList()
        return files.filter { it.isFile && isSaveableWhatsAppMedia(it.name) }.map { file ->
            WhatsAppMediaItem(
                uri = Uri.fromFile(file),
                name = file.name,
                isVideo = isWhatsAppVideo(file.name),
                sizeBytes = file.length(),
                lastModifiedMillis = file.lastModified(),
            )
        }.sortedByDescending { it.lastModifiedMillis }
    }

    /**
     * Every media file in [folderPath], newest first, or an empty list when there's no grant
     * covering it.
     *
     * Queries the documents provider directly rather than walking `DocumentFile`: a status folder
     * holds a few hundred files, and `DocumentFile.listFiles()` makes a separate IPC round trip per
     * file, which is the difference between an instant grid and a visible stall.
     */
    suspend fun listMedia(folderPath: String): List<WhatsAppMediaItem> = withContext(Dispatchers.IO) {
        // Prefer the direct-path read when All-files-access is held — no SAF grant needed at all.
        if (hasAllFilesAccess()) return@withContext listMediaDirect(folderPath)
        val grant = currentGrants().firstOrNull { grantCovers(it, folderPath) } ?: return@withContext emptyList()
        val treeUri = treeUriForPath(grant)
        // The grant may be on an ancestor, so address the wanted folder as a child document of it.
        val folderDocumentId = "primary:$folderPath"
        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, folderDocumentId)
        }.getOrNull() ?: return@withContext emptyList()

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val items = mutableListOf<WhatsAppMediaItem>()
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    if (!isSaveableWhatsAppMedia(name)) continue
                    items += WhatsAppMediaItem(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId),
                        name = name,
                        isVideo = isWhatsAppVideo(name),
                        sizeBytes = if (cursor.isNull(2)) 0L else cursor.getLong(2),
                        lastModifiedMillis = if (cursor.isNull(3)) 0L else cursor.getLong(3),
                    )
                }
            }
        }
        items.sortedByDescending { it.lastModifiedMillis }
    }

    /**
     * Copy [item] into the gallery (Movies or Pictures / NourTubeDownloads).
     *
     * Written through MediaStore with `IS_PENDING`, the same way the app's other downloads are, so a
     * copy interrupted halfway never appears as a playable-looking broken file — the entry is deleted
     * instead.
     */
    suspend fun save(item: WhatsAppMediaItem): SaveOutcome = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = savedWhatsAppFileName(item.name, System.currentTimeMillis())
        val collection = if (item.isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relativeRoot = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$relativeRoot/$SAVE_SUBDIRECTORY")
            put(MediaStore.MediaColumns.MIME_TYPE, whatsAppMimeType(item.name))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val target = runCatching { resolver.insert(collection, values) }.getOrNull()
            ?: return@withContext SaveOutcome.Failed("Couldn't create the file in your gallery.")

        return@withContext try {
            resolver.openInputStream(item.uri).use { input ->
                if (input == null) error("WhatsApp wouldn't open ${item.name}")
                resolver.openOutputStream(target).use { output ->
                    if (output == null) error("Couldn't write to the gallery")
                    input.copyTo(output, DEFAULT_BUFFER_SIZE)
                }
            }
            resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            SaveOutcome.Saved(displayName)
        } catch (e: Exception) {
            runCatching { resolver.delete(target, null, null) }
            SaveOutcome.Failed(
                e.message?.takeIf { it.isNotBlank() }
                    ?: "Couldn't save ${item.name}. The status may have expired.",
            )
        }
    }

    /**
     * Prepare [item] for sharing: copy its bytes into a private cache folder and hand back a
     * `content://…/fileprovider` URI another app can read.
     *
     * WhatsApp's own URIs can't be shared directly — a `file://` one throws `FileUriExposedException`
     * on Android 7+, and a SAF document URI from the external-storage provider isn't readable by the
     * app the user shares to. Copying through our own FileProvider sidesteps both. Null if the copy
     * fails (e.g. the status expired between listing and sharing).
     */
    suspend fun shareUri(item: WhatsAppMediaItem): Uri? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "whatsapp-share").apply { mkdirs() }
        // Overwrite a single reused name per share so the cache doesn't grow unbounded.
        val outFile = File(dir, savedWhatsAppFileName(item.name, item.lastModifiedMillis))
        val copied = runCatching {
            context.contentResolver.openInputStream(item.uri).use { input ->
                if (input == null) return@runCatching false
                outFile.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            }
            true
        }.getOrDefault(false)
        if (!copied) return@withContext null
        runCatching {
            androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", outFile,
            )
        }.getOrNull()
    }

    /** The MIME type to advertise when sharing [item], derived from its filename. */
    fun shareMimeType(item: WhatsAppMediaItem): String = whatsAppMimeType(item.name)

    /** A one-shot read of the persisted grants (`data.first()`, not `edit`, which would write). */
    private suspend fun currentGrants(): List<String> = grants.first()
}

internal fun encodeGrants(paths: List<String>): String = paths.joinToString("\n")

internal fun decodeGrants(raw: String?): List<String> =
    raw?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
