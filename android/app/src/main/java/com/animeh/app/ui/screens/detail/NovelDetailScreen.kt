package com.animeh.app.ui.screens.detail

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.animeh.app.core.UiState
import com.animeh.app.data.remote.dto.ReviewDto
import com.animeh.app.domain.Episode
import com.animeh.app.domain.Work
import com.animeh.app.domain.WorkStatus
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.components.Shimmer
import com.animeh.app.ui.theme.NovelAccent
import com.animeh.app.ui.theme.StatusSuccess
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceBase
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextPrimary
import com.animeh.app.ui.theme.TextSecondary

/**
 * A novel's page.
 *
 * Its own design, as the manga's is: what a reader of a novel wants to know
 * is not a season or a page count but who wrote it, how long it is to read,
 * and where they stopped. So the page is built like the front of a book — the
 * cover standing on the artwork as a book stands on a shelf, the author under
 * the title in a serif face — and the chapter list is a table of contents,
 * each line with its reading time and whether it has been read.
 *
 * Same view model as anime and manga: favourites, the reading list, history,
 * reviews and the adult gate are the same everywhere.
 */
@Composable
internal fun NovelDetailScreen(
    state: DetailUiState,
    signedIn: Boolean,
    onBack: () -> Unit,
    onReadChapter: (Long) -> Unit,
    onSignIn: () -> Unit,
    onRecommend: (Long) -> Unit,
    onGenreClick: (genre: String, kind: String) -> Unit,
    viewModel: DetailViewModel,
) {
    NovelDetailContent(
        state = state,
        signedIn = signedIn,
        onBack = onBack,
        onReadChapter = onReadChapter,
        onSignIn = onSignIn,
        onRecommend = onRecommend,
        onGenreClick = onGenreClick,
        actions = NovelDetailActions(
            retry = viewModel::load,
            toggleFavorite = viewModel::toggleFavorite,
            toggleWatchlist = viewModel::toggleWatchlist,
            submitReview = viewModel::submitReview,
            deleteReview = viewModel::deleteReview,
            vote = viewModel::vote,
            report = viewModel::report,
        ),
    )
}

/** What the page can ask the view model to do — kept apart so the page can be drawn in a test. */
internal class NovelDetailActions(
    val retry: () -> Unit = {},
    val toggleFavorite: () -> Unit = {},
    val toggleWatchlist: () -> Unit = {},
    val submitReview: (Int, String, Boolean) -> Unit = { _, _, _ -> },
    val deleteReview: (ReviewDto) -> Unit = {},
    val vote: (ReviewDto, Int) -> Unit = { _, _ -> },
    val report: (ReviewDto, String, String) -> Unit = { _, _, _ -> },
)

@Composable
internal fun NovelDetailContent(
    state: DetailUiState,
    signedIn: Boolean,
    onBack: () -> Unit,
    onReadChapter: (Long) -> Unit,
    onSignIn: () -> Unit,
    onRecommend: (Long) -> Unit,
    onGenreClick: (genre: String, kind: String) -> Unit,
    actions: NovelDetailActions,
) {
    when (val work = state.work) {
        is UiState.Loading -> DetailSkeleton()

        is UiState.Error -> ErrorState(work.error, onRetry = actions.retry)

        is UiState.Empty -> EmptyState("Bu roman bulunamadı.", Icons.AutoMirrored.Filled.MenuBook)

        is UiState.Success -> {
            val chapters = (state.episodes as? UiState.Success)?.data.orEmpty()

            val resume = remember(chapters) { resumePoint(chapters) }

            LazyColumn(
                Modifier.fillMaxSize().background(SurfaceBase),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(contentType = "cover") {
                    val novel = work.data
                    WorkHero(
                        work = novel,
                        onBack = onBack,
                        byline = novel.author,
                        meta = heroMeta(novel, format = "", count = null),
                        primaryLabel = readLabel(resume),
                        primaryIcon = Icons.Filled.AutoStories,
                        primaryEnabled = resume != null,
                        onPrimary = { resume?.let { if (signedIn) onReadChapter(it.id) else onSignIn() } },
                        actions = {
                            HeroIconButton(
                                if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                "Favori",
                                active = state.isFavorite,
                                kind = novel.kind,
                                onClick = actions.toggleFavorite,
                            )
                            HeroIconButton(
                                if (state.inWatchlist) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                if (state.inWatchlist) "Okuma listesinden çıkar" else "Okuma listesine ekle",
                                active = state.inWatchlist,
                                kind = novel.kind,
                                onClick = actions.toggleWatchlist,
                            )
                        },
                        topActions = {
                            IconButton(onClick = { onRecommend(novel.id) }) {
                                Icon(Icons.AutoMirrored.Filled.Send, "Arkadaşına öner", tint = Color.White)
                            }
                        },
                        // The book's own voice survives the shared layout:
                        // a serif title and a cover with a spine.
                        titleStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
                        book = true,
                    )
                }

                item(contentType = "facts") {
                    BookFacts(work.data, chapters)
                }

                if (work.data.genres.isNotEmpty()) {
                    item(contentType = "genres") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 18.dp),
                        ) {
                            items(work.data.genres.distinct(), key = { it }) { genre ->
                                Surface(
                                    color = Color.Transparent,
                                    shape = RoundedCornerShape(20.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, NovelAccent.copy(alpha = 0.5f)),
                                    modifier = Modifier.clickable { onGenreClick(genre, work.data.kind) },
                                ) {
                                    Text(
                                        genre,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = NovelAccent,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                if (work.data.synopsis.isNotBlank()) {
                    item(contentType = "synopsis") {
                        Synopsis(work.data.synopsis)
                    }
                }

                item(contentType = "credit") {
                    MangaBakaCredit(work.data.mangabakaId)
                }

                item(contentType = "toc-header") {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "İçindekiler",
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Serif),
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (chapters.isNotEmpty()) {
                            val read = chapters.count { it.progress?.completed == true }
                            Text(
                                "$read / ${chapters.size} okundu",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextMuted,
                            )
                        }
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = NovelAccent.copy(alpha = 0.25f))
                }

                when (val episodes = state.episodes) {
                    is UiState.Success -> items(episodes.data, key = { it.id }, contentType = { "chapter" }) { chapter ->
                        TocRow(
                            chapter = chapter,
                            current = chapter.id == resume?.id,
                            onClick = { if (signedIn) onReadChapter(chapter.id) else onSignIn() },
                        )
                    }

                    is UiState.Loading -> items(5, contentType = { "chapter-skeleton" }) {
                        Shimmer(
                            Modifier
                                .padding(horizontal = 20.dp, vertical = 8.dp)
                                .fillMaxWidth()
                                .height(40.dp)
                        )
                    }

                    else -> item(contentType = "no-chapters") {
                        Text(
                            "Henüz bölüm yok.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                }

                item(contentType = "reviews") {
                    Spacer(Modifier.height(20.dp))
                    ReviewSection(
                        reviews = state.reviews,
                        mine = state.myReview,
                        average = state.rating,
                        ratingCount = state.ratingCount,
                        signedIn = signedIn,
                        onSubmit = actions.submitReview,
                        onDelete = actions.deleteReview,
                        onVote = actions.vote,
                        onReport = actions.report,
                        onSignIn = onSignIn,
                    )
                }
            }
        }
    }
}

/**
 * Format, chapters and how long the whole thing reads. The score and status
 * sit in the hero, as they do on every page.
 */
@Composable
private fun BookFacts(work: Work, chapters: List<Episode>) {
    val minutes = chapters.sumOf { it.durationSeconds } / 60

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Fact(work.format.ifBlank { "Roman" }, "Tür")
        Fact(chapters.size.toString(), "Bölüm")
        if (minutes > 0) Fact(readingTime(minutes), "Okuma", Icons.Filled.Schedule, NovelAccent)
    }
}

private fun readingTime(minutes: Int): String =
    if (minutes >= 60) "${minutes / 60} sa ${minutes % 60} dk" else "$minutes dk"

@Composable
private fun Fact(
    value: String,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    tint: Color = TextPrimary,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
            )
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}

@Composable
private fun Synopsis(text: String) {
    var expanded by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 22.dp).animateContentSize()) {
        Text(
            "Konu",
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif),
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Serif),
            color = TextSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 5,
            overflow = TextOverflow.Ellipsis,
        )
        if (text.length > 240) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.align(Alignment.End)) {
                Text(if (expanded) "Daha az" else "Devamını oku")
            }
        }
    }
}

/** One line of the table of contents. */
@Composable
private fun TocRow(chapter: Episode, current: Boolean, onClick: () -> Unit) {
    val progress = chapter.progress
    val done = progress?.completed == true

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (current) NovelAccent.copy(alpha = 0.08f) else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                chapter.displayNumber,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif),
                color = if (current) NovelAccent else TextMuted,
                modifier = Modifier.width(44.dp),
            )

            Column(Modifier.weight(1f)) {
                Text(
                    chapter.title.ifBlank { "Bölüm ${chapter.displayNumber}" },
                    style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (done) TextSecondary else TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    if (chapter.readingMinutes > 0) add("${chapter.readingMinutes} dk")
                    if (chapter.wordCount > 0) add("${chapter.wordCount} kelime")
                    if (!chapter.published) add("Taslak")
                }
                if (meta.isNotEmpty()) {
                    Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }

            when {
                done -> Icon(Icons.Filled.CheckCircle, "Okundu", tint = StatusSuccess, modifier = Modifier.size(20.dp))
                current -> Text("Burada", style = MaterialTheme.typography.labelSmall, color = NovelAccent)
            }
        }

        if (progress != null && !done && progress.fraction > 0f) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress.fraction },
                modifier = Modifier.fillMaxWidth().padding(start = 44.dp).height(2.dp).clip(RoundedCornerShape(1.dp)),
                color = NovelAccent,
                trackColor = TextMuted.copy(alpha = 0.2f),
            )
        }
    }
}
