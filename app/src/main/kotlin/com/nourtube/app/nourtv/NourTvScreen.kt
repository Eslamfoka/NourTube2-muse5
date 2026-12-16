package com.nourtube.app.nourtv

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.iptv.CategoryVisual
import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.IptvFrostedCard
import com.nourtube.app.iptv.IptvGradientBackground
import com.nourtube.app.iptv.IptvMarqueeHeader
import com.nourtube.app.iptv.IptvPalette
import com.nourtube.app.iptv.IptvPrimaryButton
import com.nourtube.app.iptv.categoryVisual
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * Round 17: Nour TV in Yacine's shape — a flat bold category list under LIVE TV / LIVE EVENT tabs,
 * "Add your own playlist" so the owner can plug in a working source, and the existing IPTV player
 * behind every channel. Rendered in our cinema design language (Round 14). No login, ever.
 */
@Composable
fun NourTvScreen(
    onPlayChannel: (channel: IptvChannel) -> Unit,
    /**
     * Plays a channel from the user's own Xtream subscription, by portal stream id. The LIVE EVENT
     * tab needs this and [onPlayChannel] can't serve it: Nour TV's own channels are free m3u URLs
     * played as "direct", while a match is almost always on a subscription channel ("live").
     */
    onPlayIptvChannel: (streamId: String, name: String) -> Unit = { _, _ -> },
) {
    val vm: NourTvViewModel = hiltViewModel()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val openSectionId by vm.openSectionId.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Hoisted so both LIVE TV ("Add playlist" row) and LIVE EVENT ("add your sports playlist to
    // watch" banner) open the same dialog.
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    // NourTube2: one-time welcome, shown the first time Nour TV opens.
    val welcomePrefs = remember { context.getSharedPreferences("nt2_nourtv", android.content.Context.MODE_PRIVATE) }
    var showWelcome by remember { mutableStateOf(!welcomePrefs.getBoolean("welcome_seen", false)) }
    if (showWelcome) {
        AlertDialog(
            onDismissRequest = { welcomePrefs.edit().putBoolean("welcome_seen", true).apply(); showWelcome = false },
            title = { Text(stringResource(R.string.nourtv_welcome_title)) },
            text = { Text(stringResource(R.string.nourtv_welcome_body)) },
            confirmButton = {
                TextButton(onClick = { welcomePrefs.edit().putBoolean("welcome_seen", true).apply(); showWelcome = false }) {
                    Text(stringResource(R.string.nourtv_welcome_ok))
                }
            },
        )
    }

    // One-shot import result → Android toast.
    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.consumeToast()
        }
    }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            val sectionId = openSectionId
            if (sectionId != null) {
                OpenSectionPane(vm = vm, sectionId = sectionId, onPlayChannel = onPlayChannel)
            } else {
                NourTvTopBar(tab = tab, onSelectTab = vm::selectTab)
                when (tab) {
                    NourTvTab.LiveTv -> LiveTvList(
                        vm = vm,
                        onAddPlaylist = { showAddDialog = true },
                        onImportSubscription = vm::importFromSubscription,
                    )
                    // v1.9.6: the old "every soccer match on earth today" list is replaced by the
                    // football feature — Live / Today / Upcoming over followed competitions, with
                    // scores and a "which of MY channels is this on?" picker.
                    NourTvTab.LiveEvent -> com.nourtube.app.football.FootballMatchesScreen(
                        onOpenChannel = onPlayIptvChannel,
                        onBrowseSports = vm::openSportsFromEvent,
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddPlaylistDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, url ->
                vm.addCustomPlaylist(name, url)
                showAddDialog = false
            },
        )
    }
}

/** Yacine's top chrome: the "Nour TV" title, and LIVE TV / LIVE EVENT segmented tabs. */
@Composable
private fun NourTvTopBar(tab: NourTvTab, onSelectTab: (NourTvTab) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        IptvMarqueeHeader(
            stringResource(R.string.nourtv_title),
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NourTvTabChip(
                label = stringResource(R.string.nourtv_live_tv),
                icon = Icons.Filled.LiveTv,
                selected = tab == NourTvTab.LiveTv,
                onClick = { onSelectTab(NourTvTab.LiveTv) },
                modifier = Modifier.weight(1f),
            )
            NourTvTabChip(
                label = stringResource(R.string.nourtv_live_event),
                icon = Icons.Filled.SportsSoccer,
                selected = tab == NourTvTab.LiveEvent,
                onClick = { onSelectTab(NourTvTab.LiveEvent) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun NourTvTabChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (selected) {
                    Modifier.background(
                        Brush.horizontalGradient(listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep)),
                    )
                } else {
                    Modifier.background(IptvPalette.CardWhite)
                },
            )
            // This was MISSING: the composable took an onClick and never wired it, so neither tab
            // was ever tappable and LIVE EVENT could not be reached at all. Clipped first so the
            // ripple follows the rounded corners, and before padding so the whole chip is the
            // target rather than just the text.
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = IptvPalette.TextPrimary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
            )
        }
    }
}

/** The flat Yacine-style category list: Favorites/Recents, built-in playlists, the user's own, + Add. */
@Composable
private fun LiveTvList(
    vm: NourTvViewModel,
    onAddPlaylist: () -> Unit,
    onImportSubscription: () -> Unit,
) {
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val customSections by vm.customSections.collectAsStateWithLifecycle()

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "note") {
            Text(
                stringResource(R.string.nourtv_note),
                color = IptvPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        item(key = "import") {
            ImportSubscriptionRow(onClick = onImportSubscription)
        }
        item(key = NOUR_TV_FAVORITES_ID) {
            CategoryRow(
                name = stringResource(R.string.nourtv_favorites),
                visual = CategoryVisual(Icons.Filled.Star, IptvPalette.AccentGold),
                trailing = favorites.size.toString(),
                onClick = { vm.openSection(NOUR_TV_FAVORITES_ID) },
            )
        }
        item(key = NOUR_TV_RECENTS_ID) {
            CategoryRow(
                name = stringResource(R.string.nourtv_recently_watched),
                visual = CategoryVisual(Icons.Filled.History, Color(0xFF29B6F6)),
                trailing = recents.size.toString(),
                onClick = { vm.openSection(NOUR_TV_RECENTS_ID) },
            )
        }
        if (customSections.isNotEmpty()) {
            item(key = "my_header") {
                IptvMarqueeHeader(
                    stringResource(R.string.nourtv_my_playlists),
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            items(customSections, key = { it.id }) { section ->
                CategoryRow(
                    name = section.name,
                    visual = categoryVisual(section.id, section.name),
                    onClick = { vm.openSection(section.id) },
                    onDelete = { vm.removeCustomPlaylist(section.id) },
                )
            }
        }
        item(key = "add") {
            AddPlaylistRow(onClick = onAddPlaylist)
        }
        item(key = "channels_header") {
            IptvMarqueeHeader(
                stringResource(R.string.nourtv_channels),
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }
        items(vm.builtInSections, key = { it.id }) { section ->
            CategoryRow(
                name = section.name,
                visual = categoryVisual(section.id, section.name),
                onClick = { vm.openSection(section.id) },
            )
        }
    }
}

/** A full-width bold category button (Yacine's flat list, in our frosted cinema style). */
@Composable
private fun CategoryRow(
    name: String,
    visual: CategoryVisual,
    onClick: () -> Unit,
    trailing: String? = null,
    onDelete: (() -> Unit)? = null,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(visual.tint.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(visual.icon, null, tint = visual.tint, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailing != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(IptvPalette.CardWhite)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(trailing, color = IptvPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                Spacer(Modifier.width(6.dp))
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.nourtv_remove_playlist),
                        tint = IptvPalette.TextSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = IptvPalette.TextSecondary,
                )
            }
        }
    }
}

/** One-tap: pull the user's own paid IPTV subscription in (nv2egy) — the legit path to beIN. */
@Composable
private fun ImportSubscriptionRow(onClick: () -> Unit) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(IptvPalette.AccentGold.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.CloudDownload, null, tint = IptvPalette.AccentGold, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.nourtv_import_title),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.nourtv_import_note),
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun AddPlaylistRow(onClick: () -> Unit) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(IptvPalette.AccentRed.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Add, null, tint = IptvPalette.AccentRed, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = stringResource(R.string.nourtv_add_playlist_title),
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPlaylistDialog(onDismiss: () -> Unit, onAdd: (name: String, url: String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nourtv_add_playlist)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.nourtv_add_playlist_note),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.nourtv_name_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.nourtv_playlist_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(name, url) }, enabled = url.isNotBlank()) {
                Text(stringResource(R.string.nourtv_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.nourtv_cancel)) } },
    )
}

/** One open section: back + title + search, then the channel grid (pull-to-refresh). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenSectionPane(
    vm: NourTvViewModel,
    sectionId: String,
    onPlayChannel: (IptvChannel) -> Unit,
) {
    val channelsState by vm.channelsState.collectAsStateWithLifecycle()
    val favoriteUrls by vm.favoriteUrls.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }

    BackHandler { vm.closeSection() }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = vm::closeSection) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    stringResource(R.string.action_back),
                    tint = IptvPalette.TextPrimary,
                )
            }
            IptvMarqueeHeader(vm.sectionName(sectionId), modifier = Modifier.weight(1f).padding(end = 48.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.nourtv_search_channels), color = IptvPalette.TextSecondary) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = IptvPalette.TextSecondary) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = IptvPalette.TextPrimary,
                unfocusedTextColor = IptvPalette.TextPrimary,
                cursorColor = IptvPalette.AccentRed,
                focusedBorderColor = IptvPalette.AccentRed,
                unfocusedBorderColor = IptvPalette.CardWhite,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        )

        when (val state = channelsState) {
            is NourTvChannelsState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = IptvPalette.AccentRed)
            }
            is NourTvChannelsState.Error -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(state.message, color = IptvPalette.TextPrimary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                IptvPrimaryButton(stringResource(R.string.action_retry), onClick = vm::retry)
            }
            is NourTvChannelsState.Content -> {
                val visible = state.channels.filter {
                    query.isBlank() || it.name.contains(query.trim(), ignoreCase = true)
                }
                if (visible.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (query.isBlank()) {
                                stringResource(R.string.iptv_nothing_here_yet)
                            } else {
                                stringResource(R.string.nourtv_no_channels_match, query)
                            },
                            color = IptvPalette.TextSecondary,
                        )
                    }
                } else {
                    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = vm::refresh) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 110.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(visible, key = { it.streamId }) { channel ->
                                NourTvChannelTile(
                                    channel = channel,
                                    isFavorite = channel.streamId in favoriteUrls,
                                    onClick = {
                                        vm.recordWatched(channel)
                                        onPlayChannel(channel)
                                    },
                                    onToggleFavorite = { vm.toggleFavorite(channel) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A free live channel tile: frosted card, centered logo, ● LIVE chip, name bar, heart toggle. */
@Composable
private fun NourTvChannelTile(
    channel: IptvChannel,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.aspectRatio(16f / 10f)) {
        AsyncImage(
            model = channel.iconUrl,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(IptvPalette.AccentRed))
            Spacer(Modifier.width(4.dp))
            Text(
                stringResource(R.string.iptv_badge_live),
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.4f)),
            contentAlignment = Alignment.Center,
        ) {
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.iptv_favorite_remove else R.string.iptv_favorite_add,
                    ),
                    tint = if (isFavorite) IptvPalette.AccentRed else IptvPalette.TextPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))),
                )
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
}
