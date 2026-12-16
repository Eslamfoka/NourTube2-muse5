package com.nourtube.app.feature.downloads

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File

/**
 * "Open folder" and "Share" for a saved download (owner request: each Download Manager row gets
 * both buttons next to Open / Delete from phone / Remove).
 *
 * Saved files live in MediaStore (Movies/NourTube, Music/NourTube) or in the user's SAF-chosen
 * folder. There is no universal "show this folder" intent, so Open folder tries the two forms
 * file managers actually handle and reports failure so the caller can show the path instead.
 */
internal object SavedFileActions {

    /** True when this install can still open the saved file for reading. */
    fun canRead(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { } != null
    }.getOrDefault(false)

    /** Opens the system share sheet for the file (e.g. send the video to WhatsApp). */
    fun share(context: Context, uri: Uri) {
        val mime = context.contentResolver.getType(uri) ?: "video/*"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.dlm_share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (e: ActivityNotFoundException) {
            // A chooser always resolves on Android; nothing sensible to do but ignore.
        }
    }

    /**
     * Opens the folder containing [uri] in a file manager. Returns false when no installed app
     * took either intent; the caller then shows [folderLabel] so the user can find it by hand.
     */
    fun openFolder(context: Context, uri: Uri, folderTreeUri: String?): Boolean {
        for (intent in folderIntents(context, uri, folderTreeUri)) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: ActivityNotFoundException) {
            } catch (e: SecurityException) {
            }
        }
        return false
    }

    /** Human-readable folder for the fallback toast: "Movies/NourTube" or the SAF folder name. */
    fun folderLabel(context: Context, uri: Uri, folderTreeUri: String?): String? {
        if (uri.authority == "media") {
            relativePath(context, uri)?.let { return it.trim('/') }
        }
        return folderTreeUri?.let { Uri.parse(it).lastPathSegment?.substringAfter(':') }
    }

    private fun folderIntents(context: Context, uri: Uri, folderTreeUri: String?): List<Intent> {
        val out = ArrayList<Intent>()
        if (uri.authority == "media") {
            val rel = relativePath(context, uri)?.trim('/')
            if (!rel.isNullOrEmpty()) {
                // The system Files app (and most OEM managers) can view a storage document URI
                // for a directory.
                val doc = DocumentsContract.buildDocumentUri(
                    "com.android.externalstorage.documents",
                    "primary:$rel",
                )
                out += Intent(Intent.ACTION_VIEW).setDataAndType(doc, "vnd.android.document/directory")
                // Other managers only understand the classic resource/folder form.
                out += Intent(Intent.ACTION_VIEW).setDataAndType(
                    Uri.fromFile(File(Environment.getExternalStorageDirectory(), rel)),
                    "resource/folder",
                )
            }
        } else if (folderTreeUri != null) {
            // A SAF-chosen folder: the tree the user picked IS the folder.
            out += Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse(folderTreeUri), "vnd.android.document/directory")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return out
    }

    /** MediaStore RELATIVE_PATH ("Movies/NourTube/"); needs API 29, null below or when unreadable. */
    private fun relativePath(context: Context, uri: Uri): String? {
        if (Build.VERSION.SDK_INT < 29) return null
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.RELATIVE_PATH),
                null, null, null,
            )?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }
        }.getOrNull()
    }
}
