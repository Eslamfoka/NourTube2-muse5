package com.nourtube.app.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** UI state for the dashboard: loading, then either the snapshot or a "couldn't load" message. */
sealed interface DashboardUiState {
    data object Loading : DashboardUiState
    data class Loaded(val snapshot: DashboardSnapshot) : DashboardUiState
    data object Error : DashboardUiState
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val repository: DashboardRepository,
) : ViewModel() {
    private val _state = MutableStateFlow<DashboardUiState>(DashboardUiState.Loading)
    val state: StateFlow<DashboardUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.value = DashboardUiState.Loading
            _state.value = runCatching { repository.loadSnapshot() }
                .fold({ DashboardUiState.Loaded(it) }, { DashboardUiState.Error })
        }
    }
}

/**
 * The owner's dashboard over the Shared build (personal build only). Shows how many people use the
 * shared app, who they are by chosen name, how many are active, and which channels are popular
 * across all of them — the "what's worth bundling" signal. Everything is anonymous: no name is ever
 * shown against what anyone watches.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onBack: () -> Unit,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.dash_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.dash_back))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.dash_refresh))
                    }
                },
            )
        },
    ) { padding ->
        when (val s = state) {
            DashboardUiState.Loading -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                CircularProgressIndicator()
            }
            DashboardUiState.Error -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                Text(
                    stringResource(R.string.dash_load_failed),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
            is DashboardUiState.Loaded -> DashboardContent(s.snapshot, Modifier.padding(padding))
        }
    }
}

@Composable
private fun DashboardContent(snapshot: DashboardSnapshot, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                StatTile(stringResource(R.string.dash_installs), snapshot.installCount.toString(), Modifier.weight(1f))
                StatTile(stringResource(R.string.dash_active_now), snapshot.activeUserCount.toString(), Modifier.weight(1f))
            }
        }

        item { SectionLabel(stringResource(R.string.dash_users)) }
        if (snapshot.installs.isEmpty()) {
            item { EmptyLine(stringResource(R.string.dash_no_users)) }
        }
        items(snapshot.installs, key = { it.installId }) { user ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    user.name.ifBlank { stringResource(R.string.dash_no_name) },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    relativeTime(user.lastSeenMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { SectionLabel(stringResource(R.string.dash_top_channels)) }
        if (snapshot.topChannels.isEmpty()) {
            item { EmptyLine(stringResource(R.string.dash_no_channels)) }
        }
        items(snapshot.topChannels, key = { "ch-" + it.name }) { entry -> PopularityRow(entry) }

        if (snapshot.topTopics.isNotEmpty()) {
            item { SectionLabel(stringResource(R.string.dash_trending_topics)) }
            items(snapshot.topTopics, key = { "tp-" + it.name }) { entry -> PopularityRow(entry) }
        }

        if (snapshot.feedback.isNotEmpty()) {
            item { SectionLabel(stringResource(R.string.dash_reports, snapshot.feedback.size)) }
            items(snapshot.feedback, key = { "fb-" + it.id }) { fb -> FeedbackCard(fb) }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(16.dp),
    ) {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PopularityRow(entry: PopularityEntry) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(entry.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            if (entry.count == 1L) {
                stringResource(R.string.dash_one_user)
            } else {
                stringResource(R.string.dash_users_count, entry.count.toInt())
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun FeedbackCard(fb: FeedbackEntry) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .padding(12.dp),
    ) {
        Text(fb.text, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "${fb.device}${if (fb.build.isNotBlank()) " · ${fb.build}" else ""} · ${relativeTime(fb.createdAtMs)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val bmp = androidx.compose.runtime.remember(fb.id) { decodeBase64Image(fb.imageBase64) }
        if (bmp != null) {
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.Image(
                bitmap = bmp,
                contentDescription = stringResource(R.string.dash_screenshot),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
                contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
            )
        }
    }
}

private fun decodeBase64Image(base64: String?): androidx.compose.ui.graphics.ImageBitmap? {
    if (base64.isNullOrBlank()) return null
    return runCatching {
        val bytes = android.util.Base64.decode(base64, android.util.Base64.NO_WRAP)
        val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        bitmap.asImageBitmap()
    }.getOrNull()
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
}

/** `@Composable` because the "x min ago" wording is a translated resource now. */
@Composable
private fun relativeTime(ms: Long): String {
    if (ms <= 0) return "—"
    val diff = System.currentTimeMillis() - ms
    return when {
        diff < 60_000 -> stringResource(R.string.dash_just_now)
        diff < 3_600_000 -> stringResource(R.string.dash_minutes_ago, (diff / 60_000).toInt())
        diff < 86_400_000 -> stringResource(R.string.dash_hours_ago, (diff / 3_600_000).toInt())
        diff < 7 * 86_400_000L -> stringResource(R.string.dash_days_ago, (diff / 86_400_000).toInt())
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(ms))
    }
}
