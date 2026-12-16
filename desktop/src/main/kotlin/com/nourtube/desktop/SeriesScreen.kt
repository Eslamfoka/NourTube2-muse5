package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.common.AppError

/** Series (Xtream): browse → pick a series → pick an episode → play. */
@Composable
fun SeriesScreen(state: NourTubeState, vlcAvailable: Boolean) {
    val creds = state.credentials
    if (creds == null) {
        SignInNotice("series")
        return
    }
    var categories by remember { mutableStateOf<List<IptvCategory>>(emptyList()) }
    var selectedCat by remember { mutableStateOf<IptvCategory?>(null) }
    var seriesList by remember { mutableStateOf<List<IptvSeries>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var openSeries by remember { mutableStateOf<IptvSeries?>(null) }
    var episodes by remember { mutableStateOf<List<IptvEpisode>>(emptyList()) }
    var loadingEpisodes by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<Pair<String, String>?>(null) }

    var failure by remember { mutableStateOf<AppError?>(null) }

    LaunchedEffect(creds) {
        loading = true
        val result = XtreamClient.seriesCategories(creds)
        failure = result.errorOrNull()
        categories = result.valueOrNull().orEmpty()
        selectedCat = categories.firstOrNull()
        loading = false
    }
    LaunchedEffect(selectedCat) {
        val cat = selectedCat ?: return@LaunchedEffect
        loading = true
        val result = XtreamClient.seriesList(creds, cat.id)
        failure = result.errorOrNull()
        seriesList = result.valueOrNull().orEmpty()
        loading = false
    }
    LaunchedEffect(openSeries) {
        val s = openSeries ?: return@LaunchedEffect
        loadingEpisodes = true
        val result = XtreamClient.seriesEpisodes(creds, s.seriesId)
        failure = result.errorOrNull()
        episodes = result.valueOrNull().orEmpty()
        loadingEpisodes = false
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Text("Series", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 12.dp))
            failure?.let { FailureNote(it) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            ) {
                CategoryDropdown(categories, selectedCat) { selectedCat = it }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.weight(1f), placeholder = { Text("Search series") },
                )
            }
            if (loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            } else {
                val shown = if (query.isBlank()) seriesList
                    else seriesList.filter { it.name.contains(query.trim(), ignoreCase = true) }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    contentPadding = PaddingValues(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    gridItems(shown, key = { it.seriesId }) { s ->
                        MediaCard(s.name, s.cover) { openSeries = s }
                    }
                }
            }
        }

        // Episode picker for the opened series.
        val current = openSeries
        if (current != null && playing == null) {
            EpisodePicker(
                seriesName = current.name,
                episodes = episodes,
                loading = loadingEpisodes,
                onEpisode = { ep -> playing = XtreamClient.episodeUrl(creds, ep.id, ep.ext) to "${current.name} · ${ep.title}" },
                onClose = { openSeries = null },
            )
        }
        playing?.let { (url, title) ->
            PlayerOverlay(url, title, vlcAvailable) { playing = null; openSeries = null }
        }
    }
}

@Composable
private fun EpisodePicker(
    seriesName: String,
    episodes: List<IptvEpisode>,
    loading: Boolean,
    onEpisode: (IptvEpisode) -> Unit,
    onClose: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Surface(color = NourColors.Surface, modifier = Modifier.width(520.dp).fillMaxHeight(0.85f)) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text(seriesName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                }
                when {
                    loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    episodes.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Text("No episodes found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(episodes, key = { it.id }) { ep ->
                            Text(
                                "S${ep.season} · ${ep.title}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().clickable { onEpisode(ep) }.padding(vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
