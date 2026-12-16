package com.nourtube.app.player

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import com.nourtube.app.library.api.WatchProgressStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists YouTube-side playback positions so an incomplete video RESUMES where the user left off
 * (Round 9). The real [ResumePositionSource] the `:player` module injects into `PlayerViewModel` --
 * lives in `:app` because that's where DataStore + kotlinx.serialization already are, and `:player`
 * deliberately can't depend on either. Stored as a single JSON object `{videoId: positionMs}`; a
 * near-complete save (>=95%) removes the entry so a finished video never resurfaces as "resume".
 */
@Singleton
class WatchPositionStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : ResumePositionSource, WatchProgressStore {

    private val store = context.watchPositionsDataStore

    /** Round 21: the whole saved-position map, for Home's "Continue watching" section. */
    override val progress: Flow<Map<String, Long>> = store.data.map { prefs ->
        prefs[KEY_POSITIONS]?.let(::parse) ?: emptyMap()
    }

    override suspend fun positionFor(videoId: String): Long {
        val prefs = store.data.first()
        val map = prefs[KEY_POSITIONS]?.let(::parse) ?: return 0L
        return map[videoId] ?: 0L
    }

    override suspend fun save(videoId: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0) return
        val finished = positionMs.toDouble() / durationMs.toDouble() >= 0.95
        store.edit { prefs ->
            val map = prefs[KEY_POSITIONS]?.let(::parse)?.toMutableMap() ?: mutableMapOf()
            if (finished) map.remove(videoId) else map[videoId] = positionMs
            prefs[KEY_POSITIONS] = encode(map)
        }
    }

    private fun parse(json: String): Map<String, Long> =
        runCatching {
            (LENIENT_JSON.parseToJsonElement(json) as? JsonObject)
                ?.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.longOrNull?.let { key to it } }
                ?.toMap()
        }.getOrNull() ?: emptyMap()

    private fun encode(map: Map<String, Long>): String =
        buildJsonObject { map.forEach { (key, value) -> put(key, JsonPrimitive(value)) } }.toString()

    private companion object {
        val KEY_POSITIONS = stringPreferencesKey("watch_positions_json")
        val LENIENT_JSON = Json { ignoreUnknownKeys = true; isLenient = true }
    }
}

private val Context.watchPositionsDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "watch_positions")

/** Binds [WatchPositionStore] as the [ResumePositionSource] `:player`'s PlayerViewModel injects. */
@Module
@InstallIn(SingletonComponent::class)
abstract class WatchPositionModule {
    @Binds
    abstract fun bindResumePositionSource(impl: WatchPositionStore): ResumePositionSource

    @Binds
    abstract fun bindWatchProgressStore(impl: WatchPositionStore): WatchProgressStore
}
