package com.nourtube.app.startup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Persisted "already opened the startup website once" flag. Deliberately a fresh key (not the old
 * dialog's `has_been_shown`) so the new auto-open behavior triggers on the next launch even for an
 * install that had already dismissed the old attribution dialog.
 */
private val KEY_WEBSITE_OPENED = booleanPreferencesKey("website_opened")

/**
 * Decides whether the startup website ([STARTUP_WEBSITE_URL]) should be auto-opened on this launch,
 * per [CURRENT_STARTUP_POLICY]. See [StartupWebsiteLauncher] for the composable that reacts to it.
 */
@HiltViewModel
class StartupMessageViewModel @Inject constructor(
    @StartupPrefsDataStore private val dataStore: DataStore<Preferences>,
    private val policy: StartupMessagePolicy,
) : ViewModel() {

    /**
     * Whether to open the website now: `null` until DataStore's first read lands, then `true`/
     * `false`. The `null` seed is load-bearing -- the launcher must never act on an optimistic
     * guess and open the browser on a launch where it shouldn't (e.g. a later launch under the ONCE
     * policy), so it waits for the real persisted value instead of assuming one.
     *
     * Under [StartupMessagePolicy.ALWAYS] this is always `true`; under [StartupMessagePolicy.ONCE]
     * it's `true` until [markOpened] persists the flag, then `false` on every subsequent launch.
     */
    val shouldOpenWebsite: StateFlow<Boolean?> = dataStore.data
        .map { prefs -> policy == StartupMessagePolicy.ALWAYS || prefs[KEY_WEBSITE_OPENED] != true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Records that the website was opened so the ONCE policy won't reopen it next launch. A no-op
     * under ALWAYS -- that policy intentionally never persists anything, so switching ALWAYS -> ONCE
     * later still opens exactly once rather than thinking it already has.
     */
    fun markOpened() {
        if (policy == StartupMessagePolicy.ALWAYS) return
        viewModelScope.launch {
            dataStore.edit { prefs -> prefs[KEY_WEBSITE_OPENED] = true }
        }
    }
}
