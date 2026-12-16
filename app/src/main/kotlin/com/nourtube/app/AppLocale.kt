package com.nourtube.app

import android.content.Context
import com.nourtube.app.core.ui.locale.AppLocaleWrapper

/**
 * Applies the user's chosen language (Settings ▸ Appearance ▸ Language) to a [Context] by wrapping
 * it in a configuration that forces that locale. The mechanism itself lives in
 * [AppLocaleWrapper] — one module lower, so `:player`'s notification service can reach it too.
 *
 * The language is read straight from [android.content.SharedPreferences], synchronously: every
 * caller runs in `attachBaseContext`, which happens **before** Hilt exists, so [AppSettingsStore]
 * is not available yet. `SYSTEM` leaves the device locale untouched; `en`/`ar` force that language
 * so `values/` vs `values-ar/` — and the layout direction, LTR vs RTL — resolve to it regardless of
 * the phone's own language.
 *
 * ## Wrap every context, not just the Activity
 *
 * Until v1.15.3 this was applied in `MainActivity.attachBaseContext` alone. That covers everything
 * Compose draws (`stringResource` resolves against `LocalContext`, which is the Activity), but it
 * left a second set of user-visible strings in the phone's language rather than the app's:
 *
 * | Surface | Which context resolves its strings |
 * |---|---|
 * | Compose screens, dialogs, bottom sheets, the player | the Activity — already correct |
 * | Media / background-playback notifications | the **Service** |
 * | Live TV alerts, new-video alerts, update notices | the **Application** (workers get `applicationContext`) |
 * | Anything a `ViewModel` resolves via `@ApplicationContext` | the **Application** |
 *
 * So [NourTubeApplication] and every service that shows text wrap themselves too. A `Service` does
 * not inherit the Application's wrapped base — the framework builds it its own context — which is
 * why each service needs its own override rather than relying on the Application's.
 */
object AppLocale {

    /** The language tag currently in force: `"system"`, `"en"` or `"ar"`. */
    fun selectedTag(base: Context): String = AppLocaleWrapper.selectedTag(base)

    /** [base] wrapped in the chosen language, or unchanged when the choice is "follow the phone". */
    fun wrap(base: Context): Context = AppLocaleWrapper.wrap(base)

    /** True when the app language in force lays out right-to-left (Arabic). */
    fun isRtl(context: Context): Boolean =
        isRtlLanguage(context.resources.configuration.locales[0].language)

    /**
     * Whether [language] (an ISO-639 code, as [java.util.Locale.getLanguage] returns) is written
     * right-to-left. Pure, so it is unit-testable without an Android runtime.
     */
    fun isRtlLanguage(language: String): Boolean = AppLocaleWrapper.isRtlLanguage(language)
}
