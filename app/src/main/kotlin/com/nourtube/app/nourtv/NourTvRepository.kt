package com.nourtube.app.nourtv

import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.M3uApi
import com.nourtube.app.iptv.parseM3uPlaylist
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One curated Nour TV section: a free public iptv-org playlist. [name] doubles as the icon/tint
 * key ([com.nourtube.app.iptv.categoryVisual] keyword matching), so names are chosen to hit the
 * existing EN/AR keyword rules (e.g. "Islamic & Quran" → mosque icon, "Egypt" → globe).
 */
data class NourTvSection(val id: String, val name: String, val playlistUrl: String)

/**
 * Round 16 "Nour TV": free, open live TV — NO accounts, NO subscription, NO Xtream login
 * (the Yacine TV model, studied from its APK, but honestly open: content comes from the
 * community-maintained iptv-org playlists instead of a private token-gated backend).
 *
 * Each section is one iptv-org category/country/language playlist, fetched with the existing
 * [M3uApi] + [parseM3uPlaylist] machinery and cached in-memory for the session; pull-to-refresh
 * forces a refetch. Streams are free public broadcasts — some channels can be geo-blocked or
 * down at any time (the honest cost of free), which the player's existing error+Retry handles.
 */
@Singleton
class NourTvRepository @Inject constructor(
    private val api: M3uApi,
) {

    // Keyed by playlist URL (not section id) so a user's custom playlist caches the same way the
    // built-in sections do, and two sections sharing a URL share one fetch.
    private val cache = mutableMapOf<String, List<IptvChannel>>()
    private val mutex = Mutex()

    val builtInSections: List<NourTvSection> = NOUR_TV_SECTIONS

    /**
     * The playlist's channels (cached after first load). Channels keep their playlist `group-title`
     * as [IptvChannel.categoryId]; [IptvChannel.streamId] IS the stream URL (M3U convention — see
     * [parseM3uPlaylist]).
     */
    suspend fun channels(playlistUrl: String, force: Boolean = false): List<IptvChannel> {
        mutex.withLock {
            if (!force) cache[playlistUrl]?.let { return it }
        }
        val fetched = api.fetchPlaylist(playlistUrl)?.let(::parseM3uPlaylist).orEmpty()
            // A playlist can list the same stream URL under several groups — one row each is enough.
            .distinctBy { it.streamId }
        mutex.withLock {
            // A failed refresh keeps the last good list rather than blanking the screen.
            if (fetched.isNotEmpty() || cache[playlistUrl] == null) cache[playlistUrl] = fetched
            return cache[playlistUrl].orEmpty()
        }
    }
}

private const val IPTV_ORG = "https://iptv-org.github.io/iptv"

/**
 * The curated section wall. Country lists first (most relevant to the owner), then the big
 * cross-country category lists. All free/public; iptv-org prunes dead links continuously.
 */
val NOUR_TV_SECTIONS: List<NourTvSection> = listOf(
    NourTvSection("eg", "Egypt مصر", "$IPTV_ORG/countries/eg.m3u"),
    NourTvSection("sa", "Saudi السعودية", "$IPTV_ORG/countries/sa.m3u"),
    NourTvSection("ae", "Arab Emirates الإمارات", "$IPTV_ORG/countries/ae.m3u"),
    NourTvSection("ara", "Arabic بالعربية", "$IPTV_ORG/languages/ara.m3u"),
    NourTvSection("sports", "Sports رياضة", "$IPTV_ORG/categories/sports.m3u"),
    NourTvSection("news", "News أخبار", "$IPTV_ORG/categories/news.m3u"),
    NourTvSection("movies", "Movies أفلام", "$IPTV_ORG/categories/movies.m3u"),
    NourTvSection("series", "Series مسلسلات", "$IPTV_ORG/categories/series.m3u"),
    NourTvSection("kids", "Kids أطفال", "$IPTV_ORG/categories/kids.m3u"),
    NourTvSection("music", "Music أغاني", "$IPTV_ORG/categories/music.m3u"),
    NourTvSection("islamic", "Islamic & Quran قرآن", "$IPTV_ORG/categories/religious.m3u"),
    NourTvSection("docs", "Documentary وثائق", "$IPTV_ORG/categories/documentary.m3u"),
    NourTvSection("entertainment", "Entertainment منوعات", "$IPTV_ORG/categories/entertainment.m3u"),
    NourTvSection("general", "General TV قنوات عامة", "$IPTV_ORG/categories/general.m3u"),
)
