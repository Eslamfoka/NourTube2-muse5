package com.nourtube.app.phonemedia

/**
 * One video or audio file on the phone, as listed by Library › On this phone (v1.16.0).
 *
 * Pure Kotlin on purpose: the grouping, ordering and search rules below are what the owner asked
 * for ("by folder, newest first, search by name"), and keeping them free of `android.*` makes them
 * plain unit-testable functions.
 */
data class PhoneMediaItem(
    /** `content://media/...` URI -- stable across restarts, which is what the queue relies on. */
    val uri: String,
    /** File name with its extension, e.g. `VID-20261101-WA0003.mp4`. */
    val fileName: String,
    /** Folder relative to the storage root with a trailing slash, e.g. `DCIM/Camera/`; `""` for the root. */
    val folderPath: String,
    val isAudio: Boolean,
    val modifiedAtMillis: Long,
    val durationMs: Long,
    val sizeBytes: Long,
) {
    /** What the list and the player show: the file name without its extension. */
    val title: String get() = titleFromFileName(fileName)

    /** The folder's own name (`Camera`), or `""` for files in the storage root. */
    val folderName: String get() = folderNameFromPath(folderPath)
}

/** A folder holding at least one media file, its files newest first. */
data class PhoneMediaFolder(
    val path: String,
    val name: String,
    val items: List<PhoneMediaItem>,
) {
    val latestModifiedMillis: Long get() = items.maxOfOrNull { it.modifiedAtMillis } ?: 0L
    val videoCount: Int get() = items.count { !it.isAudio }
    val audioCount: Int get() = items.count { it.isAudio }
}

/** The All / Videos / Audio chips above the list. */
enum class PhoneMediaFilter { All, Video, Audio }

fun List<PhoneMediaItem>.filteredBy(filter: PhoneMediaFilter): List<PhoneMediaItem> = when (filter) {
    PhoneMediaFilter.All -> this
    PhoneMediaFilter.Video -> filter { !it.isAudio }
    PhoneMediaFilter.Audio -> filter { it.isAudio }
}

/** Newest first; ties broken by name so the order never jumps between refreshes. */
fun List<PhoneMediaItem>.newestFirst(): List<PhoneMediaItem> =
    sortedWith(compareByDescending<PhoneMediaItem> { it.modifiedAtMillis }.thenBy { it.fileName.lowercase() })

/**
 * Groups [items] by folder. Files inside a folder are newest first; folders are ordered by their
 * newest file, so the folder you just recorded or received into is at the top.
 */
fun groupIntoFolders(items: List<PhoneMediaItem>): List<PhoneMediaFolder> =
    items.groupBy { it.folderPath }
        .map { (path, files) -> PhoneMediaFolder(path, folderNameFromPath(path), files.newestFirst()) }
        .sortedWith(compareByDescending<PhoneMediaFolder> { it.latestModifiedMillis }.thenBy { it.name.lowercase() })

/**
 * Search by file name across every folder. Every word of [query] must appear (in any order,
 * ignoring case), so "wa 2026" finds `VID-2026...-WA0003.mp4`. Results are newest first.
 */
fun searchPhoneMedia(items: List<PhoneMediaItem>, query: String): List<PhoneMediaItem> {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return items.filter { item ->
        val name = item.fileName.lowercase()
        words.all { it in name }
    }.newestFirst()
}

/** `holiday.clip.mp4` -> `holiday.clip`; a name without an extension is returned unchanged. */
fun titleFromFileName(fileName: String): String {
    val dot = fileName.lastIndexOf('.')
    return if (dot > 0) fileName.substring(0, dot) else fileName
}

/** `DCIM/Camera/` -> `Camera`; `""` (storage root) -> `""`. Works with or without a trailing slash. */
fun folderNameFromPath(path: String): String =
    path.trimEnd('/').substringAfterLast('/')

/**
 * The folder part of an absolute file path, relative to the storage root, in MediaStore's
 * `RELATIVE_PATH` form (trailing slash). Used on Android 9 and below, where only `DATA` exists.
 * `/storage/emulated/0/DCIM/Camera/a.mp4` -> `DCIM/Camera/`.
 */
fun relativeFolderOf(absolutePath: String, storageRoot: String): String {
    val root = storageRoot.trimEnd('/') + "/"
    val parent = absolutePath.substringBeforeLast('/', missingDelimiterValue = "")
    if (!(parent + "/").startsWith(root)) return if (parent.isEmpty()) "" else "$parent/"
    val relative = (parent + "/").removePrefix(root)
    return relative
}
