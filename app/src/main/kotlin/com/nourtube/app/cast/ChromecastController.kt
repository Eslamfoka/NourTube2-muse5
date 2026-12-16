package com.nourtube.app.cast

import android.content.Context
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.images.WebImage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chromecast support, for the phones that can actually use it.
 *
 * ## Why this exists beside DLNA rather than instead of it
 *
 * The owner's own Huawei has **no Google Play Services**, so Chromecast can never work there — which
 * is why [DlnaControlPoint] was built first and remains the primary path. But NourTube is handed to
 * other people through the shared and plus builds, and on an ordinary Android phone with a
 * Chromecast plugged into the TV, Google Cast is the thing that works and DLNA is not (Chromecast
 * dongles do not speak DLNA at all). Supporting one protocol was optimising for one device.
 *
 * So both ship, and the picker lists whatever the phone in hand can actually reach.
 *
 * ## The guard is the important part
 *
 * `CastContext.getSharedInstance()` **throws** when Play Services is missing or out of date, so
 * every entry point here checks [isAvailable] first and returns a null/false rather than letting an
 * exception escape. On the owner's phone this class is simply inert: no crash, no error, and the
 * DLNA list is unaffected.
 */
@Singleton
class ChromecastController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Whether this device has working Play Services *and* a usable Cast context. */
    fun isAvailable(): Boolean = runCatching {
        val status = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (status != ConnectionResult.SUCCESS) return false
        castContext() != null
    }.getOrDefault(false)

    /**
     * Casts [url] to whatever Cast session is currently connected.
     *
     * The Cast SDK owns device discovery and selection through its own `MediaRouteButton` dialog —
     * deliberately not reimplemented here, because Google's picker also handles pairing, guest mode
     * and session resumption, and a hand-rolled list would be a worse version of all three.
     *
     * Returns false when nothing is connected, which the UI reports as "pick a device first".
     */
    fun playOnConnectedSession(url: String, title: String, thumbnailUrl: String? = null): Boolean =
        runCatching {
            val session = castContext()?.sessionManager?.currentCastSession ?: return false
            val client = session.remoteMediaClient ?: return false
            val metadata = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                putString(MediaMetadata.KEY_TITLE, title)
                thumbnailUrl?.takeIf { it.isNotBlank() }?.let {
                    addImage(WebImage(android.net.Uri.parse(it)))
                }
            }
            val mediaInfo = MediaInfo.Builder(url)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                // The receiver is as fussy as a TV about this; the same guess the DLNA path makes.
                .setContentType(castMimeTypeFor(url))
                .setMetadata(metadata)
                .build()
            client.load(MediaLoadRequestData.Builder().setMediaInfo(mediaInfo).setAutoplay(true).build())
            true
        }.getOrDefault(false)

    /** The connected receiver's name, for the cast bar, or null when nothing is connected. */
    fun connectedDeviceName(): String? = runCatching {
        castContext()?.sessionManager?.currentCastSession?.castDevice?.friendlyName
    }.getOrNull()

    fun stop() {
        runCatching { castContext()?.sessionManager?.endCurrentSession(true) }
    }

    /** Never lets the SDK's exception escape — the whole point of the guard. */
    private fun castContext(): CastContext? =
        runCatching { CastContext.getSharedInstance(context) }.getOrNull()
}
