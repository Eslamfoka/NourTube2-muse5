package com.nourtube.app.cast

import android.content.Context
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider

/**
 * Configuration the Cast SDK requires, registered in the manifest under
 * `com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME`.
 *
 * Without this class **`CastContext.getSharedInstance()` throws**, so it is not optional boilerplate
 * — it is the thing that makes [ChromecastController]'s guard meaningful rather than permanently
 * false on every phone.
 *
 * ## The receiver
 *
 * [CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID] — Google's stock media receiver.
 * A custom receiver would mean registering an app with Google and hosting a web receiver page, for
 * no gain here: the app casts plain progressive media, which the default receiver plays. It also
 * keeps this feature free of any account or registration the owner would have to maintain.
 *
 * ## Note for the owner's own phone
 *
 * None of this ever runs on a device without Play Services. The class is loaded reflectively by the
 * SDK, and the SDK is never initialised there — see [ChromecastController]'s guard. The DLNA path is
 * unaffected either way.
 */
class CastOptionsProvider : OptionsProvider {

    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            // The app already stops its own playback when handing over (see CastSession), so the
            // SDK does not also need to take over the phone's media session.
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()

    /** No custom session types; the default cast session is all this app uses. */
    override fun getAdditionalSessionProviders(context: Context): MutableList<SessionProvider>? = null
}
