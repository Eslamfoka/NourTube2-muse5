package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.library.api.ProfileRepository
import com.nourtube.app.library.api.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_PROFILE = stringPreferencesKey("profile_json")

@Serializable
internal data class StoredUserProfile(
    val displayName: String,
    val email: String? = null,
    val isSignedIn: Boolean = false,
)

internal fun StoredUserProfile.toUserProfile(): UserProfile = UserProfile(displayName, email, isSignedIn)

internal fun UserProfile.toStoredUserProfile(): StoredUserProfile = StoredUserProfile(displayName, email, isSignedIn)

/** Corrupt/unparseable JSON must never crash the app -- it decodes to `null` (onboarding not completed). */
internal fun decodeProfile(raw: String?): UserProfile? {
    if (raw == null) return null
    return try {
        libraryJson.decodeFromString<StoredUserProfile>(raw).toUserProfile()
    } catch (e: Exception) {
        null
    }
}

@Singleton
class ProfileRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : ProfileRepository {

    override val profile: Flow<UserProfile?> = dataStore.data.map { prefs -> decodeProfile(prefs[KEY_PROFILE]) }

    override suspend fun save(profile: UserProfile) {
        dataStore.edit { prefs -> prefs[KEY_PROFILE] = libraryJson.encodeToString(profile.toStoredUserProfile()) }
    }
}
