package com.nourtube.app.update

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.nourtube.app.MainActivity
import com.nourtube.app.R

/**
 * Restarting NourTube once, by itself, after an in-app update actually installs (v1.14.0).
 *
 * The owner's ask: after an update the user should not have to find the app and open it again.
 *
 * ## What Android actually allows, measured rather than assumed
 *
 * A self-update kills our own process the moment the package is replaced, so nothing we schedule
 * *before* the install survives to do the relaunch. The only hook that runs afterwards is
 * `ACTION_MY_PACKAGE_REPLACED`, delivered explicitly to the replaced app (and therefore exempt from
 * Android 8's implicit-broadcast ban -- the generic `ACTION_PACKAGE_REPLACED` is **not**, which is
 * why only the `MY_` variant is registered in the manifest).
 *
 * **Whether that receiver may then start an Activity is genuinely version- and OEM-dependent.**
 * Android's older "restrictions on starting activities from the background" guidance lists
 * receiving `ACTION_MY_PACKAGE_REPLACED` among the exemptions; the current Background Activity
 * Launch page does not list it at all. Both were checked, they disagree, and no amount of reading
 * settles what a given Huawei/Samsung build will do. So this does **not** bet on it:
 *
 * 1. it **tries** the direct start -- free when allowed, silently refused when not; and
 * 2. it **always** posts a notification whose tap re-opens the app.
 *
 * A notification tap is the one path documented as exempt on every version ("the activity is
 * started from a `PendingIntent` sent by the system"), so the user is never stranded. That is the
 * "closest reliable behaviour" the brief asks for where a fully automatic relaunch is not
 * permitted, and [R.string.update_restart_note] says so on screen rather than promising something
 * Android may refuse.
 *
 * ## Why nothing here can loop
 *
 * [consumeArm] clears the stored arm **before** the relaunch is attempted, and only
 * [armRestart] -- called from the two in-app install paths -- ever sets it again. A redelivered
 * broadcast, a crash between clearing and launching, or a user who reinstalls the same APK by hand
 * therefore all end in "not armed", which is silence. See [shouldRestartAfterPackageReplaced] for
 * the rest of the decision and why each clause exists.
 */
object UpdateRestart {

    private const val PREFS = "nourtube_update_restart"
    private const val KEY_TARGET_VERSION = "armed_target_version_code"
    private const val KEY_ARMED_AT = "armed_at_millis"
    private const val RESTART_NOTIFICATION_ID = 4712

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Records that an install for [targetVersionCode] is being handed to the system installer, so
     * a later `ACTION_MY_PACKAGE_REPLACED` is recognised as *this* update rather than an unrelated
     * one.
     *
     * Called at the point the installer is actually launched. Arming before the user has confirmed
     * anything is deliberate and safe: an arm with no matching package replacement simply expires
     * (see [ARM_MAX_AGE_MS]), whereas arming *after* the install would be arming inside a process
     * that is about to be killed.
     *
     * `commit` rather than `apply`: the process can be killed by the package manager at any moment
     * from here on, and an arm that never reached disk is an update that never restarts.
     */
    @SuppressWarnings("ApplySharedPref")
    fun armRestart(context: Context, targetVersionCode: Long, nowMillis: Long = System.currentTimeMillis()) {
        if (targetVersionCode <= 0L) return
        prefs(context).edit()
            .putLong(KEY_TARGET_VERSION, targetVersionCode)
            .putLong(KEY_ARMED_AT, nowMillis)
            .commit()
    }

    /** The armed target version, or `0` when no in-app update is pending. */
    fun armedTargetVersionCode(context: Context): Long = prefs(context).getLong(KEY_TARGET_VERSION, 0L)

    /** When [armRestart] last ran, or `0`. */
    fun armedAtMillis(context: Context): Long = prefs(context).getLong(KEY_ARMED_AT, 0L)

    /**
     * Clears the arm and reports what it was, so a restart can happen **at most once** per update.
     *
     * Reads then deletes in one step; every caller must treat a returned pair as its only chance to
     * act on it.
     */
    @SuppressWarnings("ApplySharedPref")
    fun consumeArm(context: Context): Pair<Long, Long> {
        val store = prefs(context)
        val target = store.getLong(KEY_TARGET_VERSION, 0L)
        val at = store.getLong(KEY_ARMED_AT, 0L)
        store.edit().remove(KEY_TARGET_VERSION).remove(KEY_ARMED_AT).commit()
        return target to at
    }

    /**
     * Brings NourTube back up after its own update.
     *
     * `NEW_TASK or CLEAR_TASK` is the "safe startup state" the brief asks for: the restarted app
     * begins at Home on a clean task rather than restoring a back stack captured from the build
     * that has just been replaced.
     */
    fun relaunch(context: Context): Boolean = runCatching {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        context.startActivity(intent)
    }.isSuccess

    /**
     * The fallback that is allowed to start an Activity on every Android version: a notification
     * the user taps.
     *
     * Posted unconditionally, not only when [relaunch] fails -- `startActivity` from a background
     * receiver can be **refused silently**, returning normally while nothing opens, so "it did not
     * throw" is not evidence the app came back. The notification costs nothing when the direct
     * start did work (the app is already on screen, and tapping it is harmless), and is the only
     * thing standing between the user and a manually reopened app when it did not.
     */
    fun postRestartNotification(context: Context) {
        runCatching {
            createUpdatesNotificationChannel(context)
            val pending = PendingIntent.getActivity(
                context,
                RESTART_NOTIFICATION_ID,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, UPDATES_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(context.getString(R.string.update_restart_title))
                .setContentText(context.getString(R.string.update_restart_body))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            if (canNotify(context)) {
                NotificationManagerCompat.from(context).notify(RESTART_NOTIFICATION_ID, notification)
            }
        }
    }

    /**
     * Whether posting is permitted. On Android 13+ `POST_NOTIFICATIONS` is a runtime permission the
     * user may never have granted; `notify` would throw a `SecurityException` inside a receiver,
     * which is a crash rather than a missing notification.
     */
    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** Drops the restart notification once the app is running again, so it can't be tapped twice. */
    fun clearRestartNotification(context: Context) {
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(RESTART_NOTIFICATION_ID)
        }
    }
}

/**
 * Runs when Android has finished replacing NourTube with a newer NourTube.
 *
 * Deliberately thin: read the arm, decide with the pure rule, act. The interesting parts are
 * [shouldRestartAfterPackageReplaced] (why each refusal exists) and [UpdateRestart] (why the
 * relaunch is attempted *and* notified rather than one or the other).
 */
class PackageReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val appContext = context.applicationContext

        // Consumed FIRST: see UpdateRestart's "why nothing here can loop".
        val (target, armedAt) = UpdateRestart.consumeArm(appContext)
        val installed = runCatching { installedVersionCode(appContext) }.getOrDefault(0L)
        if (!shouldRestartAfterPackageReplaced(
                armedTargetVersionCode = target,
                installedVersionCode = installed,
                armedAtMillis = armedAt,
                nowMillis = System.currentTimeMillis(),
            )
        ) {
            return
        }

        UpdateRestart.relaunch(appContext)
        UpdateRestart.postRestartNotification(appContext)
    }
}
