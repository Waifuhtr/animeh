package com.animeh.app.ui.shorts

import com.animeh.app.R
import com.animeh.app.data.remote.dto.ShortCreatorDto
import com.animeh.app.data.remote.dto.ShortNotificationDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.screens.shorts.inbox.InboxTapTarget
import com.animeh.app.ui.screens.shorts.inbox.TokInboxFilter
import com.animeh.app.ui.screens.shorts.inbox.inboxFilterForKind
import com.animeh.app.ui.screens.shorts.inbox.inboxMessageHasActorArg
import com.animeh.app.ui.screens.shorts.inbox.inboxMessageResForKind
import com.animeh.app.ui.screens.shorts.inbox.resolveInboxTap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokInboxLogicTest {

    @Test
    fun filterChipsMapToRepositoryKindConstants() {
        assertEquals(ShortsRepository.NOTE_KIND_ALL, TokInboxFilter.ALL.apiKind)
        assertEquals(ShortsRepository.NOTE_KIND_LIKES, TokInboxFilter.LIKES.apiKind)
        assertEquals(ShortsRepository.NOTE_KIND_COMMENTS, TokInboxFilter.COMMENTS.apiKind)
        assertEquals(ShortsRepository.NOTE_KIND_MENTIONS, TokInboxFilter.MENTIONS.apiKind)
        assertEquals(ShortsRepository.NOTE_KIND_FOLLOWERS, TokInboxFilter.FOLLOWERS.apiKind)

        TokInboxFilter.entries.forEach { filter ->
            assertEquals(filter, inboxFilterForKind(filter.apiKind))
        }
        assertEquals(TokInboxFilter.ALL, inboxFilterForKind("unknown_kind"))
    }

    @Test
    fun tapPrefersShortWhenShortIdPresentOtherwiseCreator() {
        val withShort = ShortNotificationDto(
            kind = ShortsRepository.NOTE_LIKE,
            actor = ShortCreatorDto(id = 10L),
            shortId = 99L,
        )
        assertEquals(InboxTapTarget.Short(99L), resolveInboxTap(withShort))

        val followOnly = ShortNotificationDto(
            kind = ShortsRepository.NOTE_FOLLOW,
            actor = ShortCreatorDto(id = 10L),
            shortId = 0L,
        )
        assertEquals(InboxTapTarget.Creator(10L), resolveInboxTap(followOnly))

        val orphan = ShortNotificationDto(kind = ShortsRepository.NOTE_SCHEDULED_LIVE)
        assertEquals(InboxTapTarget.None, resolveInboxTap(orphan))
    }

    @Test
    fun allNotificationKindsHaveDedicatedTurkishStrings() {
        assertEquals(R.string.tok_note_follow, inboxMessageResForKind(ShortsRepository.NOTE_FOLLOW))
        assertEquals(R.string.tok_note_like, inboxMessageResForKind(ShortsRepository.NOTE_LIKE))
        assertEquals(R.string.tok_note_comment, inboxMessageResForKind(ShortsRepository.NOTE_COMMENT))
        assertEquals(R.string.tok_inbox_note_mention, inboxMessageResForKind(ShortsRepository.NOTE_MENTION))
        assertEquals(R.string.tok_inbox_note_repost, inboxMessageResForKind(ShortsRepository.NOTE_REPOST))
        assertEquals(R.string.tok_inbox_note_comment_reply, inboxMessageResForKind(ShortsRepository.NOTE_COMMENT_REPLY))
        assertEquals(R.string.tok_inbox_note_comment_like, inboxMessageResForKind(ShortsRepository.NOTE_COMMENT_LIKE))
        assertEquals(R.string.tok_inbox_note_pin, inboxMessageResForKind(ShortsRepository.NOTE_PIN))
        assertEquals(R.string.tok_inbox_note_scheduled_live, inboxMessageResForKind(ShortsRepository.NOTE_SCHEDULED_LIVE))
        assertEquals(R.string.tok_inbox_note_generic, inboxMessageResForKind("something_else"))

        assertFalse(inboxMessageHasActorArg(ShortsRepository.NOTE_SCHEDULED_LIVE))
        assertTrue(inboxMessageHasActorArg(ShortsRepository.NOTE_MENTION))
    }
}
