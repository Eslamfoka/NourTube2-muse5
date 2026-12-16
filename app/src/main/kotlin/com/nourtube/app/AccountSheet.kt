package com.nourtube.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nourtube.app.library.api.UserProfile
import androidx.compose.ui.res.stringResource

/**
 * The account bottom sheet opened from [com.nourtube.app.core.ui.components.NourTubeTopBar]'s
 * avatar: the current (or guest) profile's name/email, then "VIP settings" and "Downloads" rows.
 * No sign-out action this round -- there's no session to sign out of (local-only profile), and
 * clearing it back to onboarding would be a confusing, destructive-feeling action for what's
 * really just a display name.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(
    profile: UserProfile?,
    onVipSettingsClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    onServicesClick: () -> Unit = {},
    onBackupClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = profile?.displayName ?: stringResource(R.string.account_guest),
                    style = MaterialTheme.typography.titleMedium,
                )
                val email = profile?.email
                if (email != null) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.nav_services)) },
                modifier = Modifier.clickable(onClick = onServicesClick),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.account_vip_settings)) },
                modifier = Modifier.clickable(onClick = onVipSettingsClick),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.account_downloads)) },
                modifier = Modifier.clickable(onClick = onDownloadsClick),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.account_backup)) },
                supportingContent = { Text(stringResource(R.string.account_backup_note)) },
                modifier = Modifier.clickable(onClick = onBackupClick),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.account_restore)) },
                supportingContent = { Text(stringResource(R.string.account_restore_note)) },
                modifier = Modifier.clickable(onClick = onRestoreClick),
            )
        }
    }
}
