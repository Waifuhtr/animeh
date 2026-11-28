package com.animeh.app.ui.screens.shorts.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.ui.screens.shorts.TokIcons
import com.animeh.app.ui.screens.shorts.TokShadowIcon
import com.animeh.app.ui.screens.shorts.theme.TokColors
import java.util.Locale

/** Default number of items before the end that triggers the next page fetch. */
const val TOK_GRID_PREFETCH_THRESHOLD = 6

/** Pure pagination trigger rule shared across all Tok grids and lists. */
fun shouldLoadNextPage(
    lastVisibleIndex: Int,
    itemCount: Int,
    loading: Boolean,
    appending: Boolean,
    endReached: Boolean,
    threshold: Int = TOK_GRID_PREFETCH_THRESHOLD,
): Boolean {
    if (loading || appending || endReached || itemCount <= 0) return false
    val safeThreshold = threshold.coerceAtLeast(1)
    return lastVisibleIndex >= (itemCount - safeThreshold).coerceAtLeast(0)
}

/** Appends a page of shorts without duplicating IDs already present in the grid. */
fun appendUniqueShorts(current: List<ShortDto>, incoming: List<ShortDto>): List<ShortDto> {
    if (incoming.isEmpty()) return current
    val known = current.mapTo(HashSet(current.size)) { it.id }
    val fresh = incoming.filter { it.id !in known }
    return if (fresh.isEmpty()) current else current + fresh
}

/** Compact Turkish count formatter used for views, followers, likes, and sound uses. */
fun formatTokCount(count: Long): String {
    val safe = count.coerceAtLeast(0L)
    return when {
        safe < 1_000L -> safe.toString()
        safe < 1_000_000L -> {
            val k = safe / 1_000.0
            if (safe >= 100_000L) "${safe / 1_000L}B"
            else String.format(Locale("tr", "TR"), "%.1fB", k).replace(",0B", "B")
        }
        else -> {
            val m = safe / 1_000_000.0
            String.format(Locale("tr", "TR"), "%.1fM", m).replace(",0M", "M")
        }
    }
}

/**
 * Cover-only 3:4 video tile used in profile, collection, playlist, and history grids.
 * Never plays video.
 */
@Composable
fun TokVideoCoverTile(
    short: ShortDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showPinnedBadge: Boolean = false,
    positionLabel: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .aspectRatio(3f / 4f)
            .background(TokColors.Sheet)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        if (short.coverUrl.isNotBlank()) {
            AsyncImage(
                model = short.coverUrl,
                contentDescription = short.description.take(60),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = TokIcons.Videos,
                    contentDescription = null,
                    tint = TokColors.Muted,
                    modifier = Modifier.size(26.dp),
                )
                if (short.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = short.description.take(36),
                        color = TokColors.Muted,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        // Bottom readability scrim
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(36.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                    ),
                ),
        )

        if (showPinnedBadge && short.pinned) {
            Text(
                text = stringResource(R.string.tok_profile_pinned),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .background(TokColors.Red, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        } else if (!positionLabel.isNullOrBlank()) {
            Text(
                text = positionLabel,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
            )
        }

        if (!short.published) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                    .padding(4.dp),
            ) {
                Icon(
                    imageVector = TokIcons.EyeOff,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TokShadowIcon(
                icon = TokIcons.Play,
                contentDescription = null,
                tint = Color.White,
                size = 13.dp,
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = formatTokCount(short.viewCount),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

/** Dark empty / error state used across Tok screens. */
@Composable
fun TokEmptyMessage(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 28.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            color = TokColors.Muted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onAction,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TokColors.Red,
                    contentColor = Color.White,
                ),
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(actionLabel, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
