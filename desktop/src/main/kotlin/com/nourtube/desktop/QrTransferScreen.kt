package com.nourtube.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.nourtube.app.qrtransfer.FountainCode
import com.nourtube.app.qrtransfer.FrameFormat
import com.nourtube.app.qrtransfer.FrameHeader
import com.nourtube.app.qrtransfer.PayloadKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.image.BufferedImage
import java.io.File
import kotlin.random.Random

/**
 * Send a file to a phone using nothing but this screen and the phone's camera.
 *
 * **This direction only, and deliberately.** A PC is the ideal *sender*: a big, bright, perfectly
 * still display is exactly what a phone camera wants to read. The reverse — a phone screen held in
 * front of a laptop webcam — is the weak pairing: most built-in webcams are 720p, fixed-focus and
 * noisy, which is precisely the condition dense QR decoding fails under. Rather than ship a receive
 * mode that mostly disappoints, this screen tells the user which way round works.
 *
 * The codec is the *same source file* as the Android app compiles (see `qrCodecSources` in
 * build.gradle.kts) — the two halves cannot drift apart, which matters because a one-bit
 * disagreement would show up only as a transfer that never finishes.
 */
@Composable
fun QrTransferScreen() {
    var payload by remember { mutableStateOf<ByteArray?>(null) }
    var payloadName by remember { mutableStateOf("") }
    var pickedFile by remember { mutableStateOf<java.io.File?>(null) }
    var wifiUrl by remember { mutableStateOf<String?>(null) }
    var wifiServer by remember { mutableStateOf<DesktopWifiServer?>(null) }
    var wifiSent by remember { mutableStateOf(0L) }
    var wifiDone by remember { mutableStateOf(false) }
    // 100ms, matched to how long a phone actually takes to decode one frame -- see the phone's
    // SendSpeed doc. Faster just shows codes nobody reads.
    var frameMs by remember { mutableStateOf(100L) }
    var error by remember { mutableStateOf<String?>(null) }
    var receiving by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { runCatching { wifiServer?.close() } }
    }

    if (receiving) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            SideSwitch(receiving = true) { receiving = it }
            Spacer(Modifier.height(12.dp))
            QrReceivePane()
        }
        return
    }

    Row(Modifier.fillMaxSize().padding(16.dp)) {
        Column(Modifier.width(320.dp).fillMaxHeight()) {
            Text("Share by QR", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            SideSwitch(receiving = false) { receiving = it }
            Spacer(Modifier.height(12.dp))
            Text(
                "Send a file to your phone. On the same Wi-Fi it's one quick scan and then megabytes " +
                    "per second over the network. With no Wi-Fi it falls back to animated QR codes, " +
                    "which work anywhere but are slow. Open NourTube on the phone → Settings → " +
                    "Share by QR → Receive, and point it here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    val picked = pickFile()
                    if (picked == null) return@Button
                    error = null
                    payloadName = picked.name
                    pickedFile = picked
                    // Wi-Fi first: hundreds of times faster and the phone only scans once. The
                    // optical path is the fallback for when there is no usable LAN address.
                    val server = DesktopWifiServer(picked)
                    val url = server.start()
                    if (url != null) {
                        wifiServer = server
                        wifiUrl = url
                        wifiDone = false
                        wifiSent = 0L
                        payload = null
                    } else {
                        // Only the optical path needs the whole file in memory (random access per
                        // frame); the Wi-Fi path streams it from disk.
                        val bytes = runCatching { picked.readBytes() }.getOrNull()
                        if (bytes == null || bytes.isEmpty()) error = "Couldn't read that file."
                        else payload = bytes
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Choose a file to send") }

            if (payload != null || wifiUrl != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        runCatching { wifiServer?.close() }
                        wifiServer = null
                        wifiUrl = null
                        payload = null
                        pickedFile = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Send something else") }
            }

            if (wifiUrl == null) {
                Spacer(Modifier.height(16.dp))
                Text("Speed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SpeedChip("Steady", 130L, frameMs) { frameMs = it }
                    SpeedChip("Normal", 100L, frameMs) { frameMs = it }
                    SpeedChip("Fast", 70L, frameMs) { frameMs = it }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "If the phone's progress stalls, drop to Steady — a camera that can't keep up reads " +
                        "fewer frames, not more.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(16.dp))
            Text(
                if (wifiUrl != null) {
                    "Over Wi-Fi the file goes straight across the network, so size barely matters and " +
                        "neither device has to stay still. The link works once, for this one file."
                } else {
                    "No Wi-Fi address was found, so this is the camera transfer: roughly tens of KB " +
                        "per second, and both screens must stay pointed at each other the whole time. " +
                        "Put the PC and the phone on the same network for the fast path."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.width(24.dp))

        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            val url = wifiUrl
            val current = payload
            if (url != null) {
                // Poll the server so the PC shows real progress while the phone pulls the file.
                LaunchedEffect(url) {
                    while (true) {
                        delay(250)
                        val active = wifiServer ?: break
                        wifiSent = active.bytesSent
                        if (active.completed) { wifiDone = true; break }
                    }
                }
                WifiSendPane(
                    url = url,
                    name = payloadName,
                    totalBytes = pickedFile?.length() ?: 0L,
                    sentBytes = wifiSent,
                    done = wifiDone,
                )
            } else if (current == null) {
                Text(
                    "Choose a file to start sending.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                QrSendPane(payload = current, name = payloadName, frameMs = frameMs)
            }
        }
    }
}

@Composable
private fun SpeedChip(label: String, value: Long, selected: Long, onSelect: (Long) -> Unit) {
    val active = value == selected
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            )
            // Clipped before clickable so the hit area is the chip, not its bounding box.
            .clickable { onSelect(value) }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun QrSendPane(payload: ByteArray, name: String, frameMs: Long) {
    val blockSize = FrameFormat.DEFAULT_BLOCK_SIZE
    val sessionId = remember(payload) { Random.nextInt() }
    val blocks = remember(payload) { FountainCode.splitIntoBlocks(payload, blockSize) }
    val header = remember(payload, sessionId) {
        FrameHeader(sessionId, payload.size, blockSize, 0, PayloadKind.File, name)
    }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var seq by remember { mutableIntStateOf(0) }

    LaunchedEffect(payload, frameMs) {
        var current = 0
        while (isActive) {
            val next = withContext(Dispatchers.Default) {
                val frame = FrameFormat.encode(
                    header.copy(seq = current),
                    FountainCode.encodeFrame(blocks, current, blockSize),
                )
                encodeQr(frame, 900)
            }
            if (next != null) {
                image = next
                seq = current
            }
            current++
            delay(frameMs)
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "${formatBytes(payload.size)} · ${blocks.size} blocks · frame $seq",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        // White plate behind the code: QR readers need a light quiet zone, and this app is dark.
        Box(
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            image?.let { Image(bitmap = it, contentDescription = "QR frame $seq", modifier = Modifier.fillMaxSize()) }
        }
    }
}

/**
 * Renders one frame as a QR image.
 *
 * Error correction is the LOWEST level, matching the phone: the fountain layer already replaces a
 * missed frame far more cheaply than spending a quarter of every frame's capacity on redundancy.
 * Bytes travel as ISO-8859-1 text, the one charset that maps 0..255 one-to-one so arbitrary binary
 * survives the round trip.
 */
private fun encodeQr(frame: ByteArray, size: Int): ImageBitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
        EncodeHintType.CHARACTER_SET to "ISO-8859-1",
        EncodeHintType.MARGIN to 1,
    )
    val matrix = QRCodeWriter().encode(
        String(frame, Charsets.ISO_8859_1), BarcodeFormat.QR_CODE, size, size, hints,
    )
    val image = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until matrix.height) {
        for (x in 0 until matrix.width) {
            image.setRGB(x, y, if (matrix[x, y]) 0x000000 else 0xFFFFFF)
        }
    }
    image.toComposeImageBitmap()
}.getOrNull()

/** AWT file chooser — Compose Desktop has no built-in picker, and this matches the OS look. */
private fun pickFile(): File? {
    val dialog = FileDialog(null as Frame?, "Choose a file to send", FileDialog.LOAD)
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val file = dialog.file ?: return null
    return File(dir, file)
}

private fun formatBytes(bytes: Int): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/** Send / Receive switch. Receiving needs a webcam; sending needs nothing but this screen. */
@Composable
private fun SideSwitch(receiving: Boolean, onChange: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(false to "Send", true to "Receive").forEach { (value, label) ->
            val active = value == receiving
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                    )
                    .clickable { onChange(value) }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The Wi-Fi send view: ONE small static QR carrying just a URL.
 *
 * ~50 bytes, so the code is sparse and a phone reads it instantly from across the room. Everything
 * after that scan runs over the network, which is why this path is hundreds of times faster than
 * streaming the file optically — and why nothing has to be held still.
 */
@Composable
private fun WifiSendPane(
    url: String,
    name: String,
    totalBytes: Long,
    sentBytes: Long,
    done: Boolean,
) {
    val image = remember(url) { encodeQr(url.toByteArray(Charsets.ISO_8859_1), 720) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Fast transfer over Wi-Fi", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "$name · ${formatBytes(totalBytes.toInt())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            image?.let { Image(bitmap = it, contentDescription = "Transfer code", modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.height(12.dp))
        when {
            done -> Text(
                "Sent ✔",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            sentBytes > 0 -> {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { if (totalBytes > 0) sentBytes.toFloat() / totalBytes else 0f },
                    modifier = Modifier.fillMaxWidth(0.7f),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${formatBytes(sentBytes.toInt())} of ${formatBytes(totalBytes.toInt())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> Text(
                "Scan this once on the phone, then put it down. Both devices must be on the same Wi-Fi.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
