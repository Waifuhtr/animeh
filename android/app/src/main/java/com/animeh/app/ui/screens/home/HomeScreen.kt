package com.animeh.app.ui.screens.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.core.UiState
import com.animeh.app.data.repository.label
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.domain.KIND_MANGA
import com.animeh.app.domain.KIND_NOVEL
import com.animeh.app.domain.Work
import com.animeh.app.ui.components.*
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary
import java.util.Locale

/**
 * The home screen.
 *
 * One request produces every rail — the backend assembles them — because on the
 * connection this app targets, six requests to draw one screen is six chances
 * to leave it half-populated.
 */
@Composable
fun HomeScreen(
    onWorkClick: (Work) -> Unit,
    /**
     * Open a row.
     *
     * The flag says which screen: a chapter goes to the reader and an
     * episode to the player, and only the row itself knows which it is.
     */
    onEpisodeClick: (id: Long, kind: String) -> Unit,
    onSeeAll: () -> Unit,
    /** "Tümü" on a rail that belongs to one shelf: opens Discover on it. */
    onSeeAllOf: (kind: String) -> Unit = { onSeeAll() },
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val announcements by viewModel.announcements.collectAsStateWithLifecycle()
    val labels by viewModel.labels.collectAsStateWithLifecycle()

    when (val current = state) {
        is UiState.Loading -> HomeSkeleton()

        is UiState.Error -> ErrorState(
            error = current.error,
            onRetry = viewModel::load,
            modifier = Modifier.fillMaxSize(),
        )

        is UiState.Empty -> EmptyState(
            message = stringResource(R.string.home_empty),
            modifier = Modifier.fillMaxSize(),
        )

        is UiState.Success -> {
            val feed = current.data

            // Cut once rather than on every recomposition of the list body.
            val newEpisodes = remember(feed.latestEpisodes) { feed.latestEpisodes.take(NEW_EPISODE_ROWS) }
            val newChapters = remember(feed.latestChapters) { feed.latestChapters.take(NEW_EPISODE_ROWS) }
            val newNovelChapters = remember(feed.latestNovelChapters) { feed.latestNovelChapters.take(NEW_EPISODE_ROWS) }

            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // Every item declares what it is. A lazy list keeps a pool of
                // retired item compositions to reuse, and it may only reuse one
                // for an item of the same type — untyped, this list is a dozen
                // different shapes all sharing one bucket, so scrolling throws
                // away a rail to build a header and then builds the rail again.
                if (current.fromCache) {
                    item(contentType = "offline") { OfflineBanner() }
                }

                if (announcements.isNotEmpty()) {
                    item(contentType = "announcement") {
                        AnnouncementBar(
                            title = announcements.first().title,
                            body = announcements.first().body,
                        )
                    }
                }

                if (feed.hero.isNotEmpty()) {
                    item(contentType = "hero") { HeroCarousel(feed.hero, onWorkClick, labels) }
                }

                if (feed.continueWatching.isNotEmpty()) {
                    item(contentType = "header") { SectionHeader(stringResource(R.string.home_continue)) }
                    item(contentType = "continue-rail") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                items = feed.continueWatching,
                                key = { it.episodeId },
                                contentType = { "continue" },
                            ) { item ->
                                ContinueCard(item = item, onClick = { onEpisodeClick(item.episodeId, item.opensAs) })
                            }
                        }
                    }
                }

                if (newEpisodes.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(
                            stringResource(R.string.home_new_episodes),
                            onSeeAll = { onSeeAllOf(KIND_ANIME) },
                        )
                    }
                    items(
                        items = newEpisodes,
                        key = { "ep-${it.id}" },
                        contentType = { "episode" },
                    ) { episode ->
                        EpisodeRowCard(episode = episode, onClick = { onEpisodeClick(episode.id, episode.opensAs) })
                    }
                }

                // Below the episodes rather than mixed into them: a row of
                // video thumbnails and a row of manga covers are two
                // different promises, and one list of both is neither.
                if (newChapters.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(
                            stringResource(R.string.home_new_chapters),
                            onSeeAll = { onSeeAllOf(KIND_MANGA) },
                        )
                    }
                    items(
                        items = newChapters,
                        key = { "ch-${it.id}" },
                        contentType = { "episode" },
                    ) { chapter ->
                        EpisodeRowCard(episode = chapter, onClick = { onEpisodeClick(chapter.id, KIND_MANGA) })
                    }
                }

                if (feed.manga.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(
                            stringResource(R.string.home_manga),
                            onSeeAll = { onSeeAllOf(KIND_MANGA) },
                        )
                    }
                    item(contentType = "work-rail") { WorkRail(feed.manga, onWorkClick) }
                }

                // The third shelf, in the same two rails as the manga's.
                if (newNovelChapters.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(
                            stringResource(R.string.home_new_novel_chapters),
                            onSeeAll = { onSeeAllOf(KIND_NOVEL) },
                        )
                    }
                    items(
                        items = newNovelChapters,
                        key = { "nv-${it.id}" },
                        contentType = { "episode" },
                    ) { chapter ->
                        EpisodeRowCard(episode = chapter, onClick = { onEpisodeClick(chapter.id, KIND_NOVEL) })
                    }
                }

                if (feed.novels.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(
                            stringResource(R.string.home_novels),
                            onSeeAll = { onSeeAllOf(KIND_NOVEL) },
                        )
                    }
                    item(contentType = "work-rail") { WorkRail(feed.novels, onWorkClick) }
                }

                if (feed.popular.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(stringResource(R.string.home_popular), onSeeAll = onSeeAll)
                    }
                    item(contentType = "work-rail") { WorkRail(feed.popular, onWorkClick) }
                }

                if (feed.airing.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(stringResource(R.string.home_airing), onSeeAll = onSeeAll)
                    }
                    item(contentType = "work-rail") { WorkRail(feed.airing, onWorkClick) }
                }

                if (feed.recentlyAdded.isNotEmpty()) {
                    item(contentType = "header") {
                        SectionHeader(stringResource(R.string.home_recently_added), onSeeAll = onSeeAll)
                    }
                    item(contentType = "work-rail") { WorkRail(feed.recentlyAdded, onWorkClick) }
                }
            }
        }
    }
}

/** How many of the newest episodes the home screen lists. */
private const val NEW_EPISODE_ROWS = 6

@Composable
private fun HeroCarousel(
    works: List<Work>,
    onClick: (Work) -> Unit,
    labels: Map<String, Map<String, String>>,
) {
    val pagerState = rememberPagerState(pageCount = { works.size })

    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) { page ->
            HeroCard(works[page], page, works.size, onClick, labels)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(works.size) { index ->
                val selected = index == pagerState.currentPage

                // The current page's dot stretches rather than just brightening:
                // at this size a colour change alone is easy to miss.
                Box(
                    Modifier
                        .padding(horizontal = 3.dp)
                        .height(6.dp)
                        .width(if (selected) 20.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) MaterialTheme.colorScheme.primary
                            else TextMuted.copy(alpha = 0.5f)
                        )
                )
            }
        }
    }
}

/**
 * One slide.
 *
 * The artwork sits to the right and is faded out towards the left rather than
 * darkened all over, so the text has solid colour behind it while the picture
 * still reads as a picture. A blanket scrim would cost the artwork and still
 * leave the longest titles hard to read.
 *
 * The text block carries the weight and the buttons do not, which is what
 * keeps the row intact. A Column measures its unweighted children first and
 * hands each of them only the space still unclaimed, so a title and synopsis
 * that overran the card left the button row with nothing — the label was not
 * clipped, it was measured out of existence. Weighted children are measured
 * last, from what is left, so now it is the synopsis that gives way.
 */
@Composable
private fun HeroCard(
    work: Work,
    index: Int,
    total: Int,
    onClick: (Work) -> Unit,
    labels: Map<String, Map<String, String>>,
) {
    val card = SurfaceCard

    Box(
        Modifier
            .fillMaxWidth()
            .height(340.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(card)
            .clickable { onClick(work) },
    ) {
        AsyncImage(
            model = work.bannerUrl.ifBlank { work.posterUrl },
            contentDescription = work.displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.68f)
                .align(Alignment.CenterEnd),
        )

        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0f to card,
                        0.42f to card,
                        0.72f to card.copy(alpha = 0.75f),
                        1f to Color.Transparent,
                    )
                )
        )

        Column(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.66f)
                .padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 20.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(
                    stringResource(R.string.hero_new_episode),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(14.dp))

            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    text = work.displayTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (work.synopsis.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = work.synopsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (work.genres.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        work.genres.take(3).forEach { genre ->
                            Surface(
                                color = SurfaceOverlay,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    labels.label("genre", genre),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(
                                        horizontal = 10.dp,
                                        vertical = 5.dp,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onClick(work) },
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                    modifier = Modifier.height(46.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.detail_play),
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Spacer(Modifier.width(10.dp))

                OutlinedIconButton(
                    onClick = { onClick(work) },
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = stringResource(R.string.hero_details),
                    )
                }
            }
        }

        if (work.score > 0) {
            Surface(
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.align(Alignment.TopEnd).padding(14.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Star,
                        null,
                        Modifier.size(15.dp),
                        tint = StatusWarning,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        String.format(Locale.getDefault(), "%.1f", work.score),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }
        }

        Text(
            "${index + 1} / $total",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }
}

@Composable
private fun AnnouncementBar(title: String, body: String) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (body.isNotBlank()) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HomeSkeleton() {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Shimmer(Modifier.fillMaxWidth().height(420.dp)) }
        repeat(3) {
            item {
                Column {
                    Shimmer(Modifier.padding(horizontal = 16.dp).width(160.dp).height(22.dp))
                    Spacer(Modifier.height(12.dp))
                    WorkRail(works = emptyList(), onClick = {}, loading = true)
                }
            }
        }
    }
}
