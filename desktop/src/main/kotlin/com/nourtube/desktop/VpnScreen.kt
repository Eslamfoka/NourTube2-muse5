package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * VPN — free VPN Gate servers (same source as the phone app), plus import-your-own `.ovpn`. Connects
 * through an installed Windows OpenVPN client; see [VpnController] for the honest requirements
 * (OpenVPN installed, run as administrator).
 */
@Composable
fun VpnScreen() {
    val scope = rememberCoroutineScope()
    var servers by remember { mutableStateOf<List<VpnServer>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val installed = remember { VpnController.openvpnPath() != null }

    Column(Modifier.fillMaxSize()) {
        Text("VPN", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 8.dp))
        Text(
            "Free VPN Gate servers — the same source as the phone app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!installed) {
            Text(
                "OpenVPN isn't installed on this PC. Install it free from openvpn.net (it adds the VPN " +
                    "network driver), then restart. Connecting also needs NourTube run as administrator.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(statusText(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (VpnController.state == VpnConnectionState.Connected || VpnController.state == VpnConnectionState.Connecting) {
                    TextButton(onClick = { VpnController.disconnect() }) { Text("Disconnect") }
                }
            }
        }
        VpnController.message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            Button(
                enabled = !loading,
                onClick = { scope.launch { loading = true; servers = VpnGate.fetchServers(); loading = false } },
            ) { Text(if (loading) "Loading…" else "Load servers") }
            OutlinedButton(onClick = {
                val file = FileDialogs.open("OpenVPN config", "ovpn")
                if (file != null) VpnController.connect(file.nameWithoutExtension, file.readText())
            }) { Text("Import .ovpn") }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            servers.isEmpty() -> Text(
                "Press “Load servers” to fetch the free VPN Gate list.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(servers, key = { it.hostName }) { s ->
                    ServerRow(s) { VpnController.connect("${s.country} · ${s.hostName}", s.ovpnConfig) }
                }
            }
        }
    }
}

@Composable
private fun statusText(): String = when (VpnController.state) {
    VpnConnectionState.Disconnected -> "Not connected"
    VpnConnectionState.Connecting -> "Connecting to ${VpnController.serverLabel ?: "…"}…"
    VpnConnectionState.Connected -> "Connected · ${VpnController.serverLabel ?: ""}"
    VpnConnectionState.Failed -> "Connection failed"
}

@Composable
private fun ServerRow(server: VpnServer, onConnect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(server.country, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildString {
                    append(server.countryShort)
                    if (server.pingMs >= 0) append(" · ${server.pingMs} ms")
                    append(" · %.1f Mbps".format(server.speedMbps))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = onConnect) { Text("Connect") }
    }
}
