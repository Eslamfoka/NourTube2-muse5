package com.nourtube.app.iptv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Persists the IPTV portal credentials. Interface so ViewModels can be unit-tested with a fake. */
interface IptvCredentialStore {
    /** The saved credentials, or `null` when none are stored (or the server/username is blank). */
    val credentials: Flow<IptvCredentials?>
    suspend fun save(credentials: IptvCredentials)
    suspend fun clear()

    /**
     * The portal-reported account info captured at login (Nova redesign T2), for the IPTV home
     * footer. Defaults keep the many existing fakes compiling; the DataStore impl persists it
     * alongside the credentials (and [clear] wipes it with them).
     */
    val accountInfo: Flow<IptvAccountInfo?> get() = kotlinx.coroutines.flow.flowOf(null)
    suspend fun saveAccountInfo(info: IptvAccountInfo) {}
}

private val Context.iptvDataStore: DataStore<Preferences> by preferencesDataStore(name = "iptv_credentials")

/**
 * DataStore-backed [IptvCredentialStore]. The password is AES/GCM-encrypted with an Android
 * Keystore key (see [IptvCredentialCipher]) before it touches disk; server and username are
 * non-secret identifiers. Legacy plaintext passwords are read transparently and re-encrypted on
 * the next save.
 */
@Singleton
class DataStoreIptvCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvCredentialStore {
    private val store = context.iptvDataStore

    override val credentials: Flow<IptvCredentials?> = store.data.map { prefs ->
        val server = prefs[KEY_SERVER]
        val username = prefs[KEY_USERNAME]
        // Encrypted at rest via the Android Keystore (IptvCredentialCipher); a decrypt failure
        // (invalidated key) is treated as no usable password so the user is asked to log in again.
        val password = prefs[KEY_PASSWORD]?.let { IptvCredentialCipher.decryptIfNeeded(it) }
        if (server.isNullOrBlank() || username.isNullOrBlank() || password == null) null
        else IptvCredentials(server, username, password)
    }

    override suspend fun save(credentials: IptvCredentials) {
        store.edit { prefs ->
            prefs[KEY_SERVER] = credentials.serverUrl
            prefs[KEY_USERNAME] = credentials.username
            prefs[KEY_PASSWORD] = IptvCredentialCipher.encrypt(credentials.password)
        }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    override val accountInfo: Flow<IptvAccountInfo?> = store.data.map { prefs ->
        val username = prefs[KEY_ACCOUNT_USERNAME] ?: return@map null
        IptvAccountInfo(username, prefs[KEY_ACCOUNT_EXP_DATE]?.toLongOrNull())
    }

    override suspend fun saveAccountInfo(info: IptvAccountInfo) {
        store.edit { prefs ->
            prefs[KEY_ACCOUNT_USERNAME] = info.username
            val exp = info.expDateUnixSeconds
            if (exp != null) prefs[KEY_ACCOUNT_EXP_DATE] = exp.toString() else prefs.remove(KEY_ACCOUNT_EXP_DATE)
        }
    }

    private companion object {
        val KEY_SERVER = stringPreferencesKey("server_url")
        val KEY_USERNAME = stringPreferencesKey("username")
        val KEY_PASSWORD = stringPreferencesKey("password")
        val KEY_ACCOUNT_USERNAME = stringPreferencesKey("account_username")
        val KEY_ACCOUNT_EXP_DATE = stringPreferencesKey("account_exp_date")
    }
}
