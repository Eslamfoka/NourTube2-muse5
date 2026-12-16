package com.nourtube.app.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import kotlinx.coroutines.launch

private sealed interface CheckState {
    data object Idle : CheckState
    data object Checking : CheckState
    data object UpToDate : CheckState
    data object Failed : CheckState
    data class Available(val config: RemoteUpdateConfig) : CheckState
    data class Downloading(val config: RemoteUpdateConfig, val progress: Float) : CheckState
}

/**
 * A manual "Check for updates" control for the Settings screen — so a user who never got the
 * automatic/forced prompt (network hiccup on launch, dismissed install, etc.) can pull the latest
 * build themselves. It reuses the same config fetch and installer as the forced [RemoteUpdateGate].
 *
 * The owner bumps `min_version_code` to the new build on every release, so "installed < min_version_code"
 * is exactly "a newer build is out". Up to date → says so; behind → downloads and installs.
 *
 * [content] renders the tappable row (given an `onClick`), so callers style it like their other rows.
 */
@Composable
fun CheckForUpdates(content: @Composable (onClick: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<CheckState>(CheckState.Idle) }
    val configUrl = context.getString(R.string.update_config_url)

    content {
        if (state is CheckState.Checking || state is CheckState.Downloading) return@content
        state = CheckState.Checking
        scope.launch {
            val config = if (configUrl.isBlank()) null else fetchRemoteConfig(configUrl)
            state = when {
                config == null -> CheckState.Failed
                installedVersionCode(context) < config.minVersionCode -> CheckState.Available(config)
                else -> CheckState.UpToDate
            }
        }
    }

    when (val s = state) {
        is CheckState.Checking -> InfoDialog(stringResource(R.string.upd_checking), showSpinner = true) {}
        is CheckState.UpToDate ->
            InfoDialog(stringResource(R.string.upd_up_to_date), onDismiss = { state = CheckState.Idle })
        is CheckState.Failed ->
            InfoDialog(stringResource(R.string.upd_check_failed), onDismiss = { state = CheckState.Idle })
        is CheckState.Available -> AlertDialog(
            onDismissRequest = { state = CheckState.Idle },
            title = { Text(stringResource(R.string.upd_available)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    Text(s.config.message)
                    // v1.14.0: set the expectation before the install, not after -- see
                    // UpdateRestart for why an automatic relaunch cannot be promised outright.
                    Text(
                        text = stringResource(R.string.update_restart_note),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val url = s.config.downloadUrl
                    if (url.isBlank()) { state = CheckState.Idle; return@TextButton }
                    state = CheckState.Downloading(s.config, 0f)
                    scope.launch {
                        val apk = ApkUpdateInstaller.download(context, url) { p ->
                            state = CheckState.Downloading(s.config, p)
                        }
                        // Muse 5: when the feed published a SHA-256, the file must match it
                        // before anything is armed or installed (a mismatch deletes it).
                        val verified = apk?.takeIf {
                            ApkUpdateInstaller.verifyDownloaded(it, s.config.apkSha256)
                        }
                        // v1.14.0: arm the one-shot restart before the installer is launched --
                        // this process can be killed the moment the package is replaced.
                        if (verified != null) UpdateRestart.armRestart(context, s.config.minVersionCode)
                        state = if (verified != null && ApkUpdateInstaller.install(context, verified)) CheckState.Idle
                        else CheckState.Failed
                    }
                }) { Text(stringResource(R.string.upd_update_now)) }
            },
            dismissButton = {
                TextButton(onClick = { state = CheckState.Idle }) { Text(stringResource(R.string.upd_later)) }
            },
        )
        is CheckState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.upd_downloading)) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.upd_percent, (s.progress * 100).toInt()))
                }
            },
            confirmButton = {},
        )
        CheckState.Idle -> Unit
    }
}

@Composable
private fun InfoDialog(text: String, showSpinner: Boolean = false, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (showSpinner) CircularProgressIndicator()
                Text(text)
            }
        },
        confirmButton = { if (!showSpinner) TextButton(onClick = onDismiss) { Text(stringResource(R.string.upd_ok)) } },
    )
}
