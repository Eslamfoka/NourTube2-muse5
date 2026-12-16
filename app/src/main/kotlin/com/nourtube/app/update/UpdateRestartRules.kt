package com.nourtube.app.update

/**
 * The decision behind "restart the app once, after an update that actually installed" (v1.14.0).
 *
 * ## Why this is a rule rather than a line of code in a receiver
 *
 * Every requirement here is a way of *not* restarting: not after a cancelled install, not after a
 * failed one, not twice, not for an update that never landed, not for a flag left over from days
 * ago. That is a decision with five ways to be wrong, so it is pure, defaulted and unit-tested
 * rather than spread across a `BroadcastReceiver` that no test can stand up.
 *
 * ## What guarantees what
 *
 * The single most important property is not in this file: **`ACTION_MY_PACKAGE_REPLACED` is only
 * broadcast when the package really was replaced.** A cancelled install, a failed install, a
 * corrupt APK and a user who never taps "Install" all produce no broadcast at all. So
 * "don't relaunch if the installation failed or was cancelled" is satisfied *by construction* --
 * there is nothing to suppress, because nothing fires. This rule then filters what remains:
 *
 * - **armed** -- the restart only ever follows an update *this app* started. A sideload, an `adb
 *   install`, or a store update leaves [armedTargetVersionCode] at zero and is ignored, because the
 *   user did not ask this app to relaunch itself.
 * - **actually newer** -- [installedVersionCode] must have reached [armedTargetVersionCode]. If the
 *   replacement was a *downgrade* or a re-install of the same build, the update the user was
 *   promised did not happen and we do not pretend otherwise.
 * - **recent** -- an arm older than [ARM_MAX_AGE_MS] is stale. Without this, arming an update in
 *   January and installing that APK by hand in March would relaunch the app out of nowhere.
 *
 * The "only once" half is not a rule but a write ordering, and it lives at the call site: the arm
 * is **cleared before the relaunch is attempted**, so even a redelivered broadcast, a crash mid-
 * launch, or two receivers racing can produce at most one restart. Clearing afterwards would make
 * a crash between the two into an infinite restart loop -- the exact failure this ordering exists
 * to make impossible.
 */

/**
 * How long an arm stays valid: 24 hours.
 *
 * Long enough to cover the realistic gap between "download finished, installer opened" and the user
 * actually confirming (they may background the app, lose the screen, come back later), and short
 * enough that a forgotten arm cannot surprise anyone a week later.
 */
const val ARM_MAX_AGE_MS = 24L * 60L * 60L * 1000L

/**
 * Whether an `ACTION_MY_PACKAGE_REPLACED` should restart the app.
 *
 * [armedTargetVersionCode] is `0` when nothing armed the restart -- see the file doc for why that
 * is the common case and must stay silent.
 *
 * A [nowMillis] *earlier* than [armedAtMillis] (a clock moved backwards, or a restore onto a device
 * set behind) counts as **not stale**. That matches `shouldRefreshFeed`'s existing treatment of
 * clock skew in this codebase and errs the harmless way: the worst case is one restart the user
 * already asked for, where the alternative is silently swallowing it.
 */
fun shouldRestartAfterPackageReplaced(
    armedTargetVersionCode: Long,
    installedVersionCode: Long,
    armedAtMillis: Long,
    nowMillis: Long,
    maxAgeMs: Long = ARM_MAX_AGE_MS,
): Boolean {
    if (armedTargetVersionCode <= 0L) return false      // never armed -- not our update
    if (armedAtMillis <= 0L) return false               // armed with no timestamp: treat as absent
    if (installedVersionCode < armedTargetVersionCode) return false // the update did not actually land
    if (nowMillis < armedAtMillis) return true          // clock skew -- see the KDoc
    return nowMillis - armedAtMillis <= maxAgeMs
}
