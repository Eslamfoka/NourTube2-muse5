package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nourtube.app.library.api.shouldRefreshFeed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The persisted subscriptions feed (v1.11.8) and the rule deciding when to re-fetch it.
 *
 * Refreshing costs one channel extraction per subscribed channel -- twenty round trips for the
 * owner -- so the cache is what lets the page render instantly, and [shouldRefreshFeed] is what
 * stops the app paying that cost on every single open.
 */
class SubscriptionsFeedStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    // --- shouldRefreshFeed ------------------------------------------------------------------

    @Test
    fun `a feed that has never been assembled must refresh`() {
        assertTrue(shouldRefreshFeed(lastRefreshedAtMillis = 0L, nowMillis = now))
    }

    @Test
    fun `a feed refreshed a minute ago is left alone`() {
        assertFalse(shouldRefreshFeed(lastRefreshedAtMillis = now - minute, nowMillis = now))
    }

    @Test
    fun `a feed refreshed eleven minutes ago is stale`() {
        assertTrue(shouldRefreshFeed(lastRefreshedAtMillis = now - 11 * minute, nowMillis = now))
    }

    @Test
    fun `exactly at the threshold counts as stale`() {
        assertTrue(shouldRefreshFeed(lastRefreshedAtMillis = now - 10 * minute, nowMillis = now))
    }

    @Test
    fun `a timestamp in the future reads as fresh, not stale`() {
        // A clock change or a restore from a device set ahead. Reading it as stale would refresh
        // on every open until real time caught up -- the worst reading of an unreliable clock.
        assertFalse(shouldRefreshFeed(lastRefreshedAtMillis = now + 60 * minute, nowMillis = now))
    }

    // --- the store --------------------------------------------------------------------------

    @Test
    fun `an unsaved feed is empty and never refreshed`() = runTest {
        val store = SubscriptionsFeedStoreImpl(newDataStore())

        assertEquals(emptyList<String>(), store.feed.first().map { it.id })
        assertEquals(0L, store.lastRefreshedAtMillis.first())
    }

    @Test
    fun `saving stores the feed and stamps the time together`() = runTest {
        val store = SubscriptionsFeedStoreImpl(newDataStore())

        store.save(listOf(sampleVideo("a"), sampleVideo("b")), now)

        assertEquals(listOf("a", "b"), store.feed.first().map { it.id })
        assertEquals(now, store.lastRefreshedAtMillis.first())
    }

    @Test
    fun `saving dedupes by video id`() = runTest {
        val store = SubscriptionsFeedStoreImpl(newDataStore())

        store.save(listOf(sampleVideo("a"), sampleVideo("a"), sampleVideo("b")), now)

        assertEquals(listOf("a", "b"), store.feed.first().map { it.id })
    }

    @Test
    fun `the cached feed survives reopening the app`() = runTest {
        val dataStore = newDataStore()
        SubscriptionsFeedStoreImpl(dataStore).save(listOf(sampleVideo("a")), now)

        val reopened = SubscriptionsFeedStoreImpl(dataStore)

        assertEquals(listOf("a"), reopened.feed.first().map { it.id })
        assertEquals(now, reopened.lastRefreshedAtMillis.first())
    }

    @Test
    fun `trimToWindow drops entries that have aged out`() = runTest {
        val store = SubscriptionsFeedStoreImpl(newDataStore())
        val hour = 60 * minute
        store.save(
            listOf(
                sampleVideo("fresh", uploadedAtMillis = now - hour),
                sampleVideo("stale", uploadedAtMillis = now - 100 * hour),
            ),
            now,
        )

        store.trimToWindow(nowMillis = now, windowMs = 48 * hour)

        assertEquals(listOf("fresh"), store.feed.first().map { it.id })
    }

    @Test
    fun `trimToWindow drops an entry whose upload time is unknown`() = runTest {
        val store = SubscriptionsFeedStoreImpl(newDataStore())
        store.save(listOf(sampleVideo("unknown", uploadedAtMillis = null)), now)

        store.trimToWindow(nowMillis = now, windowMs = 48 * 60 * minute)

        assertEquals(emptyList<String>(), store.feed.first().map { it.id })
    }

    @Test
    fun `trimming is not a refresh and must not restamp the time`() = runTest {
        // Stamping here would tell the app the feed had just been re-fetched when it had only
        // been pruned, suppressing a real refresh for ten minutes.
        val store = SubscriptionsFeedStoreImpl(newDataStore())
        store.save(listOf(sampleVideo("a")), now)

        store.trimToWindow(nowMillis = now + 100 * minute, windowMs = 48 * 60 * minute)

        assertEquals(now, store.lastRefreshedAtMillis.first())
    }
}
