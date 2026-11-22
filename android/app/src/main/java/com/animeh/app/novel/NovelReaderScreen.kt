package com.animeh.app.novel

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.animeh.app.core.UiState
import com.animeh.app.ui.components.ErrorState
import com.animeh.app.ui.theme.AccentBright
import com.animeh.app.ui.theme.AccentPrimary

/**
 * The novel reader.
 *
 * Text in one long column, the way an e-reader app scrolls, drawn natively
 * from [NovelMarkup] blocks — so the size, the spacing, the typeface and the
 * page colour are the reader's to choose, and a picture in the chapter sits
 * where the author put it.
 *
 * A tap shows and hides the bars; the bars carry the chapter, the progress,
 * the previous and next chapter, and the "Aa" sheet for how the page looks.
 * Progress is reported from the furthest point reached; see
 * [NovelReaderViewModel].
 */
@Composable
fun NovelReaderScreen(
    chapterId: Long,
    onBack: () -> Unit,
    onChapter: (Long) -> Unit,
    viewModel: NovelReaderViewModel = hiltViewModel(),
) {
    LaunchedEffect(chapterId) { viewModel.open(chapterId) }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val fraction by viewModel.fraction.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(chapterId) {
        onDispose { viewModel.flush() }
    }

    BackHandler {
        viewModel.flush()
        onBack()
    }

    NovelReaderContent(
        state = state,
        fraction = fraction,
        settings = settings,
        chromeVisible = chromeVisible,
        onToggleChrome = { chromeVisible = !chromeVisible },
        onRetry = { viewModel.open(chapterId) },
        onScroll = viewModel::onScroll,
        onReachedEnd = viewModel::onReachedEnd,
        onBack = {
            viewModel.flush()
            onBack()
        },
        onFavourite = viewModel::toggleFavourite,
        onSettings = { showSettings = true },
        onChapter = onChapter,
    )

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            SettingsSheet(settings = settings, onChange = viewModel::updateSettings)
        }
    }
}

/**
 * What the reader draws for a given state — separate from the view model so
 * every state can be drawn in a test.
 */
@Composable
internal fun NovelReaderContent(
    state: UiState<NovelReaderState>,
    fraction: Float,
    settings: NovelReaderSettings,
    chromeVisible: Boolean,
    onToggleChrome: () -> Unit,
    onRetry: () -> Unit,
    onScroll: (Int, Float) -> Unit,
    onReachedEnd: () -> Unit,
    onBack: () -> Unit,
    onFavourite: () -> Unit,
    onSettings: () -> Unit,
    onChapter: (Long) -> Unit,
) {
    Box(Modifier.fillMaxSize().background(settings.theme.background)) {
        when (state) {
            is UiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }

            is UiState.Error -> ErrorState(state.error, onRetry = onRetry)

            is UiState.Empty -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text("Bu bölümün metni henüz eklenmemiş.", color = settings.theme.muted)
            }

            is UiState.Success -> {
                val data = state.data

                ChapterText(
                    state = data,
                    settings = settings,
                    onScroll = onScroll,
                    onReachedEnd = onReachedEnd,
                    onToggleChrome = onToggleChrome,
                    onNext = { data.next?.let { onChapter(it.id) } },
                )

                AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn() + slideInVertically { -it },
                    exit = fadeOut() + slideOutVertically { -it },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    TopBar(
                        title = data.work?.displayTitle.orEmpty(),
                        subtitle = data.chapter?.label.orEmpty(),
                        favourite = data.work?.isFavorite == true,
                        settings = settings,
                        onBack = onBack,
                        onFavourite = onFavourite,
                        onSettings = onSettings,
                    )
                }

                AnimatedVisibility(
                    visible = chromeVisible,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    BottomBar(
                        fraction = fraction,
                        minutesLeft = data.chapter?.durationSeconds?.let { ((1f - fraction) * it / 60f).toInt() } ?: 0,
                        settings = settings,
                        hasPrevious = data.previous != null,
                        hasNext = data.next != null,
                        onPrevious = { data.previous?.let { onChapter(it.id) } },
                        onNext = { data.next?.let { onChapter(it.id) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterText(
    state: NovelReaderState,
    settings: NovelReaderSettings,
    onScroll: (Int, Float) -> Unit,
    onReachedEnd: () -> Unit,
    onToggleChrome: () -> Unit,
    onNext: () -> Unit,
) {
    val listState = rememberLazyListState()

    LaunchedEffect(state.chapter?.id) {
        if (state.resumeIndex > 0) listState.scrollToItem(state.resumeIndex + 1)
    }

    // Read from the list's own state in a snapshot flow, so scrolling does not
    // recompose the text on every frame.
    LaunchedEffect(listState, state.blocks.size) {
        snapshotFlow {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull()
            val within = first?.let { item ->
                if (item.size > 0) (-item.offset).toFloat() / item.size else 0f
            } ?: 0f
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            Triple(listState.firstVisibleItemIndex, within, lastVisible >= info.totalItemsCount - 1)
        }.collect { (index, within, atEnd) ->
            // Item 0 is the chapter header; the blocks start at 1.
            onScroll((index - 1).coerceAtLeast(0), if (index == 0) 0f else within)
            if (atEnd && state.blocks.isNotEmpty()) onReachedEnd()
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 96.dp, bottom = 140.dp),
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = { onToggleChrome() }) },
    ) {
        item(contentType = "header") {
            ChapterHeader(state, settings)
        }

        itemsIndexed(state.blocks, contentType = { _, block -> block::class.simpleName }) { _, block ->
            NovelBlock(block = block, settings = settings, images = state.images)
        }

        item(contentType = "end") {
            ChapterEnd(state, settings, onNext)
        }
    }
}

@Composable
private fun ChapterHeader(state: NovelReaderState, settings: NovelReaderSettings) {
    val chapter = state.chapter ?: return

    Column(Modifier.fillMaxWidth().padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "BÖLÜM ${chapter.displayNumber}",
            style = MaterialTheme.typography.labelLarge,
            // A fixed value. The app's type scale leaves letter spacing
            // unspecified, and multiplying an unspecified unit throws — that
            // was the crash on opening any novel chapter.
            letterSpacing = 3.sp,
            color = MaterialTheme.colorScheme.primary,
        )

        if (chapter.title.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                chapter.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = if (settings.serif) FontFamily.Serif else FontFamily.SansSerif,
                ),
                fontWeight = FontWeight.SemiBold,
                color = settings.theme.text,
                textAlign = TextAlign.Center,
            )
        }

        if (chapter.durationSeconds > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Yaklaşık ${chapter.readingMinutes} dakikalık okuma",
                style = MaterialTheme.typography.labelMedium,
                color = settings.theme.muted,
            )
        }

        Spacer(Modifier.height(16.dp))
        Box(Modifier.width(48.dp).height(2.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)))
    }
}

@Composable
private fun ChapterEnd(state: NovelReaderState, settings: NovelReaderSettings, onNext: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("⁂", color = settings.theme.muted, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(12.dp))
        Text(
            if (state.next != null) "Bölüm bitti" else "Şimdilik son bölüm",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = settings.theme.text,
        )

        state.next?.let { next ->
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onNext,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            ) {
                Text("Sonraki: ${next.label}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TopBar(
    title: String,
    subtitle: String,
    favourite: Boolean,
    settings: NovelReaderSettings,
    onBack: () -> Unit,
    onFavourite: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(settings.theme.background.copy(alpha = 0.96f))
            .statusBarsPadding()
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", tint = settings.theme.text)
        }

        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = settings.theme.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = settings.theme.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(onClick = onSettings) {
            Icon(Icons.Filled.FormatSize, "Görünüm", tint = settings.theme.text)
        }

        IconButton(onClick = onFavourite) {
            Icon(
                if (favourite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                "Favori",
                tint = if (favourite) MaterialTheme.colorScheme.primary else settings.theme.text,
            )
        }
    }
}

@Composable
private fun BottomBar(
    fraction: Float,
    minutesLeft: Int,
    settings: NovelReaderSettings,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(settings.theme.background.copy(alpha = 0.96f))
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = settings.theme.muted.copy(alpha = 0.25f),
        )

        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            ChapterButton("Önceki", hasPrevious, onPrevious, leading = true, settings = settings)

            Text(
                buildString {
                    append("%").append((fraction * 100).toInt())
                    if (minutesLeft > 0 && fraction < 1f) append(" · ").append(minutesLeft).append(" dk kaldı")
                },
                style = MaterialTheme.typography.labelMedium,
                color = settings.theme.text,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )

            ChapterButton("Sonraki", hasNext, onNext, leading = false, settings = settings)
        }
    }
}

@Composable
private fun ChapterButton(label: String, enabled: Boolean, onClick: () -> Unit, leading: Boolean, settings: NovelReaderSettings) {
    val tint = if (enabled) settings.theme.text else settings.theme.muted.copy(alpha = 0.4f)

    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading) {
            Icon(Icons.Filled.SkipPrevious, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
        if (!leading) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Filled.SkipNext, null, tint = tint, modifier = Modifier.size(18.dp))
        }
    }
}

/** The "Aa" sheet: size, spacing, typeface, alignment and page colour. */
@Composable
internal fun SettingsSheet(settings: NovelReaderSettings, onChange: ((NovelReaderSettings) -> NovelReaderSettings) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Text("Görünüm", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

        Spacer(Modifier.height(16.dp))
        Text("Yazı boyutu: ${settings.fontSize}", style = MaterialTheme.typography.labelLarge)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onChange { it.copy(fontSize = it.fontSize - 1) } }) { Text("A−") }
            Slider(
                value = settings.fontSize.toFloat(),
                onValueChange = { value -> onChange { it.copy(fontSize = value.toInt()) } },
                valueRange = NovelReaderSettings.MIN_FONT.toFloat()..NovelReaderSettings.MAX_FONT.toFloat(),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onChange { it.copy(fontSize = it.fontSize + 1) } }) { Text("A+") }
        }

        Text("Satır aralığı: ${"%.1f".format(settings.lineHeight)}", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = settings.lineHeight,
            onValueChange = { value -> onChange { it.copy(lineHeight = value) } },
            valueRange = 1.2f..2.2f,
        )

        Spacer(Modifier.height(8.dp))
        Text("Yazı tipi", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.serif,
                onClick = { onChange { it.copy(serif = true) } },
                label = { Text("Tırnaklı", fontFamily = FontFamily.Serif) },
            )
            FilterChip(
                selected = !settings.serif,
                onClick = { onChange { it.copy(serif = false) } },
                label = { Text("Düz", fontFamily = FontFamily.SansSerif) },
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("İki yana yasla", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Switch(checked = settings.justify, onCheckedChange = { value -> onChange { it.copy(justify = value) } })
        }

        Spacer(Modifier.height(12.dp))
        Text("Sayfa rengi", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            NovelTheme.entries.forEach { theme ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(theme.background)
                            .border(
                                width = if (theme == settings.theme) 3.dp else 1.dp,
                                color = if (theme == settings.theme) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.5f),
                                shape = CircleShape,
                            )
                            .clickable { onChange { it.copy(theme = theme) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Aa", color = theme.text, style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(theme.label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
