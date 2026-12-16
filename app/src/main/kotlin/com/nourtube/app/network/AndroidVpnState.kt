package com.nourtube.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.nourtube.app.core.common.VpnState
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads whether a device-level VPN is carrying this app's traffic.
 *
 * **This class only looks.** It does not bind the process to a network, does not select or request
 * one, and does not set a proxy — the app keeps following whatever route Android gives it, which is
 * the user's tunnel when they have one up. The single consumer is the failure-message classifier
 * ([com.nourtube.app.core.common.networkFailureMessage]), which needs to know whether "try another
 * VPN server" is sensible advice or a red herring.
 *
 * Written for the 2026-08-21 report. With the owner's VPN running, YouTube answered `HTTP 200` with
 * `"Sign in to confirm that you're not a bot"` — its verdict on the tunnel's datacenter exit
 * address — and the app reported *"YouTube didn't answer with the details this time. Tap to try
 * again."* Retrying could not have helped. Naming the VPN is what makes the message actionable, and
 * that requires knowing a VPN is there.
 *
 * `TRANSPORT_VPN` on the active network is the check, matching how the platform itself models this:
 * when a `VpnService` app is up, `getActiveNetwork()` returns the VPN's network for every UID it
 * covers, and its capabilities carry `TRANSPORT_VPN` alongside the underlying transport. Verified
 * against the owner's device, where `dumpsys connectivity` showed
 * `nc{[ Transports: CELLULAR|VPN ... ]}` on `tun0` with `Uids: <{0-99999}>`.
 *
 * `ACCESS_NETWORK_STATE` is not declared in this app's own manifest — it merges in from Media3 —
 * so the read is wrapped and defaults to "no VPN" rather than trusted to be permitted. Mirrors
 * [com.nourtube.app.datasaver.NetworkStatus], which takes the same precaution for the same reason.
 */
@Singleton
class AndroidVpnState @Inject constructor(
    @ApplicationContext private val context: Context,
) : VpnState {

    override fun isActive(): Boolean = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val active = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(active) ?: return false
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }.getOrDefault(false)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VpnStateModule {
    @Binds
    @Singleton
    abstract fun bindVpnState(impl: AndroidVpnState): VpnState
}
