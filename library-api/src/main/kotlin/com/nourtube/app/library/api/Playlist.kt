package com.nourtube.app.library.api

import com.nourtube.app.core.model.Video

data class Playlist(val id: String, val name: String, val videos: List<Video>)
