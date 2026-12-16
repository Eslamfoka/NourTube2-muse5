package com.nourtube.app.qrtransfer

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

private enum class Side { Send, Receive }

/**
 * Screen-to-camera transfer: one phone shows animated QR codes, the other reads them with its
 * camera. No network, no pairing, no Bluetooth.
 *
 * Inspired by `decimen-optical-transfer` (MIT); the fountain codec here is an independent Kotlin
 * implementation — see [FountainCode].
 *
 * **The UI is honest about speed rather than hiding it.** This moves on the order of tens of KB per
 * second, so "share my setup" is a second or two and a video is tens of minutes. The file mode warns
 * before someone starts a transfer they'd give up on.
 */
@Composable
fun QrTransferScreen(
    modifier: Modifier = Modifier,
    vm: QrTransferViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var side by remember { mutableStateOf(Side.Send) }
    var mode by remember { mutableStateOf(TransferMode.Setup) }
    val outgoing by vm.outgoing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.consumeMessage()
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(vm::prepareFilePayload) }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        SegmentRow(
            options = listOf(stringResource(R.string.qr_send), stringResource(R.string.qr_receive)),
            selectedIndex = if (side == Side.Send) 0 else 1,
            onSelect = {
                side = if (it == 0) Side.Send else Side.Receive
                vm.clearOutgoing()
            },
        )
        Spacer(Modifier.height(12.dp))

        when (side) {
            Side.Receive -> {
                var wifiProgress by remember { mutableStateOf<Pair<Long, Long>?>(null) }
                var downloading by remember { mutableStateOf(false) }
                if (downloading) {
                    WifiReceivePane(progress = wifiProgress)
                } else {
                    QrReceiverScreen(
                        onComplete = vm::onReceived,
                        onWifiUrl = { url ->
                            downloading = true
                            vm.downloadOverWifi(
                                url = url,
                                onProgress = { read, total -> wifiProgress = read to total },
                                onDone = { downloading = false },
                            )
                        },
                    )
                }
            }
            Side.Send -> {
                val current = outgoing
                if (current != null) {
                    val wifiUrl by vm.wifiUrl.collectAsStateWithLifecycle()
                    val wifiSent by vm.wifiSentBytes.collectAsStateWithLifecycle()
                    val wifiDone by vm.wifiDone.collectAsStateWithLifecycle()
                    val wifiDownloads by vm.wifiDownloads.collectAsStateWithLifecycle()

                    // Try the fast path first, every time. Falling back only when there is no Wi-Fi
                    // address means the common case is the good one without the user choosing.
                    LaunchedEffect(current) { vm.startWifiShare() }

                    val url = wifiUrl
                    if (url != null) {
                        WifiSendPane(
                            url = url,
                            name = current.name,
                            totalBytes = current.bytes.size,
                            sentBytes = wifiSent,
                            done = wifiDone,
                            downloads = wifiDownloads,
                        )
                    } else {
                        QrSenderScreen(payload = current.bytes, name = current.name, kind = current.kind)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { vm.stopWifiShare(); vm.clearOutgoing() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.qr_send_something_else))
                    }
                } else {
                    SegmentRow(
                        options = listOf(stringResource(R.string.qr_my_setup), stringResource(R.string.qr_any_file)),
                        selectedIndex = if (mode == TransferMode.Setup) 0 else 1,
                        onSelect = { mode = if (it == 0) TransferMode.Setup else TransferMode.File },
                    )
                    Spacer(Modifier.height(16.dp))
                    when (mode) {
                        TransferMode.Setup -> SetupPane(busy = busy, onSend = vm::prepareSetupPayload)
                        TransferMode.File -> FilePane(busy = busy, onPick = { filePicker.launch(arrayOf("*/*")) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupPane(busy: Boolean, onSend: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text("Share my NourTube setup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Sends your subscription list to another phone with no internet at all — just their " +
                "camera pointed at your screen. It's a few kilobytes, so it takes a second or two.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onSend, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Preparing…" else "Show my setup as QR")
        }
    }
}

@Composable
private fun FilePane(busy: Boolean, onPick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Text("Send any file", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Works for anything, but it is genuinely slow: this carries roughly tens of kilobytes " +
                "per second, so a photo takes seconds and a video takes many minutes of holding " +
                "both phones still. For big files, Bluetooth or Quick Share is far quicker — this " +
                "is for when those aren't available.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onPick, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Reading…" else "Choose a file")
        }
    }
}

@Composable
private fun SegmentRow(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

/**
 * The Wi-Fi send view: ONE small static QR carrying just a URL.
 *
 * A URL is ~50 bytes, so the code is sparse and a phone reads it almost instantly from across a
 * room — nothing to hold still, no stream to keep in frame. Everything after that scan happens over
 * the network, which is why this path is hundreds of times faster than sending the file optically.
 */
@Composable
private fun WifiSendPane(
    url: String,
    name: String,
    totalBytes: Int,
    sentBytes: Long,
    done: Boolean,
    downloads: Int,
) {
    val bitmap = remember(url) { QrCodec.encodeToBitmap(url.toByteArray(Charsets.ISO_8859_1), 720) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.qr_fast_transfer),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.qr_name_and_size, name, formatSize(totalBytes)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let {
                androidx.compose.foundation.Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = stringResource(R.string.qr_transfer_code),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        when {
            // The code stays live, so this reports how many people have it rather than announcing
            // an end -- someone else can still walk up and scan.
            done -> {
                Text(
                    if (downloads <= 1) {
                        stringResource(R.string.qr_sent)
                    } else {
                        stringResource(R.string.qr_sent_to, downloads)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.qr_code_still_works),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            sentBytes > 0 -> {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { if (totalBytes > 0) sentBytes.toFloat() / totalBytes else 0f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.qr_progress_of, formatSize(sentBytes.toInt()), formatSize(totalBytes)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> Text(
                stringResource(R.string.qr_scan_once),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Shown while the file streams over Wi-Fi — the camera is already done at this point. */
@Composable
private fun WifiReceivePane(progress: Pair<Long, Long>?) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.qr_downloading_wifi),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.qr_put_phones_down),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        val (read, total) = progress ?: (0L to 0L)
        if (total > 0) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { read.toFloat() / total },
                modifier = Modifier.fillMaxWidth(0.8f),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.qr_progress_of, formatSize(read.toInt()), formatSize(total.toInt())),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth(0.8f))
        }
    }
}
