package com.animeh.app.ui.achievement

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.animeh.app.R
import com.animeh.app.domain.AchievementCenter
import com.animeh.app.domain.Badge
import com.animeh.app.ui.components.animatedImageLoader

/**
 * The achievement card: the animated crystal frame, with the badge written
 * into the places the artwork leaves for it.
 *
 * The frame is one picture (`res/raw/achievement_frame.webp`, 720×609); the
 * text sits in boxes measured off it as fractions of its width and height,
 * so the card scales to any screen and the words stay inside the border:
 *
 * - top left, beside the emblem: the badge's own emoji and "BAŞARIM AÇILDI";
 * - top right: how many badges the account has;
 * - under the divider: the badge's name and what it was for;
 * - in the button: the action.
 */
@Composable
fun AchievementCard(
    badge: Badge,
    earned: Int,
    total: Int,
    button: String,
    onButton: () -> Unit,
    modifier: Modifier = Modifier,
    unlocked: Boolean = true,
) {
    val context = LocalContext.current
    val frame = remember { Uri.parse("android.resource://${context.packageName}/${R.raw.achievement_frame}") }

    BoxWithConstraints(modifier.widthIn(max = 460.dp).fillMaxWidth().aspectRatio(FRAME_W / FRAME_H)) {
        val w = maxWidth
        val h = maxHeight
        // Text grows with the card: the frame is a picture, and words that
        // stay one size while it scales end up lost in it or spilling over.
        val unit = w.value / 360f

        AsyncImage(
            model = frame,
            contentDescription = null,
            imageLoader = animatedImageLoader(context),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )

        // Top left, beside the emblem.
        Row(
            Modifier.place(w, h, 0.12f, 0.36f, 0.27f, 0.11f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(badge.emoji, fontSize = (26 * unit).sp, modifier = Modifier.graphicsLayer { alpha = if (unlocked) 1f else 0.45f })
            Spacer(Modifier.width((6 * unit).dp))
            Text(
                if (unlocked) "BAŞARIM\nAÇILDI" else "BAŞARIM",
                color = Gold,
                fontSize = (10 * unit).sp,
                lineHeight = (12 * unit).sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (1.2 * unit).sp,
            )
        }

        // Top right: where the collection stands.
        Box(Modifier.place(w, h, 0.62f, 0.36f, 0.26f, 0.11f), contentAlignment = Alignment.CenterEnd) {
            Text(
                "$earned / $total",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = (13 * unit).sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        // Under the divider: the name and what it was for.
        Column(
            Modifier.place(w, h, 0.12f, 0.515f, 0.77f, 0.19f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                badge.title,
                color = Color.White,
                fontSize = (21 * unit).sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height((4 * unit).dp))
            Text(
                if (unlocked) badge.description else "${badge.description} (${badge.current} / ${badge.target})",
                color = Color(0xFFD8CCF5),
                fontSize = (12.5f * unit).sp,
                lineHeight = (16 * unit).sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // The button the artwork already draws; this is its label and its tap.
        Box(
            Modifier
                .place(w, h, 0.58f, 0.717f, 0.293f, 0.085f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onButton,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(button, color = Color.White, fontSize = (15 * unit).sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** A box at a fraction of the card: left, top, width, height. */
private fun Modifier.place(w: Dp, h: Dp, x: Float, y: Float, width: Float, height: Float): Modifier =
    this.offset(x = w * x, y = h * y).size(w * width, h * height)

/**
 * The card over everything, for a badge just earned: it springs in, the
 * frame shimmers, and the button closes it.
 */
@Composable
fun AchievementOverlay(
    badge: Badge,
    earned: Int,
    total: Int,
    onDismiss: () -> Unit,
    unlocked: Boolean = true,
) {
    val scale = remember { Animatable(0.6f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(badge.id) {
        alpha.animateTo(1f, tween(220))
    }
    LaunchedEffect(badge.id) {
        scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f * alpha.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            AchievementCard(
                badge = badge,
                earned = earned,
                total = total,
                button = if (unlocked) "Harika!" else "Tamam",
                onButton = onDismiss,
                unlocked = unlocked,
                modifier = Modifier
                    .padding(16.dp)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha.value
                    },
            )
        }
    }
}

/** Shows the next waiting card, if any. Put once at the top of an activity. */
@Composable
fun AchievementHost(center: AchievementCenter) {
    val pending by center.pending.collectAsState()
    val next = pending.firstOrNull() ?: return

    key(next.badge.id) {
        AchievementOverlay(
            badge = next.badge,
            earned = next.earned,
            total = next.total,
            onDismiss = center::dismiss,
        )
    }
}

private const val FRAME_W = 720f
private const val FRAME_H = 609f
private val Gold = Color(0xFFF3D9A4)
