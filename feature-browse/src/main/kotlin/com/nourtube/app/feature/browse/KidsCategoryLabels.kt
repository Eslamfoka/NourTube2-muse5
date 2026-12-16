package com.nourtube.app.feature.browse

import androidx.annotation.StringRes

/**
 * The display label for each [KidsCategory].
 *
 * Split out of `KidsChannels.kt` so that file carries no `R` reference and stays pure Kotlin. The
 * **desktop build compiles the allowlist from that very file**, so a single approved-channel list
 * serves both platforms; if the list were duplicated, a channel disabled on the phone could stay
 * watchable on the PC with nothing to show for it.
 *
 * Android-only by nature: a string resource is how the label reaches an Arabic-speaking parent in
 * their own language, and there is no resource system on the desktop side.
 */
@StringRes
fun kidsCategoryLabelRes(category: KidsCategory): Int = when (category) {
    KidsCategory.SONGS -> R.string.kids_cat_songs
    KidsCategory.CARTOONS -> R.string.kids_cat_cartoons
    KidsCategory.LEARNING -> R.string.kids_cat_learning
    KidsCategory.STORIES -> R.string.kids_cat_stories
    KidsCategory.RELIGION -> R.string.kids_cat_religion
}
