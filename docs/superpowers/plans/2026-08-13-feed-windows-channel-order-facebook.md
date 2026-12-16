# Feed Windows, Channel Ordering and Facebook Link Resolution — Implementation Plan

> **For agentic workers:** Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Split the subscriptions feed into a 24-hour main feed and a 48-hour "New" category, force
chronological ordering on channel pages, and fix public Facebook links being reported as private.

**Architecture:** One fetch, one 48-hour cache, two views. The refresher keeps fetching and
persisting the 48-hour superset exactly as it does today; the main feed and the New category are
*view-layer window filters* over that one cache. No new network cost, and cache-first +
stale-refresh + watched-state behaviour are inherited unchanged. Facebook resolution gains a
short-link expansion step before cobalt and a typed failure outcome that carries cobalt's own error
code to the user instead of a hardcoded "private".

**Tech Stack:** Kotlin, Compose, Hilt, kotlinx.serialization, JUnit4.

## Global Constraints

- Personal flavour only. **Do not modify `update-shared.json` or `update-plus.json`.**
- `versionCode` 72 → **73**, `versionName` 1.11.8 → **1.11.9**.
- No fixed arbitrary video-count caps in the feed or the New category.
- Do not weaken privacy checks, inject cookies, bypass logins or read private app data.
- Do not change TikTok, YouTube or IPTV behaviour.
- Never edit source while the ship pipeline is in flight (it runs `git add -A`).

---

### Task 1: Two windows over one cache

**Files:**
- Modify: `feature-browse/.../SubscriptionsFeedAssembly.kt`
- Test: `feature-browse/src/test/.../SubscriptionsFeedAssemblyTest.kt`

**Interfaces produced:**
- `FEED_CACHE_WINDOW_HOURS = 48` — what is fetched and persisted (the superset).
- `SUBSCRIPTIONS_WINDOW_HOURS = 24` — the main Subscriptions/Home feed.
- `NEW_CATEGORY_WINDOW_HOURS = 48` — the New category.
- `withinWindow(videos: List<Video>, nowMillis: Long, windowMs: Long): List<Video>`
- `subscriptionsWindow(videos, nowMillis): List<Video>`
- `newCategoryWindow(videos, nowMillis): List<Video>`

`withinFeedWindow` keeps its name and its 48-hour meaning (it is the *fetch* filter) so the
refresher and `mayHaveMoreInWindow` are untouched.

- [ ] Write failing tests: a 30-hour-old video is in `newCategoryWindow` but not in
      `subscriptionsWindow`; a 6-hour-old video is in both; a 50-hour-old video is in neither; an
      unknown upload time is in neither; no cap is applied at 100 videos.
- [ ] Implement the three constants and three functions.
- [ ] Run `:feature-browse:testDebugUnitTest`.

### Task 2: The New category, wired through the existing cache

**Files:**
- Modify: `feature-browse/.../SubscriptionsViewModel.kt`, `.../SubscriptionsScreen.kt`,
  `.../BrowseViewModel.kt`
- Test: `feature-browse/src/test/.../SubscriptionsViewModelTest.kt`

**Interfaces produced:**
- `SubscriptionsViewModel.feedVideos` — 24-hour window, unwatched only, channel order preserved.
- `SubscriptionsViewModel.newCategoryVideos` — 48-hour window, unwatched only, channel order
  preserved, newest-first within each channel, deduped by id.
- `SubscriptionsTab { Recent, New }` + `selectedTab` / `selectTab(tab)`.
- `BrowseViewModel.newCategoryVideos` for the existing `HomeFilter.NEW` chip.

Both flows are `combine(feedRefresher.feed, watchedVideosRepository.watchedIds)` — identical
plumbing to today's `feedVideos`, so watched filtering stays at the view layer and "mark as
unwatched" still restores instantly.

- [ ] Write failing tests: `newCategoryVideos` includes a 30h-old video that `feedVideos` excludes;
      both drop a watched id; both keep channel order; no duplicate ids.
- [ ] Implement the two flows and the tab state.
- [ ] Add the segmented tab row to `SubscriptionsScreen` and correct the "last 48 hours" copy.
- [ ] Point `HomeFilter.NEW` at `newCategoryVideos`.
- [ ] Run `:feature-browse:testDebugUnitTest`.

### Task 3: Channel pages are chronological

**Files:**
- Modify: `feature-browse/.../ChannelViewModel.kt`
- Test: `feature-browse/src/test/.../ChannelViewModelTest.kt`

`load()` currently assigns `result.value.videos` verbatim, so the order is whatever the extractor
returned. Sort with the existing `sortedByUploadDateDescNullsLast()` — newest first, unknown dates
last. No window filter and no cap, for subscribed and unsubscribed channels alike; pull-to-refresh
is untouched.

- [ ] Write a failing test: a channel returning out-of-order uploads renders newest-first.
- [ ] Apply the sort in `load()`.
- [ ] Run `:feature-browse:testDebugUnitTest`.

### Task 4: Facebook URL normalization and short-link expansion

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/resolver/FacebookUrl.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/resolver/FacebookUrlTest.kt`

**Why:** probed live 2026-08-13 — cobalt answers `fb.watch/…` with
`error.api.fetch.short_link`, i.e. it refuses to follow short links, and the Android share sheet
produces exactly those. `fb.watch/…` 302s to `www.facebook.com/…`, and cobalt resolves the
canonical form (`status:"tunnel"`/`"redirect"` with a real fbcdn mp4). So expanding first is the fix.

**Interfaces produced:**
- `isFacebookUrl(url: String): Boolean` — host-suffix match over `facebook.com`, `fb.watch`,
  `fb.com`, `fb.me` including `m.`/`web.`/`mbasic.`/`l.` subdomains.
- `isFacebookShortLink(url: String): Boolean` — `fb.watch/*`, `fb.me/*`, `facebook.com/share/v/*`,
  `/share/r/*`, `/share/p/*`.
- `canonicalFacebookUrl(url: String): String` — rewrites `m.`/`web.`/`mbasic.` to `www.`, unwraps
  `l.facebook.com/l.php?u=…`, and strips tracking params (`fbclid`, `wtsid`, `mibextid`, `rdid`,
  `share_url`, `_rdr`) while preserving `v=` and the path.

Pure, no network, so every rule is unit-tested.

- [ ] Write failing tests covering each URL variant above, plus: a non-Facebook URL is unchanged and
      not classified as Facebook; `?next=facebook.com` on another host is not misfiled.
- [ ] Implement.
- [ ] Run `:app:testPersonalDebugUnitTest --tests '*FacebookUrlTest*'`.

### Task 5: Typed resolve outcomes carrying cobalt's real error code

**Files:**
- Create: `app/src/main/kotlin/com/nourtube/app/resolver/ResolveOutcome.kt`
- Modify: `app/src/main/kotlin/com/nourtube/app/resolver/CobaltResolver.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/resolver/ResolveOutcomeTest.kt`

**Why:** `parseCobaltResponse` returns `null` for every error shape, so the reason is destroyed at
the first layer. Cobalt names the cause precisely; the app must not overwrite that with a guess.

**Interfaces produced:**
```kotlin
sealed interface ResolveOutcome {
    data class Resolved(val video: TikTokVideo) : ResolveOutcome
    data class Failed(val reason: ResolveFailure, val detail: String? = null) : ResolveOutcome
}

enum class ResolveFailure { LoginRequired, Unavailable, Unsupported, Temporary, ExpiredMedia, NoVideo }

fun cobaltFailureFor(errorCode: String): ResolveFailure
fun resolveFailureMessage(reason: ResolveFailure, source: String): String
fun parseCobaltOutcome(json: String, sourceUrl: String): ResolveOutcome
```

Mapping, from cobalt's documented codes:
`content.video.private` / `content.post.private` / `youtube.login` → `LoginRequired`;
`content.video.unavailable` / `content.post.unavailable` / `fetch.empty` → `Unavailable`;
`link.unsupported` / `service.unsupported` / `service.disabled` / `link.invalid` → `Unsupported`;
`fetch.short_link` → `Unsupported` (caller expands and retries first);
`fetch.rate` / `fetch.fail` / `fetch.critical` / `generic` / anything unknown → `Temporary`.

**Unknown codes map to `Temporary`, deliberately** — an unrecognised failure is far likelier to be a
transient server problem than proof the video is private, and calling a public video private is the
exact bug this task exists to fix.

- [ ] Write failing tests: each code above maps to its reason; an unknown code is `Temporary`; a
      `tunnel`/`redirect` body is `Resolved`; a `picker` photo-only body is `NoVideo`; no message
      says "private" unless the reason is `LoginRequired`.
- [ ] Implement; keep `parseCobaltResponse` delegating to `parseCobaltOutcome` so existing callers
      and their tests still compile and pass.
- [ ] Run `:app:testPersonalDebugUnitTest --tests '*Resolve*'`.

### Task 6: ResolverEngine routes Facebook through expansion, and reports honestly

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/resolver/ResolverEngine.kt`,
  `.../CobaltResolver.kt`, `app/src/main/kotlin/com/nourtube/app/tiktok/TikTokSource.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/resolver/ResolverEngineTest.kt`

**Interfaces produced:**
- `ResolverEngine.resolveDetailed(rawText: String): ResolveOutcome`
- `ResolverEngine.resolve(rawText: String): TikTokVideo?` — unchanged signature, delegates, so
  `TikTokViewModel` is untouched.
- `UrlExpander.expand(url: String): String` — follows redirects, returns the input on any failure.

Order for Facebook: expand short link → canonicalize → cobalt → HTML scrape fallback. The scrape's
`m.facebook.com` rewrite is kept (probed: still answers 200) but now runs on the canonical URL.

- [ ] Write failing tests: a short link is expanded before the resolver sees it; a canonicalized URL
      is what reaches cobalt; a `LoginRequired` cobalt answer is *not* retried into a generic
      failure; a temporary failure is reported as temporary.
- [ ] Implement.
- [ ] Run `:app:testPersonalDebugUnitTest --tests '*Resolver*'`.

### Task 7: The user-facing message stops guessing

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/links/LinksViewModel.kt`
- Test: `app/src/test/kotlin/com/nourtube/app/links/LinksViewModelTest.kt` (if present, else add)

`LinksViewModel.kt:127` renders one hardcoded string naming "private" for *every* null. Replace with
`resolveFailureMessage(reason, source)`. Instagram behaviour is unchanged — it takes the same path
and simply gains an accurate message.

- [ ] Write a failing test: a `Temporary` failure's message contains neither "private" nor "login".
- [ ] Implement.
- [ ] Run `:app:testPersonalDebugUnitTest --tests '*Links*'`.

### Task 8: Expired-media re-resolution for Facebook/Instagram playback

**Files:**
- Modify: `app/src/main/kotlin/com/nourtube/app/links/LinksViewModel.kt`,
  `app/src/main/kotlin/com/nourtube/app/links/ExternalMediaHolderViewModel.kt`
- Test: as above

Facebook/Instagram CDN URLs are signed and expire within hours, so a saved link played the next day
fails. `playerIdFor` already re-registers; it must also re-resolve when the stored `playUrl` has
expired, and report `ExpiredMedia` when re-resolution fails. This is the dedicated FB/IG playback
behaviour — see the design note in HANDOFF.md for why it is a resolution path rather than a second
player UI.

- [ ] Write a failing test for the expiry decision (pure rule).
- [ ] Implement.
- [ ] Run the app module's tests.

### Task 9: Full suite, docs, commit, ship personal only

- [ ] `gradlew test` in the background; fix every failure.
- [ ] Bump `versionCode` to 73 and `versionName` to 1.11.9 **before** building.
- [ ] Update `HANDOFF.md` and `PROGRESS.md`.
- [ ] Commit everything together.
- [ ] `scratchpad/ship7.sh` (copy of `ship6.sh`) — build, four gates, commit, push, publish.
- [ ] Verify live: API + raw `update.json` read 73, `update-shared.json`/`update-plus.json` still 69,
      the personal asset downloads, and `aapt2` reads 73 in the published APK's byte-identical local
      twin.
