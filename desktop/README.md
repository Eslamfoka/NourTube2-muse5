# NourTube Desktop

A **Compose Multiplatform (JVM)** desktop build of NourTube — a **separate project** from the Android
app. It shares no Gradle build with `../app`, so nothing here can affect the APK source.

Status: **feature-complete**, carrying the phone's failure vocabulary, feed rules, play queue,
kids allowlist and football parsers — compiled from the phone's own source, not copied.

What's in:
- **Nour TV / IPTV** — Xtream sign-in → live **categories + channels**, **search**, **play** (bundled libVLC).
- **Movies + Series** — the VOD halves of the same account.
- **YouTube** — the **24-hour subscriptions feed**, a **New** category over the same cache,
  per-channel browsing, and search, via NewPipeExtractor. **Plays up to 2160p** (see *Adaptive
  playback* below). Opened videos leave the feed, as on the phone.
- **Play queue + autoplay** — add to queue from any list, reorder, shuffle, repeat; the next item
  starts when one ends. Survives a restart.
- **Kids mode** — only approved children's channels; Live TV, the browser, TikTok and Settings are
  hidden, and leaving needs a PIN. A **convenience lock, not a security boundary** (see below).
- **Football** — fixtures plus, more usefully, **which Live TV channel is showing the match**.
- **TikTok**, **Downloads** (serial queue), **Library** (favourites), **VPN** (VPN Gate + import
  `.ovpn`, drives Windows `openvpn.exe`), **Browser** (embedded Chromium via KCEF), **QR Share**,
  **Settings**.
- **Auto-login + persistence** — IPTV login + favourites saved to `~/.nourtube-desktop/`.
- **personal + shared** flavors, **portable app-image + `.msi`** packaging.

**Dropped on desktop:** WhatsApp saver (no phone folders / accessibility).

## Adaptive playback — why the desktop beats the phone here

YouTube stopped publishing progressive-**muxed** streams (picture and sound in one file) above 720p
years ago, and usually offers only 360p. The phone is limited to those, because that is what its
`NewPipeStreamResolver` can hand to Media3.

libVLC can open a **video-only** track and a **separate audio** track as one item via
`:input-slave=`, so the desktop resolves the adaptive pair and plays it — measured live at **2160p,
starting on 1080p**, on a video where the muxed ceiling was 360p. If no usable pair exists, or VLC
errors on the attempt, it falls back to the best muxed stream, which is exactly the old behaviour.

Playback starts at 1080p rather than the maximum on purpose: libVLC decodes in software here, and
starting every video at 4K would trade "it plays" for "it stutters". Higher qualities are one click
away in the player's quality selector.

## Shared source from the Android modules — DO NOT break these files

Two Gradle `Copy` tasks in `build.gradle.kts` compile Kotlin **straight out of the Android modules**
rather than duplicating it:

| Task | Files | Why shared |
|---|---|---|
| `qrCodecSources` | `FountainCode`, `FountainDecoder`, `FrameFormat`, `WifiTransferClient` | Sender and receiver must derive byte-identical blocks; drift fails *silently* |
| `sharedCoreSources` | `NetworkFailure`, `VpnState`, `AppResult`, `AppError`, `Stream`, `StreamOptions`, `Video`, `SubscribedChannel`, `ExtractionFailureClassification`, `StreamSelection`, `UploadDateMapping`, `ThumbnailSelection`, `YoutubeUrlParsing`, `FeedBadge`, `SubscriptionsFeedRules`, `SubscriptionsFeedCache`, `KidsChannels`, `KidsFeedFilter`, `KidsModeRules`, `PlayQueue`, `PlayQueueCodec`, `FootballModels`, `ApiFootball`, `MatchChannelFinder`, `MatchDay`, `FootballFollowMatching`, `FootballLiveMerge`, `TeamForm` | What the app *tells you* when something breaks; what belongs in the feed; **which channels a child may watch**; how a saved queue is written. Two copies of any of these would drift, and the wrong one would not announce itself |

### The Android side was split to make this possible

Several phone files mixed pure logic with Android storage or resources. Rather than duplicate the
logic, the pure half was moved into its own file (same package, so no call site changed):

| Phone file | Pure half extracted to |
|---|---|
| `KidsChannels.kt` | the allowlist stayed; `R.string` labels moved to `KidsCategoryLabels.kt` |
| `SubscriptionsFeedAssembly.kt` | `SubscriptionsFeedRules.kt` (windows, ordering, badges) |
| `VideoCard.kt` | `FeedBadge.kt` |
| `PlayQueuePersistence.kt` | `PlayQueueCodec.kt` |
| `FootballFollowStore.kt` | `FootballFollowMatching.kt` |
| `FootballRepository.kt` | `FootballLiveMerge.kt` |
| `FootballDetailViewModel.kt` | `TeamForm.kt` |

The kids allowlist is the one that most justifies this: it decides what a child may watch, and a
second copy that drifted would leave a channel switched off on the phone still watchable here, with
nothing to show for it.

**Every file in those lists must stay pure Kotlin.** An `android.*` import in any of them breaks this
build. `sharedCoreTestSources` additionally compiles the Android modules' own tests for those files
(`NetworkFailureTest`, `ExtractionFailureClassificationTest`, `StreamSelectionTest` — 54 tests) and
runs them here **unchanged**, which is what keeps "the two platforms cannot disagree" a fact rather
than a comment.

## Tests

```
./gradlew.bat test            # 272 offline unit tests (212 inherited from Android + 60 desktop)
./gradlew.bat runSmokeTest    # live: IPTV, YouTube, the feed, TikTok, VPN Gate, download queue
```

The 212 inherited tests are the Android modules' own, compiled and run here **unchanged**. That is
the anti-drift proof: the day the shared logic behaves differently on the two platforms, this goes
red.

`runSmokeTest` asserts the resolved YouTube height is **above 360**, that a bad video id produces a
classified failure rather than an empty list, and that a feed refresh returns dated videos that
survive a reload. It hits the real network, so it reports on the day's conditions; `test` is
deterministic and offline.

Other live diagnostics: `runExtractDiag`, `runVpnRoutingDiag`, `runWifiTest`, `runVpnTest`.

## Requirements
- JDK 17 (build). The packaged app bundles its own runtime — end users need **no Java**.
- **No VLC install needed.** libVLC's runtime is bundled from `vlc-runtime/` (gitignored, ~145 MB,
  fetched by `scripts/fetch-vlc.sh`) and packaged next to the app.

## Build & run (from this `desktop/` folder)
```
./gradlew.bat run                        # run personal (owner) build
./gradlew.bat run -Pflavor=shared        # run shared (handed-out) build
./gradlew.bat compileKotlin              # just compile
```

## Package
```
./gradlew.bat createDistributable                 # PORTABLE, no-install app image (personal)
./gradlew.bat createDistributable -Pflavor=shared # portable shared build
./gradlew.bat packageMsi                          # Windows .msi installer (personal)
```
Portable output: `build/compose/binaries/main/app/<name>/<name>.exe` — a self-contained folder
(~165 MB, bundled JRE). Zip it and run the `.exe` on any Windows PC; nothing to install.

Note: `createDistributable` overwrites the app-image folder each run, so build one flavor, copy the
folder aside, then build the other if you want both at once.

## Kids mode — what it is, honestly

Only approved channels are visible, and Live TV, the browser, TikTok, VPN, QR Share and Settings
disappear from the bar. Leaving needs the PIN, which is stored **hashed** so it is not sitting in
plain text in `~/.nourtube-desktop/state.json`.

It is a **local convenience lock, not a security boundary.** Anyone who can delete that file leaves
kids mode, and on a PC that is easy. A parent should know they are relying on a child not knowing to
do that, rather than on the machine stopping them. The destination rule is **default-closed**: a tab
added in a future release is refused until someone deliberately allows it.

## Football and the API key

Without a key, fixtures come from TheSportsDB's free data. An API-Football key can be pasted in
Settings for better fixtures.

The phone's bundled key is **deliberately not reused here**: it allows 100 requests a day, and two
devices sharing it would starve each other. API-Football's free plan also reports plan restrictions
with **HTTP 200 and an empty result**, so an empty day is checked against `parseApiFootballPlanError`
before it is reported as "no matches".

## Flavors
`-Pflavor=shared` selects the handed-out build; default is `personal` (owner). The choice is baked
into a generated `BuildFlavor` constant — the desktop equivalent of the Android product flavors.
