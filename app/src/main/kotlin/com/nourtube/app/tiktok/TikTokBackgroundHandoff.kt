package com.nourtube.app.tiktok

/**
 * Feature 3 (Dec 6 batch): the state the feed's ON_STOP handoff needs, held outside composition so
 * the lifecycle observer can read it without touching the (dying) composable tree. The active
 * page's preview player registers itself; a swipe clears and replaces the registration.
 *
 * Pure data — unit-tested directly (TikTokBackgroundHandoffTest).
 */
object TikTokBackgroundHandoff {
    /** Stream URL of the clip currently on screen, or null when no preview is active. */
    var activeUrl: String? = null
        private set

    /** Notification title for the background-audio service. */
    var activeTitle: String? = null
        private set

    /** Live position (ms) of the active preview player. */
    var positionProvider: (() -> Long)? = null
        private set

    /** True while the active preview is actually playing (not user-paused). */
    var isPlayingProvider: (() -> Boolean)? = null
        private set

    fun register(
        url: String,
        title: String,
        position: () -> Long,
        isPlaying: () -> Boolean,
    ) {
        activeUrl = url
        activeTitle = title
        positionProvider = position
        isPlayingProvider = isPlaying
    }

    fun unregister(url: String) {
        // Only clear if this exact page still owns the slot — a swiped-away page must not wipe
        // the registration of the page that replaced it.
        if (activeUrl == url) {
            activeUrl = null
            activeTitle = null
            positionProvider = null
            isPlayingProvider = null
        }
    }

    /** Snapshot for the handoff intent, or null when nothing playing is worth handing off. */
    fun snapshot(): Snapshot? {
        val url = activeUrl ?: return null
        if (isPlayingProvider?.invoke() != true) return null
        return Snapshot(url, activeTitle.orEmpty(), positionProvider?.invoke() ?: 0L)
    }

    data class Snapshot(val url: String, val title: String, val positionMs: Long)
}
