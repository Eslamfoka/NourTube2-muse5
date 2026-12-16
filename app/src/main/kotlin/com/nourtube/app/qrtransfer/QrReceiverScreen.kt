package com.nourtube.app.qrtransfer

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.nourtube.app.KeepScreenOn
import java.util.concurrent.Executors
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** What the receiver is doing right now. */
sealed interface ReceiveState {
    data object NeedsPermission : ReceiveState
    data object Searching : ReceiveState
    /**
     * [recovered]/[total] blocks and [framesRead] are shown, not just a percentage.
     *
     * On a large file one recovered block is a fraction of a percent, so a bar that reads "0%" is
     * indistinguishable from a camera that is decoding nothing at all — which is exactly how the
     * first real test looked. The block and frame counters make "working slowly" visibly different
     * from "not working".
     */
    data class Receiving(
        val name: String,
        val progress: Float,
        val totalBytes: Int,
        val recovered: Int,
        val total: Int,
        val framesRead: Int,
    ) : ReceiveState
    data class Done(val name: String, val kind: PayloadKind, val payload: ByteArray) : ReceiveState
}

/**
 * The receiving half: a camera preview that decodes fountain frames until the file is whole.
 *
 * The decoder is created from **the first valid frame seen** rather than from any handshake — every
 * frame carries the session, size and geometry, so the receiver can start looking at any point in
 * the stream. If a frame from a *different* session shows up (the sender restarted, or a second
 * phone is sending), the decoder is rebuilt for the new one rather than mixing the two.
 */
@Composable
fun QrReceiverScreen(
    onComplete: (name: String, kind: PayloadKind, payload: ByteArray) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * Called when the scanned code turns out to be a Wi-Fi transfer URL rather than a data frame.
     * The camera's work ends there: the file comes over the network instead, hundreds of times
     * faster and with nothing to hold still.
     */
    onWifiUrl: (String) -> Unit = {},
) {
    KeepScreenOn()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    var state by remember { mutableStateOf<ReceiveState>(ReceiveState.Searching) }
    // Held outside Compose state: it mutates on the camera's analysis thread many times a second,
    // and routing every frame through a recomposition would be pure waste.
    val decoderHolder = remember { DecoderHolder() }

    // One background thread for analysis. CameraX will drop frames it can't hand over
    // (KEEP_ONLY_LATEST below), which is exactly right here — a stale frame is worthless, the
    // sender has already moved on.
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { analysisExecutor.shutdown() } }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        if (!hasPermission) {
            PermissionPrompt(onGrant = { permissionLauncher.launch(Manifest.permission.CAMERA) })
            return@Column
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(12.dp)),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    providerFuture.addListener({
                        val provider = runCatching { providerFuture.get() }.getOrNull()
                            ?: return@addListener
                        // setSurfaceProvider(...), not the `surfaceProvider =` property: the
                        // property accessor only exists from CameraX 1.4, and this project is on
                        // 1.3.4.
                        val preview = Preview.Builder().build().apply {
                            setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val analysis = ImageAnalysis.Builder()
                            // Only the newest frame matters: the sender is already showing a
                            // different code, so queueing frames just decodes stale ones late.
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            // THE fix for "it reads nothing". ImageAnalysis defaults to 640x480 —
                            // the PREVIEW is full resolution, which is why the picture looks sharp
                            // while decoding fails. A ~65-module QR filling half of a 640x480 frame
                            // is about 3 pixels per module, well under what ZXing can resolve. At
                            // 1280x720 it is double that and decodes reliably.
                            .setResolutionSelector(
                                ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(1280, 720),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                                        ),
                                    )
                                    .build(),
                            )
                            .build()
                            .apply {
                                setAnalyzer(analysisExecutor) { image ->
                                    handleFrame(image, decoderHolder, onWifiUrl) { newState ->
                                        state = newState
                                    }
                                }
                            }
                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis,
                            )
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        when (val current = state) {
            is ReceiveState.Receiving -> {
                Text(current.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { current.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(
                        R.string.qr_blocks_progress,
                        current.recovered,
                        current.total,
                        current.framesRead,
                    ) +
                        formatSize(current.totalBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (current.framesRead < 3) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.qr_barely_reading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            is ReceiveState.Done -> {
                Text(
                    stringResource(R.string.qr_received, current.name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                LaunchedEffect(current) { onComplete(current.name, current.kind, current.payload) }
            }
            else -> Text(
                stringResource(R.string.qr_point_this_camera),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Mutable decoder state, deliberately outside Compose — see the call site. */
internal class DecoderHolder {
    var decoder: FountainDecoder? = null

    /** Set once a Wi-Fi URL has been handed over, so a re-read doesn't start a second download. */
    @Volatile
    var wifiUrlSeen: String? = null
}

/**
 * Decodes one camera frame and folds it into the transfer.
 *
 * Reads the **Y (luminance) plane directly** from the YUV image — QR decoding needs nothing but
 * brightness, so converting to RGB per frame would be wasted work on the hot path. `close()` is in
 * a `finally` because a leaked ImageProxy stalls the whole analysis pipeline after a few frames,
 * which presents as the scanner silently freezing.
 */
private fun handleFrame(
    image: ImageProxy,
    holder: DecoderHolder,
    onWifiUrl: (String) -> Unit,
    onState: (ReceiveState) -> Unit,
) {
    try {
        val plane = image.planes.firstOrNull() ?: return
        val buffer = plane.buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        val raw = QrCodec.decodeLuminance(
            data = bytes,
            width = image.width,
            height = image.height,
            rowStride = plane.rowStride,
        ) ?: return

        // A transfer URL means the sender is offering the fast Wi-Fi path. Checked BEFORE trying to
        // parse a data frame, because the two are different shapes entirely and the URL is the one
        // worth having: it ends the camera's involvement immediately.
        val text = String(raw, Charsets.ISO_8859_1).trim()
        if (WifiTransferClient.isTransferUrl(text)) {
            if (holder.wifiUrlSeen == null) {
                holder.wifiUrlSeen = text
                onWifiUrl(text)
            }
            return
        }

        val frame = FrameFormat.decode(raw) ?: return

        // First frame, or the sender restarted with a new session: (re)build for what we can see.
        val existing = holder.decoder
        val decoder = if (existing == null || existing.header.sessionId != frame.header.sessionId) {
            FountainDecoder(frame.header).also { holder.decoder = it }
        } else {
            existing
        }

        decoder.offer(frame)
        if (decoder.isComplete) {
            val payload = decoder.result()
            if (payload != null) {
                onState(ReceiveState.Done(decoder.header.name, decoder.header.kind, payload))
                return
            }
        }
        onState(
            ReceiveState.Receiving(
                name = decoder.header.name,
                progress = decoder.progress(),
                totalBytes = decoder.header.totalBytes,
                recovered = decoder.recoveredCount,
                total = decoder.header.blockCount,
                framesRead = decoder.acceptedFrames,
            ),
        )
    } finally {
        image.close()
    }
}

@Composable
private fun PermissionPrompt(onGrant: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Text(
            stringResource(R.string.qr_camera_needed),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onGrant) { Text(stringResource(R.string.qr_allow_camera)) }
    }
}
