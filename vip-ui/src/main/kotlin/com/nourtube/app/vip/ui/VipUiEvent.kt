package com.nourtube.app.vip.ui

import androidx.annotation.StringRes

sealed class VipUiEvent {
    /**
     * [textRes] is a string resource, and [arg] the one value it interpolates (an expiry date, a
     * failure reason). A `ViewModel` has no `Context` and so cannot resolve the user's chosen
     * language; the screen does, when it shows the snackbar.
     */
    data class Message(@StringRes val textRes: Int, val arg: String? = null) : VipUiEvent()
}
