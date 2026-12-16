package com.nourtube.app.iptv

import javax.inject.Inject
import javax.inject.Singleton

/**
 * [IptvSource] over a raw M3U playlist URL (P4's tractable half). Live-only: an M3U playlist has no
 * native VOD/Series split, so those seam methods return empty rather than guessing at a shape --
 * many real-world M3U providers mix on-demand entries into the same flat list, but there's no
 * standard way to tell them apart from live channels, so this doesn't attempt it.
 *
 * [liveStreamUrl] is a direct passthrough of [IptvChannel.streamId], which [parseM3uPlaylist] sets to
 * the entry's own URL (see its KDoc for why).
 *
 * NOT yet reachable from the login UI/credential flow: [IptvCredentials] is shaped for
 * username+password portals, and M3U "login" is just a URL, so wiring this in needs its own
 * portal-type decision in the login screen -- a UI-flow change this backend-only pass didn't want to
 * force. [M3uIptvSourceFactory] below treats [IptvCredentials.serverUrl] as the playlist URL so it's
 * ready to plug in once that decision is made.
 */
class M3uIptvSource(
    private val playlistUrl: String,
    private val api: M3uApi,
) : IptvSource {

    // The parsed playlist rarely changes mid-session, and re-fetching+re-parsing on every list/category
    // call would be wasteful and could refetch a large playlist repeatedly -- cache it after first load.
    private var cachedChannels: List<IptvChannel>? = null

    private suspend fun channels(): List<IptvChannel> {
        cachedChannels?.let { return it }
        val parsed = api.fetchPlaylist(playlistUrl)?.let(::parseM3uPlaylist) ?: emptyList()
        cachedChannels = parsed
        return parsed
    }

    override suspend fun login(): Boolean = channels().isNotEmpty()
    override suspend fun liveCategories(): List<IptvCategory> = m3uCategories(channels())
    override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
        channels().filter { categoryId == null || it.categoryId == categoryId }
    override fun liveStreamUrl(channel: IptvChannel): String = channel.streamId

    override suspend fun vodCategories(): List<IptvCategory> = emptyList()
    override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
    override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
    override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
    override suspend fun seriesInfo(seriesId: String): IptvSeriesInfo = IptvSeriesInfo(emptyList(), emptyMap())
    override fun movieUrl(movie: IptvMovie): String = ""
    override fun episodeUrl(episode: IptvEpisode): String = ""
}

/**
 * Builds an [M3uIptvSource], treating [IptvCredentials.serverUrl] as the raw playlist URL
 * (username/password are unused -- M3U has none). Not bound to the [IptvSourceFactory] Hilt seam
 * (that would require a portal-type selector to pick between this and [XtreamIptvSourceFactory],
 * which is out of scope here); a plain injectable helper, ready for whoever wires that UI later.
 */
@Singleton
class M3uIptvSourceFactory @Inject constructor(
    private val api: M3uApi,
) {
    fun create(credentials: IptvCredentials): IptvSource = M3uIptvSource(credentials.serverUrl, api)
}
