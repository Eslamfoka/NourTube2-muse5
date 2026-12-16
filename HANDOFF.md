# NourTube — Session Handoff

**Read this file first when resuming.** It's the current, code-free snapshot of the app, how the owner
works, what exists, and exactly how to build + ship. For deep history see `PROGRESS.md` (old task log,
Round 6 era — not maintained). This file is the source of truth going forward.

> ## 🔴 START HERE (2026-12-15) — NourTube2 v1.18.0 / 1082 is LIVE on the feed and on the owner's phone; merged to `main`
>
> - **Fix in 1082 (videos froze after a few seconds):** YouTube now often serves no muxed stream, and it
>   throttles open-ended requests for the separate video/audio files (audio measured at 2-10 KB/s).
>   `YoutubeChunkedDataSource` asks for 5 MB pieces; up to ~11 MB ran at full speed, 20 MB was throttled.
>   Phone, same video: buffer dipped to 5 s before, stays at 50+ s after.
> - **Feed:** `min_version_code` 1082 → release `build-1082`, the exact APK tested on the phone (built by
>   `build-release-test.yml`, release variant). Rollback target: `build-1080`.
> - **Publishing changed:** a push to `main` no longer publishes. Run `build-debug.yml` by hand with
>   `publish` ticked. Its numbers are now 1100 + run number, and it refuses a number <= the live feed.
>   It builds the DEBUG variant; 1082 is the smaller R8 RELEASE variant.
> - **Open:** the owner's recording shows one failed first load before playback; not reproduced, cause
>   unknown. Music player on/off and a direct 1080 → 1082 update were not tested on the phone.
> - Before any `adb shell input`, check `mCurrentFocus` is NourTube2: the owner uses the phone meanwhile.
>
> The 2026-12-14 section below is history; its "not merged" / "feed says 1080" notes are superseded.
>
> ## ⬇️ (2026-12-14) — NourTube2 v1.18.0 / 1081 installed on the owner's phone (NOT on the feed)
>
> - **Phone:** `com.nourtube.app.nourtube2` updated in place 1080 → **1081 (1.18.0)** via `adb install -r`
>   (firstInstallTime 2026-12-02 unchanged = data kept). Before that the phone ran feed build 1080
>   (byte-identical to `NourTube2-apk` release `build-1080` = `main` @ `0c1945a`).
> - **Source:** branch `fix/original-audio-coldstart-ui` (commit `ab8b446`, pushed), on top of
>   `instinct-wip-features`. **Not merged to `main`** — pushing `main` runs `build-debug.yml`, which
>   PUBLISHES to the public feed and rewrites `update.json`. The feed still says 1080; the owner has not
>   asked to publish. Merge + feed bump is a separate, owner-approved step.
> - **APK:** built by `build-release-test.yml` (dispatch-only, never publishes), `versionCode=1081`,
>   run 49315788448. Signed with the CI key `nt2ci` (`CN=NourTube2 debug`, SHA-256
>   `44a647a6…1758`) — the ONLY key the installed app accepts. The key exists only in GitHub secrets.
> - **Signing rule:** `release` no longer falls back to the in-repo `keystore/nourtube-release.jks`
>   (its password is committed; different signature → can never update the phone). Without
>   `NT2_KEYSTORE_FILE`/`_PASS` the release builds UNSIGNED, on purpose.
>
> **What changed in 1.18.0 (on top of the wip v1.18.0 features: EPG guide, PiP, background play):**
> - **Original audio (owner-confirmed on the phone: Arabic videos now speak Arabic).** Root cause: playback
>   used the progressive/muxed stream, whose one baked-in track is YouTube's *default* and can be the AI
>   dub, so the 2026-12-10 `bestAudioStream` fix was never consulted. Now `playbackVariants()`
>   (`NewPipeStreamResolver.kt`): if `hasAlternateAudioTracks()` → video-only + ORIGINAL audio
>   (`ntmerge://`); single-track → muxed as before; live → HLS. Rank: ORIGINAL (or untyped named
>   "…original") > untyped > SECONDARY > DUBBED > DESCRIPTIVE; bitrate only breaks ties inside a rank;
>   `mergeAudioChoice` picks the language first, then an M4A copy of the same track id. Device/app
>   language is never read. Queue auto-advance now uses `resolveOptions` (same path as the player);
>   `ClipExporter` gets `MediaHttpFactory.mediaSourceFactory` so it can export `ntmerge` sources.
>   Tests: `OriginalAudioSelectionTest` (12).
> - **Player navigation:** all `player/{videoId}` navigation goes through `navigateToPlayer`, which drops
>   ids `isNavigablePlayerVideoId` rejects (blank, `/ ? # & %`, whitespace, >4096); `MainActivity`
>   filters intent extras the same way. Plus the wip `awaitGraphReady()` fix. Tests: `PlayerNavigationTest`.
> - **Player UI:** Snapshot + Cut are icon buttons right after Download (`besideDownloadActions`);
>   player/info panel/settings sheet use Outlined icons only (on-state = tint). Settings + Fullscreen were
>   already top-right and auto-hiding. NOUR letters untouched. Home untouched (circles → Continue →
>   From your subscriptions → Trending/For you).
> - **Build fix:** unescaped `'` in `whats_new_items` (wip commit `747ee31`) broke `:app:merge…Resources`
>   with an aaptcompiler NPE in `parseStringArray`. Escape apostrophes in `<string-array>` items.
>
> **Verified:** 1,641 unit tests, 0 failures (all modules). APK identity vs installed (package, 1081 >
> 1080, arm64-v8a, same signer). Phone: update accepted, app opens, subscriptions present, new action row
> visible, owner heard Arabic. A valid in-app backup exists on the phone
> (`Download/NourTube-backup-20261213-2245.zip`, 12 DataStore files; a fresh one was not made — the
> phone locked mid-tap).
>
> **NOT verified / open:**
> - Back on the player once sent the app to background instead of Home (player not yet Ready, so its
>   Keep-playing/Stop dialog was disabled). Re-test while a video plays.
> - Clip export in background + "done" notification opening the clip; cold-start from notification /
>   popup Expand / share sheet on the phone (emulator: `VIEW https://youtube…` is not an intent the app
>   resolves — test via SEND/share).
> - Live TV: search, chips, grouped beIN qualities, favorites, resume, What's New, Back. **The "LIVE hero"
>   and "three-column live grid" the owner described do not exist on any branch** (Live uses 2-column /
>   adaptive grids) — ask before building.
> - Downloads/Cast with dubbed videos: Cast and `DownloadWorker` (ext ids / explicit URLs) still use the
>   muxed stream; YouTube downloads mostly go through yt-dlp. Not checked for dub vs original.
>
> **Machine quirks (this PC):** the checkout is on `E:` (no ownership records) → run git as
> `git -c safe.directory=E:/cloud/nourtube2 …` (global config untouched). `gh` is not logged in; the
> git credential manager token works as `GH_TOKEN` (never print it). `gh run download` stalled on the
> 362 MB artifact — `curl -L -H "Authorization: Bearer …" …/actions/artifacts/<id>/zip` works.
> Git Bash: set `MSYS_NO_PATHCONV=1` for `adb shell … /sdcard/…`. Phone: Honor VNE-N41
> `AAYSNU2712209663`, Android 12, arm64.
>
> ## 🔴 (2026-12-02) — v1.17.0 / 93 forced on PERSONAL only; shared + plus stay at 92
>
> - **Live:** `update.json` = **93** (personal, forced). `update-shared.json` / `update-plus.json` stay
>   **92** (not forced). Release `v1.17.0` is `latest` and carries the new personal APK plus the
>   UNCHANGED live v1.16.1 shared/plus APKs, so `releases/latest/download/...` still resolves for them.
>   Script: `scratchpad/publish_v1170.py` (message in `message_v1170.py`).
> - **To promote shared/plus later:** build `assembleSharedRelease` / `assemblePlusRelease` at 93, attach
>   them to v1.17.0, raise their two configs. Owner has not asked for that yet.
> - **Git:** all of the work below is committed and pushed to `origin/master`.
>
> ## ⬇️ 2026-12-02 — v1.17.0 (93): ONE downloader for the whole app (yt-dlp), "Videos & Downloads" tab
>
> **Owner request:** add the download features the owner liked in a third-party app (VidLoad) to
> NourTube, "pro" for free, then make every download in NourTube use them. **Written new for NourTube:
> no VidLoad code or assets.** VidLoad was only inspected for its feature list and the standard yt-dlp
> options it passes. Plan and history: `docs/VIDLOAD_FEATURES_PLAN.md`.
>
> - **`:ytdlp-engine` (new module)** wraps the open-source `io.github.junkfood02.youtubedl-android`
>   **0.18.1** (yt-dlp + FFmpeg; adds ~30 MB). `YtDlpEngine`: analyze a link into a quality list
>   (`buildQualityOptions`: one row per height + MP3), download with progress, cancel.
>   - **Self-update is essential:** the bundled yt-dlp (2025.11.12) got HTTP 403 on every YouTube
>     download. The engine updates yt-dlp at most once a day (`ensureFresh`) and once more on a 403
>     (then re-reads the link without the stale info JSON).
>   - **`runKillable`:** `execute()` blocks a thread and coroutine cancel does NOT stop it. yt-dlp runs on
>     its own thread and the process is killed on cancel. Without this, Pause kept downloading.
>   - **Progress:** the library calls back for EVERY line with -1 for non-progress lines (the worker
>     must ignore -1), and only parses "ETA mm:ss". HLS prints "ETA Unknown", so `percentFromLine`
>     reads the percent itself. `--newline` is passed.
>   - Errors → 18 `YtDlpFailure` reasons (`classifyYtDlpError`), AR+EN text in `:feature-downloads`.
>   - Optional `--user-agent` per request/job: Xtream portals only serve `IPTVSmartersPro`.
> - **`:feature-downloads`:**
>   - `YtDlpDownloads` + `LinkJobStore` + `YtDlpDownloadWorker` (foreground dataSync). A job has a
>     stable **key**. The temp folder `cache/ytdlp-jobs/<key>` keeps `.part` files, so Pause = cancel
>     the WorkManager request, Resume = new request for the same key (`DownloadRegistry.replaceWorkId`
>     keeps the row). Orphan temp folders older than an hour are pruned off the main thread.
>   - `LinkDownloadSettings`: Wi-Fi only (UNMETERED), speed limit (`-r`), SAF save folder, bubble on/off.
>   - **Download Manager:** Pause/Resume/Retry/Open/Delete-from-phone per row (`rowActions`), Pause all,
>     Resume all, Clear finished, search, Download settings. ⭐ Favorites, 🔗 Download from a link.
>   - **Analyze screen** ("Download from a link") + **`LinkQualitySheet`** (the one quality sheet used
>     everywhere) + `LinkAnalyzer`. YouTube links are read by **NewPipe** (`YoutubeDownloadProbe`,
>     ~1–9 s) instead of yt-dlp (35 s+). yt-dlp still downloads them.
>   - **Favorites:** share target "Save to favorites (NourTube)" (`FavoriteShareActivity`, invisible),
>     read in the background (`FavoriteReadWorker`), list with download/retry/remove/search.
>   - **`DownloadControlCard`:** a Download Manager row shown on the item's own page (IPTV movie page).
>     It finds the job by source URL, so it is right every time the page opens.
> - **Where downloads go now (all through the new engine):**
>   - Videos & Downloads feed, Links & Shared, player (full/quality/audio) → `LinkQualitySheet`.
>   - `WorkManagerDownloadManager` (Downloads screen, video options "Download") → best quality / MP3.
>     `ext_` ids and an explicit stream URL keep the old `DownloadWorker`.
>   - `WorkManagerIptvDownloadManager`: whole movies/episodes and direct files → `enqueueDirect`
>     (pause/resume). **Part (time-range) IPTV downloads stay on `IptvDownloadWorker`.**
>   - Browser: "Download – choose quality" menu item; the pill hands YouTube pages, embedded YouTube
>     players (youglish…) and blob/stream pages to the link downloader. **Ad blocker** (`AdBlocker`,
>     default on, menu switch): 48 → 90/100 on adblock-tester.com.
> - **Share targets:** `.LinkDownloadShare` alias ("Download (NourTube)") and "Save to favorites".
> - **Floating download bubble** (`bubble/`, off by default, Download settings): overlay with the popup
>   player's existing SYSTEM_ALERT_WINDOW, FGS `specialUse` `floating_download_button`. A tap opens
>   `BubbleClipboardActivity` (only a focused window may read the clipboard on Android 10+). It hides
>   while NourTube is in front.
> - **TikTok tab renamed "Videos & Downloads" / «الفيديوهات والتنزيلات»** (owner's pick). The bottom bar
>   shows the short `nav_tiktok_short` "Videos"/«فيديوهات». Actions row + 4 tabs (For you, Favorites,
>   Links, Download).
> - **IPTV movie page:** download card; metadata label ABOVE value (the value had ~14dp on 360dp).
> - **Debug builds are `com.nourtube.app.dev` "NourTube Dev" with a BLUE icon** (`src/debug`), so test
>   builds install next to the owner's signed app. Releases are unchanged.
> - **R8:** `proguard-rules.pro` keeps `com.yausername.**`, Jackson and commons-compress. The library
>   has no consumer rules.
> - **Verified on the owner's HONOR (NourTube Dev):** YouTube/TikTok/Facebook/IPTV/playphrase/youglish
>   downloads saved; pause/resume (file frozen, resumed MP4 valid 14:48); speed limit; Wi-Fi-only
>   "Waiting for Wi-Fi"; delete from phone; favorites share (ready in 9 s cold); bubble + Facebook link
>   from the clipboard; IPTV card 9% → pause → resume from 101 MB → cancel.
> - **Not verified:** Wi-Fi-only auto-continue (no known Wi-Fi was in range), the SAF folder picker,
>   getyarn.io (Cloudflare human check, which the owner must tap), Vimeo (yt-dlp: "needs a login").
> - **Known limits:** IPTV Xtream VOD is usually a single quality (best is taken). A pasted video in
>   the player downloads its resolved file (no quality list: the page URL isn't kept). playphrase clips
>   all get the page title. Two Wi-Fi-only switches exist (app data saver + Download settings).
> - Tests: `:ytdlp-engine` 13, `:feature-downloads` 43, `:extractor-impl` 100, `:app` 892, green.
>
> ## ✅ PREVIOUS (2026-11-02 end of session) — all three tracks at v1.16.1 / 92, nothing pending
>
> - **Live:** `update.json` / `update-shared.json` / `update-plus.json` = **92**; release `v1.16.1` is
>   `latest` with all three 92 APKs (verified from the server). Owner device-tested 91 and 92.
> - **Git:** everything committed and pushed to `origin/master`. `.omc/` is now in `.gitignore` (the
>   hook tool kept creating state folders inside source directories and they slipped into commits).
> - **Still owed:** one full `gradlew test` run and one `lintPersonalDebug` (only targeted suites ran
>   this session). `website/`, `marketing/`, `tools/gen_site_features.py` are still untracked.
> - **Possible follow-ups the owner hasn't asked for:** a file shared from WhatsApp/Telegram without
>   storage access plays only for that session; Play all REPLACES the queue (owner's call to change).
>
> ## 🎵 2026-11-02 — v1.16.1 (92) LIVE ON ALL THREE TRACKS: phone AUDIO files open in Music player mode — owner tested personal ("it work good"), then shared + plus promoted (all configs = 92). Scripts: publish_v1161.py, publish_v1161_sharedplus.py
>
> `isAudioFile` rides ExternalVideo → Stream/StreamOptions; `PhoneMediaStore` persists it (`"a"`);
> "Open with" reads it from the MIME type, else the extension. `PlayerViewModel` fresh open disables
> the video track for audio files. **`AutoMusicMode`** (`:player`) lets `QueueAutoAdvancer` give a
> following VIDEO its picture back when the mode was automatic; a Music mode the user turned on by
> hand is left alone. Script: `scratchpad/publish_v1161.py` (GitHub dropped the connection once
> before the config write — re-running it is safe, it reuses the release).
>
> ## 📱 2026-11-02 — v1.16.0 (91) LIVE ON ALL THREE TRACKS: phone videos/audio in NourTube — personal tested OK by the owner, then shared + plus promoted the same day (all configs = 91). Scripts: scratchpad/publish_v1160.py, publish_v1160_sharedplus.py
>
> **Owner request:** play every video/audio file on the phone in NourTube's own player (screen
> locked included), opened two ways, with a queue. Design: `docs/superpowers/specs/2026-11-02-phone-media-design.md`.
>
> - **Open with NourTube** — `VIEW` (content/file, `video/*` `audio/*`) and `SEND` (`EXTRA_STREAM`)
>   filters on `MainActivity` → `localMediaOrNull()` → `PhoneMediaOpenViewModel.openIncoming` →
>   player route. Straight to the player, no "replace current video?" prompt.
> - **Library › On this phone** (`phonemedia/PhoneMediaScreen.kt`) — MediaStore video+audio, by
>   folder, newest first, search by name (every word), All/Videos/Audio chips. ⋮ or long-press:
>   Play next (`PlayQueue.addNext`) / Add to queue; a folder has Play all / Shuffle
>   (`PlayQueue.replaceWith` — replaces what was queued). Access = the WhatsApp saver's "All files
>   access" (Android 11+), `READ_EXTERNAL_STORAGE` maxSdk 29 below.
> - **Same playback path as WhatsApp statuses:** `content://` URI → `ExternalVideoRegistry` `ext_` id.
>   **`PhoneMediaStore`** (SharedPreferences, 2000 newest) remembers every played/queued phone file
>   and `rehydrate()`s it in `NourTubeApplication.onCreate` BEFORE the queue is restored — without
>   it a queued phone file is an unresolvable id after a restart. Kept OUT of `TikTokImportedStore`
>   on purpose (that is the Links & Shared list).
> - "Open with" URIs are temporary grants: kept if persistable, else swapped for the MediaStore URI
>   (match on name + size, needs storage access), else session-only.
> - Audio → Music player mode was added in v1.16.1 (above).
> - **Owner confirmed on the phone ("it work good")** before shared/plus were promoted.
>   locked-screen play + controls, queue survives restart, Arabic on the new screen.
>
> ## 🛡️ 2026-10-29 — v1.15.6 (90) published as `latest`, NOBODY forced (all three configs stay at 89)
>
> **The report (found while recording the promo video):** installing the Plus APK from nourtube.live in
> Chrome got Google Play Protect's **"App blocked to protect your device"** with only **Got it**, then
> "App not installed" — no "Install anyway". The website's download was unusable for new users.
>
> **Cause:** `main/AndroidManifest.xml` declared `WhatsAppStatusAccessibilityService` (WhatsApp TEXT
> statuses). Play Protect now blocks browser-sideloaded apps that declare an accessibility service.
>
> **Fix:** the service lives in `app/src/personal/AndroidManifest.xml` only. Plus/Shared hide the
> WhatsApp saver's Text tab (`WhatsAppStatusAccessibilityService.isDeclared` via `queryIntentServices`).
> **Never move the service back into main.**
>
> **Verified on the owner's Honor:** the 90 Plus APK downloaded in Chrome → "App scan recommended" →
> **Scan app** → "This app looks safe" → Install (or More details → "Install without scanning").
> Release `v1.15.6`: Shared + Plus rebuilt at 90 (aapt2: no accessibility), Personal = the live 89 asset
> carried forward (the 90 personal build was killed by low memory; personal needs no change). Live
> `latest` assets re-downloaded and checked; Plus sha256 matches the local build. Script:
> `scratchpad/publish_v1156.py`. Code is **not committed** yet (versionCode 90 in build.gradle.kts).
>
> ### Also done 2026-10-28/29 (not in git)
> - **Website** `website/` → live at **https://nourtube.live** (gh-pages of `nourtubeapk`, Spaceship DNS). The
>   download button serves the **Plus** APK via `releases/latest`. "All features" is generated by
>   `tools/gen_site_features.py`. Never deploy without `website/CNAME`.
> - **Promo video kit** `marketing/promo-video/`: 16-scene Egyptian-Arabic script + ElevenLabs v3 voice-over
>   (`nourtube-voiceover.mp3`, **5:51**, voice Haytham `IES4nrmZdUBHByLBde0P`; `build.py` regenerates one scene with
>   `--only sXX`, key via env `ELEVENLABS_API_KEY`), `timings.json`, `SCRIPT.md`, `VIDEO_PROMPT.md` (for Opus 5.5),
>   and **35+ real screen recordings** in `screens/` described in `screens/SHOTS.md` (what to trim/blur per clip).
>   s15 now matches the v1.15.6 flow: App scan recommended → Scan app → This app looks safe → Install
>   (`screens/s14-s15-install-fixed-v1156.mp4`). The owner is assembling the video with Opus 5.5 in another session.
>
> ### Open for next session
> 1. **Commit** the v1.15.6 change (`app/src/personal/AndroidManifest.xml` new, main manifest, 
>    `WhatsAppStatusAccessibilityService.isDeclared`, `WhatsAppStatusViewModel.textCaptureAvailable`,
>    `WhatsAppStatusScreen` Text tab, versionCode 90) — only when the owner says so. `website/`, `tools/`,
>    `marketing/` are untracked too.
> 2. **Personal 90** was never built (killed by low memory) — personal is unaffected, build it when convenient.
> 3. Shared 90 is not device-tested (same code path as Plus, which is).
> 4. Owner's open offers: swap website mockups for real screenshots; make in-app "Share NourTube" point to
>    nourtube.live; remove Nour TV from `WelcomeScreen.kt` (still advertised); app bug — changing the in-app
>    language keeps the old layout direction (RTL/LTR) until the process restarts.
> 5. Owner's phone: NourTube **Plus 1.15.6** left installed from the install test (uninstall if unwanted). The
>    owner was asked to **delete the ElevenLabs API key** used this session.

_Last updated: **2026-10-29** (see the v1.15.6 banner above). Previous: **2026-09-28**. **LIVE: v1.15.5 (89) forced on ALL THREE TRACKS** (shared+plus promoted the same day at the owner's request; all three assets re-downloaded from `latest` and aapt2-verified at 89). v1.15.5 = Facebook/og titles showed raw `&#x642;` HTML entities instead of Arabic -- `metaContent` in `TikTokModels.kt` now fully decodes (`decodeMetaText`, 2 passes), and saved titles are decoded on read in `parseTikTokVideos`. See the v1.15.5 section below for the cause and what to do if it recurs. v1.15.4 = Facebook links resolve again (see below)._

> ## 🔤 SHIPPED 2026-09-28 — v1.15.5 (89), ALL THREE TRACKS — link titles showed `&#x642;` codes
>
> **Report** (owner, with screenshot of the Links list): Facebook links play again, but the title
> shows unreadable symbols, e.g. `#reels #coffee #&#x642;&#x6...` and `&#x627;&#x646;&#x627;...`,
> in the list **and** in the mini player. The owner wants the title exactly as on Facebook/Instagram,
> **without breaking the link that now plays**.
>
> **Cause:** those are **HTML numeric character references**. Facebook writes every non-ASCII
> character of `<meta property="og:title" content="...">` as `&#xHHHH;` (`&#x642;` = ق). The
> title comes from `parseOgVideo` → `metaContent` in `app/.../tiktok/TikTokModels.kt`, which only
> undid `&amp;` `&quot;` `&#39;`. So Arabic (and emoji, accented letters) reached the UI raw. The
> playback path was never involved. `parseFacebookVideoUrl` titles its result "Facebook video", and
> `CobaltResolver` uses the filename. **`og:title` via `metaContent` is the only source of these
> titles** (grep `og:title` to re-check).
>
> **Fix (2 places, nothing on the resolve/play path changed):**
> 1. `metaContent` now returns `decodeMetaText(content)`. That calls the existing, unit-tested
>    `decodeHtmlEntities` (`extractor-impl/.../HtmlEntityDecoding.kt`: decimal, hex, and the common
>    named entities) **up to twice**, because some pages double-escape (`&amp;#x642;`: one pass
>    only gets back to `&#x642;`).
> 2. **Old saved rows heal on read.** `parseTikTokVideos` (`TikTokFavoritesStore.kt`, used by both
>    the Imported and Favorites stores) runs `decodeMetaText` over `desc`. Items saved by ≤ v1.15.4
>    fix themselves with no re-share and no migration. The mini player picks the new title up
>    because `LinksViewModel` re-registers titles from the store (`registry.rehydrate` / `register`).
>
> **Tests:** `TikTokModelsTest`: Facebook hex title → Arabic, double-escaped title, and old saved
> JSON healing on read. Commits `bc5da0764f` (fix), `eb05e936c2` (personal 89), `665f3eadaa`
> (shared + plus 89).
>
> **If it comes back:**
> - Titles with `&#...;` or `&amp;...` **from a new source** (TikTok, X, another resolver, a new
>   scraper): run that field through `decodeMetaText`/`decodeHtmlEntities` **where it is parsed**.
>   Don't write another decoder or another hand-rolled `.replace("&amp;", "&")` chain. That chain
>   caused this bug.
> - A named entity still showing (e.g. `&hellip;`, `&rsquo;`): add it to `NAMED_HTML_ENTITIES` in
>   `HtmlEntityDecoding.kt` and add a test. Only the common six are there on purpose.
> - Keep it JVM-pure. **Do not use `android.text.Html.fromHtml`**: the tests run on the plain JVM.
> - The title shows `facebook_1724...`: that is **not** this bug. The page gave no `og:title` at all,
>   so a fallback name was used.
> - Don't decode YouTube/NewPipe titles: they are plain Unicode (see the KDoc in
>   `HtmlEntityDecoding.kt`), and decoding could corrupt a real title containing `&amp;`.

> ## 🔗 SHIPPED 2026-09-28 — v1.15.4 (88), ALL THREE TRACKS — Facebook links resolve again
>
> **Report:** *"Facebook links stopped working again — copying a video link or sharing it to NourTube."*
> **Not a regression in the app.** Two upstream changes at once, measured 2026-09-27:
>
> | Layer | Measured |
> |---|---|
> | Share-link expansion (`facebookexternalhit` agent) | still works: `share/v/1CfuECrRNt` → 302 → `/reel/4683283088658769/` |
> | cobalt `co.otomir23.me` (only anonymous default) | `error.api.fetch.empty` for **every** Facebook URL form |
> | Facebook page without `Sec-Fetch-Mode: navigate` | **HTTP 400** (any UA, any host, with or without query) |
> | …with it | 200, but only **~35–40%** carry `og:video` (the rest: a stripped variant, no MP4 anywhere) |
>
> **Fix:** `TikTokSource.facebookPage` fetches the page through **OkHttp** with browser navigation
> headers (`BROWSER_NAVIGATION_HEADERS`) and retries up to `FACEBOOK_SCRAPE_ATTEMPTS = 8` times,
> alternating `m.` and `www.`. **The JDK `HttpURLConnection` silently drops `Sec-Fetch-*`** (proved
> via httpbin: `Upgrade-Insecure-Requests` arrived, no `Sec-Fetch-*` did) — that is why OkHttp and
> not the shared `get()`. Proven live 5/5 through `resolveLinkOutcome` on the owner's link: fbcdn
> MP4, `ftyp`, 4–10 s. **Device-confirmed by the owner** on personal, then shared + plus promoted to
> 88 the same day; all three assets re-downloaded from `latest` and aapt2-verified at 88.
>
> ### 🛠️ RUNBOOK — "Facebook links stopped working" (it WILL happen again)
>
> This is the **fourth** time (v1.11.9, v1.11.13, v1.11.15, v1.15.4). Every time the cause was
> outside the app code that last touched it. **Measure before editing anything** — each step below
> is one command and tells you which layer broke.
>
> **The chain** (`ResolverEngine.resolveDetailed` → `resolveLinkOutcome`):
> `share/v/<id>` or `fb.watch` → **① expand** (`UrlExpander`, browser UA then `facebookexternalhit`)
> → canonical `/reel/<id>/` → **② cobalt** (`CobaltResolver`, `ResolverSettingsStore.DEFAULT_INSTANCES`)
> → if that fails **③ page scrape** (`TikTokSource.resolveGenericUrl` → `facebookPage` →
> `parseFacebookVideoUrl` / `parseOgVideo`) → **④ the fbcdn MP4 plays**.
>
> **Step 0 — the owner's phone, first.** Settings ▸ Link resolver ▸ "Resolver instances" must be
> **empty**. A video URL pasted there replaces every cobalt server; the signature is Facebook,
> Instagram, X *and* TikTok failing together. (v1.11.13 rejects it, but check.)
>
> Get a fresh public share link from the owner (or reuse `https://www.facebook.com/share/v/1CfuECrRNt/`,
> the reel `4683283088658769`, while it lives). Then, in Git Bash:
>
> ```bash
> UA="Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
> # ① expansion: expect 302 -> /reel/<id>/ on the crawler line
> for a in "$UA" "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"; do
>   curl -s -o /dev/null -m 15 -A "$a" -w "%{http_code} %{redirect_url}\n" "https://www.facebook.com/share/v/<ID>/"; done
> # ② cobalt: expect "status":"tunnel" or "redirect"
> curl -s -X POST -H "Accept: application/json" -H "Content-Type: application/json" \
>   -d '{"url":"https://www.facebook.com/reel/<REEL>/"}' https://co.otomir23.me
> # ③ page scrape: run 5x, expect og:video in some of them
> for i in 1 2 3 4 5; do curl -s -L -m 20 -A "$UA" -H "Sec-Fetch-Mode: navigate" \
>   "https://www.facebook.com/reel/<REEL>/" | grep -c 'og:video"'; done
> ```
>
> | What you see | Broken layer | What to do |
> |---|---|---|
> | ① no 302 for either agent | expansion | Try other agents (desktop Chrome, `Twitterbot`, `WhatsApp/2`) and add the working one to `EXPANSION_USER_AGENTS`. `firstRedirect` is unit-tested. |
> | ② `auth.jwt.missing` / `auth.key.missing` / connection refused / 5xx | cobalt instance dead or keyed | Find a new **anonymous** instance (POST test above must answer `tunnel`/`redirect`) and put it in `DEFAULT_INSTANCES`. Keyed instances do not belong there. Not fatal on its own — ③ is the fallback. |
> | ② `error.api.fetch.empty` / `fetch.fail` | cobalt's Facebook extractor broke | Nothing to fix app-side — ③ must carry it. |
> | ③ **HTTP 400** even with `Sec-Fetch-Mode` | Facebook tightened its bot check again | Add more real-browser headers to `BROWSER_NAVIGATION_HEADERS` (`sec-ch-ua`, `sec-ch-ua-mobile: ?1`, `sec-ch-ua-platform: "Android"`, `Sec-Fetch-User: ?1`) and re-measure. |
> | ③ 200 but **0 of 5** carry `og:video` | Facebook moved the video out of the page | `grep -oE '"[a-z_]+":"https:\/\/[^"]*fbcdn[^"]*\.mp4'` on a saved page; add any new key name to `parseFacebookVideoUrl`. |
> | ③ **some** carry it | working — flaky by design | Raise `FACEBOOK_SCRAPE_ATTEMPTS` if the hit rate has dropped. |
> | all of ①–③ pass in curl, still fails in the app | the request the **app** sends differs | Remember the JDK drops `Sec-Fetch-*`. Point the request at `https://httpbin.org/headers` to see what really leaves. |
>
> **Prove it with the app's own code before shipping** — a throwaway test in
> `app/src/test/kotlin/com/nourtube/app/resolver/` calling `resolveLinkOutcome(...)` with the real
> `UrlExpander()::expand` and `TikTokSource()::resolveGenericUrl` (cobalt stubbed to its live
> failure), then a `Range: bytes=0-15` GET of the returned `playUrl` expecting `ftyp`. Run 5×, delete
> the test. (Runs on the JVM, so the headers go through OkHttp exactly as on the phone.)
>
> **Traps met this round:** `scratchpad/carryforward/` holds stale **84** shared/plus builds — always
> download the live shared/plus assets from `releases/latest/download/` and aapt2-check them. Never
> pipe a publish script into `head`: SIGPIPE killed it after 2 of 3 uploads, leaving `latest`
> briefly without the Plus APK. Building all three flavours at once ran the machine out of memory —
> build one flavour at a time.

> ## 🌍 SHIPPED 2026-08-29 — v1.15.3 (87), ALL THREE TRACKS — Arabic that is actually Arabic
>
> ### The report
>
> Two screenshots from a phone set to Arabic: the **YouTube per-video action menu** entirely in
> English (Play · Download · Go to channel · Start playing in the background · Start playing in a
> popup · Add to playlist · Enqueue · Add to Watch Later · Like · Not interested · Don't recommend
> channel), and the **Live TV / category screen** mixed — "Search in categories", "Continue
> Watching", "Recently Added", "Categories", and the whole bottom bar. Then: *"i need to make arabic
> for any think not only this list"*.
>
> ### It was never a missing translation — it was three faults
>
> | # | Fault | Why it looked like a translation bug |
> |---|---|---|
> | 1 | **Hard-coded English literals in Kotlin.** | Nothing to translate: `VideoOption("play", "Play", …)` cannot be reached by any `values-ar/` entry. |
> | 2 | **`ViewModel`s building finished sentences.** A ViewModel has no `Context` and so cannot see the chosen language. | The login errors, the player's failure text, the TikTok and football empty states were frozen in English. |
> | 3 | **Only `MainActivity` was locale-wrapped.** Services and the Application build their own contexts. | Every notification stayed in the phone's language — not yet reported, but next. |
>
> ### What changed
>
> | Area | Change |
> |---|---|
> | Strings | **965 strings across 7 modules**, each with an Arabic entry (`app` 713, `player` 68, `feature-browse` 67, `core-ui` 53, `feature-library` 30, `feature-downloads` 20, `vip-ui` 14) |
> | Locale | `AppLocaleWrapper` (`:core-ui`, so `:player` can reach it) now wraps the **Application** and all four text-showing Services, not just the Activity; `setLocales` + `setLayoutDirection` for RTL |
> | ViewModels | resource ids in state (`VideoOption.labelRes`, `ShowSnackbar(messageRes)`, `PlayerUiEvent.Message(textRes)`, `NavStyle`/`PlayerSkin`/`SubscriptionsTab`/`MobileQuality`/`SettingsSection`/`SendSpeed` label ids) and the new **`UiText`** for anything richer |
> | Failures | `:core-common` keeps its English wording (**the desktop build compiles it**); `:core-ui`'s `NetworkFailureStrings` holds the translated version, and `AppError`/`PlayerUiState.Error` now carry the `NetworkFailureKind` so a screen can pick it |
> | Provider data | **IPTV category names are never translated** — `IptvLabels` is the seam: a resource id for our five buckets, `null` (and the portal's own name) for everything else |
>
> ### Guards added
>
> - `StringResourcesTest` — en/ar parity in every module, no stranded or duplicate keys, **format
>   specifiers must match** (a mismatch crashes only in Arabic, only on that screen), and no Arabic
>   value left as English.
> - `LocalizedScreensTest` — **repo-wide**: zero user-facing English literals in any UI module,
>   outside a named allowlist (the NourTube wordmark, the three build-edition names). Also pins the
>   provider-data rule and every Service's `attachBaseContext`.
> - `AppLocaleTest` — Arabic is RTL, and `:app`/`:core-ui` agree on where the setting is stored.
>
> Full write-up, including **what is deliberately still English**: **`docs/LOCALIZATION.md`**.
>
> ### Gates
>
> | Gate | Result |
> |---|---|
> | Unit tests: `:app:testPersonalDebugUnitTest` + every other module's debug unit tests | ✅ **1,413 tests / 139 classes / 0 failures** |
> | (`gradlew test` — all variants — was NOT completed: killed to start the release build) | ⚠️ debug variants only; release-variant unit tests unrun |
> | Repo-wide localization guard | ✅ **0** user-facing English literals outside a named allowlist |
> | en/ar parity, all 7 modules | ✅ **965 / 965**, no stranded or duplicate keys, format specifiers match |
> | `assemblePersonalRelease` | ✅ `BUILD SUCCESSFUL` (12m 18s) |
> | `assembleSharedRelease` + `assemblePlusRelease` | ✅ `BUILD SUCCESSFUL` (25m 07s) |
> | Arabic **inside each shipped APK** (`aapt2 dump resources`) | ✅ **1,193 strings with an `(ar)` value** in all three |
>
> ### Published — verified from the server, not from local build output
>
> ```
> update.json         -> 87   kill=false   NourTubeV1-arm64-v8a.apk         sha d48e5bbc…  (was 86)
> update-shared.json  -> 87   kill=false   NourTubeV1-Shared-arm64-v8a.apk  sha d7e6969c…  (was 84)
> update-plus.json    -> 87   kill=false   NourTubeV1-Plus-arm64-v8a.apk    sha ebb7f033…  (was 84)
> ```
>
> All three `releases/latest/download/…` URLs return **HTTP 200**, and the Personal APK
> re-downloaded from the server hashes **identically** to the local build that passed the gates. The
> three flavours have three distinct hashes, and none matches the stale build that was sitting in its
> output folder. Commit `63988be844`; release `v1.15.3` on `Eslamfoka/nourtubeapk`.
>
> ### Two things a future session must know
>
> **The `latest` URL is shared by all three tracks.** Every config downloads through
> `releases/latest/download/…`, so a genuinely Personal-only release would 404 the Shared and Plus
> links — **including the install QR**, which hands out the Shared APK. When publishing one track,
> either carry the other two assets forward into the new release or do not make it `latest`. This
> round the Personal release carried the v1.15.2 Shared/Plus binaries forward for exactly that
> reason, until the owner approved all three.
>
> **Replace the asset BEFORE raising `min_version_code`.** The other order tells a phone "you must
> update" while the download still serves the old build: it installs, is still below the required
> code, and is stuck in a forced-update loop it cannot leave. The publish script failed partway this
> round (a bad line), and because of that ordering it failed *safely* — the Shared APK was already
> replaced but the version had not moved.
>
> ### Device-confirmed
>
> **2026-08-29, owner, HONOR VNE-N41, installed over v1.15.2 as an update.** Arabic correct in the
> YouTube action menu, Live TV / IPTV categories and search, the bottom navigation and Settings.
> **RTL correct. English mode correct with LTR.** IPTV provider category names unchanged — which is
> the half that could not be proven by any test here, since it depends on what a real portal sends.
>
> Published *before* that check, on the owner's repeated request; the gates and the APK resource
> table were the only evidence at publish time. It happened to be fine. The order to prefer is still
> device-first — see the shared/personal update rule.

> ## 💥 SHIPPED 2026-08-26 — v1.15.2 (86), PERSONAL ONLY — the app dying while you watch
>
> ### Gates
>
> | Gate | Result |
> |---|---|
> | `testPersonalDebugUnitTest` (the whole `:app` module — the only one touched) | ✅ **855 tests / 85 classes / 0 failures** |
> | Regression tests red on the old behaviour | ✅ **5 of 8 failed**, then green after restoring the fix |
> | `assemblePersonalRelease` | ✅ `BUILD SUCCESSFUL` (23m 15s, tests + R8 in one run) |
>
> ### Verified LIVE from the server, not from local build output
>
> ```
> raw update.json          -> 86   kill=false   NourTubeV1-arm64-v8a.apk
> raw update-shared.json   -> 84   (untouched)
> raw update-plus.json     -> 84   (untouched)
> ```
>
> All three `releases/latest/download/…` URLs return **HTTP 200**, and the **sha256 of the published
> personal APK matches the local build** whose `output-metadata.json` reads `versionCode=86
> versionName=1.15.2` — so what is live is provably the binary that passed the gates, not the stale
> Aug-23 APK that was still sitting in the output folder when the build started.
>
> Commits `dd5ab3702e` (the fix) and `093b993e3b` (`update.json` → 86).

>
> ### The owner's report
>
> *"the app auto stop and if i watch video appear like that"* — the screenshot is the player's own
> **"The connection timed out — your IPTV portal took too long to answer"** overlay — *"and after
> that see me app not response and aske me wait or stop app and then force stop"*, followed by the
> crash the app records for itself on the next launch:
>
> ```
> NourTube 1.15.1 (build 85) · 2026-08-25 15:27:28 · thread "main"
> Android 12 · HONOR VNE-N41
> android.app.ForegroundServiceDidNotStartInTimeException: Context.startForegroundService() did not
>   then call Service.startForeground(): ServiceRecord{… com.nourtube.app/.iptv.IptvPlaybackService}
> ```
>
> Not two bugs. **One blocked thread, reported twice** — once by Android's "isn't responding" dialog,
> once by the crash that followed it.
>
> ### The cause — libVLC teardown on the main thread
>
> `MediaPlayer.stop()`, `setMedia()` and `release()` are **synchronous** in libVLC 3.x: each joins
> the input/demux thread and hands the hardware decoder back before returning. On a portal that has
> stopped answering — the exact state the overlay in the screenshot reports — that thread is sitting
> in a network read `:http-reconnect`/`:http-continuous` keeps retrying, and HW decode teardown on
> this class of device adds seconds more. **Every one of those calls ran on the main thread.**
>
> The fatal ordering was in `IptvPlayerScreen`'s `ON_STOP` — leaving the app while a stream plays:
>
> | | |
> |---|---|
> | 1 | `ContextCompat.startForegroundService(…)` — Android now gives the app **10 seconds** to answer with `startForeground()` |
> | 2 | **the very next line**: `mediaPlayer.stop()` — main thread blocked |
> | 3 | `IptvPlaybackService.onStartCommand`, the only place `startForeground()` is called, is dispatched **on that same thread** and never gets a turn |
> | 4 | deadline expires → Android throws into the main looper → process killed |
>
> That is why the trace contains **no NourTube frames at all**. `onPlayInBackground` ("Keep playing")
> is the second route to it: `startForegroundService` → `popBackStack()` → the screen's `onDispose`
> → `stop()` + `release()`, same block, same thread.
>
> **What it is NOT.** Not the v1.11.4 `:player` fix — that one is Media3's, in a different service,
> and its watchdog would not have helped here: a watchdog posted to a blocked main thread is blocked
> too. Not a foreground-service-start restriction either; that throws a different exception.
>
> ### What changed
>
> | Area | Change |
> |---|---|
> | `VlcWorkQueue.kt` (new) | One serial off-main queue per MediaPlayer. Steps run one at a time, in order (libVLC needs stop → set-media → play); separate players never wait on each other. Logs any step that blocks ≥2s to `adb logcat -s IptvVlcWork` |
> | `IptvPlayerScreen` | `open` / `handoff-stop` / `dispose` all queued. `detachViews` stays on main and stays first — it is a view call, and it must happen before Compose removes the layout or the framework's own surface teardown is what waits for libVLC |
> | `IptvPlaybackService` | Same for its `teardown` and `open`. It already posted its notification before touching the player, so the service was never the offender — it just never got a turn |
> | `IptvLiveScreen`, `IptvMultiScreen` | Same defect, same fix. Multi-Screen was the worst case: four cells, four blocking teardowns on main on the way out of the grid |
> | Position reads | The 500ms poll, the 1s notification ticker, `refreshTracks`, and the audio-focus callbacks now **skip a tick while the queue is busy**. `time`/`length` take the same libVLC lock a `stop()` holds — polling them would have put the freeze straight back on main |
> | Stall watchdog | The play effect uses `await`, not `post`, so its 15s starts when libVLC really begins opening. Otherwise returning from a background hand-off could count a *previous* stream's teardown against the new one and report a timeout that never happened |
>
> ### The tests were proven to fail before the fix
>
> `post()` was temporarily reverted to run its block **inline on the calling thread** — the exact
> shape of the pre-fix code — and `VlcWorkQueueTest` re-run against it: **5 of 8 red**, including
> *"a step that blocks does not block the caller"*, *"steps never run on the calling thread"* and
> *"await does not block the calling thread while it waits"*. The real implementation was then
> restored and the 8 go green. A regression test that has never been seen red is not a regression
> test.
>
> ### Two things deliberately NOT done
>
> - **The `MediaSession` bug next door was left alone.** `start()` builds the session, then
>   `playStream()` calls `teardown()`, which releases it — so the notification's seek bar and
>   elapsed time have been dead since Round 15. Real, separate, and not what the owner reported.
> - Notification pause/play/seek still call libVLC inline. They are user actions on a stream that is
>   playing, and they have to take effect; the automatic, unattended calls were the problem.
>
> ### ⚠️ DEVICE TESTING IS OWED
>
> The reproduction needs a portal that stalls mid-stream, which cannot be staged from here. **Ask
> the owner whether the app still freezes when leaving a stalled stream.**
>
> ## 📺 SHIPPED 2026-08-23 — v1.15.1 (85), PERSONAL ONLY — Live TV fullscreen
>
> ### The owner's report
>
> Open Arabic Sports → the channel plays in the Live screen's **mini preview** → tap **fullscreen**
> → black screen, spinner, forever → **back** → the channel plays fine in the mini preview again.
>
> ### The cause — a VOD fix applied to live streams
>
> Three players open the identical Xtream live URL. Only one failed:
>
> | Player | Options | Live |
> |---|---|---|
> | Mini preview | `network-caching`, `http-user-agent` | ✅ |
> | Multi-Screen cell | `network-caching`, `http-user-agent` | ✅ (2–4 at once) |
> | **Fullscreen** | same **+ `:http-reconnect` + `:http-continuous`** | ❌ endless buffer |
>
> Those two came from **v1.11.6 (70)**, commit `cef1672d39`, *"a dropped connection is not the end
> of the film"* — a **VOD** fix. Xtream VOD is progressive HTTP and libVLC read a dropped transfer
> as a clean EOF, ending films mid-scene; `http-continuous` makes it re-issue a **ranged** request.
> **A live `.ts` stream has no end and no range support**, so on live those options ask the HTTP
> module to resume the unresumable and the initial open never completes.
>
> **Multi-Screen is what killed the obvious alternative.** The first suspicion was two concurrent
> connections (preview + fullscreen) against a one-connection account. Multi-Screen plays four live
> channels at once and works, so the account permits concurrency. Don't re-investigate that.
>
> ### What changed
>
> | Area | Change |
> |---|---|
> | `IptvMediaOptions.kt` (new) | `iptvMediaOptions(isLiveChannel)` owns the live/VOD split. **Catch-up counts as VOD on purpose** — it is a recorded, range-serving window, exactly like a film |
> | `IptvPlayerScreen` | Uses it, keyed on `vm.isLiveChannel` — which already existed and simply wasn't consulted |
> | `IptvLiveScreen`, `IptvMultiScreen` | The two players that were always right now call the same function. **Byte-identical options to before**; they just stop being a third and fourth copy |
> | Null `streamUrl` | Used to `return@LaunchedEffect` **before the stall watchdog was armed** — a second, independent route to a permanent spinner with no timeout and no error. Now it arms the watchdog and explains itself |
> | Stall message | Uses the shared `NetworkFailure` vocabulary instead of always guessing *"the channel may be offline"* — which was false for this very report |
>
> ### The tests were proven to fail before the fix
>
> `IptvMediaOptionsTest` (7 tests) was run against a deliberately restored pre-fix
> `iptvMediaOptions`, and **3 failed**, including *"a live channel does not get the VOD reconnect
> options"*. The fix was then restored. A regression test that has never been seen red is not a
> regression test.
>
> ### Gates — 2026-08-23
>
> | Gate | Result |
> |---|---|
> | `gradlew test` (full Android suite) | ✅ **6,354 tests / 0 failures** (24m 28s) |
> | Regression tests fail on old behaviour | ✅ 3 of 7 red, then green after restoring the fix |
>
> ### ⚠️ DEVICE TESTING IS STILL OWED — this was NOT verified on hardware
>
> Playback in the mini preview, fullscreen, Multi-Screen and one movie/episode could not be
> verified from here; they need a real device against the portal. **Ask the owner for results
> before treating this as confirmed.** The build and the option sets are proven; "the channel
> actually plays fullscreen" is not.
>
> ### Verified LIVE from the server, not from local build output
>
> ```
> raw update.json          -> 85   kill=false   NourTubeV1-arm64-v8a.apk
> raw update-shared.json   -> 84   (untouched)
> raw update-plus.json     -> 84   (untouched)
> ```
>
> All three published assets were **re-downloaded** from `releases/latest/download/` and read with
> `aapt2`:
>
> | Asset | Reads |
> |---|---|
> | `NourTubeV1-arm64-v8a.apk` | `versionCode='85' versionName='1.15.1'` |
> | `NourTubeV1-Shared-arm64-v8a.apk` | `versionCode='84' versionName='1.15.0-shared'` |
> | `NourTubeV1-Plus-arm64-v8a.apk` | `versionCode='84' versionName='1.15.0-plus'` |
>
> So shared and plus still resolve to **their own live 84 build** — nobody on those tracks is
> prompted, and nobody is pushed backwards.
>
> ### Publishing note that MUST NOT be got wrong
>
> Shared and plus are **LIVE AT 84** (promoted 2026-08-21), so the assets kept aside for
> re-attachment are the **84** binaries in `scratchpad/keep_v1150` — not the 77 ones the previous
> round used. Every config points at `releases/latest/download/…`, so attaching 77 here would push
> every shared/plus user **backwards** on their next update.

> ## 🖥️ SHIPPED 2026-08-23 — DESKTOP slice 2 of 3: feed, queue, kids mode, football
>
> Design: `docs/superpowers/specs/2026-08-23-desktop-parity-design.md` (slice 2 boundary section).
> **Slice 3 (DLNA cast, Facebook/Instagram resolver) is not started.**
>
> ### 🔴 THE ANDROID APP WAS EDITED THIS ROUND — pure refactors only, but read this
>
> Slice 1 promised no Android module would be modified. Slice 2 could not keep that promise without
> duplicating the logic that most needs a single definition, so **the owner was asked and chose to
> split the Android files instead.** Seven pure halves were moved into their own files. Same package
> every time, so **no call site changed**:
>
> | Phone file | Pure half extracted to | Why it mattered |
> |---|---|---|
> | `KidsChannels.kt` | labels → `KidsCategoryLabels.kt` | The 38-channel allowlist decides what a child may watch. A second copy would drift silently |
> | `SubscriptionsFeedAssembly.kt` | `SubscriptionsFeedRules.kt` | What "last 24 hours" and "New" mean |
> | `VideoCard.kt` | `FeedBadge.kt` | The badge enum; the card drags in Coil |
> | `PlayQueuePersistence.kt` | `PlayQueueCodec.kt` | How a saved queue is written |
> | `FootballFollowStore.kt` | `FootballFollowMatching.kt` | Competition list + the id-vs-name matching |
> | `FootballRepository.kt` | `FootballLiveMerge.kt` | `mergeLive` |
> | `FootballDetailViewModel.kt` | `TeamForm.kt` | `teamForm` |
>
> `KidsCategory` lost its `@StringRes` parameter — the label is now looked up by
> `kidsCategoryLabelRes(category)`. The **only** call site was `KidsModeUi.kt:229`.
>
> **The phone was NOT released this round.** The refactor sits in the repo until the next phone
> round. `gradlew test` (full Android suite) was run to prove it behaviour-preserving.
>
> ### What the desktop gained
>
> | Feature | Note |
> |---|---|
> | **24h subscriptions feed + New category** | Cached to `~/.nourtube-desktop/feed.json`, refreshed in the background, cache-first on launch. Opened videos leave the feed (`watched.txt`) |
> | **Play queue + autoplay** | `PlayerControlBar.kt` has said *"desktop has no play queue yet"* since v1.9.5 with shuffle and next dimmed. **No longer true.** Autoplay hangs off a new libVLC `finished` event |
> | **Kids mode, both flavours** | Allowlist + PIN + default-closed destination rule, all the phone's |
> | **Football** | Fixtures + **the channel picker**, which works here because `findMatchChannels` takes plain candidates that the desktop's `IptvChannel` maps onto |
>
> ### Two decisions the owner made, worth not re-litigating
>
> - **The football key is NOT bundled on desktop.** The phone's key is 100 requests/day; two devices
>   sharing it starve each other. Desktop defaults to TheSportsDB free and takes a key in Settings.
> - **Kids mode ships in both desktop flavours**, not shared-only.
>
> ### Bounded concurrency is load-bearing, again
>
> The feed refresher fetches `FEED_FETCH_CONCURRENCY` (4) channels at a time — the phone's own
> constant, **moved into the shared rules file this round** precisely so the desktop cannot pick a
> different number. The desktop has 61 bundled subscriptions; an unbounded refresh would be a
> 61-request burst, which is the pattern already recorded as having got the owner's IP throttled.
>
> ### Gates — 2026-08-23
>
> | Gate | Result |
> |---|---|
> | Desktop `gradlew test` | ✅ **272 tests / 0 failures** (212 inherited from Android **unchanged** + 60 desktop) |
> | Android `gradlew test` (full suite) | ✅ `BUILD SUCCESSFUL` — the refactor is behaviour-preserving |
> | Desktop `runSmokeTest` (live) | ✅ incl. feed: 16 videos from 3 channels, all dated, survives reload, 8 in the 24h window |
> | `createDistributable -Pflavor=personal` | see the round's delivery note |
>
> ### ⚠️ A trap worth remembering: `Copy` vs `Sync`
>
> `sharedCoreSources` started as a `Copy`, and a file removed from the include list **kept compiling
> from a stale snapshot in the generated tree**. Both shared-source tasks are now `Sync`. If a shared
> file is ever dropped and the build still sees it, this is why.
>
> ### Still open from slice 1, still not caused by this work
>
> - **`TikTok.search("football")` returns 0** while trending returns 20+. `TikTok.kt` untouched again.
> - **OpenVPN not installed on this PC** — environmental.

> ## 🖥️ SHIPPED 2026-08-23 — DESKTOP v1.15.0 — slice 1 of 3: honest failures, and YouTube above 360p
>
> The owner asked for the desktop brought up to date with the phone ("at least personal version"),
> and chose to commit to **all three slices in sequence**. Design:
> `docs/superpowers/specs/2026-08-23-desktop-parity-design.md`. **Slices 2 and 3 are not started.**
>
> ### ⚠️ A correction to carry forward
>
> It is **not** true that the phone resolves adaptive video plus separate audio. `NewPipeStreamResolver`
> uses `streamInfo.videoStreams` — the progressive-**muxed** list (`:158` and `:177`). The phone is
> capped where YouTube stopped publishing muxed streams: usually 360p, sometimes 720p. Don't design
> against the belief that the phone is already doing better.
>
> ### What was actually wrong on the desktop — two bugs the phone never had
>
> | Bug | Detail |
> |---|---|
> | Every YouTube failure swallowed | All four `YouTube.kt` functions ended `.getOrDefault(emptyList())`. A VPN-rejected exit address, a timeout and a private video all rendered as an empty list with no message — worse than the phone, which at least printed a wrong sentence |
> | Player took the FIRST stream | `videoStreams.firstOrNull()`, not `bestVideoStream`. 360p in practice, and no quality selector |
>
> ### Measured live, not asserted
>
> ```
> 13 qualities — "90's Chill Lofi ☕️ Study Music Lofi Rain"
> best = 2160p, starts on 1080p
> 12 adaptive of 13
> ```
>
> **libVLC is why the desktop can beat the phone here.** `:input-slave=` joins a video-only track to
> a separate audio track as one item; Media3 would need a different mechanism. Falls back to the best
> muxed stream if no pair exists or VLC errors, so it can never be worse than before.
>
> Starts at **1080p, not the maximum**, on purpose — libVLC decodes in software on the owner's PC and
> starting every video at 4K trades "it plays" for "it stutters". The quality selector reaches higher
> and resumes at the current position (`:start-time=`) instead of restarting the video.
>
> ### 🔒 The new shared-source constraint — READ BEFORE EDITING core-common / core-model / extractor-impl
>
> `desktop/build.gradle.kts` gained **`sharedCoreSources`**, which compiles **eight pure-Kotlin files
> straight out of the Android modules** (the same trick `qrCodecSources` already used for the QR
> codec): `NetworkFailure.kt`, `VpnState.kt`, `AppResult.kt`, `AppError.kt`, `Stream.kt`,
> `StreamOptions.kt`, `ExtractionFailureClassification.kt`, `StreamSelection.kt`.
>
> **An `android.*` import in any of those eight breaks the desktop build.** The failure shows up in
> the desktop build, not in the module that caused it.
>
> `sharedCoreTestSources` additionally compiles the Android modules' own tests for those files and
> runs them against the desktop **unchanged** — that is the anti-drift proof, not a nicety.
>
> ### Also in this round
>
> - **`StreamUrlCache` + `NetworkWatcher`** — the phone shipped `invalidate()` with **zero callers**
>   and nothing watching the network. Here the watcher is wired in `Main.kt` and **polls adapters**,
>   because a plain JVM app has no `ConnectivityManager`.
> - **libVLC's error event is handled** — nothing handled it before, so the whole playback stage
>   failed silently. Re-resolves **once** with `forceRefresh`.
> - **Extractor timeouts 10s → 20s** — the same bare-OkHttp-defaults trap v1.15.0 fixed on the phone.
> - **IPTV** — `get()` returned a bare `null` for everything, so a portal refusing the tunnel read as
>   *"check the server, username and password"*. Now only a real credential rejection says that.
> - **`VpnState` enum renamed `VpnConnectionState`** — the shared interface is also called `VpnState`
>   and the two shadowed each other in one package.
> - **`desktopWording()`** rewrites "Tap to try again" → "Click" at **display time**. Editing the
>   shared file would change what the **phone** says.
> - Desktop version **1.1.0 → 1.15.0**, tracking the phone.
>
> ### Gates — 2026-08-23
>
> | Gate | Result |
> |---|---|
> | `gradlew test` (NEW — desktop had no test source set at all) | ✅ **86 tests / 0 failures** (54 inherited from Android **unchanged** + 32 desktop) |
> | `gradlew runSmokeTest` (live) | ✅ IPTV login, 66 categories, YouTube 2160p, bad-id classified failure, download queue serial |
> | `createDistributable -Pflavor=personal` | ✅ 331 MB app image, libVLC bundled |
> | App actually launches | ✅ window "NourTube — Personal", 215 MB resident |
>
> **Delivered:** `desktop/dist/NourTube-Personal-v1.15.0-windows.zip` (170.8 MB, portable, no install,
> no Java, no VLC needed). Desktop is still **not** auto-updated and has **no `update.json`**.
>
> ### 🔴 Two pre-existing failures this run surfaced — NOT caused by this work, NOT fixed
>
> - **`TikTok.search("football")` returns 0 videos** while `TikTok.trending()` returns 21. `TikTok.kt`
>   was not touched this round. Worth a look in slice 2.
> - **OpenVPN not installed on this PC** — environmental; the smoke test already says so and the app
>   tells the user to install it.
>
> ### Slices 2 and 3 — designed boundary, not started
>
> - **Slice 2 (catch up the phone):** play queue + autoplay (desktop has none — `PlayerControlBar.kt:69`),
>   24h feed + New category, channel ordering, opened-videos-leave-feed, Kids Mode, football scores.
> - **Slice 3 (never existed on desktop):** Cast to TV over DLNA, Facebook/Instagram resolver.
> - **Not portable:** Chromecast (Android Cast SDK), voice search (no free bundled Windows recogniser),
>   restart-after-update (desktop isn't auto-updated), WhatsApp saver (already dropped).

> ## ✅ SHIPPED 2026-08-21 — v1.15.0 (84), PERSONAL ONLY — the device-level VPN round
>
> **The owner's report:** with an external VPN app running, YouTube videos would not play inside
> NourTube, while the app itself — and YouTube inside the app's own browser tab — kept working.
> IPTV failed too.
>
> ### The cause, MEASURED on the owner's device through the tunnel — not inferred
>
> ```
> exit address : 178.105.208.231  (Hetzner Online GmbH, Germany — a datacenter range)
> POST https://www.youtube.com/youtubei/v1/player   ->  HTTP 200
>   "status": "LOGIN_REQUIRED"
>   "reason": "Sign in to confirm that you're not a bot"
> ```
>
> **YouTube refuses the VPN server's exit address.** Everything else was probed and came back
> clean: DNS resolved, TLS valid (TLS 1.3, Google Trust Services), ports 80/443/8080/8000/2082/25461
> all reachable through the tunnel, no redirects, and the User-Agent theory re-disproven (206 to
> Media3's UA, to no UA, and to an Android-YouTube UA alike).
>
> **The app cannot make that video play.** Clearing the verdict needs a login, which is out of
> scope. What v1.15.0 fixes is that the app reported the *wrong reason* and gave advice that could
> not work. Tell the owner: switch the VPN app off "Auto Select Server" and try specific servers.
>
> **Why the browser tab works, and why that confirms it:** the browser is a WebView carrying
> Google's cookies, so the bot check never runs. The extractor has no cookies by design. Same
> tunnel, different verdict — exactly what an IP-reputation check does.
>
> ### Why the message was wrong
>
> NewPipeExtractor turns that response into `SignInConfirmNotBotException`, which extends
> `ParsingException` → `ExtractionException` and is **not** a `ContentNotAvailableException`.
> `videoDetailsErrorMessage` tested those two in that order, so the bot verdict fell into the
> generic bucket and printed *"YouTube didn't answer with the details this time. Tap to try
> again."* — then `StreamInfoCache` retried it three times with backoff.
>
> ### What changed
>
> | Area | Change |
> |---|---|
> | `:core-common` `NetworkFailure.kt` | One vocabulary (10 kinds) + the wording, shared by extractor, player and IPTV so the three cannot drift. `classifyTransportFailure` walks the **cause chain** — OkHttp/NewPipe/Media3 all wrap, so a timeout arrives 2–3 levels down |
> | `:core-common` `VpnState` + `:app` `AndroidVpnState` | **Read-only.** Only answers "should this message mention a VPN?". No binding, no proxy, no network selection |
> | `classifyExtractionFailure` | `SignInConfirmNotBotException` → `VPN_IP_REJECTED`; consulted **before** the generic `ExtractionException` case, so a VPN timeout isn't called a parsing bug |
> | `isPermanent` | `VPN_IP_REJECTED` joins it — an IP verdict can't change 400 ms later |
> | `StreamInfoCache.invalidateAll()` + `NetworkChangeInvalidator` | `googlevideo` URLs are signed against the exit IP (`ip` is inside `sparams`, verified live), so the 10-min cache served dead links after a VPN change. `invalidate()` had **zero callers** and nothing watched the network at all |
> | `resolveOptions(forceRefresh)` | Defaulted, so every caller and fake stays source-compatible. Without it the re-resolve below is served the links the CDN just refused — a silent no-op. Gives `invalidate()` its first real caller |
> | `onPlayerError` | **Did not exist anywhere in the app.** The whole playback stage failed silently. Now implemented, classified, logged; a 403 re-resolves **once** (bounded) |
> | `PlayerUiState.Error.headline` | "This video can't be played" was printed over every failure and is false when the video is fine |
> | Extractor HTTP client | Had OkHttp's bare **10 s** defaults while Media3 used 20 s — the two halves of one open disagreed, and the extractor (multi-MB player JS for `nsig`) was the impatient one. Both 20 s now |
> | IPTV `XtreamApi` | Returned a bare `null` for every failure, so a portal refusing the tunnel's address read as *"check the server URL, username and password"* — three things that were all correct |
>
> ### The locale trap, guarded
>
> NewPipeExtractor detects the challenge by matching the **English** substring `"a bot"`. That only
> works because `NewPipe.init(...)` is called without a localization (its default is `en`/`GB`).
> Measured through the same tunnel: `hl=ar` returned `"روبوت دردشة"`, a German exit returned
> `"kein Bot"` — neither matches. Localizing the extractor later (natural, in an app with a full
> Arabic translation) would silently send every VPN rejection back to "private, removed, or
> blocked in your region". `looksLikeBotChallenge` is the net, tested in all three languages.
>
> ### Gates — all green, 2026-08-21
>
> | Gate | Result |
> |---|---|
> | 1 — `gradlew test` (every module, every flavour) | ✅ **5,960 tests / 0 failures / 0 errors** (32m 08s) |
> | 2 — `assemblePersonalRelease` | ✅ `BUILD SUCCESSFUL` (6m 26s) |
> | 3 — `aapt2` on the built APK | ✅ `versionCode='84' versionName='1.15.0'`, package `com.nourtube.app` |
>
> ### Verified LIVE from the server, not from local build output
>
> - raw `update.json` → **84**, `kill: false`, `download_url` → the personal asset
> - raw `update-shared.json` → **77**, `update-plus.json` → **77** (read back, not assumed)
> - all three `releases/latest/download/…` URLs → **200** `application/vnd.android.package-archive`
> - the **published** personal APK was re-downloaded and read with `aapt2`: `versionCode='84'`,
>   package `com.nourtube.app`, and its **SHA-256 is identical** to the gated local build
>   (`3dd82f864a842027943ecea7211496a539b52494213727e4adeeb30f0f7b284c`). Uploading an asset and
>   writing a config both succeeding does not prove the bytes behind that URL are the build that
>   passed the gates; v1.11.13 records a near-miss of exactly this shape.
> - the published **shared** and **plus** assets were re-downloaded too and read `versionCode='77'`
>   (`1.11.13-shared` / `1.11.13-plus`), so nobody on those tracks is prompted.
> - `RemoteUpdateConfig.blocks()` simulated against the live config: personal 83 → forced,
>   84 → runs normally; shared/plus at 77 → not blocked.
>
> Release `v1.15.0`, published `2026-08-21T13:44:35Z`, not a draft. Source commit `e6cba90685` on
> `master` (confirmed with `git ls-remote`, not just a local `git log`).
>
> New tests: 46 — `NetworkFailureTest` 20, `ExtractionFailureClassificationTest` 10,
> `StreamInfoCacheTest` +6 (10 total), `PlaybackFailureClassificationTest` 9,
> `PlayerViewModelTest` +5 (55 total).
>
> **Diagnostic kept:** `desktop/.../VpnRoutingDiag.kt` — `cd desktop && ./gradlew.bat
> runVpnRoutingDiag`. Proves the exit-IP signing and probes DNS/TLS/redirects/UA in one run.
>
> ## 🔴 START HERE — what is open right now
>
> **0. ⚠️ ASK THE OWNER FOR v1.15.1 (85) DEVICE RESULTS BEFORE ANYTHING ELSE.** Published and
> verified live on **personal only** 2026-08-23 (shared and plus stay at 84). It fixes the Live TV
> **fullscreen** bug: a channel played in the mini preview but span forever on a black screen in
> fullscreen. **It is proven by tests and by build, NOT on hardware.** The four things to ask about:
>
> | Check | Why it matters |
> |---|---|
> | Arabic Sports → channel → **fullscreen** | The actual report. Should play, not spin |
> | The **mini preview** still works | Its options are byte-identical, but now sourced from the shared function |
> | **Multi-Screen**, 2–4 live cells | Same refactor touched it |
> | **A movie or episode** survives a mid-film drop | The v1.11.6 behaviour deliberately KEPT. If the live/VOD split were backwards, films would break instead — this is the highest-value answer |
>
> Catch-up is deliberately treated as **VOD** (recorded, range-serving, progressive HTTP like a
> film). If catch-up misbehaves, that is the line to revisit — not the live path.
>
> **1. v1.15.0 (84) is live, forced on all three tracks, and DEVICE-CONFIRMED (2026-08-21).** The
> owner received the forced-update prompt, installed it, and reported the app running normally. With
> their external VPN on, a failing YouTube video now shows **"Blocked because of your VPN — This VPN
> server is being rejected by YouTube. Try another VPN server/location, or turn off VPN."** That is
> the round verified end to end on real hardware under a real tunnel. Nothing is outstanding on it.
>
> **2. If "YouTube doesn't work with my VPN" comes back, it is NOT a code bug — do not reopen one.**
> YouTube refuses the VPN server's datacenter exit IP (measured: HTTP 200 + `"Sign in to confirm
> that you're not a bot"`). **No code can make that video play** without a login, which is out of
> scope. The app now reports it correctly. The remedy is **switch the VPN app off "Auto Select
> Server" and try specific servers** — some exit through addresses YouTube accepts. Full detail in
> the v1.15.0 block below and in the `nourtube-vpn-youtube-block` memory.
>
> **3. Tell the owner to clear Settings ▸ Link resolver ▸ "Resolver instances" on their phone.**
> Their screenshot had `https://www.facebook.com/share/v/…` typed into that box. It takes a cobalt
> **server** address and it *replaces* the built-in list, so while that link sits there every resolve
> is POSTed to facebook.com and Facebook, Instagram, X and the TikTok fallback all fail at once.
> v1.11.13 refuses such entries and warns, but **clearing the box is what fixes their device**.
> Confirm it is empty before re-debugging any resolver report.
>
> **4. `lintPersonalDebug` has not passed since v1.11.12.** It hangs (killed twice at 20+ minutes,
> and once left a stale `annotation_processor_list` intermediate that broke `:extractor-impl`'s
> compile until deleted). Translations are verified by hand instead. One clean run is owed.
>
> **5. Two publishing traps that nearly caused real damage this round — read before any release.**
> - **The stale-binary loop.** Every config points at `releases/latest/download/<asset>`. Bumping a
>   config while an OLD binary sits behind that URL forces installs to download the old one, install
>   it, still be below the floor, and block again — with no escape from inside the app. **Replace
>   the binary first, write the config last**, always.
> - **`raw.githubusercontent.com` lags ~5 minutes.** It served the OLD `min_version_code` after the
>   write while the GitHub *contents API* already showed the new one. The app reads the raw URL, so
>   a late prompt is normal. **Check the contents API before concluding a publish failed** — never
>   re-publish on a stale raw read.
>
# NourTube — Session Handoff

**Read this file first when resuming.** It's the current, code-free snapshot of the app, how the owner
works, what exists, and exactly how to build + ship. For deep history see `PROGRESS.md` (old task log,
Round 6 era — not maintained). This file is the source of truth going forward.

_Last updated: **2026-08-21**. **LIVE: v1.15.0 (versionCode 84) forced on ALL THREE TRACKS** — personal, shared and plus (the owner asked for shared/plus to be promoted the same day, so the usual hold did not apply this round). v1.15.0 = **device-level VPN failures reported honestly** (YouTube refuses the VPN's datacenter exit IP; the app used to blame the video) + stale stream URLs dropped on network change + playback-stage errors handled at all. Shared and plus came from **77**, so their update also carries v1.12.0–v1.14.0 (Cast/DLNA, Chromecast, data saver, kids mode, voice search, restart-after-update, YouTube Kids Mode) — their release notes say so._

> ## ✅ SHIPPED 2026-08-21 — v1.15.0 (84), PERSONAL ONLY — the device-level VPN round
>
> **The owner's report:** with an external VPN app running, YouTube videos would not play inside
> NourTube, while the app itself — and YouTube inside the app's own browser tab — kept working.
> IPTV failed too.
>
> ### The cause, MEASURED on the owner's device through the tunnel — not inferred
>
> ```
> exit address : 178.105.208.231  (Hetzner Online GmbH, Germany — a datacenter range)
> POST https://www.youtube.com/youtubei/v1/player   ->  HTTP 200
>   "status": "LOGIN_REQUIRED"
>   "reason": "Sign in to confirm that you're not a bot"
> ```
>
> **YouTube refuses the VPN server's exit address.** Everything else was probed and came back
> clean: DNS resolved, TLS valid (TLS 1.3, Google Trust Services), ports 80/443/8080/8000/2082/25461
> all reachable through the tunnel, no redirects, and the User-Agent theory re-disproven (206 to
> Media3's UA, to no UA, and to an Android-YouTube UA alike).
>
> **The app cannot make that video play.** Clearing the verdict needs a login, which is out of
> scope. What v1.15.0 fixes is that the app reported the *wrong reason* and gave advice that could
> not work. Tell the owner: switch the VPN app off "Auto Select Server" and try specific servers.
>
> **Why the browser tab works, and why that confirms it:** the browser is a WebView carrying
> Google's cookies, so the bot check never runs. The extractor has no cookies by design. Same
> tunnel, different verdict — exactly what an IP-reputation check does.
>
> ### Why the message was wrong
>
> NewPipeExtractor turns that response into `SignInConfirmNotBotException`, which extends
> `ParsingException` → `ExtractionException` and is **not** a `ContentNotAvailableException`.
> `videoDetailsErrorMessage` tested those two in that order, so the bot verdict fell into the
> generic bucket and printed *"YouTube didn't answer with the details this time. Tap to try
> again."* — then `StreamInfoCache` retried it three times with backoff.
>
> ### What changed
>
> | Area | Change |
> |---|---|
> | `:core-common` `NetworkFailure.kt` | One vocabulary (10 kinds) + the wording, shared by extractor, player and IPTV so the three cannot drift. `classifyTransportFailure` walks the **cause chain** — OkHttp/NewPipe/Media3 all wrap, so a timeout arrives 2–3 levels down |
> | `:core-common` `VpnState` + `:app` `AndroidVpnState` | **Read-only.** Only answers "should this message mention a VPN?". No binding, no proxy, no network selection |
> | `classifyExtractionFailure` | `SignInConfirmNotBotException` → `VPN_IP_REJECTED`; consulted **before** the generic `ExtractionException` case, so a VPN timeout isn't called a parsing bug |
> | `isPermanent` | `VPN_IP_REJECTED` joins it — an IP verdict can't change 400 ms later |
> | `StreamInfoCache.invalidateAll()` + `NetworkChangeInvalidator` | `googlevideo` URLs are signed against the exit IP (`ip` is inside `sparams`, verified live), so the 10-min cache served dead links after a VPN change. `invalidate()` had **zero callers** and nothing watched the network at all |
> | `resolveOptions(forceRefresh)` | Defaulted, so every caller and fake stays source-compatible. Without it the re-resolve below is served the links the CDN just refused — a silent no-op. Gives `invalidate()` its first real caller |
> | `onPlayerError` | **Did not exist anywhere in the app.** The whole playback stage failed silently. Now implemented, classified, logged; a 403 re-resolves **once** (bounded) |
> | `PlayerUiState.Error.headline` | "This video can't be played" was printed over every failure and is false when the video is fine |
> | Extractor HTTP client | Had OkHttp's bare **10 s** defaults while Media3 used 20 s — the two halves of one open disagreed, and the extractor (multi-MB player JS for `nsig`) was the impatient one. Both 20 s now |
> | IPTV `XtreamApi` | Returned a bare `null` for every failure, so a portal refusing the tunnel's address read as *"check the server URL, username and password"* — three things that were all correct |
>
> ### The locale trap, guarded
>
> NewPipeExtractor detects the challenge by matching the **English** substring `"a bot"`. That only
> works because `NewPipe.init(...)` is called without a localization (its default is `en`/`GB`).
> Measured through the same tunnel: `hl=ar` returned `"روبوت دردشة"`, a German exit returned
> `"kein Bot"` — neither matches. Localizing the extractor later (natural, in an app with a full
> Arabic translation) would silently send every VPN rejection back to "private, removed, or
> blocked in your region". `looksLikeBotChallenge` is the net, tested in all three languages.
>
> ### Gates — all green, 2026-08-21
>
> | Gate | Result |
> |---|---|
> | 1 — `gradlew test` (every module, every flavour) | ✅ **5,960 tests / 0 failures / 0 errors** (32m 08s) |
> | 2 — `assemblePersonalRelease` | ✅ `BUILD SUCCESSFUL` (6m 26s) |
> | 3 — `aapt2` on the built APK | ✅ `versionCode='84' versionName='1.15.0'`, package `com.nourtube.app` |
>
> ### Verified LIVE from the server, not from local build output
>
> - raw `update.json` → **84**, `kill: false`, `download_url` → the personal asset
> - raw `update-shared.json` → **77**, `update-plus.json` → **77** (read back, not assumed)
> - all three `releases/latest/download/…` URLs → **200** `application/vnd.android.package-archive`
> - the **published** personal APK was re-downloaded and read with `aapt2`: `versionCode='84'`,
>   package `com.nourtube.app`, and its **SHA-256 is identical** to the gated local build
>   (`3dd82f864a842027943ecea7211496a539b52494213727e4adeeb30f0f7b284c`). Uploading an asset and
>   writing a config both succeeding does not prove the bytes behind that URL are the build that
>   passed the gates; v1.11.13 records a near-miss of exactly this shape.
> - the published **shared** and **plus** assets were re-downloaded too and read `versionCode='77'`
>   (`1.11.13-shared` / `1.11.13-plus`), so nobody on those tracks is prompted.
> - `RemoteUpdateConfig.blocks()` simulated against the live config: personal 83 → forced,
>   84 → runs normally; shared/plus at 77 → not blocked.
>
> Release `v1.15.0`, published `2026-08-21T13:44:35Z`, not a draft. Source commit `e6cba90685` on
> `master` (confirmed with `git ls-remote`, not just a local `git log`).
>
> New tests: 46 — `NetworkFailureTest` 20, `ExtractionFailureClassificationTest` 10,
> `StreamInfoCacheTest` +6 (10 total), `PlaybackFailureClassificationTest` 9,
> `PlayerViewModelTest` +5 (55 total).
>
> **Diagnostic kept:** `desktop/.../VpnRoutingDiag.kt` — `cd desktop && ./gradlew.bat
> runVpnRoutingDiag`. Proves the exit-IP signing and probes DNS/TLS/redirects/UA in one run.
>
> ## 🔴 START HERE — one owner action, one unfinished gate
>
> **1. Tell the owner to clear Settings ▸ Link resolver ▸ "Resolver instances" on their phone.**
> Their screenshot had `https://www.facebook.com/share/v/…` typed into that box. It takes a cobalt
> **server** address and it *replaces* the built-in list, so while that link sits there every resolve
> is POSTed to facebook.com and Facebook, Instagram, X and the TikTok fallback all fail at once.
> v1.11.13 refuses such entries and warns, but **clearing the box is what fixes their device**.
> Confirm it is empty before re-debugging any resolver report.
>
> **2. `lintPersonalDebug` has not passed since v1.11.12.** It hangs (killed twice at 20+ minutes,
> and once left a stale `annotation_processor_list` intermediate that broke `:extractor-impl`'s
> compile until deleted). Translations are verified by hand instead. One clean run is owed.
>
> **3. The long-open playback bug is FIXED in v1.11.14 — see below. It needs owner confirmation on
> device**, since the whole point is behaviour after Android kills the backgrounded app.

> ## ✅ SHIPPED 2026-08-18 — v1.14.0 (83), PERSONAL ONLY — restart after update, YouTube Kids Mode
>
>
> ### Gates — all green, 2026-08-19
>
> | Gate | Result |
> |---|---|
> | 1 — `gradlew test` (every module, every flavour) | ✅ **6,236 tests / 633 classes / 0 failures / 0 errors** (33m 24s) |
> | 2 — `assemblePersonalRelease` | ✅ `BUILD SUCCESSFUL` (8m 26s) |
> | 3 — `aapt2` on the built APK | ✅ `versionCode='83' versionName='1.14.0'`, package `com.nourtube.app` |
> | 4 — EN/AR string parity | ✅ app 88/88, `:feature-browse` 22/22 |
>
> New tests this round: `KidsChannelsTest` 12, `KidsFeedFilterTest` 7, `UpdateRestartRulesTest` 9,
> plus 9 Kids integration tests in `SubscriptionsViewModelTest`, 2 in `SearchViewModelTest` and 4 in
> `PlayQueueTest`. The existing `KidsModeRulesTest` (13) still passes — the older navigation lock is
> untouched. The suite covers `testSharedDebugUnitTest`/`testPlusDebugUnitTest` too, which
> `testPersonalDebugUnitTest` silently skips and which have hidden real breakage twice before.
>
> ### Verified LIVE from the server, not from local build output
>
> - raw `update.json` → **83**, `kill: false`, `download_url` → the personal asset
> - raw `update-shared.json` → **77**, `update-plus.json` → **77** (read back, not assumed)
> - all three `releases/latest/download/…` URLs → **200** `application/vnd.android.package-archive`
> - the **published** personal APK was re-downloaded and read with `aapt2`: `versionCode='83'`,
>   package `com.nourtube.app`, and **38,960,252 bytes — byte-identical in size to the gated local
>   build**. Uploading an asset and writing a config both succeeding does not prove the bytes behind
>   that URL are the build that passed the gates; v1.11.13 records a near-miss of exactly this shape.
>
> Release `v1.14.0` carries all three assets. Shared and plus are the **unchanged v1.11.13 (77)
> binaries** — downloaded off the previous release, `aapt2`-verified as 77 before upload, and
> re-attached only so `releases/latest/download/…` keeps resolving for those flavours. Their configs
> were never written, so nobody on shared or plus is prompted. **The owner will say when to promote.**
>
> Commit `f7b2bde6ec` (43 files, +3,032/-71).
>
> ### Shared and plus promoted the same day — 77 -> 84
>
> The owner asked for shared and plus to get the same update, so both were built at 84 and
> published. **The 77-binary trap was the hazard**: the shared/plus assets on this release were the
> old v1.11.13 (77) binaries, attached only so `releases/latest/download/…` kept resolving while
> their configs sat at 77. Writing `min_version_code: 84` while a 77 binary sat behind that URL
> would have forced every install to download 77, install it, still be below 84, and block again —
> a loop with no way out from inside the app. So the binaries were **replaced first** and the
> configs written **last**, and `publish_v1150_sharedplus.py` refuses to write a config whose
> upload did not return 201, with its own `aapt2` gate independent of the shell wrapper's.
>
> Verified: published shared/plus APKs re-downloaded → `versionCode='84'`, `1.15.0-shared` /
> `1.15.0-plus`, SHA-256 identical to the gated local builds
> (`bfd0a642…c809` / `60454a9a…a8a1`). Config commits on the release repo: `407c34ec` personal,
> `a2920653` shared, `929942cc` plus.
>
> **`raw.githubusercontent.com` lags.** Right after the write it still served 77 for shared/plus
> while the GitHub contents API already showed 84 — a CDN cache, ~5 minutes. The app reads the raw
> URL, so a prompt can be that late. Verify with the contents API when the raw URL looks stale;
> don't re-publish.
>
> ### 1. The app restarts itself after an update — as far as Android actually allows
>
> A self-update kills our own process the instant the package is replaced, so nothing scheduled
> before the install survives to do the relaunch. The only hook that runs afterwards is
> **`ACTION_MY_PACKAGE_REPLACED`**, and choosing it settled two requirements at once:
>
> - it is delivered **explicitly to the replaced app**, so it is exempt from Android 8's
>   implicit-broadcast ban that makes a manifest-registered `PACKAGE_REPLACED` receiver never fire;
> - it fires **only when the package really was replaced**, so "never restart after a cancelled or
>   failed install" is true **by construction** — there is no broadcast to suppress. That is also why
>   this is not a `PackageInstaller` session with a status callback: for a *self*-update that
>   callback usually never arrives, because the process it would arrive in has been killed.
>
> **What is NOT guaranteed, and is not pretended to be:** whether that receiver may then start an
> Activity. Android's older background-activity-start guidance lists `ACTION_MY_PACKAGE_REPLACED`
> among the exemptions; the current Background Activity Launch page does not list it at all. Both
> were read, they disagree, and no reading settles what a given Huawei/Samsung build will do. So the
> receiver **tries** the direct start (free when allowed, silently refused when not) **and always**
> posts a notification whose tap reopens the app — a notification tap being the one path documented
> as exempt on every version. The update dialogs say so in EN/AR up front (`update_restart_note`)
> rather than promising an automatic relaunch Android may refuse.
>
> **Nothing can loop.** The arm is written before the installer is launched (the process can die at
> any moment after that, so `commit`, not `apply`) and **consumed before** the relaunch is
> attempted. A redelivered broadcast, a crash mid-launch, or a hand-reinstall all land on "not
> armed", which is silence. `shouldRestartAfterPackageReplaced` is pure and unit-tested (9 tests):
> not armed, downgrade, stale arm (24h), missing timestamp, clock skew, consumed arm.
>
> ### 2. YouTube Kids Mode — subscriptions *and* Home
>
> Scope, per the owner's correction: **YouTube only.** Live TV, IPTV and every other section are
> untouched. Distinct from v1.13.0's kids mode, which is a *navigation* lock (hide screens behind a
> PIN); this one asks "whose videos may a child see". They cooperate — this reuses that PIN.
>
> **One choke point does the work.** Home, Subscriptions and Notifications all read
> `SubscriptionsFeedRefresher.feed`, so the filter went **there** rather than into three screens.
> Two layers, and the second is not redundant:
>
> - **the fetch** is redirected to the approved catalogue, so a refresh never *requests* a
>   non-approved channel — "refresh cannot introduce non-approved channels" holds because the
>   request is never made, not because the result is cleaned up afterwards;
> - **the read** is filtered too, which covers the persisted cache still holding the previous mode's
>   videos the instant the switch flips (it renders before any refresh lands), a refresh that fails
>   or is skipped as still-fresh, and collaboration re-uploads carrying a different `channelId`.
>
> A video with **no** `channelId` is **blocked** in kids mode — the same default-closed direction
> `isRouteAllowedInKidsMode` already takes, and for the same reason.
>
> **Home needed more than the feed filter.** Its Trending/"For you" section is
> `ContentSource.fetchHome()` — general YouTube, no channel restriction — so in kids mode it is
> **not fetched at all**, rather than fetched and then hidden. The category chips run open-ended
> searches and are refused in the **view model**, not merely hidden by the screen (a hidden control
> is undone by a restored state; a refused one is not). "Continue watching" stays available but is
> **run through the same allowlist**, because watch history predates Kids Mode and holds the
> parent's own viewing — that one chip would otherwise have been the way past the whole feature.
>
> **The user's subscriptions are never written to.** The kids catalogue is synthesised per fetch and
> handed straight to the assembly; turning the mode off reads `SubscriptionsRepository` again and the
> normal feed returns unchanged (the off path is a literal pass-through, asserted with `assertSame`).
>
>
> ### 2b. Three bypasses the feed filter did NOT close — each fixed at its own source
>
> Filtering `SubscriptionsFeedRefresher.feed` covers Home, Subscriptions and Notifications *as
> feeds*. It does nothing about the paths that reach a video **without going through a feed**, and
> each of these was found by walking the brief's own list rather than by testing:
>
> - **The upload-notification worker.** `NewVideoNotificationWorker` fetches
>   `SubscriptionsRepository` **independently** of the refresher on its 3-hourly schedule, so the
>   feed filter never touched it. Left alone it would have posted "new from your subscriptions" for
>   the parent's own channels while the mode was on — and tapping that notification deep-links
>   straight into the video (`EXTRA_OPEN_VIDEO_ID`). That is a bypass **from the lock screen**,
>   which is the worst possible shape for this feature. It now makes the same substitution the
>   refresher does: in Kids Mode the approved catalogue *is* the subscription list, so no
>   non-approved channel is fetched and none can be notified about.
> - **Search.** The most direct way past any feed filter — a child who can type reaches all of
>   YouTube regardless of what Subscriptions is showing. `SearchViewModel` now filters its
>   **results** rather than the search box being removed, so searching an approved channel's name
>   still works inside the mode and everything else simply is not there.
> - **The play queue.** A queue built before the switch keeps playing straight through, one video
>   at a time, under a kids feed showing innocently above it. `KidsQueueGuard` (process-scoped,
>   started from `Application.onCreate` beside `queueAdvanceTrigger` — the queue outlives any
>   Activity) observes both the mode and the queue, so it covers the mode being switched on over an
>   existing queue *and* anything enqueued while it is already on.
>
>   **`PlayQueue.retainOnlyChannels` purges `_played`, not just `_items`**, and that is the part
>   that was easy to miss: with repeat on, `popNext` refills the queue from the played history, so
>   cleaning only the visible queue would let a non-approved video the child had already watched
>   come back around by itself.
>
> The policy lives in `KidsQueueGuard`; the mechanics live in `PlayQueue`. `PlayQueue` is a
> deliberately dependency-free `@Singleton` used by the player, the notification and the cast path
> — giving it a `KidsModeSettings` dependency would have put a policy decision inside a data
> structure and forced every one of its existing tests to fake a settings store.
>
> ### 2c. Where the code is
>
> | File | Role |
> |---|---|
> | `library-api/…/KidsModeSettings.kt` | The contract. In `:library-api` because the feed (`:feature-browse`) and the PIN (`:app`) live in modules that cannot see each other. |
> | `app/…/kids/KidsModeSettingsImpl.kt` | Persistence + the PIN check. In `:app` because it reuses `AppSettingsStore`'s existing hashed kids PIN — a second copy of that salt is the one thing that must not exist. |
> | `feature-browse/…/KidsChannels.kt` | The 37-channel catalogue + `kidsSubscriptions`. |
> | `feature-browse/…/KidsFeedFilter.kt` | The pure allow/deny rule, incl. default-closed on `null` channelId. |
> | `feature-browse/…/KidsModeUi.kt` | The card, the PIN dialog, the channel picker, the channel strip. |
> | `feature-browse/src/main/res/values{,-ar}/` | **First string resources in `:feature-browse`** (22/22). Everything else on these screens is a hard-coded English literal — tolerable while the screens were the owner's own, not when a child uses the screen and an Arabic-speaking parent configures it. |
> | `app/…/kids/KidsQueueGuard.kt` | The queue guard above. |
> | `app/…/update/UpdateRestart*.kt` | The restart arm, receiver, rules. |
>
> **The Kids channel picker route is deliberately NOT in `KIDS_ALLOWED_ROUTE_PREFIXES`**, so it
> stays unreachable under the older PIN-locked navigation kids mode. That rule refuses unknown
> routes by default and this one is left to be refused: it is a parent's screen.
>
> ### 3. The channel list: 37 channels, every one verified live
>
> Verified against **YouTube's own public feed** (`/feeds/videos.xml?channel_id=...`) on 2026-08-18 —
> **37/37 answered 200**. That endpoint proves three things at once: the id resolves, the title is the
> channel's real name, and the recent uploads show the actual language and content type. Ids are
> stored as stable `UC...`, never `@handles`: a handle can be reassigned by its owner, and a renamed
> handle silently becomes a *different* channel — exactly the failure a kids allowlist must not have.
>
> Categories: Arabic/Egyptian children's songs (12), cartoons (3), learning (10), stories (3), and
> **Quran / hadith / tajweed / Islamic education (9)** — the brief named those explicitly, so a
> Qur'an-memorisation channel, a tajweed-for-children channel and a hadith-for-children channel are
> each in deliberately.
>
> **Names were never treated as evidence.** A search hit titled "Islamic children's stories" turned
> out to upload re-hosted *Tom & Jerry*; a channel presenting as educational turned out to post
> family prank vlogs. Both are in the **rejected** table. Dormant or ambiguous ones — Spacetoon is
> legitimate and official, but its current uploads include action anime — are listed as
> **candidates for the owner**, not shipped switched on.
> Full per-channel reasoning, rejections and candidates: **`docs/KIDS_CHANNELS.md`**.
>
> ### 4. What is NOT covered, said plainly
>
> - **Kids Mode is a content filter, not parental control**, and the UI says so. It restricts which
>   *channels* appear; it does not review individual videos on an approved channel, and anyone who
>   can clear the app's data leaves it. The PIN is the existing convenience lock, on the same terms.
> - **Downloads are not filtered.** The DOWNLOADS chip is refused in kids mode, but the Downloads
>   library itself holds files saved before the mode existed and no channel filter governs it.
> - **Not device-verified.** The restart path in particular has only ever run in tests — the first
>   real proof is the owner installing this build over v1.13.0 and seeing whether it reopens itself
>   or shows the notification. Both are acceptable outcomes; which one happens is the open question.
> - `lintPersonalDebug` still owed (open since v1.11.12). EN/AR parity checked by hand instead:
>   app 88/88, and the new `:feature-browse` resources 22/22.

> ## ✅ SHIPPED 2026-08-18 — v1.13.0 (82), PERSONAL ONLY — Cast findable, Chromecast, data saver, kids mode
>
> ### 1. Cast was undiscoverable — my design failure, not the owner's
>
> v1.12.0 shipped casting with exactly one door: a menu behind a **download-looking icon** on a Links
> row. The owner could not find the feature at all and asked where it was. Now there is a **Services ▸
> Cast to TV** card opening a `CastScreen` that searches the network, names what it found, reports
> the Chromecast situation, and can stop a cast in progress. It deliberately does **not** start a
> cast: a cast needs a video, and offering a device list with nothing to send is a dead end.
>
> ### 2. Chromecast, because the app is not only on the owner's phone
>
> The owner's correction, and a fair one: *"this feature is for all phones, not my phone only."* DLNA
> was chosen because their Huawei has no Play Services — but friends on shared/plus have ordinary
> phones, and **a Chromecast dongle does not speak DLNA at all**, so those users had nothing.
>
> `ChromecastController` + `CastOptionsProvider` (the manifest `OPTIONS_PROVIDER_CLASS_NAME` is
> mandatory — `CastContext.getSharedInstance()` **throws** without it). Every entry point is guarded
> by `isAvailable()`, so on a GMS-less phone the class is inert: no crash, and the DLNA list is
> untouched. Device discovery is left to Google's own picker rather than reimplemented — it handles
> pairing, guest mode and session resumption, and a hand-rolled list would be a worse copy of all three.
>
> ### 3. Data saver — new behaviour, off by default
>
> Nothing in the app distinguished Wi-Fi from mobile data, so it would start 1080p or a full download
> on Egyptian mobile data without comment. `DataSaverRules` (pure, unit-tested) + `NetworkStatus`
> (the one class touching `ConnectivityManager`, using `NET_CAPABILITY_NOT_METERED` so a metered
> Wi-Fi hotspot counts too). Enforced today on the Links download path, which reports *why* it is
> waiting rather than failing silently.
>
> Two deliberate directions: a cap below every available variant falls back to the **smallest**
> rather than refusing to play, and unknown network state counts as **un-metered** so this feature
> can never be the reason something does not work.
>
> **Not yet wired: the quality cap inside the player.** Variant selection lives in `:player`, which
> cannot see `:app`. The rule and the setting exist and are tested; the player-side hook does not.
> Said here rather than left to be discovered.
>
> ### 4. Kids mode — and what it honestly is
>
> Hides browser, Live TV, Links and every settings screen; leaves Home, Subscriptions, Library.
> Leaving needs a 4–8 digit PIN, stored SHA-256 hashed so it is not plain text in preferences.
>
> **It is a convenience lock, not a security boundary**, and both the code and the on-screen note say
> so: anyone who can clear the app's data leaves kids mode. A parent should know what they are
> relying on. `isRouteAllowedInKidsMode` **defaults to blocked** for unknown routes, so a screen added
> later cannot quietly become reachable by a child.

> ## ✅ SHIPPED 2026-08-17 — v1.12.1 (81), PERSONAL ONLY — **Voice search**
>
> A mic beside the search box in **YouTube search, TikTok search and Live TV master search**. Spoken
> text goes through the same `onQueryChange` + `search()` path as typing, so suggestions, history and
> results are unchanged.
>
> ### The Play Services constraint, for the THIRD time
>
> Android's speech recognition normally comes from the Google app, and the owner's Huawei has no Play
> Services — the same fact that decided ZXing over ML Kit (QR) and DLNA over Chromecast (Cast). So
> this **asks** (`isVoiceSearchAvailable`) instead of assuming, and when nothing is installed it names
> the thing that does work on that phone: **the keyboard's own mic**, which types into the same box.
> Firing the intent blindly would throw `ActivityNotFoundException`, so the check is not a nicety.
> The `runCatching` around `launch` covers the recognizer being removed between check and tap.
>
> **Privacy: voice search opens no `AudioRecord` and requests no permission.** Recognition runs in
> the system recognizer under its own UI and permission; only finished text comes back. Note the
> manifest *does* already declare `RECORD_AUDIO` for the pre-existing screen-recording feature —
> "this feature adds no mic access" is true, "the app has no mic access" is not.
>
> Lives in `:core-ui` because the YouTube search screen is in `:feature-browse` — `:app` is not
> visible from there. Arabic maps to `ar-EG` (the owner's dialect), English to `en-US`, anything else
> defers to the device. Pure parts unit-tested: language mapping, best-candidate selection (blank
> candidates skipped — some recognizers return an empty first result, and searching for "" would wipe
> the screen), and that the unavailable message names the keyboard mic.
>
> **Not device-verified** on a phone that HAS a recognizer, and unknown whether the owner's Huawei
> has one — which is exactly why the unavailable path was built first.

> ## ✅ SHIPPED 2026-08-17 — v1.12.0 (80), PERSONAL ONLY — **Cast to TV**
>
> ### Chromecast was never an option here, and that decided the design
>
> The Cast SDK is a Google **Play Services** library and the owner's Huawei has none — the identical
> trap already recorded for ML Kit during the QR work: *the obvious choice would have worked on every
> phone except the one that matters*. Checked before writing any code; the app still has **zero**
> Play Services dependencies.
>
> So this is **DLNA/UPnP**, hand-rolled in Kotlin (jUPnP/Cling are heavy and unmaintained; same call
> as the hand-rolled fountain codes in `qrtransfer`). SSDP `M-SEARCH` over UDP multicast to find
> renderers, then SOAP over HTTP to drive them. Most Samsung/LG/Sony/Hisense/Philips TVs speak it
> natively. **Chromecast dongles do not speak DLNA and will not appear** — that is inherent, not a bug.
>
> ### The boundary that protects the player
>
> **Casting does not swap the player's backend.** A cast hands the already-resolved URL to the TV;
> Media3 is untouched. Deeper integration would have meant surgery on the unified player — the most
> depended-on and most recently fragile component — for no user-visible gain. The cost is that the TV
> runs its own transport, which is why `CastSession` polls every 2s.
>
> ### Files
>
> - `DlnaProtocol.kt` — **all the hard parts, pure and unit-tested (33 tests)**: SSDP parsing, device
>   XML, SOAP envelopes, DIDL-Lite metadata, UPnP time formats, MIME guessing, `Range` parsing, and
>   the queue-advance rule. One test caught a real bug: matching "AVTransport" anywhere in a
>   `<service>` block accepts a device whose *controlURL path* merely contains the word, so the match
>   is on `serviceType` specifically.
> - `DlnaDiscovery.kt` — sockets only. **The `MulticastLock` is not optional**: without it Android
>   drops the replies and discovery silently finds nothing. Search is sent 3× because UDP multicast
>   is lossy and one dropped datagram reads as "no TV here".
> - `DlnaControlPoint.kt` — SetAVTransportURI/Play/Pause/Stop/Seek/GetPositionInfo. `SetAVTransportURI`
>   then `Play` as two calls, because several renderers ignore a `Play` that arrives first.
> - `LocalMediaServer.kt` — serves a **downloaded** file to the TV with byte-range support (a TV seeks
>   via `Range`; ignore it and seeking restarts the video). Token-guarded, one file, closed with the cast.
> - `CastSession.kt` / `CastUi.kt` — state, queue mirroring, device picker, control bar.
>
> The queue rule is subtler than it looks: `STOPPED` alone must **not** advance, because a renderer
> also reports it before the first track and right after a user stop. An advance additionally
> requires that playback started and the position reached the end; a live stream (no duration) can
> never satisfy it.
>
> ### Entry points and what is NOT wired yet
>
> Shipped: **Links & Shared ▸ ⋮ ▸ Cast to TV** (these rows already hold a direct MP4, which is what
> TVs handle best) and a global control bar above the nav bar.
> **Not yet wired: a cast button inside the YouTube/IPTV player**, because `:player` cannot see
> `:app` where the cast code lives — it needs an entry point in the app-level route or the video
> options sheet. Honest state, not an oversight to rediscover.
>
> **Never device-verified.** The protocol logic is tested; the first real discovery has to happen on
> the owner's Wi-Fi.

> ## ✅ SHIPPED 2026-08-17 — v1.11.15 (79), PERSONAL ONLY
>
> ### 🟢 THE BIG ONE — Facebook share links were never unresolvable; we asked with the wrong agent
>
> **`HANDOFF.md` was wrong, and that wrong measurement shaped three releases.** It recorded
> `facebook.com/share/v/…` as "permanently unresolvable anonymously (HTTP 200 error page to every
> anonymous host/User-Agent combination)". Re-probed 2026-08-17 against the owner's OWN live share
> links (`1CfuECrRNt`, `1SGx8E818y`):
>
> | User-Agent on `facebook.com/share/v/<id>/` | result |
> |---|---|
> | mobile Chrome — **what `UrlExpander` sent** | **HTTP 400** |
> | desktop Chrome | **HTTP 400** |
> | `facebookexternalhit/1.1` | **HTTP 302 → `facebook.com/reel/<real id>/`** |
>
> And the expanded reel URL resolves on the default cobalt instance to a real `fbcdn.net` MP4. Full
> chain proven end to end on the owner's own links.
>
> So expansion was failing at the **first hop**, the URL stayed `/share/v/`, and every layer below
> faithfully reported the consequence — `ShareLinkUnresolvable`, and before that "private"/"deleted".
> The owner's screenshots (a list of `facebook_*` rows with black thumbnails and that exact toast)
> are this, not a playback bug.
>
> `EXPANSION_USER_AGENTS` now tries the browser agent first (what ordinary shorteners expect) and
> falls back to the crawler agent. `firstRedirect` is pure and unit-tested, so the fall-through rule
> — one agent getting no redirect must not end the expansion — is pinned.
>
> **This is not a bypass.** `facebookexternalhit` is Facebook's own PUBLIC Open Graph crawler agent,
> the one behind every chat-app link preview. Public metadata only: no login, no cookie, no
> credential. A private video is not served to it either and still reports `LoginRequired`.
>
> Consequences, all from the one fix: sharing from Facebook resolves; the player then **opens and
> plays automatically** (v1.11.12's `autoPlayId`, which had simply never fired because resolution
> failed first); and the already-saved broken rows re-resolve when tapped.
>
> **The `ShareLinkUnresolvable` reason is kept** — expansion can still genuinely fail — but it
> should now be rare rather than routine.


>
> **"Check for updates" said "Couldn't check right now" while v1.11.14 was published and live.**
>
> Not the phone, and not the release. `fetchRemoteConfig` made **one** attempt against **one** host
> and mapped every non-200 to null. Measured at the time: three consecutive requests for the same
> file returned **Timeout, then 429, then 503** from `raw.githubusercontent.com`, while jsDelivr and
> the GitHub contents API both answered `200` with `min_version_code = 78` in the same minute.
> GitHub's own web UI was showing *"Cannot retrieve latest commit at this time"* — a service-side
> wobble. So a transient CDN failure disabled the **forced-update mechanism**, which is the delivery
> path for every other fix. A single point of failure there is the worst place to have one.
>
> `updateConfigMirrors` now yields three routes to the **same file in the same repository** — the
> configured URL first (always), then jsDelivr, then the contents API with
> `Accept: application/vnd.github.raw`. Nothing new is trusted; there are simply more ways to reach
> one source of truth. A **non-GitHub** config URL gets **no** invented mirrors: a self-hosted config
> must be fetched from exactly where the owner pointed it.
>
> Verified live at the time of the fix: mirror 1 returned **503**, mirror 2 returned **200 / 78** —
> i.e. with this build the owner's tap would have found the update instead of the error dialog.

> ## ✅ SHIPPED 2026-08-17 — v1.11.14 (78), PERSONAL ONLY
>
> The bug that had been open since v1.11.12 is solved, and it was **never a network problem** —
> which is why every measurement taken against the CDNs came back clean.
>
> ### The root cause of "TikTok/Facebook/Instagram download but do not PLAY"
>
> `ExternalVideoRegistry` is an **in-memory map**, and `registry.rehydrate(...)` was called from
> exactly one place: `LinksViewModel.init` — a `@HiltViewModel`, so it only ran **while the Links &
> Shared screen was open**. Android kills backgrounded apps routinely, so in ordinary use the
> registry was empty for the entire session unless the user happened to visit that one screen.
>
> The two paths diverge precisely there:
>
> - **Downloading** reads the persisted `playUrl` off the item and never consults the registry.
>   It kept working — which is exactly why the bug presented as "playback only".
> - **Playing** resolves `ext_<sha1>` through the registry. Empty registry → lookup returns null →
>   `NewPipeStreamResolver` **fell through to `fetchStreamInfo("ext_9f2a1c…")`**, i.e. it asked the
>   *YouTube* extractor for a video whose id was a SHA-1 hash. It failed, and reported that failure.
>
> **The CDN was never contacted on the failing path.** The v1.11.12 User-Agent probe was therefore
> measuring something that was never involved, and correctly found nothing wrong. Recorded so nobody
> repeats it.
>
> ### The fix
>
> - **`ExternalMediaRehydrator`**, started from `NourTubeApplication.onCreate` beside
>   `playQueuePersistence.start()` and `queueAdvanceTrigger.start()`. It mirrors the *already
>   persisted* `TikTokImportedStore` into the registry at app start and keeps mirroring it, so saved
>   links play from **History, the queue, the notification** — anywhere, not just the Links screen.
>   No new storage: the store already holds page URL, media URL and title, which is precisely what
>   `rehydrate` needs. A second copy would only be a second thing to keep in step.
> - **`externalIdOutcome`** (pure, unit-tested — the codebase's established pattern for decisions a
>   resolver can't be stood up to test): a missing external entry now returns an honest, recoverable
>   message and **never** reaches extraction. A YouTube id is asserted never to touch the registry.
>
> ### Also in this round
>
> - **Open latency:** `StreamInfoCache` TTL 120s → **10 min**, LRU 12 → **24**. Re-opening a video
>   watched earlier in the session is now free. This **removes** requests rather than adding them,
>   so it cannot contribute to the v1.11.3 throttling; 10 minutes stays far inside `googlevideo`
>   URL expiry.
> - **Queue advance: verified already correct, no change needed.** `QueueAdvanceTrigger`
>   `watchForPrefetch()` polls every 5s and resolves the next video ~45s early, at process scope so
>   it survives Activity destruction. Landed in `68a64857e9` (v1.11.12).
> - **Public Facebook "private" report: verified fixed** in v1.11.13 and guarded by
>   `LinkResolverRegressionTest`; no further change.

> ## ✅ SHIPPED 2026-08-16 / PROMOTED 2026-08-17 — v1.11.13 (77), **ALL THREE TRACKS**
>
> Commits `3b15767a4f` (the work) and `b2de6382dd` (the promotion).
> Gates: `BUILD SUCCESSFUL` · **5,632 tests / 583 classes / 0 failures** (`gradlew test`, every
> module and flavour) · EN/AR string parity 56/56 · `aapt2` reads **77** in all three APKs.
> Verified live by DOWNLOADING each published APK from `releases/latest/download/` and reading it:
> 77 / 77 / 77 for `com.nourtube.app`, `.shared` and `.plus`; all three configs at **77**.
>
> ⚠️ **`lintPersonalDebug` was NOT completed** — it hung past 20 minutes and was killed to free the
> Gradle lock. Its main risk (missing translations) was checked directly instead: 56 EN / 56 AR,
> none missing either way. Worth one clean lint run next session.
>
> Two things, one release: the Facebook/Instagram "private" report is finally dead on BOTH paths,
> and the bottom bar lost its duplicate TV section.
>
> ### 1. The regression: the v1.11.9 fix only ever covered ONE of the two paste paths
>
> `TikTokViewModel.resolveLink` was the **last caller in the app** of the legacy
> `ResolverEngine.resolve()` — the entry point that collapses every outcome to `null`. Four lines
> later it printed the exact sentence v1.11.9 was written to delete: *"Private/login-only videos
> (most private Facebook/Instagram) can't be resolved."* `TikTokScreen` feeds every pasted `http…`
> link into it (line ~180 on the Search action, ~228 on paste), so a **public** Facebook or Instagram
> link pasted into the TikTok tab was still told it was private — whatever had actually failed.
>
> v1.11.9 fixed `LinksViewModel` (the Links & Shared box and the share sheet) and missed this one.
> That is why the owner saw the bug "come back" without the resolver itself ever changing.
>
> Fixed by routing this path through `resolveDetailed` + `resolveFailureMessageWithInstanceHint`.
> The invariant — only `LoginRequired` may say "private" — is now asserted over **every** enum value
> for **both** message functions.
>
> ### 2. The owner's screenshot: a video link was in the "Resolver instances" box
>
> `https://www.facebook.com/share/v/…` was typed into Settings ▸ Resolver ▸ *Resolver instances*.
> `instances()` uses the user's list **instead of** `DEFAULT_INSTANCES`, and `parseInstances`
> accepted anything starting `http`, so every cobalt POST went to facebook.com — which answers HTML,
> not JSON. Facebook, Instagram, X and the TikTok fallback all died at once, which is exactly the
> "Instagram also fails" half of the report. `parseInstances` now drops content-site hosts
> (host-suffix matched, so `cobalt.facebook-tools.example` still works), the list falls back to the
> defaults, and Settings shows a warning instead of failing silently.
>
> ### 3. Nour TV is off the bar; Services took its slot
>
> The bar carried two TV destinations. Nour TV's **tab** is gone; its **route stays registered** so
> old deep links and restored back-stack entries still resolve. Live TV is untouched.
>
> **The `nourtv` package was deliberately NOT deleted.** The dependency check found that
> `com.nourtube.app.football` — v1.11.11's feature — was reachable *only* through Nour TV's LIVE
> EVENT chip. Deleting the package would have silently removed a working feature, so football got
> its own route and its own Services card instead.
>
> Services groups what was one long settings list into cards: Support · Sharing and transfer ·
> Updates (with the running version, using the existing `CheckForUpdates`, so forced-update
> behaviour is untouched by construction) · Appearance · Notifications · Link resolver · Live
> scores. Each settings card opens **the same** `AppSettingsScreen` scoped to one `SettingsSection`
> — nothing is reimplemented, so the hub and Settings cannot drift apart.

> ### 4. Promoted to shared + plus the next day — and why they were REBUILT
>
> The owner approved the promotion on 2026-08-17, lifting the standing personal-first hold. Both
> flavours were **rebuilt at 77**, not config-bumped, and that distinction matters: the shared/plus
> assets attached to the v1.11.13 release were still the unchanged **v1.11.12 binaries (76)**, put
> there only so `releases/latest/download/...` kept resolving while those tracks were held at 69.
> Bumping their configs to 77 while the APK behind the URL was 76 would have left both flavours in a
> **permanent update loop** — the gate rejecting the very download it had just told them to install.
> `scratchpad/promote_shared_plus_77.py` therefore deletes the stale assets, uploads the fresh ones,
> and only then writes the configs. **Reuse that script's shape, not the older
> `promote_shared_plus.py`, whenever the held flavours are behind on code rather than just on config.**
>
> Their release notes cover **69 → 77** (`scratchpad/message_shared_plus_77.py`), not just this
> round — shared/plus had been held since v1.11.4, so a v1.11.13-only note would have been
> misleading.

> ## ✅ SHIPPED 2026-08-13 — v1.11.12 (76), PERSONAL ONLY
>
> Commit `38a1333e69`. `update.json` → **76**; shared/plus untouched at **69**.
> Gates: `BUILD SUCCESSFUL` (35m 01s) · **5,388 tests / 562 classes / 0 failures** · all three APKs
> from this build · `aapt2` reads 76 in each. Verified live: all three assets on the release, all
> three download URLs 200, raw configs 76/69/69, published personal asset byte-identical in size
> (38,125,749) to the gated local APK.
>
> ### 🔴 The playback bug, as first recorded in v1.11.12 (STILL OPEN — see the top of this file)
>
> **TikTok / Facebook / Instagram videos download but do not PLAY.** Not fixed. Do not start by
> re-guessing — one hypothesis has already been measured and killed:
>
> > **DISPROVEN: the User-Agent theory.** Playback used Media3's default agent while every
> > hand-rolled HTTP call in the app (`IptvDownloadWorker`, `TikTokSource`, `XtreamApi`) sets a
> > browser one — which fits the symptom exactly. **Measured 2026-08-13 and false:** a live
> > `v19.tiktokcdn.com` URL and a live `video-*.xx.fbcdn.net` URL each returned **HTTP 206** to
> > Media3's default agent, to a browser agent, **and to no `User-Agent` header at all.**
>
> `MediaHttpFactory` (in `:player`) was kept but is **hardening, not a fix**, and its KDoc says so.
> It sets `allowCrossProtocolRedirects` (a real failure mode: `DefaultHttpDataSource` refuses
> `https → http` and these CDNs redirect) and keeps the resolve-agent and play-agent identical.
>
> **The next move is not more code.** Since v1.11.3 `PlayerScreen` renders `state.message`, the
> specific failure reason. **Ask the owner what the screen actually says when playback fails**, or
> get `adb logcat -s NourTubeExtract`. Two more corrections worth carrying:
>
> - **The in-feed TikTok player was never removed.** v1.11.8 swapped it libVLC → ExoPlayer; the
>   `VerticalPager` preview still exists in `TikTokScreen.TikTokVideoPlayer`. There is nothing to
>   "restore" — something makes playback *fail*.
> - ~~**Facebook `/share/v/` links are permanently unresolvable anonymously**~~ **(WRONG — disproved in v1.11.15; see the Facebook RUNBOOK at the top)** (v1.11.10), so any such
>   entry already in Links & Shared can never play. Some of the owner's failing items are these.
>
> ### What v1.11.12 did fix, with root causes
>
> - **"I opened it and it still says new."** The feed read only `WatchedVideosRepository` (the
>   60%/2-min `WatchedRule` — the owner's own earlier correction, deliberately unchanged) and ignored
>   the other signal the app already writes: `PlayerLibraryBridge.onVideoOpened` records a
>   watch-history entry on every player open, and **nothing was reading it**. Opened videos now leave
>   both the 24h feed and the New·48h tab; they remain in Library ▸ History.
> - **"Only some subscribed channels."** `fetchSubscriptionsFeedWindow` started **one YouTube
>   extraction per channel simultaneously** and dropped failures silently — the exact burst v1.11.3
>   documents as having got the device IP throttled, which is why the missing channels differed run
>   to run. Now `FEED_FETCH_CONCURRENCY = 4`.
> - **A shared link now opens and plays immediately** (`LinksViewModel.autoPlayId`, consumed once so
>   rotation can't re-open it) while still being saved to Links & Shared.

> ## ✅ SHIPPED 2026-08-13 — v1.11.11 (75), PERSONAL ONLY
>
> Commit `7aeb5ab8d0`. Release `v1.11.11` on `Eslamfoka/nourtubeapk` carries all three arm64 APKs.
> `update.json` → **75** (forced). `update-shared.json` / `update-plus.json` **untouched, still 69**
> — verified after the write, not assumed.
>
> | Gate | Result |
> |---|---|
> | 1 — `BUILD SUCCESSFUL` (31m 44s) | ✅ |
> | 2 — test XMLs | ✅ **5,384 tests / 562 classes / 0 failures / 0 errors** |
> | 3 — all three APKs from this build | ✅ |
> | 4 — `aapt2` reads `versionCode=75` in each APK | ✅ |
>
> **Verified live:** release carries **all three** assets (checked explicitly this time — see the
> v1.11.10 near-miss below); all three `releases/latest/download/…` URLs answer **200** with
> `application/vnd.android.package-archive`; raw `update.json` reads **75**, shared/plus **69**; and
> the published personal asset is **byte-identical in size (38,123,525)** to the gated local APK,
> whose `aapt2 dump badging` reads `versionCode='75' versionName='1.11.11'`.
>
> Suite across this session: **4,910 → 5,384 tests** (73 → 74 → 75).
> Pipeline: `scratchpad/ship9.sh` + `publish_v11111.py` + `message_v11111.py` + `commit_v11111.txt`.
>
> ## ⚽ v1.11.11 (75) — the football feature had no data, and now does
>
> **The owner's report:** LIVE EVENT was a blank screen with a spinner, with "Egyptian Premier
> League" and "Today" selected. **The screen was never broken — its data source was empty.**
> Measured on 2026-08-13, both providers, same day:
>
> | provider | fixtures that day |
> |---|---|
> | TheSportsDB free key `3` (what it was using) | **3 worldwide** — 2 Chilean, 1 American |
> | API-Football, owner's key | **120 across 35 leagues** |
>
> `FootballKeyStore.provider()` falls back to `SportsDb` unless an api-sports.io key has been typed
> into Settings, and one never had been. So the feature ran on a source returning three fixtures a
> day, and the owner's league filters matched none of them.
>
> ### 🔑 The key is bundled — PERSONAL ONLY, and that gate must stay
>
> `FootballKeyStore.BUNDLED_API_FOOTBALL_KEY` is gated on `BuildAudience.isOwnerBuild`. The free plan
> is **100 requests per day per key**, and a key baked into a hand-out APK is drawn on by every
> install the owner ever gives away — and readable by anyone who unzips it. Hand-out builds keep a
> blank default. A key typed in Settings still wins, so a paid plan needs no rebuild.
>
> ### 📉 The feature now costs LESS quota than before
>
> The old load called `upcoming(7)` — **eight requests per refresh**, mostly on days nobody was
> looking at. It is now **one request per day viewed**; a past day is cached for a week (it cannot
> change), standings and h2h for six hours, live scores merged only when the day on screen is today.
> `upcoming()` is now unused and carries a warning so it isn't casually reinstated. Remaining quota
> is read from `/status` and shown once it drops below 15.
>
> ### ⚠️ The trap: API-Football reports plan restrictions with HTTP 200
>
> **Same class as tikwm's `{"code":-1}` behind HTTP 200, which survived a whole release.** A refused
> request answers `200`, `results: 0` and an `errors` **object**. Nothing fails at the transport
> layer, the list parses to empty, and the section renders blank as though the app were broken.
> Measured on the owner's key:
>
> | request | free plan |
> |---|---|
> | `fixtures?date=` — the whole match list | ✅ works, current season |
> | `fixtures?live=all` | ✅ |
> | `fixtures/headtohead?h2h=A-B` **without** `last` | ✅ 35 results |
> | `last=` / `next=` parameters | ❌ **refused outright** |
> | `standings` / `fixtures?team=` outside seasons **2022–2024** | ❌ refused |
>
> So head-to-head is fetched **without `last`** and trimmed locally, and team fixtures are addressed
> **by season** — that is what makes them work at all. Current-season standings and team history are
> genuinely unavailable on the free plan; `parseApiFootballPlanError` detects the refusal and the UI
> states it plainly rather than showing an empty table. **`errors` is an ARRAY on success and an
> OBJECT on failure** — both handled, with a test pinning that a successful body reports none.
>
> ### What was built
>
> - **Date strip** — a week back, a fortnight forward; Yesterday/Today/Tomorrow named rather than
>   dated (`matchDayTabs`, pure, tested).
> - **Grouped by competition** (`groupByLeague`, pure, tested): followed leagues first, then any
>   league with a match in play, then earliest kick-off.
> - **Match-detail pane**: score/status, kick-off, stadium, competition + round, head-to-head, and
>   the league table with both teams highlighted.
> - **Team pane** via either badge: W/D/L form, last results, next matches, table, follow toggle.
> - **"Watch on your channels" sits directly under the scoreline, above every statistic** — it ranks
>   the user's own Xtream channels via the existing `findMatchChannels()` and plays one on a tap.
>   This already existed; it is now reachable and populated. It is the one thing FotMob cannot do,
>   which is why it is placed first.
> - Detail and team panes are **panes inside the football screen, not global routes**, so the app's
>   route table is untouched.
>
> ### Where the code lives
>
> | Concern | File |
> |---|---|
> | Bundled key + provider choice | `app/.../football/FootballKeyStore.kt` |
> | Date strip + league grouping (pure) | `app/.../football/MatchDay.kt` |
> | Standings / quota / plan-error parsers | `app/.../football/ApiFootball.kt` |
> | Caching + detail endpoints | `app/.../football/FootballRepository.kt` |
> | Detail + team state | `app/.../football/FootballDetailViewModel.kt` |
> | Detail + team UI | `app/.../football/FootballDetailScreens.kt` |
> | Date strip UI + grouped list | `app/.../football/FootballMatchesScreen.kt` |
> | IPTV channel matching (unchanged) | `app/.../football/MatchChannelFinder.kt` |
>
> ### 🧪 Ask the owner
>
> 1. Nour TV ▸ **LIVE EVENT** — a full day of matches, grouped by league?
> 2. Slide the date strip to **Yesterday / Tomorrow** — do those days load?
> 3. Tap a match — score, stadium, head-to-head. Does **"Watch on your channels"** list the right
>    channels, and does tapping one play it?
> 4. Tap a team badge — does the team page open?
> 5. Does a "Not on the free API plan" note appear where a table would be? **That is correct
>    behaviour, not a bug** — see the table above.
>
> ### Remaining limitations
>
> - **Current-season league tables and team history need a paid plan.** Not fixable in code.
> - **100 requests/day.** Caching makes a normal evening comfortable; heavy date-flicking can still
>   exhaust it, and the app then says so while cached days keep working.
> - **No lineups, injuries or live commentary** — paid endpoints, not attempted.
> - **Other free APIs were checked and are worse for these leagues:** football-data.org's free tier
>   is ~12 European competitions (no Egyptian, no CAF); Sportmonks free is Danish + Scottish only;
>   TheSportsDB free measured at 3/day. API-Football is the right choice.
> - Not device-tested.

> ## 🩹 v1.11.10 (74) — a public Facebook video was being called "deleted"
>
> The owner shared a live public video from a **verified page** and got *"isn't available any more —
> it may have been deleted"*. **The bug was mine, introduced in v1.11.9.**
>
> I mapped cobalt's `error.api.fetch.empty` to `Unavailable` on the strength of a probe that used a
> **fabricated** Facebook id — which of course answered "empty", because it did not exist. That is
> generalising from an invalid fixture, and it is the same family as the "HTTP 200 is not success"
> trap this codebase keeps meeting.
>
> Re-probed against the owner's **real** share ids:
>
> | request | answer |
> |---|---|
> | `facebook.com/share/v/1CfuECrRNt/` | `error.api.fetch.empty`, 3 attempts of 3 |
> | `facebook.com/watch/?v=<public>` | resolves, real fbcdn mp4 — same instance, same second |
>
> So the instance is healthy for Facebook; `fetch.empty` means *"the fetch came back empty"*, never
> *"the content is gone"*. **Only cobalt's explicit `content.*.unavailable` codes may now claim
> deleted.**
>
> ### Why `/share/v/` links cannot be opened by anything, and what the app says instead
>
> Also measured: Facebook answers `/share/v/` with an **HTTP 200 "Sorry, something went wrong" error
> page** for every anonymous host and User-Agent tried — `www`, `m`, `mbasic`, desktop UA, mobile UA,
> with and without the tracking parameters. So the HTML scrape has nothing to read either. (The
> v1.11.9 tracking-param stripping was tested as a suspect and **ruled out** — identical failure with
> and without it.)
>
> There is no route, so the app now says the useful thing: `ResolveFailure.ShareLinkUnresolvable`
> tells the user to open the video in Facebook and copy the direct link (`/watch/`, `/reel/` or
> `/videos/`), which provably resolves. It is its own reason rather than `Temporary` because "try
> again later" would be advice that never comes good.
>
> **Two invariants are now asserted over EVERY `ResolveFailure` value**, so neither wrong claim can
> be reintroduced by a later branch:
> - only `LoginRequired` may say "private" or "login" (v1.11.9);
> - only `Unavailable` may say "deleted" / "no longer exists" (v1.11.10).
>
> ### ⚠️ A publish near-miss worth remembering
>
> The v1.11.10 upload returned **HTTP 500 for the Shared APK** while personal and plus returned 201,
> and `publish_*.py` does not check the upload status. `releases/latest` had already moved to
> v1.11.10 **with Shared missing**, so any shared user below code 69 would have been forced to update
> into a **404**. Caught by listing the release assets afterwards and re-uploading. **Add an
> upload-status assertion to the publish script** — it is the one step in the pipeline with no gate.

> ## ✅ SHIPPED 2026-08-13 — v1.11.9 (73), PERSONAL ONLY
>
> Commit `e32055a791`, pushed to `Eslamfoka/nourtube`. Release `v1.11.9` on `Eslamfoka/nourtubeapk`
> carries all three arm64 APKs. `update.json` → **73** (forced). `update-shared.json` /
> `update-plus.json` **not touched, still 69** — verified after the write, not assumed.
>
> | Gate | Result |
> |---|---|
> | 1 — `BUILD SUCCESSFUL` (12m 23s) | ✅ |
> | 2 — test XMLs | ✅ **5,186 tests / 550 classes / 0 failures / 0 errors** |
> | 3 — all three APKs from this build | ✅ |
> | 4 — `aapt2` reads `versionCode=73` in each APK | ✅ |
>
> **Verified live, not merely written:** API *and* raw both read **73 / 69 / 69**;
> `releases/latest` resolves to **v1.11.9** with all three assets; the personal `download_url`
> answers **200** with `application/vnd.android.package-archive` and first bytes `PK`; and the
> published asset is **byte-identical in size (38,098,061) to the gated local APK**, whose
> `aapt2 dump badging` reads `versionCode='73' versionName='1.11.9'`.
>
> The suite went **4,910 → 5,186 tests** (+276). Pipeline: `scratchpad/ship7.sh` +
> `publish_v1119.py` + `commit_v1119.txt`; copy and bump for the next round.
>
> ### 👉 START HERE NEXT SESSION — nothing below is device-confirmed
>
> The owner asked for this round to be shipped autonomously, so **no on-device testing happened**.
> Everything is backed by unit tests, live resolver probes and the four gates — none of that is a
> phone. Ask for these:
>
> 1. **Facebook — the headline fix.** Share a *public* Facebook video from the Facebook app's share
>    sheet into NourTube (this is the `fb.watch` / `share/v` path that was broken). Does it import
>    and play? Try a pasted `facebook.com/watch/?v=…` link too.
> 2. **A genuinely private Facebook video must still be refused** — and should now say *private or
>    needs a login* specifically, not the old catch-all.
> 3. **Instagram** — paste/share a public reel; it should behave exactly as before.
> 4. **Subscriptions** — the main tab should show only the last 24 hours, and the **New · 48h** tab
>    the last two days with a count on the tab.
> 5. **Channel pages** — open any channel, subscribed or not: newest video first, oldest last.
> 6. **A saved Facebook/Instagram link opened the next day** should now re-resolve itself and play
>    rather than failing (this is the expiry path; it can only be tested after a few hours).
>
> **Still open from earlier rounds, never confirmed across five sessions — ask again:** queue
> advancing with the screen off; the notification ▶ after a video ends; whether v1.11.6's IPTV
> reconnect fix holds on their portal; whether queue-prefetch made advances feel faster; and whether
> v1.11.7 fixed TikTok search on their phone.
>
> ### ⚠️ Remaining limitations, stated rather than hidden
>
> - **No device test at all this round** (above). The Facebook fix is verified against the live
>   cobalt instance and by 60 new unit tests, but not on the owner's phone.
> - **A real `fb.watch` id was never resolved end to end.** Both halves were proven separately —
>   `fb.watch` 302s to `www.facebook.com/…`, and cobalt resolves a public `watch/?v=…` — but no
>   genuine share link existed to test the composition. **This is the single most valuable thing the
>   owner can check.**
> - **Cobalt instances still rot.** `co.otomir23.me` answered v11.7.1 today;
>   `cobalt-api.kwiatekmiki.com` returned nothing. The default list will need re-probing again — the
>   check is a POST of `{"url":"…"}` looking for `"status":"tunnel"`.
> - **The `oe`/`_nc_exp` expiry parameters are Meta's, not a documented contract.** If they rename
>   them, `isExternalMediaExpired` returns `false` and playback degrades to exactly the pre-v1.11.9
>   behaviour — never worse.
> - **Download pause/resume is still NOT implemented** (see the v1.11.8 note below) — unchanged.
> - **`recencyShuffledFeed` still has a misleading name**; it no longer shuffles and is a plain
>   `take(15)` prefix for Home's section. Left alone deliberately to keep this round's diff honest.
>
> ## 📌 v1.11.9 (73) — what changed and why
>
> Four requirements, delivered in one round. The fourth is a real bug with a **measured** cause, not
> a reasoned one.
>
> ### 1 + 2 — the feed splits into two windows over ONE cache
>
> **The main Subscriptions feed is now 24 hours; a separate "New" category shows the full 48.**
>
> The important design point, because it is what makes everything else free: the refresher still
> fetches and persists the **48-hour superset exactly as before**, and the two surfaces are
> *view-layer window filters* over that one cache (`subscriptionsWindow` / `newCategoryWindow` in
> `SubscriptionsFeedAssembly.kt`). So the New category costs **no extra network**, and cache-first
> rendering, the 10-minute stale-refresh rule, the mutex, the "an empty refresh never blanks a good
> cache" guard and the persistent watched state all apply to it without being re-implemented.
>
> - `FEED_CACHE_WINDOW_HOURS = 48` (what is fetched), `SUBSCRIPTIONS_WINDOW_HOURS = 24`,
>   `NEW_CATEGORY_WINDOW_HOURS = 48`. The last two are **deliberately not defined in terms of the
>   first** — they answer different questions, and a later change to one must not silently move the other.
> - **New is a superset of the feed by construction**, asserted by a test. That is what keeps "in
>   the feed" and "in New" one story: a video can never drop out of both.
> - Surfaces: a two-tab `TabRow` on Subscriptions (the New tab carries its count), and Home's
>   existing `HomeFilter.NEW` chip — which until now showed a *copy of the block directly above it*
>   and so did no work at all.
> - Still **no caps**, and switching tabs never fetches.
> - Badges are unchanged and now read correctly by accident of good design: everything in the 24-hour
>   feed is NEW, and the New tab shows NEW for the first day and UNWATCHED for the second.
>
> ### 3 — channel pages are chronological
>
> `ChannelViewModel.load()` assigned `result.value.videos` **verbatim**, so the order was whatever
> the extractor's page happened to carry — usually but *not reliably* newest-first, because pinned
> uploads, shorts/live shelves and "popular" sort orders all disturb it. Now
> `sortedByUploadDateDescNullsLast()`. No window filter, no cap, unknown dates last rather than
> dropped, and identical for subscribed and unsubscribed channels. Pull-to-refresh untouched.
>
> ### 4 + 5 — public Facebook videos reported as private
>
> **Two independent causes. Both found by probing the live resolver, not by reading more code.**
>
> #### Cause A — cobalt refuses short links, and short links are what the share sheet produces
>
> Probed 2026-08-13 against the app's own default instance (`co.otomir23.me`, v11.7.1):
>
> | URL posted to cobalt | answer |
> |---|---|
> | `www.facebook.com/watch/?v=<public id>` | `status:"redirect"` + a real `fbcdn.net` mp4 |
> | `fb.watch/<id>/` | `{"status":"error","error":{"code":"error.api.fetch.short_link"}}` |
> | `facebook.com/share/v/<id>/` | `error.api.fetch.empty` |
>
> **Cobalt will not follow short links, by design.** `fb.watch/…` and `facebook.com/share/v/…` are
> exactly what Android's Facebook share sheet hands you — so the owner's single most common way of
> importing a Facebook video was failing at the first resolver every time, then failing again at the
> HTML scrape, and being reported with a message that named "private".
>
> `fb.watch/<id>/` answers **302 → `www.facebook.com/…`**, and `facebook.com/share/v/…` answers
> **302 → `m.facebook.com/share/…?wtsid=rdr_…`**. So the fix is to expand the redirect first:
> `UrlExpander` + `normalizeForResolvers` (in `FacebookUrl.kt`) expand, then canonicalize
> (`m.`/`web.`/`mbasic.` → `www.`, `l.facebook.com/l.php?u=` unwrapped, per-share tracking params
> stripped) **before any resolver sees the URL**. Non-Facebook links cost no round trip.
>
> Stripping `fbclid`/`wtsid` matters beyond tidiness: they are **per-share**, so two shares of one
> public video used to look like two different videos to everything keyed on the page URL —
> including `ExternalVideoRegistry`'s `sha1(page URL)` id, and therefore its watched state.
>
> #### Cause B — the app knew more than it said, for the third time
>
> `parseCobaltResponse` returned `null` for *every* error shape, and `LinksViewModel.kt` rendered one
> hardcoded sentence: *"private or login-only pages (most private Facebook and Instagram)"*. A dead
> instance, a network drop, a short-link refusal and a genuinely private video were **indistinguishable
> to the user** — and all four were called private. Cobalt names the cause precisely in its response
> and the app was discarding it. Same defect class as v1.11.3's player screen and v1.11.5's tikwm
> message.
>
> Now `ResolveOutcome` / `ResolveFailure` carry the reason to the surface, and the message
> distinguishes: **public resolved · login-required/private · deleted/unavailable · unsupported URL ·
> temporary resolver-network failure · expired media needing re-resolution**.
>
> **⚠️ Two rules here that must not be "simplified" later:**
>
> - **An unknown cobalt code maps to `Temporary`, never `LoginRequired`.** Community instances run
>   different cobalt versions, so unknown codes are normal operation. Calling an unrecognised failure
>   "private" *is* the bug this release fixes.
> - **Only `LoginRequired` may use the words "private" or "login".** A test asserts this over **every**
>   `ResolveFailure` value, so a reason added later cannot quietly opt back into the wording.
>
> **No privacy check was weakened.** Nothing logs in, sends a cookie, or reads private app data; the
> expander only follows the redirect chain a browser would follow for the same link. A genuinely
> private video still comes back `LoginRequired` and is still refused. `parseFacebookVideoUrl` and
> `parseOgVideo` are **unmodified** — the "do not damage Facebook" constraint held; the change is
> additive and upstream of them.
>
> ### The Facebook/Instagram "dedicated player" — read this before changing it
>
> The request asked for "a dedicated player implementation … while preserving the same general
> NourTube visual quality and controls where technically possible". **What was built is a dedicated
> resolution/playback *path*, not a second player UI**, and that is a deliberate call worth stating
> plainly:
>
> - v1.11.8 exists largely to *delete* the TikTok feed's private libVLC player, precisely so external
>   media gets resume, the media notification, background playback, PiP, speed, subtitles, the queue
>   and v1.11.3's real error messages without any of it being reimplemented. Building a second player
>   for FB/IG would reintroduce exactly what that round removed and would **lower** visual quality and
>   control parity, not preserve it.
> - What these two sites genuinely need that YouTube does not is **expiry handling**: their CDN URLs
>   are *signed* and die within hours, so a link saved yesterday holds a URL the CDN now rejects.
>   `ExternalMediaExpiry.kt` reads the `oe` (hex epoch seconds) / `_nc_exp` (decimal millis) signature
>   parameters, and `LinksViewModel.freshPlayerIdFor` re-resolves from the **stable page URL** when
>   expired — same id, so watched state and resume position survive.
> - **The fast path costs nothing**: a URL with no expiry, or one still valid, is registered and
>   returned with no request. That is every TikTok link, every direct media URL and every local file.
>
> **If the owner does want a visually distinct FB/IG player surface, that is a new round** — say so
> rather than bolting it on, because the shared player is load-bearing for six other features.
>
> ### Where the code lives
>
> | Concern | File |
> |---|---|
> | The two windows | `feature-browse/.../SubscriptionsFeedAssembly.kt` |
> | New category + tab state | `feature-browse/.../SubscriptionsViewModel.kt`, `SubscriptionsScreen.kt` |
> | Home's NEW chip | `feature-browse/.../BrowseViewModel.kt` |
> | Channel ordering | `feature-browse/.../ChannelViewModel.kt` |
> | FB URL rules (pure) | `app/.../resolver/FacebookUrl.kt` |
> | Short-link expansion | `app/.../resolver/UrlExpander.kt` |
> | Typed failures + messages | `app/.../resolver/ResolveOutcome.kt` |
> | Cobalt error codes | `app/.../resolver/CobaltResolver.kt` (`parseCobaltOutcome`) |
> | Routing | `app/.../resolver/ResolverEngine.kt` (`resolveDetailed`) |
> | Expiry rule (pure) | `app/.../links/ExternalMediaExpiry.kt` |
>
> Plan: `docs/superpowers/plans/2026-08-13-feed-windows-channel-order-facebook.md`.


> ## ✅ SHIPPED 2026-08-12 — v1.11.8 (72), PERSONAL ONLY
>
> Commit `9f18c60ff7`, pushed to `Eslamfoka/nourtube`. Release `v1.11.8` on `Eslamfoka/nourtubeapk`
> carries all three arm64 APKs. `update.json` → **72** (forced). `update-shared.json` /
> `update-plus.json` **not touched, still 69** — verified after the write, not assumed.
>
> | Gate | Result |
> |---|---|
> | 1 — `BUILD SUCCESSFUL` (12m 41s) | ✅ |
> | 2 — test XMLs | ✅ **4,910 tests / 532 classes / 0 failures / 0 errors** |
> | 3 — all three APKs from this build | ✅ |
> | 4 — `aapt2` reads `versionCode=72` in each APK | ✅ |
>
> **Verified live, not merely written:** API and raw both read 72/69/69; `releases/latest` resolves
> to `v1.11.8`; the personal `download_url` answers 302 → 302 → **206** with
> `Content-Disposition: attachment`, `application/vnd.android.package-archive`, first bytes `PK`;
> and the published asset is **byte-identical in size (38,093,049) to the gated local APK**, whose
> `aapt2 dump badging` reads `versionCode='72' versionName='1.11.8'`.
>
> The full suite went from **4,444 → 4,910 tests**. The pipeline is `scratchpad/ship6.sh` +
> `publish_v1118.py` + `commit_v1118.txt`; copy and bump for the next round.
>
> ### 👉 START HERE NEXT SESSION — the owner is mid-test, ASK FOR RESULTS FIRST
>
> **State as of the end of 2026-08-12: the owner took the update and went to sleep, saying they
> would test and come back with feedback.** So the very first move next session is to ask for it —
> do not assume any of the below passed, and do not start new work until they answer.
>
> Their earlier "no update showing" was **not** a bug: it came while the APKs were still uploading,
> and `update.json` is deliberately written only after all three finish (plus `raw.githubusercontent`
> caches ~5 min). It appeared once the write landed.
>
> **v1.11.8's own checks, none confirmed:**
>
> 1. Drag-reorder the channels — does the order show on **Home** as well as Subscriptions?
> 2. Watch something properly — does it leave the feed and appear in **Library ▸ Watched**?
> 3. Does the feed show *everything* from the last 48h now (the old build capped it at 3 per channel)?
> 4. Paste or share a TikTok/Facebook link into **Links & Shared** — does it open in the normal
>    player, with background playback and PiP?
> 5. Does the app feel lighter opening Home/Subscriptions? (That is what the shared cache is for.)
>
> **Still open from earlier rounds, none ever confirmed across four sessions now — ask again:**
> queue advancing with the screen off; the notification ▶ after a video ends; whether the v1.11.6
> IPTV reconnect fix holds on their portal; and whether the queue-prefetch work (shipped inside 72)
> made advances feel faster.
>
> **Do not promote shared/plus until the owner approves.** Both are live at 69;
> `scratchpad/promote_shared_plus.py` with `TAG=v1.11.8` / `VERSION_CODE=72` does it with nothing
> to rebuild.
>
> ## 📺 What v1.11.8 actually changed
>
> ### Feature 1 — the subscriptions feed
>
> - **Manual channel order.** Stored as its own DataStore key (`subscription_order_json`), *not* a
>   field on `SubscribedChannel` — so Takeout import/export, the seeder and the options-sheet
>   subscribe all keep working untouched, and a reorder is one small write. `orderSubscriptions()`
>   owns every reconciliation rule between the two independently-written keys, and one test pins the
>   invariant that **every subscribed channel survives ordering** (a stale order must never hide a
>   channel from the user's own feed).
> - **48-hour window, no caps.** `MAX_VIDEOS_PER_CHANNEL = 3` and `MAX_SUBSCRIPTIONS_FEED_VIDEOS = 50`
>   are **deleted**. Those caps are why the owner could not see everything their channels posted.
> - **The user's channel order beats recency**, deliberately — a merged newest-first feed would make
>   reordering twenty channels change nothing visible.
> - **The feed shows UNWATCHED only.** A meaningfully watched video *leaves* it for Library ▸
>   Watched. Filtering happens at the view layer, never by deleting from the cache, so a refresh
>   cannot resurrect one as new and "mark as unwatched" restores it instantly.
> - **Watched = 60%, or 2 minutes for videos ≤10 minutes.** The length gate is the owner's explicit
>   correction: a two-hour film is watched at 1h12m, **never at two minutes**.
> - **Watched and resumable are independent.** `WatchPositionStore` keeps its own 95% rule; marking
>   watched never clears the position. A film 60% through is in Watched *and* in Continue Watching,
>   and both are correct.
> - **One shared feed for three screens.** `SubscriptionsFeedRefresher` (`@Singleton`, with a
>   `Mutex`) replaced Home, Subscriptions and Notifications each fanning out across every subscribed
>   channel on every open. Cache renders instantly; a fetch runs only when >10 min stale. The mutex
>   matters: two screens opening back-to-back would otherwise both fan out — forty extractions for
>   one user action, the exact burst that got the device IP throttled in v1.11.3.
> - **An empty refresh never blanks a good cache** — far likelier a network failure than two silent
>   days across every channel.
> - **Weekly maintenance** trims the cache, warms the feed, and compacts the watched list to 2000,
>   **reporting what it removed** on the Watched screen. Trimming is fine; doing it invisibly is not.
>
> ### Feature 2 — Links & Shared
>
> - **`ExternalVideoRegistry` ids are now `sha1(source page URL)`**, not a counter. The counter made
>   the id an accident of registration order, so one link imported twice got two ids and downloaded
>   twice, and a resume position saved against `ext_3` pointed at a different video after restart.
>   Keying on the **page** URL (not the signed media URL, which expires in hours) is what makes a
>   saved link still work next week; `update()` re-points an id after re-resolution without
>   orphaning its watched state.
> - **The TikTok feed's private libVLC player is gone.** Tapping a video opens the **shared**
>   `PlayerScreen` via the `ext_` id, so reels get resume, notification, background, PiP, speed,
>   subtitles, the queue and v1.11.3's real error messages — none of it reimplemented.
> - **Documented limitation (do not "fix" this):** the inline feed preview is **session-less** on
>   purpose. `PlaybackService` hosts exactly one `MediaSession` and a `VerticalPager` keeps ~3 pages
>   composed; if each page owned the session, swiping would repeatedly hijack the media notification
>   and stop whatever was actually playing.
> - **libvlc.so STAYS** (19.3 MB, 52% of the APK) — IPTV live channels still need it. This migration
>   removed a duplicate *engine*, not the binary. **There is no size win; do not claim one.**
> - **The Round 26 drag-to-seek in the feed was removed** — it was exactly the second, ad-hoc player
>   experience this round exists to eliminate. Pause moved to an explicit rail control.
> - **Links & Shared is a list** (thumbnail, title, source chip, duration, NEW/UNWATCHED/WATCHED)
>   built by *wiring what existed*: `ResolverEngine`, `TikTokImportedStore`, `IptvDownloadManager`,
>   `PlayQueue`, `WatchedVideosRepository`. No new player, downloader, queue or history.
> - **The share sheet now lands here**, not on the swipe feed — a shared link is something the user
>   wants kept, and the feed showed it as a one-shot view the next search replaced.
> - **Local WhatsApp Status** is listed from folders the user already granted. No private app data.
> - **`PlayQueue` gained shuffle, queue-level repeat and previous.** A test caught a real bug in
>   `previous()`: `popNext` records what it hands out, so the played list's head is the video
>   playing *now* — returning it would have handed back what was already on screen.
>
> ### ⚠️ Known limitation carried forward: download pause/resume
>
> **Verified rather than assumed, and NOT implemented.** `IptvDownloadWorker` has **cancel**
> (`isStopped` checked per segment) and **retry** (`Result.retry()`), but **no byte- or
> segment-level resume**: the temp `.ts` is deleted in a `finally` on every path, so a retry
> restarts from segment 0. Real resume means keeping the temp file across attempts under a
> deterministic name and tracking segments written. That is a genuine change to a pipeline that
> already burned two rounds (v1.10.1, v1.11.6), so it was left out rather than shipped untested on
> the eve of a release. **This is the first thing to pick up if the owner asks for pause/resume.**
>
> ### Other UI polish deliberately left for next round
>
> The queue *panel* still uses its existing up/down arrows. `PlayerLibraryBridge` now exposes
> `shuffleQueue()`, `repeatQueue`/`setRepeatQueue()`, `previousQueued()` and `moveQueued(from,to)`,
> and `core-ui`'s `DragReorderList` is ready — the panel just needs the controls wired in.
>
> ### Design + plan documents for this round
>
> `docs/superpowers/specs/2026-08-12-subscriptions-feed-and-shared-links-design.md` and
> `docs/superpowers/plans/2026-08-12-subscriptions-feed-and-shared-links.md`.

> ## 🔎 v1.11.7 — the TikTok fallback that never once worked, in any release
>
> The owner: *"facebook i tested and working but tiktok as u see in photo try to slove it but dont
> damage face"*, with a screenshot of the "TikTok keyword search is blocked right now" card.
> **Facebook is CONFIRMED fixed by v1.11.6.** TikTok was not.
>
> v1.11.6 claimed that when tikwm's keyword search hits its 403 wall, the lookup falls back to the
> hashtag feed. **It never did — not for any query, in any release.** The fallback was built as
> `/api/challenge/posts?challenge_name=<term>`, and that endpoint takes **`challenge_id`**. Every
> hashtag and keyword lookup therefore answered `{"code":-1,"msg":"'challenge_id' is required."}`,
> fell through to the walled search endpoint, and showed the 403 card — with a working route one
> parameter away.
>
> ### ⚠️ The trap that hid all of it: HTTP 200 is not success
>
> **tikwm answers a malformed request with HTTP 200 and `{"code":-1,...}`.** Nothing looked like an
> error at the transport layer, which is why this survived a release. Three defects, all found by
> **probing the live API**, not by reading more code:
>
> | # | Defect |
> |---|---|
> | 1 | `/api/challenge/posts` needs `challenge_id`; getting one is a separate `/api/challenge/info?challenge_name=…` call, so a hashtag lookup is **inherently two requests** |
> | 2 | `/api/feed/list` requires **`region`** (`"region empty"` without it) — this is why **trending was also dead** |
> | 3 | `parseResolverSearchResponse` only accepted `{"data":{"videos":[…]}}`, but `/api/feed/list` returns `{"data":[…]}` — so even a corrected trending request parsed to an empty list |
>
> ### 🧪 Why 11 tests passed through every bit of it
>
> They asserted **which endpoints a lookup chose**, never that a request was **well-formed**. A pure
> path builder cannot check an API contract. The tests now assert the parameter names — one
> explicitly forbids `challenge_name` in any generated path — and the "never rely only on a walled
> endpoint" invariant is restated over *every* route including the two-call hashtag one, because
> checking only the flat plan would now pass a lookup whose sole flat path is the 403 endpoint.
> `tikwmHashtagTerm()` exists so that routing rule has **one** definition the source and the tests
> both read.
>
> A **fourth** bug surfaced while writing them: `tikwmCleanTerm` stripped the leading `#` *before*
> trimming, so `" #cat"` — ordinary phone-keyboard input — searched for the literal tag `"#cat"`.
>
> ### ✅ Verified end to end against the live service
>
> This is the check the previous round lacked, and no amount of further reasoning substitutes for it:
>
> | query | challenge_id | result |
> |---|---|---|
> | `cat` | 7551 | `code:0`, **17 videos** |
> | `اغاني` | 690903 | `code:0`, **20 videos** |
> | trending (`region=us`) | — | `code:0`, **16 videos** |
>
> **Facebook deliberately untouched** (the owner's explicit constraint): `resolveGenericUrl`,
> `parseFacebookVideoUrl` and `parseOgVideo` are unmodified, the parser change is purely additive,
> and their 23 tests still pass.
>
> **A keyword search returns the matching hashtag's videos — a deliberate degradation**, not TikTok's
> own relevance ranking. Say so if the owner asks why results differ from the TikTok app.

_**Two versionCodes never existed in the wild: 68** (v1.11.3, shipped inside 69) **and a standalone
v1.11.5** (its content shipped inside 70). Desktop ported at 1.9.5, plus the Wi-Fi fast path (rebuilt
2026-08-02)._

> ## ✅ RESOLVED — the v1.11.7 queue-prefetch work SHIPPED inside v1.11.8 (72)
>
> `QueuePrefetchRule.kt` + `QueueAutoAdvancer.prefetchNext()` + `QueueAdvanceTrigger.watchForPrefetch()` were written and committed last round but never
> built. They are in the 72 build. The next queued video's stream is resolved 45s before
> the current one ends, so the advance becomes a `StreamInfoCache` hit. **Still unconfirmed
> on the owner's phone** — ask whether queue advances feel faster.
>
> ## 👉 START HERE — two things are waiting on the owner
>
> 1. **The v1.11.6 IPTV device test, still unanswered.** Play an IPTV movie that used to cut out:
>    playing through, or a "Connection lost at mm:ss · your place is saved" card, are BOTH the fix
>    working. A `Finished playing` over a running film means it missed — get
>    `adb logcat -s NourTubeIptv`. **Also ask whether v1.11.7 fixed TikTok search** (it is verified
>    against the live API but not on their phone).
> 2. **v1.11.7 is the speed round, and it is diagnosed but NOT built.** Owner: *"i feel the app very
>    heavy whan i click on vido take many sec to open and if video finish and the queue next take also
>    time"*. The plan is written up in **`scratchpad/PERF_PLAN_v1117.md`** — read it before touching
>    anything, it records four suspects already RULED OUT by reading the code so they are not
>    re-investigated.
>
> **The confirmed cause of the slow queue advance:** `QueueAutoAdvancer.tryPlay`
> (`app/.../QueueAutoAdvancer.kt:159`) calls `streamResolver.resolveStream()` **at the instant the
> previous video ends** — a full YouTube extraction, whose dominant cost is running YouTube's
> obfuscated `nsig` JS through Rhino in *interpreted* mode (forced on Android, no bytecode gen on
> dex). The user waits through all of it staring at a finished video. Fix: warm `StreamInfoCache`
> ~45s BEFORE the end, from `QueueAdvanceTrigger` (already `@Singleton`, app-scoped, already holds
> `playerConnection`, which already exposes `currentPositionMs()`/`durationMs()`). Cache TTL is 120s,
> so the lead fits. Must fire at most once per video id — repeated fetches are the exact burst
> pattern that got the device IP throttled in v1.11.3.
>
> **For "tapping a video is slow", MEASURE FIRST.** Most of that is YouTube's extraction cost and can
> only be moved earlier, not removed. v1.11.2 is the precedent: the owner believed the app had
> bloated, measurement showed 440 bytes of growth across five features, and the real cost was
> somewhere nobody had looked.
>
> **Still open from v1.11.4, never confirmed across three sessions now:** queue advancing with the
> screen off, and the notification ▶ after a video ends. **Ask.**

> ## ✅ SHIPPED 2026-08-11 — v1.11.6 (70), personal only
>
> Commit `cef1672d39`, pushed to `Eslamfoka/nourtube`. Release `v1.11.6` on `Eslamfoka/nourtubeapk`
> carries all three arm64 APKs. `update.json` → **70**; `update-shared.json` / `update-plus.json`
> deliberately left at **69**.
>
> | Gate | Result |
> |---|---|
> | 1 — `BUILD SUCCESSFUL` (16m 34s) | ✅ |
> | 2 — test XMLs | ✅ **4,444 tests / 500 classes / 0 failures / 0 errors** |
> | 3 — all three APKs from this build | ✅ |
> | 4 — `aapt2` reads `versionCode=70` in each APK | ✅ |
>
> **The pipeline is `scratchpad/ship4.sh` + `publish_v1116.py` + `commit_v1116.txt`; copy and bump
> for the next round.** `wait_then_ship.sh` is the chaining wrapper — it waits for an in-flight
> Gradle run to release the lock rather than killing it, because a killed run leaves an orphaned
> daemon and the next build then sits at zero executed tasks forever.
>
> ### 🕐 Two liveness lessons from this round, both already cost time before
>
> - **A frozen log is not a dead build.** The suite printed nothing for ~15 minutes and looked hung.
>   The decisive check is **CPU, not log growth**: sampling `Get-Process java` twice 20s apart showed
>   `+20.1s CPU over 20s wall` — one core pinned, genuinely compiling. Use that before concluding
>   anything is stuck. (The Kotlin daemon kept failing to start and fell back to slow in-process
>   compilation, which is why the full suite took **25 minutes**.)
> - **`raw.githubusercontent` caches ~5 min and IS the URL the app reads.** Immediately after the
>   write, raw still served `69` while the contents API already showed `70`. Verify via the API, then
>   re-check raw before telling the owner it is live. This confused the owner directly this round:
>   they opened the app, saw "you are on the last update", and reasonably concluded something was
>   wrong.
>
> ### ⚠️ Two traps this round that will recur
>
> - **Never edit source while `ship4.sh` is in flight** — it runs `git add -A`, so a mid-pipeline edit
>   lands in that commit, or worse in some APKs and not others. Investigate read-only until it
>   publishes.
> - **Local APK timestamps are NOT publish state.** The owner saw Plus written at 00:16 while
>   Personal/Shared still read yesterday's 04:43 and concluded *"last update send to plus not
>   personal"*. It was one build assembling three flavours, plus simply first. The answer is to query
>   the live configs (all three read 69 at that moment) rather than argue from file dates — and gate 3
>   exists precisely to reject stale APKs.

> ## 🎬 v1.11.6 — "your video finished" over a film that hadn't
>
> The owner, with a screenshot of `Finished playing "التحويلة".` sitting over a still-running movie:
> *"when i watch video specially in iptv like movie or series it close and till me your video finish
> but isnot finish"*. **They confirmed it stops at a DIFFERENT point on each replay**, which rules
> out a truncated file on the provider's server and pins it to the connection dropping.
>
> ### The cause: libVLC cannot tell a dropped transfer from an ending
>
> `EndReached` fires whenever libVLC's demuxer hits EOF on its input, and Xtream VOD is **progressive
> HTTP** — so a portal idle-timeout, a Wi-Fi/mobile handover or a connection cap all arrive as the
> exact same event as the closing credits. `IptvPlayerScreen` treated every non-live `EndReached` as
> completion. The media was built with `:network-caching` and a UA and **no `:http-reconnect`**, so
> libVLC never even tried to resume the transfer with a ranged request.
>
> **The app already had the evidence and discarded it.** The screen polls `time` and `length` into
> its own state every 500ms; at 40 minutes into a 2-hour film those two numbers say "interrupted"
> beyond doubt, and the handler never looked at them. **Third round in a row of this same defect
> class** — v1.11.3's player screen and v1.11.5's tikwm message were both "the app knew more than it
> said".
>
> ### What made it destructive rather than merely wrong
>
> `onPlaybackEnded()` **deletes the Continue Watching entry** and latches `playbackEnded = true`,
> which also disables the dispose-time `onStopped` save. So every false ending **erased where the
> viewer was** — reopening the film started from zero. That is why the fix is a guard around the
> deletion and not just a reworded string.
>
> - **`iptvEndOfStreamOutcome()`** (`IptvEndOfStreamGuard.kt`, pure, **10 tests**) → `Completed` /
>   `Interrupted` / `LiveDropped`, with a 30s tolerance because containers report a length a few
>   seconds off the last decodable frame. **Only `Completed` may clear the saved position**, asserted
>   directly over every enum value so a later branch can't quietly opt in.
> - **Unknown duration resolves to `Interrupted`, deliberately.** Calling a real ending "interrupted"
>   costs one tap on Back; calling an interruption "finished" costs the viewer their place in a
>   two-hour film. Only one of those is recoverable by the person holding the phone.
> - **`:http-reconnect` + `:http-continuous`** on the media, so the common transient drop never
>   reaches the UI at all. **Also added to `IptvPlaybackService`** — the background-audio path had the
>   identical defect and no overlay to explain itself, so a backgrounded movie just went quiet.
> - **Two silent reconnects**, reusing the existing background-handoff re-play path
>   (`pendingResumeSeekMs` + `playToken++`) to seek back to the drop instead of restarting. The budget
>   resets after 60s of clean playback, so drops an hour apart don't exhaust it. Past that the viewer
>   gets **"Connection lost at 42:15 · your place is saved"** with a Resume button — the timestamp is
>   there as proof the position survived.
> - `adb logcat -s **NourTubeIptv**` now prints the outcome, position, duration and reconnect count
>   on every `EndReached`, the same move as v1.11.3's `NourTubeExtract`.
>
> **Not device-tested.** Whether the owner's portal honours ranged requests on VOD is the one thing
> only their phone can answer; if a title still cuts out, the card and the saved position are the
> fallback working as designed, not a failure.

> ## 📦 There is no separate v1.11.5 release — its content shipped inside v1.11.6
>
> The owner asked to fix IPTV first and hold v1.11.5. But those fixes were **uncommitted in the same
> working tree**, so any APK built afterwards contained them regardless — holding them back would have
> meant deleting working code. So v1.11.5 never shipped on its own and its content went out inside
> **v1.11.6 (versionCode 70)**, exactly as v1.11.3 shipped inside v1.11.4. The versionCode stayed 70
> because 70 had never been published.
>
> **Everything in the v1.11.5 section below still applies** — it describes what is in the live build.
>
> ### What the owner should test in this area (all now LIVE on personal, none confirmed)
>
> - **TikTok search in Arabic** — expect *hashtag* results, not an error. Different from TikTok's own
>   ranking; that is the documented trade, not a bug.
> - **Paste a Facebook / Instagram link** — this is what the new cobalt instance fixes.
> - **TikTok trending / For you.**
>
> ### Promoting this to shared + plus, when the owner approves
>
> `scratchpad/promote_shared_plus.py` with `TAG`/`VERSION_CODE` set to **v1.11.6 / 70**. **Nothing is
> rebuilt** — both hand-out APKs already ride the v1.11.6 release. It reads the notes back off the
> live `update.json` so the Arabic can't drift between flavours, and refuses to write if
> `releases/latest` isn't the expected tag or either APK is missing.

> ## 🔌 v1.11.5 — TikTok and pasted links: two dead external services, not a regression
>
> The owner reported TikTok, Facebook and Instagram all failing at once — search, pasted links,
> *"any think"*. It landed right after v1.11.4 shipped and looked exactly like a regression.
> **It was not**: v1.11.4 touched only the YouTube extractor. Two independent third-party services
> had broken within the same window.
>
> ### 🧱 tikwm walls its DISCOVERY endpoints — but not all of them
>
> Probed from the owner's own network, 2026-08-10. The 403 bodies are Cloudflare `"Just a
> moment..."` challenge pages — **bot protection answering a plain HTTP client, which is the
> opposite of a blocked network** (a real block gives `UnknownHostException`, never an HTTP status):
>
> | endpoint | result | used by |
> |---|---|---|
> | `/api/?url=` | **200** | pasted TikTok link |
> | `/api/feed/list` | **200** | trending |
> | `/api/challenge/posts` | **200** | #hashtag |
> | `/api/feed/search` | **403** | keyword search |
> | `/api/user/posts` | **403** | @user |
>
> **Why one dead endpoint took down four features.** Round 21 had already moved `@user` onto keyword
> search when `user/posts` began 403ing, and `#hashtag` fell back the same way; `trending` fell back
> to `search("fyp")`. So every fallback pointed at the single endpoint that then died. A fallback
> chain that converges on one point of failure isn't a fallback chain.
>
> Fixed by making that structural rather than incidental: **`tikwmLookupPaths()`**
> (`TikTokLookupPlan.kt`, pure, 11 tests) holds one invariant — **every lookup must include at least
> one endpoint that is not walled, and walled endpoints are kept LAST rather than deleted**, so the
> app self-heals the day tikwm lifts the challenge with no release needed. One test asserts that
> invariant across all four lookups; had it existed, Round 21's change could not have shipped.
>
> **Keyword search now leads with the hashtag feed. That is a deliberate degradation** — a tag match
> is not TikTok's relevance ranking — taken because it returns real videos for the user's words
> where the alternative is an error screen. Say so if the owner asks why results differ.
>
> ### 💀 All three cobalt instances were dead — the whole FB/IG/X failure
>
> | instance | result |
> |---|---|
> | `cobalt-api.kwiatekmiki.com` | connection refused |
> | `cobalt-backend.canine.tools` | 400 `error.api.auth.jwt.missing` |
> | `co.eepy.today` | 502 |
>
> **The auth errors are the pattern to recognise: cobalt v10 made authentication mandatory**, so most
> public instances now refuse anonymous third-party apps outright. Default list now leads with
> `co.otomir23.me` (verified 200, v11.7.1, no key, lists tiktok/facebook/instagram/twitter/youtube).
> **This list will rot again.** The check: POST `{"url":"…"}` and look for `"status":"tunnel"`;
> anything answering `auth.key.missing`/`auth.jwt.missing` needs a key this app deliberately does not
> ship, so it does not belong in the defaults. Self-hosting stays the only durable answer.
>
> ### 🗣️ The message blamed the user's network for a server's refusal
>
> The error read *"your network may block www.tikwm.com"* for **every** failure including the 403 —
> which is what sent the owner to check their phone and their connection while the server was
> answering fine. `tikTokFailureMessage()` now separates a refusal from a genuinely unreachable host
> and names what still works. **Same defect class as v1.11.3's player screen: the app knew more than
> it said.**

> ## ✅ SHIPPED 2026-08-10 — v1.11.4 (69) on personal, shared AND plus
>
> Commit `829bc75174`, pushed to `Eslamfoka/nourtube`. Release `v1.11.4` on `Eslamfoka/nourtubeapk`
> carries all three arm64 APKs; **all three configs are at 69**, verified on the raw URLs the app
> actually reads.
>
> **⚠️ Shipped to everyone WITHOUT a device test — deliberately, by the owner.** They were told the
> risk (a surviving bug reaches shared/plus users, and there is no rollback, only a fix shipped
> forward) and said to send it anyway: *"i well test later becouse i go sleep but send the update for
> shared and plus"*. Personal went out first and was promoted ~40 minutes later. **The two device
> checks below are therefore still OPEN on every track — if the owner reports either bug still
> present, that is new work on a live release, not a re-ship.**
>
> | Gate | Result |
> |---|---|
> | 1 — `BUILD SUCCESSFUL` (13m 42s) | ✅ |
> | 2 — test XMLs | ✅ **4,318 tests / 488 classes / 0 failures / 0 errors** |
> | 3 — all three APKs from this build | ✅ |
> | 4 — `aapt2` reads `versionCode=69` in each APK | ✅ |
>
> ### 👉 Still outstanding: two device checks nothing here can prove
>
> - Queue a video, let the current one finish **with the screen off or while in another app** — it
>   must advance. **This is the bug the owner reported.**
> - Leave the media notification up a while after a video ends, then tap ▶ — the path that used to
>   kill the app.
>
> **Ask the owner for these results at the start of the next session.** They went to sleep before
> testing, and the fixes are now on every user's phone.
>
> ### 🔁 Promoting a flavour later: `scratchpad/promote_shared_plus.py`
>
> Nothing is rebuilt — both hand-out APKs already ride the release, so promotion is only a
> `min_version_code` bump. The script reads the release notes **back off the live `update.json`**
> rather than re-typing them, so the Arabic cannot drift between flavours, and it refuses to write if
> `releases/latest` is not the expected tag or either APK is missing (every `download_url` says
> `releases/latest/download/…`, so forcing users onto a config whose URL 404s would leave them unable
> to update from the phone at all).
>
> **`raw.githubusercontent` caches for ~5 minutes, and that is the URL the app reads.** Straight
> after a write the raw file still serves the OLD number while the API already shows the new one —
> that is the cache, not a failed write. Verify via the API first, then re-check raw before telling
> the owner it is live.
>
> ### The release pipeline, for the next round (it worked; reuse it)
>
> `scratchpad/ship2.sh` does build → four gates → commit → push → publish, and **refuses to publish
> anything it cannot verify**. `publish_v1114.py` is the per-release half — copy it and change `TAG`,
> `VERSION_CODE` and `MESSAGE`. Keep all four gates; gate 4 is the load-bearing one, because
> publishing an APK whose versionCode is *below* `min_version_code` makes every install download and
> reinstall it on every launch, forever, with no way to fix it from the phone. It refuses to publish
> when `aapt2` is merely *missing* rather than skipping the check.
>
> **Liveness, not log-watching.** The script stamps `scratchpad/pipeline.heartbeat` every 30s; a
> stamp older than ~5 minutes means the pipeline is dead. **A log that stops growing is NOT
> progress** — that ambiguity once read as "still building" for 3.5 hours. Two more traps seen this
> round: `Stop-Process -Name java -Force` first if a killed run left a daemon holding the lock (the
> next build then sits at zero executed tasks forever rather than failing), and **Python buffers its
> stdout into a file**, so during the upload phase `ship2.out` looks frozen while the release is
> filling up — check the GitHub API, not the log.

> **NEW WORKFLOW RULE (owner, Aug 2026) — READ BEFORE RELEASING.** The owner tests new features in the
> **personal** build first. When you ship: build BOTH APKs and bump `versionCode`, but only bump
> **`update.json` (personal)** to the new `min_version_code` so **personal is force-updated**. **LEAVE
> `update-shared.json` at its OLD `min_version_code`** so shared users are NOT forced to update yet.
> Only when the owner explicitly says "accept / build it and ask for update" do you bump
> `update-shared.json` to force the shared build. (Both flavours share one `versionCode`; the force is
> controlled purely by each config's `min_version_code`.)
>
> ## 💀 v1.11.4: the app was killing itself, and the queue only worked on screen
>
> Two reports in one message: a crash log (`ForegroundServiceDidNotStartInTimeException`, Android 12
> / HONOR VNE-N41, from the app's own `CrashReporter`) and *"I put a video in the queue list but
> after the running video finishes the next one doesn't work."* They are separate bugs; both were
> real; both were **structural, not incidental**, which is why neither showed up in any test.
>
> ### 🔪 The crash: Media3 makes a promise this app couldn't always keep
>
> Nothing in NourTube calls `startForegroundService()` on `PlaybackService` — **Media3 does**, in two
> places it doesn't guarantee to follow up on. Verified by decompiling `media3-session:1.4.1`, not
> inferred:
>
> - `DefaultActionFactory.createMediaActionPendingIntent` builds the media notification's **▶
>   button** with `PendingIntent.getForegroundService` on API 26+ (`SDK_INT >= 26 && command ==
>   COMMAND_PLAY_PAUSE && !playWhenReady`). Tapping ▶ *is* a `startForegroundService()`.
> - a `START_STICKY` restart after the process was killed re-delivers a **null intent** and the
>   system still expects `startForeground()`.
>
> But the only place Media3 calls `startForeground()` is `MediaNotificationManager`, gated on
> `shouldRunInForeground()` = `playWhenReady && (state == READY || state == BUFFERING)`. **So any
> start that doesn't end in playback actually running leaves the promise unkept, and Android kills
> the process.** The realistic route on a phone: the notification outlives a finished or paused
> video, the googlevideo URL it holds has since expired, the user taps ▶, `prepare()` fails straight
> to `STATE_IDLE` — dead app, with a stack trace containing **none of the app's own frames**.
>
> **NourTube is more exposed than a typical media app, not less.** It holds `SYSTEM_ALERT_WINDOW`
> for the popup player, which exempts it from Android 12's background-FGS-start restriction. An app
> without that exemption gets the start *refused* (`ForegroundServiceStartNotAllowedException`);
> this one gets it *granted* — and then has to keep it.
>
> Fixed by making the promise unbreakable rather than by enumerating routes to it: every
> `onStartCommand` arms a 4.5s deadline, and if Media3 hasn't gone foreground by then,
> `PlaybackService` posts a placeholder itself and either stands down (`stopSelf`) or holds while a
> slow stream lands. The rule is a pure function, `foregroundStartOutcome()` in
> `ForegroundStartGuard.kt`, tested six ways — same pattern as `PlaybackEndedGuard`, and for the
> same reason: a `Service` + `ActivityManager` is not something a unit test can stand up.
>
> **Audited the other three foreground services while in here.** `ScreenRecordService` and
> `PopupPlayerService` already call `startForeground` first and unconditionally (the former's KDoc
> even says why). `IptvPlaybackService` genuinely has to build its session before its MediaStyle
> notification, so those two calls are now wrapped — a throw in either can no longer take the
> notification down with it.
>
> ### 📋 The queue: a `replay = 0` flow with a Compose-scoped collector
>
> `playbackEndedSignal()` and `PlaybackCommands.skipNext` are `MutableSharedFlow(replay = 0)`
> emitted with `tryEmit`. **That discards the value when nobody is collecting** — the buffer is for
> slow *existing* subscribers, not future ones. `PlaybackCommands`' own KDoc claimed the opposite
> ("never dropped for want of a collector being ready"); it was wrong, and `:app` had been built on
> that claim, collecting both signals from two `LaunchedEffect`s **inside `NourTubeApp`'s Compose
> scaffold**.
>
> So the queue advanced only while a composition existed. This app plays in the background *by
> design* — background audio, mini-player, popup player, notification transport — and EMUI destroys
> `MainActivity` eagerly while `PlaybackService` keeps going. Every video that finished after that
> emitted into nothing. Round 20 had already moved this trigger once (player composable → scaffold)
> for the same class of reason; the scaffold was still the wrong lifetime.
>
> Now: **`QueueAdvanceTrigger`**, a `@Singleton` started from `NourTubeApplication.onCreate`, owns
> both subscriptions for the life of the process. Starting the next video and *navigating* to it are
> now separate concerns — the advance always completes, and `QueueAutoAdvancer.pendingNavigation`
> publishes a request the shell opens the player on **if a UI exists**, ignoring anything older than
> 60s so reopening the app hours later doesn't yank the user onto a player screen.
>
> - The advancer is behind a `Provider` so cold start doesn't construct the stream resolver / watch
>   history / resume-position half of the graph. Two coroutine subscriptions, nothing built.
> - `connect()` now runs before `playStream` on every advance: `playStream` is a **silent no-op** on
>   a disconnected `MediaController`, which was a second, independent way for the next video to "not
>   work" after a process trim.
> - An `advancing` guard: a video ending and a ⏭ tap now reach the same method from the same
>   collector, and resolving a stream is a network call, so without it one skip could eat two queue
>   entries.
>
> `QueueAdvanceTriggerTest` constructs **no ViewModel and no composition** — before this round there
> was nothing to construct that would have advanced the queue at all, which is the whole point.
>
> ### 🖥️ Desktop and IPTV: checked, nothing to port (don't redo this)
>
> - **Desktop** has neither bug. No Android services at all, and no play queue — `PlayerControlBar`
>   dims shuffle for exactly that reason (still a real gap, still not this round's job).
> - **The IPTV queue is a different architecture and is fine.** Its advance lives in
>   `IptvPlayerScreen`'s `Finished` handler, but IPTV playback *is* the screen (the libVLC surface is
>   hosted there), so the advance and the playback share a lifetime by construction. It also never
>   touches `:player`'s `PlaybackService`.
>
> ## ⏯️ v1.11.3 (never released on its own — shipped inside 69): the app stops hiding why playback failed
>
> ### 🔴 The incident, and what it actually was
>
> The owner reported that **every** video failed with "This video can't be played" — search and
> browse still worked, VPN off. Hours later, with nothing shipped, **everything worked again**.
>
> It was almost certainly **YouTube throttling the device's IP** — the exact behaviour
> `StreamInfoCache`'s own KDoc already describes. It was **not** the v1.11.2 release. Everything below
> was proven, not assumed, so **do not re-run this forensics**:
>
> | Suspect | Verdict |
> |---|---|
> | YouTube blocking / cipher broken | Ruled out — **23/23 stream URLs returned HTTP 206** |
> | Extractor outdated | Ruled out — NewPipe **v0.26.3** in both app and desktop |
> | Manus edited the source | Ruled out — repo untouched, HEAD matches origin |
> | Wrong APK published | Ruled out — byte-exact match for v1.11.2 |
> | R8 stripped NewPipe/Rhino | Ruled out — 509 NewPipe + 764 Rhino strings, **un-renamed** |
>
> Notes for anyone re-checking the APK: `classes2.dex` being ~8 KB is **normal** (desugar-runtime
> spillover, `j$/util`/`j$/io`), and no `j$/time` is **correct** — `minSdk = 26` has `java.time`
> natively. Rhino's interpreted-mode methods (`setInterpretedMode`/`isInterpretedMode`) are present.
>
> ### 🔇 The real defect: the app was silent by design
>
> Diagnosing the above took **two sessions** — one of which hung for 28 minutes — for one reason: the
> app knew the answer and threw it away.
>
> - `PlayerScreen` rendered a **hardcoded** "It may be unavailable, private, or restricted in your
>   region." for *every* failure, discarding the `state.message` it was handed.
> - `videoDetailsErrorMessage()` had already worked out which of four causes it was.
> - `:extractor-impl` had **zero logging** — nothing in logcat either.
>
> So an outage, a dead connection and a DASH-only live stream all looked identical on screen and left
> no trace. Fixed in this round:
>
> - **`PlayerScreen` now shows `state.message`** — the specific reason, not a fixed guess.
> - **`StreamInfoCache.logExtractionFailure()`** logs the full cause chain under tag
>   **`NourTubeExtract`** on every attempt. `adb logcat -s NourTubeExtract` is now the first move.
> - The two internal strings a user could actually reach are now written for a person.
>   `No usable progressive (muxed) video stream for videoId=abc123` → **`NO_MUXED_STREAM_MESSAGE`**.
>   This is not rare: a 25-video census hit it **twice**, both live broadcasts.
>
> ### 🧪 `runExtractDiag` — use this before touching anything
>
> `desktop` has a diagnostic harness: **`.\desktop\gradlew.bat -p desktop runExtractDiag`** (separate
> Gradle build — **not** a root subproject, so `:desktop:runExtractDiag` fails). It searches real
> queries, extracts 25 videos, and **now does a 1-byte ranged GET on every stream URL**.
>
> Counting `videoStreams` is **not** proof of playability — a broken nsig cipher still returns fully
> populated stream objects, and only the GET reveals the 403. That gap is exactly what made the first
> census misleading. A clean run reads `23 OK 206` + `2 NO MUXED`.
>
> ### ⛔ Two traps that cost real time
>
> - **Never `grep -r` or `find` from the repo root.** `desktop/dist/` plus a 43 MB `libvlc.so` make it
>   stall for many minutes — this is what froze the previous session for 28 minutes. Use ripgrep, or
>   scope the path.
> - **`gradlew test` exceeds 10 minutes from cold.** Run it in the background, not foreground.
>
> ## v1.11.2: size + speed pass
>
> ### 📏 Where the 38 MB actually goes — measure before optimising
>
> The owner thought the new features had bloated the app. **They had not:** v1.10.0 was 38,776,233
> bytes and v1.11.1 was 38,776,673 — a 440-byte difference across football, QR transfer, Wi-Fi
> transfer, the remux and the install QR. Measured breakdown of the compressed APK:
>
> | | |
> |---|---|
> | **`libvlc.so`** | **19.3 MB — 52%** |
> | dex | 4.4 MB |
> | Tesseract OCR (native + `tessdata`) | 5.4 MB |
> | OpenVPN natives | 3.5 MB |
> | everything else | ~4 MB |
>
> **Levers already spent:** `isMinifyEnabled` and `isShrinkResources` are both on, and native libs
> are already DEFLATED in the APK (so `useLegacyPackaging` is not an available win — checked).
>
> **The only large lever left is libVLC, and it is not takeable**: `libvlc-all` is the only artifact
> VideoLAN publishes, a slimmer one means building VLC from source, and dropping it loses the live
> channels ExoPlayer cannot play. Second-largest is OCR at 5.4 MB for one WhatsApp sub-feature —
> **offered to the owner as a trade, not taken unilaterally.**
>
> Taken this round (~0.7 MB, 38,776,673 → 38,055,469; `resources.arsc` 1.22 → 0.53 MB):
> `resourceConfigurations += listOf("en", "ar")`. AndroidX/Compose ship ~80 locales; the app offers
> two.
>
> ### 🐛 Fixed in the same pass
>
> - **A memory regression from v1.11.1**: putting both install codes on one screen meant two 1080px
>   ARGB_8888 bitmaps live at once, ~9 MB. QR output is pure black and white, so `QrCodec` now uses
>   **RGB_565** and the install screen 720px — ~2 MB. The same change matters more on the optical
>   transfer, which re-rendered a ~2 MB bitmap ~10×/second while the camera needed the CPU.
> - **Download peak disk was 3× the movie** (segments + remux + MediaStore copy). The `.ts` is now
>   dropped the moment the MP4 exists → 2×. Running out on that last step would have discarded a
>   download that had already fully succeeded.
> - **The startup thread ran at default priority**, competing with the UI during cold start. Now
>   `THREAD_PRIORITY_BACKGROUND`.
>
> ### ⚠️ Two build-infra notes
>
> - **`lintPersonalRelease` does not finish** on this project — killed after 40+ minutes with no
>   report. `gradlew test` is the real gate; don't block a round on lint.
> - **Killing a Gradle run leaves an orphaned daemon holding the lock**, and the next build then sits
>   at zero executed tasks forever rather than failing. `Stop-Process -Name java -Force`, then
>   rebuild. Bump `versionCode` BEFORE building, or the APKs need a full repackage afterwards.
>
> ## v1.11.0: shared promoted, NourTube Plus added
>
> **The long-running shared hold is OVER.** The owner said *"can update the shared virsion with all
> update we add to personal virsion"* — so `update-shared.json` went from 57 straight to **65**,
> carrying everything from v1.9.6 onward (football, QR transfer, Wi-Fi transfer, unified player,
> MP4 downloads, install QR) in one force-update. The test-first rule itself still stands for the
> *next* feature: build it in personal, hold shared until the owner approves again.
>
> ### 🆕 NourTube Plus — a THIRD flavour
>
> Owner: *"creat new virsion from shared its called nourtube plus with the same all features in
> shares virsion but without logined live tv account need to login in not auto login ... dont add
> some personal virsional virsion like admondashboard"*.
>
> `plus` = everything `shared` has, minus the bundled IPTV line. Its users sign in with their own
> subscription, so the login / sign-out / switch-account controls stay live. Own `applicationId`
> (`.plus`), own `update-plus.json`, own APK asset `NourTubeV1-Plus-arm64-v8a.apk`, app label
> "NourTube Plus". Installs alongside the other two.
>
> **The trap this introduced, and the fix — do not undo this.** `BundledIptvAccount.isPreconfigured`
> used to answer two questions at once, because with two flavours the answers coincided: the build
> with a bundled line was also the build the owner gave away. Plus is a hand-out build *without* one.
> Under the old test it would have **shown its users the owner's admin dashboard** and **stopped
> reporting anonymous usage**. So there is now `app/src/<flavour>/.../BuildAudience.kt`:
>
> - **`BuildAudience.isOwnerBuild`** — owner-only gates (dashboard button, `applyDashboardSchedule`,
>   staying out of the usage counts). True in `personal` only.
> - **`BundledIptvAccount.isPreconfigured`** — auto-login and hidden login controls. True in
>   `shared` only.
>
> Anything owner-only added later must check the first. "Has no bundled account" is no longer a
> valid test for "is the owner's build".
>
> ### 📲 v1.11.1 — the install screen, as the owner actually wanted it
>
> Owner: *"can you create qr in my personal to download shared and plus virsion and also in shared
> virsion include shird and plus virsion and i need it direct download when you scan the qr and i
> not need gethib url link not appear"*.
>
> - **Both codes, shown together, in every build** — no chooser and no per-flavour filtering. The
>   person holding the phone knows which the recipient needs; a hand-out build's user can now pass
>   the app on too, which they could not before.
> - **The URL is no longer printed on screen.**
> - **"Direct download" was already true and is now verified rather than assumed:** the
>   `releases/latest/download/` URL answers 302 → 302 → 200 with
>   `Content-Disposition: attachment` and `application/vnd.android.package-archive`, so a scan starts
>   the download with no landing page. Checked against the live release for all three assets.
> - **What could not be done:** the QR must contain *a* URL, and that URL is where the file lives, so
>   a scanner that previews the target will still show a github.com address. Hiding that needs a
>   redirector on a domain the owner controls — and pointing the "never changes" code at a
>   third-party shortener would trade the one property that makes it permanent.
>
> ---
>
> ## v1.10.1 — downloads and the install QR
>
> ### 🎬 v1.10.1 — downloads are now real MP4 files (the "very slow" bug)
>
> The owner: *"when i try to download movies or series and try to play it in my phone player the
> downloaded video is very slow"*. **Note the qualifier — the phone's OWN player.** Inside NourTube
> the same file was fine, which is what pins the diagnosis.
>
> IPTV VOD is HLS, so `IptvDownloadWorker` built a movie by concatenating MPEG-TS segments and saved
> the result as `.ts`. That is a genuinely playable file and ExoPlayer reads it perfectly — which is
> why this survived so long. But **MPEG-TS carries no index**: no moov atom, no sample table, no seek
> points. Any player that wants a duration or a seek target has to walk the byte stream. On a 1–2 GB
> movie the stock player therefore opens slowly, stalls on every seek, and often shows no duration.
>
> Fix: segments now land in a temp file, and `player/.../VideoRemuxer.kt` (Media3 `Transformer`)
> repackages them into MP4 before the MediaStore insert.
>
> - **The picture is never re-encoded.** `setTransmuxVideo(true)` makes copying a requirement, not a
>   preference — so there is no path where a 2-hour film quietly starts an hour-long transcode that
>   the owner would experience as a frozen download. Same bytes, same quality, ~1–2 min for a movie.
> - **Two passes.** Full transmux first; if that fails, video-transmux with the audio re-encoded.
>   MP4's muxer takes AAC but not the AC-3/MP3 soundtracks much IPTV carries, and rejecting an
>   otherwise perfect movie over its audio track would have made the fix miss real content.
> - **Never loses a download.** No space, unsupported codec, both passes fail → the `.ts` is saved
>   exactly as before. A repackaging step must not cost the owner a download that succeeded.
> - Progress bar: fetching owns 0–90%, the remux owns 90–100%.
> - Also fixed alongside: the direct-file (browser) path wrote MP4 bytes under a `.ts` name, and the
>   copy buffer was 8 KB → 256 KB (every chunk crosses a ContentProvider pipe, so a 1.5 GB movie was
>   ~200,000 round trips).
> - **Not yet device-tested.** Whether the owner's provider's streams transmux cleanly is the one
>   thing only their phone can answer; if a title still lands as `.ts`, that is the fallback working,
>   not a crash.
>
> ### 📲 v1.10.1 — the fixed install QR
>
> Owner: *"i need one fixed qr any one can scan to download it"*. **Settings ▸ Share NourTube
> (install QR)** (`app/.../qrtransfer/InstallQrScreen.kt`) — unrelated to the transfer feature in the
> same package: this one is a poster, meant to be screenshotted, forwarded and printed.
>
> - Encodes `releases/latest/download/NourTubeV1-Shared-arm64-v8a.apk`. **GitHub resolves `latest` per
>   request, so a code printed today still works after v2.0** — that is the "fixed" the owner asked
>   for. A versioned URL would have produced a code that silently rots.
> - Offers the **Shared** APK even from the personal build: shared is the hand-out build, is
>   pre-configured, and has its own `applicationId`, so it can't overwrite the owner's install.
> - Error correction **Q**, not the transfer path's L — there is no next frame to rescue a bad read
>   when someone photographs it off a wall.
> - **The transfer code is now multi-recipient too**, since "any one can scan" could equally have
>   meant that: the Wi-Fi server serves everyone who scans, on a thread each, until the sender leaves
>   the screen (was: closed after the first download). Shows "Sent to N people". Same on desktop; the
>   `runWifiTest` one-shot assertion became a two-recipient one.
>
> ---
>
> Current: **v1.11.0 (versionCode 65)** — `update.json`, `update-shared.json` and `update-plus.json`
> are ALL at 65. New
> features, so the test-first rule applies — the owner reconfirmed it mid-round ("any new feature add
> first in personal virsion if good publish to shared").
>
> **Two features are awaiting the owner's verdict and nothing else is in flight:** football (live
> scores + schedule, v1.9.6–1.9.8) and QR transfer (v1.9.9–1.10.0). Football is **blocked on the
> owner getting an API key** — recommend the FREE api-sports.io key before paying TheSportsDB.
>
> ### ⚡ v1.10.0 — the Wi-Fi fast path (this is now the main transfer route)
>
> The owner tested the optical transfer on two phones and reported the two things that were always
> going to be true of it: **"1 mb took more than 1 mins"** and **"i need to stay hold camera if phine
> get away stop sending"**. They asked for 100 MB/s. **That is not physically reachable optically** —
> a phone camera decodes on the order of 10 frames a second and a dense QR holds ~1 KB, so the ceiling
> is tens of KB/s no matter how the codec is tuned. Both complaints have one honest fix, and it is not
> a faster codec: **use the QR purely as a handshake and move the bytes over the LAN.**
>
> Sender starts a local HTTP server bound to an ephemeral port and shows **one small static QR holding
> just a URL** (~50 bytes, so it is sparse and reads instantly from across the room). The receiver
> recognises a transfer URL, stops the camera, and downloads. **One scan, then both devices are free**
> — which is exactly what the owner asked for — at real network speed.
>
> - **Security boundary:** `WifiTransferClient.isTransferUrl` — plain-HTTP `http://<ipv4>:<port>/<32
>   hex>` and nothing else. Without it, a scanned QR could point the app at any URL. One file, one
>   128-bit token, **one download**, then the socket closes. Anyone on the LAN can reach the port;
>   only someone who saw the screen knows the token. CR/LF are stripped from the filename header
>   (response splitting).
> - **Falls back automatically** to the animated optical codec when there is no usable LAN address,
>   so the no-network promise still holds.
> - The old path is still there and still correct; it is now the fallback, not the headline.
>
> ### 📡 v1.9.9 — QR transfer (screen → camera, no network)
>
> The owner asked whether `decimen-optical-transfer` (MIT) could be added. It can, and this is an
> independent Kotlin implementation of the idea rather than a bundling of that project's code.
> **Settings ▸ "Share by QR (no internet)"**, with two modes the owner asked for: *My setup* and
> *Any file*.
>
> `app/.../qrtransfer/`: `FountainCode` + `FountainDecoder` (Luby transform; 17 tests simulating 75%
> frame loss, shuffling and duplicates), `FrameFormat` (self-describing 20-byte header),
> `QrCodec` (ZXing), `QrSenderScreen`, `QrReceiverScreen` (CameraX), `QrTransferViewModel`.
>
> **Decisions worth not re-litigating:**
> - **ZXing, not ML Kit.** ML Kit's barcode scanner needs Play Services in its usual form and the
>   owner's Huawei often has none — the obvious choice would have worked everywhere except the one
>   phone that matters.
> - **~25 fps, not 60.** The receiver's camera is the bottleneck; faster just means more misses.
> - **Lowest QR error correction.** The fountain layer replaces a lost frame far more cheaply than
>   spending ~25% of every frame on redundancy.
> - **Every frame repeats the header**, so a receiver can join mid-stream — a one-off header frame
>   would make the stream undecodable to anyone who missed it.
>
> **Expect tens of KB/s, not the reference's 190.** That is a browser at 60fps; this renders bitmaps
> on Android. Setup sharing (a few KB) is a second or two; a video is many minutes. The UI says so
> rather than letting someone start a transfer they'd abandon. **Unmeasured on real hardware** — the
> first honest throughput number will come from the owner's phones.
>
> **Desktop has it too, now in BOTH directions** (`desktop/.../QrTransferScreen.kt` +
> `QrReceivePane.kt`, "QR Share" tab) — the owner wanted to test PC ↔ phone. It originally shipped as
> a sender only, because optically PC→phone is the strong pairing (a big bright still display is what
> a phone camera wants) while a 720p fixed-focus laptop webcam is precisely the condition dense QR
> decoding fails under. **The Wi-Fi path removes that asymmetry**: the phone shows a sparse ~50-byte
> URL code, which even a cheap webcam reads, and the bytes then move over the network. So receiving on
> the PC went from "mostly disappoints" to the fast direction.
>
> - `desktop/.../DesktopWifiServer.kt` — the PC's server half. Deliberately NOT shared with Android:
>   the phone reads its address through ConnectivityManager. **Streams from disk** rather than loading
>   the file (the phone loads into memory only because the optical path needs random access per
>   frame), so the PC can send something far larger than its heap. **Prefers physical Wi-Fi/Ethernet
>   interfaces** — VirtualBox/WSL/VPN adapters also answer `isSiteLocalAddress`, and a URL on one of
>   those is unreachable from the phone and would fail with nothing to point at.
> - `WifiTransferClient` rides the shared-source Copy task, so the URL guard above **cannot differ
>   between the two platforms**.
> - **`./gradlew.bat runWifiTest`** (in `desktop/`) — headless end-to-end over a real socket: payload
>   byte-identical, wrong token refused, link is one-shot. Sockets can't be unit-tested from the
>   Android side and this half carries the security boundary. All 9 pass.
> - Rebuild the app image with **`./gradlew.bat createDistributable`** in `desktop/` (~7 min). Output:
>   `desktop/build/compose/binaries/main/app/NourTube Personal/`. **Close the running app first** —
>   jpackage cannot overwrite a locked .exe and the failure message does not say so.
>
> **The desktop compiles the ANDROID module's codec source** via a `qrCodecSources` Copy task in
> `desktop/build.gradle.kts` — NOT a copy of the files. If the two implementations ever drifted, the
> failure would be silent (the phone's progress bar simply never finishing). Sharing the source makes
> that impossible by construction. The three files are pure Kotlin with no Android imports; **keep
> them that way**, or the desktop build breaks.
>
> ### 🩹 v1.9.8 — the Nour TV tabs were never clickable
>
> The owner reported "i cant shift between live tv and live event". `NourTvTabChip` declared an
> `onClick` parameter and **never used it** — no `.clickable` in the composable. Both tabs had been
> inert since the Round 17 Nour TV rebuild, so **LIVE EVENT was unreachable for its entire
> existence**. A declared-but-unused lambda parameter draws no compiler warning, and the other four
> `onClick`s in that file are wired correctly through `IptvFrostedCard`, so nothing stood out.
>
> **Two process lessons from this, both mine:**
> 1. Their first report ("live event not clickable when i click nothing") was accurate and specific;
>    I read it as "the match cards don't respond" and spent a round measuring the data feed. **Check
>    the surface is reachable before investigating what's on it** — and before shipping a screen
>    behind it.
> 2. The flaky `StartupMessageViewModelTest` fix was verified with `testPersonalDebugUnitTest` and
>    then failed in `testSharedDebugUnitTest` — the exact single-flavour false green already written
>    into this file as a lesson. **`gradlew test`, always.** (Root cause was real: `cancel()` doesn't
>    await, so `TemporaryFolder` deleted the file mid-write; the scope now carries a
>    `CoroutineExceptionHandler`.)
>
> ### 🔀 v1.9.7 — API-Football as a second, switchable provider
>
> The app now speaks to **either** back end and picks by which key is present (`FootballKeyStore
> .provider()`); an api-sports.io key **wins** over a TheSportsDB one. Parsing lives in
> `football/ApiFootball.kt`, is pure, and has 11 tests — there is no key to test against, so the
> parser carries the whole burden of being right.
>
> `FootballMatch.leagueId` exists for this provider: it names leagues by country ("Premier League" +
> country "Egypt"), so dozens of countries share a name and only the numeric id can be filtered on.
> **The ids (Egypt 233, EPL 39, UCL 2, …) come from their published list and are NOT verified against
> a live key.** If a competition shows no fixtures once a key is in, a wrong id is the first thing to
> check: `GET /leagues?search=<name>`.
>
> **Recommend the owner try the FREE api-sports.io key before paying TheSportsDB anything** — it does
> live scores *and* the full schedule *and* Egypt. Caveat to repeat: its 100 requests/day are shared
> by every install of a sideloaded APK, so it is fine for personal and **not viable for shared**
> without a paid plan.
>
> ### ⛔ BLOCKED ON THE OWNER: the TheSportsDB Patreon key
>
> Live scores are **built but dark**. TheSportsDB's livescore endpoint is premium-only; the free key
> the app has ("3") can list fixtures but never an in-play score. The owner agreed to subscribe
> (~$5/mo) — **when they hand over the key it goes in Settings ▸ Live scores, no rebuild needed**
> (`FootballKeyStore`, deliberately not compiled in so it never rides inside a public APK).
>
> Without the key: schedule, kick-off times, badges and the channel picker all work. With it: live
> score + minute on the cards, and goal notifications. `FootballRepository.hasLiveScoreKey()` is what
> everything branches on, and the empty states say which situation the user is in.
>
> ### What was built (`app/.../football/`)
>
> - **`FootballFollowStore`** — followed teams + competitions; defaults to Al Ahly, Zamalek, Egypt.
>   The raw feed is *every soccer match on earth today*, so this filter is what makes the screen
>   usable and the polling affordable. Empty follow sets mean "show everything", not "show nothing".
> - **`FootballModels`** — fixture/live parsing, kickoff from the feed's split date+time, and an
>   in-play window (kickoff → +2.5h) that bounds all polling. Scores are **nullable on purpose**:
>   null is unknown, 0 is nil.
> - **`FootballRepository`** — free day-feed fixtures, premium-only live scores, 30min/25s caches.
>   **The key is baked into a sideloaded APK, so every install shares one quota** — that constraint
>   drives the caching and the "only poll matches actually in play" rule.
> - **`MatchChannelFinder`** — ranks the user's OWN Xtream channels for a fixture (broadcaster name,
>   then club channels, then a weak sports fallback). **This is the feature's real value** — a
>   schedule is commodity; "beIN Sports 1, which you already have, is showing this" is not. Returns
>   empty when nothing scores so the UI can fall back honestly instead of opening a random channel.
> - **`FootballMatchesScreen`** — replaced Nour TV's old LIVE EVENT list (153 lines deleted). Live /
>   Today / Upcoming, competition chips, score-or-kickoff in the card centre (never a fake 0-0).
> - **`GoalNotifications`** — two-stage schedule: WorkManager's 15-min floor is too slow for a goal,
>   so the periodic job is a *scout* that hands to a 2-minute self-rearming chain only while a
>   followed match is in play. **Teams only, never whole competitions** (a goal alert per UCL fixture
>   is spam). A first sighting records the score WITHOUT notifying, so joining at 2-1 doesn't fire
>   three phantom alerts.
>
> ### 📏 MEASURED (v1.9.7) — the free tier is far more crippled than assumed
>
> The owner reported the tab as dead ("live event not clickable"). It wasn't: **the screen was empty
> because the free feed is nearly empty.** Tested directly against TheSportsDB with the free key "3":
>
> | endpoint | free-key result |
> |---|---|
> | `eventsday.php?s=Soccer` | **exactly 3 events per day**, worldwide — same on 7 consecutive days |
> | `eventsnextleague.php?id=…` | **1 event** per league (normally 15) |
> | `search_all_leagues.php?c=Egypt` | Egyptian Premier League **exists** (id 4829) |
>
> So it is a free-**tier** cap, not missing coverage — and it means **an earlier claim of mine was
> wrong: the schedule does NOT work usefully without a premium key either**, only the live scores
> were supposed to need one. The owner has been told.
>
> The UI now says this instead of blaming the user's follow list, and a **"Show all"** chip lets them
> look behind the filter — on a starved feed a *correct* empty state is indistinguishable from a
> broken feature. (v1.9.7 then added API-Football as a way out of the cap entirely — see above.)
>
> ### ⚠️ Still unverified
>
> **Whether the premium key actually lifts those caps, and what Egyptian PL coverage looks like in
> season.** Egypt's league runs roughly Aug–May, and the test above ran on 1 Aug with `events: None`
> for id 4829 — that is consistent with pre-season and proves nothing either way. **If the owner pays
> and the caps stay, the provider choice was wrong**; the fallback is API-Football (covers Egypt, but
> its free tier is 100 req/day across ALL installs, which is why it lost the first time). Nothing
> about the feature is device-tested.
>
> ---
>
> ## v1.9.5 — both tracks; the new-features discussion that produced the football round
>
> Current: phone **v1.9.5 (versionCode 57)**. **The owner approved the whole v1.9.x round for
> SHARED**, so this is the first release since v1.8 where `update-shared.json` moves too (51 → 57).
> The desktop app is ported as well. **The owner's next ask is a design conversation about new
> features they have in mind — start there, don't start building.**
>
> ### v1.9.5 — approve-and-spread round (owner: "make same in shared and desktop")
>
> - **Welcome tour rewritten as a FIRST VERSION, not an update note** (owner's framing): 12 blocks
>   covering the whole app, bilingual. `KEY_WELCOME_SHOWN` → `welcome_shown_v3` so existing installs
>   see it once — on the old key they never would.
> - **Update notification** (`app/.../update/UpdateNotifications.kt`) — a 6-hourly WorkManager check
>   that posts "NourTube update available", the way new-video alerts work. Tapping it opens the app
>   and lets `RemoteUpdateGate` install, so there is still exactly one install path. It remembers the
>   version it announced (one notification per release) and honours `auto_update_enabled`.
>   `RemoteUpdateConfig` gained optional **`latest_version_code`** so a release can be *announced*
>   without being *forced* — `availableVersionCode()` falls back to the forced floor.
> - **Desktop ported** (`desktop/.../PlayerControlBar.kt`): the phone's hairline track + round dot and
>   the same control row. Live TV's ⏮/⏭ walk the channel list; elsewhere ⏮ restarts and ⏭ dims.
>   Shuffle is dimmed — **desktop has no play queue yet**, which is a real gap, not an oversight.
>   The bar sits BELOW the video because the Swing surface always renders above Compose content.
>
> ### ⚠️ Review lesson worth keeping (v1.9.5)
>
> `testPersonalDebugUnitTest` — the gate in §5 — builds **`:app` only**. A `playStream` signature
> change left `:player`'s test fakes uncompilable and the gate stayed green through it. **Run
> `gradlew test` before claiming the suite passes.** Worse: two `:player` tests asserted the OLD
> resume design and passed for the entire life of the owner's "it starts from the beginning" bug,
> because they only covered the player screen's own path. They now assert the start position travels
> WITH the play command, which is the thing all the broken paths had in common.
>
> ### v1.9.3 — the owner's feedback on v1.9.2 (all five done, none device-verified)
>
> 1. **"this line im not need … i need it small like that."** The yellow vertical line was **never
>    the waveform** — an earlier session (mine) said it was, and that was wrong. It is Material3's
>    `Slider`: a fat pill thumb plus a separate stop-indicator tick, tinted with the player accent.
>    Neither can be turned off via `SliderColors`, so `NourProgressLine` (in `NourPlayerControls.kt`)
>    now draws the bar by hand — 3dp track, 5dp round dot, drag/tap to scrub. **If a stray line or a
>    fat thumb is ever reported again, look at the slider, not the waveform.** The whole block was
>    also shrunk to the reference's proportions (play 30dp, prev/next 24dp, repeat/shuffle 19dp).
> 2. **"where is close icon to close the video."** A media notification renders at most **FIVE**
>    actions and v1.9.2 spent all five on controls. Asked the owner which five; **they chose to drop
>    shuffle**, so both notifications read repeat / ⏮ / ⏯ / ⏭ / **✕**. Shuffle stays on the in-app row
>    and in the Media3 custom layout (so Android Auto/Wear still get it).
> 3. **Lock on every player**, not just Live TV — `core-ui/.../components/NourScreenLock.kt`, wired
>    into `PlayerScreen` (YouTube), `TikTokScreen`, `BrowserScreen` (menu ▸ "Lock screen", covering
>    the toolbar and bottom bar too) and `WhatsAppStatusScreen`'s full-screen viewer. Input-only;
>    consumes whole gestures, not just taps, so a swipe can't reach the pager/WebView underneath.
> 4. **Resume was broken and is fixed** — the owner had reported this before, so treat it as
>    load-bearing. Root cause: the resume seek lived in `PlayerViewModel` alone, issued **after**
>    `playStream`. The two `:app` entry points that start a stream themselves (background/popup via
>    `VideoActionsViewModel`, and `QueueAutoAdvancer`) never applied it — and once they had started
>    the video at zero, the player screen saw it already live, took its **reattach** path, and never
>    applied it either. `PlayerConnection.playStream` now takes `startPositionMs` and every caller
>    passes the saved position into `setMediaItem`. Two tests in `VideoActionsViewModelTest` assert
>    the position REACHES `playStream` (asserting it was merely *read* would not have caught this).
> 5. **"or can add one icon to start from begain"** — resuming shows a "Resumed from 3:20 · **Start
>    over**" snackbar; ⏮ on the control row also restarts at any time.
>
> ### v1.9.2 — the six v1.9.1 complaints (all still in, unchanged unless noted above)
>
> 1. **Full control row, always.** `core-ui/.../components/NourPlayerControls.kt` renders all five —
>    **repeat · ⏮ · ⏯ · ⏭ · 🔀** — unconditionally. It used to hide any button whose callback was
>    null, which is why YouTube showed only −10 / pause / +10. Unavailable skips are *dimmed*, never
>    removed.
> 2. **Waveform deleted** (`NourWaveform` is gone), which also removed the stray yellow line on the
>    left edge — that was its first bar drawn in the accent colour.
> 3. **Default, not a skin.** Both players draw it: `IptvPlayerScreen` (persistent bottom Column, with
>    the episodes/aspect/speed/subtitles row stacked above it) and `PlayerScreen` (**Media3's own
>    controller is now off** — `useController = false` — so a plain tap toggles the chrome through
>    `videoSurfaceGestures`' new `onSingleTap`, auto-hiding after 4s). ±10s moved to a centre row in
>    both. `PlayerSkin` is colour-only now; `MUSIC` lost its "(waveform)" label.
> 4. **Notifications** carry the control row as MediaStyle actions (now with ✕ instead of 🔀, per
>    v1.9.3 above). IPTV (`IptvPlaybackService`): repeat drives `QueuePlaybackController`, prev/next
>    hand the queue item to the in-app player (a queue item is an id, not a URL). YouTube
>    (`PlaybackService`): repeat/shuffle drive the session player itself, next is a custom command
>    routed through `player/.../PlaybackCommands.kt` to `:app`'s existing queue advance, and
>    `NourMediaNotificationProvider` fixes the button ORDER. **Cost, tell the owner if they ask:** the
>    template renders at most 5 actions, so IPTV's ±10s buttons lost their slots — the notification
>    seek bar still scrubs.
> 5. **Repeat + queue.** Repeat-one is checked BEFORE the queue branch in `IptvPlayerScreen`'s
>    Finished handler, so it loops in place instead of re-navigating behind a 5s countdown. ⏮/⏭ walk
>    the queue, else sibling live channels, else sibling episodes; on YouTube, ⏭ plays the next queued
>    video (random when shuffle is on) and ⏮ restarts the current one.
> 6. **Browser.** The owner's site is the browser's HOME (what it opens on, the Home button, the first
>    tile); **"+" now opens a blank New Tab page** so other sites are reachable — before, every new tab
>    landed on the owner's site and `loadUrl` rewrote the New-Tab sentinel back to it, so a blank tab
>    was unreachable. **One fresh tab on restart** via `BrowserSession` (a one-bit process singleton
>    set in `MainActivity.onCreate`, consumed on first entry to the Browser screen). Closing tabs
>    already worked (per-card ×, "close all") and is unchanged.
>
> **Not verified on device (no build can prove these):** that the control block now reads as "small
> like that"; that the hand-drawn progress line feels right to scrub; that the lock overlay actually
> swallows every gesture on their Huawei (especially over the WebView, which handles its own touch);
> that the notification renders all five on EMUI's media template; that resume now holds across a
> real app close (the fix is provable in tests, the owner's exact close/reopen sequence is not);
> that disabling Media3's controller didn't cost a YouTube behaviour they relied on; that the
> fresh-tab reset fires on the exact "restart" they mean (it keys off a real Activity launch, not a
> return from Recents with the process alive).
>
> After personal is approved by the owner → apply to **shared** (bump `update-shared.json`) AND the
> **desktop** app, per [[nourtube-shared-personal-update-rule]] / [[nourtube-unified-player-design]].

---

## 1. What NourTube is

A **personal-use Android "super-app"** that aggregates video from many sources under one app:

- **YouTube** (via NewPipeExtractor — no login, no ads) — Home feed, subscriptions, channels, player.
- **IPTV / Live TV** (Xtream portal via libVLC) — live channels, movies + series (VOD), EPG, catch-up.
  The owner uses their **own paid `nv2egy` Xtream subscription** (one-tap import).
- **Nour TV** — free/open live TV (iptv-org playlists, no login), plays through the IPTV player.
- **TikTok / Reels** — TikTok feed + a "paste/share any public video link" resolver (Facebook Reels,
  Instagram, TikTok, X…) that surfaces resolved videos in the "Reels" tab.
- **In-app browser** (rebuilt 0.20.0: tabs, omnibox, pull-to-refresh), **downloads + a unified
  Download Manager**, a **working VPN** (ics-openvpn + VPN Gate), and a **WhatsApp status saver**.

Single owner, single build, Android (Kotlin/Compose). Not a Play Store app — **sideloaded** with a
built-in **forced auto-update**.

## 2. The owner + how they work

- Owner git identity: **Eslam / "Eslamfoka"**. **Arabic speaker** (app is bilingual AR+EN; RTL supported).
- Drives development in **feedback "rounds"**: installs a build, reports what's wrong / what they want
  next, usually with screenshots. Expects the assistant to **work autonomously**: implement → test →
  commit each item → gate on a green build → publish a forced update.
- Tests on a **Huawei phone**. Cares a lot about: player UX, background playback, IPTV reliability,
  the NOUR brand identity, and the app feeling fast (no lag).
- Communication: give an **honest status** (what works, what's deferred, what has caveats). The owner
  values being told "this part is a real conflict / can't be verified blind" over false confidence.

## 3. Standing rules / decisions (DO NOT VIOLATE)

- **NO piracy integrations.** The owner asked several times (Rounds 17–19, "for personal use") to wire
  **Yacine TV's** private backend (`deft.yacinelive.com`, signed native token) to unlock beIN Sports /
  Shahid VIP / premium channels. This was **firmly declined every time** — Yacine is a piracy
  restreamer of premium copyrighted content; "personal use" doesn't change that. **This decline
  stands.** Legitimate sources only: the owner's **own paid nv2egy** subscription + **free-to-air
  iptv-org**. The paste/share **resolver is public + non-DRM only** (cobalt refuses DRM/private).
- **Personal use, legal content.** Help with the owner's own subscription, public/free content, and
  screen-record of what's on their own screen. Don't build tools to circumvent DRM or scrape
  login-walled private content.
- **Autonomous but honest.** Per-item commits, gate on a green build, then release. Flag real
  conflicts / deferred work explicitly rather than cramming.

## 4. Release model (how updates reach the phone)

- **Source repo (private):** `github.com/Eslamfoka/nourtube` — this working copy. Push to `master`.
- **Public repo (APK + update config):** `github.com/Eslamfoka/nourtubeapk` — hosts the release APK and
  `update.json`. Must be public so anonymous raw + release-asset access works (a private source repo
  gave 404s — that's why hosting moved here).
- **TWO update configs since R27 — one per flavour. Both must be bumped on every release, or the
  Shared build silently stops receiving updates.**

  | build | applicationId | reads | installs |
  |---|---|---|---|
  | `personal` (owner's) | `com.nourtube.app` | `update.json` | `NourTubeV1-arm64-v8a.apk` |
  | `shared` (handed out) | `com.nourtube.app.shared` | `update-shared.json` | `NourTubeV1-Shared-arm64-v8a.apk` |

  They are separate apps to Android, so each must install **its own** APK — pointing the Shared build
  at `update.json` would have it download the personal package and either fail or land a second copy.
  The URLs are per-flavour `resValue`s in `app/build.gradle.kts` (next to `app_name` and
  `auto_update_enabled`), read by `RemoteUpdateGate` via `R.string.update_config_url`.
  `auto_update_enabled` remains the per-flavour kill switch if a track ever needs pausing.
- **In-app forced update:** `RemoteUpdateGate` fetches its flavour's config on launch. If the
  installed `versionCode < min_version_code`, it forces an in-app download+install (FileProvider).
  **Fails OPEN** (network error → app still works). `kill:true` would hard-stop old versions (never
  used).
- **`update.json` shape:**
  ```json
  { "min_version_code": 23, "kill": false, "message": "<bilingual AR+EN what's-new>",
    "download_url": "https://github.com/Eslamfoka/nourtubeapk/releases/latest/download/NourTubeV1-arm64-v8a.apk" }
  ```
- **Current state:** `app/build.gradle.kts` says versionCode **69** / versionName **1.11.4**, but
  **nothing is published**: all three live configs are still at `min_version_code = 67` and the
  newest release on nourtubeapk is v1.11.2. See the resume block at the top of this file. When
  v1.11.4 does ship it is **personal-only** (`update.json` → 69; shared and plus stay at 67). (The "current state" line below this one used to
  sit at 51/v1.8 long after that stopped being true — the block at the TOP of this file is the one
  that gets updated every round, so trust that first.) **`update-shared.json` may lag** per the
  workflow rule at the top — check it before assuming shared is on the same version. Bump
  `versionCode` (and `versionName`) in `app/build.gradle.kts` on every release.
  **Gotchas:** (0) **upload BOTH APKs to every release, even when only personal is being forced.**
  Both configs' `download_url`s use `releases/latest/download/...`, so cutting a release that holds
  only the personal APK makes the SHARED url 404 until the next release carries it — silent, because
  a held `min_version_code` means nobody is downloading yet. (v1.9.2 holds both; v1.9/v1.9.1 did not.)
  (1) the ad-hoc publish script (`scratchpad/publish_release.py`) hardcodes the what's-new
  text — update it each release. (2) release R8 for each flavour exceeds the 10-min foreground cap;
  it moves to background/gets killed — just **re-run the same assemble command**, it resumes from cache
  in ~1 min. (3) the `raw.githubusercontent` CDN lags a few min; verify configs via the GitHub
  **contents API** (base64-decode) not the raw URL.
- **v1.2–v1.8 (Aug 2026) shipped since v1.1:**
  - **v1.2 (45):** keep-screen-on during playback (YouTube + IPTV); dashboard shows phone model when no
    name chosen; **"Check for updates"** button in Settings; IPTV notification transport controls
    (pause/resume, ±10s, close).
  - **v1.3 (46):** IPTV **Play Queue** (movies) + Play-Queue screen; choosable **Player design** skins
    (Classic/Neon/Glass/Sunset — colour only at first).
  - **v1.4 (47):** queue extended to **series + live** ("Add to queue" on series detail + a + on each
    live row).
  - **v1.5 (48):** queue **auto-play** with **next/repeat(off/all/one)/shuffle** (`QueuePlaybackController`).
  - **v1.6 (49):** opening YouTube stops IPTV background (no double-play) + **Close** on YouTube's Media3
    notification; WhatsApp **text capture gated to the status-viewer window only** (not chats); **OCR
    "Extract text" from status photos** (on-device Tesseract `ara+eng`, `assets/tessdata/`, +5.5MB).
  - **v1.7 (50):** **"Music (waveform)" PlayerSkin** (`WaveformVisualizer` + repeat/skip/shuffle);
    **cloud OCR** (OCR.space, key `helloworld` demo — owner can swap a free registered key) primary for
    Arabic with on-device Tesseract offline fallback.
  - **v1.8 (51):** Music waveform **persistent** in IPTV **and** YouTube players (YouTube via new
    `PlayerScreen(videoOverlay=)` slot); IPTV notification is now a **MediaSessionCompat** MediaStyle —
    seek bar + elapsed/remaining time + scrubber-seek.
  - **OCR reality:** cloud reads plain/colored-bg Arabic well; heavy **calligraphy** (Thuluth/Diwani)
    fails even for cloud — an OCR limit, disclosed to owner. Files: `whatsapp/OcrEngine.kt` (on-device),
    `whatsapp/CloudOcr.kt` (OCR.space).
- **Desktop app (`desktop/`, separate build — Windows .exe):** a standalone **Compose Multiplatform
  (JVM)** app, **NOT part of the root Android Gradle build** (own wrapper/settings; `app/` untouched).
  The **owner has run it and confirmed video plays.** Full nav: **Live TV** (Xtream) · **Movies** ·
  **Series** (VOD) · **YouTube** (Home/Subscriptions/Search via NewPipeExtractor) · **TikTok** (tikwm) ·
  **Downloads** (serial queue) · **Library** (favourites) · **VPN** (VPN Gate + import .ovpn, drives
  Windows `openvpn.exe` — needs OpenVPN installed + run-as-admin) · **Browser** (embedded Chromium via
  KCEF, downloads ~150MB on first use, system-browser fallback) · **Settings**.
  - **Internal player = bundled libVLC** (`vlc-runtime/`, gitignored ~145MB, fetched by
    `scripts/fetch-vlc.sh`) — **no VLC install needed** (app image ~329MB). VLCJ `VlcController`:
    play/pause, **seek**, **±10s skip**, screenshot, record-to-`.ts`, snapshot. Full-screen mode
    (OS-fullscreen window, hides chrome). Control bar sits **below** the video (Swing surface renders
    above Compose overlays — key gotcha).
  - **Phone-matched theme** (ember/gold `NourColorScheme`, bottom nav, brand header). **Shared build
    auto-signs-in** to Nour TV with the same XOR'd bundled account as Android `src/shared`, and bundles
    the owner's **61 YouTube subscriptions** (`resources/default_subscriptions.json`). **Personal** also
    auto-signs-in now. **Import/Export subscription** (JSON) in Settings.
  - Flavours: `-Pflavor=shared` vs default `personal`, baked into generated `BuildFlavor`. Build:
    `./gradlew.bat createDistributable[ -Pflavor=shared]` → `build/compose/binaries/main/app/<name>/`.
    Copy to `dist/` + zip for delivery. `packageMsi` for an installer. **Kotlin daemon flaky** here too
    (`kotlin.compiler.execution.strategy=in-process` in `desktop/gradle.properties`).
  - Verified headless via `runSmokeTest`/`runVpnTest` (IPTV login, VOD, subs, downloads, TikTok, VPN
    Gate, real openvpn connect handshake). **Dropped on desktop:** WhatsApp saver (no phone folders /
    accessibility). See `desktop/README.md`.
  - **Desktop is NOT auto-updated/published** like the phone — it's built + handed over as a zip/folder
    on request. No `update.json` for desktop.
- **v1.1 (R29) — WhatsApp saver rework:** tap a status → full-screen preview (swipe pager; images
  fit, visible video plays via `VideoView`) → per-status Download + Share (Share copies through
  `${applicationId}.fileprovider`, `whatsapp-share/` cache path). New **"Text" tab**: text statuses
  aren't files, so an **opt-in AccessibilityService** (`WhatsAppStatusAccessibilityService`, scoped to
  `com.whatsapp`/`.w4b`, OFF by default, user enables in Accessibility settings) reads status text off
  screen into `CapturedTextStore` (SharedPreferences), shown with Copy/Share/Delete. Best-effort +
  disclosed in-app; nothing uploaded. `WhatsAppFolderKind` gained `Text`.
- **v1 additions (R28):** "Report a problem" flow (`feedback` Firestore collection — text + optional
  base64 screenshot, no owner contact shown; owner reads it on the dashboard and is notified);
  Shared installed-app label is now "NourTube" (package stays `.shared`); welcome message shown once
  more (`welcome_shown_v2`); app language defaults to the phone/system language, still changeable.
  **Owner must republish `docs/firestore.rules`** (now includes the `feedback` collection) or feedback
  writes are denied.

## 5. Build & release runbook (EXACT — Windows, these quirks matter)

Environment: Windows + Git Bash available. Use `-Pkotlin.compiler.execution.strategy=in-process` (Kotlin
daemon is flaky here) and `--no-daemon` on every gradle call.

0. **Two flavours since R27** (`personal` / `shared`) — every variant task is renamed:
   `testDebugUnitTest` -> `testPersonalDebugUnitTest`, `assembleRelease` -> `assemblePersonalRelease`
   / `assembleSharedRelease`. `personal` is the owner's build; `shared` bundles
   `app/src/shared/assets/default_subscriptions.json` (the owner's exported subscription list) which
   a brand-new install subscribes on first launch. Same applicationId, so either upgrades over the
   other and the update gate is unchanged. **The owner's normal release is `personal`** — that's the
   one that goes to `nourtubeapk`; `shared` is built on request to hand to someone else.
1. **Tests (gate):** `.\gradlew.bat testPersonalDebugUnitTest --no-daemon "-Pkotlin.compiler.execution.strategy=in-process"`
2. **Bump version:** edit `versionCode`/`versionName` in `app/build.gradle.kts`. **Use the Edit tool, not
   PowerShell `Set-Content -Encoding utf8`** — that corrupts the em-dashes (mojibake) + adds a BOM.
3. **Release APK:** `.\gradlew.bat assemblePersonalRelease -x lintVitalPersonalRelease --no-daemon "-Pkotlin.compiler.execution.strategy=in-process"`
   (or `assembleSharedRelease -x lintVitalSharedRelease` for the shareable build)
   - `-x lintVital<Flavour>Release` because lint blows the background-task time cap.
   - The **first release compile after code changes is slow (R8/minify)** and often exceeds the 10-min
     foreground timeout → it gets moved to background and usually **killed by the cap**. Just **re-run
     the same command**; it resumes from cache in ~1 min.
   - Output: `app/build/outputs/apk/personal/release/NourTubeV1-Personal-arm64-v8a.apk` (arm64 only
     is shipped; `shared` writes `apk/shared/release/NourTubeV1-Shared-arm64-v8a.apk`). Verify
     `versionCode` in that folder's `output-metadata.json`.
4. **Commit messages:** PowerShell here-strings mangle multi-line messages — **write the message to a
   file and `git commit -F <file>`**. End with `Co-Authored-By: Claude ... <noreply@anthropic.com>`.
5. **Push source:** `git push origin master`.
6. **GitHub token:** `printf 'protocol=https\nhost=github.com\n\n' | git credential fill` — **in Git
   Bash**, not PowerShell (PowerShell stdin mangles it → "missing protocol field").
7. **Publish to nourtubeapk (via GitHub API, Git Bash + curl):** create the `vX.Y.Z` release, delete any
   old `NourTubeV1-arm64-v8a.apk` asset, upload the new APK (`Content-Type: application/vnd.android.package-archive`).
8. **Update BOTH configs** — `update.json` AND `update-shared.json` — each pointing at its own APK
   (see the table in §4). Forgetting the second one is silent: the Shared build simply never updates.
   **Build the JSON in Python + `urllib` and write the file in UTF-8** — a naive
   `python -c "print(...)"` with emoji crashes on Windows cp1252 stdout (this once committed an empty
   update.json). PUT each to the nourtubeapk `contents/<file>` (needs the current blob `sha`; a
   brand-new file has none, and the GET for it 404s — catch that rather than letting it abort).
   Mirror `update.json` into the source repo root and commit it.
9. **Verify anonymously:** BOTH `latest/download` APK URLs return HTTP 200, and BOTH raw configs
   serve the new `min_version_code` (the Fastly edge can lag a few minutes — poll until it clears).

## 6. Modules (Gradle)

`:app` (glue, IPTV, TikTok, browser, notifications, nav, services) · `:player` (ExoPlayer/Media3 +
PlaybackService + PlayerScreen) · `:core-ui` `:core-model` `:core-common` · `:feature-browse` (Home,
Subscriptions, Channel, Music) · `:feature-downloads` · `:feature-library` · `:library-api`/`:library-impl`
(repos: watch history, subs, playlists, watch-later, liked, resume positions…) ·
`:extractor-api`/`:extractor-impl` (NewPipe wrapper, StreamResolver, ExternalVideoRegistry) · `:vip-*`
(feature gate; auto-unlocked for personal use).

## 7. Feature inventory (what exists today)

- **Home (YouTube):** personalized "For you" + "From your subscriptions"; **filter chips** (All /
  Continue / New / Live / Podcasts / Football / Religious / Downloads). "Continue" = watch-history videos
  with a saved resume position.
- **Player (YouTube, `:player`):** ExoPlayer via `PlaybackService` (MediaSession foreground service).
  Rich info panel, quality/caption/speed, screenshot, clip, download, enqueue, mini-player,
  resume-on-rewatch, popup player, background audio. **Gestures:** left-vertical=brightness,
  right-vertical=volume, horizontal=seek (+ preview chip), double-tap seek, pinch-zoom, long-press speed.
  **Back → "Keep playing / Stop" dialog** (keep = mini-player continues from position).
- **Subscriptions / Channel / Notifications inbox** + **new-video phone notifications** (WorkManager
  every 3h, last-24h uploads from subscribed channels; tap opens the video; toggle in Settings).
- **IPTV / Live / VOD (libVLC, `:app/iptv`):** Nova-style browser, one-tap `nv2egy` import, live +
  movies + series, **auto-next-episode**, **EPG Now/Next**, catch-up/time-shift, per-category prev/next,
  aspect/speed/subtitle/audio-track, screen-record, **lock (input-only, keeps playing)**, **swipe
  gestures** (brightness/volume/seek), Continue Watching positions. **Background audio** on Home/screen-off
  (foreground service + notification); **returning re-plays the in-app video from the bg position**
  (frozen-frame fix, 0.19.4); VOD background **resumes from position**.
- **Nour TV:** free iptv-org live channels, no login, plays via the IPTV "direct" player kind.
- **TikTok / Reels + Resolver:** TikTok feed (vertical pager, tap-pause, **horizontal-swipe seek**);
  **cobalt-style resolver engine** for paste/share of public links (FB Reels/IG/TikTok/X); **Android
  Share target** (share a video to NourTube → auto-resolves); resolved videos saved in the **"Reels"
  tab**; resolver instances configurable in **Settings ▸ Link resolver** (self-host cobalt = most
  reliable).
- **Downloads:** per-video download (video/audio/quality), IPTV VOD download, external/direct download,
  and a **unified Download Manager** (all downloads + status + progress + cancel/remove).
- **Bottom nav:** **six switchable "NOUR" (نور = light) styles** — Aurora / Lightbox / Thread(نور) /
  Marquee / Ember / Filament — chosen in **Settings ▸ Bottom bar style** (default Lightbox).
- **Settings:** theme (System/Light/Dark), language (System/EN/AR), notifications toggle, resolver
  instances + API key, bottom-bar style.
- **Browser (0.20.0, rebuilt):** **multi-tab** (`BrowserTabs.kt` — thumbnails, background opens,
  private shelf, max 6 live WebViews with LRU eviction), **omnibox with suggestions** (history +
  open tabs + bookmarks + clipboard, with a "Play in NourTube" row promoted for video links),
  **pull-to-refresh** (SwipeRefreshLayout, NOUR-tinted), **New Tab page** (wordmark + history-ranked
  tiles + resume card) replacing google.com, **one menu sheet** (save/share/play/download/record +
  new tab/private/find/desktop/VPN/bookmarks), **find in page**, **bookmarks**, **progress line**,
  a thumb-reach bottom bar, and a **video pill** that appears only when a pullable video is found.
  Private tabs: no history, no cache, cookies cleared on last close — WebView has no per-profile
  cookie jar below API 33 and the UI says so.
- **VPN:** real ics-openvpn engine + a live server catalog from **VPN Gate** (`vpngate.net`, the
  University of Tsukuba's public academic relay list — anonymous, no account, real `.ovpn` per row).
  Import-your-own-`.ovpn` still there. Servers are volunteer-run, so speed varies and one can be
  dead — the sheet says so. **Tunnel establishment is still unverified on the owner's device.**
  **VPN Gate has no Egypt and no Arab country** — its whole catalog is ~10 countries, overwhelmingly
  Japan and Korea (verified live). Don't promise the owner otherwise; an Egyptian exit needs a paid
  provider's `.ovpn` via the import path.
- **Crash reporting (0.20.1):** `CrashReporter` writes any uncaught exception to `filesDir` and
  `MainActivity` shows it once on next launch with a **Copy** button. When the owner says "the app
  close", **ask them to tap Copy and paste it** — that's now the fastest path to a fix.

## 8. Recent rounds (newest first)

- **0.20.1 (R26 fixes)** — New Tab page rendered `net::ERR_INVALID_URL` (the sentinel URL was being
  handed to the WebView); owner's site auto-pinned to the first tile; **VPN crash fixed** —
  `ProfileManager.saveProfile()` was never called, so `OpenVPNService` looked the profile up on
  disk, got null, and took the process down; VPN list cached 15 min + gzip + shorter timeouts;
  **`CrashReporter`** now records any crash and shows it with a Copy button on next launch.

- **0.20.0 (R26)** — Browser rebuilt as a real browser (multi-tab + switcher, suggesting omnibox,
  pull-to-refresh, NOUR New Tab page, one menu sheet, find-in-page, bookmarks, video pill replacing
  the always-on banner); "Failed to fetch video details" fixed at the root (`StreamInfoCache`
  de-duplicates the double `StreamInfo.getInfo()` per player open, + TTL cache + retry/backoff);
  VPN server list moved off the dead `site43.mobilejumps.org` to **VPN Gate**; IPTV home footer now
  shows the subscription's `max_connections` / `active_cons`.
- **0.19.4** — Fix: IPTV/VOD video no longer frozen on last frame after returning from background.
- **0.19.3** — Global player gestures (IPTV/VOD), YouTube Back "keep playing/stop" dialog, IPTV lock =
  input-only, screen-off/Home keep audio, TikTok horizontal seek, position-aware VOD background audio.
- **0.19.2** — Six switchable NOUR bar styles + startup/nav perf fixes.
- **0.19.1** — Fix IPTV "Close" crash (was closing the whole app) + NOUR wordmark (superseded by 0.19.2).
- **0.19.0 (R21)** — Continue Watching, Download Manager, player gestures, EPG Now/Next.
- **Resolver round** — cobalt resolver engine + Android Share target + External Reels + settings.
- **R24 (0.18.0)** — duration badges, search everywhere, background queue advance, home filter chips,
  religious section, go-to-channel, NOUR "light family" nav.

## 8a. Queued / open work (start here next session)

- **LAUNCH BATCH — owner is releasing 0.23.x as "v1" to friends and asked for these before launch:**
  1. **Browser opens the owner's website every time.** Set the owner's site as the browser home and
     RESET to it on every browser open (not a shortcut, not just the New Tab tile) — even after the
     user closes and reopens the browser. Owner's site: `lms-elevate-academy.it.com` (confirm exact
     URL). Change `BROWSER_HOME_URL` handling / New Tab so it loads the site each open.
  2. **Bottom-bar NOUR style randomises on every app open** (currently a fixed user setting in
     `AppSettingsStore.navStyle`). Pick a random `NavStyle` at launch.
  3. **Language always follows the phone**, "even if the user changed it" — force the system locale,
     ignore the stored language override (`AppSettingsStore` language). NOTE: this removes the manual
     language choice; that's the literal ask — confirm before ripping out the setting UI.
  4. **Welcome / what's-new screen on first run** listing all features in detail, grouped
     (YouTube → Browser → TikTok → Downloader → Live TV → WhatsApp saver → VPN). Draft copy was given
     to the owner in chat; reuse it.
  5. **WhatsApp saver AUTO folder select** — users can't find the SAF folder. Solution:
     `MANAGE_EXTERNAL_STORAGE` ("All files access") — request it, then read
     `Android/media/com.whatsapp/WhatsApp/Media/.Statuses` (and Business) DIRECTLY by File path, no
     SAF picker. Rework `WhatsAppMediaRepository` to a direct-file path when the permission is held,
     falling back to the existing SAF grant otherwise. Sideloaded app, so the Play restriction on
     that permission doesn't apply.
  6. **Full code + security review before the v1 build.** Owner explicitly wants this. Lint is clean;
     `:player` review is ~5% done (see below); the `PlaybackService.saveBlocking` deadlock is still
     unfixed. Do the review, then cut the launch build.


- **Owner dashboard over the Shared build (requested R27, not started).** The owner's `personal`
  build shows a dashboard of `shared`-build usage. **Agreed scope (all anonymous / aggregate — NO
  usernames tied to activity):**
  - install count, active users, and each user's chosen display name (`IptvProfileNameStore`) as a
    plain list — with a **push notification on each new install**;
  - **top subscribed channels** and **trending interests/topics** across all Shared users, ranked
    with counts, plus a "trending" push when a channel crosses a small threshold (≈3+) — this is the
    "which channels are good enough to bundle?" signal the owner actually wants.
  - Report as AGGREGATE counts, not a live per-event feed: a nameless event stream with timestamps
    can still be re-identified with a tiny user base; aggregate counts can't, and they answer the
    real question better. (A nameless recent-events line is an option if the owner wants immediacy.)
  - **DECLINED and stays declined:** tying an individual's subscriptions/watches to their
    name/identity and reporting it per-person — covert surveillance of the app's users' sensitive
    activity (a channel subscription reveals religion/politics/health). The transparent variant
    (same per-person data WITH a one-line first-run notice in the Shared app that activity is shared
    with the owner) is buildable if the owner ever asks.
  - **BUILT & SHIPPED in 0.23.0 (R27-15..17).** Firebase project `nourtube-133be`,
    `app/google-services.json` committed (both apps). `com.nourtube.app.dashboard.*`: FirestoreCodec
    (typed-value JSON, tested), FirestoreClient (REST, HttpURLConnection), DashboardModels
    (aggregation, tested), DashboardReporter (Shared-only writes, gated on
    `BundledIptvAccount.isPreconfigured`, wired into Application.onCreate + IptvFavoritesStore.toggle),
    DashboardRepository + DashboardScreen + DashboardViewModel (owner-build reader, Settings ▸ "Open
    shared-app dashboard"), DashboardWorker (2h poll, new-user + trending notifications). Collections:
    `installs` (name+seen), `channel_counts`, `topic_counts` — identity and activity in SEPARATE
    collections, no shared key.
  - **OPEN — lock the dashboard read to the owner's account (requested).** Today access is the public
    API key gated only by rules, so the analytics collections are readable by anyone with the app. The
    owner wants read restricted to their account. Plan: add **Firebase Authentication** — recommended
    the simple route (enable Email/Password in Firebase Auth; bake a private credential into the
    `personal` flavor only, which is never distributed, à la `BundledIptvAccount`; personal build
    calls Firebase Auth REST `signInWithPassword` → idToken → sends it as `Authorization: Bearer` on
    Firestore reads). Then rules: `installs`/`channel_counts`/`topic_counts` `allow read: if
    request.auth != null && request.auth.token.email == "<owner>"`; `allow write: if true` (Shared
    writes stay anonymous). Owner email is `eslamkwit22@gmail.com`. Not built — needs a fresh session.
  - **KNOWN BUG fixed in `docs/firestore.rules` (commit a70ccd8837) but NOT yet published by owner.**
    The first rules set `installs read=false` to "keep users private" — but the owner's dashboard
    reads `installs` via the same keyless access, so it blocked the dashboard itself (403
    PERMISSION_DENIED, verified against live Firestore). Current `docs/firestore.rules` is the simple
    permissive-within-3-collections version; **owner must paste it and click PUBLISH** or the feature
    stays dead. The auth-gated rules above supersede this once built.
- ~~**`PlaybackService.saveBlocking()` can deadlock**~~ — **FIXED and verified in the v1.9.5 review.**
  `serviceScope` is `Dispatchers.IO` now (with a `mainScope` used only for the Media3-required
  player read in `snapshotPosition`), which is exactly the fix this entry called for. Nothing to do.
- **`:player` review is ~5% done.** Only `PlaybackService.kt` (218 lines) reviewed. Remaining ~4,400
  lines — `PlayerScreen.kt` (1,719, gestures/lifecycle/surface, likely home of the frozen-frame
  reports) is the next target. Two `ClickableViewAccessibility` lint warnings are in
  `app/.../popup/PopupPlayerService.kt:250,302`, not `:player` (I mis-stated that once).
- **Full-app review still outstanding.** Only R26/R27's own changes have been reviewed. Suggested
  order by risk-per-line: `:player` → `:feature-downloads` (thin coverage, writes to gallery) → `:app`
  by package → the rest. Lint now runs clean (0 errors); report at
  `app/build/reports/lint-results-personalDebug.html`.

## 8b. "How many users at once?" — the answer (R26)

The owner asked how many people can use the app simultaneously, because "when many users it drops".
**It is not an app limit and there is nothing to load-test in the app.** NourTube has no server: it's
a client that talks to YouTube, the owner's Xtream portal, and free playlists. The concurrency cap is
per-source:

- **IPTV (the one that actually bites):** the **`nv2egy` subscription's `max_connections`** — the
  number of simultaneous streams the portal sells you, commonly **1 or 2**. Exceed it and the portal
  refuses the next stream; on the phone that looks exactly like the app failing. 0.20.0 reads
  `max_connections` / `active_cons` from the login response and shows "Connections : 1 of 2 in use"
  on the IPTV home footer, going gold at the limit. **To raise it, buy more connections from the
  IPTV provider** — no code change can.
- **YouTube:** no account, so the limit is per-IP rate limiting. Several people on the same Wi-Fi can
  trip it. R26's `StreamInfoCache` halved the requests per player open, which directly reduces this.
- **Nour TV / iptv-org:** free public playlists, no per-user cap; individual channels can be slow or
  dead, which is upstream.

## 9. Known caveats / verify-on-device / candidate next work

- **R26 needs device verification.** Everything below compiles and the full unit suite (438+ tests)
  is green, but these are runtime behaviours no build can prove:
  - **Pull-to-refresh** — that the gesture arms only at page top and doesn't fight in-page scroll on
    real sites (SwipeRefreshLayout asks the WebView, so it should, but confirm on Facebook/maps).
  - **Tab thumbnails** — `WebView.draw(Canvas)` is best-effort and some OEM builds refuse; failure is
    caught and the card falls back to an icon, so worst case is a plain card, never a crash.
  - **VPN tunnel** — the server list is now real and verified (HTTP 200, 95 servers), but whether
    ics-openvpn actually completes a handshake on the owner's Huawei has still never been observed.
    If it fails, the next thing to check is the Android 14 foreground-service type for the VPN
    service, not the server list.
  - **"Failed to fetch video details"** — the double-fetch is provably gone (one call site now), but
    whether that alone clears the owner's failures depends on how hard YouTube was throttling them.
    If it still appears, the retry/backoff numbers in `StreamInfoCache` are the dial to turn.
- **Resolver instances:** the app ships a couple of **community cobalt instances** as defaults, but
  their uptime can't be verified at build time. If paste/share fails on a public link, it's almost
  always a **dead instance**, not a bug → owner sets their own (or self-hosts) in Settings ▸ Link
  resolver. Offer to help stand up a self-hosted cobalt if links keep failing.
- **YouTube frozen-frame:** believed unaffected (Media3 PlayerView auto-manages its SurfaceView). If the
  owner ever reports YouTube also freezes on return, add a forced surface re-attach on ON_RESUME.
- **TikTok/Reels background audio:** NOT built (screen-off stops TikTok playback). Vertical swipe there is
  the feed's paging, so only horizontal seek was added. Background audio for TikTok would need its own
  service — a separate, larger piece if requested.
- **IPTV VOD background resume is approximate:** on return it seeks to `handoff position + time away`
  (an estimate), not the exact millisecond — fine in practice.
- **Deferred / possible future:** full YouTube-style **channel tabs** (Videos/Playlists/Live/Shorts via
  real NewPipe channel-tab extraction); **EPG daily-grid** view; smarter interest ranking (explicitly
  declined earlier as noisy); per-tab counters (data often unavailable).

## 10. Key files (where to look)

- **`docs/VIDEO_PLAYER.md` — the complete video-player reference.** Written because the owner wants
  to rebuild this player in other projects: architecture, file map, exact control sizes, gestures,
  screenshot / clip-export / screen-record / queue / resume / notification / lock, and §16's eleven
  traps (M3 `Slider` can't draw a clean progress line; TextureView not SurfaceView or recordings are
  black; resume must ride with `setMediaItem`; 5 notification actions max; …). **Keep it current when
  the player changes** — it is read away from this repo.
- Football (live scores + schedule): `app/.../football/` — `FootballRepository` (provider switch),
  `ApiFootball.kt`, `FootballModels.kt`, `MatchChannelFinder.kt`, `FootballMatchesScreen.kt`,
  `GoalNotifications.kt`. Keys in Settings ▸ Live scores (`FootballKeyStore`).
- Version/build + flavour config (ids, labels, update URLs): `app/build.gradle.kts`.
  Update configs: `update.json` + `update-shared.json` in the **nourtubeapk** repo
  (`update.json` is mirrored at this repo's root; `update-shared.json` is not).
- Update gate: `app/.../update/RemoteUpdateGate.kt`, `ApkUpdateInstaller.kt`.
- Nav shell + routes + wiring: `app/.../NourTubeApp.kt`. Nav bar styles: `app/.../NourNavBar.kt`.
- YouTube player: `player/.../PlayerScreen.kt`, `PlayerViewModel.kt`, `PlaybackService.kt`,
  `PlayerConnection.kt`. Resume positions: `app/.../player/WatchPositionStore.kt`.
- IPTV: `app/iptv/IptvPlayerScreen.kt`, `IptvPlaybackService.kt`, `IptvPlayerViewModel.kt`,
  `XtreamIptvSource.kt`, `IptvEpgScreen.kt`, `IptvBuckets.kt`.
- TikTok + resolver: `app/tiktok/TikTokScreen.kt`, `TikTokSource.kt`; `app/resolver/CobaltResolver.kt`,
  `ResolverEngine.kt`, `ResolverSettingsStore.kt`.
- Downloads: `feature-downloads/.../DownloadManagerScreen.kt`, `DownloadRegistry.kt`.
- Notifications: `app/notify/NewVideoNotificationWorker.kt`. Settings: `app/AppSettingsStore.kt`,
  `AppSettingsScreen.kt`. Home feed: `feature-browse/.../BrowseViewModel.kt`, `BrowseScreen.kt`.
