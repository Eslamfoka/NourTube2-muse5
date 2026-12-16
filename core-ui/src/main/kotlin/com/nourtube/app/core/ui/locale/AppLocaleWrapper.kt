package com.nourtube.app.core.ui.locale

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/**
 * Forces the app's chosen language onto a [Context], for every process component that shows text.
 *
 * `:app` owns the language *setting* ([com.nourtube.app.AppLocale] and `AppSettingsStore`); this
 * lives in `:core-ui` because the mechanism is needed one module lower down as well —
 * `:player`'s `PlaybackService` builds a media notification whose button labels and content text
 * are user-visible, and a `Service` does **not** inherit the Application's wrapped base context.
 * Anything that cannot see `:app` wraps itself through here.
 *
 * The setting is read straight out of [android.content.SharedPreferences] because every caller runs
 * inside `attachBaseContext`, before Hilt (or anything else) has been built.
 */
object AppLocaleWrapper {

    /** The shared-preferences file the language setting lives in. Mirrored by `:app`'s `SETTINGS_PREFS`. */
    const val PREFS = "nourtube_settings"

    /** The key inside [PREFS]. Mirrored by `:app`'s `KEY_LANGUAGE`. */
    const val KEY_LANGUAGE = "language"

    /** The "follow the phone" value, which means: change nothing. */
    const val SYSTEM_TAG = "system"

    /** The language tag currently selected: `"system"`, `"en"` or `"ar"`. */
    fun selectedTag(base: Context): String =
        base.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, SYSTEM_TAG)
            ?: SYSTEM_TAG

    /**
     * [base] wrapped in a configuration whose locale is the user's choice, or [base] unchanged when
     * the choice is "follow the phone".
     *
     * `setLocales` rather than `setLocale`: with only the first entry replaced, a resource missing
     * in Arabic could still resolve through the phone's language instead of falling back to the
     * app's own English default. `setLayoutDirection` is what makes Arabic lay out right-to-left
     * (together with `android:supportsRtl="true"` in the manifest).
     */
    fun wrap(base: Context): Context {
        val tag = selectedTag(base)
        if (tag == SYSTEM_TAG) return base
        val locale = Locale(tag)
        Locale.setDefault(locale)
        val locales = LocaleList(locale)
        LocaleList.setDefault(locales)
        val config = Configuration(base.resources.configuration)
        config.setLocales(locales)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    /**
     * Whether [language] (an ISO-639 code as [Locale.getLanguage] returns it) is written
     * right-to-left. Pure, so a plain JVM test can pin it.
     */
    fun isRtlLanguage(language: String): Boolean = language in RTL_LANGUAGES

    /** Only `ar` is selectable in this app today; the rest are here so the predicate is honest. */
    private val RTL_LANGUAGES = setOf("ar", "fa", "he", "iw", "ur", "ps", "sd", "ug", "yi", "ji")
}
