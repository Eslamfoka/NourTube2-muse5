package com.nourtube.app.library.api

data class SubscribedChannel(
    val channelId: String,
    val name: String,
    val avatarUrl: String,
    val subscribedAtMillis: Long,
)
