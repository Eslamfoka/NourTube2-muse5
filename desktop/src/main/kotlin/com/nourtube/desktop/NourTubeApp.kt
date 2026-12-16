package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The app's destinations.
 *
 * Public because kids mode decides which of these a child may reach — see [DesktopKidsMode], which
 * asks the phone's own route rules rather than keeping a second list.
 */
enum class Dest(val label: String, val icon: ImageVector) {
    LiveTv("Live TV", Icons.Filled.LiveTv),
    Movies("Movies", Icons.Filled.Movie),
    Series("Series", Icons.Filled.Tv),
    YouTube("YouTube", Icons.Filled.PlayCircle),
    TikTok("TikTok", Icons.Filled.MusicNote),
    Football("Football", Icons.Filled.SportsSoccer),
    Downloads("Downloads", Icons.Filled.Download),
    Library("Library", Icons.Filled.VideoLibrary),
    Vpn("VPN", Icons.Filled.VpnKey),
    Browser("Browser", Icons.Filled.Public),
    QrShare("QR Share", Icons.Filled.QrCode2),
    Settings("Settings", Icons.Filled.Settings),
}

/**
 * The app shell, styled to match the phone app: the NourTube ember/gold wordmark up top, a dark
 * **bottom** navigation bar (Live TV / YouTube / Library / Browser / Settings), and content between.
 */
@Composable
fun NourTubeApp(vlcAvailable: Boolean) {
    val state = remember { NourTubeState() }
    MaterialTheme(colorScheme = NourColorScheme) {
        var dest by remember { mutableStateOf(Dest.LiveTv) }
        val fs = FullscreenController.active

        // In kids mode the destinations a child may not reach are not merely hidden from the bar —
        // the current one is moved as well, so enabling the mode while sitting on the browser does
        // not leave the browser on screen.
        val destinations = if (state.kidsModeEnabled) {
            DesktopKidsMode.allowedDestinations(Dest.entries.toList())
        } else {
            Dest.entries.toList()
        }
        LaunchedEffect(state.kidsModeEnabled) {
            if (dest !in destinations) dest = destinations.firstOrNull() ?: Dest.YouTube
        }

        Scaffold(
            containerColor = NourColors.BgTop,
            topBar = { if (!fs) BrandHeader() },
            bottomBar = {
                if (!fs) NourBottomBar(destinations = destinations, selected = dest, onSelect = { dest = it })
            },
        ) { padding ->
            Box(
                if (fs) Modifier.fillMaxSize().padding(padding)
                else Modifier.fillMaxSize().padding(padding).padding(horizontal = 22.dp, vertical = 14.dp),
            ) {
                when (dest) {
                    Dest.LiveTv -> LiveTvScreen(state = state, vlcAvailable = vlcAvailable)
                    Dest.Movies -> MoviesScreen(state = state, vlcAvailable = vlcAvailable)
                    Dest.Series -> SeriesScreen(state = state, vlcAvailable = vlcAvailable)
                    Dest.YouTube -> YouTubeScreen(vlcAvailable = vlcAvailable, state = state)
                    Dest.TikTok -> TikTokScreen(vlcAvailable = vlcAvailable)
                    Dest.Football -> FootballScreen(state = state, onPlayChannel = { dest = Dest.LiveTv })
                    Dest.Downloads -> DownloadsScreen()
                    Dest.Library -> LibraryScreen(state = state, onOpenLiveTv = { dest = Dest.LiveTv })
                    Dest.Vpn -> VpnScreen()
                    Dest.Browser -> BrowserScreen()
                    // Screen-to-camera transfer: this PC sends, the phone's camera receives.
                    Dest.QrShare -> QrTransferScreen()
                    Dest.Settings -> SettingsScreen(state = state, vlcAvailable = vlcAvailable)
                }
            }
        }
    }
}

@Composable
private fun BrandHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().background(NourColors.BgBottom).padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("NourTube", style = TextStyle(brush = NourColors.brandBrush, fontSize = 22.sp, fontWeight = FontWeight.Black))
        Spacer(Modifier.weight(1f))
        Text(
            if (BuildFlavor.isShared) "Nour TV" else "Personal",
            style = MaterialTheme.typography.labelMedium,
            color = NourColors.TextDim,
        )
    }
}

@Composable
private fun NourBottomBar(destinations: List<Dest>, selected: Dest, onSelect: (Dest) -> Unit) {
    NavigationBar(containerColor = NourColors.Bar) {
        destinations.forEach { d ->
            NavigationBarItem(
                selected = selected == d,
                onClick = { onSelect(d) },
                icon = { Icon(d.icon, contentDescription = d.label) },
                label = { Text(d.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = NourColors.Gold,
                    selectedTextColor = NourColors.Gold,
                    indicatorColor = NourColors.SurfaceVariant,
                    unselectedIconColor = NourColors.TextDim,
                    unselectedTextColor = NourColors.TextDim,
                ),
            )
        }
    }
}
