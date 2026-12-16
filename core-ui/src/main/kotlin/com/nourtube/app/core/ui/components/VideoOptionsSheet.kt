package com.nourtube.app.core.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * One row in a [VideoOptionsSheet], e.g. "Watch later" or "Not interested".
 *
 * [labelRes] is a **string resource id**, not a finished string: this sheet is built by a
 * `ViewModel` (`VideoActionsViewModel`), which has no `Context` and therefore no way to resolve the
 * user's chosen language. Resolving it here — in the composable that draws the row — is what makes
 * the menu follow the app's language setting instead of being frozen in English. See
 * `AppLocale`/`MainActivity.attachBaseContext` for how that language reaches these resources.
 */
data class VideoOption(val key: String, @StringRes val labelRes: Int, val icon: ImageVector)

/**
 * A modal bottom sheet listing per-video actions (opened from [VideoCard]'s long-press or 3-dot
 * button), headed by the video's title and channel name.
 *
 * @param onOptionSelected Invoked with the selected [VideoOption.key]; the caller decides what
 * each key means (this composable has no built-in behavior for any option).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoOptionsSheet(
    videoTitle: String,
    videoChannel: String,
    options: List<VideoOption>,
    onOptionSelected: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = videoTitle,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = videoChannel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider()
            options.forEach { option ->
                ListItem(
                    headlineContent = { Text(stringResource(option.labelRes)) },
                    leadingContent = { Icon(option.icon, contentDescription = null) },
                    modifier = Modifier.clickable { onOptionSelected(option.key) },
                )
            }
        }
    }
}
