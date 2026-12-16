package com.nourtube.app.phonemedia

import android.content.Context
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers every phone file NourTube has played or queued, so it still plays after a restart.
 *
 * Phone files reach the player the same way WhatsApp statuses and shared links do: their URI is
 * [ExternalVideoRegistry.register]ed under a stable `ext_` id. That registry is in-memory only, and
 * the persisted play queue keeps just the id (a one-way hash of the URI). Without this store a
 * queued phone file came back after a restart as an id nothing could resolve.
 *
 * Kept apart from `TikTokImportedStore` (which `ExternalMediaRehydrator` replays) on purpose:
 * that store *is* the Links & Shared list, and phone files must not fill it up.
 *
 * SharedPreferences rather than DataStore because [rehydrate] runs synchronously in
 * `Application.onCreate`, before the restored queue can ask for anything. The list is capped at
 * [MAX_ENTRIES] (most recent kept), a couple of hundred kilobytes at most.
 */
/** One remembered phone file. [isAudio] makes the player open it in Music player mode. */
data class PhoneMediaEntry(val uri: String, val title: String, val isAudio: Boolean)

@Singleton
class PhoneMediaStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: ExternalVideoRegistry,
) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /** In-memory copy, oldest first, so a tap does not re-parse the JSON on the main thread. */
    private var cache: List<PhoneMediaEntry>? = null

    /** Registers [uri] for playback, remembers it, and returns its player id. */
    @Synchronized
    fun register(uri: String, title: String, isAudio: Boolean): String =
        registerAll(listOf(PhoneMediaEntry(uri, title, isAudio))).first()

    /**
     * [register] for many files with one write -- a folder's "Play all" can queue hundreds.
     *
     * When the cap is reached the OLDEST remembered files are dropped, never the ones being
     * registered now; and if a single batch is itself over the cap, its FIRST files are kept,
     * because those are the ones that play first after a restart.
     */
    @Synchronized
    fun registerAll(files: List<PhoneMediaEntry>): List<String> {
        val ids = files.map { registry.register(it.uri, it.title, it.uri, it.isAudio) }
        val fresh = files.distinctBy { it.uri }.take(MAX_ENTRIES)
        val freshUris = fresh.map { it.uri }.toSet()
        val older = entries().filterNot { it.uri in freshUris }
        val kept = older.takeLast(MAX_ENTRIES - fresh.size) + fresh
        cache = kept
        save(kept)
        return ids
    }

    /** Puts every remembered file back into the registry. Called once at app start. */
    @Synchronized
    fun rehydrate() {
        entries().forEach { registry.register(it.uri, it.title, it.uri, it.isAudio) }
    }

    private fun entries(): List<PhoneMediaEntry> = cache ?: load().also { cache = it }

    private fun load(): List<PhoneMediaEntry> = runCatching {
        val array = JSONArray(prefs.getString(KEY_ENTRIES, "[]"))
        (0 until array.length()).map { i ->
            val entry = array.getJSONObject(i)
            // "a" was added in v1.16.1; entries saved by 1.16.0 read as video until played again.
            PhoneMediaEntry(entry.getString("u"), entry.optString("t"), entry.optBoolean("a", false))
        }
    }.getOrDefault(emptyList())

    private fun save(entries: List<PhoneMediaEntry>) {
        val array = JSONArray()
        entries.forEach { array.put(JSONObject().put("u", it.uri).put("t", it.title).put("a", it.isAudio)) }
        prefs.edit().putString(KEY_ENTRIES, array.toString()).apply()
    }

    private companion object {
        const val PREFS = "phone_media"
        const val KEY_ENTRIES = "entries"
        const val MAX_ENTRIES = 2000
    }
}
