package com.nourtube.app.browser

import java.net.URI

/** A one-tap site shortcut shown on the External Browser's home row. */
data class SiteShortcut(val name: String, val url: String)

/**
 * The owner's own site. It leads [BROWSER_SHORTCUTS] and is pinned on the New Tab page, so it
 * always holds the first tile and can never be pushed out by more-visited sites — this is the
 * owner's browser, and their site is the one that shouldn't have to compete for a slot.
 */
const val OWNER_SITE_URL = "https://www.lms-elevate-academy.it.com/"

/** Popular sites offered as quick shortcuts in the browser (tap loads the site). */
val BROWSER_SHORTCUTS: List<SiteShortcut> = listOf(
    SiteShortcut("Elevate Academy", OWNER_SITE_URL),
    SiteShortcut("YouTube", "https://www.youtube.com"),
    SiteShortcut("Facebook", "https://www.facebook.com"),
    SiteShortcut("Instagram", "https://www.instagram.com"),
    SiteShortcut("TikTok", "https://www.tiktok.com"),
    SiteShortcut("X", "https://www.x.com"),
    SiteShortcut("Reddit", "https://www.reddit.com"),
    SiteShortcut("Twitch", "https://www.twitch.tv"),
)

/**
 * Google's favicon service URL for [siteUrl]'s host, used as the shortcut's small icon (no brand
 * assets to bundle, and it stays correct if a site changes its logo). Pure.
 */
fun faviconUrl(siteUrl: String): String {
    val host = runCatching { URI(siteUrl).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: siteUrl
    return "https://www.google.com/s2/favicons?domain=$host&sz=64"
}
