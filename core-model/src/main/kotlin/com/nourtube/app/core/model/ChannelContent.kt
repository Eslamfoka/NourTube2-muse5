package com.nourtube.app.core.model

/** A channel's own metadata paired with its uploaded videos, as returned by a channel-fetch call. */
data class ChannelContent(val channel: Channel, val videos: List<Video>)
