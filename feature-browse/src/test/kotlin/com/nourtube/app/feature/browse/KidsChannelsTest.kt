package com.nourtube.app.feature.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bundled kids catalogue, and the pure functions that derive the allowlist from it.
 *
 * These are **data-integrity** tests, not behaviour tests, and they exist because the catalogue is
 * hand-curated: a mistyped id is a channel that silently never loads, and a duplicated one is a
 * channel that appears twice in the picker with two switches for the same thing. Neither would fail
 * anywhere else — the feed would simply be quietly wrong, which is the hardest kind of wrong to
 * notice in a mode a parent is trusting.
 *
 * What these tests deliberately do NOT do is reach the network. Whether each id resolves and is
 * age-appropriate was verified against YouTube's public feeds when the list was compiled (all 37
 * answered 200; see `docs/KIDS_CHANNELS.md`); asserting that here would make the unit suite depend
 * on YouTube being up and on the owner's IP not being throttled — the exact fragility v1.11.3
 * records as having derailed a release.
 */
class KidsChannelsTest {

    @Test
    fun `catalogue holds at least the thirty channels the owner asked for`() {
        assertTrue(
            "expected 30+ approved channels, found ${KIDS_CHANNEL_CATALOG.size}",
            KIDS_CHANNEL_CATALOG.size >= 30,
        )
    }

    @Test
    fun `every channel id is a well-formed YouTube channel id`() {
        // UC + 22 chars of YouTube's base64url alphabet. A typo of any other shape is caught here
        // rather than by a channel that mysteriously never appears in the feed.
        val shape = Regex("^UC[A-Za-z0-9_-]{22}$")
        KIDS_CHANNEL_CATALOG.forEach { channel ->
            assertTrue("bad id: ${channel.id} (${channel.name})", shape.matches(channel.id))
        }
    }

    @Test
    fun `no channel appears twice`() {
        val ids = KIDS_CHANNEL_CATALOG.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `no channel name is blank`() {
        KIDS_CHANNEL_CATALOG.forEach { assertTrue(it.name.isNotBlank()) }
    }

    @Test
    fun `channelId is the canonical channel URL the rest of the app uses`() {
        val first = KIDS_CHANNEL_CATALOG.first()
        assertEquals("https://www.youtube.com/channel/${first.id}", first.channelId)
    }

    /**
     * Every category the picker renders has something in it. An empty shelf would draw a heading
     * with nothing under it, which reads as a loading bug.
     */
    @Test
    fun `every category has at least one channel`() {
        KidsCategory.entries.forEach { category ->
            assertTrue(
                "category $category is empty",
                KIDS_CHANNEL_CATALOG.any { it.category == category },
            )
        }
    }

    /** The brief names religious learning explicitly, so it is asserted rather than assumed. */
    @Test
    fun `religious learning is well represented`() {
        val religion = KIDS_CHANNEL_CATALOG.count { it.category == KidsCategory.RELIGION }
        assertTrue("expected several Quran/Islamic channels, found $religion", religion >= 5)
    }

    @Test
    fun `allowed ids default to the whole catalogue`() {
        assertEquals(KIDS_CHANNEL_CATALOG.size, KIDS_ALLOWED_CHANNEL_IDS.size)
        assertEquals(KIDS_CHANNEL_CATALOG.size, allowedKidsChannelIds(emptySet()).size)
    }

    @Test
    fun `a disabled channel leaves the active list and the allowlist`() {
        val dropped = KIDS_CHANNEL_CATALOG.first().channelId
        val active = activeKidsChannels(setOf(dropped))

        assertEquals(KIDS_CHANNEL_CATALOG.size - 1, active.size)
        assertFalse(active.any { it.channelId == dropped })
        assertFalse(dropped in allowedKidsChannelIds(setOf(dropped)))
    }

    /**
     * The stored preference names channels that are OFF, so an id that is no longer in the
     * catalogue (a channel removed in a later release) must not corrupt the result.
     */
    @Test
    fun `an unknown disabled id is ignored`() {
        val active = activeKidsChannels(setOf("https://www.youtube.com/channel/UCnot_in_catalogue00"))
        assertEquals(KIDS_CHANNEL_CATALOG.size, active.size)
    }

    /**
     * Feed order comes from the order of the list handed to `fetchSubscriptionsFeedWindow`, and
     * `subscribedAtMillis` descends so any newest-first consumer still sees catalogue order.
     */
    @Test
    fun `kidsSubscriptions preserves catalogue order`() {
        val now = 5_000_000L
        val subs = kidsSubscriptions(emptySet(), now)

        assertEquals(KIDS_CHANNEL_CATALOG.map { it.channelId }, subs.map { it.channelId })
        assertEquals(now, subs.first().subscribedAtMillis)
        assertTrue(subs.zipWithNext().all { (a, b) -> a.subscribedAtMillis > b.subscribedAtMillis })
    }

    @Test
    fun `kidsSubscriptions carries no avatar urls`() {
        // Nothing in the catalogue bundles images; the row renders names instead. Asserted so a
        // later "helpful" change doesn't start 37 image fetches on every open of Subscriptions.
        assertTrue(kidsSubscriptions(emptySet(), 0L).all { it.avatarUrl.isEmpty() })
    }
}
