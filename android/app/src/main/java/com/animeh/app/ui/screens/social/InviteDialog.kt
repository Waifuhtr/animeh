package com.animeh.app.ui.screens.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.animeh.app.data.remote.dto.UserDto
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.AccentPrimary
import com.animeh.app.ui.theme.TextMuted

/**
 * Pick friends to invite to the watch party.
 *
 * Drawn after the concept the owner sent: a glowing card, two figures in a
 * moonlit circle over it, one rounded row per friend with a big tick box, and
 * a gradient "Davet gönder" pill beside a quiet "Vazgeç".
 *
 * Only friends are listed: the server refuses anyone else.
 */
@Composable
internal fun InviteSheet(
    friends: List<UserDto>,
    onDismiss: () -> Unit,
    onInvite: (List<Long>) -> Unit,
) {
    val selected = remember { mutableStateListOf<Long>() }

    Dialog(onDismissRequest = onDismiss) {
        Box(Modifier.fillMaxWidth().padding(top = 44.dp)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .shadow(28.dp, CardShape, ambientColor = AccentPrimary, spotColor = AccentPrimary)
                    .clip(CardShape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF231B3F), Color(0xFF17122A))))
                    .border(1.dp, Brush.verticalGradient(listOf(AccentBright.copy(alpha = 0.55f), AccentPrimary.copy(alpha = 0.15f))), CardShape)
                    .padding(start = 20.dp, end = 20.dp, top = 64.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Arkadaş davet et",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFEDE7FF),
                )

                Spacer(Modifier.height(18.dp))

                if (friends.isEmpty()) {
                    Text(
                        "Henüz arkadaşın yok. Profil → Arkadaşlar'dan ekleyebilir ya da odanın bağlantısını paylaşabilirsin.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        Modifier.heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(friends, key = { it.id }) { friend ->
                            FriendRow(
                                friend = friend,
                                checked = friend.id in selected,
                                onToggle = {
                                    if (friend.id in selected) selected.remove(friend.id) else selected.add(friend.id)
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, AccentBright.copy(alpha = 0.45f), Color.Transparent))),
                )
                Spacer(Modifier.height(16.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(0.8f)) {
                        Text("Vazgeç", color = AccentBright, style = MaterialTheme.typography.titleMedium)
                    }

                    val enabled = selected.isNotEmpty()
                    Box(
                        Modifier
                            .weight(1.4f)
                            .height(54.dp)
                            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
                            .shadow(if (enabled) 14.dp else 0.dp, PillShape, ambientColor = AccentPrimary, spotColor = AccentPrimary)
                            .clip(PillShape)
                            .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7), Color(0xFFC084FC))))
                            .clickable(enabled = enabled) { onInvite(selected.toList()) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Filled.Send, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (selected.size > 1) "Davet gönder (${selected.size})" else "Davet gönder",
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            Emblem(Modifier.align(Alignment.TopCenter).offset(y = (-44).dp))
        }
    }
}

/** Two figures facing each other in a glowing circle, with light lines either side. */
@Composable
private fun Emblem(modifier: Modifier) {
    Box(modifier.width(300.dp).height(104.dp), contentAlignment = Alignment.Center) {
        // The lines run out from the circle along the card's top edge.
        Canvas(Modifier.fillMaxSize()) {
            val y = size.height * 0.80f
            val line = Brush.horizontalGradient(listOf(Color.Transparent, AccentBright, Color.Transparent))
            drawLine(line, Offset(0f, y), Offset(size.width * 0.34f, y), strokeWidth = 2.dp.toPx())
            drawLine(line, Offset(size.width * 0.66f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
            drawLine(line, Offset(size.width * 0.06f, y + 7.dp.toPx()), Offset(size.width * 0.30f, y + 7.dp.toPx()), strokeWidth = 1.dp.toPx())
            drawLine(line, Offset(size.width * 0.70f, y + 7.dp.toPx()), Offset(size.width * 0.94f, y + 7.dp.toPx()), strokeWidth = 1.dp.toPx())
        }

        // A moonlit circle with two busts against it, facing each other.
        Canvas(Modifier.size(108.dp)) {
            val r = size.minDimension / 2f
            val c = Offset(size.width / 2f, size.height / 2f)

            drawCircle(
                Brush.radialGradient(
                    0f to Color(0xFFF3E8FF),
                    0.35f to Color(0xFFC084FC),
                    0.75f to Color(0xFF6D28D9),
                    1f to Color(0xFF2A1652),
                    center = Offset(c.x, c.y - r * 0.25f),
                    radius = r * 1.1f,
                ),
                radius = r,
                center = c,
            )

            val clip = androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
            clipPath(clip) {
                bust(Offset(c.x - r * 0.30f, c.y + r * 0.18f), r * 0.27f, ponytail = true)
                bust(Offset(c.x + r * 0.30f, c.y + r * 0.16f), r * 0.29f, ponytail = false)
            }

            drawCircle(AccentBright.copy(alpha = 0.8f), radius = r - 1.dp.toPx(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }

        // Sparkles.
        Text("✦", color = Color(0xFFF5E1FF), fontSize = 16.sp, modifier = Modifier.align(Alignment.TopEnd).offset(x = (-86).dp, y = 14.dp))
        Text("✦", color = AccentBright, fontSize = 10.sp, modifier = Modifier.align(Alignment.TopStart).offset(x = 92.dp, y = 30.dp))
        Text("✧", color = Color(0xFFF5E1FF), fontSize = 12.sp, modifier = Modifier.align(Alignment.TopEnd).offset(x = (-70).dp, y = 46.dp))
    }
}

/**
 * One figure from the shoulders up: a head, a neck, shoulders — dark, with
 * a thin rim of light so it reads against the bright circle.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.bust(head: Offset, headRadius: Float, ponytail: Boolean) {
    val dark = Color(0xFF150B29)
    val rim = Color(0xFFE9D5FF).copy(alpha = 0.55f)

    val body = androidx.compose.ui.graphics.Path().apply {
        if (ponytail) {
            addOval(androidx.compose.ui.geometry.Rect(Offset(head.x - headRadius * 1.25f, head.y - headRadius * 0.2f), headRadius * 0.55f))
        }
        addOval(androidx.compose.ui.geometry.Rect(head, headRadius))
        val neckTop = head.y + headRadius * 0.8f
        addRect(androidx.compose.ui.geometry.Rect(head.x - headRadius * 0.35f, neckTop, head.x + headRadius * 0.35f, neckTop + headRadius * 0.7f))
        val shouldersTop = neckTop + headRadius * 0.55f
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                left = head.x - headRadius * 1.9f,
                top = shouldersTop,
                right = head.x + headRadius * 1.9f,
                bottom = shouldersTop + headRadius * 3f,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(headRadius * 1.3f),
            )
        )
    }

    drawPath(body, rim, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
    drawPath(body, dark)
}

@Composable
private fun FriendRow(friend: UserDto, checked: Boolean, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF2A2245).copy(alpha = if (checked) 0.95f else 0.6f),
        border = BorderStroke(1.dp, if (checked) AccentBright.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.08f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = friend.avatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF3B2F5E))
                    .border(1.dp, AccentBright.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
            )

            Spacer(Modifier.width(16.dp))

            Text(
                friend.displayName.ifBlank { friend.username },
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFFF1ECFF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (checked) Brush.linearGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7))) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                    .border(2.dp, if (checked) AccentBright else AccentBright.copy(alpha = 0.55f), RoundedCornerShape(9.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (checked) Icon(Icons.Filled.Check, "Seçildi", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private val CardShape = RoundedCornerShape(30.dp)
private val PillShape = RoundedCornerShape(50)
