package com.nourtube.app.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Facebook `/share/v/` links **do** expand — the app was simply asking with the wrong User-Agent.
 *
 * ## The measurement that overturns three releases of guidance
 *
 * `HANDOFF.md` recorded these links as "permanently unresolvable anonymously", and
 * [ResolveFailure.ShareLinkUnresolvable] was built on that. Re-probed against the owner's own live
 * share links on 2026-08-17:
 *
 * | User-Agent on `facebook.com/share/v/<id>/` | result |
 * |---|---|
 * | mobile Chrome (what [UrlExpander] sent) | **HTTP 400** |
 * | desktop Chrome | **HTTP 400** |
 * | `facebookexternalhit/1.1` | **HTTP 302 → `facebook.com/reel/<real id>/`** |
 *
 * And the expanded reel URL then resolves to a real `fbcdn.net` MP4 on the default cobalt instance.
 * So the whole chain works; the expansion step was failing at the first hop and everything
 * downstream was reporting the consequence.
 *
 * ## On privacy — nothing here is a bypass
 *
 * `facebookexternalhit` is Facebook's own **public Open Graph crawler** agent, the one every link
 * preview in every chat app already uses. It is served *public* metadata only: no login, no cookie,
 * no credential, no token. A private or login-walled video is not served to it either, and still
 * comes back as [ResolveFailure.LoginRequired]. This asks for exactly what a link preview asks for.
 */
class UrlExpanderAgentTest {

    private val shareLink = "https://www.facebook.com/share/v/1CfuECrRNt/"
    private val reelUrl = "https://www.facebook.com/reel/4683283088658769/"

    @Test
    fun `the facebook crawler agent is among the agents tried`() {
        assertTrue(
            EXPANSION_USER_AGENTS.toString(),
            EXPANSION_USER_AGENTS.any { it.startsWith("facebookexternalhit/") },
        )
    }

    /** The ordinary browser agent stays first: it is what every non-Facebook shortener expects. */
    @Test
    fun `a browser agent is tried before the crawler agent`() {
        val browser = EXPANSION_USER_AGENTS.indexOfFirst { it.contains("Mozilla/5.0") }
        val crawler = EXPANSION_USER_AGENTS.indexOfFirst { it.startsWith("facebookexternalhit/") }
        assertTrue("both agents must be present: $EXPANSION_USER_AGENTS", browser >= 0 && crawler >= 0)
        assertTrue("browser agent should come first", browser < crawler)
    }

    /**
     * The rule that fixes the bug: when the first agent gets no redirect (Facebook answers 400 to
     * it), the next agent is tried rather than the whole expansion giving up.
     */
    @Test
    fun `an agent that gets no redirect falls through to the next one`() {
        val attempted = mutableListOf<String>()
        val location = firstRedirect(shareLink, listOf("browser", "crawler")) { _, agent ->
            attempted += agent
            if (agent == "crawler") reelUrl else null
        }
        assertEquals(reelUrl, location)
        assertEquals(listOf("browser", "crawler"), attempted)
    }

    /** The first agent that works wins, and no further request is made. */
    @Test
    fun `a redirect on the first agent costs no second request`() {
        val attempted = mutableListOf<String>()
        val location = firstRedirect("https://fb.watch/abc/", listOf("browser", "crawler")) { _, agent ->
            attempted += agent
            "https://www.facebook.com/watch/?v=123"
        }
        assertEquals("https://www.facebook.com/watch/?v=123", location)
        assertEquals(listOf("browser"), attempted)
    }

    /** A URL that genuinely does not redirect still returns null once every agent has been tried. */
    @Test
    fun `a link that redirects for nobody returns null`() {
        val attempted = mutableListOf<String>()
        val location = firstRedirect("https://example.com/page", listOf("browser", "crawler")) { _, agent ->
            attempted += agent
            null
        }
        assertNull(location)
        assertEquals(listOf("browser", "crawler"), attempted)
    }
}
