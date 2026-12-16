package com.nourtube.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The phone's player accent (ember/gold), so both apps read as the same product. */
private val Accent = Color(0xFFFFB74D)

/**
 * The shared player control bar used by every player (Live TV, YouTube, Movies, Series).
 *
 * v1.9.5 rebuilds it to match the phone exactly (owner: "make same in ... disktyop virsion"): a
 * hairline progress track with a small round dot, elapsed/remaining times, and the control row
 * **repeat · ⏮ · ⏯ · ⏭ · 🔀** at the phone's sizes. Like the phone, it is NOT a Material `Slider` —
 * that draws a fat pill thumb plus a stop-indicator tick, which is the "yellow line" the owner
 * rejected there.
 *
 * Unlike the phone it sits BELOW the video rather than over it: the video is a Swing/AWT surface,
 * which always renders above Compose content (see VlcVideo). Same design, forced placement.
 *
 * [onSkipPrevious]/[onSkipNext] are supplied by screens that have somewhere to skip to (Live TV's
 * channel list); elsewhere ⏮ restarts the current item and ⏭ is dimmed, exactly as on the phone,
 * so the row never changes shape. Shuffle is dimmed and inert unless [onToggleShuffle] is given —
 * desktop has no play queue yet.
 */
@Composable
fun PlayerControlBar(
    controller: VlcController,
    modifier: Modifier = Modifier,
    onSkipPrevious: (() -> Unit)? = null,
    onSkipNext: (() -> Unit)? = null,
    shuffleOn: Boolean = false,
    onToggleShuffle: (() -> Unit)? = null,
    extra: @Composable RowScope.() -> Unit = {},
) {
    var playing by remember { mutableStateOf(true) }
    var position by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var timeMs by remember { mutableStateOf(0L) }
    var lengthMs by remember { mutableStateOf(0L) }
    var repeatOne by remember { mutableStateOf(controller.repeatOne) }

    LaunchedEffect(Unit) {
        while (true) {
            if (!dragging) {
                position = controller.position()
                playing = controller.isPlaying()
                timeMs = controller.timeMs()
                lengthMs = controller.lengthMs()
            }
            delay(500)
        }
    }

    val dim = Color.White.copy(alpha = 0.5f)
    val disabled = Color.White.copy(alpha = 0.28f)
    Column(
        modifier = modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            NourProgressLine(
                fraction = position,
                onScrub = { dragging = true; position = it },
                onScrubEnd = { position = it; controller.setPosition(it); dragging = false },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(timeMs), color = dim, fontSize = 10.sp)
                Spacer(Modifier.weight(1f))
                Text("-" + formatTime((lengthMs - timeMs).coerceAtLeast(0)), color = dim, fontSize = 10.sp)
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        ) {
            IconButton(
                onClick = { controller.toggleRepeatOne(); repeatOne = controller.repeatOne },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    if (repeatOne) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                    contentDescription = if (repeatOne) "Repeat one" else "Repeat off",
                    tint = if (repeatOne) Accent else dim,
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(
                onClick = { onSkipPrevious?.invoke() ?: controller.restart() },
                modifier = Modifier.size(40.dp),
            ) {
                Icon(Icons.Filled.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(24.dp))
            }
            IconButton(onClick = { controller.skip(-10_000) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Replay10, "Back 10s", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { controller.togglePause(); playing = !playing },
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = Accent,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(onClick = { controller.skip(10_000) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Forward10, "Forward 10s", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = { onSkipNext?.invoke() },
                enabled = onSkipNext != null,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    Icons.Filled.SkipNext,
                    "Next",
                    tint = if (onSkipNext != null) Color.White else disabled,
                    modifier = Modifier.size(24.dp),
                )
            }
            IconButton(
                onClick = { onToggleShuffle?.invoke() },
                enabled = onToggleShuffle != null,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Filled.Shuffle,
                    if (shuffleOn) "Shuffle on" else "Shuffle off",
                    tint = when {
                        onToggleShuffle == null -> disabled
                        shuffleOn -> Accent
                        else -> dim
                    },
                    modifier = Modifier.size(19.dp),
                )
            }

            Spacer(Modifier.weight(1f))
            IconButton(onClick = { controller.stop() }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Stop, "Stop", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            extra()
            IconButton(onClick = { FullscreenController.toggle() }, modifier = Modifier.size(36.dp)) {
                Icon(
                    if (FullscreenController.active) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription = if (FullscreenController.active) "Exit fullscreen" else "Fullscreen",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * The phone's progress bar, drawn by hand for the same reason it is there: Material's `Slider` puts
 * a fat pill thumb and a stop-indicator tick on screen, and neither can be turned off through
 * `SliderColors`. Drag or tap anywhere along it to seek.
 */
@Composable
private fun NourProgressLine(
    fraction: Float,
    onScrub: (Float) -> Unit,
    onScrubEnd: (Float) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onScrubEnd((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                var value = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        value = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onScrub(value)
                    },
                    onDragEnd = { onScrubEnd(value) },
                    onDragCancel = { onScrubEnd(value) },
                    onHorizontalDrag = { change, _ ->
                        value = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        onScrub(value)
                        change.consume()
                    },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height / 2f
            val stroke = 3.dp.toPx()
            val played = size.width * fraction.coerceIn(0f, 1f)
            drawLine(Color.White.copy(alpha = 0.28f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            drawLine(Accent, Offset(0f, y), Offset(played, y), stroke, StrokeCap.Round)
            drawCircle(Accent, radius = 5.dp.toPx(), center = Offset(played, y))
        }
    }
}

/** milliseconds → m:ss (or h:mm:ss). */
fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
