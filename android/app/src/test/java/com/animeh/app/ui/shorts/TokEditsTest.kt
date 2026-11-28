package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.create.StickerLayer
import com.animeh.app.ui.screens.shorts.create.TOK_COVER_TEXT_MAX
import com.animeh.app.ui.screens.shorts.create.TOK_LAYER_SCALE_MAX
import com.animeh.app.ui.screens.shorts.create.TOK_LAYER_SCALE_MIN
import com.animeh.app.ui.screens.shorts.create.TextLayer
import com.animeh.app.ui.screens.shorts.create.TokEdits
import com.animeh.app.ui.screens.shorts.create.TokFilter
import com.animeh.app.ui.screens.shorts.create.toEffects
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokEditsTest {

    @Test
    fun emptyAndCoverOnlyDoNotNeedEncode() {
        val empty = TokEdits()
        assertFalse(empty.needsEncode)
        assertTrue(empty.toEffects(1080, 1920).isEmpty())

        val coverOnly = TokEdits(coverMs = 2_500L, coverText = "Kapak başlığı")
        assertFalse(coverOnly.needsEncode)
        assertTrue(coverOnly.toEffects(1080, 1920).isEmpty())
    }

    @Test
    fun normalizedClampsFractionsScaleAndCoverText() {
        val raw = TokEdits(
            texts = listOf(
                TextLayer("  ", xFrac = 0.5f, yFrac = 0.5f),
                TextLayer("Selam", xFrac = -0.4f, yFrac = 1.9f, scale = 10f, startMs = -50),
            ),
            stickers = listOf(
                StickerLayer("", xFrac = 0.5f, yFrac = 0.5f),
                StickerLayer("🔥", xFrac = Float.NaN, yFrac = 2f, scale = 0.01f, startMs = -10),
            ),
            filter = TokFilter.Warm,
            coverMs = -5,
            coverText = "  " + "x".repeat(TOK_COVER_TEXT_MAX + 25) + "  ",
        )

        val norm = raw.normalized()
        assertEquals(1, norm.texts.size)
        assertEquals(0f, norm.texts[0].xFrac)
        assertEquals(1f, norm.texts[0].yFrac)
        assertEquals(TOK_LAYER_SCALE_MAX, norm.texts[0].scale)
        assertEquals(0L, norm.texts[0].startMs)

        assertEquals(1, norm.stickers.size)
        assertEquals(0.5f, norm.stickers[0].xFrac)
        assertEquals(1f, norm.stickers[0].yFrac)
        assertEquals(TOK_LAYER_SCALE_MIN, norm.stickers[0].scale)
        assertEquals(0L, norm.stickers[0].startMs)

        assertEquals(-1L, norm.coverMs)
        assertEquals(TOK_COVER_TEXT_MAX, norm.coverText.length)
    }

    @Test
    fun filterAndLayersProduceEffectsAndSerialize() {
        val edits = TokEdits(
            texts = listOf(TextLayer("Animeh", xFrac = 0.5f, yFrac = 0.3f)),
            stickers = listOf(StickerLayer("✨", xFrac = 0.2f, yFrac = 0.8f)),
            filter = TokFilter.Mono,
            coverMs = 1_000,
            coverText = "Özet",
        )
        assertTrue(edits.needsEncode)
        // 1 renk filtresi + 1 OverlayEffect
        assertEquals(2, edits.toEffects(1080, 1920).size)

        // Tüm filtreler efekt üretir (None hariç).
        TokFilter.entries.forEach { f ->
            val fx = TokEdits(filter = f).toEffects(720, 1280)
            if (f == TokFilter.None) assertTrue(fx.isEmpty()) else assertTrue(fx.isNotEmpty())
        }

        val encoded = Json.encodeToString(TokEdits.serializer(), edits)
        val decoded = Json.decodeFromString(TokEdits.serializer(), encoded)
        assertEquals(edits, decoded)
    }
}
