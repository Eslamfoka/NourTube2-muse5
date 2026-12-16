package com.nourtube.app.links

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.PlayQueue
import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.iptv.IptvDownloadManager
import com.nourtube.app.iptv.InMemoryIptvDownloadManager
import com.nourtube.app.library.api.WatchedVideosRepository
import com.nourtube.app.resolver.ResolveFailure
import com.nourtube.app.resolver.ResolveOutcome
import com.nourtube.app.resolver.ResolverEngine
import com.nourtube.app.resolver.resolveFailureMessage
import com.nourtube.app.tiktok.TikTokImportedStore
import com.nourtube.app.tiktok.TikTokVideo
import com.nourtube.app.whatsapp.WhatsAppMediaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import dagger.hilt.android.qualifiers.ApplicationContext

/** One row in the Links & Shared list. */
data class SharedMediaRow(
    val item: TikTokVideo,
    val source: MediaSource,
    val isWatched: Boolean,
    val isNew: Boolean,
    /** Set while a download for this row is in flight, so a second tap can say so instead of duplicating. */
    val isDownloading: Boolean = false,
)

/** Outcome of a paste/share, for the screen's snackbar. */
sealed interface LinkImportResult {
    data class Imported(val title: String) : LinkImportResult
    data class Failed(val message: String) : LinkImportResult
}

/**
 * Backs the **Links & Shared** section (v1.11.8): TikTok, Facebook, Instagram, X and other public
 * links the user pasted or shared into NourTube, plus local WhatsApp Status media.
 *
 * Reuses rather than rebuilds, deliberately and throughout:
 *
 * - resolving a link is [ResolverEngine], unchanged;
 * - the saved list is [TikTokImportedStore], which already persisted exactly this;
 * - playing goes through [ExternalVideoRegistry] to the shared player route -- no player here;
 * - downloading is [IptvDownloadManager], which already does full and partial downloads with
 *   progress;
 * - queueing is [PlayQueue], the same queue YouTube uses, so a mixed queue needs no new type;
 * - watched state is [WatchedVideosRepository], the same one the subscriptions feed reads.
 */
@HiltViewModel
class LinksViewModel @Inject constructor(
    // The Application context, wrapped in the user's chosen language by AppLocale: this ViewModel
    // produces sentences the user reads, and has no other way to reach a translated one.
    @ApplicationContext private val context: android.content.Context,
    private val importedStore: TikTokImportedStore,
    private val resolver: ResolverEngine,
    private val registry: ExternalVideoRegistry,
    private val watchedVideosRepository: WatchedVideosRepository,
    private val playQueue: PlayQueue,
    private val whatsAppMediaRepository: WhatsAppMediaRepository,
    private val appSettingsStore: com.nourtube.app.AppSettingsStore,
    private val networkStatus: com.nourtube.app.datasaver.NetworkStatus,
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
) : ViewModel() {

    private val _rows = MutableStateFlow<List<SharedMediaRow>>(emptyList())
    val rows: StateFlow<List<SharedMediaRow>> = _rows.asStateFlow()

    private val _isResolving = MutableStateFlow(false)
    val isResolving: StateFlow<Boolean> = _isResolving.asStateFlow()

    private val _importResult = MutableStateFlow<LinkImportResult?>(null)
    val importResult: StateFlow<LinkImportResult?> = _importResult.asStateFlow()

    private val _autoPlayId = MutableStateFlow<String?>(null)

    /**
     * Set to a player id when a freshly resolved link should open and start playing immediately
     * (v1.11.12). The screen consumes it once and calls [autoPlayConsumed], so rotating the device
     * or coming back to the list does not re-open the player.
     */
    val autoPlayId: StateFlow<String?> = _autoPlayId.asStateFlow()

    fun autoPlayConsumed() {
        _autoPlayId.value = null
    }

    private val _statusMedia = MutableStateFlow<List<SharedMediaRow>>(emptyList())

    /** Local WhatsApp Status media, only from folders the user has granted access to. */
    val statusMedia: StateFlow<List<SharedMediaRow>> = _statusMedia.asStateFlow()

    /** Ids with a download in flight, so a repeat tap reports rather than duplicates. */
    private val downloadingIds = MutableStateFlow<Set<String>>(emptySet())

    init {
        viewModelScope.launch {
            combine(
                importedStore.imported,
                watchedVideosRepository.watchedIds,
                downloadingIds,
            ) { imported, watchedIds, downloading ->
                val now = System.currentTimeMillis()
                imported.map { item ->
                    val id = item.externalId()
                    SharedMediaRow(
                        item = item,
                        source = mediaSourceFor(item.webUrl),
                        isWatched = id in watchedIds,
                        // "New" here means recently imported rather than recently uploaded -- an
                        // external site rarely tells us when something was posted, and the useful
                        // question for a saved link is "have I got round to this yet".
                        isNew = item.importedAtMillis > 0L && now - item.importedAtMillis < NEW_WINDOW_MS,
                        isDownloading = id in downloading,
                    )
                }
            }.collect { rows ->
                _rows.value = rows
                // Keep the registry able to resolve every saved link, so tapping one after a
                // restart plays instead of failing. Cheap: an in-memory map write per row.
                registry.rehydrate(rows.map { Triple(it.item.webUrl, it.item.playUrl, it.item.description) })
            }
        }
    }

    /**
     * Resolves a pasted or shared link and saves it to the list.
     *
     * A no-op while one is already running, matching how `SubscriptionsViewModel.importFromTakeout`
     * and `PlayerViewModel.downloadSegment` guard their own long operations -- two resolves racing
     * would both write [importResult] and `StateFlow` conflation would drop one of the messages.
     */
    fun resolveLink(url: String) {
        val trimmed = url.trim()
        if (trimmed.isBlank() || _isResolving.value) return
        _isResolving.value = true

        viewModelScope.launch {
            try {
                // v1.11.9: the outcome carries WHY, so the message is the resolver's diagnosis
                // rather than a fixed guess. This is the fix for public Facebook videos being
                // reported as private -- see ResolveOutcome's KDoc.
                val outcome = runCatching { resolver.resolveDetailed(trimmed) }.getOrElse {
                    ResolveOutcome.Failed(ResolveFailure.Temporary, it.javaClass.simpleName)
                }
                val resolved = when (outcome) {
                    is ResolveOutcome.Resolved -> outcome.video
                    is ResolveOutcome.Failed -> {
                        _importResult.value = LinkImportResult.Failed(
                            resolveFailureMessage(outcome.reason, mediaSourceFor(trimmed).label),
                        )
                        return@launch
                    }
                }
                val stamped = resolved.copy(
                    sourceUrl = resolved.sourceUrl ?: trimmed,
                    importedAtMillis = System.currentTimeMillis(),
                )
                val playerId = registry.register(stamped.playUrl, stamped.description, stamped.webUrl)
                // The store dedupes by id, so re-adding a link the user already has moves it to the
                // front rather than duplicating it.
                importedStore.add(stamped)
                _importResult.value = LinkImportResult.Imported(
                    stamped.description.ifBlank { mediaSourceFor(stamped.webUrl).label + " video" },
                )
                // v1.11.12: a shared link now OPENS AND PLAYS straight away, at the owner's request
                // ("when I share this, [it] open[s] as I watch"). It is still saved to the list, so
                // nothing is lost and the history of what was shared is intact -- the difference is
                // that the user no longer has to find and tap the row they just created.
                _autoPlayId.value = playerId
            } finally {
                _isResolving.value = false
            }
        }
    }

    fun importResultShown() {
        _importResult.value = null
    }

    /**
     * Registers [item] and returns the id to open in the **shared** player route.
     *
     * Re-registers on every open rather than trusting the saved URL: media URLs from these sites
     * are signed and expire within hours, and the id is derived from the page URL, so re-registering
     * is free and keeps the newest known stream against a stable id.
     */
    fun playerIdFor(item: TikTokVideo): String =
        registry.register(item.playUrl, item.description, item.webUrl)

    /**
     * The playback entry point for Facebook/Instagram and every other saved link (v1.11.9): returns
     * the player id, **re-resolving first when the saved media URL has already expired**.
     *
     * Facebook and Instagram sign their CDN URLs with a few hours' life ([isExternalMediaExpired]),
     * so a link saved yesterday holds a URL the CDN now rejects. Playing it produced a failure the
     * user could do nothing about. Re-resolution goes through the ordinary public resolver against
     * the **page** URL -- the stable identity the whole pipeline is keyed on -- so the refreshed
     * stream lands against the *same* id and the item's watched state and resume position survive.
     *
     * The fast path costs nothing: a URL with no expiry, or one still valid, is registered and
     * returned without a single request, which is every TikTok link, every direct media URL and
     * every local file.
     *
     * If re-resolution fails, the id is still returned so the player opens and reports for itself,
     * and [importResult] carries the honest reason -- an expired link is recoverable and is not the
     * same thing as a private one.
     */
    suspend fun freshPlayerIdFor(item: TikTokVideo): String {
        if (!isExternalMediaExpired(item.playUrl, System.currentTimeMillis())) {
            return playerIdFor(item)
        }
        val source = mediaSourceFor(item.webUrl).label
        val outcome = runCatching { resolver.resolveDetailed(item.webUrl) }.getOrElse {
            ResolveOutcome.Failed(ResolveFailure.Temporary, it.javaClass.simpleName)
        }
        return when (outcome) {
            is ResolveOutcome.Resolved -> {
                val refreshed = item.copy(playUrl = outcome.video.playUrl)
                // Persist the fresh URL so the next open (and any download) uses it too. The store
                // dedupes by id, so this replaces the entry rather than adding a second one.
                runCatching { importedStore.add(refreshed) }
                registry.register(refreshed.playUrl, refreshed.description, refreshed.webUrl)
            }
            is ResolveOutcome.Failed -> {
                _importResult.value = LinkImportResult.Failed(
                    // An expired URL that would not re-resolve is reported as expired only when the
                    // resolver gave no better reason; a definite answer (private, deleted) is more
                    // informative and is passed through unchanged.
                    if (outcome.reason == ResolveFailure.Temporary) {
                        resolveFailureMessage(ResolveFailure.ExpiredMedia, source)
                    } else {
                        resolveFailureMessage(outcome.reason, source)
                    },
                )
                playerIdFor(item)
            }
        }
    }

    /** Adds [item] to the same queue YouTube uses -- that is what makes mixed queues work. */
    fun addToQueue(item: TikTokVideo) {
        playQueue.add(item.toVideo())
    }

    /** Whether a clip can be cut from this item, and if not, the reason to show the user. */
    fun partialSupportFor(item: TikTokVideo): PartialSupport =
        partialDownloadSupport(mimeType = null, url = item.playUrl)

    /**
     * Full download through the shared IPTV download pipeline. Deduped on the stable external id,
     * so tapping twice reports "already downloading" instead of starting a second job.
     */
    fun download(item: TikTokVideo) {
        // Data saver: when "download on Wi-Fi only" is on and the connection is metered, say so
        // instead of quietly spending the user's data allowance. Off by default, so this changes
        // nothing until asked for.
        if (com.nourtube.app.datasaver.shouldBlockDownload(
                isMetered = networkStatus.isMetered(),
                wifiOnlyDownloads = appSettingsStore.wifiOnlyDownloads.value,
            )
        ) {
            _importResult.value = LinkImportResult.Failed(
                context.getString(com.nourtube.app.R.string.links_waiting_for_wifi),
            )
            return
        }
        val id = item.externalId()
        if (id in downloadingIds.value) return
        downloadingIds.value = downloadingIds.value + id
        downloadManager.enqueueDownload(item.playUrl, downloadTitleFor(item))
    }

    /** Clip export for the window [startMs, endMs); callers must check [partialSupportFor] first. */
    fun downloadClip(item: TikTokVideo, startMs: Long, endMs: Long) {
        val id = item.externalId()
        if (id in downloadingIds.value) return
        downloadingIds.value = downloadingIds.value + id
        downloadManager.enqueueDownload(item.playUrl, downloadTitleFor(item), startMs, endMs)
    }

    private fun downloadTitleFor(item: TikTokVideo): String {
        val source = mediaSourceFor(item.webUrl).label
        return if (item.author.isNotBlank()) "$source @${item.author}" else source
    }

    fun remove(item: TikTokVideo) {
        viewModelScope.launch { importedStore.remove(item.id) }
    }

    /** Returns a watched item to "unwatched", mirroring Library ▸ Watched's own action. */
    fun markUnwatched(item: TikTokVideo) {
        viewModelScope.launch { watchedVideosRepository.unmarkWatched(item.externalId()) }
    }

    /**
     * Lists local WhatsApp Status media the user has already granted access to.
     *
     * Strictly local files that are already on the device -- no private application data is read,
     * nothing is downloaded from WhatsApp, and access depends on the folder grant the user gave
     * through the system picker. Failures are swallowed to an empty list: no grant simply means
     * nothing to show, which is not an error worth a dialog.
     */
    fun loadWhatsAppStatus() {
        viewModelScope.launch {
            // Both WhatsApp and WhatsApp Business write the same layout under their own package
            // directory, so both are listed and merged newest-first -- matching what
            // WhatsAppStatusViewModel already does.
            val items = com.nourtube.app.whatsapp.WhatsAppSource.entries
                .flatMap { source ->
                    runCatching { whatsAppMediaRepository.listMedia(source.statusesPath) }
                        .getOrDefault(emptyList())
                }
                .sortedByDescending { it.lastModifiedMillis }

            val watchedIds = runCatching { watchedVideosRepository.watchedIds.first() }.getOrDefault(emptySet())
            _statusMedia.value = items
                .filter { it.isVideo }
                .map { media ->
                    val uri = media.uri.toString()
                    val item = TikTokVideo(
                        id = uri,
                        description = media.name,
                        author = "",
                        playUrl = uri,
                        coverUrl = null,
                        sourceUrl = uri,
                        importedAtMillis = media.lastModifiedMillis,
                    )
                    registry.register(uri, media.name, uri)
                    SharedMediaRow(
                        item = item,
                        source = MediaSource.WhatsAppStatus,
                        isWatched = item.externalId() in watchedIds,
                        isNew = false,
                    )
                }
        }
    }

    private companion object {
        /** Imported within this window counts as NEW, matching the feed's 24-hour badge. */
        const val NEW_WINDOW_MS = 24 * 60 * 60 * 1000L
    }
}
