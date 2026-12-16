package com.nourtube.app.notify

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the "already alerted" state for [NewVideoNotificationWorker] so the same new upload is
 * never surfaced twice, plus a one-time seed flag so enabling the feature only alerts on videos
 * uploaded AFTER it was turned on (the current backlog is adopted as "seen" without a flood).
 *
 * Backed by SharedPreferences (like [com.nourtube.app.AppSettingsStore]) — tiny, synchronous, no
 * schema. Notified ids are stored as an insertion-ordered, newline-joined list capped at
 * [MAX_REMEMBERED]; since the worker only ever considers uploads from the last 24h, dropping the
 * oldest ids far beyond that window can never cause one to resurface.
 */
@Singleton
class NewVideoNotifierStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** False until the first worker run has adopted the enable-time backlog as "seen". */
    var hasSeeded: Boolean
        get() = prefs.getBoolean(KEY_SEEDED, false)
        set(value) = prefs.edit().putBoolean(KEY_SEEDED, value).apply()

    fun notifiedIds(): Set<String> =
        prefs.getString(KEY_IDS, "").orEmpty().split("\n").filter { it.isNotBlank() }.toSet()

    /** Appends [ids] to the remembered set (insertion-ordered), capped at the newest [MAX_REMEMBERED]. */
    fun markNotified(ids: List<String>) {
        if (ids.isEmpty()) return
        val existing = prefs.getString(KEY_IDS, "").orEmpty().split("\n").filter { it.isNotBlank() }
        val merged = (existing + ids).distinct().takeLast(MAX_REMEMBERED)
        prefs.edit().putString(KEY_IDS, merged.joinToString("\n")).apply()
    }

    private companion object {
        const val PREFS = "nourtube_new_video_notifier"
        const val KEY_SEEDED = "has_seeded"
        const val KEY_IDS = "notified_ids"
        const val MAX_REMEMBERED = 500
    }
}
