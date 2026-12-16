package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.library.api.HoldSpeed
import com.nourtube.app.library.api.PlayerPrefs
import com.nourtube.app.library.api.PlayerPrefsRepository
import com.nourtube.app.library.api.PlayerResizeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_RESIZE_MODE = stringPreferencesKey("player_resize_mode")
internal val KEY_REPEAT_ENABLED = booleanPreferencesKey("player_repeat_enabled")
internal val KEY_BRIGHTNESS_GESTURE_ENABLED = booleanPreferencesKey("player_brightness_gesture_enabled")
internal val KEY_ZOOM_GESTURE_ENABLED = booleanPreferencesKey("player_zoom_gesture_enabled")
internal val KEY_HOLD_SPEED = stringPreferencesKey("player_hold_speed")
internal val KEY_AUTO_QUEUE_ENABLED = booleanPreferencesKey("player_auto_queue_enabled")

/** The single source of defaults for every field below -- see [PlayerPrefs]'s own defaults. */
private val DEFAULTS = PlayerPrefs()

/**
 * Reads [PlayerPrefs] one field at a time (rather than as a single JSON blob, unlike
 * [ProfileRepositoryImpl]/[WatchHistoryRepositoryImpl]) so a corrupt/unrecognized value in *one*
 * field (e.g. an enum name from a future app version this build doesn't know about) falls back to
 * just that field's default instead of discarding the whole prefs object -- every other field the
 * user configured survives untouched.
 */
internal fun Preferences.toPlayerPrefs(): PlayerPrefs = PlayerPrefs(
    resizeMode = this[KEY_RESIZE_MODE]?.let { raw -> runCatching { PlayerResizeMode.valueOf(raw) }.getOrNull() }
        ?: DEFAULTS.resizeMode,
    repeatEnabled = this[KEY_REPEAT_ENABLED] ?: DEFAULTS.repeatEnabled,
    brightnessGestureEnabled = this[KEY_BRIGHTNESS_GESTURE_ENABLED] ?: DEFAULTS.brightnessGestureEnabled,
    zoomGestureEnabled = this[KEY_ZOOM_GESTURE_ENABLED] ?: DEFAULTS.zoomGestureEnabled,
    holdSpeed = this[KEY_HOLD_SPEED]?.let { raw -> runCatching { HoldSpeed.valueOf(raw) }.getOrNull() }
        ?: DEFAULTS.holdSpeed,
    autoQueueEnabled = this[KEY_AUTO_QUEUE_ENABLED] ?: DEFAULTS.autoQueueEnabled,
)

internal fun MutablePreferences.fromPlayerPrefs(prefs: PlayerPrefs) {
    this[KEY_RESIZE_MODE] = prefs.resizeMode.name
    this[KEY_REPEAT_ENABLED] = prefs.repeatEnabled
    this[KEY_BRIGHTNESS_GESTURE_ENABLED] = prefs.brightnessGestureEnabled
    this[KEY_ZOOM_GESTURE_ENABLED] = prefs.zoomGestureEnabled
    this[KEY_HOLD_SPEED] = prefs.holdSpeed.name
    this[KEY_AUTO_QUEUE_ENABLED] = prefs.autoQueueEnabled
}

@Singleton
class PlayerPrefsRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : PlayerPrefsRepository {

    override val prefs: Flow<PlayerPrefs> = dataStore.data.map { it.toPlayerPrefs() }

    override suspend fun update(transform: (PlayerPrefs) -> PlayerPrefs) {
        dataStore.edit { prefs -> prefs.fromPlayerPrefs(transform(prefs.toPlayerPrefs())) }
    }
}
