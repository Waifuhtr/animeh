package com.animeh.app.ui.screens.shorts.create

import java.util.Locale
import kotlin.math.abs

/** Stitch için kaynak videodan alınabilecek en kısa ve en uzun kesit. */
const val STITCH_MIN_MS = 1_000L
const val STITCH_MAX_MS = 5_000L

/** [TokStitchScreen] adımları: kaynak kesit seçimi → kamera kaydı. */
enum class StitchStep {
    PickCut,
    Record,
}

/** Kaynak videodan alınan kesit, [startMs, endMs). */
data class StitchCut(val startMs: Long, val endMs: Long) {
    val lengthMs: Long
        get() = endMs - startMs
}

/** Kaynak videonun Stitch akışına kabul edilip edilemeyeceği kararı. */
sealed interface StitchSourceDecision {
    data class Allowed(
        val sourceShortId: Long,
        val sourceUrl: String,
        val durationMs: Long,
        val initialCut: StitchCut,
    ) : StitchSourceDecision

    data object Disabled : StitchSourceDecision
    data object MissingVideo : StitchSourceDecision
}

/** Stitch kamera adımından çıkış kararı (her zaman yeniden kodlanır). */
sealed interface StitchExportDecision {
    data object NotReady : StitchExportDecision
    data class Export(val plan: StitchPlan) : StitchExportDecision
}

/**
 * İstenen kesiti kurallara oturtur: uzunluk 1000..5000 ms, kaynak sınırları
 * içinde. Kaynak 1 sn'den kısaysa tamamı alınır. [sourceDurationMs] ≤ 0
 * (bilinmiyor) ise yalnız uzunluk kuralı uygulanır.
 */
fun clampStitchCut(startMs: Long, endMs: Long, sourceDurationMs: Long): StitchCut {
    val known = sourceDurationMs > 0
    if (known && sourceDurationMs <= STITCH_MIN_MS) return StitchCut(0, sourceDurationMs)

    val wanted = (endMs - startMs).coerceIn(STITCH_MIN_MS, STITCH_MAX_MS)
    var start = startMs.coerceAtLeast(0)
    if (known) {
        val length = minOf(wanted, sourceDurationMs)
        start = start.coerceAtMost(sourceDurationMs - length)
        return StitchCut(start, start + length)
    }
    return StitchCut(start, start + wanted)
}

/** Kaynak yüklendiğinde varsayılan başlangıç kesiti: 0'dan en çok 5 sn. */
fun defaultStitchCut(sourceDurationMs: Long): StitchCut =
    clampStitchCut(0L, STITCH_MAX_MS, sourceDurationMs)

/**
 * Kaynak video metadata'sına göre Stitch akışının açılıp açılamayacağını belirler.
 * `allowStitch = false` ise video URL'si ne olursa olsun [StitchSourceDecision.Disabled] döner.
 */
fun decideStitchSource(
    sourceShortId: Long,
    allowStitch: Boolean,
    videoUrl: String,
    durationMs: Long,
): StitchSourceDecision {
    if (!allowStitch) return StitchSourceDecision.Disabled
    val cleanUrl = videoUrl.trim()
    if (sourceShortId <= 0L || cleanUrl.isEmpty()) return StitchSourceDecision.MissingVideo
    return StitchSourceDecision.Allowed(
        sourceShortId = sourceShortId,
        sourceUrl = cleanUrl,
        durationMs = durationMs.coerceAtLeast(0L),
        initialCut = defaultStitchCut(durationMs),
    )
}

/** Stitch kaydında kaynak kesit düşüldükten sonra yeni klipler için kalan süre sınırı. */
fun stitchRemainingBudgetMs(
    cut: StitchCut,
    maxTotalMs: Long = TOK_MAX_VIDEO_MS,
): Long = (maxTotalMs - cut.lengthMs.coerceAtLeast(0L)).coerceAtLeast(0L)

/**
 * Aralık sürgüsü (RangeSlider) sürüklenirken hangi ucun hareket ettiğine göre
 * 1–5 sn kuralını kesiti sıçratmadan uygular.
 */
fun adjustStitchCutRange(
    newStartMs: Long,
    newEndMs: Long,
    previous: StitchCut,
    sourceDurationMs: Long,
): StitchCut {
    if (sourceDurationMs in 1..STITCH_MIN_MS) return StitchCut(0L, sourceDurationMs)

    val startDelta = abs(newStartMs - previous.startMs)
    val endDelta = abs(newEndMs - previous.endMs)
    val rawLen = newEndMs - newStartMs

    return if (rawLen in STITCH_MIN_MS..STITCH_MAX_MS) {
        clampStitchCut(newStartMs, newEndMs, sourceDurationMs)
    } else if (startDelta >= endDelta) {
        // Başlangıç ucu sürüklendi: bitişi 1–5 sn penceresine çek.
        val clampedLen = rawLen.coerceIn(STITCH_MIN_MS, STITCH_MAX_MS)
        clampStitchCut(newStartMs, newStartMs + clampedLen, sourceDurationMs)
    } else {
        // Bitiş ucu sürüklendi: başlangıcı bitişin 1–5 sn gerisine çek.
        val clampedLen = rawLen.coerceIn(STITCH_MIN_MS, STITCH_MAX_MS)
        val anchorEnd = if (sourceDurationMs > 0L) newEndMs.coerceIn(clampedLen, sourceDurationMs) else newEndMs.coerceAtLeast(clampedLen)
        clampStitchCut(anchorEnd - clampedLen, anchorEnd, sourceDurationMs)
    }
}

/** Kesit uzunluğunu mevcut başlangıcı koruyarak [newLengthMs] değerine (1–5 sn) ayarlar. */
fun resizeStitchCutLength(
    newLengthMs: Long,
    currentCut: StitchCut,
    sourceDurationMs: Long,
): StitchCut = clampStitchCut(
    startMs = currentCut.startMs,
    endMs = currentCut.startMs + newLengthMs,
    sourceDurationMs = sourceDurationMs,
)

/**
 * Stitch kamera adımından çıkış kararı: kaynak kesit + en az 1 yeni klip gerekir;
 * Stitch daima Media3 Transformer ile yeniden kodlanır.
 */
fun decideStitchExport(
    sourceShortId: Long,
    sourceUrl: String?,
    cut: StitchCut?,
    clips: List<RecordedClip>,
): StitchExportDecision {
    val cleanUrl = sourceUrl?.trim().orEmpty()
    if (sourceShortId <= 0L || cleanUrl.isEmpty() || cut == null || cut.lengthMs <= 0L || clips.isEmpty()) {
        return StitchExportDecision.NotReady
    }
    return StitchExportDecision.Export(
        StitchPlan(
            sourceShortId = sourceShortId,
            sourceUrl = cleanUrl,
            cut = cut,
            clips = clips,
        )
    )
}

/** Milisaniyeyi `0:04.2` biçiminde biçimlendirir (kesit seçici için). */
fun formatStitchTime(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalTenths = safe / 100L
    val tenths = totalTenths % 10L
    val totalSec = totalTenths / 10L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "$mins:${secs.toString().padStart(2, '0')}.$tenths"
}

/** Milisaniyeyi kısa saniye etiketi olarak biçimlendirir (`3.0 sn`). */
fun formatStitchLength(ms: Long): String {
    val sec = ms.coerceAtLeast(0L) / 1000f
    return String.format(Locale.US, "%.1f sn", sec)
}

/**
 * Stitch planı: kaynağın kesiti, ardından yeni kayıt parçaları sırayla
 * (tek `EditedMediaItemSequence`). Her zaman yeniden kodlanır.
 */
data class StitchPlan(
    val sourceShortId: Long,
    val sourceUrl: String,
    val cut: StitchCut,
    val clips: List<RecordedClip>,
) {
    /** Sonuç videonun süresi (kesit + hız uygulanmış parçalar). */
    val totalMs: Long
        get() = cut.lengthMs + clips.sumOf { it.effectiveMs }

    companion object {
        fun of(
            sourceShortId: Long,
            sourceUrl: String,
            sourceDurationMs: Long,
            startMs: Long,
            endMs: Long,
            clips: List<RecordedClip>,
        ): StitchPlan = StitchPlan(
            sourceShortId = sourceShortId,
            sourceUrl = sourceUrl,
            cut = clampStitchCut(startMs, endMs, sourceDurationMs),
            clips = clips,
        )
    }
}

/** [StitchPlan.of] için kısa yardımcı; kesiti 1000..5000 ms ve kaynak sınırlarına kırpar. */
fun clampStitch(
    sourceId: Long,
    startMs: Long,
    endMs: Long,
    sourceDurationMs: Long,
    sourceUrl: String = "",
    clips: List<RecordedClip> = emptyList(),
): StitchPlan = StitchPlan.of(
    sourceShortId = sourceId,
    sourceUrl = sourceUrl,
    sourceDurationMs = sourceDurationMs,
    startMs = startMs,
    endMs = endMs,
    clips = clips,
)
