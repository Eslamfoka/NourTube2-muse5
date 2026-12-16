package com.nourtube.app

import com.nourtube.app.core.model.Video
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * How a queued video is written down and read back.
 *
 * Split out of `PlayQueuePersistence.kt`, which keeps the DataStore sidecar around it. Nothing here
 * touches Android, so the **desktop build compiles this file** and both platforms encode a saved
 * queue identically — a desktop queue written in a different shape would simply not load, and the
 * one place that would show up is a user's queue quietly coming back empty.
 */
private val queueJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** Manual JSON codec (`:app` has no kotlinx-serialization compiler plugin), TikTok-store style. */
fun encodeQueuedVideos(videos: List<Video>): String = buildJsonArray {
    videos.forEach { v ->
        add(
            buildJsonObject {
                put("id", v.id)
                put("title", v.title)
                put("channel", v.channelName)
                put("thumb", v.thumbnailUrl)
                put("duration", v.durationSeconds)
                v.channelId?.let { put("channelId", it) }
            },
        )
    }
}.toString()

fun parseQueuedVideos(raw: String): List<Video> {
    val array = runCatching { queueJson.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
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
        )
    }
}
