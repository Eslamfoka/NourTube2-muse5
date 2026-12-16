package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [kidsFilteredFeed] — the rule that keeps a non-approved video out of the Kids feed no matter
 * which path produced the list (cache, refresh, collaboration re-upload, "Continue watching").
 */
class KidsFeedFilterTest {

    private val approved = KIDS_CHANNEL_CATALOG.first().channelId
    private val alsoApproved = KIDS_CHANNEL_CATALOG[1].channelId
    private val general = "https://www.youtube.com/channel/UCgeneral0000000000000"

    private fun video(id: String, channelId: String?) = Video(
        id = id,
        title = id,
        channelName = "c",
        thumbnailUrl = "",
        durationSeconds = 10,
        channelId = channelId,
        uploadedAtMillis = 1_000L,
    )

    @Test
    fun `kids mode keeps only approved channels`() {
        val feed = listOf(
            video("kid1", approved),
            video("general", general),
            video("kid2", alsoApproved),
        )

        val result = kidsFilteredFeed(feed, kidsModeEnabled = true, allowedChannelIds = allowedKidsChannelIds(emptySet()))

        assertEquals(listOf("kid1", "kid2"), result.map { it.id })
    }

    /**
     * The direction that matters most: a cache full of the user's general subscriptions, read the
     * instant Kids Mode is switched on and before any refresh has run.
     */
    @Test
    fun `a cache of general videos yields nothing in kids mode`() {
        val cached = listOf(video("a", general), video("b", null), video("c", "https://www.youtube.com/channel/UCother00000000000000"))

        val result = kidsFilteredFeed(cached, kidsModeEnabled = true, allowedChannelIds = allowedKidsChannelIds(emptySet()))

        assertTrue(result.isEmpty())
    }

    /** Default-closed: an unknown channel is not a safe channel. */
    @Test
    fun `a video with no channel id is blocked in kids mode`() {
        val result = kidsFilteredFeed(
            listOf(video("unknown", null)),
            kidsModeEnabled = true,
            allowedChannelIds = allowedKidsChannelIds(emptySet()),
        )
        assertTrue(result.isEmpty())
        assertFalse(isChannelAllowedInKidsMode(null, allowedKidsChannelIds(emptySet())))
    }

    /**
     * Switching the mode off must restore the normal feed *as it was* — not reordered, not
     * re-filtered, not deduped again. Same instance is the strongest form of that promise.
     */
    @Test
    fun `kids mode off is a pass-through`() {
        val feed = listOf(video("a", general), video("b", null), video("c", approved))

        val result = kidsFilteredFeed(feed, kidsModeEnabled = false, allowedChannelIds = emptySet())

        assertSame(feed, result)
    }

    /** A channel the parent switched off in the picker stops passing the filter immediately. */
    @Test
    fun `a deselected approved channel is filtered out`() {
        val feed = listOf(video("kid1", approved), video("kid2", alsoApproved))

        val result = kidsFilteredFeed(
            feed,
            kidsModeEnabled = true,
            allowedChannelIds = allowedKidsChannelIds(setOf(approved)),
        )

        assertEquals(listOf("kid2"), result.map { it.id })
    }

    @Test
    fun `no channels selected means an empty kids feed, never a general one`() {
        val feed = listOf(video("kid1", approved), video("general", general))
        val allDisabled = KIDS_CHANNEL_CATALOG.map { it.channelId }.toSet()

        val result = kidsFilteredFeed(feed, kidsModeEnabled = true, allowedChannelIds = allowedKidsChannelIds(allDisabled))

        assertTrue(result.isEmpty())
    }

    @Test
    fun `filtering preserves order`() {
        val feed = listOf(video("c", alsoApproved), video("x", general), video("a", approved))

        val result = kidsFilteredFeed(feed, kidsModeEnabled = true, allowedChannelIds = allowedKidsChannelIds(emptySet()))

        assertEquals(listOf("c", "a"), result.map { it.id })
    }
}
