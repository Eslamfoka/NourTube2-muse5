package com.nourtube.app.onboarding

import com.nourtube.app.library.api.ProfileRepository
import com.nourtube.app.library.api.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeProfileRepository : ProfileRepository {
        var saved: UserProfile? = null
            private set
        override val profile: Flow<UserProfile?> = flowOf(null)
        override suspend fun save(profile: UserProfile) {
            saved = profile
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
    fun `completeSignIn with an email saves a signed-in profile`() = runTest {
        val repository = FakeProfileRepository()
        val viewModel = OnboardingViewModel(repository)

        viewModel.completeSignIn(displayName = "nour", email = "nour@example.com")

        assertEquals(UserProfile("nour", "nour@example.com", true), repository.saved)
    }

    @Test
    fun `completeSignIn without an email saves a not-signed-in profile`() = runTest {
        val repository = FakeProfileRepository()
        val viewModel = OnboardingViewModel(repository)

        viewModel.completeSignIn(displayName = "Manual Name", email = null)

        assertEquals(UserProfile("Manual Name", null, false), repository.saved)
    }

    @Test
    fun `skip saves a guest profile`() = runTest {
        val repository = FakeProfileRepository()
        val viewModel = OnboardingViewModel(repository)

        viewModel.skip()

        assertEquals(UserProfile("Guest", null, false), repository.saved)
    }
}
