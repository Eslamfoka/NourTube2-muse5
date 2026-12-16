package com.nourtube.desktop

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.classifyHttpStatus
import com.nourtube.app.core.common.classifyTransportFailure
import com.nourtube.app.core.common.networkFailureHeadline
import com.nourtube.app.core.common.networkFailureMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** An Xtream Codes IPTV account, the same shape the Android app uses. */
data class IptvCredentials(val serverUrl: String, val username: String, val password: String)

/** A live-TV category (Xtream `get_live_categories`). */
data class IptvCategory(val id: String, val name: String)

/** A live channel (Xtream `get_live_streams`). */
data class IptvChannel(val streamId: String, val name: String, val icon: String?, val categoryId: String?)

/** A VOD movie (Xtream `get_vod_streams`). */
data class IptvMovie(val streamId: String, val name: String, val poster: String?, val ext: String)

/** A series (Xtream `get_series`). */
data class IptvSeries(val seriesId: String, val name: String, val cover: String?)

/** One episode of a series (from `get_series_info`). */
data class IptvEpisode(val id: String, val title: String, val season: String, val ext: String)

/**
 * Talks to an Xtream Codes panel — the protocol behind Nour TV — over its `player_api.php` endpoint,
 * mirroring the Android app: login, live categories, live streams, and the
 * `/live/<user>/<pass>/<id>.ts` playback URL. Pure HTTP + JSON (okhttp + org.json); no Android types,
 * so it drops straight into the desktop build.
 */
object XtreamClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Normalize what the user typed into a base URL: add a scheme if missing, drop a trailing slash. */
    fun normalizeServer(raw: String): String {
        val t = raw.trim().trimEnd('/')
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "http://$t"
    }

    /** The playable URL for [streamId] — `<server>/live/<user>/<pass>/<id>.ts`. */
    fun streamUrl(c: IptvCredentials, streamId: String, extension: String = "ts"): String =
        "${c.serverUrl}/live/${enc(c.username)}/${enc(c.password)}/$streamId.$extension"

    /**
     * Signs in, and on failure says which failure it was.
     *
     * This used to return a bare `Boolean`, so a portal refusing the VPN's exit address, a DNS
     * failure, a timeout and genuinely wrong credentials were one single `false` — which the screen
     * rendered as *"check the server, username and password"*. When the tunnel was the problem that
     * sentence named three things that were all correct. It is the same defect v1.15.0 fixed in the
     * phone's `XtreamApi`, and only the last branch below has any business printing it.
     */
    suspend fun login(c: IptvCredentials): AppResult<Unit> = withContext(Dispatchers.IO) {
        when (val body = get(playerApi(c, null))) {
            is AppResult.Failure -> body
            is AppResult.Success -> {
                val info = runCatching { JSONObject(body.value).optJSONObject("user_info") }.getOrNull()
                when {
                    info == null -> AppResult.Failure(
                        AppError("That address answered, but not like a TV portal. Check the server address."),
                    )
                    info.optString("status").equals("Banned", ignoreCase = true) -> AppResult.Failure(
                        AppError("This account is suspended on the server."),
                    )
                    info.optInt("auth", 0) != 1 -> AppResult.Failure(
                        AppError("The server didn't accept these details. Check the username and password."),
                    )
                    else -> AppResult.Success(Unit)
                }
            }
        }
    }

    suspend fun liveCategories(c: IptvCredentials): AppResult<List<IptvCategory>> = withContext(Dispatchers.IO) {
        get(playerApi(c, "get_live_categories")).parse { body ->
            JSONArray(body).mapObjects { IptvCategory(it.optString("category_id"), it.optString("category_name")) }
        }
    }

    suspend fun liveChannels(c: IptvCredentials, categoryId: String): AppResult<List<IptvChannel>> =
        withContext(Dispatchers.IO) {
            val url = playerApi(c, "get_live_streams", "&category_id=${enc(categoryId)}")
            get(url).parse { body ->
                JSONArray(body).mapObjects {
                    IptvChannel(
                        streamId = it.opt("stream_id")?.toString().orEmpty(),
                        name = it.optString("name"),
                        icon = it.optString("stream_icon").takeIf { s -> s.isNotBlank() },
                        categoryId = it.optString("category_id").takeIf { s -> s.isNotBlank() },
                    )
                }.filter { it.streamId.isNotBlank() }
            }
        }

    // --- VOD (movies) ---

    suspend fun vodCategories(c: IptvCredentials): AppResult<List<IptvCategory>> =
        fetchCategories(c, "get_vod_categories")

    suspend fun vodStreams(c: IptvCredentials, categoryId: String): AppResult<List<IptvMovie>> = withContext(Dispatchers.IO) {
        get(playerApi(c, "get_vod_streams", "&category_id=${enc(categoryId)}")).parse { body ->
            JSONArray(body).mapObjects {
                IptvMovie(
                    streamId = it.opt("stream_id")?.toString().orEmpty(),
                    name = it.optString("name"),
                    poster = it.optString("stream_icon").takeIf { s -> s.isNotBlank() },
                    ext = it.optString("container_extension").ifBlank { "mp4" },
                )
            }.filter { it.streamId.isNotBlank() }
        }
    }

    fun movieUrl(c: IptvCredentials, streamId: String, ext: String): String =
        "${c.serverUrl}/movie/${enc(c.username)}/${enc(c.password)}/$streamId.$ext"

    // --- Series ---

    suspend fun seriesCategories(c: IptvCredentials): AppResult<List<IptvCategory>> =
        fetchCategories(c, "get_series_categories")

    suspend fun seriesList(c: IptvCredentials, categoryId: String): AppResult<List<IptvSeries>> = withContext(Dispatchers.IO) {
        get(playerApi(c, "get_series", "&category_id=${enc(categoryId)}")).parse { body ->
            JSONArray(body).mapObjects {
                IptvSeries(
                    seriesId = it.opt("series_id")?.toString().orEmpty(),
                    name = it.optString("name"),
                    cover = it.optString("cover").takeIf { s -> s.isNotBlank() },
                )
            }.filter { it.seriesId.isNotBlank() }
        }
    }

    /** Flattened episodes for a series, in season then episode order. */
    suspend fun seriesEpisodes(c: IptvCredentials, seriesId: String): AppResult<List<IptvEpisode>> = withContext(Dispatchers.IO) {
        get(playerApi(c, "get_series_info", "&series_id=${enc(seriesId)}")).parse { body ->
            val episodes = JSONObject(body).optJSONObject("episodes") ?: return@parse emptyList()
            val out = mutableListOf<IptvEpisode>()
            episodes.keys().forEach { season ->
                val arr = episodes.optJSONArray(season) ?: return@forEach
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    val id = e.opt("id")?.toString().orEmpty()
                    if (id.isBlank()) continue
                    out += IptvEpisode(
                        id = id,
                        title = e.optString("title").ifBlank { "Episode ${e.opt("episode_num") ?: ""}" },
                        season = season,
                        ext = e.optString("container_extension").ifBlank { "mp4" },
                    )
                }
            }
            out
        }
    }

    fun episodeUrl(c: IptvCredentials, episodeId: String, ext: String): String =
        "${c.serverUrl}/series/${enc(c.username)}/${enc(c.password)}/$episodeId.$ext"

    private suspend fun fetchCategories(c: IptvCredentials, action: String): AppResult<List<IptvCategory>> = withContext(Dispatchers.IO) {
        get(playerApi(c, action)).parse { body ->
            JSONArray(body).mapObjects { IptvCategory(it.optString("category_id"), it.optString("category_name")) }
        }
    }

    /**
     * Turns a fetched body into a parsed list, keeping a transport failure intact on the way past.
     *
     * A parse failure is deliberately NOT reported as a network failure: the bytes arrived, so
     * blaming the connection would be the same category of lie this whole change removes.
     */
    private fun <T> AppResult<String>.parse(block: (String) -> T): AppResult<T> = when (this) {
        is AppResult.Failure -> this
        is AppResult.Success -> runCatching<AppResult<T>> { AppResult.Success(block(value)) }
            .getOrElse { AppResult.Failure(AppError("The TV service sent something this app couldn't read.")) }
    }

    private fun playerApi(c: IptvCredentials, action: String?, extra: String = ""): String {
        val base = "${c.serverUrl}/player_api.php?username=${enc(c.username)}&password=${enc(c.password)}"
        return if (action == null) base else "$base&action=$action$extra"
    }

    /**
     * One GET, with the reason it failed preserved.
     *
     * Both halves used to collapse to `null`: a thrown exception (DNS, TLS, timeout, no route) and
     * an unsuccessful status code alike. Now the throw goes through [classifyTransportFailure],
     * which walks the **cause chain** because okhttp wraps, and the status code through
     * [classifyHttpStatus] — the same two functions the phone uses, compiled from the same source.
     */
    private fun get(url: String): AppResult<String> = try {
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val body = resp.body?.string()
            when {
                !resp.isSuccessful -> failure(classifyHttpStatus(resp.code) ?: NetworkFailureKind.UNKNOWN)
                body == null -> failure(NetworkFailureKind.UNKNOWN)
                else -> AppResult.Success(body)
            }
        }
    } catch (e: Exception) {
        failure(classifyTransportFailure(e) ?: NetworkFailureKind.UNKNOWN, e)
    }

    /**
     * Wraps a [NetworkFailureKind] into something readable.
     *
     * [DesktopVpnState] is read at the moment of failure because it changes the advice: a portal
     * refusing a datacenter exit address is worth saying so about, and only when a tunnel is
     * actually up.
     */
    private fun failure(kind: NetworkFailureKind, cause: Throwable? = null): AppResult.Failure =
        AppResult.Failure(
            AppError(
                message = desktopWording(
                    networkFailureMessage(kind, DesktopVpnState.isActive(), service = SERVICE_NAME),
                ),
                cause = cause,
                headline = networkFailureHeadline(kind),
            ),
        )

    /** What the failure sentences call the far end. */
    private const val SERVICE_NAME = "the TV service"

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private inline fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
        (0 until length()).mapNotNull { i -> optJSONObject(i)?.let(transform) }
}

/**
 * The bundled Nour TV account for the **shared** build, so people handed that build never see a
 * sign-in screen — the desktop mirror of the Android `BundledIptvAccount`. The `personal` build
 * returns null and keeps the normal login.
 *
 * Same honest footing as Android: these credentials are NOT secret and cannot be. The XOR below only
 * keeps them out of a plain `strings` dump — a speed bump, not a lock. The bytes are identical to the
 * ones already committed in the Android `shared` source, so this adds no new exposure. Real
 * protection is account-side (a separate line that can't change its own password).
 */
fun bundledCredentials(): IptvCredentials = IptvCredentials(
    serverUrl = deobfuscate(BUNDLED_SERVER),
    username = deobfuscate(BUNDLED_USER),
    password = deobfuscate(BUNDLED_PASS),
)

private const val BUNDLED_KEY: Int = 0x5A
private val BUNDLED_SERVER = byteArrayOf(
    0x32, 0x2e, 0x2e, 0x2a, 0x60, 0x75, 0x75, 0x34, 0x2c, 0x68, 0x3f, 0x3d, 0x23, 0x74, 0x39, 0x35, 0x37,
)
private val BUNDLED_USER = byteArrayOf(0x2f, 0x33, 0x6b, 0x6f, 0x69, 0x6f, 0x69, 0x6a, 0x6a)
private val BUNDLED_PASS = byteArrayOf(0x2f, 0x33, 0x68, 0x6f, 0x6c, 0x62, 0x6a, 0x62, 0x6d)

private fun deobfuscate(bytes: ByteArray): String =
    String(ByteArray(bytes.size) { (bytes[it].toInt() xor BUNDLED_KEY).toByte() }, Charsets.US_ASCII)
