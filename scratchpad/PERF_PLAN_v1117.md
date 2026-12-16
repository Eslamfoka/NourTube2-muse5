# v1.11.7 — playback start latency ("the app feels very heavy")

Owner, 2026-08-11: *"i feel the app very heavy whan i click on vido take many sec to open and if
video finish and the queue next take also time"*.

**Do not start editing until v1.11.6 is committed and published** — `ship4.sh` runs `git add -A`, so
any edit landing mid-pipeline is swept into that commit or, worse, into some APKs and not others.

## What was ruled OUT by reading the code (don't re-investigate)

| Suspect | Verdict |
|---|---|
| Duplicate extraction per open | **Already fixed.** `StreamInfoCache` de-duplicates the resolver's and the details panel's calls via `inFlight` + `getOrPut`. One open = one request. |
| No caching | **Already there.** 120s TTL, LRU of 12, successes only. |
| Extraction on the main thread | **No.** `resolveStream`/`resolveOptions` both `withContext(Dispatchers.IO)`. |
| Mini-player → full player reload | **Already fixed** (Round 6 A3): `PlayerViewModel.init` checks reattach *before* `resolveOptions`. |

## Root cause of symptom 2 (queue advance is slow) — CONFIRMED, and fixable

`QueueAutoAdvancer.tryPlay` (`app/.../QueueAutoAdvancer.kt:159`) calls
`streamResolver.resolveStream(candidate.id)` **at the instant the previous video ends**. That is a
full YouTube extraction — HTTP fetch of the watch page plus running YouTube's obfuscated `nsig`
descrambling JS through Rhino, which on Android is forced into *interpreted* mode (no bytecode
generation on dex) and is the dominant cost. The user watches a finished video for the whole of it.

**Fix: warm `StreamInfoCache` before the current video ends, not after.**

Everything needed already exists:
- `QueueAdvanceTrigger` is `@Singleton`, app-scoped, started from `NourTubeApplication.onCreate`,
  and already holds `playerConnection`. It is the correct lifetime — the v1.11.4 lesson was that
  anything composition-scoped dies during background playback.
- `PlayerConnection` already exposes `currentPositionMs()`, `durationMs()`, `isPlaying`.
- `StreamInfoCache` TTL is 120s, so a lead of ~45-60s is comfortably inside it.

Shape:
1. `QueueAutoAdvancer.prefetchNext()` — picks the same first candidate `onPlaybackEnded` would
   (queued items first, then related when auto-queue is on) and calls the resolver purely to
   populate the cache. Must be idempotent per video id, and must never mutate the queue or touch
   watch history.
2. In `QueueAdvanceTrigger.start()`, a coroutine that while `isPlaying` polls every ~5s and fires
   `prefetchNext()` once when `durationMs() - currentPositionMs() <= PREFETCH_LEAD_MS`.
3. A guard so a live stream (duration 0 or unknown) never triggers it, and so it fires at most once
   per video id — repeated fetches are exactly the burst pattern that got the device IP throttled in
   v1.11.3.

**Testability:** extract the decision as a pure function
`shouldPrefetchNext(positionMs, durationMs, alreadyPrefetchedForId, currentId)` and unit-test it,
same pattern as `foregroundStartOutcome` / `iptvEndOfStreamOutcome`. A `MediaController` cannot be
stood up in a unit test.

## Symptom 1 (tapping a video takes seconds) — partly inherent, one real lever

The extraction cost above is paid on the *first* open too, and most of it is not removable: it is
YouTube's, not the app's. The one genuine lever is that NewPipe must download and parse the player
JS before it can descramble anything, and that cost is paid on the **first** video of each session.

Candidate: warm it during app start (a background, lowest-priority coroutine that resolves nothing
user-visible) so the first tap doesn't pay it. **Measure before building** — confirm with
`adb logcat -s NourTubeExtract` timings, or desktop `runExtractDiag`, that first-open really is
materially slower than second-open. If it is not, this lever is imaginary and should be dropped.

**Do not guess at this one.** v1.11.2's size round exists as the precedent: the owner believed the
app had bloated, measurement showed 440 bytes of growth across five features, and the real cost was
somewhere nobody had looked.

## Explicitly NOT claimed

The owner asked to "check all the code ... solve all". A full-codebase audit is a separate, large
piece of work already tracked in `PROGRESS.md` ("Full-app review is still outstanding", suggested
order `:player` → `:feature-downloads` → `:app` by package). This plan covers the two symptoms they
actually reported and nothing more.
