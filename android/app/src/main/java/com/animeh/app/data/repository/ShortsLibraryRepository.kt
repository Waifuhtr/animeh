package com.animeh.app.data.repository

import com.animeh.app.core.AppResult
import com.animeh.app.data.remote.AdminApi
import com.animeh.app.data.remote.ApiErrorMapper
import com.animeh.app.data.remote.PublicApi
import com.animeh.app.data.remote.UserApi
import com.animeh.app.data.remote.dto.*
import kotlinx.coroutines.flow.SharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * AnimehTok B6 (şikâyet ve moderasyon kuyruğu) + B7 (profil kütüphanesi:
 * sabitlenenler, beğenilenler, koleksiyonlar, oynatma listeleri, profil
 * görüntüleyenler) veri katmanı.
 *
 * Sözleşme: `docs/superpowers/plans/2026-11-27-tok-api-sozlesme-kutuphane.md`.
 * Tüm yazma işlemleri başarıda [ShortsRepository.changed] akışını tetikler.
 */
@Singleton
class ShortsLibraryRepository internal constructor(
    private val publicApi: PublicApi,
    private val userApi: UserApi,
    private val adminApi: AdminApi,
    private val announceChange: () -> Unit,
    val changed: SharedFlow<Unit>,
) {

    @Inject
    constructor(
        publicApi: PublicApi,
        userApi: UserApi,
        adminApi: AdminApi,
        shorts: ShortsRepository,
    ) : this(
        publicApi = publicApi,
        userApi = userApi,
        adminApi = adminApi,
        announceChange = shorts::announceChange,
        changed = shorts.changed,
    )

    /* ── B6: Şikâyet ve moderasyon kuyruğu ───────────────────────────── */

    suspend fun reportShort(
        shortId: Long,
        reason: String,
        note: String = "",
    ): AppResult<ShortReportSubmitDto> =
        ApiErrorMapper.call { userApi.reportShort(shortId, ShortReportRequest(reason, note)) }

    suspend fun reportComment(
        commentId: Long,
        reason: String,
        note: String = "",
    ): AppResult<ShortReportSubmitDto> =
        ApiErrorMapper.call { userApi.reportShortComment(commentId, ShortReportRequest(reason, note)) }

    suspend fun adminReports(
        status: String = REPORT_STATUS_OPEN,
        offset: Int = 0,
        perPage: Int = 30,
    ): AppResult<AdminShortReportListDto> =
        ApiErrorMapper.call { adminApi.adminShortReports(status, offset, perPage) }

    suspend fun resolveReport(
        reportId: Long,
        action: String,
    ): AppResult<ShortReportResolveDto> =
        ApiErrorMapper.call {
            adminApi.resolveShortReport(reportId, ShortReportResolveRequest(action))
        }.also { if (it is AppResult.Success) announceChange() }

    /* ── B7: Profil videoları, beğenilenler ve sabitleme ─────────────── */

    suspend fun userVideos(
        userId: Long,
        offset: Int = 0,
        perPage: Int = ShortsRepository.GRID_PAGE,
        visibility: String = VISIBILITY_ALL,
    ): AppResult<ShortPageDto> =
        ApiErrorMapper.call { publicApi.userShortVideos(userId, offset, perPage, visibility) }

    suspend fun userLiked(
        userId: Long,
        offset: Int = 0,
        perPage: Int = ShortsRepository.GRID_PAGE,
    ): AppResult<ShortLikedPageDto> =
        ApiErrorMapper.call { publicApi.userLikedShorts(userId, offset, perPage) }

    suspend fun setPinned(shortId: Long, pinned: Boolean): AppResult<ShortPinDto> =
        ApiErrorMapper.call {
            if (pinned) userApi.pinShort(shortId) else userApi.unpinShort(shortId)
        }.also { if (it is AppResult.Success) announceChange() }

    /* ── B7: Koleksiyonlar ───────────────────────────────────────────── */

    suspend fun myCollections(shortId: Long? = null): AppResult<List<ShortCollectionDto>> =
        ApiErrorMapper.call({ it.items }) { userApi.myShortCollections(shortId) }

    suspend fun createCollection(
        name: String,
        isPublic: Boolean = false,
    ): AppResult<ShortCollectionDto> =
        ApiErrorMapper.call {
            userApi.createShortCollection(ShortCollectionCreateRequest(name.trim(), isPublic))
        }.also { if (it is AppResult.Success) announceChange() }

    suspend fun updateCollection(
        id: Long,
        name: String? = null,
        isPublic: Boolean? = null,
    ): AppResult<ShortCollectionDto> =
        ApiErrorMapper.call {
            userApi.updateShortCollection(id, ShortCollectionUpdateRequest(name?.trim(), isPublic))
        }.also { if (it is AppResult.Success) announceChange() }

    suspend fun deleteCollection(id: Long): AppResult<Unit> =
        ApiErrorMapper.call({ Unit }) { userApi.deleteShortCollection(id) }
            .also { if (it is AppResult.Success) announceChange() }

    suspend fun addCollectionItem(
        collectionId: Long,
        shortId: Long,
    ): AppResult<ShortCollectionItemMutationDto> =
        ApiErrorMapper.call { userApi.addShortCollectionItem(collectionId, shortId) }
            .also { if (it is AppResult.Success) announceChange() }

    suspend fun removeCollectionItem(
        collectionId: Long,
        shortId: Long,
    ): AppResult<ShortCollectionItemMutationDto> =
        ApiErrorMapper.call { userApi.removeShortCollectionItem(collectionId, shortId) }
            .also { if (it is AppResult.Success) announceChange() }

    suspend fun userCollections(userId: Long): AppResult<List<ShortCollectionDto>> =
        ApiErrorMapper.call({ it.items }) { publicApi.userShortCollections(userId) }

    suspend fun collection(
        id: Long,
        offset: Int = 0,
        perPage: Int = ShortsRepository.GRID_PAGE,
    ): AppResult<ShortCollectionPageDto> =
        ApiErrorMapper.call { publicApi.shortCollection(id, offset, perPage) }

    /* ── B7: Oynatma listeleri ───────────────────────────────────────── */

    suspend fun myPlaylists(): AppResult<List<ShortPlaylistDto>> =
        ApiErrorMapper.call({ it.items }) { userApi.myShortPlaylists() }

    suspend fun userPlaylists(userId: Long): AppResult<List<ShortPlaylistDto>> =
        ApiErrorMapper.call({ it.items }) { publicApi.userShortPlaylists(userId) }

    suspend fun createPlaylist(name: String): AppResult<ShortPlaylistDto> =
        ApiErrorMapper.call {
            userApi.createShortPlaylist(ShortPlaylistCreateRequest(name.trim()))
        }.also { if (it is AppResult.Success) announceChange() }

    suspend fun addPlaylistItem(
        playlistId: Long,
        shortId: Long,
        position: Int? = null,
    ): AppResult<ShortPlaylistItemMutationDto> =
        ApiErrorMapper.call {
            userApi.addShortPlaylistItem(playlistId, ShortPlaylistItemRequest(shortId, position))
        }.also { if (it is AppResult.Success) announceChange() }

    suspend fun removePlaylistItem(
        playlistId: Long,
        shortId: Long,
    ): AppResult<ShortPlaylistItemMutationDto> =
        ApiErrorMapper.call { userApi.removeShortPlaylistItem(playlistId, shortId) }
            .also { if (it is AppResult.Success) announceChange() }

    suspend fun playlist(
        id: Long,
        offset: Int = 0,
        perPage: Int = 30,
    ): AppResult<ShortPlaylistPageDto> =
        ApiErrorMapper.call { publicApi.shortPlaylist(id, offset, perPage) }

    /* ── B7: Profil görüntüleyenler ──────────────────────────────────── */

    suspend fun recordProfileView(userId: Long): AppResult<ShortProfileViewRecordDto> =
        ApiErrorMapper.call { userApi.recordShortProfileView(userId) }

    suspend fun profileViews(
        offset: Int = 0,
        perPage: Int = 30,
    ): AppResult<ShortProfileViewsDto> =
        ApiErrorMapper.call { userApi.myShortProfileViews(offset, perPage) }

    companion object {
        const val VISIBILITY_ALL = "all"
        const val VISIBILITY_PRIVATE = "private"

        const val REPORT_STATUS_OPEN = "open"
        const val REPORT_STATUS_DISMISSED = "dismissed"
        const val REPORT_STATUS_REMOVED = "removed"
        const val REPORT_STATUS_ALL = "all"

        const val RESOLVE_DISMISS = "dismiss"
        const val RESOLVE_REMOVE = "remove"

        val REPORT_REASONS = listOf(
            "spam",
            "nudity",
            "violence",
            "hate",
            "harassment",
            "spoiler",
            "copyright",
            "other",
        )
    }
}
