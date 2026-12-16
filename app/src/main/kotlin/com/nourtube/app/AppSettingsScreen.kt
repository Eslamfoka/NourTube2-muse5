package com.nourtube.app

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.nourtube.app.iptv.alerts.runIptvAlertCheckNow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.annotation.StringRes

/**
 * One group of settings, so the Services hub can open a single group instead of the whole list.
 *
 * Added with the Services tab: the hub shows a card per group and opens the *same*
 * [AppSettingsScreen] scoped to one [SettingsSection]. Nothing is reimplemented — every control,
 * store write and side effect below is the one that was already here, which is what keeps
 * "organize the settings" from turning into "have two settings screens that drift apart".
 */
enum class SettingsSection(@StringRes val labelRes: Int) {
    Appearance(R.string.settings_section_appearance),
    Notifications(R.string.settings_section_notifications),
    Resolver(R.string.settings_section_resolver),
    LiveScores(R.string.settings_section_live_scores),
    DataSaver(R.string.settings_section_data_saver),
    Kids(R.string.settings_section_kids),
}

/**
 * Round 23: app settings — Theme (System/Light/Dark) and Language (System/English/Arabic). Theme
 * applies instantly (StateFlow-driven recompose); a language change persists then recreates the
 * Activity so `attachBaseContext` re-wraps the locale.
 *
 * [section] scopes the screen to one group for the Services hub. `null` — the default, and what the
 * existing Settings route still passes — renders everything exactly as before.
 */
@Composable
fun AppSettingsScreen(
    onOpenDashboard: () -> Unit = {},
    onReportProblem: () -> Unit = {},
    onOpenQrTransfer: () -> Unit = {},
    onOpenInstallQr: () -> Unit = {},
    section: SettingsSection? = null,
) {
    val vm: AppSettingsViewModel = hiltViewModel()
    val theme by vm.store.themeMode.collectAsStateWithLifecycle()
    val language by vm.store.language.collectAsStateWithLifecycle()
    val newVideoNotifications by vm.store.newVideoNotifications.collectAsStateWithLifecycle()
    val iptvAlerts by vm.store.iptvAlerts.collectAsStateWithLifecycle()
    val lastAlertRun by vm.iptvAlertLastRun.collectAsStateWithLifecycle()
    val navStyle by vm.store.navStyle.collectAsStateWithLifecycle()
    val playerSkin by vm.store.playerSkin.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            section?.labelRes?.let { stringResource(it) } ?: stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        // The action rows and the owner dashboard belong to the full screen only -- when a section
        // is being shown they live on the Services hub, and repeating them here would be the
        // duplication this refactor exists to avoid.
        val showAll = section == null
        // Owner's build only. Checks BuildAudience, NOT "has no bundled IPTV account" -- NourTube
        // Plus has no bundled account either, and must never see the owner's dashboard.
        if (showAll && com.nourtube.app.BuildAudience.isOwnerBuild) {
            androidx.compose.material3.TextButton(onClick = onOpenDashboard) {
                Text(stringResource(R.string.settings_open_dashboard))
            }
        }
        // Item 9c (NourTube2): Report a problem / Share by QR / Share NourTube / Check for updates
        // live only on the Services hub now; they were duplicated here.

        if (showAll || section == SettingsSection.Appearance) {
        SettingSectionHeader(Icons.Filled.DarkMode, stringResource(R.string.settings_theme))
        RadioRow(stringResource(R.string.settings_theme_system), theme == ThemeMode.SYSTEM) { vm.store.setThemeMode(ThemeMode.SYSTEM) }
        RadioRow(stringResource(R.string.settings_theme_light), theme == ThemeMode.LIGHT) { vm.store.setThemeMode(ThemeMode.LIGHT) }
        RadioRow(stringResource(R.string.settings_theme_dark), theme == ThemeMode.DARK) { vm.store.setThemeMode(ThemeMode.DARK) }
        Text(
            stringResource(R.string.settings_theme_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )

        SettingSectionHeader(Icons.Filled.Language, stringResource(R.string.settings_language))
        fun pickLanguage(lang: AppLanguage) {
            if (lang == language) return
            vm.store.setLanguage(lang)
            (context as? Activity)?.recreate()
        }
        RadioRow(stringResource(R.string.settings_language_system), language == AppLanguage.SYSTEM) { pickLanguage(AppLanguage.SYSTEM) }
        RadioRow(stringResource(R.string.settings_language_english), language == AppLanguage.ENGLISH) { pickLanguage(AppLanguage.ENGLISH) }
        RadioRow(stringResource(R.string.settings_language_arabic), language == AppLanguage.ARABIC) { pickLanguage(AppLanguage.ARABIC) }
        Text(
            stringResource(R.string.settings_language_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )

        SettingSectionHeader(Icons.Filled.ViewCarousel, stringResource(R.string.settings_nav_style))
        NavStyle.entries.forEach { style ->
            RadioRow(stringResource(style.labelRes), navStyle == style) { vm.store.setNavStyle(style) }
        }
        Text(
            stringResource(R.string.settings_nav_style_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )

        SettingSectionHeader(Icons.Filled.Slideshow, stringResource(R.string.settings_player_design))
        PlayerSkin.entries.forEach { skin ->
            RadioRow(stringResource(skin.labelRes), playerSkin == skin) { vm.store.setPlayerSkin(skin) }
        }
        Text(
            stringResource(R.string.settings_player_design_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
        }

        if (showAll || section == SettingsSection.LiveScores) {
        // Live scores need a TheSportsDB Patreon key. It lives in settings, not in the source, so
        // the owner can add it without a rebuild — and so it never ends up in a public APK or repo.
        SettingSectionHeader(Icons.Filled.SportsSoccer, stringResource(R.string.settings_section_live_scores))
        FootballKeyRow()
        }

        if (showAll || section == SettingsSection.Notifications) {
        SettingSectionHeader(Icons.Filled.Notifications, stringResource(R.string.settings_notifications))
        SwitchRow(
            label = stringResource(R.string.settings_notifications_new_videos),
            checked = newVideoNotifications,
            onCheckedChange = { vm.store.setNewVideoNotifications(it) },
        )
        SwitchRow(
            label = stringResource(R.string.settings_notifications_live_tv),
            checked = iptvAlerts,
            onCheckedChange = { vm.store.setIptvAlerts(it) },
        )
        Text(
            stringResource(R.string.settings_notifications_live_tv_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
        // Answers "is this actually working?", which nothing else could: the check is silent, runs
        // up to 15 minutes from now, and says nothing at all on a quiet day.
        if (iptvAlerts) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = lastAlertRun?.let { run ->
                        val minutesAgo = ((System.currentTimeMillis() - run.atMillis) / 60_000).coerceAtLeast(0)
                        val whenText = if (minutesAgo < 1) {
                            stringResource(R.string.settings_alerts_just_now)
                        } else {
                            stringResource(R.string.settings_alerts_minutes_ago, minutesAgo.toInt())
                        }
                        stringResource(R.string.settings_alerts_last_checked, whenText, run.summary)
                    } ?: stringResource(R.string.settings_alerts_not_checked),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { runIptvAlertCheckNow(context) }) {
                    Text(stringResource(R.string.settings_check_now))
                }
            }
        }
        Text(
            stringResource(R.string.settings_notifications_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
        }

        if (showAll || section == SettingsSection.Resolver) {
        SettingSectionHeader(Icons.Filled.Link, stringResource(R.string.settings_resolver))
        // Local state seeded from the store; persisted on every edit (plain SharedPreferences, no flow).
        var instances by remember { mutableStateOf(vm.resolverSettings.instancesRaw) }
        var apiKey by remember { mutableStateOf(vm.resolverSettings.apiKey) }
        OutlinedTextField(
            value = instances,
            onValueChange = { instances = it; vm.resolverSettings.instancesRaw = it },
            label = { Text(stringResource(R.string.settings_resolver_instances)) },
            placeholder = { Text(stringResource(R.string.settings_resolver_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
        )
        // The box wants a cobalt SERVER address, and it replaces the built-in defaults outright, so
        // a video link pasted here silently disables the resolver for every site at once. Those
        // entries are dropped (see ResolverSettingsStore.NOT_A_RESOLVER_HOSTS); this says so, rather
        // than leaving the user with a setting that looks accepted and a resolver that never works.
        if (com.nourtube.app.resolver.ResolverSettingsStore.holdsOnlyRejectedEntries(instances)) {
            Text(
                stringResource(R.string.settings_resolver_not_an_instance),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; vm.resolverSettings.apiKey = it },
            label = { Text(stringResource(R.string.settings_resolver_api_key)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.settings_resolver_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
        }

        if (showAll || section == SettingsSection.DataSaver) {
            SettingSectionHeader(Icons.Filled.DataSaverOn, stringResource(R.string.settings_data_saver))
            val wifiOnly by vm.store.wifiOnlyDownloads.collectAsStateWithLifecycle()
            val mobileQuality by vm.store.mobileQuality.collectAsStateWithLifecycle()
            SwitchRow(
                label = stringResource(R.string.settings_wifi_only_downloads),
                checked = wifiOnly,
                onCheckedChange = { vm.store.setWifiOnlyDownloads(it) },
            )
            Text(
                stringResource(R.string.settings_mobile_quality),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            com.nourtube.app.datasaver.MobileQuality.entries.forEach { quality ->
                RadioRow(stringResource(quality.labelRes), mobileQuality == quality) { vm.store.setMobileQuality(quality) }
            }
            Text(
                stringResource(R.string.settings_data_saver_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }

        if (showAll || section == SettingsSection.Kids) {
            SettingSectionHeader(Icons.Filled.ChildCare, stringResource(R.string.settings_kids))
            KidsModeRow(vm)
            Text(
                stringResource(R.string.settings_kids_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

/**
 * The TheSportsDB Patreon key that unlocks live in-play scores.
 *
 * Deliberately typed in rather than compiled in: the app shipped before the key existed and has to
 * light up without a rebuild, and a key in the source would be published inside a sideloaded APK
 * and to a public repo. Blank is a valid state — fixtures and kick-off times work without it, only
 * live scores go dark, and the football screen says so in plain words.
 */
@Composable
private fun FootballKeyRow() {
    val context = LocalContext.current
    val store = remember { com.nourtube.app.football.FootballKeyStore(context) }
    val scoreStore = remember { com.nourtube.app.football.LastScoreStore(context) }
    var key by remember { mutableStateOf(store.key) }
    var apiFootballKey by remember { mutableStateOf(store.apiFootballKey) }
    var goalAlerts by remember { mutableStateOf(scoreStore.goalAlertsEnabled) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedTextField(
            value = apiFootballKey,
            onValueChange = {
                apiFootballKey = it.trim()
                store.apiFootballKey = apiFootballKey
            },
            singleLine = true,
            label = { Text(stringResource(R.string.settings_football_key_label)) },
            placeholder = { Text(stringResource(R.string.settings_football_key_placeholder)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = key,
            onValueChange = {
                key = it.trim()
                store.key = key
            },
            singleLine = true,
            label = { Text(stringResource(R.string.settings_sportsdb_key_label)) },
            placeholder = { Text(stringResource(R.string.settings_sportsdb_key_placeholder)) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text(
            modifier = Modifier.padding(top = 4.dp),
            text = when {
                apiFootballKey.isNotBlank() ->
                    stringResource(R.string.settings_scores_api_football)
                key.isNotBlank() ->
                    stringResource(R.string.settings_scores_sportsdb)
                else ->
                    stringResource(R.string.settings_scores_no_key)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
    }
    // Offered even without a key so the preference is discoverable, but it can only ever fire once
    // live scores exist — the worker exits immediately when there's no key.
    SwitchRow(
        label = stringResource(R.string.settings_goal_alerts),
        checked = goalAlerts,
        onCheckedChange = {
            goalAlerts = it
            scoreStore.goalAlertsEnabled = it
            com.nourtube.app.football.applyGoalAlertSchedule(context, it)
        },
    )
    Text(
        stringResource(R.string.settings_goal_alerts_note),
        modifier = Modifier.padding(horizontal = 16.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = checked, onClick = { onCheckedChange(!checked) })
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SettingSectionHeader(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}


/**
 * Turning kids mode on and off.
 *
 * Enabling asks for a PIN; leaving asks for the same PIN. The PIN is stored hashed
 * ([com.nourtube.app.kids.hashKidsPin]) so it is not readable in the preferences file — but this is
 * a convenience lock, not a security boundary, and the note under it says so rather than letting a
 * parent assume more than it delivers.
 */
@Composable
private fun KidsModeRow(vm: AppSettingsViewModel) {
    val kidsMode by vm.store.kidsMode.collectAsStateWithLifecycle()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    OutlinedTextField(
        value = pin,
        onValueChange = { typed -> pin = typed.filter { it.isDigit() }.take(8); error = null },
        label = { Text(stringResource(if (kidsMode) R.string.settings_kids_pin_unlock else R.string.settings_kids_pin_set)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    error?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    // The PIN errors are set from a click handler, which is not composable — so the strings are
    // resolved from this (locale-wrapped) Activity context rather than with stringResource.
    val pinContext = LocalContext.current
    TextButton(
        onClick = {
            if (kidsMode) {
                if (com.nourtube.app.kids.verifyKidsPin(pin, vm.store.kidsPinHash)) {
                    vm.store.disableKidsMode()
                    pin = ""
                } else {
                    error = pinContext.getString(R.string.settings_wrong_pin)
                }
            } else {
                if (com.nourtube.app.kids.isValidKidsPin(pin)) {
                    vm.store.enableKidsMode(com.nourtube.app.kids.hashKidsPin(pin))
                    pin = ""
                } else {
                    error = pinContext.getString(R.string.settings_pin_length)
                }
            }
        },
    ) {
        Text(stringResource(if (kidsMode) R.string.settings_kids_turn_off else R.string.settings_kids_turn_on))
    }
}
