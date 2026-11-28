package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.feed.collapseCaption
import com.animeh.app.ui.screens.shorts.feed.shouldShowProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTextTest {

    @Test
    fun shortCaptionIsNotTruncated() {
        val cut = collapseCaption("kısa")
        assertFalse(cut.truncated)
        assertEquals("kısa", cut.head)
    }

    @Test
    fun longCaptionIsTruncatedOnAWordBoundary() {
        val words = List(40) { "kelime$it" }
        val text = words.joinToString(" ")
        assertTrue(text.length >= 200)

        val cut = collapseCaption(text)

        assertTrue(cut.truncated)
        assertTrue(cut.head.length <= 2 * 38)
        // Her parça tam bir kelime olmalı: kelime ortasında kesilmez.
        cut.head.split(" ").forEach { assertTrue("yarım kelime: $it", it in words) }
        assertTrue(text.startsWith(cut.head))
    }

    @Test
    fun boundaryOnSpaceKeepsTheWholeWord() {
        val text = "a".repeat(76) + " sonraki"
        val cut = collapseCaption(text)
        assertTrue(cut.truncated)
        assertEquals("a".repeat(76), cut.head)
    }

    @Test
    fun singleHugeWordIsHardCut() {
        val cut = collapseCaption("x".repeat(200))
        assertTrue(cut.truncated)
        assertEquals(76, cut.head.length)
    }

    @Test
    fun manualLineBreaksCountAsLines() {
        val cut = collapseCaption("bir\niki\nüç")
        assertTrue(cut.truncated)
        assertEquals("bir\niki", cut.head)
    }

    @Test
    fun progressRules() {
        assertFalse(shouldShowProgress(9_000, false))
        assertTrue(shouldShowProgress(9_000, true))
        assertTrue(shouldShowProgress(15_000, false))
    }
}
