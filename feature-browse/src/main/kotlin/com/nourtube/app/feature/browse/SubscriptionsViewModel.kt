package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.isPlaceholder
import com.nourtube.app.library.api.KidsModeSettings
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchedVideosRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.InputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import androidx.annotation.StringRes

/**
 * The two partitions of the Subscriptions page (v1.11.9).
 *
 * [Recent] is the main feed -- the last [SUBSCRIPTIONS_WINDOW_HOURS] hours. [New] is the wider
 * category -- the last [NEW_CATEGORY_WINDOW_HOURS] hours, so it also carries yesterday's uploads
 * that have just dropped out of the main feed. Both read the same cache; switching tabs never
 * fetches.
 */
/**
 * [labelRes] is a string resource, not a finished label: the tab row is drawn from these entries
 * and must follow the app's language, and a `ViewModel`-side enum has no `Context` to resolve one.
 */
enum class SubscriptionsTab(@StringRes val labelRes: Int) {
    Recent(R.string.browse_tab_recent),
    New(R.string.browse_tab_new),
}

/** Result of a completed Takeout/NewPipe subscriptions import -- see [SubscriptionsViewModel.importFromTakeout]. */
sealed class SubscriptionsImportResult {
    /** [newCount] excludes rows whose channel was already subscribed (repository `subscribe` is idempotent by id). */
    data class Imported(val newCount: Int) : SubscriptionsImportResult()

    /** The file couldn't be opened, or [TakeoutSubscriptionsParser] found no usable rows in it. */
    data object NoneFound : SubscriptionsImportResult()
}

/**
 * Subscriptions tab's view model: the subscribed-channel list (feeding the top avatar row) plus
 * the combined "latest uploads across all subscriptions" feed below it (see
 * [fetchCombinedSubscriptionsFeed]'s KDoc for the assembly rules -- every subscription is fetched,
 * unlike [BrowseViewModel]'s Home-feed section which only considers the 5 newest).
 *
 * Both are re-derived every time [SubscriptionsRepository.subscriptions] changes (subscribing to
 * or unsubscribing from a channel), not just once on init. Each fetch also records its newest
 * upload timestamp into [subscriptionsFeedCache], one of the three feed assemblies feeding the
 * app-level `InboxViewModel`'s bell-dot decision.
 *
 * No hidden-content filtering here: unlike Home/Music (general-purpose discovery feeds where a
 * user might want to silence a specific disliked video/channel), Subscriptions is an explicit,
 * curated list the user already opted into -- Task 8's brief doesn't call for it, and Tasks 6/7's
 * hidden-content feature is scoped to the browse/discovery surfaces.
 */
@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val subscriptionsRepository: SubscriptionsRepository,
    private val feedRefresher: SubscriptionsFeedRefresher,
    private val watchedVideosRepository: WatchedVideosRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val dispatcherProvider: DispatcherProvider,
    private val kidsModeSettings: KidsModeSettings,
) : ViewModel() {

    /**
     * YouTube Kids Mode (v1.14.0): when true the feed above shows only approved children's
     * channels. The filtering itself is not done here -- it is applied once inside
     * [SubscriptionsFeedRefresher.feed] so Home and Notifications get it too.
     */
    val kidsMode: StateFlow<Boolean> = kidsModeSettings.kidsModeEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Approved channels the user has switched off, for the Kids channels management screen. */
    val kidsDisabledChannelIds: StateFlow<Set<String>> = kidsModeSettings.disabledChannelIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Whether leaving Kids Mode needs the parent PIN. False when no PIN has ever been set. */
    fun kidsPinRequired(): Boolean = kidsModeSettings.parentPinIsSet()

    private val _kidsPinError = MutableStateFlow(false)

    /** True after a wrong PIN, cleared by [kidsPinErrorShown] once the screen has reacted. */
    val kidsPinError: StateFlow<Boolean> = _kidsPinError.asStateFlow()

    fun kidsPinErrorShown() {
        _kidsPinError.value = false
    }

    /** Turns Kids Mode on. Entering is never gated -- only leaving is. */
    fun enableKidsMode() {
        viewModelScope.launch { kidsModeSettings.enable() }
    }

    /**
     * Turns Kids Mode off, requiring [pin] when a parent PIN is set.
     *
     * Returns nothing and reports a wrong PIN through [kidsPinError] rather than throwing: the
     * caller is a dialog that has to stay open and say "wrong PIN", not a flow that can fail.
     */
    fun disableKidsMode(pin: String) {
        if (kidsModeSettings.parentPinIsSet() && !kidsModeSettings.verifyParentPin(pin)) {
            _kidsPinError.value = true
            return
        }
        _kidsPinError.value = false
        viewModelScope.launch { kidsModeSettings.disable() }
    }

    /** Switches one approved channel on/off inside Kids Mode. */
    fun setKidsChannelEnabled(channelId: String, enabled: Boolean) {
        viewModelScope.launch { kidsModeSettings.setChannelEnabled(channelId, enabled) }
    }

    /** Bulk select/deselect on the Kids channels screen. */
    fun setAllKidsChannelsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            kidsModeSettings.setAllChannelsEnabled(KIDS_CHANNEL_CATALOG.map { it.channelId }, enabled)
        }
    }

    private val _channels = MutableStateFlow<List<SubscribedChannel>>(emptyList())
    val channels: StateFlow<List<SubscribedChannel>> = _channels.asStateFlow()

    private val _feedVideos = MutableStateFlow<List<Video>>(emptyList())

    /**
     * The main feed: the **unwatched** part of the last **24 hours**, in the user's channel order.
     *
     * v1.11.9 narrowed this from 48 hours to 24 at the owner's request. Nothing was lost by it --
     * the 24-to-48-hour band moved to [newCategoryVideos], one tab across.
     *
     * Watched videos are filtered out here rather than removed from the cache: a refresh then
     * cannot resurrect one as new, and "Mark as unwatched" in Library ▸ Watched returns it to this
     * list immediately. They remain reachable in Library ▸ Watched -- nothing is deleted.
     */
    val feedVideos: StateFlow<List<Video>> = _feedVideos.asStateFlow()

    private val _newCategoryVideos = MutableStateFlow<List<Video>>(emptyList())

    /**
     * The **New** category (v1.11.9): the unwatched part of the last **48 hours**, in the user's
     * channel order and newest-first within each channel.
     *
     * Derived from the *same* cached feed as [feedVideos] rather than fetched separately, so it
     * costs no network, inherits cache-first rendering and the stale-background-refresh rule for
     * free, and cannot disagree with the main feed about what exists. Deduping is already
     * guaranteed upstream by `orderFeed`, which is `distinctBy { it.id }`.
     *
     * Watched filtering is identical to the main feed's, which is what "respect the persistent
     * watched state" means here: a video watched past the `WatchedRule` threshold leaves both
     * lists for Library ▸ Watched, and un-marking it returns it to both.
     */
    val newCategoryVideos: StateFlow<List<Video>> = _newCategoryVideos.asStateFlow()

    private val _selectedTab = MutableStateFlow(SubscriptionsTab.Recent)

    /** Which partition the Subscriptions page is showing. */
    val selectedTab: StateFlow<SubscriptionsTab> = _selectedTab.asStateFlow()

    /** Switches between the 24-hour feed and the 48-hour New category. Pure UI state, no fetch. */
    fun selectTab(tab: SubscriptionsTab) {
        _selectedTab.value = tab
    }

    private val _importResult = MutableStateFlow<SubscriptionsImportResult?>(null)

    /** Latest completed import's outcome, for [SubscriptionsScreen] to surface as a snackbar; cleared by [importResultShown]. */
    val importResult: StateFlow<SubscriptionsImportResult?> = _importResult.asStateFlow()

    private val _isImporting = MutableStateFlow(false)

    /**
     * Whether [importFromTakeout] is currently running -- lets [SubscriptionsScreen] disable its
     * "Import" button while true, mirroring how `PlayerDownloadBridge.isDownloadingFullVideo` /
     * `PlayerViewModel.isExportingClip` guard their own buttons. Without this, a second tap while
     * a large import is still reading/parsing/writing would race the first: both would
     * independently snapshot [SubscriptionsRepository.subscriptions] and write their own
     * [importResult], and `StateFlow` conflation means one of the two snackbar messages could be
     * silently dropped.
     */
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    /** True during a re-fetch -- drives [SubscriptionsScreen]'s spinner. Owned by the shared refresher. */
    val isRefreshing: StateFlow<Boolean> = feedRefresher.isRefreshing

    init {
        viewModelScope.launch {
            subscriptionsRepository.subscriptions.collect { _channels.value = it }
        }
        // One upstream, two windows. The cache holds 48 hours; the feed shows the last 24 and the
        // New category shows all 48. Both drop anything already watched, at the view layer.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                feedRefresher.feed,
                watchedVideosRepository.watchedIds,
                watchHistoryRepository.history,
            ) { feed, watchedIds, history ->
                val now = System.currentTimeMillis()
                // v1.11.12: a video the user has OPENED leaves the feed too, not only one watched
                // past the 60% threshold.
                //
                // The owner's report: "the new video, when I see it, still appears as new -- I need
                // it to disappear, or tell me it's watched." Both states already existed and the
                // feed was only reading one of them. `WatchedRule`'s 60%/2-minute threshold is the
                // owner's own earlier correction (a two-hour film is not "watched" after two
                // minutes) and is deliberately NOT weakened -- it still governs Library ▸ Watched.
                // What changed is that the feed now also respects "I opened this", which
                // `PlayerLibraryBridge.onVideoOpened` has been recording into watch history all
                // along and nothing was reading.
                //
                // Nothing is lost: an opened video remains in Library ▸ History, and in Watched once
                // it earns it.
                val seenIds = history.mapTo(HashSet()) { it.video.id }
                val remaining = feed.filterNot { it.id in watchedIds || it.id in seenIds || it.isPlaceholder() }
                subscriptionsWindow(remaining, now) to newCategoryWindow(remaining, now)
            }.collect { (recent, new) ->
                _feedVideos.value = recent
                _newCategoryVideos.value = new
            }
        }
        // Subscribing to or unsubscribing from a channel changes what the feed should contain, so
        // the cache is genuinely out of date -- unlike an ordinary re-open, this always re-fetches.
        viewModelScope.launch {
            subscriptionsRepository.subscriptions
                .map { subscriptions -> subscriptions.map { it.channelId }.toSet() }
                .distinctUntilChanged()
                .drop(1)
                .collect { feedRefresher.refreshNow() }
        }
        // v1.14.0: flipping Kids Mode, or changing which kids channels are on, changes what the
        // feed should contain just as decisively as subscribing does -- and the cache still holds
        // the other mode's videos. Same shape as the rule above, and `drop(1)` keeps the initial
        // emission from costing a fetch on every screen open.
        //
        // Correctness does not depend on this refresh landing: the read-side filter in
        // SubscriptionsFeedRefresher.feed already prevents any non-approved video from being shown
        // while the mode is on. This is what makes the right videos ARRIVE, not what keeps the
        // wrong ones out.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                kidsModeSettings.kidsModeEnabled,
                kidsModeSettings.disabledChannelIds,
            ) { enabled, disabled -> enabled to disabled }
                .distinctUntilChanged()
                .drop(1)
                .collect { feedRefresher.refreshNow() }
        }
    }

    /**
     * Called every time the Subscriptions page is opened. Renders from cache instantly (the feed
     * flow above is already collecting it) and re-fetches behind it only when the cache is stale --
     * see [SubscriptionsFeedRefresher], which explains why an unconditional fetch here is expensive.
     */
    fun onOpened() {
        viewModelScope.launch { feedRefresher.refreshIfStale() }
    }

    /** Pull-to-refresh: always re-fetches, however fresh the cache is. */
    fun refresh() {
        viewModelScope.launch { feedRefresher.refreshNow() }
    }

    /**
     * Moves the channel at [fromIndex] to [toIndex] and persists the resulting order.
     *
     * Writes the whole resulting id list rather than a delta, so a repeated or interrupted write
     * cannot leave a half-applied order. The list written is the *currently displayed* one, which
     * already includes channels that had never been ordered -- so one drag also absorbs every
     * channel subscribed since the last reorder.
     */
    fun moveChannel(fromIndex: Int, toIndex: Int) {
        val current = _channels.value
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val reordered = current.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        _channels.value = reordered // optimistic, so the drag lands without waiting on disk
        viewModelScope.launch { subscriptionsRepository.setChannelOrder(reordered.map { it.channelId }) }
    }

    /**
     * Reads [openStream]'s bytes as UTF-8 text, parses it with [TakeoutSubscriptionsParser] (Google
     * Takeout CSV or a NewPipe subscriptions.json export), then bulk-subscribes every parsed channel
     * through a single [SubscriptionsRepository.subscribeAll] call -- whose batch is idempotent by
     * `channelId`, so re-importing the same file (or one that overlaps existing subscriptions) is
     * always safe. A single batch call (rather than one `subscribe` call per row) matters at scale: a
     * Takeout export can carry hundreds/thousands of rows, and [subscriptionsRepository]'s
     * `subscriptions` Flow is reactively collected in [init] to refresh the combined feed -- one
     * `subscribe` call per row would mean one full network re-fetch of every subscribed channel per
     * row, an O(n^2) cascade for a bulk import.
     *
     * [openStream] -- rather than a `Uri`/`ContentResolver` -- is the seam that keeps this testable
     * without an Android `Context`: [SubscriptionsScreen] hoists the SAF file-picker launcher and
     * hands this a lambda that opens the picked `Uri` via `contentResolver.openInputStream`. Reading
     * and parsing both run on [dispatcherProvider]'s `io` dispatcher -- `openStream()` can itself
     * block (some SAF document providers proxy over the network) and a multi-hundred-KB CSV read +
     * parse is real off-Main work, matching how every other I/O-bound call site in this codebase
     * (`NewPipeContentSource`, `ScreenshotSaver`, `ClipExporter`) avoids doing this on Main.
     *
     * The subscribed-at timestamp for row *N* (0-indexed) is `nowMillis - N`, so the file's row order
     * is preserved in the subscriptions list (which sorts newest-subscribed-first) -- the file itself
     * has no per-row date to use instead. [SubscribedChannel.avatarUrl] is left blank: neither export
     * format carries an avatar image, and [SubscriptionsScreen]'s `AsyncImage` simply renders nothing
     * for a blank URL until the user visits that channel and it's re-subscribed with a real one via
     * another path (e.g. [com.nourtube.app.VideoActionsViewModel]'s "Subscribe" video option).
     *
     * Sets [importResult] to [SubscriptionsImportResult.NoneFound] if the stream can't be opened or
     * the parser finds no usable rows, or [SubscriptionsImportResult.Imported] with the count of
     * rows whose channel wasn't already subscribed (duplicates -- both against existing subscriptions
     * and repeated within the file itself -- are subscribed idempotently but not counted twice).
     *
     * A no-op while [isImporting] is already true: guards against a second picker invocation (or
     * rapid repeat tap) racing an import still in flight, the same way
     * `PlayerViewModel.downloadSegment` guards on `isExportingClip`.
     */
    fun importFromTakeout(nowMillis: Long = System.currentTimeMillis(), openStream: () -> InputStream?) {
        if (_isImporting.value) return
        _isImporting.value = true

        viewModelScope.launch {
            try {
                val parsed = withContext(dispatcherProvider.io) {
                    val text = runCatching { openStream()?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                    text?.let(TakeoutSubscriptionsParser::parse).orEmpty()
                }
                if (parsed.isEmpty()) {
                    _importResult.value = SubscriptionsImportResult.NoneFound
                    return@launch
                }

                val seenChannelIds = subscriptionsRepository.subscriptions.first().map { it.channelId }.toMutableSet()
                var newCount = 0
                val channels = parsed.mapIndexed { index, subscription ->
                    if (seenChannelIds.add(subscription.channelId)) newCount++
                    SubscribedChannel(
                        channelId = subscription.channelId,
                        name = subscription.name,
                        avatarUrl = "",
                        subscribedAtMillis = nowMillis - index,
                    )
                }
                subscriptionsRepository.subscribeAll(channels)
                _importResult.value = SubscriptionsImportResult.Imported(newCount)
            } finally {
                _isImporting.value = false
            }
        }
    }

    /** Clears [importResult] once [SubscriptionsScreen] has shown its snackbar, so rotation/re-collection doesn't repeat it. */
    fun importResultShown() {
        _importResult.value = null
    }

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _exportResult = MutableStateFlow<SubscriptionsExportResult?>(null)
    val exportResult: StateFlow<SubscriptionsExportResult?> = _exportResult.asStateFlow()

    /** Default filename the save dialog is pre-filled with. */
    fun exportFileName(nowMillis: Long = System.currentTimeMillis()): String =
        subscriptionsExportFileName(nowMillis)

    /**
     * Writes the current subscriptions to [openStream] as a NewPipe-shaped `subscriptions.json`
     * ([encodeSubscriptionsExport]).
     *
     * Takes an `openStream` lambda rather than a `Uri`/`ContentResolver` for the same reason
     * [importFromTakeout] does: it's the seam that keeps this testable without Android, with
     * [SubscriptionsScreen] supplying `contentResolver.openOutputStream` on the picked Uri.
     *
     * Exporting an empty list is reported as [SubscriptionsExportResult.NothingToExport] rather
     * than silently writing an empty file the owner would later wonder about.
     *
     * A no-op while an export is already running, matching [importFromTakeout]'s guard.
     */
    fun exportSubscriptions(openStream: () -> java.io.OutputStream?) {
        if (_isExporting.value) return
        _isExporting.value = true

        viewModelScope.launch {
            try {
                val channels = subscriptionsRepository.subscriptions.first()
                if (channels.isEmpty()) {
                    _exportResult.value = SubscriptionsExportResult.NothingToExport
                    return@launch
                }
                val wrote = withContext(dispatcherProvider.io) {
                    runCatching {
                        val payload = encodeSubscriptionsExport(channels).toByteArray(Charsets.UTF_8)
                        openStream()?.use { it.write(payload) } ?: error("no output stream")
                    }.isSuccess
                }
                _exportResult.value = if (wrote) {
                    SubscriptionsExportResult.Exported(channels.size)
                } else {
                    SubscriptionsExportResult.Failed
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    /** Clears [exportResult] once the screen has shown its snackbar. */
    fun exportResultShown() {
        _exportResult.value = null
    }
}

/** Outcome of an export, for the screen's snackbar. */
sealed interface SubscriptionsExportResult {
    data class Exported(val count: Int) : SubscriptionsExportResult
    data object NothingToExport : SubscriptionsExportResult
    data object Failed : SubscriptionsExportResult
}
