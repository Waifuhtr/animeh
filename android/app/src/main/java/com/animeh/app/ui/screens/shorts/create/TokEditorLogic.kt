package com.animeh.app.ui.screens.shorts.create

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Text swatch palette for [TokEditorScreen]. */
val TOK_TEXT_COLORS: List<Int> = listOf(
    0xFFFFFFFF.toInt(), // White
    0xFF000000.toInt(), // Black
    0xFFFE2C55.toInt(), // Tok Red
    0xFF25F4EE.toInt(), // Tok Cyan
    0xFFFFD60A.toInt(), // Yellow
    0xFF34C759.toInt(), // Green
    0xFFBF5AF2.toInt(), // Purple
    0xFFFF9F0A.toInt(), // Orange
)

/** Curated emoji set for quick sticker placement in [TokEditorScreen]. */
val TOK_EDITOR_EMOJIS: List<String> = listOf(
    "🔥", "😂", "❤️", "✨", "😍", "😭",
    "👏", "🎉", "⚡", "🌸", "💫", "😎",
    "🤯", "🙌", "💯", "🎵", "👀", "🫶",
    "😈", "🥺", "⭐", "💥", "🍿", "🎬",
)

/** Output decision when leaving the editor screen. */
sealed interface EditorExportDecision {
    data class PassThrough(
        val uri: String,
        val edits: TokEdits,
    ) : EditorExportDecision

    data class Encode(
        val sourceUri: String,
        val edits: TokEdits,
        val originalGain: Float,
        val voiceoverUri: String?,
    ) : EditorExportDecision
}

/** Maps a 0–100 integer volume slider percentage to a linear 0f..1f audio gain. */
fun volumePercentToGain(percent: Int): Float =
    percent.coerceIn(0, 100) / 100f

/** Clamps a cover timestamp to valid video bounds; returns -1 when duration is unknown. */
fun clampCoverMs(ms: Long, durationMs: Long): Long {
    if (durationMs <= 0L) return if (ms < 0L) -1L else ms
    if (ms < 0L) return -1L
    return ms.coerceIn(0L, durationMs)
}

/**
 * Whether leaving the editor requires Media3 Transformer re-encoding.
 * Cover changes never require re-encoding; pixel edits, volume attenuation,
 * or an added voiceover track do.
 */
fun needsEditorEncode(
    edits: TokEdits,
    originalVolumePercent: Int = 100,
    voiceoverUri: String? = null,
): Boolean {
    val normalized = edits.normalized()
    val volumeChanged = originalVolumePercent.coerceIn(0, 100) < 100
    val hasVoiceover = !voiceoverUri.isNullOrBlank()
    return normalized.needsEncode || volumeChanged || hasVoiceover
}

/** Computes whether [TokEditorScreen] can pass through the original file or must encode. */
fun decideEditorExport(
    sourceUri: String,
    edits: TokEdits,
    originalVolumePercent: Int = 100,
    voiceoverUri: String? = null,
): EditorExportDecision {
    val normalized = edits.normalized()
    val clampedVol = originalVolumePercent.coerceIn(0, 100)
    val cleanVoice = voiceoverUri?.takeIf { it.isNotBlank() }

    if (!needsEditorEncode(normalized, clampedVol, cleanVoice)) {
        return EditorExportDecision.PassThrough(sourceUri, normalized)
    }

    return EditorExportDecision.Encode(
        sourceUri = sourceUri,
        edits = normalized,
        originalGain = volumePercentToGain(clampedVol),
        voiceoverUri = cleanVoice,
    )
}

/**
 * Simple PCM 16-bit audio gain processor for scaling the original video audio
 * during Media3 Transformer export (0f..1f).
 */
@OptIn(UnstableApi::class)
class GainAudioProcessor(gain: Float) : BaseAudioProcessor() {

    private val clampedGain: Float = gain.coerceIn(0f, 1f)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return if (clampedGain == 1f) {
            AudioProcessor.AudioFormat.NOT_SET
        } else {
            inputAudioFormat
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val position = inputBuffer.position()
        val limit = inputBuffer.limit()
        val byteCount = limit - position
        if (byteCount <= 0) return

        val output = replaceOutputBuffer(byteCount)
        var offset = position
        while (offset + 1 < limit) {
            val lo = inputBuffer.get(offset).toInt() and 0xFF
            val hi = inputBuffer.get(offset + 1).toInt()
            val sample = (hi shl 8) or lo
            val scaled = (sample * clampedGain).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output.put((scaled and 0xFF).toByte())
            output.put(((scaled shr 8) and 0xFF).toByte())
            offset += 2
        }
        inputBuffer.position(limit)
        output.flip()
    }
}
