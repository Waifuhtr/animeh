package com.animeh.app.ui.screens.shorts.create

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.core.explain
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.repository.ShortsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToLong

private val StitchBg = Color(0xFF000000)
private val StitchSheet = Color(0xFF121212)
private val StitchRed = Color(0xFFFE2C55)
private val StitchCyan = Color(0xFF25F4EE)
private val StitchMuted = Color(0xFF8A8B8F)

private val STITCH_PRESET_SECONDS = listOf(1, 3, 5)

@Immutable
data class TokStitchUiState(
    val loading: Boolean = true,
    val stitchDisabled: Boolean = false,
    val error: String? = null,
    val sourceShort: ShortDto? = null,
    val sourceDurationMs: Long = 0L,
    val cut: StitchCut = defaultStitchCut(0L),
    val step: StitchStep = StitchStep.PickCut,
)

@HiltViewModel
class TokStitchViewModel @Inject constructor(
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(TokStitchUiState())
    val state: StateFlow<TokStitchUiState> = _state.asStateFlow()

    private var loadedSourceId: Long = 0L

    fun load(sourceShortId: Long, force: Boolean = false) {
        if (!force && sourceShortId == loadedSourceId && !_state.value.loading) return
        loadedSourceId = sourceShortId

        _state.value = TokStitchUiState(loading = true)
        viewModelScope.launch {
            when (val result = shortsRepository.short(sourceShortId)) {
                is AppResult.Failure -> {
                    _state.value = TokStitchUiState(
                        loading = false,
                        error = result.error.explain(),
                    )
                }

                is AppResult.Success -> {
                    val short = result.data
                    when (
                        val decision = decideStitchSource(
                            sourceShortId = short.id,
                            allowStitch = short.allowStitch,
                            videoUrl = short.videoUrl,
                            durationMs = short.durationMs,
                        )
                    ) {
                        StitchSourceDecision.Disabled -> {
                            _state.value = TokStitchUiState(
                                loading = false,
                                stitchDisabled = true,
                                sourceShort = short,
                            )
                        }

                        StitchSourceDecision.MissingVideo -> {
                            _state.value = TokStitchUiState(
                                loading = false,
                                error = null,
                                sourceShort = null,
                            )
                        }

                        is StitchSourceDecision.Allowed -> {
                            _state.value = TokStitchUiState(
                                loading = false,
                                sourceShort = short,
                                sourceDurationMs = decision.durationMs,
                                cut = decision.initialCut,
                                step = StitchStep.PickCut,
                            )
                        }
                    }
                }
            }
        }
    }

    /** Updates duration once ExoPlayer reads the real stream length and re-clamps [cut]. */
    fun updateDuration(durationMs: Long) {
        if (durationMs <= 0L) return
        _state.update { current ->
            if (current.sourceDurationMs == durationMs) return@update current
            val updatedCut = if (current.sourceDurationMs <= 0L) {
                defaultStitchCut(durationMs)
            } else {
                clampStitchCut(current.cut.startMs, current.cut.endMs, durationMs)
            }
            current.copy(sourceDurationMs = durationMs, cut = updatedCut)
        }
    }

    fun onRangeChanged(startMs: Long, endMs: Long) {
        _state.update { current ->
            val adjusted = adjustStitchCutRange(
                newStartMs = startMs,
                newEndMs = endMs,
                previous = current.cut,
                sourceDurationMs = current.sourceDurationMs,
            )
            current.copy(cut = adjusted)
        }
    }

    fun selectPresetLength(lengthMs: Long) {
        _state.update { current ->
            val adjusted = resizeStitchCutLength(
                newLengthMs = lengthMs,
                currentCut = current.cut,
                sourceDurationMs = current.sourceDurationMs,
            )
            current.copy(cut = adjusted)
        }
    }

    fun proceedToCamera() {
        _state.update { current ->
            val short = current.sourceShort ?: return@update current
            if (short.videoUrl.isBlank() || current.cut.lengthMs <= 0L) return@update current
            current.copy(step = StitchStep.Record)
        }
    }

    fun backToCutPicker() {
        _state.update { it.copy(step = StitchStep.PickCut) }
    }
}

/**
 * E4 Stitch akışı:
 * 1) Kaynak videoyu [ShortsRepository.short] ile alır; `allowStitch = false` ise
 *    "Bu video için Stitch kapalı" ekranını gösterir.
 * 2) Kaynak videonun canlı önizlemesi üzerinde 1–5 sn kesit seçtirir ([clampStitchCut]).
 * 3) "İleri" ile [TokCameraScreen]'e geçer; kayıt tamamlanınca Media3 Transformer ile
 *    [kaynak kesit + yeni klipler] sıralı `EditedMediaItemSequence` olarak önbelleğe
 *    mp4 yazar ve [onNext] geri çağrısını `(videoUri, sourceShortId)` ile tetikler.
 */
@Composable
fun TokStitchScreen(
    sourceShortId: Long,
    onBack: () -> Unit,
    onNext: (videoUri: String, stitchOf: Long) -> Unit,
) {
    val viewModel: TokStitchViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(sourceShortId) {
        viewModel.load(sourceShortId)
    }

    when {
        state.loading -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StitchBg),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = StitchRed)
            }
        }

        state.stitchDisabled -> {
            StitchGateScreen(
                title = stringResource(R.string.tok_stitch_disabled),
                body = stringResource(R.string.tok_stitch_disabled_body),
                onBack = onBack,
                onRetry = null,
            )
        }

        state.sourceShort == null -> {
            StitchGateScreen(
                title = state.error ?: stringResource(R.string.tok_stitch_missing_video),
                body = null,
                onBack = onBack,
                onRetry = { viewModel.load(sourceShortId, force = true) },
            )
        }

        state.step == StitchStep.Record -> {
            BackHandler { viewModel.backToCutPicker() }
            val source = state.sourceShort!!
            TokCameraScreen(
                onBack = viewModel::backToCutPicker,
                onGallery = {},
                onNext = { mergedUri -> onNext(mergedUri, source.id) },
                stitch = state.cut,
                stitchSourceUrl = source.videoUrl,
                stitchSourceCreator = source.creator.username.takeIf { it.isNotBlank() },
            )
        }

        else -> {
            StitchCutPickerStep(
                source = state.sourceShort!!,
                durationMs = state.sourceDurationMs,
                cut = state.cut,
                onBack = onBack,
                onDurationResolved = viewModel::updateDuration,
                onRangeChanged = viewModel::onRangeChanged,
                onSelectPreset = viewModel::selectPresetLength,
                onNext = viewModel::proceedToCamera,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun StitchCutPickerStep(
    source: ShortDto,
    durationMs: Long,
    cut: StitchCut,
    onBack: () -> Unit,
    onDurationResolved: (Long) -> Unit,
    onRangeChanged: (startMs: Long, endMs: Long) -> Unit,
    onSelectPreset: (Long) -> Unit,
    onNext: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCut by rememberUpdatedState(cut)
    val latestOnDuration by rememberUpdatedState(onDurationResolved)

    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(cut.startMs) }

    val player = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    LaunchedEffect(source.videoUrl) {
        player.setMediaItem(MediaItem.fromUri(source.videoUrl))
        player.prepare()
        player.seekTo(latestCut.startMs)
        player.playWhenReady = true
    }

    // Re-seek to the new cut start whenever the selection changes.
    LaunchedEffect(cut.startMs, cut.endMs) {
        if (player.currentPosition < cut.startMs || player.currentPosition >= cut.endMs) {
            player.seekTo(cut.startMs)
            positionMs = cut.startMs
        }
    }

    // Loop strictly within [cut.startMs, cut.endMs) and track playhead.
    LaunchedEffect(player) {
        while (isActive) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            positionMs = pos
            val active = latestCut
            if (active.lengthMs > 0L && (pos >= active.endMs || pos < active.startMs)) {
                player.seekTo(active.startMs)
                positionMs = active.startMs
            }
            delay(80L)
        }
    }

    DisposableEffect(player, lifecycleOwner) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val realDuration = player.duration
                    if (realDuration > 0L) {
                        latestOnDuration(realDuration)
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    player.seekTo(latestCut.startMs)
                    player.playWhenReady = true
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> if (isPlaying) player.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            runCatching { player.release() }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StitchBg),
    ) {
        // Video preview stage
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clickable {
                    if (player.isPlaying) {
                        player.pause()
                        isPlaying = false
                    } else {
                        if (player.currentPosition >= cut.endMs || player.currentPosition < cut.startMs) {
                            player.seekTo(cut.startMs)
                        }
                        player.play()
                        isPlaying = true
                    }
                },
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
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
                modifier = Modifier.fillMaxSize(),
            )

            if (!isPlaying) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.tok_stitch_play_toggle),
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            // Top bar overlay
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
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.tok_studio_close),
                        tint = Color.White,
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(horizontal = 10.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_stitch_title),
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (source.creator.username.isNotBlank()) {
                        Text(
                            text = "@${source.creator.username}",
                            color = StitchCyan,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Button(
                    onClick = onNext,
                    enabled = cut.lengthMs > 0L,
                    colors = ButtonDefaults.buttonColors(containerColor = StitchRed),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_studio_next),
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Bottom 1–5s cut picker sheet
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(StitchSheet)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCut,
                        contentDescription = null,
                        tint = StitchRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.tok_stitch_cut_hint),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Text(
                text = stringResource(
                    R.string.tok_stitch_cut_range,
                    formatStitchTime(cut.startMs),
                    formatStitchTime(cut.endMs),
                    formatStitchLength(cut.lengthMs),
                ),
                color = StitchCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )

            val effectiveDurationMs = maxOf(durationMs, cut.endMs, STITCH_MIN_MS)
            StitchTimelinePreview(
                durationMs = effectiveDurationMs,
                cut = cut,
                positionMs = positionMs,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
            )

            if (effectiveDurationMs > STITCH_MIN_MS) {
                val maxFloat = effectiveDurationMs.toFloat()
                val startFloat = cut.startMs.toFloat().coerceIn(0f, maxFloat)
                val endFloat = cut.endMs.toFloat().coerceIn(startFloat, maxFloat)
                RangeSlider(
                    value = startFloat..endFloat,
                    onValueChange = { range ->
                        onRangeChanged(
                            range.start.roundToLong(),
                            range.endInclusive.roundToLong(),
                        )
                    },
                    valueRange = 0f..maxFloat,
                    colors = SliderDefaults.colors(
                        thumbColor = StitchRed,
                        activeTrackColor = StitchRed,
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f),
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                STITCH_PRESET_SECONDS.forEach { sec ->
                    val presetMs = sec * 1_000L
                    val enabled = durationMs <= 0L || durationMs >= presetMs
                    val selected = kotlin.math.abs(cut.lengthMs - presetMs) < 150L
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) StitchRed else Color.White.copy(alpha = 0.08f))
                            .border(
                                width = 1.dp,
                                color = if (selected) StitchRed else Color.White.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable(enabled = enabled) { onSelectPreset(presetMs) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.tok_stitch_preset_sec, sec),
                            color = when {
                                selected -> Color.White
                                enabled -> Color.White.copy(alpha = 0.85f)
                                else -> StitchMuted
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StitchTimelinePreview(
    durationMs: Long,
    cut: StitchCut,
    positionMs: Long,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val total = durationMs.coerceAtLeast(1L).toFloat()
        val radius = CornerRadius(6.dp.toPx(), 6.dp.toPx())

        drawRoundRect(
            color = Color.White.copy(alpha = 0.14f),
            cornerRadius = radius,
        )

        val startX = (cut.startMs.toFloat() / total).coerceIn(0f, 1f) * size.width
        val endX = (cut.endMs.toFloat() / total).coerceIn(0f, 1f) * size.width
        val windowW = (endX - startX).coerceAtLeast(4.dp.toPx())

        drawRoundRect(
            color = StitchRed.copy(alpha = 0.45f),
            topLeft = Offset(startX, 0f),
            size = Size(windowW, size.height),
            cornerRadius = radius,
        )

        val handleW = 4.dp.toPx()
        drawRect(
            color = StitchRed,
            topLeft = Offset(startX, 0f),
            size = Size(handleW, size.height),
        )
        drawRect(
            color = StitchRed,
            topLeft = Offset((endX - handleW).coerceAtLeast(startX), 0f),
            size = Size(handleW, size.height),
        )

        val playX = (positionMs.toFloat() / total).coerceIn(0f, 1f) * size.width
        drawRect(
            color = Color.White,
            topLeft = Offset((playX - 1.dp.toPx()).coerceIn(0f, size.width - 2.dp.toPx()), 0f),
            size = Size(2.dp.toPx(), size.height),
        )
    }
}

@Composable
private fun StitchGateScreen(
    title: String,
    body: String?,
    onBack: () -> Unit,
    onRetry: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StitchBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = stringResource(R.string.tok_studio_close),
                tint = Color.White,
            )
        }

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(StitchSheet),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Block,
                    contentDescription = null,
                    tint = StitchRed,
                    modifier = Modifier.size(34.dp),
                )
            }
            Text(
                text = title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (!body.isNullOrBlank()) {
                Text(
                    text = body,
                    color = StitchMuted,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))
            if (onRetry != null) {
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(containerColor = StitchRed),
                    shape = RoundedCornerShape(24.dp),
                ) {
                    Text(stringResource(R.string.tok_common_retry), color = Color.White)
                }
            }
            OutlinedButton(
                onClick = onBack,
                shape = RoundedCornerShape(24.dp),
            ) {
                Text(stringResource(R.string.tok_common_back), color = Color.White)
            }
        }
    }
}
