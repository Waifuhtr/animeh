package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.feed.TOK_SPEEDS
import com.animeh.app.ui.screens.shorts.feed.TokPlaybackPrefs
import com.animeh.app.ui.screens.shorts.feed.nextPageOnEnded
import com.animeh.app.ui.screens.shorts.feed.sanitizeSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TokPlaybackPrefsTest {

    @Test
    fun defaults() {
        val prefs = TokPlaybackPrefs()
        assertEquals(1f, prefs.speed)
        assertFalse(prefs.autoScroll)
        assertFalse(prefs.dataSaver)
        assertEquals(listOf(0.5f, 1f, 1.5f, 2f), TOK_SPEEDS)
    }

    @Test
    fun sanitizeSpeedFallsBackToNormal() {
        assertEquals(1f, sanitizeSpeed(3f))
        assertEquals(1f, sanitizeSpeed(Float.NaN))
        assertEquals(1f, sanitizeSpeed(0f))
        TOK_SPEEDS.forEach { assertEquals(it, sanitizeSpeed(it)) }
    }

    @Test
    fun autoScrollRequestsNextPageOnEnd() {
        val on = TokPlaybackPrefs(autoScroll = true)
        assertEquals(3, nextPageOnEnded(on, page = 2, pageCount = 10))
    }

    @Test
    fun noNextPageWhenOffOrLast() {
        assertNull(nextPageOnEnded(TokPlaybackPrefs(), page = 2, pageCount = 10))
        assertNull(nextPageOnEnded(TokPlaybackPrefs(autoScroll = true), page = 9, pageCount = 10))
        assertNull(nextPageOnEnded(TokPlaybackPrefs(autoScroll = true), page = 0, pageCount = 0))
    }
}
