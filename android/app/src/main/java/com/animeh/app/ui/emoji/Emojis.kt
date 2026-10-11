package com.animeh.app.ui.emoji

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import com.animeh.app.data.remote.dto.EmojiDto
import com.animeh.app.ui.components.animatedImageLoader
import com.animeh.app.ui.theme.SurfaceCard
import com.animeh.app.ui.theme.SurfaceOverlay
import com.animeh.app.ui.theme.TextMuted

/**
 * The custom emojis, for any composable that draws or picks one.
 *
 * Provided once at the top of each activity from [com.animeh.app.data.repository.EmojiRepository],
 * so a review card or a chat line does not need a view model to know them.
 */
val LocalEmojis = staticCompositionLocalOf<List<EmojiDto>> { emptyList() }

/** One custom emoji as a picture; animated ones play. */
@Composable
fun EmojiImage(emoji: EmojiDto, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AsyncImage(
        model = emoji.url,
        contentDescription = ":${emoji.name}:",
        imageLoader = if (emoji.animated) animatedImageLoader(context) else context.imageLoader,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/**
 * A reaction, whichever kind it is: a standard emoji as text, a custom one
 * as its picture. Unknown custom names fall back to the text.
 */
@Composable
fun ReactionGlyph(value: String, size: Dp, modifier: Modifier = Modifier) {
    val emojis = LocalEmojis.current
    val custom = EmojiTokens.customName(value)?.let { name -> emojis.firstOrNull { it.name == name } }

    if (custom != null) {
        EmojiImage(custom, size, modifier)
    } else {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(value, fontSize = (size.value * 0.8f).sp, maxLines = 1)
        }
    }
}

/**
 * Text with custom emojis drawn in place of their `:name:`.
 *
 * Everything else about it is an ordinary [Text]: style, colour, line limit.
 * A message made of nothing but emojis draws them larger, the way chat apps
 * do.
 */
@Composable
fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    val emojis = LocalEmojis.current
    val byName = remember(emojis) { emojis.associateBy { it.name } }
    val parts = remember(text, byName) { EmojiTokens.split(text) { it in byName } }

    if (parts.none { it is EmojiTokens.Part.Emoji }) {
        Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = overflow)
        return
    }

    val onlyEmojis = parts.all { it is EmojiTokens.Part.Emoji || (it is EmojiTokens.Part.Text && it.value.isBlank()) }
    val emojiSize: TextUnit = if (onlyEmojis) 2.2.em else 1.35.em

    val annotated: AnnotatedString = remember(parts) {
        buildAnnotatedString {
            parts.forEach { part ->
                when (part) {
                    is EmojiTokens.Part.Text -> append(part.value)
                    is EmojiTokens.Part.Emoji -> appendInlineContent("emoji:${part.name}", ":${part.name}:")
                }
            }
        }
    }

    val inline = remember(parts, byName, emojiSize) {
        parts.filterIsInstance<EmojiTokens.Part.Emoji>().map { it.name }.distinct().associate { name ->
            "emoji:$name" to InlineTextContent(
                Placeholder(emojiSize, emojiSize, PlaceholderVerticalAlign.TextCenter),
            ) {
                byName[name]?.let { emoji ->
                    val context = LocalContext.current
                    AsyncImage(
                        model = emoji.url,
                        contentDescription = ":$name:",
                        imageLoader = if (emoji.animated) animatedImageLoader(context) else context.imageLoader,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    Text(
        annotated,
        modifier,
        color = color,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
        inlineContent = inline,
    )
}

/**
 * The picker: the site's own emojis first, then the everyday ones.
 *
 * [onPick] receives what to insert or send: `:name:` for a custom emoji, the
 * character itself for a standard one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmojiPickerSheet(onPick: (String) -> Unit, onDismiss: () -> Unit, title: String = "Emoji") {
    val emojis = LocalEmojis.current
    var tab by remember { mutableIntStateOf(if (emojis.isEmpty()) 1 else 0) }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceCard) {
        Column(Modifier.fillMaxWidth().heightIn(min = 280.dp, max = 460.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 20.dp),
            )

            TabRow(
                selectedTabIndex = tab,
                containerColor = Color.Transparent,
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Animeh") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Standart") })
            }

            if (tab == 0) {
                if (emojis.isEmpty()) {
                    Text(
                        "Henüz özel emoji yok. Yöneticiler Yönetim → Emojiler'den ekleyebilir.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMuted,
                        modifier = Modifier.padding(24.dp),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(56.dp),
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        items(emojis, key = { it.id }) { emoji ->
                            Column(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPick(":${emoji.name}:") }
                                    .padding(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                EmojiImage(emoji, 36.dp)
                                Text(
                                    emoji.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(48.dp),
                    contentPadding = PaddingValues(12.dp),
                ) {
                    items(EmojiTokens.STANDARD) { value ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onPick(value) }
                                .padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(value, fontSize = 26.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A small round button that opens the picker, for beside a text field. */
@Composable
fun EmojiButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(SurfaceOverlay)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text("😊", fontSize = 20.sp)
    }
}
