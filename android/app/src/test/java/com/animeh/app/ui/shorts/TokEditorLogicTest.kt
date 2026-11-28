package com.animeh.app.ui.shorts

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import com.animeh.app.ui.screens.shorts.create.EditorExportDecision
import com.animeh.app.ui.screens.shorts.create.GainAudioProcessor
import com.animeh.app.ui.screens.shorts.create.StickerLayer
import com.animeh.app.ui.screens.shorts.create.TOK_COVER_TEXT_MAX
import com.animeh.app.ui.screens.shorts.create.TextLayer
import com.animeh.app.ui.screens.shorts.create.TokEdits
import com.animeh.app.ui.screens.shorts.create.TokFilter
import com.animeh.app.ui.screens.shorts.create.clampCoverMs
import com.animeh.app.ui.screens.shorts.create.decideEditorExport
import com.animeh.app.ui.screens.shorts.create.needsEditorEncode
import com.animeh.app.ui.screens.shorts.create.volumePercentToGain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TokEditorLogicTest {

    @Test
    fun volumePercentMapsAndClampsLinearly() {
        assertEquals(0f, volumePercentToGain(-20), 0.0001f)
        assertEquals(0f, volumePercentToGain(0), 0.0001f)
        assertEquals(0.25f, volumePercentToGain(25), 0.0001f)
        assertEquals(0.5f, volumePercentToGain(50), 0.0001f)
        assertEquals(1f, volumePercentToGain(100), 0.0001f)
        assertEquals(1f, volumePercentToGain(150), 0.0001f)
    }

    @Test
    fun decideEditorExportPassThroughWhenNoPixelOrAudioChange() {
        val empty = decideEditorExport(
            sourceUri = "file:///orig.mp4",
            edits = TokEdits(),
            originalVolumePercent = 100,
            voiceoverUri = null,
        )
        assertTrue(empty is EditorExportDecision.PassThrough)
        assertEquals("file:///orig.mp4", (empty as EditorExportDecision.PassThrough).uri)

        // Cover timestamp and cover text alone never trigger re-encode.
        val coverOnly = decideEditorExport(
            sourceUri = "content://media/42",
            edits = TokEdits(coverMs = 4_000L, coverText = "a".repeat(TOK_COVER_TEXT_MAX + 10)),
            originalVolumePercent = 100,
            voiceoverUri = "   ",
        )
        assertTrue(coverOnly is EditorExportDecision.PassThrough)
        val pt = coverOnly as EditorExportDecision.PassThrough
        assertEquals(TOK_COVER_TEXT_MAX, pt.edits.coverText.length)
        assertFalse(needsEditorEncode(pt.edits, 100, null))
    }

    @Test
    fun decideEditorExportEncodesOnPixelOrAudioEdits() {
        // Text layer triggers encode.
        val withText = decideEditorExport(
            sourceUri = "file:///orig.mp4",
            edits = TokEdits(texts = listOf(TextLayer("Merhaba"))),
            originalVolumePercent = 100,
            voiceoverUri = null,
        )
        assertTrue(withText is EditorExportDecision.Encode)
        assertEquals(1f, (withText as EditorExportDecision.Encode).originalGain, 0.0001f)
        assertNull(withText.voiceoverUri)

        // Sticker or filter triggers encode.
        assertTrue(needsEditorEncode(TokEdits(stickers = listOf(StickerLayer("🔥")))))
        assertTrue(needsEditorEncode(TokEdits(filter = TokFilter.Vivid)))

        // Volume attenuation triggers encode even with empty TokEdits.
        val attenuated = decideEditorExport(
            sourceUri = "file:///orig.mp4",
            edits = TokEdits(),
            originalVolumePercent = 40,
            voiceoverUri = null,
        )
        assertTrue(attenuated is EditorExportDecision.Encode)
        assertEquals(0.4f, (attenuated as EditorExportDecision.Encode).originalGain, 0.0001f)

        // Voiceover triggers encode even at 100% original volume and empty TokEdits.
        val voice = decideEditorExport(
            sourceUri = "file:///orig.mp4",
            edits = TokEdits(),
            originalVolumePercent = 100,
            voiceoverUri = "file:///vo.m4a",
        )
        assertTrue(voice is EditorExportDecision.Encode)
        assertEquals("file:///vo.m4a", (voice as EditorExportDecision.Encode).voiceoverUri)
    }

    @Test
    fun clampCoverMsRespectsVideoDuration() {
        assertEquals(-1L, clampCoverMs(-5L, 10_000L))
        assertEquals(0L, clampCoverMs(0L, 10_000L))
        assertEquals(5_000L, clampCoverMs(5_000L, 10_000L))
        assertEquals(10_000L, clampCoverMs(99_000L, 10_000L))
        assertEquals(2_500L, clampCoverMs(2_500L, 0L))
    }

    @OptIn(UnstableApi::class)
    @Test
    fun gainAudioProcessorScalesPcm16Samples() {
        val processor = GainAudioProcessor(0.5f)
        val format = AudioProcessor.AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT)
        val configured = processor.configure(format)
        assertEquals(format, configured)
        processor.flush()
        assertTrue(processor.isActive)

        val input = ByteBuffer.allocateDirect(4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(1_000)
            putShort(-2_000)
            flip()
        }
        processor.queueInput(input)
        val out = processor.output.order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(500.toShort(), out.short)
        assertEquals((-1_000).toShort(), out.short)

        // Full gain (1.0) is a no-op (inactive).
        val passthrough = GainAudioProcessor(1f)
        passthrough.configure(format)
        passthrough.flush()
        assertFalse(passthrough.isActive)
    }
}
