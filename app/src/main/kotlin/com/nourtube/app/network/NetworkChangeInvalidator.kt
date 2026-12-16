package com.nourtube.app.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.nourtube.app.extractor.impl.StreamInfoCache
import com.nourtube.app.extractor.impl.YtDlpPlaybackFallback
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Drops cached YouTube stream data when the device changes network — which is what turning a VPN on
 * or off is.
 *
 * ## Why a cache has to care about the network at all
 *
 * A `StreamInfo` looks like plain metadata, but the URLs inside it are not portable. YouTube signs
 * every `googlevideo` URL against the exit address that requested it: the URL carries `ip=<that
 * address>`, and `ip` is listed in its own `sparams`, so the signature covers it. Measured on a
 * live URL while investigating this:
 *
 * ```
 * ip      = 37.39.225.196
 * sparams = expire,ei,ip,id,itag,source,requiressl,xpc,bui,spc,vprv,svpuc,mime,rqh,gir,clen,...
 *                    ^^ inside the signed set
 * ```
 *
 * [StreamInfoCache] keeps entries for ten minutes. Enabling a VPN takes a few seconds. Without this
 * class, a video resolved just before the tunnel came up is served **from cache** just after, and
 * every one of its stream URLs is then refused by the CDN — a video that silently will not start,
 * for the rest of that TTL, with a retry that re-serves the same dead entry. Clearing on the change
 * makes the next open re-resolve from the address the app is actually leaving by now.
 *
 * ## What this deliberately does not do
 *
 * It does not bind the process to a network, request one, choose one, or set a proxy. It only
 * *observes*, and the only action it takes is emptying an in-memory cache. The app keeps following
 * the user's VPN exactly as Android routes it.
 *
 * `registerDefaultNetworkCallback` is the right callback here rather than a filtered
 * `requestNetwork`: the question is "has the network this app leaves by changed?", which is
 * precisely what the *default* network answers, and asking it that way avoids expressing any
 * preference about which network that should be.
 */
@Singleton
class NetworkChangeInvalidator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val streamInfoCache: StreamInfoCache,
    private val ytDlpFallback: YtDlpPlaybackFallback,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Guards against double registration if [start] is ever called twice. */
    private var started = false

    /**
     * What the app's default network looked like last time we were told. Held so an
     * `onCapabilitiesChanged` storm — the platform emits many, most of them uninteresting (signal
     * strength, bandwidth estimates) — only clears the cache when the VPN-ness or the network
     * identity actually changed, rather than on every callback.
     */
    private var lastKey: String? = null

    fun start() {
        if (started) return
        // Wrapped: ACCESS_NETWORK_STATE merges in from a dependency rather than being declared by
        // this app, and OEM builds have been known to throw here. A failure to register must leave
        // the app working exactly as it did before this class existed, never crash it at startup.
        runCatching {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching
            // Muse 5: only mark started once registration is actually attempted; the old
            // order meant one early failure disabled network watching for the whole process.
            started = true
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // No capabilities yet at this point; onCapabilitiesChanged follows immediately
                    // and carries the VPN flag, so the decision is made there.
                    Log.i(TAG, "default network available")
                }

                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val vpn = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    val key = "$network|vpn=$vpn"
                    if (key != lastKey) {
                        val previous = lastKey
                        lastKey = key
                        // The very first callback after registration describes the network the app
                        // is already on, and everything cached was fetched over it. Clearing then
                        // would throw away a warm cache at every launch for nothing.
                        if (previous != null) {
                            Log.i(TAG, "default network changed ($previous -> $key) — invalidating stream cache")
                            scope.launch {
                                streamInfoCache.invalidateAll()
                                ytDlpFallback.invalidateAll()
                            }
                        }
                    }
                }

                override fun onLost(network: Network) {
                    // The tunnel going down is the mirror of it coming up: whatever was resolved
                    // through it is signed against an address the app no longer has.
                    Log.i(TAG, "default network lost — invalidating stream cache")
                    lastKey = null
                    scope.launch {
                        streamInfoCache.invalidateAll()
                        ytDlpFallback.invalidateAll()
                    }
                }
            })
        }.onFailure { Log.w(TAG, "could not watch for network changes: ${it::class.java.simpleName}") }
    }

    private companion object {
        const val TAG = "NourTubeNet"
    }
}
