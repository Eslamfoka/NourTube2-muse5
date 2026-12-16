package com.nourtube.app.feature.browse

import com.nourtube.app.library.api.SubscribedChannel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** YouTube's service id in NewPipe's schema. This app has no other source of subscriptions. */
private const val NEWPIPE_YOUTUBE_SERVICE_ID = 0

private val exportJson = Json { prettyPrint = true }

/** Default filename offered when exporting, so a saved file is recognisable a month later. */
fun subscriptionsExportFileName(nowMillis: Long): String {
    val stamp = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
        .format(java.util.Date(nowMillis))
    return "nourtube_subscriptions_$stamp.json"
}

/**
 * Encodes [channels] as a subscriptions export.
 *
 * **The format is NewPipe's `subscriptions.json` deliberately**, not a NourTube-specific one:
 * [TakeoutSubscriptionsParser] already reads that shape, so an export imports straight back into
 * this app with no new parsing code and no chance of the two drifting apart. It also happens to make
 * the file usable by NewPipe itself, and it's what gets pasted into `assets/default_subscriptions.json`
 * to seed a fresh install (see the seeder in `:app`).
 *
 * Neither this nor the importer carries avatars or the original subscribe date — the importer fills
 * those in — so nothing is lost by omitting them here.
 *
 * Pure, so a round trip through [TakeoutSubscriptionsParser.parse] is directly testable.
 */
fun encodeSubscriptionsExport(channels: List<SubscribedChannel>): String {
    val root = buildJsonObject {
        put("app_version", JsonPrimitive("NourTube"))
        put("app_version_int", JsonPrimitive(0))
        put("subscriptions", buildJsonArray {
            channels.forEach { channel ->
                add(
                    buildJsonObject {
                        put("service_id", JsonPrimitive(NEWPIPE_YOUTUBE_SERVICE_ID))
                        put("url", JsonPrimitive(channel.channelId))
                        put("name", JsonPrimitive(channel.name))
                    },
                )
            }
        })
    }
    return exportJson.encodeToString(JsonObject.serializer(), root)
}
