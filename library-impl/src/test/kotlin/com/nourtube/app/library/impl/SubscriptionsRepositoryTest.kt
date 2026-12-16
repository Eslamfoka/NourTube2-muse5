package com.nourtube.app.library.impl

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import app.cash.turbine.test
import com.nourtube.app.library.api.SubscribedChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubscriptionsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore() = PreferenceDataStoreFactory.create(
        produceFile = { tempFolder.newFile("test_${System.nanoTime()}.preferences_pb") },
    )

    private fun channel(id: String, subscribedAtMillis: Long) = SubscribedChannel(
        channelId = id,
        name = "Channel $id",
        avatarUrl = "https://example.com/$id.jpg",
        subscribedAtMillis = subscribedAtMillis,
    )

    @Test
    fun `subscriptions is empty before any subscribe`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        assertEquals(emptyList<SubscribedChannel>(), repository.subscriptions.first())
    }

    @Test
    fun `subscribe adds channel and observe reflects it, newest-subscribed first`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        repository.subscribe(channel("a", 1_000L))
        repository.subscribe(channel("b", 2_000L))

        val result = repository.subscriptions.first()
        assertEquals(listOf("b", "a"), result.map { it.channelId })
    }

    @Test
    fun `subscribe is idempotent by channelId`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        repository.subscribe(channel("a", 1_000L))
        repository.subscribe(channel("a", 5_000L))

        val result = repository.subscriptions.first()
        assertEquals(1, result.size)
        assertEquals(5_000L, result.single().subscribedAtMillis)
    }

    @Test
    fun `unsubscribe removes the channel`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))

        repository.unsubscribe("a")

        assertEquals(emptyList<SubscribedChannel>(), repository.subscriptions.first())
    }

    @Test
    fun `isSubscribed flips true then false`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        assertFalse(repository.isSubscribed("a").first())

        repository.subscribe(channel("a", 1_000L))
        assertTrue(repository.isSubscribed("a").first())

        repository.unsubscribe("a")
        assertFalse(repository.isSubscribed("a").first())
    }

    @Test
    fun `corrupt subscriptions json decodes to empty list instead of crashing`() = runTest {
        val dataStore = newDataStore()
        dataStore.edit { prefs -> prefs[KEY_SUBSCRIPTIONS] = "not json at all" }
        val repository = SubscriptionsRepositoryImpl(dataStore)

        assertEquals(emptyList<SubscribedChannel>(), repository.subscriptions.first())
    }

    // ---- subscribeAll (batch subscribe -- see the O(n^2) import-cascade fix) ----

    @Test
    fun `subscribeAll adds every channel, observe reflects them all`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        repository.subscribeAll(listOf(channel("a", 3_000L), channel("b", 2_000L), channel("c", 1_000L)))

        val result = repository.subscriptions.first()
        assertEquals(setOf("a", "b", "c"), result.map { it.channelId }.toSet())
    }

    @Test
    fun `subscribeAll performs exactly one DataStore write -- one emission for the whole batch`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        repository.subscriptions.test {
            assertEquals(emptyList<SubscribedChannel>(), awaitItem())

            repository.subscribeAll(listOf(channel("a", 3_000L), channel("b", 2_000L), channel("c", 1_000L)))

            val afterBatch = awaitItem()
            assertEquals(setOf("a", "b", "c"), afterBatch.map { it.channelId }.toSet())
            // If subscribeAll wrote once per channel (the O(n^2) bug this method exists to fix),
            // two more emissions would be pending here.
            expectNoEvents()

            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `subscribeAll dedupes a channelId repeated within the same batch, keeping the last occurrence`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        repository.subscribeAll(
            listOf(
                SubscribedChannel("a", "First", "https://example.com/first.jpg", 1_000L),
                SubscribedChannel("a", "Second", "https://example.com/second.jpg", 2_000L),
            ),
        )

        val result = repository.subscriptions.first()
        assertEquals(1, result.size)
        assertEquals("Second", result.single().name)
        assertEquals(2_000L, result.single().subscribedAtMillis)
    }

    @Test
    fun `subscribeAll merges with pre-existing subscriptions, overwriting duplicates by channelId`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))

        repository.subscribeAll(listOf(channel("a", 5_000L), channel("b", 4_000L)))

        val result = repository.subscriptions.first()
        assertEquals(2, result.size)
        assertEquals(5_000L, result.single { it.channelId == "a" }.subscribedAtMillis)
        assertEquals(listOf("a", "b"), result.map { it.channelId }) // newest-subscribed first
    }

    @Test
    fun `subscribeAll with an empty list is a no-op -- no write, no emission`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))

        repository.subscriptions.test {
            assertEquals(listOf("a"), awaitItem().map { it.channelId })

            repository.subscribeAll(emptyList())

            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    // --- v1.11.8: manual channel ordering -------------------------------------------------

    @Test
    fun `channelOrder is empty until the user reorders`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))

        assertEquals(emptyList<String>(), repository.channelOrder.first())
    }

    @Test
    fun `setChannelOrder drives the order subscriptions is emitted in`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))
        repository.subscribe(channel("b", 2_000L))
        repository.subscribe(channel("c", 3_000L))
        // Without an order this emits c, b, a (newest-subscribed first).

        repository.setChannelOrder(listOf("a", "c", "b"))

        assertEquals(listOf("a", "c", "b"), repository.subscriptions.first().map { it.channelId })
    }

    @Test
    fun `the custom order survives a new repository over the same store`() = runTest {
        val dataStore = newDataStore()
        SubscriptionsRepositoryImpl(dataStore).apply {
            subscribe(channel("a", 1_000L))
            subscribe(channel("b", 2_000L))
            setChannelOrder(listOf("a", "b"))
        }

        // A fresh instance is what the next app launch constructs.
        val reopened = SubscriptionsRepositoryImpl(dataStore)

        assertEquals(listOf("a", "b"), reopened.channelOrder.first())
        assertEquals(listOf("a", "b"), reopened.subscriptions.first().map { it.channelId })
    }

    @Test
    fun `unsubscribing a channel named in the order leaves the rest intact`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))
        repository.subscribe(channel("b", 2_000L))
        repository.setChannelOrder(listOf("a", "b"))

        repository.unsubscribe("a")

        assertEquals(listOf("b"), repository.subscriptions.first().map { it.channelId })
    }

    @Test
    fun `a channel subscribed after the order was saved still appears`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())
        repository.subscribe(channel("a", 1_000L))
        repository.setChannelOrder(listOf("a"))

        repository.subscribe(channel("new", 9_000L))

        assertEquals(listOf("a", "new"), repository.subscriptions.first().map { it.channelId })
    }

    @Test
    fun `setChannelOrder collapses a repeated id`() = runTest {
        val repository = SubscriptionsRepositoryImpl(newDataStore())

        repository.setChannelOrder(listOf("a", "a", "b"))

        assertEquals(listOf("a", "b"), repository.channelOrder.first())
    }
}
