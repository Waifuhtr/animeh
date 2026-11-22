package com.animeh.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.domain.ContinueItem
import com.animeh.app.domain.Episode
import com.animeh.app.domain.Work
import com.animeh.app.domain.WorkStatus
import com.animeh.app.ui.theme.*

/** Poster width used everywhere, so rails line up across screens. */
val PosterWidth = 128.dp
val PosterHeight = 186.dp

@Composable
fun WorkCard(
    work: Work,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = PosterWidth,
    /** Off on a rail that is all one shelf already, where it says nothing. */
    showKind: Boolean = true,
) {
    Column(
        modifier = modifier
            .width(width)
            .clickable(onClick = onClick),
    ) {
        Box {
            AsyncImage(
                model = work.posterUrl,
                contentDescription = work.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(width)
                    .height(width * POSTER_RATIO)
                    .clip(PosterShape)
                    .background(SurfaceCard),
            )

            // Which shelf, top left; where the series stands, as a dot top
            // right; how good, bottom left. The status used to be a word —
            // "Devam ediyor" — and on a 128dp cover it was a third label
            // fighting the artwork for the same corner. A dot says the same
            // thing once its colours are known, and the page spells it out.
            if (showKind) {
                KindBadge(
                    kind = work.kind,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                )
            }

            StatusCornerDot(
                status = work.status,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            )

            if (work.hasScore) {
                ScoreBadge(
                    score = work.score,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = work.displayTitle,
            style = MaterialTheme.typography.titleSmall,
            maxLines = TITLE_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )

        val subtitle = listOfNotNull(
            work.year.takeIf { it > 0 }?.toString(),
            work.format.takeIf { it.isNotBlank() },
        ).joinToString(" · ")

        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun ContinueCard(
    item: ContinueItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = kindAccent(item.workKind)

    Column(
        modifier = modifier
            .width(240.dp)
            .clickable(onClick = onClick),
    ) {
        Box {
            AsyncImage(
                model = item.thumbnailUrl.ifBlank { item.posterUrl },
                contentDescription = item.workTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(135.dp)
                    .clip(PosterShape)
                    .background(SurfaceCard),
            )

            // A scrim under the play affordance so it stays visible over a
            // bright thumbnail.
            Box(
                Modifier
                    .matchParentSize()
                    .clip(PosterShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                        )
                    )
            )

            Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                modifier = Modifier.align(Alignment.Center).size(48.dp),
            ) {
                Icon(
                    if (item.isChapter) Icons.AutoMirrored.Filled.MenuBook else Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.padding(11.dp),
                )
            }

            KindBadge(
                kind = item.workKind,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
            )
        }

        // How far, as a bar you can see from across the room and a number
        // that says what is left — the two things that decide whether this
        // is a "finish it now" or a "later".
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(SurfaceOverlay),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(item.progress.fraction.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(accent),
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.workTitle,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            item.remainingLabel?.let { remaining ->
                Spacer(Modifier.width(8.dp))
                Text(
                    text = remaining,
                    style = MaterialTheme.typography.labelMedium,
                    color = accent,
                    maxLines = 1,
                )
            }
        }
        Text(
            text = item.subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Which shelf a work is on, as a small coloured word on its cover.
 *
 * The colour carries it at a glance; the word is there for the first few
 * times, before the colours have been learned.
 */
@Composable
fun KindBadge(kind: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = kindAccent(kind).copy(alpha = 0.92f),
    ) {
        Text(
            text = kindLabel(kind),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = onKindAccent(kind),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun EpisodeRowCard(
    episode: Episode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Sized here rather than on the image: the progress line fills the
        // width it is given, so a box left to measure its children takes the
        // whole row the moment an episode has been started, and the title
        // beside it is squeezed to nothing.
        Box(
            Modifier
                .width(132.dp)
                .height(74.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceCard),
        ) {
            AsyncImage(
                model = episode.thumbnailUrl.ifBlank { episode.workPoster },
                contentDescription = episode.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            episode.progress?.let { progress ->
                ProgressLine(progress.fraction, Modifier.align(Alignment.BottomCenter))
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${episode.number}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = episode.title.ifBlank { "Bölüm ${episode.number}" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            val meta = listOfNotNull(
                episode.durationSeconds.takeIf { it > 0 }?.let { "${it / 60} dk" },
                "Dolgu".takeIf { episode.filler },
            ).joinToString(" · ")

            if (meta.isNotBlank()) {
                Text(meta, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}

@Composable
fun ScoreBadge(score: Double, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.72f),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Star, null, tint = StatusWarning, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(3.dp))
            Text(
                text = "%.1f".format(score),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
            )
        }
    }
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(9.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(color)
    )
}

/**
 * Where a series stands, as a dot on a cover: yellow while it is coming out,
 * green once finished, blue before it starts, nothing when unknown.
 *
 * Ringed in black so it reads on a yellow or green cover as well as a dark
 * one; the word is its description, for TalkBack.
 */
@Composable
fun StatusCornerDot(status: WorkStatus, modifier: Modifier = Modifier) {
    val (tint, label) = when (status) {
        WorkStatus.AIRING -> BadgeAiring to R.string.status_airing
        WorkStatus.FINISHED -> BadgeFinished to R.string.status_finished
        WorkStatus.UPCOMING -> BadgeUpcoming to R.string.status_upcoming
        WorkStatus.UNKNOWN -> return
    }
    val description = stringResource(label)

    Box(
        modifier
            .size(14.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(2.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(tint)
            .semantics { contentDescription = description },
    )
}

/**
 * Where a series stands, as a word.
 *
 * Nothing is drawn for an unknown status: a tag saying "bilinmiyor" is worse
 * than no tag, because it takes up the corner to say nothing.
 */
@Composable
fun StatusTag(status: WorkStatus, modifier: Modifier = Modifier) {
    val label = when (status) {
        WorkStatus.AIRING -> R.string.status_airing
        WorkStatus.FINISHED -> R.string.status_finished
        WorkStatus.UPCOMING -> R.string.status_upcoming
        WorkStatus.UNKNOWN -> return
    }

    val tint = when (status) {
        WorkStatus.AIRING -> BadgeAiring
        WorkStatus.FINISHED -> BadgeFinished
        WorkStatus.UPCOMING -> BadgeUpcoming
        WorkStatus.UNKNOWN -> BadgeFinished
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.72f),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(color = tint, modifier = Modifier.size(6.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(label),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
            )
        }
    }
}

/** A horizontal rail of works, with a skeleton while it loads. */
@Composable
fun WorkRail(
    works: List<Work>,
    onClick: (Work) -> Unit,
    loading: Boolean = false,
    modifier: Modifier = Modifier,
    showKind: Boolean = true,
) {
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (loading) {
            items(count = 6, contentType = { "poster-skeleton" }) {
                Column(Modifier.width(PosterWidth)) {
                    Shimmer(Modifier.size(PosterWidth, PosterHeight), PosterShape)
                    Spacer(Modifier.height(8.dp))
                    Shimmer(Modifier.fillMaxWidth().height(12.dp))
                }
            }
        } else {
            // Typed so a retired card is reused as a card. Without it the
            // skeletons and the covers share one pool, and the first real
            // rail is built on top of slots shaped like placeholders.
            items(items = works, key = { it.id }, contentType = { "poster" }) { work ->
                WorkCard(work = work, onClick = { onClick(work) }, showKind = showKind)
            }
        }
    }
}

private const val POSTER_RATIO = 1.45f

/**
 * A work as one wide row, for Discover's list view.
 *
 * The same facts as the poster card, laid out for reading rather than for
 * scanning: at three-across a title has to be two words, and in a list it can
 * be a title.
 */
@Composable
fun WorkRow(
    work: Work,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(PosterShape)
            .clickable(onClick = onClick)
            .background(SurfaceCard)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = work.posterUrl,
            contentDescription = work.displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(64.dp)
                .height(64.dp * POSTER_RATIO)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.3f)),
        )

        Spacer(Modifier.width(12.dp))

        Column(Modifier.weight(1f)) {
            Text(
                work.displayTitle,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(4.dp))

            Text(
                listOfNotNull(
                    work.format.takeIf { it.isNotBlank() },
                    work.year.takeIf { it > 0 }?.toString(),
                    work.totalEpisodes.takeIf { it > 0 }?.let { "$it bölüm" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (work.score > 0) {
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Star,
                    null,
                    tint = StatusWarning,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    String.format("%.1f", work.score),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary,
                )
            }
        }
    }
}
