package com.nourtube.app.resolver

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Config for the cobalt-style resolver engine ([CobaltResolver]): which cobalt instance(s) to call
 * and an optional API key. Backed by SharedPreferences (like [com.nourtube.app.AppSettingsStore]).
 *
 * Ships with a small default list of community instances (best-effort). Public cobalt instances
 * come and go and the main `api.cobalt.tools` blocks third-party apps, so this is user-editable in
 * Settings, and self-hosting (a one-command Docker deploy) is the reliable option — point
 * [instancesRaw] at your own instance for guaranteed uptime.
 */
@Singleton
class ResolverSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** User-entered instance base URLs (newline/comma/space separated); blank = use the defaults. */
    var instancesRaw: String
        get() = prefs.getString(KEY_INSTANCES, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_INSTANCES, value).apply()

    /** Optional `Authorization: Api-Key <key>` for instances that require it. */
    var apiKey: String
        get() = prefs.getString(KEY_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_API_KEY, value).apply()

    /** The effective, parsed instance list: the user's override if any, else [DEFAULT_INSTANCES]. */
    fun instances(): List<String> = parseInstances(instancesRaw).ifEmpty { DEFAULT_INSTANCES }

    companion object {
        private const val PREFS = "nourtube_resolver"
        private const val KEY_INSTANCES = "instances"
        private const val KEY_API_KEY = "api_key"

        /**
         * Best-effort community cobalt instances tried in order. Editable in Settings; self-host for
         * reliability. Kept short so a resolve doesn't hang across a long dead list.
         *
         * **Round 23: all three previous defaults were dead** — which is why pasting a Facebook,
         * Instagram or X link stopped working entirely. Probed 2026-08-10:
         *
         * | instance | result |
         * |---|---|
         * | `cobalt-api.kwiatekmiki.com` | connection refused |
         * | `cobalt-backend.canine.tools` | 400 `error.api.auth.jwt.missing` |
         * | `co.eepy.today` | 502 |
         *
         * The auth errors are the pattern to recognise: **cobalt v10 made authentication mandatory**,
         * so most public instances now refuse anonymous third-party apps outright. When this list
         * rots again — it will — the check is a POST of `{"url":"..."}` and a look for
         * `"status":"tunnel"`; anything answering `auth.key.missing` or `auth.jwt.missing` needs a
         * key this app deliberately does not ship, so it does not belong here.
         *
         * `co.otomir23.me` was verified answering 200 on cobalt v11.7.1 with no key, and reports
         * tiktok/facebook/instagram/twitter/youtube among its services.
         *
         * Muse 5: the two dead/auth-walled entries above (`cobalt-api.kwiatekmiki.com`,
         * `cobalt-backend.canine.tools`) were dropped from the defaults, and
         * `cobaltapi.cjs.nz` — the verified instance documented in LINK-RESOLVER.md — is the
         * second default instead.
         */
        val DEFAULT_INSTANCES = listOf(
            "https://co.otomir23.me",
            "https://cobaltapi.cjs.nz",
        )

        /**
         * Hosts that can never be a cobalt instance, because they are the sites cobalt *resolves*.
         *
         * The owner's own screenshot of the reported failure had
         * `https://www.facebook.com/share/v/1SGx8E818y/` typed into the "Resolver instances" box —
         * an easy mistake, since it is a URL field sitting right under a paragraph about pasting
         * video links, whose last sentence invites you to "enter your own here".
         *
         * [instances] uses the user's list **instead of** [DEFAULT_INSTANCES], so that one mis-paste
         * silently pointed every resolve at facebook.com. It answers HTML rather than cobalt JSON,
         * which [parseCobaltOutcome] can only read as a failure — so Facebook, Instagram, X and the
         * TikTok fallback all stopped resolving at once, with nothing on screen connecting it to the
         * setting. Dropping these entries costs a real configuration nothing and makes the mistake
         * self-healing: the list falls back to the shipped defaults.
         */
        private val NOT_A_RESOLVER_HOSTS = listOf(
            "facebook.com", "fb.watch", "fb.me", "fb.com",
            "instagram.com", "instagr.am",
            "tiktok.com",
            "youtube.com", "youtu.be",
            "twitter.com", "x.com", "t.co",
        )

        /**
         * Splits raw user input into clean base URLs (trailing slash stripped), dropping anything
         * that is a video link rather than a resolver address. Pure — unit-tested.
         */
        fun parseInstances(raw: String): List<String> =
            raw.split('\n', ',', ' ', '\t')
                .map { it.trim().trimEnd('/') }
                .filter { it.startsWith("http://") || it.startsWith("https://") }
                .filterNot { isContentSite(it) }

        /**
         * Whether the box holds text but nothing usable as an instance — the condition Settings
         * warns on, so a mis-paste is visible instead of silently falling back to the defaults.
         */
        fun holdsOnlyRejectedEntries(raw: String): Boolean = raw.isNotBlank() && parseInstances(raw).isEmpty()

        /**
         * Whether [url]'s **host** is one of [NOT_A_RESOLVER_HOSTS].
         *
         * Host-suffix matching, never `contains`: a self-hosted instance may legitimately be called
         * anything at all, including `cobalt.facebook-tools.example`. The same rule `isFacebookUrl`
         * and `mediaSourceFor` already apply.
         */
        private fun isContentSite(url: String): Boolean {
            val host = runCatching { java.net.URI(url).host }.getOrNull()
                ?.lowercase()?.removePrefix("www.")
                ?: return false
            return NOT_A_RESOLVER_HOSTS.any { host == it || host.endsWith(".$it") }
        }
    }
}
