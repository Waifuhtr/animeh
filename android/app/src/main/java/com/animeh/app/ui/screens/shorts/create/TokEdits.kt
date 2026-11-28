package com.animeh.app.ui.screens.shorts.create

import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import kotlinx.serialization.Serializable

/** Kapak yazısının en uzun hâli (sunucu sınırıyla aynı). */
const val TOK_COVER_TEXT_MAX = 60

/** Tek bir metin katmanının en uzun hâli (açıklama sınırını aşmasın diye). */
const val TOK_LAYER_TEXT_MAX = 150

const val TOK_LAYER_SCALE_MIN = 0.3f
const val TOK_LAYER_SCALE_MAX = 4f

/** Renk filtreleri. */
@Serializable
enum class TokFilter { None, Warm, Cool, Mono, Vivid, Fade }

/**
 * Videonun üstüne yazılan metin. Konum kesirlerle (0..1, sol üst köşe 0,0);
 * [endMs] < 0 ise videonun sonuna kadar görünür.
 */
@Serializable
data class TextLayer(
    val text: String,
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.5f,
    val scale: Float = 1f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val startMs: Long = 0,
    val endMs: Long = -1,
)

/** Emoji çıkartması: metin katmanı gibi çizilir, renk yok. */
@Serializable
data class StickerLayer(
    val emoji: String,
    val xFrac: Float = 0.5f,
    val yFrac: Float = 0.5f,
    val scale: Float = 1f,
    val startMs: Long = 0,
    val endMs: Long = -1,
)

/**
 * Düzenleyicide yapılan her şey. Kapak alanları ([coverMs], [coverText])
 * yeniden kodlama gerektirmez — sunucuya ayrıca gider.
 */
@Serializable
data class TokEdits(
    val texts: List<TextLayer> = emptyList(),
    val stickers: List<StickerLayer> = emptyList(),
    val filter: TokFilter = TokFilter.None,
    val coverMs: Long = -1,
    val coverText: String = "",
) {
    /** Video piksellerine dokunan bir düzenleme var mı. */
    val needsEncode: Boolean
        get() = texts.any { it.text.isNotBlank() } ||
            stickers.any { it.emoji.isNotBlank() } ||
            filter != TokFilter.None

    /**
     * Sınırlara oturtulmuş kopya: kesirler 0..1, ölçek [TOK_LAYER_SCALE_MIN]..[TOK_LAYER_SCALE_MAX],
     * kapak yazısı ≤ [TOK_COVER_TEXT_MAX], boş katmanlar atılır.
     */
    fun normalized(): TokEdits = copy(
        texts = texts.filter { it.text.isNotBlank() }.map {
            it.copy(
                text = it.text.take(TOK_LAYER_TEXT_MAX),
                xFrac = clampFrac(it.xFrac),
                yFrac = clampFrac(it.yFrac),
                scale = clampScale(it.scale),
                startMs = it.startMs.coerceAtLeast(0),
            )
        },
        stickers = stickers.filter { it.emoji.isNotBlank() }.map {
            it.copy(
                xFrac = clampFrac(it.xFrac),
                yFrac = clampFrac(it.yFrac),
                scale = clampScale(it.scale),
                startMs = it.startMs.coerceAtLeast(0),
            )
        },
        coverMs = if (coverMs < 0) -1 else coverMs,
        coverText = coverText.trim().take(TOK_COVER_TEXT_MAX),
    )
}

private fun clampFrac(v: Float): Float = if (v.isNaN()) 0.5f else v.coerceIn(0f, 1f)

private fun clampScale(v: Float): Float = if (v.isNaN()) 1f else v.coerceIn(TOK_LAYER_SCALE_MIN, TOK_LAYER_SCALE_MAX)

/** Kesir (0..1, y aşağı) → Media3 NDC (-1..1, y yukarı). */
internal fun fracToNdcX(xFrac: Float): Float = clampFrac(xFrac) * 2f - 1f
internal fun fracToNdcY(yFrac: Float): Float = 1f - clampFrac(yFrac) * 2f

/** [startMs, endMs) aralığında mı; endMs < 0 sona kadar. */
internal fun visibleAt(timeMs: Long, startMs: Long, endMs: Long): Boolean =
    timeMs >= startMs && (endMs < 0 || timeMs < endMs)

/**
 * Media3 Transformer efektleri: önce renk filtresi, sonra tek bir
 * [OverlayEffect] içinde metin ve çıkartmalar. [w]×[h] çıktı boyutu; yazı
 * boyutu yüksekliğe göre seçilir. Düzenleme yoksa boş liste.
 */
@OptIn(UnstableApi::class)
fun TokEdits.toEffects(w: Int, h: Int): List<Effect> {
    val edits = normalized()
    if (!edits.needsEncode) return emptyList()

    val effects = mutableListOf<Effect>()
    effects += filterEffects(edits.filter)

    // Yazı boyutu kısa kenara göre: dikey ve yatay videoda aynı oranda görünür.
    val baseTextPx = (maxOf(minOf(w, h), 1) * 0.08f).coerceAtLeast(12f)
    val overlays = mutableListOf<TextureOverlay>()
    edits.texts.forEach { layer ->
        overlays += TimedTextOverlay(
            text = layer.text,
            sizePx = (baseTextPx * layer.scale).toInt(),
            color = layer.color,
            x = fracToNdcX(layer.xFrac),
            y = fracToNdcY(layer.yFrac),
            startMs = layer.startMs,
            endMs = layer.endMs,
        )
    }
    edits.stickers.forEach { layer ->
        overlays += TimedTextOverlay(
            text = layer.emoji,
            sizePx = (baseTextPx * 2f * layer.scale).toInt(),
            color = Color.WHITE,
            x = fracToNdcX(layer.xFrac),
            y = fracToNdcY(layer.yFrac),
            startMs = layer.startMs,
            endMs = layer.endMs,
        )
    }
    if (overlays.isNotEmpty()) effects += OverlayEffect(overlays)
    return effects
}

@OptIn(UnstableApi::class)
internal fun filterEffects(filter: TokFilter): List<Effect> = when (filter) {
    TokFilter.None -> emptyList()
    TokFilter.Warm -> listOf(RgbAdjustment.Builder().setRedScale(1.08f).setBlueScale(0.88f).build())
    TokFilter.Cool -> listOf(RgbAdjustment.Builder().setRedScale(0.9f).setBlueScale(1.1f).build())
    TokFilter.Mono -> listOf(RgbFilter.createGrayscaleFilter())
    TokFilter.Vivid -> listOf(HslAdjustment.Builder().adjustSaturation(25f).build(), Contrast(0.12f))
    TokFilter.Fade -> listOf(Contrast(-0.2f), Brightness(0.06f))
}

/** Yalnız [startMs, endMs) aralığında görünen metin katmanı. */
@OptIn(UnstableApi::class)
private class TimedTextOverlay(
    text: String,
    sizePx: Int,
    color: Int,
    x: Float,
    y: Float,
    private val startMs: Long,
    private val endMs: Long,
) : TextOverlay() {

    private val span = SpannableString(text).apply {
        setSpan(AbsoluteSizeSpan(sizePx.coerceAtLeast(1)), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private val shown: OverlaySettings = OverlaySettings.Builder()
        .setBackgroundFrameAnchor(x, y)
        .build()

    private val hidden: OverlaySettings = OverlaySettings.Builder()
        .setBackgroundFrameAnchor(x, y)
        .setAlphaScale(0f)
        .build()

    override fun getText(presentationTimeUs: Long): SpannableString = span

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
        if (visibleAt(presentationTimeUs / 1000, startMs, endMs)) shown else hidden
}
