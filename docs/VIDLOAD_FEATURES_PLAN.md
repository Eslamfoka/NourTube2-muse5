# Plan — VidLoad-style features in NourTube (2026-12-01)

> **Status 2026-12-02: all six phases DONE and shipped in v1.17.0 (93), forced on personal.**
> The owner then extended the scope (same day). The TikTok tab became "Videos & Downloads", and every
> download in the app (feed, Links, player, Downloads screen, IPTV movies/episodes, browser) goes
> through the same engine and quality sheet. What was built, what was verified on the device, and
> the known limits are in the 2026-12-02 block at the top of HANDOFF.md.

Owner request: put the download features they liked in VidLoad (a third-party app) into NourTube.
**Everything is written new for NourTube.** No VidLoad code, assets or strings are copied. VidLoad
was only looked at to list its features (from its manifest and UI string names). Its download engine is the
open-source `youtubedl-android` (yt-dlp + FFmpeg), and NourTube uses the same public library.
Features stay free (no ads, no purchase). The existing rules still apply: **public, non-DRM content only**,
and no login-walled or private scraping (HANDOFF §3).

## Library
- `io.github.junkfood02.youtubedl-android:library:0.18.1` + `:ffmpeg:0.18.1` (Maven Central,
  verified 2026-12-01). Package `com.yausername.youtubedl_android`. Adds ~40 MB (arm64 only).
- Needs `packaging { jniLibs { useLegacyPackaging = true } }` (it runs Python/FFmpeg binaries
  extracted from nativeLibraryDir).

## Phases (each one: implement → unit tests → green gate → commit → owner checks on device)

1. **Engine module `:ytdlp-engine`.** Covers init (lazy, off the main thread), self-update (`YoutubeDL.updateYoutubeDL`),
   `analyze(url)` → title/thumbnail/duration + format list (video+audio merge, audio-only → MP3),
   `download(request, progress)` with cancel by process id, and a pure `YtDlpErrorClassifier`
   (private / age / geo / DRM / 403 / 404 / 429 / unsupported / no-space / network) → `UiText`
   with AR+EN strings.
2. **Analyze screen.** Paste or share a link, pick a quality or format, then download. The work goes through a
   `YtDlpDownloadWorker` (WorkManager, foreground) and is recorded in the existing `DownloadRegistry`,
   so it appears in the unified Download Manager. The existing cobalt resolver stays as is.
3. **Download Manager upgrades.** Adds pause/resume (yt-dlp `--continue` on `.part`), pause all / resume
   all, Wi-Fi only (WorkManager `UNMETERED` constraint, auto-resumes), speed limit (`-r`), a free-space
   check before starting, a custom save folder (SAF tree), search, clear completed (list only), and delete from
   the device.
4. **Share → "Add to Favorites".** A second share target. It analyzes in the background (WorkManager),
   stores the title, thumbnail and qualities in a favorites list, and lets you download later from the list.
5. **Browser.** Adds "Scan page → pick video" (JS collects `<video>`/og:video + page URL → Analyze),
   an ad blocker (host blocklist in `shouldInterceptRequest`, with a toggle), saved pages, and clear browsing data.
   It reuses the 0.20.0 browser (tabs, bookmarks and history already exist).
6. **Floating bubble.** An optional overlay (`SYSTEM_ALERT_WINDOW`, off by default) that reads the clipboard
   on tap and opens Analyze. Copying a link → tap → it is analyzed.

## Open questions / risks
- yt-dlp YouTube extraction breaks from time to time. The in-app engine update is the fix; NewPipe stays the
  YouTube path for playback.
- APK size grows by ~40 MB. Python cold start on first analyze takes ~2–4 s (show "preparing engine").
- Shared/Plus flavours get the same features unless the owner says otherwise.
