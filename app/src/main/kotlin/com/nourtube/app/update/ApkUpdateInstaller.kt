package com.nourtube.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Round 20 in-app update: downloads the new APK from the owner's [RemoteUpdateConfig.downloadUrl]
 * into the app's cache and hands it to the system package installer — so a forced update happens
 * inside the app (with a progress bar) instead of bouncing the user out to a browser.
 *
 * Progress is reported as a 0f..1f fraction (or -1f when the server sends no Content-Length, so the
 * UI can show an indeterminate bar). Everything is best-effort: a failure returns null / false and
 * the caller keeps the blocking dialog up with a retry, never a half-installed state.
 */
object ApkUpdateInstaller {

    /**
     * Downloads [url] to `cacheDir/update/update.apk`, reporting progress. Returns the file or null.
     *
     * The owner hit the failure this rewrite fixes: a 122 MB APK creeping over a throttled mobile
     * connection, sitting at 47% for an hour. The old code made ONE attempt and DELETED the partial
     * file on any failure, so every retry started from byte 0 — and a connection that trickles
     * bytes never trips the 30 s read timeout, so nothing ever failed or recovered.
     *
     * Now: the partial file is KEPT and resumed (`Range: bytes=N-`, GitHub's CDN honors it), an
     * interrupted attempt retries automatically, and the progress bar carries the already-downloaded
     * bytes so a resume continues from 47% instead of jumping back to 0.
     */
    suspend fun download(context: Context, url: String, onProgress: (Float) -> Unit): File? =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            val outFile = File(dir, "update.apk")
            val urlFile = File(dir, "update.apk.url")
            // A partial written by a DIFFERENT url can never be resumed safely — start over.
            if (outFile.exists() && runCatching { urlFile.readText().trim() }.getOrNull() != url) {
                outFile.delete()
            }
            runCatching { urlFile.writeText(url) }
            repeat(MAX_ATTEMPTS) { attempt ->
                if (attempt > 0) runCatching { Thread.sleep(RETRY_BACKOFF_MS * attempt) }
                if (downloadOnce(url, outFile, onProgress)) return@withContext outFile
            }
            null
        }

    /** One download attempt. Keeps any partial bytes in [outFile] so the next attempt resumes. */
    private fun downloadOnce(url: String, outFile: File, onProgress: (Float) -> Unit): Boolean {
        val existing = if (outFile.exists()) outFile.length() else 0L
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return false
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true // GitHub release assets 302 to a CDN
            setRequestProperty("User-Agent", "NourTube-Updater")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        return try {
            val code = connection.responseCode
            val append = when {
                code == HttpURLConnection.HTTP_PARTIAL -> true
                // The server ignored the Range header: restart from zero (file is truncated below).
                code in 200..299 -> false
                // 416: the range start is past the end — the partial may already BE the whole file.
                code == HTTP_RANGE_NOT_SATISFIABLE -> {
                    val total = parseContentRangeTotal(connection.getHeaderField("Content-Range"))
                    if (total != null && total == existing && existing >= MIN_VALID_APK_BYTES) return true
                    outFile.delete()
                    return false
                }
                else -> return false
            }
            val base = if (append) existing else 0L
            val expectedTotal = if (connection.contentLengthLong > 0) base + connection.contentLengthLong else -1L
            connection.inputStream.use { input ->
                java.io.FileOutputStream(outFile, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = base
                    onProgress(if (expectedTotal > 0) (base.toFloat() / expectedTotal).coerceIn(0f, 1f) else -1f)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (expectedTotal > 0) onProgress((written.toFloat() / expectedTotal).coerceIn(0f, 1f))
                    }
                    output.fd.sync()
                }
            }
            // A short read means the connection lied about the length: keep the partial, resume next.
            if (expectedTotal > 0 && outFile.length() != expectedTotal) return false
            // A tiny file is an error page (rate limit / wrong URL), not an APK.
            if (outFile.length() < MIN_VALID_APK_BYTES) {
                outFile.delete()
                return false
            }
            true
        } catch (e: Exception) {
            // The partial stays on disk — the next attempt resumes from it instead of restarting.
            false
        } finally {
            connection.disconnect()
        }
    }

    /** Lowercase hex SHA-256 of [file], streamed so a 100+ MB APK is never held in memory. */
    internal fun sha256Hex(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Muse 5: the install gate for the feed's published hash. When [expectedSha256] is blank
     * the feed published no hash and the download stands as before; when it is set, the file
     * must match it exactly — a mismatch deletes the file (it is not the APK the feed
     * announced: corrupted in transit, or the feed itself was tampered with) and returns
     * false so the caller keeps the update dialog up instead of installing it.
     */
    fun verifyDownloaded(apk: File, expectedSha256: String): Boolean {
        val expected = expectedSha256.trim().lowercase()
        if (expected.isEmpty()) return true
        val matches = runCatching { sha256Hex(apk) }.getOrNull() == expected
        if (!matches) apk.delete()
        return matches
    }

    /** Parses the total from a 416 `Content-Range` header ("bytes STAR/TOTAL" form); null when absent or malformed. */
    internal fun parseContentRangeTotal(header: String?): Long? =
        header?.substringAfter('/', "")?.trim()?.toLongOrNull()?.takeIf { it > 0 }

    /**
     * Launches the system installer for [apk]. On API 26+ the app must first be allowed to install
     * unknown apps; if it isn't, this opens that Settings screen and returns false (the caller keeps
     * the dialog so the user can retry install after granting).
     */
    fun install(context: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
            )
        }.isSuccess
    }

    private const val MIN_VALID_APK_BYTES = 100_000L

    /** Interrupted downloads resume, so retries are cheap; still bounded so a dead URL ends as Failed. */
    private const val MAX_ATTEMPTS = 4
    private const val RETRY_BACKOFF_MS = 2_000L

    /** HttpURLConnection has no constant for 416. */
    private const val HTTP_RANGE_NOT_SATISFIABLE = 416
}
