package com.nourtube.app.datasaver

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether the current connection costs the user money.
 *
 * Wraps `ConnectivityManager` so the data-saver rules stay pure and testable ([DataSaverRules]) and
 * only this one small class touches the platform.
 *
 * **Unknown counts as un-metered.** If the state cannot be read, the app behaves exactly as it did
 * before data saver existed rather than blocking a download the user asked for — a wrongly-blocked
 * download looks like the app is broken, and this feature must never be the reason something does
 * not work.
 */
@Singleton
class NetworkStatus @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun isMetered(): Boolean = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        // NOT_METERED is the capability Android itself uses for "this connection is free"; it covers
        // a metered Wi-Fi hotspot too, which a naive "is it cellular?" check would miss entirely.
        !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)
}
