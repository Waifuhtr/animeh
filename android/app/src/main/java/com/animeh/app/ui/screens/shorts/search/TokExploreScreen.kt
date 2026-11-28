package com.animeh.app.ui.screens.shorts.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortExploreTagDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.components.OnResumed
import com.animeh.app.ui.screens.shorts.TokFeedHandoff
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.TokShadowIcon
import com.animeh.app.ui.screens.shorts.profile.TokEmptyMessage
import com.animeh.app.ui.screens.shorts.profile.formatTokCount
import com.animeh.app.ui.screens.shorts.theme.TokColors
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Maximum covers rendered per horizontal tag strip on [TokExploreScreen]. */
const val EXPLORE_TAG_STRIP_LIMIT = 6

/** Filters out blank/empty tag strips and caps each strip to [limit] covers. */
fun sanitizeExploreStrips(
    raw: List<ShortExploreTagDto>,
    limit: Int = EXPLORE_TAG_STRIP_LIMIT,
): List<ShortExploreTagDto> =
    raw.mapNotNull { strip ->
        val cleanTag = strip.tag.trim().removePrefix("#").trim()
        val capped = strip.items.take(limit.coerceAtLeast(0))
        if (cleanTag.isEmpty() || capped.isEmpty()) null
        else ShortExploreTagDto(tag = cleanTag, items = capped)
    }

@Immutable
data class TokExploreUiState(
    val tags: List<ShortExploreTagDto> = emptyList(),
    val items: List<ShortDto> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class TokExploreViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private val staleness = Staleness(maxAgeMillis = 2 * 60_000L)
    private val _state = MutableStateFlow(TokExploreUiState())
    val state: StateFlow<TokExploreUiState> = _state.asStateFlow()

    init {
        load()
        viewModelScope.launch { DataChanges.events.collect { staleness.invalidate() } }
        viewModelScope.launch { shortsRepository.changed.collect { staleness.invalidate() } }
    }

    fun onResumed() {
        if (staleness.isStale) load(silent = true)
    }

    fun refresh() = load(silent = false)

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun load(silent: Boolean = false) {
        if (!silent) {
            _state.update { it.copy(loading = it.items.isEmpty() && it.tags.isEmpty(), failed = false) }
        }

        viewModelScope.launch {
            when (val result = shortsRepository.explore()) {
                is AppResult.Success -> {
                    staleness.loaded()
                    _state.update {
                        it.copy(
                            tags = sanitizeExploreStrips(result.data.tags),
                            items = result.data.items,
                            loading = false,
                            failed = false,
                        )
                    }
                }
                is AppResult.Failure -> _state.update { current ->
                    current.copy(
                        loading = false,
                        failed = current.items.isEmpty() && current.tags.isEmpty(),
                        message = if (!silent) result.error.explain() else current.message,
                    )
                }
            }
        }
    }
}

@Composable
fun TokExploreScreen(
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onOpenTag: (String) -> Unit,
    onOpenList: () -> Unit,
    viewModel: TokExploreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 12.dp)
                            .height(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(TokColors.Sheet)
                            .border(1.dp, TokColors.Divider, RoundedCornerShape(10.dp))
                            .clickable(onClick = onSearch)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = TokIcons.Search,
                            contentDescription = null,
                            tint = TokColors.Muted,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.tok_explore_search_placeholder),
                            color = TokColors.Muted,
                            fontSize = 14.sp,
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
                state.loading && state.items.isEmpty() && state.tags.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = TokColors.Red)
                    }
                }

                state.failed && state.items.isEmpty() && state.tags.isEmpty() -> {
                    TokEmptyMessage(
                        message = stringResource(R.string.tok_common_load_failed),
                        actionLabel = stringResource(R.string.tok_common_retry),
                        onAction = viewModel::refresh,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                state.items.isEmpty() && state.tags.isEmpty() -> {
                    TokEmptyMessage(
                        message = stringResource(R.string.tok_explore_empty),
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        state.tags.forEach { strip ->
                            item(key = "strip-${strip.tag}", span = { GridItemSpan(maxLineSpan) }) {
                                ExploreTagStrip(
                                    strip = strip,
                                    onOpenTag = { onOpenTag(strip.tag) },
                                    onTapVideo = { index ->
                                        TokFeedHandoff.put(strip.items, index)
                                        onOpenList()
                                    },
                                )
                            }
                        }

                        if (state.items.isNotEmpty()) {
                            item(key = "explore-heading", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    text = stringResource(R.string.tok_explore_trending_section),
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp),
                                )
                            }

                            itemsIndexed(state.items, key = { _, item -> "explore-${item.id}" }) { index, short ->
                                ExploreTwoColumnCard(
                                    short = short,
                                    onClick = {
                                        TokFeedHandoff.put(state.items, index)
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
}

@Composable
private fun ExploreTagStrip(
    strip: ShortExploreTagDto,
    onOpenTag: () -> Unit,
    onTapVideo: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenTag)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(TokColors.Sheet)
                    .border(1.dp, TokColors.Divider, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TokIcons.Hashtag, contentDescription = null, tint = TokColors.Cyan, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "#${strip.tag}",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.tok_explore_see_all),
                color = TokColors.Muted,
                fontSize = 12.sp,
            )
        }

        Spacer(Modifier.height(6.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(strip.items, key = { _, item -> "${strip.tag}-${item.id}" }) { index, short ->
                Box(
                    modifier = Modifier
                        .width(108.dp)
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(TokColors.Sheet)
                        .clickable { onTapVideo(index) },
                ) {
                    if (short.coverUrl.isNotBlank()) {
                        AsyncImage(
                            model = short.coverUrl,
                            contentDescription = short.description.take(50),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(TokIcons.Videos, null, tint = TokColors.Muted, modifier = Modifier.size(24.dp))
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(34.dp)
                            .background(
                                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))),
                            ),
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TokShadowIcon(TokIcons.Play, null, Color.White, 12.dp)
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = formatTokCount(short.viewCount),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ExploreTwoColumnCard(
    short: ShortDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(TokColors.Sheet)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .background(Color.White.copy(alpha = 0.05f)),
        ) {
            if (short.coverUrl.isNotBlank()) {
                AsyncImage(
                    model = short.coverUrl,
                    contentDescription = short.description.take(60),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(TokIcons.Videos, null, tint = TokColors.Muted, modifier = Modifier.size(30.dp))
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(40.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))),
                    ),
            )

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TokShadowIcon(TokIcons.Play, null, Color.White, 13.dp)
                Spacer(Modifier.width(3.dp))
                Text(
                    text = formatTokCount(short.viewCount),
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (short.description.isNotBlank()) {
                Text(
                    text = short.description,
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (short.creator.avatar.isNotBlank()) {
                    AsyncImage(
                        model = short.creator.avatar,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(TokColors.Divider),
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = "@${short.creator.username}",
                    color = TokColors.Muted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
