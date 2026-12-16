package com.nourtube.app.extractor.impl

import org.schabi.newpipe.extractor.localization.DateWrapper

/**
 * Converts NewPipeExtractor's [DateWrapper] (as returned by `StreamInfoItem.getUploadDate()`, a
 * Java-interop platform type -- may be `null`) into epoch millis for
 * [com.nourtube.app.core.model.Video.uploadedAtMillis].
 *
 * Wrapped in [runCatching] because [DateWrapper.offsetDateTime] itself can throw for values
 * outside what [java.time.OffsetDateTime]/[java.time.Instant] can represent; a video whose upload
 * date can't be converted to millis should fall back to "unparseable" (`null`) rather than crash
 * the whole mapping, since [com.nourtube.app.core.model.Video.uploadedText] already carries the
 * human-readable fallback for display.
 */
fun uploadedAtMillis(uploadDate: DateWrapper?): Long? =
    runCatching { uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() }.getOrNull()
