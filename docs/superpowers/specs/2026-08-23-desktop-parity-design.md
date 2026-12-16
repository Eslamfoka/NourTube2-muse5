# Desktop parity with the phone — design

**Date:** 2026-08-23
**Status:** approved in chat, ready for an implementation plan
**Scope of this document:** Slice 1 of 3. Slices 2 and 3 are named at the end but not designed here.

---

## Why

The desktop build (`desktop/`, Compose Multiplatform JVM, Windows) is frozen at roughly the
**v1.10.x / v1.11.4** era of the phone app. The APK has shipped fifteen rounds since — v1.11.5
through v1.15.0, versionCodes 70 → 84. The owner asked for the desktop, personal flavour first, to
be brought up to date, and chose to commit to the whole path in sequence rather than pick one slice.

Not everything crosses. Chromecast is the Android Cast SDK. Voice search used the phone's own
recogniser and Windows has no free bundled equivalent. Those are called out where they arise rather
than silently dropped.

Two defects found while surveying the desktop are **not** ports of anything — they are desktop bugs
that the phone never had, and they are why Slice 1 leads:

1. **Every YouTube failure is swallowed.** `desktop/.../YouTube.kt` wraps all four of its calls in
   `runCatching { … }.getOrDefault(emptyList())`. A VPN-rejected exit IP, a socket timeout, and a
   genuinely private video all render identically: an empty list, no message. This is the same
   problem v1.15.0 fixed on the phone, in a harsher form — the phone at least printed a (wrong)
   sentence.
2. **The player takes the first stream, not the best one.** `YouTube.kt:83` is
   `info.videoStreams.firstOrNull { !it.content.isNullOrBlank() }`. The phone picks the highest
   resolution via `bestVideoStream` and offers a quality selector built from `toStreamVariants`.

### A correction to the record

An earlier reading of this held that the phone resolves adaptive video plus separate audio while
the desktop was stuck on muxed. That is wrong. `NewPipeStreamResolver.kt:158` uses
`streamInfo.videoStreams` — the progressive-**muxed** list — and `:177` builds its variants from the
same list. Both platforms share the muxed ceiling (usually 360p, sometimes 720p; YouTube stopped
publishing muxed above 720p years ago).

What is genuinely true is that **the desktop can go past that ceiling and the phone cannot**, cheaply:
libVLC joins a video-only track to a separate audio track with `:input-slave=`, and this codebase
already passes VLC options exactly that way (`VlcVideo.kt:37`, the recording `sout`). Media3 on the
phone would need a different mechanism. So adaptive playback is new capability on desktop, not a port.

---

## Decisions taken

| Question | Decision | Why |
|---|---|---|
| Sequencing | All three slices, one at a time | Owner's choice; each slice ships and is verified before the next starts |
| Quality ceiling | Adaptive (video-only + slave audio), **falling back** to best muxed | Best picture, and the fallback means it can never be worse than today |
| Desktop tests | Unit tests **and** an extended live smoke test | Owner's choice; the logic needs deterministic offline tests, the playback path needs one real end-to-end proof |
| Shared code | Compile the Android source directly, do not copy it | Established precedent in this build; see below |
| Desktop version | `1.1.0` → `1.15.0` | So "which desktop build is this" has an answer that maps to a phone round |
| Delivery | `createDistributable -Pflavor=personal`, zipped | The existing hand-over route. Desktop is not published and has no `update.json` |

---

## 1. Architecture: share the Android source, don't copy it

`desktop/build.gradle.kts` already contains the precedent — the `qrCodecSources` Copy task compiles
four files straight out of `app/src/main/kotlin/com/nourtube/app/qrtransfer/`, with the reasoning
written into the build file: sender and receiver must derive byte-identical results, and *a
duplicated copy of this code would drift eventually*, failing silently.

The same argument applies here with a different failure mode. If the phone's failure vocabulary and
the desktop's drift, the owner gets two different explanations for one underlying failure, and the
one that is wrong will not announce itself.

Add a second Copy task, `sharedCoreSources`, over these **seven files** — every one verified to have
no Android import:

| File | Module | What it carries |
|---|---|---|
| `NetworkFailure.kt` | `core-common` | The 10-kind `NetworkFailureKind` vocabulary, `classifyTransportFailure` (walks the **cause chain** — OkHttp/NewPipe/Media3 all wrap), `classifyHttpStatus`, `networkFailureMessage(kind, vpnActive, service)`, `networkFailureHeadline` |
| `VpnState.kt` | `core-common` | The read-only "should this message mention a VPN?" interface, plus `NoVpnState` — whose own doc already names "pure-JVM callers" as its audience |
| `AppResult.kt` | `core-common` | Success/Failure result type |
| `Stream.kt` | `core-model` | Stream model |
| `StreamOptions.kt` | `core-model` | `variants` + `subtitles` |
| `ExtractionFailureClassification.kt` | `extractor-impl` | `classifyExtractionFailure` — the NewPipe exception vocabulary mapped onto `NetworkFailureKind`, including the `SignInConfirmNotBotException` → `VPN_IP_REJECTED` case and the `looksLikeBotChallenge` locale net |
| `StreamSelection.kt` | `extractor-impl` | `parseVideoResolution`, `bestVideoStream`, `bestAudioStream`, `toStreamVariants` |

**The constraint this creates**, which must be written into `desktop/README.md` and `HANDOFF.md`
alongside the existing note about the QR codec files: *these seven files must stay pure Kotlin. An
Android import in any of them breaks the desktop build.*

**No Android module is modified by this work.** The Copy tasks only read. The APK source cannot be
affected — which is the property `desktop/README.md` opens by promising.

---

## 2. `YouTube.kt` stops swallowing failures

Today: four functions, each `runCatching { … }.getOrDefault(emptyList())` or `.getOrNull()`.

After: each returns `AppResult<T>`. Failures pass through `classifyExtractionFailure`, and the
screen renders `networkFailureHeadline(kind)` + `networkFailureMessage(kind, vpnActive, "YouTube")`.
A VPN-rejected exit IP says so and advises changing server; a timeout says so; a private video says
so; and none of them is called any of the others.

Also in this file: the `OkHttpClient` is constructed bare, so it carries OkHttp's default **10 s**
timeouts. That is precisely the trap v1.15.0 fixed on the phone — the extractor downloads
multi-megabyte player JavaScript for `nsig` and is the impatient half of the pair. Set connect,
read and write to **20 s**, matching the phone.

---

## 3. Playback: adaptive first, muxed as the net

A new desktop resolver, shaped after the phone's `resolveOptions(videoId, forceRefresh)`:

1. **Adaptive.** `bestVideoStream(streamInfo.videoOnlyStreams)` + `bestAudioStream(streamInfo.audioStreams)`.
   Play the video URL with `:input-slave=<audioUrl>` passed as a VLC media option.
2. **Fallback.** If no usable video-only/audio pair exists, or VLC reports an error on the adaptive
   attempt, fall back to `bestVideoStream(streamInfo.videoStreams)` — the muxed path, which is what
   both platforms do today.
3. **Selector.** A quality control on the player bar, built from `toStreamVariants` for the muxed
   entries plus the adaptive heights.

**Known risk, to be settled by measurement, not assertion:** audio/video sync across a seek with a
slave audio track. This must be tested on real videos — including a long one and a seek far into it
— before the slice is called done. If sync proves unreliable, the fallback path is the escape hatch
and the finding gets recorded rather than papered over.

---

## 4. Stale stream URLs, and player errors that currently vanish

**Stale URLs.** YouTube signs `googlevideo` URLs against the exit address that requested them (`ip`
sits inside `sparams`, verified live during the v1.15.0 round). When the network changes — a VPN
connecting or dropping — previously-issued links are dead. Add a small `StreamUrlCache` mirroring
the phone's `StreamInfoCache`, with a working `invalidateAll()`.

**Triggering it on desktop.** Two sources, either sufficient:
- `VpnController` state transitions — the app's own OpenVPN-driven VPN, which the desktop already owns.
- A poll of `java.net.NetworkInterface` for a TAP / TUN / WireGuard-shaped adapter appearing or
  disappearing — an *external* VPN app on the PC, which `VpnController` knows nothing about.

**Player errors.** VLC's error event is not handled anywhere in the desktop app today — the same
"did not exist anywhere in the app" gap `onPlayerError` filled on the phone. Register a
`MediaPlayerEventListener`; on error, classify it, log it, and re-resolve **once** with
`forceRefresh = true`. Bounded to one retry, exactly as the phone bounds it: without `forceRefresh`
the re-resolve is served the same dead links from cache and the recovery is a silent no-op.

---

## 5. IPTV stops lying about credentials

`desktop/.../Iptv.kt:165` is `if (!resp.isSuccessful) null` — every failure collapses to a bare
`null`, and `LiveTvScreen.kt:112` turns that into *"Couldn't sign in — check the server, username
and password."* When a portal refuses the tunnel's address, that sentence names three things that
are all correct. This is the same defect v1.15.0 fixed in the phone's `XtreamApi`.

Return `AppResult`, classified through `classifyTransportFailure` / `classifyHttpStatus`, and render
`networkFailureMessage(kind, vpnActive, service = "the IPTV portal")` — the `service` parameter
exists on the phone for exactly this reuse.

---

## 6. VPN mention on Windows

Implement `VpnState` for desktop as read-only, honouring the interface's documented contract:
never throw, and default to `false` when the state cannot be read, because a wrongly-blamed VPN
sends the reader hunting for a setting that is not on.

Desktop's answer is `VpnController` reporting connected **or** a VPN-shaped adapter present in
`NetworkInterface.getNetworkInterfaces()`.

**Nothing here binds a socket, sets a proxy, or picks a route.** The interface doc states that
constraint for the phone and it holds identically here.

---

## 7. Testing

**New `desktop/src/test`** with JUnit 5 + `kotlin-test` added to `desktop/build.gradle.kts`. The
desktop has no test source set today — `desktop/src/` contains only `main`, and its five `run*Test`
tasks are `JavaExec` mains that hit the live network.

**Inherited tests, compiled in via the same Copy mechanism** — 654 lines, all plain JUnit with no
Robolectric, all currently passing on the Android side:

| Test file | Lines |
|---|---|
| `NetworkFailureTest.kt` | 228 |
| `ExtractionFailureClassificationTest.kt` | 148 |
| `StreamSelectionTest.kt` | 278 |

They must pass **unchanged** against the desktop build. That is the anti-drift proof: if the shared
files ever stop behaving identically on the two platforms, this goes red.

**New desktop-only unit tests:**
- adaptive-vs-muxed selection order, and that adaptive wins when a usable pair exists
- the fallback fires when the pair is absent, and when the adaptive attempt errors
- `StreamUrlCache` invalidation clears entries; a `forceRefresh` resolve bypasses cache
- VPN-shaped adapter detection classifies known adapter names correctly, and returns `false` rather
  than throwing when interfaces cannot be enumerated
- IPTV failure classification maps HTTP and transport failures to the right kinds

**Extended `SmokeTest.kt`** (live, run by hand):
- resolve a real video and assert the chosen height is **above 360** — the direct proof the ceiling
  is lifted
- resolve a known-bad video id and assert a **classified failure**, not an empty list
- play the adaptive pair and confirm both picture and sound, including after a seek

`runExtractDiag` already exists for live triage and stays as it is.

---

## Files touched

**Desktop only.** `build.gradle.kts`, `YouTube.kt`, `VlcVideo.kt`, `YouTubeScreen.kt`,
`PlayerControlBar.kt`, `Iptv.kt`, `LiveTvScreen.kt`, `VpnController.kt`; new `StreamUrlCache.kt`,
`NetworkWatcher.kt`, `DesktopVpnState.kt`; new `src/test/`. Plus documentation: `desktop/README.md`
(which still describes the app as an "MVP proof-of-concept" requiring a VLC install, both long since
untrue) and `HANDOFF.md`.

---

## Out of scope for Slice 1

Named here so the boundary is explicit, not forgotten:

**Slice 2 — catching up the phone's features.** Play queue and autoplay (the desktop has none; it is
recorded as a real gap in `PlayerControlBar.kt:69`), the 24h feed with the New category, channel
ordering, opened-videos-leaving-the-feed, Kids Mode, football scores.

**Slice 3 — subsystems the desktop has never had.** Cast to TV over DLNA, and a
Facebook/Instagram resolver.

**Not portable, with reasons.** Chromecast (Android Cast SDK). Voice search (used the phone's own
recogniser; Windows has no free bundled equivalent). Restart-after-update (the desktop is not
auto-updated). WhatsApp saver (already dropped on desktop — no phone folders, no accessibility).

---

## Success criteria for Slice 1

1. A YouTube video plays on the desktop **above 360p**, proven by an asserted height, not by eye.
2. A failed extraction shows a sentence naming its actual cause; no code path renders an empty list
   where a failure occurred.
3. The 654 inherited test lines pass unchanged against the desktop build.
4. An IPTV portal failure that is not a credential problem does not say it is one.
5. `createDistributable -Pflavor=personal` produces a runnable app image, version 1.15.0.
