package com.nourtube.app.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.nourtube.app.R
import com.nourtube.app.core.ui.text.UiText

/**
 * Login + parental-lock coverage for the slimmed IptvViewModel (Round 7 review pass: the legacy
 * TabRow browser's category/channel/movie/series machinery was removed from the ViewModel — those
 * flows are covered by IptvCatalogRepositoryTest / IptvBrowseViewModelTest now).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IptvViewModelTest {

    private class FakeStore(initial: IptvCredentials? = null) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        var savedAccountInfo: IptvAccountInfo? = null
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
        override suspend fun saveAccountInfo(info: IptvAccountInfo) { savedAccountInfo = info }
    }

    private class FakeSource(
        val loginResult: Boolean = true,
        val account: IptvAccountInfo? = null,
    ) : IptvSource {
        override suspend fun login() = loginResult
        override suspend fun accountInfo(): IptvAccountInfo? = account
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> = emptyList()
        override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = "http://x/movie/u/p/${movie.streamId}.${movie.containerExtension}"
        override fun episodeUrl(episode: IptvEpisode) =
            "http://x/series/u/p/${episode.id}.${episode.containerExtension}"
    }

    private class FakeFactory(private val source: IptvSource) : IptvSourceFactory {
        override fun create(credentials: IptvCredentials) = source
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `login rejects blank input without hitting the source`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore())
        vm.login(server = "  ", username = "", password = "")
        assertEquals(UiText.res(R.string.iptv_login_missing_fields), vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `login with a blank password is rejected client-side`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore())
        vm.login(server = "host:8080", username = "user", password = "")
        assertEquals(UiText.res(R.string.iptv_login_missing_fields), vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `successful login saves normalized credentials`() = runTest {
        val store = FakeStore()
        val vm = IptvViewModel(FakeFactory(FakeSource()), store)
        vm.login(server = "host:8080", username = "user", password = "pass")
        assertEquals(IptvCredentials("http://host:8080", "user", "pass"), store.state.value)
        assertNull(vm.loginError.value)
    }

    @Test
    fun `successful login also persists the account info (expiration + username)`() = runTest {
        val store = FakeStore()
        val source = FakeSource(loginResult = true, account = IptvAccountInfo("user", 1786579200L))
        val vm = IptvViewModel(FakeFactory(source), store)
        vm.login(server = "host:8080", username = "user", password = "pass")
        assertEquals(IptvAccountInfo("user", 1786579200L), store.savedAccountInfo)
    }

    @Test
    fun `failed login surfaces an error and saves nothing`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource(loginResult = false)), FakeStore())
        vm.login(server = "host", username = "user", password = "bad")
        assertEquals(UiText.res(R.string.iptv_login_failed), vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `https login failure falls back to http and saves the http credentials`() = runTest {
        // Real on-device finding: a valid Xtream account failed login purely because the portal is
        // HTTP-only and the user typed https://. Retry once over http:// before surfacing an error.
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials) =
                FakeSource(loginResult = credentials.serverUrl.startsWith("http://"))
        }
        val store = FakeStore()
        val vm = IptvViewModel(factory, store)
        vm.login(server = "https://host", username = "user", password = "pass")
        assertEquals(IptvCredentials("http://host", "user", "pass"), store.state.value)
        assertNull(vm.loginError.value)
    }

    @Test
    fun `plain http failure gets no extra attempt`() = runTest {
        var attempts = 0
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource {
                attempts++
                return FakeSource(loginResult = false)
            }
        }
        val store = FakeStore()
        val vm = IptvViewModel(factory, store)
        vm.login(server = "http://host", username = "user", password = "pass")
        assertEquals(1, attempts)
        // Asserts the *failed login* wasn't persisted, rather than that the store is empty: in the
        // `shared` flavour IptvViewModel seeds the bundled account on construction, so a fresh view
        // model legitimately has credentials before login is ever called. Checking the username is
        // what this test actually cares about, and it holds in both flavours.
        assertNotEquals("user", store.state.value?.username)
    }

    @Test
    fun `logout clears credentials and re-locks the parental session`() = runTest {
        val store = FakeStore(IptvCredentials("http://host", "u", "p"))
        val parental = InMemoryIptvParentalStore().apply { }
        val session = IptvParentalSession()
        val vm = IptvViewModel(FakeFactory(FakeSource()), store, parental, session)
        parental.setPin("1234")
        vm.unlockAdultContent("1234")
        assertTrue(session.adultUnlocked.value)

        vm.logout()
        assertNull(store.state.value)
        assertFalse(session.adultUnlocked.value)
    }

    @Test
    fun `unlockAdultContent accepts the right PIN app-wide and rejects the wrong one`() = runTest {
        val parental = InMemoryIptvParentalStore()
        val session = IptvParentalSession()
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore(), parental, session)
        vm.setParentalPin("4321")

        vm.unlockAdultContent("0000")
        assertEquals(UiText.res(R.string.iptv_parental_wrong_pin), vm.parentalError.value)
        assertFalse(session.adultUnlocked.value)

        vm.unlockAdultContent("4321")
        assertNull(vm.parentalError.value)
        assertTrue(session.adultUnlocked.value)

        vm.lockAdultContent()
        assertFalse(session.adultUnlocked.value)
    }

    @Test
    fun `clearParentalPin turns the lock off and resets the session`() = runTest {
        val parental = InMemoryIptvParentalStore()
        val session = IptvParentalSession()
        val vm = IptvViewModel(FakeFactory(FakeSource()), FakeStore(), parental, session)
        vm.setParentalPin("4321")
        vm.unlockAdultContent("4321")
        vm.clearParentalPin()
        assertNull(vm.parentalPin.value)
        assertFalse(session.adultUnlocked.value)
    }
}
