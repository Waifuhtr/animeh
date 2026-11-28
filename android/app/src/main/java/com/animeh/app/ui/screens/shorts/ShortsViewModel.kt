package com.animeh.app.ui.screens.shorts

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.animeh.app.core.AppError
import com.animeh.app.core.AppResult
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortCommentDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.repository.ShortsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import com.animeh.app.data.prefs.SettingsStore
import androidx.lifecycle.SavedStateHandle
import android.content.Context
import com.animeh.app.R
import com.animeh.app.data.repository.ShortDownloader
import com.animeh.app.data.repository.ShortsLibraryRepository
import com.animeh.app.data.repository.WatchEventQueue
import com.animeh.app.data.repository.WatchSample
import dagger.hilt.android.qualifiers.ApplicationContext
import com.animeh.app.ui.screens.shorts.feed.TokPlaybackPrefs
import com.animeh.app.ui.screens.shorts.feed.sanitizeSpeed
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Named

@Immutable
data class ShortsFeedState(
    val items: List<ShortDto> = emptyList(),
    val tab: String = ShortsRepository.TAB_FOR_YOU,
    val loading: Boolean = true,
    val appending: Boolean = false,
    val endReached: Boolean = false,
    val error: AppError? = null,
    /** Shown as a snackbar and cleared once read. */
    val message: String? = null,
    /** A fixed list (one video from a link, or a grid's videos) — no tabs, no paging. */
    val fixed: Boolean = false,
    /** Which page a fixed list opens on. */
    val startPage: Int = 0,
    /** The linked video does not exist or is not visible to this viewer. */
    val notFound: Boolean = false,
) {
    val isEmpty: Boolean get() = items.isEmpty() && !loading && error == null
}

/**
 * The swipe feed.
 *
 * Reactions are written to the list first and sent after, because a like that
 * waits for a round trip on a phone connection reads as a broken button. The
 * server's own row replaces the guess when it lands, so a refused like — the
 * account signed out, say — corrects itself rather than lying.
 */
@HiltViewModel
class ShortsViewModel @Inject constructor(
    private val repository: ShortsRepository,
    /**
     * The app's own HTTP client, handed to the feed's player.
     *
     * Injected here rather than reached for in the composable so the screen
     * stays free of Hilt entry points. Media over the same client means the
     * same connection pool and the same TLS session the feed request opened —
     * one fewer handshake per video.
     */
    @Named("base_client") val httpClient: OkHttpClient,
    private val settings: SettingsStore,
    private val downloader: ShortDownloader,
    private val library: ShortsLibraryRepository,
    private val watchEvents: WatchEventQueue,
    @ApplicationContext private val appContext: Context,
    handle: SavedStateHandle,
) : ViewModel() {

    /** Set on the /tok/ link route: open this one video. */
    private val linkSlug: String? = handle.get<String>("slug")?.takeIf { it.isNotBlank() }

    /** Set on the by-id route (notifications, tag and sound grids). */
    private val linkId: Long? = handle.get<String>("shortId")?.toLongOrNull()?.takeIf { it > 0L }

    /** Set on the grid route: the list travels in [TokFeedHandoff]. */
    private val listMode: Boolean = handle.get<String>("mode") == "list"

    /** Speed, auto-scroll and data saver, as the long-press menu sets them. */
    val playback: StateFlow<TokPlaybackPrefs> = settings.tokPlayback
        .stateIn(viewModelScope, SharingStarted.Eagerly, TokPlaybackPrefs())

    fun setSpeed(speed: Float) {
        viewModelScope.launch { settings.setTokSpeed(sanitizeSpeed(speed)) }
    }

    fun setAutoScroll(on: Boolean) {
        viewModelScope.launch { settings.setTokAutoScroll(on) }
    }

    fun setDataSaver(on: Boolean) {
        viewModelScope.launch { settings.setTokDataSaver(on) }
    }

    /** The Home tab pressed again while already on it: start over. */
    fun refresh() {
        if (_state.value.fixed) return
        counted.clear()
        load(_state.value.tab)
    }

    private val _state = MutableStateFlow(ShortsFeedState())
    val state: StateFlow<ShortsFeedState> = _state.asStateFlow()

    private var loadJob: Job? = null

    /** Which videos have already been counted, so a swipe back does not recount. */
    private val counted = mutableSetOf<Long>()

    init {
        when {
            linkSlug != null -> openSlug(linkSlug)
            linkId != null -> openId(linkId)
            listMode -> {
                val handed = TokFeedHandoff.take()
                _state.value = ShortsFeedState(
                    items = handed?.items.orEmpty(),
                    loading = false,
                    endReached = true,
                    fixed = true,
                    startPage = handed?.start ?: 0,
                    notFound = handed == null || handed.items.isEmpty(),
                )
            }
            else -> load(ShortsRepository.TAB_FOR_YOU)
        }

        // A video uploaded on another screen is a feed that is now out of date,
        // and the only way to see it used to be leaving AnimehTok and coming
        // back. `counted` is cleared with it: the new list is a new list, and
        // the views already sent were for the old one.
        viewModelScope.launch {
            repository.changed.collect {
                if (_state.value.fixed) return@collect
                counted.clear()
                load(_state.value.tab)
            }
        }
    }

    fun setTab(tab: String) {
        if (_state.value.tab == tab) return
        load(tab)
    }

    fun retry() {
        when {
            linkSlug != null -> openSlug(linkSlug)
            linkId != null -> openId(linkId)
            !_state.value.fixed -> load(_state.value.tab)
        }
    }

    private fun openId(id: Long) {
        loadJob?.cancel()
        _state.value = ShortsFeedState(loading = true, fixed = true, endReached = true)
        loadJob = viewModelScope.launch {
            when (val result = repository.short(id)) {
                is AppResult.Success -> _state.update { it.copy(items = listOf(result.data), loading = false) }
                is AppResult.Failure -> _state.update {
                    if (result.error is AppError.NotFound) it.copy(loading = false, notFound = true)
                    else it.copy(loading = false, error = result.error)
                }
            }
        }
    }

    private fun openSlug(slug: String) {
        loadJob?.cancel()
        _state.value = ShortsFeedState(loading = true, fixed = true, endReached = true)
        loadJob = viewModelScope.launch {
            when (val result = repository.shortBySlug(slug)) {
                is AppResult.Success -> _state.update { it.copy(items = listOf(result.data), loading = false) }
                is AppResult.Failure -> _state.update {
                    // 404 is the same answer for "deleted" and "private": the
                    // ghost screen says exactly that and nothing more.
                    if (result.error is AppError.NotFound) it.copy(loading = false, notFound = true)
                    else it.copy(loading = false, error = result.error)
                }
            }
        }
    }

    private fun load(tab: String) {
        loadJob?.cancel()

        _state.update {
            it.copy(tab = tab, loading = true, error = null, items = emptyList(), endReached = false)
        }

        loadJob = viewModelScope.launch {
            when (val result = repository.feed(tab, offset = 0)) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        items = result.data,
                        loading = false,
                        endReached = result.data.size < ShortsRepository.FEED_PAGE,
                    )
                }

                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, error = result.error)
                }
            }
        }
    }

    /**
     * Fetch the next page as the end comes into view.
     *
     * Called from the pager rather than from a scroll listener: the feed is one
     * video per page, so "three from the end" is a page index and not a pixel
     * offset.
     */
    fun loadMoreIfNeeded(page: Int) {
        val current = _state.value

        if (current.fixed || current.appending || current.endReached || current.loading) return
        if (page < current.items.size - PREFETCH_AHEAD) return

        _state.update { it.copy(appending = true) }

        viewModelScope.launch {
            when (val result = repository.feed(current.tab, offset = current.items.size)) {
                is AppResult.Success -> _state.update { state ->
                    // Ids already on screen are dropped: the For You feed sorts
                    // by what the viewer has seen, and a video counted between
                    // two pages can move across the boundary and arrive twice.
                    val known = state.items.mapTo(mutableSetOf()) { it.id }
                    val fresh = result.data.filterNot { it.id in known }

                    state.copy(
                        items = state.items + fresh,
                        appending = false,
                        endReached = result.data.isEmpty(),
                    )
                }

                // A failed page keeps what is on screen; the next swipe retries.
                is AppResult.Failure -> _state.update { it.copy(appending = false) }
            }
        }
    }

    /** Count a view once the video has actually been on screen. */
    fun watched(id: Long) {
        if (!counted.add(id)) return

        viewModelScope.launch { repository.countView(id) }
    }

    fun toggleLike(short: ShortDto) {
        val wanted = !short.liked

        // Guessed on screen immediately, then replaced by the server's row.
        replace(
            short.copy(
                liked = wanted,
                likeCount = (short.likeCount + if (wanted) 1 else -1).coerceAtLeast(0),
            )
        )

        viewModelScope.launch {
            when (val result = repository.setLiked(short.id, wanted)) {
                is AppResult.Success -> replace(result.data)
                is AppResult.Failure -> {
                    replace(short)
                    say(result.error.explain())
                }
            }
        }
    }

    /** Repost from the long-press menu; guessed on screen, then the server's row. */
    fun toggleRepost(short: ShortDto) {
        val wanted = !short.reposted
        replace(
            short.copy(
                reposted = wanted,
                repostCount = (short.repostCount + if (wanted) 1 else -1).coerceAtLeast(0),
            )
        )
        viewModelScope.launch {
            when (val result = repository.setReposted(short.id, wanted)) {
                is AppResult.Success -> replace(result.data)
                is AppResult.Failure -> {
                    replace(short)
                    say(result.error.explain())
                }
            }
        }
    }

    /** Save the original file to the gallery — no re-encode, no watermark. */
    fun saveToDevice(short: ShortDto) {
        say(appContext.getString(R.string.tok_download_started))
        viewModelScope.launch {
            val result = downloader.save(short.id, short.slug.ifBlank { short.id.toString() }, repository)
            say(
                appContext.getString(
                    if (result.isSuccess) R.string.tok_download_done else R.string.tok_download_failed
                )
            )
        }
    }

    fun toggleSave(short: ShortDto) {
        val wanted = !short.saved

        replace(
            short.copy(
                saved = wanted,
                saveCount = (short.saveCount + if (wanted) 1 else -1).coerceAtLeast(0),
            )
        )

        viewModelScope.launch {
            when (val result = repository.setSaved(short.id, wanted)) {
                is AppResult.Success -> replace(result.data)
                is AppResult.Failure -> {
                    replace(short)
                    say(result.error.explain())
                }
            }
        }
    }

    fun toggleFollow(short: ShortDto) {
        val wanted = !short.following

        // Every video by the same creator moves together: following somebody
        // from one video and seeing "Takip et" on the next is a bug the viewer
        // can see.
        setFollowing(short.creator.id, wanted)

        viewModelScope.launch {
            when (val result = repository.setFollowing(short.creator.id, wanted)) {
                is AppResult.Success -> setFollowing(short.creator.id, result.data.following)
                is AppResult.Failure -> {
                    setFollowing(short.creator.id, !wanted)
                    say(result.error.explain())
                }
            }
        }
    }

    fun delete(short: ShortDto) {
        viewModelScope.launch {
            when (val result = repository.delete(short.id)) {
                is AppResult.Success -> _state.update { state ->
                    state.copy(items = state.items.filterNot { it.id == short.id })
                }

                is AppResult.Failure -> say(result.error.explain())
            }
        }
    }

    /**
     * "İlgilenmiyorum": the video leaves the feed at once and the server is
     * told after; a failed call puts nothing back — the viewer has said no.
     */
    fun notInterested(short: ShortDto) {
        _state.update { state -> state.copy(items = state.items.filterNot { it.id == short.id }) }
        say(appContext.getString(R.string.tok_not_interested_done))
        viewModelScope.launch {
            val result = repository.notInterested(short.id)
            if (result is AppResult.Failure && result.error !is AppError.Unauthorized) say(result.error.explain())
        }
    }

    /** A report from the long-press menu; [reason] is one of [TOK_REPORT_REASONS]. */
    fun report(short: ShortDto, reason: String) {
        viewModelScope.launch {
            when (val result = library.reportShort(short.id, reason)) {
                is AppResult.Success -> say(appContext.getString(R.string.tok_report_sent))
                is AppResult.Failure -> say(result.error.explain())
            }
        }
    }

    /**
     * One viewing of one video, as the pager leaves it (plan C1). Kept in
     * Room and sent in batches of up to 50.
     */
    fun recordWatch(shortId: Long, watchedMs: Long, durationMs: Long, loops: Int) {
        viewModelScope.launch {
            val due = watchEvents.record(WatchSample(shortId, watchedMs, durationMs, loops))
            if (due) watchEvents.flush(repository)
        }
    }

    /** Send what is queued — called when the app goes to the background. */
    fun flushWatchEvents() {
        viewModelScope.launch { watchEvents.flush(repository) }
    }

    /** The comment sheet writes back here so the count under the video moves. */
    fun setCommentCount(shortId: Long, count: Long) {
        _state.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.id == shortId) it.copy(commentCount = count.coerceAtLeast(0)) else it
                }
            )
        }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    private fun replace(short: ShortDto) {
        _state.update { state ->
            state.copy(items = state.items.map { if (it.id == short.id) short else it })
        }
    }

    private fun setFollowing(creatorId: Long, following: Boolean) {
        _state.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.creator.id == creatorId) it.copy(following = following) else it
                }
            )
        }
    }

    private fun say(message: String) {
        _state.update { it.copy(message = message) }
    }

    private companion object {
        /** How many videos from the end to start fetching the next page. */
        const val PREFETCH_AHEAD = 3
    }
}

/* ── Comments ────────────────────────────────────────────────────────── */

@Immutable
data class ShortCommentsState(
    val shortId: Long = 0,
    val comments: List<ShortCommentDto> = emptyList(),
    /** Replies, by the id of the comment they hang under. */
    val replies: Map<Long, List<ShortCommentDto>> = emptyMap(),
    val expanded: Set<Long> = emptySet(),
    val total: Long = 0,
    val loading: Boolean = true,
    val sending: Boolean = false,
    /** The comment being replied to, or null for a new top-level one. */
    val replyingTo: ShortCommentDto? = null,
    val message: String? = null,
    /** "top" (likes, then newest) or "new". */
    val sort: String = "top",
    /** False when the creator switched comments off: no input, only a note. */
    val commentsEnabled: Boolean = true,
    /** People matching the "@…" being typed, for the row over the input. */
    val suggestions: List<com.animeh.app.data.remote.dto.ShortCreatorDto> = emptyList(),
)

/**
 * One video's comments.
 *
 * Its own view model rather than more state on the feed's: the sheet is opened
 * for one video at a time, and keeping a map of every video's comments in the
 * feed would mean holding all of them for a session of scrolling.
 */
@HiltViewModel
class ShortCommentsViewModel @Inject constructor(
    private val repository: ShortsRepository,
    private val library: ShortsLibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ShortCommentsState())
    val state: StateFlow<ShortCommentsState> = _state.asStateFlow()

    private var loadJob: Job? = null

    fun open(shortId: Long, sort: String = _state.value.sort) {
        if (_state.value.shortId == shortId && _state.value.sort == sort && !_state.value.loading) return

        loadJob?.cancel()
        _state.value = ShortCommentsState(shortId = shortId, loading = true, sort = sort)

        loadJob = viewModelScope.launch {
            when (val result = repository.comments(shortId, sort = sort)) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        comments = result.data.items,
                        total = result.data.total,
                        commentsEnabled = result.data.commentsEnabled,
                        loading = false,
                    )
                }

                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, message = result.error.explain())
                }
            }
        }
    }

    fun setSort(sort: String) {
        val id = _state.value.shortId
        if (id != 0L) open(id, sort)
    }

    /** Show or hide the replies under one comment, fetching them the first time. */
    fun toggleReplies(comment: ShortCommentDto) {
        val current = _state.value

        if (comment.id in current.expanded) {
            _state.update { it.copy(expanded = it.expanded - comment.id) }
            return
        }

        _state.update { it.copy(expanded = it.expanded + comment.id) }

        if (current.replies.containsKey(comment.id)) return

        viewModelScope.launch {
            when (val result = repository.comments(current.shortId, parent = comment.id)) {
                is AppResult.Success -> _state.update {
                    it.copy(replies = it.replies + (comment.id to result.data.items))
                }

                is AppResult.Failure -> _state.update {
                    it.copy(message = result.error.explain())
                }
            }
        }
    }

    fun replyTo(comment: ShortCommentDto?) {
        _state.update { it.copy(replyingTo = comment) }
    }

    /**
     * Post a comment.
     *
     * @param onCounted the new total, so the number under the video moves too.
     */
    fun send(body: String, onCounted: (Long) -> Unit) {
        val text = body.trim()
        if (text.isEmpty() || _state.value.sending) return

        val current = _state.value
        val parent = current.replyingTo

        _state.update { it.copy(sending = true) }

        viewModelScope.launch {
            val result = repository.comment(current.shortId, text, parent?.id ?: 0)

            when (result) {
                is AppResult.Success -> {
                    _state.update { state ->
                        val added = result.data

                        if (parent == null) {
                            state.copy(
                                comments = listOf(added) + state.comments,
                                total = state.total + 1,
                                sending = false,
                                replyingTo = null,
                            )
                        } else {
                            // A reply lands under its parent and opens it, so
                            // the person who wrote it can see that it arrived.
                            val under = state.replies[parent.id].orEmpty() + added

                            state.copy(
                                replies = state.replies + (parent.id to under),
                                expanded = state.expanded + parent.id,
                                comments = state.comments.map {
                                    if (it.id == parent.id) it.copy(replyCount = it.replyCount + 1) else it
                                },
                                total = state.total + 1,
                                sending = false,
                                replyingTo = null,
                            )
                        }
                    }

                    onCounted(_state.value.total)
                }

                is AppResult.Failure -> _state.update {
                    it.copy(sending = false, message = result.error.explain())
                }
            }
        }
    }

    fun toggleLike(comment: ShortCommentDto) {
        val wanted = !comment.liked

        replace(
            comment.copy(
                liked = wanted,
                likeCount = (comment.likeCount + if (wanted) 1 else -1).coerceAtLeast(0),
            )
        )

        viewModelScope.launch {
            when (val result = repository.setCommentLiked(comment.id, wanted)) {
                is AppResult.Success -> replace(result.data)
                is AppResult.Failure -> {
                    replace(comment)
                    _state.update { it.copy(message = result.error.explain()) }
                }
            }
        }
    }

    fun delete(comment: ShortCommentDto, onCounted: (Long) -> Unit) {
        viewModelScope.launch {
            when (val result = repository.deleteComment(comment.id)) {
                is AppResult.Success -> {
                    _state.update { state ->
                        if (comment.parentId > 0) {
                            val under = state.replies[comment.parentId].orEmpty()
                                .filterNot { it.id == comment.id }

                            state.copy(
                                replies = state.replies + (comment.parentId to under),
                                comments = state.comments.map {
                                    if (it.id == comment.parentId) {
                                        it.copy(replyCount = (it.replyCount - 1).coerceAtLeast(0))
                                    } else {
                                        it
                                    }
                                },
                                total = (state.total - 1).coerceAtLeast(0),
                            )
                        } else {
                            // Deleting a comment takes its replies with it on
                            // the server, so the total loses all of them.
                            val gone = 1 + state.replies[comment.id].orEmpty().size

                            state.copy(
                                comments = state.comments.filterNot { it.id == comment.id },
                                replies = state.replies - comment.id,
                                total = (state.total - gone).coerceAtLeast(0),
                            )
                        }
                    }

                    onCounted(_state.value.total)
                }

                is AppResult.Failure -> _state.update {
                    it.copy(message = result.error.explain())
                }
            }
        }
    }

    /**
     * The creator pins or unpins a top-level comment. The list is fetched
     * again after, because a pin moves the comment to the top and can take
     * the pin off another.
     */
    fun togglePin(comment: ShortCommentDto) {
        viewModelScope.launch {
            when (val result = repository.setCommentPinned(comment.id, !comment.pinned)) {
                is AppResult.Success -> reload()
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    /** The down arrow: private, so only the viewer's own state changes. */
    fun toggleDislike(comment: ShortCommentDto) {
        val wanted = !comment.disliked
        replace(comment.copy(disliked = wanted))
        viewModelScope.launch {
            when (val result = repository.setCommentDisliked(comment.id, wanted)) {
                is AppResult.Success -> replace(result.data)
                is AppResult.Failure -> {
                    replace(comment)
                    _state.update { it.copy(message = result.error.explain()) }
                }
            }
        }
    }

    fun report(comment: ShortCommentDto, reason: String, thanks: String) {
        viewModelScope.launch {
            when (val result = library.reportComment(comment.id, reason)) {
                is AppResult.Success -> _state.update { it.copy(message = thanks) }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    private var suggestJob: Job? = null

    /**
     * The "@…" at the end of the draft, or null when there is none. Waits a
     * moment so a fast typist sends one request, not one per letter.
     */
    fun suggest(query: String?) {
        suggestJob?.cancel()
        if (query.isNullOrBlank()) {
            _state.update { it.copy(suggestions = emptyList()) }
            return
        }
        suggestJob = viewModelScope.launch {
            kotlinx.coroutines.delay(SUGGEST_DELAY_MS)
            val found = (repository.suggestUsers(query) as? AppResult.Success)?.data.orEmpty()
            _state.update { it.copy(suggestions = found.take(SUGGEST_MAX)) }
        }
    }

    private fun reload() {
        val id = _state.value.shortId
        if (id == 0L) return
        _state.update { it.copy(loading = true) }
        open(id)
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    private companion object {
        const val SUGGEST_DELAY_MS = 250L
        const val SUGGEST_MAX = 6
    }

    private fun replace(comment: ShortCommentDto) {
        _state.update { state ->
            if (comment.parentId > 0) {
                val under = state.replies[comment.parentId].orEmpty()
                    .map { if (it.id == comment.id) comment else it }

                state.copy(replies = state.replies + (comment.parentId to under))
            } else {
                state.copy(comments = state.comments.map { if (it.id == comment.id) comment else it })
            }
        }
    }
}
