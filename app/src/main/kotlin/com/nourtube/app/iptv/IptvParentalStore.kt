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
 * Persists the device-level parental-lock PIN (Phase 6 slice). A device without a PIN configured has
 * parental lock effectively off (nothing is hidden) -- the same "unconfigured = no behavior change"
 * default [IptvFavoritesStore] follows. Interface so the ViewModel can be unit-tested with a fake.
 */
interface IptvParentalStore {
    /** The configured PIN, or null if parental lock has never been set up on this device. */
    val pin: Flow<String?>

    /** Sets (or replaces) the parental-lock PIN. */
    suspend fun setPin(pin: String)

    /** Removes the PIN, turning parental lock back off. */
    suspend fun clearPin()
}

private val Context.iptvParentalDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_parental")

/** DataStore-backed [IptvParentalStore]. The PIN is a single preference key, device-wide (not per-account). */
@Singleton
class DataStoreIptvParentalStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvParentalStore {
    private val store = context.iptvParentalDataStore

    override val pin: Flow<String?> = store.data.map { it[KEY_PIN] }

    override suspend fun setPin(pin: String) {
        store.edit { it[KEY_PIN] = pin }
    }

    override suspend fun clearPin() {
        store.edit { it.remove(KEY_PIN) }
    }

    private companion object {
        val KEY_PIN = stringPreferencesKey("parental_pin")
    }
}

/**
 * In-memory [IptvParentalStore] used as [IptvViewModel]'s constructor default, so the ViewModel's
 * existing unit tests need no parental-lock wiring. Hilt always injects the real
 * [DataStoreIptvParentalStore] in production (it supplies every constructor arg, ignoring defaults).
 */
class InMemoryIptvParentalStore : IptvParentalStore {
    private val state = MutableStateFlow<String?>(null)
    override val pin: Flow<String?> = state
    override suspend fun setPin(pin: String) { state.value = pin }
    override suspend fun clearPin() { state.value = null }
}
