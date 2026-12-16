package com.nourtube.app.player

import androidx.annotation.StringRes
import com.nourtube.app.core.common.NetworkFailureKind

sealed interface PlayerUiState {
    data object Loading : PlayerUiState
    data object Ready : PlayerUiState

    /**
     * [message] is the specific, actionable reason; [headline] is the bold line above it.
     *
     * **[headline] exists because the old fixed one was often a lie.** `PlayerScreen` printed
     * "This video can't be played" over every failure alike — including the one this app was
     * measured failing on, where a device-level VPN's exit address was refused by YouTube and the
     * video itself was entirely fine. Blaming the video sends the user to look for another video,
     * which is the one thing that cannot help. It defaults to the original wording so the many
     * existing call sites that genuinely are about the content keep reading exactly as before.
     */
    data class Error(
        val message: String,
        val headline: String = "This video can't be played",
        /**
         * The failure's classification when it is known — which is every network failure.
         *
         * [message]/[headline] are the English sentences `:core-common` produced (that module is
         * compiled into the desktop build and has no resources). With the kind in hand,
         * `PlayerScreen` looks the same failure up in `:core-ui`'s translated strings instead, so
         * an Arabic app reads Arabic. Null falls back to [message]/[headline] unchanged.
         */
        val failureKind: NetworkFailureKind? = null,
        /** Whether a tunnel was up when this failed — the wording differs, so the screen needs it. */
        val vpnActive: Boolean = false,
        /** A fixed app string with no failure kind behind it (e.g. "couldn't connect"). */
        @StringRes val messageRes: Int? = null,
        /**
         * The raw error code behind a final failure (e.g. `ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT`,
         * `ERROR_CODE_IO_BAD_HTTP_STATUS (HTTP 403)`), shown under the message so the failure is
         * nameable from the device instead of an anonymous spinner/error. Null when none is known.
         */
        val errorCode: String? = null,
    ) : PlayerUiState
}
