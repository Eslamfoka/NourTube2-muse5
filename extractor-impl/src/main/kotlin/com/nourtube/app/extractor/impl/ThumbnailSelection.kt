package com.nourtube.app.extractor.impl

import org.schabi.newpipe.extractor.Image

/**
 * Picks a single thumbnail URL out of NewPipeExtractor's `List<Image>` (multiple resolutions of
 * the same thumbnail), for this app's [com.nourtube.app.core.model.Video.thumbnailUrl] (a single
 * URL, not a list).
 *
 * Picks the highest-resolution entry by [Image.getHeight] rather than assuming list order:
 * `Image`'s own class contract (checked against the resolved NewPipeExtractor dependency) does
 * not document or guarantee an ordering, so relying on `.lastOrNull()`/`.firstOrNull()` would be
 * an unverified assumption. [Image.HEIGHT_UNKNOWN] (`-1`) sorts lowest, so a stream with only
 * unknown-height entries still deterministically returns the first one rather than `null`.
 *
 * Returns `""` if [thumbnails] is empty, matching [com.nourtube.app.core.model.Video.thumbnailUrl]'s
 * existing "no thumbnail" convention from the fake data source it replaces.
 */
fun bestThumbnailUrl(thumbnails: List<Image>): String =
    thumbnails.maxByOrNull { it.height }?.url ?: ""
