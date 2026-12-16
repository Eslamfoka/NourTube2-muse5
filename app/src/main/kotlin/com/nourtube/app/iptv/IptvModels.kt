package com.nourtube.app.iptv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * IPTV data models + pure Xtream Codes helpers (Part D). Everything here is dependency-free (no
 * network, no Android) and unit-tested, matching the codebase's parser discipline
 * ([com.nourtube.app.vpn.parseVpnServers], `TakeoutSubscriptionsParser`, etc.).
 *
 * Xtream Codes is the near-universal username+password IPTV portal API: a `player_api.php` endpoint
 * for auth + category/stream listings, and predictable `/live|movie/{user}/{pass}/{id}.{ext}` stream
 * URLs. This is what "log in with a server URL + username + password" almost always means.
 */

/** The user's IPTV portal credentials (Xtream Codes). [serverUrl] is normalized via [normalizeIptvServerUrl]. */
data class IptvCredentials(
    val serverUrl: String,
    val username: String,
    val password: String,
)

/** A channel category/group (Xtream `get_live_categories`). */
data class IptvCategory(val id: String, val name: String)

/** A single live channel (Xtream `get_live_streams`). */
data class IptvChannel(
    val streamId: String,
    val name: String,
    val iconUrl: String?,
    val categoryId: String?,
    /** Whether the portal advertises catch-up/timeshift support for this channel (`tv_archive`). */
    val tvArchive: Boolean = false,
    /** How many days back the catch-up archive is retained (`tv_archive_duration`); 0 if unsupported. */
    val tvArchiveDurationDays: Int = 0,
    /** The portal's channel number (`num`) — Nova shows it beside each row in the Live list; 0 when absent. */
    val num: Int = 0,
)

/** A single VOD movie (Xtream `get_vod_streams`). [isAdult] gates the Phase 6 parental lock. */
data class IptvMovie(
    val streamId: String,
    val name: String,
    val iconUrl: String?,
    val categoryId: String?,
    val containerExtension: String,
    val isAdult: Boolean = false,
    /** When the portal added this VOD entry (`added`, unix seconds); 0 when absent. Drives RECENTLY ADDED. */
    val addedUnixSeconds: Long = 0,
)

/** A single series (Xtream `get_series`). */
data class IptvSeries(
    val seriesId: String,
    val name: String,
    val coverUrl: String?,
    val plot: String?,
    val categoryId: String?,
    /**
     * The show's release date string as the portal sends it (`releaseDate`, e.g. "2023-05-01" or
     * just "2024"). Xtream has no reliable per-series added-timestamp, so RECENTLY ADDED for series
     * falls back to release YEAR (see recentlyAddedSeries) — documented approximation, not a bug.
     */
    val releaseDate: String? = null,
)

/** A season of a series (Xtream `get_series_info` `seasons` entries). */
data class IptvSeason(
    val seasonNumber: String,
    val name: String,
    val episodeCount: Int,
)

/** A single episode of a series (Xtream `get_series_info` `episodes` entries). */
data class IptvEpisode(
    val id: String,
    val episodeNum: Int,
    val title: String,
    val seasonNumber: String,
    val containerExtension: String,
    /** From the episode's nested `info.duration_secs`; 0 when the portal omits it. */
    val durationSecs: Int = 0,
    /** The episode still (`info.movie_image`); null when absent — UI falls back to the series cover. */
    val imageUrl: String? = null,
)

/**
 * The shared metadata shape of `get_series_info`'s root `info` object and `get_vod_info`'s `info`
 * object (redesign T8): everything the Nova detail page's Directed By / Release Date / Genre / Plot
 * / Cast rows and star rating need. All fields nullable — real portals omit any of them freely.
 */
data class IptvContentDetails(
    val plot: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val genre: String? = null,
    val releaseDate: String? = null,
    val rating5: Float? = null,
)

/** The full `get_series_info` response: a series' seasons and its episodes grouped by season number. */
data class IptvSeriesInfo(
    val seasons: List<IptvSeason>,
    val episodesBySeason: Map<String, List<IptvEpisode>>,
    /** The root `info` metadata block, or null when the portal sends none. */
    val details: IptvContentDetails? = null,
)

/**
 * A single EPG program listing for a live channel (Xtream/Ministra `get_short_epg`). [title] and
 * [description] are already base64-decoded. Backend-only for now (Part D/P3): not yet wired into the
 * ViewModel/UI -- fetching this per-channel across a list of potentially hundreds of channels is an
 * N+1 API-call problem that needs its own batching/visibility-aware design, and this project's real
 * test account returns an empty `epg_listings` array (no EPG provisioned), so end-to-end display can't
 * be verified against it. The parser/URL/API method are still implemented and tested against the
 * standard documented shape so a future EPG UI has ready-made, correct plumbing to build on.
 */
data class IptvEpgProgram(
    val id: String,
    val title: String,
    val description: String,
    val startUnixSeconds: Long?,
    val endUnixSeconds: Long?,
)

/**
 * The account facts shown on the IPTV home footer (Nova redesign T2): the portal-reported username
 * and subscription expiry (`user_info.exp_date`, unix seconds; null when the portal omits it), plus
 * the connection allowance (Round 26).
 *
 * **Why connections are here now.** The owner reported that "when many users, it drops". That isn't
 * an app limit — it's the IPTV *subscription's*. Every Xtream account is sold with a
 * `max_connections` cap (commonly 1 or 2), and the portal reports how many are in use right now as
 * `active_cons`. Go over the cap and the portal refuses the next stream, which on the phone looks
 * exactly like the app breaking. Both numbers were sitting unread in the same login response this
 * already parses; surfacing them turns an inexplicable failure into a number you can look at.
 */
data class IptvAccountInfo(
    val username: String,
    val expDateUnixSeconds: Long?,
    /** How many simultaneous streams this subscription allows; null when the portal omits it. */
    val maxConnections: Int? = null,
    /** How many are in use right now, across every device on this account. */
    val activeConnections: Int? = null,
) {
    /** True when every allowed connection is already in use — the next stream will be refused. */
    val isAtConnectionLimit: Boolean
        get() {
            val max = maxConnections ?: return false
            val active = activeConnections ?: return false
            return max > 0 && active >= max
        }
}

private val lenientJson = Json { ignoreUnknownKeys = true; isLenient = true }

private fun JsonElement?.str(): String = when (this) {
    is JsonPrimitive -> contentOrNull ?: ""
    else -> ""
}

private fun String.parseJsonArrayOrNull(): JsonArray? =
    runCatching { lenientJson.parseToJsonElement(this) as? JsonArray }.getOrNull()

private fun String.parseJsonObjectOrNull(): JsonObject? =
    runCatching { lenientJson.parseToJsonElement(this) as? JsonObject }.getOrNull()

/**
 * Whether an Xtream `player_api.php` login response indicates a valid, active account: `user_info`
 * present with `auth == 1` and a non-"Disabled"/"Banned"/"Expired" status. Any parse failure or a
 * missing/zero `auth` is treated as a failed login.
 */
fun parseXtreamAuthSuccess(json: String): Boolean {
    val root = json.parseJsonObjectOrNull() ?: return false
    val userInfo = root["user_info"] as? JsonObject ?: return false
    val auth = userInfo["auth"].str()
    if (auth != "1") return false
    val status = userInfo["status"].str().lowercase()
    return status.isEmpty() || status == "active"
}

/**
 * Parses the account info out of the same `player_api.php` login body [parseXtreamAuthSuccess]
 * validates. Null when `user_info` is missing entirely (or the body isn't JSON); a present
 * `user_info` with a null/absent `exp_date` still parses (some portals never expire accounts).
 */
fun parseXtreamAccountInfo(json: String): IptvAccountInfo? {
    val root = json.parseJsonObjectOrNull() ?: return null
    val userInfo = root["user_info"] as? JsonObject ?: return null
    return IptvAccountInfo(
        username = userInfo["username"].str(),
        expDateUnixSeconds = userInfo["exp_date"].str().toLongOrNull(),
        // Portals return these as JSON strings ("2") about as often as numbers, and some omit them
        // entirely — .str().toIntOrNull() handles all three without throwing.
        maxConnections = userInfo["max_connections"].str().toIntOrNull(),
        activeConnections = userInfo["active_cons"].str().toIntOrNull(),
    )
}

/** "August 13, 2026"-style rendering of an account expiry for the home footer, or "N/A" when unknown. */
fun formatExpirationDate(expDateUnixSeconds: Long?): String {
    if (expDateUnixSeconds == null) return "N/A"
    return java.time.Instant.ofEpochSecond(expDateUnixSeconds)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy"))
}

/** Parses an Xtream `get_live_categories` / `get_vod_categories` response into [IptvCategory]s. */
fun parseXtreamCategories(json: String): List<IptvCategory> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj["category_id"].str()
        val name = obj["category_name"].str()
        if (id.isBlank() || name.isBlank()) null else IptvCategory(id, name)
    }
}

/** Parses an Xtream `get_live_streams` response into [IptvChannel]s (drops entries with no stream id). */
fun parseXtreamLiveStreams(json: String): List<IptvChannel> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val streamId = obj["stream_id"].str()
        if (streamId.isBlank()) return@mapNotNull null
        IptvChannel(
            streamId = streamId,
            name = obj["name"].str().ifBlank { "Channel $streamId" },
            iconUrl = obj["stream_icon"].str().takeIf { it.isNotBlank() },
            categoryId = obj["category_id"].str().takeIf { it.isNotBlank() },
            tvArchive = obj["tv_archive"].str() == "1",
            tvArchiveDurationDays = obj["tv_archive_duration"].str().toIntOrNull() ?: 0,
            num = obj["num"].str().toIntOrNull() ?: 0,
        )
    }
}

/** Parses an Xtream `get_vod_streams` response into [IptvMovie]s (drops entries with no stream id). */
fun parseXtreamVodStreams(json: String): List<IptvMovie> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val streamId = obj["stream_id"].str()
        if (streamId.isBlank()) return@mapNotNull null
        IptvMovie(
            streamId = streamId,
            name = obj["name"].str().ifBlank { "Movie $streamId" },
            iconUrl = obj["stream_icon"].str().takeIf { it.isNotBlank() },
            categoryId = obj["category_id"].str().takeIf { it.isNotBlank() },
            containerExtension = obj["container_extension"].str().ifBlank { "mp4" },
            // Xtream sends is_adult as "1"/"0" (sometimes a bare int); absent -> not adult, same as
            // every other portal-shape field here that's read defensively rather than required.
            isAdult = obj["is_adult"].str() == "1",
            addedUnixSeconds = obj["added"].str().toLongOrNull() ?: 0L,
        )
    }
}

/** Parses an Xtream `get_series` response into [IptvSeries] (drops entries with no series id). */
fun parseXtreamSeries(json: String): List<IptvSeries> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val seriesId = obj["series_id"].str()
        if (seriesId.isBlank()) return@mapNotNull null
        IptvSeries(
            seriesId = seriesId,
            name = obj["name"].str().ifBlank { "Series $seriesId" },
            coverUrl = obj["cover"].str().takeIf { it.isNotBlank() },
            plot = obj["plot"].str().takeIf { it.isNotBlank() },
            categoryId = obj["category_id"].str().takeIf { it.isNotBlank() },
            // Panels spell this three ways in the wild; read them all (drives RECENTLY ADDED).
            releaseDate = (
                obj["releaseDate"].str()
                    .ifBlank { obj["release_date"].str() }
                    .ifBlank { obj["releasedate"].str() }
                ).takeIf { it.isNotBlank() },
        )
    }
}

/**
 * Parses an Xtream `get_series_info` response into an [IptvSeriesInfo]: the `seasons` array and the
 * `episodes` object (keyed by season number, each value an array of episode entries). Returns empty
 * lists/maps on any parse failure.
 */
fun parseXtreamSeriesInfo(json: String): IptvSeriesInfo {
    val root = json.parseJsonObjectOrNull()
        ?: return IptvSeriesInfo(emptyList(), emptyMap())

    val details = (root["info"] as? JsonObject)?.toContentDetails()

    val seasons = (root["seasons"] as? JsonArray)?.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val seasonNumber = obj["season_number"].str()
        if (seasonNumber.isBlank()) return@mapNotNull null
        IptvSeason(
            seasonNumber = seasonNumber,
            name = obj["name"].str().ifBlank { "Season $seasonNumber" },
            episodeCount = obj["episode_count"].str().toIntOrNull() ?: 0,
        )
    } ?: emptyList()

    val episodesBySeason = (root["episodes"] as? JsonObject)?.entries?.mapNotNull { (seasonKey, value) ->
        val array = value as? JsonArray ?: return@mapNotNull null
        val episodes = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj["id"].str()
            if (id.isBlank()) return@mapNotNull null
            val episodeNum = obj["episode_num"].str().toIntOrNull() ?: 0
            val episodeInfo = obj["info"] as? JsonObject
            IptvEpisode(
                id = id,
                episodeNum = episodeNum,
                title = obj["title"].str().ifBlank { "Episode $episodeNum" },
                seasonNumber = seasonKey.ifBlank { obj["season"].str() },
                containerExtension = obj["container_extension"].str().ifBlank { "mp4" },
                durationSecs = episodeInfo?.get("duration_secs").str().toIntOrNull() ?: 0,
                imageUrl = episodeInfo?.get("movie_image").str().takeIf { it.isNotBlank() },
            )
        }
        seasonKey to episodes
    }?.toMap() ?: emptyMap()

    return IptvSeriesInfo(seasons = seasons, episodesBySeason = episodesBySeason, details = details)
}

/**
 * Parses a `get_vod_info` response's `info` object (movie detail metadata), or null when absent.
 * CAVEAT vs every other parser here: get_vod_info's exact shape was NOT captured from this
 * project's real portal (the list endpoints were) — hence the extra-defensive all-nullable shape
 * and the dual releaseDate/releasedate key read seen across Xtream panel implementations.
 */
fun parseXtreamVodInfo(json: String): IptvContentDetails? {
    val root = json.parseJsonObjectOrNull() ?: return null
    val info = root["info"] as? JsonObject ?: return null
    return info.toContentDetails()
}

private fun JsonObject.toContentDetails(): IptvContentDetails = IptvContentDetails(
    plot = this["plot"].str().takeIf { it.isNotBlank() },
    cast = this["cast"].str().takeIf { it.isNotBlank() },
    director = this["director"].str().takeIf { it.isNotBlank() },
    genre = this["genre"].str().takeIf { it.isNotBlank() },
    releaseDate = (this["releaseDate"].str().ifBlank { this["releasedate"].str() }).takeIf { it.isNotBlank() },
    rating5 = this["rating_5based"].str().toFloatOrNull(),
)

/** "48m" / "1h 30m" / "2h" episode-duration chip; "" for unknown/nonpositive. */
fun formatDurationShort(durationSecs: Int): String {
    if (durationSecs <= 0) return ""
    val totalMinutes = durationSecs / 60
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours == 0 -> "${minutes}m"
        minutes == 0 -> "${hours}h"
        else -> "${hours}h ${minutes}m"
    }
}

/**
 * Parses an Xtream/Ministra `get_short_epg` response into [IptvEpgProgram]s. Tolerant of a missing or
 * empty `epg_listings` array (this project's real test account has no EPG provisioned and returns
 * exactly that), and of any malformed/non-JSON body -- all resolve to an empty list rather than
 * throwing, same discipline as every other parser here.
 */
fun parseXtreamShortEpg(json: String): List<IptvEpgProgram> {
    val root = json.parseJsonObjectOrNull() ?: return emptyList()
    val listings = root["epg_listings"] as? JsonArray ?: return emptyList()
    return listings.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj["id"].str()
        if (id.isBlank()) return@mapNotNull null
        IptvEpgProgram(
            id = id,
            title = obj["title"].str().base64DecodedOrSelf(),
            description = obj["description"].str().base64DecodedOrSelf(),
            startUnixSeconds = obj["start_timestamp"].str().toLongOrNull(),
            endUnixSeconds = obj["stop_timestamp"].str().toLongOrNull(),
        )
    }
}

/** Xtream base64-encodes EPG title/description; some portals send plain text instead -- fall back to it. */
private fun String.base64DecodedOrSelf(): String {
    if (isBlank()) return this
    return runCatching { String(java.util.Base64.getDecoder().decode(this)) }.getOrDefault(this)
}

private val m3uAttrRegex = Regex("""([\w-]+)="([^"]*)"""")

/**
 * Parses an extended M3U playlist (P4's tractable half -- the near-universal simple-IPTV-list
 * format: an `#EXTM3U` header, then `#EXTINF:<duration> key="value"...,<Display Name>` lines each
 * followed by the stream URL) into [IptvChannel]s.
 *
 * [IptvChannel.streamId] is set to the entry's own URL: unlike Xtream, an M3U entry has no separate
 * numeric id to derive a play URL from -- the URL *is* the only identifier, so it doubles as both (see
 * [M3uIptvSource.liveStreamUrl], a direct passthrough). `group-title` becomes [IptvChannel.categoryId]
 * (both the id and, via [m3uCategories], the display name -- M3U has no separate category-id concept);
 * entries with no `group-title` get a null categoryId.
 *
 * Tolerant of blank lines, CRLF line endings, and non-`#EXTINF` comment/directive lines (e.g.
 * `#EXTVLCOPT:...`). Returns an empty list for anything that isn't recognizably M3U at all, rather
 * than misparsing arbitrary text one line at a time.
 */
fun parseM3uPlaylist(text: String): List<IptvChannel> {
    if (!text.contains("#EXTM3U") && !text.contains("#EXTINF")) return emptyList()

    val channels = mutableListOf<IptvChannel>()
    var pendingName: String? = null
    var pendingLogo: String? = null
    var pendingGroup: String? = null

    for (rawLine in text.lines()) {
        val line = rawLine.trim()
        when {
            line.startsWith("#EXTINF") -> {
                val attrs = m3uAttrRegex.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
                pendingLogo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
                pendingGroup = attrs["group-title"]?.takeIf { it.isNotBlank() }
                pendingName = line.substringAfterLast(',').trim().takeIf { it.isNotBlank() }
            }
            line.isBlank() || line.startsWith("#") -> Unit // header / other directives / comments
            else -> {
                // Any other non-blank, non-comment line is the stream URL for the pending #EXTINF.
                channels += IptvChannel(
                    streamId = line,
                    name = pendingName ?: line,
                    iconUrl = pendingLogo,
                    categoryId = pendingGroup,
                )
                pendingName = null
                pendingLogo = null
                pendingGroup = null
            }
        }
    }
    return channels
}

/** Distinct, sorted `group-title` values from [channels] as pseudo-categories (id == name; M3U has no separate id). */
fun m3uCategories(channels: List<IptvChannel>): List<IptvCategory> =
    channels.mapNotNull { it.categoryId }.distinct().sorted().map { IptvCategory(id = it, name = it) }

/**
 * Normalizes a user-typed IPTV server URL: adds `http://` if no scheme, strips a trailing slash and
 * any accidental `/player_api.php` the user pasted. Returns "" for blank input.
 */
fun normalizeIptvServerUrl(raw: String): String {
    var url = raw.trim()
    if (url.isEmpty()) return ""
    if (!url.startsWith("http://") && !url.startsWith("https://")) url = "http://$url"
    url = url.removeSuffix("/")
    url = url.removeSuffix("/player_api.php")
    return url.removeSuffix("/")
}

/** The Xtream `player_api.php` URL for [action] (or just login when [action] is null). */
fun xtreamApiUrl(
    credentials: IptvCredentials,
    action: String? = null,
    categoryId: String? = null,
    seriesId: String? = null,
    streamId: String? = null,
    vodId: String? = null,
): String {
    val base = "${credentials.serverUrl}/player_api.php" +
        "?username=${credentials.username.urlEncoded()}&password=${credentials.password.urlEncoded()}"
    return buildString {
        append(base)
        if (action != null) append("&action=$action")
        if (categoryId != null) append("&category_id=${categoryId.urlEncoded()}")
        if (seriesId != null) append("&series_id=${seriesId.urlEncoded()}")
        if (streamId != null) append("&stream_id=${streamId.urlEncoded()}")
        if (vodId != null) append("&vod_id=${vodId.urlEncoded()}")
    }
}

/**
 * The Xtream portal's full-lineup M3U export (`get.php?type=m3u_plus`) for these credentials —
 * the standard one-URL playlist every Xtream Codes portal serves. Round 18: this is how the Nour TV
 * "Import my channels" button pulls the user's OWN paid subscription (nv2egy) into Nour TV without
 * any typing, so their real beIN/sports lineup shows up through the source they're entitled to.
 * `output=ts` matches [xtreamLiveStreamUrl]'s default container (libVLC-native, works on nv2egy).
 */
fun xtreamM3uUrl(credentials: IptvCredentials): String =
    "${credentials.serverUrl}/get.php" +
        "?username=${credentials.username.urlEncoded()}&password=${credentials.password.urlEncoded()}" +
        "&type=m3u_plus&output=ts"

/**
 * The playable URL for a live channel. Defaults to `.ts` (MPEG-TS), which libVLC plays natively;
 * some portals also serve HLS (`.m3u8`) via an explicit [extension] override.
 */
fun xtreamLiveStreamUrl(credentials: IptvCredentials, streamId: String, extension: String = "ts"): String =
    "${credentials.serverUrl}/live/${credentials.username.urlEncoded()}/${credentials.password.urlEncoded()}/$streamId.$extension"

/**
 * The HLS variant of a live `.ts` URL, or null when [url] is not a `.ts` address. Xtream portals
 * commonly serve a channel's `.ts` endpoint dead while `/live/u/p/id.m3u8` still plays, so the
 * fullscreen player retries this once before telling the viewer the channel failed (owner report:
 * "Couldn't play ART+TARAB+USA").
 */
fun liveHlsFallbackUrl(url: String): String? =
    if (url.endsWith(".ts")) url.removeSuffix(".ts") + ".m3u8" else null

/** The playable URL for a VOD movie (Xtream `get_vod_streams`'s `stream_id` + `container_extension`). */
fun xtreamMovieUrl(credentials: IptvCredentials, streamId: String, extension: String): String =
    "${credentials.serverUrl}/movie/${credentials.username.urlEncoded()}/${credentials.password.urlEncoded()}/$streamId.$extension"

/** The playable URL for a series episode (Xtream `get_series_info`'s episode `id` + `container_extension`). */
fun xtreamSeriesEpisodeUrl(credentials: IptvCredentials, episodeId: String, extension: String): String =
    "${credentials.serverUrl}/series/${credentials.username.urlEncoded()}/${credentials.password.urlEncoded()}/$episodeId.$extension"

/**
 * The playable URL for catch-up/timeshift playback (P6, for channels with [IptvChannel.tvArchive]),
 * starting at [startUnixSeconds] for [durationMinutes]. Uses the widely-documented `/timeshift/` path
 * shape (mirroring this file's other `/live//movie//series/` path conventions):
 * `{server}/timeshift/{user}/{pass}/{durationMinutes}/{yyyy-MM-dd:HH-mm}/{streamId}.{ext}`.
 *
 * Caveat, unlike the other URL builders here: this could NOT be verified against a real
 * archive-enabled portal (this project's real test account never confirmed `tv_archive` support),
 * and both the exact path shape and the start-time's timezone (UTC here, a documented but not
 * universal convention) are known to vary across different Xtream panel implementations. Treat this
 * as a best-effort, most-common-convention implementation, not a verified one.
 */
fun xtreamCatchupUrl(
    credentials: IptvCredentials,
    streamId: String,
    startUnixSeconds: Long,
    durationMinutes: Int,
    extension: String = "ts",
): String {
    val start = java.time.Instant.ofEpochSecond(startUnixSeconds)
        .atZone(java.time.ZoneOffset.UTC)
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm"))
    return "${credentials.serverUrl}/timeshift/${credentials.username.urlEncoded()}/${credentials.password.urlEncoded()}/" +
        "$durationMinutes/$start/$streamId.$extension"
}

/**
 * Serializes favorite [channels] to a JSON array string for persistence (see IptvFavoritesStore),
 * using the SAME field names Xtream's `get_live_streams` uses so the round-trip reader is simply
 * [parseXtreamLiveStreams] — no separate favorites parser to keep in sync.
 */
fun encodeFavoriteChannels(channels: List<IptvChannel>): String =
    buildJsonArray {
        channels.forEach { channel ->
            add(
                buildJsonObject {
                    put("stream_id", channel.streamId)
                    put("name", channel.name)
                    channel.iconUrl?.let { put("stream_icon", it) }
                    channel.categoryId?.let { put("category_id", it) }
                    put("tv_archive", if (channel.tvArchive) "1" else "0")
                    put("tv_archive_duration", channel.tvArchiveDurationDays.toString())
                },
            )
        }
    }.toString()

/**
 * A saved playback position ("Continue Watching", Nova redesign T4). [key] is "kind:contentId"
 * (e.g. "movie:123", "series:917338") so one entry exists per playable item. [seriesId] is kept for
 * series so resuming can rebuild the episode context; "" for movies.
 */
data class IptvPlaybackPosition(
    val key: String,
    val kind: String,
    val contentId: String,
    val title: String,
    val posterUrl: String?,
    val ext: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val seriesId: String = "",
)

/** Serializes positions for the DataStore key (see IptvPositionStore); reader is [parsePlaybackPositions]. */
fun encodePlaybackPositions(positions: List<IptvPlaybackPosition>): String =
    buildJsonArray {
        positions.forEach { p ->
            add(
                buildJsonObject {
                    put("key", p.key)
                    put("kind", p.kind)
                    put("content_id", p.contentId)
                    put("title", p.title)
                    p.posterUrl?.let { put("poster", it) }
                    put("ext", p.ext)
                    put("position_ms", p.positionMs.toString())
                    put("duration_ms", p.durationMs.toString())
                    put("updated_at", p.updatedAt.toString())
                    put("series_id", p.seriesId)
                },
            )
        }
    }.toString()

/** Defensive reader for [encodePlaybackPositions]'s output: anything malformed → empty/skipped. */
fun parsePlaybackPositions(json: String): List<IptvPlaybackPosition> {
    val array = json.parseJsonArrayOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val key = obj["key"].str()
        if (key.isBlank()) return@mapNotNull null
        IptvPlaybackPosition(
            key = key,
            kind = obj["kind"].str(),
            contentId = obj["content_id"].str(),
            title = obj["title"].str(),
            posterUrl = obj["poster"].str().takeIf { it.isNotBlank() },
            ext = obj["ext"].str(),
            positionMs = obj["position_ms"].str().toLongOrNull() ?: 0L,
            durationMs = obj["duration_ms"].str().toLongOrNull() ?: 0L,
            updatedAt = obj["updated_at"].str().toLongOrNull() ?: 0L,
            seriesId = obj["series_id"].str(),
        )
    }
}

private fun String.urlEncoded(): String =
    java.net.URLEncoder.encode(this, "UTF-8").replace("+", "%20")
