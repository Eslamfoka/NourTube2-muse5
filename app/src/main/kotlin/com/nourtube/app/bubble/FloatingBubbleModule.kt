package com.nourtube.app.bubble

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.nourtube.app.feature.downloads.ytdlp.FloatingBubbleControl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FloatingBubbleControlImpl @Inject constructor(
    @ApplicationContext private val context: Context,
) : FloatingBubbleControl {
    override fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    override fun start() {
        ContextCompat.startForegroundService(context, Intent(context, FloatingBubbleService::class.java))
    }

    override fun stop() {
        context.stopService(Intent(context, FloatingBubbleService::class.java))
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FloatingBubbleModule {
    @Binds
    @Singleton
    abstract fun bindFloatingBubbleControl(impl: FloatingBubbleControlImpl): FloatingBubbleControl
}
