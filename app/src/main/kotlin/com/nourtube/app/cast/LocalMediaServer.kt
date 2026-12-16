package com.nourtube.app.cast

import android.content.Context
import java.io.Closeable
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * Serves a **local file** to the TV over HTTP, with byte-range support — what makes casting a
 * *downloaded* video (and its subtitles) possible at all.
 *
 * A renderer cannot open a `content://` or a filesystem path; it fetches an `http://` URL over the
 * network. So casting a download means the phone briefly becomes a web server on the Wi-Fi.
 *
 * **Range support is the part that matters.** TVs seek by issuing `Range: bytes=…`, and a server
 * that ignores it either fails the seek or restarts the video from zero. [parseRangeHeader] is pure
 * and unit-tested; this class is the socket around it.
 *
 * ## Scope, deliberately narrow — the same rules as `WifiTransferServer`
 *
 * One file per server instance, reachable only via an unguessable 128-bit token, with no directory
 * listing, no second route and no path traversal: the only thing this can ever serve is the file it
 * was constructed with. It lives exactly as long as the cast does — [close] stops the thread and
 * frees the port — so the phone is not left listening after the video ends.
 *
 * A second registered path serves the subtitle file when there is one, under the same token.
 */
class LocalMediaServer(
    private val videoFile: java.io.File,
    private val videoMimeType: String,
    private val subtitleFile: java.io.File? = null,
) : Closeable {

    private val token: String = buildString {
        repeat(2) { append(Random.nextLong().toULong().toString(16).padStart(16, '0')) }
    }

    private var serverSocket: ServerSocket? = null

    /** The URL to hand the renderer for the video, or null if the server could not start. */
    var videoUrl: String? = null
        private set

    /** The URL for the subtitle track, when one was supplied. */
    var subtitleUrl: String? = null
        private set

    /**
     * Binds a port and starts serving. Returns false when there is no usable Wi-Fi address — a cast
     * needs the phone and the TV on the same network, and saying so early beats a silent failure.
     */
    fun start(): Boolean {
        val address = localWifiAddress() ?: return false
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return false
        serverSocket = socket
        val base = "http://$address:${socket.localPort}/$token"
        videoUrl = "$base/video"
        subtitleUrl = subtitleFile?.let { "$base/subtitle" }
        thread(isDaemon = true, name = "nourtube-cast-server") { acceptLoop(socket) }
        return true
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: return
            // A thread per request: a TV commonly opens a second connection to probe before it
            // commits to playing, and that must not queue behind the one streaming the video.
            thread(isDaemon = true) { runCatching { serve(client) }; runCatching { client.close() } }
        }
    }

    private fun serve(client: Socket) {
        val reader = client.getInputStream().bufferedReader()
        val requestLine = reader.readLine() ?: return
        var rangeHeader: String? = null
        while (true) {
            val line = reader.readLine()
            if (line.isNullOrBlank()) break
            if (line.startsWith("Range:", ignoreCase = true)) rangeHeader = line.substringAfter(':').trim()
        }
        val path = requestLine.split(' ').getOrNull(1).orEmpty()
        val isHead = requestLine.startsWith("HEAD", ignoreCase = true)

        val (file, mimeType) = when {
            path.startsWith("/$token/video") -> videoFile to videoMimeType
            subtitleFile != null && path.startsWith("/$token/subtitle") -> subtitleFile to "text/srt"
            else -> {
                // Anything without the token gets nothing, and is told nothing about why.
                client.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                return
            }
        }
        if (!file.exists()) {
            client.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
            return
        }
        streamFile(client, file, mimeType, rangeHeader, isHead)
    }

    private fun streamFile(client: Socket, file: java.io.File, mimeType: String, rangeHeader: String?, isHead: Boolean) {
        val total = file.length()
        val range = parseRangeHeader(rangeHeader, total)
        val start = range?.first ?: 0L
        val end = range?.last ?: (total - 1)
        val length = (end - start + 1).coerceAtLeast(0L)
        val output = client.getOutputStream()

        val header = buildString {
            append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mimeType\r\n")
            append("Content-Length: $length\r\n")
            // Advertised unconditionally: a renderer decides whether it may seek by looking for this
            // before it ever sends a Range request.
            append("Accept-Ranges: bytes\r\n")
            if (range != null) append("Content-Range: bytes $start-$end/$total\r\n")
            append("Connection: close\r\n\r\n")
        }
        output.write(header.toByteArray())
        if (isHead) { output.flush(); return }

        RandomAccessFile(file, "r").use { source ->
            source.seek(start)
            val buffer = ByteArray(64 * 1024)
            var remaining = length
            while (remaining > 0) {
                val read = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read <= 0) break
                // The TV closing the connection (channel changed, video stopped) lands here as an
                // IOException. That is normal, not an error worth surfacing.
                runCatching { output.write(buffer, 0, read) }.getOrElse { return }
                remaining -= read
            }
            runCatching { output.flush() }
        }
    }

    /** This device's IPv4 address on the local network, which is what the TV must dial. */
    private fun localWifiAddress(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()

    override fun close() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    companion object {
        /** Whether [url] is a local file this server would need to publish (vs a remote stream). */
        fun needsLocalServer(url: String): Boolean =
            url.startsWith("file://") || url.startsWith("/") || url.startsWith("content://")
    }
}
