package com.animeh.app.ui.screens.social

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.animeh.app.data.remote.dto.UserDto
import com.animeh.app.ui.theme.DividerSubtle
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted
import com.animeh.app.ui.theme.TextPrimary
import com.animeh.app.ui.theme.TextSecondary

/**
 * Pick friends to invite to the watch party.
 *
 * A plain Material dialog: title, one line saying what happens, a list of
 * friends with a check box each, and the two buttons. The first version had a
 * glowing card, an emblem of two figures in a moonlit circle, sparkles and
 * gradient pills; it was the most decorated surface in the app for one of the
 * simplest choices in it.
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
        Surface(shape = RoundedCornerShape(20.dp), color = SurfaceCard) {
            Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp)) {
                Column(Modifier.padding(horizontal = 24.dp)) {
                    Text(
                        "Arkadaş davet et",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (friends.isEmpty()) {
                            "Henüz arkadaşın yok. Profil → Arkadaşlar'dan ekleyebilir ya da odanın bağlantısını paylaşabilirsin."
                        } else {
                            "Seçtiklerine odaya katılma daveti gider."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }

                if (friends.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = DividerSubtle)

                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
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

                    HorizontalDivider(color = DividerSubtle)
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("Vazgeç", color = TextSecondary)
                    }

                    if (friends.isNotEmpty()) {
                        Button(
                            onClick = { onInvite(selected.toList()) },
                            enabled = selected.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                if (selected.size > 1) "Davet gönder (${selected.size})" else "Davet gönder",
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRow(friend: UserDto, checked: Boolean, onToggle: () -> Unit) {
    Surface(
        onClick = onToggle,
        color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else SurfaceCard,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 24.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = friend.avatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(SurfaceOverlay),
            )

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    friend.displayName.ifBlank { friend.username },
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (friend.displayName.isNotBlank() && friend.username.isNotBlank()) {
                    Text(
                        "@${friend.username}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    uncheckedColor = TextMuted,
                ),
            )
        }
    }
}
