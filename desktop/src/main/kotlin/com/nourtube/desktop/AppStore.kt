package com.nourtube.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A saved favourite channel — enough to re-play it once signed in. */
data class FavoriteChannel(val streamId: String, val name: String)

/** Everything persisted between launches (and what an exported subscription file contains). */
data class PersistedState(
    val server: String? = null,
    val username: String? = null,
    val password: String? = null,
    val favorites: List<FavoriteChannel> = emptyList(),
    /** Kids mode — see `DesktopKidsMode`. The PIN is stored hashed, never in the clear. */
    val kidsModeEnabled: Boolean = false,
    val kidsPinHash: String? = null,
    /** Approved kids channels the parent has switched OFF; everything else in the allowlist is on. */
    val kidsDisabledChannelIds: Set<String> = emptySet(),
    /**
     * An API-Football key the owner pasted in Settings.
     *
     * Deliberately NOT bundled the way the phone bundles one: that key allows 100 requests a day,
     * and a desktop sharing it would compete with the phone for the same small quota. Blank means
     * the free TheSportsDB provider, which needs no key at all.
     */
    val apiFootballKey: String? = null,
) {
    fun credentials(): IptvCredentials? =
        if (!server.isNullOrBlank() && !username.isNullOrBlank() && password != null)
            IptvCredentials(server, username, password) else null
}

/**
 * Local persistence for the desktop app — the equivalent of the Android app's DataStore. A single
 * JSON file under the user's home directory, and the same JSON format is used for export/import so a
 * subscription (login + favourites) can be carried to another PC. Credentials are stored in plain
 * text (a personal-use app, same footing as the Android IPTV login).
 */
object AppStore {
    private val dir = File(System.getProperty("user.home"), ".nourtube-desktop")
    private val file = File(dir, "state.json")

    fun load(): PersistedState = runCatching {
        if (!file.exists()) PersistedState() else fromJson(file.readText())
    }.getOrDefault(PersistedState())

    fun save(state: PersistedState) {
        runCatching {
            dir.mkdirs()
            file.writeText(toJson(state))
        }
    }

    /** Write [state] to an arbitrary file (Settings → Export subscription). */
    fun exportTo(state: PersistedState, target: File) {
        target.writeText(toJson(state))
    }

    /** Read a previously-exported subscription file (Settings → Import subscription). */
    fun importFrom(source: File): PersistedState? =
        runCatching { fromJson(source.readText()) }.getOrNull()

    private fun toJson(state: PersistedState): String {
        val favs = JSONArray()
        state.favorites.forEach { favs.put(JSONObject().put("streamId", it.streamId).put("name", it.name)) }
        return JSONObject()
            .put("server", state.server ?: "")
            .put("username", state.username ?: "")
            .put("password", state.password ?: "")
            .put("favorites", favs)
            .put("kidsModeEnabled", state.kidsModeEnabled)
            .put("kidsPinHash", state.kidsPinHash ?: "")
            .put("kidsDisabledChannelIds", JSONArray(state.kidsDisabledChannelIds.toList()))
            .put("apiFootballKey", state.apiFootballKey ?: "")
            .toString(2)
    }

    private fun fromJson(text: String): PersistedState {
        val o = JSONObject(text)
        val favs = o.optJSONArray("favorites")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { FavoriteChannel(it.optString("streamId"), it.optString("name")) }
            }
        }.orEmpty()
        val disabled = o.optJSONArray("kidsDisabledChannelIds")?.let { arr ->
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).ifBlank { null } }
        }.orEmpty().toSet()
        return PersistedState(
            server = o.optString("server").ifBlank { null },
            username = o.optString("username").ifBlank { null },
            password = o.optString("password").ifBlank { null },
            favorites = favs,
            kidsModeEnabled = o.optBoolean("kidsModeEnabled", false),
            kidsPinHash = o.optString("kidsPinHash").ifBlank { null },
            kidsDisabledChannelIds = disabled,
            apiFootballKey = o.optString("apiFootballKey").ifBlank { null },
        )
    }
}
