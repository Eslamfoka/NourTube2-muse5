# NourTube2 - UI/UX and risk issues (from review of Eslamfoka/nourtube, Dec 2 2026)

Status key: [ ] open, [~] in progress, [x] done

Priority: IPTV credential issues first, then items 1 and 2, then Settings/Services consistency.

## Security / risk
- [x] R1. "Backup my data" writes the IPTV login in a plain file in Downloads.
- [ ] R2. (only the `shared` flavor bundles a line; the personal build has none; owner decision) IPTV login is embedded in the shared build.
- [x] R3. (already fixed upstream in v1.9.5 per HANDOFF.md) Deadlock flagged earlier.
- [ ] R4. (VPN never observed connecting on a device; needs real-device testing, no code change possible here) Unobserved VPN flagged earlier.

## UI/UX
- [x] 1. Subscriptions: loading spinner overlaps the Kids Mode text; text truncated.
- [x] 2. Home: view count bidi bug ("Elhistery _ 48 - K views", should read 48K); mixed RTL/LTR in one line.
- [x] 3. Library: Recent item shows raw id "ext_11b2d0979b6f", 00:00, no thumbnail.
- [x] 4a. Live TV: greeting shows the raw IPTV username as the name.
- [x] 4b. Live TV: "What do you want to watch tonight" shown at 1pm (time-aware text).
- [x] 4c. "Last updated: never" on Live/Movies/Series.
- [x] 4d. Expiration line cut off by the bottom bar.
- [x] 4e. "LIVE WITH" label truncated.
- [~] 5. Videos tab: mostly empty space; header icons without labels; duplicate search (icon plus bar).
- [~] 6. Bottom bar: 7 tabs crowded, "Services" touches the edge, red N behind icons unclear.
- [~] 7. English UI with Arabic content; no Arabic-tuned font; only 3 text styles.
- [x] 8. Browser Top Sites: first tile has no icon.
- [x] 9a. Services cards grey-violet, not brand red/gold.
- [x] 9b. Settings: plain red text rows, no icons/dividers/grouping; oversized Theme radio spacing.
- [x] 9c. Report a problem / Share by QR / Share NourTube / Check for updates duplicated in Services and Settings.
- [ ] 11a. Cinema sections ignore Light theme (two looks).
- [~] 11b. Language switch keeps old RTL/LTR until restart.
- [ ] 11c. Nour TV still on Welcome screen.

## Added from build-2/3 device testing
- [~] 12. Related/Player video rows: bidi segments scrambled; Arabic titles ellipsize on the wrong side (fixed with isolates + TextDirection.Content).
- [ ] 13. Pink/blue border around some thumbnails: no border code found in app; likely the thumbnail image itself (to verify with screenshot).
- [x] 4f. Raw IPTV username line removed.

## Status update (builds 1014-1017)
- Done in code, CI-verified only: items 1-9, Subscriptions avatars/RTL, R1 backup exclusion, fixed signing key + rising versionCode, in-app auto-update feed (NourTube2-apk), Videos tab quick actions + compact empty state, Arabic font + language-driven layout direction, bottom bar NOUR letters clipped, Subs spinner only on user pull, ISO upload dates formatted.
- Build 1017: IPTV cinema palette follows Light theme; one-time Nour TV welcome dialog.
- Not verified: R3 (saveBlocking deadlock), R4 (VPN). R2 (shared flavor IPTV account) left as is, owner decides.
- Open: item 12 thumbnail border (no border code found, needs an example).

## Status update (build 1028, from build-1027 device feedback)
- Live TV home flat channel grid removed. The IPTV lobby now opens on three equal partitions (Live / Movies / Series); each partition opens a category-divisions screen built from the portal's OWN categories (no invented groupings), each tile with a fitting outlined Material icon + readable count. Live division tiles open the list+preview layout; Movies/Series tiles open the poster grid with that category preselected.
- Live hero: the old "now showing" card showcased the catalog's first channel (the owner's portal leads with a junk "STATUS" channel). Now the hero is the last-played channel from history, hidden when there is none.
- Category icons: unified to the outlined Material set; new keyword rules for horror/action/drama/comedy/recently-added/languages so e.g. ENGLISH HORROR 2026, ENGLISH ACTION 2026 and أفلام اضيفت حديثا get fitting icons. Portal supplies NO category logos (Xtream categories are id+name only) — channel logos exist but category logos do not.
- Channel/movie poster images not loading (letter tiles everywhere): the app targets SDK 34 with no cleartext permission, so http:// image URLs from the portal were blocked while the https API worked. Enabled usesCleartextTraffic (IPTV streams/logos are commonly http). If a channel still shows a letter tile after this, the portal supplies no icon for it.
- IPTV lobby load time: the home no longer fetches the full live catalog on every cold start; each partition loads its section on demand (app-scoped cache after first load).
- VPN sheet stuck on "Fetching the server list...": the mirror api.vpngate.net is dead (TLS dies mid-handshake), removed; slow-trickle downloads of the 1.3 MB catalog could spin for minutes without tripping socket timeouts — added a 45s overall cap with chunked, cancellable reads so the sheet always ends in the list or a clear error + Retry.
- Home channel circles: subscriptions imported/seeded store a blank avatar (import formats carry no image), hence letters. Added a backfill: avatars from the shared feed's per-video channelAvatarUrl first, then up to 8 channel fetches per session for the rest; stored URL refreshed when the feed shows a new one. Coil disk-caches by URL.
- Not device-verified: logo loading after cleartext fix, divisions layout/RTL, VPN fetch timing on his network.

## Round 29 — Divisions icons/flags/families + capture (build 1029)

Fixed:
- Live divisions: unified line-style icons with more rules (VIP crown, crescent for Islamic, church for Christian, satellite for network bouquets like MBC/ART/Rotana/Nova, comedy/drama/action/horror/news/kids/music/docs, language tiles) — replaces the grey TV fallback for the groups the owner flagged (ART America, MBC, Nova, Kuwait, Italy, Germany, USA).
- Country groups show the country's flag emoji (~55 countries, English + Arabic + portal spellings like SAUDIA/YAMEN/LEBANAN; whole-word matching so OMAN doesn't hijack ROMANIA).
- Multi-quality portal categories (BEIN SPORT MINI 512K / LOW 1M / SD 2M / HQ 4M / PURE / H265 …) merge into ONE family tile that opens to its quality variants as cards; variants sorted low→high quality. Only categories sharing an exact base name merge — nothing invented.
- Zero-count categories hidden (the portal lists them but its own stream listing has no channels for them — tapping opened an empty grid).
- Live divisions: Favourites tile (only when favourites exist) opening the favourites bucket.
- The last chosen quality per family is remembered: tapping the family again opens that quality directly; the variant picker still appears when no choice is remembered (or the remembered one vanished from the portal).
- Screen recording from a player page (YouTube player and IPTV player) now captures ONLY the playing video instead of the whole screen incl. app UI: the capture is cropped to the video surface's on-screen bounds via a new OpenGL pipeline (VideoRegionRenderer), following the rect live so rotating to fullscreen mid-recording keeps the crop on the video. Outside a player page the recorder still mirrors the full screen.

Verified: unit tests (quality merge, icon/flag rules, crop UV math, encode sizes) + CI build. NOT device-tested: GL crop pipeline (vertical axis convention of the SurfaceTexture transform is the one assumption to check on device), flag emoji rendering on the owner's phone font, favourites tile navigation, remembered-quality flow, layout/RTL.

Known limits (recording crop): the crop rect is fixed per frame to the video surface; if the surface moves for a reason other than rotation (very rare), one frame may lag. If GL setup fails, recording falls back to the old full-screen mirror rather than failing. Screenshot (لقطة) already captured the video frame only (direct surface capture) — unchanged. IPTV player has no screenshot button (record only), as before.

Deferred: real channel-logo art on group tiles (portal API exposes no category logos; bundling broadcaster logos has trademark implications — reported, awaiting owner call).

## Round 30 — IPTV continue watching polish (owner request, build 1030)

Already shipped earlier (verified in code): movie tiles show a gold progress line when partly watched; a CONTINUE WATCHING row exists for movies and series; playback resumes from the saved position automatically; episode thumbnails already had progress bars.

Added:
- Series page: the last episode he watched (newest saved position in the visible season) pins to the TOP of the episode list with its progress bar; other episodes keep portal order below.
- Series page: episodes watched to the end (≥95% or natural playback end) get a gold watched check mark on the thumbnail. New finished-keys record in IptvPositionStore (previously a finished episode was indistinguishable from an untouched one); a partial re-watch clears the mark.
- Series page: the next episode to watch — the pinned partial one, else the first episode with no position and no finished mark — gets a gold ring on its thumbnail.

Verified: unit tests (position-store finished bookkeeping) + CI. NOT device-tested: pinning/ring/mark visuals, RTL layout, store persistence across app restarts.

## Round 30b — What's-new screen after updates (owner bug report)

Found: the app never had a per-update What's-new screen — only the first-run Welcome (flag welcome_shown_v3), in both this repo and the original it was copied from. Nothing was broken; the screen didn't exist.

Built: WhatsNewScreen shows once per new versionCode (PackageInfo-read, since this module doesn't generate BuildConfig), listing the build's changes from the whats_new_items string array (Arabic + English), dismissed with one button; the seen-version stamp lives in the shared settings prefs (last_seen_version_code_v1). Fresh installs keep seeing only the Welcome; both paths stamp the same key so they never stack. A build whose round leaves the array empty never shows the screen.

Maintenance note: each build that ships user-facing changes updates whats_new_items (values + values-ar) to that build's changes.

NOT device-tested: first-update appearance, Arabic layout.

## Round 31 (build after 1032): divisions logos, flags, counts
Owner feedback on build 1032: brand groups (OSN, ART, ROTANA, MBC, Al MAJD, beIN Movies) showed generic icons; Turkey/Netherlands/Arabic Mix had no flag; counts were cut off on tiles with two-line titles.
Built: real brand logos fetched at runtime from Eslamfoka/NourTube2-apk/logos (cached by Coil; icon fallback if the fetch fails); flags for TURKY/Nederland spellings and a globe for Arabic Mix; tile height 128 to 150 dp so the count is never clipped.
NOT device-tested: logo appearance on the real tile, network fetch on the phone, count clipping on his screen size.

## Round 32: recording start/stop stutter
Owner report on build 1032: a 1-2 s stutter in the player right after starting a recording and again around stopping.
Cause (code reading): ScreenRecordService did all its heavy work on the MAIN thread, and the service runs in the app process so the player froze with it: MediaStore insert, encoder + muxer + projection setup, the GL renderer handshake (up to a 5 s latch wait) on start; two thread joins (up to 2 s each), encoder stop/release, muxer finalize and the MediaStore update on stop.
Fix: all of it now runs on one dedicated worker thread (serialized, a stop can never overtake a start). Only startForeground and stopSelf stay on the main thread.
NOT device-tested. Residual risk: the encoder itself needs a moment to produce its first keyframes, so the first fraction of a second of the recorded file can still look uneven; that is not on the main thread.

## Round 33: series page feedback on 1032
1. Episode list pinned the last-watched episode on top (E02 above E01). Fixed: the list is always in natural order (sorted by episode number); watching only changes the row marks (progress bar / watched check / next-up ring).
2. The hero poster is now the resume button: tap plays the last-watched episode (its saved position resumes it), or the first episode if none watched. A small play badge sits on the poster.
3. Episode Download: replaced the red text button with the icon-style Download action used on the YouTube-style player page (outlined icon, same Full/Part chooser, same progress / done states).
NOT device-tested. Open question: item 3 is my reading of "the style approved on the YouTube-style page" (the outlined Download icon in its action row); needs his confirmation, a screenshot of the style he means would settle it.

## Round 34: more group pictures (Netflix, Marvel & DC, WWE, Tom & Jerry, Ramadan, theatre)
Owner ask: real pictures for the remaining big groups. Added runtime-fetched tiles (public feed repo logos/): netflix, marvel, dc, marvel-dc (combined), wwe, tom-jerry (all public-domain logos per Wikimedia Commons), ramadan (lantern photo, CC BY-SA 4.0 by Pshahma), theatre (comedy/tragedy masks, copyrighted free use). Matching is whole-word for Latin names and substring for Arabic (توم وجيري، رمضان، مسرح). Sources in NourTube2-apk/logos/CREDITS.md.
Verified: unit tests for the new mappings + CI. NOT device-tested: actual tile rendering and network fetch on his phone.

## Feature backlog (requested, NOT started - owner embargo until his current test round is finished)
- [ ] F1 (requested 2026-12-03 ~9:07pm, Home screenshot on file): Day-bucketed feeds. Home and
  Subscriptions feeds must be built ONLY from the channels he is subscribed to, ordered by day
  buckets across ALL subscribed channels: first every subscribed channel's videos from the last
  day, then all of day 2, then day 3, and so on - so he follows what is new day by day. Within a
  day, newest first (default; to confirm). Open questions: does this replace the "For you"/mixed
  Home content entirely or live beside it; how far back (lazy-load older buckets on scroll?);
  calendar day vs rolling 24h. NOT implemented, NOT pushed (owner embargo).

## From owner's real-phone screenshots (Dec 3, 9:11pm) - fixes IMPLEMENTED Dec 3 ~9:33pm, pending CI
- [x] S1. Live TV hub: the three section cards show "Updated : not r..." - the "Last updated"
  text is truncated (ellipsis) instead of fitting the card (related to fixed 4c; the text now
  exists but does not fit).
- [x] S2. Live TV hub: large empty area below the buttons row (Live with EPG / Multi Screen /
  Catch Up / Play Queue) - the page ends after the account footer line and the rest of the
  screen is blank.
- [x] S3. Live TV hub: page renders in a light pink theme while the bottom bar stays dark -
  theme mismatch (connected to open item 11a: cinema sections ignore the Light theme).
  FIXED (owner picked theme-aware bar, Dec 3): the NOUR bottom bar now follows the app theme -
  dark glyphs on the theme surface in Light, unchanged in Dark - across all six nav styles
  (background, icon/label tints, ghost letters, hairlines, glass/filament accents).
- [x] S4. Live TV playback, portrait: video letterboxed in the middle with large black bands
  above and below; the bottom bar stays visible and still highlights HOME while a Live TV
  channel is playing; no playback controls visible in portrait.
- [x] S5. Live TV playback, landscape: top title shows the raw provider channel name with plus
  signs and quality tags (e.g. "BEIN+SPORT+2+H265+POWER+8M") instead of a cleaned name; a plain
  white dot icon (unlabeled) sits in the top-right icon row next to fullscreen/headphones/
  music/lock. Playback itself works (owner-confirmed, real phone).
- [x] S6. Movies: duplicated Movies pages stack in the back stack (owner screen recording on
  file). Entering Movies shows one page; after opening a movie and coming back, a DIFFERENT
  Movies page appears with new sections (Favorites, Continue watching, All). Back then walks
  through the earlier movie pages (~5 Back presses) before reaching the Live TV hub. Expected:
  one Movies page with a consistent layout, one Back to the hub.
- [x] S7. Series: same back-stack bug as Movies (S6) - duplicated Series pages stack up, the
  return page has a different layout than first entry, ~5 Back presses to reach the Live TV hub
  (owner screen recording on file).
- [x] S8. Downloads screen (owner screenshots): toolbar title truncated to "Downl..."; IPTV item
  names are raw provider strings with plus signs (e.g. "SD+..."); bottom bar highlights Home
  while in Downloads; large empty area below the list. (First screenshot's "clipped buttons" was
  only the OPEN overflow menu covering the rows - second screenshot with the menu closed shows
  the buttons are fine; not a row layout bug.)
- [x] S9. Settings discoverability only (owner: "no settings in services"; screen recording on
  file). Settings IS reachable: Home top-right avatar opens a bottom sheet (Services, VIP
  settings, Downloads, Backup my data...) containing Settings (Theme, Language, Player design,
  Notifications, Link resolver, Data saver, Kids mode - screen itself looks fine). The gap: it is
  hidden behind the avatar, absent from the bottom bar, and not reachable from the Live TV area
  (the Live TV gear, IptvHomeScreen.kt:245, is only a logout dropdown). Small note from the same
  recording: the Notifications row's "Last checked 3 min ago" secondary text is small.
- [x] S10. Movies/Series list tiles: the poster image is small inside its tile. Owner wants the
  poster to fill the largest possible area of the tile WITHOUT breaking or overlapping the item's
  title text.
  FIXED: when a group has a real poster (and no country flag), the poster fills all spare tile space (weight 1f) with the title in its own strip below - on both the divisions grid and the browse category doors.

## Build-1050 follow-up fixes (S3 build)
- [x] S4 (player, owner 30s video): portrait default WAS Fill in intent but Fit in practice -
  the early setVideoScale call ran before the video output attached and the layout reset it,
  so portrait actually showed Fit-with-bands; rotating picked up the portrait Fill default and
  cropped hard. Fix: Fit is the default in BOTH orientations; the aspect mode is (re)applied
  on MediaPlayer.Event.Playing so it always survives video start; portrait top-bar title gets
  2 lines (was "BEIN S..."). Fill stays the explicit opt-in (same aggressive crop as other
  players' fill mode); a gentler pan-able zoom can be added later if wanted.
- [x] S5 (cleaner coverage, owner screenshot): quality tags still showed on the Live list
  screen: category strip title, preview subtitle under the player, and list rows
  ("BEIN SPORT 2 H265 POWER 8M"). cleanProviderName now applied to all three surfaces in
  IptvLiveScreen.kt; unit tests added for the exact strings from his screenshot.
- [x] S3 bottom bar: theme-aware across all 6 styles (was dark-only): CompositionLocal
  LocalNavBarDark detects theme brightness; Surface/navOnBar/navInactive/navGhost helpers.
- [x] Hub build-1050 feedback: "Updated :" freshness no longer truncated (stacked lines);
  refresh icon moved to card corner (no more clipping at card edge); Updating/Waiting shown
  inline in the freshness row (scrim gone); cards fill the screen height on tall phones
  (no more dead space under Expiration).
- [x] S6/S7 + item 10 (Movies/Series, owner video + screenshot): the build-1050 back-stack fix
  removed the page that carried the FAVORITES / CONTINUE WATCHING / ALL sections, so the grids
  lost them entirely. Restored as the top tiles of the Movies and Series division grids, from
  the first open: CONTINUE WATCHING (kind=movie/series positions, visible items only),
  FAVOURITES, ALL - same translated labels as the browse sidebar, same bucket ids the
  navigation already routes. Continue/Favourites appear only when they have content (same rule
  as the Live Favourites tile); ALL is always present.
- [x] S8 (Downloads): PASS per owner's screenshots - no changes.
- [x] S9 (Settings discoverability): PASS per owner's screenshots - no changes.

## Build-1055 follow-up fixes (overnight build)
- [x] Hub dead space below Expiration STILL present on owner's phone (1055 screenshot): the
  600.dp fill-screen gate was too high for his usable height (display zoom / insets). Threshold
  lowered to 480.dp, derived from the content minimum (~470dp), and cards keep a 170.dp floor.
- [x] Player title raw on VOD ("SD+<arabic>+S01E01", 1055 screenshot): cleanProviderName was
  only applied to live titles; now applied to every kind.
- [x] Landscape Fit pillarboxed small while controls visible, full-screen when hidden (1055
  screenshots, series episode): VLC video layout can keep a stale size across stream variant
  switches. Aspect mode is now re-asserted on MediaPlayer.Event.Vout and on every controls
  toggle. Needs on-device retest; if it persists, next step is a forced layout pass.
- [x] Movies FAVOURITES tile count stale (1 vs 5, owner 10:29): bucket counts were computed
  once at screen load; favouriting mid-session never refreshed them. Buckets now recompute
  live from the favourites/positions flows (same source the grid uses), on every change.
- [x] Movies CONTINUE WATCHING missing (owner 10:31): same one-shot computation; now live.
  Note: the tile appears only when a resumable movie position exists (watched >=95% or under
  the minimum threshold is not "continue"); verified the position store and player save
  kind="movie" correctly - if it still doesn't appear after watching part of a movie, that is
  a data bug to chase with device logs.
- [x] Series: no favourites -> no FAVOURITES tile (count 0 hides it; owner confirmed correct).

## 1055 follow-up batch (build 1057, Dec 3 2026)
- [x] Hub dead space under Expiration on his phone: fillScreen gate 600.dp was above his usable height; lowered to 480.dp (derived from ~470dp content minimum), cards heightIn(min=170.dp). Needs on-device retest.
- [x] Player title cleaner was live-only; now applied to VOD/series titles too (raw 'SD+...S01E01' cleaned).
- [x] Landscape Fit pillarboxed while controls visible: aspectMode re-asserted on MediaPlayer.Event.Vout and on every controls toggle. Needs on-device retest.
- [x] Movies/Series bucket tiles computed once at load (stale counts: FAVOURITES 1 vs 5 inside, no Continue tile): now recompute live from favourites/positions flows; Series FAVOURITES hides at 0.
- [x] (sample-mode branch) Bottom bar lit Home on iptvDivisions: branch predated the tabRoute mapping (unmatched route coerced to tab 0). Fixed by merging main@1ff2176 into sample-mode; sample CI run 47188750239.
- [ ] Resume after max_duration (his series-player note, 10:28): needs exact repro from his video before touching resume logic. Queued for next batch.

## Build 1059 batch (Dec 3 2026, emulator + phone reports)
- [x] URL-encoded title leak ("SAMPLE+·+1+سبورت", his phone's 'SD+درش+S01E01'): route builders used URLEncoder form encoding (space → '+'); AndroidX Navigation percent-decodes, leaving '+' literal. Switched all 4 route builders to Uri.encode.
- [x] Sample items "Couldn't play": player built Xtream URLs from synthetic sample credentials. New IptvSource.playUrl hook (default null = legacy builders); SampleIptvSource serves the bundled sample.mp4 from internal storage.
- [x] Category list header wrapped to two cramped lines ("SAMPLE · أكشن ACTION · 3"): marquee header is now single-line with ellipsis; the item count moved to a small gold chip beside the title.
- [x] (sample-mode) Bottom bar lit Home on IPTV sub-screens + dashboard gear only had Log out: fixed by merging main into sample-mode (tabRoute mapping, gear Settings entry).

## Build 1061 batch (Dec 4 2026, emulator rerun prep)
- [x] Sample movie/episode Play 'Couldn't play' + fake 'portal took too long' (emulator on sample asset 828919378): not a portal call - the player applied :http-reconnect/:http-continuous VLC options to every VOD open; on a local file MRL (sample.mp4) those http-only options broke the open (live adds neither option, the asymmetry documented in IptvMediaOptions). Fix: http options only for http(s) URLs. Production unaffected (real VOD URLs are http).
- [x] Sample Download 'Failed - Something went wrong': the download worker's HLS resolver rejected the scheme-less local path. Fix: local files are copied into the pipeline and published with no network. Production unaffected.
- Not device-tested: real-device VLC behaviour with the new options gate; emulator rerun on the new sample asset verifies.

## Build 1064 batch (Dec 4 2026, emulator logcat-driven)
- [x] Sample movie/episode Play 'Couldn't play' + fake 'portal took too long': logcat showed libVLC's input_item_SetURI rejecting the raw internal-storage path ('file path instead of URL') - the earlier http-options hypothesis was wrong. Fix: playableMrl() maps scheme-less paths to file:// URLs at all four Media() call sites (player, live preview, multi-screen, playback service); http(s) unchanged. Unit-tested.
- [x] Sample live player black with LIVE tag, no error: LivePreview and all three Multi-Screen assign paths built Xtream URLs straight from credentials - sample credentials are synthetic, producing sample://local/live/..., a scheme libVLC cannot open. Fix: both now ask IptvSource (liveStreamUrl/movieUrl/episodeUrl). XtreamIptvSource returns byte-identical URLs to the old builders; production unchanged.
- [x] Sample Download Full video 'Failed - Something went wrong': whole-item downloads always routed to the yt-dlp link engine, whose arm64 ffmpeg cannot link on the x86_64 CI emulator. Fix: local (non-http) URLs route to IptvDownloadWorker, whose local branch now publishes the bundled MP4 straight to MediaStore - no remux, no ffmpeg, no network constraint. His arm64 phone is unaffected (yt-dlp works there).
- Not device-tested: real-device VLC behaviour and live preview; the emulator rerun on the new sample asset verifies.

## Build 1066 batch (Dec 4 2026, emulator artifact-driven)
- [x] Live preview black after landscape rotate (artifact q03_land.png; portrait q01 fine): the activity handles configChanges so nothing recreates, but the TextureView's surface can be lost in the relayout while libVLC keeps rendering to the dead one. Both players now detach/re-attach views on orientation change (the supported background-audio sequence); fullscreen re-asserts its aspect mode after.
- [x] Movie/episode portrait cropped full-bleed (artifact r02_play.png; sample.mp4 verified 640x360 16:9 square-pixel via ffprobe): the video layout resets the scale when the output starts, and on a fast local-file open that reset lands AFTER Event.Playing/Vout, overwriting the Fit assert with the layout default. Slow portal streams open later, which is why his phone never showed it. Fix: re-assert the aspect mode 300ms after Playing.
- [ ] Landscape movie player: untested by the emulator so far; queued for its rerun on this build.
- Hypothesis-level confidence on the two fixes (VLC internals); the emulator rerun on the new sample asset is the verification.

## Build 1068 batch (Dec 4 2026, libvlc source read)

EMULATOR VERDICT ON 1068: portrait letterbox PASS, aspect cycle PASS, live rotate PASS, landscape playback PASS, pause PASS.
- [x] Movie/episode portrait STILL cropped after the 300ms re-assert (emulator rerun): the re-assert could never stick because the MODE itself was the crop. Reading libvlc-all 3.6.5 org.videolan.libvlc.VideoHelper: SURFACE_FIT_SCREEN uniformly scales the video to COVER the screen and crops the overflow; the letterbox fit-inside mode is SURFACE_BEST_FIT (literally setAspectRatio(null)+setScale(0)). The old comment in applyAspectMode claiming FIT_SCREEN equalled null/0 was wrong - AspectMode.Fit now maps to SURFACE_BEST_FIT.
- [x] Landscape movie detail: Play/Download below the fold (emulator): hero poster is now 84dp wide in landscape (140dp portrait); shared IptvDetailHero, so series detail improves too.
- [ ] Rotate ~6s black before the picture returns: unchanged - that is vout re-attach + stream re-buffer (network-caching 1500ms) + decoder restart on a software-decoding x86_64 emulator; expect ~1-2s on his phone. Instant would mean not re-attaching, which is the original black-screen bug.
- [x] (sample-mode only) Bundled sample video is now 90s (5.2MB, was 12s) for emulator test runway.


## Build 1070 batch (Dec 4 2026, emulator rerun)
- [x] Landscape movie detail still clipped Play (red sliver) and Download below the fold - the 84dp poster alone was not enough: the actions (Play / queue / Download) now sit BESIDE the hero in two equal columns in landscape; portrait keeps the stack.
- [ ] Seek bar tap/drag and 10s skip buttons: emulator verification pending on the next sample asset.

## Build 1072 batch (Dec 4 2026, emulator follow-ups)
- [x] Player controls auto-hide even while paused (emulator: overlay vanished ~2-3s into a pause): the auto-hide effect fired on interaction time alone. Fix: keyed on isPlaying - while paused the overlay stays up (matches YouTube/Netflix); it hides after CONTROLS_AUTO_HIDE_MS only while playing.
- [x] Locked mode had no visible locked state (emulator): a small persistent lock glyph now sits top-end while locked; tapping anywhere still reveals the unlock button as before.
- [i] Next/prev "single sample item" note: the sample catalogue actually has 6 movies, 2 live channels and 3-episode series, so prev/next IS emulator-testable for live channels and series episodes (player code: queue first, then sibling live channels, then sibling episodes). Movie-to-movie prev/next requires the play queue, which sample mode does not fake - that path stays untested by the emulator.

## Build 1074 batch (Dec 4 2026, emulator probable-bug follow-up)
- [x] Series player: ENABLED Next did nothing (emulator on 1072 sample: S01E01, tap Next, title stayed Episode 1, playback continued). Root cause: hasPrev/hasNext were "queueActive || ...", but an active queue at its last item with repeat off makes QueuePlaybackController.next() return null - the queue branch swallowed the tap and the live/episode fallbacks behind it were unreachable. Trigger: a leftover queue session from earlier in the app session (the player only stops a leftover queue when its current item differs from what is playing). Auto-advance was unaffected (reads episodeContext.next directly), which is why only the manual button broke. Fix: non-mutating QueuePlaybackController.peekNext()/peekPrevious(); buttons are enabled only when the queue can actually supply an item, sibling live/episode fallbacks apply when no queue session owns playback. Unit tests: QueuePlaybackControllerTest (exhausted / repeat-all / repeat-one / previous / inactive).
- Emulator retest note: verify with a FRESH app session (the trigger was a leftover exhausted queue); after the fix the button dims instead of dead-tapping, and with no queue history episode Next navigates to Episode 2.
