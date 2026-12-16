package com.nourtube.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult

/**
 * Rewrites the shared failure wording for a machine with no touchscreen.
 *
 * The sentences come from `:core-common`, compiled from the phone's source so the two platforms
 * cannot drift — which is the point, and which also means they are written for a phone. "Tap to try
 * again" on a desktop app is wrong in a small, visible way.
 *
 * Deliberately a display-time rewrite rather than an edit to the shared file: changing the wording
 * there would change what the phone says. If the phone's phrasing ever changes, this stops matching
 * and the desktop simply shows the phone's word — visible, harmless, and not a silent failure.
 */
fun desktopWording(message: String): String = message
    .replace("Tap to", "Click to")
    .replace("tap to", "click to")

/** The value, or null if this was a failure. */
fun <T> AppResult<T>.valueOrNull(): T? = (this as? AppResult.Success)?.value

/** The error, or null if this succeeded. */
fun AppResult<*>.errorOrNull(): AppError? = (this as? AppResult.Failure)?.error

/**
 * A failure with its cause on the first line and what to do about it on the second.
 *
 * [AppError.headline] is set only when a screen's own default heading would be *wrong* — the case
 * it exists for is "This video can't be played" printed over a video that is perfectly fine and an
 * exit address that was refused. When it is absent the message stands alone.
 */
@Composable
fun FailureNote(error: AppError, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        error.headline?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(error.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
