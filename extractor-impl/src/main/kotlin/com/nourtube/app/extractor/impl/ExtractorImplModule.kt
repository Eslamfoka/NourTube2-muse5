package com.nourtube.app.extractor.impl

import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.extractor.api.StreamResolver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ExtractorImplModule {

    @Binds
    @Singleton
    abstract fun bindContentSource(impl: NewPipeContentSource): ContentSource

    @Binds
    @Singleton
    abstract fun bindStreamResolver(impl: NewPipeStreamResolver): StreamResolver

    @Binds
    abstract fun bindYoutubeDownloadProbe(impl: NewPipeYoutubeDownloadProbe): com.nourtube.app.extractor.api.YoutubeDownloadProbe
}
