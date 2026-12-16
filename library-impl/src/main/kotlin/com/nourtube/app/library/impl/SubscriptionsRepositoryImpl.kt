package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_SUBSCRIPTIONS = stringPreferencesKey("subscriptions_json")

/**
 * The manual channel ordering (v1.11.8), a JSON array of channelIds. Deliberately a *separate* key
 * from [KEY_SUBSCRIPTIONS] rather than a field on [StoredSubscribedChannel]: every existing writer
 * of a channel record (Takeout import, seeder, subscribe) then needs no change, and a reorder is
 * one small write instead of a rewrite of every channel.
 */
internal val KEY_CHANNEL_ORDER = stringPreferencesKey("subscription_order_json")

/** Corrupt/unparseable JSON must never crash the app -- it decodes to "no custom order" instead. */
internal fun decodeChannelOrder(raw: String?): List<String> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<String>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Serializable
internal data class StoredSubscribedChannel(
    val channelId: String,
    val name: String,
    val avatarUrl: String,
    val subscribedAtMillis: Long,
)

internal fun StoredSubscribedChannel.toSubscribedChannel(): SubscribedChannel =
    SubscribedChannel(channelId, name, avatarUrl, subscribedAtMillis)

internal fun SubscribedChannel.toStoredSubscribedChannel(): StoredSubscribedChannel =
    StoredSubscribedChannel(channelId, name, avatarUrl, subscribedAtMillis)

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodeSubscriptions(raw: String?): List<StoredSubscribedChannel> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<StoredSubscribedChannel>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Singleton
class SubscriptionsRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : SubscriptionsRepository {

    /**
     * v1.11.8: the emitted order is now the user's manual ordering where one exists, falling back
     * to newest-subscribed-first per channel that it doesn't cover -- see [orderSubscriptions],
     * which owns every reconciliation rule between the two independently-written keys.
     */
    override val subscriptions: Flow<List<SubscribedChannel>> = dataStore.data.map { prefs ->
        orderSubscriptions(
            channels = decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS]).map { it.toSubscribedChannel() },
            order = decodeChannelOrder(prefs[KEY_CHANNEL_ORDER]),
        )
    }

    override val channelOrder: Flow<List<String>> = dataStore.data.map { prefs ->
        decodeChannelOrder(prefs[KEY_CHANNEL_ORDER])
    }

    override suspend fun setChannelOrder(channelIds: List<String>) {
        dataStore.edit { prefs ->
            prefs[KEY_CHANNEL_ORDER] = libraryJson.encodeToString(channelIds.distinct())
        }
    }

    override suspend fun subscribe(channel: SubscribedChannel) {
        dataStore.edit { prefs ->
            val withoutExisting = decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS])
                .filterNot { it.channelId == channel.channelId }
            val updated = listOf(channel.toStoredSubscribedChannel()) + withoutExisting
            prefs[KEY_SUBSCRIPTIONS] = libraryJson.encodeToString(updated)
        }
    }

    /**
     * Batch version of [subscribe] -- a single `dataStore.edit` call (one write, one downstream
     * [subscriptions] emission) no matter how many channels are in [channels], instead of N
     * separate O(n) re-encodes/emissions. This is what [subscriptions]' reactive collectors
     * (e.g. `SubscriptionsViewModel`'s combined-feed refresh) need for a bulk import to avoid
     * re-fetching every subscribed channel's content once per imported row.
     *
     * [channels] is deduped by `channelId` first, keeping the *last* occurrence -- the same
     * outcome N sequential [subscribe] calls with a repeated id would leave behind, since each
     * call fully overwrites the previous entry for that id. The deduped batch is then written in
     * *input order* at the front of storage, ahead of any pre-existing subscriptions not present
     * in the batch (which are otherwise left untouched). Note that storage order does not, by
     * itself, determine [subscriptions]' emitted order -- that Flow always
     * `sortedByDescending { it.subscribedAtMillis }` regardless of storage order -- so this only
     * matters as a documented tie-break for equal `subscribedAtMillis` values; callers that want
     * "row order preserved" (like a Takeout import numbering each row `nowMillis - index`)
     * already get that from distinct `subscribedAtMillis` values, not from storage order.
     *
     * A no-op for an empty [channels] list: no `dataStore.edit` call, so no write and no
     * emission.
     */
    override suspend fun subscribeAll(channels: List<SubscribedChannel>) {
        if (channels.isEmpty()) return

        val deduped = LinkedHashMap<String, StoredSubscribedChannel>()
        channels.forEach { deduped[it.channelId] = it.toStoredSubscribedChannel() }

        dataStore.edit { prefs ->
            val withoutBatch = decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS])
                .filterNot { it.channelId in deduped.keys }
            val updated = deduped.values.toList() + withoutBatch
            prefs[KEY_SUBSCRIPTIONS] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun unsubscribe(channelId: String) {
        dataStore.edit { prefs ->
            val updated = decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS]).filterNot { it.channelId == channelId }
            prefs[KEY_SUBSCRIPTIONS] = libraryJson.encodeToString(updated)
        }
    }

    override fun isSubscribed(channelId: String): Flow<Boolean> = dataStore.data.map { prefs ->
        decodeSubscriptions(prefs[KEY_SUBSCRIPTIONS]).any { it.channelId == channelId }
    }
}
