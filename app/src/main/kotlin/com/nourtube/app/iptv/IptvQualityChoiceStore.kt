package com.nourtube.app.iptv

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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers the last chosen quality variant per merged multi-quality family (owner request,
 * build 1029): once the owner picks "BEIN SPORT HD 2M" inside the merged BEIN SPORT group, tapping
 * the family tile again opens that quality directly instead of asking every time. Keyed by the
 * family's lowercase base title (the same key [groupDivisions] merges on); the value is the chosen
 * variant's portal category id. A saved id that no longer exists among the family's variants is
 * ignored (portals reshuffle categories), falling back to the variant picker.
 */
interface IptvQualityChoiceStore {
    /** family key (lowercase base title) -> chosen portal category id. */
    val choices: Flow<Map<String, String>>

    suspend fun remember(familyKey: String, categoryId: String)
}

private val Context.iptvQualityChoicesDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_quality_choices")

private val KEY_CHOICES = stringPreferencesKey("choices")
private const val FIELD_SEP = ""
private const val ENTRY_SEP = "\n"

/** DataStore-backed [IptvQualityChoiceStore]; the map is one flat preference string. */
@Singleton
class DataStoreIptvQualityChoiceStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvQualityChoiceStore {

    private val store = context.iptvQualityChoicesDataStore

    override val choices: Flow<Map<String, String>> = store.data.map { prefs ->
        prefs[KEY_CHOICES]
            ?.split(ENTRY_SEP)
            ?.mapNotNull { entry ->
                val i = entry.indexOf(FIELD_SEP)
                if (i <= 0) null else entry.substring(0, i) to entry.substring(i + 1)
            }
            ?.toMap()
            ?: emptyMap()
    }

    override suspend fun remember(familyKey: String, categoryId: String) {
        store.edit { prefs ->
            val current = prefs[KEY_CHOICES]
                ?.split(ENTRY_SEP)
                ?.mapNotNull { entry ->
                    val i = entry.indexOf(FIELD_SEP)
                    if (i <= 0) null else entry.substring(0, i) to entry.substring(i + 1)
                }
                ?.toMap()
                ?: emptyMap()
            val next = current + (familyKey to categoryId)
            prefs[KEY_CHOICES] = next.entries.joinToString(ENTRY_SEP) { (k, v) -> "$k$FIELD_SEP$v" }
        }
    }
}

/** In-memory [IptvQualityChoiceStore] for tests and previews. */
class InMemoryIptvQualityChoiceStore : IptvQualityChoiceStore {
    override val choices = MutableStateFlow<Map<String, String>>(emptyMap())
    override suspend fun remember(familyKey: String, categoryId: String) {
        choices.value = choices.value + (familyKey to categoryId)
    }
}
