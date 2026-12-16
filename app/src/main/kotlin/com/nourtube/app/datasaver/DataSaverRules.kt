package com.nourtube.app.datasaver

import androidx.annotation.StringRes
import com.nourtube.app.R

/**
 * Data saver — what the app may do on a metered connection.
 *
 * ## Why this exists
 *
 * Nothing in the app distinguished Wi-Fi from mobile data. It would happily start a 1080p stream or
 * a full download on a mobile connection, which on Egyptian data is real money. The owner watches
 * and downloads on mobile routinely, so the cost was being paid daily and silently.
 *
 * The rules are pure functions, deliberately: "would this have downloaded on mobile data?" is
 * exactly the question that becomes unanswerable once the logic is buried inside a worker, and it is
 * the question that matters when the user's bill is the failure mode.
 *
 * **Every rule is off by default**, so nothing about how the app already behaves changes until the
 * user asks for it.
 */

/** The ceiling to apply to video on mobile data. */
enum class MobileQuality(@StringRes val labelRes: Int, val maxHeight: Int?) {
    LOW_360(R.string.quality_low_360, 360),
    SD_480(R.string.quality_sd_480, 480),
    HD_720(R.string.quality_hd_720, 720),
    UNLIMITED(R.string.quality_unlimited, null),
}

/**
 * Whether a download must wait for Wi-Fi.
 *
 * The rule is deliberately one-way: it can only *stop* a download on a metered network, never start
 * one that would not otherwise run.
 */
fun shouldBlockDownload(isMetered: Boolean, wifiOnlyDownloads: Boolean): Boolean =
    wifiOnlyDownloads && isMetered

/**
 * The height ceiling for the current network, or null for "no limit".
 *
 * Wi-Fi is always uncapped: data saver exists to protect a data allowance, not to make the app worse
 * when there is nothing to protect.
 */
fun maxHeightForNetwork(isMetered: Boolean, mobileQuality: MobileQuality): Int? =
    if (isMetered) mobileQuality.maxHeight else null

/**
 * The best available height that respects [maxHeight].
 *
 * When every variant is above the cap it returns the **smallest** rather than nothing: a cap is an
 * instruction to use less data, not an instruction to refuse to play. Silently failing to open a
 * video would be a far worse outcome than one that is lower quality than requested.
 */
fun pickHeightWithinCap(availableHeights: List<Int>, maxHeight: Int?): Int? {
    if (availableHeights.isEmpty()) return null
    val sorted = availableHeights.sorted()
    if (maxHeight == null) return sorted.last()
    return sorted.lastOrNull { it <= maxHeight } ?: sorted.first()
}
