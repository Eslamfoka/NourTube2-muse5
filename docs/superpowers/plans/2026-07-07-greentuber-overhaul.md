# GreenTuber-Style Overhaul Implementation Plan (Feature Round 4)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn NourTube into a GreenTuber-style YouTube frontend: 4-tab nav (Home/Music/Subscriptions/Library), top bar everywhere, Google-account onboarding, local subscriptions/history/playlists, per-video options sheet, screen recording, red N+Y launcher icon.

**Architecture:** Local-first (NewPipeExtractor cannot authenticate — all personalization is on-device). New `:library-api`/`:library-impl` modules hold DataStore-backed repositories. `Video`/`ContentSource` gain channel/music/metadata support. App nav is restructured; feature screens live in `:feature-browse` (feeds) and new `:feature-library` (library suite).

**Tech Stack:** Kotlin, Compose M3, Hilt, DataStore + kotlinx-serialization-json, Coil 3, NewPipeExtractor 0.26.3, Media3, MediaProjection/MediaRecorder.

**Spec:** docs/superpowers/specs/2026-07-07-greentuber-overhaul-design.md (read it first).

## Global Constraints

- Follow existing repo conventions exactly: api/impl module split, Hilt `@Binds` modules, `AppResult` for extractor results, Turbine for flow tests, `kotlinx.coroutines.test`.
- Every Java-interop value from NewPipeExtractor is treated as nullable (platform types crash otherwise — Round 3 lesson).
- Every task ends with: that module's tests passing AND `gradlew.bat assembleDebug` still succeeding (run `gradlew.bat :module:testDebugUnitTest assembleDebug`), then a commit ending with `Co-Authored-By:` trailer per repo convention.
- No new remote repositories beyond what settings.gradle.kts already has (google/mavenCentral/jitpack). FAIL_ON_PROJECT_REPOS is on.
- Never block the UI on network; every fetch degrades to empty-state/snackbar, never a crash.
- User-facing strings: English, match GreenTuber terminology from the spec (e.g. "Watch Later", "Not interested", "Don't recommend channel").
- All new Compose screens take callbacks, never NavController.
- CHANNEL ID CONVENTION: `channelId` is the canonical channel **URL** string from NewPipeExtractor (e.g. `https://www.youtube.com/channel/UC...`). URL-encode it when placing in a nav route (`java.net.URLEncoder.encode(id, "UTF-8")`), decode on read.

---

### Task 1: Model + extractor extensions (Video metadata, music feed, channel fetch, SCREEN_RECORD feature)

**Files:**
- Modify: `core-model/src/main/kotlin/com/nourtube/app/core/model/Video.kt`
- Modify: `core-model/src/main/kotlin/com/nourtube/app/core/model/Feature.kt`
- Create: `core-model/src/main/kotlin/com/nourtube/app/core/model/ChannelContent.kt`
- Modify: `extractor-api/src/main/kotlin/com/nourtube/app/extractor/api/ContentSource.kt`
- Modify: `extractor-impl/src/main/kotlin/com/nourtube/app/extractor/impl/NewPipeContentSource.kt`
- Test: extend `extractor-impl/src/test/kotlin/...` existing pure-helper tests if mapping helpers change.

**Interfaces (Produces):**
```kotlin
// core-model
data class Video(
    val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    val channelId: String? = null,        // canonical channel URL (see Global Constraints)
    val channelAvatarUrl: String? = null,
    val viewCount: Long? = null,          // null = unknown
    val uploadedText: String? = null,     // e.g. "1 month ago"
    val uploadedAtMillis: Long? = null,   // epoch millis when parseable, else null
)
enum class Feature { NO_ADS, BACKGROUND_PLAYBACK, POPUP_PLAYER, DOWNLOADS, HD_DOWNLOADS, SCREEN_RECORD }
data class ChannelContent(val channel: Channel, val videos: List<Video>)

// extractor-api
interface ContentSource {
    suspend fun fetchHome(): AppResult<List<Video>>
    suspend fun fetchMusic(): AppResult<List<Video>>
    suspend fun search(query: String): AppResult<List<Video>>
    suspend fun fetchChannel(channelId: String): AppResult<ChannelContent>
}
```

**Steps:**
- [ ] Extend `Video` exactly as above (defaulted params — existing call sites must not change). Add `SCREEN_RECORD` to `Feature`. Add `ChannelContent`.
- [ ] Grep for exhaustive `when` over `Feature` (vip modules, paywall copy) — add a `SCREEN_RECORD` branch everywhere the compiler demands, with user copy "Screen recording". Check `vip-impl`'s tier→features catalog and grant `SCREEN_RECORD` to the same tier that has `DOWNLOADS`.
- [ ] In `NewPipeContentSource.toVideo()`, populate the new fields: `channelId = item.uploaderUrl` (nullable-safe), `channelAvatarUrl = bestThumbnailUrl(item.uploaderAvatars)` (guard: uploaderAvatars may be null/empty), `viewCount = item.viewCount.takeIf { it >= 0 }`, `uploadedText = item.textualUploadDate`, `uploadedAtMillis = item.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli()` wrapped in a broad `runCatching`.
- [ ] Implement `fetchMusic()`: reuse the existing category-kiosk fetch helper with ONLY the music kiosk id already used by `fetchHome()` (read the file — the id constant exists there).
- [ ] Implement `fetchChannel(channelId)`: `ChannelInfo.getInfo(ServiceList.YouTube, channelId)` for name/avatar (avatars list → `bestThumbnailUrl`), then fetch the uploads/videos tab via `ChannelTabInfo.getInfo(service, info.tabs.first { it.contentFilters.contains(ChannelTabs.VIDEOS) })` — verify the exact v0.26.3 API against the resolved jar in `~/.gradle` before writing code (Round 3 precedent: verify signatures, don't guess). Map items with `toVideo()`, catch IOException/ExtractionException → `AppResult.Failure`. Also null-guard `info.name`.
- [ ] Tests: extractor network paths stay untested (repo precedent), but any new pure helper gets a unit test. Run `gradlew.bat :core-model:testDebugUnitTest :extractor-impl:testDebugUnitTest :vip-impl:testDebugUnitTest assembleDebug` — all green.
- [ ] Commit: `Extend Video/ContentSource with channel, music and metadata support`.

---

### Task 2: `:library-api` + `:library-impl` modules (profile, subscriptions, history, watch later, liked, playlists, hidden, inbox)

**Files:**
- Modify: `settings.gradle.kts` (add `":library-api", ":library-impl"`)
- Modify: `gradle/libs.versions.toml` (add `kotlinx-serialization-json` lib + `kotlin-serialization` plugin, `version.ref = "kotlin"` for the plugin)
- Create: `library-api/build.gradle.kts` (android library, mirrors `vip-api`'s; deps: core-model, coroutines)
- Create: `library-impl/build.gradle.kts` (mirrors `vip-impl`'s: Hilt, DataStore preferences, kotlinx-serialization plugin+json; deps: library-api, core-model, core-common)
- Create in `library-api/src/main/kotlin/com/nourtube/app/library/api/`: `UserProfile.kt`, `SubscribedChannel.kt`, `HistoryEntry.kt`, `Playlist.kt`, `Repositories.kt`
- Create in `library-impl/src/main/kotlin/com/nourtube/app/library/impl/`: `LibraryDataStore.kt`, `StoredVideo.kt` (serializable DTO + mappers), one impl file per repository, `LibraryBindsModule.kt`
- Test: `library-impl/src/test/kotlin/...` one test class per repository impl.
- Modify: `app/build.gradle.kts` (add implementation deps on both new modules)

**Interfaces (Produces — exact, later tasks depend on these):**
```kotlin
package com.nourtube.app.library.api

data class UserProfile(val displayName: String, val email: String?, val isSignedIn: Boolean)
data class SubscribedChannel(val channelId: String, val name: String, val avatarUrl: String, val subscribedAtMillis: Long)
data class HistoryEntry(val video: Video, val watchedAtMillis: Long)
data class Playlist(val id: String, val name: String, val videos: List<Video>)

interface ProfileRepository {
    val profile: Flow<UserProfile?>            // null => onboarding not completed
    suspend fun save(profile: UserProfile)
}
interface SubscriptionsRepository {
    val subscriptions: Flow<List<SubscribedChannel>>   // newest-subscribed first
    suspend fun subscribe(channel: SubscribedChannel)  // idempotent by channelId
    suspend fun unsubscribe(channelId: String)
    fun isSubscribed(channelId: String): Flow<Boolean>
}
interface WatchHistoryRepository {
    val history: Flow<List<HistoryEntry>>      // newest first, capped at 500
    suspend fun record(video: Video, watchedAtMillis: Long) // re-watch moves entry to front
    suspend fun clear()
}
interface VideoListRepository {
    val videos: Flow<List<Video>>              // newest-added first
    suspend fun add(video: Video)              // idempotent by video.id
    suspend fun remove(videoId: String)
    fun contains(videoId: String): Flow<Boolean>
}
interface WatchLaterRepository : VideoListRepository
interface LikedVideosRepository : VideoListRepository
interface PlaylistsRepository {
    val playlists: Flow<List<Playlist>>
    suspend fun create(name: String): String   // returns new playlist id (UUID string)
    suspend fun rename(id: String, name: String)
    suspend fun delete(id: String)
    suspend fun addVideo(playlistId: String, video: Video)      // idempotent
    suspend fun removeVideo(playlistId: String, videoId: String)
}
interface HiddenContentRepository {
    val hiddenVideoIds: Flow<Set<String>>
    val hiddenChannelIds: Flow<Set<String>>
    suspend fun hideVideo(videoId: String)
    suspend fun hideChannel(channelId: String)
}
interface InboxStateRepository {
    val lastOpenedMillis: Flow<Long>           // 0 default
    suspend fun markOpened(nowMillis: Long)
}
```

**Implementation notes:**
- One `preferencesDataStore(name = "library")` (do NOT reuse vip-impl's store). Each store = one `stringPreferencesKey` holding a JSON array, encoded with kotlinx-serialization. `Video` is NOT serializable — define `@Serializable data class StoredVideo(...)` mirroring all 10 Video fields + `toVideo()/fromVideo()` mappers.
- Corrupt/unparseable JSON must decode to empty list (try/catch), never crash (mirrors EntitlementPreferencesCodec's tolerance).
- TDD each repo: cap at 500 (record 501 → oldest dropped), re-watch moves to front, idempotent add/subscribe, contains()/isSubscribed() flip, playlist CRUD, corrupt-JSON tolerance. Use a real in-memory DataStore via `PreferenceDataStoreFactory.create` with `TemporaryFolder`/tmp file + `TestScope` (see vip-impl tests for the working pattern in this repo).
- [ ] Write failing tests per repository, implement, `gradlew.bat :library-impl:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Add library-api/library-impl: local profile, subscriptions, history, playlists`.

---

### Task 3: Red N+Y launcher icon

**Files:**
- Create: `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/drawable/ic_launcher_background.xml`
- Create: `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `ic_launcher_round.xml`
- Modify: `app/src/main/AndroidManifest.xml` (`android:icon="@mipmap/ic_launcher"` + `android:roundIcon="@mipmap/ic_launcher_round"` on `<application>`; remove stale icon attrs if any)

**Step — use these exact files:**

`ic_launcher_background.xml`:
```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#C4181F" android:pathData="M0,0h108v108h-108z"/>
    <path android:fillColor="#A31217"
        android:pathData="M0,84 C30,74 78,94 108,84 L108,108 L0,108 Z"/>
</vector>
```

`ic_launcher_foreground.xml` (white rounded play triangle + NY monogram):
```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- rounded-corner play triangle, centered slightly above middle -->
    <path android:fillColor="#FFFFFF"
        android:pathData="M42,32 C40,30.8 37.5,32.2 37.5,34.6 L37.5,63.4 C37.5,65.8 40,67.2 42,66 L67,52.6 C69,51.4 69,48.6 67,47.4 Z"/>
    <!-- N -->
    <path android:fillColor="#FFFFFF"
        android:pathData="M36,74 L36,88 L39.2,88 L39.2,79.6 L45.2,88 L48.4,88 L48.4,74 L45.2,74 L45.2,82.4 L39.2,74 Z"/>
    <!-- + -->
    <path android:fillColor="#FFD54A"
        android:pathData="M52.6,79.6 L56.2,79.6 L56.2,76 L58.8,76 L58.8,79.6 L62.4,79.6 L62.4,82.2 L58.8,82.2 L58.8,85.8 L56.2,85.8 L56.2,82.2 L52.6,82.2 Z"/>
    <!-- Y -->
    <path android:fillColor="#FFFFFF"
        android:pathData="M66,74 L69.8,74 L72.4,79 L75,74 L78.8,74 L74,82 L74,88 L70.8,88 L70.8,82 Z"/>
</vector>
```

`mipmap-anydpi-v26/ic_launcher.xml` (and identical `ic_launcher_round.xml`):
```xml
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background"/>
    <foreground android:drawable="@drawable/ic_launcher_foreground"/>
</adaptive-icon>
```
- [ ] Delete/replace any existing mipmap pngs or icon resources that conflict (check `app/src/main/res/`). `gradlew.bat assembleDebug` green.
- [ ] Commit: `Add red N+Y adaptive launcher icon`.

---

### Task 4: core-ui shared components (top bar, video card, options sheet) + move duration formatter

**Files:**
- Modify: `core-ui/build.gradle.kts` (add coil-compose + coil-network-okhttp + material-icons-extended if not present)
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/components/NourTubeTopBar.kt`
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/components/VideoCard.kt`
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/components/VideoOptionsSheet.kt`
- Create: `core-ui/src/main/kotlin/com/nourtube/app/core/ui/components/DurationFormatting.kt` (move from feature-browse, same function name)
- Modify: `feature-browse/.../DurationFormatting.kt` + test → DELETE (moved to core-ui with its test), update BrowseScreen import.

**Interfaces (Produces):**
```kotlin
package com.nourtube.app.core.ui.components

@Composable fun NourTubeTopBar(
    profileInitial: String,           // one uppercase char, e.g. "E"
    showUnseenDot: Boolean,
    onNotificationsClick: () -> Unit,
    onSearchClick: () -> Unit,
    onAccountClick: () -> Unit,
)
// Wordmark: Text "Nour" color Color(0xFFE53935) bold + "Tube" onSurface bold, then a small
// "VIP" badge Text color Color(0xFFFFD54A). Right side: bell IconButton with a 6dp red dot
// overlay when showUnseenDot, search IconButton, then a 32dp circle (CircleShape, primary
// container color) containing profileInitial.

@Composable fun VideoCard(          // GreenTuber-style large card
    video: Video,
    onClick: () -> Unit,
    onLongPress: () -> Unit,        // opens options sheet (combinedClickable)
    onOptionsClick: () -> Unit,     // 3-dot, same as onLongPress
    modifier: Modifier = Modifier,
)
// Layout: full-width 16:9 AsyncImage with duration badge bottom-right
// (formatVideoDuration on dark rounded bg); below: row of 40dp channel-avatar AsyncImage
// (only when channelAvatarUrl != null), column(title 2-line ellipsis, "channelName •
// {viewCount formatted like 51K} views • uploadedText" — omit null parts), 3-dot IconButton.

fun formatViewCount(count: Long): String  // 999→"999", 51_234→"51K", 3_400_000→"3.4M" (pure, tested)

data class VideoOption(val key: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
@Composable fun VideoOptionsSheet(  // ModalBottomSheet listing options
    videoTitle: String,
    videoChannel: String,
    options: List<VideoOption>,
    onOptionSelected: (String) -> Unit,  // passes VideoOption.key
    onDismiss: () -> Unit,
)
```
- [ ] TDD `formatViewCount` + moved `formatVideoDuration` tests in core-ui (`core-ui/src/test/...`; check core-ui build file has junit — add if missing, mirror feature-browse's test setup).
- [ ] `gradlew.bat :core-ui:testDebugUnitTest :feature-browse:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Add shared top bar, video card and options sheet to core-ui`.

---

### Task 5: App shell — 4-tab nav, onboarding sign-in, account sheet, search screen

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/NourTubeApp.kt` (nav overhaul)
- Create: `app/src/main/kotlin/com/nourtube/app/onboarding/OnboardingScreen.kt`, `OnboardingViewModel.kt`
- Create: `app/src/main/kotlin/com/nourtube/app/AccountSheet.kt`
- Create: `feature-browse/src/main/kotlin/com/nourtube/app/feature/browse/SearchScreen.kt`, `SearchViewModel.kt`
- Test: `app/src/test/.../OnboardingViewModelTest.kt`, `feature-browse/src/test/.../SearchViewModelTest.kt`

**Interfaces:**
- Consumes: `ProfileRepository`, `NourTubeTopBar`, `VideoCard` (Task 2/4).
- Produces routes: `home`, `music`, `subscriptions`, `library`, `search`, `notifications`, `channel/{channelId}` (URL-encoded), `history`, `watchLater`, `liked`, `playlists`, `playlist/{playlistId}`, plus existing `downloads`, `settings`, `paywall`, `player/{videoId}`.
- Produces: `OnboardingViewModel` with `fun completeSignIn(displayName: String, email: String?)` and `fun skip()` (saves `UserProfile(isSignedIn = email != null)`); `SearchViewModel` with `val query: StateFlow<String>`, `fun onQueryChange(String)`, `fun search()`, `val results: StateFlow<SearchUiState>` (`Idle/Loading/Success(List<Video>)/Error(String)`).

**Implementation notes:**
- In `NourTubeApp()`: collect `profile` from a small `AppShellViewModel` (`@HiltViewModel`, injects ProfileRepository). While `null` (and DataStore has loaded — use a `loaded` boolean so we don't flash onboarding), show `OnboardingScreen` INSTEAD of the Scaffold. Otherwise show Scaffold with the 4-tab `NavigationBar`: Home (`Icons.Filled.Home`), Music (`Icons.Filled.MusicNote`), Subscriptions (`Icons.Filled.Subscriptions`), Library (`Icons.Filled.VideoLibrary`) — keep the existing popUpTo/saveState pattern.
- Google account picker in OnboardingScreen:
```kotlin
val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
    val email = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
    if (result.resultCode == Activity.RESULT_OK && email != null) {
        viewModel.completeSignIn(displayName = email.substringBefore("@"), email = email)
    }
}
// Button "Sign in with Google":
@Suppress("DEPRECATION")
val intent = AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
runCatching { launcher.launch(intent) }.onFailure { /* snackbar + fall back to manual name field */ }
```
  Screen also has a manual name TextField + "Continue" and a "Skip" text button → `skip()` saves `UserProfile("Guest", null, false)`.
- Each of the 4 tab screens gets `NourTubeTopBar` (profileInitial from profile displayName first char uppercase, else "N"); bell → `notifications` route, search → `search`, avatar → `AccountSheet` (ModalBottomSheet: profile name/email, "VIP settings" → `settings`, "Downloads" → `downloads`, "Sign out" → clears profile back to onboarding via `ProfileRepository.save`? NO — add nothing to the interface; "Sign out" = `save(UserProfile("Guest", null, false))` is wrong UX; instead omit Sign out this round). Placement: top bar lives INSIDE each tab screen (screens receive the callbacks), or simpler: app Scaffold `topBar` shown only when current route is one of the 4 tabs — choose this (single place, always consistent). `showUnseenDot` from Task 8's `InboxViewModel` (until Task 8 lands, pass `false`).
- Placeholder tab content: until Tasks 6-9 land, `music`/`subscriptions`/`library` routes render the existing `BrowseScreen` or a simple "Coming tonight" `Text` — the app must compile and run at this commit; Tasks 6-9 replace them.
- SearchScreen: TopAppBar-less; a TextField row with back arrow + LazyColumn of `VideoCard`s; IME search action triggers `search()`. On click → player route; on options → no-op until Task 10 (pass empty callback).
- [ ] TDD both ViewModels (fake repositories/ContentSource per repo test precedent). `gradlew.bat :app:testDebugUnitTest :feature-browse:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Restructure nav to 4 GreenTuber-style tabs with onboarding and search`.

---

### Task 6: Home tab redesign (rich personalized feed)

**Files:**
- Modify: `feature-browse/.../BrowseScreen.kt`, `BrowseViewModel.kt` (read current shape first)
- Modify: `feature-browse/build.gradle.kts` (add library-api dep)
- Test: extend `feature-browse/src/test/.../BrowseViewModelTest.kt`

**Interfaces:**
- Consumes: `ContentSource.fetchHome/fetchChannel`, `SubscriptionsRepository.subscriptions`, `HiddenContentRepository`, `VideoCard`.
- Produces: `BrowseScreen(viewModel, onVideoClick: (String) -> Unit, onVideoOptions: (Video) -> Unit)` — the options callback signature every later list screen also uses.

**Implementation notes:**
- ViewModel: two independent sections in one `LazyColumn`: (1) "From your subscriptions" — take up to 5 newest subscriptions, `fetchChannel` each concurrently (async/awaitAll, per-channel failure tolerated — reuse fetchHome's Round-3 pattern), take 3 newest videos each (sort by `uploadedAtMillis` desc, nulls last), cap 15; only shown when non-empty. (2) Trending (existing fetchHome). Both filtered by hidden video ids AND hidden channel ids. Combine with `combine(homeFlow, subsFeedFlow, hiddenVideos, hiddenChannels)`.
- Replace `ListItem` rows with `VideoCard` (click → player; long-press/3-dot → `onVideoOptions(video)`).
- TDD: hidden filtering, subscription-section assembly/ordering/cap, per-channel failure tolerance (fake ContentSource).
- [ ] `gradlew.bat :feature-browse:testDebugUnitTest assembleDebug` green. Commit: `Redesign Home into personalized rich-card feed`.

---

### Task 7: Music tab

**Files:**
- Create: `feature-browse/.../MusicScreen.kt`, `MusicViewModel.kt`
- Modify: `app/.../NourTubeApp.kt` (route `music` → MusicScreen)
- Test: `feature-browse/src/test/.../MusicViewModelTest.kt`

**Interfaces:** `MusicScreen(viewModel, onVideoClick: (String) -> Unit, onVideoOptions: (Video) -> Unit)`; ViewModel mirrors BrowseViewModel but calls `fetchMusic()`, filters hidden, exposes `Loading/Success/Error` UI state (copy Browse's state enum shape).

- [ ] TDD ViewModel (fake ContentSource), wire route, `gradlew.bat :feature-browse:testDebugUnitTest :app:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Add Music tab backed by the music trending kiosk`.

---

### Task 8: Subscriptions tab, channel screen, notifications screen + bell dot

**Files:**
- Create: `feature-browse/.../SubscriptionsScreen.kt`, `SubscriptionsViewModel.kt`, `ChannelScreen.kt`, `ChannelViewModel.kt`, `NotificationsScreen.kt`, `NotificationsViewModel.kt`
- Modify: `app/.../NourTubeApp.kt` (routes `subscriptions`, `channel/{channelId}`, `notifications`; bell dot wiring)
- Test: ViewModel tests for all three.

**Interfaces:**
- `SubscriptionsScreen(viewModel, onChannelClick: (channelId: String) -> Unit, onVideoClick: (String) -> Unit, onVideoOptions: (Video) -> Unit)` — horizontal row of subscribed-channel avatars (40dp circle + name) on top, combined latest-uploads feed below (same assembly as Task 6's subscriptions section but ALL subscriptions, cap 50, sorted by uploadedAtMillis desc nulls-last). Empty state text: "Subscribe to channels to see their videos here".
- `ChannelViewModel(savedStateHandle)` reads URL-decoded `channelId`; `ChannelScreen(viewModel, onVideoClick, onVideoOptions, onBack: () -> Unit)` — header (avatar, name, Subscribe/Unsubscribe `Button` toggling via `SubscriptionsRepository`, state from `isSubscribed`), uploads list of `VideoCard`s (from `fetchChannel`).
- `NotificationsViewModel`: same subscriptions feed; entries with `uploadedAtMillis > lastOpenedMillis` render with a leading colored dot; on screen open call `markOpened(now)`.
- Bell dot: `InboxViewModel` in app module — combines `InboxStateRepository.lastOpenedMillis` with the newest `uploadedAtMillis` cached from the last subscriptions-feed fetch. To keep it honest and simple: `NotificationsViewModel`'s fetch writes the newest seen upload-millis into a `MutableStateFlow` on a `@Singleton` helper `SubscriptionsFeedCache` (library-impl or app-level plain class, `@Inject constructor()`, holds `val newestUploadMillis = MutableStateFlow(0L)`) that Home's/Subscriptions'/Notifications' feed assemblies also update. Dot = `newestUploadMillis > lastOpenedMillis`.
- [ ] TDD ViewModels (fakes). `gradlew.bat :feature-browse:testDebugUnitTest :app:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Add Subscriptions tab, channel pages and notifications inbox`.

---

### Task 9: `:feature-library` module (Library tab suite)

**Files:**
- Modify: `settings.gradle.kts` (+ `":feature-library"`), `app/build.gradle.kts` (dep)
- Create: `feature-library/build.gradle.kts` (mirror feature-browse's; deps: core-model, core-ui, core-common, library-api, Hilt, Compose, coil)
- Create in `feature-library/src/main/kotlin/com/nourtube/app/feature/library/`: `LibraryScreen.kt`, `LibraryViewModel.kt`, `VideoListScreen.kt` (shared by history/watch-later/liked), `HistoryViewModel.kt`, `WatchLaterViewModel.kt`, `LikedViewModel.kt`, `PlaylistsScreen.kt`, `PlaylistsViewModel.kt`, `PlaylistDetailScreen.kt`, `PlaylistDetailViewModel.kt`
- Modify: `app/.../NourTubeApp.kt` (route `library` → LibraryScreen; routes history/watchLater/liked/playlists/playlist/{playlistId})
- Test: ViewModel tests (history list mapping, remove, playlist CRUD flows).

**Interfaces:**
- `LibraryScreen(viewModel, onHistoryClick, onWatchLaterClick, onLikedClick, onDownloadsClick, onPlaylistsClick, onPlaylistClick: (String) -> Unit, onVideoClick: (String) -> Unit)` — GreenTuber layout: "Recent Videos" horizontal LazyRow of small cards (140dp wide thumbnail + 2-line title) from history (first 10); then ListItem rows with leading icons: History (`Icons.Filled.History`), Watch Later (`Icons.Filled.WatchLater`), Liked Videos (`Icons.Filled.ThumbUp`, subtitle "N Videos" from liked count), Downloads (`Icons.Filled.Download` — navigates to EXISTING `downloads` route); then "Playlists" section header + playlist rows (first video thumbnail, name, count) + "New playlist" row with a name dialog.
- `VideoListScreen(title: String, videos: List<Video>, onVideoClick, onVideoOptions, onRemove: (String) -> Unit, onBack)` — reused 3× with the matching repository-backed ViewModel each.
- PlaylistDetail: rename (dialog), delete (confirm dialog), remove video (via options or trailing icon).
- [ ] TDD ViewModels. `gradlew.bat :feature-library:testDebugUnitTest :app:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Add Library tab: history, watch later, liked, playlists, downloads entry`.

---

### Task 10: Video options sheet — global wiring + actions

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/VideoActionsViewModel.kt`, `app/.../VideoOptionsHost.kt`
- Modify: `app/.../NourTubeApp.kt` (host the sheet at Scaffold level; thread `onVideoOptions` into every screen from Tasks 5-9)
- Test: `app/src/test/.../VideoActionsViewModelTest.kt`

**Interfaces:**
- `VideoActionsViewModel` (@HiltViewModel): injects WatchLater/Liked/Playlists/Hidden/Subscriptions repos + `PlayerDownloadBridge`-equivalent (reuse existing bridge class) + `FeatureGate` (whatever vip-api exposes — read it). Exposes `val activeVideo: StateFlow<Video?>`, `fun open(video: Video)`, `fun dismiss()`, `fun onOption(key: String)`, `val events: SharedFlow<VideoActionEvent>` (`sealed`: `NavigateToPlayer(videoId, backgroundPlay: Boolean)`, `ShowSnackbar(msg)`, `ShowPlaylistPicker(video)`, `RequirePaywall`).
- Options list built per video: `play` ("Play"), `play_background` ("Start playing in the background") — navigates to player with existing background-playback VIP gating handled on the player side, `add_playlist` ("Add to playlist") → playlist picker dialog (list + "New playlist"), `download` ("Download") → existing full-video download path incl. VIP gate/paywall event, `watch_later` ("Add to Watch Later") / ("Remove from Watch Later") based on contains, `like` ("Like") / ("Unlike"), `not_interested` ("Not interested") → hideVideo + snackbar, `dont_recommend` ("Don't recommend channel", only when channelId != null) → hideChannel + snackbar, `subscribe`/`unsubscribe` ("Subscribe"/"Unsubscribe", only when channelId != null; subscribing stores SubscribedChannel(channelId, channelName, channelAvatarUrl ?: "", now)).
- `VideoOptionsHost(viewModel, snackbarHostState, onNavigateToPlayer: (String) -> Unit, onPaywall: () -> Unit)` — renders `VideoOptionsSheet` + playlist picker dialog + collects events.
- [ ] TDD the ViewModel option-list construction + each action against fakes. `gradlew.bat :app:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Wire per-video options sheet with playlist, watch later, like, hide, subscribe actions`.

---

### Task 11: Player integration — history recording, like/watch-later/subscribe, screen recording

**Files:**
- Modify: `player/.../PlayerScreen.kt` + its ViewModel (read them first — screenshot/clip/download buttons live here; follow their exact gating/snackbar patterns)
- Create: `app/src/main/kotlin/com/nourtube/app/record/ScreenRecordService.kt`, `ScreenRecordController.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/.../NourTubeApp.kt` player route (pass new callbacks via a bridge VM like PlayerDownloadBridge — create `PlayerLibraryBridge` in app)
- Test: bridge/controller logic tests where pure.

**Implementation notes:**
- History: `PlayerLibraryBridge` (@HiltViewModel in app) with `fun onVideoOpened(videoId: String)` — needs the full `Video` for a rich history entry; current player flow only has videoId. Fetch metadata? NO network duplication: pass the `Video` through navigation instead — too invasive. Pragmatic: `WatchHistoryRepository.record(Video(id = videoId, title = <title from player state>, ...))` — the player ViewModel already resolves stream/title (read it; Round-2 notes say title wasn't passed to MediaSession, videoId used — if title is genuinely unavailable, record with `title = videoId` and leave a TODO-free honest comment). Better: `VideoActionsViewModel`/list screens call `record()` BEFORE navigating (they hold the full Video) — do that (record-on-tap in the 4 list surfaces via a tiny `HistoryRecorder` injected use in each list VM? Simplest single point: `VideoActionsViewModel.recordAndPlay(video)`; make ALL VideoCard onClick paths route through `videoActions.recordAndPlay(video)` in NourTubeApp wiring). Choose this: record-on-tap at the app wiring layer. Player screen unchanged for history.
- Like/Watch-later/Subscribe on player: add three `IconButton`s near existing action row using `PlayerLibraryBridge` (injects Liked/WatchLater/Subscriptions repos): toggle + filled/outline icon by `contains(videoId)` state. Subscribe button only if channel info available in player state; if not available, omit (don't fake it).
- Screen record (VIP `Feature.SCREEN_RECORD`, reuse existing gate/paywall pattern from download button):
  - Manifest: `<uses-permission android:name="android.permission.FOREGROUND_SERVICE"/>` (exists?), `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION"/>`, `<service android:name=".record.ScreenRecordService" android:exported="false" android:foregroundServiceType="mediaProjection"/>`.
  - PlayerScreen gets `onToggleScreenRecord` + `isRecording: Boolean` (red dot icon while recording). App side: `rememberLauncherForActivityResult(StartActivityForResult)` with `MediaProjectionManager.createScreenCaptureIntent()`; on RESULT_OK start `ScreenRecordService` (startForegroundService) passing resultCode + data extras.
  - Service: `startForeground` immediately (reuse the existing notification-channel helper pattern from PlaybackService/DownloadService — read one), then `MediaProjectionManager.getMediaProjection(resultCode, data)`, `MediaRecorder` (H264/AAC? screen-only video is fine: VIDEO source SURFACE, no audio to avoid RECORD_AUDIO permission this round), `createVirtualDisplay` at real display metrics, output to `MediaStore.Video` collection `Movies/NourTube` (mirror ScreenshotSaver's MediaStore insert pattern incl. its pre-API-29 handling and its crash-guarded insert). Stop via service intent action from the same button; on stop: `MediaRecorder.stop()` guarded (throws if too short — catch + delete pending entry + snackbar "Recording too short"), release projection, `stopSelf()`. Register `MediaProjection.Callback` (required on API 34+ before capture).
  - Recording state to UI: service writes to a `@Singleton ScreenRecordController` (`@Inject constructor()`, `val isRecording = MutableStateFlow(false)`); bridge exposes it.
- [ ] `gradlew.bat :app:testDebugUnitTest :player:testDebugUnitTest assembleDebug` green.
- [ ] Commit: `Record watch history, add player library actions and VIP screen recording`.

---

### Task 12: Final review, build, APK

- [ ] Fresh code-review subagent over the whole round (`git diff <round-start-commit>..HEAD`), fix Critical/Important findings, defer Minors with notes in progress.md.
- [ ] `gradlew.bat testDebugUnitTest assembleDebug --no-daemon` — verify 0 failures via JUnit XML aggregation (repo precedent), APK at `app/build/outputs/apk/debug/app-debug.apk`, report size.
- [ ] Update `.superpowers/sdd/progress.md` (Round 4 section: per-task status, deferred minors, what the user must verify on-device).
- [ ] Commit remaining docs.

### Task 13 (STRETCH — only if Tasks 1-12 are fully green and committed): popup player + enqueue

Popup: SYSTEM_ALERT_WINDOW permission flow (`Settings.canDrawOverlays` → `ACTION_MANAGE_OVERLAY_PERMISSION`), a `PopupPlayerService` foreground service hosting a view-based Media3 `PlayerView` in a draggable `WindowManager` `TYPE_APPLICATION_OVERLAY` window, gated behind `Feature.POPUP_PLAYER`; options-sheet entries `play_popup` ("Start playing in a popup") and `enqueue` ("Enqueue" — MediaController.addMediaItem on the existing session). If this task is skipped, those menu items must NOT appear.

---

## Self-review notes (done at plan time)
- Spec coverage: all 6 goals mapped (1→T4/T5, 2→T5, 3→T5-T9, 4→T10(+T13 stretch), 5→T11, 6→T3). Music GreenTuber screenshot shows playlists/shows sections — our music kiosk feed is a deliberate simplification (documented in spec).
- Type consistency: `onVideoOptions: (Video) -> Unit` used across T5-T10; `channelId`=URL convention global; `formatVideoDuration` moves to core-ui in T4 and every later task imports from core-ui.
- Known judgment calls delegated to implementers WITH guardrails: ChannelTab API verification against the real jar (T1), DataStore test harness (T2, points at vip-impl precedent), MediaRecorder specifics (T11, mirrors ScreenshotSaver patterns).
