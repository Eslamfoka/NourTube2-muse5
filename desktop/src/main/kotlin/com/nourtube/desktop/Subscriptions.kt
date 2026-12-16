package com.nourtube.desktop

import org.json.JSONObject

/** A bundled YouTube channel subscription (name + channel URL). */
data class YtSubscription(val name: String, val url: String)

/**
 * The owner's YouTube channel subscriptions, bundled with the app (the desktop mirror of the Android
 * shared build's `default_subscriptions.json`). Loaded from resources so the handed-out build comes
 * pre-loaded with the owner's channels.
 */
object Subscriptions {
    val bundled: List<YtSubscription> by lazy { load() }

    private fun load(): List<YtSubscription> = runCatching {
        val stream = Subscriptions::class.java.getResourceAsStream("/default_subscriptions.json")
            ?: return@runCatching emptyList()
        val text = stream.bufferedReader().use { it.readText() }
        val arr = JSONObject(text).optJSONArray("subscriptions") ?: return@runCatching emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url")
            if (url.isBlank() || !url.contains("youtube.com")) null
            else YtSubscription(o.optString("name").ifBlank { url }, url)
        }
    }.getOrDefault(emptyList())
}
