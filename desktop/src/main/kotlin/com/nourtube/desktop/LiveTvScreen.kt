package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult

/**
 * Live TV (Nour TV / IPTV). Sign in to an Xtream account, browse live categories and channels, and
 * play a channel through libVLC — the real Nour TV flow. Session, playback and favourites live in
 * [NourTubeState] so they're shared with Library and persisted between launches.
 */
@Composable
fun LiveTvScreen(state: NourTubeState, vlcAvailable: Boolean) {
    if (state.credentials == null) {
        LoginForm(vlcAvailable = vlcAvailable, onLoggedIn = state::onLoggedIn)
    } else {
        ChannelBrowser(state = state, vlcAvailable = vlcAvailable)
    }
}

@Composable
private fun LoginForm(vlcAvailable: Boolean, onLoggedIn: (IptvCredentials) -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(color = NourColors.Surface, shape = RoundedCornerShape(18.dp), tonalElevation = 2.dp) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.width(440.dp).padding(32.dp),
            ) {
                Text("Sign in to Nour TV", style = MaterialTheme.typography.headlineMedium)
        if (!vlcAvailable) {
            Text(
                "VLC isn't installed on this PC — install it from videolan.org (free) and restart, or " +
                    "channels won't play. You can still sign in and browse.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        OutlinedTextField(
            value = server, onValueChange = { server = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), placeholder = { Text("Server, e.g. http://host:port") },
        )
        OutlinedTextField(
            value = user, onValueChange = { user = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), placeholder = { Text("Username") },
        )
        OutlinedTextField(
            value = pass, onValueChange = { pass = it }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(), placeholder = { Text("Password") },
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Button(
            onClick = {
                val c = IptvCredentials(XtreamClient.normalizeServer(server), user.trim(), pass.trim())
                busy = true; error = null
                scope.launch {
                    val result = XtreamClient.login(c)
                    busy = false
                    // Only a genuine credential rejection now says so; a refused exit address, a
                    // timeout or a dead host each say what they actually were.
                    when (result) {
                        is AppResult.Success -> onLoggedIn(c)
                        is AppResult.Failure -> error = result.error.message
                    }
                }
            },
            enabled = !busy && server.isNotBlank() && user.isNotBlank() && pass.isNotBlank(),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Sign in")
                }
            }
        }
    }
}

@Composable
private fun ChannelBrowser(state: NourTubeState, vlcAvailable: Boolean) {
    val credentials = state.credentials ?: return
    var categories by remember { mutableStateOf<List<IptvCategory>>(emptyList()) }
    var selectedCat by remember { mutableStateOf<IptvCategory?>(null) }
    var channels by remember { mutableStateOf<List<IptvChannel>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    val liveController = rememberVlcController()
    var liveMsg by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<AppError?>(null) }

    LaunchedEffect(credentials) {
        loading = true
        val result = XtreamClient.liveCategories(credentials)
        failure = result.errorOrNull()
        categories = result.valueOrNull().orEmpty()
        selectedCat = categories.firstOrNull()
        loading = false
    }
    LaunchedEffect(selectedCat) {
        val cat = selectedCat ?: return@LaunchedEffect
        loading = true
        val result = XtreamClient.liveChannels(credentials, cat.id)
        failure = result.errorOrNull()
        channels = result.valueOrNull().orEmpty()
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Text("Nour TV", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            // The shared build signs in by itself (bundled account) — no sign-out, like Android.
            if (!BuildFlavor.isShared) {
                TextButton(onClick = state::logout) { Text("Sign out") }
            }
        }
        failure?.let { FailureNote(it) }
        Row(Modifier.fillMaxSize()) {
            if (!FullscreenController.active) {
            Column(Modifier.width(340.dp).fillMaxHeight()) {
                CategoryDropdown(categories, selectedCat) { selectedCat = it }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    placeholder = { Text("Search channels") },
                )
                if (loading) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator() }
                } else {
                    val shown = if (query.isBlank()) channels
                        else channels.filter { it.name.contains(query.trim(), ignoreCase = true) }
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(shown, key = { it.streamId }) { ch ->
                            ChannelRow(
                                name = ch.name,
                                playing = state.currentTitle == ch.name && state.currentUrl != null,
                                favorite = state.isFavorite(ch.streamId),
                                onPlay = { state.play(ch.streamId, ch.name) },
                                onToggleFavorite = { state.toggleFavorite(ch.streamId, ch.name) },
                            )
                        }
                    }
                }
            }
            } // end if (!fullscreen) — hide the channel list in fullscreen
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = if (FullscreenController.active) 0.dp else 12.dp)) {
                val url = state.currentUrl
                if (url != null && vlcAvailable) {
                    Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                        VlcVideo(url, Modifier.fillMaxSize(), liveController)
                    }
                    liveMsg?.let {
                        Text(
                            it, color = Color.White, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.7f)).padding(4.dp),
                        )
                    }
                    // ⏮/⏭ walk the channel list you're looking at, matching the phone's
                    // prev/next-channel behaviour (v1.9.5). Dimmed at either end of the list.
                    val playable = if (query.isBlank()) channels
                        else channels.filter { it.name.contains(query.trim(), ignoreCase = true) }
                    val currentIndex = playable.indexOfFirst { it.name == state.currentTitle }
                    val prevChannel = playable.getOrNull(currentIndex - 1).takeIf { currentIndex > 0 }
                    val nextChannel = playable.getOrNull(currentIndex + 1).takeIf { currentIndex >= 0 }
                    PlayerControlBar(
                        controller = liveController,
                        onSkipPrevious = prevChannel?.let { ch -> { state.play(ch.streamId, ch.name) } },
                        onSkipNext = nextChannel?.let { ch -> { state.play(ch.streamId, ch.name) } },
                    ) {
                        IconButton(onClick = {
                            val f = MediaFiles.screenshotFile()
                            liveMsg = if (liveController.snapshot(f)) "Screenshot: ${f.name}" else "Screenshot failed"
                        }) { Icon(Icons.Filled.PhotoCamera, contentDescription = "Screenshot", tint = Color.White) }
                        IconButton(onClick = {
                            if (liveController.recording) {
                                liveController.stopRecording()
                                liveMsg = "Recording saved to NourTube/Recordings"
                            } else {
                                val f = MediaFiles.recordFile(state.currentTitle)
                                liveMsg = if (liveController.startRecording(f)) "Recording…" else "Couldn't start recording"
                            }
                        }) {
                            Icon(
                                if (liveController.recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                                contentDescription = "Record",
                                tint = if (liveController.recording) Color.Red else Color.White,
                            )
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                        Text(
                            if (!vlcAvailable) "Install VLC to play." else "Pick a channel to start watching.",
                            color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(
    name: String,
    playing: Boolean,
    favorite: Boolean,
    onPlay: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
            color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).clickable(onClick = onPlay).padding(horizontal = 8.dp, vertical = 12.dp),
        )
        IconButton(onClick = onToggleFavorite) {
            Icon(
                if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                contentDescription = if (favorite) "Remove favourite" else "Add favourite",
                tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

