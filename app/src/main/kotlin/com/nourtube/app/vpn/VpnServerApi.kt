package com.nourtube.app.vpn

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches the VPN server catalog.
 *
 * **Why this changed:** the original endpoint (`site43.mobilejumps.org`) was the reference app's
 * private backend — third-party infrastructure NourTube doesn't control. It stopped answering, so
 * `fetchServers()` always returned an empty list, the picker was always empty, and the VPN could
 * never connect to anything. The only working path was importing your own `.ovpn` by hand.
 *
 * The replacement is **VPN Gate** (`vpngate.net`), the University of Tsukuba's public academic
 * relay experiment: an anonymous, no-account CSV catalog where every row carries a complete,
 * ready-to-use `.ovpn` config. Those configs are what [IcsOpenVpnEngine] needs, so servers picked
 * from this list actually establish a tunnel.
 *
 * Two mirrors are tried in order, because the primary host is occasionally rate-limited. Parsing is
 * the pure, unit-tested [parseVpnGateCsv]; failures come back as a [VpnServerResult] carrying a
 * human-readable reason instead of a bare empty list, so the sheet can say what went wrong.
 */
@Singleton
class VpnServerApi @Inject constructor() {

    private var cached: List<VpnCountry> = emptyList()
    private var cachedAtMs: Long = 0L

    /**
     * The server catalog, from a ~15-minute in-memory cache when possible.
     *
     * The catalog is a **1.3 MB CSV** carrying a full base64 `.ovpn` per row, so a cold fetch takes
     * real seconds on mobile data — and 0.20.0 re-fetched it every single time the VPN sheet opened,
     * which is why opening it felt so slow. The list barely changes minute to minute, so after the
     * first fetch, reopening the sheet is instant. [forceRefresh] backs the sheet's Retry button.
     */
    suspend fun fetchServers(forceRefresh: Boolean = false): VpnServerResult = withContext(Dispatchers.IO) {
        val age = System.currentTimeMillis() - cachedAtMs
        if (!forceRefresh && cached.isNotEmpty() && age < CACHE_TTL_MS) {
            return@withContext VpnServerResult(cached)
        }
        // Hard wall-clock cap (owner report: the sheet sat on "Fetching the server list…"). The
        // per-connection timeouts below only bound a STALLED read; a connection that trickles the
        // 1.3 MB catalog a few KB at a time never trips them and could keep the spinner up for
        // minutes. Past the cap the fetch is abandoned (the chunked reader polls cancellation
        // between chunks) and the sheet gets its error + Retry instead of spinning forever.
        val result = withTimeoutOrNull(FETCH_TIMEOUT_MS) { fetchFresh() }
        when {
            result != null -> result
            // A stale list beats no list: the servers in it are probably still up.
            cached.isNotEmpty() -> VpnServerResult(cached)
            else -> VpnServerResult(emptyList(), "The server list took too long to download. Check the connection and try again.")
        }
    }

    private suspend fun fetchFresh(): VpnServerResult {
        var lastError: String? = null
        for (endpoint in ENDPOINTS) {
            currentCoroutineContext().ensureActive()
            when (val outcome = fetchFrom(endpoint)) {
                is Outcome.Ok -> {
                    val countries = parseVpnGateCsv(outcome.body)
                    if (countries.isNotEmpty()) {
                        cached = countries
                        cachedAtMs = System.currentTimeMillis()
                        return VpnServerResult(countries)
                    }
                    lastError = "The server list came back empty. Try again in a minute."
                }
                is Outcome.Err -> lastError = outcome.reason
            }
        }
        if (cached.isNotEmpty()) return VpnServerResult(cached)
        return VpnServerResult(emptyList(), lastError ?: "Couldn't reach the server list.")
    }

    private suspend fun fetchFrom(endpoint: String): Outcome {
        val connection = runCatching {
            (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                // Tightened from 15s/25s so a dead endpoint fails fast; the overall
                // FETCH_TIMEOUT_MS cap above is what bounds a slow-trickle download.
                connectTimeout = 8_000
                readTimeout = 15_000
                // The catalog is ~1.3 MB of text and gzips to a fraction of that.
                setRequestProperty("Accept-Encoding", "gzip")
                instanceFollowRedirects = true
                setRequestProperty("Accept", "text/plain, */*")
                // VPN Gate rejects requests with no User-Agent.
                setRequestProperty("User-Agent", "NourTube/1.0 (Android)")
            }
        }.getOrNull() ?: return Outcome.Err("Couldn't open a connection to the server list.")

        return try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                Outcome.Err("The server list returned HTTP $code.")
            } else {
                // HttpURLConnection only gunzips transparently when it set Accept-Encoding itself;
                // because we asked for gzip explicitly above, unwrapping is now our job.
                val raw = connection.inputStream
                val stream = if (connection.contentEncoding.equals("gzip", ignoreCase = true)) {
                    java.util.zip.GZIPInputStream(raw)
                } else {
                    raw
                }
                Outcome.Ok(readBody(stream))
            }
        } catch (e: CancellationException) {
            // The overall fetch cap fired — let it cancel fetchFresh instead of masquerading as an
            // endpoint error that would just start the next mirror.
            throw e
        } catch (e: Exception) {
            Outcome.Err(e.message?.takeIf { it.isNotBlank() } ?: "No connection.")
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    /**
     * Reads the catalog in chunks, checking for cancellation between them. A single blocking
     * `readText()` can't be interrupted mid-read, which is what let a slow-trickle download
     * outlive the sheet's patience; between-chunk checks bound the cancellation latency to one
     * socket read (≤ the read timeout).
     */
    private suspend fun readBody(stream: InputStream): String {
        val reader = stream.bufferedReader()
        val buffer = CharArray(16_384)
        val text = StringBuilder()
        while (true) {
            val read = reader.read(buffer)
            if (read < 0) break
            text.appendRange(buffer, 0, read)
            currentCoroutineContext().ensureActive()
        }
        return text.toString()
    }

    private sealed interface Outcome {
        data class Ok(val body: String) : Outcome
        data class Err(val reason: String) : Outcome
    }

    companion object {
        /** How long a fetched catalog stays good. The volunteer list barely moves minute to minute. */
        private const val CACHE_TTL_MS = 15 * 60 * 1000L

        /** Overall cap for one catalog download across all endpoints — see fetchServers. */
        private const val FETCH_TIMEOUT_MS = 45_000L

        /**
         * VPN Gate's catalog endpoint. The former second entry, `api.vpngate.net`, was dropped:
         * its TLS handshake dies mid-stream (verified 2026-12-03), so it only ever added a dead
         * 23-second detour before this one was tried. HTTPS only — the response carries ready-made
         * .ovpn configs, which a plaintext mirror could tamper with.
         */
        val ENDPOINTS = listOf(
            "https://www.vpngate.net/api/iphone/",
        )
    }
}
