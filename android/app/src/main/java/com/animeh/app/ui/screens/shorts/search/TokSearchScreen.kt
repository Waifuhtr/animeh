package com.animeh.app.ui.screens.shorts.search

import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.animeh.app.data.remote.dto.ShortCreatorResultDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortSearchDto
import com.animeh.app.data.remote.dto.ShortSoundDto
import com.animeh.app.data.remote.dto.ShortTagDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokFeedHandoff
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.profile.TokEmptyMessage
import com.animeh.app.ui.screens.shorts.profile.appendUniqueShorts
import com.animeh.app.ui.screens.shorts.profile.formatTokCount
import com.animeh.app.ui.screens.shorts.profile.shouldLoadNextPage
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Tabs on [TokSearchScreen], mapped 1:1 to `ShortsRepository.SEARCH_*`. */
enum class TokSearchTab(
    val apiType: String,
    @StringRes val labelRes: Int,
) {
    TOP(ShortsRepository.SEARCH_TOP, R.string.tok_search_tab_top),
    VIDEOS(ShortsRepository.SEARCH_VIDEOS, R.string.tok_search_tab_videos),
    USERS(ShortsRepository.SEARCH_USERS, R.string.tok_search_tab_users),
    SOUNDS(ShortsRepository.SEARCH_SOUNDS, R.string.tok_search_tab_sounds),
    TAGS(ShortsRepository.SEARCH_TAGS, R.string.tok_search_tab_tags),
}

/** Pure reverse mapping from API `type` to [TokSearchTab]. */
fun searchTabForType(type: String): TokSearchTab =
    TokSearchTab.entries.firstOrNull { it.apiType == type } ?: TokSearchTab.TOP

/** Pure pagination offset for the active search tab. */
fun searchPageOffset(tab: TokSearchTab, results: ShortSearchDto): Int = when (tab) {
    TokSearchTab.TOP, TokSearchTab.VIDEOS -> results.videos.size
    TokSearchTab.USERS -> results.creators.size
    TokSearchTab.SOUNDS -> results.sounds.size
    TokSearchTab.TAGS -> results.tags.size
}

/** Pure merge of a paginated search page without duplicating IDs/keys. */
fun mergeSearchPage(tab: TokSearchTab, current: ShortSearchDto, incoming: ShortSearchDto): ShortSearchDto =
    when (tab) {
        TokSearchTab.TOP, TokSearchTab.VIDEOS -> current.copy(
            videos = appendUniqueShorts(current.videos, incoming.videos),
            hasMore = incoming.hasMore,
        )
        TokSearchTab.USERS -> {
            val known = current.creators.mapTo(HashSet()) { it.creator.id }
            current.copy(
                creators = current.creators + incoming.creators.filter { it.creator.id !in known },
                hasMore = incoming.hasMore,
            )
        }
        TokSearchTab.SOUNDS -> {
            val known = current.sounds.mapTo(HashSet()) { it.id }
            current.copy(
                sounds = current.sounds + incoming.sounds.filter { it.id !in known },
                hasMore = incoming.hasMore,
            )
        }
        TokSearchTab.TAGS -> {
            val known = current.tags.mapTo(HashSet()) { it.key.ifBlank { it.tag } }
            current.copy(
                tags = current.tags + incoming.tags.filter { it.key.ifBlank { it.tag } !in known },
                hasMore = incoming.hasMore,
            )
        }
    }

/** Whether the active tab has no items to show. */
fun isSearchEmptyForTab(tab: TokSearchTab, results: ShortSearchDto): Boolean = when (tab) {
    TokSearchTab.TOP -> results.videos.isEmpty() && results.creators.isEmpty() && results.sounds.isEmpty() && results.tags.isEmpty()
    TokSearchTab.VIDEOS -> results.videos.isEmpty()
    TokSearchTab.USERS -> results.creators.isEmpty()
    TokSearchTab.SOUNDS -> results.sounds.isEmpty()
    TokSearchTab.TAGS -> results.tags.isEmpty()
}

@Immutable
data class TokSearchUiState(
    val query: String = "",
    val tab: TokSearchTab = TokSearchTab.TOP,
    val results: ShortSearchDto = ShortSearchDto(),
    val recent: List<String> = emptyList(),
    val trending: List<ShortTagDto> = emptyList(),
    val loading: Boolean = false,
    val appending: Boolean = false,
    val endReached: Boolean = true,
    val searched: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokSearchViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
    private val searchHistory: TokSearchHistory,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 2 * 60_000L)
    private val _state = MutableStateFlow(TokSearchUiState())
    val state: StateFlow<TokSearchUiState> = _state.asStateFlow()

    private var searchJob: Job? = null

    init {
        loadTrending()
        viewModelScope.launch {
            searchHistory.recent().collect { list ->
                _state.update { it.copy(recent = list) }
            }
        }
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { shortsRepository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (!staleness.isStale) return
        val q = _state.value.query.trim()
        if (q.isEmpty()) {
            loadTrending()
        } else {
            runSearch(query = q, tab = _state.value.tab, recordHistory = false, debounce = false)
        }
    }

    fun setQuery(raw: String) {
        _state.update { it.copy(query = raw) }
        val clean = raw.trim()
        if (clean.isEmpty()) {
            searchJob?.cancel()
            _state.update {
                it.copy(
                    results = ShortSearchDto(),
                    loading = false,
                    appending = false,
                    endReached = true,
                    searched = false,
                )
            }
            return
        }
        runSearch(query = clean, tab = _state.value.tab, recordHistory = false, debounce = true)
    }

    fun submit(raw: String = _state.value.query) {
        val clean = raw.trim()
        _state.update { it.copy(query = raw) }
        if (clean.isEmpty()) return
        runSearch(query = clean, tab = _state.value.tab, recordHistory = true, debounce = false)
    }

    fun selectTab(tab: TokSearchTab) {
        if (tab == _state.value.tab) return
        _state.update { it.copy(tab = tab) }
        val clean = _state.value.query.trim()
        if (clean.isNotEmpty()) {
            runSearch(query = clean, tab = tab, recordHistory = false, debounce = false)
        }
    }

    fun loadMore() {
        val current = _state.value
        val clean = current.query.trim()
        if (clean.isEmpty() || current.loading || current.appending || current.endReached) return
        val offset = searchPageOffset(current.tab, current.results)
        if (offset <= 0) return

        _state.update { it.copy(appending = true) }

        viewModelScope.launch {
            when (val result = shortsRepository.search(clean, type = current.tab.apiType, offset = offset)) {
                is AppResult.Success -> _state.update { st ->
                    if (st.tab != current.tab || st.query.trim() != clean) st
                    else {
                        val merged = mergeSearchPage(st.tab, st.results, result.data)
                        st.copy(
                            results = merged,
                            appending = false,
                            endReached = !result.data.hasMore || searchPageOffset(st.tab, merged) == offset,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(appending = false, message = result.error.explain())
                }
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { searchHistory.clear() }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun loadTrending() {
        viewModelScope.launch {
            (shortsRepository.trendingTags() as? AppResult.Success)?.let { result ->
                staleness.loaded()
                _state.update { it.copy(trending = result.data) }
            }
        }
    }

    private fun runSearch(
        query: String,
        tab: TokSearchTab,
        recordHistory: Boolean,
        debounce: Boolean,
    ) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            if (debounce) delay(DEBOUNCE_MS)
            if (recordHistory || debounce) {
                searchHistory.add(query)
            }
            _state.update { it.copy(loading = true, appending = false) }
            when (val result = shortsRepository.search(query, type = tab.apiType, offset = 0)) {
                is AppResult.Success -> {
                    staleness.loaded()
                    _state.update { current ->
                        if (current.query.trim() != query || current.tab != tab) current
                        else current.copy(
                            results = result.data,
                            loading = false,
                            searched = true,
                            endReached = !result.data.hasMore,
                        )
                    }
                }
                is AppResult.Failure -> _state.update {
                    it.copy(loading = false, searched = true, endReached = true, message = result.error.explain())
                }
            }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 350L
    }
}

@Composable
fun TokSearchScreen(
    onBack: () -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenSound: (Long) -> Unit,
    onOpenCreator: (Long) -> Unit,
    onOpenList: () -> Unit,
    initialQuery: String = "",
    viewModel: TokSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val keyboard = LocalSoftwareKeyboardController.current
    var appliedInitial by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(initialQuery) {
        if (!appliedInitial && initialQuery.isNotBlank()) {
            appliedInitial = true
            viewModel.submit(initialQuery)
        }
    }

    OnResumed(viewModel::onResumed)

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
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
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::setQuery,
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.tok_search_hint),
                                color = TokColors.Muted,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = {
                            Icon(TokIcons.Search, contentDescription = null, tint = TokColors.Muted, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setQuery("") }) {
                                    Icon(
                                        TokIcons.Close,
                                        contentDescription = stringResource(R.string.tok_search_clear),
                                        tint = TokColors.Muted,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboard?.hide()
                                viewModel.submit()
                            },
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedContainerColor = TokColors.Sheet,
                            unfocusedContainerColor = TokColors.Sheet,
                            focusedBorderColor = TokColors.Red,
                            unfocusedBorderColor = TokColors.Divider,
                            cursorColor = TokColors.Red,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp),
                    )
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
            if (state.query.isBlank()) {
                PreSearchContent(
                    recent = state.recent,
                    trending = state.trending,
                    onPickRecent = { q ->
                        keyboard?.hide()
                        viewModel.submit(q)
                    },
                    onClearRecent = viewModel::clearHistory,
                    onOpenTag = onOpenTag,
                )
            } else {
                SearchTabBar(
                    selected = state.tab,
                    onSelect = viewModel::selectTab,
                )
                HorizontalDivider(color = TokColors.Divider)

                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        state.loading -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = TokColors.Red)
                            }
                        }

                        state.searched && isSearchEmptyForTab(state.tab, state.results) -> {
                            TokEmptyMessage(
                                message = stringResource(R.string.tok_search_empty),
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }

                        state.tab == TokSearchTab.VIDEOS -> {
                            SearchVideosGrid(
                                videos = state.results.videos,
                                loading = state.loading,
                                appending = state.appending,
                                endReached = state.endReached,
                                onLoadMore = viewModel::loadMore,
                                onTapVideo = { index ->
                                    TokFeedHandoff.put(state.results.videos, index)
                                    onOpenList()
                                },
                            )
                        }

                        else -> {
                            SearchTabListContent(
                                state = state,
                                onLoadMore = viewModel::loadMore,
                                onOpenCreator = onOpenCreator,
                                onOpenSound = onOpenSound,
                                onOpenTag = onOpenTag,
                                onTapVideo = { videos, index ->
                                    TokFeedHandoff.put(videos, index)
                                    onOpenList()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreSearchContent(
    recent: List<String>,
    trending: List<ShortTagDto>,
    onPickRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
    onOpenTag: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (recent.isNotEmpty()) {
            item(key = "recent-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.tok_search_recent),
                        color = TokColors.Muted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onClearRecent) {
                        Text(
                            text = stringResource(R.string.tok_search_recent_clear),
                            color = TokColors.Red,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            items(recent, key = { "recent-$it" }) { query ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickRecent(query) }
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.History,
                        contentDescription = null,
                        tint = TokColors.Muted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = query,
                        color = Color.White,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (trending.isNotEmpty()) {
            item(key = "trending-header") {
                Text(
                    text = stringResource(R.string.tok_trending),
                    color = TokColors.Muted,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            items(trending, key = { "trend-${it.key.ifBlank { it.tag }}" }) { tag ->
                SearchTagRow(tag = tag, onClick = { onOpenTag(tag.tag) })
            }
        }
    }
}

@Composable
private fun SearchTabBar(
    selected: TokSearchTab,
    onSelect: (TokSearchTab) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(TokSearchTab.entries, key = { it.apiType }) { tab ->
            val active = tab == selected
            Column(
                modifier = Modifier
                    .clickable { onSelect(tab) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(tab.labelRes),
                    color = if (active) Color.White else TokColors.Muted,
                    fontSize = 14.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .size(width = 28.dp, height = 3.dp)
                        .background(
                            if (active) Color.White else Color.Transparent,
                            RoundedCornerShape(1.5.dp),
                        ),
                )
            }
        }
    }
}

@Composable
private fun SearchVideosGrid(
    videos: List<ShortDto>,
    loading: Boolean,
    appending: Boolean,
    endReached: Boolean,
    onLoadMore: () -> Unit,
    onTapVideo: (Int) -> Unit,
) {
    val gridState = rememberLazyGridState()

    LaunchedEffect(gridState, videos.size) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastIndex ->
                if (shouldLoadNextPage(lastIndex, videos.size, loading, appending, endReached)) {
                    onLoadMore()
                }
            }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(videos, key = { _, item -> "sv-${item.id}" }) { index, short ->
            ExploreTwoColumnCard(short = short, onClick = { onTapVideo(index) })
        }

        if (appending) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun SearchTabListContent(
    state: TokSearchUiState,
    onLoadMore: () -> Unit,
    onOpenCreator: (Long) -> Unit,
    onOpenSound: (Long) -> Unit,
    onOpenTag: (String) -> Unit,
    onTapVideo: (List<ShortDto>, Int) -> Unit,
) {
    val listState = rememberLazyListState()
    val pageSize = searchPageOffset(state.tab, state.results)

    LaunchedEffect(listState, pageSize, state.tab) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastIndex ->
                if (shouldLoadNextPage(lastIndex, pageSize, state.loading, state.appending, state.endReached)) {
                    onLoadMore()
                }
            }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        when (state.tab) {
            TokSearchTab.TOP -> {
                if (state.results.creators.isNotEmpty()) {
                    item(key = "top-users-h") { SearchSectionTitle(stringResource(R.string.tok_search_tab_users)) }
                    items(state.results.creators.take(4), key = { "tu-${it.creator.id}" }) { row ->
                        SearchCreatorRow(row = row, onClick = { onOpenCreator(row.creator.id) })
                    }
                }
                if (state.results.tags.isNotEmpty()) {
                    item(key = "top-tags-h") { SearchSectionTitle(stringResource(R.string.tok_search_tab_tags)) }
                    items(state.results.tags.take(4), key = { "tt-${it.key.ifBlank { it.tag }}" }) { tag ->
                        SearchTagRow(tag = tag, onClick = { onOpenTag(tag.tag) })
                    }
                }
                if (state.results.sounds.isNotEmpty()) {
                    item(key = "top-sounds-h") { SearchSectionTitle(stringResource(R.string.tok_search_tab_sounds)) }
                    items(state.results.sounds.take(4), key = { "ts-${it.id}" }) { sound ->
                        SearchSoundRow(sound = sound, onClick = { onOpenSound(sound.id) })
                    }
                }
                if (state.results.videos.isNotEmpty()) {
                    item(key = "top-videos-h") { SearchSectionTitle(stringResource(R.string.tok_search_tab_videos)) }
                    val rows = state.results.videos.chunked(2)
                    items(rows.size, key = { idx -> "tv-row-$idx" }) { rowIndex ->
                        val pair = rows[rowIndex]
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pair.forEachIndexed { colIndex, short ->
                                val itemIndex = rowIndex * 2 + colIndex
                                ExploreTwoColumnCard(
                                    short = short,
                                    onClick = { onTapVideo(state.results.videos, itemIndex) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            TokSearchTab.USERS -> {
                items(state.results.creators, key = { "u-${it.creator.id}" }) { row ->
                    SearchCreatorRow(row = row, onClick = { onOpenCreator(row.creator.id) })
                }
            }

            TokSearchTab.SOUNDS -> {
                items(state.results.sounds, key = { "s-${it.id}" }) { sound ->
                    SearchSoundRow(sound = sound, onClick = { onOpenSound(sound.id) })
                }
            }

            TokSearchTab.TAGS -> {
                items(state.results.tags, key = { "t-${it.key.ifBlank { it.tag }}" }) { tag ->
                    SearchTagRow(tag = tag, onClick = { onOpenTag(tag.tag) })
                }
            }

            TokSearchTab.VIDEOS -> Unit
        }

        if (state.appending) {
            item(key = "search-appending") {
                Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = TokColors.Red, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun SearchSectionTitle(title: String) {
    Text(
        text = title,
        color = TokColors.Muted,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun SearchCreatorRow(row: ShortCreatorResultDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.creator.avatar.isNotBlank()) {
            AsyncImage(
                model = row.creator.avatar,
                contentDescription = row.creator.displayName.ifBlank { row.creator.username },
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(TokColors.Sheet),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(TokColors.Sheet),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TokIcons.Profile, null, tint = TokColors.Muted, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.creator.displayName.ifBlank { row.creator.username },
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "@${row.creator.username} · ${stringResource(R.string.tok_search_followers_count, formatTokCount(row.stats.followers.toLong()))}",
                color = TokColors.Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchSoundRow(sound: ShortSoundDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(TokColors.Sheet),
            contentAlignment = Alignment.Center,
        ) {
            if (sound.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = sound.coverUrl,
                    contentDescription = sound.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(TokIcons.Music, null, tint = TokColors.Cyan, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = sound.title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    if (sound.author.isNotBlank()) {
                        append(sound.author)
                        append(" · ")
                    }
                    append(stringResource(R.string.tok_search_sound_uses, formatTokCount(sound.useCount)))
                },
                color = TokColors.Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchTagRow(tag: ShortTagDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(TokColors.Sheet),
            contentAlignment = Alignment.Center,
        ) {
            Icon(TokIcons.Hashtag, null, tint = TokColors.Cyan, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "#${tag.tag}",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.tok_tag_videos, tag.count),
                color = TokColors.Muted,
                fontSize = 12.sp,
            )
        }
    }
}
