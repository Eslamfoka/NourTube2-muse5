package com.nourtube.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.feature.browse.SubscriptionsFeedCache
import com.nourtube.app.library.api.InboxStateRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Backs [NourTubeTopBar][com.nourtube.app.core.ui.components.NourTubeTopBar]'s bell dot: shown
 * whenever [SubscriptionsFeedCache.newestUploadMillis] (the newest upload timestamp any of the
 * Home/Subscriptions/Notifications feed assemblies have observed this session) is newer than
 * [InboxStateRepository.lastOpenedMillis] (the last time the user actually opened the
 * Notifications screen, which calls `markOpened`).
 *
 * [SharingStarted.Eagerly] for the same reason as [AppShellViewModel]'s flows: this ViewModel is
 * scoped to the whole app shell (constructed once via `hiltViewModel()` in [NourTubeScaffold]) and
 * has no other subscriber whose (dis)appearance should start/stop collection.
 */
@HiltViewModel
class InboxViewModel @Inject constructor(
    inboxStateRepository: InboxStateRepository,
    subscriptionsFeedCache: SubscriptionsFeedCache,
) : ViewModel() {

    val showUnseenDot: StateFlow<Boolean> = combine(
        inboxStateRepository.lastOpenedMillis,
        subscriptionsFeedCache.newestUploadMillis,
    ) { lastOpenedMillis, newestUploadMillis ->
        newestUploadMillis > lastOpenedMillis
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
}
