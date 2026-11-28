package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.create.CameraExportDecision
import com.animeh.app.ui.screens.shorts.create.CameraRecordMachine
import com.animeh.app.ui.screens.shorts.create.CameraRecordState
import com.animeh.app.ui.screens.shorts.create.ClipStack
import com.animeh.app.ui.screens.shorts.create.RecordedClip
import com.animeh.app.ui.screens.shorts.create.decideCameraExport
import com.animeh.app.ui.screens.shorts.create.formatCameraSpeed
import com.animeh.app.ui.screens.shorts.create.formatDurationClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokCameraLogicTest {

    @Test
    fun countdownTransitionFlowAndCancel() {
        val machine = CameraRecordMachine()
        assertEquals(CameraRecordState.Idle, machine.state)
        assertTrue(machine.canSwitchCamera)
        assertTrue(machine.canEditSettings)
        assertFalse(machine.canProceed(hasClips = false))
        assertTrue(machine.canProceed(hasClips = true))

        // Invalid countdown ignored
        assertFalse(machine.startCountdown(0))
        assertEquals(CameraRecordState.Idle, machine.state)

        // Start 3s countdown
        assertTrue(machine.startCountdown(3))
        assertEquals(CameraRecordState.Countdown, machine.state)
        assertEquals(3, machine.countdownSecondsLeft)
        assertFalse(machine.canSwitchCamera)
        assertFalse(machine.canUndo)

        assertFalse(machine.tickCountdown()) // 2
        assertEquals(2, machine.countdownSecondsLeft)
        assertTrue(machine.cancelCountdown())
        assertEquals(CameraRecordState.Idle, machine.state)
        assertEquals(0, machine.countdownSecondsLeft)

        // Full countdown into recording
        assertTrue(machine.startCountdown(2))
        assertFalse(machine.tickCountdown()) // 1
        assertTrue(machine.tickCountdown())  // 0 -> ready
        assertTrue(machine.startRecording())
        assertEquals(CameraRecordState.Recording, machine.state)
        assertFalse(machine.startCountdown(3))
        assertTrue(machine.finishRecording())
        assertEquals(CameraRecordState.Idle, machine.state)
    }

    @Test
    fun stitchingRequiresClipsAndBlocksEdits() {
        val machine = CameraRecordMachine()
        assertFalse(machine.startStitching(hasClips = false))
        assertTrue(machine.startStitching(hasClips = true))
        assertEquals(CameraRecordState.Stitching, machine.state)
        assertFalse(machine.canSwitchCamera)
        assertFalse(machine.canUndo)
        assertFalse(machine.startRecording())
        assertTrue(machine.finishStitching())
        assertEquals(CameraRecordState.Idle, machine.state)
    }

    @Test
    fun decideCameraExportPassThroughVsStitch() {
        val empty = ClipStack()
        assertEquals(CameraExportDecision.None, decideCameraExport(empty))

        val singleNormal = ClipStack().apply {
            push(RecordedClip("file:///clip1.mp4", 5_000L, 1f))
        }
        assertEquals(
            CameraExportDecision.PassThrough("file:///clip1.mp4"),
            decideCameraExport(singleNormal, replaceAudioPath = null),
        )

        // With replacement sound, even a single 1x clip must stitch to swap audio.
        val withSound = decideCameraExport(singleNormal, replaceAudioPath = "/cache/sound.m4a")
        assertTrue(withSound is CameraExportDecision.Stitch)
        assertEquals("/cache/sound.m4a", (withSound as CameraExportDecision.Stitch).replaceAudioPath)

        // Single clip with non-1x speed must stitch.
        val singleFast = ClipStack().apply {
            push(RecordedClip("file:///fast.mp4", 6_000L, 2f))
        }
        assertTrue(decideCameraExport(singleFast) is CameraExportDecision.Stitch)

        // Multi-clip at 1x must stitch.
        val multi = ClipStack().apply {
            push(RecordedClip("file:///a.mp4", 3_000L, 1f))
            push(RecordedClip("file:///b.mp4", 4_000L, 1f))
        }
        val multiDecision = decideCameraExport(multi)
        assertTrue(multiDecision is CameraExportDecision.Stitch)
        assertEquals(2, (multiDecision as CameraExportDecision.Stitch).clips.size)
    }

    @Test
    fun speedAndClockFormatting() {
        assertEquals("0.3x", formatCameraSpeed(0.3f))
        assertEquals("0.5x", formatCameraSpeed(0.5f))
        assertEquals("1x", formatCameraSpeed(1f))
        assertEquals("2x", formatCameraSpeed(2f))
        assertEquals("3x", formatCameraSpeed(3f))

        assertEquals("0:00", formatDurationClock(0L))
        assertEquals("0:00", formatDurationClock(-500L))
        assertEquals("0:09", formatDurationClock(9_400L))
        assertEquals("3:00", formatDurationClock(180_000L))
    }
}
