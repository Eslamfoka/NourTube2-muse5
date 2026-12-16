package com.nourtube.app.extractor.impl

/**
 * What resolving a video id should do, when that id might be an external (`ext_`) one.
 *
 * ## Why this is a separate, pure function
 *
 * It is the decision that caused "TikTok / Facebook / Instagram links download but do not PLAY",
 * and a `StreamResolver` cannot be stood up in a unit test (it needs NewPipe initialised and a
 * network). Extracting the decision is the pattern this codebase already uses for exactly that
 * reason -- see `shouldPrefetchNext`, `foregroundStartOutcome`, `iptvEndOfStreamOutcome`.
 *
 * ## The bug it fixes
 *
 * [ExternalVideoRegistry] is in-memory, and its `rehydrate` was called from one place only:
 * `LinksViewModel.init`, a `@HiltViewModel` that exists only while the Links & Shared screen is
 * open. So after Android killed the backgrounded app, the registry was empty until the user
 * happened to open that one screen -- and the resolver's registry lookup simply *fell through* to
 * NewPipe extraction, handing the YouTube extractor an id like `ext_9f2a1c…`.
 *
 * Downloading never noticed, because it reads the persisted `playUrl` directly and never consults
 * the registry. That asymmetry is the whole reported symptom, and it means the CDN was never
 * contacted -- so the User-Agent measurements taken against those CDNs were looking in the wrong
 * place, and correctly found nothing.
 */
sealed interface ExternalIdOutcome {
    /** Not an external id: the ordinary NewPipe extraction path applies. */
    data object NotExternal : ExternalIdOutcome

    /** An external id with a live registry entry: play [video] directly, no extraction. */
    data class Registered(val video: ExternalVideo) : ExternalIdOutcome

    /**
     * An external id whose entry is gone (process restart before anything rehydrated it).
     *
     * **Never fall through to extraction here.** The id is a SHA-1 hash, not a YouTube id, so
     * extraction can only fail -- and it fails with a message about YouTube that hides the real,
     * recoverable cause.
     */
    data object MissingFromRegistry : ExternalIdOutcome
}

/**
 * Classifies [videoId], consulting [lookup] **only** for external ids.
 *
 * The order matters and is asserted by a test: a YouTube id must never reach the registry.
 */
fun externalIdOutcome(videoId: String, lookup: (String) -> ExternalVideo?): ExternalIdOutcome {
    if (!ExternalVideoRegistry.isExternalId(videoId)) return ExternalIdOutcome.NotExternal
    val video = lookup(videoId) ?: return ExternalIdOutcome.MissingFromRegistry
    return ExternalIdOutcome.Registered(video)
}

/**
 * What the user is told when an external entry is missing.
 *
 * Deliberately names the situation as recoverable and blames nothing it cannot prove: the link is
 * not private, not deleted, and has nothing to do with YouTube. Asserted by a test, because
 * inventing a cause is the exact defect that sent this bug in the wrong direction for three
 * releases.
 */
fun externalStreamMissingMessage(): String =
    "This saved link needs to be opened again to fetch a fresh stream. Open it from Links & Shared " +
        "and it will re-resolve."
