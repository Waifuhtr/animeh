package com.animeh.app.data.repository

import com.animeh.app.data.local.dao.TokWatchEventDao
import com.animeh.app.data.local.entity.TokWatchEventEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Bir videonun bir izlenişi (plan C1). */
data class WatchSample(val shortId: Long, val watchedMs: Long, val durationMs: Long, val loops: Int) {
    /** 2 sn'den kısa izleme: hızlı geçme. */
    val skipped get() = watchedMs < 2000

    /**
     * %90 izlendi ya da en az bir kez başa sardı. Süre bilinmiyorsa (0) yalnız
     * döngü sayılır — aksi hâlde her olay "tam izleme" görünürdü.
     */
    val completed get() = (durationMs > 0 && watchedMs >= 0.9 * durationMs) || loops > 0
}

/**
 * Olayları sunucuya götüren uç. `POST /shorts/events` sözleşmesi henüz yok;
 * gerçeklemesi geldiğinde `ShortsRepository` bunu sağlar.
 * Başarılıysa true; false ya da istisna → olaylar kuyrukta kalır.
 */
interface WatchEventSender {
    suspend fun send(batch: List<WatchSample>): Boolean
}

/** Kuyruğun deposu (Room ya da testte bellek). */
interface WatchEventStore {
    suspend fun add(sample: WatchSample, createdAt: Long)
    /** En eski [limit] olay, kimlikleriyle. */
    suspend fun oldest(limit: Int): List<Pair<Long, WatchSample>>
    suspend fun delete(ids: List<Long>)
    suspend fun count(): Int
    suspend fun trimTo(keep: Int)
}

/** Bir gönderim turunun sonucu. */
data class FlushResult(val sent: Int, val remaining: Int, val failed: Boolean)

/**
 * Kuyruğun saf çekirdeği: ≤ [batchSize] olaylık parçalar hâlinde gönderir,
 * başarıda siler, başarısızlıkta hiçbir şey silmeden durur.
 */
class WatchEventBatcher(
    private val store: WatchEventStore,
    val batchSize: Int = MAX_BATCH,
    /** Tek turda gönderilecek en fazla parça (uzun çevrimdışı dönüşünde sunucuyu boğmamak için). */
    private val maxBatchesPerFlush: Int = 10,
) {
    suspend fun flush(send: suspend (List<WatchSample>) -> Boolean): FlushResult =
        flush(object : WatchEventSender {
            override suspend fun send(batch: List<WatchSample>): Boolean = send(batch)
        })

    suspend fun flush(sender: WatchEventSender): FlushResult {
        var sent = 0
        var failed = false
        repeat(maxBatchesPerFlush.coerceAtLeast(1)) {
            val rows = store.oldest(batchSize.coerceIn(1, MAX_BATCH))
            if (rows.isEmpty()) return FlushResult(sent, store.count(), failed = false)
            val ok = try {
                sender.send(rows.map { it.second })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (!ok) {
                failed = true
                return FlushResult(sent, store.count(), failed)
            }
            store.delete(rows.map { it.first })
            sent += rows.size
        }
        return FlushResult(sent, store.count(), failed)
    }

    companion object {
        /** Sunucunun tek istekte kabul ettiği en fazla olay. */
        const val MAX_BATCH = 50

        /** Bu kadar olay birikince hemen gönder. */
        const val FLUSH_AT = 20

        /** Çevrimdışıyken tutulan en fazla olay. */
        const val KEEP_MAX = 1000
    }
}

/** Kaydedilmeye değer mi: geçersiz kimlik ya da sıfır izleme atılır. */
fun isRecordable(sample: WatchSample): Boolean =
    sample.shortId > 0 && sample.watchedMs > 0 && sample.loops >= 0

/**
 * İzleme olayları kuyruğu (Room `tok_watch_events`). Uygulama kapansa da olay
 * kaybolmaz. Çağıran: [record] true dönerse (≥ 20 olay) ya da uygulama arka
 * plana geçince [flush].
 */
@Singleton
class WatchEventQueue @Inject constructor(
    private val dao: TokWatchEventDao,
) {
    private val store = RoomWatchEventStore(dao)
    private val batcher = WatchEventBatcher(store)

    /** Aynı anda iki gönderim aynı olayları iki kez yollamasın. */
    private val flushLock = Mutex()

    /** Olayı yazar; gönderme zamanı geldiyse true. */
    suspend fun record(sample: WatchSample, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isRecordable(sample)) return false
        store.add(sample, nowMs)
        val count = store.count()
        if (count > WatchEventBatcher.KEEP_MAX) store.trimTo(WatchEventBatcher.KEEP_MAX)
        return count >= WatchEventBatcher.FLUSH_AT
    }

    suspend fun flush(send: suspend (List<WatchSample>) -> Boolean): FlushResult =
        flush(object : WatchEventSender {
            override suspend fun send(batch: List<WatchSample>): Boolean = send(batch)
        })

    suspend fun flush(sender: WatchEventSender): FlushResult = flushLock.withLock { batcher.flush(sender) }

    suspend fun pending(): Int = store.count()

    /** Çıkış yapınca: başka hesabın olayları gönderilmesin. */
    suspend fun clear() = dao.clear()
}

private class RoomWatchEventStore(private val dao: TokWatchEventDao) : WatchEventStore {
    override suspend fun add(sample: WatchSample, createdAt: Long) {
        dao.insert(
            TokWatchEventEntity(
                shortId = sample.shortId,
                watchedMs = sample.watchedMs,
                durationMs = sample.durationMs,
                loops = sample.loops,
                createdAt = createdAt,
            ),
        )
    }

    override suspend fun oldest(limit: Int): List<Pair<Long, WatchSample>> =
        dao.oldest(limit).map { it.id to WatchSample(it.shortId, it.watchedMs, it.durationMs, it.loops) }

    override suspend fun delete(ids: List<Long>) {
        if (ids.isNotEmpty()) dao.deleteByIds(ids)
    }

    override suspend fun count(): Int = dao.count()

    override suspend fun trimTo(keep: Int) = dao.trimTo(keep)
}
