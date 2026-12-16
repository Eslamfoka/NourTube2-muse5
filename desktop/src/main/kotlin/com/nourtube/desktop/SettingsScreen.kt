package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nourtube.app.feature.browse.KIDS_CHANNEL_CATALOG
import com.nourtube.app.kids.isValidKidsPin

/** Settings — build info, VLC engine status, the IPTV session, and sign-out. */
@Composable
fun SettingsScreen(state: NourTubeState, vlcAvailable: Boolean) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        InfoRow("Build", if (BuildFlavor.isShared) "Shared (handed-out)" else "Personal (owner)")
        InfoRow("Video engine (VLC)", if (vlcAvailable) "Ready" else "Not installed — get it free at videolan.org")
        InfoRow("Signed in", state.credentials?.serverUrl ?: "Not signed in")
        InfoRow("Favourites", state.favorites.size.toString())
        if (state.credentials != null && !BuildFlavor.isShared) {
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = state::logout) { Text("Sign out") }
        }

        Spacer(Modifier.height(4.dp))
        var msg by remember { mutableStateOf<String?>(null) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val file = FileDialogs.save("nourtube-subscription", "NourTube subscription", "json")
                if (file != null) {
                    AppStore.exportTo(state.currentPersisted(), file)
                    msg = "Exported to ${file.name}"
                }
            }) { Text("Export subscription") }
            OutlinedButton(onClick = {
                val file = FileDialogs.open("NourTube subscription", "json")
                if (file != null) {
                    val imported = AppStore.importFrom(file)
                    msg = if (imported != null) {
                        state.importSubscription(imported)
                        "Imported ${imported.favorites.size} favourites" +
                            if (imported.credentials() != null) " and the login" else ""
                    } else "Couldn't read that file."
                }
            }) { Text("Import subscription") }
        }
        msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }

        Spacer(Modifier.height(8.dp))
        Divider()
        KidsModeSettings(state)

        Spacer(Modifier.height(8.dp))
        Divider()
        FootballSettings(state)

        Spacer(Modifier.height(8.dp))
        Text(
            "NourTube Desktop 1.15.0 · ${BuildFlavor.FLAVOR}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Kids mode: a PIN to leave it, and which approved channels are switched on.
 *
 * The wording below is deliberately not reassuring. This is a **local convenience lock, not a
 * security boundary** — the PIN is hashed so it is not readable in `state.json`, but deleting that
 * file leaves kids mode, and on a PC that is easy. A parent is entitled to know which of those two
 * things they are relying on.
 */
@Composable
private fun KidsModeSettings(state: NourTubeState) {
    var pin by remember { mutableStateOf("") }
    var kidsMsg by remember { mutableStateOf<String?>(null) }
    var showChannels by remember { mutableStateOf(false) }

    Text("Kids mode", style = MaterialTheme.typography.titleMedium)
    Text(
        "Shows only approved children's channels. Live TV, the browser, TikTok and Settings are " +
            "hidden, and leaving needs the PIN.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        "This is a convenience lock, not a security boundary: anyone who can delete the app's " +
            "settings file can leave kids mode.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.filter(Char::isDigit).take(8) },
            singleLine = true,
            label = { Text("PIN (4-8 digits)") },
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = state.kidsModeEnabled,
            onCheckedChange = { wantOn ->
                kidsMsg = if (wantOn) {
                    if (isValidKidsPin(pin)) {
                        state.enableKidsMode(pin); pin = ""; "Kids mode on."
                    } else {
                        "Set a 4-8 digit PIN first."
                    }
                } else {
                    if (state.disableKidsMode(pin)) { pin = ""; "Kids mode off." } else "Wrong PIN."
                }
            },
        )
    }
    kidsMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }

    OutlinedButton(onClick = { showChannels = !showChannels }) {
        Text(if (showChannels) "Hide approved channels" else "Approved channels (${state.allowedKidsChannels().size} on)")
    }
    if (showChannels) {
        // The allowlist itself is the phone's, compiled from its source rather than copied, so a
        // channel switched off here means the same list both platforms work from.
        KIDS_CHANNEL_CATALOG.forEach { channel ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(channel.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Switch(
                    checked = channel.channelId !in state.kidsDisabledChannelIds,
                    onCheckedChange = { state.setKidsChannelEnabled(channel.channelId, it) },
                )
            }
        }
    }
}

/** The API-Football key, and what happens without one. */
@Composable
private fun FootballSettings(state: NourTubeState) {
    var key by remember { mutableStateOf(state.apiFootballKey.orEmpty()) }
    Text("Football", style = MaterialTheme.typography.titleMedium)
    Text(
        "Without a key, fixtures come from TheSportsDB's free data. An API-Football key gives " +
            "better fixtures and live scores. The phone's bundled key is deliberately NOT reused " +
            "here — it allows 100 requests a day, and two devices sharing it would starve each other.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            singleLine = true,
            label = { Text("API-Football key (optional)") },
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = { state.updateApiFootballKey(key) }) { Text("Save") }
    }
}
