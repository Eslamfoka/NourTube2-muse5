package com.nourtube.app.qrtransfer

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nourtube.app.KeepScreenOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.random.Random
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import androidx.annotation.StringRes

/**
 * How long each QR frame is held on screen.
 *
 * 40 ms (~25 fps) rather than the reference implementation's 60 fps: rendering a QR bitmap on
 * Android is more expensive than a browser canvas, and — more importantly — the *receiver's* camera
 * is the bottleneck. Showing frames faster than a phone camera can expose and decode them just
 * means more frames missed, not more throughput. Slower is offered for older cameras.
 */
private const val DEFAULT_FRAME_MS = 100L

/**
 * Frame rate choices.
 *
 * **Raised from 40ms after the first real test.** The ceiling is not the display, it is how long the
 * receiver takes to decode one frame: ZXing on a 1280×720 luminance plane is on the order of 50–100
 * ms, so a sender running faster than that is just showing codes nobody reads. Worse, a camera
 * exposing across a screen refresh catches a half-drawn code, which decodes as nothing at all.
 * Slower genuinely transfers more.
 */
enum class SendSpeed(@StringRes val labelRes: Int, val frameMs: Long) {
    Steady(R.string.qr_speed_steady, 160L),
    Normal(R.string.qr_speed_normal, DEFAULT_FRAME_MS),
    Fast(R.string.qr_speed_fast, 60L),
}

/**
 * The sending half: an endless animation of fountain-coded QR codes.
 *
 * There is no "done" state and no progress here, because **the sender genuinely cannot know**
 * whether the receiver has finished — there is no back-channel. It loops until the user leaves,
 * which is also what makes joining mid-stream work.
 *
 * The screen is kept awake ([KeepScreenOn]) for the obvious reason: a display timeout mid-transfer
 * ends the transfer.
 */
@Composable
fun QrSenderScreen(
    payload: ByteArray,
    name: String,
    kind: PayloadKind,
    modifier: Modifier = Modifier,
    speed: SendSpeed = SendSpeed.Normal,
) {
    KeepScreenOn()

    // A fresh session per send, so a receiver still holding half of a previous file discards it
    // instead of blending the two.
    val sessionId = remember(payload) { Random.nextInt() }
    val blockSize = FrameFormat.DEFAULT_BLOCK_SIZE
    val blocks = remember(payload) { FountainCode.splitIntoBlocks(payload, blockSize) }
    val header = remember(payload, sessionId) {
        FrameHeader(sessionId, payload.size, blockSize, 0, kind, name)
    }

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var seq by remember { mutableIntStateOf(0) }

    // Size the QR to the screen so modules stay as large as possible — module size is what the
    // receiving camera actually resolves, and it is the single biggest lever on read rate.
    val configuration = LocalConfiguration.current
    val sizePx = remember(configuration) {
        (minOf(configuration.screenWidthDp, configuration.screenHeightDp) * 2.4f).toInt().coerceIn(480, 1080)
    }

    LaunchedEffect(payload, speed) {
        var current = 0
        while (isActive) {
            // Encoding off the main thread: a QR render per frame on the UI thread would drop the
            // animation to a crawl on exactly the phones that need it most.
            val next = withContext(Dispatchers.Default) {
                val frame = FrameFormat.encode(
                    header.copy(seq = current),
                    FountainCode.encodeFrame(blocks, current, blockSize),
                )
                QrCodec.encodeToBitmap(frame, sizePx)
            }
            if (next != null) {
                bitmap = next
                seq = current
            }
            current++
            delay(speed.frameMs)
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            stringResource(R.string.qr_size_and_blocks, formatSize(payload.size), blocks.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        // White card behind the code: QR readers expect a light quiet zone, and on a dark app theme
        // a code drawn straight onto the background reads far worse.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            bitmap?.let {
                Image(
                    bitmap = it.asImageBitmap(),
                    contentDescription = stringResource(R.string.qr_frame, seq),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.qr_point_camera),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
            Text(
                // Frame number, not progress: the sender has no idea how much has arrived.
                stringResource(R.string.qr_sending_frame, seq),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

internal fun formatSize(bytes: Int): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
