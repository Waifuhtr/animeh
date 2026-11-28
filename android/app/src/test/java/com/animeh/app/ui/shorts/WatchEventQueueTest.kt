package com.animeh.app.ui.shorts

import com.animeh.app.data.repository.WatchEventBatcher
import com.animeh.app.data.repository.WatchEventStore
import com.animeh.app.data.repository.WatchSample
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WatchEventQueueTest {

    private class MemoryWatchEventStore : WatchEventStore {
        private var nextId = 1L
        private val rows = mutableListOf<Pair<Long, WatchSample>>()

        override suspend fun add(sample: WatchSample, createdAt: Long) {
            rows += (nextId++ to sample)
        }

        override suspend fun oldest(limit: Int): List<Pair<Long, WatchSample>> = rows.take(limit)

        override suspend fun delete(ids: List<Long>) {
            val drop = ids.toSet()
            rows.removeAll { it.first in drop }
        }

        override suspend fun count(): Int = rows.size

        override suspend fun trimTo(keep: Int) {
            while (rows.size > keep) rows.removeAt(0)
        }
    }

    private fun sample(id: Long) = WatchSample(shortId = id, watchedMs = 5_000, durationMs = 10_000, loops = 0)

    @Test
    fun chunksInBatchesOfFiftyAndDeletesOnSuccess() = runTest {
        val store = MemoryWatchEventStore()
        repeat(120) { i -> store.add(sample(i + 1L), i.toLong()) }

        val batchSizes = mutableListOf<Int>()
        val batcher = WatchEventBatcher(store)
        val result = batcher.flush { batch ->
            batchSizes += batch.size
            true
        }

        assertFalse(result.failed)
        assertEquals(120, result.sent)
        assertEquals(0, result.remaining)
        assertEquals(listOf(50, 50, 20), batchSizes)
        assertEquals(0, store.count())
    }

    @Test
    fun keepsEventsWhenSenderReturnsFalse() = runTest {
        val store = MemoryWatchEventStore()
        repeat(75) { i -> store.add(sample(i + 1L), i.toLong()) }

        var calls = 0
        val batcher = WatchEventBatcher(store)
        val result = batcher.flush {
            calls++
            calls == 1 // İlk 50 başarılı, kalan 25 başarısız.
        }

        assertTrue(result.failed)
        assertEquals(50, result.sent)
        assertEquals(25, result.remaining)
        assertEquals(25, store.count())
        // Kalan en eski olay 51. olmalı.
        assertEquals(51L, store.oldest(1).first().second.shortId)
    }

    @Test
    fun keepsEventsWhenSenderThrows() = runTest {
        val store = MemoryWatchEventStore()
        repeat(10) { i -> store.add(sample(i + 1L), i.toLong()) }

        val batcher = WatchEventBatcher(store)
        val result = batcher.flush { throw IOException("network down") }

        assertTrue(result.failed)
        assertEquals(0, result.sent)
        assertEquals(10, result.remaining)
        assertEquals(10, store.count())
    }

    @Test
    fun emptyStoreFlushesCleanly() = runTest {
        val store = MemoryWatchEventStore()
        var called = false
        val result = WatchEventBatcher(store).flush {
            called = true
            true
        }
        assertFalse(called)
        assertFalse(result.failed)
        assertEquals(0, result.sent)
        assertEquals(0, result.remaining)
    }
}
