package com.nourtube.app.resolver

import com.nourtube.app.tiktok.TikTokVideo

/**
 * Why a paste/share link did not become a playable video (v1.11.9).
 *
 * ## The defect this replaces
 *
 * Before this, every failure -- a dead resolver instance, a network drop, a short link cobalt
 * refused, an unsupported site, and a genuinely private video -- collapsed to `null` at
 * [CobaltResolver], stayed `null` through [ResolverEngine], and was rendered by `LinksViewModel` as
 * one hardcoded sentence naming **"private or login-only pages (most private Facebook and
 * Instagram)"**.
 *
 * So the app told the owner their *public* Facebook video was private, on evidence it never had.
 * Cobalt names the cause precisely in its response; the app was discarding that and substituting a
 * guess. This is the same defect class as v1.11.3's player screen and v1.11.5's tikwm message --
 * the app knowing more than it said -- and the fix is the same shape: carry the reason.
 */
enum class ResolveFailure {
    /** The content is genuinely behind a login or marked private. The only reason allowed to say so. */
    LoginRequired,

    /** The video is deleted, expired, or the page carries no such post any more. */
    Unavailable,

    /** This site or link shape is not something the resolver can handle at all. */
    Unsupported,

    /** A resolver or network problem: rate limits, timeouts, dead instances, 5xx. Worth retrying. */
    Temporary,

    /**
     * The saved media URL has expired and needs re-resolving from the page URL. Facebook and
     * Instagram CDN URLs are signed and last hours, so this is the ordinary state of any link
     * opened the next day -- recoverable, and never the user's fault.
     */
    ExpiredMedia,

    /** The page resolved, but it holds no video (a photo post, a text post, an image carousel). */
    NoVideo,

    /**
     * A Facebook `/share/v/` or `fb.watch` link that expansion could not turn into a video page.
     *
     * ## CORRECTED 2026-08-17 — the earlier claim here was wrong
     *
     * This used to read "Facebook serves an HTTP 200 error page to every anonymous host/User-Agent
     * combination", and `HANDOFF.md` recorded share links as permanently unresolvable. **Re-probed
     * against the owner's own live share links, that is false**, and it had shaped three releases:
     *
     * | User-Agent on `facebook.com/share/v/<id>/` | result |
     * |---|---|
     * | mobile Chrome (what the expander sent) | HTTP **400** |
     * | desktop Chrome | HTTP **400** |
     * | `facebookexternalhit/1.1` | HTTP **302 → `facebook.com/reel/<real id>/`** |
     *
     * The expanded reel URL then resolves to a real `fbcdn.net` MP4. The share link was never the
     * problem — the expander was asking with an agent Facebook rejects, so expansion failed at the
     * first hop and this reason was reported for links that were perfectly resolvable. See
     * [EXPANSION_USER_AGENTS], which now tries the crawler agent as a fallback.
     *
     * The reason is **kept**, because expansion can still genuinely fail (a deleted share, a
     * network fault mid-chain), and when it does the direct `/watch/`, `/reel/` or `/videos/` link
     * remains the actionable advice. It should now be rare rather than routine.
     */
    ShareLinkUnresolvable,
}

/** The result of resolving a pasted or shared link: a playable video, or why not. */
sealed interface ResolveOutcome {
    data class Resolved(val video: TikTokVideo) : ResolveOutcome

    /** [detail] carries the resolver's own code (e.g. `error.api.fetch.short_link`) for logs. */
    data class Failed(val reason: ResolveFailure, val detail: String? = null) : ResolveOutcome
}

/**
 * Maps a cobalt error code to the reason the user is told.
 *
 * Codes taken from the imputnet/cobalt API, verified against the live instance the app defaults to
 * (`co.otomir23.me`, v11.7.1) on 2026-08-13.
 *
 * **An unrecognised code maps to [ResolveFailure.Temporary], deliberately.** Cobalt adds and renames
 * codes between versions and the app talks to community instances of varying vintage, so unknown
 * codes are expected in normal operation. Calling an unknown failure "private" is exactly the bug
 * this release fixes; calling it "temporary, try again" is both the likelier truth and the harmless
 * direction to be wrong in.
 */
fun cobaltFailureFor(errorCode: String): ResolveFailure {
    val code = errorCode.lowercase()
    return when {
        // Genuinely restricted content. These -- and only these -- may say "private / login".
        code.contains("content.video.private") ||
            code.contains("content.post.private") ||
            code.contains("content.video.age") ||
            code.contains("youtube.login") ||
            code.contains("auth.") && code.contains("login") -> ResolveFailure.LoginRequired

        // Gone, deleted, or never existed. ONLY cobalt's explicit content.* codes may claim this.
        //
        // `error.api.fetch.empty` is deliberately NOT here, and that is a v1.11.9 correction: it was
        // mapped to Unavailable on the strength of a *fabricated* Facebook id in a probe, which of
        // course answered "empty" because it did not exist. Measured against a REAL, public,
        // verified-page share link on 2026-08-13, the same code comes back 3/3 while
        // `facebook.com/watch/?v=<public>` resolves on the same instance in the same second. So
        // `fetch.empty` means "cobalt's fetch came back empty", never "the video is deleted" --
        // and reporting it as deleted is precisely what the owner saw over a live public video.
        code.contains("content.video.unavailable") ||
            code.contains("content.post.unavailable") ||
            code.contains("content.video.region") -> ResolveFailure.Unavailable

        // Shapes the resolver will not take. `fetch.short_link` belongs here rather than under
        // Temporary because retrying it unchanged can never succeed -- the caller must expand the
        // link first, which is what ResolverEngine now does before ever reaching this point.
        code.contains("link.unsupported") ||
            code.contains("service.unsupported") ||
            code.contains("service.disabled") ||
            code.contains("link.invalid") ||
            code.contains("fetch.short_link") -> ResolveFailure.Unsupported

        else -> ResolveFailure.Temporary
    }
}

/**
 * The message shown to the user, naming [source] (e.g. "Facebook") so it reads as being about their
 * link rather than about the app.
 *
 * Each reason gets its own wording and its own next step. The word "private" appears in exactly one
 * branch -- [ResolveFailure.LoginRequired] -- which is the property that makes the reported
 * regression impossible to reintroduce, and is asserted by a test over every enum value.
 */
fun resolveFailureMessage(reason: ResolveFailure, source: String): String = when (reason) {
    ResolveFailure.LoginRequired ->
        "This $source video is private or needs a login, so it can't be opened. " +
            "Only public videos work."

    ResolveFailure.Unavailable ->
        "This $source video isn't available any more — it may have been deleted, or the link may " +
            "point at a post that no longer exists."

    ResolveFailure.Unsupported ->
        "That $source link isn't a video NourTube can open. Try opening the video itself and " +
            "sharing it again."

    ResolveFailure.Temporary ->
        "Couldn't reach the resolver for this $source link just now. This is usually temporary — " +
            "check your connection and try again."

    ResolveFailure.ExpiredMedia ->
        "This $source video's link has expired, which happens after a few hours. Tap it again to " +
            "fetch a fresh one."

    ResolveFailure.NoVideo ->
        "That $source link has no video on it — it looks like a photo or text post."

    ResolveFailure.ShareLinkUnresolvable ->
        "$source doesn't let apps open its short \"share\" links. Open the video in $source, tap " +
            "the video itself, then copy THAT link (it contains /watch/, /reel/ or /videos/) and " +
            "paste it here — those work."
}

/**
 * [resolveFailureMessage] plus the Settings ▸ Resolver hint, for the paste box on the TikTok tab.
 *
 * ## Why this exists
 *
 * That paste box is the **second** entry point into the resolver, and it was left behind. v1.11.9
 * carried the failure reason all the way to the user through `LinksViewModel`, but
 * `TikTokViewModel.resolveLink` kept calling the legacy null-collapsing [ResolverEngine.resolve] and
 * printing one fixed sentence that named "private" for *every* failure — a dead instance, a timeout,
 * an unknown code, a public video the resolver simply could not reach. So the very bug
 * [ResolveOutcome]'s KDoc describes as fixed was still shipping on the path the owner pastes into.
 *
 * The hint is attached to [ResolveFailure.Temporary] **only**. That is the one reason where the
 * resolver instance is a real suspect; a private, deleted, or no-video answer came *from* a working
 * instance, so sending the user to change that setting would be pointing at the wrong thing. It also
 * names what the field actually wants — a cobalt server address — because pasting a video link there
 * silently replaces the whole default instance list and breaks every site at once.
 */
fun resolveFailureMessageWithInstanceHint(reason: ResolveFailure, source: String): String {
    val diagnosis = resolveFailureMessage(reason, source)
    if (reason != ResolveFailure.Temporary) return diagnosis
    return diagnosis +
        "\n\nIf public links keep failing, the resolver instance may be down — set your own in " +
        "Settings ▸ Resolver. That box wants a cobalt SERVER address (you can self-host one), " +
        "not a video link."
}
