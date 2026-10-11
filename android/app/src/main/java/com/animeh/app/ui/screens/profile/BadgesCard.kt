package com.animeh.app.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.animeh.app.domain.Badge
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted

/**
 * The badges, earned ones first; the rest dimmed with how far along they are.
 */
@Composable
fun BadgesCard(badges: List<Badge>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf<Badge?>(null) }
    val sorted = remember(badges) { badges.sortedWith(compareByDescending<Badge> { it.earned }.thenByDescending { it.fraction }) }
    val earned = badges.count { it.earned }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceCard).padding(vertical = 12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Rozetler", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("$earned / ${badges.size}", style = MaterialTheme.typography.labelMedium, color = TextMuted)
        }

        Spacer(Modifier.height(10.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(sorted, key = { it.id }) { badge ->
                Column(
                    Modifier
                        .width(72.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { open = badge }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(if (badge.earned) MaterialTheme.colorScheme.primaryContainer else SurfaceOverlay)
                            .alpha(if (badge.earned) 1f else 0.45f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(badge.emoji, fontSize = 24.sp)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        badge.title,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        color = if (badge.earned) MaterialTheme.colorScheme.onSurface else TextMuted,
                    )
                    if (!badge.earned) {
                        LinearProgressIndicator(
                            progress = { badge.fraction },
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        )
                    }
                }
            }
        }
    }

    open?.let { badge ->
        AlertDialog(
            onDismissRequest = { open = null },
            icon = { Text(badge.emoji, fontSize = 36.sp) },
            title = { Text(badge.title) },
            text = {
                Text(
                    badge.description + "\n\n" +
                        if (badge.earned) "Kazandın!" else "İlerleme: ${badge.current} / ${badge.target}",
                )
            },
            confirmButton = { TextButton(onClick = { open = null }) { Text("Tamam") } },
        )
    }
}
