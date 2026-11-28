package com.animeh.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * AnimehTok, over the wire.
 *
 * A short is not a [WorkDto] and deliberately shares nothing with one. The
 * manga reader was built the other way — a chapter is an episode row — and
 * that bought a great deal for free, at the cost of every "watched" number
 * being wrong until each query learned to say `kind`. This shelf does not take
 * that trade: its own tables on the server, its own shapes here, its own
 * numbers on the profile.
 */

@Serializable
data class ShortDto(
    val id: Long = 0,
    val slug: String = "",
    val description: String = "",
    /** Parsed out of the description by the server, in the order written. */
    val tags: List<String> = emptyList(),
    @SerialName("video_url") val videoUrl: String = "",
    @SerialName("cover_url") val coverUrl: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    /**
     * How the uploader wants it to meet the edge of the screen: `original` to
     * keep the whole frame, `fill` to cover the screen and let the sides go.
     * See `ShortsRepository.FIT_*`.
     */
    @SerialName("fit_mode") val fitMode: String = "original",
    @Serializable(with = LenientBoolean::class) val adult: Boolean = false,
    @Serializable(with = LenientBoolean::class) val published: Boolean = true,
    @SerialName("view_count") val viewCount: Long = 0,
    @SerialName("like_count") val likeCount: Long = 0,
    @SerialName("comment_count") val commentCount: Long = 0,
    @SerialName("save_count") val saveCount: Long = 0,
    @SerialName("repost_count") val repostCount: Long = 0,
    @Serializable(with = LenientBoolean::class) val liked: Boolean = false,
    @Serializable(with = LenientBoolean::class) val saved: Boolean = false,
    @Serializable(with = LenientBoolean::class) val reposted: Boolean = false, // SÖZLEŞME BEKLİYOR (B3)
    @Serializable(with = LenientBoolean::class) val pinned: Boolean = false,
    @SerialName("pinned_at") val pinnedAt: String? = null,
    /** Raw server privacy string; normalise on the client with `DraftMapper.normalisePrivacy`. */
    val privacy: String = "everyone",
    @SerialName("allow_comments") @Serializable(with = LenientBoolean::class) val allowComments: Boolean = true,
    @SerialName("allow_stitch") @Serializable(with = LenientBoolean::class) val allowStitch: Boolean = true,
    @SerialName("allow_download") @Serializable(with = LenientBoolean::class) val allowDownload: Boolean = true,
    @SerialName("cover_text") val coverText: String = "",
    @SerialName("stitch_of") val stitchOf: Long = 0,
    /** The video this one stitched from; null when it is not a stitch or the source is gone. */
    @SerialName("stitch_source") val stitchSource: ShortStitchSourceDto? = null,
    @SerialName("publish_at") val publishAt: String = "",
    @SerialName("created_at") val createdAt: String = "",
    val creator: ShortCreatorDto = ShortCreatorDto(),
    @Serializable(with = LenientBoolean::class) val following: Boolean = false,
    @SerialName("is_mine") @Serializable(with = LenientBoolean::class) val isMine: Boolean = false,
    val sound: ShortSoundDto? = null,
)

@Serializable
data class ShortStitchSourceDto(
    val id: Long = 0,
    val slug: String = "",
    val creator: ShortCreatorDto = ShortCreatorDto(),
)

@Serializable
data class ShortCreatorDto(
    val id: Long = 0,
    val username: String = "",
    @SerialName("display_name") val displayName: String = "",
    val avatar: String = "",
    /** What they wrote about themselves, on AnimehTok only. */
    val bio: String = "",
    /** One link under it. Empty unless the server kept it: http and https only. */
    val link: String = "",
    @SerialName("liked_public") @Serializable(with = LenientBoolean::class) val likedPublic: Boolean = true,
    @SerialName("profile_views") @Serializable(with = LenientBoolean::class) val profileViews: Boolean = true,
)

/**
 * One thing somebody else did to you.
 *
 * Derived on the server from the follow, like and comment tables rather than
 * stored, so [kind] is the only thing that says which it was.
 */
@Serializable
data class ShortNotificationDto(
    /** `follow`, `like`, `comment`, `mention`, `repost`, `comment_reply`, `comment_like`, `pin`, `scheduled_live`. */
    val kind: String = "",
    val actor: ShortCreatorDto = ShortCreatorDto(),
    @SerialName("short_id") val shortId: Long = 0,
    /** The comment itself, when it was one. */
    val body: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @Serializable(with = LenientBoolean::class) val unread: Boolean = false,
)

@Serializable
data class ShortNotificationListDto(
    val items: List<ShortNotificationDto> = emptyList(),
    val unread: Int = 0,
)

@Serializable
data class ShortProfileRequest(
    val bio: String = "",
    val link: String = "",
    @SerialName("liked_public") val likedPublic: Boolean? = null,
    @SerialName("profile_views") val profileViews: Boolean? = null,
)

/**
 * A sound.
 *
 * It has no file of its own: it is the audio of the video it came from, and
 * [originId] is the video the sound page plays. Storing a second copy of the
 * same bytes would double the storage bill for nothing.
 */
@Serializable
data class ShortSoundDto(
    val id: Long = 0,
    val title: String = "",
    val author: String = "",
    @SerialName("use_count") val useCount: Long = 0,
    @SerialName("origin_id") val originId: Long = 0,
    @SerialName("cover_url") val coverUrl: String = "",
    /** The signed-in account made this sound (its first video is theirs). */
    @SerialName("is_mine") @Serializable(with = LenientBoolean::class) val isMine: Boolean = false,
    /** Sent only on the sound page: whether this account may rename it. */
    @SerialName("can_rename") @Serializable(with = LenientBoolean::class) val canRename: Boolean = false,
)

@Serializable
data class RenameSoundRequest(val title: String)

@Serializable
data class ShortSoundEnvelopeDto(val sound: ShortSoundDto = ShortSoundDto())

@Serializable
data class ShortFeedDto(
    val items: List<ShortDto> = emptyList(),
    val tab: String = "foryou",
)

@Serializable
data class ShortCommentDto(
    val id: Long = 0,
    @SerialName("short_id") val shortId: Long = 0,
    @SerialName("parent_id") val parentId: Long = 0,
    val body: String = "",
    @SerialName("like_count") val likeCount: Long = 0,
    @SerialName("reply_count") val replyCount: Long = 0,
    @Serializable(with = LenientBoolean::class) val liked: Boolean = false,
    @Serializable(with = LenientBoolean::class) val pinned: Boolean = false,
    /** Only ever the viewer's own; no count is shown. */
    @Serializable(with = LenientBoolean::class) val disliked: Boolean = false,
    @SerialName("creator_liked") @Serializable(with = LenientBoolean::class) val creatorLiked: Boolean = false,
    @SerialName("is_creator") @Serializable(with = LenientBoolean::class) val isCreator: Boolean = false,
    @SerialName("is_mine") @Serializable(with = LenientBoolean::class) val isMine: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
    val author: ShortCreatorDto = ShortCreatorDto(),
)

@Serializable
data class ShortCommentListDto(
    val items: List<ShortCommentDto> = emptyList(),
    val total: Long = 0,
    @SerialName("comments_enabled") @Serializable(with = LenientBoolean::class) val commentsEnabled: Boolean = true,
)

@Serializable
data class ShortTagDto(
    val tag: String = "",
    val key: String = "",
    val count: Int = 0,
)

@Serializable
data class ShortTagListDto(val items: List<ShortTagDto> = emptyList())

@Serializable
data class ShortTagPageDto(
    val tag: String = "",
    val key: String = "",
    val count: Int = 0,
    val items: List<ShortDto> = emptyList(),
)

@Serializable
data class ShortSoundPageDto(
    val sound: ShortSoundDto = ShortSoundDto(),
    val items: List<ShortDto> = emptyList(),
)

@Serializable
data class ShortCreatorPageDto(
    val creator: ShortCreatorDto = ShortCreatorDto(),
    val stats: ShortStatsDto = ShortStatsDto(),
    @Serializable(with = LenientBoolean::class) val following: Boolean = false,
    @SerialName("is_self") @Serializable(with = LenientBoolean::class) val isSelf: Boolean = false,
    val items: List<ShortDto> = emptyList(),
)

/**
 * The AnimehTok numbers.
 *
 * Its own block in its own units, beside the anime and manga ones rather than
 * added into them. Nothing here is watch time and nothing here is worth a
 * point: scrolling a feed is not watching an episode.
 */
@Serializable
data class ShortStatsDto(
    val videos: Int = 0,
    @SerialName("likes_received") val likesReceived: Long = 0,
    @SerialName("likes_given") val likesGiven: Long = 0,
    val views: Long = 0,
    val comments: Long = 0,
    val followers: Int = 0,
    val following: Int = 0,
)

@Serializable
data class ShortStatsEnvelopeDto(
    val stats: ShortStatsDto = ShortStatsDto(),
    val creator: ShortCreatorDto = ShortCreatorDto(),
)

@Serializable
data class ShortListDto(val items: List<ShortDto> = emptyList())

@Serializable
data class ShortPageDto(
    val items: List<ShortDto> = emptyList(),
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

@Serializable
data class ShortSearchDto(
    val videos: List<ShortDto> = emptyList(),
    val tags: List<ShortTagDto> = emptyList(),
    val sounds: List<ShortSoundDto> = emptyList(),
    val creators: List<ShortCreatorResultDto> = emptyList(),
    // SÖZLEŞME BEKLİYOR (A6): type=top|videos|users|sounds|tags + offset sayfalama
    val type: String = "top",
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

@Serializable
data class ShortCreatorResultDto(
    val creator: ShortCreatorDto = ShortCreatorDto(),
    val stats: ShortStatsDto = ShortStatsDto(),
)

@Serializable
data class ShortFollowDto(
    @Serializable(with = LenientBoolean::class) val following: Boolean = false,
    val stats: ShortStatsDto = ShortStatsDto(),
)

/* ── B6: Şikâyet ve moderasyon kuyruğu (sözleşme: 2026-11-27-tok-api-sozlesme-kutuphane.md) ── */

@Serializable
data class ShortReportRequest(
    val reason: String,
    val note: String = "",
)

@Serializable
data class ShortReportSubmitDto(
    val id: Long = 0,
    @SerialName("target_kind") val targetKind: String = "",
    @SerialName("target_id") val targetId: Long = 0,
    val reason: String = "",
    val note: String = "",
    val status: String = "open",
    @Serializable(with = LenientBoolean::class) val created: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class ShortReportTargetDto(
    val id: Long = 0,
    val slug: String = "",
    @SerialName("cover_url") val coverUrl: String = "",
    val description: String = "",
    @SerialName("creator_name") val creatorName: String = "",
    @SerialName("short_id") val shortId: Long = 0,
    val body: String = "",
    @SerialName("author_name") val authorName: String = "",
)

@Serializable
data class ShortReportItemDto(
    val id: Long = 0,
    @SerialName("reporter_id") val reporterId: Long = 0,
    val reporter: ShortCreatorDto = ShortCreatorDto(),
    @SerialName("target_kind") val targetKind: String = "",
    @SerialName("target_id") val targetId: Long = 0,
    val target: ShortReportTargetDto? = null,
    val reason: String = "",
    val note: String = "",
    val status: String = "open",
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class AdminShortReportListDto(
    val items: List<ShortReportItemDto> = emptyList(),
    val total: Int = 0,
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

@Serializable
data class ShortReportResolveRequest(
    val action: String,
)

@Serializable
data class ShortReportResolveDto(
    @Serializable(with = LenientBoolean::class) val ok: Boolean = false,
    val action: String = "",
    val status: String = "",
    @SerialName("target_kind") val targetKind: String = "",
    @SerialName("target_id") val targetId: Long = 0,
    @SerialName("closed_count") val closedCount: Int = 0,
)

/* ── B7: Profil kütüphanesi (sözleşme: 2026-11-27-tok-api-sozlesme-kutuphane.md) ── */

@Serializable
data class ShortLikedPageDto(
    val items: List<ShortDto> = emptyList(),
    @SerialName("is_public") @Serializable(with = LenientBoolean::class) val isPublic: Boolean = false,
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

@Serializable
data class ShortPinDto(
    @Serializable(with = LenientBoolean::class) val pinned: Boolean = false,
    @SerialName("pinned_at") val pinnedAt: String? = null,
    @SerialName("pinned_count") val pinnedCount: Int = 0,
)

@Serializable
data class ShortCollectionDto(
    val id: Long = 0,
    @SerialName("user_id") val userId: Long = 0,
    val name: String = "",
    @SerialName("is_public") @Serializable(with = LenientBoolean::class) val isPublic: Boolean = false,
    @SerialName("item_count") val itemCount: Int = 0,
    @Serializable(with = LenientBoolean::class) val contains: Boolean = false,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class ShortCollectionListDto(
    val items: List<ShortCollectionDto> = emptyList(),
)

@Serializable
data class ShortCollectionCreateRequest(
    val name: String,
    @SerialName("is_public") val isPublic: Boolean = false,
)

@Serializable
data class ShortCollectionUpdateRequest(
    val name: String? = null,
    @SerialName("is_public") val isPublic: Boolean? = null,
)

@Serializable
data class ShortCollectionItemMutationDto(
    @Serializable(with = LenientBoolean::class) val ok: Boolean = false,
    @SerialName("collection_id") val collectionId: Long = 0,
    @SerialName("short_id") val shortId: Long = 0,
    @SerialName("item_count") val itemCount: Int = 0,
)

@Serializable
data class ShortCollectionPageDto(
    val collection: ShortCollectionDto = ShortCollectionDto(),
    val items: List<ShortDto> = emptyList(),
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

@Serializable
data class ShortPlaylistDto(
    val id: Long = 0,
    @SerialName("user_id") val userId: Long = 0,
    val name: String = "",
    @SerialName("item_count") val itemCount: Int = 0,
    @SerialName("created_at") val createdAt: String = "",
)

@Serializable
data class ShortPlaylistListDto(
    val items: List<ShortPlaylistDto> = emptyList(),
)

@Serializable
data class ShortPlaylistCreateRequest(
    val name: String,
)

@Serializable
data class ShortPlaylistItemRequest(
    @SerialName("short_id") val shortId: Long,
    val position: Int? = null,
)

@Serializable
data class ShortPlaylistItemMutationDto(
    @Serializable(with = LenientBoolean::class) val ok: Boolean = false,
    @SerialName("playlist_id") val playlistId: Long = 0,
    @SerialName("short_id") val shortId: Long = 0,
    val position: Int = 0,
    @SerialName("item_count") val itemCount: Int = 0,
)

@Serializable
data class ShortPlaylistPageDto(
    val playlist: ShortPlaylistDto = ShortPlaylistDto(),
    val items: List<ShortDto> = emptyList(),
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

@Serializable
data class ShortProfileViewRecordDto(
    @Serializable(with = LenientBoolean::class) val recorded: Boolean = false,
    val day: String = "",
)

@Serializable
data class ShortProfileViewItemDto(
    val viewer: ShortCreatorDto = ShortCreatorDto(),
    val day: String = "",
)

@Serializable
data class ShortProfileViewsDto(
    @Serializable(with = LenientBoolean::class) val enabled: Boolean = false,
    val items: List<ShortProfileViewItemDto> = emptyList(),
    @SerialName("has_more") @Serializable(with = LenientBoolean::class) val hasMore: Boolean = false,
)

/* ── SÖZLEŞME BEKLİYOR: A6 / B4 / B5 / B8 / C1 / C2 DTO'ları ────────── */

// SÖZLEŞME BEKLİYOR (A6): GET /shorts/explore
@Serializable
data class ShortExploreTagDto(
    val tag: String = "",
    val items: List<ShortDto> = emptyList(),
)

// SÖZLEŞME BEKLİYOR (A6): GET /shorts/explore
@Serializable
data class ShortExploreDto(
    val tags: List<ShortExploreTagDto> = emptyList(),
    val items: List<ShortDto> = emptyList(),
)

// SÖZLEŞME BEKLİYOR (B4): GET /shorts/{id}/download
@Serializable
data class ShortDownloadDto(
    val url: String = "",
    @SerialName("expires_at") val expiresAt: String = "",
)

// SÖZLEŞME BEKLİYOR (B5): GET /me/shorts/blocked
@Serializable
data class ShortBlockedListDto(
    val items: List<ShortCreatorDto> = emptyList(),
)

// SÖZLEŞME BEKLİYOR (B8): GET /shorts/users/suggest?q=
@Serializable
data class ShortUserSuggestListDto(
    val items: List<ShortCreatorDto> = emptyList(),
)

// SÖZLEŞME BEKLİYOR (C1): POST /shorts/events
@Serializable
data class ShortWatchEventItemRequest(
    @SerialName("short_id") val shortId: Long,
    @SerialName("watched_ms") val watchedMs: Long,
    @SerialName("duration_ms") val durationMs: Long,
    val loops: Int,
)

// SÖZLEŞME BEKLİYOR (C1): POST /shorts/events
@Serializable
data class ShortWatchEventsRequest(
    val events: List<ShortWatchEventItemRequest>,
)

// SÖZLEŞME BEKLİYOR (C2): GET|POST /me/shorts/keyword-filters
@Serializable
data class ShortKeywordFilterDto(
    val id: Long = 0,
    val keyword: String = "",
    @SerialName("created_at") val createdAt: String = "",
)

// SÖZLEŞME BEKLİYOR (C2): GET /me/shorts/keyword-filters
@Serializable
data class ShortKeywordFilterListDto(
    val items: List<ShortKeywordFilterDto> = emptyList(),
)

// SÖZLEŞME BEKLİYOR (C2): POST /me/shorts/keyword-filters
@Serializable
data class ShortKeywordFilterRequest(
    val keyword: String,
)

/* ── Requests ────────────────────────────────────────────────────────── */

@Serializable
data class ShortUploadBeginRequest(
    val filename: String,
    val size: Long,
    @SerialName("content_type") val contentType: String = "video/mp4",
    /**
     * Sent up front because the slug is derived from it.
     *
     * The slug is the file name in the bucket and the video's address, and
     * neither is the phone's to choose.
     */
    val description: String = "",
)

/**
 * The upload plan, plus the slug the server picked.
 *
 * Shaped like [UploadBeginDto] because it is the same B2 multipart plan, but
 * it is its own type: this one carries the slug and lives outside the
 * envelope the storage endpoints wrap theirs in.
 */
@Serializable
data class ShortUploadPlanDto(
    val key: String = "",
    @SerialName("upload_id") val uploadId: String = "",
    @SerialName("part_size") val partSize: Long = 0,
    val parts: List<UploadPartDto> = emptyList(),
    val slug: String = "",
)

@Serializable
data class ShortUploadCompleteRequest(
    val key: String,
    @SerialName("upload_id") val uploadId: String,
    val slug: String,
    val parts: List<UploadedPartDto>,
    val description: String = "",
    @SerialName("duration_ms") val durationMs: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val size: Long = 0,
    @SerialName("sound_title") val soundTitle: String = "",
    @SerialName("sound_id") val soundId: Long = 0,
    val adult: Boolean = false,
    @SerialName("fit_mode") val fitMode: String = "original",
    val privacy: String = "everyone",
    @SerialName("allow_comments") val allowComments: Boolean = true,
    @SerialName("allow_stitch") val allowStitch: Boolean = true,
    @SerialName("allow_download") val allowDownload: Boolean = true,
    @SerialName("cover_text") val coverText: String = "",
    @SerialName("publish_at") val publishAt: String? = null,
    @SerialName("stitch_of") val stitchOf: Long = 0,
)

@Serializable
data class ShortCommentRequest(
    val body: String,
    val parent: Long = 0,
)

@Serializable
data class ShortUpdateRequest(
    val description: String? = null,
    val privacy: String? = null,
    @SerialName("allow_comments") val allowComments: Boolean? = null,
    @SerialName("allow_stitch") val allowStitch: Boolean? = null,
    @SerialName("allow_download") val allowDownload: Boolean? = null,
    @SerialName("cover_text") val coverText: String? = null,
    @SerialName("publish_at") val publishAt: String? = null,
    @SerialName("sound_id") val soundId: Long? = null,
    @SerialName("stitch_of") val stitchOf: Long? = null,
)

/**
 * Every video, for a moderator.
 *
 * Its own envelope because this one carries a total: the moderation list pages
 * through everything ever uploaded, and the feed never does.
 */
@Serializable
data class AdminShortListDto(
    val items: List<ShortDto> = emptyList(),
    val total: Int = 0,
)
