package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.feed.TokGesture
import com.animeh.app.ui.screens.shorts.feed.TokGestureArbiter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokGestureArbiterTest {

    private val width = 1000f

    @Test
    fun edgeHoldRestoresSpeed() {
        val a = TokGestureArbiter()
        a.onDown(x = 950f, width = width, overScrubBar = false)
        assertEquals(TokGesture.EdgeHoldFast, a.onLongPress())
        assertTrue(a.restoreSpeedOnUp)
        assertTrue(a.pagerLocked)
        assertEquals(TokGesture.EdgeHoldFast, a.onUp())
        assertFalse(a.restoreSpeedOnUp)
        assertFalse(a.pagerLocked)

        // Sol kenar da aynı.
        a.onDown(x = 20f, width = width, overScrubBar = false)
        assertEquals(TokGesture.EdgeHoldFast, a.onLongPress())
    }

    @Test
    fun scrubBlocksLongPress() {
        val a = TokGestureArbiter()
        a.onDown(x = 950f, width = width, overScrubBar = true)
        val result = a.onLongPress()
        assertNotEquals(TokGesture.LongPressMenu, result)
        assertNotEquals(TokGesture.EdgeHoldFast, result)
        assertEquals(TokGesture.Scrub, a.onHorizontalDrag(-400f, width))
        assertEquals(TokGesture.Scrub, a.onUp())
    }

    @Test
    fun centerLongPressOpensMenu() {
        val a = TokGestureArbiter()
        a.onDown(x = 500f, width = width, overScrubBar = false)
        assertEquals(TokGesture.LongPressMenu, a.onLongPress())
        assertFalse(a.restoreSpeedOnUp)
        // Menü açıldıktan sonra kaydırma profili açmaz.
        assertEquals(TokGesture.None, a.onHorizontalDrag(-600f, width))
        assertEquals(TokGesture.LongPressMenu, a.onUp())
    }

    @Test
    fun leftSwipeQuarterOpensProfile() {
        val a = TokGestureArbiter()
        a.onDown(x = 500f, width = width, overScrubBar = false)
        assertEquals(TokGesture.None, a.onHorizontalDrag(-200f, width))
        assertEquals(TokGesture.SwipeToProfile, a.onHorizontalDrag(-60f, width))
        // Bir kez: sonraki sürüklemeler yeniden tetiklemez.
        assertEquals(TokGesture.None, a.onHorizontalDrag(-100f, width))
        assertEquals(TokGesture.None, a.onLongPress())
        assertEquals(TokGesture.SwipeToProfile, a.onUp())
    }

    @Test
    fun rightSwipeDoesNothing() {
        val a = TokGestureArbiter()
        a.onDown(x = 500f, width = width, overScrubBar = false)
        assertEquals(TokGesture.None, a.onHorizontalDrag(400f, width))
        assertEquals(TokGesture.None, a.onHorizontalDrag(400f, width))
        assertEquals(TokGesture.None, a.onUp())
    }

    @Test
    fun pagerLockedWhileScrubbing() {
        val a = TokGestureArbiter()
        assertFalse(a.pagerLocked)
        a.onDown(x = 500f, width = width, overScrubBar = true)
        assertTrue(a.pagerLocked)
        a.onHorizontalDrag(30f, width)
        assertTrue(a.pagerLocked)
        a.onUp()
        assertFalse(a.pagerLocked)
    }

    @Test
    fun plainTapAndDoubleTap() {
        val a = TokGestureArbiter()
        a.onDown(x = 500f, width = width, overScrubBar = false)
        assertEquals(TokGesture.Tap, a.onUp())
        assertEquals(TokGesture.Tap, a.classifyTap(1_000))
        assertEquals(TokGesture.DoubleTap, a.classifyTap(1_200))
        assertEquals(TokGesture.Tap, a.classifyTap(2_000))
    }
}
