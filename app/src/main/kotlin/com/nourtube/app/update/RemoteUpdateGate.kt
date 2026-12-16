package com.nourtube.app.update

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.system.exitProcess

/**
 * CI/emulator escape hatch (Dec 6, owner request via Main): launching the app with this boolean
 * intent extra skips the forced-update gate, so the cloud emulator can drive a fresh CI build
 * whose versionCode is below the feed's min. Honored ONLY on debuggable builds — a release build
 * ignores the extra completely, so release behavior is unchanged.
 */
const val EXTRA_SKIP_UPDATE_GATE = "com.nourtube.app.update.SKIP_GATE"

/**
 * The owner-controlled config URL (Round 9, wired for real in Round 20, moved to a public host in
 * Round 22). Points at raw `update.json` in the owner's PUBLIC `nourtubeapk` repo — the source repo
 * is private, and the in-app updater fetches anonymously, so the config + APK must live somewhere
 * publicly readable. While it's reachable and says the install is too old (or killed), the app is
 * hard-blocked with an in-app "Update required" flow that downloads + installs the new APK. Fails
 * OPEN: any network/parse failure or a config that doesn't block simply lets the app run, so a
 * connectivity blip can never lock the owner out.
 *
 * To force-update a shared build: (1) build the new versionCode, (2) upload its APK to a Release in
 * the PUBLIC nourtubeapk repo named `NourTubeV1-arm64-v8a.apk` (the `releases/latest/download/...`
 * URL auto-resolves to the newest release), (3) raise `min_version_code` in that repo's update.json
 * to the new versionCode. Older installs then block and update. `"kill": true` hard-disables every build.
 */
// Per-flavour (R27): `personal` reads update.json and installs the personal APK; `shared` reads
// update-shared.json and installs the Shared APK. Each build tracks its own package — installing
// the other one over itself would fail, or quietly land a second copy.

private sealed interface UpdateUi {
    /** Blocking dialog shown, no download running yet. */
    data class Prompt(val config: RemoteUpdateConfig) : UpdateUi

    /** Downloading the APK; [progress] is 0f..1f, or -1f for indeterminate. */
    data class Downloading(val config: RemoteUpdateConfig, val progress: Float) : UpdateUi

    /** Download/install failed; let the user retry or exit. */
    data class Failed(val config: RemoteUpdateConfig) : UpdateUi
}

/**
 * Hard-blocks the app on launch with an "Update required" dialog + in-app updater when the owner's
 * [RemoteUpdateConfig] says this install is too old or killed. See [UPDATE_CONFIG_URL] for the
 * fail-open guarantee.
 */
@Composable
fun RemoteUpdateGate() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<UpdateUi?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }

    // The `shared` flavour has its own applicationId, so it is a different app to Android. Letting
    // it run this gate would have it download the *personal* APK and try to install that over
    // itself — a different package, which either fails or silently installs a second copy. The
    // shared build is handed out and updated by hand. (R27; the flag is a per-flavour resValue.)
    val autoUpdateEnabled = context.resources.getBoolean(R.bool.auto_update_enabled)
    val configUrl = context.getString(R.string.update_config_url)

    // [EXTRA_SKIP_UPDATE_GATE]: debuggable builds only — release never honors it.
    val skipGate = remember {
        val debuggable =
            (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        debuggable && (context as? Activity)?.intent?.getBooleanExtra(EXTRA_SKIP_UPDATE_GATE, false) == true
    }

    LaunchedEffect(Unit) {
        if (skipGate) return@LaunchedEffect
        if (!autoUpdateEnabled) return@LaunchedEffect
        if (configUrl.isBlank()) return@LaunchedEffect
        val installedVersion = installedVersionCode(context)
        val fetched = fetchRemoteConfig(configUrl)
        if (fetched != null && fetched.blocks(installedVersion)) ui = UpdateUi.Prompt(fetched)
    }

    val state = ui ?: return
    val config = when (state) {
        is UpdateUi.Prompt -> state.config
        is UpdateUi.Downloading -> state.config
        is UpdateUi.Failed -> state.config
    }

    fun startDownload() {
        val url = config.downloadUrl
        if (url.isBlank()) return
        ui = UpdateUi.Downloading(config, 0f)
        scope.launch {
            val apk = ApkUpdateInstaller.download(context, url) { p ->
                progress = p
                ui = UpdateUi.Downloading(config, p)
            }
            if (apk == null) {
                ui = UpdateUi.Failed(config)
                return@launch
            }
            // Muse 5: when the feed published a SHA-256, the file must match it before it is
            // armed or installed (a mismatch deletes it and lands on the same Failed state).
            if (!ApkUpdateInstaller.verifyDownloaded(apk, config.apkSha256)) {
                ui = UpdateUi.Failed(config)
                return@launch
            }
            // v1.14.0: arm the one-shot restart before handing the APK over. From here the package
            // manager may kill this process at any moment, so anything recorded after install()
            // might never be written -- see UpdateRestart.armRestart.
            UpdateRestart.armRestart(context, config.minVersionCode)
            // install() may bounce to the "allow unknown sources" settings screen and return false;
            // keep the prompt up so the user comes back and taps update again to actually install.
            if (!ApkUpdateInstaller.install(context, apk)) ui = UpdateUi.Prompt(config)
        }
    }

    AlertDialog(
        onDismissRequest = { /* non-dismissable: this is a hard gate */ },
        title = { Text(stringResource(R.string.upd_required)) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    when (state) {
                        is UpdateUi.Failed -> stringResource(R.string.upd_download_failed)
                        else -> config.message
                    },
                )
                if (state is UpdateUi.Downloading) {
                    val p = state.progress
                    val pct = if (p >= 0f) " ${(p * 100).toInt()}%" else ""
                    Text(
                        text = stringResource(R.string.upd_downloading_pct, pct),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    if (p >= 0f) {
                        LinearProgressIndicator(
                            progress = { p },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp),
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(6.dp),
                        )
                    }
                    // v1.14.0: say what will happen after the install, including the case Android
                    // may refuse. Promising an automatic relaunch and then not delivering one is
                    // worse than saying up front that there is a notification to fall back on --
                    // see UpdateRestart for why the automatic path cannot be guaranteed.
                    Text(
                        text = stringResource(R.string.update_restart_note),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            // No download button while a download is already running.
            if (state !is UpdateUi.Downloading && config.downloadUrl.isNotBlank()) {
                TextButton(onClick = { startDownload() }) {
                    Text(
                    stringResource(
                        if (state is UpdateUi.Failed) R.string.upd_retry else R.string.upd_download_install,
                    ),
                )
                }
            }
        },
        dismissButton = {
            if (state !is UpdateUi.Downloading) {
                Row {
                    // Manual escape hatch (owner report: the in-app download crept at 47% for an
                    // hour on a throttled connection): hand the same URL to a browser, which
                    // manages its own resumable download.
                    if (config.downloadUrl.isNotBlank()) {
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(config.downloadUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }) { Text(stringResource(R.string.upd_open_browser)) }
                    }
                    TextButton(onClick = {
                        (context as? Activity)?.finishAffinity()
                        exitProcess(0)
                    }) { Text(stringResource(R.string.upd_exit)) }
                }
            }
        },
    )
}

@Suppress("DEPRECATION")
internal fun installedVersionCode(context: android.content.Context): Long {
    val info: PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
}

/**
 * The running build's version, as `1.11.13 (77)`, for the Services ▸ Updates card.
 *
 * Read from the installed `PackageInfo` rather than `BuildConfig` so it reports what is *actually*
 * on the device — the same source [installedVersionCode] compares against the remote config, so the
 * number the user sees and the number the update check uses can never disagree.
 */
@Composable
fun currentVersionLabel(): String {
    val context = androidx.compose.ui.platform.LocalContext.current
    return remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${installedVersionCode(context)})"
        }.getOrDefault("")
    }
}

/**
 * Fetches the update config, trying every mirror of it before giving up (v1.11.15).
 *
 * One attempt against one host used to be the whole implementation, and that made a transient CDN
 * failure indistinguishable from "no update": the owner saw *"Couldn't check right now"* while
 * v1.11.14 was published and live, because `raw.githubusercontent.com` was answering Timeout / 429 /
 * 503 on consecutive tries. See [updateConfigMirrors] for what the mirrors are and why they are the
 * same source of truth rather than new ones.
 *
 * Each mirror gets one attempt; the first that parses wins. A rate-limited or briefly unavailable
 * host therefore costs a second or two rather than the whole update mechanism.
 */
internal suspend fun fetchRemoteConfig(configUrl: String): RemoteUpdateConfig? = withContext(Dispatchers.IO) {
    for (url in updateConfigMirrors(configUrl)) {
        fetchOneConfig(url)?.let { return@withContext it }
    }
    null
}

private fun fetchOneConfig(configUrl: String): RemoteUpdateConfig? {
    val connection = runCatching { URL(configUrl).openConnection() as HttpURLConnection }.getOrNull()
        ?: return null
    connection.apply {
        requestMethod = "GET"
        connectTimeout = 8_000
        readTimeout = 8_000
        instanceFollowRedirects = true
        // Asks the GitHub contents API for the file itself rather than its JSON metadata envelope.
        // Ignored by the other mirrors, which serve the raw bytes already.
        setRequestProperty("Accept", "application/vnd.github.raw, application/json, text/plain, */*")
        setRequestProperty("User-Agent", "NourTube")
    }
    return try {
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        parseRemoteUpdateConfig(connection.inputStream.bufferedReader().use { it.readText() })
    } catch (e: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}
