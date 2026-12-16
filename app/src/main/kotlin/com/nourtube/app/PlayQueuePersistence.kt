package com.nourtube.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nourtube.app.core.model.Video
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Round 15: the play queue survives app restarts. [PlayQueue] itself stays a pure in-memory
 * `@Singleton` (its 18 unit tests untouched); this sidecar restores the saved queue once at app
 * start and mirrors every later change back into DataStore. The owner's report — "I only see two
 * videos in the queue" — is the memory-only queue silently dropping everything whenever Android
 * killed the process; now the lined-up videos come back.
 */
private val Context.playQueueDataStore: DataStore<Preferences> by preferencesDataStore(name = "play_queue")

@Singleton
class PlayQueuePersistence @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playQueue: PlayQueue,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Called once from [NourTubeApplication.onCreate]: restore, then mirror changes forever. */
    fun start() {
        scope.launch {
            val saved = runCatching { context.playQueueDataStore.data.first()[KEY] }.getOrNull()
            if (saved != null) playQueue.restore(parseQueuedVideos(saved))
            // drop(1) skips the just-restored (or initial empty) emission — only real changes write.
            playQueue.items.drop(1).collect { items ->
                runCatching {
                    context.playQueueDataStore.edit { prefs -> prefs[KEY] = encodeQueuedVideos(items) }
                }
            }
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("play_queue_json")
    }
}
