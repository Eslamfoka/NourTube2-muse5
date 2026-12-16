package com.nourtube.app.player

/**
 * Videos at or under this length may be marked watched on absolute time alone. Above it, only the
 * fraction counts -- which is what stops a two-hour film being called "watched" two minutes in.
 */
const val SHORT_VIDEO_MAX_MS = 10 * 60_000L

/** The absolute time that marks a short video watched, whichever comes first with the fraction. */
const val SHORT_VIDEO_ABSOLUTE_MS = 2 * 60_000L

/** The proportion of any video that counts as meaningfully watched. */
const val WATCHED_FRACTION = 0.60

/**
 * Whether [positionMs] into a [durationMs] video counts as **meaningfully watched** (v1.11.8) --
 * the point at which a video leaves the 48-hour subscriptions feed and moves to Library ▸ Watched.
 *
 * Two branches, because one threshold cannot serve both a 30-second reel and a two-hour film:
 *
 * - **60% of anything.** A 30-second short is watched at 18s; a film at 1h12m.
 * - **Or two minutes, but only for videos of ten minutes or less.** A five-minute video is watched
 *   at 2:00 (40%) because two minutes of a five-minute video is a real watch.
 *
 * The length gate is the correction the owner asked for directly: an unconditional two-minute rule
 * marked a two-hour movie watched after two minutes, which is plainly wrong.
 *
 * **This is not the same question as "finished".** `WatchPositionStore` keeps its own 95% rule for
 * clearing a resume position, and the two are deliberately independent: a film 60% through is
 * watched *and* still resumable, and both are true at once. Marking a video watched must never
 * clear where the viewer had got to.
 *
 * Opening a video and leaving immediately leaves [positionMs] at or near zero, so it does not
 * count -- the explicit requirement, and why a zero or negative position returns `false` outright
 * rather than dividing.
 *
 * A [durationMs] of zero or less means the duration is not known yet (the player reports
 * `C.TIME_UNSET` before it prepares), which cannot be judged -- so it is not watched.
 */
fun isMeaningfullyWatched(positionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0L || positionMs <= 0L) return false
    if (positionMs.toDouble() / durationMs.toDouble() >= WATCHED_FRACTION) return true
    return durationMs <= SHORT_VIDEO_MAX_MS && positionMs >= SHORT_VIDEO_ABSOLUTE_MS
}
