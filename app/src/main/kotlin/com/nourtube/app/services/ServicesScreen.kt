package com.nourtube.app.services

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nourtube.app.R
import com.nourtube.app.SettingsSection
import com.nourtube.app.update.CheckForUpdates
import com.nourtube.app.update.currentVersionLabel

/**
 * **Services** — the fourth home of the app, and the tab that replaced Nour TV.
 *
 * ## Why it exists
 *
 * Two things were wrong at once. The bar carried *two* TV destinations (Live TV, the real Xtream
 * section, and Nour TV, the free-playlist one), which the owner asked to be reduced to one. And
 * every non-viewing feature the app has — reporting a problem, the QR transfer, the install QR, the
 * update check, appearance, notifications, the link resolver — was stacked in one long scrolling
 * Settings screen where nothing could be found.
 *
 * So the freed slot became a hub: one card per group, each with a one-line description saying what
 * it is for, opening the screen that already implements it.
 *
 * ## What it deliberately does NOT do
 *
 * It re-implements nothing. Every card is a navigation callback into an existing route, and the
 * settings groups open the *same* [com.nourtube.app.AppSettingsScreen] scoped to one
 * [SettingsSection]. There is no second copy of the theme radio buttons, the resolver fields or the
 * notification switches to drift out of step with the originals — which is the failure mode a
 * "reorganised settings screen" usually ships with.
 *
 * Labels come from string resources so Arabic is translated, and the layout is plain `Row`/`Column`
 * so RTL mirrors automatically. Each card carries its own `contentDescription` and is a full-width
 * touch target well past the 48dp minimum.
 */
@Composable
fun ServicesScreen(
    onReportProblem: () -> Unit,
    onOpenQrTransfer: () -> Unit,
    onOpenInstallQr: () -> Unit,
    onOpenFootball: () -> Unit,
    onOpenCast: () -> Unit,
    onOpenSettingsSection: (SettingsSection) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.nav_services),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        ServicesGroupLabel(stringResource(R.string.services_group_support))
        ServiceCard(
            icon = Icons.Filled.BugReport,
            title = stringResource(R.string.services_report_title),
            subtitle = stringResource(R.string.services_report_note),
            onClick = onReportProblem,
        )

        ServicesGroupLabel(stringResource(R.string.services_group_transfer))
        ServiceCard(
            icon = Icons.Filled.QrCodeScanner,
            title = stringResource(R.string.services_qr_transfer_title),
            subtitle = stringResource(R.string.services_qr_transfer_note),
            onClick = onOpenQrTransfer,
        )
        ServiceCard(
            icon = Icons.Filled.QrCode2,
            title = stringResource(R.string.services_install_qr_title),
            subtitle = stringResource(R.string.services_install_qr_note),
            onClick = onOpenInstallQr,
        )

        ServicesGroupLabel(stringResource(R.string.services_group_updates))
        // The SAME update mechanism the automatic prompt uses -- CheckForUpdates owns the request,
        // the "you are up to date" answer and the forced-update handoff. This is only a new door to
        // it, so the force-update behaviour is untouched by construction.
        CheckForUpdates { onClick ->
            ServiceCard(
                icon = Icons.Filled.SystemUpdate,
                title = stringResource(R.string.services_updates_title),
                subtitle = stringResource(R.string.services_updates_note, currentVersionLabel()),
                onClick = onClick,
            )
        }

        ServicesGroupLabel(stringResource(R.string.services_group_preferences))
        ServiceCard(
            icon = Icons.Filled.DarkMode,
            title = stringResource(R.string.services_appearance_title),
            subtitle = stringResource(R.string.services_appearance_note),
            onClick = { onOpenSettingsSection(SettingsSection.Appearance) },
        )
        ServiceCard(
            icon = Icons.Filled.Notifications,
            title = stringResource(R.string.services_notifications_title),
            subtitle = stringResource(R.string.services_notifications_note),
            onClick = { onOpenSettingsSection(SettingsSection.Notifications) },
        )
        ServiceCard(
            icon = Icons.Filled.Link,
            title = stringResource(R.string.services_resolver_title),
            subtitle = stringResource(R.string.services_resolver_note),
            onClick = { onOpenSettingsSection(SettingsSection.Resolver) },
        )

        // Live scores kept its door. It is NOT IPTV and never was -- it is the football feature
        // shipped in v1.11.11, which happened to be reachable only through the Nour TV tab's LIVE
        // EVENT chip. Removing that tab without this card would have silently deleted a working
        // feature, which is why the dependency check came before the delete.
        // Cast lives here too because the only other door -- a menu on a Links row -- proved
        // undiscoverable: the owner could not find the feature at all after it shipped.
        ServiceCard(
            icon = Icons.Filled.DataSaverOn,
            title = stringResource(R.string.settings_data_saver),
            subtitle = stringResource(R.string.services_data_saver_note),
            onClick = { onOpenSettingsSection(SettingsSection.DataSaver) },
        )
        ServiceCard(
            icon = Icons.Filled.ChildCare,
            title = stringResource(R.string.settings_kids),
            subtitle = stringResource(R.string.services_kids_note),
            onClick = { onOpenSettingsSection(SettingsSection.Kids) },
        )

        ServicesGroupLabel(stringResource(R.string.services_group_cast))
        ServiceCard(
            icon = Icons.Filled.Cast,
            title = stringResource(R.string.cast_to_tv),
            subtitle = stringResource(R.string.services_cast_note),
            onClick = onOpenCast,
        )

        ServicesGroupLabel(stringResource(R.string.services_group_scores))
        ServiceCard(
            icon = Icons.Filled.SportsSoccer,
            title = stringResource(R.string.services_football_title),
            subtitle = stringResource(R.string.services_football_note),
            onClick = onOpenFootball,
        )
        ServiceCard(
            icon = Icons.Filled.Tune,
            title = stringResource(R.string.services_football_key_title),
            subtitle = stringResource(R.string.services_football_key_note),
            onClick = { onOpenSettingsSection(SettingsSection.LiveScores) },
        )
    }
}

/** A small heading above a run of related cards — the "clear categories", without a nested screen. */
@Composable
private fun ServicesGroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** One tappable service: icon, name, and the sentence saying what it is for. */
@Composable
private fun ServiceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    // TalkBack reads the card as one thing: its name, then the sentence under it. Both halves are
    // already translated by the caller, so the joining format is all this needs.
    val cardDescription = stringResource(R.string.services_card_cd, title, subtitle)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics { contentDescription = cardDescription },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f).compositeOver(MaterialTheme.colorScheme.surface)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}
