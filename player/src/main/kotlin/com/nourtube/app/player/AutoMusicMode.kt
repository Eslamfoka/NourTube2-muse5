package com.nourtube.app.player

/**
 * Whether Music player mode is on only because the current item is an AUDIO FILE (v1.16.1) --
 * as opposed to the user having switched it on themselves (e.g. for a YouTube song).
 *
 * It matters when the queue advances in the background without a player screen: the next VIDEO
 * must get its picture back if the mode was automatic, but a mode the user chose is left alone.
 * Process-wide like the singleton player session it describes.
 */
object AutoMusicMode {
    @Volatile
    var active: Boolean = false

    /**
     * The video-track state for the item about to play: `true`/`false` to apply, or `null` to
     * leave the session as it is (the user's own choice carries over).
     */
    fun videoTrackDisabledFor(isAudioFile: Boolean): Boolean? = when {
        isAudioFile -> { active = true; true }
        active -> { active = false; false }
        else -> null
    }
}
