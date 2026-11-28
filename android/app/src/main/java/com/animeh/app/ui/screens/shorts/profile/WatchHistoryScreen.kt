package com.animeh.app.ui.screens.shorts.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.animeh.app.data.remote.dto.ShortDto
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

@Immutable
data class TokWatchHistoryUiState(
    val items: List<ShortDto> = emptyList(),
    val loading: Boolean = true,
    val appending: Boolean = false,
    val endReached: Boolean = false,
    val clearing: Boolean = false,
    val failed: Boolean = false,
    val clearedEvent: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokWatchHistoryViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 60_000L)
    private val _state = MutableStateFlow(TokWatchHistoryUiState())
    val state: StateFlow<TokWatchHistoryUiState> = _state.asStateFlow()

    init {
        load(reset = true)
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { shortsRepository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (staleness.isStale) load(reset = true, silent = true)
    }

    fun refresh() = load(reset = true)
    fun loadMore() = load(reset = false)

    fun clearHistory() {
        if (_state.value.clearing) return
        _state.update { it.copy(clearing = true) }

        viewModelScope.launch {
            when (val result = shortsRepository.clearWatchHistory()) {
                is AppResult.Success -> {
                    staleness.loaded()
                    DataChanges.notify(DataChanges.Kind.PROGRESS)
                    _state.update {
                        it.copy(
                            items = emptyList(),
                            clearing = false,
                            endReached = true,
                            clearedEvent = true,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(clearing = false, message = result.error.explain())
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }
    fun clearedShown() = _state.update { it.copy(clearedEvent = false) }

    private fun load(reset: Boolean, silent: Boolean = false) {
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
            when (val result = shortsRepository.watchHistory(offset = offset, perPage = ShortsRepository.GRID_PAGE)) {
                is AppResult.Success -> {
                    staleness.loaded()
                    _state.update { st ->
                        val merged = if (reset) result.data.items else appendUniqueShorts(st.items, result.data.items)
                        st.copy(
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
fun TokWatchHistoryScreen(
    onBack: () -> Unit,
    onOpenList: () -> Unit,
    viewModel: TokWatchHistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()
    var confirmClearOpen by remember { mutableStateOf(false) }

    OnResumed(viewModel::onResumed)

    val clearedMsg = stringResource(R.string.tok_history_cleared)
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    LaunchedEffect(state.clearedEvent) {
        if (state.clearedEvent) {
            snackbar.showSnackbar(clearedMsg)
            viewModel.clearedShown()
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
                    Text(
                        text = stringResource(R.string.tok_history_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                    )
                },
                actions = {
                    if (state.items.isNotEmpty()) {
                        TextButton(
                            onClick = { confirmClearOpen = true },
                            enabled = !state.clearing,
                        ) {
                            Text(
                                text = stringResource(R.string.tok_history_clear),
                                color = TokColors.Red,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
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
                        message = stringResource(R.string.tok_history_empty),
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

    if (confirmClearOpen) {
        AlertDialog(
            onDismissRequest = { confirmClearOpen = false },
            containerColor = TokColors.Sheet,
            title = {
                Text(
                    text = stringResource(R.string.tok_history_clear_title),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.tok_history_clear_body),
                    color = TokColors.Muted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearOpen = false
                        viewModel.clearHistory()
                    },
                ) {
                    Text(stringResource(R.string.tok_history_clear), color = TokColors.Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearOpen = false }) {
                    Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                }
            },
        )
    }
}
