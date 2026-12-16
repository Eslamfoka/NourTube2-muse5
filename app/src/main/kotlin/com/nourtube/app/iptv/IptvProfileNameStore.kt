package com.nourtube.app.iptv

import android.accounts.AccountManager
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

private val KEY_DISPLAY_NAME = stringPreferencesKey("profile_display_name")

/**
 * Whether the name prompt has been shown, tracked separately from the name itself.
 *
 * Needed because "Skip" leaves no name, and keying the prompt off a null name alone would ask again
 * on every launch — which is exactly the nagging the Skip button is there to avoid.
 */
private val KEY_NAME_ASKED = androidx.datastore.preferences.core.booleanPreferencesKey("profile_name_asked")

private val Context.iptvProfileDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_profile")

/**
 * What the app calls the person using it.
 *
 * The Live TV dashboard used to greet them with the portal username — "Late night?, c535300" — which
 * is meaningless to someone the owner handed the app to, and in the shared build it also leaks the
 * account id onto the home screen. This holds a real name instead: taken from the device's Google
 * account when there is one, otherwise asked for once on first launch.
 */
@Singleton
class IptvProfileNameStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** The chosen name, or null when it hasn't been set yet (which triggers the first-run prompt). */
    val displayName: Flow<String?> = context.iptvProfileDataStore.data.map {
        it[KEY_DISPLAY_NAME]?.takeIf { name -> name.isNotBlank() }
    }

    /** True once the prompt has been answered either way, so it's never shown twice. */
    val hasBeenAsked: Flow<Boolean> = context.iptvProfileDataStore.data.map { it[KEY_NAME_ASKED] == true }

    suspend fun setDisplayName(name: String) {
        context.iptvProfileDataStore.edit {
            it[KEY_DISPLAY_NAME] = name.trim().take(40)
            it[KEY_NAME_ASKED] = true
        }
    }

    /** The user chose not to give a name; the greeting stays impersonal and won't ask again. */
    suspend fun skipNamePrompt() {
        context.iptvProfileDataStore.edit { it[KEY_NAME_ASKED] = true }
    }

    /**
     * A name suggested from the device's Google account, to pre-fill the prompt.
     *
     * Reads only the account **address** via [AccountManager], which needs no runtime permission on
     * modern Android — the full profile name would mean Google Sign-In, an OAuth consent screen and a
     * client id, which is a lot of machinery for pre-filling one text field. The local part is
     * cleaned up ("eslam.kwit22" -> "Eslam Kwit22"), and the user can overwrite it anyway.
     *
     * Returns null when there's no Google account or the read is refused; the prompt then just
     * starts empty.
     */
    fun suggestedNameFromDeviceAccount(): String? = runCatching {
        val email = AccountManager.get(context)
            .getAccountsByType("com.google")
            .firstOrNull()
            ?.name
            ?: return null
        prettifyEmailLocalPart(email)
    }.getOrNull()
}

/**
 * `eslam.kwit22@gmail.com` -> `Eslam Kwit22`. Separators become spaces and each word is capitalised.
 * Returns null when there's nothing usable left. Pure.
 */
internal fun prettifyEmailLocalPart(email: String): String? {
    val local = email.substringBefore('@').trim()
    if (local.isEmpty()) return null
    return local.split('.', '_', '-', '+')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
        .takeIf { it.isNotBlank() }
}
