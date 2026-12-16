package com.nourtube.app

import android.content.Context
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import com.nourtube.app.core.ui.locale.AppLocaleWrapper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import androidx.annotation.StringRes

/** Round 23: app theme mode. Default DARK preserves the pre-R23 pinned-dark identity. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Round 23: app language. Default ENGLISH so the forced 0.17.0 looks unchanged until the user opts into Arabic. */
enum class AppLanguage(val tag: String) { SYSTEM("system"), ENGLISH("en"), ARABIC("ar") }

/**
 * SharedPreferences file/keys — read both from the Hilt store AND synchronously in [AppLocale]
 * (before Hilt exists).
 *
 * The file name and the language key are aliases of [AppLocaleWrapper]'s constants rather than
 * separate literals: `:player`'s notification service also has to read the chosen language, and it
 * cannot see this module. Two spellings of the same key would drift silently — the service would
 * simply keep showing English.
 */
const val SETTINGS_PREFS = AppLocaleWrapper.PREFS
const val KEY_THEME = "theme_mode"
const val KEY_LANGUAGE = AppLocaleWrapper.KEY_LANGUAGE
// Bumped whenever the welcome tour is rewritten, so everyone sees the new one once. v3 (v1.9.5):
// the owner asked for the SHARED build's welcome to read as a complete first-version tour of the
// whole app rather than the earlier summary -- existing installs have the v2 flag set, so without a
// new key they would never see it.
const val KEY_WELCOME_SHOWN = "welcome_shown_v3"

/** Last versionCode whose What's-new screen was shown (0 = never; see WhatsNewScreen's doc). */
const val KEY_LAST_SEEN_VERSION = "last_seen_version_code_v1"
const val KEY_NEW_VIDEO_NOTIFICATIONS = "new_video_notifications"
const val KEY_IPTV_ALERTS = "iptv_alerts"
const val KEY_NAV_STYLE = "nav_style"
const val KEY_PLAYER_SKIN = "player_skin"
const val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
const val KEY_MOBILE_QUALITY = "mobile_quality"
const val KEY_KIDS_MODE = "kids_mode_enabled"
const val KEY_KIDS_PIN = "kids_mode_pin_hash"

/**
 * The video-player control design the user picked, applied to the Live TV / movies / series player
 * (and the YouTube player where plumbed). Differ by accent colour and control-scrim style — a visible
 * skin choice without changing the control layout the player depends on.
 */
enum class PlayerSkin(@StringRes val labelRes: Int) {
    CLASSIC(R.string.player_skin_classic),
    NEON(R.string.player_skin_neon),
    GLASS(R.string.player_skin_glass),
    SUNSET(R.string.player_skin_sunset),
    MUSIC(R.string.player_skin_music),
}

/**
 * Round 23: user settings for theme + language. Backed by [android.content.SharedPreferences] (not
 * DataStore) precisely because the language must be readable SYNCHRONOUSLY in
 * `MainActivity.attachBaseContext` — which runs before Hilt injection and can't await a Flow. The
 * theme is exposed as a [StateFlow] so toggling it recomposes the app immediately (no restart);
 * a language change needs an Activity recreate to re-wrap the locale.
 */
@Singleton
class AppSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(readTheme())
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _language = MutableStateFlow(readLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    /**
     * Round 25: whether new-video phone notifications for subscribed channels are on (default on).
     * Toggling it (re)schedules or cancels the periodic background check right away, so the change
     * takes effect without an app restart. Startup re-applies the schedule from this value too (see
     * [com.nourtube.app.NourTubeApplication.onCreate]).
     */
    private val _newVideoNotifications = MutableStateFlow(prefs.getBoolean(KEY_NEW_VIDEO_NOTIFICATIONS, true))
    val newVideoNotifications: StateFlow<Boolean> = _newVideoNotifications.asStateFlow()

    /**
     * Round 26: which of the six NOUR bottom-bar styles is active. StateFlow-backed so switching it
     * recomposes the bar instantly (no restart). Default LIGHTBOX — the clearest "see the letters" one.
     */
    /** R27: Live TV alerts (new episodes, new movies, match kick-offs). Default on. */
    private val _iptvAlerts = MutableStateFlow(prefs.getBoolean(KEY_IPTV_ALERTS, true))
    val iptvAlerts: StateFlow<Boolean> = _iptvAlerts.asStateFlow()

    // 0.23.x (owner request): the NOUR bottom-bar style is randomised on every app launch — a fresh
    // look each open — rather than a persisted choice. AppSettingsStore is a process singleton, so
    // `.random()` here runs once per launch. `setNavStyle` still works within a session.
    private val _navStyle = MutableStateFlow(NavStyle.entries.random())
    val navStyle: StateFlow<NavStyle> = _navStyle.asStateFlow()

    /**
     * Data saver (v1.13.0): downloads wait for Wi-Fi. **Default off** -- this changes existing
     * behaviour, so nobody gets it without asking.
     */
    private val _wifiOnlyDownloads = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY_DOWNLOADS, false))
    val wifiOnlyDownloads: StateFlow<Boolean> = _wifiOnlyDownloads.asStateFlow()

    fun setWifiOnlyDownloads(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_DOWNLOADS, enabled).apply()
        _wifiOnlyDownloads.value = enabled
    }

    /** Video ceiling on mobile data. Default UNLIMITED, i.e. exactly the old behaviour. */
    private val _mobileQuality = MutableStateFlow(readMobileQuality())
    val mobileQuality: StateFlow<com.nourtube.app.datasaver.MobileQuality> = _mobileQuality.asStateFlow()

    private fun readMobileQuality(): com.nourtube.app.datasaver.MobileQuality = runCatching {
        com.nourtube.app.datasaver.MobileQuality.valueOf(
            prefs.getString(KEY_MOBILE_QUALITY, com.nourtube.app.datasaver.MobileQuality.UNLIMITED.name)!!,
        )
    }.getOrDefault(com.nourtube.app.datasaver.MobileQuality.UNLIMITED)

    fun setMobileQuality(quality: com.nourtube.app.datasaver.MobileQuality) {
        prefs.edit().putString(KEY_MOBILE_QUALITY, quality.name).apply()
        _mobileQuality.value = quality
    }

    /**
     * Kids mode (v1.13.0): browser, Live TV, Links and settings are hidden until the PIN is entered.
     * A local convenience lock, not a security boundary -- see `KidsModeRules`.
     */
    private val _kidsMode = MutableStateFlow(prefs.getBoolean(KEY_KIDS_MODE, false))
    val kidsMode: StateFlow<Boolean> = _kidsMode.asStateFlow()

    /** The hashed PIN, or null when kids mode has never been set up. */
    val kidsPinHash: String? get() = prefs.getString(KEY_KIDS_PIN, null)

    /** Turns kids mode on and stores the PIN that will be needed to leave it. */
    fun enableKidsMode(pinHash: String) {
        prefs.edit().putString(KEY_KIDS_PIN, pinHash).putBoolean(KEY_KIDS_MODE, true).apply()
        _kidsMode.value = true
    }

    /** Leaves kids mode. Callers MUST verify the PIN first -- this does not check it. */
    fun disableKidsMode() {
        prefs.edit().putBoolean(KEY_KIDS_MODE, false).apply()
        _kidsMode.value = false
    }

    /** Chosen player-control design; persisted so it sticks across launches. Default CLASSIC. */
    private val _playerSkin = MutableStateFlow(readPlayerSkin())
    val playerSkin: StateFlow<PlayerSkin> = _playerSkin.asStateFlow()

    private fun readPlayerSkin(): PlayerSkin =
        runCatching { PlayerSkin.valueOf(prefs.getString(KEY_PLAYER_SKIN, PlayerSkin.CLASSIC.name)!!) }
            .getOrDefault(PlayerSkin.CLASSIC)

    fun setPlayerSkin(skin: PlayerSkin) {
        prefs.edit().putString(KEY_PLAYER_SKIN, skin.name).apply()
        _playerSkin.value = skin
    }

    private fun readNavStyle(): NavStyle =
        runCatching { NavStyle.valueOf(prefs.getString(KEY_NAV_STYLE, NavStyle.LIGHTBOX.name)!!) }
            .getOrDefault(NavStyle.LIGHTBOX)

    private fun readTheme(): ThemeMode =
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.DARK.name)!!) }.getOrDefault(ThemeMode.DARK)

    // Default SYSTEM (follow the phone's language) since 0.23.x; the user can still pick EN/AR
    // manually in Settings and that choice sticks.
    private fun readLanguage(): AppLanguage =
        AppLanguage.entries.firstOrNull { it.tag == prefs.getString(KEY_LANGUAGE, AppLanguage.SYSTEM.tag) }
            ?: AppLanguage.SYSTEM

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.tag).apply()
        _language.value = language
    }

    fun setNewVideoNotifications(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NEW_VIDEO_NOTIFICATIONS, enabled).apply()
        _newVideoNotifications.value = enabled
        com.nourtube.app.notify.applyNewVideosSchedule(context, enabled)
    }

    /**
     * R27: whether Live TV alerts are on (default on) — new episodes of series being watched, newly
     * added movies, and football fixtures about to start. Toggling re-applies or cancels the
     * periodic check immediately, matching how [setNewVideoNotifications] behaves.
     */
    fun setIptvAlerts(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IPTV_ALERTS, enabled).apply()
        _iptvAlerts.value = enabled
        com.nourtube.app.iptv.alerts.applyIptvAlertSchedule(context, enabled)
    }

    fun setNavStyle(style: NavStyle) {
        prefs.edit().putString(KEY_NAV_STYLE, style.name).apply()
        _navStyle.value = style
    }
}

/** Exposes [AppSettingsStore] + the resolver config to composables. */
@HiltViewModel
class AppSettingsViewModel @Inject constructor(
    val store: AppSettingsStore,
    val resolverSettings: com.nourtube.app.resolver.ResolverSettingsStore,
    alertStore: com.nourtube.app.iptv.alerts.IptvAlertStore,
) : ViewModel() {
    /**
     * When the Live TV check last ran and what it found — the settings screen's proof that the
     * alerts are alive. Held as state rather than read once so "Check now" updates the line in place.
     */
    val iptvAlertLastRun = alertStore.lastRun.stateIn(
        viewModelScope,
        kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000),
        null,
    )
}
