package com.nourtube.app.startup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class StartupPrefsDataStore

@Module
@InstallIn(SingletonComponent::class)
object StartupMessageModule {

    @Provides
    @Singleton
    @StartupPrefsDataStore
    fun provideStartupPrefsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("startup_prefs") },
        )

    @Provides
    fun provideStartupMessagePolicy(): StartupMessagePolicy = CURRENT_STARTUP_POLICY
}
