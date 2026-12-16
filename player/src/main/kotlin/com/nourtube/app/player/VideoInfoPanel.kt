package com.nourtube.app.player

import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.ExpandMore
import com.nourtube.app.core.model.readableUploadText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MusicOff
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import com.nourtube.app.core.ui.components.formatVideoDuration
import com.nourtube.app.core.ui.components.formatViewCount
import com.nourtube.app.vip.ui.LockedFeatureGate
import androidx.compose.ui.res.stringResource

/** GreenTuber green used for the channel row's "Subscribe"/"Subscribed" button -- distinct from the app's red brand color ([com.nourtube.app.core.ui.theme]), matching the reference UI's own accent for this one control. */
private val SubscribeGreen = Color(0xFF2BA640)

/** Thumbnail width for each [RelatedVideoRow] -- matches the reference UI's compact related-videos list. */
private val RELATED_THUMBNAIL_WIDTH = 140.dp

/**
 * The GreenTuber-style rich info panel shown under the player: an expandable title, a
 * "N views • age" line, an action row (like/dislike/download/share), a channel row with a
 * Subscribe toggle, and an expandable "Show Comments" section. [RelatedVideosSection] (the related
 * videos list) is a separate, sibling composable in this same file -- [PlayerScreen] renders it
 * *after* the existing "Queue" section, matching the reference UI's page order (info panel, then
 * queue, then related videos), rather than nesting it inside this one.
 *
 * Pure params/slots, same isolation [QueueSection] already keeps: `:player` has no dependency on
 * `:app`/`:library-api`, so [videoDetails]/[comments] (plain [com.nourtube.app.core.model] types)
 * and every action are passed in rather than resolved here. [isDetailsLoading]/
 * [detailsErrorMessage] and [isCommentsLoading]/[commentsErrorMessage] are flattened booleans/
 * nullable-message pairs rather than a shared sealed UI-state type -- the caller (`:app`'s
 * `PlayerDetailsViewModel`, via `NourTubeApp.kt`) owns that richer state and derives these flat
 * values from it, the same way every other app-wired [PlayerScreen] param already crosses this
 * boundary as a plain value.
 *
 * Comments can be read while the video keeps playing: this composable has no interaction
 * whatsoever with [PlayerViewModel]/[PlayerConnection] or playback state -- it only renders
 * whatever [comments]/[isCommentsLoading]/[commentsErrorMessage] the caller passes in.
 */
@Composable
fun VideoInfoPanel(
    videoDetails: VideoDetails?,
    isDetailsLoading: Boolean,
    detailsErrorMessage: String?,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    isDownloadsUnlocked: Boolean,
    isDownloadingFullVideo: Boolean,
    onDownloadFullVideo: () -> Unit,
    onUpgradeClick: () -> Unit,
    onShare: () -> Unit,
    isSubscribed: Boolean,
    onToggleSubscribe: () -> Unit,
    onOpenChannel: (channelId: String) -> Unit,
    isCommentsExpanded: Boolean,
    onToggleComments: () -> Unit,
    isCommentsLoading: Boolean,
    comments: List<CommentItem>?,
    commentsErrorMessage: String?,
    // Round 5 Task 9's GreenTuber-style second action row (Add To / Background / Music player),
    // joined by Round 5 Task 11's "Popup" (see SecondaryActionRow's doc). onAddToPlaylist/
    // onBackground/onPopup are plain callbacks like every other :app-wired action above;
    // isMusicPlayerMode/onToggleMusicPlayerMode instead round-trip through PlayerViewModel directly
    // (session-only, :player-internal state -- see PlayerViewModel.isMusicPlayerMode's doc for why
    // it never crosses the :app boundary the way resizeMode/repeatEnabled/etc. do).
    isBackgroundPlaybackUnlocked: Boolean,
    onBackground: () -> Unit,
    isPopupPlayerUnlocked: Boolean,
    onPopup: () -> Unit,
    onAddToPlaylist: () -> Unit,
    isMusicPlayerMode: Boolean,
    onToggleMusicPlayerMode: () -> Unit,
    modifier: Modifier = Modifier,
    extraActions: @Composable () -> Unit = {},
    /** Icon buttons placed right after Download in [ActionRow] (owner request: Cut + Snapshot beside Download). */
    besideDownloadActions: @Composable () -> Unit = {},
) {
    Column(modifier = modifier.fillMaxWidth()) {
        when {
            videoDetails != null -> {
                TitleAndMetaSection(videoDetails = videoDetails)
                ActionRow(
                    isLiked = isLiked,
                    onToggleLike = onToggleLike,
                    likeCount = videoDetails.likeCount,
                    isDownloadsUnlocked = isDownloadsUnlocked,
                    isDownloadingFullVideo = isDownloadingFullVideo,
                    onDownloadFullVideo = onDownloadFullVideo,
                    onUpgradeClick = onUpgradeClick,
                    onShare = onShare,
                    besideDownloadActions = besideDownloadActions,
                )
                SecondaryActionRow(
                    isBackgroundPlaybackUnlocked = isBackgroundPlaybackUnlocked,
                    onBackground = onBackground,
                    isPopupPlayerUnlocked = isPopupPlayerUnlocked,
                    onPopup = onPopup,
                    onUpgradeClick = onUpgradeClick,
                    onAddToPlaylist = onAddToPlaylist,
                    isMusicPlayerMode = isMusicPlayerMode,
                    onToggleMusicPlayerMode = onToggleMusicPlayerMode,
                    extraActions = extraActions,
                )
                ChannelRow(
                    details = videoDetails,
                    isSubscribed = isSubscribed,
                    onToggleSubscribe = onToggleSubscribe,
                    onOpenChannel = onOpenChannel,
                )
                CommentsSection(
                    isExpanded = isCommentsExpanded,
                    onToggleExpanded = onToggleComments,
                    isLoading = isCommentsLoading,
                    comments = comments,
                    errorMessage = commentsErrorMessage,
                )
            }
            isDetailsLoading -> {
                Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            detailsErrorMessage != null -> {
                Text(
                    text = detailsErrorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }
    }
}

/** The title row (2-line, chevron-expandable to the full title + description) and the "N views • age" line. */
@Composable
private fun TitleAndMetaSection(videoDetails: VideoDetails, modifier: Modifier = Modifier) {
    var expanded by remember(videoDetails.video.id) { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = videoDetails.video.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = stringResource(
                if (expanded) R.string.player_show_less else R.string.player_show_more,
            ),
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = viewsAndAgeText(videoDetails),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // A local val, not a direct `videoDetails.description` smart-cast: VideoDetails is a
        // public-API type declared in :core-model, a different module from this composable, and
        // Kotlin doesn't smart-cast a cross-module property even right after a null check on it.
        val description = videoDetails.description
        if (expanded && !description.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * Builds "N views • age", omitting whichever half is unavailable, matching
 * [com.nourtube.app.core.ui.components.VideoCard]'s subtitle convention.
 *
 * `@Composable` because "views" is a translated string resource now, not an English suffix.
 */
@Composable
private fun viewsAndAgeText(videoDetails: VideoDetails): String {
    val parts = mutableListOf<String>()
    videoDetails.video.viewCount?.let { parts += stringResource(R.string.player_views, formatViewCount(it)) }
    readableUploadText(videoDetails.video.uploadedText)?.let { parts += it }
    // NourTube2: bidi-isolate each part so Arabic and Latin segments keep their own order.
    return parts.joinToString(" \u2022 ") { "\u2068$it\u2069" }
}

/**
 * Like count chip (merged with the existing like toggle -- same [isLiked]/[onToggleLike] this
 * screen's top-end overlay button already uses, so both entry points stay in sync), a
 * non-interactive dislike icon (YouTube exposes no public dislike count to show a toggle/count
 * for), the gated "Download" action (Round 6 Task 3: opens `PlayerScreen`'s "Full
 * video"/"Download part" chooser -- see `DownloadChooserSheet`'s doc -- rather than downloading
 * directly, despite [onDownloadFullVideo]'s name), and "Share".
 */
@Composable
private fun ActionRow(
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    likeCount: Long?,
    isDownloadsUnlocked: Boolean,
    isDownloadingFullVideo: Boolean,
    onDownloadFullVideo: () -> Unit,
    onUpgradeClick: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier,
    besideDownloadActions: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onToggleLike) {
            Icon(
                Icons.Outlined.ThumbUp,
                contentDescription = stringResource(if (isLiked) R.string.player_unlike else R.string.player_like),
                // Consistent outline set: liked state is shown by colour, not by switching to a filled glyph.
                tint = if (isLiked) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current,
            )
        }
        if (likeCount != null) {
            Text(text = formatViewCount(likeCount), style = MaterialTheme.typography.labelLarge)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Icon(Icons.Outlined.ThumbDown, contentDescription = stringResource(R.string.player_dislike))
        Spacer(modifier = Modifier.width(16.dp))
        LockedFeatureGate(unlocked = isDownloadsUnlocked, onLockedClick = onUpgradeClick) {
            // Round 6 Task 3: onDownloadFullVideo, despite its name (kept as-is -- see this
            // param's own doc below), is wired by PlayerScreen to open the "Full video"/"Download
            // part" chooser rather than downloading directly; "Download full video" as a
            // contentDescription would now be misleading.
            IconButton(onClick = onDownloadFullVideo, enabled = !isDownloadingFullVideo) {
                if (isDownloadingFullVideo) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.Download, contentDescription = stringResource(R.string.player_download))
                }
            }
        }
        besideDownloadActions()
        IconButton(onClick = onShare) {
            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.player_share))
        }
    }
}

/**
 * GreenTuber's second action row (Round 5 Task 9), shown under [ActionRow]: "Add To" (opens the
 * same playlist-picker dialog the options sheet's "Add to playlist" entry does --
 * [onAddToPlaylist] is wired in `NourTubeApp.kt`'s player route to
 * `com.nourtube.app.VideoActionsViewModel.addToPlaylist`), "Background" (headphones icon --
 * [onBackground] navigates back out of the player without stopping playback; see
 * [PlayerScreen]'s own "Background" doc for why that alone is sufficient), "Popup" (Round 5 Task
 * 11 -- picture-in-picture icon; [onPopup] does the same "navigate back out without stopping
 * playback" as [onBackground], then additionally starts
 * `com.nourtube.app.popup.PopupPlayerService`; see [PlayerScreen]'s own "Popup" doc), and "Music
 * player" (toggles [isMusicPlayerMode] via [onToggleMusicPlayerMode] -- see
 * [PlayerViewModel.setMusicPlayerMode]).
 */
@Composable
private fun SecondaryActionRow(
    isBackgroundPlaybackUnlocked: Boolean,
    onBackground: () -> Unit,
    isPopupPlayerUnlocked: Boolean,
    onPopup: () -> Unit,
    onUpgradeClick: () -> Unit,
    onAddToPlaylist: () -> Unit,
    isMusicPlayerMode: Boolean,
    onToggleMusicPlayerMode: () -> Unit,
    modifier: Modifier = Modifier,
    extraActions: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        extraActions()
        PanelActionButton(
            icon = Icons.AutoMirrored.Outlined.PlaylistAdd,
            label = stringResource(R.string.player_add_to),
            onClick = onAddToPlaylist,
        )
        LockedFeatureGate(unlocked = isBackgroundPlaybackUnlocked, onLockedClick = onUpgradeClick) {
            PanelActionButton(
                icon = Icons.Outlined.Headphones,
                label = stringResource(R.string.player_background),
                onClick = onBackground,
            )
        }
        LockedFeatureGate(unlocked = isPopupPlayerUnlocked, onLockedClick = onUpgradeClick) {
            PanelActionButton(
                icon = Icons.Outlined.PictureInPicture,
                label = stringResource(R.string.player_popup),
                onClick = onPopup,
            )
        }
        PanelActionButton(
            icon = if (isMusicPlayerMode) Icons.Outlined.MusicOff else Icons.Outlined.MusicNote,
            label = stringResource(
                if (isMusicPlayerMode) R.string.player_video_player else R.string.player_music_player,
            ),
            onClick = onToggleMusicPlayerMode,
        )
    }
}

/** A single icon-over-label button used by [SecondaryActionRow] -- matches the reference UI's compact action-chip shape (icon, small label below), distinct from [ActionRow]'s plain [IconButton]s. */
@Composable
fun PanelActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** An "on" state (e.g. saved to Watch Later) is shown by colour, keeping the outline glyph. */
    tint: androidx.compose.ui.graphics.Color? = null,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint ?: androidx.compose.material3.LocalContentColor.current)
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}

/**
 * The channel row: 40dp avatar, name, "N subscribers", and a green Subscribe/Subscribed toggle.
 * Tapping the avatar/name area opens the channel's own page (A6) via [onOpenChannel], carrying the
 * video's channel id (the canonical channel URL the channel route expects); it's only clickable when
 * that id is present. The Subscribe button keeps its own separate click so tapping it never also
 * navigates away.
 */
@Composable
private fun ChannelRow(
    details: VideoDetails,
    isSubscribed: Boolean,
    onToggleSubscribe: () -> Unit,
    onOpenChannel: (channelId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val channelId = details.channel.id
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = channelId.isNotBlank()) { onOpenChannel(channelId) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = details.channel.avatarUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(CircleShape),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = details.channel.name, style = MaterialTheme.typography.titleSmall)
                // Local val for the same cross-module smart-cast reason as TitleAndMetaSection's
                // `description` above.
                val subscriberCount = details.channelSubscriberCount
                if (subscriberCount != null) {
                    Text(
                        text = stringResource(R.string.player_subscribers, formatViewCount(subscriberCount)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        if (isSubscribed) {
            OutlinedButton(onClick = onToggleSubscribe) {
                Text(stringResource(R.string.player_subscribed))
            }
        } else {
            Button(
                onClick = onToggleSubscribe,
                colors = ButtonDefaults.buttonColors(containerColor = SubscribeGreen, contentColor = Color.White),
            ) {
                Text(stringResource(R.string.player_subscribe))
            }
        }
    }
}

/** The expandable "Show Comments" section: a toggle header, then a spinner/error/list body while expanded. */
@Composable
private fun CommentsSection(
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    isLoading: Boolean,
    comments: List<CommentItem>?,
    errorMessage: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleExpanded),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.player_show_comments),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = stringResource(
                    if (isExpanded) R.string.player_hide_comments else R.string.player_comments_show_cd,
                ),
            )
        }
        if (isExpanded) {
            Spacer(modifier = Modifier.height(8.dp))
            when {
                isLoading -> Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                errorMessage != null -> Text(
                    text = stringResource(R.string.player_comments_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                comments != null -> comments.forEach { comment -> CommentRow(comment) }
            }
        }
    }
}

/** A single comment: author avatar, author name, text (max 4 lines), and a small like count. */
@Composable
private fun CommentRow(comment: CommentItem, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        AsyncImage(
            model = comment.authorAvatarUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(32.dp).clip(CircleShape),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = comment.author, style = MaterialTheme.typography.labelLarge)
            Text(
                text = comment.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            // Local val for the same cross-module smart-cast reason as TitleAndMetaSection's
            // `description` above.
            val likeCount = comment.likeCount
            if (likeCount != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Outlined.ThumbUp,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = formatViewCount(likeCount), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/**
 * The related-videos list: a header followed by one compact [RelatedVideoRow] per video. Rendered
 * by [PlayerScreen] as a sibling of (not nested inside) [VideoInfoPanel] -- see that composable's
 * class doc for why, and for the page-order this ordering matches.
 *
 * Tapping a row invokes [onVideoClick] with the full related [Video] (not just its id) so the
 * caller can record it into watch history with real metadata before navigating -- "the same rich
 * navigation" every other entry point into the player already gets via
 * `com.nourtube.app.VideoActionsViewModel.recordAndPlay`. The 3-dot button invokes [onVideoOptions]
 * with the same [Video], which callers wire to that identical global per-video options sheet.
 *
 * The header also carries Round 5 Task 10's GreenTuber-style "Auto-queue" switch ([autoQueueEnabled]/
 * [onToggleAutoQueue]) -- matching the reference UI's own "Selections by track / Auto-queue" row,
 * which likewise sits directly on the related-videos header rather than in the settings sheet. When
 * on and playback ends with the user's play queue empty, the player auto-advances to the top
 * related video instead of just stopping; see `com.nourtube.app.PlayerLibraryBridge.advanceToNext`'s
 * doc for the full precedence rule against the explicit play queue. It's placed here, gated behind
 * this same `relatedVideos.isNotEmpty()` check [PlayerScreen] already applies before rendering this
 * whole section, rather than always-visible somewhere else on the panel: the toggle only ever has
 * an effect when a related-videos list actually exists to advance into, so hiding it whenever that
 * list is empty (still loading, or a video NewPipeExtractor returned none for) keeps it from
 * promising a behavior that can't fire yet.
 */
@Composable
fun RelatedVideosSection(
    relatedVideos: List<Video>,
    onVideoClick: (Video) -> Unit,
    onVideoOptions: (Video) -> Unit,
    autoQueueEnabled: Boolean,
    onToggleAutoQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.player_related_videos),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(text = stringResource(R.string.player_auto_queue), style = MaterialTheme.typography.labelLarge)
            Spacer(modifier = Modifier.width(8.dp))
            Switch(checked = autoQueueEnabled, onCheckedChange = { onToggleAutoQueue() })
        }
        Spacer(modifier = Modifier.height(8.dp))
        relatedVideos.forEach { video ->
            RelatedVideoRow(
                video = video,
                onClick = { onVideoClick(video) },
                onOptionsClick = { onVideoOptions(video) },
            )
        }
    }
}

/** A compact related-video row: a [RELATED_THUMBNAIL_WIDTH]-wide thumbnail, title, channel + views•age, and a 3-dot overflow button. */
@Composable
private fun RelatedVideoRow(
    video: Video,
    onClick: () -> Unit,
    onOptionsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Round 24: thumbnail with a duration badge, like the home cards + YouTube.
        Box(
            modifier = Modifier
                .width(RELATED_THUMBNAIL_WIDTH)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (video.durationSeconds > 0) {
                Text(
                    text = formatVideoDuration(video.durationSeconds),
                    color = androidx.compose.ui.graphics.Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(
                            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.75f),
                            RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
            )
            Text(
                text = relatedVideoSubtitle(video),
                style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onOptionsClick) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.player_video_options))
        }
    }
}

/**
 * Builds "channelName • N views • age" for [RelatedVideoRow], omitting whichever optional parts are
 * unavailable. `@Composable` for the same reason as [viewsAndAgeText].
 */
@Composable
private fun relatedVideoSubtitle(video: Video): String {
    val parts = mutableListOf(video.channelName)
    video.viewCount?.let { parts += stringResource(R.string.player_views, formatViewCount(it)) }
    readableUploadText(video.uploadedText)?.let { parts += it }
    // NourTube2: bidi-isolate each part so Arabic and Latin segments keep their own order.
    return parts.joinToString(" \u2022 ") { "\u2068$it\u2069" }
}
