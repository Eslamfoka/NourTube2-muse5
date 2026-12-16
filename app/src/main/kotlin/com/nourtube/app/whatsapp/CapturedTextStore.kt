package com.nourtube.app.whatsapp

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject

/** One text status the accessibility service read off the WhatsApp status screen. */
data class CapturedText(
    val id: Long,
    val text: String,
    val capturedAtMs: Long,
)

/**
 * Stores the text statuses captured from WhatsApp's status screen. Text statuses are never written to
 * disk by WhatsApp (unlike photo/video statuses), so the only place this data can come from is the
 * accessibility service reading the screen — and the only place to keep it is here.
 *
 * Backed by a plain [SharedPreferences] JSON blob rather than the app's DataStore so the accessibility
 * service (which isn't a Hilt-injected component) and the UI can share it by constructing the class
 * with a context. Capped at [MAX_ENTRIES], newest first, de-duplicated against the most recent capture
 * so re-reading the same status while it lingers on screen doesn't pile up duplicates.
 */
class CapturedTextStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Add [text], newest first. No-op for blank text or an exact repeat of the latest entry. */
    fun add(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val current = all()
        if (current.firstOrNull()?.text == trimmed || current.any { it.text == trimmed }) return
        val entry = CapturedText(System.currentTimeMillis(), trimmed, System.currentTimeMillis())
        write(listOf(entry) + current.take(MAX_ENTRIES - 1))
    }

    fun all(): List<CapturedText> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                CapturedText(o.getLong("id"), o.getString("text"), o.getLong("ts"))
            }
        }.getOrDefault(emptyList())
    }

    fun delete(id: Long) = write(all().filterNot { it.id == id })

    fun clear() = prefs.edit().remove(KEY).apply()

    /** Emits the current list and re-emits whenever it changes, so the UI updates live while capturing. */
    fun flow(): Flow<List<CapturedText>> = callbackFlow {
        trySend(all())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == KEY || changedKey == null) trySend(all())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun write(entries: List<CapturedText>) {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(JSONObject().put("id", e.id).put("text", e.text).put("ts", e.capturedAtMs))
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val PREFS = "whatsapp_captured_text"
        const val KEY = "entries"
        const val MAX_ENTRIES = 100
    }
}
