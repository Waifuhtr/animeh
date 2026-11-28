package com.animeh.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverFramesTest {

    @Test
    fun `tries one second in first and never past the end`() {
        val moments = CoverFrames.momentsUs(14_000_000L)
        assertEquals(1_000_000L, moments.first())
        assertTrue(moments.all { it in 0L until 14_000_000L })
        assertEquals(0L, moments.last())
    }

    @Test
    fun `a very short video still has somewhere to look`() {
        val moments = CoverFrames.momentsUs(800_000L)
        assertTrue(moments.isNotEmpty())
        assertTrue(moments.all { it < 800_000L })
    }

    @Test
    fun `black reads as dark and colour does not`() {
        val black = IntArray(256) { 0xFF020203.toInt() }
        val colour = IntArray(256) { 0xFF7A5AA0.toInt() }
        assertTrue(CoverFrames.meanLuma(black) < CoverFrames.DARK_LUMA)
        assertTrue(CoverFrames.meanLuma(colour) > CoverFrames.DARK_LUMA)
    }
}
