package com.nourtube.app.core.ui.failure

import android.content.Context
import androidx.annotation.StringRes
import com.nourtube.app.core.ui.R
import com.nourtube.app.core.common.NetworkFailureKind

/**
 * The Android-resource half of `:core-common`'s failure vocabulary.
 *
 * `networkFailureMessage` / `networkFailureHeadline` in `:core-common` stay exactly where they are
 * and keep returning English: that module is **compiled into the desktop build**, which has no
 * resource system, and its own tests pin the wording. Adding an `R` reference there would break
 * that build (see `desktop/build.gradle.kts`'s `sharedCoreSources`).
 *
 * So the classification — which of eleven kinds a failure is, and whether a VPN is up — stays
 * shared, and only the *sentence* is looked up here, from resources that have an Arabic
 * translation. One place still decides what a failure means; two places say it, in two languages.
 *
 * [service] is a resource id too, not a bare string: "your IPTV portal" is as much a piece of UI
 * text as the sentence around it.
 */
@StringRes
fun networkFailureMessageRes(kind: NetworkFailureKind, vpnActive: Boolean): Int = when (kind) {
    NetworkFailureKind.VPN_IP_REJECTED ->
        if (vpnActive) R.string.net_vpn_ip_rejected_vpn else R.string.net_vpn_ip_rejected
    NetworkFailureKind.RATE_LIMITED ->
        if (vpnActive) R.string.net_rate_limited_vpn else R.string.net_rate_limited
    NetworkFailureKind.DNS_UNRESOLVED ->
        if (vpnActive) R.string.net_dns_unresolved_vpn else R.string.net_dns_unresolved
    NetworkFailureKind.TIMED_OUT ->
        if (vpnActive) R.string.net_timed_out_vpn else R.string.net_timed_out
    NetworkFailureKind.TLS_FAILED ->
        if (vpnActive) R.string.net_tls_failed_vpn else R.string.net_tls_failed
    NetworkFailureKind.NO_ROUTE ->
        if (vpnActive) R.string.net_no_route_vpn else R.string.net_no_route
    NetworkFailureKind.STREAM_URL_REJECTED ->
        if (vpnActive) R.string.net_stream_url_rejected_vpn else R.string.net_stream_url_rejected
    // Deliberately identical on both branches, exactly as in :core-common: whether a tunnel is up
    // has no bearing on a video its owner made private.
    NetworkFailureKind.CONTENT_UNAVAILABLE -> R.string.net_content_unavailable
    NetworkFailureKind.EXTRACTION_FAILED ->
        if (vpnActive) R.string.net_extraction_failed_vpn else R.string.net_extraction_failed
    NetworkFailureKind.CONNECTION_LOST ->
        if (vpnActive) R.string.net_connection_lost_vpn else R.string.net_connection_lost
    NetworkFailureKind.UNKNOWN ->
        if (vpnActive) R.string.net_unknown_vpn else R.string.net_unknown
}

/** The bold line above the message on the player's error screen. */
@StringRes
fun networkFailureHeadlineRes(kind: NetworkFailureKind): Int = when (kind) {
    NetworkFailureKind.VPN_IP_REJECTED -> R.string.net_head_vpn_ip_rejected
    NetworkFailureKind.RATE_LIMITED -> R.string.net_head_rate_limited
    NetworkFailureKind.DNS_UNRESOLVED -> R.string.net_head_dns_unresolved
    NetworkFailureKind.TIMED_OUT -> R.string.net_head_timed_out
    NetworkFailureKind.TLS_FAILED -> R.string.net_head_tls_failed
    NetworkFailureKind.NO_ROUTE -> R.string.net_head_no_route
    NetworkFailureKind.STREAM_URL_REJECTED -> R.string.net_head_stream_url_rejected
    NetworkFailureKind.CONTENT_UNAVAILABLE -> R.string.net_head_content_unavailable
    NetworkFailureKind.EXTRACTION_FAILED -> R.string.net_head_extraction_failed
    NetworkFailureKind.CONNECTION_LOST -> R.string.net_head_connection_lost
    NetworkFailureKind.UNKNOWN -> R.string.net_head_unknown
}

/**
 * The finished, translated sentence for [kind].
 *
 * [serviceRes] names the service the failure is about — `R.string.net_service_youtube` by default,
 * `R.string.iptv_portal_service_name` for the Live TV client. Pass a [context] whose locale is the
 * app's: an Activity, or the Application (both are wrapped by `AppLocaleWrapper`).
 */
fun networkFailureText(
    context: Context,
    kind: NetworkFailureKind,
    vpnActive: Boolean,
    @StringRes serviceRes: Int = R.string.net_service_youtube,
): String = context.getString(
    networkFailureMessageRes(kind, vpnActive),
    context.getString(serviceRes),
)

/** The translated headline for [kind]. See [networkFailureText] for the context requirement. */
fun networkFailureHeadlineText(context: Context, kind: NetworkFailureKind): String =
    context.getString(networkFailureHeadlineRes(kind))
