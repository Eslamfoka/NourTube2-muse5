package com.nourtube.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.github.sarxos.webcam.Webcam
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.BarcodeFormat
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.nourtube.app.qrtransfer.FountainDecoder
import com.nourtube.app.qrtransfer.FrameFormat
import com.nourtube.app.qrtransfer.WifiTransferClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.awt.image.BufferedImage
import java.io.File

/**
 * Receiving on the PC: a webcam pointed at the phone's screen.
 *
 * **This is the weaker direction and the UI says so.** A built-in laptop webcam is typically 720p,
 * fixed-focus and noisy, which is exactly the condition dense QR decoding fails under, whereas a
 * phone camera reading a big steady monitor is the easy case. It is offered because the owner asked
 * for both directions, with the honest advice to prefer PC→phone where there's a choice.
 *
 * Everything downstream of the decode is the *same* [FountainDecoder] the phone runs — the codec is
 * compiled from the Android module's source, so the two halves cannot disagree.
 */
@Composable
fun QrReceivePane() {
    var status by remember { mutableStateOf("Starting camera…") }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var recovered by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var framesRead by remember { mutableIntStateOf(0) }
    var savedTo by remember { mutableStateOf<String?>(null) }
    var webcam by remember { mutableStateOf<Webcam?>(null) }

    DisposableEffect(Unit) {
        onDispose { runCatching { webcam?.close() } }
    }

    LaunchedEffect(Unit) {
        val cam = withContext(Dispatchers.IO) {
            runCatching {
                Webcam.getDefault()?.apply {
                    // Ask for the largest view size the device offers: pixels-per-module is the
                    // whole game, and a 640x480 capture cannot resolve a dense code at all.
                    val best = viewSizes.maxByOrNull { it.width * it.height } ?: Dimension(640, 480)
                    viewSize = best
                    open()
                }
            }.getOrNull()
        }
        if (cam == null) {
            status = "No webcam found. PC → phone works without one — use the Send tab."
            return@LaunchedEffect
        }
        webcam = cam
        status = "Point the phone's QR screen at this camera."

        var decoder: FountainDecoder? = null
        while (isActive) {
            val image = withContext(Dispatchers.IO) { runCatching { cam.image }.getOrNull() }
            if (image == null) {
                delay(50)
                continue
            }
            preview = image.toComposeImageBitmap()

            val raw = withContext(Dispatchers.Default) { decodeQr(image) }

            // A transfer URL means the phone is offering the fast Wi-Fi path: one scan and the
            // camera is done. Checked before trying to parse a data frame -- different shapes, and
            // this is the one worth having.
            val scanned = raw?.let { String(it, Charsets.ISO_8859_1).trim() }
            if (scanned != null && WifiTransferClient.isTransferUrl(scanned)) {
                status = "Downloading over Wi-Fi…"
                runCatching { cam.close() }
                when (val result = WifiTransferClient.download(scanned) { read, t ->
                    recovered = read.toInt(); total = t.toInt()
                    progress = if (t > 0) read.toFloat() / t else 0f
                }) {
                    is com.nourtube.app.qrtransfer.WifiDownload.Success -> {
                        savedTo = withContext(Dispatchers.IO) { saveToDownloads(result.name, result.payload) }
                        status = "Received ${result.name}"
                    }
                    is com.nourtube.app.qrtransfer.WifiDownload.Failure -> status = result.reason
                }
                return@LaunchedEffect
            }

            val frame = raw?.let { FrameFormat.decode(it) }
            if (frame != null) {
                val current = decoder
                val active = if (current == null || current.header.sessionId != frame.header.sessionId) {
                    FountainDecoder(frame.header).also { decoder = it }
                } else {
                    current
                }
                active.offer(frame)
                recovered = active.recoveredCount
                total = active.header.blockCount
                framesRead = active.acceptedFrames
                progress = active.progress()
                status = active.header.name

                if (active.isComplete) {
                    val payload = active.result()
                    if (payload != null) {
                        val out = withContext(Dispatchers.IO) { saveToDownloads(active.header.name, payload) }
                        savedTo = out
                        status = "Received ${active.header.name}"
                        runCatching { cam.close() }
                        return@LaunchedEffect
                    }
                }
            }
            // A short breath so the decode loop doesn't peg a core; the phone is showing a new code
            // every ~100 ms anyway, so there is nothing to gain from spinning faster.
            delay(30)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .height(420.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            preview?.let { Image(bitmap = it, contentDescription = "Webcam", modifier = Modifier.fillMaxSize()) }
                ?: Text("No camera image", color = Color.White)
        }
        Spacer(Modifier.height(12.dp))
        Text(status, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (total > 0) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(0.8f))
            Spacer(Modifier.height(6.dp))
            Text(
                "$recovered / $total blocks · $framesRead frames read",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        savedTo?.let {
            Spacer(Modifier.height(8.dp))
            Text("Saved to $it", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** ZXing over a webcam frame. Same charset contract as the phone — see QrCodec there. */
private fun decodeQr(image: BufferedImage): ByteArray? = runCatching {
    // RGBLuminanceSource lives in zxing-core; BufferedImageLuminanceSource is in the separate
    // zxing-javase artifact, and one dependency is enough for this.
    val width = image.width
    val height = image.height
    val pixels = image.getRGB(0, 0, width, height, null, 0, width)
    val source = RGBLuminanceSource(width, height, pixels)
    val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.CHARACTER_SET to "ISO-8859-1",
        // TRY_HARDER on, unlike the phone: a webcam feed is softer, and here we have CPU to spare
        // because there is no UI competing for it.
        DecodeHintType.TRY_HARDER to true,
    )
    MultiFormatReader().apply { setHints(hints) }
        .decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        .text.toByteArray(Charsets.ISO_8859_1)
}.getOrNull()

/** Writes the received bytes next to the user's other downloads. */
private fun saveToDownloads(name: String, payload: ByteArray): String? = runCatching {
    val dir = File(System.getProperty("user.home"), "Downloads/NourTube").apply { mkdirs() }
    val file = File(dir, name)
    file.writeBytes(payload)
    file.absolutePath
}.getOrNull()
