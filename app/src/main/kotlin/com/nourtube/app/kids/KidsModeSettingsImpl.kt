package com.nourtube.app.kids

import android.content.Context
import com.nourtube.app.KEY_KIDS_PIN
import com.nourtube.app.SETTINGS_PREFS
import com.nourtube.app.library.api.KidsModeSettings
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The persisted half of YouTube Kids Mode (v1.14.0).
 *
 * Lives in `:app` rather than beside the feed in `:feature-browse` for one reason: it reuses the
 * **existing** kids-mode PIN written by [com.nourtube.app.AppSettingsStore], and that store is an
 * `:app` class. Re-implementing [hashKidsPin] on the other side of the module boundary would mean
 * two copies of a salt that must never disagree, so the contract goes through
 * [KidsModeSettings] in `:library-api` and only this side touches the PIN.
 *
 * `SharedPreferences` rather than DataStore, matching `AppSettingsStore`: the state is two small
 * values, and the toggle has to be readable synchronously when the Subscriptions screen first
 * composes so Kids Mode cannot flash the normal feed for a frame before the real value arrives.
 * That flash is not cosmetic here -- it is the general feed briefly appearing in a mode whose whole
 * purpose is that it never does.
 */
@Singleton
class KidsModeSettingsImpl @Inject constructor(
    @ApplicationContext context: Context,
) : KidsModeSettings {

    private val prefs = context.getSharedPreferences(KIDS_YT_PREFS, Context.MODE_PRIVATE)

    /** The settings file `AppSettingsStore` owns -- read here only for the PIN hash. */
    private val settingsPrefs = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_YT_KIDS_ENABLED, false))
    override val kidsModeEnabled: Flow<Boolean> = _enabled.asStateFlow()

    private val _disabled = MutableStateFlow(
        prefs.getStringSet(KEY_YT_KIDS_DISABLED, emptySet())?.toSet() ?: emptySet(),
    )
    override val disabledChannelIds: Flow<Set<String>> = _disabled.asStateFlow()

    /** Synchronous read for the first composition -- see the class doc on why the flash matters. */
    val enabledNow: Boolean get() = _enabled.value

    override suspend fun enable() = setEnabled(true)

    override suspend fun disable() = setEnabled(false)

    private fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_YT_KIDS_ENABLED, value).apply()
        _enabled.value = value
    }

    override suspend fun setChannelEnabled(channelId: String, enabled: Boolean) {
        val next = _disabled.value.toMutableSet()
        // Stored as the DISABLED set, so "enable" is a removal. See KidsModeSettings' class doc.
        if (enabled) next.remove(channelId) else next.add(channelId)
        writeDisabled(next)
    }

    override suspend fun setAllChannelsEnabled(allChannelIds: List<String>, enabled: Boolean) {
        writeDisabled(if (enabled) emptySet() else allChannelIds.toSet())
    }

    /**
     * `putStringSet` is handed a fresh copy, never the live set.
     *
     * `SharedPreferences` does not defensively copy, and mutating a set previously passed to it is
     * a documented way to corrupt what gets written on the next commit.
     */
    private fun writeDisabled(next: Set<String>) {
        prefs.edit().putStringSet(KEY_YT_KIDS_DISABLED, HashSet(next)).apply()
        _disabled.value = next.toSet()
    }

    override fun parentPinIsSet(): Boolean = !settingsPrefs.getString(KEY_KIDS_PIN, null).isNullOrBlank()

    override fun verifyParentPin(pin: String): Boolean =
        verifyKidsPin(pin, settingsPrefs.getString(KEY_KIDS_PIN, null))

    private companion object {
        const val KIDS_YT_PREFS = "nourtube_kids_youtube"
        const val KEY_YT_KIDS_ENABLED = "yt_kids_enabled"
        const val KEY_YT_KIDS_DISABLED = "yt_kids_disabled_channels"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class KidsModeSettingsModule {
    @Binds
    abstract fun bindKidsModeSettings(impl: KidsModeSettingsImpl): KidsModeSettings
}
