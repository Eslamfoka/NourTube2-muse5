package com.nourtube.app.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
    background = NourTubeBackground,
    surface = NourTubeSurface,
)

// Round 23: a light scheme for the new Light theme option. The brand red carries over; surfaces
// become near-white. Only the Material-driven screens (Home/Subs/Library/Search/player info) follow
// this — the cinema sections (IPTV/TikTok/Nour TV) keep their own OLED-dark palette by design.
private val LightColors = lightColorScheme(
    primary = NourTubeRed,
    secondary = NourTubeRedDark,
    background = NourTubeLightBackground,
    surface = NourTubeLightSurface,
)

/**
 * NourTube's theme. Round 13 pinned dark; Round 23 makes it selectable (System/Light/Dark) via the
 * [darkTheme] flag the app resolves from the user's setting. Defaults to dark so any caller that
 * doesn't pass it keeps the original dark identity.
 */
@Composable
fun NourTubeTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = NourTubeTypography,
        content = content,
    )
}
