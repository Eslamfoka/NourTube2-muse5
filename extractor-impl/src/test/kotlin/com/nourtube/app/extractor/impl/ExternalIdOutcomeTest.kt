package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fix for "TikTok / Facebook / Instagram links download but do not PLAY".
 *
 * ## The root cause this pins
 *
 * [ExternalVideoRegistry] is an in-memory map, and `rehydrate` was called from exactly one place --
 * `LinksViewModel.init` -- which is a `@HiltViewModel`, so it only ever ran while the **Links &
 * Shared screen** was open. After Android killed the backgrounded app (routine), the registry was
 * empty until the user happened to visit that one screen.
 *
 * The two paths then diverged exactly there:
 *
 * - **Downloading** reads `item.playUrl` straight off the persisted store. No registry. Worked.
 * - **Playing** goes `ext_<sha1>` -> `NewPipeStreamResolver.resolveStream` -> registry lookup ->
 *   **null** -> fell through to `fetchStreamInfo("ext_abc123")`, i.e. it asked NewPipe to extract a
 *   *YouTube* video whose id was `ext_abc123`. That fails, with a YouTube-flavoured error that
 *   never mentions the real problem.
 *
 * Which is precisely the reported symptom: saved links download but will not play, and the CDN was
 * never even contacted -- so the User-Agent probe that was run against the CDNs could not have found
 * anything, and indeed found nothing.
 *
 * Two properties are pinned here:
 *  1. an external id whose entry is missing must **never** reach NewPipe extraction;
 *  2. it must report a *recoverable* reason, because it is recoverable -- the page URL is still
 *     known and re-resolving fetches a fresh stream.
 */
class ExternalIdOutcomeTest {

    private val pageUrl = "https://www.facebook.com/watch/?v=987654321"
    private val externalId = ExternalVideoRegistry.idFor(pageUrl)

    @Test
    fun `a registered external id resolves to its stream`() {
        val video = ExternalVideo("https://video.xx.fbcdn.net/v.mp4", "A reel")
        val outcome = externalIdOutcome(externalId) { video }
        assertTrue(outcome.toString(), outcome is ExternalIdOutcome.Registered)
        assertEquals(video, (outcome as ExternalIdOutcome.Registered).video)
    }

    /** The regression guard: this is the case that used to be handed to the YouTube extractor. */
    @Test
    fun `an external id missing from the registry never falls through to extraction`() {
        val outcome = externalIdOutcome(externalId) { null }
        assertEquals(ExternalIdOutcome.MissingFromRegistry, outcome)
    }

    @Test
    fun `an ordinary youtube id still goes to the extractor`() {
        assertEquals(ExternalIdOutcome.NotExternal, externalIdOutcome("dQw4w9WgXcQ") { null })
    }

    /**
     * A YouTube id must not be sent to the registry at all -- the lookup here throws, so the test
     * fails loudly if the order of the checks is ever inverted.
     */
    @Test
    fun `a youtube id is not looked up in the registry`() {
        assertEquals(
            ExternalIdOutcome.NotExternal,
            externalIdOutcome("dQw4w9WgXcQ") { error("the registry must not be consulted for a YouTube id") },
        )
    }

    @Test
    fun `the missing-entry message is recoverable and names no wrong cause`() {
        val message = externalStreamMissingMessage().lowercase()
        assertTrue(message, message.isNotBlank())
        // It is not private, not deleted, and not a YouTube problem -- claiming any of those is the
        // class of defect that sent the owner chasing the wrong thing for three releases.
        assertTrue(message, !message.contains("private"))
        assertTrue(message, !message.contains("deleted"))
        assertTrue(message, !message.contains("youtube"))
    }
}
