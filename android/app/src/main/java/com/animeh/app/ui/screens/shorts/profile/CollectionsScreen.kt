package com.animeh.app.ui.screens.shorts.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.DataChanges
import com.animeh.app.core.Staleness
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortCollectionDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortPlaylistDto
import com.animeh.app.data.repository.AuthRepository
import com.animeh.app.data.repository.ShortsLibraryRepository
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokFeedHandoff
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Maximum length for collection and playlist names, matching server contract. */
const val COLLECTION_NAME_MAX_LENGTH = 40

enum class CollectionNameError {
    NONE,
    EMPTY,
    TOO_LONG,
}

/** Pure validator for collection/playlist names (1..40 trimmed characters). */
fun validateCollectionName(raw: String): CollectionNameError {
    val clean = raw.trim()
    return when {
        clean.isEmpty() -> CollectionNameError.EMPTY
        clean.length > COLLECTION_NAME_MAX_LENGTH -> CollectionNameError.TOO_LONG
        else -> CollectionNameError.NONE
    }
}

/* ── Collection detail screen ─────────────────────────────────────────── */

@Immutable
data class TokCollectionUiState(
    val collection: ShortCollectionDto = ShortCollectionDto(),
    val isOwner: Boolean = false,
    val items: List<ShortDto> = emptyList(),
    val loading: Boolean = true,
    val appending: Boolean = false,
    val endReached: Boolean = false,
    val failed: Boolean = false,
    val deleted: Boolean = false,
    val updatedEvent: Boolean = false,
    val removedItemEvent: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokCollectionViewModel @Inject constructor(
    private val libraryRepository: ShortsLibraryRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private var targetCollectionId: Long = 0L
    private val staleness = Staleness(maxAgeMillis = 60_000L)
    private val _state = MutableStateFlow(TokCollectionUiState())
    val state: StateFlow<TokCollectionUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { libraryRepository.changed.collect { staleness.invalidate() } }
    }

    fun bind(collectionId: Long) {
        if (collectionId <= 0L || collectionId == targetCollectionId) return
        targetCollectionId = collectionId
        _state.value = TokCollectionUiState()
        load(reset = true)
    }

    fun onResumed() {
        if (targetCollectionId > 0L && staleness.isStale) {
            load(reset = true, silent = true)
        }
    }

    fun refresh() = load(reset = true)

    fun loadMore() = load(reset = false)

    fun rename(name: String) {
        if (validateCollectionName(name) != CollectionNameError.NONE) return
        val id = targetCollectionId
        if (id <= 0L) return

        viewModelScope.launch {
            when (val result = libraryRepository.updateCollection(id = id, name = name.trim())) {
                is AppResult.Success -> {
                    _state.update { it.copy(collection = result.data, updatedEvent = true) }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    fun setPublic(isPublic: Boolean) {
        val id = targetCollectionId
        if (id <= 0L) return
        _state.update { it.copy(collection = it.collection.copy(isPublic = isPublic)) }

        viewModelScope.launch {
            when (val result = libraryRepository.updateCollection(id = id, isPublic = isPublic)) {
                is AppResult.Success -> {
                    _state.update { it.copy(collection = result.data, updatedEvent = true) }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update {
                    it.copy(
                        collection = it.collection.copy(isPublic = !isPublic),
                        message = result.error.explain(),
                    )
                }
            }
        }
    }

    fun delete() {
        val id = targetCollectionId
        if (id <= 0L) return
        viewModelScope.launch {
            when (val result = libraryRepository.deleteCollection(id)) {
                is AppResult.Success -> {
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                    _state.update { it.copy(deleted = true) }
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    fun removeItem(shortId: Long) {
        val id = targetCollectionId
        if (id <= 0L) return
        viewModelScope.launch {
            when (val result = libraryRepository.removeCollectionItem(id, shortId)) {
                is AppResult.Success -> {
                    _state.update { current ->
                        current.copy(
                            collection = current.collection.copy(itemCount = result.data.itemCount),
                            items = current.items.filterNot { it.id == shortId },
                            removedItemEvent = true,
                        )
                    }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun updatedShown() = _state.update { it.copy(updatedEvent = false) }
    fun removedItemShown() = _state.update { it.copy(removedItemEvent = false) }

    private fun load(reset: Boolean, silent: Boolean = false) {
        val id = targetCollectionId
        if (id <= 0L) return
        val current = _state.value
        if (!reset && (current.loading || current.appending || current.endReached)) return

        val offset = if (reset) 0 else current.items.size
        if (!silent) {
            _state.update {
                if (reset) it.copy(loading = it.items.isEmpty(), failed = false)
                else it.copy(appending = true)
            }
        }

        viewModelScope.launch {
            when (val result = libraryRepository.collection(id, offset = offset, perPage = ShortsRepository.GRID_PAGE)) {
                is AppResult.Success -> {
                    staleness.loaded()
                    val me = authRepository.currentUserId
                    _state.update { st ->
                        val merged = if (reset) result.data.items else appendUniqueShorts(st.items, result.data.items)
                        st.copy(
                            collection = result.data.collection,
                            isOwner = me != null && me == result.data.collection.userId,
                            items = merged,
                            loading = false,
                            appending = false,
                            endReached = !result.data.hasMore,
                            failed = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(
                        loading = false,
                        appending = false,
                        failed = reset && st.items.isEmpty(),
                        message = if (!silent) result.error.explain() else st.message,
                    )
                }
            }
        }
    }
}

@Composable
fun TokCollectionScreen(
    collectionId: Long,
    onBack: () -> Unit,
    onOpenList: () -> Unit,
    viewModel: TokCollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()

    var menuOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteConfirmOpen by remember { mutableStateOf(false) }
    var removeTarget by remember { mutableStateOf<ShortDto?>(null) }

    LaunchedEffect(collectionId) { viewModel.bind(collectionId) }
    OnResumed(viewModel::onResumed)

    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    val updatedMsg = stringResource(R.string.tok_collection_updated)
    val removedMsg = stringResource(R.string.tok_collection_removed)

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.updatedEvent) {
        if (state.updatedEvent) {
            snackbar.showSnackbar(updatedMsg)
            viewModel.updatedShown()
        }
    }
    LaunchedEffect(state.removedItemEvent) {
        if (state.removedItemEvent) {
            snackbar.showSnackbar(removedMsg)
            viewModel.removedItemShown()
        }
    }

    LaunchedEffect(gridState, state.items.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastIndex ->
                if (shouldLoadNextPage(lastIndex, state.items.size, state.loading, state.appending, state.endReached)) {
                    viewModel.loadMore()
                }
            }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, contentDescription = stringResource(R.string.tok_common_back))
                    }
                },
                title = {
                    Column {
                        Text(
                            text = state.collection.name.ifBlank { stringResource(R.string.tok_collection_title) },
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.tok_collection_count, state.collection.itemCount),
                            color = TokColors.Muted,
                            fontSize = 12.sp,
                        )
                    }
                },
                actions = {
                    if (state.isOwner) {
                        Box {
                            IconButton(onClick = { menuOpen = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreHoriz,
                                    contentDescription = stringResource(R.string.tok_profile_more),
                                )
                            }
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false },
                                containerColor = TokColors.Sheet,
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tok_collection_rename), color = Color.White) },
                                    leadingIcon = { Icon(TokIcons.Edit, null, tint = Color.White, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuOpen = false
                                        renameOpen = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.tok_collection_delete), color = TokColors.Red) },
                                    leadingIcon = { Icon(TokIcons.Trash, null, tint = TokColors.Red, modifier = Modifier.size(18.dp)) },
                                    onClick = {
                                        menuOpen = false
                                        deleteConfirmOpen = true
                                    },
                                )
                            }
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
                .background(Color.Black),
        ) {
            if (state.isOwner) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TokColors.Sheet)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (state.collection.isPublic) TokColors.Cyan else TokColors.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.tok_collection_public),
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state.collection.isPublic,
                        onCheckedChange = viewModel::setPublic,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = TokColors.Red,
                        ),
                    )
                }
                HorizontalDivider(color = TokColors.Divider)
            }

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
                            message = stringResource(R.string.tok_collection_empty),
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    else -> {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                            verticalArrangement = Arrangement.spacedBy(1.5.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(state.items, key = { _, item -> item.id }) { index, short ->
                                TokVideoCoverTile(
                                    short = short,
                                    onClick = {
                                        TokFeedHandoff.put(state.items, index)
                                        onOpenList()
                                    },
                                    onLongClick = if (state.isOwner) ({ removeTarget = short }) else null,
                                )
                            }

                            if (state.appending) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(24.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (renameOpen) {
        RenameCollectionDialog(
            currentName = state.collection.name,
            onDismiss = { renameOpen = false },
            onConfirm = { newName ->
                renameOpen = false
                viewModel.rename(newName)
            },
        )
    }

    if (deleteConfirmOpen) {
        AlertDialog(
            onDismissRequest = { deleteConfirmOpen = false },
            containerColor = TokColors.Sheet,
            title = { Text(stringResource(R.string.tok_collection_delete_title), color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.tok_collection_delete_body), color = TokColors.Muted) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteConfirmOpen = false
                        viewModel.delete()
                    },
                ) {
                    Text(stringResource(R.string.tok_studio_delete), color = TokColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmOpen = false }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                }
            },
        )
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            containerColor = TokColors.Sheet,
            title = { Text(stringResource(R.string.tok_collection_remove_item), color = Color.White, fontWeight = FontWeight.Bold) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removeTarget = null
                        viewModel.removeItem(target.id)
                    },
                ) {
                    Text(stringResource(R.string.tok_common_confirm), color = TokColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                }
            },
        )
    }
}

@Composable
private fun RenameCollectionDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    val valid = validateCollectionName(name) == CollectionNameError.NONE && name.trim() != currentName

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TokColors.Sheet,
        title = { Text(stringResource(R.string.tok_collection_rename), color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(COLLECTION_NAME_MAX_LENGTH) },
                singleLine = true,
                label = { Text(stringResource(R.string.tok_collection_name_label), color = TokColors.Muted) },
                supportingText = { Text("${name.trim().length} / $COLLECTION_NAME_MAX_LENGTH", color = TokColors.Muted) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = TokColors.Red,
                    unfocusedBorderColor = TokColors.Divider,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = valid) {
                Text(stringResource(R.string.tok_common_confirm), color = TokColors.Red, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
            }
        },
    )
}

/* ── Playlist detail screen ───────────────────────────────────────────── */

@Immutable
data class TokPlaylistUiState(
    val playlist: ShortPlaylistDto = ShortPlaylistDto(),
    val isOwner: Boolean = false,
    val items: List<ShortDto> = emptyList(),
    val loading: Boolean = true,
    val appending: Boolean = false,
    val endReached: Boolean = false,
    val failed: Boolean = false,
    val removedItemEvent: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokPlaylistViewModel @Inject constructor(
    private val libraryRepository: ShortsLibraryRepository,
    private val authRepository: AuthRepository,
) : ViewModel() {

    private var targetPlaylistId: Long = 0L
    private val staleness = Staleness(maxAgeMillis = 60_000L)
    private val _state = MutableStateFlow(TokPlaylistUiState())
    val state: StateFlow<TokPlaylistUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { libraryRepository.changed.collect { staleness.invalidate() } }
    }

    fun bind(playlistId: Long) {
        if (playlistId <= 0L || playlistId == targetPlaylistId) return
        targetPlaylistId = playlistId
        _state.value = TokPlaylistUiState()
        load(reset = true)
    }

    fun onResumed() {
        if (targetPlaylistId > 0L && staleness.isStale) {
            load(reset = true, silent = true)
        }
    }

    fun refresh() = load(reset = true)
    fun loadMore() = load(reset = false)

    fun removeItem(shortId: Long) {
        val id = targetPlaylistId
        if (id <= 0L) return
        viewModelScope.launch {
            when (val result = libraryRepository.removePlaylistItem(id, shortId)) {
                is AppResult.Success -> {
                    _state.update { current ->
                        current.copy(
                            playlist = current.playlist.copy(itemCount = result.data.itemCount),
                            items = current.items.filterNot { it.id == shortId },
                            removedItemEvent = true,
                        )
                    }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update { it.copy(message = result.error.explain()) }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun removedItemShown() = _state.update { it.copy(removedItemEvent = false) }

    private fun load(reset: Boolean, silent: Boolean = false) {
        val id = targetPlaylistId
        if (id <= 0L) return
        val current = _state.value
        if (!reset && (current.loading || current.appending || current.endReached)) return

        val offset = if (reset) 0 else current.items.size
        if (!silent) {
            _state.update {
                if (reset) it.copy(loading = it.items.isEmpty(), failed = false)
                else it.copy(appending = true)
            }
        }

        viewModelScope.launch {
            when (val result = libraryRepository.playlist(id, offset = offset, perPage = 30)) {
                is AppResult.Success -> {
                    staleness.loaded()
                    val me = authRepository.currentUserId
                    _state.update { st ->
                        val merged = if (reset) result.data.items else appendUniqueShorts(st.items, result.data.items)
                        st.copy(
                            playlist = result.data.playlist,
                            isOwner = me != null && me == result.data.playlist.userId,
                            items = merged,
                            loading = false,
                            appending = false,
                            endReached = !result.data.hasMore,
                            failed = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(
                        loading = false,
                        appending = false,
                        failed = reset && st.items.isEmpty(),
                        message = if (!silent) result.error.explain() else st.message,
                    )
                }
            }
        }
    }
}

@Composable
fun TokPlaylistScreen(
    playlistId: Long,
    onBack: () -> Unit,
    onOpenList: () -> Unit,
    viewModel: TokPlaylistViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()
    var removeTarget by remember { mutableStateOf<ShortDto?>(null) }

    LaunchedEffect(playlistId) { viewModel.bind(playlistId) }
    OnResumed(viewModel::onResumed)

    val removedMsg = stringResource(R.string.tok_playlist_removed)
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.removedItemEvent) {
        if (state.removedItemEvent) {
            snackbar.showSnackbar(removedMsg)
            viewModel.removedItemShown()
        }
    }

    LaunchedEffect(gridState, state.items.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastIndex ->
                if (shouldLoadNextPage(lastIndex, state.items.size, state.loading, state.appending, state.endReached)) {
                    viewModel.loadMore()
                }
            }
    }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(TokIcons.Back, contentDescription = stringResource(R.string.tok_common_back))
                    }
                },
                title = {
                    Column {
                        Text(
                            text = state.playlist.name.ifBlank { stringResource(R.string.tok_playlist_title) },
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.tok_profile_playlists_count, state.playlist.itemCount),
                            color = TokColors.Muted,
                            fontSize = 12.sp,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .background(Color.Black),
        ) {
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
                        message = stringResource(R.string.tok_playlist_empty),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                else -> {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
                        verticalArrangement = Arrangement.spacedBy(1.5.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(state.items, key = { _, item -> item.id }) { index, short ->
                            TokVideoCoverTile(
                                short = short,
                                positionLabel = "#${index + 1}",
                                onClick = {
                                    TokFeedHandoff.put(state.items, index)
                                    onOpenList()
                                },
                                onLongClick = if (state.isOwner) ({ removeTarget = short }) else null,
                            )
                        }

                        if (state.appending) {
                            item(span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            containerColor = TokColors.Sheet,
            title = { Text(stringResource(R.string.tok_playlist_remove_item), color = Color.White, fontWeight = FontWeight.Bold) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removeTarget = null
                        viewModel.removeItem(target.id)
                    },
                ) {
                    Text(stringResource(R.string.tok_common_confirm), color = TokColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                }
            },
        )
    }
}

/* ── Save to collection bottom sheet ──────────────────────────────────── */

@Immutable
data class TokSaveToCollectionUiState(
    val shortId: Long = 0L,
    val collections: List<ShortCollectionDto> = emptyList(),
    val includedIds: Set<Long> = emptySet(),
    val busyIds: Set<Long> = emptySet(),
    val loading: Boolean = true,
    val feedbackAdded: Boolean? = null,
    val message: String? = null,
)

@HiltViewModel
class TokSaveToCollectionViewModel @Inject constructor(
    private val libraryRepository: ShortsLibraryRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(TokSaveToCollectionUiState())
    val state: StateFlow<TokSaveToCollectionUiState> = _state.asStateFlow()

    fun bind(shortId: Long) {
        if (shortId <= 0L) return
        val changedShort = _state.value.shortId != shortId
        _state.update {
            it.copy(
                shortId = shortId,
                includedIds = if (changedShort) emptySet() else it.includedIds,
                loading = true,
            )
        }
        viewModelScope.launch {
            when (val result = libraryRepository.myCollections(shortId = shortId)) {
                is AppResult.Success -> _state.update {
                    it.copy(
                        collections = result.data,
                        includedIds = result.data.filter { col -> col.contains }.map { col -> col.id }.toSet(),
                        loading = false,
                    )
                }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, message = result.error.explain())
                }
            }
        }
    }

    fun toggle(collectionId: Long) {
        val current = _state.value
        if (current.shortId <= 0L || collectionId in current.busyIds) return
        val currentlyIn = collectionId in current.includedIds
        val wantIn = !currentlyIn

        _state.update { it.copy(busyIds = it.busyIds + collectionId) }

        viewModelScope.launch {
            val result = if (wantIn) {
                libraryRepository.addCollectionItem(collectionId, current.shortId)
            } else {
                libraryRepository.removeCollectionItem(collectionId, current.shortId)
            }
            when (result) {
                is AppResult.Success -> {
                    _state.update { st ->
                        val nextIncluded = if (wantIn) st.includedIds + collectionId else st.includedIds - collectionId
                        val nextCollections = st.collections.map { col ->
                            if (col.id == collectionId) col.copy(itemCount = result.data.itemCount, contains = wantIn) else col
                        }
                        st.copy(
                            collections = nextCollections,
                            includedIds = nextIncluded,
                            busyIds = st.busyIds - collectionId,
                            feedbackAdded = wantIn,
                        )
                    }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update { st ->
                    st.copy(busyIds = st.busyIds - collectionId, message = result.error.explain())
                }
            }
        }
    }

    fun createAndAdd(name: String, isPublic: Boolean) {
        if (validateCollectionName(name) != CollectionNameError.NONE) return
        val shortId = _state.value.shortId
        if (shortId <= 0L) return

        viewModelScope.launch {
            when (val created = libraryRepository.createCollection(name.trim(), isPublic)) {
                is AppResult.Success -> {
                    val newCol = created.data
                    val added = libraryRepository.addCollectionItem(newCol.id, shortId)
                    val finalCol = if (added is AppResult.Success) {
                        newCol.copy(itemCount = added.data.itemCount, contains = true)
                    } else {
                        newCol
                    }
                    _state.update { st ->
                        st.copy(
                            collections = listOf(finalCol) + st.collections,
                            includedIds = if (added is AppResult.Success) st.includedIds + finalCol.id else st.includedIds,
                            feedbackAdded = if (added is AppResult.Success) true else st.feedbackAdded,
                        )
                    }
                    DataChanges.notify(DataChanges.Kind.LIBRARY)
                }
                is AppResult.Failure -> _state.update { it.copy(message = created.error.explain()) }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun feedbackShown() = _state.update { it.copy(feedbackAdded = null) }
}

@Composable
fun TokSaveToCollectionSheet(
    shortId: Long,
    onDismiss: () -> Unit,
    viewModel: TokSaveToCollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var createOpen by remember { mutableStateOf(false) }

    LaunchedEffect(shortId) { viewModel.bind(shortId) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = TokColors.Sheet,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.tok_collection_save_title),
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(TokIcons.Close, contentDescription = stringResource(R.string.tok_studio_close), tint = Color.White)
                }
            }

            state.message?.let { err ->
                Text(
                    text = err,
                    color = TokColors.Red,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            state.feedbackAdded?.let { added ->
                Text(
                    text = stringResource(if (added) R.string.tok_collection_added else R.string.tok_collection_removed),
                    color = TokColors.Cyan,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }

            HorizontalDivider(color = TokColors.Divider)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { createOpen = true }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, TokColors.Divider, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TokIcons.Plus, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.tok_collection_new),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (state.loading) {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = TokColors.Red)
                }
            } else if (state.collections.isEmpty()) {
                Text(
                    text = stringResource(R.string.tok_profile_empty_favorites),
                    color = TokColors.Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((state.collections.size.coerceAtMost(5) * 64).dp),
                ) {
                    items(state.collections, key = { it.id }) { collection ->
                        val included = collection.id in state.includedIds
                        val busy = collection.id in state.busyIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !busy) { viewModel.toggle(collection.id) }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CollectionsBookmark,
                                    contentDescription = null,
                                    tint = TokColors.Saved,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = collection.name,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(R.string.tok_collection_count, collection.itemCount),
                                    color = TokColors.Muted,
                                    fontSize = 12.sp,
                                )
                            }
                            if (busy) {
                                CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else if (included) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = TokColors.Red,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (createOpen) {
        CreateCollectionDialog(
            onDismiss = { createOpen = false },
            onCreate = { name, isPublic ->
                createOpen = false
                viewModel.createAndAdd(name, isPublic)
            },
        )
    }
}
