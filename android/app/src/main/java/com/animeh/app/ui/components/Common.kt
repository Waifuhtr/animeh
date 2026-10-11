package com.animeh.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.animeh.app.R
import com.animeh.app.core.AppError
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextSecondary

/**
 * The four states every screen has to handle, in one place.
 *
 * §3 asks for loading, error, empty and offline states throughout. Writing them
 * once here is what keeps them consistent and what makes it obvious when a
 * screen has forgotten one.
 */

/**
 * A shimmering placeholder.
 *
 * Skeletons rather than a spinner: the layout is already known, so showing its
 * shape means the content does not jump into place when it arrives.
 */
@Composable
fun Shimmer(
    modifier: Modifier = Modifier,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(8.dp),
) {
    val transition = rememberInfiniteTransition(label = "shimmer")

    // Held as a State and read in `drawBehind` rather than unwrapped here with
    // `by`. A value read while composing makes every frame of the animation a
    // recomposition; read while drawing, the same animation only repaints. The
    // loading screen puts two dozen of these on at once, so the difference is
    // two dozen recompositions a frame against none.
    val offset = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmer-offset",
    )

    Box(
        modifier
            .clip(shape)
            .drawBehind {
                val travel = offset.value * 600f

                drawRect(
                    Brush.linearGradient(
                        colors = listOf(SurfaceCard, SurfaceOverlay, SurfaceCard),
                        start = androidx.compose.ui.geometry.Offset(travel - 300f, 0f),
                        end = androidx.compose.ui.geometry.Offset(travel, 300f),
                    )
                )
            }
    )
}

@Composable
fun ErrorState(
    error: AppError,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    StateMessage(
        icon = if (error is AppError.Network) Icons.Outlined.CloudOff else Icons.Outlined.ErrorOutline,
        title = stringResource(error.messageRes),
        // Only when retrying could actually work: a retry button on a 403 is a
        // button that does nothing.
        actionLabel = if (onRetry != null && error.isRetryable) stringResource(R.string.retry) else null,
        onAction = onRetry,
        modifier = modifier,
    )
}

@Composable
fun EmptyState(
    message: String,
    icon: ImageVector = Icons.Outlined.Inbox,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    StateMessage(icon, message, actionLabel, onAction, modifier)
}

@Composable
private fun StateMessage(
    icon: ImageVector,
    title: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = TextMuted, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/**
 * A bar saying the content on screen came from the cache.
 *
 * Shown rather than hidden: presenting week-old data as if it were live is how
 * a user ends up trusting a stale episode list.
 */
@Composable
fun OfflineBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceOverlay,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.CloudOff, null, tint = TextSecondary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.error_offline_cached),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

/** A section heading with an optional "see all". */
@Composable
fun SectionHeader(
    title: String,
    onSeeAll: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f),
        )
        if (onSeeAll != null) {
            TextButton(onClick = onSeeAll) { Text(stringResource(R.string.all)) }
        }
    }
}

/** A thin progress line across the bottom of a card. */
@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    if (fraction <= 0f) return

    Box(
        modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(Color.Black.copy(alpha = 0.5f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

/**
 * A watch total someone can read at a glance.
 *
 * Hours and minutes together once past an hour: "37s" hides whether that is
 * nearly 38 hours or barely 37, and this number is the one people compare.
 *
 * Shared by the profile and the public profile rather than written twice. The
 * public one used to divide by 3600 and print the hours, so a first evening's
 * watching — or any amount under an hour — showed as "0s", which reads as
 * "this is not recorded" rather than "this is small".
 */
fun formatWatched(seconds: Long): String {
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60

    return when {
        hours > 0 && minutes > 0 -> "${hours}s ${minutes}dk"
        hours > 0 -> "${hours}s"
        minutes > 0 -> "${minutes}dk"
        // Under a minute is still something watched, and a fresh account
        // testing one episode should see it move.
        else -> "${seconds}sn"
    }
}

/**
 * A list of people or rooms while it loads: a round picture and two lines,
 * the shape most of the app's lists have, in place of a spinner in the
 * middle of an empty page.
 */
@Composable
fun ListSkeleton(rows: Int = 8, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        repeat(rows) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Shimmer(Modifier.size(44.dp), androidx.compose.foundation.shape.CircleShape)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Shimmer(Modifier.fillMaxWidth(0.55f).height(14.dp))
                    Spacer(Modifier.height(8.dp))
                    Shimmer(Modifier.fillMaxWidth(0.35f).height(10.dp))
                }
            }
        }
    }
}
