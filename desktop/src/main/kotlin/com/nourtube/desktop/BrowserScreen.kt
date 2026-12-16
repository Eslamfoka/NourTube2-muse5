package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.unit.dp
import dev.datlag.kcef.KCEF
import dev.datlag.kcef.KCEFBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import java.net.URI

private const val HOMEPAGE = "https://www.lms-elevate-academy.it.com"

/**
 * A real in-app browser — embedded Chromium via KCEF (JCEF). Chromium's native bundle (~150 MB) is
 * downloaded once on first use into `~/.nourtube-desktop/kcef`. If that can't initialise (blocked
 * download, unsupported machine), the tab falls back to opening links in the system browser, so the
 * feature never dead-ends.
 */
@Composable
fun BrowserScreen() {
    val home = System.getProperty("user.home")
    var initialized by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(0f) }
    var failed by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(HOMEPAGE) }
    var browser by remember { mutableStateOf<KCEFBrowser?>(null) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                KCEF.init(
                    builder = {
                        installDir(File(home, ".nourtube-desktop/kcef"))
                        progress {
                            onDownloading { downloading = maxOf(it, 0f) }
                            onInitialized { initialized = true }
                        }
                    },
                    onError = { failed = true },
                    onRestartRequired = { failed = true },
                )
            }.onFailure { failed = true }
        }
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { KCEF.disposeBlocking() } }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        ) {
            OutlinedTextField(
                value = address, onValueChange = { address = it }, singleLine = true,
                modifier = Modifier.weight(1f), placeholder = { Text("https://…") },
            )
            Button(onClick = { browser?.loadURL(normalizeUrl(address)) }, enabled = browser != null) { Text("Go") }
            OutlinedButton(onClick = { openInSystemBrowser(normalizeUrl(address)) }) { Text("System") }
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when {
                failed -> FailedFallback()
                !initialized -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text(
                        "Preparing the browser… ${downloading.toInt()}% (first run downloads Chromium)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                else -> {
                    val client = remember { KCEF.newClientOrNullBlocking() }
                    val created = remember(client) { client?.createBrowser(HOMEPAGE) }
                    LaunchedEffect(created) { browser = created }
                    if (created != null) {
                        SwingPanel(factory = { created.uiComponent }, modifier = Modifier.fillMaxSize())
                    } else {
                        FailedFallback()
                    }
                }
            }
        }
    }
}

@Composable
private fun FailedFallback() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "The in-app browser couldn't start on this PC.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { openInSystemBrowser(HOMEPAGE) }, modifier = Modifier.padding(top = 12.dp)) {
            Text("Open NourTube homepage in your browser")
        }
    }
}

private fun normalizeUrl(raw: String): String =
    raw.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }

private fun openInSystemBrowser(url: String) {
    runCatching {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI(url))
        }
    }
}
