package com.animeh.app.ui.screens.shorts.create

import android.Manifest
import android.content.pm.PackageManager
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.animeh.app.R
import java.io.File

private val CameraBg = Color(0xFF000000)
private val CameraSheet = Color(0xFF121212)
private val CameraRed = Color(0xFFFE2C55)
private val CameraCyan = Color(0xFF25F4EE)
private val CameraMuted = Color(0xFF8A8B8F)

private val CAMERA_REQUIRED_PERMISSIONS = arrayOf(
    Manifest.permission.CAMERA,
    Manifest.permission.RECORD_AUDIO,
)

private const val HOLD_THRESHOLD_MS = 280L

@Composable
fun TokCameraScreen(
    onBack: () -> Unit,
    onGallery: () -> Unit,
    onNext: (videoUri: String) -> Unit,
    soundId: Long? = null,
    stitch: StitchCut? = null,
    stitchSourceUrl: String? = null,
    stitchSourceCreator: String? = null,
) {
    val viewModel: TokCameraViewModel = hiltViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(soundId) {
        viewModel.loadSound(soundId)
    }

    LaunchedEffect(stitch, stitchSourceUrl, stitchSourceCreator) {
        viewModel.configureStitch(stitch, stitchSourceUrl, stitchSourceCreator)
    }

    LaunchedEffect(state.message) {
        state.message?.let { msg ->
            snackbar.showSnackbar(msg)
            viewModel.messageShown()
        }
    }

    var hasPermissions by remember {
        mutableStateOf(
            CAMERA_REQUIRED_PERMISSIONS.all { perm ->
                ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermissions = CAMERA_REQUIRED_PERMISSIONS.all { perm -> results[perm] == true }
    }

    if (!hasPermissions) {
        CameraPermissionGate(
            onBack = onBack,
            onRequest = { permissionLauncher.launch(CAMERA_REQUIRED_PERMISSIONS) },
        )
        return
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }

    // Optional sound playback synchronized with recording when "Use this sound" is active.
    val soundPlayer = remember(context) {
        ExoPlayer.Builder(context).build()
    }
    LaunchedEffect(state.soundAudioPath) {
        val path = state.soundAudioPath
        if (!path.isNullOrBlank() && File(path).isFile) {
            soundPlayer.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(path))))
            soundPlayer.prepare()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            activeRecording = null
            runCatching { soundPlayer.release() }
        }
    }

    // Bind CameraX Preview + VideoCapture whenever lensFacing changes.
    DisposableEffect(state.lensFacing, lifecycleOwner) {
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var boundProvider: ProcessCameraProvider? = null

        val listener = Runnable {
            runCatching {
                val provider = providerFuture.get()
                boundProvider = provider
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val qualitySelector = QualitySelector.from(
                    Quality.HD,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.SD),
                )
                val recorder = Recorder.Builder()
                    .setQualitySelector(qualitySelector)
                    .build()
                val capture = VideoCapture.withOutput(recorder)
                val selector = CameraSelector.Builder()
                    .requireLensFacing(state.lensFacing)
                    .build()

                provider.unbindAll()
                val boundCamera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                camera = boundCamera
                videoCapture = capture
                if (boundCamera.cameraInfo.hasFlashUnit()) {
                    boundCamera.cameraControl.enableTorch(state.flashEnabled && state.isBackCamera)
                }
            }.onFailure {
                viewModel.postMessage(context.getString(R.string.tok_camera_record_failed))
            }
        }
        providerFuture.addListener(listener, mainExecutor)

        onDispose {
            runCatching { activeRecording?.stop() }
            activeRecording = null
            runCatching { boundProvider?.unbindAll() }
            camera = null
            videoCapture = null
        }
    }

    LaunchedEffect(state.flashEnabled, state.isBackCamera, camera) {
        val cam = camera ?: return@LaunchedEffect
        if (cam.cameraInfo.hasFlashUnit()) {
            cam.cameraControl.enableTorch(state.flashEnabled && state.isBackCamera)
        }
    }

    val startRecordingActual: () -> Unit = {
        val capture = videoCapture
        if (capture != null && activeRecording == null) {
            val outFile = viewModel.createClipOutputFile()
            val outputOptions = FileOutputOptions.Builder(outFile).build()
            val audioPerm = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED

            val pending = capture.output.prepareRecording(context, outputOptions).let { rec ->
                if (audioPerm) rec.withAudioEnabled() else rec
            }

            val mainExecutor = ContextCompat.getMainExecutor(context)
            activeRecording = pending.start(mainExecutor) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        viewModel.onRecordingStarted()
                        if (!state.soundAudioPath.isNullOrBlank()) {
                            runCatching {
                                soundPlayer.seekTo(state.totalMs)
                                soundPlayer.play()
                            }
                        }
                    }

                    is VideoRecordEvent.Status -> {
                        val elapsedMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                        val hitLimit = viewModel.onRecordingTick(elapsedMs)
                        if (hitLimit) {
                            runCatching { activeRecording?.stop() }
                        }
                    }

                    is VideoRecordEvent.Finalize -> {
                        runCatching { soundPlayer.pause() }
                        activeRecording = null
                        val durationMs = event.recordingStats.recordedDurationNanos / 1_000_000L
                        viewModel.onRecordingFinalized(
                            file = outFile,
                            durationMs = durationMs,
                            hadError = event.hasError(),
                        )
                    }
                }
            }
        }
    }

    val stopRecordingActual: () -> Unit = {
        runCatching { activeRecording?.stop() }
    }

    val latestStart by rememberUpdatedState(startRecordingActual)
    val latestStop by rememberUpdatedState(stopRecordingActual)
    val latestState by rememberUpdatedState(state)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CameraBg),
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )

        // Top bar: segmented progress bar + close + sound pill + clock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SegmentProgressBar(
                segments = state.segments,
                liveFraction = state.liveSegmentFraction,
                stitchFraction = state.stitchPrefixFraction,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = {
                        if (state.recordState == CameraRecordState.Recording) {
                            latestStop()
                        }
                        onBack()
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.tok_studio_close),
                        tint = Color.White,
                    )
                }

                if (state.isStitchMode) {
                    val cutLabel = formatStitchLength(state.stitchPrefixMs)
                    val pillText = if (!state.stitchSourceCreator.isNullOrBlank()) {
                        stringResource(
                            R.string.tok_stitch_camera_pill_creator,
                            state.stitchSourceCreator.orEmpty(),
                            cutLabel,
                        )
                    } else {
                        stringResource(R.string.tok_stitch_camera_pill, cutLabel)
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 10.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCut,
                            contentDescription = null,
                            tint = CameraCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = pillText,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (!state.soundTitle.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(horizontal = 10.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = CameraCyan,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.tok_camera_sound_using, state.soundTitle.orEmpty()),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(Modifier.width(8.dp))
                }

                val shownMs = state.totalMs + if (state.recordState == CameraRecordState.Recording) {
                    val spd = state.selectedSpeed
                    if (spd > 0f) (state.currentClipElapsedMs / spd).toLong() else state.currentClipElapsedMs
                } else {
                    0L
                }
                Text(
                    text = "${formatDurationClock(shownMs)} / ${formatDurationClock(state.maxMs)}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // Right tool rail (Flip, Flash, Speed, Timer)
        if (state.recordState == CameraRecordState.Idle) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 80.dp, end = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                CameraRailAction(
                    icon = Icons.Default.Cameraswitch,
                    label = stringResource(R.string.tok_camera_flip),
                    onClick = viewModel::toggleLens,
                )
                if (state.isBackCamera) {
                    CameraRailAction(
                        icon = if (state.flashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        label = stringResource(R.string.tok_camera_flash),
                        active = state.flashEnabled,
                        onClick = viewModel::toggleFlash,
                    )
                }
                CameraRailAction(
                    icon = Icons.Default.Speed,
                    label = formatCameraSpeed(state.selectedSpeed),
                    active = state.showSpeedBar || state.selectedSpeed != 1f,
                    onClick = viewModel::toggleSpeedBar,
                )
                CameraRailAction(
                    icon = Icons.Default.Timer,
                    label = if (state.timerSeconds > 0) {
                        stringResource(R.string.tok_camera_timer_sec, state.timerSeconds)
                    } else {
                        stringResource(R.string.tok_camera_timer)
                    },
                    active = state.timerSeconds > 0,
                    onClick = viewModel::cycleTimer,
                )
            }
        }

        // Bottom controls: speed selector + record row
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.showSpeedBar && state.recordState == CameraRecordState.Idle) {
                SpeedSelectorRow(
                    selected = state.selectedSpeed,
                    onSelect = viewModel::selectSpeed,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Left: Gallery button (hidden in Stitch mode)
                Box(
                    modifier = Modifier.width(84.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (state.recordState == CameraRecordState.Idle && !state.isStitchMode) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(onClick = onGallery)
                                .padding(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CameraSheet.copy(alpha = 0.85f))
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = stringResource(R.string.tok_camera_gallery),
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.tok_camera_gallery),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }

                // Center: Record button (tap to toggle OR hold to record)
                RecordShutterButton(
                    isRecording = state.recordState == CameraRecordState.Recording,
                    enabled = state.recordState == CameraRecordState.Idle ||
                        state.recordState == CameraRecordState.Recording,
                    onTap = {
                        when (latestState.recordState) {
                            CameraRecordState.Idle -> {
                                viewModel.requestStartRecording(ignoreTimer = false) {
                                    latestStart()
                                }
                            }
                            CameraRecordState.Recording -> latestStop()
                            else -> Unit
                        }
                    },
                    onHoldStart = {
                        if (latestState.recordState == CameraRecordState.Idle) {
                            viewModel.requestStartRecording(ignoreTimer = true) {
                                latestStart()
                            }
                        }
                    },
                    onHoldEnd = {
                        if (latestState.recordState == CameraRecordState.Recording) {
                            latestStop()
                        }
                    },
                )

                // Right: Undo + Next
                Row(
                    modifier = Modifier.width(84.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.hasClips && state.recordState == CameraRecordState.Idle) {
                        IconButton(
                            onClick = viewModel::undoLastClip,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Backspace,
                                contentDescription = stringResource(R.string.tok_camera_undo),
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(CameraRed)
                                .clickable { viewModel.proceed(onNext) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = stringResource(R.string.tok_studio_next),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }

            if (state.recordState == CameraRecordState.Idle && !state.hasClips) {
                Text(
                    text = stringResource(R.string.tok_camera_hold_hint),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 11.sp,
                )
            }
        }

        // Countdown overlay
        if (state.recordState == CameraRecordState.Countdown) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = viewModel::cancelCountdown),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = state.countdownRemaining.coerceAtLeast(1).toString(),
                        color = Color.White,
                        fontSize = 92.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.tok_camera_countdown_cancel),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp,
                    )
                }
            }
        }

        // Stitching overlay
        if (state.recordState == CameraRecordState.Stitching) {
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
                        .background(CameraSheet)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = stringResource(R.string.tok_camera_stitching),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LinearProgressIndicator(
                        progress = { state.stitchProgress.coerceIn(0f, 1f) },
                        color = CameraRed,
                        trackColor = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                    Text(
                        text = "${(state.stitchProgress * 100).toInt().coerceIn(0, 100)}%",
                        color = CameraMuted,
                        fontSize = 12.sp,
                    )
                    OutlinedButton(onClick = viewModel::cancelStitch) {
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
                .padding(bottom = 120.dp),
        )
    }
}

@Composable
private fun CameraPermissionGate(
    onBack: () -> Unit,
    onRequest: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CameraBg)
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(CameraSheet),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Videocam,
                    contentDescription = null,
                    tint = CameraRed,
                    modifier = Modifier.size(34.dp),
                )
            }
            Text(
                text = stringResource(R.string.tok_camera_perm_title),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.tok_camera_perm_body),
                color = CameraMuted,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onRequest,
                colors = ButtonDefaults.buttonColors(containerColor = CameraRed),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth(0.7f)
                    .height(48.dp),
            ) {
                Text(
                    text = stringResource(R.string.tok_camera_perm_grant),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun SegmentProgressBar(
    segments: List<Float>,
    liveFraction: Float,
    stitchFraction: Float = 0f,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val radius = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.25f),
            cornerRadius = radius,
        )

        var x = 0f
        val gapPx = 2.dp.toPx()

        if (stitchFraction > 0f) {
            val sw = (stitchFraction.coerceAtLeast(0f) * size.width).coerceAtMost(size.width)
            if (sw > 0f) {
                drawRoundRect(
                    color = CameraCyan.copy(alpha = 0.85f),
                    topLeft = Offset(0f, 0f),
                    size = Size(sw, size.height),
                    cornerRadius = radius,
                )
                x += sw
                if (x < size.width) {
                    drawRect(
                        color = Color.White,
                        topLeft = Offset((x - gapPx).coerceAtLeast(0f), 0f),
                        size = Size(gapPx, size.height),
                    )
                }
            }
        }

        segments.forEach { frac ->
            val w = (frac.coerceAtLeast(0f) * size.width).coerceAtMost(size.width - x)
            if (w > 0f) {
                drawRoundRect(
                    color = CameraRed,
                    topLeft = Offset(x, 0f),
                    size = Size(w, size.height),
                    cornerRadius = radius,
                )
                x += w
                if (x < size.width) {
                    drawRect(
                        color = Color.White,
                        topLeft = Offset((x - gapPx).coerceAtLeast(0f), 0f),
                        size = Size(gapPx, size.height),
                    )
                }
            }
        }

        if (liveFraction > 0f && x < size.width) {
            val liveW = (liveFraction * size.width).coerceAtMost(size.width - x)
            drawRoundRect(
                color = CameraCyan,
                topLeft = Offset(x, 0f),
                size = Size(liveW, size.height),
                cornerRadius = radius,
            )
        }
    }
}

@Composable
private fun CameraRailAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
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
                .background(if (active) CameraRed.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SpeedSelectorRow(
    selected: Float,
    onSelect: (Float) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CAMERA_SPEEDS.forEach { speed ->
            val isSelected = speed == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) Color.White else Color.Transparent)
                    .clickable { onSelect(speed) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = formatCameraSpeed(speed),
                    color = if (isSelected) Color.Black else Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun RecordShutterButton(
    isRecording: Boolean,
    enabled: Boolean,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
) {
    val latestOnTap by rememberUpdatedState(onTap)
    val latestHoldStart by rememberUpdatedState(onHoldStart)
    val latestHoldEnd by rememberUpdatedState(onHoldEnd)
    val latestRecording by rememberUpdatedState(isRecording)

    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 34.dp else 64.dp,
        label = "shutterSize",
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 32.dp,
        label = "shutterCorner",
    )

    Box(
        modifier = Modifier
            .size(82.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White, CircleShape)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val downTime = System.currentTimeMillis()
                    var holding = false

                    val up = withTimeoutOrNull(HOLD_THRESHOLD_MS) {
                        waitForUpOrCancellation()
                    }
                    if (up != null) {
                        // Quick tap: toggle recording on/off.
                        latestOnTap()
                    } else if (!latestRecording) {
                        // Held past threshold while idle: record until finger lifts.
                        holding = true
                        latestHoldStart()
                        waitForUpOrCancellation()
                        if (holding) {
                            latestHoldEnd()
                        }
                    } else {
                        // Already recording and user pressed long: wait for release, then stop.
                        val elapsed = System.currentTimeMillis() - downTime
                        if (elapsed >= HOLD_THRESHOLD_MS) {
                            waitForUpOrCancellation()
                            latestOnTap()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(CameraRed),
        )
    }
}
