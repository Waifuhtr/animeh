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
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.AccentPrimary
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
        is UiState.Loading -> Box(Modifier.fillMaxSize().background(SurfaceBase), Alignment.Center) {
            CircularProgressIndicator(color = AccentPrimary)
        }

        is UiState.Error -> ErrorState(work.error, onRetry = actions.retry)

        is UiState.Empty -> EmptyState("Bu roman bulunamadı.", Icons.AutoMirrored.Filled.MenuBook)

        is UiState.Success -> {
            val chapters = (state.episodes as? UiState.Success)?.data.orEmpty()

            // Where to pick up: the first chapter not finished, after the last
            // one touched. Starting over from chapter one on every visit is
            // what a page without memory does.
            val resume = remember(chapters) { resumePoint(chapters) }

            LazyColumn(
                Modifier.fillMaxSize().background(SurfaceBase),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item(contentType = "cover") {
                    BookCover(
                        work = work.data,
                        favourite = state.isFavorite,
                        onBack = onBack,
                        onFavourite = actions.toggleFavorite,
                        onRecommend = { onRecommend(work.data.id) },
                    )
                }

                item(contentType = "facts") {
                    BookFacts(work.data, chapters)
                }

                item(contentType = "actions") {
                    ReadActions(
                        resume = resume,
                        anyChapter = chapters.isNotEmpty(),
                        bookmarked = state.inWatchlist,
                        onRead = { chapter ->
                            if (signedIn) onReadChapter(chapter.id) else onSignIn()
                        },
                        onBookmark = actions.toggleWatchlist,
                    )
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
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AccentPrimary.copy(alpha = 0.5f)),
                                    modifier = Modifier.clickable { onGenreClick(genre, work.data.kind) },
                                ) {
                                    Text(
                                        genre,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AccentBright,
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
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = AccentPrimary.copy(alpha = 0.25f))
                }

                when (val episodes = state.episodes) {
                    is UiState.Success -> items(episodes.data, key = { it.id }, contentType = { "chapter" }) { chapter ->
                        TocRow(
                            chapter = chapter,
                            current = chapter.id == resume?.id,
                            onClick = { if (signedIn) onReadChapter(chapter.id) else onSignIn() },
                        )
                    }

                    is UiState.Loading -> item(contentType = "loading") {
                        Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        }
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

/** The first unfinished chapter after the last one touched, or the first. */
private fun resumePoint(chapters: List<Episode>): Episode? {
    if (chapters.isEmpty()) return null

    val lastTouched = chapters.indexOfLast { it.progress != null }
    if (lastTouched < 0) return chapters.first()

    val touched = chapters[lastTouched]
    if (touched.progress?.completed != true) return touched

    return chapters.getOrNull(lastTouched + 1) ?: touched
}

@Composable
private fun BookCover(
    work: Work,
    favourite: Boolean,
    onBack: () -> Unit,
    onFavourite: () -> Unit,
    onRecommend: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().height(430.dp)) {
        // The cover again, blurred, as the wall the book stands against.
        AsyncImage(
            model = work.bannerUrl.ifBlank { work.posterUrl },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(28.dp),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.35f),
                    0.6f to SurfaceBase.copy(alpha = 0.75f),
                    1f to SurfaceBase,
                )
            )
        )

        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onFavourite) {
                Icon(
                    if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    "Favori",
                    tint = if (favourite) AccentBright else Color.White,
                )
            }
            IconButton(onClick = onRecommend) {
                Icon(Icons.AutoMirrored.Filled.Send, "Arkadaşına öner", tint = Color.White)
            }
        }

        Column(
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // A book: the cover, with a darker strip down the left edge for
            // the spine and a shadow under it.
            Box(
                Modifier
                    .width(150.dp)
                    .aspectRatio(2f / 3f)
                    .shadow(18.dp, RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp, topStart = 2.dp, bottomStart = 2.dp))
                    .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp, topStart = 2.dp, bottomStart = 2.dp))
                    .background(SurfaceCard),
            ) {
                AsyncImage(
                    model = work.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(10.dp)
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = 0.45f),
                                1f to Color.Transparent,
                            )
                        )
                )
            }

            Spacer(Modifier.height(16.dp))

            Text(
                work.displayTitle,
                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            if (work.author.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    work.author,
                    style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic),
                    color = AccentBright,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Format, status, score, chapters and how long the whole thing reads. */
@Composable
private fun BookFacts(work: Work, chapters: List<Episode>) {
    val minutes = chapters.sumOf { it.durationSeconds } / 60

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        Fact(work.format.ifBlank { "Roman" }, "Tür")
        Fact(
            when (work.status) {
                WorkStatus.AIRING -> "Devam ediyor"
                WorkStatus.FINISHED -> "Tamamlandı"
                WorkStatus.UPCOMING -> "Yakında"
                WorkStatus.UNKNOWN -> "—"
            },
            "Durum",
        )
        if (work.score > 0) Fact(String.format("%.1f", work.score), "Puan", Icons.Filled.Star, StatusWarning)
        Fact(chapters.size.toString(), "Bölüm")
        if (minutes > 0) Fact(readingTime(minutes), "Okuma", Icons.Filled.Schedule, AccentBright)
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
private fun ReadActions(
    resume: Episode?,
    anyChapter: Boolean,
    bookmarked: Boolean,
    onRead: (Episode) -> Unit,
    onBookmark: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = { resume?.let(onRead) },
            enabled = anyChapter && resume != null,
            shape = RoundedCornerShape(26.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AccentPrimary),
            modifier = Modifier.weight(1f).height(52.dp),
        ) {
            Icon(Icons.Filled.AutoStories, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                when {
                    resume == null -> "Henüz bölüm yok"
                    resume.progress != null && resume.progress.completed.not() -> "Devam et · Bölüm ${resume.displayNumber}"
                    resume.progress != null -> "Bölüm ${resume.displayNumber}'i oku"
                    else -> "Okumaya başla"
                },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(12.dp))

        Surface(
            shape = CircleShape,
            color = SurfaceCard,
            modifier = Modifier.size(52.dp).clickable(onClick = onBookmark),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    if (bookmarked) "Okuma listesinden çıkar" else "Okuma listesine ekle",
                    tint = if (bookmarked) AccentBright else TextPrimary,
                )
            }
        }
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
            .background(if (current) AccentPrimary.copy(alpha = 0.08f) else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                chapter.displayNumber,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif),
                color = if (current) AccentBright else TextMuted,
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
                current -> Text("Burada", style = MaterialTheme.typography.labelSmall, color = AccentBright)
            }
        }

        if (progress != null && !done && progress.fraction > 0f) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress.fraction },
                modifier = Modifier.fillMaxWidth().padding(start = 44.dp).height(2.dp).clip(RoundedCornerShape(1.dp)),
                color = AccentPrimary,
                trackColor = TextMuted.copy(alpha = 0.2f),
            )
        }
    }
}
