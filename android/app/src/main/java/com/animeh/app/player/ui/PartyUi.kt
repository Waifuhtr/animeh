package com.animeh.app.player.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.animeh.app.social.ChatMessage
import com.animeh.app.social.RoomMember
import com.animeh.app.social.RoomReaction
import com.animeh.app.ui.emoji.EmojiButton
import com.animeh.app.ui.emoji.EmojiPickerSheet
import com.animeh.app.ui.emoji.EmojiText
import com.animeh.app.ui.emoji.EmojiTokens
import com.animeh.app.ui.emoji.ReactionGlyph
import com.animeh.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * The watch party, inside the player.
 *
 * The room used to be a screen of its own that you left the episode to open,
 * and coming back to the episode from it was where it went wrong. Now the
 * room lives where the video is: who is here, the chat and the reactions sit
 * under the picture upright, and over it in the theatre.
 */

/** Who is here, how many, and the room's buttons: one row above the chat. */
@Composable
fun PartyHeader(
    members: List<RoomMember>,
    code: String,
    showingEpisodes: Boolean,
    onToggleEpisodes: () -> Unit,
    onReady: () -> Unit,
    onInvite: () -> Unit,
    onShare: () -> Unit,
    onLeave: () -> Unit,
) {
    Surface(color = SurfaceCard) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarStack(members, Modifier.weight(1f, fill = false))

                Spacer(Modifier.width(10.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        "${members.size.coerceAtLeast(1)} kişi izliyor",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Oda kodu: $code",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                    )
                }

                IconButton(onClick = onLeave) {
                    Icon(Icons.AutoMirrored.Filled.ExitToApp, "Odadan çık", tint = StatusError)
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PartyChip(Icons.Filled.Timer, "Hazır mısın?", onReady)
                PartyChip(Icons.Filled.PersonAdd, "Davet et", onInvite)
                PartyChip(Icons.Filled.Share, "Bağlantı", onShare)
                PartyChip(
                    Icons.Filled.PlaylistPlay,
                    if (showingEpisodes) "Sohbet" else "Bölümler",
                    onToggleEpisodes,
                )
            }
        }
    }
}

@Composable
private fun PartyChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = SurfaceOverlay,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, Modifier.size(15.dp), tint = TextSecondary)
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** Up to four faces overlapping, the way a group is usually drawn. */
@Composable
fun AvatarStack(members: List<RoomMember>, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 30.dp) {
    Box(modifier) {
        members.take(4).forEachIndexed { index, member ->
            AsyncImage(
                model = member.avatar,
                contentDescription = member.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .padding(start = (index * (size.value * 0.62f)).dp)
                    .size(size)
                    .clip(CircleShape)
                    .border(2.dp, SurfaceCard, CircleShape)
                    .background(SurfaceOverlay),
            )
        }
    }
}

/**
 * The chat under the picture: messages, the reaction bar and the field.
 */
@Composable
fun PartyChat(
    messages: List<ChatMessage>,
    myUid: String,
    onSend: (String) -> Unit,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    var picker by remember { mutableStateOf<PickerFor?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    Column(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Text(
                        "Henüz mesaj yok. Bir şey yaz ya da aşağıdan tepki gönder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                    )
                }
            }

            items(messages, key = { it.id }) { message ->
                ChatLine(message, mine = message.uid == myUid, compact = compact)
            }
        }

        // One tap away: the six everyone uses, and the rest behind "+".
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            items(EmojiTokens.QUICK) { value ->
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceOverlay)
                        .clickable { onReact(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(value, fontSize = 20.sp)
                }
            }
            item {
                Box(
                    Modifier
                        .height(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(SurfaceOverlay)
                        .clickable { picker = PickerFor.Reaction }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+ Tepki", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EmojiButton(onClick = { picker = PickerFor.Message })
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                placeholder = { Text("Mesaj yaz…") },
                singleLine = true,
                shape = RoundedCornerShape(22.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (draft.isNotBlank()) {
                        onSend(draft)
                        draft = ""
                    }
                }),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
            IconButton(
                onClick = {
                    if (draft.isNotBlank()) {
                        onSend(draft)
                        draft = ""
                    }
                },
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, "Gönder", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }

    when (picker) {
        PickerFor.Message -> EmojiPickerSheet(
            title = "Mesaja emoji ekle",
            onPick = { value ->
                draft = (draft + value).take(500)
                picker = null
            },
            onDismiss = { picker = null },
        )

        PickerFor.Reaction -> EmojiPickerSheet(
            title = "Tepki gönder",
            onPick = { value ->
                onReact(value)
                picker = null
            },
            onDismiss = { picker = null },
        )

        null -> Unit
    }
}

private enum class PickerFor { Message, Reaction }

@Composable
private fun ChatLine(message: ChatMessage, mine: Boolean, compact: Boolean) {
    Row(verticalAlignment = Alignment.Top) {
        AsyncImage(
            model = message.avatar,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(if (compact) 24.dp else 30.dp)
                .clip(CircleShape)
                .background(SurfaceOverlay),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                message.name.ifBlank { "?" },
                style = MaterialTheme.typography.labelMedium,
                color = if (mine) MaterialTheme.colorScheme.primary else TextSecondary,
                fontWeight = FontWeight.SemiBold,
            )
            EmojiText(
                message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
            )
        }
    }
}

/**
 * Reactions floating up over the picture.
 *
 * Each one rises from near the bottom right, drifts a little sideways and
 * fades — long enough to see who felt what, short enough not to cover the
 * episode. A burst is capped so a room spamming hearts cannot bury it.
 */
@Composable
fun ReactionLayer(reactions: Flow<RoomReaction>, modifier: Modifier = Modifier) {
    val active = remember { mutableStateListOf<FloatingReaction>() }

    LaunchedEffect(reactions) {
        reactions.collect { reaction ->
            if (active.size >= MAX_FLOATING) active.removeAt(0)
            active += FloatingReaction(
                key = reaction.id.ifBlank { "${System.nanoTime()}" },
                emoji = reaction.emoji,
                name = reaction.name,
                lane = Random.nextFloat(),
            )
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val height = maxHeight
        val width = maxWidth

        active.toList().forEach { floating ->
            key(floating.key) {
                val progress = remember { Animatable(0f) }

                LaunchedEffect(Unit) {
                    progress.animateTo(1f, tween(2_600, easing = LinearEasing))
                    active.remove(floating)
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = (12 + floating.lane * (width.value * 0.25f)).dp, bottom = 12.dp)
                        .graphicsLayer {
                            translationY = -progress.value * height.toPx() * 0.7f
                            translationX = kotlin.math.sin(progress.value * 6f + floating.lane * 6f) * 18f
                            alpha = (1f - progress.value).coerceIn(0f, 1f) * 1.2f
                            val scale = 0.8f + (progress.value * 0.5f).coerceAtMost(0.4f)
                            scaleX = scale
                            scaleY = scale
                        },
                ) {
                    ReactionGlyph(floating.emoji, 34.dp)
                    if (floating.name.isNotBlank()) {
                        Text(
                            floating.name,
                            fontSize = 9.sp,
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.45f))
                                .padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

private data class FloatingReaction(val key: String, val emoji: String, val name: String, val lane: Float)

private const val MAX_FLOATING = 24

/**
 * The room in the theatre: a count in the corner, the latest lines fading
 * in the bottom left, and the whole chat in a side panel when asked for.
 */
@Composable
fun PartyTheatreOverlay(
    members: List<RoomMember>,
    messages: List<ChatMessage>,
    myUid: String,
    onSend: (String) -> Unit,
    onReact: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var panel by rememberSaveable { mutableStateOf(false) }

    Box(modifier.fillMaxSize()) {
        // Count, tap for the chat.
        Surface(
            onClick = { panel = !panel },
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.55f),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 16.dp, end = 72.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Groups, null, Modifier.size(16.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("${members.size.coerceAtLeast(1)}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(6.dp))
                Text("💬", fontSize = 14.sp)
            }
        }

        if (!panel) {
            RecentLines(messages, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 72.dp))
        } else {
            Surface(
                color = SurfaceBase.copy(alpha = 0.94f),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.42f),
            ) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AvatarStack(members, size = 24.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${members.size.coerceAtLeast(1)} kişi",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { panel = false }) {
                            Icon(Icons.Filled.Close, "Kapat")
                        }
                    }
                    PartyChat(
                        messages = messages,
                        myUid = myUid,
                        onSend = onSend,
                        onReact = onReact,
                        compact = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** The last few lines, each fading out a few seconds after it arrived. */
@Composable
private fun RecentLines(messages: List<ChatMessage>, modifier: Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val arrivedAt = remember { mutableStateMapOf<String, Long>() }

    LaunchedEffect(messages.size) {
        val stamp = System.currentTimeMillis()
        messages.takeLast(3).forEach { if (it.id !in arrivedAt) arrivedAt[it.id] = stamp }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            now = System.currentTimeMillis()
        }
    }

    // Only lines that arrived while this was on screen: opening the theatre
    // should not replay the last hour of chat.
    val visible = messages.takeLast(3).filter { message ->
        val at = arrivedAt[message.id] ?: return@filter false
        now - at < LINE_VISIBLE_MS
    }

    Column(modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        visible.forEach { message ->
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    message.name + ": ",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                EmojiText(
                    message.text,
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private const val LINE_VISIBLE_MS = 7_000L

/**
 * "Hazır mısın?" and its count-down, over the picture.
 */
@Composable
fun ReadyOverlay(
    ready: ReadyUi,
    onAnswer: () -> Unit,
    onStartNow: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), Alignment.Center) {
        val countdown = ready.countdown
        if (countdown != null) {
            Text(
                "$countdown",
                color = Color.White,
                fontSize = 72.sp,
                fontWeight = FontWeight.Black,
            )
            return@Box
        }

        Column(
            Modifier
                .padding(24.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(SurfaceCard)
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (ready.mine) "Herkes hazır mı?" else "${ready.askerName} birlikte başlatmak istiyor",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "${ready.ready} / ${ready.total} hazır",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!ready.answered) {
                    Button(onClick = onAnswer) { Text("Hazırım") }
                }
                if (ready.mine) {
                    Button(onClick = onStartNow) { Text("Şimdi başlat") }
                    OutlinedButton(onClick = onCancel) { Text("Vazgeç") }
                }
                if (!ready.mine && ready.answered) {
                    Text("Diğerleri bekleniyor…", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
