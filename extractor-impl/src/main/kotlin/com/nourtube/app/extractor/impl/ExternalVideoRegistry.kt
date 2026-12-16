package com.nourtube.app.extractor.impl

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A raw external video (a direct stream URL grabbed from a web page) plus a display [title].
 * [isAudio] (v1.16.1) marks a phone AUDIO file, so the player opens it in Music player mode.
 */
data class ExternalVideo(val url: String, val title: String, val isAudio: Boolean = false)

/**
 * Lets a raw stream URL flow through the whole videoId-based pipeline without a videoId (Part B,
 * raw-URL player path). A caller [register]s a grabbed URL and gets back a short, URL-safe
 * synthetic id (`ext_<hash>`); it navigates to the normal player route with that id, and
 * [NewPipeStreamResolver] short-circuits to the registered URL instead of hitting NewPipe. Because
 * every consumer (player, download, clip, enqueue, watch history, watched state) resolves through
 * the same [videoId] -> StreamResolver call, they all work for the external video with no further
 * plumbing.
 *
 * ## v1.11.8: ids are content-addressed, not counter-based
 *
 * They used to be `ext_1`, `ext_2` ... from an in-memory `AtomicInteger`. That made the id an
 * accident of the order things happened to be registered in, which broke every per-video feature
 * the moment the process restarted or the same link was opened twice:
 *
 * - the same TikTok link imported twice got two different ids, so it appeared twice and downloaded
 *   twice;
 * - a resume position or watched mark saved against `ext_3` pointed at a different video after the
 *   next launch;
 * - nothing survived process death at all.
 *
 * [idFor] is now `sha1(sourceUrl)` truncated to 12 hex chars, so **the same source URL always
 * yields the same id**. That single property is what gives Links & Shared its dedupe, its watched
 * badges and its working resume, with no extra bookkeeping.
 *
 * 12 hex chars is 48 bits. For a personal library of at most a few hundred saved links, a
 * collision is not a practical concern, and the failure mode if one ever occurred is one saved link
 * resolving to another's stream -- not corruption.
 *
 * The in-memory map still only survives the process. [rehydrate] is how the persisted Links &
 * Shared list puts its entries back at app start, which is why a saved link plays after a restart.
 */
@Singleton
class ExternalVideoRegistry @Inject constructor() {

    private val entries = ConcurrentHashMap<String, ExternalVideo>()

    /**
     * Registers [url] under the id derived from [sourceUrl] -- the original **page** URL, which is
     * stable, rather than the resolved media URL, which is signed and expires within hours.
     * Defaulting [sourceUrl] to [url] keeps the single-argument behaviour correct for callers (the
     * external browser) whose grabbed URL *is* the stable identity they have.
     */
    fun register(url: String, title: String, sourceUrl: String = url, isAudio: Boolean = false): String {
        val id = idFor(sourceUrl)
        entries[id] = ExternalVideo(url, title, isAudio)
        return id
    }

    /**
     * Re-points an already-registered id at a freshly resolved [url]. Used when playback fails
     * because the previous media URL expired and the link was re-resolved -- the id must not change,
     * or the watched state and resume position saved against it would be orphaned.
     */
    fun update(id: String, url: String, title: String) {
        entries[id] = ExternalVideo(url, title, entries[id]?.isAudio ?: false)
    }

    /** Puts persisted entries back into the registry at app start; see the class doc. */
    fun rehydrate(items: List<Triple<String, String, String>>) {
        items.forEach { (sourceUrl, url, title) -> register(url, title, sourceUrl) }
    }

    fun resolve(id: String): ExternalVideo? = entries[id]

    companion object {
        const val ID_PREFIX = "ext_"

        /** How many hex characters of the digest the id carries -- see the class doc on collisions. */
        private const val ID_HEX_LENGTH = 12

        /**
         * The stable id for [sourceUrl]. Deterministic: the same URL always produces the same id,
         * in this process and every future one.
         */
        fun idFor(sourceUrl: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest(sourceUrl.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return ID_PREFIX + hex.take(ID_HEX_LENGTH)
        }

        /** Whether [videoId] is a synthetic external-video id (so callers can skip NewPipe extraction for it). */
        fun isExternalId(videoId: String): Boolean = videoId.startsWith(ID_PREFIX)
    }
}
