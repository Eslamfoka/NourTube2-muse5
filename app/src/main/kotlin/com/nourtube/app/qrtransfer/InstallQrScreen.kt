package com.nourtube.app.qrtransfer

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * The **permanent** install codes: scan one, the app downloads.
 *
 * Distinct from everything else in this package, which is about moving a file between two devices
 * that are both present. These are fixed posters: screenshot them, send them on WhatsApp, print
 * them and stick them on a wall. Whoever scans one lands on the current APK.
 *
 * **Both hand-out editions are shown, in every build**, because the person holding the phone is the
 * one who knows which the recipient needs: *NourTube* for someone who should use the owner's TV
 * line, *NourTube Plus* for someone with their own subscription. Neither is ever the `personal`
 * build — that one is the owner's own install and the only build that can read the usage dashboard.
 *
 * **Why the codes never have to change.** They point at GitHub's `releases/latest/download/<asset>`,
 * which resolves at request time to whatever the newest release holds. Publishing v2.0 next year
 * does not invalidate a code printed today. A versioned URL would have produced a code that
 * silently rots in everyone's photo gallery with no signal that it had.
 *
 * **Scanning downloads the file directly** — no landing page to get lost on. That URL answers with
 * `Content-Disposition: attachment` and the APK MIME type, so a phone's browser starts the download
 * and goes no further (verified against the live release). The URL itself is deliberately not
 * printed on screen: the owner has no use for it and it made the page read like a developer tool.
 */
@Composable
fun InstallQrScreen() {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.qr_install_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.qr_install_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        EDITIONS.forEach { edition ->
            Spacer(Modifier.height(24.dp))
            EditionCard(edition)
        }

        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(R.string.qr_install_permission_note),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One edition's code, with the two ways of passing it on. */
@Composable
private fun EditionCard(edition: Edition) {
    val context = LocalContext.current
    var code by remember(edition) { mutableStateOf<Bitmap?>(null) }
    var shareError by remember(edition) { mutableStateOf<String?>(null) }

    LaunchedEffect(edition) {
        code = withContext(Dispatchers.Default) { QrCodec.encodeTextToBitmap(edition.url, QR_SIZE_PX) }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(edition.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text(
            edition.blurb,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            code?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = stringResource(R.string.qr_install_code_cd, edition.label),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    val bitmap = code ?: return@Button
                    val uri = saveQrForSharing(context, bitmap, edition)
                    if (uri == null) {
                        shareError = context.getString(R.string.qr_share_failed)
                        return@Button
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        // edition.label is a build name ("Personal"/"Shared"/"Plus") and is not translated.
                        putExtra(
                            Intent.EXTRA_TEXT,
                            context.getString(R.string.qr_install_share_text, edition.label),
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(
                                send,
                                context.getString(R.string.qr_install_share_title, edition.label),
                            ),
                        )
                    }
                        .onFailure { shareError = context.getString(R.string.qr_install_no_share_app) }
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.qr_install_send_code)) }

            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, edition.url)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "Send link")) }
                        .onFailure { shareError = context.getString(R.string.qr_install_no_share_app) }
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.qr_install_send_link)) }
        }
        shareError?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/**
 * Writes [bitmap] into the FileProvider-exposed cache and returns a shareable `content://` URI.
 *
 * A `file://` URI would throw `FileUriExposedException` on Android 7+, and the receiving app can't
 * read our private storage directly — so this goes through the same FileProvider hop the WhatsApp
 * saver already uses. One fixed filename per edition, overwritten each time, so repeated shares
 * don't accumulate and the two editions can't overwrite each other mid-share.
 */
private fun saveQrForSharing(
    context: android.content.Context,
    bitmap: Bitmap,
    edition: Edition,
): android.net.Uri? = runCatching {
    val dir = File(context.cacheDir, "install-qr").apply { mkdirs() }
    val file = File(dir, "${edition.fileSlug}.png")
    file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}.getOrNull()

/** One installable edition: what to call it, what it is, and where its APK lives. */
private data class Edition(
    val label: String,
    val blurb: String,
    val url: String,
    val fileSlug: String,
)

/**
 * `releases/latest/download/` is the part that matters: GitHub resolves it per request, so these
 * URLs are stable for the life of the project. The asset names match what each build's own update
 * config installs, so a phone that arrives through one of these codes then stays current
 * automatically.
 */
private val EDITIONS = listOf(
    Edition(
        label = "NourTube",
        blurb = "Live TV is already signed in — nothing to set up.",
        url = "https://github.com/Eslamfoka/nourtubeapk/releases/latest/download/NourTubeV1-Shared-arm64-v8a.apk",
        fileSlug = "nourtube-install",
    ),
    Edition(
        label = "NourTube Plus",
        blurb = "Same app, but you sign in with your own TV subscription.",
        url = "https://github.com/Eslamfoka/nourtubeapk/releases/latest/download/NourTubeV1-Plus-arm64-v8a.apk",
        fileSlug = "nourtube-plus-install",
    ),
)

/**
 * Big enough to survive being screenshotted and re-photographed, small enough that **two** of these
 * can be on screen together.
 *
 * These codes hold a ~100-character URL, so the matrix is around 37 modules square; 720px gives
 * roughly 19 pixels per module, which is far past what any camera needs and prints cleanly. The
 * earlier 1080 was chosen when the screen showed one code at a time — with both editions listed it
 * meant ~9 MB of live bitmap, which is a lot to ask of a budget phone for a screen that just shows
 * two squares.
 */
private const val QR_SIZE_PX = 720
