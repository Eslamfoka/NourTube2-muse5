package com.nourtube.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import de.blinkt.openvpn.core.ICSOpenVPNApplication
import de.blinkt.openvpn.core.OpenVPNService
import javax.inject.Inject

/**
 * [Configuration.Provider] wires WorkManager to build its [androidx.work.ListenableWorker]s
 * (e.g. `DownloadWorker` in `:feature-downloads`) through Hilt's [HiltWorkerFactory], so
 * `@HiltWorker`-annotated Workers can receive constructor-injected dependencies the same way
 * `@HiltViewModel`s do.
 *
 * WorkManager's default `androidx.startup` auto-initializer must be removed from the manifest
 * (see `AndroidManifest.xml`) for this to take effect: the default initializer runs as part of
 * app-startup `ContentProvider.onCreate()`, which executes before this `Application`'s Hilt field
 * injection has happened, so it would otherwise call `WorkManager.initialize()` with a default
 * `Configuration` (no custom worker factory) before `workManagerConfiguration` below is ever
 * consulted. With the default initializer removed, WorkManager instead lazily initializes itself
 * from this `Configuration.Provider` the first time `WorkManager.getInstance(context)` is called
 * (i.e. well after `onCreate()`, when a download is actually enqueued).
 */
@HiltAndroidApp
class NourTubeApplication : ICSOpenVPNApplication(), Configuration.Provider {

    /**
     * Which Activity ics-openvpn's notifications should open. **This is not optional.**
     *
     * `OpenVPNService.onStartCommand` → `showNotification` → `getGraphPendingIntent` reaches back
     * into the host app's `Application` as an [ICSOpenVPNApplication] to ask which screen its
     * notification should point at. NourTube's Application used to extend plain [Application], so
     * that reference was null and the service died building its very first notification —
     * `NullPointerException … ICSOpenVPNApplication.getMainClass()` — which killed the whole app the
     * instant a VPN server was tapped (0.20.0/0.20.1, reported on Android 12 / HONOR VNE-N41).
     *
     * Extending the library's Application class is the fix; it costs nothing, since everything else
     * NourTube's Application does still runs in [onCreate] after `super`.
     */
    override fun getMainClass(): Class<*> = MainActivity::class.java

    /**
     * The app language applies to the APPLICATION context too, not only to `MainActivity`.
     *
     * Notifications, WorkManager workers and anything a `ViewModel` resolves through
     * `@ApplicationContext` all read their strings from here. Without this, an Arabic app still
     * showed English media notifications, English Live TV alerts and English update notices,
     * because those never touch the Activity. See [AppLocale].
     */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var playQueuePersistence: PlayQueuePersistence

    @Inject lateinit var appSettingsStore: AppSettingsStore

    @Inject lateinit var defaultSubscriptionsSeeder: DefaultSubscriptionsSeeder

    @Inject lateinit var dashboardReporter: com.nourtube.app.dashboard.DashboardReporter

    @Inject lateinit var queueAdvanceTrigger: QueueAdvanceTrigger

    @Inject lateinit var externalMediaRehydrator: ExternalMediaRehydrator

    @Inject lateinit var phoneMediaStore: com.nourtube.app.phonemedia.PhoneMediaStore

    @Inject lateinit var kidsQueueGuard: com.nourtube.app.kids.KidsQueueGuard

    @Inject lateinit var networkChangeInvalidator: com.nourtube.app.network.NetworkChangeInvalidator

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        // First thing, before anything can crash: the app is sideloaded with no adb and no crash
        // service, so without this a crash leaves nothing behind but "the app closed".
        CrashReporter.install(this)
        // v1.14.0: if the app is running, the post-update "tap to reopen" notification has done its
        // job (or was never needed because the automatic relaunch worked). Clearing it here rather
        // than relying on setAutoCancel covers the case the direct relaunch DID succeed, where
        // nobody ever taps it and it would otherwise sit in the shade.
        com.nourtube.app.update.UpdateRestart.clearRestartNotification(this)
        initOpenVpn()
        // Give a brand-new install the bundled starter subscriptions, so Home and Subscriptions
        // aren't empty before the user has subscribed to anything. Off the main thread, once ever,
        // and only when there are no subscriptions at all — an upgrade is never touched.
        defaultSubscriptionsSeeder.seedIfNeeded()
        // Shared build only: report this install's presence for the owner's dashboard. No-op in the
        // owner's own build (the reporter gates on the flavour). Fire-and-forget off the main thread.
        dashboardReporter.onLaunch()
        // v1.16.0: phone files played or queued earlier go back into the external-video registry
        // BEFORE the queue is restored, so a queued phone file still resolves after a restart.
        phoneMediaStore.rehydrate()
        // Round 15: bring back the play queue saved by the previous run, then keep mirroring it.
        playQueuePersistence.start()
        // v1.11.4: listen for "video finished" / notification-⏭ here rather than from the Compose
        // shell, so the queue keeps advancing after Android has destroyed the Activity out from
        // under still-running background playback. Two coroutine subscriptions; builds nothing.
        queueAdvanceTrigger.start()
        // v1.11.14: put saved TikTok/Facebook/Instagram links back into the external-video
        // registry HERE, at app start. Doing it only from LinksViewModel.init meant the
        // registry was empty after every process death unless the user opened Links & Shared,
        // so those links downloaded (persisted URL) but would not play (registry lookup).
        externalMediaRehydrator.start()
        // v1.14.0: keep the play queue inside YouTube Kids Mode. Started here, at process scope,
        // for the same reason queueAdvanceTrigger is: the queue outlives any Activity, so a guard
        // scoped to a screen would stop applying the moment that screen went away -- while the
        // queue kept playing.
        kidsQueueGuard.start()
        // v1.15.0: watch for the default network changing -- which is what enabling or disabling a
        // device-level VPN is -- and drop cached YouTube stream URLs when it does. Those URLs are
        // signed against the exit address that fetched them, so a cached entry from before the
        // tunnel came up cannot play after it. Registers one callback; changes no routing.
        networkChangeInvalidator.start()
        // Round 25: register the new-videos notification channel and (re)apply the periodic check
        // from the persisted toggle. PERF (0.19.2): done OFF the main thread — applyNewVideosSchedule
        // calls WorkManager.getInstance(), which eagerly initializes WorkManager (opens its Room DB
        // on disk). Doing that in onCreate on the main thread added measurable cold-start jank (the
        // manifest deliberately removed WorkManager's default startup initializer so it stays lazy;
        // this brought the cost back). The schedule is idempotent (ExistingPeriodicWorkPolicy.KEEP),
        // so applying it a beat later on a background thread is equivalent and keeps startup snappy.
        val notificationsEnabled = appSettingsStore.newVideoNotifications.value
        val iptvAlertsEnabled = appSettingsStore.iptvAlerts.value
        Thread {
            // Background priority: none of this is urgent, and at default priority it competes with
            // the UI thread for CPU during the one moment the user is watching a blank screen.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            com.nourtube.app.notify.createNewVideosNotificationChannel(this)
            com.nourtube.app.notify.applyNewVideosSchedule(this, notificationsEnabled)
            // R27 Live TV alerts — same off-thread treatment and for the same reason: applying a
            // schedule initialises WorkManager, which opens its database.
            com.nourtube.app.iptv.alerts.createIptvAlertChannels(this)
            com.nourtube.app.iptv.alerts.applyIptvAlertSchedule(this, iptvAlertsEnabled)
            // Owner's build only (no-op in Shared): poll the shared-app dashboard for new users /
            // trending channels and notify.
            com.nourtube.app.dashboard.applyDashboardSchedule(this)
            // v1.11.8: the weekly maintenance cycle -- trims the 48h feed cache, warms the feed,
            // and compacts the watched list (reporting anything it removed). Off-thread with the
            // rest for the same WorkManager-initialisation reason.
            com.nourtube.app.maintenance.applyFeedMaintenanceSchedule(this)
            // v1.9.5 (owner request): tell the user a new version is out the same way a new video
            // is announced, instead of only finding out on next launch via RemoteUpdateGate.
            com.nourtube.app.update.createUpdatesNotificationChannel(this)
            com.nourtube.app.update.applyUpdateCheckSchedule(this)
            // v1.9.6: goals for followed teams. The scout is cheap — it exits immediately unless a
            // followed match is actually in play (and does nothing at all without a live-score key).
            com.nourtube.app.football.createGoalsNotificationChannel(this)
            com.nourtube.app.football.applyGoalAlertSchedule(this, enabled = true)
        }.start()
    }

    /**
     * The three notification channels `OpenVPNService` posts its foreground/status notifications on
     * — without them, `startForeground` crashes on Android O+.
     *
     * Kept even though this class now extends [ICSOpenVPNApplication] (whose own `onCreate` creates
     * them): `createNotificationChannel` is idempotent, and creating them here means they exist
     * whether or not a future version of the library still does it. Connection status is read
     * in-process via `VpnStatus`'s static listeners (see `IcsOpenVpnEngine`), so the library's
     * cross-process status listener isn't needed. Wrapped so a change in the library can never break
     * app startup.
     */
    private fun initOpenVpn() {
        runCatching {
            // ics-openvpn buffers its log through a disk-backed cache that must be initialised
            // before anything logs; without it the connection log stays empty, which is exactly the
            // evidence needed to see why a tunnel won't come up. ICSOpenVPNApplication's own
            // onCreate does this, but doing it here too costs nothing and doesn't depend on the
            // library keeping that behaviour.
            de.blinkt.openvpn.core.VpnStatus.initLogCache(cacheDir)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager = getSystemService(NotificationManager::class.java)
                notificationManager.createNotificationChannel(
                    NotificationChannel(OpenVPNService.NOTIFICATION_CHANNEL_BG_ID, "VPN (background)", NotificationManager.IMPORTANCE_MIN),
                )
                notificationManager.createNotificationChannel(
                    NotificationChannel(OpenVPNService.NOTIFICATION_CHANNEL_NEWSTATUS_ID, "VPN status", NotificationManager.IMPORTANCE_LOW),
                )
                notificationManager.createNotificationChannel(
                    NotificationChannel(OpenVPNService.NOTIFICATION_CHANNEL_USERREQ_ID, "VPN action needed", NotificationManager.IMPORTANCE_HIGH),
                )
            }
        }
    }
}
