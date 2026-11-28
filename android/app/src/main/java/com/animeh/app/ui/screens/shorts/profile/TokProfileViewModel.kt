package com.animeh.app.ui.screens.shorts.profile

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortCollectionDto
import com.animeh.app.data.remote.dto.ShortCreatorDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortPlaylistDto
import com.animeh.app.data.remote.dto.ShortStatsDto
import com.animeh.app.data.repository.AuthRepository
import com.animeh.app.data.repository.ShortsLibraryRepository
import com.animeh.app.data.repository.ShortsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Profile tabs in display order. */
enum class TokProfileTab {
    VIDEOS,
    PRIVATE,
    REPOSTS,
    FAVORITES,
    LIKED,
}

/**
 * Pure tab visibility rule for [TokProfileScreen]:
 * - Videos and Reposts are always visible.
 * - Private is visible only to the profile owner.
 * - Favorites (collections) is visible to the owner or when public collections exist.
 * - Liked is visible to the owner or when the owner has made likes public.
 */
fun visibleProfileTabs(
    isSelf: Boolean,
    hasPublicCollections: Boolean,
    likedPublic: Boolean,
): List<TokProfileTab> = buildList {
    add(TokProfileTab.VIDEOS)
    if (isSelf) add(TokProfileTab.PRIVATE)
    add(TokProfileTab.REPOSTS)
    if (isSelf || hasPublicCollections) add(TokProfileTab.FAVORITES)
    if (isSelf || likedPublic) add(TokProfileTab.LIKED)
}

/** Ensures the selected tab always stays within [visible], falling back to [TokProfileTab.VIDEOS]. */
fun coerceProfileTab(selected: TokProfileTab, visible: List<TokProfileTab>): TokProfileTab =
    if (selected in visible) selected else TokProfileTab.VIDEOS

/** True when the server rejected pinning because the user already has 3 pinned videos. */
fun isPinLimitError(error: AppError): Boolean =
    error.code.equals(PIN_LIMIT_CODE, ignoreCase = true) ||
        (error.technical?.contains(PIN_LIMIT_CODE, ignoreCase = true) == true)

/** Applies a pin toggle locally and keeps pinned videos at the top of the list. */
fun applyPinUpdate(items: List<ShortDto>, shortId: Long, pinned: Boolean, pinnedAt: String?): List<ShortDto> {
    val updated = items.map { item ->
        if (item.id == shortId) item.copy(pinned = pinned, pinnedAt = pinnedAt) else item
    }
    val pinnedItems = updated.filter { it.pinned }
    val unpinnedItems = updated.filterNot { it.pinned }
    return pinnedItems + unpinnedItems
}

const val PIN_LIMIT_CODE = "PIN_LIMIT"
const val MAX_PINNED_VIDEOS = 3

@Immutable
data class TokTabGridState(
    val items: List<ShortDto> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val appending: Boolean = false,
    val endReached: Boolean = false,
    val failed: Boolean = false,
)

@Immutable
data class TokProfileUiState(
    val userId: Long = 0L,
    val creator: ShortCreatorDto? = null,
    val stats: ShortStatsDto = ShortStatsDto(),
    val isSelf: Boolean = false,
    val following: Boolean = false,
    val blocked: Boolean = false,
    val loadingHeader: Boolean = true,
    val headerFailed: Boolean = false,
    val playlists: List<ShortPlaylistDto> = emptyList(),
    val collections: List<ShortCollectionDto> = emptyList(),
    val collectionsLoading: Boolean = false,
    val collectionsLoaded: Boolean = false,
    val likedPublic: Boolean = false,
    val selectedTab: TokProfileTab = TokProfileTab.VIDEOS,
    val videos: TokTabGridState = TokTabGridState(),
    val privateVideos: TokTabGridState = TokTabGridState(),
    val reposts: TokTabGridState = TokTabGridState(),
    val liked: TokTabGridState = TokTabGridState(),
    val pinLimitReachedEvent: Boolean = false,
    val pinUpdatedEvent: Boolean? = null,
    val blockUpdatedEvent: Boolean? = null,
    val message: String? = null,
) {
    val visibleTabs: List<TokProfileTab>
        get() = visibleProfileTabs(
            isSelf = isSelf,
            hasPublicCollections = collections.isNotEmpty(),
            likedPublic = likedPublic,
        )

    fun gridFor(tab: TokProfileTab): TokTabGridState = when (tab) {
        TokProfileTab.VIDEOS -> videos
        TokProfileTab.PRIVATE -> privateVideos
        TokProfileTab.REPOSTS -> reposts
        TokProfileTab.LIKED -> liked
        TokProfileTab.FAVORITES -> TokTabGridState()
    }
}

@HiltViewModel
class TokProfileViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
    private val libraryRepository: ShortsLibraryRepository,
    private val authRepository: AuthRepository,
    handle: SavedStateHandle,
) : ViewModel() {

    private var targetUserId: Long = handle.get<String>("creatorId")?.toLongOrNull() ?: 0L
    private val recordedProfileViews = mutableSetOf<Long>()
    private val staleness = Staleness(maxAgeMillis = STALE_MS)

    private val _state = MutableStateFlow(TokProfileUiState(userId = targetUserId))
    val state: StateFlow<TokProfileUiState> = _state.asStateFlow()

    init {
        if (targetUserId > 0L) {
            loadAll()
        }
        viewModelScope.launch {
            DataChanges.events.collect { staleness.invalidate() }
        }
        viewModelScope.launch {
            shortsRepository.changed.collect { staleness.invalidate() }
        }
    }

    fun bind(userId: Long) {
        if (userId <= 0L || userId == targetUserId) return
        targetUserId = userId
        _state.value = TokProfileUiState(userId = userId)
        loadAll()
    }

    fun onResumed() {
        if (targetUserId > 0L && staleness.isStale) {
            loadAll(silent = true)
        }
    }

    fun refresh() {
        if (targetUserId > 0L) loadAll(silent = false)
    }

    fun selectTab(tab: TokProfileTab) {
        val current = _state.value
        val resolved = coerceProfileTab(tab, current.visibleTabs)
        _state.update { it.copy(selectedTab = resolved) }

        when (resolved) {
            TokProfileTab.VIDEOS -> if (!current.videos.loaded && !current.videos.loading) loadVideos(reset = true)
            TokProfileTab.PRIVATE -> if (current.isSelf && !current.privateVideos.loaded && !current.privateVideos.loading) {
                loadPrivateVideos(reset = true)
            }
            TokProfileTab.REPOSTS -> if (!current.reposts.loaded && !current.reposts.loading) loadReposts(reset = true)
            TokProfileTab.FAVORITES -> if (!current.collectionsLoaded && !current.collectionsLoading) loadCollections()
            TokProfileTab.LIKED -> if (!current.liked.loaded && !current.liked.loading) loadLiked(reset = true)
        }
    }

    fun loadMore() {
        val current = _state.value
        when (current.selectedTab) {
            TokProfileTab.VIDEOS -> loadVideos(reset = false)
            TokProfileTab.PRIVATE -> if (current.isSelf) loadPrivateVideos(reset = false)
            TokProfileTab.REPOSTS -> loadReposts(reset = false)
            TokProfileTab.LIKED -> loadLiked(reset = false)
            TokProfileTab.FAVORITES -> Unit
        }
    }

    fun toggleFollow() {
        val current = _state.value
        if (current.isSelf || targetUserId <= 0L) return
        val wanted = !current.following
        _state.update { it.copy(following = wanted) }

        viewModelScope.launch {
            when (val result = shortsRepository.setFollowing(targetUserId, wanted)) {
                is AppResult.Success -> _state.update {
                    it.copy(following = result.data.following, stats = result.data.stats)
                }
                is AppResult.Failure -> _state.update {
                    it.copy(following = !wanted, message = result.error.explain())
                }
            }
        }
    }

    fun toggleBlock() {
        val current = _state.value
        if (current.isSelf || targetUserId <= 0L) return
        val wantBlock = !current.blocked

        viewModelScope.launch {
            when (val result = shortsRepository.setBlocked(targetUserId, wantBlock)) {
                is AppResult.Success -> {
                    _state.update {
                        it.copy(
                            blocked = wantBlock,
                            following = if (wantBlock) false else it.following,
                            blockUpdatedEvent = wantBlock,
                        )
                    }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update {
                    it.copy(message = result.error.explain())
                }
            }
        }
    }

    fun togglePin(short: ShortDto) {
        if (!_state.value.isSelf) return
        val wantPinned = !short.pinned

        viewModelScope.launch {
            when (val result = libraryRepository.setPinned(short.id, wantPinned)) {
                is AppResult.Success -> {
                    _state.update { current ->
                        current.copy(
                            videos = current.videos.copy(
                                items = applyPinUpdate(
                                    items = current.videos.items,
                                    shortId = short.id,
                                    pinned = result.data.pinned,
                                    pinnedAt = result.data.pinnedAt,
                                ),
                            ),
                            pinUpdatedEvent = result.data.pinned,
                        )
                    }
                }
                is AppResult.Failure -> {
                    if (isPinLimitError(result.error)) {
                        _state.update { it.copy(pinLimitReachedEvent = true) }
                    } else {
                        _state.update { it.copy(message = result.error.explain()) }
                    }
                }
            }
        }
    }

    fun createCollection(name: String, isPublic: Boolean) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            when (val result = libraryRepository.createCollection(clean, isPublic)) {
                is AppResult.Success -> {
                    _state.update { current ->
                        current.copy(collections = listOf(result.data) + current.collections)
                    }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun pinLimitShown() = _state.update { it.copy(pinLimitReachedEvent = false) }
    fun pinUpdatedShown() = _state.update { it.copy(pinUpdatedEvent = null) }
    fun blockUpdatedShown() = _state.update { it.copy(blockUpdatedEvent = null) }

    private fun loadAll(silent: Boolean = false) {
        val uid = targetUserId
        if (uid <= 0L) return

        if (!silent) {
            _state.update {
                it.copy(
                    loadingHeader = it.creator == null,
                    headerFailed = false,
                    videos = it.videos.copy(loading = it.videos.items.isEmpty(), failed = false),
                )
            }
        }

        viewModelScope.launch {
            coroutineScope {
                val creatorDeferred = async { shortsRepository.creatorPage(uid, offset = 0) }
                val videosDeferred = async {
                    libraryRepository.userVideos(
                        userId = uid,
                        offset = 0,
                        perPage = ShortsRepository.GRID_PAGE,
                        visibility = ShortsLibraryRepository.VISIBILITY_ALL,
                    )
                }
                val collectionsDeferred = async { libraryRepository.userCollections(uid) }
                val likedDeferred = async {
                    libraryRepository.userLiked(
                        userId = uid,
                        offset = 0,
                        perPage = ShortsRepository.GRID_PAGE,
                    )
                }

                val creatorResult = creatorDeferred.await()
                val videosResult = videosDeferred.await()
                val collectionsResult = collectionsDeferred.await()
                val likedResult = likedDeferred.await()

                val isSelfResolved = when (creatorResult) {
                    is AppResult.Success -> creatorResult.data.isSelf || authRepository.currentUserId == uid
                    is AppResult.Failure -> authRepository.currentUserId == uid
                }

                // Fetch playlists for both own and other creators' profiles.
                val playlists = if (isSelfResolved) {
                    (libraryRepository.myPlaylists() as? AppResult.Success)?.data.orEmpty()
                } else {
                    (libraryRepository.userPlaylists(uid) as? AppResult.Success)?.data.orEmpty()
                }

                val collections = when (collectionsResult) {
                    is AppResult.Success -> collectionsResult.data
                    is AppResult.Failure -> if (isSelfResolved) {
                        (libraryRepository.myCollections() as? AppResult.Success)?.data.orEmpty()
                    } else {
                        emptyList()
                    }
                }

                val likedPublicResolved = when (likedResult) {
                    is AppResult.Success -> isSelfResolved || likedResult.data.isPublic
                    is AppResult.Failure -> isSelfResolved
                }

                val likedState = when (likedResult) {
                    is AppResult.Success -> TokTabGridState(
                        items = likedResult.data.items,
                        loading = false,
                        loaded = true,
                        endReached = !likedResult.data.hasMore,
                    )
                    is AppResult.Failure -> TokTabGridState(
                        loading = false,
                        loaded = !isSelfResolved,
                        failed = isSelfResolved,
                    )
                }

                val fallbackItems = (creatorResult as? AppResult.Success)?.data?.items.orEmpty()
                val videosState = when (videosResult) {
                    is AppResult.Success -> TokTabGridState(
                        items = videosResult.data.items,
                        loading = false,
                        loaded = true,
                        endReached = !videosResult.data.hasMore,
                    )
                    is AppResult.Failure -> if (creatorResult is AppResult.Success) {
                        TokTabGridState(
                            items = fallbackItems,
                            loading = false,
                            loaded = true,
                            endReached = fallbackItems.size < ShortsRepository.GRID_PAGE,
                        )
                    } else {
                        TokTabGridState(loading = false, loaded = false, failed = true)
                    }
                }

                _state.update { current ->
                    val nextVisible = visibleProfileTabs(
                        isSelf = isSelfResolved,
                        hasPublicCollections = collections.isNotEmpty(),
                        likedPublic = likedPublicResolved,
                    )
                    when (creatorResult) {
                        is AppResult.Success -> current.copy(
                            creator = creatorResult.data.creator,
                            stats = creatorResult.data.stats,
                            isSelf = isSelfResolved,
                            following = creatorResult.data.following,
                            loadingHeader = false,
                            headerFailed = false,
                            playlists = playlists,
                            collections = collections,
                            collectionsLoading = false,
                            collectionsLoaded = true,
                            likedPublic = likedPublicResolved,
                            selectedTab = coerceProfileTab(current.selectedTab, nextVisible),
                            videos = videosState,
                            liked = likedState,
                        )
                        is AppResult.Failure -> current.copy(
                            isSelf = isSelfResolved,
                            loadingHeader = false,
                            headerFailed = current.creator == null,
                            playlists = playlists,
                            collections = collections,
                            collectionsLoading = false,
                            collectionsLoaded = true,
                            likedPublic = likedPublicResolved,
                            selectedTab = coerceProfileTab(current.selectedTab, nextVisible),
                            videos = videosState,
                            liked = likedState,
                            message = if (!silent) creatorResult.error.explain() else current.message,
                        )
                    }
                }

                staleness.loaded()

                // Record profile view once per viewed non-self user while signed in.
                if (!isSelfResolved && authRepository.currentUserId != null && recordedProfileViews.add(uid)) {
                    launch { libraryRepository.recordProfileView(uid) }
                }

                // Refresh currently selected lazy tab if it's private or reposts.
                when (_state.value.selectedTab) {
                    TokProfileTab.PRIVATE -> if (isSelfResolved) loadPrivateVideos(reset = true)
                    TokProfileTab.REPOSTS -> loadReposts(reset = true)
                    else -> Unit
                }
            }
        }
    }

    private fun loadVideos(reset: Boolean) {
        val uid = targetUserId
        val grid = _state.value.videos
        if (uid <= 0L) return
        if (!reset && (grid.loading || grid.appending || grid.endReached)) return

        val offset = if (reset) 0 else grid.items.size
        _state.update {
            it.copy(
                videos = if (reset) {
                    it.videos.copy(loading = true, failed = false)
                } else {
                    it.videos.copy(appending = true)
                },
            )
        }

        viewModelScope.launch {
            when (
                val result = libraryRepository.userVideos(
                    userId = uid,
                    offset = offset,
                    perPage = ShortsRepository.GRID_PAGE,
                    visibility = ShortsLibraryRepository.VISIBILITY_ALL,
                )
            ) {
                is AppResult.Success -> _state.update { current ->
                    val merged = if (reset) result.data.items else appendUniqueShorts(current.videos.items, result.data.items)
                    current.copy(
                        videos = current.videos.copy(
                            items = merged,
                            loading = false,
                            loaded = true,
                            appending = false,
                            endReached = !result.data.hasMore,
                            failed = false,
                        ),
                    )
                }
                is AppResult.Failure -> _state.update { current ->
                    current.copy(
                        videos = current.videos.copy(
                            loading = false,
                            appending = false,
                            failed = reset && current.videos.items.isEmpty(),
                        ),
                        message = result.error.explain(),
                    )
                }
            }
        }
    }

    private fun loadPrivateVideos(reset: Boolean) {
        val uid = targetUserId
        val grid = _state.value.privateVideos
        if (uid <= 0L || !_state.value.isSelf) return
        if (!reset && (grid.loading || grid.appending || grid.endReached)) return

        val offset = if (reset) 0 else grid.items.size
        _state.update {
            it.copy(
                privateVideos = if (reset) {
                    it.privateVideos.copy(loading = true, failed = false)
                } else {
                    it.privateVideos.copy(appending = true)
                },
            )
        }

        viewModelScope.launch {
            when (
                val result = libraryRepository.userVideos(
                    userId = uid,
                    offset = offset,
                    perPage = ShortsRepository.GRID_PAGE,
                    visibility = ShortsLibraryRepository.VISIBILITY_PRIVATE,
                )
            ) {
                is AppResult.Success -> _state.update { current ->
                    val merged = if (reset) result.data.items else appendUniqueShorts(current.privateVideos.items, result.data.items)
                    current.copy(
                        privateVideos = current.privateVideos.copy(
                            items = merged,
                            loading = false,
                            loaded = true,
                            appending = false,
                            endReached = !result.data.hasMore,
                            failed = false,
                        ),
                    )
                }
                is AppResult.Failure -> _state.update { current ->
                    current.copy(
                        privateVideos = current.privateVideos.copy(
                            loading = false,
                            appending = false,
                            failed = reset && current.privateVideos.items.isEmpty(),
                        ),
                        message = result.error.explain(),
                    )
                }
            }
        }
    }

    private fun loadReposts(reset: Boolean) {
        val uid = targetUserId
        val grid = _state.value.reposts
        if (uid <= 0L) return
        if (!reset && (grid.loading || grid.appending || grid.endReached)) return

        val offset = if (reset) 0 else grid.items.size
        _state.update {
            it.copy(
                reposts = if (reset) {
                    it.reposts.copy(loading = true, failed = false)
                } else {
                    it.reposts.copy(appending = true)
                },
            )
        }

        viewModelScope.launch {
            when (val result = shortsRepository.userReposts(uid, offset = offset, perPage = ShortsRepository.GRID_PAGE)) {
                is AppResult.Success -> _state.update { current ->
                    val merged = if (reset) result.data.items else appendUniqueShorts(current.reposts.items, result.data.items)
                    val end = !result.data.hasMore || result.data.items.size < ShortsRepository.GRID_PAGE
                    current.copy(
                        reposts = current.reposts.copy(
                            items = merged,
                            loading = false,
                            loaded = true,
                            appending = false,
                            endReached = end,
                            failed = false,
                        ),
                    )
                }
                is AppResult.Failure -> _state.update { current ->
                    current.copy(
                        reposts = current.reposts.copy(
                            loading = false,
                            appending = false,
                            failed = reset && current.reposts.items.isEmpty(),
                        ),
                        message = result.error.explain(),
                    )
                }
            }
        }
    }

    private fun loadCollections() {
        val uid = targetUserId
        if (uid <= 0L) return
        _state.update { it.copy(collectionsLoading = true) }

        viewModelScope.launch {
            val result = if (_state.value.isSelf) {
                libraryRepository.myCollections()
            } else {
                libraryRepository.userCollections(uid)
            }
            when (result) {
                is AppResult.Success -> _state.update {
                    it.copy(collections = result.data, collectionsLoading = false, collectionsLoaded = true)
                }
                is AppResult.Failure -> _state.update {
                    it.copy(collectionsLoading = false, message = result.error.explain())
                }
            }
        }
    }

    private fun loadLiked(reset: Boolean) {
        val uid = targetUserId
        val grid = _state.value.liked
        if (uid <= 0L) return
        if (!reset && (grid.loading || grid.appending || grid.endReached)) return

        val offset = if (reset) 0 else grid.items.size
        _state.update {
            it.copy(
                liked = if (reset) {
                    it.liked.copy(loading = true, failed = false)
                } else {
                    it.liked.copy(appending = true)
                },
            )
        }

        viewModelScope.launch {
            when (val result = libraryRepository.userLiked(uid, offset = offset, perPage = ShortsRepository.GRID_PAGE)) {
                is AppResult.Success -> _state.update { current ->
                    val merged = if (reset) result.data.items else appendUniqueShorts(current.liked.items, result.data.items)
                    current.copy(
                        likedPublic = current.isSelf || result.data.isPublic,
                        liked = current.liked.copy(
                            items = merged,
                            loading = false,
                            loaded = true,
                            appending = false,
                            endReached = !result.data.hasMore,
                            failed = false,
                        ),
                    )
                }
                is AppResult.Failure -> _state.update { current ->
                    current.copy(
                        liked = current.liked.copy(
                            loading = false,
                            appending = false,
                            failed = reset && current.liked.items.isEmpty(),
                        ),
                        message = if (result.error is AppError.Forbidden) null else result.error.explain(),
                    )
                }
            }
        }
    }

    private companion object {
        const val STALE_MS = 60_000L
    }
}
