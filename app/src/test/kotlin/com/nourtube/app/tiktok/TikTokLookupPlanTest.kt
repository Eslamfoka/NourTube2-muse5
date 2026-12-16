package com.nourtube.app.tiktok

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two rules these tests protect.
 *
 * **1. No lookup may depend solely on an endpoint tikwm has walled off.** Round 21 moved `@user`
 * onto keyword search when `/api/user/posts` began answering 403; `#hashtag` fell back the same way.
 * When keyword search itself went behind Cloudflare, every fallback pointed at a dead endpoint and
 * the whole TikTok tab failed at once.
 *
 * **2. Every path must use parameter names the API actually accepts.** This is the rule v1.11.6
 * lacked, and its absence is why that release shipped broken: the hashtag fallback was built as
 * `/api/challenge/posts?challenge_name=…`, a parameter that does not exist. tikwm answers a
 * malformed request with **HTTP 200** and `{"code":-1,"msg":"'challenge_id' is required."}`, so
 * nothing looked like an error — the lookup just returned nothing, fell through to the walled search
 * endpoint, and the owner was told "TikTok keyword search is blocked". The old tests passed
 * throughout, because they only asserted *which endpoints were chosen*, never that a request was
 * well-formed.
 *
 * Measured 2026-08-11 by probing each endpoint directly:
 *
 * | endpoint + params                      | result |
 * |----------------------------------------|--------|
 * | `/api/feed/list?region=…`              | ✅ `code:0` (`"region empty"` without it) |
 * | `/api/challenge/info?challenge_name=…` | ✅ `code:0`, returns the numeric id |
 * | `/api/challenge/posts?challenge_id=…`  | ✅ `code:0` |
 * | `/api/feed/search?keywords=…`          | ❌ 403 Cloudflare |
 * | `/api/user/posts?unique_id=…`          | ❌ 403 Cloudflare |
 */
class TikTokLookupPlanTest {

    private val walled = listOf("/api/feed/search", "/api/user/posts")

    // ---- rule 2: the parameter contract -----------------------------------------------------

    /** THE v1.11.6 regression. The posts endpoint takes an id; passing a name silently returns nothing. */
    @Test
    fun `challenge posts is addressed by id, never by name`() {
        val path = tikwmChallengePostsPath("229207")
        assertTrue("must send challenge_id", path.contains("challenge_id=229207"))
        assertFalse("challenge_name is not a parameter this endpoint accepts", path.contains("challenge_name"))
    }

    @Test
    fun `challenge info is addressed by name, and that is where the id comes from`() {
        val path = tikwmChallengeInfoPath("#fyp")
        assertTrue(path.startsWith("/api/challenge/info?challenge_name="))
        assertTrue("the leading # is not part of the tag name", path.endsWith("=fyp"))
    }

    /** `/api/feed/list` answers `{"code":-1,"msg":"region empty"}` when region is omitted. */
    @Test
    fun `trending always sends a region`() {
        val paths = tikwmLookupPaths(TikTokLookup.TRENDING, "")
        assertTrue("trending must produce a path", paths.isNotEmpty())
        assertTrue("region is mandatory: $paths", paths.all { it.contains("region=") })
    }

    @Test
    fun `no plan path uses a parameter the API rejects`() {
        for (lookup in TikTokLookup.entries) {
            for (path in tikwmLookupPaths(lookup, "term")) {
                assertFalse(
                    "$lookup builds a challenge request by name, which returns code:-1 — $path",
                    path.contains("challenge_name"),
                )
            }
        }
    }

    // ---- rule 1: never rely only on a walled endpoint ----------------------------------------

    /**
     * The invariant, stated over EVERY route a lookup can take — the flat plan plus the two-call
     * hashtag feed. Checking only the flat plan would now pass a lookup whose sole flat path is the
     * 403 search endpoint, which is exactly the situation keyword search is in.
     */
    @Test
    fun `every lookup has at least one route that is not Cloudflare-walled`() {
        for (lookup in TikTokLookup.entries) {
            val flat = tikwmLookupPaths(lookup, "term")
            val hasHashtagRoute = tikwmHashtagTerm(lookup, "term") != null
            val hasOpenFlatPath = flat.any { path -> walled.none { path.startsWith(it) } }
            assertTrue(
                "$lookup can only reach walled endpoints (flat=$flat, hashtagRoute=$hasHashtagRoute)",
                hasOpenFlatPath || hasHashtagRoute,
            )
        }
    }

    @Test
    fun `keyword and hashtag lookups both have the tag feed available`() {
        assertEquals("cat", tikwmHashtagTerm(TikTokLookup.KEYWORD, "cat"))
        assertEquals("cat", tikwmHashtagTerm(TikTokLookup.HASHTAG, "#cat"))
    }

    @Test
    fun `a user handle falls back to the same name as a tag`() {
        assertEquals("tiktok", tikwmHashtagTerm(TikTokLookup.USER, "@tiktok"))
        assertTrue(
            "the dedicated endpoint stays first for @user",
            tikwmLookupPaths(TikTokLookup.USER, "tiktok").first().startsWith("/api/user/posts"),
        )
    }

    @Test
    fun `trending falls back to a tag even though it takes no term`() {
        assertEquals(TRENDING_FALLBACK_TAG, tikwmHashtagTerm(TikTokLookup.TRENDING, ""))
    }

    /** Walled endpoints are kept, not deleted, so the app self-heals if tikwm lifts the challenge. */
    @Test
    fun `the blocked search endpoint is retained as a last resort`() {
        assertTrue(
            "keyword search must still try the real search endpoint if it ever returns",
            tikwmLookupPaths(TikTokLookup.KEYWORD, "cat").any { it.startsWith("/api/feed/search") },
        )
    }

    // ---- blank input -------------------------------------------------------------------------

    @Test
    fun `a blank term produces no request at all`() {
        assertTrue(tikwmLookupPaths(TikTokLookup.KEYWORD, "   ").isEmpty())
        assertNull(tikwmHashtagTerm(TikTokLookup.KEYWORD, "  #  "))
    }

    @Test
    fun `terms are url-encoded, including Arabic`() {
        // The owner searches in Arabic; an unencoded term would produce a malformed URL.
        val path = tikwmChallengeInfoPath("قطط")
        assertTrue("Arabic must be percent-encoded: $path", path.contains("%"))
        assertFalse(path.contains("قطط"))
    }

    // ---- parsing the two shapes --------------------------------------------------------------

    @Test
    fun `challenge id is read out of the info response`() {
        assertEquals("229207", parseChallengeId("""{"code":0,"msg":"success","data":{"id":"229207","cha_name":"fyp"}}"""))
    }

    @Test
    fun `a failed or malformed info response yields no id`() {
        assertNull(parseChallengeId("""{"code":-1,"msg":"not found"}"""))
        assertNull(parseChallengeId("""{"code":0,"data":{"id":""}}"""))
        assertNull(parseChallengeId("not json"))
        // A non-numeric id would be interpolated into a URL that fails unreadably.
        assertNull(parseChallengeId("""{"code":0,"data":{"id":"abc"}}"""))
    }

    /**
     * `/api/feed/list` puts the array straight on `data`; the other list endpoints wrap it in
     * `data.videos`. Assuming one shape for all of them made a successful trending response parse
     * to an empty list and look like "no results".
     */
    @Test
    fun `both list response shapes parse`() {
        val item = """{"video_id":"1","title":"t","play":"/x.mp4","author":{"unique_id":"a"}}"""
        val wrapped = parseResolverSearchResponse("""{"code":0,"data":{"videos":[$item]}}""")
        val bare = parseResolverSearchResponse("""{"code":0,"data":[$item]}""")
        assertEquals("wrapped shape (challenge/posts, user/posts)", 1, wrapped.size)
        assertEquals("bare-array shape (feed/list)", 1, bare.size)
        assertNotNull(bare.first().playUrl)
    }
}
