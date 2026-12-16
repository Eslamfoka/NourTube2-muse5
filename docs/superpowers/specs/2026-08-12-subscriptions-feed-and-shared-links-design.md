# Subscriptions Feed + Links & Shared — Design

_Date: 2026-08-12 · Target release: **v1.11.8 / versionCode 72**, personal build first._

Two features, shipped in one release:

1. **Advanced Subscriptions Feed** — manual channel order, a rolling 48-hour window with no fixed
   video cap, New/Unwatched badges, and a persistent Watched list.
2. **Links & Shared** — TikTok / Facebook / Instagram / other public links and local WhatsApp
   Status media, played through the *same* NourTube player as everything else.

This release also carries the **queue-prefetch work already committed in the previous round**
(`QueuePrefetchRule.kt` + `QueueAutoAdvancer.prefetchNext()` + `QueueAdvanceTrigger
.watchForPrefetch()`, 11 passing tests). It was written but never built or shipped, and it needs the
same `versionCode` bump.

---

## 1. What already exists

Establishing this first, because most of Feature 2 turns out to be wiring rather than building.

### Feature 1 — Subscriptions

| Piece | File | State today |
|---|---|---|
| Channel storage | `library-impl/.../SubscriptionsRepositoryImpl.kt:48` | Always re-sorted `subscribedAtMillis` DESC. **No manual-order concept at all.** |
| Feed assembly | `feature-browse/.../SubscriptionsFeedAssembly.kt:18` | `MAX_VIDEOS_PER_CHANNEL = 3`, overall cap `50`, **no time window** |
| Subscriptions tab | `SubscriptionsViewModel.kt:85` | Refetches on subscribe/unsubscribe + pull-to-refresh. **No refresh-on-open, nothing cached to disk.** |
| Home section | `BrowseViewModel.kt:34` | A *separate* assembly: 15 newest-subscribed channels, random draw of 15, reshuffled per refresh |
| "Watched" | `PlayerLibraryBridge.kt:195` | History is recorded **when a video is opened**, not when it is watched. There is no honest watched signal today. |
| Finished rule | `app/.../player/WatchPositionStore.kt:53` | `>= 95%` clears the resume entry — the only completion notion that exists |
| Persisted-id-set precedent | `notify/NewVideoNotifierStore.kt` | Already persists a "already notified" id set for upload notifications |

### Feature 2 — TikTok / shared links

Substantially built already:

- ✅ **Share Sheet** — `AndroidManifest.xml:60` registers `ACTION_SEND` `text/plain` →
  `MainActivity.pendingSharedUrl` → the TikTok route.
- ✅ **Paste a link** — `TikTokViewModel.resolveLink` → `ResolverEngine` (cobalt → tikwm →
  Open-Graph scrape). TikTok, Facebook, X, other public sites.
- ✅ **Imported list persisted** — `TikTokImportedStore`, deduped by id, cap 200.
- ✅ **Partial download** — `IptvDownloadManager.enqueueDownload(url, title, startMs, endMs)`.
- ✅ **Local WhatsApp Status** — `whatsapp/WhatsAppMediaRepository.kt`, SAF-granted folders only.
- ✅ **The raw-URL → full-pipeline seam** — `extractor-impl/.../ExternalVideoRegistry.kt`, with
  `NewPipeStreamResolver.kt:70` short-circuiting `ext_` ids to the registered URL. The external
  browser already uses it, so player + download + clip + enqueue all work for a raw URL today.

The genuine gaps:

- ❌ `TikTokScreen.kt:383` builds a **private libVLC player** (`TikTokVideoPlayer`) — no resume, no
  PiP, no background, no notification, no speed, no subtitles, no queue.
- ❌ `ExternalVideoRegistry` ids are `ext_1`, `ext_2` … from an **in-memory counter**, so nothing
  survives a process restart and no per-item state can be tracked.

---

## 2. Feature 1 — Advanced Subscriptions Feed

### 2.1 Channel order

`SubscribedChannel` is **not modified**. The order lives under its own key in the existing library
DataStore, as an ordered list of channel ids:

```kotlin
// library-api/.../Repositories.kt — added to SubscriptionsRepository
val channelOrder: Flow<List<String>>
suspend fun setChannelOrder(channelIds: List<String>)
```

`subscriptions` then emits, via a pure function in `:library-impl`:

```kotlin
fun orderSubscriptions(
    channels: List<SubscribedChannel>,
    order: List<String>,
): List<SubscribedChannel>
```

- Channels named in `order`, in that order, first.
- Everything else after, `subscribedAtMillis` DESC (today's behaviour, unchanged).
- Ids in `order` for channels no longer subscribed are ignored, never crash.
- A newly subscribed channel is not in `order` yet, so it lands at the end of the ordered block.
  Opening the reorder screen shows the full current list, so committing an order absorbs it.

**Why a separate key rather than a `sortIndex` field on `SubscribedChannel`:** nothing else in the
app breaks — Takeout import/export, `DefaultSubscriptionsSeeder`, and the existing
`SubscriptionsRepositoryTest` all keep working untouched — and a reorder is one small write instead
of rewriting all 20 channel records.

### 2.2 Reorder screen

A **Reorder channels** screen reached from the Subscriptions page. Long-press drag with a visible
drag handle, plus ▲▼ buttons (20 items on a phone makes pure drag fiddly; `PlayQueue.moveUp` /
`moveDown` is the existing precedent for the buttons). Saved on drop — no Save button, because
"save the custom order permanently" should not depend on remembering to confirm.

The drag mechanics live in **one reusable composable** with a pure, tested index function:

```kotlin
fun targetIndexFor(dragOffsetPx: Float, itemHeightPx: Float, fromIndex: Int, itemCount: Int): Int
```

Feature 2's queue reordering uses the same component. That shared use is the reason to hand-roll it
carefully rather than add a drag-reorder dependency the project does not currently carry.

### 2.3 The 48-hour feed

`SubscriptionsFeedAssembly.kt` is rewritten. `MAX_VIDEOS_PER_CHANNEL = 3` and
`MAX_SUBSCRIPTIONS_FEED_VIDEOS = 50` are **deleted** — there is no fixed maximum. Replaced by pure,
independently tested functions:

```kotlin
const val FEED_WINDOW_HOURS = 48

fun withinFeedWindow(videos: List<Video>, nowMillis: Long): List<Video>
fun orderFeed(videos: List<Video>, channelOrder: List<String>): List<Video>
```

- **Window:** `uploadedAtMillis >= nowMillis - 48h`. Videos with an unknown upload time are
  **excluded** — we cannot confirm they are inside the window. This is the same rule
  `recentUploadsWithin` already applies for upload notifications.
- **Order:** the channel's position in the user's order first, then `uploadedAtMillis` DESC within
  each channel. One flat list.
- **Dedupe:** by `Video.id`, which is the stable YouTube video id.
- If 3 videos were published, all 3 show. If 100 were, all 100 show.

**On the API limit, stated honestly.** `ContentSource.fetchChannel` returns roughly one page (~30
videos) per channel, which covers 48 hours for any normal channel. If a channel's *oldest* returned
video is still inside the window, the page limit was hit and there may be more — the feed says so
for that channel rather than silently implying completeness.

### 2.4 Persistent cache + stale refresh

New `SubscriptionsFeedStore` in the existing library DataStore: the assembled 48h window plus
`lastRefreshedAtMillis`, deduped by `Video.id` on write. One pure rule, shaped exactly like the
`shouldPrefetchNext()` written last round:

```kotlin
fun shouldRefreshFeed(
    lastRefreshedAtMillis: Long,
    nowMillis: Long,
    staleAfterMs: Long = 10 * 60_000L,
): Boolean
```

Opening Home or Subscriptions renders the saved feed immediately from disk, then refreshes behind it
**only if the cache is older than 10 minutes**. Fetching 20 channels is the dominant cost in this
feature, and the owner has an open complaint that the app feels heavy — the disk cache and this rule
are what keep that cost off the critical path.

Channel order and watched state live in **separate stores**, so a feed refresh can never reset
either. That is a structural guarantee, not a convention.

### 2.5 Watched / Unwatched — the rule

```kotlin
/** Videos at or under this length may be marked watched on absolute time alone. */
const val SHORT_VIDEO_MAX_MS = 10 * 60_000L      // 10 minutes
const val SHORT_VIDEO_ABSOLUTE_MS = 2 * 60_000L  // 2 minutes
const val WATCHED_FRACTION = 0.60

fun isMeaningfullyWatched(positionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    if (positionMs.toDouble() / durationMs >= WATCHED_FRACTION) return true
    return durationMs <= SHORT_VIDEO_MAX_MS && positionMs >= SHORT_VIDEO_ABSOLUTE_MS
}
```

Worked examples, which are also the test cases:

| Video | Marked watched at | Note |
|---|---|---|
| 30-second short | 18s | 60% |
| 5-minute video | 2:00 | 40% — short-video absolute branch |
| 10-minute video | 2:00 | at the 10-minute boundary, still the short branch |
| 11-minute video | 6:36 | over the boundary → 60% required |
| 2-hour film | 1:12:00 | 60% — **never at 2 minutes** |
| any video, opened and closed | never | `positionMs` stays ~0 |

**Watched status and resume progress are separate, deliberately.** `WatchPositionStore` keeps its own
95%-clears-the-entry rule for Continue Watching; the watched store is independent. A consequence
worth stating so it is not later mistaken for a bug: a film you are 60% through is **both** in
Library ▸ Watched **and** still resumable in Continue Watching. Both are correct — you have
meaningfully watched it, and you have not finished it.

### 2.6 Watched storage

New repository in `library-api` / `library-impl`, keyed `watched_json` in the same DataStore:

```kotlin
interface WatchedVideosRepository {
    val watched: Flow<List<WatchedEntry>>   // newest-watched first
    val watchedIds: Flow<Set<String>>       // cheap membership test for the feed filter
    suspend fun markWatched(video: Video, watchedAtMillis: Long)
    suspend fun unmarkWatched(videoId: String)
    suspend fun prune(limit: Int): Int      // returns how many were removed
}
```

**Wired at exactly one place per player.** `PlayerViewModel.kt:481` already ticks
`resumePositions.save(videoId, positionMs, durationMs)` during playback — the same tick evaluates
`isMeaningfullyWatched`. That single edit covers YouTube, external links and local files, including
background playback. `IptvPlayerScreen` already polls `time`/`length` every 500ms, so IPTV gets the
same call at its existing poll site — no new polling, no change to the v1.11.6 `EndReached` logic.

### 2.7 What the feed shows

**The feed shows unwatched videos only.** When a video becomes meaningfully watched it leaves the
active feed and appears in **Library ▸ Watched**. It is not left in place with the badge stripped.

- The **cache** holds the full 48h window. The **view** is `cache − watchedIds`.
- Filtering at the view layer (not by deleting from the cache) means a refresh cannot resurrect a
  watched video as new, and `unmarkWatched` restores it to the feed immediately.
- Nothing is deleted. A watched video is always reachable in Library ▸ Watched.

Badges, now that every feed item is unwatched by construction:

- **NEW** — uploaded within the last 24 hours.
- **UNWATCHED** — in the 48-hour window, older than 24 hours.
- Partially-watched items additionally show a thin progress bar, read from the existing
  `WatchProgressStore`.

### 2.8 Home

`BrowseViewModel`'s "From your subscriptions" stops doing its own 15-channel random draw and reads
the same cached, ordered, unwatched-only feed, showing the first 15 entries. `MAX_SUBSCRIBED_CHANNELS`
and the random draw are removed. Same content, same order, one source of truth, same 10-minute stale
rule on open. When everything in the window is watched, Home shows a plain "You're all caught up".

### 2.9 Weekly maintenance

`FeedMaintenanceWorker` — `PeriodicWorkRequest`, 7 days, unique name, `KEEP`, network-constrained.
Follows the existing `NewVideoNotifications` / `DashboardWorker` pattern exactly.

1. Drops feed-cache entries now outside the 48h window.
2. Refreshes the feed, so opening the app after a week is not a cold fetch.
3. Compacts the watched store to the newest `WATCHED_LIMIT = 2000` entries.

**Nothing is silently deleted.** `prune` returns the removed count, which is persisted and surfaced
on the Watched screen — *"142 older entries removed on 12 Aug to save space"* — until dismissed. The
trimming itself is a pure `pruneWatched(entries, limit)` returning kept entries plus removed count,
unit tested.

---

## 3. Feature 2 — Links & Shared

### 3.1 Stable external ids — the change everything else depends on

`ExternalVideoRegistry` moves from a counter to a content-addressed id:

```kotlin
fun idFor(sourceUrl: String): String = "ext_" + sha1(sourceUrl).take(12)
```

The same link always produces the same id. That one change delivers, with no further mechanism: no
duplicate imports, no duplicate downloads, watched state that survives a restart, and working
resume positions.

The registry stays in-memory but is **rehydrated at app start** from the already-persisted
`TikTokImportedStore`, so no new persistence layer is introduced. `register(url, title)` is kept for
the external browser's existing call site (`BrowserViewModel.kt:441`) and delegates to `idFor`.

**A caveat that must be designed for rather than discovered:** resolved TikTok/Facebook media URLs
are signed and expire within hours. The store therefore keeps the original **page** URL, and on a
playback failure the app re-resolves it through `ResolverEngine` and updates the registry. Without
this, an import that plays today fails next week and looks exactly like a bug.

### 3.2 One conversion function unlocks the rest

```kotlin
enum class MediaSource { TikTok, Facebook, Instagram, WhatsAppStatus, Link }

/** Human label shown in the source chip and reused as the player's channel line. */
val MediaSource.label: String

fun TikTokVideo.toVideo(): Video = Video(
    id = ExternalVideoRegistry.idFor(webUrl),
    title = description.ifBlank { "Shared video" },
    channelName = source.label,
    thumbnailUrl = coverUrl.orEmpty(),
    durationSeconds = durationSeconds ?: 0,
)
```

`source` is inferred from the host of `webUrl` by a pure `mediaSourceFor(url)`, defaulting to
`Link` for anything unrecognised.

Because every consumer in the app — player, queue, watch history, watched badges, downloads, clip
export — is keyed on a `Video` with an id resolved through `StreamResolver`, all of them work for
external media with **no further plumbing**. This is what `ExternalVideoRegistry`'s KDoc already
claims, now made durable by the stable id.

`TikTokVideo` gains `durationSeconds: Int? = null`, `source: MediaSource = Other`, and
`importedAtMillis: Long = 0L`. All defaulted, and `libraryJson` / the store's codec already
`ignoreUnknownKeys`, so previously persisted entries still decode.

### 3.3 Unified player — migrating the TikTok swipe feed

**Requirement:** one player experience everywhere. **Verified conclusion: no blocking limitation.**

Migration:

1. `TikTokVideoPlayer` drops libVLC and becomes a small Media3 `ExoPlayer` inline preview. `:app`
   gains `libs.androidx.media3.exoplayer` — already in the version catalog and already in the APK
   via `:player`, so **no new artifact and no size cost**. `:app` already has `media3-ui` and
   `media3-common`.
2. **Tapping a video opens the real `PlayerScreen`** at `playerRoute(ExternalVideoRegistry.idFor(
   video.webUrl))`, handing over the preview's current position as the resume position so the
   handoff is seamless. That gives the full shared player: dark design, animated progress bar,
   gestures, fullscreen, resume, notification, background playback, PiP, speed, subtitles, queue,
   and v1.11.3's real error messages.
3. The feed's ad-hoc **drag-to-seek is removed** — seeking is the real player's job, and that
   gesture was precisely the second player experience this correction eliminates. The rail
   (favorite / download / share) and the vertical swipe stay: those are feed navigation, not player
   features. A small ⏸ control pauses the preview in place.

Three constraints, documented because they are real:

- **L1 — the inline feed preview cannot itself be the shared session.** `PlaybackService` hosts
  exactly one `MediaSession`; the notification, PiP, background playback and the queue all key off
  it. A `VerticalPager` keeps ~3 pages composed, so if each page owned the session, swiping would
  repeatedly hijack the media notification and stop whatever the user actually had playing. The
  preview is therefore a session-less local player, and the session-backed player is what a tap
  opens. This is a correct consequence of a single-session architecture, and it is why the migration
  is "one engine, one player screen" rather than "the full player inline".
- **L2 — libVLC cannot be removed from the APK.** IPTV live channels still require it, and
  `libvlc.so` is 19.3 MB / 52% of the APK. This migration removes a *duplicate engine* and its
  audio-focus juggling from the TikTok path, not the binary. **There is no size win** — stated so
  nobody expects one.
- **L3 — codec risk is low and visible.** TikTok/Facebook/Instagram serve H.264/AAC progressive mp4,
  which is exactly what the `ext_` path already feeds the main player today via the browser's
  grabbed URLs — proven in production, not assumed. Anything Media3 cannot decode surfaces through
  the shared player's error message (v1.11.3's `state.message`), never silently.

`SharedLibVlc` and `VlcAudioFocus` are **not** removed — six IPTV files use them.

### 3.4 The Links & Shared screen

New `app/.../links/` package (not under `tiktok/` — it is not TikTok-specific): `LinksScreen` +
`LinksViewModel`, reached as a second tab on the TikTok page.

- Paste field plus a "Paste from clipboard" action, reusing `ResolverEngine` unchanged.
- The Share Sheet route (`AndroidManifest.xml:60`, already registered) is re-pointed here.
- Rows: thumbnail, title, source chip, duration when known, NEW/UNWATCHED badge, progress bar.
- Row tap → `playerRoute(video.id)` — the main player. **No player code is written or copied.**
- Row overflow: Add to queue · Download · Download part… · Share · Remove.
- A second section lists local **WhatsApp Status** media via the existing `WhatsAppMediaRepository`
  — same SAF grant, no new permissions, no private application data.

### 3.5 Downloads

Reuses `IptvDownloadManager`; both `enqueueDownload(url, title)` and the `startMs`/`endMs` overload
already exist, already report progress through `DownloadRegistry`, and already have a management
screen.

- **Dedupe** keyed on the stable `ext_` id — a second tap on an in-flight item reports "Already
  downloading" instead of starting a second job.
- **Partial download** is enabled when the resolved media is a direct progressive file, which is
  what `Transformer` can trim. A pure `partialDownloadSupport(mimeType, url)` returns either
  `Supported` or `Unsupported(reason)`, and the reason is shown plainly: *"This one streams in
  pieces, so a clip can't be cut from it. The full download works."*
- **Pause / resume / retry / cancel:** cancel and retry exist. True pause/resume requires
  ranged-request support in `IptvDownloadWorker`, which must be **verified in Phase 8 rather than
  assumed**; if it is absent it will be added, and the outcome reported either way.

### 3.6 Queue

`PlayQueue` already has add / remove / moveUp / moveDown / move(from,to) / clear / restore and
survives restarts via `PlayQueuePersistence`. Added:

- `shuffle()`.
- Queue-level repeat (refill from the played list when the queue empties). Distinct from
  `PlayerViewModel.setRepeatEnabled`'s repeat-one, which stays as-is.
- `previous()` — needs a played-items stack, because `popNext` currently discards.
- Drag reorder in the queue UI, reusing §2.2's component.

Mixed queues work automatically: every entry is a `Video` with a stable id. **IPTV movies and series**
can be enqueued through the registry (Xtream VOD is progressive HTTP). **IPTV live channels stay in
their own queue, untouched** — they need libVLC, which is the confirmed limitation from the design
round.

---

## 4. Files changed

| File | Change |
|---|---|
| `library-api/.../Repositories.kt` | `channelOrder` / `setChannelOrder` on `SubscriptionsRepository`; new `WatchedVideosRepository` |
| `library-api/.../WatchedEntry.kt` | **new** — watched entry model |
| `library-impl/.../SubscriptionsRepositoryImpl.kt` | order key, `orderSubscriptions` pure fn |
| `library-impl/.../WatchedVideosRepositoryImpl.kt` | **new** |
| `library-impl/.../SubscriptionsFeedStore.kt` | **new** — persisted 48h window + `lastRefreshedAtMillis` |
| `library-impl/.../LibraryBindsModule.kt` | bind the two new repositories |
| `feature-browse/.../SubscriptionsFeedAssembly.kt` | caps deleted; 48h window + order functions |
| `feature-browse/.../SubscriptionsViewModel.kt` | cache-first, stale refresh, unwatched filter, reorder actions |
| `feature-browse/.../SubscriptionsScreen.kt` | badges, progress bars, reorder entry point |
| `feature-browse/.../ReorderChannelsScreen.kt` | **new** |
| `core-ui/.../components/DragReorderList.kt` | **new** — shared drag component + `targetIndexFor` |
| `core-ui/.../components/VideoCard.kt` | NEW/UNWATCHED badge + progress bar slot |
| `feature-browse/.../BrowseViewModel.kt` | Home reads the shared cached feed |
| `feature-browse/.../NotificationsViewModel.kt` | reads the shared cached feed |
| `player/.../WatchedRule.kt` | **new** — `isMeaningfullyWatched` |
| `player/.../PlayerViewModel.kt` | evaluate the watched rule on the existing save tick |
| `app/.../iptv/IptvPlayerScreen.kt` | same call at the existing 500ms poll |
| `feature-library/.../WatchedScreen.kt`, `WatchedViewModel.kt` | **new** — Library ▸ Watched + pruning notice; reuses `VideoListScreen` |
| `feature-library/.../LibraryScreen.kt` | "Watched" entry alongside History |
| `app/.../maintenance/FeedMaintenanceWorker.kt` | **new** — weekly cycle |
| `extractor-impl/.../ExternalVideoRegistry.kt` | deterministic `idFor`, rehydration |
| `app/.../tiktok/TikTokModels.kt` | `durationSeconds`, `source`, `importedAtMillis`, `toVideo()` |
| `app/.../tiktok/TikTokScreen.kt` | libVLC → Media3 preview; tap opens the shared player; drag-to-seek removed |
| `app/.../links/LinksScreen.kt`, `LinksViewModel.kt` | **new** |
| `app/.../MainActivity.kt`, `NourTubeApp.kt` | share-sheet route → Links; new routes |
| `app/.../PlayQueue.kt` | shuffle, repeat, previous |
| `app/build.gradle.kts` | `media3-exoplayer`; `versionCode = 72`, `versionName = "1.11.8"` |

**Explicitly unchanged:** `IptvPlayerScreen`'s v1.11.6 `EndReached` / reconnect logic (one added
call, nothing removed) · `resolveGenericUrl`, `parseFacebookVideoUrl`, `parseOgVideo` (the owner's
standing "don't damage Facebook" constraint) · `SharedLibVlc`, `VlcAudioFocus` · browser · football ·
QR transfer · VPN · the existing downloads pipeline.

---

## 5. Testing

Every rule in this design is a pure function so it can be tested without Android:

| Function | Cases |
|---|---|
| `orderSubscriptions` | empty order · partial order · stale ids · new channel · full order |
| `targetIndexFor` | first→last · last→first · no-op · out-of-range |
| `withinFeedWindow` | inside · outside · exactly 48h · null upload time |
| `orderFeed` | channel priority beats recency · recency within a channel · unknown channel |
| `shouldRefreshFeed` | fresh · stale · never-refreshed · clock skew |
| `isMeaningfullyWatched` | all six rows of §2.5's table · zero duration · zero position |
| `pruneWatched` | under limit · over limit · exact limit · removed count |
| `partialDownloadSupport` | mp4 · webm · HLS · unknown |
| `PlayQueue` shuffle/repeat/previous | existing 12 queue tests must stay green |

The v1.11.7 lesson applies directly: **a pure function cannot verify an external contract.** Where
this design touches live services (link resolution, channel fetching), the check is probing the real
API, not asserting which code path was chosen.

---

## 6. Phases

| # | Phase | Feature |
|---|---|---|
| 1 | Channel order: repository + `orderSubscriptions` + reorder screen + shared drag component | 1 |
| 2 | 48h assembly + `SubscriptionsFeedStore` + stale refresh (Subscriptions, Home, Notifications) | 1 |
| 3 | Watched rule + repository + unwatched-only feed + badges + Library ▸ Watched | 1 |
| 4 | `FeedMaintenanceWorker` weekly cycle + pruning notice | 1 |
| 5 | Stable `ext_` ids + rehydration + re-resolve on expiry | 2 |
| 6 | TikTok swipe feed → Media3 + tap-opens-shared-player | 2 |
| 7 | Links & Shared screen + WhatsApp Status section | 2 |
| 8 | Downloads: dedupe, partial-support matrix, pause/resume verification | 2 |
| 9 | Queue: shuffle, repeat, previous, drag reorder, IPTV VOD entry | 2 |
| 10 | Build **v1.11.8 / versionCode 72**, full suite, ship to personal only | — |

Phase 10 follows the established pipeline: bump `versionCode` **before** building, copy
`scratchpad/ship5.sh` → `ship6.sh` and `publish_v1117.py` → `publish_v1118.py`, keep all four gates,
bump `update.json` only (shared and plus stay at 69 until the owner approves).

---

## 7. Boundary

Public, non-DRM, non-login media only. No cookie injection, no DRM bypass, no login-restriction
circumvention, no access to private application data. WhatsApp Status reads only the local folder
the user has granted through SAF, exactly as it does today. When a link cannot be resolved because
it is private or login-walled, the app says so plainly — the existing message already does.

---

## 8. Risks

1. **Fetching 20 channels is the dominant cost of Feature 1.** The disk cache and the 10-minute
   stale rule exist specifically to keep it off the critical path. If the owner still reports
   heaviness, measure before building anything further — `scratchpad/PERF_PLAN_v1117.md` records
   four suspects already ruled out.
2. **Signed media URLs expire.** Re-resolve-on-failure (§3.1) is mandatory, not optional.
3. **Download pause/resume may need real work** in `IptvDownloadWorker`. Verify in Phase 8; report
   which it was.
4. **The suite is 4,444 tests and a full build cycle runs ~25 minutes.** Run it in the background.
   A frozen log is not a dead build — check CPU delta, per the v1.11.6 note.
5. **The TikTok migration touches a working screen.** The swipe feed, the rail and the resolver
   paths must keep working; Facebook resolution in particular is under a standing do-not-touch
   constraint.
