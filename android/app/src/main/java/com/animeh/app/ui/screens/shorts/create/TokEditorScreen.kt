package com.animeh.app.ui.screens.shorts.create

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.animeh.app.R
import kotlin.math.roundToInt

private val EditorBg = Color(0xFF000000)
private val EditorSheet = Color(0xFF121212)
private val EditorRed = Color(0xFFFE2C55)
private val EditorCyan = Color(0xFF25F4EE)
private val EditorMuted = Color(0xFF8A8B8F)

@OptIn(UnstableApi::class)
@Composable
fun TokEditorScreen(
    videoUri: String,
    draftId: Long? = null,
    onBack: () -> Unit,
    onNext: (outputUri: String, edits: TokEdits) -> Unit,
) {
    val viewModel: TokEditorViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(videoUri, draftId) {
        viewModel.load(videoUri, draftId)
    }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbar.showSnackbar(msg)
            viewModel.messageShown()
        }
    }

    // Text add/edit dialog state
    var showAddTextDialog by remember { mutableStateOf(false) }
    var editingTextIndex by remember { mutableStateOf<Int?>(null) }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startVoiceoverRecording()
        } else {
            viewModel.postMessage(context.getString(R.string.tok_editor_voice_perm_needed))
        }
    }

    // Main video preview player + optional synced voiceover player
    val player = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }
    val voicePlayer = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    LaunchedEffect(videoUri) {
        if (videoUri.isNotBlank()) {
            player.setMediaItem(MediaItem.fromUri(Uri.parse(videoUri)))
            player.prepare()
            player.play()
        }
    }

    LaunchedEffect(state.originalVolumeGain) {
        player.volume = state.originalVolumeGain
    }

    LaunchedEffect(state.voiceoverUri) {
        val vo = state.voiceoverUri
        if (!vo.isNullOrBlank()) {
            voicePlayer.setMediaItem(MediaItem.fromUri(Uri.parse(vo)))
            voicePlayer.prepare()
            voicePlayer.seekTo(player.currentPosition)
            voicePlayer.playWhenReady = true
        } else {
            voicePlayer.stop()
            voicePlayer.clearMediaItems()
        }
    }

    // Pause players while exporting or recording voiceover
    LaunchedEffect(state.exporting, state.isRecordingVoiceover) {
        if (state.exporting) {
            player.pause()
            voicePlayer.pause()
        } else if (state.isRecordingVoiceover) {
            voicePlayer.pause()
            player.seekTo(0L)
            player.play()
        } else {
            player.play()
            if (!state.voiceoverUri.isNullOrBlank()) {
                voicePlayer.seekTo(player.currentPosition)
                voicePlayer.play()
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    player.pause()
                    voicePlayer.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!state.exporting) {
                        player.play()
                        if (!state.voiceoverUri.isNullOrBlank() && !state.isRecordingVoiceover) {
                            voicePlayer.play()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { player.release() }
            runCatching { voicePlayer.release() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(EditorBg),
    ) {
        // Video preview surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setBackgroundColor(android.graphics.Color.BLACK)
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
            },
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = null,
                    indication = null,
                ) {
                    viewModel.selectLayer(null)
                },
        )

        // Subtle live tint preview for color filter (exact GPU filter applied on Transformer export)
        val previewTint = filterPreviewTint(state.edits.filter)
        if (previewTint != Color.Transparent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(previewTint),
            )
        }

        // Interactive text & emoji sticker overlay stage
        OverlayStage(
            edits = state.edits,
            selected = state.selectedLayer,
            onSelect = viewModel::selectLayer,
            onEditText = { idx -> editingTextIndex = idx },
            onTransformText = viewModel::transformTextLayer,
            onDeleteText = viewModel::removeTextLayer,
            onTransformSticker = viewModel::transformSticker,
            onDeleteSticker = viewModel::removeSticker,
            modifier = Modifier.fillMaxSize(),
        )

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f)),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.tok_studio_close),
                    tint = Color.White,
                )
            }

            if (state.edits.filter != TokFilter.None) {
                Text(
                    text = filterLabel(state.edits.filter),
                    color = EditorCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            } else {
                Spacer(Modifier.width(1.dp))
            }
        }

        // Right vertical tool rail
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 66.dp, end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            EditorRailButton(
                icon = Icons.Default.TextFields,
                label = stringResource(R.string.tok_editor_tool_text),
                active = state.edits.texts.isNotEmpty(),
                onClick = { showAddTextDialog = true },
            )
            EditorRailButton(
                icon = Icons.Default.EmojiEmotions,
                label = stringResource(R.string.tok_editor_tool_sticker),
                active = state.activeTool == EditorTool.Sticker || state.edits.stickers.isNotEmpty(),
                onClick = { viewModel.selectTool(EditorTool.Sticker) },
            )
            EditorRailButton(
                icon = Icons.Default.ColorLens,
                label = stringResource(R.string.tok_editor_tool_filter),
                active = state.activeTool == EditorTool.Filter || state.edits.filter != TokFilter.None,
                onClick = { viewModel.selectTool(EditorTool.Filter) },
            )
            EditorRailButton(
                icon = Icons.Default.Image,
                label = stringResource(R.string.tok_editor_tool_cover),
                active = state.activeTool == EditorTool.Cover || state.edits.coverText.isNotBlank(),
                onClick = { viewModel.selectTool(EditorTool.Cover) },
            )
            EditorRailButton(
                icon = Icons.Default.Mic,
                label = stringResource(R.string.tok_editor_tool_voice),
                active = state.activeTool == EditorTool.Voiceover ||
                    !state.voiceoverUri.isNullOrBlank() ||
                    state.originalVolumePercent < 100,
                onClick = { viewModel.selectTool(EditorTool.Voiceover) },
            )
        }

        // Bottom container: active tool sheet + action bar (Save Draft / Next)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            when (state.activeTool) {
                EditorTool.Sticker -> StickerPickerSheet(
                    onPick = viewModel::addSticker,
                    onClose = { viewModel.selectTool(EditorTool.None) },
                )

                EditorTool.Filter -> FilterStripSheet(
                    selected = state.edits.filter,
                    onSelect = viewModel::selectFilter,
                    onClose = { viewModel.selectTool(EditorTool.None) },
                )

                EditorTool.Cover -> CoverPickerSheet(
                    durationMs = state.durationMs,
                    coverMs = state.edits.coverMs.coerceAtLeast(0L),
                    coverText = state.edits.coverText,
                    thumbs = state.coverThumbs,
                    previewFrame = state.selectedCoverFrame,
                    onCoverMsChange = viewModel::setCoverMs,
                    onCoverTextChange = viewModel::setCoverText,
                    onClose = { viewModel.selectTool(EditorTool.None) },
                )

                EditorTool.Voiceover -> VoiceoverSheet(
                    originalVolumePercent = state.originalVolumePercent,
                    isRecording = state.isRecordingVoiceover,
                    elapsedMs = state.voiceoverElapsedMs,
                    recordedDurationMs = state.voiceoverDurationMs,
                    hasVoiceover = !state.voiceoverUri.isNullOrBlank(),
                    onVolumeChange = viewModel::setOriginalVolume,
                    onToggleRecord = {
                        if (state.isRecordingVoiceover) {
                            viewModel.stopVoiceoverRecording()
                        } else {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO,
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                viewModel.startVoiceoverRecording()
                            } else {
                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    onRemoveVoiceover = viewModel::removeVoiceover,
                    onClose = { viewModel.selectTool(EditorTool.None) },
                )

                else -> Unit
            }

            // Bottom action bar: Save Draft + Next
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = viewModel::saveDraft,
                    enabled = !state.savingDraft && !state.exporting,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.BookmarkBorder,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.tok_editor_save_draft),
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                    )
                }

                Button(
                    onClick = { viewModel.exportAndProceed(onNext) },
                    enabled = !state.exporting,
                    colors = ButtonDefaults.buttonColors(containerColor = EditorRed),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_studio_next),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Export progress modal
        if (state.exporting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.82f))
                    .clickable(enabled = false, onClick = {}),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .padding(horizontal = 32.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(EditorSheet)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_editor_exporting),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LinearProgressIndicator(
                        progress = { state.exportProgress.coerceIn(0f, 1f) },
                        color = EditorRed,
                        trackColor = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                    Text(
                        text = "${(state.exportProgress * 100).toInt().coerceIn(0, 100)}%",
                        color = EditorMuted,
                        fontSize = 12.sp,
                    )
                    OutlinedButton(onClick = viewModel::cancelExport) {
                        Text(stringResource(R.string.tok_studio_cancel), color = Color.White)
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 80.dp),
        )
    }

    // Add text layer dialog
    if (showAddTextDialog) {
        TextLayerDialog(
            initialText = "",
            initialColor = TOK_TEXT_COLORS.first(),
            initialScale = 1f,
            isEdit = false,
            onDismiss = { showAddTextDialog = false },
            onDelete = null,
            onConfirm = { text, color, _ ->
                viewModel.addTextLayer(text, color)
                showAddTextDialog = false
            },
        )
    }

    // Edit existing text layer dialog
    val editIdx = editingTextIndex
    if (editIdx != null && editIdx in state.edits.texts.indices) {
        val layer = state.edits.texts[editIdx]
        TextLayerDialog(
            initialText = layer.text,
            initialColor = layer.color,
            initialScale = layer.scale,
            isEdit = true,
            onDismiss = { editingTextIndex = null },
            onDelete = {
                viewModel.removeTextLayer(editIdx)
                editingTextIndex = null
            },
            onConfirm = { text, color, scale ->
                viewModel.updateTextLayer(editIdx, text, color, scale)
                editingTextIndex = null
            },
        )
    }
}

@Composable
private fun OverlayStage(
    edits: TokEdits,
    selected: SelectedLayer?,
    onSelect: (SelectedLayer?) -> Unit,
    onEditText: (Int) -> Unit,
    onTransformText: (Int, Float, Float, Float) -> Unit,
    onDeleteText: (Int) -> Unit,
    onTransformSticker: (Int, Float, Float, Float) -> Unit,
    onDeleteSticker: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val stageW = with(density) { maxWidth.toPx().coerceAtLeast(1f) }
        val stageH = with(density) { maxHeight.toPx().coerceAtLeast(1f) }

        edits.texts.forEachIndexed { index, layer ->
            val isSelected = selected == SelectedLayer.Text(index)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (layer.xFrac * stageW).roundToInt() - (stageW * 0.25f).roundToInt(),
                            y = (layer.yFrac * stageH).roundToInt() - 40,
                        )
                    }
                    .pointerInput(index, stageW, stageH) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            onSelect(SelectedLayer.Text(index))
                            onTransformText(index, pan.x / stageW, pan.y / stageH, zoom)
                        }
                    }
                    .clickable {
                        if (isSelected) onEditText(index) else onSelect(SelectedLayer.Text(index))
                    }
                    .graphicsLayer {
                        scaleX = layer.scale
                        scaleY = layer.scale
                    }
                    .then(
                        if (isSelected) {
                            Modifier
                                .border(1.5.dp, EditorCyan, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        } else {
                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        }
                    ),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = layer.text,
                        color = Color(layer.color),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    if (isSelected) {
                        IconButton(
                            onClick = { onDeleteText(index) },
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(EditorRed),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.tok_studio_delete),
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        edits.stickers.forEachIndexed { index, layer ->
            val isSelected = selected == SelectedLayer.Sticker(index)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = (layer.xFrac * stageW).roundToInt() - 44,
                            y = (layer.yFrac * stageH).roundToInt() - 44,
                        )
                    }
                    .pointerInput(index, stageW, stageH) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            onSelect(SelectedLayer.Sticker(index))
                            onTransformSticker(index, pan.x / stageW, pan.y / stageH, zoom)
                        }
                    }
                    .clickable { onSelect(SelectedLayer.Sticker(index)) }
                    .graphicsLayer {
                        scaleX = layer.scale
                        scaleY = layer.scale
                    }
                    .then(
                        if (isSelected) {
                            Modifier
                                .border(1.5.dp, EditorCyan, RoundedCornerShape(10.dp))
                                .padding(4.dp)
                        } else {
                            Modifier.padding(4.dp)
                        }
                    ),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(text = layer.emoji, fontSize = 44.sp)
                    if (isSelected) {
                        IconButton(
                            onClick = { onDeleteSticker(index) },
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(EditorRed),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.tok_studio_delete),
                                tint = Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorRailButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (active) EditorRed.copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.5f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(21.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun StickerPickerSheet(
    onPick: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(EditorSheet)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetHeader(title = stringResource(R.string.tok_editor_sticker_title), onClose = onClose)
        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
        ) {
            items(TOK_EDITOR_EMOJIS) { emoji ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { onPick(emoji) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = emoji, fontSize = 26.sp)
                }
            }
        }
    }
}

@Composable
private fun FilterStripSheet(
    selected: TokFilter,
    onSelect: (TokFilter) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(EditorSheet)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetHeader(title = stringResource(R.string.tok_editor_tool_filter), onClose = onClose)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(TokFilter.entries) { filter ->
                val isSelected = filter == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(filter) }
                        .padding(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(filterSwatchColor(filter))
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) EditorRed else Color.White.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(10.dp),
                            ),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = filterLabel(filter),
                        color = if (isSelected) Color.White else EditorMuted,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverPickerSheet(
    durationMs: Long,
    coverMs: Long,
    coverText: String,
    thumbs: List<CoverThumb>,
    previewFrame: android.graphics.Bitmap?,
    onCoverMsChange: (Long) -> Unit,
    onCoverTextChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(EditorSheet)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetHeader(title = stringResource(R.string.tok_editor_cover_title), onClose = onClose)

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(
                modifier = Modifier
                    .width(66.dp)
                    .aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                if (previewFrame != null && !previewFrame.isRecycled) {
                    Image(
                        bitmap = previewFrame.asImageBitmap(),
                        contentDescription = stringResource(R.string.tok_editor_cover_frame),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (coverText.isNotBlank()) {
                    Text(
                        text = coverText,
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (thumbs.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(6.dp)),
                    ) {
                        thumbs.forEach { thumb ->
                            if (!thumb.bitmap.isRecycled) {
                                Image(
                                    bitmap = thumb.bitmap.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxSize()
                                        .clickable { onCoverMsChange(thumb.timeMs) },
                                )
                            }
                        }
                    }
                }

                if (durationMs > 0L) {
                    Slider(
                        value = coverMs.coerceIn(0L, durationMs).toFloat(),
                        onValueChange = { onCoverMsChange(it.toLong()) },
                        valueRange = 0f..durationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = EditorRed,
                            activeTrackColor = EditorRed,
                            inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                        ),
                    )
                }
            }
        }

        OutlinedTextField(
            value = coverText,
            onValueChange = { onCoverTextChange(it.take(TOK_COVER_TEXT_MAX)) },
            singleLine = true,
            label = { Text(stringResource(R.string.tok_editor_cover_text_label), color = EditorMuted) },
            placeholder = { Text(stringResource(R.string.tok_editor_cover_text_hint), color = EditorMuted) },
            supportingText = { Text("${coverText.length}/$TOK_COVER_TEXT_MAX", color = EditorMuted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = EditorRed,
                unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VoiceoverSheet(
    originalVolumePercent: Int,
    isRecording: Boolean,
    elapsedMs: Long,
    recordedDurationMs: Long,
    hasVoiceover: Boolean,
    onVolumeChange: (Int) -> Unit,
    onToggleRecord: () -> Unit,
    onRemoveVoiceover: () -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(EditorSheet)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SheetHeader(title = stringResource(R.string.tok_editor_voice_title), onClose = onClose)

        // Original audio volume slider (0–100)
        Column {
            Text(
                text = stringResource(R.string.tok_editor_voice_original_vol, originalVolumePercent),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Slider(
                value = originalVolumePercent.toFloat(),
                onValueChange = { onVolumeChange(it.roundToInt()) },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = EditorCyan,
                    activeTrackColor = EditorCyan,
                    inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                ),
            )
        }

        // Microphone voiceover recording controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onToggleRecord,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) EditorCyan else EditorRed,
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = null,
                    tint = if (isRecording) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isRecording) {
                        "${stringResource(R.string.tok_editor_voice_stop)} (${formatDurationClock(elapsedMs)})"
                    } else {
                        stringResource(R.string.tok_editor_voice_record)
                    },
                    color = if (isRecording) Color.Black else Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (hasVoiceover && !isRecording) {
                IconButton(
                    onClick = onRemoveVoiceover,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.1f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.tok_editor_voice_remove),
                        tint = EditorRed,
                    )
                }
            }
        }

        if (hasVoiceover && !isRecording) {
            Text(
                text = stringResource(
                    R.string.tok_editor_voice_recorded,
                    formatDurationClock(recordedDurationMs),
                ),
                color = EditorCyan,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun SheetHeader(
    title: String,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
        TextButton(onClick = onClose) {
            Text(stringResource(R.string.tok_studio_done), color = EditorRed, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TextLayerDialog(
    initialText: String,
    initialColor: Int,
    initialScale: Float,
    isEdit: Boolean,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onConfirm: (text: String, color: Int, scale: Float) -> Unit,
) {
    var text by remember(initialText) { mutableStateOf(initialText) }
    var color by remember(initialColor) { mutableIntStateOf(initialColor) }
    var scale by remember(initialScale) { mutableFloatStateOf(initialScale) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EditorSheet,
        title = {
            Text(
                text = stringResource(if (isEdit) R.string.tok_editor_text_edit else R.string.tok_editor_text_add),
                color = Color.White,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(TOK_LAYER_TEXT_MAX) },
                    placeholder = { Text(stringResource(R.string.tok_editor_text_hint), color = EditorMuted) },
                    supportingText = { Text("${text.length}/$TOK_LAYER_TEXT_MAX", color = EditorMuted) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color(color),
                        unfocusedTextColor = Color(color),
                        focusedBorderColor = EditorRed,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                // Color swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TOK_TEXT_COLORS.forEach { swatch ->
                        val selected = swatch == color
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(swatch))
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) EditorCyan else Color.White.copy(alpha = 0.4f),
                                    shape = CircleShape,
                                )
                                .clickable { color = swatch },
                        )
                    }
                }

                if (isEdit) {
                    Column {
                        Text(
                            text = "${stringResource(R.string.tok_editor_text_size)}: ${(scale * 100).roundToInt()}%",
                            color = EditorMuted,
                            fontSize = 12.sp,
                        )
                        Slider(
                            value = scale,
                            onValueChange = { scale = it },
                            valueRange = TOK_LAYER_SCALE_MIN..TOK_LAYER_SCALE_MAX,
                            colors = SliderDefaults.colors(
                                thumbColor = EditorRed,
                                activeTrackColor = EditorRed,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(text, color, scale) },
                enabled = text.isNotBlank(),
            ) {
                Text(stringResource(R.string.tok_studio_done), color = EditorRed, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(stringResource(R.string.tok_studio_delete), color = EditorRed)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.tok_studio_cancel), color = EditorMuted)
                }
            }
        },
    )
}

@Composable
private fun filterLabel(filter: TokFilter): String = when (filter) {
    TokFilter.None -> stringResource(R.string.tok_editor_filter_none)
    TokFilter.Warm -> stringResource(R.string.tok_editor_filter_warm)
    TokFilter.Cool -> stringResource(R.string.tok_editor_filter_cool)
    TokFilter.Mono -> stringResource(R.string.tok_editor_filter_mono)
    TokFilter.Vivid -> stringResource(R.string.tok_editor_filter_vivid)
    TokFilter.Fade -> stringResource(R.string.tok_editor_filter_fade)
}

private fun filterSwatchColor(filter: TokFilter): Color = when (filter) {
    TokFilter.None -> Color(0xFF2C2C2E)
    TokFilter.Warm -> Color(0xFFD97742)
    TokFilter.Cool -> Color(0xFF3E7CB1)
    TokFilter.Mono -> Color(0xFF6E6E73)
    TokFilter.Vivid -> Color(0xFFFE2C55)
    TokFilter.Fade -> Color(0xFF9C9CA6)
}

private fun filterPreviewTint(filter: TokFilter): Color = when (filter) {
    TokFilter.None -> Color.Transparent
    TokFilter.Warm -> Color(0x22FF8A3D)
    TokFilter.Cool -> Color(0x223DA5FF)
    TokFilter.Mono -> Color(0x44808080)
    TokFilter.Vivid -> Color(0x18FE2C55)
    TokFilter.Fade -> Color(0x26D0D0D8)
}
