# NourTube Video Player — complete reference

**Purpose of this file.** A from-scratch description of NourTube's video player: every feature, how
it is built, and the traps that cost real time. Written so the same player can be rebuilt in a
different Android project without reading this codebase — and so a future session here can find any
piece fast.

Written 2026-08-01, against **v1.9.7 (versionCode 59)**.

---

## 1. What the player actually is

There are **two** players sharing one design language, plus a third surface:

| Player | Engine | Lives in | Used for |
|---|---|---|---|
| YouTube player | **ExoPlayer / Media3** | `:player` module | YouTube + any resolved direct URL |
| IPTV player | **libVLC** | `:app` (`iptv/IptvPlayerScreen.kt`) | Live TV, movies, series |
| Mini-player | Media3 (same session) | `:app` | Persistent bar after leaving the player |

They are separate because the engines are: ExoPlayer cannot play arbitrary IPTV transport streams
reliably, and libVLC has no MediaSession/Compose integration. **They share only the control UI**
(`core-ui/.../components/NourPlayerControls.kt`), which is stateless and engine-agnostic.

### Versions this was built against

```
Kotlin 2.0.21 · AGP 8.6.1 · Compose BOM 2024.09.03
androidx.media3 1.4.1  (exoplayer, ui, session, common, transformer)
org.videolan.android:libvlc-all 3.6.5
Hilt 2.52 · WorkManager 2.9.1 · minSdk 26 · targetSdk 34
```

---

## 2. Architecture — the one decision everything follows

**The player screen does NOT own the player.** A foreground `MediaSessionService` owns it, and the
UI talks to it through a `MediaController`.

```
PlayerScreen (Compose)
      │  reads/commands
      ▼
PlayerViewModel ──► PlayerConnection (interface, :player)
                          │
                          ▼
              MediaControllerPlayerConnection  ──MediaController──►  PlaybackService
                                                                      (owns ExoPlayer
                                                                       + MediaSession)
```

Why it matters: background audio, the notification, the mini-player, the popup player and
screen-off playback all work **for free**, because none of them depend on a screen being composed.
Everything that broke historically in this app broke because something assumed the screen was alive.

**Interfaces live in `:player`, implementations in `:app`.** `:player` must not depend on `:app`
(circular), so anything needing app-level data is an interface here and a binding there:

- `PlayerConnection` → `MediaControllerPlayerConnection`
- `ResumePositionSource` → `WatchPositionStore` (`:app`, owns the DataStore)
- `StreamResolver` → `:extractor-impl`
- `PlaybackCommands` — a plain process singleton used to signal *upward* from the service to the app
  (notification "next" → app's queue advance) because a callback couldn't cross that boundary.

---

## 3. File map

### `:player`

| File | Lines | Responsibility |
|---|---|---|
| `PlayerScreen.kt` | 1920 | The whole UI: video surface, overlays, gestures, controls, clip editor, settings entry |
| `PlayerViewModel.kt` | 608 | Stream resolution, quality/subtitle/speed state, screenshot + clip orchestration, resume |
| `PlaybackService.kt` | 404 | Owns ExoPlayer + MediaSession; notification layout; position persistence |
| `MediaControllerPlayerConnection.kt` | 326 | The MediaController side of every playback command |
| `PlayerConnection.kt` | 274 | The interface + its contract docs |
| `VideoInfoPanel.kt` | 619 | Title/channel/actions/comments/related below the video |
| `PlayerSettingsSheet.kt` | 253 | Resize mode, repeat, sleep timer, mute, gesture toggles, hold-speed |
| `ClipExporter.kt` | 168 | **Part download** — trims `[start,end)` via Media3 Transformer |
| `ScreenshotSaver.kt` | 91 | Writes a Bitmap to `Movies/NourTube` via MediaStore |
| `ClipTrimming.kt` | 80 | Pure clip-range validation (unit-tested) |
| `FrameCapture.kt` | 45 | `PixelCopy` from the `SurfaceView` |
| `PlaybackEndedGuard.kt` | 44 | Makes "video ended" fire exactly once per transition |
| `PlaybackFailureClassification.kt` | 97 | Turns a Media3 `PlaybackException` into an actionable failure kind (§18) |
| `MediaHttpFactory.kt` | 68 | The one HTTP stack every ExoPlayer uses — UA, cross-protocol redirects, 20 s timeouts |
| `ResumePositionSource.kt` | 25 | Resume interface + a no-op default for tests |
| `PlaybackCommands.kt` | 31 | Service → app signal bus (notification "next") |

### `:app` (player-adjacent)

| File | Responsibility |
|---|---|
| `player/WatchPositionStore.kt` | Resume positions, DataStore, `{videoId: positionMs}` JSON |
| `PlayQueue.kt` | In-memory FIFO "play next" queue |
| `QueueAutoAdvancer.kt` | App-scoped auto-advance on playback end (survives leaving the screen) |
| `record/ScreenRecordService.kt` (581) | MediaProjection screen recording |
| `popup/PopupPlayerService.kt` (381) | Floating window player over other apps |
| `iptv/IptvPlayerScreen.kt` (~980) | The libVLC player |
| `iptv/IptvPlaybackService.kt` | IPTV background audio + MediaSessionCompat notification |

### `:core-ui`

| File | Responsibility |
|---|---|
| `components/NourPlayerControls.kt` | **The shared control surface** — both players use it |
| `components/NourScreenLock.kt` | Input lock overlay, used by 4 screens |

---

## 4. The control surface — `NourPlayerControls`

Stateless. Caller passes state + callbacks, so the same composable drives ExoPlayer and libVLC.

```kotlin
@Composable
fun NourPlayerControls(
    accent: Color,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,          // <= 0 means LIVE: no seek bar, no times
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    hasPrevious: Boolean = true,
    hasNext: Boolean = true,
    repeat: NourRepeat = NourRepeat.OFF,   // OFF / ALL / ONE
    onCycleRepeat: () -> Unit = {},
    shuffleOn: Boolean = false,
    onToggleShuffle: () -> Unit = {},
)
```

Layout, top to bottom: **thin progress line + elapsed/-remaining**, then
**repeat · ⏮ · ⏯ · ⏭ · 🔀**.

### Exact sizes (the owner iterated on these three times — use them)

```
progress track      3.dp, thumb radius 5.dp, touch box 20.dp tall
times               10.sp, white @ 50% alpha
repeat / shuffle    icon 19.dp in a 36.dp button
prev / next         icon 24.dp in a 40.dp button
play / pause        icon 30.dp in a 44.dp button, tinted with the accent
spacing             2.dp between buttons
panel               widthIn(max = 460.dp), centred
```

### ⚠️ Do NOT use Material3 `Slider` for the progress bar

M3's slider draws a **fat pill thumb plus a separate stop-indicator tick**, and neither can be
disabled through `SliderColors`. Tinted with an accent colour it reads as a stray coloured line
next to the thumb. This was reported as a bug twice and misdiagnosed once (blamed on an animated
waveform that was removed — the line stayed, because the slider was drawing it).

Draw it by hand:

```kotlin
Canvas(Modifier.fillMaxSize()) {
    val y = size.height / 2f
    val stroke = 3.dp.toPx()
    val played = size.width * fraction.coerceIn(0f, 1f)
    drawLine(Color.White.copy(alpha = .28f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
    drawLine(accent, Offset(0f, y), Offset(played, y), stroke, StrokeCap.Round)
    drawCircle(accent, radius = 5.dp.toPx(), center = Offset(played, y))
}
```
Wrap in a `Box` with `detectHorizontalDragGestures` (live scrub, commit on release) **and**
`detectTapGestures` (jump). Keep a local `scrubbing` flag so the 500 ms position poll doesn't yank
the thumb back mid-drag.

### Buttons are never hidden, only dimmed

An unavailable skip renders at 28% alpha rather than disappearing. Hiding them makes the row change
shape between videos, which is what produced the complaint "the controls are incomplete".

---

## 5. Show/hide behaviour

One flag (`controlsVisible`) drives **all** chrome — top bar, ±10s pair, control row, action column.

- A plain tap toggles it.
- Auto-hides after **10 s** without interaction (`LaunchedEffect(controlsVisible, interactionTick)`).
- Any button press bumps `interactionTick` to restart the countdown.

**On the Media3 player, disable the built-in controller** (`useController = false`). Two bottom
control bars otherwise stack on top of each other. Consequence: `PlayerView` no longer reports
visibility, so the tap handler must supply it — see the gesture detector below.

---

## 6. Gestures (`videoSurfaceGestures`, PlayerScreen.kt ~line 1560)

One hand-rolled `awaitEachGesture` loop, **not** composed from `detectDragGestures` /
`detectTapGestures` / `detectTransformGestures`. All three of those consume the initial pointer-down
to claim the gesture, which swallows plain taps before anything else can see them.

| Gesture | Effect |
|---|---|
| Vertical drag, left half | Screen brightness (via a callback — `:player` has no Activity) |
| Vertical drag, right half | Player volume |
| Horizontal drag | Scrub-seek with a `+1:15` preview chip; commits on release |
| Double-tap right/left | ±10 s |
| Long-press | Temporary speed-up (3× default), restored on release |
| Two-finger pinch | Fit ↔ Zoom resize mode |
| Single tap | Toggle chrome |

Rules that make it work: only `consume()` once a gesture is actually *recognised* (past touch slop,
past long-press timeout, or a confirmed second tap); commit to one axis on first movement and stick
with it for the whole gesture; a second finger during an active long-press must not become a pinch.

---

## 7. Screenshot

`FrameCapture` → `PixelCopy.request(surfaceView, bitmap, …)` on the main-thread handler, wrapped in
`suspendCancellableCoroutine`. Returns null when the surface isn't ready (and throws
`IllegalArgumentException` in that case, which is caught).

`ScreenshotSaver` writes it to **`Pictures/NourTube`** via `MediaStore`, filename =
sanitised video title + timestamp. Title is capped at **200 chars** — a pathological title otherwise
exceeds filesystem limits and the insert fails.

**You need the real `SurfaceView`**: `playerView?.videoSurfaceView as? SurfaceView`. It is null
before layout; the UI must handle "not ready yet" rather than assume.

---

## 8. Download, and "download part"

Two separate paths.

**Full download** (`:feature-downloads`) — a `WorkManager` `DownloadWorker` streams the resolved URL
to `Movies/NourTube` via MediaStore, with a `DownloadRegistry` tracking progress/status for the
Download Manager screen. Offers video-or-audio and a quality choice, taken from the same
`StreamOptions` the quality selector uses.

**Part download / clip** (`ClipExporter`, `:player`) — Media3 **`Transformer`**:

```kotlin
Transformer.Builder(context).build().start(
    MediaItem.Builder().setUri(streamUrl)
        .setClippingConfiguration(
            ClippingConfiguration.Builder()
                .setStartPositionMs(startMs).setEndPositionMs(endMs).build(),
        ).build(),
    tempFile.absolutePath,
)
```
Transformer remuxes without re-encoding when the codec allows and transcodes otherwise — default
behaviour, no configuration. Output goes to a **cache temp file first**, then is copied into a
MediaStore `Uri` (`Movies/NourTubeClips`); the temp file is deleted on both success and failure.
Targeting a `content://` Uri directly is materially harder to drive correctly.

The clip editor UI is a `RangeSlider` plus two numeric `m:ss` fields and a "start = now" button.
It is **hidden by default** — an earlier version rendered it whenever the duration was known, so it
permanently covered the seek bar. Validation lives in `ClipTrimming.kt`, pure and unit-tested.

---

## 9. Screen recording

`ScreenRecordService` (foreground, `mediaProjection` type) + `MediaProjection` + `MediaRecorder`
writing to `Movies/NourTube` through MediaStore.

Flow: request `RECORD_AUDIO` first (so the recording can include audio; proceeds either way) →
`MediaProjectionManager.createScreenCaptureIntent()` → on consent, start the service with the result
code + data Intent as extras.

**The trap that cost a whole round:** render IPTV video into a **`TextureView`, not a `SurfaceView`**.
`SurfaceView` content is composited by SurfaceFlinger *outside* the app window, and MediaProjection
misses it on many devices — the symptom was every recording coming out as black video with correct
audio. In libVLC: `mediaPlayer.attachViews(videoLayout, null, false, /* useTextureView = */ true)`.

---

## 10. Queue and auto-advance

`PlayQueue` — a `@Singleton` `MutableStateFlow<List<Video>>`, FIFO, deduped by id, **in-memory only**
(a play queue is session-scoped ordering, not a saved list).

`QueueAutoAdvancer` — **app-scoped**, not screen-scoped. This is the important part: the trigger used
to live in a `PlaybackEndedGuard` listener inside `PlayerScreen` and ran in a screen-scoped
coroutine, so a video ending while the user had browsed away advanced nothing, and an advance racing
teardown got cancelled halfway. That was the "sometimes the next video plays, sometimes not" report.

Order of candidates: queued items in order → then, only if auto-queue is on, related videos. Each
candidate whose stream fails to resolve is **skipped and dropped from the queue** — otherwise one
dead item jams every future advance.

---

## 11. Resume positions — and the bug worth knowing about

`WatchPositionStore` (DataStore, `{videoId: positionMs}` JSON). A save at ≥95% **deletes** the entry
so a finished video never reappears as "resume".

Saved from three places: a 5-second loop inside `PlaybackService` (so it records for the mini-player,
background audio and screen-off too), `PlayerScreen`'s `onDispose`, and a blocking save on
`onTaskRemoved`/`onDestroy`.

**Two traps, both hit in production:**

1. **Pass the resume position INTO the play command, don't seek afterwards.**
   ```kotlin
   controller.setMediaItem(item, startPositionMs)   // ✅
   // NOT: setMediaItem(item); seekTo(resumeMs)     // ❌
   ```
   The seek-after version only ran on the player screen's own open path. Two other entry points
   (background/popup playback, queue auto-advance) started streams themselves at zero — and once
   they had, the player screen saw the video already live, took its "reattach, don't restart"
   shortcut, and never applied the position either. Symptom: "I closed the app, opened the video
   again, it started from the beginning." It also removes a visible flash of frame 0.

2. **The teardown save must not run on the same dispatcher as the periodic save.** `serviceScope`
   must be `Dispatchers.IO`; `runBlocking { save }` on Main while a Main-dispatched coroutine holds
   DataStore's mutex is a deadlock (bounded only by the save timeout, and the final save is lost).
   Read the player on Main (Media3 requires it), write on IO.

---

## 12. Notification / MediaSession

**Media3 (YouTube).** `MediaSessionService` + `MediaSession`. Custom buttons are `CommandButton`s
with `SessionCommand`s, installed via `setCustomLayout` and handled in `onCustomCommand`. To control
**order**, subclass `DefaultMediaNotificationProvider` and override `getMediaButtons` — the default
appends custom buttons *after* the transport ones.

**A media notification renders at most FIVE actions.** That is a hard platform ceiling. NourTube's
row is `repeat · ⏮ · ⏯ · ⏭ · ✕`; shuffle had to give up its slot for Close, which was the owner's
explicit choice when told the constraint. There is **no custom layout inside a media notification** —
it is the system template (art, title, seek bar, ≤5 buttons) or nothing.

With a single media item, `COMMAND_SEEK_TO_NEXT` is never available, so Media3 omits its own "next"
button entirely. NourTube supplies its own as a custom command that signals the app through
`PlaybackCommands` to run the queue advance.

**libVLC (IPTV).** `MediaSessionCompat` + `NotificationCompat.MediaStyle`, `setMediaSession(token)`
for the seek bar and times, actions as `PendingIntent.getService`. `setShowActionsInCompactView(...)`
picks the 3 shown when collapsed.

---

## 13. Screen lock (`NourScreenLock`)

Input-only: playback continues, everything just stops listening. Place it **last** inside the Box you
want frozen so it draws on top and receives touches first.

It consumes **whole gestures**, not just taps — `detectTapGestures` alone lets drags through to a
pager or WebView underneath:

```kotlin
awaitEachGesture {
    val first = awaitFirstDown(requireUnconsumed = false)
    first.consume()
    while (true) {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
        if (event.changes.all { !it.pressed }) break
    }
    if (!movedBeyondSlop) showUnlock = !showUnlock
}
```
The unlock button is a **child** of the overlay, so it gets the event first (Compose's `Main` pass is
child-before-parent) and still works while everything around it is deaf.

---

## 14. Background and popup playback

**Background** is free — the service owns the player, so popping the screen changes nothing. The
"Back" press shows a *keep playing / stop* dialog rather than deciding for the user.

**Popup** = `PopupPlayerService`, a `TYPE_APPLICATION_OVERLAY` window (needs `SYSTEM_ALERT_WINDOW`)
hosting a view-based `PlayerView` **attached to the same session**, so it is the same playback, not a
second one.

---

## 15. The libVLC (IPTV) player, in brief

Only the differences that matter:

- `LibVLC` is **one shared app-wide instance** (`SharedLibVlc`); each screen owns only its
  `MediaPlayer` and releases that on dispose.
- Render into `VLCVideoLayout` with `attachViews(layout, null, false, true)` — TextureView, see §9.
- libVLC does **not** participate in Android audio focus. Wire it yourself (`VlcAudioFocus`).
- `Media` options that matter: `:network-caching=1500`, `:http-user-agent=…`, and `:no-video` for
  audio-only background playback.
- Live streams emit repeated `Buffering` events *mid-playback* — gate the full-screen spinner on a
  `hasStarted` flag or every rebuffer slams a spinner over playing video.
- Returning from background leaves a frozen last frame; re-play and seek to
  `handoff position + time away`.

---

## 16. Gotchas worth re-reading before rebuilding

1. **M3 `Slider` cannot draw a clean progress line.** §4.
2. **`useController = false`** or you get two control bars. §5.
3. **Never compose the gesture detector from `detect*Gestures`** — they eat plain taps. §6.
4. **TextureView, not SurfaceView**, or screen recordings are black. §9.
5. **Resume position goes into `setMediaItem`**, not a later `seekTo`. §11.
6. **`serviceScope` on IO**, never Main, or teardown deadlocks. §11.
7. **5 notification actions maximum.** §12.
8. **The lock overlay must consume whole gestures.** §13.
9. **Auto-advance must be app-scoped**, not screen-scoped. §10.
10. **Duplicate ids crash Compose lazy lists.** Dedup catalogs at the single choke point — real
    portals genuinely return duplicate stream ids, and the symptom is "tap a row, app closes".
11. **Scores/positions: null ≠ 0.** Null is "unknown", 0 is a real value. Conflating them prints
    `0-0` on unplayed fixtures and `0:00` on unwatched videos.
12. **Implement `onPlayerError`, or the entire playback stage fails silently.** This app shipped for
    months without it: a video that resolved fine and then refused to play showed no message, no
    log, nothing to retry into — the player just sat there. §18.
13. **A resolved stream URL is not portable across networks.** YouTube signs `googlevideo` URLs
    against the exit IP that requested them. Cache the `StreamInfo` and you are caching links that
    die the moment the user's network changes. §18.

---

## 17. Failure handling — the part that was missing for months

Added v1.15.0, after a report that YouTube would not play under a device-level VPN.

**Two stages can fail, and before v1.15.0 only one of them said anything.**

| Stage | What fails | Where it surfaces |
|---|---|---|
| **Extraction** | NewPipeExtractor can't produce a stream URL | `PlayerUiState.Error` — always had a message |
| **Playback** | Media3 can't fetch the bytes behind a URL that resolved fine | **nothing at all**, until v1.15.0 |

`onPlayerError` did not appear anywhere in this repository. Media3 reports a load failure and then
sits in `STATE_IDLE` forever, so the symptom is a player that never starts, with no error and no log
line for a later session to work from. **If you rebuild this player elsewhere, implement that
callback on day one.**

### The classification, and why it is shared

`PlaybackFailureClassification.kt` maps a `PlaybackException` onto `NetworkFailureKind`
(`:core-common`), the same vocabulary the extractor and the IPTV client use, so the three cannot
drift into describing the same failure three different ways.

Three rules earned by measurement:

1. **Walk the cause chain, don't inspect the top throwable.** OkHttp, NewPipeExtractor and Media3
   all wrap; a `SocketTimeoutException` typically sits two or three levels down. A top-level-only
   check reports every one of them as an unremarkable IO error. Bound the walk (8) — a cyclic cause
   chain would otherwise spin forever inside a failure path on a user's device.
2. **Prefer the HTTP status over Media3's error code.** A 403 and a 404 both arrive as
   `ERROR_CODE_IO_BAD_HTTP_STATUS`, but one is a link that can be re-resolved and the other is
   content that is gone.
3. **Split the pure core from the adapter.** `PlaybackException`'s constructor reads
   `SystemClock.elapsedRealtime()` and `InvalidResponseCodeException` needs a `DataSpec`/`Uri`, so
   neither can be built in a plain JVM test. The decisions therefore live in a function taking
   `(errorCode, cause, responseCode)` — three plain values — and the adapter that extracts them is
   six untested lines. Same split as `WatchedRule` and `ClipTrimming`.

### Stream URLs are pinned to the exit IP

A `googlevideo` URL carries `ip=<address>` and lists `ip` inside its own `sparams`, so the signature
covers it — verified on a live URL. **A `StreamInfo` is therefore not network-neutral data.** With a
10-minute cache, a video resolved before a VPN came up is served from cache afterwards and every
link in it is refused by the CDN.

Two pieces handle it, and both are needed:

- `NetworkChangeInvalidator` (`:app`) watches `registerDefaultNetworkCallback` and clears the cache
  when the default network changes. It only *observes* — no `bindProcessToNetwork`, no proxy, no
  network selection. The user's VPN keeps carrying every request.
- `resolveOptions(forceRefresh = true)` on the one-shot re-resolve. **Without this the recovery is a
  silent no-op**: re-resolving through the same cache hands back the identical dead links. This was
  caught in review, not in testing, and the test now asserts the *bypass* rather than just the
  retry.

The re-resolve is one shot per open (`reresolvedAfterFailure`), re-armed by an explicit user Retry —
a link that keeps being refused is a real answer, not something to loop on.

### The headline must move with the failure

`PlayerUiState.Error` carries a `headline` alongside the message. The screen used to print a fixed
*"This video can't be played"* over every failure, which is simply **false** when the video is fine
and the network is the problem — and it is the first thing the user reads. Only genuinely
unavailable content keeps that wording.

---

## 18. Rebuild checklist

1. `MediaSessionService` owning `ExoPlayer` + `MediaSession`; `MediaController` in a
   `PlayerConnection` interface.
2. `NourPlayerControls` + `NourProgressLine` (copy `core-ui/.../components/` wholesale — no app
   dependencies).
3. `PlayerView` with `useController = false`; own `controlsVisible` + 10 s auto-hide.
4. `videoSurfaceGestures` (copy the `awaitEachGesture` loop; it is subtle).
5. Resume: interface in the player module, DataStore impl in the app module, position passed to
   `setMediaItem`.
6. Notification: custom `CommandButton`s + a `DefaultMediaNotificationProvider` subclass for order.
7. **`onPlayerError` + a failure classifier, from the start.** Not an extra — without it an entire
   class of failure is invisible to both the user and to you. See §17.
8. Extras as needed: `FrameCapture` + `ScreenshotSaver`, `ClipExporter`, `ScreenRecordService`,
   `PlayQueue` + an app-scoped auto-advancer, `NourScreenLock`.

**Copy-paste order that works standalone:** `NourPlayerControls.kt` and `NourScreenLock.kt` have no
dependencies beyond Compose. `FrameCapture`, `ScreenshotSaver`, `ClipExporter`, `ClipTrimming`,
`PlaybackEndedGuard` and `PlaybackFailureClassification` depend only on Media3 + AndroidX. Everything else is wired to this app's
modules and needs adapting.
