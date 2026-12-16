# NourTube — Muse 5 audit

Date: 2026-12-16
Source audited: public `Eslamfoka/NourTube2` main zip, copied locally. Original repo was not edited.

## App summary

NourTube2 is a large Kotlin/Jetpack Compose Android app (minSdk 26, target/compileSdk 34):
YouTube-style browsing/playback (NewPipeExtractor + Media3/libVLC), IPTV live/movies/series,
yt-dlp downloads, link resolver, browser, library/subscriptions, phone media, cast/DLNA,
VPN, screen recording, VIP/billing modules, Arabic/English UI, and three flavors
(personal/shared/plus). The copy contains 686 Kotlin files and 187 unit-test files
(99 in `:app`); HANDOFF.md reports 1,641 unit tests passing for the 1.18.0 line.
No meaningful TODO/FIXME debt was found. This is a mature, heavily tested codebase;
the serious findings are about secrets now exposed by making the repo public.

## Critical — act now (owner)

1. **Committed signing key + passwords.** `keystore/nourtube-release.jks` was in the repo and
   its store/key passwords were hardcoded in `app/build.gradle.kts`. Anyone can sign APKs with
   that identity. HANDOFF says the phone's installed app uses the CI key instead, which limits
   update-spoofing against the current install, but the in-repo key must still be treated as
   compromised: remove it from the repo **and history**, never reuse it.
2. **Shared-flavor IPTV credentials in source.** `app/src/shared/.../BundledIptvAccount.kt`
   contained the shared IPTV server/username/password XOR-obfuscated (trivially reversible,
   and the code itself says so). Now that the repo is public, treat that line as public:
   ask the provider to change/rotate it.
3. **Personal dashboard password in source.** `app/src/personal/.../DashboardAuth.kt` contained
   the Firebase dashboard account password XOR-obfuscated. Rotate that Firebase password now;
   anyone with the public repo could read the dashboard data the Firestore rules protect.

Removing files in a new commit is not enough for the original repo: the secrets remain in git
history and in every clone/zip already downloaded. Rotation is the real fix; history rewrite
(git filter-repo) only reduces further spread.

## High

4. **Global cleartext traffic.** `android:usesCleartextTraffic="true"` for the whole app
   (`app/src/main/AndroidManifest.xml`). Needed for some IPTV portals/logos, but it also allows
   cleartext everywhere else. Prefer a network security config that permits cleartext only for
   IPTV/image hosts, or per-connection handling.
5. **Broad sensitive permissions.** MANAGE_EXTERNAL_STORAGE, SYSTEM_ALERT_WINDOW,
   REQUEST_INSTALL_PACKAGES, CAMERA, RECORD_AUDIO. Each has a feature reason in this app, but
   together they are a large attack/Play-policy surface; keep each behind explicit opt-in
   (mostly already the case) and re-check on targetSdk upgrades.
6. **Self-update without checksum/signature pinning.** The in-app updater downloads an APK from
   a GitHub feed URL; Android still enforces same-signer for updates, but there is no SHA-256
   check in the feed, so a compromised feed repo could push a same-signed malicious build.
   Add a hash to the feed and verify before install.

## Medium

7. **Stale resolver defaults.** `ResolverSettingsStore.DEFAULT_INSTANCES` still listed one dead
   and one auth-walled cobalt instance (documented in LINK-RESOLVER.md). Fixed in this copy.
8. **Old platform/toolchain.** compile/targetSdk 34, AGP 8.6.1, Kotlin 2.0.21, Compose BOM
   2024.09.03. Fine for sideloading today; plan a targetSdk 35+ pass (edge-to-edge, FGS rules)
   before it becomes forced.
9. **Version drift.** Default `versionCode` is 94 while the live feed is at 1082 (CI injects
   `ciVersionCode`). Local builds can look older than installed builds and confuse update tests.
10. **CI actions pinned by tag, not SHA** (`actions/checkout@v4` etc.) and the publish workflow
    holds `contents: write` plus a cross-repo token. Acceptable for a personal project; SHA
    pinning + least-privilege tokens would harden the release path that signs the app.
11. **Known open items from the project's own docs:** first-load failure before playback
    (unreproduced), Cast/DownloadWorker still using muxed stream for dubbed videos, VPN never
    observed connecting on a device, cinema sections ignoring Light theme, thumbnail border
    mystery (UI-ISSUES.md), day-bucketed subscriptions feed requested but not started.

## Low / observations

- Firebase API key in `FirestoreRest.kt` is a project identifier, not a secret; the comment in
  code is correct. Security depends on Firestore rules — keep them reviewed.
- `!!` uses are mostly guarded (runCatching / section-matched catalogs); no GlobalScope,
  no empty catches, no trust-all TLS. Error handling looks disciplined.
- Test files exist for most modules; `extractor-api`, `vip-api`, `library-api` have none
  (interfaces, low risk).
- `desktop/`, `tools/`, `scratchpad/` are outside the Gradle build; fine, but they add clone size
  and confusion for new contributors. HANDOFF.md (3,483 lines) is the real README; there is no
  short README for a public repo.

## Fixes made in this Muse 5 copy

- Removed `keystore/` (signing key) from the copy; removed the hardcoded-password `release`
  signing config from `app/build.gradle.kts`. Release signing now only via CI secrets
  (`NT2_KEYSTORE_FILE`/`NT2_KEYSTORE_PASS`), otherwise unsigned — matching HANDOFF's rule.
- Removed the bundled shared IPTV credentials: shared flavor now returns no preconfigured
  account (`isPreconfigured = false`), so it shows normal login like plus.
- Removed the personal dashboard password: personal flavor now returns `credentials = null`
  (dashboard reading disabled until credentials come from CI secrets or interactive sign-in).
- `.gitignore`: added `*.jks`, `*.keystore`, `keystore/`, `.env*` (except `.env.example`).
- Resolver defaults: replaced dead/auth-walled cobalt instances with the verified
  `https://cobaltapi.cjs.nz` as second default (per LINK-RESOLVER.md).
- Made `gradlew` executable.

Behavior changes to be aware of: shared build no longer auto-signs into IPTV, and personal
build no longer reads the dashboard, until those credentials are reintroduced via secrets.
That is deliberate: the old values are public now and must be rotated first.

## Build / test result

Not built locally: this VM has no Java and no Android SDK (`java: command not found`,
`ANDROID_HOME` unset), so Gradle could not run. Changes are small and compile-safe by
inspection (same object/API shapes as the plus/personal counterparts), but they are
**not compiler-verified**. First CI run on the muse5 repo should run unit tests +
`assemblePersonalDebug`/`assembleSharedDebug` before any release.

## Recommended next steps for Islam

1. Rotate now: shared IPTV line password, Firebase dashboard password; retire the in-repo
   signing key forever.
2. Purge secrets from original repo history (git filter-repo) or accept they are public and
   rely on rotation.
3. Reintroduce shared IPTV / dashboard credentials only via GitHub Actions secrets injected at
   build time, or a small proxy — never committed source.
4. Add SHA-256 to the update feed; scope cleartext traffic; plan targetSdk 35.

## Main problem: videos don't play while VPN is on (bot-check)

What already existed (good): NewPipeExtractor failures are classified
(`ExtractionFailureClassification.kt`); `SignInConfirmNotBotException` / LOGIN_REQUIRED maps to
`NetworkFailureKind.VPN_IP_REJECTED`, is not retried pointlessly, shows the Arabic
«محظور بسبب VPN» screen, and cached stream URLs are invalidated on network change
(`StreamInfoCache.invalidateAll`). yt-dlp downloads already classify BOT_CHECK and self-update.

What was missing: playback had **no second extractor**. NewPipe uses its own Innertube client;
when YouTube refuses that client from a VPN/datacenter exit, playback simply failed. There is
no PO-token, visitor-data, or cookies support anywhere in the app, and yt-dlp was download-only.

Fix implemented in this copy:
- `YtDlpEngine.resolveDirectPlayback()` resolves direct muxed URLs via yt-dlp, rotating
  YouTube player clients (`default → android_vr → ios → tv → mweb`) on BOT_CHECK /
  LOGIN_REQUIRED / 403 / 429, with one forced yt-dlp self-update after the first bot-check.
- `NewPipeStreamResolver` falls back to that path only when NewPipe fails with
  `VPN_IP_REJECTED` (both `resolveStream` and `resolveOptions`); if yt-dlp is refused too,
  the original VPN-blocked error is shown unchanged.
- Parser unit tests added (`DirectPlaybackParsingTest`): muxed-only, best-first, audio-only.

Honest limits — code cannot fully fix an IP-reputation block:
- If YouTube rejects the VPN exit address itself, every client gets LOGIN_REQUIRED and the
  fallback fails too (just slower). Client rotation helps when only some clients are checked.
- Real fixes then are user/network-side: different VPN server/country (residential or less
  abused ranges work best), split-tunnel YouTube outside the VPN, or signed-in cookies from a
  spare account (account-ban risk; not implemented, needs owner decision + secure storage).
- PO tokens need a BotGuard/JS runtime or provider plugin; not feasible inside this APK today.
- Fallback playback is muxed-only (typically ≤720p), no captions, and yt-dlp startup adds
  seconds — acceptable as a rescue path, not the main path.

## Update 2026-12-16 (Islam's direction: VPN first, side-by-side versions)

- Muse5 identity: debug builds are `com.nourtube.app.muse5`, label "NourTube Muse5",
  versionName suffix `-muse5`, auto-update disabled. Installs side by side with the
  original and other Muses' versions.
- Signing: standard debug key, cached in CI (`~/.android/debug.keystore`) so the
  signature is consistent across builds of NourTube2-muse5. No owner secrets needed;
  workflow no longer references NT2_KEYSTORE_*/APK_TOKEN and cannot publish to the
  original update feed. `build-release-test.yml` removed (needed owner secrets,
  produced unsigned/uninstallable APKs here).
- VPN fallback verified wired into playback: `NewPipeStreamResolver.resolveOptions`
  (player path) and `resolveStream` (download/audio path) both fall back to
  `YtDlpEngine.resolveDirectPlayback` on `VPN_IP_REJECTED` (bot-check), rotating
  clients default -> android_vr -> ios -> tv -> mweb with one forced yt-dlp update.
- Extra fixes: fallback no longer swallows coroutine cancellation; client rotation
  now also continues on NO_VIDEO (some clients return DASH-only formats with no
  muxed URL, which previously stopped rotation early).
- Remaining: if YouTube rejects the VPN exit IP itself, every client fails; only a
  different endpoint/country, split-tunneling YouTube out of the VPN, or signed-in
  cookies (account-ban risk, owner's decision) help. Build still unverified locally
  (no Java/Android SDK on this VM); first CI run must confirm compile + tests.

## Update 2026-12-16 (Islam: fix ALL errors, no "what I could")

Complete table — every finding from this audit, its fix in this copy, or the exact
reason it cannot be fixed in code:

| # | Problem | Status in Muse5 copy |
|---|---------|----------------------|
| 1 | Signing key + passwords committed | FIXED in copy: keystore removed, hardcoded passwords removed, debug signing only. The key already published in the original repo's history cannot be unpublished by code — only owner rotation/retirement fixes that; this copy never uses it. |
| 2 | Shared IPTV credentials in source | FIXED in copy: removed, login required. The published line itself can only be rotated by the provider/owner. |
| 3 | Personal dashboard password in source | FIXED in copy: removed, dashboard disabled. The published password can only be rotated by the owner in Firebase. |
| 4 | Global cleartext traffic | FIXED as far as code allows: `res/xml/network_security_config.xml` forces HTTPS-only for youtube/youtu.be/googlevideo/ytimg/googleapis/gstatic/firebaseio/github/githubusercontent and system-only trust anchors. Cleartext stays permitted for arbitrary user-entered IPTV portal hosts and the built-in browser — Android NSC cannot wildcard unknown hosts, and disabling it would break HTTP-only Xtream portals, which is a feature Islam uses. |
| 5 | Broad sensitive permissions | AUDITED, none unused: MANAGE_EXTERNAL_STORAGE (WhatsApp status by path), SYSTEM_ALERT_WINDOW (popup player/bubble, checked via canDrawOverlays at use), REQUEST_INSTALL_PACKAGES (updater, gated by canRequestPackageInstalls; auto-update disabled in Muse5), CAMERA (QR receive screen only), RECORD_AUDIO (screen-record audio capture, runtime-requested), READ_EXTERNAL_STORAGE capped maxSdk 29. All requested at point of use; removing any breaks its feature. |
| 6 | Self-update without checksum | FIXED: feed field `apk_sha256` parsed/validated (`RemoteUpdateConfig`), verified after download before install, mismatch deletes the file (`ApkUpdateInstaller.sha256Hex`); cleartext `download_url` is dropped. Unit tests added. Feed must publish the hash for it to engage; auto-update is disabled in Muse5 regardless. |
| 7 | Stale resolver defaults | FIXED earlier in this copy. |
| 8 | targetSdk 34 / old toolchain | NOT bumped: targetSdk 35 changes edge-to-edge and foreground-service rules; doing it blind (no device, no local build) risks breaking playback/recording/VPN services. Needs a device-tested pass, not a version-number edit. |
| 9 | versionCode drift (default 94) | FIXED: default now 1100, matching the CI base, so local builds never look older than CI builds. |
| 10 | CI actions pinned by tag | NOT SHA-pinned: pinning requires verified commit SHAs for each action; inventing/guessing them breaks CI. Workflow already least-privilege for this repo (contents: write only, to publish its own release; no owner secrets referenced). |
| 11 | Project's own open items | Device-verification items (first-load failure unreproduced, Cast/DownloadWorker dubbed muxed stream, VPN connect on device, cinema Light theme, thumbnail border): not reproducible/fixable from code inspection alone; they need Islam's phone testing of this build. |
| 12 | VPN playback bot-check | FIXED as far as code allows: yt-dlp multi-client fallback wired into playback + download/audio paths. If YouTube rejects the VPN exit IP itself, no client code can pass; only a different endpoint/country, split-tunnel, or signed-in cookies (ban risk, owner decision) help. |
| 13 | Second bug-hunt pass (2026-12-16) | No empty catches, no GlobalScope, `!!` uses in extractor/ytdlp paths are filter-guarded, Thread.sleep is on Dispatchers.IO, cancellation no longer swallowed by the VPN fallback, client rotation continues on NO_VIDEO. No further clear-cut bugs found in playback/download/extractor paths. |

Build remains CI-verified only: no Java/Android SDK on this VM, so nothing here is
compiler-verified until the first GitHub Actions run on NourTube2-muse5.
