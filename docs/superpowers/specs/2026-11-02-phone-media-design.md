# Phone media in NourTube: "Open with" + Library › On this phone

Date: 2026-11-02 · Status: draft, awaiting owner approval

## Intent

The owner wants every video and audio file already on the phone (camera clips, WhatsApp/Telegram
media, downloaded songs, voice notes) to play in **NourTube's own player** with all its features.
The main reason is listening with the **screen locked**, which the phone's stock players handle
poorly. They also want to **queue** several files and play them back to back.

They want to get to a file two ways:

1. **From outside:** tap a file in Gallery / a file manager / WhatsApp / Telegram → "Open with" →
   NourTube.
2. **From inside:** a new **On this phone** entry in the **Library** tab that lists the phone's
   media.

## Goals

- **G1 Open with.** NourTube appears in the system chooser for video and audio files and opens the
  chosen file straight into the player.
- **G2 Library list.** Library gets a new row, *On this phone*, that opens a screen where:
  - media is grouped **by folder** (Camera, WhatsApp, Downloads, Telegram, … whatever folders hold
    media), each folder showing its file count;
  - inside a folder, files sort **newest first**;
  - a **search box** matches file names across all folders.
- **G3 Full player.** A phone file plays in the same player as everything else: background play
  with the screen off, lock-screen and notification controls, popup player, speed, seek, resume
  position, cast. Nothing in the player is turned off for local files except features that can't
  work without a network source.
- **G4 Queue.** From the list: tap = play now; long-press or ⋮ menu offers **Play next** and
  **Add to queue**. Each folder has **Play all** (and **Shuffle**, my call) at the top. Phone files
  share the existing app-wide queue, so they can be mixed with YouTube, TikTok and other items.
- **G5 Audio.** Audio files (mp3, m4a, aac, ogg, opus, wav, flac, amr voice notes) are listed and
  play in the same player, which shows its existing audio-only presentation. They are not routed to
  a separate music player.

## Non-goals

- No file management: NourTube never deletes, renames, moves or edits the user's files.
- No new music-library features (albums, artists, playlists by tag) beyond folder/newest/search.
- No change to how YouTube/IPTV playback works.
- Desktop app: out of scope.

## Anti-goals (would count as failure even if it "works")

- Playback stops when the screen locks, or lock-screen controls are missing for phone files.
- An "Open with" launch lands on the home screen instead of the player, or plays without the
  normal controls.
- A queued phone file silently fails after the app restarts (see **Risks › URI permission**).
- Any new English-only text. Every string goes into `strings.xml` **and** the Arabic file (see
  `docs/LOCALIZATION.md` and memory: strings were literals before; don't regress).
- A Play Protect warning comes back. The intent filters must stay plain `VIEW` filters on
  `MainActivity`. Don't add new sensitive permissions.

## Constraints and existing pieces to build on

- **The path already exists for WhatsApp statuses.** `LinksViewModel.loadWhatsAppStatus()`
  (`app/.../links/LinksViewModel.kt:311`) turns a `content://` URI into a `TikTokVideo`, calls
  `ExternalVideoRegistry.register(uri, name, uri)` and gets an `ext_` id. `NewPipeStreamResolver`
  short-circuits `ext_` ids to the registry, so the player, queue (`playQueue.add(item.toVideo())`),
  watched marks and resume positions all work unchanged. `mediaSourceFor()` already classifies
  `content://` / `file://` as `MediaSource.Local` ("On this device"). **Phone media must go through
  this same path. Don't build a second playback route.**
- **Persistence:** queue and external items are rehydrated at startup by
  `ExternalMediaRehydrator` / `ExternalMediaExpiry`. Local URIs carry no expiry, so they're already
  treated as permanent.
- **Permission:** `MANAGE_EXTERNAL_STORAGE` ("All files access") is already declared in the main
  manifest and requested by the WhatsApp feature (`WhatsAppMediaRepository.hasAllFilesAccess()` /
  `allFilesAccessIntent()`). The list reuses it. Without it, the screen shows an explanation and one
  **Grant access** button, the same pattern as WhatsApp statuses. "Open with" needs no permission,
  because the sending app grants the URI.
- **Listing source:** MediaStore (`MediaStore.Video` + `MediaStore.Audio`, grouped by
  `RELATIVE_PATH` / `BUCKET_DISPLAY_NAME`, sorted by `DATE_MODIFIED` desc). This gives stable
  `content://media/...` URIs, durations and thumbnails cheaply. My call: MediaStore over walking the
  filesystem. Note that WhatsApp's own folders under `Android/media` may not all be indexed. A
  hidden `.Statuses` folder stays the WhatsApp feature's job.
- **Navigation:** Library lives in `feature-library` (`LibraryScreen` callbacks wired in
  `NourTubeApp.kt:668`). Add an `onPhoneMediaClick` callback and a new route.
  `feature-library` must not depend on `app`. Put the screen and ViewModel where they can reach the
  registry and queue (in `app`, next to `links/`, is simplest).
- **Intent entry:** `MainActivity` already parses `ACTION_SEND` in `onCreate`/`onNewIntent`. Add
  `ACTION_VIEW` with `video/*` and `audio/*` (schemes `content` and `file`), plus `ACTION_SEND` for
  `video/*` / `audio/*` with `EXTRA_STREAM` (my call: covers "Share → NourTube" from the gallery
  too). The parsed URI goes through the same register → `openVideo(id)` path.
- **Builds:** the change goes in `main`, so it ships in personal, shared and plus. Release follows
  the usual rule: personal first, shared/plus only after owner approval (memory
  `nourtube-shared-personal-update-rule`). Bump versionCode.
- The working tree currently has uncommitted v1.15.6 work. Commit or confirm it before starting so
  this feature's commits stay separate.

## Risks the builder must handle

- **URI permission.** A URI received via "Open with" is usually a temporary grant that dies with the
  activity or process. If it's queued and the app restarts, it can't be read anymore. Mitigation, in
  order:
  1. try `takePersistableUriPermission` (works for SAF/document URIs);
  2. else, if All-files access is granted, map it to its MediaStore URI or real path;
  3. else keep it playable for this session only. If it later fails, show "file no longer
     available" instead of a generic playback error.
- **Engine compatibility.** Confirm the player engine (`PlaybackService` / `PlayerViewModel`) opens
  `content://` sources for both video and audio-only files, including formats like `.amr`/`.opus`.
  Respect the libVLC main-thread rule (`VlcWorkQueue`, memory `nourtube-vlc-main-thread`) if VLC is
  involved.
- **Large libraries.** Thousands of files: page or lazy-load the list, and load thumbnails lazily
  (Coil already renders a video's first frame from a `content://` URI).
- **Titles.** Use the display name without its extension. Audio files may use MediaStore
  `TITLE`/`ARTIST` when present (my call).

## Left to the builder

Exact UI layout (follow the existing Library/Links visual style), icons, folder-name prettifying,
the sort of the folder list itself (my suggestion: most recently changed folder first), test
strategy, and whether search is instant or debounced.

## Done means

Verified on the owner's real phone (HONOR, no Play Services):
- a video and an audio file opened via "Open with" from the gallery/file manager play in NourTube;
- with the screen locked, playback continues and lock-screen controls work;
- Library › On this phone shows folders → newest first; search finds a file by name;
- Play next / Add to queue / Play all build a queue that plays through while locked, mixed with a
  YouTube item;
- the queue survives an app restart for files picked from the in-app list;
- the Arabic UI shows Arabic everywhere on the new screens.
