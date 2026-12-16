package com.nourtube.app.iptv

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One thing queued to watch — the parameters needed to open the IPTV player for it. Covers movies,
 * series episodes and live channels uniformly (the same shape the player route already uses).
 */
data class IptvQueueItem(
    val kind: String,      // "movie" | "series" | "live" | "catchup"
    val id: String,
    val ext: String,
    val title: String,
    val seriesId: String? = null,
    val season: String? = null,
)

/**
 * The user's play queue for IPTV (movies / series / live) — a persisted, ordered list they build with
 * "Add to queue" and play through from the Queue screen. Kept in [SharedPreferences] as a JSON array
 * so it survives restarts; a singleton-ish store constructed with a context, shared by the add
 * actions and the queue screen. De-duplicated by (kind,id) so adding the same item twice is a no-op.
 */
class IptvQueueStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun add(item: IptvQueueItem) {
        val current = all()
        if (current.any { it.kind == item.kind && it.id == item.id }) return
        write(current + item)
    }

    fun remove(item: IptvQueueItem) = write(all().filterNot { it.kind == item.kind && it.id == item.id })

    fun clear() = prefs.edit().remove(KEY).apply()

    fun contains(kind: String, id: String): Boolean = all().any { it.kind == kind && it.id == id }

    fun all(): List<IptvQueueItem> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                IptvQueueItem(
                    kind = o.getString("kind"),
                    id = o.getString("id"),
                    ext = o.optString("ext", "ts"),
                    title = o.optString("title"),
                    seriesId = o.optString("seriesId").ifBlank { null },
                    season = o.optString("season").ifBlank { null },
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Emits the queue now and on every change, so the Queue screen updates live. */
    fun flow(): Flow<List<IptvQueueItem>> = callbackFlow {
        trySend(all())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, k ->
            if (k == KEY || k == null) trySend(all())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun write(items: List<IptvQueueItem>) {
        val arr = JSONArray()
        items.forEach { e ->
            arr.put(
                JSONObject()
                    .put("kind", e.kind).put("id", e.id).put("ext", e.ext).put("title", e.title)
                    .put("seriesId", e.seriesId ?: "").put("season", e.season ?: ""),
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val PREFS = "iptv_queue"
        const val KEY = "items"
    }
}
