package com.nourtube.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Whole-app backup & restore (Round 8, user request after losing data on a reinstall).
 *
 * Every piece of user data in NourTube — YouTube-side subscriptions/likes/history/playlists/watch
 * later/search history AND the IPTV credentials/favorites/positions/parental settings — lives in
 * Preferences DataStore files under `files/datastore/`. So a complete backup is simply a zip of
 * that directory, written to the shared Downloads folder where it survives uninstalls; restore
 * unpacks it back and the caller restarts the process (DataStore instances cache aggressively, so
 * swapping files under a live process isn't safe — a fresh start reads everything cleanly).
 */
object AppBackup {

    private const val BACKUP_PREFIX = "NourTube-backup-"

    /**
     * NourTube2 (R1): the IPTV login must never land in a plain file in Downloads. The credentials
     * DataStore is excluded from backups, so after a restore the user signs in to IPTV again.
     */
    private const val CREDENTIALS_FILE = "iptv_credentials.preferences_pb"

    private fun datastoreDir(context: Context): File = File(context.filesDir, "datastore")

    /**
     * Zips all DataStore files into Downloads. Returns the backup's display name.
     *
     * Needs API 29+: `MediaStore.Downloads` is where a file can be written to the user's Downloads
     * folder without the legacy storage permission, and it doesn't exist before Android 10.
     *
     * The version check is an early `return` rather than the `check(...)` it used to be. Behaviour is
     * identical — both give the caller a `Result.failure` carrying the same message — but lint's
     * NewApi detector understands an `if`/`return` guard and does not understand `check`, so the old
     * form was reported as a genuine "field requires API 29" error. It was a false positive, but a
     * standing false positive is worse than useless: it teaches you to skim past the warning that
     * one day isn't false.
     */
    fun backup(context: Context): Result<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(IllegalStateException("Backup needs Android 10 or newer"))
        }
        return runCatching {
            val dir = datastoreDir(context)
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".preferences_pb") && f.name != CREDENTIALS_FILE }.orEmpty()
            check(files.isNotEmpty()) { "Nothing to back up yet" }

            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            val displayName = "$BACKUP_PREFIX$stamp.zip"
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Couldn't create the backup file")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    ZipOutputStream(out).use { zip ->
                        files.forEach { file ->
                            zip.putNextEntry(ZipEntry(file.name))
                            file.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                }
            } ?: error("Couldn't write the backup file")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        displayName
        }
    }

    /**
     * Restores DataStore files from a backup zip picked by the user. Returns how many files were
     * restored; the CALLER must restart the process afterwards. Only flat `*.preferences_pb`
     * entries are accepted (zip-path-traversal guard — an entry may not name a path).
     */
    fun restore(context: Context, backupUri: Uri): Result<Int> = runCatching {
        val dir = datastoreDir(context).apply { mkdirs() }
        var restored = 0
        context.contentResolver.openInputStream(backupUri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val safe = !entry.isDirectory &&
                        name.endsWith(".preferences_pb") &&
                        name != CREDENTIALS_FILE &&
                        !name.contains('/') && !name.contains('\\') && !name.contains("..")
                    if (safe) {
                        File(dir, name).outputStream().use { zip.copyTo(it) }
                        restored++
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        } ?: error("Couldn't open the backup file")
        check(restored > 0) { "That file doesn't look like a NourTube backup" }
        restored
    }
}
