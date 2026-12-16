# IPTV Nova-Style Redesign (Red Edition) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild NourTube's IPTV UI to match the user's 7 Nova screenshots (home dashboard → two-pane category browser → detail → episodes → player) in a red/dark gradient theme with NourTube branding, add Continue Watching / Channels History / Recently Added / Master Search / Cast tab / part-download / ±10s+speed player controls / EPG list / Multi-Screen / Catch Up screen, and fix the live-channel screen-record black-video bug.

**Architecture:** Pure UI-layer rebuild plus additive features on the existing, proven IPTV backend (`XtreamApi`, parsers in `IptvModels.kt`, `IptvSource`, stores, `IptvDownloadWorker`). New app-scoped `IptvCatalogRepository` caches each section's FULL list in memory (fetched once, filtered client-side) so category counts and instant category switching work like Nova. New `IptvBrowseViewModel` per browse screen; existing `IptvViewModel` keeps login/logout/parental/favorites duties. Player keeps its libVLC engine; only the controls overlay is rebuilt.

**Tech Stack:** Kotlin, Jetpack Compose (Material3), Hilt, DataStore Preferences, WorkManager, libVLC 3.6.5, Coil 3, kotlinx.serialization JSON, JUnit4 + kotlinx-coroutines-test + Turbine.

**Spec:** `docs/superpowers/specs/2026-07-17-iptv-nova-redesign-design.md` (read it first).

## Global Constraints

- Branch: `master` (this project commits straight to master; one commit per task).
- Verify gate per task: `gradlew.bat :app:compileDebugKotlin --no-daemon` succeeds AND `gradlew.bat :app:testDebugUnitTest --tests "com.nourtube.app.iptv.*" --no-daemon` is green. Final task runs full `testDebugUnitTest assembleDebug`.
- All new IPTV UI lives in `app/src/main/kotlin/com/nourtube/app/iptv/`; tests in `app/src/test/kotlin/com/nourtube/app/iptv/`.
- Theme colors (Task 1 defines them once; NEVER hardcode elsewhere): background gradient `#0B0B0F → #3A0A12`, accent red `#E50914`, accent deep `#B00610`, sidebar black `#000000`, card translucent white `Color.White.copy(alpha = 0.10f)`, text white / white 70%.
- All parsers stay defensive: any malformed input → empty/default, never throw (existing `IptvModels.kt` discipline).
- libVLC 3.6.5 API only (NOT 3.7.x — needs compileSdk 36; project is 34). Verify any new MediaPlayer symbol against the 3.6.5 AAR if unsure (javap the jar in the Gradle cache — precedent in progress.md P1.1-A).
- No Chromecast, no flag/report button, no Stalker/M3U login UI (spec §9).
- ViewModel constructor-default pattern for new stores (`InMemory*` default + Hilt `@Binds` real impl) so existing tests don't need new wiring — same as `IptvFavoritesStore`.
- User-facing text in English (matches existing IPTV UI). Arabic content titles come from the portal and must render fine (no truncation of RTL text; Compose handles bidi natively — just don't force `textDirection`).

---

### Task 1: IptvTheme + shared Nova-style components

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvTheme.kt`
- Test: compile gate only (pure UI constants + composables; no logic to unit-test)

**Interfaces:**
- Produces (used by every later UI task):
  - `object IptvPalette { val AccentRed = Color(0xFFE50914); val AccentDeep = Color(0xFFB00610); val BgTop = Color(0xFF0B0B0F); val BgBottom = Color(0xFF3A0A12); val SidebarBlack = Color(0xFF000000); val CardWhite = Color.White.copy(alpha = 0.10f); val TextPrimary = Color.White; val TextSecondary = Color.White.copy(alpha = 0.7f) }`
  - `@Composable fun IptvGradientBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit)` — Box with `Brush.linearGradient(listOf(BgTop, BgBottom))` fillMaxSize background.
  - `@Composable fun NourTubeLogo(modifier: Modifier = Modifier)` — Row: the launcher mark rendered as a red rounded square (20dp, AccentRed, RoundedCornerShape(6.dp)) containing white "N" bold text, then 6dp spacer, then Text("NourTube", White, titleMedium, FontWeight.Bold).
  - `@Composable fun IptvFrostedCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit)` — RoundedCornerShape(12.dp) surface with CardWhite background, optional clickable.
  - `@Composable fun IptvPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier)` — Button colored AccentRed→AccentDeep horizontal gradient background, white text, RoundedCornerShape(10.dp).
  - `@Composable fun IptvStarRating(rating5: Float?, modifier: Modifier = Modifier)` — 5 `Icons.Filled.Star` icons 16dp; filled count = `rating5?.roundToInt()?.coerceIn(0,5) ?: 0` tinted AccentRed, rest tinted TextSecondary.

- [ ] **Step 1: Write `IptvTheme.kt`** with exactly the palette + 5 composables above. Keep it under ~150 lines; no screen logic here.
- [ ] **Step 2: Compile** — Run: `gradlew.bat :app:compileDebugKotlin --no-daemon` → BUILD SUCCESSFUL.
- [ ] **Step 3: Commit** — `git add -A && git commit -m "IPTV redesign T1: red/dark theme + shared Nova-style components"`

---

### Task 2: Account info (expiration + username) parsing and persistence

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt` (add model + parser)
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/XtreamApi.kt` (add `getAccountInfo`)
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvCredentialStore.kt` (persist account info)
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvViewModel.kt` (fetch+save on successful login)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvAccountInfoTest.kt`

**Interfaces:**
- Produces:
  - `data class IptvAccountInfo(val username: String, val expDateUnixSeconds: Long?)`
  - `fun parseXtreamAccountInfo(json: String): IptvAccountInfo?` — from the same `player_api.php` login body; null if `user_info` missing.
  - `suspend fun XtreamApi.getAccountInfo(credentials): IptvAccountInfo?`
  - `IptvCredentialStore` gains: `val accountInfo: Flow<IptvAccountInfo?>`, `suspend fun saveAccountInfo(info: IptvAccountInfo)` (cleared by existing `clear()`); both DataStore impl and a new-in-this-task update to any test fakes implementing the interface.
  - `fun formatExpirationDate(expDateUnixSeconds: Long?): String` — `"N/A"` when null, else `DateTimeFormatter.ofPattern("MMMM d, yyyy")` of `Instant.ofEpochSecond` at `ZoneId.systemDefault()`.

- [ ] **Step 1: Write failing tests** in `IptvAccountInfoTest.kt`:

```kotlin
package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IptvAccountInfoTest {
    @Test
    fun `parses username and exp_date from login body`() {
        val json = """{"user_info":{"username":"ui1535300","auth":1,"status":"Active","exp_date":"1786579200"}}"""
        val info = parseXtreamAccountInfo(json)
        assertEquals("ui1535300", info?.username)
        assertEquals(1786579200L, info?.expDateUnixSeconds)
    }

    @Test
    fun `null exp_date and missing user_info are tolerated`() {
        assertEquals(
            IptvAccountInfo("u", null),
            parseXtreamAccountInfo("""{"user_info":{"username":"u","auth":1,"exp_date":null}}"""),
        )
        assertNull(parseXtreamAccountInfo("""{"server_info":{}}"""))
        assertNull(parseXtreamAccountInfo("not json"))
    }

    @Test
    fun `formats expiration or NA`() {
        assertEquals("N/A", formatExpirationDate(null))
        // Any fixed epoch: just assert it contains the year to stay timezone-proof.
        assert(formatExpirationDate(1786579200L).contains("2026"))
    }
}
```

- [ ] **Step 2: Run tests, verify FAIL** (unresolved references).
- [ ] **Step 3: Implement** `IptvAccountInfo` + `parseXtreamAccountInfo` (use the existing `str()`/`parseJsonObjectOrNull()` helpers; `exp_date` via `.str().toLongOrNull()`) + `formatExpirationDate` in `IptvModels.kt`; `getAccountInfo` in `XtreamApi` (GET login URL, parse); extend `IptvCredentialStore` interface + `DataStoreIptvCredentialStore` with two new string keys (`account_username`, `account_exp_date`); in `IptvViewModel.login()`'s success branch, after `credentialStore.save(workingCreds)`, launch `runCatching { sourceFactory... }` — NO: `XtreamApi` isn't on `IptvSource`; instead inject `XtreamApi` is not available either. Simplest correct seam: add `suspend fun accountInfo(): IptvAccountInfo?` to `IptvSource` (Xtream impl calls `XtreamApi.getAccountInfo`; `M3uIptvSource` returns null), then in the login success branch: `runCatching { sourceFactory.create(workingCreds).accountInfo() }.getOrNull()?.let { credentialStore.saveAccountInfo(it) }`. Update every `IptvSource` fake in tests with `override suspend fun accountInfo(): IptvAccountInfo? = null`.
- [ ] **Step 4: Run iptv tests → all green; compile → SUCCESS.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T2: account expiration/username capture + persistence"`

---

### Task 3: IptvCatalogRepository (full-list cache + last-updated)

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvCatalogRepository.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModule.kt` (no new binding needed if concrete @Singleton class — verify; add `@Binds` only if you introduce an interface)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvCatalogRepositoryTest.kt`

**Interfaces:**
- Consumes: `IptvSourceFactory`, `IptvCredentialStore` (Task 2 shape).
- Produces:

```kotlin
enum class IptvSection { Live, Movies, Series }

/** One section's fully-loaded catalog: every item + every category, fetched in one pass. */
data class LiveCatalog(val categories: List<IptvCategory>, val channels: List<IptvChannel>)
data class MovieCatalog(val categories: List<IptvCategory>, val movies: List<IptvMovie>)
data class SeriesCatalog(val categories: List<IptvCategory>, val series: List<IptvSeries>)

@Singleton
class IptvCatalogRepository @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    private val credentialStore: IptvCredentialStore,
) {
    /** Epoch millis of each section's last successful full load (null = never). In-memory + emitted. */
    val lastUpdated: StateFlow<Map<IptvSection, Long>>

    /** Cached-or-fetched full catalog. force=true bypasses the cache. Throws on network failure with an empty cache; returns stale cache on refresh failure. */
    suspend fun liveCatalog(force: Boolean = false): LiveCatalog
    suspend fun movieCatalog(force: Boolean = false): MovieCatalog
    suspend fun seriesCatalog(force: Boolean = false): SeriesCatalog

    /** Drops every cache + lastUpdated (logout). */
    fun invalidateAll()
}
```

Implementation notes: fetch = `source.liveCategories()` + `source.liveStreams(null)` (null categoryId = ALL — already supported); guard concurrent loads per section with a `Mutex`; a `force` refresh that throws must keep and return the previous cache if one exists (log nothing, rethrow only when cache empty). `lastUpdated` is in-memory only (resets on process death — "Last updated" then shows from first load of the session; acceptable, documented).

- [ ] **Step 1: Write failing tests** — with a fake `IptvSourceFactory` counting calls:
  - second `liveCatalog()` call does NOT hit the source again (cache);
  - `liveCatalog(force = true)` DOES;
  - failed forced refresh with existing cache returns the old cache;
  - failed first load throws;
  - `invalidateAll()` clears so next call re-fetches;
  - `lastUpdated` map gains a `IptvSection.Live` entry after a successful load.
  Use `runTest` + `MutableStateFlow`-based fake credential store (pattern: existing `IptvViewModelTest`).
- [ ] **Step 2: Verify FAIL. Step 3: Implement. Step 4: iptv tests green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T3: full-catalog repository with per-section cache + last-updated"`

---

### Task 4: Position store (Continue Watching) + channel history store

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvPositionStore.kt`
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvHistoryStore.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt` (encode/decode helpers)
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModule.kt` (two `@Binds`)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvPositionStoreTest.kt`, `app/src/test/kotlin/com/nourtube/app/iptv/IptvHistoryStoreTest.kt`

**Interfaces:**
- Produces:

```kotlin
/** A saved playback position. key = "movie:123" or "series:917338". */
data class IptvPlaybackPosition(
    val key: String,
    val kind: String,          // "movie" | "series"
    val contentId: String,     // streamId / episodeId
    val title: String,
    val posterUrl: String?,
    val ext: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    /** series only, for resuming to the right episode context; "" for movies. */
    val seriesId: String = "",
)

fun encodePlaybackPositions(positions: List<IptvPlaybackPosition>): String   // JSON array
fun parsePlaybackPositions(json: String): List<IptvPlaybackPosition>        // defensive

interface IptvPositionStore {
    val positions: Flow<List<IptvPlaybackPosition>>   // updatedAt desc
    suspend fun save(position: IptvPlaybackPosition)  // upsert by key; if positionMs/durationMs >= 0.95 → REMOVE the key instead
    suspend fun remove(key: String)
    suspend fun clearAll()
}
class DataStoreIptvPositionStore @Inject constructor(@ApplicationContext context: Context) : IptvPositionStore
class InMemoryIptvPositionStore : IptvPositionStore

interface IptvHistoryStore {
    val channels: Flow<List<IptvChannel>>              // most recent FIRST, max 30
    suspend fun record(channel: IptvChannel)           // dedupe by streamId, move-to-front
    suspend fun clearAll()
}
class DataStoreIptvHistoryStore @Inject constructor(@ApplicationContext context: Context) : IptvHistoryStore
class InMemoryIptvHistoryStore : IptvHistoryStore
```

History persistence reuses `encodeFavoriteChannels`/`parseXtreamLiveStreams` round-trip (favorites precedent). Position JSON is a new encode/parse pair in `IptvModels.kt` written with the same `buildJsonArray`/lenient-parse style.

- [ ] **Step 1: Failing tests**: position upsert-by-key; ordering by updatedAt desc; save at ≥95% removes; parse(encode(x)) == x; parse garbage → empty; history dedupe move-to-front; cap 30 (record 31, oldest dropped); clearAll.
- [ ] **Step 2: FAIL. Step 3: Implement (DataStore files `iptv_positions` / `iptv_channel_history`, single string key each, mirror `DataStoreIptvFavoritesStore`). Bind in `IptvModule`. Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T4: continue-watching position store + live channel history store"`

---

### Task 5: Bucketing, counts, recently-added, search — pure logic

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvBuckets.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvBucketsTest.kt`

**Interfaces:**
- Consumes: models from Tasks 3–4.
- Produces:

```kotlin
/** One sidebar row. Special ids are the SPECIAL_* constants; portal categories use their own id. */
data class IptvSidebarRow(val id: String, val name: String, val count: Int)

const val SPECIAL_ALL = "__all__"
const val SPECIAL_FAVOURITES = "__fav__"
const val SPECIAL_HISTORY = "__history__"        // live only
const val SPECIAL_CONTINUE = "__continue__"      // movies/series only
const val SPECIAL_RECENT = "__recent__"          // movies/series only

fun liveSidebarRows(catalog: LiveCatalog, favorites: List<IptvChannel>, history: List<IptvChannel>): List<IptvSidebarRow>
fun movieSidebarRows(catalog: MovieCatalog, favoriteMovieIds: Set<String>, continueCount: Int, recentCount: Int): List<IptvSidebarRow>
fun seriesSidebarRows(catalog: SeriesCatalog, favoriteSeriesIds: Set<String>, continueCount: Int, recentCount: Int): List<IptvSidebarRow>

/** The grid contents for a selected sidebar row (client-side filter of the full list). */
fun channelsForRow(rowId: String, catalog: LiveCatalog, favorites: List<IptvChannel>, history: List<IptvChannel>): List<IptvChannel>
fun moviesForRow(rowId: String, catalog: MovieCatalog, favoriteMovieIds: Set<String>, continueIds: List<String>, recentlyAdded: List<IptvMovie>): List<IptvMovie>
fun seriesForRow(rowId: String, catalog: SeriesCatalog, favoriteSeriesIds: Set<String>, continueIds: List<String>): List<IptvSeries>

/** `added` field sort. IptvMovie needs a new `addedUnixSeconds: Long = 0` — see Step 3. Cap 100, desc. */
fun recentlyAddedMovies(movies: List<IptvMovie>): List<IptvMovie>

/** Case-insensitive contains on name; blank query returns input unchanged. Works for any {name} type via selector. */
fun <T> filterByQuery(items: List<T>, query: String, name: (T) -> String): List<T>
```

Ordering: ALL first, then the special rows in screenshot order, then portal categories in portal order. `IptvMovie` gains `addedUnixSeconds: Long = 0` parsed from `added` (ground truth: `get_vod_streams` has `added`) — update `parseXtreamVodStreams` + its existing tests' expectations. Series has no confirmed `added`/date field granular enough → `SPECIAL_RECENT` for series uses portal list order reversed? NO — don't fake it: series sidebar gets NO Recently Added row (screenshot 7 shows it, but our ground truth `get_series` capture has `releaseDate` not `added`; use `releaseDate` DESC? `releaseDate` is the show's air year, wrong signal). Decision: series DOES get the row, computed from the portal's list order tail — ALSO wrong. Final decision (honest, simple): series `SPECIAL_RECENT` uses `releaseDate` parsed year desc, ties keep portal order; document in KDoc that Xtream has no reliable per-series added timestamp. Implement `recentlyAddedSeries(series: List<IptvSeries>): List<IptvSeries>` that way (needs `IptvSeries.releaseDate: String? = null` parsed from `releaseDate` — add it).

- [ ] **Step 1: Failing tests** covering: row order + counts for all three sections; each special row's grid filter (favourites by id set; history passthrough order; continue by id list order; recent capped/sorted); portal-category filter; `filterByQuery` case-insensitive + blank no-op; `recentlyAddedMovies` sort/cap; adult movies EXCLUDED from every movie row when `hideAdult = true` — add `hideAdult: Boolean` param to `movieSidebarRows`/`moviesForRow` (counts must reflect the filter).
- [ ] **Step 2: FAIL. Step 3: Implement + extend `IptvMovie`/`IptvSeries` parsing. Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T5: sidebar bucketing/counts/recently-added/search pure logic"`

---

### Task 6: IptvBrowseViewModel

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvBrowseViewModel.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvBrowseViewModelTest.kt`

**Interfaces:**
- Consumes: Tasks 3/4/5 types; `IptvFavoritesStore`, `IptvParentalStore`, `SavedStateHandle` nav arg `section` ("live"|"movies"|"series").
- Produces (consumed by Task 7's screens):

```kotlin
sealed interface BrowseUiState {
    data object Loading : BrowseUiState
    data class Error(val message: String) : BrowseUiState
    data class Content(
        val rows: List<IptvSidebarRow>,
        val selectedRowId: String,          // defaults SPECIAL_ALL
        val channels: List<IptvChannel>,    // exactly one of these three is non-empty per section
        val movies: List<IptvMovie>,
        val series: List<IptvSeries>,
    ) : BrowseUiState
}

@HiltViewModel
class IptvBrowseViewModel @Inject constructor(...) : ViewModel() {
    val section: IptvSection
    val uiState: StateFlow<BrowseUiState>
    val sidebarQuery: StateFlow<String>     // filters ROWS
    val gridQuery: StateFlow<String>        // filters the GRID
    fun setSidebarQuery(q: String); fun setGridQuery(q: String)
    fun selectRow(rowId: String)
    fun refresh()                            // force reload via repository
    fun retry()
}
```

Implementation: one `loadJob` (cancel-before-relaunch — the T3 repo makes reloads cheap); combine catalog + favorites + history/positions + parental-visibility into `Content` via `combine` and the Task 5 pure functions; grid lists run through `filterByQuery(gridQuery)`; rows through `filterByQuery(sidebarQuery)` (special rows always kept). Movie favorites don't exist yet as a store — reuse `IptvFavoritesStore`? It's channel-typed. Add to Task 4's stores instead? NO — keep scope: movie/series favourites are NEW. Add to `IptvFavoritesStore` two parallel id-set keys: `val movieIds: Flow<Set<String>>`, `val seriesIds: Flow<Set<String>>`, `suspend fun toggleMovie(id: String)`, `suspend fun toggleSeries(id: String)` (plain JSON string-array keys, defensive parse) — do it in THIS task with store tests in `IptvFavoritesTest.kt`, updating `InMemoryIptvFavoritesStore` too.

- [ ] **Step 1: Failing VM tests** (pattern: `IptvViewModelTest` — `runTest`, fake stores/factory): initial load → Content with SPECIAL_ALL selected + correct counts; selectRow filters grid; gridQuery filters; sidebarQuery filters rows but keeps specials; refresh calls repo with force=true; repo failure → Error; retry recovers; adult movie hidden when PIN configured & locked; favorites toggle reflected in FAVOURITES count. Plus store tests for movie/series favorite id sets (toggle add/remove, parse garbage → empty).
- [ ] **Step 2: FAIL. Step 3: Implement. Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T6: browse ViewModel (full-list buckets, dual search, refresh)"`

---

### Task 7: Browse screens (two-pane Nova layout)

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvBrowseScreen.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (add routes; do NOT touch ROUTE_IPTV yet)
- Test: compile gate (all logic already tested in T5/T6)

**Interfaces:**
- Consumes: `IptvBrowseViewModel`, `IptvTheme` components.
- Produces: route constants + builders in `NourTubeApp.kt`:
  - `private const val ROUTE_IPTV_BROWSE = "iptvBrowse/{section}"`; `private fun iptvBrowseRoute(section: String) = "iptvBrowse/$section"` (section: "live"|"movies"|"series").
  - Composable signature:

```kotlin
@Composable
fun IptvBrowseScreen(
    onBack: () -> Unit,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onOpenMovie: (movie: IptvMovie) -> Unit,      // → detail route (Task 9)
    onOpenSeries: (series: IptvSeries) -> Unit,   // → detail route (Task 9)
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
)
```

Layout (from screenshots 5–7): `BoxWithConstraints`; `isWide = maxWidth >= 600.dp`.
- Wide: `Row` — sidebar `Column` width 300.dp, background SidebarBlack; grid pane `IptvGradientBackground` weight(1f).
- Portrait (narrow): two-step — sidebar full-screen; tapping a row swaps to full-screen grid (local `showGrid` state; `BackHandler` returns to sidebar; screen-level `onBack` only from sidebar).
- Sidebar: top row (back IconButton → onBack, `NourTubeLogo`, close IconButton → onBack), then a `TextField` (dark, leading search icon, placeholder "Search in categories", value = sidebarQuery), then `LazyColumn` of rows: `Row(name weight(1f), count)` — selected row background AccentRed, otherwise transparent, white text, 48.dp height, full-width clickable → `selectRow`.
- Grid header: current row name centered (titleMedium White), search IconButton toggling a grid-query TextField, overflow IconButton (menu: "Refresh" → vm.refresh()).
- Grid: `LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 110.dp))`:
  - Live tile: `IptvFrostedCard` aspect 16:10, Coil `AsyncImage` of `iconUrl` centered (fit, padding 8.dp), bottom black(0.6f) bar with name (1 line, ellipsis). Tap → `onPlayChannel`. Long-press context row kept SIMPLE: a trailing star toggle + (if `tvArchive`) history icon w/ preset DropdownMenu (30 min/1 h/3 h/6 h/Yesterday — port the presets from the OLD `IptvScreen.kt` ChannelRow before deleting it in Task 9) → `onPlayCatchup`.
  - Movie/Series card: poster `AsyncImage` aspect 2:3 (crop, CardWhite placeholder background), bottom bar name, small heart toggle top-end (favorites). Tap → `onOpenMovie`/`onOpenSeries`.
- Every state: Loading → centered `CircularProgressIndicator` (tint AccentRed); Error → message + "Retry" `IptvPrimaryButton`; Empty grid → "Nothing here yet" TextSecondary.

- [ ] **Step 1: Write the screen** per the layout spec (one file; extract `SidebarPane`/`GridPane`/`LiveTile`/`PosterCard` private composables).
- [ ] **Step 2: Register the route** in `NourTubeApp.kt` NavHost (additive — old `ROUTE_IPTV` untouched):

```kotlin
composable(
    route = ROUTE_IPTV_BROWSE,
    arguments = listOf(navArgument("section") { type = NavType.StringType }),
) {
    IptvBrowseScreen(
        onBack = { navController.popBackStack() },
        onPlayChannel = { streamId, title -> navController.navigate(iptvPlayerRoute("live", streamId, "ts", title)) },
        onOpenMovie = { movie -> navController.navigate(iptvMovieDetailRoute(movie.streamId)) },   // route lands in Task 9; declare builder+route NOW with a placeholder-free real detail destination added there — for THIS task, navigate to the movie player directly: iptvPlayerRoute("movie", movie.streamId, movie.containerExtension, movie.name); swap in Task 9
        onOpenSeries = { series -> navController.navigate(iptvSeriesRoute(series.seriesId, series.name)) },  // existing detail; restyled in Task 9
        onPlayCatchup = { streamId, start, dur, title -> navController.navigate(iptvCatchupRoute(streamId, start, dur, title)) },
    )
}
```

- [ ] **Step 3: Compile + iptv tests green.**
- [ ] **Step 4: Commit** — `git commit -m "IPTV redesign T7: two-pane Nova browse screens (live/movies/series)"`

---

### Task 8: Richer detail parsing (series info details, episode extras, vod info)

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvModels.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/XtreamApi.kt`, `IptvSource.kt`, `XtreamIptvSource.kt`, `M3uIptvSource.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvDetailParsingTest.kt`

**Interfaces:**
- Produces:

```kotlin
/** get_series_info root "info" object / get_vod_info "info" object — shared shape. */
data class IptvContentDetails(
    val plot: String?, val cast: String?, val director: String?, val genre: String?,
    val releaseDate: String?, val rating5: Float?,   // rating_5based
)
// IptvSeriesInfo gains: val details: IptvContentDetails? = null   (parsed from root "info")
// IptvEpisode gains: val durationSecs: Int = 0, val imageUrl: String? = null
//   (parsed from the episode's nested "info" object: duration_secs, movie_image)
fun parseXtreamVodInfo(json: String): IptvContentDetails?   // get_vod_info "info" object; null on parse failure
fun formatDurationShort(durationSecs: Int): String          // 2880 → "48m", 5400 → "1h 30m", 0 → ""

// XtreamApi:  suspend fun getVodInfo(credentials, vodId: String): IptvContentDetails?
//   URL: xtreamApiUrl(credentials, action = "get_vod_info", vodId = vodId) — add `vodId: String? = null`
//   param to xtreamApiUrl appending "&vod_id=..."
// IptvSource:  suspend fun vodInfo(vodId: String): IptvContentDetails?   (M3u impl → null)
```

CAVEAT to encode in KDoc: `get_vod_info`'s exact shape was NOT captured from the real portal (unlike every other parser here) — parse ultra-defensively; every field nullable; UI shows "N/A".

- [ ] **Step 1: Failing tests**: series-info details parsed (build a JSON body with root `info` containing all six fields; `rating_5based: "4.5"` → 4.5f); episode `duration_secs`/`movie_image` parsed from nested info; absent info objects → defaults (existing bodies in `IptvVodSeriesTest` must still pass unchanged); `parseXtreamVodInfo` happy + garbage-null; `formatDurationShort` cases above; `xtreamApiUrl` with vodId appends `&vod_id=`.
- [ ] **Step 2: FAIL. Step 3: Implement (update fakes for the new `vodInfo` member). Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T8: series/vod detail + episode metadata parsing"`

---### Task 9: Detail screens (series restyle + new movie detail) and episode list

**Files:**
- Rewrite: `app/src/main/kotlin/com/nourtube/app/iptv/IptvSeriesDetailScreen.kt` (Nova layout)
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvSeriesDetailViewModel.kt` (expose details + episode extras; add favorites + download hooks)
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvMovieDetailScreen.kt` (+ small `IptvMovieDetailViewModel` in same file)
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (movie detail route; browse's `onOpenMovie` now targets it)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvSeriesFlowTest.kt` (extend), `IptvMovieDetailViewModelTest.kt` (new)

**Interfaces:**
- Route: `private const val ROUTE_IPTV_MOVIE = "iptvMovie/{streamId}/{ext}/{name}"`; builder `iptvMovieDetailRoute(streamId, ext, name)` (name URL-encoded, read raw — `IptvPlayerViewModel` precedent).
- `IptvMovieDetailViewModel` (Hilt, SavedStateHandle args): `val details: StateFlow<IptvContentDetails?>` (from `source.vodInfo`), `val isFavorite: StateFlow<Boolean>`, `fun toggleFavorite()`, plus passthroughs `streamId`/`ext`/`name`.
- Screen layouts (screenshots 1–3), both detail screens share private composables in `IptvSeriesDetailScreen.kt`:
  - Header row: back, `NourTubeLogo`, centered title, overflow.
  - Hero: poster `AsyncImage` (2:3, ~180.dp wide) + `IptvStarRating`; right column `MetadataRow(label, value)` for Directed By / Release Date / Genre / Plot (value `?: "N/A"`, plot maxLines 4 ellipsis); heart IconButton top-end (filled AccentRed when favorite).
  - Series: `IptvPrimaryButton("Play – S${season}:E${firstEp}")` + season dropdown (`IptvFrostedCard` + DropdownMenu — keep existing VM season selection); `TabRow` with tabs "Episodes (n)" / "Cast" (indicator AccentRed): Episodes tab = episode cards (thumbnail `imageUrl ?: cover` 16:9 120.dp wide with centered play overlay icon, title "S%02dE%02d %s".format(season, episodeNum, title), `IptvStarRating(details?.rating5)`, duration chip `formatDurationShort`, trailing `IptvPrimaryButton("Download")` → Task 12's sheet — until Task 12 lands, wire it to the EXISTING full-download path `IptvViewModel.downloadMovie`-equivalent: add `fun downloadEpisode(episode: IptvEpisode, seriesName: String)` to `IptvSeriesDetailViewModel` calling `IptvDownloadManager.enqueueDownload(source.episodeUrl(episode), "$seriesName ${episode.title}")`); Cast tab = `MetadataRow("Cast", details?.cast)` + `MetadataRow("Director", details?.director)`.
  - Movie: hero + Play `IptvPrimaryButton` (→ `iptvPlayerRoute("movie", streamId, ext, name)`) + Download button (same interim full-download wiring via a `downloadMovie()` on its VM).

- [ ] **Step 1: Failing VM tests**: series VM exposes `details` after load + `downloadEpisode` enqueues with joined title (fake manager captures url+title); movie VM loads `vodInfo`, `toggleFavorite` flips store, args passthrough.
- [ ] **Step 2: FAIL. Step 3: Implement screens + VMs + route wiring (browse `onOpenMovie` → detail). Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T9: Nova detail screens (series restyle + movie detail + cast tab)"`

---

### Task 10: Home screen + nav swap + login re-skin + old UI deletion

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvHomeScreen.kt`
- Delete: old composables in `app/src/main/kotlin/com/nourtube/app/iptv/IptvScreen.kt` — KEEP the file but reduce it to: the login form (re-skinned with IptvTheme: gradient background, `NourTubeLogo`, frosted TextFields, `IptvPrimaryButton("Login")`) + the parental PIN dialog (reused by home overflow). Everything else (TabRow, ChannelRow, grids) is deleted; port the catch-up preset list constant to `IptvBrowseScreen.kt` first (Task 7 already did — verify, then delete).
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (`ROUTE_IPTV` now renders home-or-login; new routes for master search/EPG/multi/catchup registered pointing at Task 13–16 screens — register each route IN ITS OWN TASK instead; here only home + existing).
- Test: compile gate + existing iptv suite.

**Interfaces:**

```kotlin
@Composable
fun IptvHomeScreen(
    onOpenSection: (String) -> Unit,      // "live"|"movies"|"series" → iptvBrowseRoute
    onMasterSearch: () -> Unit,           // Task 13 route (until it lands: hide the button? NO — register nothing; pass {} and add the button in Task 13) — simplest: this task takes ALL callbacks, later tasks only flip the wiring in NourTubeApp.kt from a snackbar("Coming next") to real navigate. Zero dead-looking UI: use snackbar until then.
    onEpg: () -> Unit, onMultiScreen: () -> Unit, onCatchUp: () -> Unit,
    onLogout: () -> Unit,
)
```

Home reads (via `IptvViewModel` — reuse: credentials/logout/parental already live there; add `val accountInfo: StateFlow<IptvAccountInfo?>` from the credential store and `val lastUpdated: StateFlow<Map<IptvSection, Long>>` + `fun refreshSection(section: IptvSection)` delegating to `IptvCatalogRepository` — inject it):
- Top bar: `NourTubeLogo`; clock `Text` ("h:mm a  MMM d,yyyy", `LaunchedEffect` loop `delay(60_000)` re-format `System.currentTimeMillis()`); "Master Search" pill (search icon + label, `IptvFrostedCard`) → onMasterSearch; settings IconButton → menu (Logout → onLogout confirm dialog; Parental lock → existing PIN dialog).
- Cards row (landscape `Row`, portrait `Column`): big LIVE TV card (Tv icon 48.dp, label, "Last updated: X" via new pure `fun formatAgo(thenMs: Long?, nowMs: Long): String` — "never" / "just now" / "N min ago" / "N h ago" / "N day(s) ago" — put it in `IptvBuckets.kt` with 5 unit tests here), refresh IconButton → `refreshSection`; MOVIES + SERIES cards same shape.
- Small buttons row: LIVE WITH EPG / MULTI-SCREEN / CATCH UP (`IptvFrostedCard` pills with icons).
- Footer row: "Expiration : ${formatExpirationDate(accountInfo?.expDateUnixSeconds)}" start; "Logged in : ${accountInfo?.username ?: creds.username}" end.
- `ROUTE_IPTV` destination logic: `credentials == null` → login form; else `IptvHomeScreen`.

- [ ] **Step 1: `formatAgo` failing tests → implement.**
- [ ] **Step 2: Build home screen + slim down IptvScreen.kt + rewire ROUTE_IPTV; snackbar placeholders for the 4 not-yet-built destinations ("Opens after next update" — replaced by Tasks 13–16).**
- [ ] **Step 3: Full iptv suite green (old IptvScreen tests: `IptvViewModelTest` tests VM not UI — verify none reference deleted composables) + compile + `assembleDebug`.**
- [ ] **Step 4: Commit** — `git commit -m "IPTV redesign T10: Nova home dashboard, nav swap, login re-skin, legacy UI removal"`

---

### Task 11: Player controls rebuild + screen-record fix + resume positions

**Files:**
- Rewrite controls in: `app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerScreen.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvPlayerViewModel.kt` (episode context + positions)
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (route gains optional query args)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvPlayerViewModelTest.kt` (extend)

**Interfaces:**
- Route change (optional args keep every existing call site valid):

```kotlin
private const val ROUTE_IPTV_PLAYER =
    "iptvPlayer/{kind}/{id}/{ext}/{title}?seriesId={seriesId}&season={season}&episodeNum={episodeNum}&resumeMs={resumeMs}"
// navArguments for the 4 new ones: StringType, defaultValue "" ("" = absent; resumeMs "" or "0" = none)
private fun iptvPlayerRoute(kind, id, ext, title, seriesId = "", season = "", episodeNum = "", resumeMs = 0L)
```

- `IptvPlayerViewModel` additions:
  - reads the new args; `val resumeMs: Long`
  - `val episodeContext: StateFlow<EpisodeContext?>` — non-null only for kind=series with seriesId: fetches `seriesInfo(seriesId)` once; `data class EpisodeContext(val episodes: List<IptvEpisode>, val currentIndex: Int, val next: IptvEpisode?)` (episodes = the season's list ordered by episodeNum; current matched by id).
  - `fun onProgress(positionMs: Long, durationMs: Long)` — throttled internally to ≥10s between writes (`lastSaveMs` guard); builds `IptvPlaybackPosition` (key "$kind:$id", poster null, title/ext from args) and `positionStore.save(...)`; only for kind movie|series and durationMs > 0.
  - `fun onPlaybackEnded()` → `positionStore.remove(key)`.
- Screen (screenshot 4 layout; ALL controls white on scrims; existing spinner/error/watchdog/Finished logic and event listener kept intact):
  - **Record fix (THE bug):** `mediaPlayer.attachViews(videoLayout, null, false, true)` — last param `useTextureView = true` (was false). MediaProjection can't capture SurfaceView overlay planes on many devices → black video with sound; TextureView is in-window composited and captured. Add exactly this comment. Verify `applyAspectMode` still called on aspect cycle (it operates on MediaPlayer, unaffected by view type).
  - Top scrim row: back; title (1 line ellipsis); Spacer; lock IconButton (`Icons.Filled.Lock`/`LockOpen`): when locked, EVERY control hides and taps show only a centered unlock button (state `isLocked`); settings IconButton → `DropdownMenu` hosting the aspect cycle + audio/subtitle menus (move the existing menu code here).
  - Center row (only when `!vm.isLiveChannel`): Replay10 icon → `mediaPlayer.time = (mediaPlayer.time - 10_000).coerceAtLeast(0)`; play/pause 56.dp; Forward10 → `+10_000` coerced to `length`.
  - Seek row (only `!isLiveChannel`): `Text(formatMs(position))` — `Slider` value=position/length, `onValueChangeFinished` → `mediaPlayer.time = ...`, colors AccentRed — `Text(formatMs(length))`. Position polled by `LaunchedEffect(status==Playing) { while(true) { position = mediaPlayer.time; length = mediaPlayer.length; vm.onProgress(position, length); delay(500) } }` (VM throttles persistence). `fun formatMs(ms: Long): String` "H:MM:SS"/"MM:SS" → put in `IptvBuckets.kt`, 4 unit tests.
  - Bottom row: Episodes button (only when `episodeContext != null`; opens `ModalBottomSheet` listing the season's episodes, current highlighted AccentRed, tap → `onPlayEpisode(next route)` — hoist as `onOpenEpisode: (IptvEpisode) -> Unit` param, NourTubeApp navigates with `popUpTo` current player `inclusive = true` so back doesn't stack players); Aspect Ratio (existing cycle + label); Speed: button label "Speed (${rate}x)" → DropdownMenu 0.5/0.75/1/1.25/1.5/2 → `mediaPlayer.rate = it` (state `rate`, default 1f — verify `setRate(float)`/`getRate()` exist in 3.6.5 via javap; they do in libVLC 3.x `org.videolan.libvlc.MediaPlayer`); Subtitles (existing spu menu relocated here); Next Episode button (enabled `episodeContext?.next != null`) → same `onOpenEpisode(next)`.
  - Record + Download buttons stay in the top scrim row (record existing; Download added in Task 12).
  - Resume: in the play `LaunchedEffect`, after `mediaPlayer.play()`, if `vm.resumeMs > 0` set `mediaPlayer.time = vm.resumeMs` once first Playing arrives (flag `resumeApplied`). `EndReached` for movie/series also calls `vm.onPlaybackEnded()`.
  - Continue-watching launch points: browse/detail screens pass `resumeMs` + series context when navigating (detail Play button uses saved position if its key matches; CONTINUE row in browse navigates straight to the player with `resumeMs` + `seriesId`/season/episodeNum from the stored `IptvPlaybackPosition` — extend Task 7's `onPlay*` wiring accordingly; movies from `moviesForRow(SPECIAL_CONTINUE)`).
- [ ] **Step 1: Failing VM tests**: episodeContext built (fake source returns 3-episode season; current index 1; next = ep3; last episode → next null); onProgress throttling (two calls 1s apart → one store write; 11s apart → two); ≥95% handled by store (already T4-tested) but VM passes through; onPlaybackEnded removes; live kind → onProgress no-ops; resumeMs parsed (absent → 0).
- [ ] **Step 2: FAIL. Step 3: Implement route+VM+screen (incl. the one-line attachViews fix). Step 4: green + compile + assembleDebug.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T11: Nova player controls, ±10s/speed/lock/episodes, resume, TextureView record fix"`

---

### Task 12: Part download (range-limited HLS capture) + download sheet

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/HlsPlaylist.kt` (durations parser + range filter)
- Modify: `app/src/main/kotlin/com/nourtube/app/iptv/IptvDownloadWorker.kt`, `IptvDownloadManager.kt` (range args)
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvDownloadSheet.kt`
- Modify: wiring in `IptvSeriesDetailScreen.kt`, `IptvMovieDetailScreen.kt`, `IptvPlayerScreen.kt` (+ their VMs get `downloadRange(startMs, endMs)` variants), `NourTubeApp.kt` (player's Download button param)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/HlsPlaylistTest.kt` (extend), `IptvDownloadNamingTest.kt` (extend)

**Interfaces:**

```kotlin
data class HlsSegment(val url: String, val durationSeconds: Double)
/** #EXTINF:<dur>, lines paired with their URLs; missing EXTINF → duration 0.0. Same tolerance as parseHlsMediaPlaylistSegments. */
fun parseHlsSegmentsWithDurations(playlistText: String, playlistUrl: String): List<HlsSegment>
/** Segments whose [cumStart, cumEnd) overlaps [startMs, endMs]; endMs<=0 → to the end; clamps; whole list if range covers all. */
fun filterHlsSegmentsByRange(segments: List<HlsSegment>, startMs: Long, endMs: Long): List<String>
/** " (part 05.00-15.30)" suffix from ms range, for the display name. */
fun partSuffix(startMs: Long, endMs: Long): String

// IptvDownloadManager: fun enqueueDownload(url: String, title: String, startMs: Long = 0, endMs: Long = 0): UUID
//   (0/0 = full; passed as worker input Data keys KEY_IPTV_RANGE_START_MS / KEY_IPTV_RANGE_END_MS)
// IptvDownloadWorker: after resolving the media playlist, if start/end present → segments =
//   filterHlsSegmentsByRange(parseHlsSegmentsWithDurations(...), start, end); empty selection → Result.failure().
//   Title passed already carries partSuffix (appended by the caller VM, keeping the worker dumb).

@Composable
fun IptvDownloadSheet(
    title: String,
    durationMs: Long,                       // 0 = unknown → hide Custom range + Last-10, keep Full + First-10
    onDismiss: () -> Unit,
    onDownload: (startMs: Long, endMs: Long) -> Unit,   // 0,0 = full
)
```

Sheet: `ModalBottomSheet` (IptvTheme colors) — rows: "Full video" / "First 10 minutes" (0, 600_000) / "Last 10 minutes" (durationMs-600_000 coerced ≥0, durationMs) / "Custom range" expands a `RangeSlider` 0..durationMs with `formatMs` labels + selected-length text + `IptvPrimaryButton("Download selected part")`. Duration source: episode `durationSecs*1000L`; movie: unknown until played → in the PLAYER the live `mediaPlayer.length` is passed; from movie DETAIL durationMs=0 (degraded options — honest).

- [ ] **Step 1: Failing tests**: durations parser (EXTINF decimals, missing → 0.0, relative URL resolution); range filter (mid-overlap inclusive, clamp past end, endMs=0 → tail, full-range → all, empty → empty); partSuffix format; naming test for title+suffix flow.
- [ ] **Step 2: FAIL. Step 3: Implement parser/filter/worker/manager/sheet + replace Task 9's interim direct-download wiring with the sheet everywhere (episode Download button, movie detail Download, player Download icon). Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T12: part download (HLS range capture) + Nova download sheet"`

---

### Task 13: Master Search

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvMasterSearchScreen.kt` (screen + `IptvMasterSearchViewModel`)
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (route `iptvMasterSearch`; home's onMasterSearch → navigate)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvMasterSearchViewModelTest.kt`

**Interfaces:**

```kotlin
data class MasterSearchResults(
    val channels: List<IptvChannel>, val movies: List<IptvMovie>, val series: List<IptvSeries>,
) { val isEmpty get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty() }

@HiltViewModel class IptvMasterSearchViewModel @Inject constructor(
    repo: IptvCatalogRepository, parentalStore: IptvParentalStore,
) : ViewModel() {
    val query: StateFlow<String>; fun setQuery(q: String)   // 300ms debounce into results
    val results: StateFlow<MasterSearchResults>              // empty query → empty results
    val isLoading: StateFlow<Boolean>                        // true while catalogs first-fetch
}
```

Search = `filterByQuery` (Task 5) over the three catalogs (fetched lazily on first non-blank query, `runCatching` each section independently — one section failing must not kill the others), each result list capped at 20, adult movies filtered when PIN configured (locked state — reuse the same rule as browse: hidden unless session-unlocked; simplest correct: always hide is_adult here when a PIN is configured, KDoc why). Screen: gradient background, header (back + `NourTubeLogo` + auto-focused TextField), grouped `LazyColumn`: section header "Live channels"/"Movies"/"Series" (AccentRed labelLarge) + rows (icon/poster 48.dp, name; tap: channel → play, movie/series → detail); "No results" empty state.

- [ ] **Step 1: Failing VM tests** (StandardTestDispatcher, `advanceTimeBy` for debounce): debounce collapses rapid setQuery; matching grouped results; blank → empty; caps at 20; one failing catalog still returns the other sections; adult hidden when PIN set.
- [ ] **Step 2: FAIL. Step 3: Implement + route + home wiring. Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T13: master search across live/movies/series"`

---

### Task 14: Live with EPG

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvEpgScreen.kt` (screen + `IptvEpgViewModel`)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvEpgViewModelTest.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (route `iptvEpg`; home wiring)

**Interfaces:**

```kotlin
sealed interface EpgEntryState {
    data object NotLoaded : EpgEntryState
    data object Loading : EpgEntryState
    data class Loaded(val nowPlaying: IptvEpgProgram?) : EpgEntryState   // null = portal has no data
}

@HiltViewModel class IptvEpgViewModel @Inject constructor(
    repo: IptvCatalogRepository, credentialStore: IptvCredentialStore, sourceFactory: IptvSourceFactory,
) : ViewModel() {
    val channels: StateFlow<List<IptvChannel>>                    // full live list
    val epgByStreamId: StateFlow<Map<String, EpgEntryState>>
    /** Called by the UI when a row becomes visible. Session-cached; max 4 concurrent (Semaphore); failure → Loaded(null). */
    fun requestEpg(streamId: String)
}
```

`IptvSource` needs `suspend fun shortEpg(streamId: String): List<IptvEpgProgram>` (Xtream → existing `XtreamApi.getShortEpg`; M3u → emptyList; update fakes). "Now playing" pick = first program whose `startUnixSeconds <= now <= endUnixSeconds`, else the list's first, else null — pure `fun pickNowPlaying(programs: List<IptvEpgProgram>, nowUnixSeconds: Long): IptvEpgProgram?` in `IptvBuckets.kt`. Screen: single-column LazyColumn of channels (logo, name, under it: program title + "HH:mm – HH:mm" TextSecondary, or "No program info"); rows call `requestEpg` via `LaunchedEffect(streamId)`; tap plays.

- [ ] **Step 1: Failing tests**: `pickNowPlaying` (inside window, none matching → first, empty → null); requestEpg dedupes (second call same id → 1 fetch), caps concurrency (launch 10, fake suspends: at most 4 in flight), failure → Loaded(null).
- [ ] **Step 2: FAIL. Step 3: Implement. Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T14: Live-with-EPG list (lazy, capped, cached)"`

---

### Task 15: Multi-Screen

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvMultiScreen.kt` (screen + `IptvMultiScreenViewModel` + pure `MultiScreenSlots`)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvMultiScreenTest.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (route `iptvMultiScreen`; home wiring)

**Interfaces:**

```kotlin
/** Pure slot state: 4 fixed slots, null = empty. */
data class MultiScreenSlots(val slots: List<IptvChannel?> = listOf(null, null, null, null), val focusedIndex: Int = 0) {
    fun withChannel(index: Int, channel: IptvChannel): MultiScreenSlots
    fun without(index: Int): MultiScreenSlots        // if removing the focused slot, focus moves to first non-null (or 0)
    fun focused(index: Int): MultiScreenSlots        // no-op when slot empty
}

@HiltViewModel class IptvMultiScreenViewModel @Inject constructor(
    repo: IptvCatalogRepository, credentialStore: IptvCredentialStore,
) : ViewModel() {
    val slots: StateFlow<MultiScreenSlots>
    val pickerChannels: StateFlow<List<IptvChannel>>     // full live list for the picker sheet
    fun assign(index: Int, channel: IptvChannel); fun remove(index: Int); fun focus(index: Int)
    fun streamUrl(channel: IptvChannel): String?          // xtreamLiveStreamUrl via current creds
}
```

Screen: 2×2 grid landscape / 2-row column portrait; each cell = its OWN `remember { LibVLC(...) }` + `MediaPlayer` + `VLCVideoLayout` in a small private `MultiScreenCell(channel, url, isFocused, onTap, onLongPress)` composable — created keyed on `channel.streamId` (`key(slotIndex, channel?.streamId) { ... }` so swapping a channel disposes/recreates cleanly), `attachViews(layout, null, false, true)` (TextureView — same record-fix rationale + multiple SurfaceViews stack badly), `--network-caching=1500`, muted unless focused (`mediaPlayer.volume = if (isFocused) 100 else 0` — re-applied on focus change AND on the Playing event, since libVLC can reset volume on media open), red 2.dp border when focused, mini spinner while buffering, mini error icon + tap-to-retry on error (per-cell, never whole-screen), release in `onDispose`. Empty cell: centered "+" → `ModalBottomSheet` channel picker (searchable via `filterByQuery`). Top bar: back + `NourTubeLogo` + Text("Multi-Screen") + TextSecondary caption "Playing many streams is heavy on your device".

- [ ] **Step 1: Failing tests** (pure `MultiScreenSlots` + VM): withChannel/without/focused semantics incl. focus-follow rule; assign→slots emits; streamUrl null without creds, correct URL with; remove clears.
- [ ] **Step 2: FAIL. Step 3: Implement. Step 4: green + compile + assembleDebug (native libs sanity).**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T15: multi-screen (up to 4 live cells, tap-to-focus audio)"`

---

### Task 16: Catch Up screen

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/iptv/IptvCatchUpScreen.kt` (screen + tiny VM)
- Test: `app/src/test/kotlin/com/nourtube/app/iptv/IptvCatchUpViewModelTest.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (route `iptvCatchUp`; home wiring — LAST placeholder snackbar removed)

**Interfaces:**
- `IptvCatchUpViewModel`: `val archiveChannels: StateFlow<List<IptvChannel>>` = live catalog filtered `tvArchive`, `val isLoading/error + retry()`.
- Screen: gradient list of archive channels (logo, name, "${tvArchiveDurationDays} days available" TextSecondary); tap → the SAME preset dropdown Task 7 ported (30 min/1 h/3 h/6 h/Yesterday, capped to retention — reuse that exact composable: extract it in this task to `IptvCatchupPresets.kt` if it isn't shared-friendly where it sits) → `onPlayCatchup` → existing `iptvCatchupRoute`. Empty state: "Your portal doesn't advertise catch-up on any channel."

- [ ] **Step 1: Failing VM test**: only tvArchive channels surface; error→retry path.
- [ ] **Step 2: FAIL. Step 3: Implement. Step 4: green + compile.**
- [ ] **Step 5: Commit** — `git commit -m "IPTV redesign T16: catch-up channel list screen"`

---

### Task 17: Final review, full build, APK

- [ ] **Step 1:** Re-read the spec top to bottom; grep for leftover placeholder snackbars ("Opens after next update") — must be zero; verify old Nova-flow-replaced code is gone (`IptvTab`, TabRow usages: `grep -rn "IptvTab" app/src` → only git history).
- [ ] **Step 2:** Full gate: `gradlew.bat testDebugUnitTest assembleDebug --no-daemon` → BUILD SUCCESSFUL; aggregate JUnit XMLs → 0 failures (progress.md precedent: verify via XML, not console).
- [ ] **Step 3:** Report APK path + size (`app/build/outputs/apk/debug/`, per-ABI; arm64 is the user's).
- [ ] **Step 4:** Update `.superpowers/sdd/progress.md` with a Round-7 ledger section; commit.
- [ ] **Step 5:** Hand the user the on-device verification checklist: red theme everywhere; home (clock/expiration/username/refresh); two-pane browse + counts + search; continue watching resume; detail pages + cast; part download produces a playable partial file; player (±10s, speed, lock, episodes, next episode, seek); **screen record now captures VIDEO on live channels** (the TextureView fix — top priority); EPG list (may be "No program info" — portal-dependent); multi-screen 2 then 4 cells; catch-up (still format-unverified); Arabic titles render correctly.

---

## Self-review notes (already applied)

- Spec §3.5 movie detail: covered by Task 9. §4.7 expiration: Task 2 + Task 10 footer. §5 record fix folded into Task 11 (same file — one commit avoids a broken intermediate overlay). Continue-watching *navigation* (resume from browse) explicitly wired in Task 11's last bullet, not just stored.
- Task 7 temporarily routes `onOpenMovie` straight to the player; Task 9 swaps it to the detail route — both states compile and behave sensibly (no dead button at any commit).
- Type names checked across tasks: `IptvSection`, `IptvSidebarRow`, `IptvPlaybackPosition`, `IptvContentDetails`, `HlsSegment`, `EpisodeContext`, `MultiScreenSlots`, `EpgEntryState` — each defined once, in the task that owns its file.
- Every `IptvSource` change (Tasks 2, 8, 14) lists "update fakes" — the suite has ~6 fake sources; missing one fails compile, which the gate catches.
