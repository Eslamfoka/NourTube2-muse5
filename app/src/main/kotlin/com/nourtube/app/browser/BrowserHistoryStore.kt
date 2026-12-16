package com.nourtube.app.browser

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** One visited page in the External Browser's history. */
data class BrowserHistoryEntry(val url: String, val title: String)

private val KEY_HISTORY = stringPreferencesKey("browser_history")
private const val MAX_HISTORY = 60

/**
 * Persisted history of pages visited in the External Browser tab (newest first, deduped by URL,
 * capped at [MAX_HISTORY]). DataStore-backed via [BrowserHistoryDataStore] -- the same simple
 * pattern the startup prefs use. Records are newline-separated, url and title tab-separated; both
 * are sanitized of tabs/newlines on the way in ([sanitizeField]), so the encoding is unambiguous.
 * Encoding is pure helpers so it stays testable.
 */
@Singleton
class BrowserHistoryStore @Inject constructor(
    @BrowserHistoryDataStore private val dataStore: DataStore<Preferences>,
) {
    val history: Flow<List<BrowserHistoryEntry>> = dataStore.data.map { decodeHistory(it[KEY_HISTORY]) }

    /** Record a visit (moves an existing URL back to the front rather than duplicating it). */
    suspend fun record(url: String, title: String) {
        val cleanUrl = sanitizeField(url)
        if (cleanUrl.isBlank()) return
        dataStore.edit { prefs ->
            val current = decodeHistory(prefs[KEY_HISTORY])
            val entry = BrowserHistoryEntry(cleanUrl, sanitizeField(title).ifBlank { cleanUrl })
            val updated = listOf(entry) + current.filterNot { it.url == cleanUrl }
            prefs[KEY_HISTORY] = encodeHistory(updated.take(MAX_HISTORY))
        }
    }

    suspend fun clear() {
        dataStore.edit { it[KEY_HISTORY] = "" }
    }
}

private fun sanitizeField(value: String): String = value.replace('\t', ' ').replace('\n', ' ').trim()

internal fun encodeHistory(entries: List<BrowserHistoryEntry>): String =
    entries.joinToString("\n") { it.url + "\t" + it.title }

internal fun decodeHistory(raw: String?): List<BrowserHistoryEntry> =
    raw?.split("\n")?.mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val parts = line.split("\t", limit = 2)
        BrowserHistoryEntry(parts[0], parts.getOrElse(1) { parts[0] })
    }.orEmpty()
