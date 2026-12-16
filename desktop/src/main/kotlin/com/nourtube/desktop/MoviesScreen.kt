package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.common.AppError

/** Movies (Xtream VOD): browse a category, search, and play a movie full-screen. */
@Composable
fun MoviesScreen(state: NourTubeState, vlcAvailable: Boolean) {
    val creds = state.credentials
    if (creds == null) {
        SignInNotice("movies")
        return
    }
    var categories by remember { mutableStateOf<List<IptvCategory>>(emptyList()) }
    var selectedCat by remember { mutableStateOf<IptvCategory?>(null) }
    var movies by remember { mutableStateOf<List<IptvMovie>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var failure by remember { mutableStateOf<AppError?>(null) }

    LaunchedEffect(creds) {
        loading = true
        val result = XtreamClient.vodCategories(creds)
        failure = result.errorOrNull()
        categories = result.valueOrNull().orEmpty()
        selectedCat = categories.firstOrNull()
        loading = false
    }
    LaunchedEffect(selectedCat) {
        val cat = selectedCat ?: return@LaunchedEffect
        loading = true
        val result = XtreamClient.vodStreams(creds, cat.id)
        failure = result.errorOrNull()
        movies = result.valueOrNull().orEmpty()
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Text("Movies", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 12.dp))
            failure?.let { FailureNote(it) }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            ) {
                CategoryDropdown(categories, selectedCat) { selectedCat = it }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    modifier = Modifier.weight(1f), placeholder = { Text("Search movies") },
                )
            }
            if (loading) {
                Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            } else {
                val shown = if (query.isBlank()) movies
                    else movies.filter { it.name.contains(query.trim(), ignoreCase = true) }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 150.dp),
                    contentPadding = PaddingValues(4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shown, key = { it.streamId }) { m ->
                        MediaCard(m.name, m.poster) {
                            playing = XtreamClient.movieUrl(creds, m.streamId, m.ext) to m.name
                        }
                    }
                }
            }
        }
        playing?.let { (url, title) ->
            PlayerOverlay(url, title, vlcAvailable) { playing = null }
        }
    }
}
