package com.nourtube.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nourtube.app.feature.browse.TakeoutSubscriptionsParser
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

/** The bundled starter list, in the same format [SubscriptionsScreen]'s Export produces. */
const val DEFAULT_SUBSCRIPTIONS_ASSET = "default_subscriptions.json"

private val KEY_SEEDED = booleanPreferencesKey("default_subscriptions_seeded")

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SeederDataStore

/**
 * Gives a brand-new install a starting set of subscriptions, so the Home and Subscriptions tabs have
 * something in them before the user has subscribed to anything.
 *
 * **How the list gets there.** The owner curates it on their own phone, exports it
 * (Subscriptions ▸ Export — [com.nourtube.app.feature.browse.encodeSubscriptionsExport]), and that
 * file is dropped in as `app/src/main/assets/default_subscriptions.json`. Same format in both
 * directions, so there is no separate schema to keep in sync and the file can be re-exported and
 * replaced at any time.
 *
 * **It runs at most once, and never fights the user.** Two guards, both necessary:
 *
 * - a persisted flag, so unsubscribing from a seeded channel doesn't see it reappear next launch;
 * - a check that the user has no subscriptions at all, so an *upgrade* over an existing install
 *   never injects channels into a library the owner has already curated. Only a genuinely empty
 *   install gets seeded.
 *
 * A missing or unparseable asset is not an error — it just means this build ships without a starter
 * list, which is the normal state until the owner supplies one.
 */
@Singleton
class DefaultSubscriptionsSeeder @Inject constructor(
    @ApplicationContext private val context: Context,
    @SeederDataStore private val dataStore: DataStore<Preferences>,
    private val subscriptionsRepository: SubscriptionsRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fire-and-forget from `Application.onCreate`; never blocks startup. */
    fun seedIfNeeded() {
        scope.launch { runCatching { seed() } }
    }

    private suspend fun seed() {
        if (dataStore.data.first()[KEY_SEEDED] == true) return
        // Mark first: a crash midway through must not leave this retrying on every launch.
        dataStore.edit { it[KEY_SEEDED] = true }

        if (subscriptionsRepository.subscriptions.first().isNotEmpty()) return

        val json = runCatching {
            context.assets.open(DEFAULT_SUBSCRIPTIONS_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return

        val parsed = TakeoutSubscriptionsParser.parse(json)
        if (parsed.isEmpty()) return

        val now = System.currentTimeMillis()
        subscriptionsRepository.subscribeAll(
            // Descending offsets keep the file's order in a list that sorts newest-subscribed-first,
            // matching how the importer treats a picked file.
            parsed.mapIndexed { index, subscription ->
                SubscribedChannel(
                    channelId = subscription.channelId,
                    name = subscription.name,
                    avatarUrl = "",
                    subscribedAtMillis = now - index,
                )
            },
        )
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DefaultSubscriptionsModule {

    @Provides
    @Singleton
    @SeederDataStore
    fun provideSeederDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("default_subscriptions") },
        )
}
