package com.nourtube.app

import com.nourtube.app.library.api.ProfileRepository
import com.nourtube.app.library.api.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Covers the `loaded` derivation this ViewModel adds on top of [ProfileRepository.profile] --
 * the mechanism [NourTubeApp] relies on to avoid flashing onboarding before DataStore's first
 * read completes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppShellViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** A replay=1 SharedFlow never emits to `stateIn` until [emitLoaded] is called, modeling DataStore's not-yet-loaded state. */
    private class FakeProfileRepository : ProfileRepository {
        private val flow = MutableSharedFlow<UserProfile?>(replay = 1)
        override val profile: Flow<UserProfile?> = flow
        override suspend fun save(profile: UserProfile) {
            flow.emit(profile)
        }
        suspend fun emitLoaded(profile: UserProfile?) = flow.emit(profile)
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
    fun `profile is null and not loaded before the repository emits`() = runTest {
        val viewModel = AppShellViewModel(FakeProfileRepository())

        assertFalse(viewModel.loaded.value)
        assertNull(viewModel.profile.value)
    }

    @Test
    fun `loaded becomes true once the repository emits, even when the profile is still null`() = runTest {
        val repository = FakeProfileRepository()
        val viewModel = AppShellViewModel(repository)

        repository.emitLoaded(null)

        assertTrue(viewModel.loaded.value)
        assertNull(viewModel.profile.value)
    }

    @Test
    fun `profile reflects the repository's emitted value once loaded`() = runTest {
        val repository = FakeProfileRepository()
        val viewModel = AppShellViewModel(repository)
        val profile = UserProfile("Nour", "nour@example.com", true)

        repository.emitLoaded(profile)

        assertTrue(viewModel.loaded.value)
        assertEquals(profile, viewModel.profile.value)
    }
}
