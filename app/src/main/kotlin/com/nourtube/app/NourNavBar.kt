package com.nourtube.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.StringRes

/**
 * Owner decision (Dec 3): the bar follows the app theme instead of staying dark on light pages.
 * True when the app is in a dark theme; every dark-only colour below reads this and swaps to its
 * light-theme counterpart (dark glyphs on a light bar). Detection is the ambient colorScheme's
 * background luminance, so no plumbing from the theme setting is needed.
 */
private val LocalNavBarDark = compositionLocalOf { true }

/** Fully-lit content colour on the bar (icon at lit=1, dim letters, hairlines). */
@Composable
private fun navOnBar(): Color = if (LocalNavBarDark.current) Color.White else Color.Black

/** Resting (unlit) icon/label colour. */
@Composable
private fun navInactive(): Color =
    if (LocalNavBarDark.current) NourNavColors.Inactive else Color.Black.copy(alpha = 0.58f)

/** Watermark/ghost colour (aurora letters). */
@Composable
private fun navGhost(): Color =
    if (LocalNavBarDark.current) NourNavColors.Ghost else Color.Black.copy(alpha = 0.10f)

/**
 * Round 26 — the NOUR bottom bar, now with SIX switchable "light" styles (owner picks one in
 * Settings ▸ Bottom bar style). نور (nour) = *light* in Arabic, so every style expresses light and
 * makes the N-O-U-R letters legible in its own way, while all keep the seven icons + labels usable.
 *
 * [NourNavBar] is purely presentational: navigation wiring (the save/restore-state `navigateToTab`,
 * the selected route, the persisted [NavStyle]) stays in `NourTubeApp`, which hands this the resolved
 * [tabs] + [currentRoute] + [style].
 */
enum class NavStyle(@StringRes val labelRes: Int) {
    AURORA(R.string.nav_style_aurora),
    LIGHTBOX(R.string.nav_style_lightbox),
    THREAD(R.string.nav_style_thread),
    MARQUEE(R.string.nav_style_marquee),
    EMBER(R.string.nav_style_ember),
    FILAMENT(R.string.nav_style_filament),
}

/** One tab's data. [label]/[contentDescription] are resolved by the caller (it has the resources). */
data class NourNavTab(
    val route: String,
    val icon: ImageVector,
    val label: String,
    val contentDescription: String,
)

@Composable
fun NourNavBar(
    tabs: List<NourNavTab>,
    currentRoute: String?,
    onNavigate: (String) -> Unit,
    style: NavStyle,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    Surface(color = if (dark) NourNavColors.Bar else MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalNavBarDark provides dark) {
        Column(Modifier.navigationBarsPadding()) {
            when (style) {
                NavStyle.AURORA -> AuroraBar(tabs, currentRoute, onNavigate)
                NavStyle.LIGHTBOX -> LightboxBar(tabs, currentRoute, onNavigate)
                NavStyle.THREAD -> ThreadBar(tabs, currentRoute, onNavigate)
                NavStyle.MARQUEE -> MarqueeBar(tabs, currentRoute, onNavigate)
                NavStyle.EMBER -> EmberBar(tabs, currentRoute, onNavigate)
                NavStyle.FILAMENT -> FilamentBar(tabs, currentRoute, onNavigate)
            }
        }
        }
    }
}

// ---- shared building blocks --------------------------------------------------------------------

// No coerce here: a route with no tab (a secondary screen like Settings) must light NOTHING.
// The old coerceAtLeast(0) turned "no match" (-1) into tab 0, which is why Home lit up on every
// screen outside the four tabs. Callers that index by the result guard with getOrElse/coerce.
private fun activeIndex(tabs: List<NourNavTab>, route: String?): Int =
    tabs.indexOfFirst { it.route == route }

/** Bias (-1..1, left..right) of tab [i]'s centre within a full-width [Row] of [n] tabs. */
private fun tabBias(i: Int, n: Int): Float = ((i + 0.5f) / n) * 2f - 1f

/** A thin red "beam of light" hairline across the top of the bar. */
@Composable
private fun Beam() {
    Box(Modifier.fillMaxWidth().height(1.5.dp).background(NavBeamBrush))
}

/**
 * The base tab: icon + label with the shared animated 0..1 "lit" value, plus a per-style [behind]
 * slot drawn behind the glyph (glow, letter, lamp…). Callers place it in a [Row] with `Modifier.weight`.
 */
@Composable
private fun NavItem(
    tab: NourNavTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    activeLabelColor: Color = NourNavColors.Accent,
    behind: @Composable BoxScope.(lit: Float) -> Unit = {},
) {
    val lit by animateFloatAsState(if (selected) 1f else 0f, tween(250), label = "lit")
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(width = 40.dp, height = 34.dp).clipToBounds()) {
            behind(lit)
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.contentDescription,
                tint = lerp(navInactive(), navOnBar(), lit),
                modifier = Modifier.size(23.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = tab.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = lerp(navInactive(), activeLabelColor, lit),
        )
    }
}

@Composable
private fun NavTabRow(
    tabs: List<NourNavTab>,
    activeIdx: Int,
    onNavigate: (String) -> Unit,
    activeLabelColor: Color = NourNavColors.Accent,
    behind: @Composable BoxScope.(index: Int, lit: Float) -> Unit = { _, _ -> },
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 6.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { i, tab ->
            NavItem(
                tab = tab,
                selected = i == activeIdx,
                onClick = { onNavigate(tab.route) },
                modifier = Modifier.weight(1f),
                activeLabelColor = activeLabelColor,
                behind = { lit -> behind(i, lit) },
            )
        }
    }
}

// ---- 1 · AURORA HORIZON ------------------------------------------------------------------------

/** N,N,O,U,U,R,R — which NOUR letter the active tab is nearest to (reveals the word as you move). */
private val AURORA_NEAREST = intArrayOf(0, 1, 2, 3)

@Composable
private fun AuroraBar(tabs: List<NourNavTab>, currentRoute: String?, onNavigate: (String) -> Unit) {
    val activeIdx = activeIndex(tabs, currentRoute)
    val litLetter = AURORA_NEAREST.getOrElse(activeIdx) { 0 }
    Beam()
    Box(Modifier.fillMaxWidth()) {
        // Faint NOUR watermark at four fixed anchors; the nearest one flares to warm light.
        val anchors = floatArrayOf(-0.75f, -0.25f, 0.25f, 0.75f)
        "NOUR".forEachIndexed { i, ch ->
            val on = i == litLetter
            Text(
                text = ch.toString(),
                modifier = Modifier.align(BiasAlignment(anchors[i], -0.5f)),
                color = if (on) NourNavColors.AmberHot else navGhost(),
                fontWeight = FontWeight.Black,
                fontSize = 26.sp,
                style = if (on) {
                    TextStyle(shadow = Shadow(NourNavColors.Amber.copy(alpha = 0.9f), Offset.Zero, 14f))
                } else {
                    TextStyle.Default
                },
            )
        }
        NavTabRow(tabs, activeIdx, onNavigate) { _, lit ->
            if (lit > 0f) {
                Box(
                    Modifier
                        .size(width = 92.dp, height = 60.dp)
                        .graphicsLayer { alpha = lit; translationY = (1f - lit) * 34f }
                        .background(NavDawnBrush),
                )
            }
        }
    }
}

// ---- 2 · LIGHTBOX LETTERS ----------------------------------------------------------------------

/** The four flagship tabs carry a NOUR letter (earned mapping); the rest are quiet utilities. */
private val HERO_LETTER = mapOf(0 to "N", 1 to "O", 2 to "U", 3 to "R")

@Composable
private fun LightboxBar(tabs: List<NourNavTab>, currentRoute: String?, onNavigate: (String) -> Unit) {
    val activeIdx = activeIndex(tabs, currentRoute)
    Beam()
    NavTabRow(tabs, activeIdx, onNavigate) { i, lit ->
        val letter = HERO_LETTER[i]
        if (letter != null) {
            // Outlined red letter: dim at rest, brightening with a neon glow as it lights.
            Text(
                text = letter,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                color = lerp(NourNavColors.Accent.copy(alpha = 0.45f), NourNavColors.Accent, lit),
                style = TextStyle(
                    drawStyle = Stroke(width = 1.4f + lit * 0.4f),
                    shadow = if (lit > 0.05f) Shadow(NourNavColors.Accent.copy(alpha = lit * 0.8f), Offset.Zero, 18f) else null,
                ),
            )
        } else if (lit > 0f) {
            Box(
                Modifier
                    .size(width = 40.dp, height = 30.dp)
                    .graphicsLayer { alpha = lit }
                    .clip(RoundedCornerShape(12.dp))
                    .background(NavUtilGlowBrush),
            )
        }
    }
}

// ---- 3 · NOUR THREAD (نور) ---------------------------------------------------------------------

@Composable
private fun ThreadBar(tabs: List<NourNavTab>, currentRoute: String?, onNavigate: (String) -> Unit) {
    val activeIdx = activeIndex(tabs, currentRoute)
    // No active tab (secondary screen): park the glow under tab 0; nothing is lit anyway.
    val poolBias by animateFloatAsState(tabBias(activeIdx.coerceAtLeast(0), tabs.size), tween(340), label = "pool")
    Beam()
    Box(Modifier.fillMaxWidth()) {
        // The Arabic word نور glows dim behind the whole row — one connected light, not 4 letters.
        Text(
            text = "نور",
            modifier = Modifier.align(Alignment.Center),
            color = NourNavColors.Accent.copy(alpha = 0.16f),
            fontWeight = FontWeight.Bold,
            fontSize = 46.sp,
        )
        NavTabRow(tabs, activeIdx, onNavigate)
    }
    // NourTube2: the NOUR word and the light bead live in their own strip BELOW the tabs, so they
    // never sit on top of the labels.
    Box(Modifier.fillMaxWidth().height(16.dp)) {
        Text(
            text = "NOUR",
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 8.dp),
            color = NourNavColors.Accent.copy(alpha = 0.7f),
            fontWeight = FontWeight.Black,
            fontSize = 9.sp,
            letterSpacing = 3.sp,
        )
        // The bead of light that pools under the active tab (doubles as the active indicator).
        Box(
            Modifier
                .align(BiasAlignment(poolBias, 0.6f))
                .size(width = 46.dp, height = 4.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(NavPoolBrush),
        )
    }
}

// ---- 4 · MARQUEE NOUR --------------------------------------------------------------------------

/** Which overhead letter each tab sits under: N,N,O,O,U,R,R. */
private val MARQUEE_GROUP = intArrayOf(0, 1, 2, 3)

@Composable
private fun MarqueeBar(tabs: List<NourNavTab>, currentRoute: String?, onNavigate: (String) -> Unit) {
    val activeIdx = activeIndex(tabs, currentRoute)
    val litGroup = MARQUEE_GROUP.getOrElse(activeIdx) { 0 }
    // The neon N O U R rail; the active tab's group letter flares.
    Box(Modifier.fillMaxWidth().height(24.dp)) {
        val biases = floatArrayOf(-0.714f, -0.143f, 0.286f, 0.714f)
        "NOUR".forEachIndexed { i, ch ->
            val on = i == litGroup
            Text(
                text = ch.toString(),
                modifier = Modifier.align(BiasAlignment(biases[i], 0f)),
                color = if (on) NourNavColors.Accent else navOnBar().copy(alpha = 0.16f),
                fontWeight = FontWeight.Black,
                fontSize = 15.sp,
                letterSpacing = 2.sp,
                style = if (on) TextStyle(shadow = Shadow(NourNavColors.Accent.copy(alpha = 0.85f), Offset.Zero, 14f)) else TextStyle.Default,
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(navOnBar().copy(alpha = 0.08f)))
    NavTabRow(tabs, activeIdx, onNavigate) { _, lit ->
        // A red tick under the active tab.
        if (lit > 0f) {
            Box(
                Modifier
                    .align(BiasAlignment(0f, 0.98f))
                    .graphicsLayer { alpha = lit }
                    .size(width = 22.dp, height = 3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(NourNavColors.Accent),
            )
        }
    }
}

// ---- 5 · EMBER UNDERLINE -----------------------------------------------------------------------

/** The letter shown by the sliding indicator at each tab: the word cycling across 7 positions. */
private val EMBER_SEQ = listOf("N", "O", "U", "R")

@Composable
private fun EmberBar(tabs: List<NourNavTab>, currentRoute: String?, onNavigate: (String) -> Unit) {
    val activeIdx = activeIndex(tabs, currentRoute)
    val indBias by animateFloatAsState(tabBias(activeIdx.coerceAtLeast(0), tabs.size), tween(340), label = "ind")
    Beam()
    NavTabRow(tabs, activeIdx, onNavigate)
    // NourTube2: the letter rail sits in its own strip below the tabs, not over the labels.
    Box(Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 6.dp)) {
        // Faint NOUR baseline: one dim letter under each tab.
        Row(Modifier.align(Alignment.Center).fillMaxWidth()) {
            EMBER_SEQ.forEach { l ->
                Text(
                    text = l,
                    modifier = Modifier.weight(1f),
                    color = navOnBar().copy(alpha = 0.10f),
                    fontWeight = FontWeight.Black,
                    fontSize = 12.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        // The bright active letter, sliding to the selected tab.
        Text(
            text = EMBER_SEQ.getOrElse(activeIdx) { "N" },
            modifier = Modifier.align(BiasAlignment(indBias, 0f)),
            color = NourNavColors.Accent,
            fontWeight = FontWeight.Black,
            fontSize = 15.sp,
            style = TextStyle(shadow = Shadow(NourNavColors.Accent.copy(alpha = 0.85f), Offset.Zero, 12f)),
        )
    }
}

// ---- 6 · FILAMENT BULBS ------------------------------------------------------------------------

@Composable
private fun FilamentBar(tabs: List<NourNavTab>, currentRoute: String?, onNavigate: (String) -> Unit) {
    val activeIdx = activeIndex(tabs, currentRoute)
    Beam()
    NavTabRow(tabs, activeIdx, onNavigate) { i, lit ->
        // A soft "glass" envelope behind every glyph.
        Box(
            Modifier
                .size(width = 38.dp, height = 30.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(NavGlassBrush),
        )
        val letter = HERO_LETTER[i]
        if (letter != null) {
            // Cold dark filament in the letter's shape; heats to glowing red-orange as it lights.
            Text(
                text = letter,
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                color = lerp(
                    if (LocalNavBarDark.current) NourNavColors.FilamentCold else Color(0xFFE8C9BF),
                    NourNavColors.Amber,
                    lit,
                ),
                style = TextStyle(
                    drawStyle = Stroke(width = 1.6f),
                    shadow = if (lit > 0.05f) Shadow(NourNavColors.Amber.copy(alpha = lit * 0.9f), Offset.Zero, 16f) else null,
                ),
            )
        } else if (lit > 0f) {
            Box(
                Modifier
                    .size(width = 34.dp, height = 26.dp)
                    .graphicsLayer { alpha = lit }
                    .clip(RoundedCornerShape(10.dp))
                    .background(NavEmberGlowBrush),
            )
        }
    }
}

// ---- brand tokens + hoisted brushes (built once, not per recomposition) ------------------------

/** The four-point "Nour spark" light star, drawn programmatically (no asset). */
@Composable
fun NourSpark(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val outer = minOf(size.width, size.height) / 2f
        val inner = outer * 0.34f
        val path = Path().apply {
            moveTo(cx, cy - outer)
            lineTo(cx + inner, cy - inner)
            lineTo(cx + outer, cy)
            lineTo(cx + inner, cy + inner)
            lineTo(cx, cy + outer)
            lineTo(cx - inner, cy + inner)
            lineTo(cx - outer, cy)
            lineTo(cx - inner, cy - inner)
            close()
        }
        drawPath(path, color)
    }
}

/** The NOUR bar's colour tokens — dark surface, brand red as "light", warm ember, calm dim-white. */
object NourNavColors {
    val Bar = Color(0xFF141414)
    val Accent = Color(0xFFE53935)
    val AccentDark = Color(0xFFB71C1C)
    val Amber = Color(0xFFFF8A3D)
    val AmberHot = Color(0xFFFFC08A)
    val FilamentCold = Color(0xFF4A2420)
    val Inactive = Color.White.copy(alpha = 0.62f)
    val Ghost = Color.White.copy(alpha = 0.085f)
}

private val NavBeamBrush = Brush.horizontalGradient(
    listOf(Color.Transparent, NourNavColors.Accent.copy(alpha = 0.7f), Color.Transparent),
)
private val NavUtilGlowBrush = Brush.radialGradient(
    listOf(NourNavColors.Accent.copy(alpha = 0.30f), Color.Transparent),
)
private val NavDawnBrush = Brush.radialGradient(
    colors = listOf(NourNavColors.Accent.copy(alpha = 0.85f), NourNavColors.Amber.copy(alpha = 0.35f), Color.Transparent),
    center = Offset(0.5f * 92f, 60f),
)
private val NavPoolBrush = Brush.horizontalGradient(
    listOf(Color.Transparent, NourNavColors.Accent, Color.Transparent),
)
private val NavGlassBrush: Brush
    @Composable get() = Brush.verticalGradient(
        if (LocalNavBarDark.current) {
            listOf(Color.White.copy(alpha = 0.05f), Color.White.copy(alpha = 0.01f))
        } else {
            listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.01f))
        },
)
private val NavEmberGlowBrush = Brush.radialGradient(
    listOf(NourNavColors.Amber.copy(alpha = 0.28f), Color.Transparent),
)
