package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.create.CAMERA_SPEEDS
import com.animeh.app.ui.screens.shorts.create.ClipStack
import com.animeh.app.ui.screens.shorts.create.RecordedClip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipStackTest {

    @Test
    fun cameraSpeedsMatchPlan() {
        assertEquals(listOf(0.3f, 0.5f, 1f, 2f, 3f), CAMERA_SPEEDS)
    }

    @Test
    fun rejectsOverflowBeyondMaxDuration() {
        val stack = ClipStack(maxMs = 180_000L)
        assertTrue(stack.push(RecordedClip("file:///clip1.mp4", 100_000L, 1f)))
        assertTrue(stack.push(RecordedClip("file:///clip2.mp4", 80_000L, 1f)))
        assertEquals(180_000L, stack.totalMs)
        assertFalse(stack.push(RecordedClip("file:///clip3.mp4", 1_000L, 1f)))
        assertEquals(2, stack.clips.size)
    }

    @Test
    fun undoRemovesLastClipAndUpdatesSegments() {
        val stack = ClipStack(maxMs = 100_000L)
        val c1 = RecordedClip("file:///1.mp4", 30_000L, 1f)
        val c2 = RecordedClip("file:///2.mp4", 40_000L, 2f) // 2x → 20_000 ms
        assertTrue(stack.push(c1))
        assertTrue(stack.push(c2))

        assertEquals(50_000L, stack.totalMs)
        assertEquals(2, stack.segments.size)
        assertEquals(0.5f, stack.segments.sum(), 0.0001f)

        assertEquals(c2, stack.undo())
        assertEquals(30_000L, stack.totalMs)
        assertEquals(c1, stack.undo())
        assertNull(stack.undo())
        assertTrue(stack.isEmpty)
    }

    @Test
    fun needsEncodeRules() {
        val singleNormal = ClipStack()
        singleNormal.push(RecordedClip("file:///1.mp4", 10_000L, 1f))
        assertFalse(singleNormal.needsEncode())

        val singleFast = ClipStack()
        singleFast.push(RecordedClip("file:///1.mp4", 10_000L, 2f))
        assertTrue(singleFast.needsEncode())

        val multi = ClipStack()
        multi.push(RecordedClip("file:///1.mp4", 5_000L, 1f))
        multi.push(RecordedClip("file:///2.mp4", 5_000L, 1f))
        assertTrue(multi.needsEncode())
    }

    @Test
    fun rejectsInvalidClips() {
        val stack = ClipStack()
        assertFalse(stack.push(RecordedClip("file:///0.mp4", 0L, 1f)))
        assertFalse(stack.push(RecordedClip("file:///neg.mp4", -100L, 1f)))
        assertFalse(stack.push(RecordedClip("file:///bad-speed.mp4", 1_000L, 0f)))
    }
}
