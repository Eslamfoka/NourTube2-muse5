package com.nourtube.app.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.ui.R

/** How long the unlock button stays on screen after a tap before hiding again. */
private const val UNLOCK_VISIBLE_MS = 3_000L

/**
 * NourTube's **screen lock** — "I'm watching, stop my palm from touching things."
 *
 * Already proven in the Live TV player since the T11 redesign; v1.9.3 extracts it here so the
 * YouTube player, TikTok, the in-app browser and the WhatsApp status viewer get the identical
 * behaviour, which is what the owner asked for ("all player youtube tiketok another website
 * whatsapp status all i need to add").
 *
 * Locking blocks **input only** — whatever is playing keeps playing. Place this LAST inside the
 * `Box` you want frozen, so it covers everything: it swallows every pointer event before any
 * control underneath can see it. A plain tap toggles the unlock button (which auto-hides after
 * [UNLOCK_VISIBLE_MS]); pressing that button calls [onUnlock].
 *
 * The unlock button is a child of this overlay, so it receives its own taps first (Compose's `Main`
 * pointer pass runs child-before-parent) and still works while everything around it is deaf.
 */
@Composable
fun NourScreenLock(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showUnlock by remember { mutableStateOf(true) }
    LaunchedEffect(showUnlock) {
        if (showUnlock) {
            delay(UNLOCK_VISIBLE_MS)
            showUnlock = false
        }
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Consume EVERYTHING, not just taps: a swipe must not reach the pager/WebView/seek
                // gesture underneath either. `detectTapGestures` alone would let drags through.
                awaitEachGesture {
                    val first = awaitFirstDown(requireUnconsumed = false)
                    first.consume()
                    var movedBeyondSlop = false
                    while (true) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { change ->
                            if ((change.position - first.position).getDistance() > viewConfiguration.touchSlop) {
                                movedBeyondSlop = true
                            }
                            change.consume()
                        }
                        if (event.changes.all { !it.pressed }) break
                    }
                    if (!movedBeyondSlop) showUnlock = !showUnlock
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (showUnlock) {
            IconButton(
                onClick = onUnlock,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    Icons.Filled.LockOpen,
                    contentDescription = stringResource(R.string.cui_unlock_screen),
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/** The padlock that turns the lock on — the same icon everywhere it appears. */
@Composable
fun NourLockButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.cui_lock_screen), tint = tint)
    }
}
