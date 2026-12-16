package com.nourtube.app.iptv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** The Nova download chooser (redesign T12): Full / First 10 min / Last 10 min / Custom range. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvDownloadSheet(
    title: String,
    durationMs: Long,
    onDismiss: () -> Unit,
    onDownload: (startMs: Long, endMs: Long) -> Unit,
) {
    var showCustomRange by remember { mutableStateOf(false) }
    var range by remember { mutableStateOf(0f..1f) }

    fun pick(startMs: Long, endMs: Long) {
        onDownload(startMs, endMs)
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(
                text = stringResource(R.string.iptv_download_title, title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))

            SheetOption(stringResource(R.string.iptv_download_full)) { pick(0, 0) }
            SheetOption(stringResource(R.string.iptv_download_first_10)) { pick(0, TEN_MINUTES_MS) }
            if (durationMs > 0) {
                SheetOption(stringResource(R.string.iptv_download_last_10)) {
                    pick((durationMs - TEN_MINUTES_MS).coerceAtLeast(0), durationMs)
                }
                SheetOption(stringResource(R.string.iptv_download_custom), icon = Icons.Filled.ContentCut) {
                    showCustomRange = !showCustomRange
                }
                if (showCustomRange) {
                    val startMs = (range.start * durationMs).toLong()
                    val endMs = (range.endInclusive * durationMs).toLong()
                    RangeSlider(
                        value = range,
                        onValueChange = { range = it },
                        valueRange = 0f..1f,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${formatMs(startMs)} – ${formatMs(endMs)}  (${formatMs(endMs - startMs)})",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.weight(1f),
                        )
                        IptvPrimaryButton(
                            text = stringResource(R.string.iptv_download_part),
                            onClick = {
                                if (endMs > startMs) pick(startMs, endMs)
                            },
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.iptv_download_unknown_length),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SheetOption(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.Download,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Shared by the sheet's presets. */
private const val TEN_MINUTES_MS = 10 * 60_000L
