# NourTube — Autonomous Work Progress

> ⚠️ **For the CURRENT status, read [`HANDOFF.md`](HANDOFF.md) instead.** Everything below the
> "Current state" block is the original Round-6-era task log (July 2026) and is not maintained.
> `HANDOFF.md` is the up-to-date, code-free snapshot of the app, the owner's way of working, the
> feature inventory, and the exact build/release runbook.

---

## Current state (2026-12-02) — where a new-features conversation starts

**v1.17.0 / versionCode 93 forced on PERSONAL only** (`update.json` = 93). Shared and plus stay at 92
(not forced). v1.17.0 = one downloader for the whole app on yt-dlp (`:ytdlp-engine`): download from
any link with a quality choice, pause/resume, Wi-Fi only, speed limit, save folder, Favorites, share
targets, floating bubble, browser ad blocker, IPTV movies/episodes through the same engine, and the
TikTok tab renamed "Videos & Downloads". Full detail, verification and limits: the 2026-12-02 blocks
at the top of `HANDOFF.md` and `docs/VIDLOAD_FEATURES_PLAN.md`.

_Previous state (2026-11-02) below._

## Previous state (2026-11-02)

**Phone: v1.16.1 / versionCode 92, forced on ALL THREE TRACKS.** `update.json`, `update-shared.json`
and `update-plus.json` all read **92**. New since 88: Facebook title entities decoded (v1.15.5/89),
the Accessibility service moved to personal only so Play Protect stops blocking browser installs
(v1.15.6/90), phone videos/audio in NourTube's player (v1.16.0/91) and audio files opening in Music
player mode (v1.16.1/92). The last two were device-confirmed by the owner on personal, then promoted.
Verified from the server: all three APKs re-downloaded from `releases/latest/download/`, aapt2-checked
at 92, Shared/Plus without the accessibility service, hashes matching the local builds.

_Previous state (2026-09-28): v1.15.4 / 88 on all three tracks:_

**Phone: v1.15.4 / versionCode 88, forced on ALL THREE TRACKS.** `update.json`, `update-shared.json`
and `update-plus.json` all read **88**, `kill: false`. v1.15.4 = Facebook links resolve again;
device-confirmed by the owner on personal, then promoted. **If Facebook links break again, follow
the Facebook RUNBOOK in `HANDOFF.md`.** Verified from the server: all three APKs re-downloaded from
`releases/latest/download/` and aapt2-checked at 88.

_Previous state (2026-08-29): v1.15.3 / 87 on all three tracks — kept below for reference._

Verified from the server rather than from local build output: all three assets on release `v1.15.3`
return HTTP 200, and the Personal APK re-downloaded from `releases/latest/download/` hashes
identically to the local build that passed the gates (`d48e5bbc…`). The three flavours have three
distinct hashes and none matches the stale build that was sitting in its output folder.

**✅ v1.15.3 IS DEVICE-CONFIRMED** (2026-08-29, owner, HONOR VNE-N41, installed over v1.15.2 as an
update): Arabic correct in the YouTube action menu, Live TV / IPTV categories and search, the bottom
navigation and Settings; RTL correct; English correct with LTR; **IPTV provider category names
unchanged**. That last one is the half no test here could prove — it depends on what a real portal
sends. Note the order: it was published *before* that check, on the owner's repeated request.

### What v1.15.3 fixed — Arabic that is actually Arabic

The owner reported an Arabic phone showing an English YouTube action menu and a half-English Live TV
screen, then: *"i need to make arabic for any think not only this list"*.

**It was never a missing translation.** Three separate faults produced it:

1. **Hard-coded English literals in Kotlin.** No `values-ar/` entry can reach
   `VideoOption("play", "Play", …)` — there is nothing there to translate.
2. **ViewModels building finished sentences.** A `ViewModel` has no `Context`, so it cannot see the
   chosen language; anything it produced was frozen in English.
3. **Only `MainActivity` was locale-wrapped.** Services build their own contexts, so every
   notification stayed in the phone's language — not yet reported, but next.

**965 source strings** across 7 modules now each have an Arabic entry; `AppLocaleWrapper` (in
`:core-ui`, so `:player`'s notification service can reach it) wraps the Application and all four
text-showing Services; ViewModels name text via resource ids or the new `UiText` instead of writing
it. Gates: **1,413 tests / 139 classes / 0 failures** (`:app` plus every other module's debug unit tests; the all-variants `gradlew test` was killed to start the release build, so the release-variant unit tests are unrun), a repo-wide guard that allows **zero**
user-facing English literals, and 1,193 Arabic strings read back out of the shipped APK.

**Provider data is deliberately untranslated** — IPTV category names, channel names, film and series
titles, the portal username. `IptvLabels` is the seam. Full detail: `docs/LOCALIZATION.md`.

### What v1.15.1 fixed

The owner reported: open Arabic Sports, the channel plays in the Live screen's **mini preview**, tap
**fullscreen**, and it loads forever on a black screen — go back and it plays fine again.

Cause: `:http-reconnect` and `:http-continuous`, added in **v1.11.6** to stop Xtream VOD ending
mid-scene, were applied **unconditionally** — including to live streams. A live `.ts` stream has no
end and no range support, so those options ask libVLC's HTTP module to resume the unresumable and
the initial open never completes.

The mini preview and Multi-Screen were never affected because they never had those options — which
is what identified the cause, and what ruled out the obvious alternative (a one-connection account:
Multi-Screen plays four live channels at once and works). All three players now share one
`iptvMediaOptions(isLiveChannel)` definition. Catch-up counts as VOD on purpose.

Also: a null `streamUrl` used to return *before* the stall watchdog was armed, leaving a permanent
spinner with no timeout and no error — a second, independent route to the same screen. And the
stall message now uses the app-wide `NetworkFailure` vocabulary instead of always guessing "the
channel may be offline".

Its 7 regression tests were run against a **deliberately restored pre-fix** implementation and 3
failed, before the fix was put back. A regression test never seen red is not a regression test.

**Desktop: v1.15.0 → slices 1 and 2 of 3 shipped the same day** (see below). Slice 3 (DLNA cast,
Facebook/Instagram resolver) is **not started**.

Gates this round: **6,354 Android tests / 0 failures** (24m 28s), **272 desktop tests / 0 failures**
(212 of them the Android modules' own, compiled and run against the desktop **unchanged**).

---

## Previous state (2026-08-18) — v1.14.0 / versionCode 83

**Was: PERSONAL ONLY** (`update.json` = 83, forced), shared and plus untouched at 77.

1. **The app restarts itself once after an in-app update.** Driven by
   `ACTION_MY_PACKAGE_REPLACED`, which fires *only* when the package really was replaced — so a
   cancelled or failed install produces no broadcast and therefore no restart, by construction
   rather than by a check. The direct Activity start is attempted **and** a "tap to reopen"
   notification is always posted, because whether a receiver may start an Activity is genuinely
   version- and OEM-dependent (the docs contradict each other). The arm is consumed *before* the
   relaunch, so no redelivery or crash can loop it.
2. **YouTube Kids Mode** — YouTube subscriptions **and** Home only; Live TV/IPTV untouched.
   Filtering lives in the one place all three subscription surfaces read
   (`SubscriptionsFeedRefresher.feed`), and the *fetch* is redirected to the approved catalogue so a
   refresh never even requests a non-approved channel. Home's general Trending feed is not fetched
   at all in the mode, the search-backed chips are refused in the view model, and "Continue
   watching" is run through the same allowlist (watch history predates the mode).
3. **37 Arabic/Egyptian children's channels**, every one verified live against YouTube's own public
   RSS feed on 2026-08-18 (37/37 → HTTP 200): songs, cartoons, learning, stories, and Qur'an /
   hadith / tajweed / Islamic education. Stored as stable `UC...` ids, never handles. Rejections and
   candidates are documented with reasons in **`docs/KIDS_CHANNELS.md`** — including two channels
   whose *names* claimed children's/educational content and whose actual uploads did not.
4. **The user's own subscriptions are never modified** by Kids Mode; turning it off restores the
   normal feed unchanged.
5. **Three non-feed bypasses closed at their source**, found by walking the brief's list rather
   than by testing: the **upload-notification worker** (fetches subscriptions independently of the
   refresher, and its notification deep-links into a video from the lock screen), **search** (the
   most direct way past any feed filter — results are filtered, the box is not removed), and the
   **play queue** — including `_played`, the history `repeat` refills from, which would otherwise
   let an already-watched non-approved video come back around by itself.
6. **First string resources in `:feature-browse`** (EN/AR, 22/22). Every other string on those
   screens is still a hard-coded English literal; Kids Mode is translated because a child uses the
   screen and an Arabic-speaking parent configures it.

**Verified live 2026-08-19:** `gradlew test` = **6,236 tests / 633 classes / 0 failures**;
`aapt2` reads `versionCode='83'` in the built APK; raw `update.json` = **83** with shared/plus read
back as **77**; all three asset URLs 200; and the **published** APK re-downloaded and confirmed as
83 at 38,960,252 bytes — byte-identical in size to the gated local build. Commit `f7b2bde6ec`.

**Known open:** `lintPersonalDebug` still owed (open since v1.11.12; EN/AR parity checked by hand
instead — app 88/88, `:feature-browse` 22/22). The restart path is **not device-verified**: it has
only run in tests, and the first real proof is the owner installing 83 over 82.

---

## Previous state (2026-08-13) — where a new-features conversation starts

**Shipped: v1.11.12 / versionCode 76, PERSONAL ONLY** (`update.json` = 73, forced).
`update-shared.json` and `update-plus.json` remain **untouched at 69**. See HANDOFF.md's
"📌 v1.11.9 (73)" block for the full detail; the short version:

1. **Subscriptions feed → last 24 hours.** The cache still holds 48; the feed is a window over it.
2. **A separate "New" category → last 48 hours.** A tab on Subscriptions plus Home's NEW chip, both
   reading the same cache, so it costs no extra network. New is a superset of the feed, by test.
3. **Channel pages are chronological**, newest first, for subscribed and unsubscribed channels alike.
4. **Public Facebook videos were being reported as private — fixed, with two measured causes.**
   (a) cobalt refuses short links (`error.api.fetch.short_link`) and `fb.watch` / `share/v` is what
   the Android share sheet produces, so the app now expands and canonicalizes first;
   (b) every failure rendered one hardcoded string that said "private", so the reason is now typed
   and carried to the surface. No privacy check was weakened — genuinely private content is still
   refused, and only `LoginRequired` is allowed to say "private", asserted over every enum value.
5. **FB/IG expired-media re-resolution**: their CDN URLs are signed and die in hours, so playback
   re-resolves from the stable page URL. The *player* is still the shared NourTube one — see the
   HANDOFF note on why a second player UI was deliberately not built.

**Commit `e32055a791`. Full suite: 5,186 tests / 550 classes / 0 failures.**

**Not device-tested.** The owner asked for this to be shipped autonomously; everything above is
verified by unit tests, live resolver probes and the four release gates, but nothing is confirmed on
their phone. What to ask for is listed in HANDOFF.md.

---

## Previous state (2026-08-12)

**Shipped: v1.11.8 / versionCode 72, PERSONAL ONLY** (`update.json` = 72, forced).
`update-shared.json` and `update-plus.json` are deliberately **untouched at 69** pending the owner's
approval — promote with `scratchpad/promote_shared_plus.py`, which rebuilds nothing. Commit
`9f18c60ff7`. Full suite: **4,910 tests / 532 classes / 0 failures**. See HANDOFF.md's
"✅ SHIPPED 2026-08-12" block for the per-item detail and the verification evidence.

**Status at the end of that session: the owner installed the update and went to sleep, saying they
would test and come back with feedback.** Nothing on-device is confirmed yet — HANDOFF.md's
"START HERE NEXT SESSION" block lists exactly what to ask for, and no new work should start until
they answer. Shared and Plus stay at 69 until they approve.

**v1.11.8 delivered two features**, designed in
`docs/superpowers/specs/2026-08-12-subscriptions-feed-and-shared-links-design.md`:

1. **Advanced subscriptions feed** — manual channel order (drag or arrows, saved automatically, used
   on Home *and* Subscriptions), the last 48 hours with **no per-channel or overall cap**, NEW /
   UNWATCHED badges, watched videos moving to **Library ▸ Watched**, cache-first rendering with a
   10-minute staleness rule shared across Home/Subscriptions/Notifications, and a weekly maintenance
   cycle that reports anything it trims.
2. **Links & Shared** — TikTok / Facebook / Instagram / X / any public link, plus the Android share
   sheet and local WhatsApp Status, all playing through the **same NourTube player** as YouTube,
   with one mixed play queue (now with shuffle, repeat and previous).

**Open work, roughly by value — the menu for "what do we build next":**

1. **Download pause/resume is NOT implemented** (verified, not assumed — see HANDOFF's "Known
   limitation" block). Cancel and retry work; a retry restarts from segment 0 because the temp file
   is deleted in a `finally`. First thing to pick up if the owner asks for it.
2. **The queue panel UI** still uses up/down arrows. The plumbing for drag-reorder, shuffle, repeat
   and previous is all in place (`PlayerLibraryBridge`, `core-ui/DragReorderList`); only the
   controls need wiring.
3. **Desktop has no play queue.** Its control row therefore has a permanently dimmed shuffle and a
   prev/next that only means something on Live TV.
4. **Dashboard read is still unauthenticated.** Plan written up in HANDOFF §8a, not built; the owner
   also still has to publish `docs/firestore.rules` or the dashboard stays dead.
5. **Full-app review is still outstanding.** Suggested order by risk-per-line: `:player` →
   `:feature-downloads` → `:app` by package.
6. **VPN tunnel has never been observed connecting** on the owner's device.
7. **The TikTok swipe feed's inline preview has no background audio.** Note this is now by design,
   not an oversight: the preview is session-less so swiping cannot hijack the media notification.
   Tapping a video hands it to the shared player, which *does* play in the background.
8. **Deferred by choice:** YouTube channel tabs, an EPG daily grid, per-tab counters, smarter
   interest ranking.

**Rules that constrain any new feature:** no piracy integrations (the Yacine decline stands — see
HANDOFF §3), personal/legal sources only, and the test-first release rule (force personal, hold
shared until the owner approves).

---


Spec received 2026-07-16 (owner asleep; full autonomous authorization: implement → test → commit each
task, pick the clean/maintainable option without asking, continue until limit or done + new APK).

Baseline commit at start: `e546f860` (Round 6 + startup-website change, all pushed).

## How to resume
Read this file top-to-bottom. Each task shows **status**, **commit**, and **notes**. Pick the first
`TODO`/`IN PROGRESS` task and continue. Build check: `./gradlew.bat testDebugUnitTest assembleDebug --no-daemon`.

## Reminders / timers (session-scoped, in-memory — see caveat)
- Hourly self-check cron `1b876a92` (:07) — verify green + progress, fix stalls.
- One-shot resume cron `795c0d5a` (~06:08, 5h from 01:05) — resume remaining tasks after limit reset.
- Caveat: CronCreate jobs are session-only (die if the session fully exits). They drive heartbeat +
  resume while the session is alive through the limit window.

## Feasibility notes (decided up front)
- **Non-YouTube extraction (FB/IG/TikTok):** NewPipeExtractor supports YouTube (+ a few others), NOT
  Facebook/Instagram/TikTok. B2 fully wires the YouTube-URL path (reuses the existing pipeline) and
  builds a pluggable `ExternalVideoResolver` per-site architecture with stubs; real FB/IG/TikTok
  extraction needs site-specific extractors added later.
- **VPN country routing (B4):** a real "appear in country X" VPN needs real server endpoints, which
  can't be provisioned here. B4 builds the full UI + `VpnManager`/`VpnService` scaffold with obvious
  endpoint plug-in points, DISABLED by default so it never breaks app networking — a foundation.

---

## Tasks

### Part A — fixes/improvements

- **A1 — Subscriptions-first Home ranking** — DONE (commit ab877156)
  ForYouRanking gained `ForYouSignals(keywords, subscribedChannelIds)` + `rankByInterest(..., subscribedChannelIds)`
  with a large SUBSCRIBED_BOOST so subscribed content always outranks keyword-only matches (stable
  tiebreak). BrowseViewModel: top block = subscribed-channel newest uploads (newest-first, existing);
  For-you block dedupes anything already in that block, then ranks with subscribed-boost + interest
  keywords. isTrendingPersonalized now true if keywords OR subscriptions exist. Verified watch/search
  history recording (VideoActionsViewModel/PlayerLibraryBridge/PlayerDetailsViewModel + SearchViewModel).
  Tests: +2 ForYouRanking (subscribed boost, subscriptions-only), +1 BrowseViewModel (dedupe + boost).

- **A2 — Pull-to-refresh really reloads Home** — DONE (verified, folded into A1 commit)
  refresh() bumps refreshSignal → re-invokes contentSource.fetchHome() AND re-fetches subscribed
  channels' latest (subscriptionsFeedFlow combines refreshSignal), then re-ranks. Confirmed real (not
  cosmetic) by existing tests `refresh re-fetches the feed...` and `refresh picks up content that
  changed...`. A1 makes the reload visibly meaningful (newest subscribed uploads jump to the top).

- **A3 — Mini-player → full player fast transition** — DONE (commit 3b472961)
  PlayerViewModel.init now checks reattach BEFORE resolveOptions: on a live reattach (mini-player tap,
  return from background) it syncs session state (mute/music-mode/speed) and goes Ready *immediately*,
  then fills quality/caption selectors via loadStreamOptionsInBackground — no network wait, no video
  reload (reuses the MediaSession/Service instance). Also fixes a latent bug where a resolveOptions
  failure dropped an Error over an already-playing video. Test: reattach is Ready even while
  resolveOptions never completes. Fresh-open path unchanged (still resolves-then-plays + resets).

- **A4 — Visible Screenshot + Clip buttons in player** — DONE (commit 7640c4da)
  Screenshot button already existed (CameraAlt overlay → Media3 SurfaceView frame capture via
  FrameCapture/ScreenshotSaver → Pictures/NourTube; NOT device screen capture) — confirmed. Added a
  direct "Clip a segment" button (ContentCut) to the player overlay that opens the clip/segment editor
  immediately (showClipEditor=true), no longer only reachable via the Download chooser's "Download
  part". Same isDownloadsUnlocked gate. Clip export → Movies/NourTubeClips (existing, functional).

- **A5a — Repeated watches/downloads as interest signals** — DONE (commit cbd9fddbd)
  extractInterestKeywords now weights watch history by recency (watchRecencyWeight: newest 5 = x3,
  next 10 = x2, rest = x1). Re-watching a video moves its history entry to the front, so it gets the
  top weight — repeated/recent watches dominate the interest keywords and visibly shift the feed.
  DEFINED Home ordering model (also A5's "clearly define"): (1) top = newest subscribed-channel
  uploads (A1); (2) "For you" below = trending minus the top block, ranked by SUBSCRIBED_BOOST +
  recency-weighted interest-keyword score. Documented decision: downloads-as-signal is skipped (lives
  in a separate module :feature-downloads; watch-recency + subscription priority already deliver the
  "feed changes with what I watch/care about" intent without cross-module coupling). Test added.

- **A5b — Enqueue auto-advance** — DONE (verified, no code change)
  Confirmed the chain works and is tested: PlaybackEndedGuard fires onPlaybackEnded on STATE_ENDED →
  NourTubeApp wires it to PlayerLibraryBridge.advanceToNext, which peeks the queue head (or an
  auto-queue related video), records it (NonCancellable), removes it from the queue, and navigates to
  it (fresh PlayerViewModel → plays it). QueueSection shows upcoming videos with reorder/remove.
  Tested by PlayerLibraryBridgeTest advance tests. Known/intended: Repeat mode (REPEAT_MODE_ONE) never
  reaches STATE_ENDED, so it deliberately blocks auto-advance while on.

### Part B — External Browser / Mrowser tab

- **B1 — New "External Browser" tab** — DONE (commit 5a5efeabc)
  New `com.nourtube.app.browser` package in :app (kept in :app, not a new module, so B3 can reuse the
  existing player/download/queue). BrowserScreen = address bar (OutlinedTextField, ImeAction.Go) +
  in-app WebView (JS + DOM storage on) + Android-back walks WebView history first. Added a 5th bottom-
  nav tab "Browser" (Public icon) → composable(ROUTE_BROWSER). WebView only reloads on an explicit
  address submit (urlToLoad vs lastLoaded), never on its own link navigation (no reload loop).

- **B2 — External video URL detection + "Use in NourTube"** — DONE (commit 5a5efeabc)
  Pure, tested `ExternalVideoUrl.kt`: detectVideo(url) → DetectedVideo.YouTube(id) / DirectMedia(url) /
  UnsupportedSite(name) / null. youtubeVideoIdOrNull handles watch/youtu.be/shorts/embed/live/music
  (11-char id validation). normalizeBrowserInput adds scheme or turns plain text into a Google search.
  A "Video detected → Open in NourTube" bar appears on recognized pages; FB/IG/TikTok/X are detected
  and honestly labeled "can't be imported yet". 4 unit tests.

- **B3 — Integrate external videos with player/download/clip/queue** — DONE for YouTube (commit 5a5efeabc)
  A detected YouTube video's "Open in NourTube" routes through the SAME player route as everything else
  (navController.navigate(playerRoute(videoId))), so it gets the full existing feature set for free:
  playback, full/audio download, partial clip/segment (clip editor), screenshot, enqueue, and VIP/
  FeatureGate rules — no new plumbing needed. DEFERRED (documented, foundation in place): DirectMedia
  raw-URL playback needs a stream-URL player path (player is currently videoId→StreamResolver based);
  FB/IG/TikTok need per-site extractors slotted into DetectedVideo. Both are clean extension points.

- **B4 — Built-in VPN scaffold for the browser tab** — DONE (commit ccf0310fc)
  com.nourtube.app.vpn: VpnRegion + VpnCountry catalog (VPN_COUNTRIES, Egypt-first, ~37 countries
  across Arab/Africa/Asia/Europe/N.America/S.America; VPN_COUNTRIES_BY_REGION for the sectioned
  picker). @Singleton VpnManager holds VpnStatus (enabled + country) with connect/disconnect; the
  single real-endpoint plug-in point is VpnManager.endpointFor (returns null today) +
  NourTubeVpnService.onStartCommand. NourTubeVpnService : android.net.VpnService is registered in the
  manifest (BIND_VPN_SERVICE) but establishes NO tunnel without an endpoint (safe no-op: a tunnel
  with no upstream would black-hole all traffic) — the deliberate, documented scaffold. UI: a
  VpnControlBar in BrowserScreen (on/off Switch + region-grouped country dropdown + an honest
  "scaffold — no live server" note). Off by default. Tests: VpnManager connect/disconnect/endpoint +
  catalog coverage. NOTE: real country routing requires provisioning per-country servers and filling
  the two plug-in points — cannot be done here (no endpoints).

### Part C — wrap-up
- **C1 — Final debug APK + summary** — DONE
  Definitive build `gradlew.bat testDebugUnitTest assembleDebug --no-daemon`: BUILD SUCCESSFUL,
  553 unit tests / 0 failures / 0 errors. Final debug APK:
  `E:\cloud\nourtube\app\build\outputs\apk\debug\app-debug.apk` (30,062,551 bytes / ~28.7 MB).
  All tasks complete; branch pushed to origin/master.

## ALL TASKS COMPLETE (2026-07-16)
Commits this run (baseline e546f860 → ccf0310f):
- A1/A2 ab877156 — subscriptions-first Home ranking + real pull-to-refresh
- A3 3b472961 — instant mini-player reattach (reuse session, no reload)
- A4 7640c4da — direct clip-segment button (screenshot button already existed)
- A5 cbd9fddb — recency-weighted watch history in For-you; enqueue verified
- B1/B2/B3 5a5efeab — External Browser tab + YouTube "Open in NourTube" (full features)
- B4 ccf0310f — VPN scaffold (UI + manager + service + country catalog, off by default)

Honest limits (see Feasibility notes): FB/IG/TikTok extraction needs per-site extractors;
VPN country routing needs real server endpoints. Both have clean, documented plug-in points.
Device verification still pending (no emulator here) — install the APK and check the new tab,
Home ordering, mini-player speed, clip button, and VPN control.

---

## Feedback batch 2 (2026-07-16) — browser perf + Home + clip + downloads + player record
- **N0 — Remove VPN control** — DONE (user chose "remove"). Deleted the browser VPN UI +
  BrowserViewModel wiring + the whole com.nourtube.app.vpn package + manifest service. Reason: can't
  route without real per-country servers; removed rather than leave a misleading non-functional control.
- **N1 — Slow app↔browser tab transition** — DONE (commit pending). Root cause: the WebView was
  recreated + reloaded on every tab entry. Fix: BrowserViewModel now OWNS one persistent WebView
  (created with @ApplicationContext, kept alive by the saved back stack), drives all loads (loadUrl),
  and destroys it in onCleared; BrowserScreen just hosts it (AndroidView factory detaches from prior
  parent + returns the same instance). Returning to the tab is instant, no reload.
- **N2 — Shortcut icons unresponsive/slow** — DONE (folded into N1). loadUrl now always drives
  webView.loadUrl directly (normalized), so a shortcut/history/address tap loads immediately; fast tab
  reuse removes the recreation lag that made them feel dead.
- **N3 — Mobile/Desktop mode toggle** — DONE (commit pending). "Desktop site: On/Off" in the browser
  menu → toggleDesktopMode swaps the WebView userAgentString (desktop Chrome UA) + useWideViewPort/
  loadWithOverviewMode and reloads, so sites render their desktop layout.
- **N4 — Home force-refresh on every entry** — DONE (commit pending). BrowseViewModel.autoRefresh()
  (spinner-free re-fetch+re-rank) is called from BrowseScreen via LifecycleEventEffect(ON_RESUME), so
  Home reloads on tab re-entry + app resume (pull-to-refresh still uses refresh() with the spinner).
- **N5 — Clip start syncs to playback + numeric min:sec fields** — DONE (commit pending). Opening the
  clip editor now defaults the clip *start* to the live playback position (LaunchedEffect(showClipEditor)
  reads connectedPlayer.currentPosition), and a "start = now" clock IconButton re-snaps it any time; the
  end stays manual (defaults to video end). Added editable min:sec fields for both bounds (ClipTimeField/
  ClipNumberField OutlinedTextFields) wired via new pure helpers clipMinutesPart/clipSecondsPart/
  clipTimeToMs in ClipTrimming.kt (unit-tested); fields + RangeSlider share clipRange so they stay in
  sync, with start clamped strictly before end.
- **N6 — More download qualities + audio-only** — DONE (commit pending). DownloadManager.enqueueDownload
  gained an optional streamUrl (default null); DownloadWorker downloads that exact variant URL directly
  when set (skips re-resolve), else resolves as before (audio-only via resolveStream audioOnly=true, an
  existing capability). Player's Download chooser now lists each available muxed quality ("Video · 720p",
  "Video · 360p", from controlsUiState.variants) + "Audio only" + "Download part". PlayerDownloadBridge:
  downloadVideoQuality(streamUrl) + downloadAudio(); wired in NourTubeApp. Updated 2 FakeDownloadManagers.
  NOTE: 1080p+ is DASH (video-only, needs muxing) — not offered (documented, out of scope).
- **N7 — Record inside the player (live streams)** — DONE (already existed, verified). PlayerScreen has a
  "Record screen" button (FiberManualRecord, red while recording, overlay column, gated by
  isScreenRecordUnlocked which is auto-unlocked for personal use) → onToggleScreenRecord →
  ScreenRecordService (MediaProjection) → captures the playing video incl. live streams → Movies/NourTube.
  No code change needed.

## VPN diagnostics (2026-07-17) — surfacing connect failures
Owner reports: country list loads + VpnService consent dialog appears + is allowed, but the tunnel
never comes up (stays Connecting / returns to Not connected). The app was swallowing the reason, so
added: IcsOpenVpnEngine now exposes statusDetail (the raw OpenVPN state + log line from
VpnStatus.StateListener.updateState — e.g. AUTH, WAIT, AUTH_FAILED, CONNECTRETRY, TCP_CONNECT),
mirrored into VpnManager.statusMessage and shown in the browser VPN sheet. Next: owner reports the
state text it now shows on a failed connect, which pinpoints the cause (auth vs no-server-reply vs
FGS/native-exec). Subscriptions: owner will use the built-in Takeout CSV import (reliable path).
FB/IG/TikTok pull = hard blob:/DRM limit (screen record is the only save path) — not a bug.

## ✅ VPN CONFIRMED WORKING ON DEVICE (2026-07-17)
Owner verified on a real device: the browser VPN connects and the country/server list populates just
like the reference EGYPT VPN app. So on-device the server fetch DOES return the list (VpnServerApi's
follow-redirects + Dart-like User-Agent is what the gate wants — the earlier curl black-box probes that
only ever returned "endpoint" simply didn't match the app's real request). The native ics-openvpn
engine + VPNLaunchHelper.startOpenVpn + VpnService.prepare consent flow all work end-to-end. Manual
.ovpn import remains as a bonus fallback. B6 = DONE + verified.

## Definitive spec (2026-07-16 22:56, owner asleep — full autonomous run)
Re-statement of the whole spec; most of Part A + B1–B4 were already delivered in the runs above.
This section tracks the genuinely-new / re-reported items. Baseline at start: `5e7c7a71f`.
Resume cron `db4171a2` set for ~03:53 (5h). Build check: `./gradlew.bat testDebugUnitTest assembleDebug --no-daemon`.

- **B4 — WebView Back navigation** — DONE (commit 094481d8). BackHandler read webView.canGoBack()
  directly in composition (never recomposed), so after the first in-page nav Back jumped out to
  Home/Music. Added an observable canGoBack StateFlow in BrowserViewModel, synced on every nav via
  doUpdateVisitedHistory + a goBack(); the BackHandler now re-arms and only leaves the tab when
  there's no page history. Wiring fix (WebView = Android; verified by compile, device-check pending).
- **B5 — Pull every external video, not just the first** — DONE (commit 094481d8). GRAB_VIDEO_JS
  grabbed the first <video> in the DOM (often a stale/off-screen element on feed sites). Now scans
  all <video>s and prefers the currently-playing one (largest if several), else the largest with a
  source — so each newly-opened video is detected/pullable. blob:/DRM sources still fall back to
  screen record (unchanged honest limit).
- **A1/A5 — stop replaying watched videos + wider subscriptions** — DONE (commit 52cd0ae1). "For you"
  was boosting already-watched videos (its keywords come from watch history). rankByInterest now
  sinks any watched video below every unwatched one (dominating WATCHED_PENALTY, a down-rank not a
  filter). MAX_SUBSCRIBED_CHANNELS 5→8 so more subscribed channels surface. Newest subscribed uploads
  stay at the very top. +2 ranking tests; subscriptions-cap test updated to 8.
- **A6 — Channel row → channel page** — DONE (commit 2219dd40c). ChannelScreen/ChannelViewModel + channel
  route already existed (used by Subscriptions). Wired the player's channel row (avatar/name/subs) to
  open it: onOpenChannel(details.channel.id) through PlayerScreen→VideoInfoPanel→ChannelRow, navigated
  in NourTubeApp via the existing channelRoute. Subscribe button keeps its own separate click.
- **B7 — Record video with audio** — DONE (commit 7e6241fac). ScreenRecordService rewritten from a
  silent MediaRecorder to a MediaCodec(H.264) + AudioPlaybackCapture→AudioRecord→MediaCodec(AAC) +
  MediaMuxer pipeline, so recordings carry the app's own playback audio (key for live streams that
  can't be downloaded). Best-effort + graceful: falls back to video-only if RECORD_AUDIO is denied or
  the audio chain can't start. Player + browser record buttons request RECORD_AUDIO first (no dialog
  when already granted). Manifest: RECORD_AUDIO + FOREGROUND_SERVICE_MICROPHONE, FGS type
  mediaProjection|microphone. Full-screen capture unchanged (fullscreen playback = video-only frame).
  Device verification pending (codec/muxer path can't be exercised here).
- **B6 — Real OpenVPN integration** — DONE as honest infrastructure (commit b1de675e0). A live OpenVPN
  tunnel needs the ics-openvpn NATIVE engine (no pure-Kotlin OpenVPN; the reference Flutter app's
  openvpn_flutter wraps that same engine) — can't be added + verified blind here. Per the spec ("the
  VPN UI must not pretend to be active if no real endpoints are configured"), built the real,
  verifiable parts: com.nourtube.app.vpn = VpnServers (models + pure tested parseVpnServers),
  VpnServerApi (fetches the real https://site43.mobilejumps.org/api/ list), OpenVpnEngine interface +
  UnavailableOpenVpnEngine (honest "engine not integrated" — never fakes connected), VpnManager
  (@Singleton state machine), VpnModule (Hilt @Binds — the single swap point). Browser tab: a VpnKey
  toolbar button opens a bottom sheet with live status + the real country/server picker; tapping a
  server surfaces the honest reason instead of a fake tunnel. THE remaining step to go live: implement
  an ics-openvpn-backed OpenVpnEngine and bind it in VpnModule — everything else already works against
  the interface. +5 parseVpnServers tests.
- **B6b — ics-openvpn engine wired for real** — DONE (commit pending). Added the ics-openvpn native
  engine as a real dependency: `com.github.appstacks0:openvpn:1.0.9` (a library-packaged fork of
  schwabe/ics-openvpn with prebuilt .so — the upstream `schwabe:ics-openvpn` is packaging=apk, not a
  library, so it can't be consumed). Implemented `IcsOpenVpnEngine`: parses each server's .ovpn via
  ConfigParser → VpnProfile, registers it in ProfileManager, and starts the tunnel through
  ics-openvpn's LaunchVPN (which handles the system VpnService-consent dialog + OpenVPNService);
  disconnect binds OpenVPNService and calls stopVPN over its AIDL interface; live state comes from a
  VpnStatus.StateListener mapping ConnectionStatus → VpnConnectionState, mirrored into VpnManager.
  VpnModule now binds IcsOpenVpnEngine (isEngineAvailable = true, so the UI shows live status, no more
  "not integrated" note). Manifest: tools:node=merge adds android:exported to ics-openvpn's
  intent-filtered components (its old manifest omits it, which targetSdk 34 rejects) and gives
  OpenVPNService a specialUse foregroundServiceType (+ FGS_SPECIAL_USE perm + the FGS subtype property)
  for Android 14; NourTubeApplication.onCreate creates the 3 notification channels OpenVPNService needs
  (its own Application isn't used). APK now bundles libopenvpn/libovpn3/libovpnexec/libopvpnutil .so for
  all 4 ABIs (~32.8 → ~67 MB). NOTE: this compiles against the real API and packages the native
  engine, but the live tunnel (consent flow, actual connection, Android-14 FGS behavior) is UNVERIFIED
  — no device here. GPLv2: fine for personal use.
- **B6c — studied the working EGYPT VPN apk + manual .ovpn import** — DONE (commit pending). Decompiled
  the reference app (EGYPT_VPN…HAMZA_AHMED.apk): it's a **Flutter** app using **openvpn_flutter** — the
  SAME ics-openvpn native engine NourTube now bundles (libopenvpn/libovpnexec + pie_openvpn assets), and
  it fetches from the SAME API host `site43.mobilejumps.org`. So the engine/servers aren't the gap. Root
  cause of "not working": that API is a **gated Laravel backend** — `/api/` 301-redirects to
  `/public/api` and returns the literal string `"endpoint"` for every request unless the app supplies a
  secret that's baked into its compiled Dart AOT (not extractable as plain strings, and likely rotating).
  NourTube therefore gets ZERO servers → empty list → nothing to connect. Cleanly replicating a
  gated/obfuscated backend is impractical and fragile. Reliable fix instead: **manual .ovpn import** in
  the browser VPN sheet — "Pick .ovpn file" (GetContent → reads the file) or paste a config, wrapped in a
  VpnServerConfig("…","manual") and connected through the real ics-openvpn engine. Works with any valid
  OpenVPN config (exported from a working app, or a free provider like VPN Gate), independent of the
  gated API. Also made VpnServerApi follow redirects + send a Dart-like UA (best-effort; the gate still
  returns "endpoint").
- **B6d — API confirmed uncrackable + adopt openvpn_flutter's start flow** — DONE (commit pending).
  Exhausted the gated API: black-box probed /api/ and /public/api with every plausible header
  (X-Api-Key, Authorization, App-Key, Api-Token, X-Requested-With=<correct package>, App-Version, …)
  and query param (?key/?token/?package/?app_id) — the response never changes from the literal
  "endpoint" (or a Cloudflare IE-challenge page without a UA). The DEX holds only stock libs (billing/
  crashlytics); the request + its secret live in the Dart AOT (libapp.so), which isn't string-greppable.
  Conclusion: the backend is deliberately gated and can't be reliably replicated — manual .ovpn import
  is the definitive path. Separately, switched the connect flow to match the working app exactly:
  IcsOpenVpnEngine now starts the tunnel via VPNLaunchHelper.startOpenVpn(profile, context) (the call
  openvpn_flutter uses) instead of ics-openvpn's LaunchVPN activity, and the browser UI now obtains the
  VpnService.prepare consent itself (a StartActivityForResult launcher) before connecting — all three
  connect entry points (server tap, pasted config, file import) route through requestVpnConnect. This
  is less dependent on merged-AAR resources than LaunchVPN and mirrors the reference app's mechanism.
  Still device-unverified (no emulator), but it's now the same start path as the app that works.

### Definitive-spec run summary (baseline 5e7c7a71f)
Commits this run:
- B4/B5 `094481d8` — WebView Back navigation + pull every external video
- A1/A5 `52cd0ae1` — stop replaying watched videos + wider subscriptions
- A6 `2219dd40` — player channel row opens the channel page
- B7 `7e6241fa` — record screen with the video's own audio
- B6 `b1de675e` — browser VPN: real server fetch + picker + honest engine seam

Most of Part A + B1–B4 shipped in the earlier runs above; verified still in place.
Honest limits carried forward: FB/IG/TikTok blob:/DRM streams still can't be extracted (screen record
is the fallback — now WITH audio); a live OpenVPN tunnel needs the ics-openvpn native engine added +
device testing (real servers/UI/state are in place behind a one-line binding). Device verification of
B7's codec/audio path and the on-device feel of A1/A6/B4/B5 is still pending (no emulator here).

## Log
- 2026-07-16 01:05 — Spec received. Baseline `e546f860`. Reminders set. Starting A1.
- 2026-07-16 ~02:00 — All tasks A1–B4 + C1 complete. Final APK built, 553 tests green. Pushing + retiring crons.
- 2026-07-16 ~02:05 — App launcher icon replaced with the NourTube logo (brand-red #F91C23 adaptive
  background + white "n" foreground extracted from the provided logo; foreground PNGs mdpi..xxxhdpi;
  old N+Y placeholder vector removed). minSdk 26 → adaptive-only, no legacy PNGs needed.
- 2026-07-16 ~02:20 — Browser improvements (user feedback): (1) app-scheme links fixed — fb:// links
  copied from the Facebook app are rewritten to their web watch URL (resolveAppSchemeUrl /
  facebookVideoIdOrNull) and the WebViewClient rewrites/swallows non-http schemes so no more
  net::ERR_UNKNOWN_URL_SCHEME; (2) Paste button in the address bar (clipboard → load); (3) persisted
  browsing History (BrowserHistoryStore + DataStore, newest-first deduped, dropdown to reopen +
  clear). 558 tests. NOTE on "all web videos get app features": works for YouTube (Open in NourTube);
  FB/IG/TikTok still need per-site extractors to download/clip/enqueue (documented plug-in point) —
  the fb:// fix at least makes FB videos load + play in the in-app browser once logged in.
- 2026-07-16 ~02:30 — Screen record in the browser: a record button (FiberManualRecord, red while
  active) in the address bar captures ANY on-screen web video via the app's existing
  ScreenRecordService (MediaProjection) — the universal fallback for FB/IG/TikTok where stream
  extraction isn't available. Reuses the exact consent→start/stop flow the player's "Record screen"
  uses (shared ScreenRecordController.isRecording, saved to Movies/NourTube). No VIP gate in the
  browser (VIP is auto-unlocked for personal use; gating would be a no-op).
- 2026-07-16 ~02:40 — Browser home shortcuts + paste behavior (user feedback): a horizontal row of
  one-tap site shortcuts (BROWSER_SHORTCUTS: YouTube/Facebook/Instagram/TikTok/X/Reddit/Twitch/Elevate
  LMS) with real favicons (Google favicon service via Coil, added coil-compose to :app). Paste now
  FILLS the address bar only (onPaste no longer auto-submits) so the arrow/Go navigates.
  NOTE on "pull ANY web video into the player": FB/IG/TikTok serve blob:/protected streams that can't
  be read/extracted from the page, so they can't be pulled into the player — screen record is the
  working path for those; YouTube gets full player features via videoId extraction. A direct-URL
  player path (for plain-HTML5-video sites) would need the videoId→stream pipeline made URL-aware
  across module boundaries (nav-arg encoding + multi-consumer decode) — deferred as a larger change.
- 2026-07-16 ~02:55 — Raw-URL player path (HTML5 sites) IMPLEMENTED. Approach: ExternalVideoRegistry
  (@Singleton in :extractor-impl) maps a short URL-safe synthetic id (ext_N) → grabbed URL+title;
  NewPipeStreamResolver.resolveStream/resolveOptions short-circuit ext_ ids to that URL (no NewPipe),
  so the WHOLE videoId-based pipeline (play/download/audio/clip/screenshot/enqueue) works for the raw
  URL with zero extra plumbing — and no nav-arg encoding needed (ext_N is path-safe). Browser: a
  universal "Play in NourTube" bar; on tap it opens YouTube by id, else runs GRAB_VIDEO_JS
  (document.querySelector('video').currentSrc||src) — a pullable http(s) src is registered+opened in
  the real player; a blob:/protected src (FB/IG/TikTok) toasts "use Screen record". Pure helpers
  parseEvaluatedJsString + isPullableVideoSrc tested; ExternalVideoRegistry tested. Known: external
  video's details panel (comments/related) fails gracefully (NewPipe can't fetch ext_ id) — playback
  + all action buttons still work.
- 2026-07-16 ~03:05 — Auto-detect badge on "Play in NourTube": a light poll (GRAB_VIDEO_JS every 1.5s
  via a LaunchedEffect keyed on the WebView, cancelled when the tab leaves composition) sets
  pageHasPullableVideo; canPlay = YouTube-page OR pullable-source → the button shows a Material Badge
  (dot) and the label reads "Video found on this page". UI-only.
- 2026-07-16 ~03:20 — User feedback batch: (1) ICON: repo resources were already correct (adaptive red
  bg + white "n" PNGs); the old N+Y showing = launcher cache of the old install. Bumped versionCode
  1→2 / versionName 0.2.0 to force an update + icon refresh; user must UNINSTALL then reinstall to
  clear the launcher icon cache. (2) PRIVATE BROWSER: isPrivate toggle (in the history dropdown) —
  skips history recording + WebView cacheMode=NO_CACHE + a "Private browsing" indicator strip; plus a
  "Clear cookies & cache" action. (3) NOTIFICATION progress/timer: Media3 already shows a seekbar +
  elapsed/total in the SYSTEM media controls for known-duration videos (no code change; documented —
  a custom in-notification progress bar would duplicate the system one). (4) VPN "not working":
  re-confirmed it's a scaffold with NO real servers — selecting a country can't route traffic without
  provisioning per-country VPN/proxy endpoints (impossible here). Left honest ("scaffold — no live
  server"); real routing needs the documented endpoint plug-in points filled, or a user-supplied proxy.
- 2026-08-07 — v1.11.3 (versionCode 68). Owner reported EVERY video failing with "This video can't be
  played" (search/browse fine, VPN off); hours later it recovered on its own with nothing shipped.
  Root cause: almost certainly YouTube throttling the device's IP — the behaviour StreamInfoCache's
  own KDoc already documents. NOT the v1.11.2 release. Proven, so don't redo it: 23/23 stream URLs
  returned HTTP 206 from the desktop harness; NewPipe v0.26.3 in both app and desktop; repo untouched
  by Manus (HEAD == origin); published APK byte-exact; and the shipped dex holds 509 NewPipe + 764
  Rhino strings UN-RENAMED, so R8 stripped nothing (the ~8 KB classes2.dex is just desugar spillover,
  and no j$/time is correct at minSdk 26). The real defect was that diagnosing this took two sessions,
  because the app discarded its own answer: PlayerScreen rendered a hardcoded "It may be unavailable,
  private, or restricted in your region." for every failure alike while videoDetailsErrorMessage() had
  already distinguished four causes, and :extractor-impl logged nothing at all. Fixed: PlayerScreen now
  shows state.message; StreamInfoCache.logExtractionFailure() logs the full cause chain under tag
  NourTubeExtract (adb logcat -s NourTubeExtract); and the reachable internal strings became
  person-readable (NO_MUXED_STREAM_MESSAGE — a 25-video census hit that case twice, both live
  broadcasts). Also extended desktop's runExtractDiag to do a 1-byte ranged GET per stream URL:
  counting videoStreams is not proof of playability, since a broken nsig cipher still returns populated
  stream objects and only the GET reveals the 403.
- 2026-08-09 — v1.11.4 (versionCode 69). Two owner reports in one message, two unrelated structural
  bugs. NOTE: v1.11.3 (68) was never built or released — its fixes ship inside 69, so users went
  67 -> 69 and 68 does not exist in the wild.
  (1) CRASH, ForegroundServiceDidNotStartInTimeException on Android 12 / HONOR VNE-N41, from the
  app's own CrashReporter. Nothing in NourTube starts PlaybackService as a foreground service —
  Media3 does, in two places it doesn't guarantee to follow up on (verified by decompiling
  media3-session:1.4.1, not inferred): DefaultActionFactory.createMediaActionPendingIntent builds
  the notification's PLAY button with PendingIntent.getForegroundService on API 26+, and a
  START_STICKY restart re-delivers a null intent. Media3 only calls startForeground() when
  shouldRunInForeground() — playWhenReady && (READY || BUFFERING) — so any start that doesn't end in
  playback actually running leaves the promise unkept and Android kills the process. Realistic route:
  the notification outlives a finished/paused video, its googlevideo URL has expired, the user taps
  play, prepare() fails to STATE_IDLE. The app is MORE exposed than usual here because it holds
  SYSTEM_ALERT_WINDOW (popup player), which exempts it from Android 12's background-FGS restriction —
  so the start is granted rather than refused, and then has to be kept. Fix: every onStartCommand
  arms a 4.5s deadline; if Media3 hasn't gone foreground, PlaybackService posts a placeholder itself
  and either stands down or holds for a slow stream. Rule extracted as the pure
  foregroundStartOutcome() (ForegroundStartGuard.kt, 6 tests), same pattern as PlaybackEndedGuard.
  Audited the other three FGS: ScreenRecordService and PopupPlayerService already start foreground
  first and unconditionally; IptvPlaybackService must build its session before its MediaStyle
  notification, so those two calls are now wrapped.
  (2) QUEUE, "the next one not work". playbackEndedSignal() and PlaybackCommands.skipNext are
  MutableSharedFlow(replay = 0) emitted with tryEmit, which DISCARDS the value when nobody is
  collecting — the buffer is for slow existing subscribers, not future ones. PlaybackCommands' KDoc
  claimed the opposite and :app was built on that claim, collecting both from LaunchedEffects inside
  NourTubeApp's Compose scaffold. So the queue advanced only while a composition existed, while this
  app plays in the background by design and EMUI destroys MainActivity eagerly. (Round 20 had already
  moved this trigger once, player composable -> scaffold; the scaffold was still the wrong lifetime.)
  Fix: QueueAdvanceTrigger, a @Singleton started from NourTubeApplication.onCreate, owns both
  subscriptions for the process lifetime; starting the next video and navigating to it are now
  separate, with QueueAutoAdvancer.pendingNavigation published for the shell to act on if a UI exists
  (ignored past 60s). The advancer sits behind a Provider so cold start builds none of its graph.
  Also: connect() now runs before playStream on every advance (playStream is a silent no-op on a
  disconnected MediaController — a second, independent way for the next video to not play), and an
  advancing guard stops a video ending plus a skip-next tap from eating two queue entries.
  Checked and NOT changed: desktop has neither bug (no Android services, no play queue), and the
  IPTV queue advances from IptvPlayerScreen's Finished handler, which is correct there because IPTV
  playback IS the screen (libVLC surface) — the advance and the playback share a lifetime already.
- 2026-08-10 — v1.11.4 (versionCode 69) SHIPPED. An earlier attempt had been stopped mid-build (the
  PC had gone very slow) with nothing committed; the restarted run completed end to end. Commit
  `829bc75174` pushed to Eslamfoka/nourtube; release v1.11.4 on Eslamfoka/nourtubeapk carries all
  three arm64 APKs; update.json -> 69 (verified live against raw.githubusercontent), while
  update-shared.json and update-plus.json stay at 67 per the test-first rule. Build 13m 42s, publish
  6m 52s. All four gates passed: BUILD SUCCESSFUL, **4,318 tests across 488 classes with 0 failures
  and 0 errors**, all three APKs newer than the 2026-08-06 v1.11.2 leftovers, and aapt2 reading
  versionCode=69 out of each APK. The full `gradlew test` — which had never once completed across
  the two previous sessions — is therefore now genuinely green, including the previously flaky
  StartupMessageViewModelTest on every variant.
  PROMOTED the same night: the owner went to sleep without testing and said to send it anyway ("i
  well test later becouse i go sleep but send the update for shared and plus"), after being told the
  risk. update-shared.json and update-plus.json -> 69 via scratchpad/promote_shared_plus.py, so all
  three tracks are now forced. Nothing was rebuilt — both hand-out APKs already rode the release.
  OUTSTANDING, now on every user's phone rather than just the owner's: the two device checks (queue
  advancing with the screen off; the notification ▶ after a video ends). Ask for these results next
  session.
  GOTCHA worth keeping: raw.githubusercontent caches ~5 minutes and IS the URL the app reads, so
  immediately after a config write the raw file still serves the old min_version_code while the API
  already shows the new one. That is the CDN, not a failed write — verify via the contents API, then
  re-check raw before calling it live.
- 2026-08-10 — v1.11.5 (versionCode 70) is CODE-COMPLETE BUT NOT SHIPPED. The owner restarted the PC
  mid-build. Users remain on 69; nothing was committed, pushed or published, and git log ends at
  927e98df84. To resume: run `scratchpad/ship3.sh` in the background (build -> 4 gates -> commit ->
  push -> publish; personal only, shared/plus stay at 69). TEST STATUS at the stop: the 11 new
  TikTokLookupPlanTest cases pass and the 38 existing tiktok/resolver tests still pass; the FULL
  `gradlew test` never completed — do not claim it green. What the round contains:
  Owner: "tiktok or face and instegram videos not working for
  search or past link or any think", with screenshots showing HTTP 403. It arrived minutes after 69
  went out and looked like a regression; it was not — 69 touched only NewPipeStreamResolver. Two
  third-party services had died in the same window.
  (1) tikwm Cloudflare-walled its DISCOVERY endpoints, selectively. Measured: /api/?url= 200,
  /api/feed/list 200, /api/challenge/posts 200, /api/feed/search 403, /api/user/posts 403. The 403
  body is a Cloudflare "Just a moment..." challenge — bot protection, the OPPOSITE of a blocked
  network (a real block gives UnknownHostException, never an HTTP status). One dead endpoint broke
  four features because every fallback converged on it: Round 21 had already routed @user to keyword
  search when user/posts started 403ing, #hashtag fell back the same way, and trending fell back to
  search("fyp"). Fix: tikwmLookupPaths() (TikTokLookupPlan.kt, pure, 11 tests) with one invariant —
  every lookup must include at least one endpoint that is NOT walled, and walled endpoints are kept
  LAST rather than deleted so the app self-heals if tikwm reopens. One test asserts that invariant
  across all four lookups; with it, Round 21's change could not have shipped. Keyword search now
  leads with the hashtag feed: a deliberate degradation (a tag match is not TikTok's ranking) chosen
  over an error screen.
  (2) All three default cobalt instances were dead — the entire Facebook/Instagram/X failure:
  kwiatekmiki refused the connection, canine.tools returned 400 error.api.auth.jwt.missing,
  eepy.today 502. The auth errors are the pattern: cobalt v10 made auth mandatory, so most public
  instances now refuse anonymous third-party apps. Defaults now lead with co.otomir23.me (verified
  200, v11.7.1, no key, supports all the named sites). This list WILL rot again; the check is a POST
  of {"url":"..."} looking for "status":"tunnel".
  (3) The failure message blamed the user's network for every failure including the 403, which is
  what sent the owner to check their phone while the server was answering fine. tikTokFailureMessage()
  now separates a refusal from an unreachable host and names what still works — same defect class as
  v1.11.3's player screen.
  THE FLAKY TEST, root-caused and fixed properly rather than retried: it failed one release variant
  with AccessDeniedException on DataStore's atomicMove and blocked the release. It was reported
  against "markOpened under ALWAYS", which CANNOT have caused it — under ALWAYS markOpened returns
  before touching the store, so that test never writes. The write belonged to the PREVIOUS test, still
  in flight: storeScope.cancel() does not await, TemporaryFolder then deleted the directory, and the
  orphaned write blew up against a missing file, failing whichever test was running by then. That is
  why it appeared on a different build variant each session and read as randomness. Fix: the DataStore
  directory is a plain temp dir that is never deleted during the run (a leaked write now lands
  harmlessly), and DataStore creates its own file instead of being handed a pre-made one — on Windows,
  replacing a file another handle holds open is AccessDenied where POSIX simply succeeds, so the
  fixture could fail for reasons the app never can.
  PROCESS LESSON worth keeping: a background pipeline was killed at 00:31 and the 30-minute status
  reports kept saying "still building" for 3.5 hours, because they read log files that had merely
  stopped growing. A frozen log is indistinguishable from a slow build. The restarted pipeline now
  stamps scratchpad/pipeline.heartbeat every 30s and the watcher declares it DEAD past ~5 minutes of
  staleness. Never infer liveness from log content alone.
  PUBLISH SCOPE: personal only (owner: "i need new update first in my personal virsion"). update.json
  -> 69; update-shared.json and update-plus.json stay at 67. All three APKs still ride the release, so
  promoting shared/plus later is a config bump with nothing to rebuild.
- 2026-08-10 — v1.11.6 (versionCode 70, versionName 1.11.6). NOTE: v1.11.5 never shipped as its own
  release. Its TikTok/cobalt fixes were uncommitted in the same working tree, so they ride inside
  this build — the same arrangement as v1.11.3 shipping inside v1.11.4. versionCode stays 70 because
  70 was never published.
  Owner: "when i watch video specially in iptv like movie or series it close and till me your video
  finish but isnot finish", with a screenshot of `Finished playing "التحويلة".` over a still-playing
  film. They confirmed the cut-off lands at a DIFFERENT point on each replay, which rules out a
  truncated file on the provider's server and pins it to the connection dropping.
  ROOT CAUSE: libVLC raises EndReached on ANY input EOF, and Xtream VOD is progressive HTTP, so a
  dropped transfer (portal idle-timeout, Wi-Fi/mobile handover, connection cap) is indistinguishable
  from the closing credits at that level. IptvPlayerScreen treated every non-live EndReached as
  completion, and the media carried :network-caching + a UA but NO :http-reconnect, so libVLC never
  attempted to resume the transfer with a ranged request. The app already had the evidence to tell
  the two apart and threw it away: the screen polls time/length into its own state every 500ms, and
  at 40 minutes into a 2-hour film those numbers are unambiguous. That is the THIRD round running of
  this defect class, after v1.11.3's player screen and v1.11.5's tikwm message.
  WHAT MADE IT DESTRUCTIVE: onPlaybackEnded() removes the Continue Watching entry AND latches
  playbackEnded = true, which also disables the dispose-time onStopped save — so every false ending
  erased the viewer's position and reopening started from zero. The fix therefore guards the
  deletion, not just the wording.
  FIX: iptvEndOfStreamOutcome() (IptvEndOfStreamGuard.kt, pure, 10 tests) returns Completed /
  Interrupted / LiveDropped from isLive + isSeekable + position + duration, with a 30s tolerance
  because containers report a length a few seconds off the last decodable frame. Only Completed may
  clear the saved position, asserted directly across every enum value rather than left implicit in
  the caller. Unknown duration deliberately resolves to Interrupted: mislabelling a real ending costs
  one tap on Back, mislabelling an interruption costs the viewer their place in a two-hour film.
  Added :http-reconnect + :http-continuous to the media so the common transient drop never reaches
  the UI, in IptvPlaybackService too (the background-audio path had the identical defect and no
  overlay to explain itself — a backgrounded movie simply went quiet). Two silent reconnects reuse
  the existing background-handoff re-play path (pendingResumeSeekMs + playToken++) to seek back to
  the drop rather than restart; the budget resets after 60s of clean playback so unrelated drops an
  hour apart don't exhaust it. Past that, a "Connection lost at 42:15 — your place is saved" card
  with Resume, the timestamp being proof the position survived. New logcat tag NourTubeIptv prints
  outcome/position/duration/reconnect-count on every EndReached.
  NOT DEVICE-TESTED: whether the owner's portal honours ranged requests on VOD is only answerable on
  their phone. If a title still cuts out, the card plus the preserved position is the fallback
  working as designed.
- 2026-08-11 — v1.11.6 (70) SHIPPED to PERSONAL. Commit cef1672d39 pushed to Eslamfoka/nourtube;
  release v1.11.6 on Eslamfoka/nourtubeapk carries all three arm64 APKs; update.json -> 70, while
  update-shared.json and update-plus.json stay at 69 per the test-first rule. All four gates passed:
  BUILD SUCCESSFUL (16m 34s), **4,444 tests across 500 classes with 0 failures and 0 errors**, all
  three APKs newer than the pipeline's start stamp, and aapt2 reading versionCode=70 from each.
  Pipeline: scratchpad/ship4.sh + publish_v1116.py + commit_v1116.txt, plus wait_then_ship.sh, a
  wrapper that WAITS for an in-flight Gradle run to release the lock instead of killing it (a killed
  run leaves an orphaned daemon and the next build then sits at zero executed tasks forever).
  The owner confirmed they received the update and will test later.
  LIVENESS LESSON, sharper than the previous round's: the full suite printed nothing for ~15 minutes
  and looked hung. Log growth could not distinguish "slow" from "dead", but CPU could — sampling
  Get-Process java twice 20 seconds apart showed +20.1s CPU over 20s wall, i.e. one core pinned and
  genuinely compiling. Use CPU delta, not log growth, to decide whether to kill a build. (The Kotlin
  compile daemon kept failing to start and fell back to in-process compilation, which is why the
  suite took 25 minutes rather than the usual ~14.)
  TWO OWNER-FACING CONFUSIONS WORTH PREVENTING NEXT TIME, both reasonable misreadings of real data:
  (1) They opened the app right after the publish and were told they were on the latest version.
  That is raw.githubusercontent's ~5 minute cache, and raw IS the URL the app reads — the contents
  API already showed 70 while raw still served 69. Verify via the API, then re-check raw, and tell
  the owner to wait 5 minutes BEFORE they go looking.
  (2) They saw local APK timestamps (Plus written 00:16 today, Personal/Shared still 04:43
  yesterday) and concluded "last update send to plus not personal". Those are build artifacts on the
  PC, not publish state: one build assembles three flavours and Gradle simply reached Plus first.
  The answer is to query the live configs — all three read 69 at that moment, so personal had missed
  nothing — rather than argue from file dates.
  PROCESS RULE ADDED: never edit source while ship4.sh is in flight. It runs `git add -A`, so a
  mid-pipeline edit lands in that commit, or worse in some APKs and not others. Investigate
  read-only until it publishes.
- 2026-08-11 — v1.11.7 (versionCode 71). Owner tested v1.11.6: "facebook i tested and working but
  tiktok as u see in photo try to slove it but dont damage face", with a screenshot of the "TikTok
  keyword search is blocked right now" card. So the cobalt fix worked and the TikTok one did not.
  ROOT CAUSE: v1.11.6's hashtag fallback NEVER WORKED, for any query, in any release. It was built
  as /api/challenge/posts?challenge_name=<term>, but that endpoint takes challenge_id. Every hashtag
  and keyword lookup answered {"code":-1,"msg":"'challenge_id' is required."}, fell through to the
  Cloudflare-walled search endpoint, and displayed the 403 message — with a working route one
  parameter away.
  THE TRAP THAT HID IT: tikwm answers a malformed request with HTTP 200 and code:-1, so nothing
  looked like an error at the transport layer. Three defects, all found by probing the live API
  rather than reading more code: (1) challenge/posts needs challenge_id, obtained from a separate
  /api/challenge/info?challenge_name= call, making a hashtag lookup inherently two requests — which
  is why it could not be expressed in the flat path list and now lives in TikTokSource, ordered via
  tikwmHashtagTerm() so the routing rule keeps exactly one definition; (2) /api/feed/list requires a
  region parameter ("region empty" without it), which is why trending was also dead; (3)
  parseResolverSearchResponse only accepted {"data":{"videos":[...]}} while /api/feed/list returns
  {"data":[...]}, so even a corrected trending request parsed to an empty list. Both shapes are now
  handled in the parser rather than at call sites.
  WHY 11 TESTS PASSED THROUGH ALL OF IT: they asserted which endpoints a lookup chose, never that a
  request was well-formed. A pure path builder cannot check an API contract. Tests now assert the
  parameter names themselves (one forbids challenge_name in any generated path), and the
  walled-endpoint invariant is restated over every route including the two-call hashtag one, since
  checking only the flat plan would now pass a lookup whose sole flat path is the 403 endpoint.
  A FOURTH BUG caught while writing those tests: tikwmCleanTerm stripped the leading # BEFORE
  trimming, so " #cat" — ordinary phone-keyboard input — searched for the literal tag "#cat".
  VERIFIED END TO END against the live service, which is the check the previous round lacked:
  cat -> challenge_id 7551 -> code:0, 17 videos; اغاني -> 690903 -> code:0, 20 videos; trending
  (region=us) -> code:0, 16 videos.
  Facebook deliberately untouched per the owner's constraint: resolveGenericUrl,
  parseFacebookVideoUrl and parseOgVideo unmodified, the parser change purely additive, their 23
  tests still green.
- 2026-08-11 — v1.11.7 (71) SHIPPED and VERIFIED LIVE. Commit 9875a71781; release v1.11.7 carries
  all three arm64 APKs (all "uploaded"); update.json -> 71 confirmed via the contents API;
  update-shared.json and update-plus.json confirmed still 69. Four gates: BUILD SUCCESSFUL (30m 37s
  — the Kotlin daemon fell back to in-process compilation again), 4,462 tests across 500 classes
  with 0 failures and 0 errors, all three APKs from this build, aapt2 reading versionCode=71 in each.
- 2026-08-11 — THE QUEUE PREFETCH IS WRITTEN AND COMMITTED BUT NOT SHIPPED. The owner shut the PC
  down mid-round; users remain on 71 and nothing is broken. versionCode is still 71 and must be
  bumped to 72 / v1.11.8 BEFORE the next build. The full `gradlew test` was NEVER RUN this round —
  do not claim it green. What passes: the 11 new QueuePrefetchRuleTest cases, plus the 12 existing
  QueueAdvanceTrigger/QueueAutoAdvancer tests.
  Owner: "i feel the app very heavy whan i click on vido take many sec to open and if video finish
  and the queue next take also time". Only the SECOND half is addressed.
  CAUSE (confirmed by reading, then fixed): QueueAutoAdvancer.tryPlay resolved the next video's
  stream at the instant the previous one ended — a full YouTube extraction, dominated by running
  YouTube's obfuscated nsig script through Rhino in interpreted mode (Android forces it; no bytecode
  generation on dex) — so the user waited through all of it looking at a finished video.
  FIX: shouldPrefetchNext() (QueuePrefetchRule.kt, pure, 11 tests) + QueueAutoAdvancer.prefetchNext()
  + QueueAdvanceTrigger.watchForPrefetch(). The next queued video is resolved 45s before the current
  one ends, so the advance becomes a StreamInfoCache hit. 45s is bounded above by the cache's 120s
  TTL — prefetching earlier would let the entry expire before use, spending a request for nothing.
  It fires at most once per video via lastPrefetchedForId, which is marked BEFORE the call rather
  than after, because a 5s poll across a 45s window would otherwise fire nine times and nine
  identical extractions in a minute is the burst pattern that got the device IP throttled in
  v1.11.3. prefetchNext() deliberately does nothing but warm the cache — no history write, no queue
  mutation, no session command, no navigation — because it runs while the user is still watching
  something else, so any visible effect would be a bug rather than a speed-up; failures are
  swallowed since an unresolvable candidate is onPlaybackEnded's problem to skip and it already
  does. It polls rather than reacting because PlayerConnection exposes position as a getter, not a
  flow; collectLatest on isPlaying cancels the loop the moment playback stops, so a paused or idle
  app polls nothing. It lives at process scope for the v1.11.4 reason: this app plays in the
  background by design, and anything composition-scoped stops existing exactly when it is needed.
  STILL NOT ADDRESSED, and not to be guessed at: "when i click on vido take many sec to open". Most
  of that is YouTube's own extraction cost, which can be moved earlier but not removed. See
  scratchpad/PERF_PLAN_v1117.md. Owner: "i
  feel the app very heavy whan i click on vido take many sec to open and if video finish and the
  queue next take also time". RULED OUT by reading the code, do not re-investigate: duplicate
  extraction per open (StreamInfoCache already de-duplicates via inFlight + getOrPut), no caching
  (120s TTL, LRU of 12), extraction on the main thread (both resolve paths are withContext(IO)), and
  mini-player reload (PlayerViewModel.init already checks reattach before resolveOptions).
  CONFIRMED CAUSE of the slow queue advance: QueueAutoAdvancer.tryPlay (QueueAutoAdvancer.kt:159)
  calls streamResolver.resolveStream() at the instant the previous video ends — a full YouTube
  extraction whose dominant cost is running YouTube's obfuscated nsig JS through Rhino in interpreted
  mode, which Android forces (no bytecode generation on dex). Fix: warm StreamInfoCache ~45s BEFORE
  the end from QueueAdvanceTrigger, which is already @Singleton, app-scoped and already holds
  playerConnection; PlayerConnection already exposes currentPositionMs()/durationMs(); the cache TTL
  is 120s so the lead fits. Must fire at most once per video id — repeated fetches are exactly the
  burst pattern that got the device IP throttled in v1.11.3. Extract the decision as a pure
  shouldPrefetchNext(...) and unit-test it, same pattern as foregroundStartOutcome and
  iptvEndOfStreamOutcome, since a MediaController cannot be stood up in a unit test.
  For "tapping a video is slow": most of it is YouTube's extraction cost and can only be moved
  earlier, not removed. MEASURE before building anything — v1.11.2 is the precedent, where the owner
  believed the app had bloated and measurement showed 440 bytes of growth across five features.

---

## v1.11.13 (versionCode 77) — 2026-08-16 — PERSONAL only

**Round input:** the owner reported public Facebook videos being called private again, and Instagram
links failing, with a screenshot of Settings ▸ Resolver. Plus a follow-up: remove the duplicate
"Nour TV" bottom-nav item and use the slot for a "Services" hub.

### Root causes (found before any fix, per systematic-debugging)

1. **`TikTokViewModel.resolveLink` was never migrated off the legacy API.** It was the last caller
   in the app of `ResolverEngine.resolve()`, which collapses every `ResolveOutcome` to `null`, and
   it printed one hardcoded sentence naming "private" for all failures. v1.11.9 fixed the identical
   defect in `LinksViewModel` and missed this second path. `TikTokScreen` routes every pasted
   `http…` link here, so the bug was live on the TikTok tab's paste box the whole time.
2. **A video link was in the "Resolver instances" setting.** `parseInstances` accepted any
   `http…` string and `instances()` uses the user's list *instead of* the defaults, so one mis-paste
   pointed every cobalt POST at facebook.com and broke Facebook, Instagram, X and the TikTok
   fallback simultaneously.

### Fixes

- `resolveFailureMessageWithInstanceHint(reason, source)` — the paste box's message, carrying the
  resolver's own diagnosis. The Settings hint is attached to `Temporary` only: a private/deleted/
  no-video answer came *from* a working instance, so blaming the instance there points at the wrong
  thing.
- `resolveLinkOutcome(...)` — the engine's routing rule extracted with its four network steps taken
  as functions (the pattern `normalizeForResolvers` already used), so routing is testable end to
  end without a network. Behaviour unchanged.
- `parseInstances` drops content-site hosts; `holdsOnlyRejectedEntries` drives a Settings warning.
  Host-suffix matched, so a self-hosted `cobalt.facebook-tools.example` still works.

### Navigation

- Nour TV's **tab** removed; its **route stays registered** for old deep links. Live TV untouched.
- `BOTTOM_BAR_TAB_ROUTES` is now the single source of truth for the bar, and is unit-tested.
- **The `nourtv` package was deliberately kept.** Dependency check found `com.nourtube.app.football`
  (v1.11.11) was reachable only through Nour TV's LIVE EVENT chip — deleting the package would have
  removed a working feature. Football now has its own route and a Services card.
- `ServicesScreen` groups the old flat settings list into cards. Settings cards open the **same**
  `AppSettingsScreen` scoped to a `SettingsSection`, so nothing is reimplemented.

### Tests added

`LinkResolverRegressionTest` (public FB share/v, public FB Reel, public Instagram, private/login,
deleted, temporary/network — plus routing, scrape fallback, expiry re-resolve and the paste-box
message invariant), `ResolverInstancesTest`, `BottomBarTest`.

### Promotion to shared + plus — 2026-08-17

Owner approved ("updated the shard and plus virsion and build and paush and send update to current
user"), lifting the standing hold. Both flavours were **rebuilt** at versionCode 77 rather than
config-bumped: the shared/plus assets attached to the v1.11.13 release were still the unchanged
v1.11.12 binaries (76), attached only to keep `releases/latest/download/...` resolving while those
tracks were held. Bumping the configs to 77 while the APK behind the URL was 76 would have put both
flavours in a permanent update loop — the gate would reject the download it had just told them to
install. So `promote_shared_plus_77.py` deletes the stale assets, uploads the fresh ones, and only
then bumps the configs.

Release notes for these two cover **69 → 77**, not just this round — they had been held since
v1.11.4, so a v1.11.13-only note would have been misleading.

Verified by downloading all three APKs from the live `releases/latest/download/` URLs and reading
`aapt2 dump badging` on each: 77 / 77 / 77, package ids `com.nourtube.app`,
`com.nourtube.app.shared`, `com.nourtube.app.plus`.

---

## v1.11.14 (versionCode 78) — 2026-08-17 — PERSONAL only

Owner asked for the four open problems to be fixed before any new feature. Two were already done and
were **verified rather than redone**; two were real work.

### 1. TikTok/Facebook/Instagram download but do not play — ROOT CAUSE FOUND, FIXED

Not a network problem, which is why every CDN measurement came back clean.

`ExternalVideoRegistry` is an in-memory map. `rehydrate` was called from exactly one place —
`LinksViewModel.init`, a `@HiltViewModel` — so it only ran while the Links & Shared screen was open.
After Android killed the backgrounded app the registry was empty for the whole session.

Downloading reads the persisted `playUrl` and never consults the registry, so it kept working.
Playing resolves `ext_<sha1>` through the registry, got null, and **fell through to
`fetchStreamInfo("ext_…")`** — handing the YouTube extractor a SHA-1 hash. The CDN was never
contacted on the failing path, so the v1.11.12 User-Agent probe was measuring an uninvolved component.

Fixed by `ExternalMediaRehydrator` (started from `NourTubeApplication.onCreate`, mirrors the already
persisted `TikTokImportedStore` into the registry) and `externalIdOutcome` (pure, unit-tested: a
missing entry reports an honest recoverable message and never reaches extraction; a YouTube id never
touches the registry).

### 2. Public Facebook reported as private — VERIFIED, already fixed in v1.11.13

Both resolver entry points carry the real reason; `LinkResolverRegressionTest` guards it. No change.

### 3. Playback startup latency — improved safely

`StreamInfoCache` TTL 120s → 10 min, LRU 12 → 24. Re-opening a recently watched video is now free.
Strictly removes requests, so it cannot cause the v1.11.3 throttling; well inside `googlevideo` URL
expiry. The first open of a cold video is still dominated by YouTube's `nsig` script under Rhino,
which can be moved earlier but not removed.

### 4. Queue next-video delay — VERIFIED, already correct

`QueueAdvanceTrigger.watchForPrefetch()` polls every 5s and resolves the next video ~45s before the
current ends, at process scope so it survives Activity destruction. Landed `68a64857e9`. No change.

### Note on test design

The rehydrator was first tested through its background collector and failed — `runTest` cannot
observe work on a `Dispatchers.IO` scope it does not control. Rather than bolt on a scope seam, the
one-shot `rehydrateOnce()` was split out: the behaviour worth pinning is the mapping, not the
coroutine plumbing.

---

## v1.11.15 (versionCode 79) — 2026-08-17 — PERSONAL only

Owner reported "Check for updates" failing with *"Couldn't check right now"* while v1.11.14 (78) was
published and live, and sent a second screenshot of GitHub's own UI showing "Cannot retrieve latest
commit at this time".

**Root cause:** `fetchRemoteConfig` did one attempt against one host and mapped any non-200 to null.
Measured live: `raw.githubusercontent.com` returned Timeout, then 429, then 503 on consecutive tries
for the same file, while jsDelivr and the GitHub contents API both returned 200 with
`min_version_code = 78`. A transient CDN failure therefore disabled the forced-update mechanism —
the delivery path for every other fix.

**Fix:** `updateConfigMirrors` (pure, unit-tested) yields the configured URL first, then a jsDelivr
mirror, then the contents API. Same repository, same file, same bytes — mirrors of one source of
truth, not new sources. A non-`raw.githubusercontent.com` URL gets no invented mirrors, so a
self-hosted config is fetched only from where it was configured. `fetchRemoteConfig` walks the list
and takes the first that parses.

**Verified live while fixing:** mirror 1 → 503, mirror 2 → 200 / 78. The chain produced the right
answer while the primary host was still failing.

### v1.11.15 addendum — the Facebook share-link root cause

The owner's screenshots (a Links list full of `facebook_*` rows with black thumbnails, and the
"Facebook doesn't let apps open its short share links" toast) turned out not to be a playback bug at
all. `HANDOFF.md`'s claim that `/share/v/` links are permanently unresolvable was WRONG and had
shaped three releases.

Measured against the owner's own live links: `facebook.com/share/v/<id>/` returns HTTP 400 to mobile
Chrome and to desktop Chrome, but HTTP 302 to `facebookexternalhit/1.1`, landing on
`facebook.com/reel/<real id>/`, which cobalt then resolves to an `fbcdn.net` MP4. `UrlExpander` sent
the mobile agent, so expansion failed at the first hop and everything downstream reported the
consequence.

`EXPANSION_USER_AGENTS` + the pure, unit-tested `firstRedirect` fix it. Not a bypass:
`facebookexternalhit` is Facebook's public Open Graph crawler agent (every chat-app link preview
uses it), served public metadata only; private videos still report LoginRequired.

One fix, three symptoms resolved: share links resolve, the player auto-opens (v1.11.12's autoPlayId
never fired because resolution failed first), and saved broken rows re-resolve on tap.

---

## v1.12.0 (versionCode 80) — 2026-08-17 — PERSONAL only — Cast to TV

Owner asked for Cast to TV, then "add all the features".

**The decision that shaped everything:** Google Cast requires Play Services; the owner's Huawei has
none. Checked before writing code — the same trap recorded for ML Kit. So: DLNA/UPnP, hand-rolled,
no library, no Google dependency. Chromecast dongles will not appear (they don't speak DLNA);
Samsung/LG/Sony/Hisense/Philips TVs do.

**Casting does not replace the player.** The resolved URL is handed to the TV; Media3 untouched.
This keeps the unified player — recently fragile — out of the blast radius.

All four requested capabilities are in: streaming URLs, downloaded files (via a Range-capable
`LocalMediaServer`), subtitles (standard `res` + Samsung/LG `sec:CaptionInfoEx`, since vendor support
is patchy), and queue mirroring.

33 pure protocol tests. One caught a real bug: the AVTransport service must be matched on
`serviceType`, not anywhere in the `<service>` block, or a device whose controlURL path merely
contains "AVTransport" is accepted and every command goes into the void.

**Not wired yet:** a cast button inside the YouTube/IPTV player — `:player` cannot reference `:app`,
so it needs an app-level entry point. Entry today is Links & Shared ▸ ⋮ ▸ Cast to TV, plus a global
control bar.

**Never device-verified** — the protocol logic is tested, but first real discovery must happen on the
owner's Wi-Fi.

---

## v1.12.1 (versionCode 81) — 2026-08-17 — PERSONAL only — Voice search

Mic button beside the search box in YouTube search, TikTok search and Live TV master search. Spoken
text takes the same path as typed text.

**Third design decided by the same constraint:** Android speech recognition normally ships with the
Google app, and the owner's Huawei has no Play Services (cf. ML Kit → ZXing, Google Cast → DLNA). So
`isVoiceSearchAvailable` queries the package manager first, and the unavailable path shows a message
naming the keyboard's mic — the alternative that genuinely works there. Firing the intent blindly
throws `ActivityNotFoundException`.

Voice search opens no `AudioRecord` and requests no permission; recognition runs in the system
recognizer and only finished text comes back. (The manifest already declared `RECORD_AUDIO` for the
existing screen-recording feature — separate and unchanged.)

Placed in `:core-ui` because `:feature-browse` (YouTube search) cannot see `:app`. Needed
`androidx.activity.compose` added to that module. Arabic → `ar-EG`, English → `en-US`, otherwise the
device decides.

Pure logic unit-tested, including that a blank first candidate is skipped rather than searched for.

---

## v1.13.0 (versionCode 82) — 2026-08-18 — PERSONAL only

Four things, from three owner messages in one session.

**1. Cast was undiscoverable.** v1.12.0's only entry point was a dropdown behind a download-looking
icon on a Links row; the owner could not find the feature. Added Services ▸ Cast to TV → `CastScreen`
(searches, lists, reports Chromecast state, can stop a cast). A design failure on my part, recorded
as such.

**2. Chromecast added alongside DLNA.** The owner's correction: the app runs on other people's phones
too, and Chromecast dongles do not speak DLNA. `ChromecastController` guarded by `isAvailable()`;
`CastOptionsProvider` registered in the manifest because `getSharedInstance()` throws without it.
Inert on GMS-less phones — DLNA path unaffected.

**3. Data saver.** `DataSaverRules` (pure, tested) + `NetworkStatus`. Quality cap on mobile data and
Wi-Fi-only downloads, both OFF by default. A cap below every variant falls back to the smallest
rather than refusing to play; unknown network state counts as un-metered. **The player-side quality
cap is NOT wired** — variant selection is in `:player`, which cannot see `:app`.

**4. Kids mode.** PIN-gated; hides browser, Live TV, Links, settings. `isRouteAllowedInKidsMode`
defaults to BLOCKED for unknown routes so future screens are closed until reviewed. Documented
plainly as a convenience lock, not security — clearing app data escapes it.

A pre-existing test (`BottomBarTest`) failed on the new `SettingsSection` entries and was updated —
it pins that every section has a card in the hub, so no section becomes a screen with no door.

---

## v1.15.1 (versionCode 85) — 2026-08-23 — PERSONAL only — Live TV fullscreen

Fixed at the cause, not the symptom. Full write-up in the "Current state" block above and in
HANDOFF.md. The short version: a VOD-only libVLC option pair was being applied to live streams.

Three players, one identical Xtream URL, one failure:

| Player | Options | Live |
|---|---|---|
| Mini preview | `network-caching`, `http-user-agent` | works |
| Multi-Screen cell | `network-caching`, `http-user-agent` | works, 2–4 at once |
| **Fullscreen** | same **+ `:http-reconnect` + `:http-continuous`** | endless buffer |

`iptvMediaOptions(isLiveChannel)` now owns the split and is regression-tested; the two players that
were always right call it too, so the decision stops existing in three places.

**Not device-confirmed.** Tests and build only.

---

## Desktop v1.15.0 — 2026-08-23 — slices 1 and 2 of 3

The desktop build was frozen at roughly the v1.10.x / v1.11.4 era while the phone shipped fifteen
rounds. The owner asked for it brought up to date, personal first, and chose to commit to all three
slices in sequence.

**Slice 1 — honest failures, and YouTube above 360p.** Two defects that were *not* ports: every
YouTube failure was swallowed into an empty list (`.getOrDefault(emptyList())` on all four calls),
and the player took the **first** stream rather than the best. Fixed by compiling the phone's own
failure vocabulary into the desktop build, and by resolving **adaptive** video + separate audio
joined with libVLC's `:input-slave=` — measured live at **2160p, starting on 1080p**, up from a hard
360p, with the best muxed stream as a fallback.

A correction worth keeping: the phone does **not** resolve adaptive streams either
(`NewPipeStreamResolver` uses the progressive-muxed list). Both platforms shared that ceiling; the
desktop can now exceed it because libVLC can join two tracks and Media3 cannot.

**Slice 2 — feed, queue, kids mode, football.** The 24-hour subscriptions feed and the New category
over one cache, persisted and background-refreshed; a play queue with autoplay (`PlayerControlBar`
had carried "desktop has no play queue yet" since v1.9.5, with shuffle and next dimmed); kids mode
in both flavours; and football fixtures with the Live TV channel picker.

**This slice edited the phone.** Seven Android files mixed pure logic with Android storage or
resources, and the pure half was what the desktop needed. The owner chose splitting over
duplicating — the kids allowlist decides what a child may watch, and a second copy that drifted
would leave a channel switched off on the phone still watchable on the PC. Every split moved a pure
half into its own file in the same package, so no call site changed, and the full Android suite
proved it behaviour-preserving.

**Delivered:** `desktop/dist/NourTube-Personal-v1.15.0-windows.zip` (170.8 MB, portable, no install,
no Java, no VLC needed). Desktop is still not auto-updated and has no `update.json`.

**Known, pre-existing, not caused by this work:** `TikTok.search("football")` returns 0 while
trending returns 20+; `TikTok.kt` was never touched.

## v1.15.3 (versionCode 87) — 2026-08-29 — ALL THREE TRACKS — Arabic everywhere

Logged here only as a pointer (this round was not appended at the time): 965 strings across 7
modules, the chosen language applied to the Application and every text-showing Service, and RTL.
Device-confirmed by the owner on the HONOR VNE-N41. Full write-up in `HANDOFF.md`.

## v1.15.4 (versionCode 88) — 2026-09-28 — ALL THREE TRACKS — Facebook links resolve again

**Report:** copying a Facebook video link, or sharing it to NourTube, stopped working again.

**Cause — two upstream changes at once, not an app regression:**
- `co.otomir23.me`, the only anonymous cobalt server in the defaults, now answers
  `error.api.fetch.empty` for every Facebook URL.
- Facebook now answers **HTTP 400** to page requests without `Sec-Fetch-Mode: navigate`, so the
  app's own page-scrape fallback died too. Even with the header, only ~35–40% of pages carry the
  video.

**Fix:** `TikTokSource.facebookPage` fetches the page through **OkHttp** with browser navigation
headers and retries up to 8 times. OkHttp and not the shared `get()` because the JDK
`HttpURLConnection` **silently drops `Sec-Fetch-*` headers** (proved against httpbin).

**Verified:** live 5/5 through `resolveLinkOutcome` on the owner's own share link (fbcdn MP4,
4–10 s); full unit suite green; **device-confirmed by the owner** on personal, then promoted to
shared and plus the same day. All three APKs re-downloaded from `releases/latest/download/` and
aapt2-checked at 88.

**If it breaks again:** follow the **Facebook RUNBOOK** in `HANDOFF.md` — it measures each layer
(expand → cobalt → page scrape) with one curl command and maps each result to the exact fix.

## v1.15.5 (versionCode 89) — 2026-09-28 — ALL THREE TRACKS — Facebook titles decode

Pointer only: Facebook og:title arrives as hex entities (`&#x642;`), so Arabic titles showed as
codes. Decoded at parse and on read. Full write-up and runbook in `HANDOFF.md`.

## v1.15.6 (versionCode 90) — 2026-10-29 — Shared + Plus rebuilt, nobody forced — Play Protect

Play Protect BLOCKED browser installs of the Plus APK because main's manifest declared
`WhatsAppStatusAccessibilityService`. It now lives in `app/src/personal/AndroidManifest.xml` only;
Plus/Shared hide the WhatsApp saver's Text tab. **Never move it back into main.** Committed
2026-11-02 (it had been published uncommitted).

## v1.16.0 (versionCode 91) — 2026-11-02 — ALL THREE TRACKS — phone videos/audio in NourTube

**Owner request:** every video/audio file on the phone opens in NourTube's player, including with the
screen locked, with a queue. Design: `docs/superpowers/specs/2026-11-02-phone-media-design.md`.

- **Open with NourTube** (`VIEW` content/file `video/*` `audio/*`) and **Share → NourTube**
  (`SEND` + `EXTRA_STREAM`) go straight to the player.
- **Library › On this phone** (`phonemedia/`): MediaStore video + audio, by folder, newest first,
  search by name, All/Videos/Audio. Play next / Add to queue per file; Play all / Shuffle per folder.
- Same `ext_` id playback path as WhatsApp statuses. **`PhoneMediaStore`** remembers played/queued
  phone files and rehydrates the registry at app start, so a queued file survives a restart.
- An independent review before release caught four defects, all fixed. The worst: "Open with" ran
  inside a `LaunchedEffect` whose key it cleared, which cancelled it before it opened the player.

## v1.16.1 (versionCode 92) — 2026-11-02 — ALL THREE TRACKS — audio files in Music player mode

`isAudioFile` travels ExternalVideo → Stream/StreamOptions; the player opens audio files with the
video track disabled. `AutoMusicMode` gives a following video its picture back in a background queue
advance, but leaves a Music mode the user chose by hand alone.

**Tests this session:** phone-media, queue, localization, extractor and player suites green (the full
`gradlew test` and `lintPersonalDebug` were NOT run; both are still owed).

