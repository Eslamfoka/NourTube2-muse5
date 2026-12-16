package com.nourtube.app.resolver

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The v1.11.9 Facebook regression: public videos reported as private.
 *
 * These tests pin the URL handling that caused it. Probed against the live default cobalt instance
 * on 2026-08-13:
 *
 * | URL | cobalt |
 * |---|---|
 * | `www.facebook.com/watch/?v=<public id>` | `status:"redirect"` + real fbcdn mp4 |
 * | `fb.watch/<id>/` | `error.api.fetch.short_link` |
 *
 * `fb.watch` `302`s to the first form, so the whole fix is "expand, canonicalize, then resolve".
 */
class FacebookUrlTest {

    // --- isFacebookUrl -----------------------------------------------------------------------

    @Test
    fun `recognises the facebook hosts including mobile and short-link fronts`() {
        listOf(
            "https://www.facebook.com/watch/?v=123",
            "https://facebook.com/reel/123",
            "https://m.facebook.com/watch/?v=123",
            "https://web.facebook.com/watch/?v=123",
            "https://mbasic.facebook.com/watch/?v=123",
            "https://fb.watch/abc123/",
            "https://fb.me/abc123",
        ).forEach { assertTrue(it, isFacebookUrl(it)) }
    }

    /**
     * The misfiling guard: a URL that merely *mentions* facebook.com in a query parameter is not a
     * Facebook URL. Matching on `contains` here would send an unrelated link down the Facebook path
     * and then blame Facebook for its failure.
     */
    @Test
    fun `a non-facebook host that mentions facebook in a parameter is not facebook`() {
        assertFalse(isFacebookUrl("https://example.com/watch?next=facebook.com/video"))
        assertFalse(isFacebookUrl("https://notfacebook.com/video/1"))
        assertFalse(isFacebookUrl("https://www.instagram.com/reel/abc/"))
    }

    // --- isFacebookShortLink -----------------------------------------------------------------

    /** The exact shapes cobalt refuses with `error.api.fetch.short_link`. */
    @Test
    fun `share-sheet link shapes are recognised as short links`() {
        listOf(
            "https://fb.watch/abc123/",
            "https://fb.me/abc123",
            "https://www.facebook.com/share/v/1A2b3C4d5E/",
            "https://www.facebook.com/share/r/1A2b3C4d5E/",
            "https://www.facebook.com/share/p/1A2b3C4d5E/",
        ).forEach { assertTrue(it, isFacebookShortLink(it)) }
    }

    /** A canonical video URL must NOT be expanded -- that would be a pointless round trip. */
    @Test
    fun `canonical video urls are not short links`() {
        assertFalse(isFacebookShortLink("https://www.facebook.com/watch/?v=10153231379946729"))
        assertFalse(isFacebookShortLink("https://www.facebook.com/reel/1234567890"))
        assertFalse(isFacebookShortLink("https://www.facebook.com/somepage/videos/1234567890/"))
    }

    // --- canonicalFacebookUrl ----------------------------------------------------------------

    @Test
    fun `mobile and legacy fronts are rewritten to www`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            canonicalFacebookUrl("https://m.facebook.com/watch/?v=123"),
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            canonicalFacebookUrl("https://web.facebook.com/watch/?v=123"),
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            canonicalFacebookUrl("https://mbasic.facebook.com/watch/?v=123"),
        )
    }

    /**
     * The share redirect lands on `m.facebook.com/share/v/…?wtsid=rdr_…` -- a per-share tracking id.
     * Left in, it makes two shares of one public video look like two different videos to anything
     * keyed on the page URL, including the registry's `sha1(page URL)` id and therefore its watched
     * state.
     */
    @Test
    fun `per-share tracking parameters are stripped`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            canonicalFacebookUrl("https://www.facebook.com/watch/?v=123&fbclid=IwAR9xyz"),
        )
        assertEquals(
            "https://www.facebook.com/share/v/1A2b/",
            canonicalFacebookUrl("https://m.facebook.com/share/v/1A2b/?wtsid=rdr_0VgiQx3TS3vEWsLzv"),
        )
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            canonicalFacebookUrl("https://www.facebook.com/watch/?v=123&mibextid=abc&rdid=xyz"),
        )
    }

    /** The `v` parameter is the video's identity -- stripping it would break the very thing we resolve. */
    @Test
    fun `meaningful parameters survive canonicalization`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=10153231379946729",
            canonicalFacebookUrl("https://www.facebook.com/watch/?v=10153231379946729&fbclid=abc"),
        )
    }

    @Test
    fun `the outbound link wrapper is unwrapped`() {
        assertEquals(
            "https://www.facebook.com/watch/?v=123",
            canonicalFacebookUrl("https://l.facebook.com/l.php?u=https%3A%2F%2Fwww.facebook.com%2Fwatch%2F%3Fv%3D123"),
        )
    }

    @Test
    fun `a non-facebook url passes through untouched`() {
        val url = "https://www.instagram.com/reel/C1a2b3c4d5e/?utm_source=ig_web"
        assertEquals(url, canonicalFacebookUrl(url))
    }

    @Test
    fun `malformed input never throws`() {
        listOf("", "not a url", "http://", "https://%%%").forEach {
            canonicalFacebookUrl(it)
            isFacebookUrl(it)
            isFacebookShortLink(it)
        }
    }

    /** Canonicalization must be stable: canonicalizing twice changes nothing. */
    @Test
    fun `canonicalization is idempotent`() {
        val messy = "https://m.facebook.com/watch/?v=123&fbclid=abc&wtsid=rdr_1"
        val once = canonicalFacebookUrl(messy)
        assertEquals(once, canonicalFacebookUrl(once))
    }

    // --- normalizeForResolvers: what the resolver actually receives ---------------------------

    /**
     * The end-to-end regression test for the reported bug, with the redirect stubbed to what
     * `fb.watch` really answers (`302` → `www.facebook.com/watch/?v=…`, probed 2026-08-13).
     *
     * Before this release the resolver received `https://fb.watch/abc123/` and answered
     * `error.api.fetch.short_link`, which the app rendered as "private". It must now receive the
     * canonical watch URL, which resolves.
     */
    @Test
    fun `a shared fb-watch link reaches the resolver as a canonical watch url`() = runBlocking {
        var expanded: String? = null
        val result = normalizeForResolvers("https://fb.watch/abc123/") { url ->
            expanded = url
            "https://www.facebook.com/watch/?v=10153231379946729&fbclid=IwAR1"
        }
        assertEquals("https://fb.watch/abc123/", expanded)
        assertEquals("https://www.facebook.com/watch/?v=10153231379946729", result)
    }

    @Test
    fun `a share-v link is expanded and canonicalized`() = runBlocking {
        val result = normalizeForResolvers("https://www.facebook.com/share/v/1A2b3C/") {
            "https://m.facebook.com/watch/?v=555&wtsid=rdr_0abc"
        }
        assertEquals("https://www.facebook.com/watch/?v=555", result)
    }

    /** A canonical URL must not cost a network round trip. */
    @Test
    fun `a canonical facebook url is not expanded`() = runBlocking {
        var called = false
        val result = normalizeForResolvers("https://www.facebook.com/watch/?v=123") {
            called = true
            "should not happen"
        }
        assertFalse(called)
        assertEquals("https://www.facebook.com/watch/?v=123", result)
    }

    /** TikTok, Instagram and everything else keep their existing behaviour, untouched. */
    @Test
    fun `non-facebook links are never expanded or rewritten`() = runBlocking {
        var called = false
        listOf(
            "https://www.instagram.com/reel/C1a2b3c4d5e/",
            "https://vt.tiktok.com/ZS12345/",
            "https://x.com/user/status/123",
        ).forEach { url ->
            val result = normalizeForResolvers(url) { called = true; "nope" }
            assertEquals(url, result)
        }
        assertFalse(called)
    }

    /** If expansion fails, the expander returns its input; resolution must still be attempted. */
    @Test
    fun `a failed expansion degrades to the original url`() = runBlocking {
        val result = normalizeForResolvers("https://fb.watch/abc123/") { it }
        assertEquals("https://fb.watch/abc123/", result)
    }
}
