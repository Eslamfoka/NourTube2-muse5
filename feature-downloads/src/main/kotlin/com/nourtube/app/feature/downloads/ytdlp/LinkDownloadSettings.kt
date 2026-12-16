package com.nourtube.app.feature.downloads.ytdlp

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Speed-limit choices in bytes/second. null = unlimited. */
val SPEED_LIMIT_CHOICES: List<Long?> = listOf(null, 256L * 1024, 512L * 1024, 1024L * 1024, 2L * 1024 * 1024, 5L * 1024 * 1024)

/** "512 KB/s" / "2 MB/s". Unlimited is a translated string chosen by the UI. */
fun speedLimitLabel(bytesPerSecond: Long): String =
    if (bytesPerSecond >= 1024 * 1024) "${bytesPerSecond / (1024 * 1024)} MB/s" else "${bytesPerSecond / 1024} KB/s"

/**
 * Download Manager settings for link downloads: Wi-Fi only, speed limit, save folder.
 * New and resumed jobs read them when they are queued.
 */
@Singleton
class LinkDownloadSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("nourtube_link_download_settings", Context.MODE_PRIVATE)

    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI, false))
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _speedLimit = MutableStateFlow(prefs.getLong(KEY_SPEED, 0L).takeIf { it > 0 })
    val speedLimit: StateFlow<Long?> = _speedLimit.asStateFlow()

    /** A SAF tree URI the user picked, or null for the default Movies/NourTube and Music/NourTube. */
    private val _folderUri = MutableStateFlow(prefs.getString(KEY_FOLDER, null))
    val folderUri: StateFlow<String?> = _folderUri.asStateFlow()

    /** The floating download bubble over other apps (off until the user turns it on). */
    private val _bubbleEnabled = MutableStateFlow(prefs.getBoolean(KEY_BUBBLE, false))
    val bubbleEnabled: StateFlow<Boolean> = _bubbleEnabled.asStateFlow()

    fun setBubbleEnabled(value: Boolean) {
        _bubbleEnabled.value = value
        prefs.edit().putBoolean(KEY_BUBBLE, value).apply()
    }

    fun setWifiOnly(value: Boolean) {
        _wifiOnly.value = value
        prefs.edit().putBoolean(KEY_WIFI, value).apply()
    }

    fun setSpeedLimit(bytesPerSecond: Long?) {
        _speedLimit.value = bytesPerSecond
        prefs.edit().putLong(KEY_SPEED, bytesPerSecond ?: 0L).apply()
    }

    fun setFolderUri(uri: String?) {
        _folderUri.value = uri
        prefs.edit().putString(KEY_FOLDER, uri).apply()
    }

    private companion object {
        const val KEY_WIFI = "wifiOnly"
        const val KEY_SPEED = "speedLimit"
        const val KEY_FOLDER = "folderUri"
        const val KEY_BUBBLE = "bubble"
    }
}
