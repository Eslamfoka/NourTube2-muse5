# IPTV — Phase 1: Live TV tab (Xtream + libVLC)

**Date:** 2026-07-17
**Status:** Approved (design) — ready for implementation planning
**Author:** Eslam + Claude

---

## 1. Overview

Add a first-class **Live TV** experience to NourTube, modeled on the reference app
`E:\cloud\nova` (a full Xtream/Stalker/M3U IPTV player). This spec covers **Phase 1 only**:
a new bottom-nav "Live TV" tab that logs into an **Xtream Codes** portal, lists live
categories and channels, and plays a selected channel in a **dedicated libVLC-based
player** that reliably handles IPTV streams (raw MPEG-TS, RTMP, exotic codecs) from day one.

Full nova parity is the long-term program; it is decomposed into phases (§3). Each later
phase gets its own spec → plan → build cycle.

## 2. Background — what "nova" is (study result)

`nova new.apk` is an R8-hardened but semi-legible Android app. Extracted findings:

- **Login modes:** Xtream Codes (`player_api.php`), **M3U** (URL/file playlist,
  `M3UActivity`/`M3UModel`), **Stalker/Ministra portal** (MAC + token, many `Stalker*` POJOs).
- **Content:** Live TV, **Movies/VOD** (`get_vod_*`), **Series** (`get_series_*`).
- **EPG:** `xmltv.php`, `get_short_epg`, `get_simple_data_table` (heavy usage).
- **Extras:** catch-up, **parental PIN**, favourites, recently-watched.
- **Player:** **ijkplayer** (`libijkplayer.so`/`libijkffmpeg.so`) + RTMP — FFmpeg-based, which is
  why nova plays IPTV streams ExoPlayer would choke on.
- **VPN:** bundled OpenVPN — NourTube already has this.

NourTube's existing (untracked) `iptv/` package covers only the **Xtream + Live TV logic**
(no UI, no player, no VOD/Series/EPG). Phase 1 turns that slice into a working, reliable tab.

**Decision on the engine:** the literal `ijkplayer` library is archived (2021), lacks a clean
maintained Maven artifact, and has Android 15 / 16 KB-page risk. Reusing nova's compiled `.so`
files is out (lifting proprietary binaries). We use **libVLC** (`org.videolan.android:libvlc-all`)
— FFmpeg under the hood, plays what nova plays, actively maintained, clean Maven artifact,
no NDK builds. Trade-off accepted: a **dedicated IPTV player screen** separate from NourTube's
Media3/ExoPlayer `PlayerScreen`.

## 3. Full-parity phase roadmap (context, not Phase 1 scope)

| Phase | Ships | Notes |
|---|---|---|
| **1 (this spec)** | Live TV tab: Xtream login → categories → channels → libVLC player | Engine in from day one |
| 2 | Movies (VOD) + Series (seasons/episodes) via Xtream | Reuses the tab shell + player |
| 3 | EPG (now/next + guide) | `get_short_epg` / `xmltv.php` |
| 4 | M3U + Stalker login modes | Slot in behind `IptvSource` |
| 5 | Player hardening / IPTV-native features | zap history, background/PiP if wanted |
| 6 | Favourites, recently-watched, parental PIN, catch-up | |

The `IptvSource` seam (§4) and the separate player exist so Phases 2–6 add code without
rewriting Phase 1.

## 4. Architecture

A single interface decouples the UI/ViewModel from the portal protocol, so Phase 4's M3U and
Stalker implementations drop in without touching the screens:

```kotlin
interface IptvSource {
    suspend fun login(): Boolean
    suspend fun liveCategories(): List<IptvCategory>
    suspend fun liveStreams(categoryId: String?): List<IptvChannel>
    fun liveStreamUrl(channel: IptvChannel): String
}

class XtreamIptvSource(
    private val credentials: IptvCredentials,
    private val api: XtreamApi,
) : IptvSource   // wraps the existing XtreamApi + IptvModels pure helpers
```

**Reused unchanged:**
- `IptvModels.kt` — pure parsers + URL builders (parser discipline matches `parseVpnServers`).
- `XtreamApi.kt` — `HttpURLConnection` client on `Dispatchers.IO`.
- `IptvCredentialStore.kt` — DataStore persistence.

**Reworked:**
- `IptvViewModel.kt` — **remove** the `ExternalVideoRegistry` play path (that routed channels
  into the ExoPlayer `PlayerScreen`). Instead expose the channel's stream URL + title for
  navigation to the new libVLC route. Login/logout/category/channel-list logic is kept.
- `IptvModels.xtreamLiveStreamUrl` — **change the default extension from `.m3u8` to `.ts`**, the
  native Xtream live transport libVLC handles best (some portals don't expose the `.m3u8` wrapper
  at all).

## 5. Components (new, in `:app`'s `com.nourtube.app.iptv` package)

### 5.1 `IptvScreen` (Compose) — the tab
- **Logged-out:** form fields (server URL, username, password) → **Login** button;
  loading indicator; inline error text (from `IptvViewModel.loginError`).
- **Logged-in:** horizontal **category chips** (from `categories`, `selectedCategoryId`) +
  a **channel list** (`LazyColumn`) of rows showing the channel logo (Coil 3, already a
  dependency) and name; tap → navigate to player. A **logout** action clears credentials.
- Loading/empty/error states for category and channel loads.

### 5.2 `IptvPlayerScreen` (Compose + libVLC) — dedicated player
- Hosts libVLC via `AndroidView { VLCVideoLayout(...) }`; a `MediaPlayer` attached to it.
- Receives the channel **`streamId` + title** as nav arguments; a small player ViewModel
  rebuilds the `.ts` stream URL from the persisted credentials
  (`xtreamLiveStreamUrl(creds, streamId)`). See §6 for why the URL is not passed directly.
- Playback media options include `:http-user-agent` (some portals gate on a media-player UA;
  mirrors `XtreamApi`'s `IPTVSmartersPro` UA).
- **Controls:** back, title, play/pause, **aspect-ratio** cycle, **audio-track** and
  **subtitle-track** selection menus, buffering spinner.
- **Error overlay + Retry:** on `MediaPlayer.Event.EncounteredError` (or a connect timeout),
  show an overlay with the channel name and a Retry button — never a silent black screen.
  (Even libVLC cannot play an offline/dead channel; this is expected and must be handled.)
- **Fullscreen/landscape:** reuse the existing Activity-level approach
  (`applyPlayerFullscreen` pattern in `NourTubeApp.kt`) so the IPTV player can go edge-to-edge
  landscape like the main player.

### 5.3 libVLC wiring
- Add `org.videolan.android:libvlc-all` (latest stable 3.x) to `gradle/libs.versions.toml`
  and `:app`.
- Provide a single `LibVLC` instance via a Hilt module (`@Singleton`), created with sensible
  args (network-caching for live, hardware decoding on).
- `MediaPlayer` is created and **released per player-screen lifecycle** (Compose
  `DisposableEffect`) to avoid native leaks; the shared `LibVLC` outlives individual players.
- Per-install size is fine: the app already **splits the APK per ABI** (each install carries
  one architecture's `.so` set).

## 6. Navigation

- New tab route `ROUTE_IPTV = "iptv"` + a 6th `NavigationBarItem` labelled **"Live TV"**
  (`Icons.Filled.LiveTv`). Accepted trade-off: the bottom bar goes from 5 to 6 items.
- New player route `ROUTE_IPTV_PLAYER = "iptvPlayer/{streamId}/{title}"`. **The stream URL is
  not passed as a nav arg** — a full URL in a path segment (with `://`, `?`, `&`, encoded `/`)
  is fragile in Navigation Compose. Instead pass the path-safe numeric `streamId` and the
  URL-encoded `title` (a plain string, encodes cleanly), and have the player ViewModel rebuild
  the `.ts` URL from the persisted credentials.
- Both routes are added to `:app`'s existing `NavHost` in `NourTubeApp.kt`. The `:player`
  (Media3/ExoPlayer) module is **not** touched.
- The IPTV tab is **not** in `TAB_ROUTES` unless we want the app top bar over it; Phase 1 gives
  the IPTV screen its own in-screen top area (like `BrowserScreen`), so it stays out of
  `TAB_ROUTES` and shows no app-level top bar. (Confirm during implementation against how
  Browser does it.)

## 7. Data flow

1. User enters server/username/password → `IptvViewModel.login(...)`.
2. `XtreamIptvSource.login()` hits `player_api.php`; `parseXtreamAuthSuccess` decides success.
3. On success: persist via `IptvCredentialStore`; the credentials flow re-emits and the VM
   auto-loads categories, selects the first, and loads its channels.
4. User taps a channel → `liveStreamUrl(channel)` (**`.ts`**) → navigate to `IptvPlayerScreen`
   with the URL + title → libVLC plays.

## 8. Error handling

- **Login:** inline message (already implemented) for wrong URL/credentials/down portal.
- **List loads:** replace the current silent `emptyList()` fallback with an explicit
  `Loading / Content / Empty / Error(retry)` UI state in the ViewModel so a failed
  category/channel fetch is visible and retryable.
- **Playback:** libVLC error → overlay + Retry (§5.2), never a black screen.

## 9. Dependencies & build

- Add `libvlc-all` to the version catalog + `:app` `implementation`.
- Reuse: Coil 3 (`coil-compose`) for logos, DataStore, Hilt — all already present.
- No new module in Phase 1 (libVLC lives in `:app`; extract to `:iptv` later if warranted).
- Verify per-ABI split still produces reasonable install sizes with libVLC's native libs.

## 10. Testing (TDD)

Test-first for all pure/logic code (JVM unit tests in
`app/src/test/kotlin/com/nourtube/app/iptv/`, using the existing junit + coroutines-test +
turbine stack):

- `IptvModels`: `parseXtreamAuthSuccess`, `parseXtreamCategories`, `parseXtreamLiveStreams`,
  `normalizeIptvServerUrl`, `xtreamApiUrl`, and **`xtreamLiveStreamUrl` now defaulting to `.ts`**.
- `XtreamIptvSource`: mapping/login logic against a fake/substituted `XtreamApi`.
- `IptvViewModel`: login success/failure, category auto-load, channel load, logout, and the
  new list error-state transitions (turbine on the StateFlows).

The libVLC `IptvPlayerScreen` is **not** unit-tested (native player); it is verified by running
against a **real Xtream account** — playback, aspect/track controls, and the error overlay on a
dead channel. A working test account is required for that verification step.

## 11. Risks & open notes

- **Playback verification needs a real account.** Reliability is the headline goal; we can only
  prove it against live portals. Flag if no account is available.
- **libVLC API surface** (3.x `MediaPlayer`/`Media`/`VLCVideoLayout`) — confirm exact classes and
  track-selection API during implementation; version-pin once chosen.
- **`.ts` default** may not suit a portal that only serves HLS; the extension is a parameter, so a
  fallback path can be added later if a portal needs `.m3u8`.
- **Top bar / insets** interplay for the new tab — confirm against `BrowserScreen`'s handling.

## 12. Definition of done (Phase 1)

- Live TV tab reachable from a 6th bottom-nav item.
- Xtream login persists and survives app restart; logout clears it.
- Categories + channels list with logos, with visible loading/empty/error/retry states.
- Tapping a channel plays it in the libVLC player with working play/pause, aspect, and
  audio/subtitle track controls, and a Retry overlay on failure.
- Unit tests green for all pure logic and the ViewModel.
- Manual playback verified against a real Xtream account.
