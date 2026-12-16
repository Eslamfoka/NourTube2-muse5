# NourTube "GreenTuber-style" Overhaul — Design (Feature Round 4)

Date: 2026-07-07. Personal-use app (explicitly confirmed by owner; not distributed).
User brief: 6 screenshots of GreenTuber VIP (a NewPipe-derived YouTube frontend) showing the
target look/behavior. User is asleep; autonomous execution explicitly authorized — the normal
brainstorming question/approval gates were waived by direct user instruction ("do all auto
without any response or asking me any question").

## Goals (from user's message + screenshots)

1. Top app bar on every main screen: "NourTube VIP" wordmark + notifications bell + search + account avatar.
2. First-launch onboarding that asks the user to sign in with their Google account.
3. Bottom nav: **Home | Music | Subscriptions | Library** (GreenTuber-style).
   - Home: videos relevant to the user (subscription uploads + trending categories), rich cards.
   - Music: music-focused feed.
   - Subscriptions: subscribed channels + their latest videos.
   - Library: Recent videos row, History, Watch Later, Liked Videos, Downloads, Playlists.
4. Per-video options menu (long-press/3-dot), like GreenTuber's: background play, popup play,
   add to playlist, download, enqueue, add to Watch Later, do not recommend, not interested.
5. Keep/extend premium features: full/partial download, screenshot — plus **screen recording**.
6. New launcher icon: red, video-player motif, "N + Y" letters monogram.

## Hard constraints discovered (drive the design)

- **NewPipeExtractor has no login.** It is anonymous scraping by design; it cannot authenticate
  a Google account, so *real* YouTube subscriptions/history/recommendations are unreachable.
  GreenTuber-class apps (NewPipe forks) solve this exactly one way: **local, on-device**
  subscriptions/history/playlists. We do the same.
- **Real Google OAuth (Credential Manager / GIS) needs a Google Cloud OAuth client** provisioned
  by the owner (SHA-1, console setup) — impossible autonomously overnight. Instead, onboarding
  uses **`AccountManager.newChooseAccountIntent`** (the system Google account picker; no
  permission needed) to let the user pick their real Google account. We store the picked email +
  display initial as the app profile (shown as the avatar chip, GreenTuber-style "E" circle).
  A "Skip" path stores a local guest profile. This is honest: it personalizes the app identity;
  it does not (cannot) pull server-side YouTube data.
- No device/emulator in this environment: end-to-end behavior verified by the owner installing
  the APK; we verify compile + unit tests.

## Approaches considered

- **Persistence**: Room vs JSON-in-DataStore. → **DataStore + kotlinx.serialization JSON** (one
  file per store), matching vip-impl's existing DataStore precedent, no new compiler plugins, and
  personal-use data volumes are small (history capped at 500 entries). Room rejected: adds
  KSP/schema overhead with no payoff at this scale.
- **Sign-in**: real OAuth (impossible without console setup) vs system account picker vs manual
  text profile. → **System account picker** with manual/skip fallback.
- **Popup player**: WindowManager overlay + Media3 `PlayerView` vs omit. → **Stretch task** at
  the very end; everything else must land first. If not built, the menu item is hidden (never a
  dead button).
- **Notifications bell**: WorkManager background polling + system notifications vs in-app
  "new uploads from your subscriptions" screen with an unseen-dot. → **In-app screen** first
  (deterministic, testable); background polling is out of scope this round.

## Architecture

New modules (following the repo's api/impl convention):
- **`:library-api`** — interfaces + models: `UserProfile`, `SubscribedChannel`, `HistoryEntry`,
  `PlaylistSummary`/`Playlist`, and repositories: `ProfileRepository`, `SubscriptionsRepository`,
  `WatchHistoryRepository`, `WatchLaterRepository`, `LikedVideosRepository`,
  `PlaylistsRepository`, `HiddenContentRepository` (not-interested videos + do-not-recommend
  channels). All expose `Flow` state + suspend mutators.
- **`:library-impl`** — DataStore(Preferences)-backed implementations, one JSON-serialized list
  per store via kotlinx-serialization; Hilt bindings. History capped at 500, newest-first.

Model/extractor extensions:
- `Video` gains `channelId: String?`, `channelAvatarUrl: String?`, `viewCount: Long?`,
  `uploadedText: String?` (all defaulted so existing call sites compile).
- `ContentSource` gains `fetchMusic(): AppResult<List<Video>>` (music kiosk) and
  `fetchChannelVideos(channelId: String): AppResult<Pair<Channel, List<Video>>>`
  (NewPipe `ChannelInfo` + uploads tab). Implemented in `NewPipeContentSource`; pure mapping
  helpers unit-tested, network paths untested (repo precedent).

UI (app + feature modules):
- **`core-ui`**: `NourTubeTopBar` composable — "Nour" (red) + "Tube" (onSurface) + gold "VIP"
  badge; bell icon (unseen-dot state), search icon, circular avatar chip with profile initial.
  Used by every top-level tab screen.
- **Bottom nav** (app): Home, Music, Subscriptions, Library. Downloads moves inside Library
  (GreenTuber layout); VIP settings/paywall reachable from the account sheet. All existing
  routes (player, paywall, settings, downloads) stay.
- **Onboarding** (app): first-launch full-screen "Sign in to NourTube" (DataStore flag) —
  Google-account picker button, manual name entry, Skip. Writes `UserProfile`.
- **Home** (feature-browse): rich cards (large 16:9 thumbnail, duration badge, channel line,
  views/age when known), sections: "From your subscriptions" (up to N recent uploads across
  subscribed channels) then trending categories; filters out hidden videos/channels; 3-dot +
  long-press → options sheet.
- **Music** (feature-browse — it already owns ContentSource-backed feeds): music kiosk feed, same cards.
- **Subscriptions**: subscribed-channel avatar row + combined latest-uploads feed;
  channel screen (avatar, name, subscribe/unsubscribe, uploads list).
- **Notifications screen**: latest uploads from subscriptions since last-seen timestamp;
  opening it clears the bell dot.
- **Search screen**: text field + results list (ContentSource.search already exists — UI is new).
- **Library**: Recent (horizontal history row), then History / Watch Later / Liked / Downloads /
  Playlists entries with detail screens (video lists; playlist create/rename/delete/add/remove).
- **Options bottom sheet** (shared, core-ui or app): Play, Start playing in the background
  (opens player, playback continues in background via existing Media3 service + VIP gate),
  Add to playlist (picker + create-new), Download (existing bridge, VIP gate), Add to Watch
  Later, Like, Not interested (hide video), Don't recommend channel (hide channel), Subscribe /
  Unsubscribe channel. Popup play + Enqueue only if the stretch task lands.
- **Player screen additions**: records watch history on load; Like + Watch Later + Subscribe
  actions; existing screenshot/clip/download kept; new **Record screen** button →
  MediaProjection consent → foreground service (`mediaProjection` type) + `MediaRecorder`
  → MediaStore Movies/NourTube, gated behind new `Feature.SCREEN_RECORD` (added to VIP
  catalog/paywall copy).
- **Launcher icon**: adaptive icon vector — red (#CC1B1B-family) background, white play
  triangle, "NY" monogram; round + legacy densities via adaptive XML only.

Watch history recording: PlayerScreen (or its ViewModel entry point) writes a `HistoryEntry`
(video snapshot + epoch millis) via `WatchHistoryRepository` on first load of each videoId.

## Error handling

Repo conventions continue: repositories return Flow + suspend, extractor returns `AppResult`,
every user-facing failure degrades to a snackbar/empty-state, never a crash. Account picker
cancellation → stay on onboarding. MediaProjection consent denied → snackbar. All new Java
interop from NewPipe treated as nullable (Round-3 lesson).

## Testing

Unit tests per repo precedent: repository logic (caps, dedupe, ordering, hidden filtering),
pure mappers/formatters, ViewModel state (Turbine where flows). Network paths and
Compose UI untested (no device) — owner verifies on-device.

## Execution order (subagent-driven; keeps app releasable at every commit)

1. T1 core-model + extractor extensions ∥ T2 library-api/impl ∥ T3 launcher icon (parallel).
2. T4 core-ui top bar + options-sheet scaffolding.
3. T5 nav restructure + onboarding + search screen.
4. T6 Home redesign; T7 Music; T8 Subscriptions + channel + notifications; T9 Library suite.
5. T10 options-sheet actions wiring everywhere; T11 player history/like/subscribe + screen record.
6. T12 final review + build + APK. Stretch (only if all green): popup player, enqueue.

Out of scope this round: real YouTube account data (impossible), background upload polling,
comments, live streams, DASH >720p.
