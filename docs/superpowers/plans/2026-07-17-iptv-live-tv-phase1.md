# IPTV Phase 1 — Live TV Tab (Xtream + libVLC) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship a 6th "Live TV" bottom-nav tab that logs into an Xtream Codes IPTV portal, lists live categories/channels, and plays a selected channel in a dedicated libVLC player that reliably handles IPTV streams.

**Architecture:** Reuse the existing untracked `iptv/` logic (models, HTTP client, credential store) behind a new `IptvSource` interface so Phase 4's M3U/Stalker protocols slot in later. The ViewModel drives login + category/channel lists with explicit loading/empty/error states. Channel playback navigates to a separate libVLC-based player screen (isolated in `:app`; the Media3 `:player` module is untouched). Pure logic is TDD'd with JVM unit tests; native/Compose pieces are verified by build + manual run.

**Tech Stack:** Kotlin, Jetpack Compose, Hilt, DataStore, Coil 3, kotlinx-coroutines, libVLC (`org.videolan.android:libvlc-all`). Tests: JUnit4 + kotlinx-coroutines-test + Turbine.

## Global Constraints

- minSdk **26**, targetSdk/compileSdk **34**, Java/jvmTarget **17** (copied from `app/build.gradle.kts`).
- Dependencies go through the version catalog `gradle/libs.versions.toml`, referenced as `libs.*` in `app/build.gradle.kts`. Repos available: `google()`, `mavenCentral()`, `jitpack.io`.
- Hilt DI: modules are `@Module @InstallIn(SingletonComponent::class)`; interface→impl uses `@Binds` in an `abstract class` (see `com.nourtube.app.vpn.VpnModule`).
- Package for all new code: `com.nourtube.app.iptv` under `app/src/main/kotlin/...`. Tests under `app/src/test/kotlin/com/nourtube/app/iptv/`.
- Parser discipline: pure helpers stay Android-free and unit-tested (matches `IptvModels`/`parseVpnServers`).
- **Live stream URLs default to `.ts`** (not `.m3u8`) — the native Xtream live transport libVLC handles best.
- The app splits the APK per ABI (`splits { abi { ... } }`) — do not remove this; it keeps libVLC's per-install native size to one architecture.
- Every commit must leave the project compiling (the `iptv/` files are in `src/main`, so they always participate in the build).

---

## Existing code (reused as-is unless a task says otherwise)

- `app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt` — `IptvCredentials`, `IptvCategory`, `IptvChannel`; `parseXtreamAuthSuccess`, `parseXtreamCategories`, `parseXtreamLiveStreams`, `normalizeIptvServerUrl`, `xtreamApiUrl`, `xtreamLiveStreamUrl`.
- `app/src/main/kotlin/com/nourtube/app/iptv/XtreamApi.kt` — `@Singleton class XtreamApi @Inject constructor()` with `suspend login/getLiveCategories/getLiveStreams`.
- `app/src/main/kotlin/com/nourtube/app/iptv/IptvCredentialStore.kt` — DataStore-backed credential store (becomes an interface in Task 2).
- `app/src/main/kotlin/com/nourtube/app/iptv/IptvViewModel.kt` — current VM (reworked in Task 3; the `ExternalVideoRegistry` dependency is removed).

---

### Task 1: Default live URL to `.ts` + unit-test the pure Xtream helpers

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt` (the `xtreamLiveStreamUrl` default extension)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvModelsTest.kt` (create)

**Interfaces:**
- Consumes: nothing (pure functions already exist).
- Produces: `xtreamLiveStreamUrl(credentials, streamId, extension = "ts")` — used by Task 2's `XtreamIptvSource` and Task 4's player VM.

- [ ] **Step 1: Write the failing tests**

Create `app/src/test/kotlin/com/nourtube/app/iptv/IptvModelsTest.kt`:

```kotlin
package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvModelsTest {

    private val creds = IptvCredentials("http://host:8080", "user", "pass")

    @Test
    fun `live stream url defaults to ts`() {
        assertEquals(
            "http://host:8080/live/user/pass/123.ts",
            xtreamLiveStreamUrl(creds, "123"),
        )
    }

    @Test
    fun `live stream url honors an explicit extension`() {
        assertEquals(
            "http://host:8080/live/user/pass/123.m3u8",
            xtreamLiveStreamUrl(creds, "123", extension = "m3u8"),
        )
    }

    @Test
    fun `normalize adds scheme and strips slash and player_api`() {
        assertEquals("http://host:8080", normalizeIptvServerUrl("host:8080/"))
        assertEquals("http://host:8080", normalizeIptvServerUrl("http://host:8080/player_api.php"))
        assertEquals("", normalizeIptvServerUrl("   "))
    }

    @Test
    fun `api url builds login and action urls`() {
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass",
            xtreamApiUrl(creds),
        )
        assertEquals(
            "http://host:8080/player_api.php?username=user&password=pass&action=get_live_streams&category_id=5",
            xtreamApiUrl(creds, action = "get_live_streams", categoryId = "5"),
        )
    }

    @Test
    fun `auth success requires auth 1 and a non-blocked status`() {
        assertTrue(parseXtreamAuthSuccess("""{"user_info":{"auth":1,"status":"Active"}}"""))
        assertTrue(parseXtreamAuthSuccess("""{"user_info":{"auth":1}}"""))
        assertFalse(parseXtreamAuthSuccess("""{"user_info":{"auth":0}}"""))
        assertFalse(parseXtreamAuthSuccess("""{"user_info":{"auth":1,"status":"Banned"}}"""))
        assertFalse(parseXtreamAuthSuccess("not json"))
    }

    @Test
    fun `parses categories and drops blank entries`() {
        val json = """[{"category_id":"1","category_name":"News"},{"category_id":"","category_name":"X"}]"""
        assertEquals(listOf(IptvCategory("1", "News")), parseXtreamCategories(json))
    }

    @Test
    fun `parses live streams and drops entries with no stream id`() {
        val json = """[{"stream_id":123,"name":"CNN","stream_icon":"http://logo","category_id":"1"},{"name":"noid"}]"""
        assertEquals(
            listOf(IptvChannel("123", "CNN", "http://logo", "1")),
            parseXtreamLiveStreams(json),
        )
    }
}
```

- [ ] **Step 2: Run the tests to verify the `.ts` test fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.IptvModelsTest"`
Expected: FAIL on `live stream url defaults to ts` (actual ends in `.m3u8`); the other tests PASS.

- [ ] **Step 3: Change the default extension to `.ts`**

In `app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt`, change the `xtreamLiveStreamUrl` signature default from `"m3u8"` to `"ts"`:

```kotlin
fun xtreamLiveStreamUrl(credentials: IptvCredentials, streamId: String, extension: String = "ts"): String =
    "${credentials.serverUrl}/live/${credentials.username.urlEncoded()}/${credentials.password.urlEncoded()}/$streamId.$extension"
```

Also update its KDoc so it no longer claims HLS/`.m3u8` is the default (say `.ts` MPEG-TS is the default, which libVLC plays natively).

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.IptvModelsTest"`
Expected: PASS (all 7).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt \
        app/src/test/kotlin/com/nourtube/app/iptv/IptvModelsTest.kt
git commit -m "IPTV: default live URLs to .ts + unit-test the Xtream helpers"
```

---

### Task 2: `IptvSource` seam, Xtream impl, credential-store interface, Hilt bindings

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvSource.kt`
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/XtreamIptvSource.kt`
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModule.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvCredentialStore.kt` (extract interface + rename class)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/XtreamIptvSourceTest.kt` (create)

**Interfaces:**
- Consumes: `XtreamApi`, `IptvCredentials`, `IptvCategory`, `IptvChannel`, `xtreamLiveStreamUrl` (Task 1).
- Produces:
  - `interface IptvSource { suspend fun login(): Boolean; suspend fun liveCategories(): List<IptvCategory>; suspend fun liveStreams(categoryId: String?): List<IptvChannel>; fun liveStreamUrl(channel: IptvChannel): String }`
  - `interface IptvSourceFactory { fun create(credentials: IptvCredentials): IptvSource }`
  - `interface IptvCredentialStore { val credentials: Flow<IptvCredentials?>; suspend fun save(credentials: IptvCredentials); suspend fun clear() }`
  - impls `XtreamIptvSource`, `XtreamIptvSourceFactory`, `DataStoreIptvCredentialStore` — all consumed by Tasks 3–4 via Hilt.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/kotlin/com/nourtube/app/iptv/XtreamIptvSourceTest.kt`:

```kotlin
package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class XtreamIptvSourceTest {

    @Test
    fun `liveStreamUrl builds the ts url for the channel`() {
        val creds = IptvCredentials("http://host:8080", "user", "pass")
        val source = XtreamIptvSource(creds, XtreamApi())
        val channel = IptvChannel(streamId = "42", name = "CNN", iconUrl = null, categoryId = "1")
        assertEquals("http://host:8080/live/user/pass/42.ts", source.liveStreamUrl(channel))
    }
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.XtreamIptvSourceTest"`
Expected: FAIL to compile — `XtreamIptvSource` does not exist yet.

- [ ] **Step 3: Create the `IptvSource` interfaces**

Create `app/src/main/kotlin/com/nourtube/app/iptv/IptvSource.kt`:

```kotlin
package com.nourtube.app.iptv

/**
 * The IPTV portal seam. Phase 1 has one implementation ([XtreamIptvSource]); Phase 4 adds M3U and
 * Stalker implementations behind this same interface without touching the ViewModel or UI.
 */
interface IptvSource {
    suspend fun login(): Boolean
    suspend fun liveCategories(): List<IptvCategory>
    suspend fun liveStreams(categoryId: String?): List<IptvChannel>
    fun liveStreamUrl(channel: IptvChannel): String
}

/** Builds an [IptvSource] for a set of credentials. Injected into the ViewModel so tests can fake it. */
interface IptvSourceFactory {
    fun create(credentials: IptvCredentials): IptvSource
}
```

- [ ] **Step 4: Create the Xtream implementation + factory**

Create `app/src/main/kotlin/com/nourtube/app/iptv/XtreamIptvSource.kt`:

```kotlin
package com.nourtube.app.iptv

import javax.inject.Inject
import javax.inject.Singleton

/** [IptvSource] over an Xtream Codes portal, wrapping [XtreamApi] and the pure helpers in IptvModels. */
class XtreamIptvSource(
    private val credentials: IptvCredentials,
    private val api: XtreamApi,
) : IptvSource {
    override suspend fun login(): Boolean = api.login(credentials)
    override suspend fun liveCategories(): List<IptvCategory> = api.getLiveCategories(credentials)
    override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
        api.getLiveStreams(credentials, categoryId)
    override fun liveStreamUrl(channel: IptvChannel): String =
        xtreamLiveStreamUrl(credentials, channel.streamId)
}

@Singleton
class XtreamIptvSourceFactory @Inject constructor(
    private val api: XtreamApi,
) : IptvSourceFactory {
    override fun create(credentials: IptvCredentials): IptvSource = XtreamIptvSource(credentials, api)
}
```

- [ ] **Step 5: Extract the `IptvCredentialStore` interface**

Rewrite `app/src/main/kotlin/com/nourtube/app/iptv/IptvCredentialStore.kt` so the public name becomes an interface and the DataStore code moves into an impl class:

```kotlin
package com.nourtube.app.iptv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Persists the IPTV portal credentials. Interface so ViewModels can be unit-tested with a fake. */
interface IptvCredentialStore {
    /** The saved credentials, or `null` when none are stored (or the server/username is blank). */
    val credentials: Flow<IptvCredentials?>
    suspend fun save(credentials: IptvCredentials)
    suspend fun clear()
}

private val Context.iptvDataStore: DataStore<Preferences> by preferencesDataStore(name = "iptv_credentials")

/** DataStore-backed [IptvCredentialStore] — readable only by NourTube (Android per-app sandbox). */
@Singleton
class DataStoreIptvCredentialStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvCredentialStore {
    private val store = context.iptvDataStore

    override val credentials: Flow<IptvCredentials?> = store.data.map { prefs ->
        val server = prefs[KEY_SERVER]
        val username = prefs[KEY_USERNAME]
        val password = prefs[KEY_PASSWORD]
        if (server.isNullOrBlank() || username.isNullOrBlank()) null
        else IptvCredentials(server, username, password ?: "")
    }

    override suspend fun save(credentials: IptvCredentials) {
        store.edit { prefs ->
            prefs[KEY_SERVER] = credentials.serverUrl
            prefs[KEY_USERNAME] = credentials.username
            prefs[KEY_PASSWORD] = credentials.password
        }
    }

    override suspend fun clear() {
        store.edit { it.clear() }
    }

    private companion object {
        val KEY_SERVER = stringPreferencesKey("server_url")
        val KEY_USERNAME = stringPreferencesKey("username")
        val KEY_PASSWORD = stringPreferencesKey("password")
    }
}
```

- [ ] **Step 6: Bind the interfaces in a Hilt module**

Create `app/src/main/kotlin/com/nourtube/app/iptv/IptvModule.kt`:

```kotlin
package com.nourtube.app.iptv

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Binds the IPTV seams to their Phase 1 (Xtream + DataStore) implementations. */
@Module
@InstallIn(SingletonComponent::class)
abstract class IptvModule {

    @Binds
    abstract fun bindIptvSourceFactory(impl: XtreamIptvSourceFactory): IptvSourceFactory

    @Binds
    abstract fun bindIptvCredentialStore(impl: DataStoreIptvCredentialStore): IptvCredentialStore
}
```

Note: the existing untracked `IptvViewModel` injects `IptvCredentialStore` (now an interface) — the `@Binds` above satisfies it, so the Hilt graph stays valid at this commit.

- [ ] **Step 7: Run the test + a compile to verify green**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.XtreamIptvSourceTest" :app:compileDebugKotlin`
Expected: test PASS; compile SUCCESS.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/kotlin/com/nourtube/app/iptv/IptvSource.kt \
        app/src/main/kotlin/com/nourtube/app/iptv/XtreamIptvSource.kt \
        app/src/main/kotlin/com/nourtube/app/iptv/IptvModule.kt \
        app/src/main/kotlin/com/nourtube/app/iptv/IptvCredentialStore.kt \
        app/src/test/kotlin/com/nourtube/app/iptv/XtreamIptvSourceTest.kt
git commit -m "IPTV: add IptvSource seam, Xtream impl, credential-store interface + Hilt bindings"
```

---

### Task 3: Rework `IptvViewModel` (source factory, list states, drop ExternalVideoRegistry)

**Files:**
- Modify (rewrite): `app/src/main/kotlin/com/nourtube/app/iptv/IptvViewModel.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvViewModelTest.kt` (create)

**Interfaces:**
- Consumes: `IptvSourceFactory`, `IptvCredentialStore` (Task 2), `IptvCredentials/Category/Channel`.
- Produces (used by Task 6 `IptvScreen`):
  - `IptvViewModel` with StateFlows: `credentials: StateFlow<IptvCredentials?>`, `isLoggingIn: StateFlow<Boolean>`, `loginError: StateFlow<String?>`, `categories: StateFlow<List<IptvCategory>>`, `selectedCategoryId: StateFlow<String?>`, `channelState: StateFlow<IptvListState>`.
  - Functions: `login(server, username, password)`, `logout()`, `selectCategory(categoryId: String?)`, `retryChannels()`.
  - `sealed interface IptvListState { data object Loading; data class Content(val channels: List<IptvChannel>); data object Empty; data class Error(val message: String) }`.

- [ ] **Step 1: Write the failing tests**

Create `app/src/test/kotlin/com/nourtube/app/iptv/IptvViewModelTest.kt`:

```kotlin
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvViewModelTest {

    private class FakeStore(initial: IptvCredentials? = null) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(
        val loginResult: Boolean = true,
        val categories: List<IptvCategory> = emptyList(),
        val channels: Result<List<IptvChannel>> = Result.success(emptyList()),
    ) : IptvSource {
        override suspend fun login() = loginResult
        override suspend fun liveCategories() = categories
        override suspend fun liveStreams(categoryId: String?) = channels.getOrThrow()
        override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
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
        assertEquals("Enter your server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `successful login saves credentials and loads categories then channels`() = runTest {
        val source = FakeSource(
            loginResult = true,
            categories = listOf(IptvCategory("1", "News")),
            channels = Result.success(listOf(IptvChannel("10", "CNN", null, "1"))),
        )
        val vm = IptvViewModel(FakeFactory(source), FakeStore())
        vm.login(server = "host:8080", username = "user", password = "pass")

        assertEquals(IptvCredentials("http://host:8080", "user", "pass"), vm.credentials.value)
        assertEquals(listOf(IptvCategory("1", "News")), vm.categories.value)
        assertEquals("1", vm.selectedCategoryId.value)
        assertEquals(IptvListState.Content(listOf(IptvChannel("10", "CNN", null, "1"))), vm.channelState.value)
    }

    @Test
    fun `failed login surfaces an error and saves nothing`() = runTest {
        val vm = IptvViewModel(FakeFactory(FakeSource(loginResult = false)), FakeStore())
        vm.login(server = "host", username = "user", password = "bad")
        assertEquals("Login failed — check the server URL, username and password.", vm.loginError.value)
        assertNull(vm.credentials.value)
    }

    @Test
    fun `channel load failure produces an Error state, retry re-fetches`() = runTest {
        var attempt = 0
        val source = object : IptvSource {
            override suspend fun login() = true
            override suspend fun liveCategories() = listOf(IptvCategory("1", "News"))
            override suspend fun liveStreams(categoryId: String?): List<IptvChannel> {
                attempt++
                if (attempt == 1) throw RuntimeException("boom")
                return listOf(IptvChannel("10", "CNN", null, "1"))
            }
            override fun liveStreamUrl(channel: IptvChannel) = ""
        }
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        assertTrue(vm.channelState.value is IptvListState.Error)

        vm.retryChannels()
        assertEquals(IptvListState.Content(listOf(IptvChannel("10", "CNN", null, "1"))), vm.channelState.value)
    }

    @Test
    fun `empty channel list produces Empty state`() = runTest {
        val source = FakeSource(categories = listOf(IptvCategory("1", "News")), channels = Result.success(emptyList()))
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        assertEquals(IptvListState.Empty, vm.channelState.value)
    }

    @Test
    fun `logout clears credentials and resets state`() = runTest {
        val source = FakeSource(categories = listOf(IptvCategory("1", "News")))
        val vm = IptvViewModel(FakeFactory(source), FakeStore(IptvCredentials("http://h", "u", "p")))
        vm.logout()
        assertNull(vm.credentials.value)
        assertTrue(vm.categories.value.isEmpty())
        assertNull(vm.selectedCategoryId.value)
    }
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.IptvViewModelTest"`
Expected: FAIL to compile — `IptvListState` doesn't exist and `IptvViewModel`'s constructor still takes `XtreamApi`/`ExternalVideoRegistry`.

- [ ] **Step 3: Rewrite the ViewModel**

Replace the entire contents of `app/src/main/kotlin/com/nourtube/app/iptv/IptvViewModel.kt`:

```kotlin
package com.nourtube.app.iptv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The channel-list UI state for the currently selected category. */
sealed interface IptvListState {
    data object Loading : IptvListState
    data class Content(val channels: List<IptvChannel>) : IptvListState
    data object Empty : IptvListState
    data class Error(val message: String) : IptvListState
}

/**
 * Backs the Live TV tab (Phase 1). Owns the Xtream login flow, the persisted [IptvCredentials], and
 * the live category/channel listings. A selected channel is played by navigating to the dedicated
 * libVLC player route (the UI passes the channel's streamId + name); this ViewModel no longer routes
 * playback through the ExoPlayer path.
 */
@HiltViewModel
class IptvViewModel @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    private val credentialStore: IptvCredentialStore,
) : ViewModel() {

    val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _isLoggingIn = MutableStateFlow(false)
    val isLoggingIn: StateFlow<Boolean> = _isLoggingIn.asStateFlow()

    private val _loginError = MutableStateFlow<String?>(null)
    val loginError: StateFlow<String?> = _loginError.asStateFlow()

    private val _categories = MutableStateFlow<List<IptvCategory>>(emptyList())
    val categories: StateFlow<List<IptvCategory>> = _categories.asStateFlow()

    private val _selectedCategoryId = MutableStateFlow<String?>(null)
    val selectedCategoryId: StateFlow<String?> = _selectedCategoryId.asStateFlow()

    private val _channelState = MutableStateFlow<IptvListState>(IptvListState.Loading)
    val channelState: StateFlow<IptvListState> = _channelState.asStateFlow()

    init {
        // Load categories once whenever we become logged in (launch with saved creds, or right after
        // a successful login persists them). The collect is itself the subscriber that starts the
        // WhileSubscribed credentials flow.
        viewModelScope.launch {
            credentials.collect { creds ->
                if (creds != null && _categories.value.isEmpty()) loadCategories(creds)
            }
        }
    }

    fun login(server: String, username: String, password: String) {
        if (_isLoggingIn.value) return
        val normalizedServer = normalizeIptvServerUrl(server)
        if (normalizedServer.isBlank() || username.isBlank()) {
            _loginError.value = "Enter your server URL, username and password."
            return
        }
        val creds = IptvCredentials(normalizedServer, username.trim(), password)
        viewModelScope.launch {
            _isLoggingIn.value = true
            _loginError.value = null
            val ok = runCatching { sourceFactory.create(creds).login() }.getOrDefault(false)
            if (ok) credentialStore.save(creds) // credentials flow re-emits; init loads categories
            else _loginError.value = "Login failed — check the server URL, username and password."
            _isLoggingIn.value = false
        }
    }

    fun logout() {
        viewModelScope.launch {
            credentialStore.clear()
            _categories.value = emptyList()
            _channelState.value = IptvListState.Loading
            _selectedCategoryId.value = null
            _loginError.value = null
        }
    }

    /** Load the channels for [categoryId] (null = all live channels). */
    fun selectCategory(categoryId: String?) {
        _selectedCategoryId.value = categoryId
        val creds = credentials.value ?: return
        loadChannels(creds, categoryId)
    }

    /** Re-run the current category's channel load (from the Error state's retry affordance). */
    fun retryChannels() {
        val creds = credentials.value ?: return
        loadChannels(creds, _selectedCategoryId.value)
    }

    private fun loadChannels(creds: IptvCredentials, categoryId: String?) {
        viewModelScope.launch {
            _channelState.value = IptvListState.Loading
            _channelState.value = runCatching { sourceFactory.create(creds).liveStreams(categoryId) }.fold(
                onSuccess = { if (it.isEmpty()) IptvListState.Empty else IptvListState.Content(it) },
                onFailure = { IptvListState.Error("Couldn't load channels. Tap to retry.") },
            )
        }
    }

    private fun loadCategories(creds: IptvCredentials) {
        viewModelScope.launch {
            val cats = runCatching { sourceFactory.create(creds).liveCategories() }.getOrDefault(emptyList())
            _categories.value = cats
            selectCategory(cats.firstOrNull()?.id) // null → all channels if the portal has no categories
        }
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.IptvViewModelTest"`
Expected: PASS (all 6).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/kotlin/com/nourtube/app/iptv/IptvViewModel.kt \
        app/src/test/kotlin/com/nourtube/app/iptv/IptvViewModelTest.kt
git commit -m "IPTV: rework ViewModel onto IptvSource + list states, drop ExternalVideoRegistry"
```

---

### Task 4: `IptvPlayerViewModel` — rebuild the stream URL from persisted creds

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerViewModel.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvPlayerViewModelTest.kt` (create)

**Interfaces:**
- Consumes: `IptvCredentialStore` (Task 2), `xtreamLiveStreamUrl` (Task 1), `SavedStateHandle` nav args `streamId` + `title`.
- Produces (used by Task 5 `IptvPlayerScreen`): `IptvPlayerViewModel` with `val title: String` and `val streamUrl: StateFlow<String?>`.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/kotlin/com/nourtube/app/iptv/IptvPlayerViewModelTest.kt`:

```kotlin
package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvPlayerViewModelTest {

    private class FakeStore(initial: IptvCredentials?) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `rebuilds the ts url from persisted creds and decodes the title`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("streamId" to "42", "title" to "CNN+HD"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("CNN HD", vm.title)
        vm.streamUrl.test {
            assertEquals("http://host:8080/live/user/pass/42.ts", awaitItem())
        }
    }
}
```

- [ ] **Step 2: Run to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.IptvPlayerViewModelTest"`
Expected: FAIL to compile — `IptvPlayerViewModel` does not exist.

- [ ] **Step 3: Implement the player ViewModel**

Create `app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerViewModel.kt`:

```kotlin
package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.net.URLDecoder
import javax.inject.Inject

/**
 * Backs the dedicated libVLC IPTV player (Phase 1). It does not hold the native player (that lives in
 * the composable, tied to composition) — it only rebuilds the channel's `.ts` stream URL from the
 * persisted credentials + the `streamId` nav arg, so the full URL never has to be passed through the
 * navigation route.
 */
@HiltViewModel
class IptvPlayerViewModel @Inject constructor(
    credentialStore: IptvCredentialStore,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val streamId: String = checkNotNull(savedStateHandle["streamId"]) { "streamId nav arg missing" }

    /** The channel display name (nav arg is URL-encoded; decode it once here). */
    val title: String = URLDecoder.decode(savedStateHandle["title"] ?: "", "UTF-8")

    /** The playable `.ts` URL, or null until (or unless) credentials are available. */
    val streamUrl: StateFlow<String?> = credentialStore.credentials
        .map { creds -> creds?.let { xtreamLiveStreamUrl(it, streamId) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
```

- [ ] **Step 4: Run to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.IptvPlayerViewModelTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerViewModel.kt \
        app/src/test/kotlin/com/nourtube/app/iptv/IptvPlayerViewModelTest.kt
git commit -m "IPTV: add IptvPlayerViewModel that rebuilds the stream URL from saved creds"
```

---

### Task 5: libVLC dependency + `IptvPlayerScreen` (native player, controls, error overlay)

**Files:**
- Modify: `gradle/libs.versions.toml`
- Modify: `app/build.gradle.kts`
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerScreen.kt`

**Interfaces:**
- Consumes: `IptvPlayerViewModel` (Task 4).
- Produces (used by Task 7 nav): `@Composable fun IptvPlayerScreen(onBack: () -> Unit)`.

**Verification:** native/Compose — verified by build + manual run (no unit test).

- [ ] **Step 1: Add the libVLC dependency to the version catalog**

In `gradle/libs.versions.toml`, add under `[versions]`:

```toml
libvlc = "3.6.5"
```

and under `[libraries]`:

```toml
libvlc-all = { module = "org.videolan.android:libvlc-all", version.ref = "libvlc" }
```

> Confirm `3.6.5` is the latest stable 3.x on Maven Central at implementation time; bump the `libvlc` version if a newer 3.x exists. Do not jump to a 4.0.0-eap build.

- [ ] **Step 2: Wire it into `:app`**

In `app/build.gradle.kts`, add inside `dependencies { ... }` (near the Coil lines):

```kotlin
    // Phase 1 IPTV: libVLC (FFmpeg-based) plays live IPTV streams (raw MPEG-TS/RTMP/exotic codecs)
    // that ExoPlayer can't. Native .so libs ship per-ABI; the existing ABI split keeps install size sane.
    implementation(libs.libvlc.all)
```

- [ ] **Step 3: Verify it resolves and compiles**

Run: `./gradlew :app:compileDebugKotlin`
Expected: SUCCESS (libVLC downloads from mavenCentral).

- [ ] **Step 4: Implement the player screen**

Create `app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerScreen.kt`:

```kotlin
package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/** UI-side playback status for the overlays (buffering spinner / error + retry). */
private enum class VlcStatus { Buffering, Playing, Error }

/**
 * Dedicated libVLC player for an IPTV channel. A [LibVLC] + [MediaPlayer] are created for the lifetime
 * of this composition (released on dispose); the stream URL is supplied by [IptvPlayerViewModel]. This
 * screen is intentionally separate from the Media3 `:player` — it uses VLC's own view + track APIs.
 */
@Composable
fun IptvPlayerScreen(onBack: () -> Unit) {
    val vm: IptvPlayerViewModel = hiltViewModel()
    val streamUrl by vm.streamUrl.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val libVLC = remember {
        LibVLC(context, arrayListOf("--network-caching=1500", "--no-drop-late-frames", "--no-skip-frames"))
    }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }

    var status by remember { mutableStateOf(VlcStatus.Buffering) }
    // Bumped by Retry to force the play LaunchedEffect to re-run for the same URL.
    var playToken by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        mediaPlayer.attachViews(videoLayout, null, false, false)
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Buffering ->
                    if (event.buffering < 100f) status = VlcStatus.Buffering
                MediaPlayer.Event.Playing -> status = VlcStatus.Playing
                MediaPlayer.Event.EncounteredError -> status = VlcStatus.Error
                MediaPlayer.Event.EndReached -> status = VlcStatus.Error // a live stream ending = failed
            }
        }
        onDispose {
            mediaPlayer.setEventListener(null)
            mediaPlayer.stop()
            mediaPlayer.detachViews()
            mediaPlayer.release()
            libVLC.release()
        }
    }

    LaunchedEffect(streamUrl, playToken) {
        val url = streamUrl ?: return@LaunchedEffect
        status = VlcStatus.Buffering
        val media = Media(libVLC, Uri.parse(url)).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=1500")
            // Some portals gate playback on a media-player UA, mirroring XtreamApi's API header.
            addOption(":http-user-agent=IPTVSmartersPro")
        }
        mediaPlayer.media = media
        media.release()
        mediaPlayer.play()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())

        when (status) {
            VlcStatus.Buffering -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            VlcStatus.Error -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Couldn't play \"${vm.title}\". The channel may be offline.",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextButton(onClick = { playToken++ }) { Text("Retry") }
            }
            VlcStatus.Playing -> Unit
        }

        IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
    }
}
```

> Track selection (audio/subtitles) and aspect-ratio cycling use `mediaPlayer.audioTracks` / `mediaPlayer.spuTracks` / `mediaPlayer.aspectRatio` — confirm the exact 3.x `MediaPlayer.TrackDescription` API against the pinned libVLC version and add the control menus once basic playback is verified in Step 5. Basic playback + back + error-retry are the Step-5 gate; the extra controls can land in a follow-up commit within this task.

- [ ] **Step 5: Manual verification (build the debug APK; needs a device + a real Xtream account)**

Run: `./gradlew :app:assembleDebug`
Expected: BUILD SUCCESSFUL.
Then (with a device and a working Xtream account — see Task 7's end-to-end run, which is where the tab is actually reachable) confirm: the player buffers then plays a live channel; Back returns; a known-dead channel shows the error overlay with a working Retry. (This screen isn't navigable until Task 7 wires the route — do the on-device playback check as part of Task 7's verification.)

- [ ] **Step 6: Commit**

```bash
git add gradle/libs.versions.toml app/build.gradle.kts \
        app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerScreen.kt
git commit -m "IPTV: add libVLC dependency + dedicated IPTV player screen"
```

---

### Task 6: `IptvScreen` — the Live TV tab (login form + categories + channel list)

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvScreen.kt`

**Interfaces:**
- Consumes: `IptvViewModel`, `IptvListState`, `IptvCategory`, `IptvChannel` (Task 3); Coil 3 `AsyncImage`.
- Produces (used by Task 7 nav): `@Composable fun IptvScreen(onPlayChannel: (streamId: String, title: String) -> Unit)`.

**Verification:** Compose UI — build + manual run (no unit test).

- [ ] **Step 1: Implement the screen**

Create `app/src/main/kotlin/com/nourtube/app/iptv/IptvScreen.kt`:

```kotlin
package com.nourtube.app.iptv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage

@Composable
fun IptvScreen(onPlayChannel: (streamId: String, title: String) -> Unit) {
    val vm: IptvViewModel = hiltViewModel()
    val credentials by vm.credentials.collectAsStateWithLifecycle()

    if (credentials == null) {
        IptvLoginForm(vm)
    } else {
        IptvChannelBrowser(vm, onPlayChannel)
    }
}

@Composable
private fun IptvLoginForm(vm: IptvViewModel) {
    val isLoggingIn by vm.isLoggingIn.collectAsStateWithLifecycle()
    val loginError by vm.loginError.collectAsStateWithLifecycle()
    var server by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Live TV", style = androidx.compose.material3.MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = server, onValueChange = { server = it },
            label = { Text("Server URL (e.g. http://host:8080)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = username, onValueChange = { username = it },
            label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { vm.login(server, username, password) },
            enabled = !isLoggingIn, modifier = Modifier.fillMaxWidth(),
        ) {
            if (isLoggingIn) CircularProgressIndicator(Modifier.size(20.dp)) else Text("Log in")
        }
        loginError?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun IptvChannelBrowser(
    vm: IptvViewModel,
    onPlayChannel: (streamId: String, title: String) -> Unit,
) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val selectedCategoryId by vm.selectedCategoryId.collectAsStateWithLifecycle()
    val channelState by vm.channelState.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Live TV", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
            TextButton(onClick = vm::logout) { Text("Log out") }
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(categories, key = { it.id }) { category ->
                FilterChip(
                    selected = category.id == selectedCategoryId,
                    onClick = { vm.selectCategory(category.id) },
                    label = { Text(category.name) },
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            when (val state = channelState) {
                IptvListState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                IptvListState.Empty -> Text("No channels here.", Modifier.align(Alignment.Center))
                is IptvListState.Error -> Column(Modifier.align(Alignment.Center)) {
                    Text(state.message)
                    TextButton(onClick = vm::retryChannels) { Text("Retry") }
                }
                is IptvListState.Content -> LazyColumn(Modifier.fillMaxSize()) {
                    items(state.channels, key = { it.streamId }) { channel ->
                        ChannelRow(channel) { onPlayChannel(channel.streamId, channel.name) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(channel: IptvChannel, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = channel.iconUrl,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.size(12.dp))
        Text(channel.name)
    }
}
```

- [ ] **Step 2: Verify it compiles**

Run: `./gradlew :app:compileDebugKotlin`
Expected: SUCCESS. (If `coil3.compose.AsyncImage` import differs in Coil 3.0.4, confirm the artifact's package — it is `coil3.compose.AsyncImage` for `io.coil-kt.coil3:coil-compose`.)

- [ ] **Step 3: Commit**

```bash
git add app/src/main/kotlin/com/nourtube/app/iptv/IptvScreen.kt
git commit -m "IPTV: add the Live TV tab screen (login form + category/channel browser)"
```

---

### Task 7: Navigation wiring — 6th "Live TV" tab + player route + end-to-end verification

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt`

**Interfaces:**
- Consumes: `IptvScreen(onPlayChannel)` (Task 6), `IptvPlayerScreen(onBack)` (Task 5).
- Produces: reachable Live TV tab + player route (end-to-end feature).

**Verification:** build + manual on-device run against a real Xtream account.

- [ ] **Step 1: Add the route constants + a route builder**

In `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt`, add near the other `ROUTE_*` constants (after `ROUTE_BROWSER`):

```kotlin
private const val ROUTE_IPTV = "iptv"
private const val ROUTE_IPTV_PLAYER = "iptvPlayer/{streamId}/{title}"
```

and near the other route builders (e.g. after `playlistRoute`):

```kotlin
/** `title` is URL-encoded (per the app's nav-arg convention); the player VM decodes it. `streamId` is path-safe. */
private fun iptvPlayerRoute(streamId: String, title: String) =
    "iptvPlayer/$streamId/" + URLEncoder.encode(title, "UTF-8")
```

- [ ] **Step 2: Add the imports**

At the top of the same file, add:

```kotlin
import androidx.compose.material.icons.filled.LiveTv
import com.nourtube.app.iptv.IptvPlayerScreen
import com.nourtube.app.iptv.IptvScreen
```

- [ ] **Step 3: Add the two composable destinations to the NavHost**

Inside the `NavHost { ... }` block (e.g. right after the `composable(ROUTE_BROWSER) { ... }` block), add:

```kotlin
            composable(ROUTE_IPTV) {
                // Phase 1 Live TV tab: Xtream login → categories/channels → dedicated libVLC player.
                IptvScreen(
                    onPlayChannel = { streamId, title ->
                        navController.navigate(iptvPlayerRoute(streamId, title))
                    },
                )
            }
            composable(
                route = ROUTE_IPTV_PLAYER,
                arguments = listOf(
                    navArgument("streamId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                ),
            ) {
                IptvPlayerScreen(onBack = { navController.popBackStack() })
            }
```

- [ ] **Step 4: Add the 6th bottom-nav item**

In the `NourTubeBottomBar` composable's `NavigationBar { ... }`, add after the `ROUTE_BROWSER` item:

```kotlin
        NavigationBarItem(
            selected = currentRoute == ROUTE_IPTV,
            onClick = { navigateToTab(ROUTE_IPTV) },
            icon = { Icon(Icons.Filled.LiveTv, contentDescription = "Live TV") },
            label = { Text("Live TV") },
        )
```

- [ ] **Step 5: Verify it compiles**

Run: `./gradlew :app:compileDebugKotlin`
Expected: SUCCESS.

- [ ] **Step 6: Run the full unit-test suite for the package**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nourtube.app.iptv.*"`
Expected: PASS (IptvModels, XtreamIptvSource, IptvViewModel, IptvPlayerViewModel).

- [ ] **Step 7: Build + manual end-to-end verification (device + real Xtream account required)**

Run: `./gradlew :app:assembleDebug` and install the arm64-v8a APK on a device.
Confirm the Definition of Done (spec §12):
1. A 6th "Live TV" bottom-nav item appears and opens the tab.
2. Entering a real server/username/password logs in; wrong details show the inline error.
3. After login, category chips + a channel list with logos appear; loading/empty/error+retry states behave.
4. Tapping a channel opens the libVLC player and it plays; Back returns to the list; the login persists across an app restart; Log out clears it.
5. A known-dead channel shows the error overlay + working Retry.

> If no Xtream account is available, stop here and report — reliable playback is the headline goal and cannot be verified without a live portal.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt
git commit -m "IPTV: wire the Live TV tab + player route into navigation"
```

---

## Self-Review

**Spec coverage** (spec §§ → tasks):
- §4 `IptvSource` seam → Task 2. Reworked `IptvViewModel` (drop `ExternalVideoRegistry`) → Task 3. `.ts` default → Task 1.
- §5.1 `IptvScreen` → Task 6. §5.2 `IptvPlayerScreen` (controls, error overlay) → Task 5. §5.3 libVLC wiring → Task 5 (per-composition LibVLC; simpler than a Hilt singleton, noted below).
- §6 navigation (6th tab, `streamId`+`title` route) → Task 7 + Task 4 (URL rebuilt in `IptvPlayerViewModel`, not passed in the route).
- §7 data flow → Tasks 3–7. §8 error handling → `IptvListState` (Task 3) + player overlay (Task 5).
- §9 deps (libVLC, Coil reuse) → Task 5/Task 6. §10 testing → Tasks 1–4 unit tests; native/UI manual (Tasks 5–7). §12 DoD → Task 7 Step 7.

**Deviation from spec (intentional, simpler):** spec §5.3 described a Hilt `@Singleton LibVLC` provider; the plan instead creates `LibVLC` per player composition (`remember { LibVLC(...) }`, released on dispose). This removes DI/EntryPoint complexity, keeps `IptvPlayerViewModel` unit-testable (no native player in the VM), and costs only a few ms of init per screen open. `IptvModule` still exists for the `@Binds` (factory + credential store).

**Placeholder scan:** No TBD/TODO. Two explicit "confirm against the pinned libVLC version" notes (Task 5) are version-verification steps, not missing content — basic playback code is complete; only the optional audio/subtitle/aspect menus are deferred within Task 5.

**Type consistency:** `IptvSource`/`IptvSourceFactory`/`IptvCredentialStore` signatures identical across Tasks 2–4 and the test fakes. `IptvListState` (Loading/Content(channels)/Empty/Error(message)) identical in Task 3 VM + Task 6 UI. `xtreamLiveStreamUrl(creds, streamId, extension="ts")` consistent (Tasks 1, 2, 4). Route `iptvPlayer/{streamId}/{title}` matches `iptvPlayerRoute` builder and the `IptvPlayerViewModel` SavedStateHandle keys (`streamId`, `title`).
