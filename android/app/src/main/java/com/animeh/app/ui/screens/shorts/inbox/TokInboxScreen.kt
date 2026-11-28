package com.animeh.app.ui.screens.shorts.inbox

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortNotificationDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.feed.tokAgo
import com.animeh.app.ui.screens.shorts.profile.TokEmptyMessage
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Activity filter chips for [TokInboxScreen], mapped 1:1 to `ShortsRepository.NOTE_KIND_*`. */
enum class TokInboxFilter(
    val apiKind: String,
    @StringRes val labelRes: Int,
) {
    ALL(ShortsRepository.NOTE_KIND_ALL, R.string.tok_inbox_filter_all),
    LIKES(ShortsRepository.NOTE_KIND_LIKES, R.string.tok_inbox_filter_likes),
    COMMENTS(ShortsRepository.NOTE_KIND_COMMENTS, R.string.tok_inbox_filter_comments),
    MENTIONS(ShortsRepository.NOTE_KIND_MENTIONS, R.string.tok_inbox_filter_mentions),
    FOLLOWERS(ShortsRepository.NOTE_KIND_FOLLOWERS, R.string.tok_inbox_filter_followers),
}

/** Pure reverse mapping from API `kind` query value to [TokInboxFilter]. */
fun inboxFilterForKind(kind: String): TokInboxFilter =
    TokInboxFilter.entries.firstOrNull { it.apiKind == kind } ?: TokInboxFilter.ALL

/** Pure navigation target for tapping an inbox notification row. */
sealed interface InboxTapTarget {
    data class Short(val shortId: Long) : InboxTapTarget
    data class Creator(val creatorId: Long) : InboxTapTarget
    data object None : InboxTapTarget
}

/** Video notifications with a positive `short_id` open the video; otherwise open the actor profile. */
fun resolveInboxTap(note: ShortNotificationDto): InboxTapTarget = when {
    note.shortId > 0L -> InboxTapTarget.Short(note.shortId)
    note.actor.id > 0L -> InboxTapTarget.Creator(note.actor.id)
    else -> InboxTapTarget.None
}

/** Pure Turkish string resource selector for all notification kinds. */
@StringRes
fun inboxMessageResForKind(kind: String): Int = when (kind) {
    ShortsRepository.NOTE_FOLLOW -> R.string.tok_note_follow
    ShortsRepository.NOTE_LIKE -> R.string.tok_note_like
    ShortsRepository.NOTE_COMMENT -> R.string.tok_note_comment
    ShortsRepository.NOTE_MENTION -> R.string.tok_inbox_note_mention
    ShortsRepository.NOTE_REPOST -> R.string.tok_inbox_note_repost
    ShortsRepository.NOTE_COMMENT_REPLY -> R.string.tok_inbox_note_comment_reply
    ShortsRepository.NOTE_COMMENT_LIKE -> R.string.tok_inbox_note_comment_like
    ShortsRepository.NOTE_PIN -> R.string.tok_inbox_note_pin
    ShortsRepository.NOTE_SCHEDULED_LIVE -> R.string.tok_inbox_note_scheduled_live
    else -> R.string.tok_inbox_note_generic
}

/** Whether the notification message format string takes no actor placeholder. */
fun inboxMessageHasActorArg(kind: String): Boolean =
    kind != ShortsRepository.NOTE_SCHEDULED_LIVE

@Immutable
data class TokInboxUiState(
    val filter: TokInboxFilter = TokInboxFilter.ALL,
    val items: List<ShortNotificationDto> = emptyList(),
    val unread: Int = 0,
    val loading: Boolean = true,
    val failed: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokInboxViewModel @Inject constructor(
    private val repository: ShortsRepository,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 30_000L)
    private val _state = MutableStateFlow(TokInboxUiState())
    val state: StateFlow<TokInboxUiState> = _state.asStateFlow()

    init {
        load(filter = TokInboxFilter.ALL)
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { repository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (staleness.isStale) {
            load(filter = _state.value.filter, silent = true)
        }
    }

    fun selectFilter(filter: TokInboxFilter) {
        if (filter == _state.value.filter && !_state.value.failed) return
        _state.update { it.copy(filter = filter) }
        load(filter = filter)
    }

    fun refresh() = load(filter = _state.value.filter)

    fun load(filter: TokInboxFilter = _state.value.filter, silent: Boolean = false) {
        if (!silent) {
            _state.update { it.copy(filter = filter, loading = true, failed = false) }
        }

        viewModelScope.launch {
            // Keep loading=true while reading cache on ALL so markSeen only runs once the network confirms.
            if (filter == TokInboxFilter.ALL && _state.value.items.isEmpty()) {
                repository.cachedNotifications()?.let { cached ->
                    _state.update { current ->
                        if (current.filter == TokInboxFilter.ALL) {
                            current.copy(items = cached.items, unread = cached.unread)
                        } else {
                            current
                        }
                    }
                }
            }

            when (val result = repository.notifications(filter.apiKind)) {
                is AppResult.Success -> {
                    staleness.loaded()
                    _state.update { current ->
                        if (current.filter != filter) current
                        else current.copy(
                            items = result.data.items,
                            unread = result.data.unread,
                            loading = false,
                            failed = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { current ->
                    if (current.filter != filter) current
                    else current.copy(
                        loading = false,
                        failed = current.items.isEmpty(),
                        message = if (!silent) result.error.explain() else current.message,
                    )
                }
            }
        }
    }

    /**
     * Marks notifications seen as soon as the list finishes loading, matching
     * `ShortNotificationsViewModel.markSeen` optimistic badge clear behavior.
     */
    fun markSeen() {
        if (_state.value.unread == 0) return
        _state.update { it.copy(unread = 0) }
        viewModelScope.launch { repository.notificationsSeen() }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
}

@Composable
fun TokInboxScreen(
    onOpenCreator: (Long) -> Unit,
    onOpenShort: (Long) -> Unit,
    onBack: (() -> Unit)? = null,
    viewModel: TokInboxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val nowMs = remember(state.items) { System.currentTimeMillis() }

    OnResumed(viewModel::onResumed)

    LaunchedEffect(state.loading) {
        if (!state.loading) viewModel.markSeen()
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    Scaffold(
        containerColor = TokColors.Sheet,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TokColors.Sheet,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                title = {
                    Text(
                        text = stringResource(R.string.tok_inbox_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(TokIcons.Back, contentDescription = stringResource(R.string.tok_common_back))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(TokColors.Sheet),
        ) {
            InboxFilterRow(
                selected = state.filter,
                onSelect = viewModel::selectFilter,
            )

            HorizontalDivider(color = TokColors.Divider)

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.loading && state.items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = TokColors.Red)
                        }
                    }

                    state.failed && state.items.isEmpty() -> {
                        TokEmptyMessage(
                            message = stringResource(R.string.tok_common_load_failed),
                            actionLabel = stringResource(R.string.tok_common_retry),
                            onAction = viewModel::refresh,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    state.items.isEmpty() -> {
                        TokEmptyMessage(
                            message = stringResource(
                                if (state.filter == TokInboxFilter.ALL) {
                                    R.string.tok_notifications_empty
                                } else {
                                    R.string.tok_inbox_empty
                                },
                            ),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(
                                items = state.items,
                                key = { note -> "${note.kind}-${note.actor.id}-${note.shortId}-${note.createdAt}-${note.body.hashCode()}" },
                            ) { note ->
                                InboxNotificationRow(
                                    note = note,
                                    nowMs = nowMs,
                                    onTapRow = {
                                        when (val target = resolveInboxTap(note)) {
                                            is InboxTapTarget.Short -> onOpenShort(target.shortId)
                                            is InboxTapTarget.Creator -> onOpenCreator(target.creatorId)
                                            InboxTapTarget.None -> Unit
                                        }
                                    },
                                    onTapAvatar = {
                                        if (note.actor.id > 0L) onOpenCreator(note.actor.id)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxFilterRow(
    selected: TokInboxFilter,
    onSelect: (TokInboxFilter) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(TokInboxFilter.entries, key = { it.apiKind }) { filter ->
            val active = filter == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(if (active) TokColors.Red else Color.White.copy(alpha = 0.08f))
                    .border(
                        width = 1.dp,
                        color = if (active) TokColors.Red else TokColors.Divider,
                        shape = RoundedCornerShape(18.dp),
                    )
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    text = stringResource(filter.labelRes),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun InboxNotificationRow(
    note: ShortNotificationDto,
    nowMs: Long,
    onTapRow: () -> Unit,
    onTapAvatar: () -> Unit,
) {
    val who = note.actor.displayName.ifBlank { note.actor.username }
    val msgRes = inboxMessageResForKind(note.kind)
    val sentence = if (inboxMessageHasActorArg(note.kind)) {
        stringResource(msgRes, who)
    } else {
        stringResource(msgRes)
    }
    val ago = tokAgo(note.createdAt, nowMs)
    val (badgeIcon, badgeColor) = kindBadge(note.kind)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (note.unread) Color.White.copy(alpha = 0.05f) else Color.Transparent)
            .clickable(onClick = onTapRow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clickable(onClick = onTapAvatar),
        ) {
            if (note.actor.avatar.isNotBlank()) {
                AsyncImage(
                    model = note.actor.avatar,
                    contentDescription = who,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (note.kind == ShortsRepository.NOTE_SCHEDULED_LIVE) TokIcons.Videos else TokIcons.Profile,
                        contentDescription = null,
                        tint = TokColors.Muted,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(19.dp)
                    .clip(CircleShape)
                    .background(badgeColor)
                    .border(1.5.dp, TokColors.Sheet, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = badgeIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(11.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = sentence,
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = if (note.unread) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (note.body.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = note.body,
                    color = TokColors.Muted,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!ago.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = ago,
                    color = TokColors.Muted,
                    fontSize = 11.sp,
                )
            }
        }

        if (note.unread) {
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(TokColors.Red),
            )
        }
    }
}

private fun kindBadge(kind: String): Pair<ImageVector, Color> = when (kind) {
    ShortsRepository.NOTE_LIKE,
    ShortsRepository.NOTE_COMMENT_LIKE,
    -> TokIcons.Heart to TokColors.Red

    ShortsRepository.NOTE_COMMENT,
    ShortsRepository.NOTE_COMMENT_REPLY,
    -> TokIcons.Comment to Color(0xFF3B82F6)

    ShortsRepository.NOTE_MENTION -> Icons.Default.AlternateEmail to Color(0xFF06B6D4)
    ShortsRepository.NOTE_REPOST -> TokIcons.Repost to Color(0xFF10B981)
    ShortsRepository.NOTE_PIN -> Icons.Default.PushPin to Color(0xFFF59E0B)
    ShortsRepository.NOTE_SCHEDULED_LIVE -> Icons.Default.Schedule to TokColors.Red
    ShortsRepository.NOTE_FOLLOW -> TokIcons.Profile to Color(0xFF8B5CF6)
    else -> TokIcons.Bell to TokColors.Muted
}
