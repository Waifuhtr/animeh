package com.animeh.app.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.domain.Episode
import com.animeh.app.domain.Work
import com.animeh.app.ui.components.KindBadge
import com.animeh.app.ui.components.ScoreBadge
import com.animeh.app.ui.components.Shimmer
import com.animeh.app.ui.components.StatusTag
import com.animeh.app.ui.theme.*

/**
 * The top of every work's page: artwork, the cover standing on it, the
 * title, one line of facts and the one thing to do next.
 *
 * Shared by anime, manga and novel so that the three read as one app — the
 * cover, the title and the main button are always in the same place, in the
 * shelf's colour. What follows underneath is each page's own: seasons and
 * episodes, a chapter list, a table of contents.
 */
@Composable
internal fun WorkHero(
    work: Work,
    onBack: () -> Unit,
    /** Under the title in the shelf's colour: who drew, wrote or made it. */
    byline: String,
    /** The facts line beside the score, already joined. */
    meta: String,
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
    primaryEnabled: Boolean = true,
    /** Round buttons beside the main one: favourite, list, bell. */
    actions: @Composable RowScope.() -> Unit = {},
    /** Icons in the top bar, opposite the back arrow. */
    topActions: @Composable RowScope.() -> Unit = {},
    titleStyle: TextStyle = MaterialTheme.typography.headlineSmall,
    /** A novel's cover is drawn as a book: a spine down the left edge. */
    book: Boolean = false,
) {
    val accent = kindAccent(work.kind)

    // The cover stands on the artwork: the column below starts inside the
    // artwork band rather than under it, so the overlap is real layout and
    // what follows the hero starts right under the buttons.
    Box {
        Box(Modifier.fillMaxWidth().height(250.dp)) {
            AsyncImage(
                model = work.bannerUrl.ifBlank { work.posterUrl },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(SurfaceCard),
            )

            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.5f),
                            0.45f to Color.Black.copy(alpha = 0.15f),
                            1f to MaterialTheme.colorScheme.background,
                        )
                    )
            )

            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = Color.White)
                }

                Spacer(Modifier.weight(1f))

                // Visible before anything is tapped, so the warning is a
                // confirmation rather than a surprise.
                if (work.adult) {
                    Surface(color = StatusError, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            stringResource(R.string.adult_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }

                topActions()
            }
        }

        Column(Modifier.padding(top = 154.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            val shape: Shape = if (book) BookShape else PosterShape

            Box(
                Modifier
                    .width(112.dp)
                    .aspectRatio(2f / 3f)
                    .shadow(14.dp, shape)
                    .clip(shape)
                    .background(SurfaceCard),
            ) {
                AsyncImage(
                    model = work.posterUrl,
                    contentDescription = work.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )

                if (book) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .width(8.dp)
                            .background(
                                Brush.horizontalGradient(
                                    0f to Color.Black.copy(alpha = 0.45f),
                                    1f to Color.Transparent,
                                )
                            )
                    )
                }

                KindBadge(work.kind, Modifier.align(Alignment.TopStart).padding(6.dp))
            }

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f).padding(bottom = 2.dp)) {
                Text(
                    work.displayTitle,
                    style = titleStyle,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                if (work.titleEnglish.isNotBlank() && work.titleEnglish != work.displayTitle) {
                    Text(
                        work.titleEnglish,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (byline.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        byline,
                        style = MaterialTheme.typography.titleSmall,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (work.hasScore) {
                    ScoreBadge(work.score)
                    Spacer(Modifier.width(6.dp))
                }
                StatusTag(work.status)
                if (meta.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onPrimary,
                    enabled = primaryEnabled,
                    shape = RoundedCornerShape(26.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = onKindAccent(work.kind),
                    ),
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(primaryIcon, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        primaryLabel,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                actions()
            }
        }
        }
    }
}

/** A round button beside the main one, lit in the shelf's colour when on. */
@Composable
internal fun HeroIconButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    kind: String,
    onClick: () -> Unit,
) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(52.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = SurfaceCard),
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (active) kindAccent(kind) else TextPrimary,
        )
    }
}

/** Year, format and length, for the facts line. The score and status are drawn beside it. */
internal fun heroMeta(work: Work, format: String, count: String?): String =
    listOfNotNull(
        work.year.takeIf { it > 0 }?.toString(),
        format.takeIf { it.isNotBlank() },
        count,
    ).joinToString(" · ")

/**
 * Where to pick up: the first chapter not finished, after the last one
 * touched. Starting over from chapter one on every visit is what a page
 * without memory does.
 */
internal fun resumePoint(chapters: List<Episode>): Episode? {
    if (chapters.isEmpty()) return null

    val lastTouched = chapters.indexOfLast { it.progress != null }
    if (lastTouched < 0) return chapters.first()

    val touched = chapters[lastTouched]
    if (touched.progress?.completed != true) return touched

    return chapters.getOrNull(lastTouched + 1) ?: touched
}

/** The main button's words for a chapter list: start, continue, or the next one. */
internal fun readLabel(resume: Episode?): String = when {
    resume == null -> "Henüz bölüm yok"
    resume.progress != null && !resume.progress.completed -> "Devam et · Bölüm ${resume.displayNumber}"
    resume.progress != null -> "Bölüm ${resume.displayNumber}'i oku"
    else -> "Okumaya başla"
}

private val BookShape = RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp, topStart = 2.dp, bottomStart = 2.dp)

/**
 * The page's shape while it loads: the same artwork band, cover, title lines
 * and button row the hero will have, so nothing jumps when it arrives.
 */
@Composable
internal fun DetailSkeleton() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Shimmer(Modifier.fillMaxWidth().height(250.dp), RoundedCornerShape(0.dp))

        Column(Modifier.padding(top = 154.dp)) {
        Row(
            Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Shimmer(Modifier.width(112.dp).aspectRatio(2f / 3f), PosterShape)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Shimmer(Modifier.fillMaxWidth(0.9f).height(22.dp))
                Spacer(Modifier.height(8.dp))
                Shimmer(Modifier.fillMaxWidth(0.5f).height(14.dp))
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(Modifier.padding(horizontal = 16.dp)) {
            Shimmer(Modifier.width(180.dp).height(18.dp))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Shimmer(Modifier.weight(1f).height(52.dp), RoundedCornerShape(26.dp))
                Shimmer(Modifier.size(52.dp), CircleShape)
                Shimmer(Modifier.size(52.dp), CircleShape)
            }
            Spacer(Modifier.height(24.dp))
            repeat(4) {
                Shimmer(Modifier.fillMaxWidth().height(14.dp))
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(16.dp))
            repeat(3) {
                Shimmer(Modifier.fillMaxWidth().height(64.dp), RoundedCornerShape(12.dp))
                Spacer(Modifier.height(10.dp))
            }
        }
        }
    }
}
