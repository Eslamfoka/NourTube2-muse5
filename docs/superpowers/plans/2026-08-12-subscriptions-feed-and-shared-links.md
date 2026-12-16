# Subscriptions Feed + Links & Shared — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or
> superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Ship v1.11.8 (versionCode 72, personal only) with a manually-ordered 48-hour subscriptions
feed carrying New/Unwatched/Watched state, and a Links & Shared section that plays external media
through the existing NourTube player.

**Architecture:** Both features are built on seams that already exist. Channel order is a new
DataStore key rather than a field on `SubscribedChannel`. The 48h feed replaces the per-channel and
overall caps in `SubscriptionsFeedAssembly` and gains a persistent cache. Watched state is a new
repository fed from the *existing* resume-position save tick. External media reaches the shared
player through `ExternalVideoRegistry`, whose ids become content-addressed so they survive a restart.

**Tech Stack:** Kotlin, Compose, Hilt, DataStore Preferences, kotlinx-serialization, WorkManager,
Media3 1.4.1, JUnit + kotlinx-coroutines-test + Turbine.

Spec: `docs/superpowers/specs/2026-08-12-subscriptions-feed-and-shared-links-design.md`

## Global Constraints

- **Personal build only.** Do not touch `update-shared.json` or `update-plus.json` (both stay at
  `min_version_code` 69). Publish only `NourTubeV1-arm64-v8a.apk`.
- `versionCode = 72`, `versionName = "1.11.8"` — **bumped before building**, or the APKs need a full
  repackage.
- **Additive interface changes only.** Seven test files fake `SubscriptionsRepository`; new members
  get interface-level defaults so none of them need editing.
- Never edit source while the ship pipeline is in flight (it runs `git add -A`).
- `gradlew test` exceeds 10 minutes cold — run it in the background. A frozen log is not a dead
  build; check CPU delta.
- Do not modify `resolveGenericUrl`, `parseFacebookVideoUrl`, or `parseOgVideo` (owner's standing
  "don't damage Facebook" constraint).
- Do not remove `SharedLibVlc` / `VlcAudioFocus` — six IPTV files use them.
- Windows: `.\gradlew.bat`. Module-scoped tests during development, full suite before shipping.

---

## Phase 1 — Custom channel ordering

### Task 1: `orderSubscriptions` pure function

**Files:** Create `library-impl/.../SubscriptionOrdering.kt`, `library-impl/src/test/.../SubscriptionOrderingTest.kt`

**Produces:** `fun orderSubscriptions(channels: List<SubscribedChannel>, order: List<String>): List<SubscribedChannel>`

- [ ] Write failing tests: empty order → newest-subscribed first (today's behaviour); full order
      honoured; partial order → ordered block first, remainder newest-first; stale id in order
      ignored; duplicate id in order collapses.
- [ ] Run: `.\gradlew.bat :library-impl:test --tests "*SubscriptionOrderingTest*"` → FAIL
- [ ] Implement.
- [ ] Run → PASS. Commit.

### Task 2: `channelOrder` / `setChannelOrder` on the repository

**Files:** Modify `library-api/.../Repositories.kt`, `library-impl/.../SubscriptionsRepositoryImpl.kt`; test `library-impl/src/test/.../SubscriptionsRepositoryTest.kt`

**Interfaces produced:**
```kotlin
val channelOrder: Flow<List<String>> get() = flowOf(emptyList())   // default: no custom order
suspend fun setChannelOrder(channelIds: List<String>) { }          // default: no-op
```
Defaults are **required** — `ChannelViewModelTest`, `SubscriptionsViewModelTest`,
`NotificationsViewModelTest`, `MusicViewModelTest`, `BrowseViewModelTest`,
`PlayerDetailsViewModelTest`, `VideoActionsViewModelTest` all fake this interface.

- [ ] Failing tests: order persists; `subscriptions` honours it; unsubscribing a channel leaves the
      order harmless; setting an empty order restores newest-first.
- [ ] Implement with `KEY_CHANNEL_ORDER = stringPreferencesKey("subscription_order_json")`, reusing
      `libraryJson` and the existing corrupt-JSON-decodes-to-empty convention.
- [ ] Run `:library-impl:test` → PASS. Commit.

### Task 3: shared drag-reorder component

**Files:** Create `core-ui/.../components/DragReorderList.kt`, `core-ui/src/test/.../DragReorderTest.kt`

**Produces:** `fun targetIndexFor(dragOffsetPx: Float, itemHeightPx: Float, fromIndex: Int, itemCount: Int): Int`
and `@Composable fun <T> DragReorderList(items, key, onMove, itemContent)`

- [ ] Failing tests: no movement → same index; one item down; drag past the end clamps to last;
      drag past the start clamps to 0; zero item height → same index (no divide-by-zero).
- [ ] Implement; the composable uses `detectDragGesturesAfterLongPress` and calls `onMove(from, to)`
      on drop. Phase 9 reuses it for the queue.
- [ ] Run `:core-ui:test` → PASS. Commit.

### Task 4: Reorder channels screen

**Files:** Create `feature-browse/.../ReorderChannelsScreen.kt`; modify `SubscriptionsViewModel.kt`,
`SubscriptionsScreen.kt`, `app/.../NourTubeApp.kt` (route `ROUTE_REORDER_CHANNELS`)

- [ ] `SubscriptionsViewModel.moveChannel(from, to)` writes the full resulting id list through
      `setChannelOrder` — writing the whole list, not a delta, keeps it idempotent.
- [ ] Screen: drag handle + ▲▼ buttons per row, saved on drop.
- [ ] Build `:feature-browse` and commit.

---

## Phase 2 — 48-hour feed + persistent cache

### Task 5: window + ordering functions

**Files:** Modify `feature-browse/.../SubscriptionsFeedAssembly.kt`; test `SubscriptionsFeedAssemblyTest.kt`

**Produces:**
```kotlin
const val FEED_WINDOW_HOURS = 48
fun withinFeedWindow(videos: List<Video>, nowMillis: Long): List<Video>
fun orderFeed(videos: List<Video>, channelOrder: List<String>): List<Video>
suspend fun fetchSubscriptionsFeedWindow(contentSource, subscriptions, nowMillis): List<Video>
```

- [ ] **Delete** `MAX_VIDEOS_PER_CHANNEL` and `MAX_SUBSCRIPTIONS_FEED_VIDEOS`.
- [ ] Failing tests: inside/outside/exactly-48h; null `uploadedAtMillis` excluded; channel priority
      beats recency; recency within a channel; unknown channel sorts last; dedupe by id.
- [ ] Implement, keeping the existing per-channel-failure-tolerant `async`/`awaitAll` shape.
- [ ] Run `:feature-browse:test` → PASS. Commit.

### Task 6: feed cache + stale rule

**Files:** Create `library-api/.../SubscriptionsFeedCacheStore.kt` (interface),
`library-impl/.../SubscriptionsFeedStoreImpl.kt`, tests for both

**Produces:**
```kotlin
interface SubscriptionsFeedCacheStore {
    val feed: Flow<List<Video>>
    val lastRefreshedAtMillis: Flow<Long>
    suspend fun save(videos: List<Video>, nowMillis: Long)
}
fun shouldRefreshFeed(lastRefreshedAtMillis: Long, nowMillis: Long, staleAfterMs: Long = 600_000L): Boolean
```

- [ ] Failing tests: never-refreshed → true; fresh → false; exactly at threshold → true; future
      timestamp (clock skew) → false; save dedupes by id.
- [ ] Implement, binding in `LibraryBindsModule`.
- [ ] Run `:library-impl:test` → PASS. Commit.

### Task 7: Subscriptions tab reads cache first

**Files:** Modify `SubscriptionsViewModel.kt`, `SubscriptionsScreen.kt`

- [ ] `onOpened(nowMillis)`: emit cache immediately; refresh only when `shouldRefreshFeed`.
- [ ] `refresh()` (pull-to-refresh) always refetches — the manual override.
- [ ] Update `SubscriptionsViewModelTest` for cache-first behaviour.
- [ ] Run `:feature-browse:test` → PASS. Commit.

### Task 8: Home + Notifications read the same feed

**Files:** Modify `BrowseViewModel.kt`, `NotificationsViewModel.kt`

- [ ] Remove `MAX_SUBSCRIBED_CHANNELS` and the random draw; take the first 15 of the shared feed.
- [ ] Update `BrowseViewModelTest` / `NotificationsViewModelTest`.
- [ ] Run `:feature-browse:test` → PASS. Commit.

---

## Phase 3 — Watched state

### Task 9: the rule

**Files:** Create `player/.../WatchedRule.kt`, `player/src/test/.../WatchedRuleTest.kt`

```kotlin
const val SHORT_VIDEO_MAX_MS = 10 * 60_000L
const val SHORT_VIDEO_ABSOLUTE_MS = 2 * 60_000L
const val WATCHED_FRACTION = 0.60

fun isMeaningfullyWatched(positionMs: Long, durationMs: Long): Boolean
```

- [ ] Failing tests — one per row of the spec's §2.5 table, plus zero duration, zero position,
      negative position.
- [ ] Implement. Run `:player:test` → PASS. Commit.

### Task 10: watched repository

**Files:** Create `library-api/.../WatchedEntry.kt`, `library-impl/.../WatchedVideosRepositoryImpl.kt`, test

```kotlin
interface WatchedVideosRepository {
    val watched: Flow<List<WatchedEntry>>
    val watchedIds: Flow<Set<String>>
    suspend fun markWatched(video: Video, watchedAtMillis: Long)
    suspend fun unmarkWatched(videoId: String)
    suspend fun prune(limit: Int): Int
}
```

- [ ] Failing tests: mark then read; idempotent by id (re-mark updates timestamp, no duplicate);
      unmark removes; ids set matches; survives a new repository instance over the same store.
- [ ] Implement + bind. Run → PASS. Commit.

### Task 11: wire the rule into both players

**Files:** Modify `player/.../PlayerViewModel.kt` (the existing `resumePositions.save` tick),
`app/.../iptv/IptvPlayerScreen.kt` (the existing 500ms poll)

- [ ] Mark watched when the rule passes; **do not** touch the resume position (they stay separate).
- [ ] Guard so it fires at most once per video id per playback run.
- [ ] Run `:player:test` and `:app:test` → PASS. Commit.

### Task 12: feed shows unwatched only + badges

**Files:** Modify `SubscriptionsViewModel.kt`, `BrowseViewModel.kt`, `core-ui/.../components/VideoCard.kt`

- [ ] View = `cache − watchedIds`. Filter at the view layer, never by deleting from the cache.
- [ ] `VideoCard` gains a badge slot: **NEW** (<24h) / **UNWATCHED** (24–48h), plus the existing
      `WatchProgressStore` progress bar.
- [ ] Run tests → PASS. Commit.

### Task 13: Library ▸ Watched

**Files:** Create `feature-library/.../WatchedScreen.kt`, `WatchedViewModel.kt`; modify
`LibraryScreen.kt`, `NourTubeApp.kt` (`ROUTE_WATCHED`)

- [ ] Reuse `VideoListScreen`, as `HistoryScreen`/`LikedScreen` do.
- [ ] Row action: "Mark as unwatched" → returns it to the feed.
- [ ] Run `:feature-library:test` → PASS. Commit.

---

## Phase 4 — Weekly maintenance

### Task 14: `pruneWatched`

**Files:** Create `library-impl/.../WatchedPruning.kt`, test

- [ ] Failing tests: under limit → nothing removed; over limit → oldest removed, count correct;
      exactly at limit → nothing removed.
- [ ] Implement. Run → PASS. Commit.

### Task 15: `FeedMaintenanceWorker`

**Files:** Create `app/.../maintenance/FeedMaintenanceWorker.kt`, `FeedMaintenance.kt`; modify
`NourTubeApplication.kt`, `WatchedScreen.kt`

- [ ] 7-day periodic, unique name, `KEEP`, network-constrained — mirror `NewVideoNotifications`.
- [ ] Trim the cache to the window, refresh the feed, prune watched to 2000.
- [ ] Persist the removed count and surface it on the Watched screen until dismissed.
- [ ] Run `:app:test` → PASS. Commit.

---

## Phase 5 — Stable external ids

### Task 16: content-addressed ids

**Files:** Modify `extractor-impl/.../ExternalVideoRegistry.kt`; test `ExternalVideoRegistryTest.kt`

- [ ] Failing tests: same URL → same id twice; different URLs → different ids; id is URL-safe and
      `isExternalId` recognises it; `register` still returns a resolvable id.
- [ ] Implement `idFor(sourceUrl) = "ext_" + sha1(sourceUrl).take(12)`; keep `register(url, title)`
      for `BrowserViewModel.kt:441`.
- [ ] Run `:extractor-impl:test` → PASS. Commit.

### Task 17: rehydration + re-resolve on expiry

**Files:** Create `app/.../links/ExternalMediaRehydrator.kt`; modify `NourTubeApplication.kt`

- [ ] Seed the registry from `TikTokImportedStore` at app start.
- [ ] On a playback failure for an `ext_` id, re-resolve the stored page URL through
      `ResolverEngine` and update the registry — signed media URLs expire within hours.
- [ ] Commit.

---

## Phase 6 — TikTok feed on the shared player

### Task 18: Media3 inline preview

**Files:** Modify `app/build.gradle.kts`, `app/.../tiktok/TikTokScreen.kt`

- [ ] Add `implementation(libs.androidx.media3.exoplayer)` — already in the catalog, already in the
      APK via `:player`, so no new artifact.
- [ ] Replace `TikTokVideoPlayer`'s libVLC body with a Media3 `ExoPlayer` + `PlayerView`, session-less
      (see spec L1), released on dispose, playing only the active page.
- [ ] Build `:app` and commit.

### Task 19: tap opens the shared player

**Files:** Modify `TikTokScreen.kt`, `TikTokViewModel.kt`, `NourTubeApp.kt`

- [ ] Tap → `playerRoute(ExternalVideoRegistry.idFor(video.webUrl))`, handing over the preview's
      position as the resume position.
- [ ] Remove the ad-hoc drag-to-seek; keep the rail and the vertical swipe; keep a ⏸ control.
- [ ] Build and commit.

---

## Phase 7 — Links & Shared

### Task 20: media source model

**Files:** Modify `app/.../tiktok/TikTokModels.kt`; test `MediaSourceTest.kt`

- [ ] `MediaSource` enum + `label` + pure `mediaSourceFor(url)` + `TikTokVideo.toVideo()`.
- [ ] `TikTokVideo` gains `durationSeconds`, `source`, `importedAtMillis` — **all defaulted**, so
      persisted JSON still decodes.
- [ ] Failing tests: tiktok.com → TikTok; fb.watch / facebook.com → Facebook; instagram.com →
      Instagram; unknown → Link; `toVideo` id is stable across calls.
- [ ] Run `:app:test` → PASS. Commit.

### Task 21: the screen

**Files:** Create `app/.../links/LinksScreen.kt`, `LinksViewModel.kt`; modify `MainActivity.kt`,
`NourTubeApp.kt`, `TikTokScreen.kt`

- [ ] Second tab on the TikTok page. Paste field + clipboard action; share-sheet route re-pointed.
- [ ] Rows: thumbnail, title, source chip, duration, NEW/UNWATCHED badge. Tap → shared player.
- [ ] Overflow: queue · download · download part · share · remove.
- [ ] Commit.

### Task 22: WhatsApp Status section

**Files:** Modify `LinksScreen.kt`, `LinksViewModel.kt`

- [ ] List local media from the existing `WhatsAppMediaRepository` (SAF grants only, no new
      permissions, no private app data). Play through the shared player via the registry.
- [ ] Commit.

---

## Phase 8 — Downloads

### Task 23: partial-download support matrix

**Files:** Create `app/.../links/PartialDownloadSupport.kt`, test

- [ ] Failing tests: mp4 → Supported; webm → Supported; `.m3u8` / HLS mime → Unsupported with the
      plain-language reason; unknown → Unsupported.
- [ ] Implement. Run → PASS. Commit.

### Task 24: dedupe + pause/resume

**Files:** Modify `app/.../iptv/IptvDownloadManager.kt`, `IptvDownloadWorker.kt`, `LinksViewModel.kt`

- [ ] Dedupe on the stable `ext_` id via `DownloadRegistry`; a repeat tap reports "Already
      downloading".
- [ ] **Verify** whether `IptvDownloadWorker` supports ranged resume; add it if absent. Report which.
- [ ] Run `:app:test` → PASS. Commit.

---

## Phase 9 — Queue

### Task 25: shuffle / repeat / previous

**Files:** Modify `app/.../PlayQueue.kt`; test `PlayQueueTest.kt`

- [ ] Failing tests: shuffle keeps the same set; repeat refills from played when empty; previous
      returns the last played and pushes the current back; previous on an empty history is a no-op.
- [ ] Implement. The existing 12 queue tests must stay green.
- [ ] Run `:app:test` → PASS. Commit.

### Task 26: queue UI + IPTV VOD

**Files:** Modify the queue sheet/screen, `app/.../iptv/IptvMovieScreen.kt` / `IptvSeriesScreen.kt`

- [ ] Drag reorder via `DragReorderList`; shuffle/repeat controls.
- [ ] "Add to NourTube queue" on IPTV movies/series (progressive HTTP → registry). **Live channels
      are not offered** — they need libVLC.
- [ ] Commit.

---

## Phase 10 — Ship

### Task 27: build, gate, publish personal only

- [ ] Bump `app/build.gradle.kts` → `versionCode = 72`, `versionName = "1.11.8"` **before building**.
- [ ] Full `.\gradlew.bat test` in the background → 0 failures, 0 errors.
- [ ] Copy `scratchpad/ship5.sh` → `ship6.sh` (`s/v1117/v1118/`, `EXPECT_VC=72`),
      `publish_v1117.py` → `publish_v1118.py` (`TAG`, `VERSION_CODE`, `MESSAGE`), write
      `commit_v1118.txt`.
- [ ] Four gates: BUILD SUCCESSFUL · test XMLs · APKs from this build · **`aapt2` reads 72 inside
      each APK**.
- [ ] Publish the release; set `update.json` `min_version_code` = 72 (forced). **Do not touch
      `update-shared.json` / `update-plus.json`.**
- [ ] Verify via the GitHub API, then re-check the raw URL (~5 min CDN cache) and confirm the
      download URL resolves to the new APK.
- [ ] Update `HANDOFF.md` + `PROGRESS.md`. Commit and push.

---

## Self-review notes

- **Spec coverage:** §2.1→T1-2, §2.2→T3-4, §2.3→T5, §2.4→T6-7, §2.5→T9, §2.6→T10-11, §2.7→T12,
  §2.8→T8, §2.9→T14-15, §3.1→T16-17, §3.2→T20, §3.3→T18-19, §3.4→T21-22, §3.5→T23-24, §3.6→T25-26,
  §6→T27.
- **Interface consistency:** `shouldRefreshFeed`, `isMeaningfullyWatched`, `orderSubscriptions`,
  `orderFeed`, `withinFeedWindow`, `targetIndexFor`, `pruneWatched`, `idFor`, `mediaSourceFor`,
  `partialDownloadSupport` are each defined once and referenced by those exact names throughout.
- **Known risk carried into execution:** Task 24's pause/resume is the one item whose scope cannot
  be known until the worker is read.
