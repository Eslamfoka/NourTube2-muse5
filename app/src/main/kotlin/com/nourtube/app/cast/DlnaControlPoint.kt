package com.nourtube.app.cast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Drives a renderer: the SOAP half of Cast to TV.
 *
 * Every command is an HTTP `POST` of a SOAP envelope to the device's AVTransport `controlURL`, with
 * a `SOAPACTION` header naming the action. The envelopes and the response parsing are pure functions
 * in [DlnaProtocol] and unit-tested; this class only performs the requests.
 *
 * Commands return a plain `Boolean` rather than throwing: a TV that has been switched off mid-cast
 * is an ordinary situation the UI should reflect calmly, not an exception to propagate.
 */
@Singleton
class DlnaControlPoint @Inject constructor() {

    /**
     * Hands the renderer a URL and starts it.
     *
     * `SetAVTransportURI` then `Play`, in that order and as two calls, because that is the sequence
     * renderers actually implement — several ignore a `Play` that arrives before the URI is set.
     */
    suspend fun playUrl(
        device: CastDevice,
        url: String,
        title: String,
        subtitleUrl: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        val metadata = didlLiteMetadata(title, url, castMimeTypeFor(url), subtitleUrl)
        val set = send(
            device,
            "SetAVTransportURI",
            listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to metadata),
        ) != null
        if (!set) return@withContext false
        send(device, "Play", listOf("InstanceID" to "0", "Speed" to "1")) != null
    }

    suspend fun pause(device: CastDevice): Boolean = withContext(Dispatchers.IO) {
        send(device, "Pause", listOf("InstanceID" to "0")) != null
    }

    suspend fun resume(device: CastDevice): Boolean = withContext(Dispatchers.IO) {
        send(device, "Play", listOf("InstanceID" to "0", "Speed" to "1")) != null
    }

    suspend fun stop(device: CastDevice): Boolean = withContext(Dispatchers.IO) {
        send(device, "Stop", listOf("InstanceID" to "0")) != null
    }

    suspend fun seekTo(device: CastDevice, positionMs: Long): Boolean = withContext(Dispatchers.IO) {
        send(
            device,
            "Seek",
            listOf("InstanceID" to "0", "Unit" to "REL_TIME", "Target" to formatUpnpTime(positionMs)),
        ) != null
    }

    /** Where the TV is up to, or null when it will not say (off, busy, unplugged). */
    suspend fun position(device: CastDevice): CastPosition? = withContext(Dispatchers.IO) {
        send(device, "GetPositionInfo", listOf("InstanceID" to "0"))?.let(::parsePositionInfo)
    }

    /** `PLAYING` / `PAUSED_PLAYBACK` / `STOPPED` / `TRANSITIONING`, or null when unreachable. */
    suspend fun transportState(device: CastDevice): String? = withContext(Dispatchers.IO) {
        send(device, "GetTransportInfo", listOf("InstanceID" to "0"))?.let(::parseTransportState)
    }

    /** POSTs one action; returns the response body, or null on any failure. */
    private fun send(device: CastDevice, action: String, arguments: List<Pair<String, String>>): String? {
        val connection = runCatching { URL(device.controlUrl).openConnection() as HttpURLConnection }
            .getOrNull() ?: return null
        return try {
            connection.apply {
                requestMethod = "POST"
                connectTimeout = 5_000
                readTimeout = 5_000
                doOutput = true
                setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
                setRequestProperty("SOAPACTION", soapActionHeader(action))
                setRequestProperty("User-Agent", "NourTube/DLNA")
                setRequestProperty("Connection", "close")
            }
            val payload = soapEnvelope(action, arguments).toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }
            val code = connection.responseCode
            // A UPnP fault comes back as 500 with a body explaining itself; reading it costs nothing
            // and keeps a diagnosable answer available rather than a bare null.
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }
            if (code in 200..299) body else null
        } catch (e: Exception) {
            null
        } finally {
            runCatching { connection.disconnect() }
        }
    }
}
