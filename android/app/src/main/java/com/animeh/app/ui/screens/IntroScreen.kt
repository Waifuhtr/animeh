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
import androidx.compose.material3.HorizontalDivider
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
import com.animeh.app.ui.components.AnimehWordmark
import com.animeh.app.ui.theme.*

/**
 * What the app is, said once, on the very first launch.
 *
 * One page rather than a carousel: there are three things here and they fit
 * on one screen, and every extra swipe before the app is one more chance to
 * close it. Each shelf's name is written in its own colour, the same one its
 * covers, tabs and buttons carry everywhere after this — so this page also
 * quietly teaches the colours.
 *
 * A list, not three cards: the earlier version boxed each shelf in a card
 * with an icon in a tinted tile, under a gradient wordmark on a gradient
 * ground — the stock first-run screen. Type and hairlines do the same job.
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
            .background(SurfaceBase)
            .systemBarsPadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            AnimehWordmark(height = 26.dp)

            Spacer(Modifier.weight(1f))

            Text(
                "Anime izle,\nmanga ve roman oku.",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Hepsi tek yerde, kaldığın yerden.",
                style = MaterialTheme.typography.bodyLarge,
                color = TextSecondary,
            )

            Spacer(Modifier.height(32.dp))

            IntroRow(
                kind = KIND_ANIME,
                title = "Anime",
                body = "Bölümleri izle, kaldığın yerden devam et, arkadaşlarınla birlikte izle.",
            )
            IntroRow(
                kind = KIND_MANGA,
                title = "Manga",
                body = "Uzun şerit sayfalarla manga ve manhwa oku.",
            )
            IntroRow(
                kind = KIND_NOVEL,
                title = "Roman",
                body = "Yazı boyutunu, yazı tipini ve sayfa rengini kendine göre ayarla.",
                last = true,
            )

            Spacer(Modifier.height(32.dp))

            Button(
                onClick = onStart,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text("Başla", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun IntroRow(kind: String, title: String, body: String, last: Boolean = false) {
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = DividerSubtle)
        Row(Modifier.padding(vertical = 14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = kindAccent(kind),
                modifier = Modifier.width(88.dp),
            )
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier.weight(1f),
            )
        }
        if (last) HorizontalDivider(color = DividerSubtle)
    }
}
