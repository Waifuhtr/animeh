package com.animeh.app.ui

import com.animeh.app.ui.screens.shorts.ShortsPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsWarmPlanTest {

    @Test
    fun `a fast line fetches the next video whole and more ahead`() {
        val fast = ShortsPlayer.planFor(100_000_000L)
        val slow = ShortsPlayer.planFor(3_000_000L)

        assertTrue(fast.ahead > slow.ahead)
        assertTrue(fast.firstBytes >= 16L * 1024 * 1024)
        assertTrue(fast.delayMs < slow.delayMs)
    }

    @Test
    fun `a very slow line warms one small head`() {
        val plan = ShortsPlayer.planFor(500_000L)

        assertEquals(1, plan.ahead)
        assertTrue(plan.firstBytes <= 1024L * 1024)
    }

    @Test
    fun `more speed never means less warming`() {
        val speeds = listOf(0L, 1_000_000L, 2_000_000L, 8_000_000L, 25_000_000L, 500_000_000L)
        speeds.zipWithNext().forEach { (lower, higher) ->
            val a = ShortsPlayer.planFor(lower)
            val b = ShortsPlayer.planFor(higher)
            assertTrue(b.ahead >= a.ahead && b.firstBytes >= a.firstBytes && b.restBytes >= a.restBytes)
        }
    }
}
