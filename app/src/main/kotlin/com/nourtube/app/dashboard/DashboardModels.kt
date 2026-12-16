package com.nourtube.app.dashboard

/** Firestore collections. Identity and activity live in *separate* collections on purpose (below). */
object DashboardCollections {
    /** One doc per Shared install: chosen name + first/last seen. Identity, no activity. */
    const val INSTALLS = "installs"

    /**
     * One doc per channel: display name + a count of how many Shared devices subscribe to it.
     * **Anonymous** — a counter document holds no install id and no user name, so channel popularity
     * can never be joined back to a person. This is the whole reason channels are counted this way
     * (per-channel counters) rather than stored on each install doc: the owner asked for "what's
     * popular" without "who watches what", and separate collections with no shared key is what makes
     * that true rather than merely promised.
     */
    const val CHANNEL_COUNTS = "channel_counts"

    /** Same shape as [CHANNEL_COUNTS], for interest topics/categories. Also anonymous. */
    const val TOPIC_COUNTS = "topic_counts"
}

/** A person the owner handed the Shared build to, as the dashboard sees them. No activity attached. */
data class DashboardInstall(
    val installId: String,
    val name: String,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
)

/** A channel or topic and how many Shared devices engage with it. Anonymous — no identity. */
data class PopularityEntry(val name: String, val count: Long)

/** A problem report a user submitted (text + optional screenshot). Anonymous — no user identity. */
data class FeedbackEntry(
    val id: String,
    val text: String,
    val device: String,
    val build: String,
    val createdAtMs: Long,
    val imageBase64: String?,
)

/** Everything the personal build's Dashboard tab renders, aggregated client-side from Firestore. */
data class DashboardSnapshot(
    val installCount: Int,
    val activeUserCount: Int,
    val installs: List<DashboardInstall>,
    val topChannels: List<PopularityEntry>,
    val topTopics: List<PopularityEntry>,
    val feedback: List<FeedbackEntry> = emptyList(),
)

/** An install counts as "active" if it has phoned home within this window. */
const val ACTIVE_WINDOW_MS = 3L * 24 * 3600 * 1000 // 3 days

/**
 * Builds the dashboard view from the raw Firestore documents.
 *
 * Pure — takes already-decoded docs, does no I/O — so the whole aggregation (active-user cutoff,
 * ranking, field parsing tolerance) is unit-testable without a network. A document missing a field
 * degrades to a sensible default rather than being dropped, because a partially-written doc from an
 * interrupted report is normal, not exceptional.
 */
fun buildDashboardSnapshot(
    installDocs: List<FirestoreDoc>,
    channelDocs: List<FirestoreDoc>,
    topicDocs: List<FirestoreDoc>,
    nowMs: Long,
    feedbackDocs: List<FirestoreDoc> = emptyList(),
): DashboardSnapshot {
    val installs = installDocs.map { doc ->
        DashboardInstall(
            installId = doc.id,
            name = (doc.fields["name"] as? String).orEmpty(),
            firstSeenMs = (doc.fields["firstSeenMs"] as? Long) ?: 0L,
            lastSeenMs = (doc.fields["lastSeenMs"] as? Long) ?: 0L,
        )
    }.sortedByDescending { it.lastSeenMs }

    return DashboardSnapshot(
        installCount = installs.size,
        activeUserCount = installs.count { nowMs - it.lastSeenMs < ACTIVE_WINDOW_MS },
        installs = installs,
        topChannels = rankPopularity(channelDocs),
        topTopics = rankPopularity(topicDocs),
        feedback = feedbackDocs.map { doc ->
            FeedbackEntry(
                id = doc.id,
                text = (doc.fields["text"] as? String).orEmpty(),
                device = (doc.fields["device"] as? String).orEmpty(),
                build = (doc.fields["build"] as? String).orEmpty(),
                createdAtMs = (doc.fields["createdAtMs"] as? Long) ?: 0L,
                imageBase64 = doc.fields["imageBase64"] as? String,
            )
        }.sortedByDescending { it.createdAtMs },
    )
}

/** Counter docs → entries ranked by count, highest first, dropping the empties. Pure. */
internal fun rankPopularity(docs: List<FirestoreDoc>): List<PopularityEntry> =
    docs.mapNotNull { doc ->
        val count = (doc.fields["count"] as? Long) ?: return@mapNotNull null
        if (count <= 0) return@mapNotNull null
        PopularityEntry(name = (doc.fields["name"] as? String)?.ifBlank { doc.id } ?: doc.id, count = count)
    }.sortedByDescending { it.count }

/**
 * A channel/topic is "trending" — worth a notification and worth the owner considering bundling —
 * once at least this many distinct Shared devices engage with it. Small, because the user base is
 * small; the point is a signal, not statistical significance.
 */
const val TRENDING_THRESHOLD = 3L

/** Entries that have newly crossed [TRENDING_THRESHOLD] since [previouslyNotified]. Pure. */
fun newlyTrending(
    current: List<PopularityEntry>,
    previouslyNotified: Set<String>,
): List<PopularityEntry> =
    current.filter { it.count >= TRENDING_THRESHOLD && it.name !in previouslyNotified }
