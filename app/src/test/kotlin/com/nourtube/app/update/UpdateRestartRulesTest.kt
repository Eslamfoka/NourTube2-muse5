package com.nourtube.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [shouldRestartAfterPackageReplaced] — the "restart once, only after an update that really
 * installed" decision.
 *
 * Each test is one of the ways the feature could misfire. The scenarios the brief lists as
 * "installation cancelled" and "installation failed" are covered by [notArmed] plus the fact that
 * `ACTION_MY_PACKAGE_REPLACED` is not broadcast at all in those cases — there is no state to
 * distinguish, which is exactly why that broadcast was chosen over a `PackageInstaller` callback.
 */
class UpdateRestartRulesTest {

    private val armedAt = 1_000_000L

    @Test
    fun `restarts after an armed update that actually installed`() {
        assertTrue(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 83,
                armedAtMillis = armedAt,
                nowMillis = armedAt + 30_000,
            ),
        )
    }

    /** A sideload, an `adb install`, or any replacement this app did not start. */
    @Test
    fun notArmed() {
        assertFalse(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 0,
                installedVersionCode = 83,
                armedAtMillis = 0,
                nowMillis = armedAt,
            ),
        )
    }

    /**
     * The package was replaced, but with something older than the update we armed — so the update
     * the user was promised did not happen. Restarting here would report success for a downgrade.
     */
    @Test
    fun `does not restart when the installed build is older than the armed target`() {
        assertFalse(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 82,
                armedAtMillis = armedAt,
                nowMillis = armedAt + 1_000,
            ),
        )
    }

    /** A newer build than we armed is still the update landing — e.g. two releases in quick succession. */
    @Test
    fun `restarts when the installed build is newer than the armed target`() {
        assertTrue(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 84,
                armedAtMillis = armedAt,
                nowMillis = armedAt + 1_000,
            ),
        )
    }

    /** An arm from days ago must not relaunch the app out of nowhere when that APK is finally run. */
    @Test
    fun `does not restart on a stale arm`() {
        assertFalse(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 83,
                armedAtMillis = armedAt,
                nowMillis = armedAt + ARM_MAX_AGE_MS + 1,
            ),
        )
    }

    @Test
    fun `restarts exactly at the age limit`() {
        assertTrue(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 83,
                armedAtMillis = armedAt,
                nowMillis = armedAt + ARM_MAX_AGE_MS,
            ),
        )
    }

    /** An armed version with no timestamp is treated as absent rather than as infinitely fresh. */
    @Test
    fun `does not restart when the arm has no timestamp`() {
        assertFalse(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 83,
                armedAtMillis = 0,
                nowMillis = armedAt,
            ),
        )
    }

    /** A clock moved backwards must not silently swallow a restart the user asked for. */
    @Test
    fun `clock skew counts as fresh`() {
        assertTrue(
            shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = 83,
                installedVersionCode = 83,
                armedAtMillis = armedAt,
                nowMillis = armedAt - 60_000,
            ),
        )
    }

    /**
     * The loop guard, stated as a test rather than left to the receiver's write ordering: once the
     * arm has been consumed the same broadcast arriving again decides "no".
     */
    @Test
    fun `a consumed arm cannot restart a second time`() {
        val first = shouldRestartAfterPackageReplaced(83, 83, armedAt, armedAt + 1_000)
        // consumeArm() has cleared both values by the time any redelivery is evaluated.
        val second = shouldRestartAfterPackageReplaced(0, 83, 0, armedAt + 2_000)
        assertTrue(first)
        assertFalse(second)
    }
}
