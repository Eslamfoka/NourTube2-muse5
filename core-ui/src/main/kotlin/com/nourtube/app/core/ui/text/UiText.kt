package com.nourtube.app.core.ui.text

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.ui.failure.networkFailureText

/**
 * A piece of user-visible text that a `ViewModel` can produce **without a `Context`**.
 *
 * ## Why this exists
 *
 * A `ViewModel` has no `Context`, so it cannot resolve a string resource — which means it cannot see
 * the language the user picked in Settings. Every message it built as a Kotlin literal was therefore
 * frozen in English no matter what the app language was. That is the exact shape of the reported
 * bug, and it was spread across the login screen, the player's failure states, the TikTok tab's
 * empty states and the football schedule.
 *
 * Injecting `@ApplicationContext` into each of them would work, but it drags a `Context` into
 * classes whose tests construct them positionally, and it invites resolving text at the wrong
 * moment — a message built when the failure happened would keep the language in force *then*, not
 * the one in force when it is finally shown.
 *
 * So the ViewModel names the text and the UI resolves it, at the moment it is drawn:
 *
 * ```kotlin
 * // in the ViewModel
 * _error.value = UiText.res(R.string.iptv_login_missing_fields)
 * // on the screen
 * Text(error.asString())
 * ```
 */
sealed interface UiText {

    /** A plain string resource, with any format arguments it interpolates. */
    data class Resource(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    /**
     * A classified network failure, worded by `:core-ui`'s translated failure strings.
     *
     * The classification itself lives in `:core-common` (pure Kotlin, shared with the desktop
     * build); only the sentence is a resource. [serviceRes] names what failed — YouTube, or the
     * IPTV portal — and is itself a resource, since "your IPTV portal" is UI text too.
     */
    data class Failure(
        val kind: NetworkFailureKind,
        val vpnActive: Boolean,
        @StringRes val serviceRes: Int,
    ) : UiText

    /**
     * Text that is **not** ours: a portal's error string, an exception's message, a channel name.
     *
     * Kept as a distinct case rather than smuggled through [Resource] so it is obvious at a glance
     * where untranslated text is deliberate — this is content, not UI, and translating it would
     * mean inventing words the source never said.
     */
    data class Raw(val value: String) : UiText

    companion object {
        fun res(@StringRes id: Int, vararg args: Any): UiText = Resource(id, args.toList())
    }
}

/** Resolves [this] against [context], whose configuration carries the app's chosen language. */
fun UiText.resolve(context: Context): String = when (this) {
    is UiText.Resource -> if (args.isEmpty()) {
        context.getString(id)
    } else {
        context.getString(id, *args.toTypedArray())
    }
    is UiText.Failure -> networkFailureText(context, kind, vpnActive, serviceRes)
    is UiText.Raw -> value
}

/** Resolves [this] inside a composable, against the Activity's locale-wrapped resources. */
@Composable
fun UiText.asString(): String = resolve(LocalContext.current)
