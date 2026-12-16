package com.nourtube.app.iptv

import com.nourtube.app.core.common.NetworkFailureKind

/**
 * The IPTV portal seam. Phase 1 has one implementation ([XtreamIptvSource]); Phase 4 adds M3U and
 * Stalker implementations behind this same interface without touching the ViewModel or UI.
 */
interface IptvSource {
    suspend fun login(): Boolean

    /**
     * Why the most recent call failed, or `null` when it succeeded or the protocol can't tell.
     *
     * Every method here degrades to `null`/empty on failure, which suits the call sites but throws
     * away the reason. That became a real problem when the owner reported "IPTV not working during
     * VPN" (2026-08-21): nothing in the app could tell a portal refusing the tunnel's datacenter
     * address apart from a wrong password, so the UI said "check the server URL, username and
     * password" for a failure that had nothing to do with any of them.
     *
     * Defaulted to `null` so [M3uIptvSource] and every test fake are untouched.
     */
    fun lastFailure(): NetworkFailureKind? = null

    /**
     * The portal's account info (username + expiry) from its login endpoint, or null when the
     * protocol has no such concept (M3U) or the fetch/parse fails. Default implementation returns
     * null so protocol impls and test fakes only opt in when they genuinely have the data.
     */
    suspend fun accountInfo(): IptvAccountInfo? = null

    /**
     * Movie-detail metadata (Xtream `get_vod_info`), or null when the protocol has no such endpoint
     * (M3U) or the fetch fails. Default so fakes/impls opt in only when they have real data.
     */
    suspend fun vodInfo(vodId: String): IptvContentDetails? = null

    /**
     * Short EPG for one live channel (Xtream `get_short_epg`), or empty when the protocol has no
     * EPG (M3U) or the fetch fails. Default so fakes/impls opt in only when they have real data.
     */
    suspend fun shortEpg(streamId: String): List<IptvEpgProgram> = emptyList()
    suspend fun liveCategories(): List<IptvCategory>
    suspend fun liveStreams(categoryId: String?): List<IptvChannel>
    fun liveStreamUrl(channel: IptvChannel): String
    suspend fun vodCategories(): List<IptvCategory>
    suspend fun vodStreams(categoryId: String?): List<IptvMovie>
    suspend fun seriesCategories(): List<IptvCategory>
    suspend fun seriesList(categoryId: String?): List<IptvSeries>
    suspend fun seriesInfo(seriesId: String): IptvSeriesInfo
    fun movieUrl(movie: IptvMovie): String
    fun episodeUrl(episode: IptvEpisode): String

    /**
     * Playable URL for the player's nav-arg triple (kind live|movie|series, id, ext), or null to
     * let the player fall back to the Xtream URL builders. The sample source overrides this: its
     * credentials are synthetic, so the Xtream builders would produce URLs at a portal that does
     * not exist ("Couldn't play ..." on every sample item, emulator report Dec 3 2026).
     */
    fun playUrl(kind: String, id: String, ext: String): String? = null
}

/** Builds an [IptvSource] for a set of credentials. Injected into the ViewModel so tests can fake it. */
interface IptvSourceFactory {
    fun create(credentials: IptvCredentials): IptvSource
}
