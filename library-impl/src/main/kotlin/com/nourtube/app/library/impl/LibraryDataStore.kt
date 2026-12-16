package com.nourtube.app.library.impl

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

/**
 * Qualifies the [DataStore] backing all `:library-impl` repositories. A qualifier is required
 * because `:vip-impl` also provides its own unqualified `DataStore<Preferences>` singleton, and
 * both modules are wired into `:app`'s single Hilt graph -- an unqualified binding here would
 * collide with vip-impl's and fail the app's Dagger component build.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class LibraryDataStore

@Module
@InstallIn(SingletonComponent::class)
object LibraryDataStoreModule {

    @Provides
    @Singleton
    @LibraryDataStore
    fun provideLibraryDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("library") },
        )
}
