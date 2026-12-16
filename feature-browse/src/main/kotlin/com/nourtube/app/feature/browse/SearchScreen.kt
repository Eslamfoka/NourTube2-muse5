package com.nourtube.app.feature.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard
import androidx.compose.ui.res.stringResource

/**
 * TopAppBar-less search screen: a back arrow + query [TextField] row, then the results below.
 * [onVideoOptions] is a no-op from the caller until Task 10 wires the global options sheet.
 */
@Composable
fun SearchScreen(
    onBackClick: () -> Unit,
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val uiState by viewModel.results.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBackClick) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.browse_back))
            }
            TextField(
                value = query,
                onValueChange = viewModel::onQueryChange,
                placeholder = { Text(stringResource(R.string.browse_search)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        focusManager.clearFocus()
                        viewModel.search()
                    },
                ),
                // Hardware/injected ENTER never fires the IME action above (soft-keyboard only) —
                // intercept it here so it submits through the same path (emulator finding, Dec 7:
                // an unhandled ENTER fell through to the window and popped the screen).
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp)
                    .onKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        if (isEnterSubmit(
                                native.keyCode,
                                native.action == android.view.KeyEvent.ACTION_DOWN,
                            )
                        ) {
                            focusManager.clearFocus()
                            viewModel.search()
                            true
                        } else {
                            false
                        }
                    },
            )
            // Voice search: speaking a query is far quicker than typing Arabic on a phone keyboard.
            // The spoken text goes through the SAME onQueryChange/search path as typing, so
            // suggestions, history and results behave identically.
            com.nourtube.app.core.ui.voice.VoiceSearchButton(
                uiLanguage = java.util.Locale.getDefault().language,
                onResult = { spoken ->
                    viewModel.onQueryChange(spoken)
                    focusManager.clearFocus()
                    viewModel.search()
                },
            )
        }
        // Suggestion rows render only while there's a live suggestion list -- once a search has
        // been submitted (or the field is cleared), suggestions are cleared and this disappears,
        // leaving room for the results below.
        if (suggestions.isNotEmpty()) {
            Column {
                suggestions.forEach { suggestion ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                focusManager.clearFocus()
                                viewModel.onSuggestionClick(suggestion)
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Search, contentDescription = null)
                        Text(text = suggestion, modifier = Modifier.padding(start = 16.dp))
                    }
                }
            }
        } else if (uiState is SearchUiState.Idle && history.isNotEmpty()) {
            // Recent-search rows: shown on the screen's initial/idle state (nothing searched yet,
            // no live suggestions typed) so the user can re-run a past search without retyping it.
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.browse_recent_searches),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    TextButton(onClick = viewModel::clearHistory) {
                        Text(stringResource(R.string.browse_clear_all))
                    }
                }
                history.forEach { pastQuery ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                focusManager.clearFocus()
                                viewModel.onHistoryClick(pastQuery)
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.History, contentDescription = null)
                        Text(
                            text = pastQuery,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 16.dp),
                        )
                    }
                }
            }
        }
        when (val state = uiState) {
            is SearchUiState.Idle -> Unit
            is SearchUiState.Loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            is SearchUiState.Success -> LazyColumn {
                items(state.videos) { video ->
                    VideoCard(
                        video = video,
                        onClick = { onVideoClick(video.id) },
                        onLongPress = { onVideoOptions(video) },
                        onOptionsClick = { onVideoOptions(video) },
                    )
                }
            }
            is SearchUiState.Error -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(text = state.message, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
