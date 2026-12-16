package com.nourtube.app.core.model

/**
 * A single top-level comment, as shown in the player screen's expandable "Show Comments" section
 * (first page only -- no replies, no pagination; see
 * [com.nourtube.app.extractor.api.ContentSource.fetchComments]).
 *
 * [likeCount] is `null` when NewPipeExtractor reports no like count for this comment (its own
 * `CommentsInfoItem.NO_LIKE_COUNT` sentinel), not "zero likes". [authorAvatarUrl] is `null` when no
 * avatar image is available, distinct from [Channel.avatarUrl]'s "" convention because this is a
 * commenter, not a full [Channel] this app otherwise models.
 */
data class CommentItem(
    val author: String,
    val text: String,
    val likeCount: Long?,
    val authorAvatarUrl: String?,
)
