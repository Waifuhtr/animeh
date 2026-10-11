package com.animeh.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.domain.KIND_ANIME
import com.animeh.app.domain.KIND_MANGA
import com.animeh.app.domain.KIND_NOVEL
import com.animeh.app.ui.theme.*

/**
 * What the app is, said once, on the very first launch.
 *
 * One page rather than a carousel: there are three things here and they fit
 * on one screen, and every extra swipe before the app is one more chance to
 * close it. Each shelf is shown in its own colour, the same one its covers,
 * tabs and buttons carry everywhere after this — so this page also quietly
 * teaches the colours.
 */
@Composable
fun IntroOverlay(onStart: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            // The app is live underneath; a tap here must not open the card
            // behind it.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .background(
                Brush.verticalGradient(
                    0f to AccentContainer,
                    0.45f to SurfaceBase,
                    1f to SurfaceBase,
                )
            )
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.weight(0.8f))

            Text(
                "Animeh",
                style = TextStyle(
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    brush = Brush.horizontalGradient(listOf(AccentBright, Color.White, AccentPrimary)),
                ),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Anime izle, manga ve roman oku.\nHepsi tek yerde.",
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary,
            )

            Spacer(Modifier.height(36.dp))

            IntroRow(
                kind = KIND_ANIME,
                icon = Icons.Filled.PlayArrow,
                title = "Anime",
                body = "Bölümleri izle, kaldığın yerden devam et, arkadaşlarınla birlikte izle.",
            )
            Spacer(Modifier.height(14.dp))
            IntroRow(
                kind = KIND_MANGA,
                icon = Icons.AutoMirrored.Filled.MenuBook,
                title = "Manga",
                body = "Uzun şerit sayfalarla manga ve manhwa oku.",
            )
            Spacer(Modifier.height(14.dp))
            IntroRow(
                kind = KIND_NOVEL,
                icon = Icons.Filled.AutoStories,
                title = "Roman",
                body = "Yazı boyutunu, yazı tipini ve sayfa rengini kendine göre ayarla.",
            )

            Spacer(Modifier.weight(1f))

            Button(
                onClick = onStart,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text("Başla", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun IntroRow(kind: String, icon: ImageVector, title: String, body: String) {
    val accent = kindAccent(kind)

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = accent.copy(alpha = 0.18f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.padding(12.dp))
            }

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Start,
                )
            }
        }
    }
}
