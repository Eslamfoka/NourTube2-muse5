package com.nourtube.app.nourtv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nourtube.app.iptv.IptvChannel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Round 16: Nour TV favorites + recently-watched, persisted in their own DataStore — deliberately
 * SEPARATE from the Xtream IPTV stores (different world: no portal, channel identity is the stream
 * URL itself). Same manual-JSON + DataStore pattern as the TikTok stores.
 */
private val Context.nourTvDataStore: DataStore<Preferences> by preferencesDataStore(name = "nour_tv")

private val nourTvJson = Json { ignoreUnknownKeys = true; isLenient = true }

fun encodeNourTvChannels(channels: List<IptvChannel>): String = buildJsonArray {
    channels.forEach { c ->
        add(
            buildJsonObject {
                put("url", c.streamId)
                put("name", c.name)
                c.iconUrl?.let { put("icon", it) }
                c.categoryId?.let { put("group", it) }
            },
        )
    }
}.toString()

fun parseNourTvChannels(raw: String): List<IptvChannel> {
    val array = runCatching { nourTvJson.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val url = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        IptvChannel(
            streamId = url,
            name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { url },
            iconUrl = obj["icon"]?.jsonPrimitive?.contentOrNull,
            categoryId = obj["group"]?.jsonPrimitive?.contentOrNull,
        )
    }
}

/** Recents are capped so the wall stays a wall, not an endless log. */
const val NOUR_TV_RECENTS_CAP = 30

@Singleton
class NourTvStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val store = context.nourTvDataStore

    val favorites: Flow<List<IptvChannel>> = store.data.map { prefs ->
        prefs[FAVORITES_KEY]?.let(::parseNourTvChannels) ?: emptyList()
    }

    val favoriteUrls: Flow<Set<String>> = favorites.map { list -> list.map { it.streamId }.toSet() }

    /** Newest-first recently watched. */
    val recents: Flow<List<IptvChannel>> = store.data.map { prefs ->
        prefs[RECENTS_KEY]?.let(::parseNourTvChannels) ?: emptyList()
    }

    suspend fun toggleFavorite(channel: IptvChannel) {
        store.edit { prefs ->
            val current = prefs[FAVORITES_KEY]?.let(::parseNourTvChannels) ?: emptyList()
            val next = if (current.any { it.streamId == channel.streamId }) {
                current.filterNot { it.streamId == channel.streamId }
            } else {
                current + channel
            }
            prefs[FAVORITES_KEY] = encodeNourTvChannels(next)
        }
    }

    suspend fun recordWatched(channel: IptvChannel) {
        store.edit { prefs ->
            val current = prefs[RECENTS_KEY]?.let(::parseNourTvChannels) ?: emptyList()
            val next = (listOf(channel) + current.filterNot { it.streamId == channel.streamId })
                .take(NOUR_TV_RECENTS_CAP)
            prefs[RECENTS_KEY] = encodeNourTvChannels(next)
        }
    }

    private companion object {
        val FAVORITES_KEY = stringPreferencesKey("nour_tv_favorites_json")
        val RECENTS_KEY = stringPreferencesKey("nour_tv_recents_json")
    }
}
