package com.nourtube.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

/** Where NourTube writes screenshots and downloads on the desktop. */
object MediaFiles {
    private val home = File(System.getProperty("user.home"))
    val screenshots = File(home, "NourTube/Screenshots")
    val downloads = File(home, "NourTube/Downloads")
    val recordings = File(home, "NourTube/Recordings")

    fun screenshotFile(): File {
        screenshots.mkdirs()
        return File(screenshots, "shot-${System.currentTimeMillis()}.png")
    }

    fun recordFile(name: String): File {
        recordings.mkdirs()
        val stem = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(50).ifBlank { "recording" }
        return File(recordings, "$stem-${System.currentTimeMillis()}.ts")
    }

    fun downloadFile(name: String, ext: String): File {
        downloads.mkdirs()
        val stem = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60).ifBlank { "nourtube" }
        return File(downloads, "$stem.$ext")
    }
}

/** Native save/open dialogs (AWT), used for import/export of the subscription. */
object FileDialogs {
    fun save(defaultName: String, description: String, ext: String): File? {
        val chooser = JFileChooser().apply {
            dialogTitle = "Export"
            selectedFile = File(defaultName)
            fileFilter = FileNameExtensionFilter(description, ext)
        }
        if (chooser.showSaveDialog(null) != JFileChooser.APPROVE_OPTION) return null
        val chosen = chooser.selectedFile
        return if (chosen.name.endsWith(".$ext", ignoreCase = true)) chosen
        else File(chosen.parentFile, "${chosen.name}.$ext")
    }

    fun open(description: String, ext: String): File? {
        val chooser = JFileChooser().apply {
            dialogTitle = "Import"
            fileFilter = FileNameExtensionFilter(description, ext)
        }
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
}

/**
 * A plain HTTP file download. Works for direct streams (`.ts`, `.mp4`). Note: an Xtream VOD link that
 * redirects to an HLS playlist can't be saved as one playable file this way — that needs segment
 * stitching (ffmpeg), a later addition.
 */
object Downloader {
    private val http = OkHttpClient()

    suspend fun download(url: String, target: File, onProgress: (readBytes: Long, totalBytes: Long) -> Unit): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    val body = resp.body
                    if (!resp.isSuccessful || body == null) return@runCatching false
                    val total = body.contentLength()
                    var read = 0L
                    target.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(1 shl 16)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                read += n
                                onProgress(read, total)
                            }
                        }
                    }
                    true
                }
            }.getOrDefault(false)
        }
}
