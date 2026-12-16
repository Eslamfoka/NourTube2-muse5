package com.nourtube.app.library.api

import kotlinx.coroutines.flow.Flow

/**
 * Persistent state for **YouTube Kids Mode** (v1.14.0): is it on, which approved channels are
 * switched on, and is a parent's PIN required to leave it.
 *
 * ## Why this interface exists here rather than as a class in `:feature-browse`
 *
 * The two halves of the feature live in modules that cannot see each other. The feed that must be
 * filtered (`SubscriptionsFeedRefresher`, `SubscriptionsViewModel`, `BrowseViewModel`) is in
 * `:feature-browse`; the PIN it reuses belongs to the older navigation-lock kids mode in `:app`,
 * which `:feature-browse` does not depend on and must not start depending on. `:library-api` is the
 * one module both already see, so the contract goes here and the implementation -- the only part
 * that needs the PIN -- stays in `:app`.
 *
 * ## The channel list is stored as what is switched OFF
 *
 * [disabledChannelIds] holds the approved channels the user has *deselected*, not the ones they
 * kept. That inversion is deliberate: the catalogue ships in the APK and grows between releases, so
 * storing the positive set would freeze each user's Kids Mode to the catalogue as it stood the day
 * they first opened the screen, and a brand-new install (empty preference) would mean "no channels
 * at all" -- an empty Kids feed on first run, which is the one state this mode must never boot into.
 *
 * ## What the PIN is and is not
 *
 * [parentPinIsSet] / [verifyParentPin] reuse the existing kids-mode PIN, stored SHA-256 hashed by
 * `com.nourtube.app.kids.KidsModeRules`. It is a **convenience lock, not a security boundary** --
 * the same honest framing that feature already carries. It stops a child tapping the switch off; it
 * does not stop anyone who can clear the app's data. The UI says so.
 */
interface KidsModeSettings {

    /** Whether the YouTube subscriptions feed and Home are currently restricted to kids channels. */
    val kidsModeEnabled: Flow<Boolean>

    /** Approved channels the user has switched **off**, as canonical channel URLs. See the class doc. */
    val disabledChannelIds: Flow<Set<String>>

    /** Turns Kids Mode on. Never needs a PIN -- only *leaving* is gated. */
    suspend fun enable()

    /**
     * Turns Kids Mode off.
     *
     * Callers MUST have satisfied [verifyParentPin] first when [parentPinIsSet] is true; this does
     * not re-check, matching how `AppSettingsStore.disableKidsMode` is already written.
     */
    suspend fun disable()

    /** Switches one approved channel on or off inside Kids Mode. */
    suspend fun setChannelEnabled(channelId: String, enabled: Boolean)

    /** Switches every approved channel on ([enabled] true) or off, for the screen's bulk actions. */
    suspend fun setAllChannelsEnabled(allChannelIds: List<String>, enabled: Boolean)

    /** Whether a parent PIN has been set, i.e. whether leaving Kids Mode is gated at all. */
    fun parentPinIsSet(): Boolean

    /** Whether [pin] matches the stored hash. Always false when no PIN is set. */
    fun verifyParentPin(pin: String): Boolean
}
