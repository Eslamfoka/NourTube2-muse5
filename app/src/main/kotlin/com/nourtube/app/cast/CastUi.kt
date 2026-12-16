package com.nourtube.app.cast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Cast to TV, in the UI: the button, the device picker, and the bar shown while a TV is playing.
 *
 * Kept in one file because the three are a single small feature and always change together — the
 * same reason `qrtransfer`'s panes live beside their screen.
 */
@HiltViewModel
class CastViewModel @Inject constructor(
    private val discovery: DlnaDiscovery,
    private val chromecast: ChromecastController,
    val session: CastSession,
) : ViewModel() {

    /**
     * Whether this phone can use Chromecast at all.
     *
     * False on the owner's Huawei (no Play Services) and true on an ordinary Android phone — which
     * is exactly why both protocols ship: DLNA reaches smart TVs everywhere, Chromecast reaches
     * dongles that do not speak DLNA. The picker shows whichever the phone in hand can reach.
     */
    val isChromecastAvailable: Boolean get() = chromecast.isAvailable()

    /** Casts to an already-connected Chromecast session; false when the user has not picked one. */
    fun castToChromecast(url: String, title: String): Boolean =
        chromecast.playOnConnectedSession(url, title)

    fun connectedChromecastName(): String? = chromecast.connectedDeviceName()

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    /** A no-op while a search is already running, so repeated taps cannot stack multicast bursts. */
    fun search() {
        if (_isSearching.value) return
        _isSearching.value = true
        viewModelScope.launch {
            try {
                _devices.value = discovery.discover()
            } finally {
                _isSearching.value = false
            }
        }
    }

    fun cast(device: CastDevice, url: String, title: String, localFile: java.io.File? = null) {
        session.startCast(device, url, title, localFile)
    }
}

/**
 * The cast button. Filled once a TV is connected, so the state is visible without opening anything.
 */
@Composable
fun CastButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: CastViewModel = hiltViewModel()
    val state by viewModel.session.state.collectAsStateWithLifecycle()
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            imageVector = if (state.isCasting) Icons.Filled.CastConnected else Icons.Filled.Cast,
            contentDescription = stringResource(
                if (state.isCasting) R.string.cast_connected else R.string.cast_to_tv,
            ),
            tint = if (state.isCasting) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * The device picker: searches on open, lists what answered, and casts on tap.
 *
 * An empty list after a search is a real and common outcome (TV asleep, phone on mobile data, TV on
 * a different band), so it gets a specific explanation rather than an empty box.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CastDeviceSheet(
    streamUrl: String,
    title: String,
    localFile: java.io.File? = null,
    onDismiss: () -> Unit,
) {
    val viewModel: CastViewModel = hiltViewModel()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val state by viewModel.session.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.search() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.cast_to_tv),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            if (state.isCasting) {
                Text(
                    stringResource(R.string.cast_playing_on, state.device?.friendlyName.orEmpty()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                TextButton(onClick = { viewModel.session.stopCast(); onDismiss() }) {
                    Text(stringResource(R.string.cast_stop))
                }
            }

            devices.forEach { device ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            viewModel.cast(device, streamUrl, title, localFile)
                            onDismiss()
                        }
                        .padding(vertical = 12.dp)
                        .semantics { contentDescription = device.friendlyName },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(Icons.Filled.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(device.friendlyName, style = MaterialTheme.typography.bodyLarge)
                }
            }

            // Chromecast, when this phone has Play Services. The SDK's own MediaRouteButton owns
            // device discovery and pairing -- reimplementing that list would be a worse copy of it,
            // so the flow is: connect with the Cast button, then send the video here.
            if (viewModel.isChromecastAvailable) {
                val connected = viewModel.connectedChromecastName()
                Text(
                    if (connected != null) {
                        stringResource(R.string.cast_chromecast_connected, connected)
                    } else {
                        stringResource(R.string.cast_chromecast_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
                if (connected != null) {
                    TextButton(onClick = {
                        viewModel.castToChromecast(streamUrl, title)
                        onDismiss()
                    }) { Text(stringResource(R.string.cast_chromecast_send)) }
                }
            }

            if (isSearching) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.cast_searching), style = MaterialTheme.typography.bodyMedium)
                }
            } else if (devices.isEmpty()) {
                Text(
                    stringResource(R.string.cast_none_found),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
                TextButton(onClick = { viewModel.search() }) { Text(stringResource(R.string.cast_search_again)) }
            }
        }
    }
}

/**
 * The bar shown while a TV is playing: what is on, where it is up to, and the transport.
 *
 * Rendered in place of the local video surface — the phone is a remote control at that point, and
 * showing a dead black player area would suggest something had gone wrong.
 */
@Composable
fun CastControlBar(modifier: Modifier = Modifier) {
    val viewModel: CastViewModel = hiltViewModel()
    val state by viewModel.session.state.collectAsStateWithLifecycle()
    if (!state.isCasting) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.CastConnected, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.cast_playing_on, state.device?.friendlyName.orEmpty()),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(state.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { if (state.isPlaying) viewModel.session.pause() else viewModel.session.resume() }) {
                    Icon(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = stringResource(if (state.isPlaying) R.string.cast_pause else R.string.cast_play),
                    )
                }
                IconButton(onClick = { viewModel.session.stopCast() }) {
                    Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.cast_stop))
                }
                Text(
                    castProgressLabel(state),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                )
            }
        }
    }
}

/** `1:23 / 3:20`, or just the elapsed time for a live stream, which has no total. */
internal fun castProgressLabel(state: CastState): String {
    val elapsed = formatClock(state.positionMs)
    val total = state.durationMs ?: return elapsed
    return "$elapsed / ${formatClock(total)}"
}

private fun formatClock(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

/**
 * The **Cast to TV** hub, opened from Services.
 *
 * It exists because the feature's only other door — a menu on a Links row — proved undiscoverable:
 * the owner could not find casting at all after it shipped, which is a design failure rather than a
 * user one. This screen answers "is this working here?" before any video is involved: it searches
 * the network, names what it found, reports the Chromecast situation honestly, and can stop a cast
 * in progress.
 *
 * It deliberately does not start a cast. A cast needs a video, and the place to choose one is the
 * list or the player — offering a device list with nothing to send would be a dead end.
 */
@Composable
fun CastScreen() {
    val viewModel: CastViewModel = hiltViewModel()
    val devices by viewModel.devices.collectAsStateWithLifecycle()
    val isSearching by viewModel.isSearching.collectAsStateWithLifecycle()
    val state by viewModel.session.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.search() }

    Column(
        modifier = Modifier.fillMaxWidth().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.cast_to_tv),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        if (state.isCasting) {
            Text(
                stringResource(R.string.cast_playing_on, state.device?.friendlyName.orEmpty()),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            TextButton(onClick = { viewModel.session.stopCast() }) {
                Text(stringResource(R.string.cast_stop))
            }
        }

        Text(stringResource(R.string.cast_how_to), style = MaterialTheme.typography.bodyMedium)

        Text(
            stringResource(R.string.cast_found_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        devices.forEach { device ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(vertical = 6.dp),
            ) {
                Icon(Icons.Filled.Tv, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(device.friendlyName, style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (isSearching) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.cast_searching), style = MaterialTheme.typography.bodyMedium)
            }
        } else if (devices.isEmpty()) {
            Text(
                stringResource(R.string.cast_none_found),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }
        TextButton(onClick = { viewModel.search() }) { Text(stringResource(R.string.cast_search_again)) }

        // Chromecast is reported honestly rather than hidden: on a phone without Play Services it can
        // never work, and saying so beats leaving the owner hunting for a button that cannot exist.
        Text(
            if (viewModel.isChromecastAvailable) {
                viewModel.connectedChromecastName()?.let {
                    stringResource(R.string.cast_chromecast_connected, it)
                } ?: stringResource(R.string.cast_chromecast_hint)
            } else {
                stringResource(R.string.cast_chromecast_unsupported)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}
