package com.nourtube.desktop

import com.nourtube.app.core.model.Video
import com.nourtube.app.feature.browse.FEED_CACHE_WINDOW_HOURS
import com.nourtube.app.feature.browse.withinFeedWindow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * The subscriptions feed, on disk.
 *
 * The phone keeps this in DataStore behind `SubscriptionsFeedStore`; the desktop keeps its state in
 * plain JSON under `~/.nourtube-desktop/`, as it already does for the IPTV login and favourites. The
 * *rules* about what belongs in the feed are not reimplemented here — [withinFeedWindow] and the
 * rest come from the phone's own source.
 *
 * ## Why it is persisted at all
 *
 * A cold feed is 61 channel extractions. Without a cache, every launch pays that before showing
 * anything, and every launch is another 61-request burst at YouTube — which is precisely the
 * pattern recorded on the phone as having got the owner's IP throttled. Persisting means a restart
 * shows yesterday's feed instantly and refreshes behind it.
 *
 * Videos are pruned to the [FEED_CACHE_WINDOW_HOURS] window on the way in and on the way out, so
 * the file cannot grow without bound.
 */
class DesktopFeedStore(private val file: File = defaultFile()) {

    /** Every cached video, newest-window only. */
    fun load(nowMillis: Long = System.currentTimeMillis()): List<Video> {
        val raw = runCatching { if (file.exists()) file.readText() else null }.getOrNull() ?: return emptyList()
        return withinFeedWindow(parseFeed(raw), nowMillis)
    }

    /** Replaces the cache with [videos], pruned to the window. Best-effort: a failed write is not fatal. */
    fun save(videos: List<Video>, nowMillis: Long = System.currentTimeMillis()) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(encodeFeed(withinFeedWindow(videos, nowMillis)))
        }
    }

    /** When the cache was last written, or `null` if it never was. */
    fun lastRefreshedAtMillis(): Long? =
        runCatching { file.lastModified().takeIf { it > 0L && file.exists() } }.getOrNull()

    companion object {
        fun defaultFile(): File = File(File(System.getProperty("user.home"), ".nourtube-desktop"), "feed.json")
    }
}

private val feedJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * The feed's own JSON shape.
 *
 * Deliberately separate from `PlayQueueCodec`'s: the queue stores what is needed to *play* an item,
 * while the feed additionally needs [Video.uploadedAtMillis] — without it every cached video would
 * fall out of the 24-hour window the moment it was read back, which would look exactly like the
 * cache not working.
 */
fun encodeFeed(videos: List<Video>): String = buildJsonArray {
    videos.forEach { v ->
        add(
            buildJsonObject {
                put("id", v.id)
                put("title", v.title)
                put("channel", v.channelName)
                put("thumb", v.thumbnailUrl)
                put("duration", v.durationSeconds)
                v.channelId?.let { put("channelId", it) }
                v.channelAvatarUrl?.let { put("channelAvatar", it) }
                v.viewCount?.let { put("views", it) }
                v.uploadedText?.let { put("uploadedText", it) }
                v.uploadedAtMillis?.let { put("uploadedAt", it) }
            },
        )
    }
}.toString()

fun parseFeed(raw: String): List<Video> {
    val array = runCatching { feedJson.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        Video(
            id = id,
            title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            channelName = obj["channel"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            thumbnailUrl = obj["thumb"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            durationSeconds = obj["duration"]?.jsonPrimitive?.intOrNull ?: 0,
            channelId = obj["channelId"]?.jsonPrimitive?.contentOrNull,
            channelAvatarUrl = obj["channelAvatar"]?.jsonPrimitive?.contentOrNull,
            viewCount = obj["views"]?.jsonPrimitive?.longOrNull,
            uploadedText = obj["uploadedText"]?.jsonPrimitive?.contentOrNull,
            uploadedAtMillis = obj["uploadedAt"]?.jsonPrimitive?.longOrNull,
        )
    }
}

/** A watched-video id set, persisted so an opened video stays out of the feed across restarts. */
class WatchedStore(private val file: File = defaultFile()) {

    fun load(): Set<String> = runCatching {
        if (!file.exists()) return@runCatching emptySet<String>()
        file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }.getOrDefault(emptySet())

    fun save(ids: Set<String>) {
        runCatching {
            file.parentFile?.mkdirs()
            // Capped so a long-running install cannot grow this without limit. The feed window is
            // 48 hours, so ids older than the most recent few thousand can never affect it again.
            file.writeText(ids.toList().takeLast(MAX_WATCHED_IDS).joinToString("\n"))
        }
    }

    companion object {
        const val MAX_WATCHED_IDS = 5_000
        fun defaultFile(): File = File(File(System.getProperty("user.home"), ".nourtube-desktop"), "watched.txt")
    }
}
