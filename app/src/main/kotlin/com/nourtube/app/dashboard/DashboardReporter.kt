package com.nourtube.app.dashboard

import com.nourtube.app.BuildAudience
import android.content.Context
import com.nourtube.app.iptv.IptvProfileNameStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reports this install's presence and its anonymous channel interest to Firestore — **only from the
 * Shared build.**
 *
 * The owner's own (`personal`) build only *reads* the dashboard; it must never file itself as one of
 * the users being counted. The gate is [BuildAudience.isOwnerBuild], so every build the owner hands
 * out reports — Shared and Plus alike. (It used to key off `BundledIptvAccount.isPreconfigured`,
 * which was the same thing back when only Shared was given away; Plus is handed out *without* a
 * bundled account, and under the old test would have silently stopped reporting.) In the personal
 * build every method here is a no-op.
 *
 * Everything it writes is anonymous by construction: the install doc carries a chosen display name
 * and timestamps but nothing about what's watched; channel popularity is written to shared counter
 * documents that carry no install id, so the two can't be joined (see [DashboardCollections]).
 */
@Singleton
class DashboardReporter @Inject constructor(
    @ApplicationContext context: Context,
    private val client: FirestoreClient,
    private val nameStore: IptvProfileNameStore,
) {
    private val prefs = context.getSharedPreferences("dashboard_reporter", Context.MODE_PRIVATE)
    // App-lifetime; every report is fire-and-forget so it never delays what the user is doing.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True in every build the owner hands out; the whole reporter is inert in their own copy. */
    val reportsUsage: Boolean = !BuildAudience.isOwnerBuild

    /** Fire-and-forget presence report, for `Application.onCreate`. */
    fun onLaunch() {
        if (!reportsUsage) return
        scope.launch { runCatching { reportPresence() } }
    }

    /** Fire-and-forget channel-interest report, for the moment a channel is favourited. */
    fun onChannelFavorited(channelStreamId: String, channelName: String) {
        if (!reportsUsage) return
        scope.launch { runCatching { reportChannelInterest(channelStreamId, channelName) } }
    }

    /** A random, per-install id generated once and kept locally — never a device or account id. */
    private fun installId(): String =
        prefs.getString(KEY_INSTALL_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_INSTALL_ID, it).apply()
        }

    /**
     * Record that this install exists and is active now (its `lastSeenMs`), plus the chosen name.
     * Called on launch. `firstSeenMs` is pinned the first time so the dashboard can show how long
     * ago someone joined.
     */
    suspend fun reportPresence() {
        if (!reportsUsage) return
        val now = System.currentTimeMillis()
        val firstSeen = if (prefs.contains(KEY_FIRST_SEEN)) {
            prefs.getLong(KEY_FIRST_SEEN, now)
        } else {
            prefs.edit().putLong(KEY_FIRST_SEEN, now).apply()
            now
        }
        // Chosen name if the person set one; otherwise fall back to the phone model so the dashboard
        // shows something identifiable ("Samsung SM-A536") instead of a blank "(no name)".
        val chosen = runCatching { nameStore.displayName.first() }.getOrNull().orEmpty()
        val name = chosen.ifBlank { deviceLabel() }
        client.setDocument(
            collection = DashboardCollections.INSTALLS,
            docId = installId(),
            fields = mapOf("name" to name, "firstSeenMs" to firstSeen, "lastSeenMs" to now),
        )
    }

    /**
     * Count that this device engages with [channelName] — once per channel, ever.
     *
     * De-duplicated locally so re-favouriting or reinstalling doesn't inflate a channel's count: the
     * metric is "how many distinct devices like this channel", which is what makes it a real "should
     * I bundle this?" signal. Only bumps the shared, identity-free counter — nothing here ties the
     * channel to this install.
     */
    suspend fun reportChannelInterest(channelStreamId: String, channelName: String) {
        if (!reportsUsage || channelStreamId.isBlank()) return
        val guardKey = KEY_CHANNEL_PREFIX + channelStreamId
        if (prefs.getBoolean(guardKey, false)) return
        val ok = client.incrementCounter(
            collection = DashboardCollections.CHANNEL_COUNTS,
            docId = sanitizeDocId(channelStreamId),
            name = channelName.ifBlank { channelStreamId },
        )
        if (ok) prefs.edit().putBoolean(guardKey, true).apply()
    }

    private companion object {
        const val KEY_INSTALL_ID = "install_id"
        const val KEY_FIRST_SEEN = "first_seen_ms"
        const val KEY_CHANNEL_PREFIX = "reported_channel_"
    }
}

/** Firestore doc ids can't contain `/` and have a length cap; keep it id-safe. Pure. */
/** A human-readable phone label, e.g. "Samsung SM-A536" — used when no name was chosen. */
private fun deviceLabel(): String {
    val maker = android.os.Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
    val model = android.os.Build.MODEL.orEmpty()
    return listOf(maker, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Unknown phone" }
}

internal fun sanitizeDocId(raw: String): String =
    raw.replace(Regex("""[/\\.#\[\]* ]"""), "_").take(200).ifBlank { "unknown" }
