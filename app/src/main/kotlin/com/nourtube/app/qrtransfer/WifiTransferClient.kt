package com.nourtube.app.qrtransfer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** What the URL in the QR turned into. */
sealed interface WifiDownload {
    data class Success(val name: String, val kind: PayloadKind, val payload: ByteArray) : WifiDownload
    data class Failure(val reason: String) : WifiDownload
}

/**
 * Downloads the file the sender is serving, given the URL scanned from its QR code.
 *
 * The QR carries only this URL, so the camera's job is over in the instant it reads one small
 * static code — the transfer itself runs over Wi-Fi at network speed with the phones put down. That
 * is the whole point of the Wi-Fi path over the optical one.
 */
object WifiTransferClient {

    /** Anything longer than this and the sender is gone or the network is wrong — say so, don't hang. */
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 20_000

    /**
     * A URL is one of ours only if it looks exactly like what [WifiTransferServer.start] produces.
     * The camera sees every QR in the world, and following an arbitrary scanned URL would turn this
     * screen into a way to make the app fetch anything an attacker can put on a poster.
     */
    fun isTransferUrl(text: String): Boolean =
        Regex("^http://(\\d{1,3}\\.){3}\\d{1,3}:\\d{1,5}/[0-9a-f]{32}$").matches(text.trim())

    suspend fun download(
        url: String,
        onProgress: (bytesRead: Long, total: Long) -> Unit,
    ): WifiDownload = withContext(Dispatchers.IO) {
        if (!isTransferUrl(url)) return@withContext WifiDownload.Failure("That QR isn't a NourTube transfer.")
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return@withContext WifiDownload.Failure("Couldn't reach the sender.")
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "GET"
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return@withContext WifiDownload.Failure(
                    "The sender refused the request (${connection.responseCode}). Try showing the code again.",
                )
            }
            val total = connection.contentLengthLong.coerceAtLeast(0)
            val name = connection.getHeaderField("X-NourTube-Name")?.takeIf { it.isNotBlank() } ?: "received.bin"
            val kind = PayloadKind.entries
                .firstOrNull { it.name == connection.getHeaderField("X-NourTube-Kind") }
                ?: PayloadKind.File

            val buffer = ByteArray(64 * 1024)
            val out = ByteArrayOutputStream(if (total in 1..(64 * 1024 * 1024)) total.toInt() else 64 * 1024)
            var read = 0L
            connection.inputStream.use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    read += n
                    onProgress(read, total)
                }
            }
            if (total > 0 && read != total) {
                // A short read means the connection dropped; saving a truncated file silently would
                // be worse than reporting it, because the user would only find out when it fails to open.
                return@withContext WifiDownload.Failure("Transfer cut short — moved out of range? Try again.")
            }
            WifiDownload.Success(name, kind, out.toByteArray())
        } catch (e: Exception) {
            WifiDownload.Failure("Transfer failed: ${e.message ?: "connection lost"}")
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}
