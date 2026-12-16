package com.nourtube.app.iptv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Exposes persisted credentials for the Live screen's mini preview (Round 11). Round 12: exposes
 * the credentials FLOW rather than a one-shot `streamUrlFor()` snapshot — the first composition
 * often lands before DataStore's first read, and snapshotting null then left the preview black
 * forever (the on-device Round 11 bug).
 */
@HiltViewModel
class IptvLivePreviewViewModel @Inject constructor(
    credentialStore: IptvCredentialStore,
    private val sourceFactory: IptvSourceFactory,
) : ViewModel() {

    val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * The preview's stream URL. The source answers for itself — the sample catalogue serves its
     * bundled video, an M3U source passes the channel's own URL through; building an Xtream URL
     * here directly handed libVLC `sample://local/live/...`, a scheme it cannot open (emulator
     * report, Dec 4 2026). XtreamIptvSource.liveStreamUrl IS the old builder, so portal playback
     * is unchanged.
     */
    fun streamUrlFor(credentials: IptvCredentials, channel: IptvChannel): String =
        sourceFactory.create(credentials).liveStreamUrl(channel)
}
