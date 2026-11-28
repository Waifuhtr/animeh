package com.animeh.app.data.remote

import com.animeh.app.data.remote.dto.*
import com.animeh.app.domain.KIND_ANIME
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.*

/**
 * The backend, as Kotlin.
 *
 * Split into three interfaces rather than one because they differ in what they
 * require: [PublicApi] works signed out, [UserApi] needs a session, and
 * [AdminApi] needs the capability. Keeping them apart makes it obvious at a
 * call site which one is in play — and the server enforces all three
 * independently, so this split is documentation, not security.
 *
 * Every method returns `Response<T>` rather than `T`, so the error body is
 * available to [ApiErrorMapper] instead of arriving as an exception with the
 * server's own message thrown away.
 */
interface PublicApi {

    /** Custom emojis, for chat, reactions and reviews. */
    @GET("emojis")
    suspend fun emojis(): Response<EmojiListDto>

    /** Every series still coming out, under the weekday it usually does. */
    @GET("catalog/schedule")
    suspend fun schedule(): Response<ScheduleDto>


    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Response<SessionDto>

    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): Response<RegisterResultDto>

    @POST("auth/verify-email")
    suspend fun verifyEmail(@Body body: VerifyEmailRequest): Response<SessionDto>

    @POST("auth/verify-email/resend")
    suspend fun resendCode(@Body body: ResendCodeRequest): Response<VerificationDto>

    @POST("auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): Response<SessionDto>

    @POST("auth/password/forgot")
    suspend fun forgotPassword(@Body body: ForgotPasswordRequest): Response<OkDto>

    @GET("catalog/home")
    suspend fun home(): Response<HomeDto>

    @GET("catalog/works")
    suspend fun works(
        @Query("search") search: String? = null,
        /** "anime" unless asked; every screen that predates manga is unchanged. */
        @Query("kind") kind: String? = null,
        @Query("genre") genre: String? = null,
        /** TV / Movie / OVA / ONA / Special, or a manga's own kind. */
        @Query("format") format: String? = null,
        @Query("year") year: Int? = null,
        @Query("season") season: String? = null,
        @Query("status") status: String? = null,
        @Query("min_score") minScore: Double? = null,
        @Query("sort") sort: String = "recent",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
    ): Response<WorkListDto>

    /** Accepts an id or a slug, so a deep link and an internal reference are
     *  the same call. */
    @GET("catalog/works/{id}")
    suspend fun work(@Path("id") id: String): Response<WorkDto>

    /**
     * Titles near this one, ranked by shared genres.
     *
     * Id or slug, like [work]: the page that draws this row was opened by
     * whichever of the two the caller had.
     */
    @GET("catalog/works/{id}/similar")
    suspend fun similar(
        @Path("id") id: String,
        @Query("limit") limit: Int = 12,
    ): Response<WorkListDto>

    @GET("catalog/works/{id}/episodes")
    suspend fun episodes(
        @Path("id") workId: Long,
        @Query("season") season: Int = 0,
    ): Response<EpisodeListDto>

    @GET("catalog/genres")
    suspend fun genres(
        /** Anime and manga do not share a vocabulary, so neither does this list. */
        @Query("kind") kind: String? = null,
    ): Response<GenreListDto>

    /* ── AnimehTok ───────────────────────────────────────────────────── */

    /**
     * The swipe feed.
     *
     * Readable signed out, like the catalogue: a wall in front of the first
     * video is a wall in front of the reason to make an account. Signing in
     * is what the like button needs.
     */
    @GET("shorts/feed")
    suspend fun shortsFeed(
        @Query("tab") tab: String = "foryou",
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 10,
    ): Response<ShortFeedDto>

    @GET("shorts/{id}")
    suspend fun short(@Path("id") id: Long): Response<ShortDto>

    @GET("shorts/{id}/comments")
    suspend fun shortComments(
        @Path("id") id: Long,
        @Query("parent") parent: Long = 0,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 20,
        @Query("sort") sort: String = "top",
    ): Response<ShortCommentListDto>

    @GET("shorts/tags/{tag}")
    suspend fun shortTag(
        @Path("tag") tag: String,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortTagPageDto>

    @GET("shorts/tags")
    suspend fun trendingShortTags(): Response<ShortTagListDto>

    @GET("shorts/sounds/{id}")
    suspend fun shortSound(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortSoundPageDto>

    @GET("shorts/users/{id}")
    suspend fun shortCreator(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortCreatorPageDto>

    @GET("shorts/search")
    suspend fun searchShorts(
        @Query("q") query: String,
        // SÖZLEŞME BEKLİYOR (A6): type=top|videos|users|sounds|tags + offset
        @Query("type") type: String = "top",
        @Query("offset") offset: Int = 0,
    ): Response<ShortSearchDto>

    /** A view counts whether or not anybody is signed in. */
    @POST("shorts/{id}/view")
    suspend fun countShortView(@Path("id") id: Long): Response<OkDto>

    // SÖZLEŞME BEKLİYOR (A6)
    @GET("shorts/explore")
    suspend fun shortsExplore(): Response<ShortExploreDto>

    // SÖZLEŞME BEKLİYOR (B3)
    @GET("shorts/by-slug/{slug}")
    suspend fun shortBySlug(@Path("slug") slug: String): Response<ShortDto>

    // SÖZLEŞME BEKLİYOR (B3)
    @GET("shorts/users/{id}/reposts")
    suspend fun userRepostedShorts(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortPageDto>

    // SÖZLEŞME BEKLİYOR (B4)
    @GET("shorts/{id}/download")
    suspend fun shortDownload(@Path("id") id: Long): Response<ShortDownloadDto>

    // SÖZLEŞME BEKLİYOR (C1): oturumsuz → yalnız view_count, oturumlu → izleme olayları
    @POST("shorts/events")
    suspend fun sendShortEvents(@Body body: ShortWatchEventsRequest): Response<OkDto>

    /* ── AnimehTok B7 (sözleşme: 2026-11-27-tok-api-sozlesme-kutuphane.md) ── */

    @GET("shorts/users/{id}/videos")
    suspend fun userShortVideos(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
        @Query("visibility") visibility: String = "all",
    ): Response<ShortPageDto>

    @GET("shorts/users/{id}/liked")
    suspend fun userLikedShorts(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortLikedPageDto>

    @GET("shorts/users/{id}/collections")
    suspend fun userShortCollections(@Path("id") id: Long): Response<ShortCollectionListDto>

    @GET("shorts/users/{id}/playlists")
    suspend fun userShortPlaylists(@Path("id") id: Long): Response<ShortPlaylistListDto>

    @GET("shorts/collections/{id}")
    suspend fun shortCollection(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortCollectionPageDto>

    @GET("shorts/playlists/{id}")
    suspend fun shortPlaylist(
        @Path("id") id: Long,
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 30,
    ): Response<ShortPlaylistPageDto>

    @GET("announcements")
    suspend fun announcements(): Response<AnnouncementListDto>

    /** The labels the catalog's stored values are shown under. */
    @GET("terms")
    suspend fun terms(): Response<TermsDto>

    /** Reviews are readable signed out; only writing needs an account. */
    @GET("works/{id}/reviews")
    suspend fun reviews(
        @Path("id") workId: Long,
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
        @Query("sort") sort: String = "useful",
    ): Response<ReviewListDto>

    /**
     * Where the backend says clients should be talking to it.
     *
     * Asked on the way past rather than configured: when the site moves, the
     * old install answers this with the new address once, and every phone
     * follows without anyone typing anything.
     */
    @GET("config")
    suspend fun clientConfig(): Response<ClientConfigDto>

    /** Readable signed out, so a profile link shared outside the app works. */
    @GET("users/{id}")
    suspend fun profile(@Path("id") userId: Long): Response<PublicProfileDto>

    /**
     * The standings, readable signed out for the same reason as the catalogue:
     * everything in the payload is already on a public profile.
     */
    @GET("leaderboard")
    suspend fun leaderboard(
        @Query("metric") metric: String,
        @Query("limit") limit: Int = 25,
    ): Response<LeaderboardDto>
}

interface UserApi {

    @POST("shorts/sounds/{id}/rename")
    suspend fun renameShortSound(@Path("id") id: Long, @Body body: RenameSoundRequest): Response<ShortSoundEnvelopeDto>

    /** What friends watched and read in the last two weeks. */
    @GET("social/activity")
    suspend fun activity(): Response<ActivityListDto>

    @GET("me/privacy")
    suspend fun privacy(): Response<PrivacyDto>

    @POST("me/privacy")
    suspend fun setPrivacy(@Body body: PrivacyRequest): Response<PrivacyDto>

    /** This month or this year, in numbers. */
    @GET("me/recap")
    suspend fun recap(@Query("period") period: String): Response<RecapDto>


    @POST("auth/logout")
    suspend fun logout(): Response<OkDto>

    @POST("fonts/wanted")
    suspend fun reportWantedFonts(@Body body: WantedFontsRequest): Response<WantedFontsResultDto>

    @POST("auth/password/change")
    suspend fun changePassword(@Body body: ChangePasswordRequest): Response<SessionDto>

    @GET("me")
    suspend fun profile(): Response<ProfileDto>

    @PUT("me")
    suspend fun updateProfile(@Body body: UpdateProfileRequest): Response<UserEnvelopeDto>

    @GET("me/settings")
    suspend fun settings(): Response<SettingsEnvelopeDto>

    @POST("me/settings")
    suspend fun saveSettings(@Body body: AppSettingsDto): Response<SettingsEnvelopeDto>

    @GET("me/library")
    suspend fun library(
        @Query("list") list: String = "favorite",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
    ): Response<WorkListDto>

    @POST("me/library/{workId}")
    suspend fun addToLibrary(
        @Path("workId") workId: Long,
        @Query("list") list: String = "favorite",
    ): Response<OkDto>

    @DELETE("me/library/{workId}")
    suspend fun removeFromLibrary(
        @Path("workId") workId: Long,
        @Query("list") list: String = "favorite",
    ): Response<OkDto>

    @GET("me/history")
    suspend fun history(
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
    ): Response<HistoryListDto>

    @POST("me/history")
    suspend fun recordProgress(@Body body: ProgressRequest): Response<OkDto>

    @DELETE("me/history")
    suspend fun clearHistory(): Response<OkDto>

    @DELETE("me/history/{episodeId}")
    suspend fun forgetEpisode(@Path("episodeId") episodeId: Long): Response<OkDto>

    @GET("me/continue")
    suspend fun continueWatching(): Response<HistoryListDto>

    @GET("episodes/{id}/play")
    suspend fun play(@Path("id") episodeId: Long): Response<PlaybackDto>

    /** The reader's payload: every page, and every address for each of them. */
    @GET("chapters/{id}/pages")
    suspend fun chapterPages(@Path("id") chapterId: Long): Response<ChapterPagesDto>

    /** A novel chapter: its text, and an address for each picture in it. */
    @GET("chapters/{id}/text")
    suspend fun chapterText(@Path("id") chapterId: Long): Response<ChapterTextDto>

    @POST("works/{id}/reviews")
    suspend fun saveReview(
        @Path("id") workId: Long,
        @Body body: ReviewRequest,
    ): Response<ReviewEnvelopeDto>

    @DELETE("reviews/{id}")
    suspend fun deleteReview(@Path("id") reviewId: Long): Response<OkDto>

    @POST("reviews/{id}/vote")
    suspend fun voteReview(
        @Path("id") reviewId: Long,
        @Body body: VoteRequest,
    ): Response<ReviewEnvelopeDto>

    @POST("reviews/{id}/report")
    suspend fun reportReview(
        @Path("id") reviewId: Long,
        @Body body: ReportRequest,
    ): Response<ReportResultDto>

    /**
     * The picture goes up as the raw bytes rather than multipart: there is one
     * file and the phone already holds it.
     */
    @POST("me/avatar")
    suspend fun uploadAvatar(@Body body: RequestBody): Response<AvatarDto>

    @POST("me/favorite-work")
    suspend fun setFavoriteWork(@Body body: FavoriteWorkRequest): Response<FavoriteWorkResponse>

    @POST("me/profile-visibility")
    suspend fun setProfileVisibility(@Body body: VisibilityRequest): Response<VisibilityRequest>

    @POST("me/devices")
    suspend fun registerDevice(@Body body: DeviceRequest): Response<OkDto>

    @HTTP(method = "DELETE", path = "me/devices", hasBody = true)
    suspend fun forgetDevice(@Body body: DeviceRequest): Response<OkDto>

    @GET("me/friends")
    suspend fun friends(): Response<FriendsDto>

    @POST("me/friends/requests")
    suspend fun requestFriend(@Body body: FriendRequestBody): Response<OkDto>

    @POST("me/friends/{id}")
    suspend fun acceptFriend(@Path("id") userId: Long): Response<OkDto>

    @DELETE("me/friends/{id}")
    suspend fun removeFriend(@Path("id") userId: Long): Response<OkDto>

    @GET("rooms")
    suspend fun rooms(): Response<RoomsDto>

    @POST("rooms")
    suspend fun createRoom(@Body body: CreateRoomRequest): Response<RoomDto>

    @GET("rooms/{code}")
    suspend fun room(@Path("code") code: String): Response<RoomDto>

    @POST("rooms/{code}/join")
    suspend fun joinRoom(@Path("code") code: String): Response<RoomDto>

    @DELETE("rooms/{code}")
    suspend fun closeRoom(@Path("code") code: String): Response<OkDto>

    @POST("rooms/{code}/invite")
    suspend fun invite(
        @Path("code") code: String,
        @Body body: InviteRequest,
    ): Response<InviteResultDto>

    @GET("me/points")
    suspend fun wallet(@Query("limit") limit: Int = 30): Response<WalletDto>

    @GET("frames")
    suspend fun frames(): Response<FrameShopDto>

    @POST("frames/{id}/buy")
    suspend fun buyFrame(@Path("id") id: Long): Response<FramePurchaseDto>

    @POST("me/frame")
    suspend fun equipFrame(@Body body: EquipFrameRequest): Response<EquipFrameDto>

    @POST("me/profile-theme")
    suspend fun setProfileTheme(@Body body: ProfileThemeRequest): Response<ThemeDto>

    /**
     * Tell friends to look at something.
     *
     * Arrives as a notification that opens the work, rather than a message in
     * a list nobody opens.
     */
    @POST("me/recommend")
    suspend fun recommend(@Body body: RecommendRequest): Response<RecommendResultDto>

    /* ── AnimehTok ───────────────────────────────────────────────────── */

    @POST("shorts/uploads")
    suspend fun beginShortUpload(@Body body: ShortUploadBeginRequest): Response<ShortUploadPlanDto>

    @POST("shorts/uploads/complete")
    suspend fun completeShortUpload(@Body body: ShortUploadCompleteRequest): Response<ShortDto>

    /**
     * The cover frame, as raw JPEG bytes.
     *
     * Small enough to come through the server, unlike the video: the phone
     * grabs a frame and puts it, and there is nothing to decode on the way.
     */
    @POST("shorts/{id}/cover")
    suspend fun uploadShortCover(
        @Path("id") id: Long,
        @Body body: RequestBody,
    ): Response<ShortDto>

    @PUT("shorts/{id}")
    suspend fun updateShort(@Path("id") id: Long, @Body body: ShortUpdateRequest): Response<ShortDto>

    @DELETE("shorts/{id}")
    suspend fun deleteShort(@Path("id") id: Long): Response<OkDto>

    @POST("shorts/{id}/like")
    suspend fun likeShort(@Path("id") id: Long): Response<ShortDto>

    @DELETE("shorts/{id}/like")
    suspend fun unlikeShort(@Path("id") id: Long): Response<ShortDto>

    @POST("shorts/{id}/save")
    suspend fun saveShort(@Path("id") id: Long): Response<ShortDto>

    @DELETE("shorts/{id}/save")
    suspend fun unsaveShort(@Path("id") id: Long): Response<ShortDto>

    @POST("shorts/{id}/comments")
    suspend fun addShortComment(
        @Path("id") id: Long,
        @Body body: ShortCommentRequest,
    ): Response<ShortCommentDto>

    @DELETE("shorts/comments/{id}")
    suspend fun deleteShortComment(@Path("id") id: Long): Response<OkDto>

    @POST("shorts/comments/{id}/like")
    suspend fun likeShortComment(@Path("id") id: Long): Response<ShortCommentDto>

    @DELETE("shorts/comments/{id}/like")
    suspend fun unlikeShortComment(@Path("id") id: Long): Response<ShortCommentDto>

    @POST("shorts/users/{id}/follow")
    suspend fun followCreator(@Path("id") id: Long): Response<ShortFollowDto>

    @DELETE("shorts/users/{id}/follow")
    suspend fun unfollowCreator(@Path("id") id: Long): Response<ShortFollowDto>

    @GET("me/shorts")
    suspend fun myShorts(
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortListDto>

    @GET("me/shorts/saved")
    suspend fun savedShorts(
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortListDto>

    @GET("me/shorts/stats")
    suspend fun myShortStats(): Response<ShortStatsEnvelopeDto>

    @GET("me/shorts/notifications")
    suspend fun myShortNotifications(
        // SÖZLEŞME BEKLİYOR (D1): kind=all|likes|comments|mentions|followers
        @Query("kind") kind: String = "all",
    ): Response<ShortNotificationListDto>

    @POST("me/shorts/notifications/seen")
    suspend fun markShortNotificationsSeen(): Response<ShortNotificationListDto>

    @GET("me/shorts/profile")
    suspend fun myShortProfile(): Response<ShortCreatorDto>

    @POST("me/shorts/profile")
    suspend fun saveShortProfile(@Body body: ShortProfileRequest): Response<ShortCreatorDto>

    /* ── AnimehTok B6 & B7 (sözleşme: 2026-11-27-tok-api-sozlesme-kutuphane.md) ── */

    @POST("shorts/{id}/report")
    suspend fun reportShort(
        @Path("id") id: Long,
        @Body body: ShortReportRequest,
    ): Response<ShortReportSubmitDto>

    @POST("shorts/comments/{id}/report")
    suspend fun reportShortComment(
        @Path("id") id: Long,
        @Body body: ShortReportRequest,
    ): Response<ShortReportSubmitDto>

    @POST("shorts/{id}/pin")
    suspend fun pinShort(@Path("id") id: Long): Response<ShortPinDto>

    @DELETE("shorts/{id}/pin")
    suspend fun unpinShort(@Path("id") id: Long): Response<ShortPinDto>

    @GET("me/shorts/collections")
    suspend fun myShortCollections(
        @Query("short_id") shortId: Long? = null,
    ): Response<ShortCollectionListDto>

    @POST("me/shorts/collections")
    suspend fun createShortCollection(@Body body: ShortCollectionCreateRequest): Response<ShortCollectionDto>

    @PUT("me/shorts/collections/{id}")
    suspend fun updateShortCollection(
        @Path("id") id: Long,
        @Body body: ShortCollectionUpdateRequest,
    ): Response<ShortCollectionDto>

    @DELETE("me/shorts/collections/{id}")
    suspend fun deleteShortCollection(@Path("id") id: Long): Response<OkDto>

    @POST("me/shorts/collections/{id}/items/{short}")
    suspend fun addShortCollectionItem(
        @Path("id") id: Long,
        @Path("short") shortId: Long,
    ): Response<ShortCollectionItemMutationDto>

    @DELETE("me/shorts/collections/{id}/items/{short}")
    suspend fun removeShortCollectionItem(
        @Path("id") id: Long,
        @Path("short") shortId: Long,
    ): Response<ShortCollectionItemMutationDto>

    @GET("me/shorts/playlists")
    suspend fun myShortPlaylists(): Response<ShortPlaylistListDto>

    @POST("me/shorts/playlists")
    suspend fun createShortPlaylist(@Body body: ShortPlaylistCreateRequest): Response<ShortPlaylistDto>

    @POST("me/shorts/playlists/{id}/items")
    suspend fun addShortPlaylistItem(
        @Path("id") id: Long,
        @Body body: ShortPlaylistItemRequest,
    ): Response<ShortPlaylistItemMutationDto>

    @DELETE("me/shorts/playlists/{id}/items/{short}")
    suspend fun removeShortPlaylistItem(
        @Path("id") id: Long,
        @Path("short") shortId: Long,
    ): Response<ShortPlaylistItemMutationDto>

    @POST("shorts/users/{id}/view-profile")
    suspend fun recordShortProfileView(@Path("id") id: Long): Response<ShortProfileViewRecordDto>

    @GET("me/shorts/profile-views")
    suspend fun myShortProfileViews(
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 30,
    ): Response<ShortProfileViewsDto>

    /* ── SÖZLEŞME BEKLİYOR: B3 / B5 / B8 / C2 / C3 ──────────────────── */

    // SÖZLEŞME BEKLİYOR (B3)
    @POST("shorts/{id}/repost")
    suspend fun repostShort(@Path("id") id: Long): Response<ShortDto>

    // SÖZLEŞME BEKLİYOR (B3)
    @DELETE("shorts/{id}/repost")
    suspend fun unrepostShort(@Path("id") id: Long): Response<ShortDto>

    // SÖZLEŞME BEKLİYOR (B5)
    @POST("shorts/users/{id}/block")
    suspend fun blockShortUser(@Path("id") id: Long): Response<OkDto>

    // SÖZLEŞME BEKLİYOR (B5)
    @DELETE("shorts/users/{id}/block")
    suspend fun unblockShortUser(@Path("id") id: Long): Response<OkDto>

    // SÖZLEŞME BEKLİYOR (B5)
    @GET("me/shorts/blocked")
    suspend fun blockedShortUsers(): Response<ShortBlockedListDto>

    // SÖZLEŞME BEKLİYOR (B8)
    @POST("shorts/comments/{id}/pin")
    suspend fun pinShortComment(@Path("id") id: Long): Response<ShortCommentDto>

    // SÖZLEŞME BEKLİYOR (B8)
    @DELETE("shorts/comments/{id}/pin")
    suspend fun unpinShortComment(@Path("id") id: Long): Response<ShortCommentDto>

    // SÖZLEŞME BEKLİYOR (B8)
    @POST("shorts/comments/{id}/dislike")
    suspend fun dislikeShortComment(@Path("id") id: Long): Response<ShortCommentDto>

    // SÖZLEŞME BEKLİYOR (B8)
    @DELETE("shorts/comments/{id}/dislike")
    suspend fun undislikeShortComment(@Path("id") id: Long): Response<ShortCommentDto>

    // SÖZLEŞME BEKLİYOR (B8)
    @GET("shorts/users/suggest")
    suspend fun suggestShortUsers(@Query("q") query: String): Response<ShortUserSuggestListDto>

    // SÖZLEŞME BEKLİYOR (C2)
    @POST("shorts/{id}/not-interested")
    suspend fun markShortNotInterested(@Path("id") id: Long): Response<OkDto>

    // SÖZLEŞME BEKLİYOR (C2)
    @GET("me/shorts/keyword-filters")
    suspend fun shortKeywordFilters(): Response<ShortKeywordFilterListDto>

    // SÖZLEŞME BEKLİYOR (C2)
    @POST("me/shorts/keyword-filters")
    suspend fun addShortKeywordFilter(@Body body: ShortKeywordFilterRequest): Response<ShortKeywordFilterDto>

    // SÖZLEŞME BEKLİYOR (C2)
    @DELETE("me/shorts/keyword-filters")
    suspend fun deleteShortKeywordFilter(
        @Query("id") id: Long? = null,
        @Query("keyword") keyword: String? = null,
    ): Response<OkDto>

    // SÖZLEŞME BEKLİYOR (C2)
    @POST("me/shorts/feed/reset")
    suspend fun resetShortFeed(): Response<OkDto>

    // SÖZLEŞME BEKLİYOR (C3)
    @GET("me/shorts/history")
    suspend fun shortWatchHistory(
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 21,
    ): Response<ShortPageDto>

    // SÖZLEŞME BEKLİYOR (C3)
    @DELETE("me/shorts/history")
    suspend fun clearShortWatchHistory(): Response<OkDto>
}

interface AdminApi {

    @GET("admin/emojis")
    suspend fun adminEmojis(): Response<EmojiListDto>

    @Multipart
    @POST("admin/emojis")
    suspend fun uploadEmojis(
        @Part files: List<MultipartBody.Part>,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
    ): Response<EmojiUploadDto>

    @POST("admin/emojis/{id}")
    suspend fun renameEmoji(@Path("id") id: Long, @Body body: EmojiRenameRequest): Response<EmojiEnvelopeDto>

    @DELETE("admin/emojis/{id}")
    suspend fun deleteEmoji(@Path("id") id: Long): Response<OkDto>


    /* ── AnimehTok moderation ────────────────────────────────────────── */

    @GET("admin/shorts")
    suspend fun adminShorts(
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 30,
    ): Response<AdminShortListDto>

    @DELETE("admin/shorts/{id}")
    suspend fun adminDeleteShort(@Path("id") id: Long): Response<OkDto>

    @GET("admin/shorts/reports")
    suspend fun adminShortReports(
        @Query("status") status: String = "open",
        @Query("offset") offset: Int = 0,
        @Query("per_page") perPage: Int = 30,
    ): Response<AdminShortReportListDto>

    @POST("admin/shorts/reports/{id}/resolve")
    suspend fun resolveShortReport(
        @Path("id") id: Long,
        @Body body: ShortReportResolveRequest,
    ): Response<ShortReportResolveDto>

    @GET("admin/dashboard")
    suspend fun dashboard(): Response<DashboardDto>

    @GET("admin/works")
    suspend fun works(
        @Query("search") search: String = "",
        // Anime and manga share a table and are two different libraries to
        // whoever is managing them.
        @Query("kind") kind: String = KIND_ANIME,
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
    ): Response<WorkListDto>

    @POST("admin/works")
    suspend fun createWork(@Body body: AdminWorkRequest): Response<AdminWorkEnvelopeDto>

    @GET("admin/works/{id}")
    suspend fun work(@Path("id") id: Long): Response<AdminWorkEnvelopeDto>

    @PUT("admin/works/{id}")
    suspend fun updateWork(@Path("id") id: Long, @Body body: AdminWorkRequest): Response<AdminWorkEnvelopeDto>

    @DELETE("admin/works/{id}")
    suspend fun deleteWork(@Path("id") id: Long): Response<OkDto>

    @GET("admin/works/{workId}/episodes")
    suspend fun episodes(@Path("workId") workId: Long): Response<EpisodeListDto>

    @POST("admin/works/{workId}/episodes")
    suspend fun createEpisode(
        @Path("workId") workId: Long,
        @Body body: AdminEpisodeRequest,
    ): Response<AdminEpisodeEnvelopeDto>

    @GET("admin/episodes/{id}")
    suspend fun episode(@Path("id") id: Long): Response<AdminEpisodeEnvelopeDto>

    @PUT("admin/episodes/{id}")
    suspend fun updateEpisode(@Path("id") id: Long, @Body body: AdminEpisodeRequest): Response<AdminEpisodeEnvelopeDto>

    @DELETE("admin/episodes/{id}")
    suspend fun deleteEpisode(@Path("id") id: Long): Response<OkDto>

    @GET("admin/episodes/{episodeId}/sources")
    suspend fun sources(@Path("episodeId") episodeId: Long): Response<AdminSourceListDto>

    @POST("admin/episodes/{episodeId}/sources")
    suspend fun createSource(
        @Path("episodeId") episodeId: Long,
        @Body body: AdminSourceRequest,
    ): Response<AdminSourceSavedDto>

    @DELETE("admin/sources/{id}")
    suspend fun deleteSource(@Path("id") id: Long): Response<OkDto>

    @GET("admin/tenrai/search")
    suspend fun tenraiSearch(
        @Query("q") query: String,
        @Query("page") page: Int = 1,
    ): Response<TenraiSearchDto>

    @POST("admin/tenrai/import")
    suspend fun tenraiImport(@Body body: TenraiImportRequest): Response<TenraiImportResultDto>

    @GET("admin/tenrai/settings")
    suspend fun tenraiSettings(): Response<TenraiSettingsEnvelopeDto>

    @GET("admin/users")
    suspend fun users(
        @Query("search") search: String = "",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 20,
    ): Response<AdminUserListDto>

    @GET("admin/announcements")
    suspend fun announcements(): Response<AdminAnnouncementListDto>

    @POST("admin/announcements")
    suspend fun saveAnnouncement(@Body body: AdminAnnouncementDto): Response<OkDto>

    @DELETE("admin/announcements/{id}")
    suspend fun deleteAnnouncement(@Path("id") id: Long): Response<OkDto>

    @GET("admin/logs")
    suspend fun logs(
        @Query("level") level: String = "",
        @Query("search") search: String = "",
        @Query("page") page: Int = 1,
        @Query("per_page") perPage: Int = 50,
    ): Response<LogListDto>

    @DELETE("admin/logs")
    suspend fun clearLogs(): Response<OkDto>

    @GET("fonts")
    suspend fun fonts(): Response<AdminFontListDto>

    @DELETE("fonts/{id}")
    suspend fun deleteFont(@Path("id") id: Long): Response<OkDto>

    @POST("fonts/wanted/fetch")
    suspend fun fetchWantedFonts(): Response<FontFetchResultDto>

    @POST("storage/test")
    suspend fun testStorage(): Response<StorageTestDto>

    @POST("storage/uploads")
    suspend fun beginUpload(@Body body: UploadBeginRequest): Response<UploadBeginEnvelopeDto>

    @POST("storage/uploads/complete")
    suspend fun completeUpload(@Body body: UploadCompleteRequest): Response<UploadCompleteEnvelopeDto>

    @POST("storage/uploads/abort")
    suspend fun abortUpload(@Body body: Map<String, String>): Response<UploadAbortedDto>

    /** Every vocabulary value the catalog uses, with its label if it has one. */
    @GET("admin/terms")
    suspend fun terms(): Response<AdminTermListDto>

    @POST("admin/terms")
    suspend fun saveTerm(@Body body: AdminTermRequest): Response<OkDto>

    @GET("admin/tmdb/settings")
    suspend fun tmdbSettings(): Response<TmdbSettingsEnvelopeDto>

    @POST("admin/tmdb/settings")
    suspend fun saveTmdbSettings(@Body body: TmdbSettingsRequest): Response<TmdbSettingsEnvelopeDto>

    @GET("admin/tmdb/search")
    suspend fun tmdbSearch(
        @Query("q") query: String,
        @Query("year") year: Int = 0,
    ): Response<TmdbSearchDto>

    @POST("admin/tmdb/import")
    suspend fun tmdbImport(@Body body: TmdbImportRequest): Response<TmdbImportResultDto>

    @POST("admin/tmdb/artwork")
    suspend fun tmdbArtwork(@Body body: TmdbArtworkRequest): Response<TmdbArtworkResultDto>

    @GET("admin/reports")
    suspend fun reports(@Query("status") status: String = "open"): Response<ReportListDto>

    @POST("admin/reports/{id}")
    suspend fun handleReport(
        @Path("id") reportId: Long,
        @Body body: ReportActionRequest,
    ): Response<ReportHandledDto>

    @POST("admin/users/{id}/ban")
    suspend fun banUser(
        @Path("id") userId: Long,
        @Body body: BanRequest,
    ): Response<AdminUserEnvelopeDto>

    @DELETE("admin/users/{id}/ban")
    suspend fun liftBan(@Path("id") userId: Long): Response<AdminUserEnvelopeDto>

    @GET("admin/moderators")
    suspend fun moderators(): Response<ModeratorListDto>

    @POST("admin/moderators")
    suspend fun addModerator(@Body body: ModeratorRequest): Response<AdminUserEnvelopeDto>

    @DELETE("admin/moderators/{id}")
    suspend fun removeModerator(@Path("id") userId: Long): Response<OkDto>

    @GET("admin/client-config")
    suspend fun clientConfig(): Response<AdminClientConfigDto>

    @POST("admin/client-config")
    suspend fun saveClientConfig(@Body body: AdminClientConfigRequest): Response<AdminClientConfigDto>

    /** Every frame, published or not. */
    @GET("admin/frames")
    suspend fun adminFrames(): Response<FrameListDto>

    /**
     * Multipart rather than raw bytes, unlike the avatar: a frame arrives with
     * a name, a price and an order alongside the file, and putting those in
     * the query string of a three-megabyte upload is a worse place for them.
     */
    @Multipart
    @POST("admin/frames")
    suspend fun uploadFrames(
        // A list of parts, all named `file[]`, so forty frames are one
        // request rather than forty.
        @Part files: List<MultipartBody.Part>,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
    ): Response<FrameUploadDto>

    @POST("admin/frames/{id}")
    suspend fun updateFrame(
        @Path("id") id: Long,
        @Body body: FrameUpdateRequest,
    ): Response<FrameEnvelopeDto>

    @DELETE("admin/frames/{id}")
    suspend fun deleteFrame(@Path("id") id: Long): Response<OkDto>

    @GET("admin/manga/bridge")
    suspend fun mangaBridge(): Response<MangaBridgeDto>

    @POST("admin/manga/bridge")
    suspend fun saveMangaBridge(@Body body: BridgeSaveRequest): Response<MangaBridgeDto>

    @POST("admin/manga/sync")
    suspend fun syncManga(@Body body: MangaSyncRequest): Response<MangaSyncResultDto>

    @POST("admin/manga/mirror")
    suspend fun mirrorManga(): Response<MirrorResultDto>

    @GET("admin/manga/search")
    suspend fun searchManga(
        @Query("q") query: String,
        @Query("source") source: String,
        @Query("page") page: Int = 1,
    ): Response<MangaSearchDto>

    @POST("admin/manga/import")
    suspend fun importManga(@Body body: MangaImportRequest): Response<MangaImportResultDto>

    /* ── Manga, managed by hand ──────────────────────────────────────── */

    @GET("admin/manga/works/{id}/chapters")
    suspend fun adminChapters(@Path("id") workId: Long): Response<AdminChaptersDto>

    @POST("admin/manga/works/{id}/chapters")
    suspend fun saveChapter(
        @Path("id") workId: Long,
        @Body body: ChapterSaveRequest,
    ): Response<ChapterSaveResultDto>

    @DELETE("admin/manga/chapters/{id}")
    suspend fun deleteChapter(@Path("id") chapterId: Long): Response<OkDto>

    @GET("admin/manga/chapters/{id}/pages")
    suspend fun adminChapterPages(@Path("id") chapterId: Long): Response<AdminPagesDto>

    /**
     * Pages for one chapter: loose images, a zip, or both.
     *
     * All parts are named `file[]` so a chapter of forty pages is one request,
     * and the server puts them in order by their file names rather than by the
     * order they happened to arrive in.
     */
    @Multipart
    @POST("admin/manga/chapters/{id}/pages")
    suspend fun uploadPages(
        @Path("id") chapterId: Long,
        @Part files: List<MultipartBody.Part>,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
    ): Response<PageUploadDto>

    @GET("admin/manga/upload-limits")
    suspend fun uploadLimits(): Response<UploadLimitsDto>

    @DELETE("admin/manga/chapters/{id}/pages")
    suspend fun clearChapterPages(@Path("id") chapterId: Long): Response<OkDto>

    @GET("admin/manga/gallery")
    suspend fun gallerySource(): Response<GallerySourceDto>

    @POST("admin/manga/gallery")
    suspend fun saveGallerySource(@Body body: GallerySourceRequest): Response<GallerySourceDto>

    /* ── Novels ──────────────────────────────────────────────────────── */

    @GET("admin/novel/works/{id}/chapters")
    suspend fun adminNovelChapters(@Path("id") workId: Long): Response<AdminChaptersDto>

    @GET("admin/novel/chapters/{id}")
    suspend fun adminNovelChapter(@Path("id") chapterId: Long): Response<AdminNovelChapterDto>

    /** From the editor: text only, pictures already stored. */
    @POST("admin/novel/works/{id}/chapters")
    suspend fun saveNovelChapter(
        @Path("id") workId: Long,
        @Body body: NovelChapterRequest,
    ): Response<NovelChapterSaveDto>

    /**
     * From an import: the text, and every picture it names as `file:<name>`
     * attached as a part called by that name.
     */
    @Multipart
    @POST("admin/novel/works/{id}/chapters")
    suspend fun importNovelChapter(
        @Path("id") workId: Long,
        @Part files: List<MultipartBody.Part>,
        @PartMap fields: Map<String, @JvmSuppressWildcards RequestBody>,
    ): Response<NovelChapterSaveDto>

    @PATCH("admin/novel/chapters/{id}")
    suspend fun publishNovelChapter(
        @Path("id") chapterId: Long,
        @Body body: NovelPublishRequest,
    ): Response<NovelChapterSaveDto>

    @DELETE("admin/novel/chapters/{id}")
    suspend fun deleteNovelChapter(@Path("id") chapterId: Long): Response<OkDto>

    @Multipart
    @POST("admin/novel/chapters/{id}/images")
    suspend fun uploadNovelImage(
        @Path("id") chapterId: Long,
        @Part file: MultipartBody.Part,
    ): Response<NovelImageUploadDto>

    /* ── Jikan (MyAnimeList) ─────────────────────────────────────────── */

    @GET("admin/jikan/search")
    suspend fun jikanSearch(
        @Query("q") query: String,
        @Query("kind") kind: String,
        @Query("page") page: Int = 1,
    ): Response<JikanSearchDto>

    @POST("admin/jikan/import")
    suspend fun jikanImport(@Body body: JikanImportRequest): Response<JikanImportDto>

    /** One entry's details as a work's fields, for the edit form. */
    @GET("admin/jikan/entry")
    suspend fun jikanEntry(
        @Query("mal_id") malId: Long,
        @Query("kind") kind: String,
    ): Response<WorkFieldsEnvelopeDto>

    /* ── MangaBaka ───────────────────────────────────────────────────── */

    @GET("admin/mangabaka/search")
    suspend fun mangabakaSearch(
        @Query("q") query: String,
        @Query("kind") kind: String,
        @Query("page") page: Int = 1,
    ): Response<MangaBakaSearchDto>

    @POST("admin/mangabaka/import")
    suspend fun mangabakaImport(@Body body: MangaBakaImportRequest): Response<JikanImportDto>

    @GET("admin/mangabaka/entry")
    suspend fun mangabakaEntry(@Query("id") id: Long): Response<WorkFieldsEnvelopeDto>

    @GET("admin/jikan/settings")
    suspend fun jikanSettings(): Response<JikanSettingsDto>

    @POST("admin/jikan/settings")
    suspend fun saveJikanSettings(@Body body: JikanSettingsRequest): Response<JikanSettingsDto>

    @POST("admin/users/{id}/points")
    suspend fun grantPoints(
        @Path("id") id: Long,
        @Body body: GrantPointsRequest,
    ): Response<GrantPointsDto>
}
