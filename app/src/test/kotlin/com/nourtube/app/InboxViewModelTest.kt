package com.nourtube.app

import com.nourtube.app.core.model.Video
import com.nourtube.app.feature.browse.SubscriptionsFeedCache
import com.nourtube.app.library.api.InboxStateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Covers [InboxViewModel.showUnseenDot]'s comparison of the shared [SubscriptionsFeedCache] against [InboxStateRepository.lastOpenedMillis]. */
@OptIn(ExperimentalCoroutinesApi::class)
class InboxViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeInboxStateRepository(lastOpenedMillis: Long) : InboxStateRepository {
        private val state = MutableStateFlow(lastOpenedMillis)
        override val lastOpenedMillis: Flow<Long> = state.asStateFlow()
        override suspend fun markOpened(nowMillis: Long) {
            state.value = nowMillis
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `no unseen dot when nothing has ever been fetched`() = runTest {
        val viewModel = InboxViewModel(FakeInboxStateRepository(0L), SubscriptionsFeedCache())

        assertFalse(viewModel.showUnseenDot.value)
    }

    @Test
    fun `unseen dot shows when the cache's newest upload is newer than lastOpenedMillis`() = runTest {
        val cache = SubscriptionsFeedCache()
        cache.recordFeed(listOf(Video("v", "t", "c", "", 1, uploadedAtMillis = 500)))
        val viewModel = InboxViewModel(FakeInboxStateRepository(lastOpenedMillis = 200L), cache)

        assertTrue(viewModel.showUnseenDot.value)
    }

    @Test
    fun `no unseen dot when lastOpenedMillis is already newer than or equal to the cache`() = runTest {
        val cache = SubscriptionsFeedCache()
        cache.recordFeed(listOf(Video("v", "t", "c", "", 1, uploadedAtMillis = 500)))
        val viewModel = InboxViewModel(FakeInboxStateRepository(lastOpenedMillis = 500L), cache)

        assertFalse(viewModel.showUnseenDot.value)
    }
}
