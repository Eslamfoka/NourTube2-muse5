package com.nourtube.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Base64
import java.util.concurrent.TimeUnit

/** One connectable VPN Gate server: metadata plus its full `.ovpn` config. */
data class VpnServer(
    val country: String,
    val countryShort: String,
    val hostName: String,
    val pingMs: Int,
    val speedMbps: Double,
    val ovpnConfig: String,
)

/**
 * Fetches the **VPN Gate** free public server catalog — the same source the Android app uses. The
 * catalog is a CSV where each row carries a base64-encoded `.ovpn`; columns are HostName (0),
 * Ping (3), Speed (4), CountryLong (5), CountryShort (6) and OpenVPN config base64 (14). Servers are
 * sorted fastest-first and capped so the list stays manageable.
 */
object VpnGate {
    private val http = OkHttpClient.Builder()
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    private val endpoints = listOf(
        "https://www.vpngate.net/api/iphone/",
        "https://api.vpngate.net/api/iphone/",
    )

    suspend fun fetchServers(): List<VpnServer> = withContext(Dispatchers.IO) {
        for (url in endpoints) {
            val csv = runCatching {
                http.newCall(Request.Builder().url(url).build()).execute().use {
                    if (it.isSuccessful) it.body?.string() else null
                }
            }.getOrNull()
            if (csv != null) {
                val servers = parse(csv)
                if (servers.isNotEmpty()) return@withContext servers
            }
        }
        emptyList()
    }

    fun parse(csv: String): List<VpnServer> = csv.lineSequence().mapNotNull { line ->
        if (line.isBlank() || line.startsWith("*") || line.startsWith("#")) return@mapNotNull null
        val c = line.split(',')
        if (c.size < 15) return@mapNotNull null
        val ovpn = decodeBase64(c[14]) ?: return@mapNotNull null
        if (!ovpn.contains("remote ", ignoreCase = true)) return@mapNotNull null
        VpnServer(
            country = c[5].ifBlank { "Unknown" },
            countryShort = c[6],
            hostName = c[0],
            pingMs = c[3].toIntOrNull() ?: -1,
            speedMbps = (c[4].toDoubleOrNull() ?: 0.0) / 1_000_000.0,
            ovpnConfig = ovpn,
        )
    }.sortedByDescending { it.speedMbps }.take(120).toList()

    private fun decodeBase64(s: String): String? =
        runCatching { String(Base64.getMimeDecoder().decode(s.trim())) }.getOrNull()
}
