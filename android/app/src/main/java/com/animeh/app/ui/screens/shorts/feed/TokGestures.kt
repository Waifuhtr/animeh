package com.animeh.app.ui.screens.shorts.feed

import kotlin.math.abs

/** Video sayfasındaki bir dokunma dizisinin sonucu. */
enum class TokGesture { None, Tap, DoubleTap, LongPressMenu, EdgeHoldFast, Scrub, SwipeToProfile }

/**
 * Hareket hakemi: uzun basma, kenarda 2x, ilerleme çubuğu sürükleme ve yatay
 * kaydırma çakışmasın diye tek bir dokunma dizisinde (down → … → up) yalnız
 * bir hareketin kazanmasını sağlar. Compose içermez; `pointerInput` olayları
 * buraya aktarılır.
 *
 * Kurallar:
 * - Çubuğun üstünde basma → [TokGesture.Scrub]; uzun basma ve kaydırma yok sayılır.
 * - Kenardaki %[edgeFraction] bölgede uzun basma → [TokGesture.EdgeHoldFast]
 *   (bırakınca önceki hıza dönülür: [restoreSpeedOnUp]).
 * - Ortada uzun basma → [TokGesture.LongPressMenu].
 * - Sola, genişliğin %25'inden fazla kaydırma → [TokGesture.SwipeToProfile] (bir kez).
 * - Sağa kaydırma hiçbir şey yapmaz.
 * - Sürüklerken / 2x basılıyken / yatay kaydırırken dikey pager kilitlidir: [pagerLocked].
 */
class TokGestureArbiter(private val edgeFraction: Float = 0.18f) {

    /** Bu dizide kazanan hareket; henüz yoksa [TokGesture.None]. */
    var current: TokGesture = TokGesture.None
        private set

    /** Parmak kalkınca oynatma hızı eski değerine döndürülmeli mi (kenarda 2x). */
    val restoreSpeedOnUp: Boolean
        get() = current == TokGesture.EdgeHoldFast

    /** Dikey pager'ın bu an kaydırmaması gerekiyor mu. */
    val pagerLocked: Boolean
        get() = current == TokGesture.Scrub ||
            current == TokGesture.EdgeHoldFast ||
            horizontalDragging

    private var down = false
    private var atEdge = false
    private var dragDx = 0f
    private var horizontalDragging = false
    private var lastTapAtMs = Long.MIN_VALUE

    fun onDown(x: Float, width: Float, overScrubBar: Boolean) {
        down = true
        dragDx = 0f
        horizontalDragging = false
        current = TokGesture.None
        val w = if (width > 0f) width else 1f
        val edge = w * edgeFraction.coerceIn(0f, 0.5f)
        atEdge = x <= edge || x >= w - edge
        if (overScrubBar) current = TokGesture.Scrub
    }

    /** Uzun basma algılandı. Döndürülen değer uygulanacak eylemdir; [TokGesture.None] ise yok say. */
    fun onLongPress(): TokGesture {
        if (!down || current != TokGesture.None || horizontalDragging) return TokGesture.None
        current = if (atEdge) TokGesture.EdgeHoldFast else TokGesture.LongPressMenu
        return current
    }

    /**
     * Yatay sürükleme ([dx] bu olaydaki değişim, sola negatif).
     *
     * Sürükleme sırasında [TokGesture.Scrub] döner (çağıran dx'i konuma çevirir);
     * sola eşik aşıldığında bir kez [TokGesture.SwipeToProfile]; diğer durumlarda
     * [TokGesture.None].
     */
    fun onHorizontalDrag(dx: Float, width: Float): TokGesture {
        if (!down) return TokGesture.None
        when (current) {
            TokGesture.Scrub -> return TokGesture.Scrub
            TokGesture.None -> Unit
            else -> return TokGesture.None
        }
        dragDx += dx
        if (abs(dragDx) > 0f) horizontalDragging = true
        val w = if (width > 0f) width else 1f
        if (dragDx < -SWIPE_FRACTION * w) {
            current = TokGesture.SwipeToProfile
            return TokGesture.SwipeToProfile
        }
        return TokGesture.None
    }

    /**
     * Parmak kalktı. Biten hareketi döndürür: hiçbir şey olmadıysa
     * [TokGesture.Tap] (çift dokunmayı [classifyTap] ayırır).
     * [TokGesture.EdgeHoldFast] dönerse çağıran hızı geri almalı.
     */
    fun onUp(): TokGesture {
        val ended = when {
            current != TokGesture.None -> current
            horizontalDragging -> TokGesture.None
            down -> TokGesture.Tap
            else -> TokGesture.None
        }
        down = false
        atEdge = false
        dragDx = 0f
        horizontalDragging = false
        current = TokGesture.None
        return ended
    }

    /**
     * Bir dokunuşu tek ya da çift dokunma olarak sınıflar ([nowMs] monoton saat).
     * Önceki dokunuştan [DOUBLE_TAP_MS] içinde gelen ikinci dokunuş çift dokunmadır.
     */
    fun classifyTap(nowMs: Long): TokGesture {
        val previous = lastTapAtMs
        return if (previous != Long.MIN_VALUE && nowMs - previous in 0..DOUBLE_TAP_MS) {
            lastTapAtMs = Long.MIN_VALUE
            TokGesture.DoubleTap
        } else {
            lastTapAtMs = nowMs
            TokGesture.Tap
        }
    }

    companion object {
        /** Profil geçişi için gereken sola kaydırma oranı. */
        const val SWIPE_FRACTION = 0.25f
        const val DOUBLE_TAP_MS = 300L
    }
}
