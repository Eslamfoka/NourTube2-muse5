package com.nourtube.app.player

import androidx.annotation.StringRes

/** One-off UI events emitted by [PlayerViewModel] for the Composable to react to (e.g. Snackbars). */
sealed class PlayerUiEvent {
    /**
     * [textRes] is a string resource id, not a finished sentence: a `ViewModel` has no `Context`
     * and so cannot resolve the user's chosen language. `PlayerScreen` resolves it against the
     * Activity's (locale-wrapped) resources when it shows the snackbar.
     */
    data class Message(@StringRes val textRes: Int) : PlayerUiEvent()
}
