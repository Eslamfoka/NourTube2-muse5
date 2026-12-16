package com.nourtube.app.iptv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.common.cleanProviderName
import com.nourtube.app.R

/**
 * The Nova-style two-pane category browser (redesign T7, reference screenshots 5-7): a black left
 * sidebar (logo, "Search in categories", special buckets + portal categories with counts, selected
 * row highlighted red) and a gradient right pane with the selected row's grid. On narrow/portrait
 * screens the two panes become a two-step flow (categories full-screen -> grid full-screen) instead
 * of cramming both side by side.
 */
@Composable
fun IptvBrowseScreen(
    // When a divisions tile opened this screen with a preselected category, the phone's two-step
    // flow starts on that category's grid instead of the category wall.
    initialShowGrid: Boolean = false,
    onBack: () -> Unit,
    // Round 12: hands back the whole channel (not just streamId/title) so the live section can
    // route a tap to the Nova list+preview layout with the channel's own category preselected.
    onPlayChannel: (channel: IptvChannel) -> Unit,
    onOpenMovie: (movie: IptvMovie) -> Unit,
    onOpenSeries: (series: IptvSeries) -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
) {
    val vm: IptvBrowseViewModel = hiltViewModel()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val sidebarQuery by vm.sidebarQuery.collectAsStateWithLifecycle()
    val gridQuery by vm.gridQuery.collectAsStateWithLifecycle()
    val favoriteChannelIds by vm.favoriteChannelIds.collectAsStateWithLifecycle()
    val favoriteMovieIds by vm.favoriteMovieIds.collectAsStateWithLifecycle()
    val favoriteSeriesIds by vm.favoriteSeriesIds.collectAsStateWithLifecycle()
    // Round 13: gold continue-watching bars on movie posters (same store the player resumes from).
    val positions by vm.positions.collectAsStateWithLifecycle()
    val movieProgress = remember(positions) {
        positions.filter { it.kind == "movie" && it.durationMs > 0 }
            .associate { it.contentId to (it.positionMs.toFloat() / it.durationMs.toFloat()).coerceIn(0f, 1f) }
    }

    fun playChannel(channel: IptvChannel) {
        vm.recordChannelPlayed(channel)
        onPlayChannel(channel)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp
        if (isWide) {
            Row(Modifier.fillMaxSize()) {
                SidebarPane(
                    state = state,
                    sidebarQuery = sidebarQuery,
                    onSidebarQuery = vm::setSidebarQuery,
                    onSelectRow = vm::selectRow,
                    onBack = onBack,
                    modifier = Modifier.width(300.dp).fillMaxHeight(),
                )
                GridPane(
                    vm = vm,
                    state = state,
                    gridQuery = gridQuery,
                    favoriteChannelIds = favoriteChannelIds,
                    favoriteMovieIds = favoriteMovieIds,
                    favoriteSeriesIds = favoriteSeriesIds,
                    movieProgress = movieProgress,
                    onPlayChannel = ::playChannel,
                    onOpenMovie = onOpenMovie,
                    onOpenSeries = onOpenSeries,
                    onPlayCatchup = onPlayCatchup,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        } else {
            var showGrid by rememberSaveable { mutableStateOf(initialShowGrid) }
            // When the screen opened ON the grid (initialShowGrid, e.g. Movies from a division
            // tile), the sidebar page underneath is a second, different category picker - showing
            // it on Back stacked two pickers (divisions page + this sidebar page) and the owner
            // had to press Back ~5 times to leave Movies/Series. Only unwind to the sidebar when
            // the grid was opened FROM it; a grid opened from divisions backs straight out.
            BackHandler(enabled = showGrid && !initialShowGrid) { showGrid = false }
            if (showGrid) {
                GridPane(
                    vm = vm,
                    state = state,
                    gridQuery = gridQuery,
                    favoriteChannelIds = favoriteChannelIds,
                    favoriteMovieIds = favoriteMovieIds,
                    favoriteSeriesIds = favoriteSeriesIds,
                    movieProgress = movieProgress,
                    onPlayChannel = ::playChannel,
                    onOpenMovie = onOpenMovie,
                    onOpenSeries = onOpenSeries,
                    onPlayCatchup = onPlayCatchup,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                SidebarPane(
                    state = state,
                    sidebarQuery = sidebarQuery,
                    onSidebarQuery = vm::setSidebarQuery,
                    onSelectRow = { rowId ->
                        vm.selectRow(rowId)
                        showGrid = true
                    },
                    onBack = onBack,
                    modifier = Modifier.fillMaxSize(),
                    // Round 14: full-screen category step becomes a wall of "screening-room doors".
                    doorGrid = true,
                )
            }
        }
    }
}

@Composable
private fun SidebarPane(
    state: BrowseUiState,
    sidebarQuery: String,
    onSidebarQuery: (String) -> Unit,
    onSelectRow: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    doorGrid: Boolean = false,
) {
    Column(modifier.background(IptvPalette.SidebarBlack)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    stringResource(R.string.action_back),
                    tint = IptvPalette.TextPrimary,
                )
            }
            NourTubeLogo()
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.Close, stringResource(R.string.action_close), tint = IptvPalette.TextPrimary)
            }
        }

        OutlinedTextField(
            value = sidebarQuery,
            onValueChange = onSidebarQuery,
            placeholder = {
                Text(stringResource(R.string.iptv_search_in_categories), color = IptvPalette.TextSecondary)
            },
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

        when (state) {
            is BrowseUiState.Content -> {
                // Round 13: label where the special buckets end and the portal categories begin.
                val firstPortalIndex = state.rows.indexOfFirst { !it.id.startsWith("__") }
                if (doorGrid) {
                    // Round 14 "screening-room doors": the phone's full-screen category step is a
                    // 2-column wall of icon door-tiles instead of a text list.
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        state.rows.forEachIndexed { index, row ->
                            if (index == firstPortalIndex) {
                                item(key = "__categories_header__", span = { GridItemSpan(maxLineSpan) }) {
                                    IptvMarqueeHeader(
                                        stringResource(R.string.iptv_categories_header),
                                        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                    )
                                }
                            }
                            item(key = row.id) {
                                CategoryDoorTile(
                                    row = row,
                                    selected = row.id == state.selectedRowId,
                                    onClick = { onSelectRow(row.id) },
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(state.rows, key = { _, row -> row.id }) { index, row ->
                            if (index == firstPortalIndex) {
                                IptvMarqueeHeader(
                                    stringResource(R.string.iptv_categories_header),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                            val selected = row.id == state.selectedRowId
                            val visual = categoryVisual(row.id, row.name)
                            // Rounded selection pill; Round 14 adds the tinted icon medallion.
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .then(
                                        if (selected) {
                                            Modifier.background(
                                                Brush.horizontalGradient(
                                                    listOf(IptvPalette.AccentRed, IptvPalette.AccentDeep),
                                                ),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable { onSelectRow(row.id) }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) Color.Black.copy(alpha = 0.25f)
                                            else visual.tint.copy(alpha = 0.20f),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = visual.icon,
                                        contentDescription = null,
                                        tint = if (selected) IptvPalette.TextPrimary else visual.tint,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    // OUR bucket label translated; a portal category's own name
                                    // rendered exactly as the portal sent it.
                                    text = iptvSidebarRowLabel(row),
                                    color = IptvPalette.TextPrimary,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (selected) Color.Black.copy(alpha = 0.25f) else IptvPalette.CardWhite,
                                        )
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = row.count.toString(),
                                        color = if (selected) IptvPalette.TextPrimary else IptvPalette.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state is BrowseUiState.Loading) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
            }
        }
    }
}

/**
 * One "screening-room door" (Round 14): a frosted tile with a glowing tinted icon medallion, the
 * category name, and a count chip. The selected door glows red like the lit door of the hall
 * you're already in.
 */
@Composable
private fun CategoryDoorTile(
    row: IptvSidebarRow,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val visual = categoryVisual(row.id, row.name)
    val rowTitleForPic = iptvSidebarRowLabel(row)
    val isSpecialRow = row.id.startsWith("__")
    // A real poster gets a bigger medallion than a small line icon.
    val bigPic = !isSpecialRow && row.coverUrl != null && (countryFlagEmoji(rowTitleForPic) ?: "\uD83C\uDF0D") == "\uD83C\uDF0D" && brandLogoUrl(rowTitleForPic) == null
    IptvFrostedCard(onClick = onClick, modifier = Modifier.height(210.dp)) {
        if (selected) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                IptvPalette.AccentRed.copy(alpha = 0.30f),
                                IptvPalette.AccentDeep.copy(alpha = 0.16f),
                            ),
                        ),
                    ),
            )
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (bigPic) Arrangement.Top else Arrangement.Center,
        ) {
            if (bigPic) {
                // Owner feedback (Dec 3): a real poster deserves the tile, not a 108dp medallion.
                // It takes every spare bit of space; the title keeps its own strip below.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (selected) IptvPalette.AccentRed else visual.tint.copy(alpha = 0.22f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    TileMedallionContent(
                        visual = visual,
                        iconSize = 56,
                        logoUrl = null,
                        flag = null,
                        posterUrl = row.coverUrl,
                        yearLabel = tileBadgeText(rowTitleForPic),
                        grayscale = isClassicGroup(rowTitleForPic),
                    )
                }
            } else {
            Box(contentAlignment = Alignment.Center) {
                // Soft glow ring behind the medallion — the door's little marquee light.
                Box(
                    Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(visual.tint.copy(alpha = 0.12f)),
                )
                Box(
                    modifier = Modifier
                        .size(108.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (selected) IptvPalette.AccentRed else visual.tint.copy(alpha = 0.22f),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    val rowTitle = iptvSidebarRowLabel(row)
                    val flag = if (row.id.startsWith("__")) null else countryFlagEmoji(rowTitle)
                    TileMedallionContent(
                        visual = visual,
                        iconSize = 56,
                        // Movies/Series: the group's own poster beats the generic Arabic/sports pictures.
                        logoUrl = if (row.id.startsWith("__") || (flag != null && flag != "\uD83C\uDF0D")) null
                        else brandLogoUrl(rowTitle)?.takeUnless { row.coverUrl != null && (it.endsWith("arabic-palestine.png") || it.endsWith("sports-ball.png") || it.endsWith("status.png")) },
                        flag = flag,
                        posterUrl = if (row.id.startsWith("__") && row.id != SPECIAL_RECENT) null else row.coverUrl,
                        yearLabel = tileBadgeText(rowTitle),
                        grayscale = isClassicGroup(rowTitle),
                    )
                }
            }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = iptvSidebarRowLabel(row),
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(IptvPalette.AccentRed.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = row.count.toString(),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun GridPane(
    vm: IptvBrowseViewModel,
    state: BrowseUiState,
    gridQuery: String,
    favoriteChannelIds: Set<String>,
    favoriteMovieIds: Set<String>,
    favoriteSeriesIds: Set<String>,
    movieProgress: Map<String, Float>,
    onPlayChannel: (IptvChannel) -> Unit,
    onOpenMovie: (IptvMovie) -> Unit,
    onOpenSeries: (IptvSeries) -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    IptvGradientBackground(modifier) {
        Column(Modifier.fillMaxSize()) {
            var showGridSearch by rememberSaveable { mutableStateOf(false) }
            var overflowExpanded by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val selectedRow = (state as? BrowseUiState.Content)
                    ?.let { content -> content.rows.firstOrNull { it.id == content.selectedRowId } }
                // Round 14: the category title becomes a gold marquee header — the hall's sign.
                IptvMarqueeHeader(
                    // The row's own name: OUR translated bucket label for a special row, the
                    // portal's untouched category name for a portal row (see IptvLabels).
                    text = selectedRow?.let { iptvSidebarRowLabel(it) } ?: "",
                    modifier = Modifier.weight(1f).padding(start = 48.dp),
                )
                // The item count rides as a small chip next to the title instead of inside the
                // marquee string ("name · 3"): the count can never wrap or ellipsize away.
                selectedRow?.let {
                    Text(
                        text = it.count.toString(),
                        color = IptvPalette.AccentGold,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .border(1.dp, IptvPalette.AccentGold.copy(alpha = 0.6f), CircleShape)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                IconButton(onClick = { showGridSearch = !showGridSearch }) {
                    Icon(
                        Icons.Filled.Search,
                        stringResource(R.string.iptv_search_this_category),
                        tint = IptvPalette.TextPrimary,
                    )
                }
                Box {
                    IconButton(onClick = { overflowExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, stringResource(R.string.action_more), tint = IptvPalette.TextPrimary)
                    }
                    DropdownMenu(expanded = overflowExpanded, onDismissRequest = { overflowExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_refresh)) },
                            onClick = {
                                overflowExpanded = false
                                vm.refresh()
                            },
                        )
                    }
                }
            }

            if (showGridSearch) {
                OutlinedTextField(
                    value = gridQuery,
                    onValueChange = vm::setGridQuery,
                    placeholder = { Text(stringResource(R.string.action_search), color = IptvPalette.TextSecondary) },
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
            }

            when (state) {
                is BrowseUiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
                is BrowseUiState.Error -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.message, color = IptvPalette.TextPrimary)
                    Spacer(Modifier.height(12.dp))
                    IptvPrimaryButton(stringResource(R.string.action_retry), onClick = vm::retry)
                }
                is BrowseUiState.Content -> {
                    val isEmpty = state.channels.isEmpty() && state.movies.isEmpty() && state.series.isEmpty()
                    if (isEmpty) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.iptv_nothing_here_yet), color = IptvPalette.TextSecondary)
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 110.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.channels, key = { "ch-${it.streamId}" }) { channel ->
                                // The channel NAME is the portal's; only the "(catch-up)" suffix
                                // around it is ours, so only that half is translated.
                                val catchupTitle =
                                    stringResource(R.string.iptv_catchup_suffix, channel.name)
                                LiveTile(
                                    channel = channel,
                                    isFavorite = channel.streamId in favoriteChannelIds,
                                    onClick = { onPlayChannel(channel) },
                                    onToggleFavorite = { vm.toggleChannelFavorite(channel) },
                                    onPlayCatchup = { start, duration ->
                                        onPlayCatchup(
                                            channel.streamId,
                                            start,
                                            duration,
                                            catchupTitle,
                                        )
                                    },
                                )
                            }
                            items(state.movies, key = { "mv-${it.streamId}" }) { movie ->
                                PosterCard(
                                    name = movie.name,
                                    posterUrl = movie.iconUrl,
                                    isFavorite = movie.streamId in favoriteMovieIds,
                                    onClick = { onOpenMovie(movie) },
                                    onToggleFavorite = { vm.toggleMovieFavorite(movie.streamId) },
                                    watchedProgress = movieProgress[movie.streamId],
                                )
                            }
                            items(state.series, key = { "sr-${it.seriesId}" }) { series ->
                                PosterCard(
                                    name = series.name,
                                    posterUrl = series.coverUrl,
                                    isFavorite = series.seriesId in favoriteSeriesIds,
                                    onClick = { onOpenSeries(series) },
                                    onToggleFavorite = { vm.toggleSeriesFavorite(series.seriesId) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A live channel tile: frosted card, centered logo, name bar, star toggle + optional catch-up menu. */
@Composable
private fun LiveTile(
    channel: IptvChannel,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayCatchup: (startUnixSeconds: Long, durationMinutes: Int) -> Unit,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.aspectRatio(16f / 10f)) {
        AsyncImage(
            model = channel.iconUrl,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(8.dp),
        )
        // Round 13: "● LIVE" chip — instantly reads as a live channel tile.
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
        Row(modifier = Modifier.align(Alignment.TopEnd)) {
            if (channel.tvArchive && channel.tvArchiveDurationDays > 0) {
                var catchupExpanded by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { catchupExpanded = true }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Filled.History,
                            contentDescription = stringResource(R.string.iptv_catchup_watch_earlier),
                            tint = IptvPalette.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    CatchupPresetMenu(
                        expanded = catchupExpanded,
                        retentionDays = channel.tvArchiveDurationDays,
                        onDismiss = { catchupExpanded = false },
                        onPick = onPlayCatchup,
                    )
                }
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.iptv_favorite_remove else R.string.iptv_favorite_add,
                    ),
                    tint = if (isFavorite) IptvPalette.AccentRed else IptvPalette.TextSecondary,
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
                // Provider channel names carry quality tags; show the clean name (raw name is
                // still stored and used for matching).
                text = cleanProviderName(channel.name),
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

/**
 * A movie/series poster card (Round 13 design pass): 2:3 poster under a bottom fade scrim (no more
 * hard black bar), heart in a readable dark chip, and a gold watched-progress line when the user
 * has partly watched it.
 */
@Composable
private fun PosterCard(
    name: String,
    posterUrl: String?,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    watchedProgress: Float? = null,
) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.aspectRatio(2f / 3f)) {
        AsyncImage(
            model = posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)),
        )
        // Bottom fade scrim: the title floats over the poster's lower third.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))),
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            Text(
                text = name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        // Heart in a dark chip so it stays readable on bright posters.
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
        // Continue-watching progress (movies with a saved position), same gold as episode cards.
        if (watchedProgress != null && watchedProgress > 0f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.Black.copy(alpha = 0.4f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(watchedProgress.coerceIn(0f, 1f))
                        .height(4.dp)
                        .background(IptvPalette.AccentGold),
                )
            }
        }
    }
}
