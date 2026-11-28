package com.animeh.app.ui.screens.shorts.create

import java.util.Locale

/** Recording lifecycle state machine for [TokCameraScreen]. */
enum class CameraRecordState {
    Idle,
    Countdown,
    Recording,
    Stitching,
}

/** Output decision when leaving the camera screen with recorded clips. */
sealed interface CameraExportDecision {
    data object None : CameraExportDecision
    data class PassThrough(val uri: String) : CameraExportDecision
    data class Stitch(val clips: List<RecordedClip>, val replaceAudioPath: String?) : CameraExportDecision
}

/**
 * Pure state machine governing camera recording transitions.
 * Kept free of Android/CameraX dependencies so transitions can be unit tested directly.
 */
class CameraRecordMachine(
    initial: CameraRecordState = CameraRecordState.Idle,
) {
    var state: CameraRecordState = initial
        private set

    var countdownSecondsLeft: Int = 0
        private set

    val canSwitchCamera: Boolean
        get() = state == CameraRecordState.Idle

    val canEditSettings: Boolean
        get() = state == CameraRecordState.Idle

    val canUndo: Boolean
        get() = state == CameraRecordState.Idle

    fun canProceed(hasClips: Boolean): Boolean =
        state == CameraRecordState.Idle && hasClips

    fun startCountdown(seconds: Int): Boolean {
        if (state != CameraRecordState.Idle || seconds <= 0) return false
        state = CameraRecordState.Countdown
        countdownSecondsLeft = seconds
        return true
    }

    /** Decrements countdown by 1s. Returns true when countdown hits zero and recording should start. */
    fun tickCountdown(): Boolean {
        if (state != CameraRecordState.Countdown) return false
        countdownSecondsLeft = (countdownSecondsLeft - 1).coerceAtLeast(0)
        return countdownSecondsLeft == 0
    }

    fun cancelCountdown(): Boolean {
        if (state != CameraRecordState.Countdown) return false
        countdownSecondsLeft = 0
        state = CameraRecordState.Idle
        return true
    }

    fun startRecording(): Boolean {
        if (state != CameraRecordState.Idle && state != CameraRecordState.Countdown) return false
        countdownSecondsLeft = 0
        state = CameraRecordState.Recording
        return true
    }

    fun finishRecording(): Boolean {
        if (state != CameraRecordState.Recording) return false
        state = CameraRecordState.Idle
        return true
    }

    fun startStitching(hasClips: Boolean): Boolean {
        if (state != CameraRecordState.Idle || !hasClips) return false
        state = CameraRecordState.Stitching
        return true
    }

    fun finishStitching(): Boolean {
        if (state != CameraRecordState.Stitching) return false
        state = CameraRecordState.Idle
        return true
    }

    fun resetToIdle() {
        countdownSecondsLeft = 0
        state = CameraRecordState.Idle
    }
}

/**
 * Decides whether camera clips can pass through untouched or must be stitched/re-encoded
 * via Media3 Transformer.
 */
fun decideCameraExport(
    stack: ClipStack,
    replaceAudioPath: String? = null,
): CameraExportDecision {
    val clips = stack.clips
    if (clips.isEmpty()) return CameraExportDecision.None

    val hasReplacementAudio = !replaceAudioPath.isNullOrBlank()
    if (!stack.needsEncode() && !hasReplacementAudio && clips.size == 1) {
        return CameraExportDecision.PassThrough(clips.first().uri)
    }

    return CameraExportDecision.Stitch(
        clips = clips,
        replaceAudioPath = replaceAudioPath?.takeIf { it.isNotBlank() },
    )
}

/** Formats camera speed for chip display: `0.3x`, `0.5x`, `1x`, `2x`, `3x`. */
fun formatCameraSpeed(speed: Float): String {
    val whole = speed.toInt()
    return if (speed == whole.toFloat()) "${whole}x" else String.format(Locale.US, "%.1fx", speed)
}

/** Formats milliseconds as `m:ss` (e.g. `0:05`, `2:59`). */
fun formatDurationClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}"
}
