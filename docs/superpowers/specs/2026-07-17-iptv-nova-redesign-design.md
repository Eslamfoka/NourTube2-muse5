# IPTV Nova-Style Redesign ("Red Edition") — Design Spec

Date: 2026-07-17
Status: Approved by user (in-chat, with 7 reference screenshots of the Nova IPTV app)
Scope: IPTV section of NourTube only. The YouTube side of the app is untouched.

## 1. Goal

Rebuild the IPTV UI to match the Nova app screenshots the user provided (home
dashboard, two-pane category browser, series detail, episode list, player), but
with a **red/dark gradient theme** and **NourTube branding** instead of Nova's
purple/blue + Nova logo. Add the missing features Nova has (continue watching,
recently added, channels history, master search, cast tab, part download,
±10s/speed player controls, EPG list, multi-screen, catch-up entry) and fix the
live-channel screen-record black-video bug.

All existing IPTV backend code (XtreamApi, parsers, IptvSource, favorites,
parental lock, download manager/worker, catch-up URL builder, ViewModels where
reusable) is REUSED. This is a UI-layer rebuild + feature additions, not a
backend rewrite.

## 2. Theme & branding

- Dark theme. Background: vertical/diagonal gradient near-black `#0B0B0F` →
  deep crimson `#3A0A12`. Accent / selected states / primary buttons: NourTube
  red `#E50914` (gradient to `#B00610` where Nova uses its purple gradient).
- White text throughout; secondary text white @ 70%.
- Cards/buttons: translucent white (8–12% alpha) rounded rectangles, matching
  Nova's frosted look. Corner radius consistent with current MovieCard (12dp).
- Selected category row: solid red highlight (Nova used solid purple).
- NourTube logo: red N+Y launcher mark + "NourTube" wordmark wherever Nova's
  logo appears (home top bar, sidebar header).
- Implementation: a single `IptvTheme` wrapper (MaterialTheme override +
  gradient background composable) applied at the IPTV nav-graph root so every
  IPTV screen inherits it. No hardcoded colors in leaf composables.

## 3. Screens

### 3.1 IPTV Home (replaces current TabRow screen as the Live TV tab's landing)
- Top bar: NourTube logo, live clock + date (updates each minute), "Master
  Search" button, settings icon (opens logout/account actions; replaces the old
  shared-header logout), overflow for parental lock PIN dialog entry.
- 3 big cards: LIVE TV, MOVIES, SERIES — icon + label + "Last updated: X ago"
  + per-card refresh button. "Last updated" = time the section's list was last
  fetched (persisted timestamp per section).
- 3 small buttons: LIVE WITH EPG, MULTI-SCREEN, CATCH UP.
- Footer: "Expiration: <date>" (from Xtream `user_info.exp_date`, parsed at
  login and persisted with credentials; "N/A" if absent) and
  "Logged in: <username>".
- Portrait: cards stack (Live full-width, Movies/Series half-width row, small
  buttons wrap). Landscape: matches screenshot layout.

### 3.2 Category browser (Live / Movies / Series — screenshots 5–7)
Two-pane layout:
- LEFT sidebar (solid black): back arrow + NourTube logo + close (X → back to
  IPTV home); "Search in categories" field (filters the category list AND, when
  a category is open, the grid); then rows with name + count:
  - Live: ALL, FAVOURITES, CHANNELS HISTORY, then portal categories.
  - Movies/Series: ALL, FAVOURITES, CONTINUE WATCHING, RECENTLY ADDED, then
    portal categories.
  - Selected row = red highlight. Counts = number of items in that bucket.
- RIGHT pane (gradient): header with current category name, search icon
  (expands an in-grid filter field), overflow; content grid:
  - Live: rounded tiles, channel logo centered, name bar at bottom (5 columns
    landscape / 3 portrait).
  - Movies/Series: poster cards with name bar (5 columns landscape / 3
    portrait).
- Portrait adaptation: sidebar and grid stay side-by-side only in landscape;
  in portrait the sidebar is a full-screen first step → tapping a category
  opens the grid full-screen (back returns to the category list). This keeps
  the photo's structure without cramming two panes onto a narrow phone.
- Special buckets:
  - CHANNELS HISTORY (live): last 30 played channels, most recent first
    (DataStore, reuses favorites store JSON pattern).
  - CONTINUE WATCHING (movies/series): items with saved position (see §4.1).
  - RECENTLY ADDED: sorted by portal `added` field desc, capped at 100.

### 3.3 Series detail (screenshot 1)
- Header: back, NourTube logo, series title, overflow.
- Left: poster, star rating (rating_5based). Right: Directed By / Release Date
  / Genre / Plot from `get_series_info` (N/A when missing). Heart icon =
  favorite toggle (series favorites — extend favorites store with a series
  bucket).
- Buttons: "Play – S1:E1" (first episode of selected season; label follows
  selection) + "Season – N" dropdown.
- Tabs: "Episodes (n)" | "Cast" (cast/director from get_series_info; N/A row
  when portal sends nothing).

### 3.4 Episode list (screenshot 3, inside Episodes tab)
- Card per episode: thumbnail (episode info.movie_image, fallback series
  cover), play overlay, title "S01E0X <name>", stars, duration chip
  (info.duration_secs), and a **Download** button → opens the download sheet
  (§4.2).

### 3.5 Movie detail
Same layout as series detail minus seasons/episodes: poster, metadata (from
get_vod_info if available, else list fields), heart, Play button, Download
button. (Nova reference doesn't show it, but Movies need the same entry point;
reuse the series-detail composable skeleton.)

### 3.6 Player (screenshot 4 layout)
Rebuild the controls overlay of the existing `IptvPlayerScreen` (same
libVLC engine, same route):
- Top bar: back, title, **lock** button (locks all touch controls; tap-anywhere
  shows only an unlock button), settings icon (opens existing
  aspect/audio/subtitle controls as a sheet).
- Center row: rewind-10s, play/pause, forward-10s (VOD/series/catch-up only;
  hidden for live where seeking is meaningless).
- Seek bar + current/total time (VOD/series/catch-up; hidden for live).
- Bottom row: Episodes (series only — opens episode picker sheet, tap to swap
  playback), Aspect Ratio (existing cycle), Speed (menu 0.5/0.75/1/1.25/1.5/2x,
  button shows current, `MediaPlayer.setRate`), Subtitles (existing spu menu),
  Next Episode (series only — plays episode_num+1 in season, disabled on last).
- Also in overlay: screen-record button (existing), Download button
  (movie/series → §4.2), catch-up unaffected.
- EXCLUDED deliberately: Chromecast icon and flag/report icon from the photo —
  casting from libVLC is a large separate feature; flag has no backend meaning.
  User informed and accepted.
- Episodes/Next Episode need the player route to know the episode context:
  extend the existing route args (kind=series) with seriesId + season +
  episodeNum (route stays one string pattern; extra segments only for series).

## 4. New features

### 4.1 Continue Watching / positions
- `IptvPositionStore` (DataStore JSON, mirrors IptvFavoritesStore pattern):
  key = kind:id, value = {positionMs, durationMs, updatedAt, title, poster}.
- Player saves position every 10s while playing and on stop/back, for
  kind movie/series only. Position cleared when >95% watched.
- Resume: reopening saved content seeks to saved position automatically after
  first Playing event; snackbar "Resumed — start over?" action.
- CONTINUE WATCHING bucket lists items by updatedAt desc; tap resumes.

### 4.2 Download + Part download
- Download sheet (from episode list, movie detail, or player): options
  Full / First 10 minutes / Last 10 minutes / Custom range (dual-handle
  slider over total duration showing selected start–end and length).
- Full reuses today's IptvDownloadManager/Worker pipeline unchanged.
- Part: worker fetches the media playlist (existing HlsPlaylist parsers),
  computes cumulative segment durations, keeps only segments overlapping
  [start, end], downloads those into the same .ts concatenation with the same
  % progress notification. Filename gets " (part MM.SS-MM.SS)" suffix.
- Shown honestly: selected duration only; no fake size/time estimates.
- New pure function `filterHlsSegmentsByRange(segments, durations, startMs,
  endMs)` unit-tested; worker change kept minimal.

### 4.3 Master Search
- Full-screen search from home. One query box; searches (case-insensitive
  contains) live channels + movies + series from cached lists (fetch on first
  use if a section was never loaded). Results grouped by section, tap navigates
  to play (live) or detail (movie/series).

### 4.4 Live with EPG
- Live channel list (single column) with current programme title + time range
  under each channel, using existing `XtreamApi.getShortEpg` backend.
- N+1 protection: EPG fetched lazily ONLY for visible rows (LazyColumn
  visibility), concurrency capped (4 in flight), in-memory session cache,
  per-channel failure → "No program info" (also the empty-EPG case — the
  user's portal returned empty EPG in tests; feature must degrade gracefully).

### 4.5 Multi-Screen
- Grid of up to 4 live players: 2×2 landscape, 2×1 / vertical stack portrait.
- Each empty cell = "+" → channel picker (reuses live list). Tap a filled
  cell = audio focus: that cell unmuted + red border, all others muted.
  Long-press = remove channel.
- Each cell owns an independent LibVLC/MediaPlayer instance (network-caching
  as today), released on dispose. No seek/controls inside cells; tap-focus
  only. Performance note surfaced in UI ("Playing many streams is heavy").
- Cell errors show a small retry icon in that cell only (one dead channel must
  not kill the grid).

### 4.6 Catch Up screen
- Lists only channels with tvArchive == true (existing field), shows retention
  days; tap → existing preset picker → existing catch-up player route.

### 4.7 Expiration / account info
- Extend auth parsing to capture `user_info.exp_date` (unix string, may be
  null) + username; persist alongside credentials; home footer renders them.

## 5. Screen-record fix (live records sound but black video)

Diagnosis: recording works for the ExoPlayer (YouTube) player but every libVLC
live channel records black with correct audio → the VLC video path renders via
SurfaceView, whose content bypasses MediaProjection capture on this device.
Fix: attach libVLC video output to a **TextureView** (attachViews'
useTextureView=true path via VLCVideoLayout, or direct TextureView binding),
which is composited in-window and thus captured. Verify aspect-ratio handling
still works (setAspectRatio/setScale must keep functioning with texture
rendering). MUST be verified on the user's device — cannot be proven in this
environment. If TextureView breaks aspect handling, fallback plan: keep
SurfaceView for normal playback and switch to TextureView only while a
recording session is active (worst case), but the default intent is
TextureView always for the IPTV player.

## 6. Navigation & code structure

- New routes inside the existing NavHost: `iptvHome` (the Live TV tab's
  destination), `iptvBrowse/{section}` (+ portrait
  `iptvBrowseGrid/{section}/{categoryId}`), `iptvSeriesDetail/{seriesId}`
  (replaces current), `iptvMovieDetail/{streamId}`, `iptvMasterSearch`,
  `iptvEpgList`, `iptvMultiScreen`, `iptvCatchUp`, existing
  `iptvPlayer/...` (extended args per §3.6), existing login route (re-skinned).
- Old `IptvScreen` TabRow UI is deleted; `IptvViewModel` is reused (channels/
  movies/series flows, favorites, parental) and extended with: category
  bucketing + counts, channels history, continue-watching projection,
  recently-added sort, master search, last-updated timestamps.
- New files kept small and single-purpose: IptvTheme.kt, IptvHomeScreen.kt,
  IptvBrowseScreen.kt (sidebar + grid), IptvDetailScreens.kt (movie+series),
  IptvPlayerControls.kt (overlay), IptvDownloadSheet.kt, IptvMasterSearch.kt,
  IptvEpgScreen.kt (+ViewModel), IptvMultiScreen.kt (+ViewModel),
  IptvCatchUpScreen.kt, IptvPositionStore.kt, IptvHistoryStore.kt.

## 7. Error handling

- Every list screen keeps the existing Loading / Error+Retry / Empty states,
  re-skinned.
- Parental lock still filters is_adult movies everywhere movies surface
  (browse buckets, master search, recently added, continue watching).
- Multi-screen and EPG failures are per-item, never whole-screen.
- Part-download range falling outside playlist duration → clamp; empty
  segment selection → error notification, no zero-byte file.

## 8. Testing

- Unit tests (JVM, existing patterns): position store round-trip + >95% clear;
  channels-history cap/dedupe; recently-added sort; category counts/bucketing;
  master-search matching/grouping; filterHlsSegmentsByRange (boundaries,
  clamp, empty); speed-menu state; next/prev episode resolution; exp_date
  parsing; EPG cache/concurrency gate logic (pure part).
- Compile + assembleDebug gate per task, full iptv suite green.
- NOT verifiable here (no device — user must test on hardware): screen-record
  video fix, multi-screen performance, TextureView aspect behavior, EPG
  against the real portal, part-download real file playback, RTL/Arabic
  rendering of titles.

## 9. Out of scope

- Chromecast, flag/report button (excluded above).
- Stalker portal login, M3U login UI (backend exists, unchanged).
- YouTube-side app changes, bottom-nav restructure.
- Live "download part" (recording a live stream to file) — not requested for
  live; downloads remain movie/series only. Screen record covers live capture.
