package com.nourtube.app.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.ui.R

/** off / all / one — the repeat cycle shared by every player. */
enum class NourRepeat { OFF, ALL, ONE }

/**
 * **NourTube's one playback control surface** — the DEFAULT controls of every player (YouTube,
 * IPTV/Live TV) and the layout the media notification mirrors. Stateless: the caller passes the
 * state and the callbacks, so the same look drives any underlying engine (ExoPlayer, libVLC).
 *
 * Composition, top-to-bottom: a **thin draggable progress line** with elapsed / remaining time, then
 * the control row — **repeat · ⏮ · ⏯ · ⏭ · 🔀**.
 *
 * All five buttons are ALWAYS rendered (v1.9.2). Earlier builds hid repeat/⏮/⏭/🔀 whenever their
 * callback was absent, which is how the YouTube player ended up showing only "−10 / pause / +10" —
 * the exact thing the owner rejected. Unavailable skips are now *dimmed*, not removed, so the row
 * never changes shape. [hasPrevious]/[hasNext] control that dimming.
 *
 * **Deliberately small (v1.9.3).** The owner sent the reference back twice: a hairline track with a
 * small round dot and a tight row of small icons. So the whole block is sized to sit over a video
 * without taking a third of it — see [NourProgressLine] for why it isn't a Material3 `Slider`.
 * The animated waveform is long gone too (owner: "waves im not need").
 *
 * A [durationMs] of 0 or less means live: no seek bar and no times, control row unchanged.
 */
@Composable
fun NourPlayerControls(
    accent: Color,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    hasPrevious: Boolean = true,
    hasNext: Boolean = true,
    repeat: NourRepeat = NourRepeat.OFF,
    onCycleRepeat: () -> Unit = {},
    shuffleOn: Boolean = false,
    onToggleShuffle: () -> Unit = {},
) {
    val dim = Color.White.copy(alpha = 0.5f)
    val disabled = Color.White.copy(alpha = 0.28f)
    // Centered, width-capped panel so in landscape the controls form one compact group (like the
    // reference) instead of stretching edge-to-edge across the whole screen.
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Progress line + times — only for seekable content (live has no fixed duration).
            if (durationMs > 0) {
                var scrubbing by remember { mutableStateOf(false) }
                var scrubValue by remember { mutableStateOf(0f) }
                val fraction = if (scrubbing) scrubValue else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                NourProgressLine(
                    fraction = fraction,
                    accent = accent,
                    onScrub = { scrubbing = true; scrubValue = it },
                    onScrubEnd = { scrubValue = it; onSeekTo((it * durationMs).toLong()); scrubbing = false },
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(formatTime(positionMs), color = dim, fontSize = 10.sp)
                    Spacer(Modifier.weight(1f))
                    // Remaining time, like the reference — "-3:20".
                    Text("-" + formatTime((durationMs - positionMs).coerceAtLeast(0)), color = dim, fontSize = 10.sp)
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }

            // The control row: repeat · ⏮ · ⏯ · ⏭ · 🔀 — one small, tight, centered group, always
            // all five. Sizes are the reference's, not Material's defaults.
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCycleRepeat, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (repeat == NourRepeat.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        contentDescription = when (repeat) {
                            NourRepeat.OFF -> stringResource(R.string.cui_repeat_off)
                            NourRepeat.ALL -> stringResource(R.string.cui_repeat_all)
                            NourRepeat.ONE -> stringResource(R.string.cui_repeat_one)
                        },
                        tint = if (repeat == NourRepeat.OFF) dim else accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onSkipPrevious, enabled = hasPrevious, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        stringResource(R.string.cui_previous),
                        tint = if (hasPrevious) Color.White else disabled,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(44.dp)) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        stringResource(if (isPlaying) R.string.cui_pause else R.string.cui_play),
                        tint = accent,
                        modifier = Modifier.size(30.dp),
                    )
                }
                IconButton(onClick = onSkipNext, enabled = hasNext, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.SkipNext,
                        stringResource(R.string.cui_next),
                        tint = if (hasNext) Color.White else disabled,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = onToggleShuffle, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Filled.Shuffle,
                        stringResource(if (shuffleOn) R.string.cui_shuffle_on else R.string.cui_shuffle_off),
                        tint = if (shuffleOn) accent else dim,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

/**
 * The progress bar: a **hairline track with a small round dot**, drawn by hand.
 *
 * Not a Material3 `Slider`, and that is the whole point (v1.9.3). M3's slider draws a fat pill thumb
 * plus a separate stop-indicator tick next to it — which, tinted with the player's amber accent, is
 * the "yellow vertical line" the owner rejected twice. Removing the waveform never touched it,
 * because the waveform was never what drew it; this is. There is no way to switch either part off
 * through `SliderColors`, so the control is drawn directly instead.
 *
 * Drag anywhere along it to scrub ([onScrub] fires live so the dot follows the finger, [onScrubEnd]
 * commits the seek); a tap jumps straight there. The 20dp box gives the 3dp line a real touch
 * target without making the bar itself look thick.
 */
@Composable
private fun NourProgressLine(
    fraction: Float,
    accent: Color,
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
            drawLine(
                color = Color.White.copy(alpha = 0.28f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = accent,
                start = Offset(0f, y),
                end = Offset(played, y),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawCircle(color = accent, radius = 5.dp.toPx(), center = Offset(played, y))
        }
    }
}

/** milliseconds → m:ss (or h:mm:ss). Shared by every player + the time labels above. */
fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
