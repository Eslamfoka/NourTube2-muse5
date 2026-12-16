package com.nourtube.app.links

import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.tiktok.TikTokVideo

/**
 * Where a shared item came from. Drives the source chip in the Links & Shared list and doubles as
 * the "channel" line the shared player shows, so a TikTok reel in the queue reads as "TikTok"
 * rather than as a blank.
 */
enum class MediaSource(val label: String) {
    TikTok("TikTok"),
    Facebook("Facebook"),
    Instagram("Instagram"),
    Twitter("X"),
    WhatsAppStatus("WhatsApp Status"),
    Local("On this device"),
    Link("Link"),
}

/**
 * Classifies a shared URL by host.
 *
 * Host-suffix matching rather than `contains`, so a URL that merely mentions another site in a
 * query parameter (`?next=tiktok.com`) is not misfiled. An unrecognised host is [MediaSource.Link]
 * -- the app supports any public page the resolver can read, so "not one of the named five" is a
 * normal outcome, not an error.
 */
fun mediaSourceFor(url: String): MediaSource {
    // Scheme first, before any host parsing. `content://media/external/video/media/42` has the
    // authority "media", so a host-only check silently classified on-device media as a web link.
    if (url.startsWith("content://") || url.startsWith("file://")) return MediaSource.Local

    val host = runCatching { java.net.URI(url).host }.getOrNull()
        ?.lowercase()?.removePrefix("www.")
        ?: return MediaSource.Link

    fun matches(vararg domains: String) = domains.any { host == it || host.endsWith(".$it") }

    return when {
        matches("tiktok.com", "vm.tiktok.com", "vt.tiktok.com") -> MediaSource.TikTok
        matches("facebook.com", "fb.watch", "fb.com") -> MediaSource.Facebook
        matches("instagram.com", "instagr.am") -> MediaSource.Instagram
        matches("twitter.com", "x.com", "t.co") -> MediaSource.Twitter
        else -> MediaSource.Link
    }
}

/**
 * Converts a resolved external item into the app's own [Video].
 *
 * **This one function is what lets Feature 2 reuse everything instead of duplicating it.** Every
 * consumer in the app -- the shared player, the play queue, watch history, watched badges,
 * downloads, clip export -- is keyed on a [Video] whose id resolves through `StreamResolver`, and
 * `NewPipeStreamResolver` short-circuits `ext_` ids to `ExternalVideoRegistry`. So a TikTok reel
 * that becomes a [Video] here is, from that point on, indistinguishable from a YouTube video to the
 * rest of the app.
 *
 * The id comes from [TikTokVideo.webUrl] -- the stable **page** URL -- not from the resolved media
 * URL, which is signed and expires within hours. That is what makes the id survive a restart and a
 * re-resolution.
 */
fun TikTokVideo.toVideo(): Video = Video(
    id = ExternalVideoRegistry.idFor(webUrl),
    title = description.ifBlank { "${mediaSourceFor(webUrl).label} video" },
    channelName = if (author.isNotBlank()) "@$author" else mediaSourceFor(webUrl).label,
    thumbnailUrl = coverUrl.orEmpty(),
    durationSeconds = durationSeconds ?: 0,
    uploadedAtMillis = importedAtMillis.takeIf { it > 0L },
)

/** The stable id a shared item will occupy, without building the whole [Video]. */
fun TikTokVideo.externalId(): String = ExternalVideoRegistry.idFor(webUrl)
