package com.animeh.app.ui.screens.shorts.create

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.animeh.app.R
import com.animeh.app.core.AppResult
import com.animeh.app.data.repository.ShortsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.resume

@Immutable
data class TokCameraUiState(
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val flashEnabled: Boolean = false,
    val selectedSpeed: Float = 1f,
    val showSpeedBar: Boolean = true,
    /** 0 = off, 3 = 3s, 10 = 10s. */
    val timerSeconds: Int = 0,
    val countdownRemaining: Int = 0,
    val recordState: CameraRecordState = CameraRecordState.Idle,
    val clips: List<RecordedClip> = emptyList(),
    val segments: List<Float> = emptyList(),
    val totalMs: Long = 0L,
    val maxMs: Long = TOK_MAX_VIDEO_MS,
    val currentClipElapsedMs: Long = 0L,
    val stitchProgress: Float = 0f,
    val soundTitle: String? = null,
    val soundAudioPath: String? = null,
    val stitchCut: StitchCut? = null,
    val stitchSourceUrl: String? = null,
    val stitchSourceCreator: String? = null,
    val message: String? = null,
) {
    val hasClips: Boolean get() = clips.isNotEmpty()
    val isBackCamera: Boolean get() = lensFacing == CameraSelector.LENS_FACING_BACK
    val isStitchMode: Boolean get() = stitchCut != null && !stitchSourceUrl.isNullOrBlank()
    val stitchPrefixMs: Long get() = if (isStitchMode) (stitchCut?.lengthMs ?: 0L).coerceAtLeast(0L) else 0L
    val stitchPrefixFraction: Float
        get() = if (isStitchMode && maxMs > 0L) (stitchPrefixMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f) else 0f
    val remainingMs: Long get() = (maxMs - totalMs).coerceAtLeast(0L)
    val liveSegmentFraction: Float
        get() {
            if (recordState != CameraRecordState.Recording || maxMs <= 0L) return 0f
            val effective = if (selectedSpeed > 0f) (currentClipElapsedMs / selectedSpeed) else currentClipElapsedMs.toFloat()
            return (effective / maxMs.toFloat()).coerceIn(0f, (remainingMs.toFloat() / maxMs.toFloat()).coerceAtLeast(0f))
        }
}

@HiltViewModel
class TokCameraViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shortsRepository: ShortsRepository,
) : ViewModel() {

    private var clipStack = ClipStack(TOK_MAX_VIDEO_MS)
    private val recordMachine = CameraRecordMachine()

    private val _state = MutableStateFlow(TokCameraUiState())
    val state: StateFlow<TokCameraUiState> = _state.asStateFlow()

    private var countdownJob: Job? = null
    private var stitchJob: Job? = null
    private var loadedSoundId: Long? = null
    private var configuredStitchKey: String? = null

    private fun workspace(): File =
        File(context.cacheDir, WORKSPACE_DIR).apply { mkdirs() }

    /**
     * Configures optional E4 Stitch prefix (source video URL + 1–5s cut).
     * Reserves the source cut length out of the 180s total video cap.
     */
    fun configureStitch(
        cut: StitchCut?,
        sourceUrl: String?,
        sourceCreator: String? = null,
    ) {
        val cleanUrl = sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
        val activeCut = if (cut != null && cleanUrl != null && cut.lengthMs > 0L) cut else null
        val key = "${cleanUrl.orEmpty()}|${activeCut?.startMs ?: -1L}|${activeCut?.endMs ?: -1L}"
        if (key == configuredStitchKey) return
        configuredStitchKey = key

        val budgetMs = if (activeCut != null) stitchRemainingBudgetMs(activeCut, TOK_MAX_VIDEO_MS) else TOK_MAX_VIDEO_MS
        clipStack = ClipStack(budgetMs)
        _state.update {
            it.copy(
                stitchCut = activeCut,
                stitchSourceUrl = cleanUrl,
                stitchSourceCreator = sourceCreator?.trim()?.takeIf { name -> name.isNotEmpty() },
                clips = emptyList(),
                segments = emptyList(),
                totalMs = activeCut?.lengthMs ?: 0L,
                maxMs = TOK_MAX_VIDEO_MS,
                currentClipElapsedMs = 0L,
            )
        }
    }

    /** Loads optional sound metadata and extracts audio track to cache for playback + replacement. */
    fun loadSound(soundId: Long?) {
        if (soundId == null || soundId <= 0L || soundId == loadedSoundId) return
        loadedSoundId = soundId

        viewModelScope.launch {
            val result = shortsRepository.soundPage(soundId)
            if (result is AppResult.Success) {
                val title = result.data.sound.title.takeIf { it.isNotBlank() }
                val sourceUrl = result.data.items.firstOrNull { it.videoUrl.isNotBlank() }?.videoUrl
                _state.update { it.copy(soundTitle = title) }
                if (!sourceUrl.isNullOrBlank()) {
                    extractSoundAudio(sourceUrl)
                }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun extractSoundAudio(sourceUrl: String) {
        val outFile = File(workspace(), "sound-${System.currentTimeMillis()}.m4a")
        val ok = withContext(Dispatchers.Main) {
            runCatching {
                suspendCancellableCoroutine { cont ->
                    val edited = EditedMediaItem.Builder(MediaItem.fromUri(sourceUrl))
                        .setRemoveVideo(true)
                        .build()
                    val transformer = Transformer.Builder(context)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(true)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                if (cont.isActive) cont.resume(false)
                            }
                        })
                        .build()
                    cont.invokeOnCancellation {
                        Handler(Looper.getMainLooper()).post {
                            runCatching { transformer.cancel() }
                            outFile.delete()
                        }
                    }
                    transformer.start(edited, outFile.absolutePath)
                }
            }.getOrDefault(false)
        }

        if (ok && outFile.isFile && outFile.length() > 0L) {
            _state.update { it.copy(soundAudioPath = outFile.absolutePath) }
        } else {
            outFile.delete()
        }
    }

    fun toggleLens() {
        if (!recordMachine.canSwitchCamera) return
        _state.update { current ->
            val next = if (current.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            current.copy(
                lensFacing = next,
                flashEnabled = if (next == CameraSelector.LENS_FACING_FRONT) false else current.flashEnabled,
            )
        }
    }

    fun toggleFlash() {
        _state.update { current ->
            if (!current.isBackCamera) current else current.copy(flashEnabled = !current.flashEnabled)
        }
    }

    fun toggleSpeedBar() {
        if (!recordMachine.canEditSettings) return
        _state.update { it.copy(showSpeedBar = !it.showSpeedBar) }
    }

    fun selectSpeed(speed: Float) {
        if (!recordMachine.canEditSettings || speed !in CAMERA_SPEEDS) return
        _state.update { it.copy(selectedSpeed = speed) }
    }

    fun cycleTimer() {
        if (!recordMachine.canEditSettings) return
        _state.update { current ->
            val options = listOf(0) + TOK_TIMER_SECONDS
            val idx = options.indexOf(current.timerSeconds)
            val next = options[(idx + 1) % options.size]
            current.copy(timerSeconds = next)
        }
    }

    /** Creates a cache output file for the next recorded camera clip. */
    fun createClipOutputFile(): File =
        File(workspace(), "clip-${System.currentTimeMillis()}.mp4")

    /**
     * Begins countdown if a timer is configured, or immediately signals [onStartRecordingNow].
     * Ignored if the 180s limit is already reached.
     */
    fun requestStartRecording(ignoreTimer: Boolean, onStartRecordingNow: () -> Unit) {
        if (clipStack.remainingMs <= MIN_REMAINING_MS) {
            postMessage(context.getString(R.string.tok_camera_limit_reached))
            return
        }
        val timer = if (ignoreTimer) 0 else _state.value.timerSeconds
        if (timer > 0) {
            if (!recordMachine.startCountdown(timer)) return
            _state.update {
                it.copy(
                    recordState = recordMachine.state,
                    countdownRemaining = recordMachine.countdownSecondsLeft,
                )
            }
            countdownJob?.cancel()
            countdownJob = viewModelScope.launch {
                while (recordMachine.state == CameraRecordState.Countdown) {
                    delay(1_000L)
                    val ready = recordMachine.tickCountdown()
                    _state.update { it.copy(countdownRemaining = recordMachine.countdownSecondsLeft) }
                    if (ready) {
                        onStartRecordingNow()
                        break
                    }
                }
            }
        } else {
            onStartRecordingNow()
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        if (recordMachine.cancelCountdown()) {
            _state.update {
                it.copy(recordState = recordMachine.state, countdownRemaining = 0)
            }
        }
    }

    fun onRecordingStarted() {
        if (!recordMachine.startRecording()) return
        _state.update {
            it.copy(
                recordState = recordMachine.state,
                countdownRemaining = 0,
                currentClipElapsedMs = 0L,
            )
        }
    }

    /** Updates active recording duration; returns true if the 180s cap has been reached. */
    fun onRecordingTick(elapsedMs: Long): Boolean {
        _state.update { it.copy(currentClipElapsedMs = elapsedMs) }
        val speed = _state.value.selectedSpeed
        val effective = if (speed > 0f) (elapsedMs / speed).toLong() else elapsedMs
        return effective >= clipStack.remainingMs
    }

    fun onRecordingFinalized(file: File, durationMs: Long, hadError: Boolean) {
        recordMachine.finishRecording()
        if (hadError || durationMs <= 0L || !file.isFile || file.length() <= 0L) {
            file.delete()
            _state.update {
                it.copy(
                    recordState = recordMachine.state,
                    currentClipElapsedMs = 0L,
                    message = if (hadError) context.getString(R.string.tok_camera_record_failed) else it.message,
                )
            }
            return
        }

        val speed = _state.value.selectedSpeed
        val clampedDurationMs = clampClipDurationForRemaining(durationMs, speed, clipStack.remainingMs)
        val clip = RecordedClip(
            uri = Uri.fromFile(file).toString(),
            durationMs = clampedDurationMs,
            speed = speed,
        )
        val added = clipStack.push(clip)
        if (!added) {
            file.delete()
        }
        syncClipsState(
            message = if (!added) context.getString(R.string.tok_camera_limit_reached) else null,
        )
    }

    fun undoLastClip() {
        if (!recordMachine.canUndo) return
        val removed = clipStack.undo() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val uri = Uri.parse(removed.uri)
                if (uri.scheme == "file") uri.path?.let { File(it).delete() }
            }
        }
        syncClipsState()
    }

    /**
     * Proceeds to the editor. In Stitch mode, always encodes source cut + recorded clips
     * sequentially via Media3 Transformer. Otherwise passes through directly if
     * [ClipStack.needsEncode] is false (and no replacement sound is attached).
     */
    fun proceed(onReady: (videoUri: String) -> Unit) {
        if (!recordMachine.canProceed(clipStack.clips.isNotEmpty())) return

        val snapshot = _state.value
        if (snapshot.isStitchMode) {
            val stitchDecision = decideStitchExport(
                sourceShortId = 1L,
                sourceUrl = snapshot.stitchSourceUrl,
                cut = snapshot.stitchCut,
                clips = clipStack.clips,
            )
            val plan = (stitchDecision as? StitchExportDecision.Export)?.plan ?: return
            startExportJob(
                clips = plan.clips,
                replaceAudioPath = null,
                stitchSourceUrl = plan.sourceUrl,
                stitchCut = plan.cut,
                onReady = onReady,
            )
            return
        }

        when (val decision = decideCameraExport(clipStack, snapshot.soundAudioPath)) {
            CameraExportDecision.None -> return
            is CameraExportDecision.PassThrough -> {
                onReady(decision.uri)
            }
            is CameraExportDecision.Stitch -> {
                startExportJob(
                    clips = decision.clips,
                    replaceAudioPath = decision.replaceAudioPath,
                    stitchSourceUrl = null,
                    stitchCut = null,
                    onReady = onReady,
                )
            }
        }
    }

    private fun startExportJob(
        clips: List<RecordedClip>,
        replaceAudioPath: String?,
        stitchSourceUrl: String?,
        stitchCut: StitchCut?,
        onReady: (videoUri: String) -> Unit,
    ) {
        if (!recordMachine.startStitching(true)) return
        _state.update { it.copy(recordState = recordMachine.state, stitchProgress = 0f) }

        stitchJob?.cancel()
        stitchJob = viewModelScope.launch {
            val outFile = File(workspace(), "stitched-${System.currentTimeMillis()}.mp4")
            val success = runStitchTransformer(
                clips = clips,
                replaceAudioPath = replaceAudioPath,
                stitchSourceUrl = stitchSourceUrl,
                stitchCut = stitchCut,
                outputFile = outFile,
                onProgress = { progress ->
                    _state.update { it.copy(stitchProgress = progress) }
                },
            )
            recordMachine.finishStitching()
            if (success && outFile.isFile && outFile.length() > 0L) {
                _state.update { it.copy(recordState = recordMachine.state, stitchProgress = 1f) }
                onReady(Uri.fromFile(outFile).toString())
            } else {
                outFile.delete()
                _state.update {
                    it.copy(
                        recordState = recordMachine.state,
                        stitchProgress = 0f,
                        message = context.getString(R.string.tok_camera_stitch_failed),
                    )
                }
            }
        }
    }

    fun cancelStitch() {
        stitchJob?.cancel()
        stitchJob = null
        recordMachine.resetToIdle()
        _state.update { it.copy(recordState = recordMachine.state, stitchProgress = 0f) }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    fun postMessage(text: String) {
        _state.update { it.copy(message = text) }
    }

    private fun syncClipsState(message: String? = null) {
        _state.update { current ->
            val prefixMs = current.stitchPrefixMs
            val totalCap = current.maxMs.coerceAtLeast(1L)
            current.copy(
                recordState = recordMachine.state,
                clips = clipStack.clips,
                segments = clipStack.clips.map { it.effectiveMs.toFloat() / totalCap.toFloat() },
                totalMs = prefixMs + clipStack.totalMs,
                currentClipElapsedMs = 0L,
                message = message ?: current.message,
            )
        }
    }

    private fun clampClipDurationForRemaining(durationMs: Long, speed: Float, remainingMs: Long): Long {
        if (speed <= 0f) return durationMs
        val effective = (durationMs / speed).toLong()
        if (effective <= remainingMs) return durationMs
        val maxRaw = (remainingMs * speed).toLong().coerceAtLeast(1L)
        return minOf(durationMs, maxRaw)
    }

    @OptIn(UnstableApi::class)
    private suspend fun runStitchTransformer(
        clips: List<RecordedClip>,
        replaceAudioPath: String?,
        stitchSourceUrl: String?,
        stitchCut: StitchCut?,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            suspendCancellableCoroutine { cont ->
                val hasReplacementAudio = !replaceAudioPath.isNullOrBlank() && File(replaceAudioPath).isFile
                val editedItems = mutableListOf<EditedMediaItem>()

                if (!stitchSourceUrl.isNullOrBlank() && stitchCut != null && stitchCut.lengthMs > 0L) {
                    val clippedSource = MediaItem.Builder()
                        .setUri(Uri.parse(stitchSourceUrl))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(stitchCut.startMs.coerceAtLeast(0L))
                                .setEndPositionMs(stitchCut.endMs.coerceAtLeast(stitchCut.startMs + 1L))
                                .build()
                        )
                        .build()
                    editedItems += EditedMediaItem.Builder(clippedSource).build()
                }

                clips.forEach { clip ->
                    val videoEffects = mutableListOf<Effect>()
                    val audioProcessors = mutableListOf<AudioProcessor>()
                    if (clip.speed != 1f) {
                        videoEffects += SpeedChangeEffect(clip.speed)
                        if (!hasReplacementAudio) {
                            audioProcessors += SonicAudioProcessor().apply { setSpeed(clip.speed) }
                        }
                    }
                    editedItems += EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(clip.uri)))
                        .setRemoveAudio(hasReplacementAudio)
                        .setEffects(Effects(audioProcessors, videoEffects))
                        .build()
                }

                val sequences = mutableListOf(EditedMediaItemSequence(editedItems))
                if (hasReplacementAudio && replaceAudioPath != null) {
                    val totalMs = clips.sumOf { it.effectiveMs }.coerceAtLeast(1_000L)
                    val audioItem = MediaItem.Builder()
                        .setUri(Uri.fromFile(File(replaceAudioPath)))
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(0L)
                                .setEndPositionMs(totalMs)
                                .build()
                        )
                        .build()
                    val audioEdited = EditedMediaItem.Builder(audioItem)
                        .setRemoveVideo(true)
                        .build()
                    sequences += EditedMediaItemSequence(listOf(audioEdited))
                }

                val composition = Composition.Builder(sequences).build()
                val progressHolder = ProgressHolder()
                val poller = Handler(Looper.getMainLooper())

                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            poller.removeCallbacksAndMessages(null)
                            onProgress(1f)
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            poller.removeCallbacksAndMessages(null)
                            if (cont.isActive) cont.resume(false)
                        }
                    })
                    .build()

                val tick = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        if (transformer.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(progressHolder.progress / 100f)
                        }
                        poller.postDelayed(this, PROGRESS_POLL_MS)
                    }
                }

                cont.invokeOnCancellation {
                    Handler(Looper.getMainLooper()).post {
                        poller.removeCallbacksAndMessages(null)
                        runCatching { transformer.cancel() }
                        outputFile.delete()
                    }
                }

                transformer.start(composition, outputFile.absolutePath)
                poller.postDelayed(tick, PROGRESS_POLL_MS)
            }
        }.getOrDefault(false)
    }

    override fun onCleared() {
        countdownJob?.cancel()
        stitchJob?.cancel()
        super.onCleared()
    }

    private companion object {
        const val WORKSPACE_DIR = "tok-camera"
        const val PROGRESS_POLL_MS = 250L
        const val MIN_REMAINING_MS = 300L
    }
}
