package com.animeh.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TilePlanTest {

    @Test
    fun `the page that would not open is cut into slices that cover it exactly`() {
        // Sayfa 2 of the first manhwa: 720 × 21815.
        val plan = TilePlan.plan(720, 21815, targetWidth = 1080)

        assertEquals(1, plan.sampleSize)
        assertEquals(11, plan.tiles.size)
        assertEquals(0, plan.tiles.first().top)
        assertEquals(21815, plan.tiles.last().bottom)
        plan.tiles.zipWithNext().forEach { (a, b) -> assertEquals(a.bottom, b.top) }
        assertTrue(plan.tiles.all { it.height <= TilePlan.TILE_HEIGHT })
    }

    @Test
    fun `a source twice the screen width is sampled down`() {
        assertEquals(2, TilePlan.plan(2160, 30000, targetWidth = 1080).sampleSize)
        assertEquals(1, TilePlan.plan(1500, 30000, targetWidth = 1080).sampleSize)
    }

    @Test
    fun `a short page is one slice`() {
        assertEquals(listOf(TilePlan.Tile(0, 900)), TilePlan.plan(720, 900, 1080).tiles)
    }
}
