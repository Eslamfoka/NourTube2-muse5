package com.nourtube.app.core.ui.components

import androidx.compose.ui.graphics.Color

/**
 * The badge shown on a subscriptions-feed card (v1.11.8).
 *
 * Every video in that feed is unwatched by construction -- watched ones leave it for Library
 * Watched -- so the distinction the badge carries is recency, not watch state: [New] for the last
 * 24 hours, [Unwatched] for the rest of the 48-hour window. [None] elsewhere in the app, where a
 * badge would be noise.
 */
enum class FeedBadge(val label: String, val color: Color) {
    None("", Color.Transparent),
    New("NEW", Color(0xFFD32F2F)),
    Unwatched("UNWATCHED", Color(0xFF1565C0)),
}

// Kept in its own file, rather than beside VideoCard, so the DESKTOP build can compile it: the
// shared feed rules return a FeedBadge, and VideoCard itself drags in Coil and the rest of the
// Android card. Only multiplatform Compose APIs are used here, so it builds on both.
