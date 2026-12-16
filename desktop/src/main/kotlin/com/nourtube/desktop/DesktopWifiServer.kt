package com.nourtube.desktop

import com.nourtube.app.qrtransfer.PayloadKind
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * The PC half of the Wi-Fi fast path: serve one file, once, to whoever scans the code.
 *
 * The Android side ([com.nourtube.app.qrtransfer.WifiTransferServer]) can't be shared because it
 * reads the device address through Android's ConnectivityManager; everything else about the
 * contract — the URL shape, the token, the two custom headers — is identical on purpose, because
 * the *client* is literally the same source file on both platforms.
 *
 * **Streams from disk rather than loading the file.** The phone reads its payload into memory
 * because the optical path needs random access to every block; over HTTP the bytes go out
 * sequentially, so a PC can send a multi-gigabyte file without holding it in the heap.
 *
 * **Serves everyone who scans**, until [close] -- the owner wanted one code a room can share rather
 * than one that dies on first use. Each client gets its own thread, so a second person does not
 * queue behind a movie-sized download already in flight.
 */
class DesktopWifiServer(
    private val file: File,
    private val kind: PayloadKind = PayloadKind.File,
) : Closeable {

    private val token: String = buildString {
        repeat(2) { append(Random.nextLong().toULong().toString(16).padStart(16, '0')) }
    }

    private var serverSocket: ServerSocket? = null
    private val sent = AtomicLong(0)
    private val downloads = java.util.concurrent.atomic.AtomicInteger(0)

    /** True once at least one client has taken the whole file. */
    val completed: Boolean get() = downloads.get() > 0

    val downloadCount: Int get() = downloads.get()
    val bytesSent: Long get() = sent.get()
    val totalBytes: Long get() = file.length()

    /** Starts listening; returns the URL for the QR, or null when no LAN address can be found. */
    fun start(): String? {
        val address = localAddress() ?: return null
        val socket = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        serverSocket = socket
        thread(isDaemon = true, name = "nourtube-wifi-send") {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: return@thread
                thread(isDaemon = true, name = "nourtube-wifi-serve") {
                    runCatching { serve(client) }
                    runCatching { client.close() }
                }
            }
        }
        return "http://$address:${socket.localPort}/$token"
    }

    private fun serve(client: Socket) {
        client.soTimeout = 15_000
        val requestLine = client.getInputStream().bufferedReader().readLine() ?: return
        val path = requestLine.split(' ').getOrNull(1).orEmpty()
        val output = client.getOutputStream()
        if (!path.endsWith("/$token")) {
            writeStatus(output, "404 Not Found")
            return
        }
        output.write(
            (
                "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/octet-stream\r\n" +
                    "Content-Length: ${file.length()}\r\n" +
                    "X-NourTube-Name: ${file.name.replace(Regex("[\\r\\n]"), "_")}\r\n" +
                    "X-NourTube-Kind: ${kind.name}\r\n" +
                    "Connection: close\r\n\r\n"
                ).toByteArray(Charsets.UTF_8),
        )
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n)
                sent.addAndGet(n.toLong())
            }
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
        /**
         * A site-local IPv4 on an up, non-loopback interface.
         *
         * Virtual adapters (VirtualBox, WSL, VPN) also answer this, and a URL on one of those is
         * unreachable from the phone — so real Wi-Fi/Ethernet names are preferred first, and the
         * generic scan is only the fallback.
         */
        fun localAddress(): String? = runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .toList()
            fun addressesOf(list: List<NetworkInterface>) = list.asSequence()
                .flatMap { it.inetAddresses.asSequence() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress

            val physical = interfaces.filter { nic ->
                val name = (nic.displayName ?: nic.name).lowercase()
                listOf("wi-fi", "wifi", "wlan", "wireless", "ethernet").any { it in name } &&
                    listOf("virtual", "vmware", "virtualbox", "loopback", "hyper-v").none { it in name }
            }
            addressesOf(physical) ?: addressesOf(interfaces)
        }.getOrNull()
    }
}
