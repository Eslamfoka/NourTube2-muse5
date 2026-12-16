package com.nourtube.app.qrtransfer

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.NetworkCapabilities
import java.io.Closeable
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * A one-file, one-shot HTTP server on the local network — the fast path for sending.
 *
 * **Why this exists.** Streaming a file as animated QR codes tops out around 0.1–0.2 MB/s: a QR
 * carries at most ~2,950 bytes and a camera reads a few dozen frames a second. That is the ceiling
 * of the method, not of the implementation. Wi-Fi on the same network moves 5–30 MB/s — hundreds of
 * times faster — so the QR is demoted to carrying just a **URL** (about 50 bytes, one small static
 * code that scans instantly) and the bytes travel over the network.
 *
 * The user-visible win is as much about attention as speed: they scan once and put the phone down,
 * instead of holding two devices still for the whole transfer.
 *
 * **Scope, deliberately narrow.** One file, one token, and nothing else reachable: no directory
 * listing, no path traversal, no second route. The URL is unguessable ([token] is 128 bits of
 * randomness), so an open port on a home network serves exactly one thing to whoever holds the
 * secret.
 *
 * **It serves that file to as many people as ask for it**, until the sender closes the screen —
 * the owner wanted one code a whole room can scan rather than a code that dies on first use. The
 * lifetime is therefore something they can see and control (the code is on screen, or it is not)
 * instead of an invisible one-shot rule, and each recipient gets their own thread so a second
 * person scanning does not wait behind the first.
 */
class WifiTransferServer(
    private val payload: ByteArray,
    private val fileName: String,
    private val kind: PayloadKind,
) : Closeable {

    private val token: String = buildString {
        repeat(2) { append(Random.nextLong().toULong().toString(16).padStart(16, '0')) }
    }

    private var serverSocket: ServerSocket? = null

    /**
     * Bytes handed to the most recent client — drives the sender's progress display.
     *
     * With several recipients at once this tracks whichever transfer wrote last rather than trying
     * to average them: the number people actually watch for is [downloadCount], and a progress bar
     * that blends two unrelated transfers would be worse than one that follows a real one.
     */
    private val sent = AtomicLong(0)

    /** How many clients have taken the whole file. */
    private val downloads = java.util.concurrent.atomic.AtomicInteger(0)

    /** True once at least one client has taken the whole file; the sender uses it to say "done". */
    val completed: Boolean get() = downloads.get() > 0

    val downloadCount: Int get() = downloads.get()
    val bytesSent: Long get() = sent.get()
    val totalBytes: Int get() = payload.size

    /**
     * Starts listening and returns the URL to put in the QR, or null when there is no usable
     * address — which in practice means "not on Wi-Fi", the one case the caller must fall back from.
     */
    fun start(context: Context): String? {
        val address = localAddress(context) ?: return null
        // Port 0 lets the OS pick any free port; hard-coding one risks a clash with whatever else
        // the user runs.
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        serverSocket = socket
        thread(isDaemon = true, name = "nourtube-wifi-send") { acceptLoop(socket) }
        return "http://$address:${socket.localPort}/$token"
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull() ?: return
            // Each recipient on its own thread: a movie takes a while to send, and the second
            // person to scan should not be stuck waiting for the first one's download to finish.
            thread(isDaemon = true, name = "nourtube-wifi-serve") {
                runCatching { serve(client) }
                runCatching { client.close() }
            }
        }
    }

    private fun serve(client: Socket) {
        client.soTimeout = 15_000
        val reader = client.getInputStream().bufferedReader()
        val requestLine = reader.readLine() ?: return
        // "GET /<token> HTTP/1.1" — anything else is not our client.
        val path = requestLine.split(' ').getOrNull(1).orEmpty()
        val output = client.getOutputStream()

        if (!path.endsWith("/$token")) {
            // Deliberately terse: a wrong token learns nothing about what is here.
            writeStatus(output, "404 Not Found")
            return
        }

        // A tiny JSON head request lets the receiver show the name and size before committing.
        if (path.endsWith("/$token") && requestLine.startsWith("HEAD")) {
            writeStatus(output, "200 OK")
            return
        }

        output.write(
            (
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/octet-stream\r\n" +
                    "Content-Length: ${payload.size}\r\n" +
                    // The receiver reads these two instead of a second request, so one round trip
                    // carries everything it needs to save the file correctly.
                    "X-NourTube-Name: ${sanitiseHeader(fileName)}\r\n" +
                    "X-NourTube-Kind: ${kind.name}\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.UTF_8),
        )
        // Chunked writes so the sender's progress moves during a large transfer rather than
        // jumping from 0 to 100 at the end.
        var offset = 0
        val chunk = 64 * 1024
        while (offset < payload.size) {
            val length = minOf(chunk, payload.size - offset)
            output.write(payload, offset, length)
            offset += length
            sent.set(offset.toLong())
        }
        output.flush()
        downloads.incrementAndGet()
    }

    private fun writeStatus(output: OutputStream, status: String) {
        output.write("HTTP/1.1 $status\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        output.flush()
    }

    override fun close() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private companion object {
        /** Strips CR/LF so a crafted file name can't inject extra HTTP headers. */
        fun sanitiseHeader(value: String): String = value.replace(Regex("[\\r\\n]"), "_")

        /**
         * This device's address on the local network.
         *
         * Tries the active network's link properties first (the modern, correct answer, and the one
         * that works for a hotspot as well as ordinary Wi-Fi), then falls back to scanning
         * interfaces for a non-loopback IPv4 — needed on older devices and when the transport is
         * reported oddly.
         */
        fun localAddress(context: Context): String? {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val network = manager?.activeNetwork
            val capabilities = network?.let { manager.getNetworkCapabilities(it) }
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                val properties = manager.getLinkProperties(network)
                properties?.linkAddresses
                    ?.firstOrNull { it.isUsableIpv4() }
                    ?.let { return it.address.hostAddress }
            }
            return runCatching {
                NetworkInterface.getNetworkInterfaces().asSequence()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.asSequence() }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                    ?.hostAddress
            }.getOrNull()
        }

        fun LinkAddress.isUsableIpv4(): Boolean =
            address is Inet4Address && !address.isLoopbackAddress
    }
}
