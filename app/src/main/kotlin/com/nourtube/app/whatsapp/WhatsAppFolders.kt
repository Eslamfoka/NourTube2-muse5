package com.nourtube.app.whatsapp

import android.net.Uri
import android.provider.DocumentsContract

/** The `content://` authority for the device's own shared storage, which is where WhatsApp writes. */
private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/** Document-id prefix for the primary (built-in) volume. */
private const val PRIMARY_VOLUME = "primary:"

/**
 * Which WhatsApp is being read from. Both apps write the same folder layout under their own package
 * directory, so everything else about them is identical.
 */
enum class WhatsAppSource(
    val label: String,
    val packageName: String,
    /** Folder name WhatsApp creates under `Android/media/<package>/`. */
    private val appFolder: String,
) {
    Standard("WhatsApp", "com.whatsapp", "WhatsApp"),
    Business("WhatsApp Business", "com.whatsapp.w4b", "WhatsApp Business"),
    ;

    /** `Android/media/com.whatsapp/WhatsApp/Media` — the root of everything this app can read. */
    val mediaRoot: String get() = "Android/media/$packageName/$appFolder/Media"

    /**
     * Where WhatsApp caches the statuses you've viewed. Hidden (leading dot) so the gallery ignores
     * it, and pruned by WhatsApp itself roughly a day after viewing — which is exactly why saving
     * one is worth doing at all.
     */
    val statusesPath: String get() = "$mediaRoot/.Statuses"

    /**
     * Media received in chats, already written to disk by WhatsApp. Videos and images are separate
     * folders; both are listed together in the UI.
     */
    val chatFolders: List<String>
        get() = listOf("$mediaRoot/$appFolder Video", "$mediaRoot/$appFolder Images")
}

/**
 * What the WhatsApp saver is showing. [Statuses] and [ChatMedia] are folders of files; [Text] is not
 * a folder at all — text statuses aren't stored as files, so it lists what the accessibility service
 * captured (see [CapturedTextStore]).
 */
enum class WhatsAppFolderKind { Statuses, ChatMedia, Text }

/**
 * A `content://` document URI for [relativePath] on the primary volume.
 *
 * Used as `EXTRA_INITIAL_URI` so the folder picker opens *at* the right folder rather than at the
 * top of storage — on Android 11+ the user has to grant access to `Android/media/...` themselves,
 * and asking them to navigate six levels down by hand is how a feature like this gets abandoned
 * halfway. Pure.
 */
fun documentUriForPath(relativePath: String): Uri =
    DocumentsContract.buildDocumentUri(EXTERNAL_STORAGE_AUTHORITY, PRIMARY_VOLUME + relativePath)

/**
 * The tree URI that a granted folder produces, for [relativePath]. Compared against what the picker
 * returns so a wrong-folder grant can be spotted and explained rather than silently listing nothing.
 * Pure.
 */
fun treeUriForPath(relativePath: String): Uri =
    DocumentsContract.buildTreeDocumentUri(EXTERNAL_STORAGE_AUTHORITY, PRIMARY_VOLUME + relativePath)

/**
 * The storage-relative path a granted tree URI points at, or null if it isn't an external-storage
 * tree on the primary volume. `content://…/tree/primary%3AAndroid%2Fmedia%2F…` -> `Android/media/…`.
 * Pure.
 */
fun pathOfTreeUri(treeUri: Uri): String? {
    if (treeUri.authority != EXTERNAL_STORAGE_AUTHORITY) return null
    val documentId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
    if (!documentId.startsWith(PRIMARY_VOLUME)) return null
    return documentId.removePrefix(PRIMARY_VOLUME).trim('/')
}

/**
 * Whether a granted tree at [grantedPath] can reach [wantedPath] — true when it *is* that folder or
 * an ancestor of it.
 *
 * Some Android builds won't let the picker return a hidden folder like `.Statuses` directly, so the
 * user may land on `Media` or even the WhatsApp root instead. A grant on an ancestor still gives
 * read access to everything beneath it, so it's accepted rather than rejected as "wrong folder".
 * Pure.
 */
fun grantCovers(grantedPath: String, wantedPath: String): Boolean {
    val granted = grantedPath.trim('/')
    val wanted = wantedPath.trim('/')
    if (granted.isEmpty()) return false
    return wanted == granted || wanted.startsWith("$granted/")
}

/** Video extensions WhatsApp writes. Anything else with a media extension is treated as an image. */
private val VIDEO_EXTENSIONS = setOf("mp4", "3gp", "mkv", "avi", "mov", "webm")

private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")

/**
 * Whether [fileName] is media worth showing. WhatsApp's status folder also holds `.nomedia`, thumbnail
 * databases and stray journal files; listing those as "statuses" makes the grid look broken. Pure.
 */
fun isSaveableWhatsAppMedia(fileName: String): Boolean {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    if (fileName.startsWith(".")) return false
    return extension in VIDEO_EXTENSIONS || extension in IMAGE_EXTENSIONS
}

/** Whether [fileName] is a video (as opposed to an image). Pure. */
fun isWhatsAppVideo(fileName: String): Boolean =
    fileName.substringAfterLast('.', "").lowercase() in VIDEO_EXTENSIONS

/**
 * The MIME type to hand MediaStore when saving [fileName]. WhatsApp's own MIME reporting through
 * the documents provider is inconsistent (plenty of statuses come back as
 * `application/octet-stream`), so it's derived from the extension instead — a wrong MIME here means
 * the saved file doesn't show up in the gallery. Pure.
 */
fun whatsAppMimeType(fileName: String): String {
    return when (val extension = fileName.substringAfterLast('.', "").lowercase()) {
        "mp4", "3gp" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "avi" -> "video/x-msvideo"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "bmp" -> "image/bmp"
        else -> if (extension in VIDEO_EXTENSIONS) "video/mp4" else "image/jpeg"
    }
}

/**
 * The name a saved copy gets in the gallery.
 *
 * WhatsApp's own filenames are opaque (`STATUS-20260726-WA0007.mp4`), and two statuses saved from
 * different chats can collide, so the original stem is kept for recognisability and the save time
 * appended to keep it unique. Pure.
 */
fun savedWhatsAppFileName(originalName: String, savedAtMillis: Long): String {
    val extension = originalName.substringAfterLast('.', "")
    val stem = originalName.substringBeforeLast('.', originalName)
        .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        .take(60)
        .ifBlank { "whatsapp" }
    return if (extension.isBlank()) "${stem}_$savedAtMillis" else "${stem}_$savedAtMillis.$extension"
}
