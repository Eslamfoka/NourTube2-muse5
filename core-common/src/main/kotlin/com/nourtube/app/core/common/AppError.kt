package com.nourtube.app.core.common

/**
 * A failure with something a person can read.
 *
 * [headline] is optional and almost always absent: the bold line a screen shows above [message]
 * only needs overriding when the screen's default would be *wrong*. That happens with network
 * failures — the player's default heading is "This video can't be played", which is false when the
 * video is fine and the app's exit address was refused (see [networkFailureHeadline]). Defaulting
 * to `null` keeps every existing construction, and every existing screen, exactly as it was.
 */
data class AppError(
    val message: String,
    val cause: Throwable? = null,
    val headline: String? = null,
    /**
     * The failure's classification, when the producer knew it.
     *
     * [message] and [headline] are finished ENGLISH sentences — this module is compiled into the
     * desktop build, which has no resource system, so it cannot produce a translated one. Carrying
     * the kind lets an Android screen look up its own translated wording (see
     * `com.nourtube.app.core.ui.failure.networkFailureText`) instead of printing the English it was
     * handed. Null means "not a classified network failure"; the screen then shows [message].
     */
    val failureKind: NetworkFailureKind? = null,
)
