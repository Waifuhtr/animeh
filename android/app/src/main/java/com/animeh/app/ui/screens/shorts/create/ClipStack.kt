package com.animeh.app.ui.screens.shorts.create

/** Kayıt hızları (kamera ekranındaki seçici). */
val CAMERA_SPEEDS = listOf(0.3f, 0.5f, 1f, 2f, 3f)

/** [CAMERA_SPEEDS] için takma ad. */
val TOK_CLIP_SPEEDS = CAMERA_SPEEDS

/** Zamanlayıcı seçenekleri (sn). */
val TOK_TIMER_SECONDS = listOf(3, 10)

/** En uzun video: 3 dk. */
const val TOK_MAX_VIDEO_MS = 180_000L

/**
 * Kameradan kaydedilmiş bir parça. [uri] içerik/dosya adresinin metin hâli,
 * [durationMs] gerçek kayıt süresi; [speed] birleştirirken uygulanacak hız
 * (2x → parça yarı süreye iner).
 */
data class RecordedClip(val uri: String, val durationMs: Long, val speed: Float) {
    /** Hız uygulandıktan sonra videodaki süresi. */
    val effectiveMs: Long
        get() = if (speed > 0f) (durationMs / speed).toLong() else durationMs
}

/**
 * Çok parçalı kayıt yığını. Sınır hız uygulanmış toplam süreye göre
 * işletilir: [push] sınırı aşacak parçayı reddeder.
 */
class ClipStack(val maxMs: Long = TOK_MAX_VIDEO_MS) {

    private val items = mutableListOf<RecordedClip>()

    /** Parçalar, kayıt sırasıyla. */
    val clips: List<RecordedClip>
        get() = items.toList()

    /** Hız uygulanmış toplam süre. */
    val totalMs: Long
        get() = items.sumOf { it.effectiveMs }

    /** Kalan süre (kayıt sırasında otomatik durdurmak için). */
    val remainingMs: Long
        get() = (maxMs - totalMs).coerceAtLeast(0)

    /** Parça çubuğu: her parçanın [maxMs]'e oranı; toplamı `totalMs / maxMs`. */
    val segments: List<Float>
        get() = if (maxMs <= 0) emptyList() else items.map { it.effectiveMs.toFloat() / maxMs }

    val isEmpty: Boolean
        get() = items.isEmpty()

    /** Parçayı ekler; süresi geçersizse ya da sınır aşılıyorsa false. */
    fun push(clip: RecordedClip): Boolean {
        if (clip.durationMs <= 0 || clip.speed <= 0f) return false
        if (totalMs + clip.effectiveMs > maxMs) return false
        items += clip
        return true
    }

    /** Son parçayı çıkarır ve döndürür; yığın boşsa null. */
    fun undo(): RecordedClip? = items.removeLastOrNull()

    fun clear() = items.clear()

    /**
     * Birleştirme yeniden kodlama ister mi: tek parça ve 1x ise dosya olduğu
     * gibi gider; çok parça ya da hız değişimi varsa `Composition` gerekir.
     */
    fun needsEncode(): Boolean = items.size > 1 || items.any { it.speed != 1f }
}
