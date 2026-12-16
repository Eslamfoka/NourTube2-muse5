package com.nourtube.app.feature.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * The Kids Mode controls that sit at the top of the Subscriptions page (v1.14.0).
 *
 * Deliberately the **first** thing on the page when the mode is on, and coloured with
 * `primaryContainer` rather than blending into the list: the brief asks for a child-friendly
 * indicator, and the practical purpose is that an adult picking up the phone can see at a glance
 * that this is not their normal feed. A subtle indicator would leave "why are my channels missing?"
 * as the way people discover the mode is on.
 */
@Composable
fun KidsModeCard(
    kidsMode: Boolean,
    activeChannelCount: Int,
    totalChannelCount: Int,
    onEnable: () -> Unit,
    onRequestDisable: () -> Unit,
    onManageChannels: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        colors = if (kidsMode) {
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.ChildCare,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.kids_mode_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(
                            if (kidsMode) R.string.kids_mode_banner else R.string.kids_mode_desc,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = kidsMode,
                    // Turning ON is immediate; turning OFF goes through onRequestDisable, which is
                    // where the PIN prompt lives. The switch never flips itself optimistically --
                    // it reflects the stored state, so a cancelled PIN dialog leaves it on rather
                    // than showing "off" over a mode that is still active.
                    onCheckedChange = { wantOn -> if (wantOn) onEnable() else onRequestDisable() },
                )
            }
            if (kidsMode) {
                Text(
                    text = stringResource(R.string.kids_mode_subs_kept),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = stringResource(R.string.kids_mode_safety),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onManageChannels) {
                        Text(stringResource(R.string.kids_mode_manage))
                    }
                    Text(
                        text = stringResource(
                            R.string.kids_mode_manage_count,
                            activeChannelCount,
                            totalChannelCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/**
 * Asks for the parent PIN before Kids Mode is switched off.
 *
 * Shown only when a PIN actually exists -- see [SubscriptionsScreen]. Reusing the existing
 * kids-mode PIN rather than inventing a second one matters: a parent who has already set one
 * should not discover that this mode has its own, and a second secret is a second thing to forget.
 *
 * The dialog stays open on a wrong PIN and says so, rather than closing and silently doing nothing.
 */
@Composable
fun KidsPinDialog(
    error: Boolean,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kids_mode_title)) },
        text = {
            Column {
                Text(stringResource(R.string.kids_mode_pin_prompt))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { entered -> pin = entered.filter { it.isDigit() }.take(8) },
                    singleLine = true,
                    isError = error,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
                if (error) {
                    Text(
                        text = stringResource(R.string.kids_mode_pin_wrong),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSubmit(pin) }) { Text(stringResource(R.string.kids_mode_turn_off)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.kids_mode_cancel)) }
        },
    )
}

/**
 * The Kids channels management screen: every approved channel, grouped by category, each with a
 * switch.
 *
 * Reads the same [SubscriptionsViewModel] the Subscriptions page uses (a `hiltViewModel()` scoped
 * to this nav entry would be a *different* instance holding a *different* copy of the state), so a
 * channel switched off here is reflected on the feed without any cross-screen plumbing.
 *
 * There is no "add your own channel" affordance, and that is the point rather than an omission: the
 * value of this list is that every entry was verified, and a free-text channel box would quietly
 * turn a checked allowlist into whatever a child could paste into it.
 */
@Composable
fun KidsChannelsScreen(viewModel: SubscriptionsViewModel = hiltViewModel()) {
    val disabled by viewModel.kidsDisabledChannelIds.collectAsStateWithLifecycle()

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.kids_channels_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.kids_channels_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row {
                    TextButton(onClick = { viewModel.setAllKidsChannelsEnabled(true) }) {
                        Text(stringResource(R.string.kids_channels_select_all))
                    }
                    TextButton(onClick = { viewModel.setAllKidsChannelsEnabled(false) }) {
                        Text(stringResource(R.string.kids_channels_clear_all))
                    }
                }
            }
        }
        KidsCategory.entries.forEach { category ->
            val inCategory = KIDS_CHANNEL_CATALOG.filter { it.category == category }
            if (inCategory.isEmpty()) return@forEach
            item(key = "cat_${category.name}") {
                Text(
                    text = stringResource(kidsCategoryLabelRes(category)),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                )
            }
            items(inCategory, key = { it.id }) { channel ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = channel.channelId !in disabled,
                        onCheckedChange = { on -> viewModel.setKidsChannelEnabled(channel.channelId, on) },
                    )
                }
            }
        }
    }
}

/**
 * The approved-channel strip shown in place of the subscribed-avatar row while Kids Mode is on.
 *
 * Names rather than avatars, because the catalogue deliberately ships **no avatar URLs**: an avatar
 * would mean bundling 37 images or fetching 37 remote ones on every open of the page, and the row's
 * job here is to answer "whose videos am I seeing?", which the name already does. (The real
 * subscriptions row keeps its avatars -- those come from channels the user actually visited.)
 */
@Composable
fun KidsChannelRow(
    channels: List<KidsChannel>,
    onChannelClick: (String) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(channels, key = { it.id }) { channel ->
            androidx.compose.material3.AssistChip(
                onClick = { onChannelClick(channel.channelId) },
                label = {
                    Text(
                        text = channel.name,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}
