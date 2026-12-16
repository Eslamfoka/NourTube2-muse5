package com.nourtube.app.extractor.impl

import com.nourtube.app.core.model.CommentItem
import org.schabi.newpipe.extractor.comments.CommentsInfoItem

/**
 * Maps a single [CommentsInfoItem] to this app's [CommentItem], for
 * [com.nourtube.app.extractor.api.ContentSource.fetchComments].
 *
 * Returns `null` (dropping the comment) when there's no author name or no comment text -- the same
 * "can't even name/show it, not worth a blank row" defensive drop `NewPipeContentSource.toVideo`
 * uses for a title-less video, rather than assigning a Java-interop-nullable platform value into a
 * non-null field and risking a constructor null-check crash.
 *
 * [CommentsInfoItem.getLikeCount] returns `int`, with [CommentsInfoItem.NO_LIKE_COUNT] (`-1`) as
 * its own "unknown" sentinel -- mapped to `null` the same `>= 0` convention every other
 * NewPipeExtractor count field in this module uses.
 */
fun toCommentItem(item: CommentsInfoItem): CommentItem? {
    val author = item.uploaderName ?: return null
    val text = item.commentText?.content?.takeIf { it.isNotBlank() } ?: return null
    return CommentItem(
        author = author,
        text = text,
        likeCount = item.likeCount.toLong().takeIf { it >= 0 },
        authorAvatarUrl = bestThumbnailUrl(item.uploaderAvatars ?: emptyList()).takeIf { it.isNotBlank() },
    )
}
