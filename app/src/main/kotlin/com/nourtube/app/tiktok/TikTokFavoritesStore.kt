package com.nourtube.app.tiktok

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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

/** Persists favorited TikTok videos (Round 10). Interface + InMemory default mirrors IptvFavoritesStore. */
interface TikTokFavoritesStore {
    val favorites: Flow<List<TikTokVideo>>
    val favoriteIds: Flow<Set<String>>
    suspend fun toggle(video: TikTokVideo)
}

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

fun encodeTikTokVideos(videos: List<TikTokVideo>): String = buildJsonArray {
    videos.forEach { v ->
        add(
            buildJsonObject {
                put("id", v.id)
                put("desc", v.description)
                put("author", v.author)
                put("playUrl", v.playUrl)
                v.coverUrl?.let { put("cover", it) }
                v.sourceUrl?.let { put("srcUrl", it) }
                v.durationSeconds?.let { put("durSec", it) }
                if (v.importedAtMillis > 0L) put("importedAt", v.importedAtMillis)
            },
        )
    }
}.toString()

fun parseTikTokVideos(raw: String): List<TikTokVideo> {
    val array = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        TikTokVideo(
            id = id,
            // Decoded on read so titles saved by v1.15.4 and earlier, which kept Facebook's raw
            // `&#x642;...` references, heal on their own without the link being shared again.
            description = decodeMetaText(obj["desc"]?.jsonPrimitive?.contentOrNull.orEmpty()),
            author = obj["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            playUrl = obj["playUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            coverUrl = obj["cover"]?.jsonPrimitive?.contentOrNull,
            sourceUrl = obj["srcUrl"]?.jsonPrimitive?.contentOrNull,
            // v1.11.8 additions. Absent in anything written by an older build, which is exactly why
            // both are optional -- an existing user's saved list must keep decoding.
            durationSeconds = obj["durSec"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
            importedAtMillis = obj["importedAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
        )
    }
}

private val Context.tiktokFavoritesDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "tiktok_favorites")

@Singleton
class DataStoreTikTokFavoritesStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : TikTokFavoritesStore {
    private val store = context.tiktokFavoritesDataStore

    override val favorites: Flow<List<TikTokVideo>> = store.data.map { prefs ->
        prefs[KEY]?.let(::parseTikTokVideos) ?: emptyList()
    }
    override val favoriteIds: Flow<Set<String>> = favorites.map { list -> list.map { it.id }.toSet() }

    override suspend fun toggle(video: TikTokVideo) {
        store.edit { prefs ->
            val current = prefs[KEY]?.let(::parseTikTokVideos) ?: emptyList()
            val next = if (current.any { it.id == video.id }) {
                current.filterNot { it.id == video.id }
            } else {
                current + video
            }
            prefs[KEY] = encodeTikTokVideos(next)
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("tiktok_favorites_json")
    }
}

/** In-memory default for ViewModel construction defaults / tests. */
class InMemoryTikTokFavoritesStore : TikTokFavoritesStore {
    private val state = MutableStateFlow<List<TikTokVideo>>(emptyList())
    override val favorites: Flow<List<TikTokVideo>> = state
    override val favoriteIds: Flow<Set<String>> = state.map { list -> list.map { it.id }.toSet() }
    override suspend fun toggle(video: TikTokVideo) {
        state.value = if (state.value.any { it.id == video.id }) {
            state.value.filterNot { it.id == video.id }
        } else {
            state.value + video
        }
    }
}
