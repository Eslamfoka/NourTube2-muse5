package com.nourtube.app.core.model

data class Stream(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String,
    val isAudioOnly: Boolean,
    /** v1.16.1: the source itself is an audio file (a phone song / voice note) -- open in Music player mode. */
    val isAudioFile: Boolean = false,
)
