package com.nourtube.app.nourtv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nourtube.app.iptv.normalizeIptvServerUrl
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
 * Round 17: user-added playlists — the real fix for "most channels don't work". The built-in
 * iptv-org free lists are hit-or-miss; here the owner pastes ANY M3U playlist URL they're entitled
 * to (a free-to-air provider, or an M3U export from their paid nv2egy portal) and it shows up as
 * its own Nour TV category, cached + played through the exact same path as the built-ins.
 */
private val Context.nourTvCustomDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "nour_tv_custom")

private val customJson = Json { ignoreUnknownKeys = true; isLenient = true }

/** A user playlist as a [NourTvSection]; id is derived from the URL so it's stable + de-dupes. */
fun customSectionId(url: String): String = "custom_" + url.hashCode().toUInt().toString(16)

fun encodeCustomSections(sections: List<NourTvSection>): String = buildJsonArray {
    sections.forEach { s ->
        add(
            buildJsonObject {
                put("name", s.name)
                put("url", s.playlistUrl)
            },
        )
    }
}.toString()

fun parseCustomSections(raw: String): List<NourTvSection> {
    val array = runCatching { customJson.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val url = obj["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: url
        NourTvSection(customSectionId(url), name, url)
    }
}

@Singleton
class NourTvCustomStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val store = context.nourTvCustomDataStore

    val sections: Flow<List<NourTvSection>> = store.data.map { prefs ->
        prefs[KEY]?.let(::parseCustomSections) ?: emptyList()
    }

    /**
     * Adds a playlist. The URL is normalized (adds a scheme if missing); a blank URL is ignored;
     * re-adding the same URL just updates its label (id is URL-derived, so no duplicate row).
     */
    suspend fun add(name: String, url: String) {
        val cleanUrl = normalizeIptvServerUrl(url)
        if (cleanUrl.isBlank()) return
        val cleanName = name.trim().ifBlank { cleanUrl.substringAfterLast('/').ifBlank { "My playlist" } }
        store.edit { prefs ->
            val current = prefs[KEY]?.let(::parseCustomSections) ?: emptyList()
            val next = current.filterNot { it.playlistUrl == cleanUrl } +
                NourTvSection(customSectionId(cleanUrl), cleanName, cleanUrl)
            prefs[KEY] = encodeCustomSections(next)
        }
    }

    suspend fun remove(sectionId: String) {
        store.edit { prefs ->
            val current = prefs[KEY]?.let(::parseCustomSections) ?: emptyList()
            prefs[KEY] = encodeCustomSections(current.filterNot { it.id == sectionId })
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("nour_tv_custom_json")
    }
}
