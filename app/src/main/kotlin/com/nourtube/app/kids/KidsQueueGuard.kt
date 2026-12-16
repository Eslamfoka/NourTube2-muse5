package com.nourtube.app.kids

import com.nourtube.app.PlayQueue
import com.nourtube.app.feature.browse.allowedKidsChannelIds
import com.nourtube.app.library.api.KidsModeSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the play queue inside YouTube Kids Mode (v1.14.0).
 *
 * ## The hole this closes
 *
 * Filtering the *feed* stops a child **finding** a non-approved video. It does nothing about one
 * that is **already queued** when the mode is switched on — the parent's own "play next" list, which
 * would otherwise keep playing straight through, one video at a time, with the kids feed showing
 * innocently above it. The queue is the one surface that carries content forward across the switch.
 *
 * ## Why a separate observer rather than a check inside PlayQueue
 *
 * [PlayQueue] is a deliberately dependency-free `@Singleton` holding two `MutableStateFlow`s and no
 * coroutine scope, and it is used by the player, the notification and the cast path. Giving it a
 * `KidsModeSettings` dependency would put a policy decision inside a data structure and force every
 * one of its tests to fake a settings store. This class owns the *when*; `retainOnlyChannels` owns
 * the *what*.
 *
 * Both the mode and the queue are observed, so this covers the two ways a bad item appears: the
 * mode being switched on over an existing queue, and something being enqueued while the mode is
 * already on (from a notification, a deep link, or any caller that reaches `PlayQueue.add`
 * directly). Re-running on every queue emission is cheap — it is a filter over a handful of items,
 * and it only writes when something actually has to go, so it cannot loop against its own update.
 *
 * With Kids Mode **off** this does nothing at all: no filtering, no writes, and the parent's queue
 * is untouched.
 */
@Singleton
class KidsQueueGuard @Inject constructor(
    private val playQueue: PlayQueue,
    private val kidsModeSettings: KidsModeSettings,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Fire-and-forget from `Application.onCreate`, beside the other queue-scoped starters. */
    fun start() {
        scope.launch {
            combine(
                kidsModeSettings.kidsModeEnabled,
                kidsModeSettings.disabledChannelIds,
                playQueue.items,
            ) { enabled, disabled, _ -> enabled to disabled }
                .collect { (enabled, disabled) ->
                    if (!enabled) return@collect
                    playQueue.retainOnlyChannels(allowedKidsChannelIds(disabled))
                }
        }
    }
}
