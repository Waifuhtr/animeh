package com.animeh.app.ui.shorts

import com.animeh.app.data.repository.WatchSample
import com.animeh.app.data.repository.isRecordable
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSampleTest {

    @Test
    fun skippedWhenWatchedUnderTwoSeconds() {
        assertTrue(WatchSample(shortId = 1, watchedMs = 0, durationMs = 10_000, loops = 0).skipped)
        assertTrue(WatchSample(shortId = 1, watchedMs = 1_999, durationMs = 10_000, loops = 0).skipped)
        assertFalse(WatchSample(shortId = 1, watchedMs = 2_000, durationMs = 10_000, loops = 0).skipped)
    }

    @Test
    fun completedAtNinetyPercentOrAnyLoop() {
        assertFalse(WatchSample(shortId = 1, watchedMs = 8_999, durationMs = 10_000, loops = 0).completed)
        assertTrue(WatchSample(shortId = 1, watchedMs = 9_000, durationMs = 10_000, loops = 0).completed)
        assertTrue(WatchSample(shortId = 1, watchedMs = 500, durationMs = 10_000, loops = 1).completed)
    }

    @Test
    fun zeroDurationNotCompletedUnlessLooped() {
        assertFalse(WatchSample(shortId = 1, watchedMs = 5_000, durationMs = 0, loops = 0).completed)
        assertTrue(WatchSample(shortId = 1, watchedMs = 5_000, durationMs = 0, loops = 1).completed)
    }

    @Test
    fun recordableValidation() {
        assertTrue(isRecordable(WatchSample(shortId = 7, watchedMs = 100, durationMs = 5_000, loops = 0)))
        assertFalse(isRecordable(WatchSample(shortId = 0, watchedMs = 100, durationMs = 5_000, loops = 0)))
        assertFalse(isRecordable(WatchSample(shortId = 7, watchedMs = 0, durationMs = 5_000, loops = 0)))
        assertFalse(isRecordable(WatchSample(shortId = 7, watchedMs = 100, durationMs = 5_000, loops = -1)))
    }
}
