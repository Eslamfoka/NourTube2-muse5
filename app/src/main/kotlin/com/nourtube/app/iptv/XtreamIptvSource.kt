package com.nourtube.app.iptv

import com.nourtube.app.core.common.NetworkFailureKind
import javax.inject.Inject
import javax.inject.Singleton

/** [IptvSource] over an Xtream Codes portal, wrapping [XtreamApi] and the pure helpers in IptvModels. */
class XtreamIptvSource(
    private val credentials: IptvCredentials,
    private val api: XtreamApi,
) : IptvSource {
    override suspend fun login(): Boolean = api.login(credentials)
    override fun lastFailure(): NetworkFailureKind? = api.lastFailure
    override suspend fun accountInfo(): IptvAccountInfo? = api.getAccountInfo(credentials)
    override suspend fun vodInfo(vodId: String): IptvContentDetails? = api.getVodInfo(credentials, vodId)
    override suspend fun shortEpg(streamId: String): List<IptvEpgProgram> = api.getShortEpg(credentials, streamId)
    override suspend fun liveCategories(): List<IptvCategory> = api.getLiveCategories(credentials)
    override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
        api.getLiveStreams(credentials, categoryId)
    override fun liveStreamUrl(channel: IptvChannel): String =
        xtreamLiveStreamUrl(credentials, channel.streamId)
    override suspend fun vodCategories(): List<IptvCategory> = api.getVodCategories(credentials)
    override suspend fun vodStreams(categoryId: String?): List<IptvMovie> =
        api.getVodStreams(credentials, categoryId)
    override suspend fun seriesCategories(): List<IptvCategory> = api.getSeriesCategories(credentials)
    override suspend fun seriesList(categoryId: String?): List<IptvSeries> =
        api.getSeriesList(credentials, categoryId)
    override suspend fun seriesInfo(seriesId: String): IptvSeriesInfo = api.getSeriesInfo(credentials, seriesId)
    override fun movieUrl(movie: IptvMovie): String =
        xtreamMovieUrl(credentials, movie.streamId, movie.containerExtension)
    override fun episodeUrl(episode: IptvEpisode): String =
        xtreamSeriesEpisodeUrl(credentials, episode.id, episode.containerExtension)
}

@Singleton
class XtreamIptvSourceFactory @Inject constructor(
    private val api: XtreamApi,
) : IptvSourceFactory {
    override fun create(credentials: IptvCredentials): IptvSource = XtreamIptvSource(credentials, api)
}
