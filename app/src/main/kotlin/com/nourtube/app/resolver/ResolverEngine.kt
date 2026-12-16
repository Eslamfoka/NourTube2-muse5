package com.nourtube.app.resolver

import com.nourtube.app.tiktok.TikTokSource
import com.nourtube.app.tiktok.TikTokVideo
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The paste/share "resolver engine": turns any public video link into a playable [TikTokVideo]
 * (its `playUrl` is a direct stream the app already plays + downloads via the TikTok feed player
 * and the direct-download path).
 *
 * Resolution order is per-site, tuned for reliability and to match what the Telegram bots do:
 *  - **TikTok** → tikwm (no-watermark) first, cobalt fallback.
 *  - **Direct media** (`.mp4`/`.m3u8`/…) → play as-is, no resolver call.
 *  - **Facebook / Instagram / X / everything else** → cobalt (the server-side engine) first, then the
 *    page's own Open-Graph / Facebook-JSON scrape as a last-ditch fallback.
 *
 * Facebook Reels — the owner's #1 case — go through cobalt, which extracts the public CDN MP4 the
 * old anonymous HTML scrape can no longer reach.
 */
@Singleton
class ResolverEngine @Inject constructor(
    private val tikTokSource: TikTokSource,
    private val cobalt: CobaltResolver,
    private val urlExpander: UrlExpander,
) {
    /**
     * Extracts the URL from [rawShareOrPasteText] (share sheets add surrounding text) and resolves
     * it. Unchanged signature, so existing callers are untouched; [resolveDetailed] is the one that
     * keeps the failure reason.
     */
    suspend fun resolve(rawShareOrPasteText: String): TikTokVideo? =
        (resolveDetailed(rawShareOrPasteText) as? ResolveOutcome.Resolved)?.video

    /**
     * Resolves a link and reports **why** when it fails (v1.11.9) -- see [ResolveFailure].
     *
     * ### The Facebook path, and why it changed
     *
     * A Facebook link is now **expanded and canonicalized before any resolver sees it**. Probed on
     * the live default instance, 2026-08-13:
     *
     * - `fb.watch/<id>/` → cobalt answers `error.api.fetch.short_link`; it will not follow short
     *   links. This is what the Android share sheet produces, so the owner's most common way of
     *   importing a Facebook video failed here every time.
     * - `www.facebook.com/watch/?v=<public id>` → cobalt answers `status:"redirect"` with a real
     *   `fbcdn.net` mp4.
     *
     * Since `fb.watch` `302`s to the second form, expanding first converts the failing case into the
     * working one. `facebook.com/share/v/…` gets the same treatment for the same reason.
     * [canonicalFacebookUrl] then normalizes the mobile front and strips per-share tracking
     * parameters, so two shares of one public video also stop looking like two different videos to
     * everything keyed on the page URL.
     *
     * **No privacy check was weakened to do this.** Nothing here logs in, sends a cookie or reaches
     * private data; a genuinely private video still comes back [ResolveFailure.LoginRequired] from
     * cobalt, and that is now reported as such instead of being applied to every failure alike.
     */
    suspend fun resolveDetailed(rawShareOrPasteText: String): ResolveOutcome = resolveLinkOutcome(
        rawShareOrPasteText = rawShareOrPasteText,
        expand = urlExpander::expand,
        resolveTikTok = tikTokSource::resolveUrl,
        resolveWithCobalt = cobalt::resolveDetailed,
        scrapePage = tikTokSource::resolveGenericUrl,
    )

    companion object {
        internal val URL_IN_TEXT = Regex("""https?://\S+""")
        private val DIRECT_MEDIA_EXTS = listOf(".mp4", ".m3u8", ".webm", ".mkv", ".mov", ".m4v")

        /** Whether [lowerUrl] points straight at a media file (checked on the path, before the query). */
        fun isDirectMediaUrl(lowerUrl: String): Boolean {
            val path = lowerUrl.substringBefore('?')
            return DIRECT_MEDIA_EXTS.any { path.endsWith(it) }
        }
    }
}

/**
 * The whole paste/share routing rule, with the four network steps taken as functions.
 *
 * Extracted from [ResolverEngine.resolveDetailed] (which now only supplies the real steps) for the
 * reason [normalizeForResolvers] takes its expander as a function: it makes the rule that actually
 * decides what the user is told — which links get expanded, what the resolver is finally handed,
 * and which failure survives to the screen — testable end to end without a network. The behaviour is
 * unchanged; see `LinkResolverRegressionTest`.
 *
 * The order is per-site and deliberate:
 *  - **TikTok** → [resolveTikTok] (tikwm, no watermark) first, [resolveWithCobalt] as the fallback.
 *  - **Direct media** (`.mp4`/`.m3u8`/…) → played as-is, without a single resolver call.
 *  - **Everything else** → [resolveWithCobalt], then [scrapePage] (the page's own Open-Graph /
 *    Facebook-JSON markup) as a last-ditch fallback.
 */
suspend fun resolveLinkOutcome(
    rawShareOrPasteText: String,
    expand: suspend (String) -> String,
    resolveTikTok: suspend (String) -> TikTokVideo?,
    resolveWithCobalt: suspend (String) -> ResolveOutcome,
    scrapePage: suspend (String) -> TikTokVideo?,
): ResolveOutcome {
    val raw = ResolverEngine.URL_IN_TEXT.find(rawShareOrPasteText)?.value
        ?: return ResolveOutcome.Failed(ResolveFailure.Unsupported, "no URL in text")

    val url = normalizeForResolvers(raw, expand)
    val lower = url.lowercase()

    if (ResolverEngine.isDirectMediaUrl(lower)) return ResolveOutcome.Resolved(directMediaVideo(url))

    if (lower.contains("tiktok.com")) {
        resolveTikTok(url)?.let { return ResolveOutcome.Resolved(it) }
        return resolveWithCobalt(url)
    }

    val outcome = resolveWithCobalt(url)
    if (outcome is ResolveOutcome.Resolved) return outcome

    // The page's own Open Graph / Facebook-JSON scrape, as a last-ditch fallback. It runs on the
    // canonical URL, so it is scraping the real video page rather than a shortener stub.
    scrapePage(url)?.let { return ResolveOutcome.Resolved(it) }

    // Both paths failed. A Facebook share link that survived expansion unchanged is a known,
    // specific dead end rather than a mystery: Meta serves an HTTP 200 error page for these to
    // any anonymous client, so neither cobalt nor the scrape can ever open one. Say so, and say
    // what does work -- the direct /watch/, /reel/ or /videos/ link. Reporting this as
    // "temporary, try again" would be advice that never comes good.
    if (isFacebookShortLink(url)) {
        return ResolveOutcome.Failed(ResolveFailure.ShareLinkUnresolvable, (outcome as? ResolveOutcome.Failed)?.detail)
    }

    // Otherwise keep cobalt's diagnosis -- it is evidence; the scrape returning null is not,
    // since it returns null for every kind of failure alike.
    return outcome
}

private fun directMediaVideo(url: String) = TikTokVideo(
    id = "direct-" + url.hashCode().toUInt().toString(16),
    description = "Video",
    author = "",
    playUrl = url,
    coverUrl = null,
    sourceUrl = url,
)
