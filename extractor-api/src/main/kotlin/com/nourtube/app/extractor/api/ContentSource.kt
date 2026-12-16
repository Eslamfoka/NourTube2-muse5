package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails

interface ContentSource {
    suspend fun fetchHome(): AppResult<List<Video>>
    suspend fun fetchMusic(): AppResult<List<Video>>
    suspend fun search(query: String): AppResult<List<Video>>
    suspend fun fetchChannel(channelId: String): AppResult<ChannelContent>

    /**
     * Live "did you mean"-style query suggestions for [query], as shown while the user is still
     * typing (not yet a full search). A blank or very short (< 2 char) [query] returns
     * [AppResult.Success] with an empty list without making a network call -- there's nothing
     * useful to suggest from one character, and this avoids firing a request on every keystroke.
     */
    suspend fun searchSuggestions(query: String): AppResult<List<String>>

    /**
     * Fetches the rich detail payload backing the player screen's GreenTuber-style info panel:
     * the video's own metadata (title/description/like count), its channel (name/avatar/subscriber
     * count), and a first page of related videos. See [VideoDetails]'s class doc for the nullable
     * fields' "unknown" convention.
     */
    suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails>

    /**
     * Fetches the first page of top-level comments for [videoId] (no replies, no further
     * pagination) backing the player screen's expandable "Show Comments" section. Returns
     * [AppResult.Failure] both for a genuine extraction error and for a video that has comments
     * disabled -- callers render both the same way ("Comments unavailable"), so there's no need for
     * a third "disabled" success-ish state here.
     */
    suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>>
}
