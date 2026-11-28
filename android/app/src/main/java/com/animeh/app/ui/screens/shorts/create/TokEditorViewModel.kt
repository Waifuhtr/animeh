package com.animeh.app.ui.screens.shorts.create

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.animeh.app.R
import com.animeh.app.data.local.dao.TokDraftDao
import com.animeh.app.data.repository.CoverFrames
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

/** Active editing tool panel in [TokEditorScreen]. */
enum class EditorTool {
    None,
    Text,
    Sticker,
    Filter,
    Cover,
    Voiceover,
}

/** Selected overlay layer on the preview stage. */
sealed interface SelectedLayer {
    data class Text(val index: Int) : SelectedLayer
    data class Sticker(val index: Int) : SelectedLayer
}

@Immutable
data class CoverThumb(
    val timeMs: Long,
    val bitmap: Bitmap,
)

@Immutable
data class TokEditorUiState(
    val sourceUri: String = "",
    val draftId: Long = 0L,
    val draftDescription: String = "",
    val draftPrivacy: String = "everyone",
    val draftAllowComments: Boolean = true,
    val draftAllowStitch: Boolean = true,
    val draftAllowDownload: Boolean = true,
    val draftPublishAt: Long? = null,
    val draftCreatedAt: Long = 0L,
    val durationMs: Long = 0L,
    val videoWidth: Int = DEFAULT_WIDTH,
    val videoHeight: Int = DEFAULT_HEIGHT,
    val edits: TokEdits = TokEdits(),
    val activeTool: EditorTool = EditorTool.None,
    val selectedLayer: SelectedLayer? = null,
    val originalVolumePercent: Int = 100,
    val voiceoverUri: String? = null,
    val voiceoverDurationMs: Long = 0L,
    val isRecordingVoiceover: Boolean = false,
    val voiceoverElapsedMs: Long = 0L,
    val coverThumbs: List<CoverThumb> = emptyList(),
    val selectedCoverFrame: Bitmap? = null,
    val exporting: Boolean = false,
    val exportProgress: Float = 0f,
    val savingDraft: Boolean = false,
    val message: String? = null,
) {
    val originalVolumeGain: Float get() = volumePercentToGain(originalVolumePercent)

    private companion object {
        const val DEFAULT_WIDTH = 720
        const val DEFAULT_HEIGHT = 1280
    }
}

@HiltViewModel
class TokEditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val draftDao: TokDraftDao,
) : ViewModel() {

    private val _state = MutableStateFlow(TokEditorUiState())
    val state: StateFlow<TokEditorUiState> = _state.asStateFlow()

    private var loadedKey: String? = null
    private var exportJob: Job? = null
    private var coverFrameJob: Job? = null
    private var voiceTimerJob: Job? = null
    private var mediaRecorder: MediaRecorder? = null
    private var activeVoiceFile: File? = null
    private var voiceStartedAtMs: Long = 0L

    private fun workspace(): File =
        File(context.cacheDir, WORKSPACE_DIR).apply { mkdirs() }

    /** Loads video metadata, optional saved draft, and cover thumbnails once per input. */
    fun load(videoUri: String, draftId: Long?) {
        val key = "$videoUri|${draftId ?: 0L}"
        if (key == loadedKey) return
        loadedKey = key

        _state.update { it.copy(sourceUri = videoUri, draftId = draftId ?: 0L) }

        viewModelScope.launch {
            var initialEdits = TokEdits()
            if (draftId != null && draftId > 0L) {
                val entity = withContext(Dispatchers.IO) { draftDao.byId(draftId) }
                if (entity != null) {
                    val draft = DraftMapper.fromEntity(entity)
                    initialEdits = draft.edits
                    _state.update {
                        it.copy(
                            draftId = draft.id,
                            draftDescription = draft.description,
                            draftPrivacy = draft.privacy,
                            draftAllowComments = draft.allowComments,
                            draftAllowStitch = draft.allowStitch,
                            draftAllowDownload = draft.allowDownload,
                            draftPublishAt = draft.publishAt,
                            draftCreatedAt = draft.createdAt,
                            edits = draft.edits,
                        )
                    }
                }
            }

            val meta = withContext(Dispatchers.IO) { inspectVideo(videoUri, initialEdits.coverMs) }
            val resolvedCoverMs = if (initialEdits.coverMs >= 0L) {
                clampCoverMs(initialEdits.coverMs, meta.durationMs)
            } else {
                meta.defaultCoverMs
            }

            _state.update { current ->
                current.copy(
                    durationMs = meta.durationMs,
                    videoWidth = meta.width,
                    videoHeight = meta.height,
                    edits = current.edits.copy(coverMs = resolvedCoverMs),
                    selectedCoverFrame = meta.defaultCoverBitmap,
                    coverThumbs = meta.stripThumbs,
                )
            }
        }
    }

    fun selectTool(tool: EditorTool) {
        _state.update { current ->
            val next = if (current.activeTool == tool) EditorTool.None else tool
            current.copy(activeTool = next)
        }
    }

    fun selectLayer(layer: SelectedLayer?) {
        _state.update { it.copy(selectedLayer = layer) }
    }

    /* ── Text layers ─────────────────────────────────────────────────── */

    fun addTextLayer(text: String, color: Int) {
        val clean = text.trim().take(TOK_LAYER_TEXT_MAX)
        if (clean.isEmpty()) return
        _state.update { current ->
            val updated = current.edits.texts + TextLayer(
                text = clean,
                xFrac = 0.5f,
                yFrac = 0.45f,
                scale = 1f,
                color = color,
            )
            current.copy(
                edits = current.edits.copy(texts = updated),
                selectedLayer = SelectedLayer.Text(updated.lastIndex),
                activeTool = EditorTool.None,
            )
        }
    }

    fun updateTextLayer(index: Int, text: String, color: Int, scale: Float) {
        val clean = text.trim().take(TOK_LAYER_TEXT_MAX)
        _state.update { current ->
            val list = current.edits.texts
            if (index !in list.indices) return@update current
            if (clean.isEmpty()) {
                val filtered = list.filterIndexed { i, _ -> i != index }
                return@update current.copy(
                    edits = current.edits.copy(texts = filtered),
                    selectedLayer = null,
                )
            }
            val updated = list.mapIndexed { i, layer ->
                if (i == index) {
                    layer.copy(
                        text = clean,
                        color = color,
                        scale = scale.coerceIn(TOK_LAYER_SCALE_MIN, TOK_LAYER_SCALE_MAX),
                    )
                } else {
                    layer
                }
            }
            current.copy(edits = current.edits.copy(texts = updated))
        }
    }

    fun transformTextLayer(index: Int, dxFrac: Float, dyFrac: Float, scaleFactor: Float) {
        _state.update { current ->
            val list = current.edits.texts
            if (index !in list.indices) return@update current
            val updated = list.mapIndexed { i, layer ->
                if (i == index) {
                    layer.copy(
                        xFrac = (layer.xFrac + dxFrac).coerceIn(0.05f, 0.95f),
                        yFrac = (layer.yFrac + dyFrac).coerceIn(0.08f, 0.92f),
                        scale = (layer.scale * scaleFactor).coerceIn(TOK_LAYER_SCALE_MIN, TOK_LAYER_SCALE_MAX),
                    )
                } else {
                    layer
                }
            }
            current.copy(edits = current.edits.copy(texts = updated))
        }
    }

    fun removeTextLayer(index: Int) {
        _state.update { current ->
            val list = current.edits.texts
            if (index !in list.indices) return@update current
            current.copy(
                edits = current.edits.copy(texts = list.filterIndexed { i, _ -> i != index }),
                selectedLayer = null,
            )
        }
    }

    /* ── Emoji sticker layers ────────────────────────────────────────── */

    fun addSticker(emoji: String) {
        if (emoji.isBlank()) return
        _state.update { current ->
            val updated = current.edits.stickers + StickerLayer(
                emoji = emoji,
                xFrac = 0.5f,
                yFrac = 0.5f,
                scale = 1f,
            )
            current.copy(
                edits = current.edits.copy(stickers = updated),
                selectedLayer = SelectedLayer.Sticker(updated.lastIndex),
                activeTool = EditorTool.None,
            )
        }
    }

    fun transformSticker(index: Int, dxFrac: Float, dyFrac: Float, scaleFactor: Float) {
        _state.update { current ->
            val list = current.edits.stickers
            if (index !in list.indices) return@update current
            val updated = list.mapIndexed { i, layer ->
                if (i == index) {
                    layer.copy(
                        xFrac = (layer.xFrac + dxFrac).coerceIn(0.05f, 0.95f),
                        yFrac = (layer.yFrac + dyFrac).coerceIn(0.08f, 0.92f),
                        scale = (layer.scale * scaleFactor).coerceIn(TOK_LAYER_SCALE_MIN, TOK_LAYER_SCALE_MAX),
                    )
                } else {
                    layer
                }
            }
            current.copy(edits = current.edits.copy(stickers = updated))
        }
    }

    fun removeSticker(index: Int) {
        _state.update { current ->
            val list = current.edits.stickers
            if (index !in list.indices) return@update current
            current.copy(
                edits = current.edits.copy(stickers = list.filterIndexed { i, _ -> i != index }),
                selectedLayer = null,
            )
        }
    }

    /* ── Filter ──────────────────────────────────────────────────────── */

    fun selectFilter(filter: TokFilter) {
        _state.update { it.copy(edits = it.edits.copy(filter = filter)) }
    }

    /* ── Cover frame & text ──────────────────────────────────────────── */

    fun setCoverMs(ms: Long) {
        val current = _state.value
        val clamped = clampCoverMs(ms, current.durationMs)
        _state.update { it.copy(edits = it.edits.copy(coverMs = clamped)) }

        coverFrameJob?.cancel()
        coverFrameJob = viewModelScope.launch {
            delay(80L)
            val bitmap = withContext(Dispatchers.IO) {
                extractSingleFrame(current.sourceUri, clamped.coerceAtLeast(0L) * 1_000L)
            }
            if (bitmap != null) {
                _state.update { stateNow ->
                    val old = stateNow.selectedCoverFrame
                    if (old != null && stateNow.coverThumbs.none { it.bitmap === old }) {
                        old.recycle()
                    }
                    stateNow.copy(selectedCoverFrame = bitmap)
                }
            }
        }
    }

    fun setCoverText(text: String) {
        val trimmed = text.take(TOK_COVER_TEXT_MAX)
        _state.update { it.copy(edits = it.edits.copy(coverText = trimmed)) }
    }

    /* ── Voiceover & audio volume ────────────────────────────────────── */

    fun setOriginalVolume(percent: Int) {
        _state.update { it.copy(originalVolumePercent = percent.coerceIn(0, 100)) }
    }

    fun startVoiceoverRecording() {
        if (_state.value.isRecordingVoiceover) return
        val file = File(workspace(), "voiceover-${System.currentTimeMillis()}.m4a")
        val started = runCatching {
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44_100)
            recorder.setAudioEncodingBitRate(128_000)
            recorder.setOutputFile(file.absolutePath)
            recorder.prepare()
            recorder.start()
            mediaRecorder = recorder
            activeVoiceFile = file
            voiceStartedAtMs = System.currentTimeMillis()
            true
        }.getOrDefault(false)

        if (!started) {
            releaseRecorder()
            file.delete()
            _state.update { it.copy(message = context.getString(R.string.tok_editor_voice_failed)) }
            return
        }

        _state.update { it.copy(isRecordingVoiceover = true, voiceoverElapsedMs = 0L) }
        voiceTimerJob?.cancel()
        voiceTimerJob = viewModelScope.launch {
            while (_state.value.isRecordingVoiceover) {
                delay(100L)
                val elapsed = (System.currentTimeMillis() - voiceStartedAtMs).coerceAtLeast(0L)
                _state.update { it.copy(voiceoverElapsedMs = elapsed) }
                val cap = _state.value.durationMs
                if (cap > 0L && elapsed >= cap) {
                    stopVoiceoverRecording()
                    break
                }
            }
        }
    }

    fun stopVoiceoverRecording() {
        if (!_state.value.isRecordingVoiceover) return
        voiceTimerJob?.cancel()
        voiceTimerJob = null

        val elapsed = (System.currentTimeMillis() - voiceStartedAtMs).coerceAtLeast(0L)
        val file = activeVoiceFile
        val stoppedOk = runCatching {
            mediaRecorder?.stop()
            true
        }.getOrDefault(false)
        releaseRecorder()
        activeVoiceFile = null

        if (stoppedOk && file != null && file.isFile && file.length() > 0L && elapsed >= 250L) {
            deletePreviousVoiceover(_state.value.voiceoverUri)
            _state.update {
                it.copy(
                    isRecordingVoiceover = false,
                    voiceoverUri = Uri.fromFile(file).toString(),
                    voiceoverDurationMs = elapsed,
                    voiceoverElapsedMs = 0L,
                )
            }
        } else {
            file?.delete()
            _state.update {
                it.copy(
                    isRecordingVoiceover = false,
                    voiceoverElapsedMs = 0L,
                    message = if (!stoppedOk) context.getString(R.string.tok_editor_voice_failed) else it.message,
                )
            }
        }
    }

    fun removeVoiceover() {
        deletePreviousVoiceover(_state.value.voiceoverUri)
        _state.update { it.copy(voiceoverUri = null, voiceoverDurationMs = 0L) }
    }

    /* ── Save draft ──────────────────────────────────────────────────── */

    fun saveDraft() {
        val current = _state.value
        if (current.savingDraft || current.sourceUri.isBlank()) return
        _state.update { it.copy(savingDraft = true) }

        viewModelScope.launch {
            val savedId = withContext(Dispatchers.IO) {
                runCatching {
                    val parsed = Uri.parse(current.sourceUri)
                    if (parsed.scheme == "content") {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                parsed,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                            )
                        }
                    }
                    val draft = TokDraft(
                        id = current.draftId,
                        sourceUri = current.sourceUri,
                        description = current.draftDescription,
                        privacy = current.draftPrivacy,
                        allowComments = current.draftAllowComments,
                        allowStitch = current.draftAllowStitch,
                        allowDownload = current.draftAllowDownload,
                        edits = current.edits.normalized(),
                        publishAt = current.draftPublishAt,
                        createdAt = current.draftCreatedAt,
                    )
                    val entity = DraftMapper.toEntity(draft)
                    val rowId = draftDao.upsert(entity)
                    if (current.draftId > 0L) current.draftId else rowId
                }.getOrNull()
            }

            if (savedId != null) {
                _state.update {
                    it.copy(
                        draftId = savedId,
                        savingDraft = false,
                        message = context.getString(R.string.tok_editor_draft_saved),
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        savingDraft = false,
                        message = context.getString(R.string.tok_editor_draft_failed),
                    )
                }
            }
        }
    }

    /* ── Export ("İleri") ────────────────────────────────────────────── */

    fun exportAndProceed(onComplete: (outputUri: String, edits: TokEdits) -> Unit) {
        val current = _state.value
        if (current.exporting || current.sourceUri.isBlank()) return
        if (current.isRecordingVoiceover) stopVoiceoverRecording()

        val decision = decideEditorExport(
            sourceUri = current.sourceUri,
            edits = current.edits,
            originalVolumePercent = current.originalVolumePercent,
            voiceoverUri = current.voiceoverUri,
        )

        when (decision) {
            is EditorExportDecision.PassThrough -> {
                onComplete(decision.uri, decision.edits)
            }
            is EditorExportDecision.Encode -> {
                _state.update { it.copy(exporting = true, exportProgress = 0f, selectedLayer = null) }
                exportJob?.cancel()
                exportJob = viewModelScope.launch {
                    val outFile = File(workspace(), "edited-${System.currentTimeMillis()}.mp4")
                    val ok = runExportTransformer(
                        decision = decision,
                        width = current.videoWidth,
                        height = current.videoHeight,
                        outputFile = outFile,
                        onProgress = { p -> _state.update { it.copy(exportProgress = p) } },
                    )
                    if (ok && outFile.isFile && outFile.length() > 0L) {
                        _state.update { it.copy(exporting = false, exportProgress = 1f) }
                        onComplete(Uri.fromFile(outFile).toString(), decision.edits)
                    } else {
                        outFile.delete()
                        _state.update {
                            it.copy(
                                exporting = false,
                                exportProgress = 0f,
                                message = context.getString(R.string.tok_editor_export_failed),
                            )
                        }
                    }
                }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _state.update { it.copy(exporting = false, exportProgress = 0f) }
    }

    fun messageShown() {
        _state.update { it.copy(message = null) }
    }

    fun postMessage(text: String) {
        _state.update { it.copy(message = text) }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runExportTransformer(
        decision: EditorExportDecision.Encode,
        width: Int,
        height: Int,
        outputFile: File,
        onProgress: (Float) -> Unit,
    ): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            suspendCancellableCoroutine { cont ->
                val videoEffects = decision.edits.toEffects(width, height)
                val muteOriginal = decision.originalGain <= 0.001f
                val audioProcessors: List<AudioProcessor> = if (!muteOriginal && decision.originalGain < 0.999f) {
                    listOf(GainAudioProcessor(decision.originalGain))
                } else {
                    emptyList()
                }

                val mainEdited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(decision.sourceUri)))
                    .setRemoveAudio(muteOriginal)
                    .setEffects(Effects(audioProcessors, videoEffects))
                    .build()

                val sequences = mutableListOf(EditedMediaItemSequence(listOf(mainEdited)))
                val voiceUri = decision.voiceoverUri
                if (!voiceUri.isNullOrBlank()) {
                    val voiceEdited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(voiceUri)))
                        .setRemoveVideo(true)
                        .build()
                    sequences += EditedMediaItemSequence(listOf(voiceEdited))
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

    /* ── Metadata & cover thumbnails (Dispatchers.IO) ────────────────── */

    private data class VideoInspection(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val defaultCoverMs: Long,
        val defaultCoverBitmap: Bitmap?,
        val stripThumbs: List<CoverThumb>,
    )

    private fun inspectVideo(uriString: String, requestedCoverMs: Long): VideoInspection {
        val retriever = MediaMetadataRetriever()
        return try {
            if (!setRetrieverSource(retriever, uriString)) {
                return VideoInspection(0L, 720, 1280, -1L, null, emptyList())
            }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 720
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 1280
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val (w, h) = if (rotation == 90 || rotation == 270) rawH to rawW else rawW to rawH

            // Default non-dark cover frame via CoverFrames rule.
            val (coverMs, coverBitmap) = if (requestedCoverMs >= 0L) {
                val frame = runCatching {
                    retriever.getFrameAtTime(requestedCoverMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull()?.let { scaleThumb(it, COVER_PREVIEW_EDGE) }
                requestedCoverMs to frame
            } else {
                pickDefaultCover(retriever, durationMs * 1_000L)
            }

            // Build timeline strip thumbnails.
            val thumbs = mutableListOf<CoverThumb>()
            if (durationMs > 0L) {
                for (i in 0 until STRIP_COUNT) {
                    val tMs = (durationMs * i / STRIP_COUNT.coerceAtLeast(1))
                    val raw = runCatching {
                        retriever.getFrameAtTime(tMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull() ?: continue
                    thumbs += CoverThumb(tMs, scaleThumb(raw, STRIP_THUMB_EDGE))
                }
            }

            VideoInspection(
                durationMs = durationMs,
                width = w.coerceAtLeast(1),
                height = h.coerceAtLeast(1),
                defaultCoverMs = coverMs,
                defaultCoverBitmap = coverBitmap,
                stripThumbs = thumbs,
            )
        } catch (_: Exception) {
            VideoInspection(0L, 720, 1280, -1L, null, emptyList())
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun pickDefaultCover(retriever: MediaMetadataRetriever, durationUs: Long): Pair<Long, Bitmap?> {
        val moments = CoverFrames.momentsUs(durationUs)
        var bestMs = 0L
        var bestFrame: Bitmap? = null
        var bestLuma = -1f

        for (atUs in moments) {
            val frame = runCatching {
                retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull() ?: continue

            val luma = CoverFrames.meanLuma(frame)
            if (luma >= CoverFrames.DARK_LUMA) {
                bestFrame?.recycle()
                return (atUs / 1_000L) to scaleThumb(frame, COVER_PREVIEW_EDGE)
            }
            if (luma > bestLuma) {
                bestFrame?.recycle()
                bestFrame = frame
                bestLuma = luma
                bestMs = atUs / 1_000L
            } else {
                frame.recycle()
            }
        }
        return bestMs to bestFrame?.let { scaleThumb(it, COVER_PREVIEW_EDGE) }
    }

    private fun extractSingleFrame(uriString: String, timeUs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            if (!setRetrieverSource(retriever, uriString)) return null
            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            scaleThumb(raw, COVER_PREVIEW_EDGE)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun setRetrieverSource(retriever: MediaMetadataRetriever, uriString: String): Boolean {
        val uri = Uri.parse(uriString)
        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            retriever.setDataSource(uri.path)
            return true
        }
        val fd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull() ?: return false
        fd.use { handle ->
            retriever.setDataSource(handle.fileDescriptor)
        }
        return true
    }

    private fun scaleThumb(source: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(source.width, source.height)
        if (longest <= maxEdge || longest <= 0) return source
        val factor = maxEdge.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(
            source,
            (source.width * factor).toInt().coerceAtLeast(1),
            (source.height * factor).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== source) source.recycle()
        return scaled
    }

    private fun deletePreviousVoiceover(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") uri.path?.let { File(it).delete() }
        }
    }

    private fun releaseRecorder() {
        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
    }

    override fun onCleared() {
        exportJob?.cancel()
        coverFrameJob?.cancel()
        voiceTimerJob?.cancel()
        releaseRecorder()
        val snap = _state.value
        snap.coverThumbs.forEach { runCatching { it.bitmap.recycle() } }
        snap.selectedCoverFrame?.let { frame ->
            if (!frame.isRecycled) runCatching { frame.recycle() }
        }
        super.onCleared()
    }

    private companion object {
        const val WORKSPACE_DIR = "tok-editor"
        const val PROGRESS_POLL_MS = 250L
        const val STRIP_COUNT = 8
        const val STRIP_THUMB_EDGE = 160
        const val COVER_PREVIEW_EDGE = 420
    }
}
