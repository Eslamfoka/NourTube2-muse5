package com.nourtube.app.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin HTTP client for fetching a raw M3U playlist (P4's tractable half -- Stalker Portal stays
 * deferred, see [IptvSource]'s KDoc: it's a complex proprietary session-token protocol with no real
 * portal available here to validate against). Parsing is [parseM3uPlaylist]'s job. Same plain
 * [HttpURLConnection], degrade-to-null-on-failure discipline as [XtreamApi.get].
 */
@Singleton
class M3uApi @Inject constructor() {

    suspend fun fetchPlaylist(url: String): String? = withContext(Dispatchers.IO) {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return@withContext null
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            // Many IPTV playlist hosts gate on a media-player-ish UA and reject browser/robot ones.
            setRequestProperty("User-Agent", "IPTVSmartersPro")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
