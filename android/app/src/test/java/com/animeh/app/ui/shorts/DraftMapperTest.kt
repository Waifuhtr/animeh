package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.create.DraftMapper
import com.animeh.app.ui.screens.shorts.create.StickerLayer
import com.animeh.app.ui.screens.shorts.create.TOK_DESCRIPTION_MAX
import com.animeh.app.ui.screens.shorts.create.TextLayer
import com.animeh.app.ui.screens.shorts.create.TokDraft
import com.animeh.app.ui.screens.shorts.create.TokEdits
import com.animeh.app.ui.screens.shorts.create.TokFilter
import com.animeh.app.ui.screens.shorts.create.normalisePrivacy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DraftMapperTest {

    @Test
    fun roundTripPreservesAllFieldsAndEdits() {
        val edits = TokEdits(
            texts = listOf(TextLayer("Merhaba", xFrac = 0.25f, yFrac = 0.75f, scale = 1.5f, color = 0xFFFE2C55.toInt(), startMs = 500, endMs = 4_000)),
            stickers = listOf(StickerLayer("🔥", xFrac = 0.8f, yFrac = 0.2f, scale = 1.2f, startMs = 0, endMs = -1)),
            filter = TokFilter.Vivid,
            coverMs = 1_500,
            coverText = "Bölüm 1",
        )
        val draft = TokDraft(
            id = 42,
            sourceUri = "content://media/external/video/media/99",
            description = "Yeni video #anime",
            trimStartMs = 1_000,
            trimEndMs = 15_000,
            privacy = "friends",
            allowComments = false,
            allowStitch = true,
            allowDownload = false,
            edits = edits,
            publishAt = 1_800_000_000_000L,
            createdAt = 1_700_000_000_000L,
            updatedAt = 1_700_000_000_000L,
        )

        val entity = DraftMapper.toEntity(draft, nowMs = 1_750_000_000_000L)
        val restored = DraftMapper.fromEntity(entity)

        assertEquals(draft.id, restored.id)
        assertEquals(draft.sourceUri, restored.sourceUri)
        assertEquals(draft.description, restored.description)
        assertEquals(draft.trimStartMs, restored.trimStartMs)
        assertEquals(draft.trimEndMs, restored.trimEndMs)
        assertEquals("friends", restored.privacy)
        assertFalse(restored.allowComments)
        assertEquals(draft.allowStitch, restored.allowStitch)
        assertFalse(restored.allowDownload)
        assertEquals(edits, restored.edits)
        assertEquals(draft.publishAt, restored.publishAt)
        assertEquals(draft.createdAt, restored.createdAt)
        assertEquals(1_750_000_000_000L, restored.updatedAt)
    }

    @Test
    fun normalisesBadPrivacyTrimAndLongDescription() {
        val draft = TokDraft(
            sourceUri = "content://video/1",
            description = "a".repeat(TOK_DESCRIPTION_MAX + 500),
            trimStartMs = -500,
            trimEndMs = -10,
            privacy = "unknown",
        )
        val entity = DraftMapper.toEntity(draft, nowMs = 100L)
        assertEquals("everyone", entity.privacy)
        assertEquals(0L, entity.trimStartMs)
        assertEquals(-1L, entity.trimEndMs)
        assertEquals(TOK_DESCRIPTION_MAX, entity.description.length)
        assertEquals("self", normalisePrivacy(" SELF "))
        assertEquals("everyone", normalisePrivacy("bogus"))
    }

    @Test
    fun corruptEditsJsonFallsBackToEmpty() {
        assertEquals(TokEdits(), DraftMapper.editsFromJson(""))
        assertEquals(TokEdits(), DraftMapper.editsFromJson("{bozuk json"))
    }
}
