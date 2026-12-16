package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.comments.CommentsInfoItem
import org.schabi.newpipe.extractor.stream.Description

/**
 * [CommentsInfoItem] is a plain `Serializable` POJO (a public constructor plus setters, no
 * Android/network dependency) -- the same "practical to construct directly" precedent
 * [ThumbnailSelectionTest] documents for [Image].
 */
class CommentMappingTest {

    /**
     * [text] is `null` by default meaning "the setter is never called" (leaving
     * [CommentsInfoItem.getCommentText] at its unset, `null` field default) -- unlike most other
     * setters here, `setCommentText` itself requires a non-null [Description] argument, so a "no
     * text" comment must be modeled by skipping the call entirely, not by passing `null` through it.
     */
    private fun commentsInfoItem(
        author: String? = "Some Author",
        text: Description? = Description("Nice video!", Description.Type.PLAIN_TEXT),
        likeCount: Int = 5,
        avatars: List<Image> = emptyList(),
    ): CommentsInfoItem {
        val item = CommentsInfoItem(0, "https://www.youtube.com/watch?v=v1", "unused")
        item.uploaderName = author
        if (text != null) item.commentText = text
        item.likeCount = likeCount
        item.uploaderAvatars = avatars
        return item
    }

    @Test
    fun `maps author, text, like count and avatar`() {
        val avatar = Image("https://example.com/avatar.jpg", 100, Image.WIDTH_UNKNOWN, Image.ResolutionLevel.MEDIUM)
        val item = commentsInfoItem(
            author = "Jane",
            text = Description("Great content", Description.Type.PLAIN_TEXT),
            likeCount = 12,
            avatars = listOf(avatar),
        )

        val comment = toCommentItem(item)

        assertEquals("Jane", comment?.author)
        assertEquals("Great content", comment?.text)
        assertEquals(12L, comment?.likeCount)
        assertEquals("https://example.com/avatar.jpg", comment?.authorAvatarUrl)
    }

    @Test
    fun `maps NO_LIKE_COUNT sentinel to null`() {
        val item = commentsInfoItem(likeCount = CommentsInfoItem.NO_LIKE_COUNT)

        val comment = toCommentItem(item)

        assertNull(comment?.likeCount)
    }

    @Test
    fun `maps a negative like count to null defensively`() {
        val item = commentsInfoItem(likeCount = -5)

        val comment = toCommentItem(item)

        assertNull(comment?.likeCount)
    }

    @Test
    fun `maps no avatars to a null authorAvatarUrl`() {
        val item = commentsInfoItem(avatars = emptyList())

        val comment = toCommentItem(item)

        assertNull(comment?.authorAvatarUrl)
    }

    @Test
    fun `drops a comment with no author name`() {
        val item = commentsInfoItem(author = null)

        assertNull(toCommentItem(item))
    }

    @Test
    fun `drops a comment with no comment text`() {
        val item = commentsInfoItem(text = null)

        assertNull(toCommentItem(item))
    }

    @Test
    fun `drops a comment with blank comment text`() {
        val item = commentsInfoItem(text = Description("   ", Description.Type.PLAIN_TEXT))

        assertNull(toCommentItem(item))
    }
}
