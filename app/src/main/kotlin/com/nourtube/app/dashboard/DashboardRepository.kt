package com.nourtube.app.dashboard

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads the owner dashboard: fetches the three collections and aggregates them client-side into a
 * [DashboardSnapshot]. There is no server doing the aggregation — [buildDashboardSnapshot] (pure,
 * tested) does it here from the raw documents.
 *
 * Used by both the dashboard screen (on open) and the background poll ([DashboardWorker]).
 */
@Singleton
class DashboardRepository @Inject constructor(
    private val client: FirestoreClient,
    private val auth: FirebaseAuthClient,
) {
    suspend fun loadSnapshot(nowMs: Long = System.currentTimeMillis()): DashboardSnapshot {
        // Sign in as the owner so the reads carry the token the tightened rules require. A null token
        // (no credential / sign-in failed) means the reads come back denied and the screen shows its
        // error state — which is the correct outcome for "not the owner", not a silent empty grid.
        val token = auth.signIn()
        val installs = client.listCollection(DashboardCollections.INSTALLS, token)
        val channels = client.listCollection(DashboardCollections.CHANNEL_COUNTS, token)
        val topics = client.listCollection(DashboardCollections.TOPIC_COUNTS, token)
        val feedback = client.listCollection(FEEDBACK_COLLECTION, token)
        return buildDashboardSnapshot(installs, channels, topics, nowMs, feedback)
    }
}
