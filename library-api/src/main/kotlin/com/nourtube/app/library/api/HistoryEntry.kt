package com.nourtube.app.library.api

import com.nourtube.app.core.model.Video

data class HistoryEntry(val video: Video, val watchedAtMillis: Long)
