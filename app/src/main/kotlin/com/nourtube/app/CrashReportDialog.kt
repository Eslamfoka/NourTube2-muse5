package com.nourtube.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.ui.theme.NourTubeTheme
import androidx.compose.ui.res.stringResource

/**
 * Shown once on the launch after a crash, carrying the report [CrashReporter] saved.
 *
 * The point is the **Copy** button: the owner sends builds back as screenshots and sentences, and
 * "the app close" isn't something anyone can act on. One tap puts the real stack trace on the
 * clipboard to paste back, which turns a round of guessing into a fix.
 *
 * Wrapped in its own [NourTubeTheme] because it's rendered outside the app's normal theme scope in
 * `MainActivity`.
 */
@Composable
fun CrashReportDialog(report: String) {
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return
    val clipboard = LocalClipboardManager.current

    NourTubeTheme {
        AlertDialog(
            onDismissRequest = { dismissed = true },
            title = { Text(stringResource(R.string.crash_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.crash_body) +
                            "توقف التطبيق فجأة في المرة السابقة. انسخ التفاصيل وأرسلها.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = report,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            // A stack trace has long unbreakable lines; let them scroll sideways
                            // rather than wrapping into an unreadable block.
                            .horizontalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(report))
                    dismissed = true
                }) { Text(stringResource(R.string.crash_copy)) }
            },
            dismissButton = {
                TextButton(onClick = { dismissed = true }) { Text(stringResource(R.string.crash_close)) }
            },
        )
    }
}
