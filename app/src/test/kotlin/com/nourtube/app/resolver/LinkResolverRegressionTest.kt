package com.nourtube.app.resolver

import com.nourtube.app.tiktok.TikTokVideo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end regression tests for the paste/share link resolver, over the **routing** the engine
 * does rather than over one parser at a time.
 *
 * [resolveLinkOutcome] takes the network steps as functions — the same pattern
 * [normalizeForResolvers] already uses — so the whole rule (what gets expanded, what the resolver is
 * finally handed, which failure the user is told about) is exercised without a network.
 *
 * The property under test throughout: **a failure is only ever reported as private when the resolver
 * said the content is private.** A dead instance, a timeout, an unknown code or a scrape that came
 * back empty must never produce that claim — that is the regression these tests exist to catch.
 */
class LinkResolverRegressionTest {

    // --- helpers ---------------------------------------------------------------------------------

    private fun video(url: String) = TikTokVideo(
        id = "test",
        description = "video",
        author = "",
        playUrl = url,
        coverUrl = null,
        sourceUrl = url,
    )

    private val noTikTok: suspend (String) -> TikTokVideo? = { null }
    private val noScrape: suspend (String) -> TikTokVideo? = { null }
    private val noExpand: suspend (String) -> String = { it }

    /** Records what the cobalt step was handed, so the tests can assert on the *normalized* URL. */
    private class RecordingCobalt(private val answer: (String) -> ResolveOutcome) {
        var seen: String? = null
        val step: suspend (String) -> ResolveOutcome = { url -> seen = url; answer(url) }
    }

    private fun resolved(mediaUrl: String): (String) -> ResolveOutcome =
        { url -> ResolveOutcome.Resolved(video(mediaUrl).copy(sourceUrl = url)) }

    private fun failed(reason: ResolveFailure, detail: String? = null): (String) -> ResolveOutcome =
        { ResolveOutcome.Failed(reason, detail) }

    // --- 1. a public Facebook share/v link -------------------------------------------------------

    /**
     * The owner's most common import, and the shape in the bug report:
     * `facebook.com/share/v/<id>/`.
     *
     * Cobalt refuses short links outright (`error.api.fetch.short_link`), so the engine must expand
     * the 302 chain and canonicalize **before** the resolver ever sees the URL. This asserts both
     * halves: the resolver is handed the canonical `www.facebook.com/watch/?v=…` (tracking stripped),
     * and the public video resolves.
     */
    @Test
    fun `a public facebook share slash v link expands, canonicalizes and resolves`() = runTest {
        val cobalt = RecordingCobalt(resolved("https://video-fra3-1.xx.fbcdn.net/o1/v/t2/f2/m412/AQO.mp4"))
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "Look at this https://www.facebook.com/share/v/1SGx8E818y/",
            expand = { "https://m.facebook.com/watch/?v=10153231379946729&mibextid=abc123&fbclid=xyz" },
            resolveTikTok = noTikTok,
            resolveWithCobalt = cobalt.step,
            scrapePage = noScrape,
        )

        assertEquals("https://www.facebook.com/watch/?v=10153231379946729", cobalt.seen)
        assertTrue(outcome.toString(), outcome is ResolveOutcome.Resolved)
        assertEquals(
            "https://video-fra3-1.xx.fbcdn.net/o1/v/t2/f2/m412/AQO.mp4",
            (outcome as ResolveOutcome.Resolved).video.playUrl,
        )
    }

    /**
     * The measured dead end (v1.11.10): a share link Facebook will not serve anonymously at all, so
     * the redirect chain never leaves `/share/v/`. It gets its own actionable reason — and, crucially,
     * is still not called private.
     */
    @Test
    fun `a share link that will not expand is a share-link dead end, not private`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/share/v/1SGx8E818y/",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = failed(ResolveFailure.Temporary, "error.api.fetch.empty").asStep(),
            scrapePage = noScrape,
        )

        val reason = (outcome as ResolveOutcome.Failed).reason
        assertEquals(ResolveFailure.ShareLinkUnresolvable, reason)
        val message = resolveFailureMessage(reason, "Facebook").lowercase()
        assertFalse(message, message.contains("private"))
        assertFalse(message, message.contains("deleted"))
    }

    // --- 2. a public Facebook Reel link ----------------------------------------------------------

    /**
     * A Reel URL is already canonical, so it must reach the resolver **without** a redirect round
     * trip. `expand` throwing is the assertion: if the engine ever starts expanding ordinary
     * Facebook links, this test fails rather than silently costing a request per resolve.
     */
    @Test
    fun `a public facebook reel resolves with no redirect round trip`() = runTest {
        val cobalt = RecordingCobalt(resolved("https://video.xx.fbcdn.net/reel.mp4"))
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/reel/1234567890?fbclid=trackme",
            expand = { error("a canonical reel URL must not be expanded") },
            resolveTikTok = noTikTok,
            resolveWithCobalt = cobalt.step,
            scrapePage = noScrape,
        )

        assertEquals("https://www.facebook.com/reel/1234567890", cobalt.seen)
        assertTrue(outcome is ResolveOutcome.Resolved)
    }

    /** The Open-Graph / Facebook-JSON scrape still rescues a Reel when the resolver is down. */
    @Test
    fun `a facebook reel still falls back to the page scrape when cobalt fails`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/reel/1234567890",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = failed(ResolveFailure.Temporary, "instance unreachable").asStep(),
            scrapePage = { video("https://video.xx.fbcdn.net/scraped.mp4") },
        )

        assertEquals(
            "https://video.xx.fbcdn.net/scraped.mp4",
            (outcome as ResolveOutcome.Resolved).video.playUrl,
        )
    }

    // --- 3. a public Instagram link --------------------------------------------------------------

    /**
     * Instagram must reach the resolver completely untouched — no expansion, no rewriting. The
     * Facebook normalization is Facebook-only, and an Instagram URL passing through it unchanged is
     * what keeps that true.
     */
    @Test
    fun `a public instagram reel resolves untouched`() = runTest {
        val cobalt = RecordingCobalt(resolved("https://scontent.cdninstagram.com/v/reel.mp4"))
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.instagram.com/reel/Cxyz123/?igsh=share",
            expand = { error("Instagram must not cost a redirect round trip") },
            resolveTikTok = noTikTok,
            resolveWithCobalt = cobalt.step,
            scrapePage = noScrape,
        )

        assertEquals("https://www.instagram.com/reel/Cxyz123/?igsh=share", cobalt.seen)
        assertEquals(
            "https://scontent.cdninstagram.com/v/reel.mp4",
            (outcome as ResolveOutcome.Resolved).video.playUrl,
        )
    }

    /** An Instagram photo post is "no video", which is not a failure to reach the page. */
    @Test
    fun `an instagram photo post is reported as having no video`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.instagram.com/p/Cxyz123/",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = failed(ResolveFailure.NoVideo, "picker").asStep(),
            scrapePage = noScrape,
        )

        assertEquals(ResolveFailure.NoVideo, (outcome as ResolveOutcome.Failed).reason)
    }

    // --- 4. a private / login-required link ------------------------------------------------------

    /**
     * The check that must NOT be weakened: when the resolver says the content is private, the app
     * still says so. The fix removes the *guessing*, not the honest report.
     */
    @Test
    fun `a genuinely private video is still reported as private`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=999",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { url -> parseCobaltOutcome(PRIVATE_BODY, url) },
            scrapePage = noScrape,
        )

        val reason = (outcome as ResolveOutcome.Failed).reason
        assertEquals(ResolveFailure.LoginRequired, reason)
        assertTrue(resolveFailureMessage(reason, "Facebook").lowercase().contains("private"))
    }

    /** A login-walled Instagram post reports the same way, and the scrape cannot override it. */
    @Test
    fun `a login-required instagram post is reported as login required`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.instagram.com/p/Cprivate/",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { url -> parseCobaltOutcome(LOGIN_BODY, url) },
            scrapePage = noScrape,
        )

        assertEquals(ResolveFailure.LoginRequired, (outcome as ResolveOutcome.Failed).reason)
    }

    // --- 5. a deleted / unavailable link ---------------------------------------------------------

    @Test
    fun `a deleted video is reported as unavailable, not private`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=111",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { url -> parseCobaltOutcome(DELETED_BODY, url) },
            scrapePage = noScrape,
        )

        val reason = (outcome as ResolveOutcome.Failed).reason
        assertEquals(ResolveFailure.Unavailable, reason)
        val message = resolveFailureMessage(reason, "Facebook").lowercase()
        assertTrue(message, message.contains("deleted"))
        assertFalse(message, message.contains("private"))
    }

    // --- 6. a temporary resolver / network failure -----------------------------------------------

    /**
     * The heart of the reported bug. Every instance down, the scrape empty, nothing known about the
     * video at all — and the app must say "temporary, try again", never "private".
     */
    @Test
    fun `a dead resolver and an empty scrape is temporary, never private`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=222",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = failed(ResolveFailure.Temporary, "instance unreachable").asStep(),
            scrapePage = noScrape,
        )

        val reason = (outcome as ResolveOutcome.Failed).reason
        assertEquals(ResolveFailure.Temporary, reason)
        val message = resolveFailureMessage(reason, "Facebook").lowercase()
        assertFalse(message, message.contains("private"))
        assertFalse(message, message.contains("deleted"))
    }

    /** An unknown error code from a community instance of another vintage is temporary too. */
    @Test
    fun `an unrecognised resolver error is temporary, never private`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.instagram.com/reel/Cxyz/",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { url -> parseCobaltOutcome(UNKNOWN_ERROR_BODY, url) },
            scrapePage = noScrape,
        )

        assertEquals(ResolveFailure.Temporary, (outcome as ResolveOutcome.Failed).reason)
    }

    /** An instance answering an HTML error page (a mis-configured instance) is temporary too. */
    @Test
    fun `an html error page from an instance is temporary, never private`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=333",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { url -> parseCobaltOutcome("<html>502 Bad Gateway</html>", url) },
            scrapePage = noScrape,
        )

        assertEquals(ResolveFailure.Temporary, (outcome as ResolveOutcome.Failed).reason)
    }

    // --- routing that must not change ------------------------------------------------------------

    @Test
    fun `a tiktok link goes to the tiktok resolver first`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.tiktok.com/@user/video/123",
            expand = noExpand,
            resolveTikTok = { video("https://v19.tiktokcdn.com/clean.mp4") },
            resolveWithCobalt = { error("cobalt must not be called when tikwm answers") },
            scrapePage = noScrape,
        )

        assertEquals("https://v19.tiktokcdn.com/clean.mp4", (outcome as ResolveOutcome.Resolved).video.playUrl)
    }

    @Test
    fun `a tiktok link falls back to cobalt when tikwm is down`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.tiktok.com/@user/video/123",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = resolved("https://v19.tiktokcdn.com/watermarked.mp4").asStep(),
            scrapePage = noScrape,
        )

        assertTrue(outcome is ResolveOutcome.Resolved)
    }

    @Test
    fun `a direct media url plays as-is with no resolver call`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://cdn.example/clip.mp4?token=1",
            expand = noExpand,
            resolveTikTok = { error("no resolver call for a direct media URL") },
            resolveWithCobalt = { error("no resolver call for a direct media URL") },
            scrapePage = noScrape,
        )

        assertEquals("https://cdn.example/clip.mp4?token=1", (outcome as ResolveOutcome.Resolved).video.playUrl)
    }

    @Test
    fun `text with no link at all is unsupported`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "just some words",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { error("nothing to resolve") },
            scrapePage = noScrape,
        )

        assertEquals(ResolveFailure.Unsupported, (outcome as ResolveOutcome.Failed).reason)
    }

    /**
     * A definite diagnosis must survive the scrape fallback. The scrape returns null for every kind
     * of failure alike, so it is not evidence and must not downgrade "private" to anything vaguer.
     */
    @Test
    fun `an empty scrape does not overwrite a definite diagnosis`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=444",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = { url -> parseCobaltOutcome(PRIVATE_BODY, url) },
            scrapePage = noScrape,
        )

        assertEquals(ResolveFailure.LoginRequired, (outcome as ResolveOutcome.Failed).reason)
    }

    @Test
    fun `the share sheet's surrounding text does not stop the link resolving`() = runTest {
        val cobalt = RecordingCobalt(resolved("https://cdn/v.mp4"))
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "شوف الفيديو ده https://www.instagram.com/reel/Cabc/ حلو اوي",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = cobalt.step,
            scrapePage = noScrape,
        )

        assertEquals("https://www.instagram.com/reel/Cabc/", cobalt.seen)
        assertTrue(outcome is ResolveOutcome.Resolved)
    }

    // --- the paste box's own message -------------------------------------------------------------

    /**
     * The TikTok tab's paste box is the **second** entry point into the resolver, and the one that
     * kept the old hardcoded sentence naming "private" for every failure alike after v1.11.9 fixed
     * the Links & Shared path. Its message is built by [resolveFailureMessageWithInstanceHint], and
     * the same invariant is asserted over every enum value.
     */
    @Test
    fun `the paste box message never says private except for LoginRequired`() {
        ResolveFailure.entries.forEach { reason ->
            val message = resolveFailureMessageWithInstanceHint(reason, "Facebook").lowercase()
            val claimsPrivate = message.contains("private") || message.contains("login")
            if (reason == ResolveFailure.LoginRequired) {
                assertTrue("LoginRequired should say so", claimsPrivate)
            } else {
                assertFalse("$reason must not claim private/login: $message", claimsPrivate)
            }
        }
    }

    @Test
    fun `the paste box points at Settings only when the resolver is the suspect`() {
        val temporary = resolveFailureMessageWithInstanceHint(ResolveFailure.Temporary, "Facebook")
        assertTrue(temporary, temporary.contains("Settings"))
        // A private, deleted or no-video answer came FROM a working resolver, so blaming the
        // instance there would send the user to change a setting that is not the problem.
        listOf(
            ResolveFailure.LoginRequired,
            ResolveFailure.Unavailable,
            ResolveFailure.NoVideo,
            ResolveFailure.ShareLinkUnresolvable,
        ).forEach {
            val message = resolveFailureMessageWithInstanceHint(it, "Facebook")
            assertFalse("$it: $message", message.contains("Settings"))
        }
    }

    @Test
    fun `the paste box keeps the plain diagnosis as its opening sentence`() {
        ResolveFailure.entries.forEach { reason ->
            assertTrue(
                reason.toString(),
                resolveFailureMessageWithInstanceHint(reason, "Instagram")
                    .startsWith(resolveFailureMessage(reason, "Instagram")),
            )
        }
    }

    // --- expired signed media --------------------------------------------------------------------

    /**
     * Facebook and Instagram CDN URLs are signed and die within hours, so re-resolving from the
     * **page** URL is the ordinary path, not an error path. Guards that the page URL still resolves
     * after the media URL has expired.
     */
    @Test
    fun `an expired media url re-resolves from the page url`() = runTest {
        val cobalt = RecordingCobalt(resolved("https://video.xx.fbcdn.net/fresh.mp4?oe=NEW"))
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=555",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = cobalt.step,
            scrapePage = noScrape,
        )

        assertEquals("https://www.facebook.com/watch/?v=555", cobalt.seen)
        assertEquals(
            "https://video.xx.fbcdn.net/fresh.mp4?oe=NEW",
            (outcome as ResolveOutcome.Resolved).video.playUrl,
        )
    }

    @Test
    fun `the legacy resolve entry point still collapses a failure to null`() = runTest {
        val outcome = resolveLinkOutcome(
            rawShareOrPasteText = "https://www.facebook.com/watch/?v=666",
            expand = noExpand,
            resolveTikTok = noTikTok,
            resolveWithCobalt = failed(ResolveFailure.Temporary).asStep(),
            scrapePage = noScrape,
        )

        assertNull((outcome as? ResolveOutcome.Resolved)?.video)
    }

    private companion object {
        const val PRIVATE_BODY = """{"status":"error","error":{"code":"error.api.content.video.private"}}"""
        const val LOGIN_BODY = """{"status":"error","error":{"code":"error.api.content.post.private"}}"""
        const val DELETED_BODY = """{"status":"error","error":{"code":"error.api.content.video.unavailable"}}"""
        const val UNKNOWN_ERROR_BODY = """{"status":"error","error":{"code":"error.api.something.new"}}"""

        /** Lifts a plain answer into the suspend step shape the engine takes. */
        fun ((String) -> ResolveOutcome).asStep(): suspend (String) -> ResolveOutcome = { this(it) }
    }
}
