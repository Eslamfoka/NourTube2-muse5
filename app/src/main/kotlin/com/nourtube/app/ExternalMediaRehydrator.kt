package com.nourtube.app

import com.nourtube.app.extractor.impl.ExternalVideoRegistry
import com.nourtube.app.tiktok.TikTokImportedStore
import com.nourtube.app.tiktok.TikTokVideo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Puts every saved TikTok / Facebook / Instagram link back into [ExternalVideoRegistry] at app
 * start — the fix for **"these links download but do not play"**.
 *
 * ## The bug
 *
 * The registry is an in-memory map, and `rehydrate` was called from exactly one place:
 * `LinksViewModel.init`. That is a `@HiltViewModel`, so it is constructed **only when the Links &
 * Shared screen is opened**. Android kills backgrounded apps routinely, so in normal use the
 * registry was empty for the whole session unless the user happened to visit that one screen.
 *
 * The two paths diverge precisely there:
 *
 * - **Downloading** reads the persisted `playUrl` off the item and never consults the registry.
 *   It kept working, which is why the bug looked like a *playback* problem.
 * - **Playing** resolves `ext_<sha1>` through the registry. Empty registry → no stream. Before
 *   [com.nourtube.app.extractor.impl.externalIdOutcome] it then fell through to NewPipe and asked
 *   the *YouTube* extractor for `ext_9f2a1c…`, reporting that failure to the user.
 *
 * The CDN was therefore never contacted on the failing path — which is why measuring User-Agents
 * against those CDNs (v1.11.12) correctly found nothing wrong with them.
 *
 * ## Why here rather than a persistent registry
 *
 * `TikTokImportedStore` **already persists** every saved link, with the page URL, the media URL and
 * the title — exactly the three fields `rehydrate` needs. Giving the registry its own store would
 * duplicate that and create a second copy to keep in step. Reading the existing one once at start
 * costs a single DataStore read on an IO thread.
 *
 * It keeps collecting rather than reading once, so a link saved later in the session is registered
 * too — which also makes `LinksViewModel`'s own call redundant, though that one is harmless and is
 * left alone as the screen's own guarantee.
 */
@Singleton
class ExternalMediaRehydrator @Inject constructor(
    private val importedStore: TikTokImportedStore,
    private val registry: ExternalVideoRegistry,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * One rehydration pass over what is currently saved.
     *
     * Split out from [start] so it is directly testable: the behaviour worth pinning is the mapping
     * (a saved link becomes a registry entry under the id derived from its **page** URL), and
     * asserting that through a long-running collector on a background scope tests the coroutine
     * plumbing more than the rule.
     */
    suspend fun rehydrateOnce() {
        val items = runCatching { importedStore.imported.first() }.getOrDefault(emptyList())
        register(items)
    }

    /** Called once from [NourTubeApplication.onCreate]; mirrors saved links into the registry. */
    fun start() {
        scope.launch {
            runCatching { importedStore.imported.collect(::register) }
        }
    }

    private fun register(items: List<TikTokVideo>) {
        registry.rehydrate(items.map { Triple(it.webUrl, it.playUrl, it.description) })
    }
}
