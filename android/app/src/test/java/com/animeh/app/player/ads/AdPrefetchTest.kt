package com.animeh.app.player.ads

import org.junit.Assert.*
import org.junit.Test

/**
 * Asking for the ad ahead of the break, and retrying an empty answer.
 */
class AdPrefetchTest {

    private val interval = 240_000L
    private val episode = 24L * 60_000L

    private fun upcoming(position: Long, lastPlayed: Int = -1, preroll: Boolean = false, duration: Long = episode) =
        AdPrefetch.upcoming(position, duration, interval, preroll, lastPlayed)

    @Test
    fun `nothing is fetched long before the first break`() {
        assertEquals(-1, upcoming(0))
        assertEquals(-1, upcoming(interval - AdPrefetch.LEAD_MS - 1))
    }

    @Test
    fun `the ad is fetched thirty seconds ahead`() {
        assertEquals(0, upcoming(interval - AdPrefetch.LEAD_MS))
        assertEquals(0, upcoming(interval - 1))
    }

    @Test
    fun `a played break is not fetched again and the next one is`() {
        assertEquals(-1, upcoming(interval + 10_000, lastPlayed = 0))
        assertEquals(1, upcoming(2 * interval - 5_000, lastPlayed = 0))
    }

    @Test
    fun `a pre-roll is fetched from the first frame`() {
        assertEquals(0, upcoming(0, preroll = true))
    }

    @Test
    fun `nothing is fetched for a break that would land in the credits`() {
        // A five-minute episode: the break at 4:00 is inside the last thirty
        // seconds' grace of [AdSchedule.TAIL_MS] plus the lead.
        assertEquals(-1, upcoming(interval - 5_000, duration = interval + AdSchedule.TAIL_MS))
    }

    @Test
    fun `an empty answer is retried, then the break is given up`() {
        assertEquals(1_000L + AdPrefetch.RETRY_GAP_MS, AdPrefetch.retryAt(1_000L, 1))
        assertEquals(1_000L + AdPrefetch.RETRY_GAP_MS, AdPrefetch.retryAt(1_000L, AdPrefetch.MAX_ATTEMPTS - 1))
        assertNull(AdPrefetch.retryAt(1_000L, AdPrefetch.MAX_ATTEMPTS))
    }

    @Test
    fun `positionOf is the inverse of indexAt`() {
        for (preroll in listOf(true, false)) {
            for (index in 0..5) {
                val at = AdSchedule.positionOf(index, interval, preroll)
                assertEquals(index, AdSchedule.indexAt(at, interval, preroll))
            }
        }
    }
}
