package com.nourtube.app.iptv

import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.classifyHttpStatus
import com.nourtube.app.core.common.classifyTransportFailure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin Xtream Codes HTTP client (Part D): logs in and fetches live categories/streams from the
 * user's IPTV portal via its `player_api.php` endpoint, parsing responses with the pure helpers in
 * [IptvModels]. Plain [HttpURLConnection] on [Dispatchers.IO] — no extra HTTP dependency, matching
 * [com.nourtube.app.vpn.VpnServerApi]. All calls degrade to a failed/empty result rather than
 * throwing, so a wrong URL or a down portal surfaces cleanly in the UI.
 */
@Singleton
class XtreamApi @Inject constructor() {

    /** Validates credentials against the portal's `player_api.php` login. */
    suspend fun login(credentials: IptvCredentials): Boolean {
        val body = get(xtreamApiUrl(credentials)) ?: return false
        return parseXtreamAuthSuccess(body)
    }

    /** The account's username + expiry from the same login body; null on any fetch/parse failure. */
    suspend fun getAccountInfo(credentials: IptvCredentials): IptvAccountInfo? {
        val body = get(xtreamApiUrl(credentials)) ?: return null
        return parseXtreamAccountInfo(body)
    }

    suspend fun getLiveCategories(credentials: IptvCredentials): List<IptvCategory> {
        val body = get(xtreamApiUrl(credentials, action = "get_live_categories")) ?: return emptyList()
        return parseXtreamCategories(body)
    }

    suspend fun getLiveStreams(credentials: IptvCredentials, categoryId: String? = null): List<IptvChannel> {
        val body = get(xtreamApiUrl(credentials, action = "get_live_streams", categoryId = categoryId))
            ?: return emptyList()
        return parseXtreamLiveStreams(body)
    }

    suspend fun getVodCategories(credentials: IptvCredentials): List<IptvCategory> {
        val body = get(xtreamApiUrl(credentials, action = "get_vod_categories")) ?: return emptyList()
        return parseXtreamCategories(body)
    }

    suspend fun getVodStreams(credentials: IptvCredentials, categoryId: String? = null): List<IptvMovie> {
        val body = get(xtreamApiUrl(credentials, action = "get_vod_streams", categoryId = categoryId))
            ?: return emptyList()
        return parseXtreamVodStreams(body)
    }

    suspend fun getSeriesCategories(credentials: IptvCredentials): List<IptvCategory> {
        val body = get(xtreamApiUrl(credentials, action = "get_series_categories")) ?: return emptyList()
        return parseXtreamCategories(body)
    }

    suspend fun getSeriesList(credentials: IptvCredentials, categoryId: String? = null): List<IptvSeries> {
        val body = get(xtreamApiUrl(credentials, action = "get_series", categoryId = categoryId))
            ?: return emptyList()
        return parseXtreamSeries(body)
    }

    suspend fun getSeriesInfo(credentials: IptvCredentials, seriesId: String): IptvSeriesInfo {
        val body = get(xtreamApiUrl(credentials, action = "get_series_info", seriesId = seriesId))
            ?: return IptvSeriesInfo(emptyList(), emptyMap())
        return parseXtreamSeriesInfo(body)
    }

    /**
     * Movie-detail metadata (`get_vod_info`). Null on any fetch/parse failure — the detail UI shows
     * N/A rows rather than erroring, since this endpoint's shape is the least-verified one here.
     */
    suspend fun getVodInfo(credentials: IptvCredentials, vodId: String): IptvContentDetails? {
        val body = get(xtreamApiUrl(credentials, action = "get_vod_info", vodId = vodId)) ?: return null
        return parseXtreamVodInfo(body)
    }

    /**
     * Short EPG (a few upcoming programs) for one live channel. Backend-only for now (P3, see
     * [IptvEpgProgram]'s KDoc) -- not called from the ViewModel/UI yet.
     */
    suspend fun getShortEpg(credentials: IptvCredentials, streamId: String): List<IptvEpgProgram> {
        val body = get(xtreamApiUrl(credentials, action = "get_short_epg", streamId = streamId)) ?: return emptyList()
        return parseXtreamShortEpg(body)
    }

    /**
     * Why the last [get] failed, or `null` if the last one succeeded.
     *
     * Every method here returns `null`/empty on failure, which is fine for the call sites — they
     * all degrade to an empty list — but it throws away *why*. That became a real problem with a
     * device-level VPN: the owner reported "IPTV not working during VPN" alongside the YouTube
     * report, and there was nothing in the app that could tell a portal blocking the tunnel's
     * datacenter address apart from a wrong password.
     *
     * Recorded rather than returned so the many `String?`-returning methods above keep their
     * signatures. The login flow reads it right after a failed attempt — a single-threaded
     * sequence, which is why a plain field is enough.
     */
    @Volatile
    var lastFailure: NetworkFailureKind? = null
        private set

    private suspend fun get(url: String): String? = withContext(Dispatchers.IO) {
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: run {
                lastFailure = NetworkFailureKind.UNKNOWN
                return@withContext null
            }
        connection.apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            // Many IPTV portals gate on a media-player-ish UA and reject browser/robot ones.
            setRequestProperty("User-Agent", "IPTVSmartersPro")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                // 403 from a portal is the datacenter-address block, not a dead link -- the same
                // shape of refusal YouTube expresses in its response body. classifyHttpStatus maps
                // it to STREAM_URL_REJECTED, which is about signed media URLs and would read
                // strangely here, so the portal's own 403 is named for what it is at this layer.
                lastFailure = if (code == 403) NetworkFailureKind.VPN_IP_REJECTED else classifyHttpStatus(code)
                return@withContext null
            }
            lastFailure = null
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            // Preserves the distinction the old blanket `null` destroyed: a VPN whose DNS can't
            // resolve the portal, a tunnel too slow to finish, and a TLS failure are three
            // different problems with three different answers.
            lastFailure = classifyTransportFailure(e) ?: NetworkFailureKind.UNKNOWN
            null
        } finally {
            connection.disconnect()
        }
    }
}
