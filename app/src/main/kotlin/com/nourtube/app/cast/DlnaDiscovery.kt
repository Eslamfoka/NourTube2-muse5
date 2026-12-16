package com.nourtube.app.cast

import android.content.Context
import android.net.wifi.WifiManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds DLNA renderers (smart TVs) on the local network by SSDP.
 *
 * The protocol is a UDP multicast `M-SEARCH` to `239.255.255.250:1900`; every renderer answers with
 * a `LOCATION` pointing at its description XML, which is then fetched over HTTP to learn the TV's
 * name and its AVTransport control URL. All parsing lives in [DlnaProtocol] and is unit-tested; this
 * class is only the sockets.
 *
 * **The `MulticastLock` is not optional.** Android drops multicast packets destined for other hosts
 * unless one is held, so without it the search reliably finds nothing — on some phones instantly,
 * on others only once the Wi-Fi chip powers down its filter. It is released in a `finally`.
 *
 * Discovery is best-effort by nature: it returns whatever answered within [SEARCH_TIMEOUT_MS] rather
 * than failing, because a TV that is asleep simply is not there yet and the user's remedy is to try
 * again, not to read an error.
 */
@Singleton
class DlnaDiscovery @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Renderers that answered, de-duplicated by control URL, newest search wins. */
    suspend fun discover(timeoutMs: Int = SEARCH_TIMEOUT_MS): List<CastDevice> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("nourtube-cast")?.apply {
            setReferenceCounted(true)
            runCatching { acquire() }
        }
        try {
            val locations = searchLocations(timeoutMs)
            locations.mapNotNull { location -> fetchDevice(location) }.distinctBy { it.controlUrl }
        } catch (e: Exception) {
            emptyList()
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    /** One multicast search; collects every `LOCATION` seen before the timeout. */
    private fun searchLocations(timeoutMs: Int): Set<String> {
        val locations = linkedSetOf<String>()
        val socket = runCatching { MulticastSocket() }.getOrNull() ?: return locations
        return try {
            socket.soTimeout = SOCKET_READ_TIMEOUT_MS
            val request = buildString {
                append("M-SEARCH * HTTP/1.1\r\n")
                append("HOST: $SSDP_HOST:$SSDP_PORT\r\n")
                append("MAN: \"ssdp:discover\"\r\n")
                // Seconds a renderer may wait before answering, so replies are spread out rather
                // than colliding. Kept below the overall timeout or slow TVs would miss the window.
                append("MX: 2\r\n")
                append("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n")
            }.toByteArray()
            val target = InetSocketAddress(InetAddress.getByName(SSDP_HOST), SSDP_PORT)
            // Sent more than once: UDP multicast is lossy, and a single dropped datagram would look
            // to the user exactly like "there is no TV here".
            repeat(SEARCH_ATTEMPTS) {
                runCatching { socket.send(DatagramPacket(request, request.size, target)) }
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                val received = runCatching { socket.receive(packet); true }.getOrDefault(false)
                if (!received) continue
                val response = String(packet.data, 0, packet.length, Charsets.UTF_8)
                if (!isMediaRendererResponse(response)) continue
                parseSsdpLocation(response)?.let { locations += it }
            }
            locations
        } catch (e: Exception) {
            locations
        } finally {
            runCatching { socket.close() }
        }
    }

    /** Fetches and parses one renderer's description document. */
    private fun fetchDevice(location: String): CastDevice? {
        val connection = runCatching { URL(location).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            connection.apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 4_000
                setRequestProperty("User-Agent", "NourTube/DLNA")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            parseDeviceDescription(connection.inputStream.bufferedReader().use { it.readText() }, location)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    private companion object {
        const val SSDP_HOST = "239.255.255.250"
        const val SSDP_PORT = 1900

        /** Long enough for a TV that answers slowly; short enough that the picker feels alive. */
        const val SEARCH_TIMEOUT_MS = 4_000

        /** Per-`receive` timeout, so the loop re-checks the deadline instead of blocking on silence. */
        const val SOCKET_READ_TIMEOUT_MS = 800

        /** UDP multicast is lossy; one lost datagram must not read as "no TV on this network". */
        const val SEARCH_ATTEMPTS = 3
    }
}
