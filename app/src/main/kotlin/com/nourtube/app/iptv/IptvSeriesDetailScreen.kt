package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.feature.downloads.DownloadStatus
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * Nova-style series detail (redesign T9, reference screenshots 1-3): hero (poster + stars +
 * Directed By / Release Date / Genre / Plot + heart), "Play - S1:E1" + Season dropdown, then
 * Episodes/Cast tabs. Episodes are Nova cards: thumbnail + code/title + stars + duration chip +
 * Download button.
 */
@Composable
fun IptvSeriesDetailScreen(
    onBack: () -> Unit,
    onPlayEpisode: (episodeId: String, ext: String, title: String, season: String) -> Unit,
) {
    val vm: IptvSeriesDetailViewModel = hiltViewModel()
    val detailState by vm.detailState.collectAsStateWithLifecycle()
    val selectedSeason by vm.selectedSeasonNumber.collectAsStateWithLifecycle()
    val downloadStatusByEpisodeId by vm.episodeDownloadStatusByEpisodeId.collectAsStateWithLifecycle()
    val pausedEpisodeIds by vm.pausedEpisodeIds.collectAsStateWithLifecycle()
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val episodeProgress by vm.episodeProgress.collectAsStateWithLifecycle()
    val episodePositions by vm.episodePositions.collectAsStateWithLifecycle()
    val finishedEpisodeIds by vm.finishedEpisodeIds.collectAsStateWithLifecycle()
    // T12: the Download button opens the Full/Part chooser for this episode.
    var downloadSheetEpisode by remember { mutableStateOf<IptvEpisode?>(null) }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            IptvDetailHeader(title = vm.seriesName, onBack = onBack)

            when (val state = detailState) {
                SeriesDetailState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
                is SeriesDetailState.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.message, color = IptvPalette.TextPrimary)
                }
                is SeriesDetailState.Content -> {
                    val info = state.info
                    val season = selectedSeason
                    val episodes = info.episodesBySeason[season].orEmpty()
                    // Round 29 (owner request): the last episode he watched (newest saved
                    // position, this season) pins to the TOP with its progress bar; the remaining
                    // episodes keep the portal's order below it. The next thing to watch — that
                    // pinned episode while it's still partial, else the first episode with no
                    // position and no finished mark — gets the gold next-up ring.
                    val lastWatchedId = episodePositions.values
                        .filter { p -> episodes.any { it.id == p.contentId } }
                        .maxByOrNull { it.updatedAt }
                        ?.contentId
                    // Round 32 (owner feedback on 1032): the list ALWAYS stays in natural order
                    // (E01, E02, ...); watching an episode never moves it. Watched / partial / next-up
                    // are shown as marks on the row only.
                    val orderedEpisodes = episodes.sortedBy { it.episodeNum }
                    // The hero poster is the resume button: the last-watched episode (its saved
                    // position resumes it), or the first episode when nothing was watched yet.
                    val resumeEpisode = episodes.firstOrNull { it.id == lastWatchedId }
                        ?: episodes.minByOrNull { it.episodeNum }
                    val nextUpId = lastWatchedId ?: episodes.firstOrNull { ep ->
                        ep.id !in finishedEpisodeIds && episodePositions[ep.id] == null
                    }?.id
                    var selectedTab by rememberSaveable { mutableStateOf(0) }

                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            IptvDetailHero(
                                posterUrl = vm.coverUrl.ifBlank { null },
                                details = info.details,
                                isFavorite = isFavorite,
                                onToggleFavorite = vm::toggleFavorite,
                                onPosterClick = resumeEpisode?.let { ep ->
                                    {
                                        onPlayEpisode(
                                            ep.id,
                                            ep.containerExtension,
                                            episodeDisplayTitle(vm.seriesName, season.orEmpty(), ep),
                                            season.orEmpty(),
                                        )
                                    }
                                },
                            )
                        }
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                val firstEpisode = episodes.minByOrNull { it.episodeNum }
                                if (firstEpisode != null) {
                                    IptvPrimaryButton(
                                        text = stringResource(
                                            R.string.iptv_detail_play_episode,
                                            season.toString(),
                                            firstEpisode.episodeNum.toString(),
                                        ),
                                        onClick = {
                                            onPlayEpisode(
                                                firstEpisode.id,
                                                firstEpisode.containerExtension,
                                                episodeDisplayTitle(vm.seriesName, season.orEmpty(), firstEpisode),
                                                season.orEmpty(),
                                            )
                                        },
                                    )
                                    val qContext = androidx.compose.ui.platform.LocalContext.current
                                    val qStore = remember { IptvQueueStore(qContext) }
                                    var qed by remember(firstEpisode.id) { mutableStateOf(qStore.contains("series", firstEpisode.id)) }
                                    androidx.compose.material3.TextButton(
                                        onClick = {
                                            qStore.add(
                                                IptvQueueItem(
                                                    kind = "series",
                                                    id = firstEpisode.id,
                                                    ext = firstEpisode.containerExtension,
                                                    title = episodeDisplayTitle(vm.seriesName, season.orEmpty(), firstEpisode),
                                                    seriesId = vm.seriesId,
                                                    season = season.orEmpty(),
                                                ),
                                            )
                                            qed = true
                                        },
                                        enabled = !qed,
                                    ) {
                                        Text(
                                            stringResource(if (qed) R.string.iptv_in_queue else R.string.iptv_add_to_queue),
                                            color = IptvPalette.TextPrimary,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                SeasonDropdown(
                                    seasons = info.seasons,
                                    selectedSeasonNumber = season,
                                    onSelect = vm::selectSeason,
                                )
                            }
                        }
                        item {
                            TabRow(
                                selectedTabIndex = selectedTab,
                                containerColor = Color.Transparent,
                                contentColor = IptvPalette.TextPrimary,
                                indicator = { tabPositions ->
                                    TabRowDefaults.SecondaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                                        color = IptvPalette.AccentRed,
                                    )
                                },
                            ) {
                                Tab(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    text = {
                                        Text(
                                            stringResource(R.string.iptv_detail_episodes, episodes.size),
                                            color = IptvPalette.TextPrimary,
                                        )
                                    },
                                )
                                Tab(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    text = {
                                        Text(
                                            stringResource(R.string.iptv_detail_cast),
                                            color = IptvPalette.TextPrimary,
                                        )
                                    },
                                )
                            }
                        }
                        if (selectedTab == 0) {
                            if (episodes.isEmpty()) {
                                item {
                                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            stringResource(R.string.iptv_detail_no_episodes),
                                            color = IptvPalette.TextSecondary,
                                        )
                                    }
                                }
                            } else {
                                items(orderedEpisodes, key = { it.id }) { episode ->
                                    EpisodeCard(
                                        seriesName = vm.seriesName,
                                        seasonNumber = season.orEmpty(),
                                        episode = episode,
                                        fallbackImageUrl = vm.coverUrl.ifBlank { null },
                                        rating5 = info.details?.rating5,
                                        watchedProgress = episodeProgress[episode.id],
                                        isWatched = episode.id in finishedEpisodeIds,
                                        isNextUp = episode.id == nextUpId,
                                        downloadStatus = downloadStatusByEpisodeId[episode.id],
                                        isDownloadPaused = episode.id in pausedEpisodeIds,
                                        onDownload = { downloadSheetEpisode = episode },
                                        onPauseDownload = { vm.pauseDownload(episode) },
                                        onResumeDownload = { vm.resumeDownload(episode) },
                                        onCancelDownload = { vm.cancelDownload(episode) },
                                        onClick = {
                                            onPlayEpisode(
                                                episode.id,
                                                episode.containerExtension,
                                                episodeDisplayTitle(vm.seriesName, season.orEmpty(), episode),
                                                season.orEmpty(),
                                            )
                                        },
                                    )
                                }
                            }
                        } else {
                            item {
                                Column(Modifier.padding(16.dp)) {
                                    IptvMetadataRow(stringResource(R.string.iptv_detail_cast), info.details?.cast)
                                    IptvMetadataRow(stringResource(R.string.iptv_detail_director), info.details?.director)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    downloadSheetEpisode?.let { episode ->
        IptvDownloadSheet(
            title = episodeDisplayTitle(vm.seriesName, episode.seasonNumber, episode),
            durationMs = episode.durationSecs * 1000L,
            onDismiss = { downloadSheetEpisode = null },
            onDownload = { startMs, endMs -> vm.downloadEpisode(episode, startMs, endMs) },
        )
    }
}

/** Shared Nova detail-screen header: back arrow, logo, centered content title. */
@Composable
internal fun IptvDetailHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                stringResource(R.string.action_back),
                tint = IptvPalette.TextPrimary,
            )
        }
        NourTubeLogo()
        Text(
            text = title,
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
    }
}

/** Shared Nova hero: poster + stars on the left, metadata rows on the right, heart at the end. */
@Composable
internal fun IptvDetailHero(
    posterUrl: String?,
    details: IptvContentDetails?,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    /** When set, tapping the poster runs this (series: resume the last-watched episode). */
    onPosterClick: (() -> Unit)? = null,
) {
    // Landscape: the 140dp poster plus metadata already fills the short viewport, pushing
    // Play/Download below the fold (emulator report, Dec 4 2026) — shrink the poster there so
    // the actions land on screen. Portrait keeps the full poster.
    val posterWidth =
        if (LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            84.dp
        } else {
            140.dp
        }
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .width(posterWidth)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(IptvPalette.CardWhite)
                    .then(
                        if (onPosterClick != null) {
                            Modifier.clickable(onClick = onPosterClick)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (onPosterClick != null) {
                    // A play badge so the poster reads as a button.
                    Box(
                        Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            IptvStarRating(details?.rating5)
        }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            IptvMetadataRow(stringResource(R.string.iptv_detail_directed_by), details?.director)
            IptvMetadataRow(stringResource(R.string.iptv_detail_release_date), details?.releaseDate)
            IptvMetadataRow(stringResource(R.string.iptv_detail_genre), details?.genre)
            IptvMetadataRow(stringResource(R.string.iptv_detail_plot), details?.plot, valueMaxLines = 4)
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = stringResource(
                    if (isFavorite) R.string.iptv_favorite_remove else R.string.iptv_favorite_add,
                ),
                tint = if (isFavorite) IptvPalette.AccentRed else IptvPalette.TextPrimary,
            )
        }
    }
}

/** Shared "Label: value" metadata row; value falls back to "N/A" like the Nova reference. */
@Composable
internal fun IptvMetadataRow(label: String, value: String?, valueMaxLines: Int = 2) {
    // No data from the provider: show nothing rather than a row of "N/A".
    if (value.isNullOrBlank()) return
    // Label above value. Side by side, the 110dp label column left the value ~14dp on a 360dp
    // phone (poster + heart take the rest), so "N/A" wrapped one letter per line.
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = value ?: stringResource(R.string.iptv_detail_not_available),
            color = IptvPalette.TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = valueMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SeasonDropdown(
    seasons: List<IptvSeason>,
    selectedSeasonNumber: String?,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IptvFrostedCard(onClick = { expanded = true }) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.iptv_detail_season, selectedSeasonNumber?.toString() ?: "?"),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(Icons.Filled.ArrowDropDown, null, tint = IptvPalette.TextPrimary)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            seasons.forEach { season ->
                DropdownMenuItem(
                    text = { Text(season.name) },
                    onClick = {
                        expanded = false
                        onSelect(season.seasonNumber)
                    },
                )
            }
        }
    }
}

/**
 * "S01E01 <title>" like the Nova episode list — unless the portal's title already carries an
 * SxxExx code (many do), in which case the title is shown as-is rather than doubled up.
 */
internal fun episodeDisplayTitle(seriesName: String, seasonNumber: String, episode: IptvEpisode): String {
    if (Regex("""S\d+\s*E\d+""", RegexOption.IGNORE_CASE).containsMatchIn(episode.title)) return episode.title
    val season = seasonNumber.toIntOrNull() ?: 1
    val code = "S%02dE%02d".format(season, episode.episodeNum)
    return if (episode.title.isBlank()) "$code $seriesName" else "$code ${episode.title}"
}

@Composable
private fun EpisodeCard(
    seriesName: String,
    seasonNumber: String,
    episode: IptvEpisode,
    fallbackImageUrl: String?,
    rating5: Float?,
    watchedProgress: Float?,
    isWatched: Boolean = false,
    isNextUp: Boolean = false,
    downloadStatus: DownloadStatus?,
    isDownloadPaused: Boolean,
    onDownload: () -> Unit,
    onPauseDownload: () -> Unit,
    onResumeDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(120.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(IptvPalette.CardWhite)
                // Gold ring on the next episode to watch (Round 29).
                .then(
                    if (isNextUp) {
                        Modifier.border(2.dp, Color(0xFFFFC107), RoundedCornerShape(10.dp))
                    } else {
                        Modifier
                    },
                ),
        ) {
            AsyncImage(
                model = episode.imageUrl ?: fallbackImageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Icon(
                imageVector = Icons.Filled.PlayCircle,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.Center).size(32.dp),
            )
            // Watched-to-the-end mark (Round 29; IptvPositionStore.finishedKeys).
            if (isWatched) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFFFFC107),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .size(20.dp)
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                )
            }
            // Round 11: a yellow "watched" progress bar along the bottom of the thumbnail, like
            // Nova — only when this episode has a saved position (see IptvPositionStore).
            if (watchedProgress != null && watchedProgress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color.Black.copy(alpha = 0.4f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(watchedProgress)
                            .height(4.dp)
                            .background(Color(0xFFFFC107)),
                    )
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = episodeDisplayTitle(seriesName, seasonNumber, episode),
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            IptvStarRating(rating5)
            val duration = formatDurationShort(episode.durationSecs)
            if (duration.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                IptvFrostedCard {
                    Text(
                        text = duration,
                        color = IptvPalette.TextPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        when {
            // Round 32: the Download Manager's controls on the row -- pause / resume / cancel.
            isDownloadPaused -> Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = onResumeDownload) {
                    Icon(
                        androidx.compose.material.icons.Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.action_resume),
                        tint = IptvPalette.AccentRed,
                    )
                }
                androidx.compose.material3.IconButton(onClick = onCancelDownload) {
                    Icon(
                        androidx.compose.material.icons.Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = IptvPalette.TextPrimary,
                    )
                }
            }
            downloadStatus is DownloadStatus.Running || downloadStatus == DownloadStatus.Queued ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val fraction = (downloadStatus as? DownloadStatus.Running)?.fractionComplete
                    if (fraction != null) {
                        Text(
                            text = "${(fraction * 100).toInt()}%",
                            color = IptvPalette.TextPrimary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = IptvPalette.AccentRed,
                        )
                    }
                    androidx.compose.material3.IconButton(onClick = onPauseDownload) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.Pause,
                            contentDescription = stringResource(R.string.action_pause),
                            tint = IptvPalette.TextPrimary,
                        )
                    }
                    androidx.compose.material3.IconButton(onClick = onCancelDownload) {
                        Icon(
                            androidx.compose.material.icons.Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_cancel),
                            tint = IptvPalette.TextPrimary,
                        )
                    }
                }
            downloadStatus == DownloadStatus.Succeeded ->
                Icon(
                    Icons.Filled.DownloadDone,
                    stringResource(R.string.iptv_detail_downloaded),
                    tint = IptvPalette.AccentRed,
                )
            // Round 32: same icon-style Download action as the YouTube-style player page's action
            // row (outlined icon, opens the Full/Part chooser) instead of the old red text button.
            else -> androidx.compose.material3.IconButton(onClick = onDownload) {
                Icon(
                    androidx.compose.material.icons.Icons.Outlined.Download,
                    contentDescription = stringResource(
                        if (downloadStatus is DownloadStatus.Failed) {
                            R.string.action_retry
                        } else {
                            R.string.iptv_detail_download
                        },
                    ),
                    tint = if (downloadStatus is DownloadStatus.Failed) IptvPalette.AccentRed else IptvPalette.TextPrimary,
                )
            }
        }
    }
}
