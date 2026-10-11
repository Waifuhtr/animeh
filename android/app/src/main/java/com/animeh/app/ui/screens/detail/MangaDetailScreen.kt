package com.animeh.app.ui.screens.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.core.UiState
import com.animeh.app.domain.Episode
import com.animeh.app.domain.Work
import com.animeh.app.ui.components.EmptyState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.components.Shimmer
import com.animeh.app.ui.theme.MangaAccent
import com.animeh.app.ui.theme.OnKindAccent
import com.animeh.app.ui.theme.PosterShape
import com.animeh.app.ui.theme.StatusWarning
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextPrimary
import com.animeh.app.ui.theme.TextSecondary

/**
 * A manga's page.
 *
 * The same view model as an anime's, because everything behind the screen is
 * the same — favourites, history, reviews, the adult gate. What differs is
 * what belongs on it: no seasons, no runtime, no trailer, no studio; a chapter
 * count where the episode count was, the person who drew it where the studio
 * was, and a chapter list whose rows say "Oku" and open the reader.
 *
 * Kept apart from [DetailScreen] rather than branched inside it: the two
 * layouts share almost no rows, and the version that tried to be both was a
 * page with half its fields hidden.
 */
@Composable
internal fun MangaDetailScreen(
    state: DetailUiState,
    signedIn: Boolean,
    onBack: () -> Unit,
    onReadChapter: (Long) -> Unit,
    onSignIn: () -> Unit,
    onRecommend: (Long) -> Unit,
    onGenreClick: (genre: String, kind: String) -> Unit,
    viewModel: DetailViewModel,
) {
    // Newest first is the wrong default for a manga: a series is read from
    // chapter one, and a shelf that opens at the latest chapter is one you
    // have to scroll to the bottom of before you can start.
    var oldestFirst by remember { mutableStateOf(true) }

    Scaffold { padding ->
        when (val work = state.work) {
            is UiState.Loading -> DetailSkeleton()

            is UiState.Error -> ErrorState(work.error, onRetry = viewModel::load)

            is UiState.Empty -> EmptyState("Bu manga bulunamadı.", Icons.Filled.MenuBook)

            is UiState.Success -> LazyColumn(
                // Only the bottom inset: the hero runs under the status bar
                // on purpose, which is where the artwork wants to be.
                contentPadding = PaddingValues(bottom = padding.calculateBottomPadding()),
            ) {
                item(contentType = "hero") {
                    val chapters = (state.episodes as? UiState.Success)?.data.orEmpty()
                    val resume = remember(chapters) { resumePoint(chapters) }

                    // The main button is the page's "Oku": where you stopped,
                    // or chapter one. It used to be a bar pinned to the
                    // bottom, which sat on top of the chapter list's last row.
                    MangaHero(
                        work = work.data,
                        resume = resume,
                        favourite = state.isFavorite,
                        bookmarked = state.inWatchlist,
                        onBack = onBack,
                        onRead = { resume?.let { onReadChapter(it.id) } },
                        onFavourite = { if (signedIn) viewModel.toggleFavorite() else onSignIn() },
                        onBookmark = { if (signedIn) viewModel.toggleWatchlist() else onSignIn() },
                        onRecommend = { onRecommend(work.data.id) },
                        onGenreClick = { genre -> onGenreClick(genre, work.data.kind) },
                    )
                }

                item(contentType = "about") {
                    AboutCard(work.data.synopsis)
                    MangaBakaCredit(work.data.mangabakaId)
                }

                item(contentType = "chapters") {
                    ChaptersHeader(
                        count = (state.episodes as? UiState.Success)?.data?.size ?: 0,
                        oldestFirst = oldestFirst,
                        onToggleOrder = { oldestFirst = !oldestFirst },
                    )
                }

                when (val episodes = state.episodes) {
                    is UiState.Success -> {
                        val ordered = if (oldestFirst) episodes.data else episodes.data.reversed()

                        items(ordered, key = { it.id }, contentType = { "chapter" }) { chapter ->
                            ChapterRow(
                                chapter = chapter,
                                cover = work.data.posterUrl,
                                onRead = { onReadChapter(chapter.id) },
                            )
                        }
                    }

                    is UiState.Loading -> items(4, contentType = { "chapter-skeleton" }) {
                        Shimmer(
                            Modifier
                                .padding(horizontal = 16.dp, vertical = 5.dp)
                                .fillMaxWidth()
                                .height(72.dp),
                            RoundedCornerShape(12.dp),
                        )
                    }

                    else -> item(contentType = "no-chapters") {
                        Text(
                            "Henüz bölüm yok.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }

                item(contentType = "reviews") {
                    Spacer(Modifier.height(16.dp))
                    ReviewSection(
                        reviews = state.reviews,
                        mine = state.myReview,
                        average = state.rating,
                        ratingCount = state.ratingCount,
                        signedIn = signedIn,
                        onSubmit = viewModel::submitReview,
                        onDelete = viewModel::deleteReview,
                        onVote = viewModel::vote,
                        onReport = viewModel::report,
                        onSignIn = onSignIn,
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

/**
 * The shared hero, with the manga's own facts: who drew it under the title,
 * and a chapter count where an anime has its episodes.
 */
@Composable
private fun MangaHero(
    work: Work,
    resume: Episode?,
    favourite: Boolean,
    bookmarked: Boolean,
    onBack: () -> Unit,
    onRead: () -> Unit,
    onFavourite: () -> Unit,
    onBookmark: () -> Unit,
    onRecommend: () -> Unit,
    onGenreClick: (String) -> Unit,
) {
    Column {
        WorkHero(
            work = work,
            onBack = onBack,
            byline = work.author,
            meta = heroMeta(
                work,
                format = work.format,
                count = work.totalEpisodes.takeIf { it > 0 }?.let { "$it bölüm" },
            ),
            primaryLabel = readLabel(resume),
            primaryIcon = Icons.Filled.MenuBook,
            primaryEnabled = resume != null,
            onPrimary = onRead,
            actions = {
                HeroIconButton(
                    if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    stringResource(if (favourite) R.string.detail_favorite_remove else R.string.detail_favorite_add),
                    active = favourite,
                    kind = work.kind,
                    onClick = onFavourite,
                )
                HeroIconButton(
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    stringResource(if (bookmarked) R.string.detail_watchlist_remove else R.string.detail_watchlist_add),
                    active = bookmarked,
                    kind = work.kind,
                    onClick = onBookmark,
                )
            },
            topActions = {
                IconButton(onClick = onRecommend) {
                    Icon(Icons.Filled.Send, "Arkadaşına öner", tint = Color.White)
                }
            },
        )

        if (work.genres.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            GenreChips(work.genres, onGenreClick)
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun GenreChips(genres: List<String>, onClick: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(genres.distinct(), key = { it }) { genre ->
            Surface(
                color = MangaAccent.copy(alpha = 0.14f),
                shape = RoundedCornerShape(20.dp),
                // Tapping one browses it: a badge that says "Doujinshi" and
                // does nothing is a label pretending to be a link.
                modifier = Modifier.clickable { onClick(genre) },
            ) {
                Text(
                    genre,
                    style = MaterialTheme.typography.labelMedium,
                    color = MangaAccent,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun AboutCard(synopsis: String) {
    if (synopsis.isBlank()) return

    var expanded by remember { mutableStateOf(false) }

    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Hakkında",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                synopsis,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )

            AnimatedVisibility(synopsis.length > 180) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(if (expanded) "Daha Az" else "Daha Fazla")
                    Icon(
                        if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        null,
                        Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChaptersHeader(count: Int, oldestFirst: Boolean, onToggleOrder: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.MenuBook, null, tint = MangaAccent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (count > 0) "Bölümler ($count)" else "Bölümler",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )

        TextButton(onClick = onToggleOrder) {
            Icon(Icons.Filled.SwapVert, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (oldestFirst) "İlk önce" else "Son önce")
        }
    }
}

/**
 * One chapter.
 *
 * Its thumbnail is the manga's cover — a chapter's own first page is a title
 * card or a blank as often as it is a picture, and a list of those reads as
 * broken next to a list of covers.
 */
@Composable
private fun ChapterRow(chapter: Episode, cover: String, onRead: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable(onClick = onRead),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
    ) {
        Row(
            Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = chapter.thumbnailUrl.ifBlank { cover },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(76.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.35f)),
            )

            Spacer(Modifier.width(12.dp))

            Surface(
                color = MangaAccent.copy(alpha = 0.18f),
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    chapter.displayNumber,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MangaAccent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    chapter.title.ifBlank { "Bölüm ${chapter.displayNumber}" },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    if (chapter.pageCount > 0) "${chapter.pageCount} sayfa" else "Sayfa yok",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (chapter.pageCount > 0) TextMuted else StatusWarning,
                )
            }

            Spacer(Modifier.width(8.dp))

            Button(
                onClick = onRead,
                colors = ButtonDefaults.buttonColors(containerColor = MangaAccent, contentColor = OnKindAccent),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Oku", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * The credit MangaBaka's data licence (CC BY-NC-SA 4.0) asks for, on any
 * page showing details that came from it.
 */
@Composable
internal fun MangaBakaCredit(mangabakaId: Long) {
    if (mangabakaId <= 0) return

    Text(
        "Bilgiler: MangaBaka (mangabaka.org) · CC BY-NC-SA 4.0",
        style = MaterialTheme.typography.labelSmall,
        color = TextMuted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
