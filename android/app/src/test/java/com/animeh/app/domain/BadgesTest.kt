package com.animeh.app.domain

import com.animeh.app.data.remote.dto.MangaStatsDto
import com.animeh.app.data.remote.dto.NovelStatsDto
import com.animeh.app.data.remote.dto.UserStatsDto
import com.animeh.app.ui.screens.insights.ago
import com.animeh.app.reader.readerProgressLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class BadgesTest {

    @Test
    fun `badges follow the profile's numbers`() {
        val badges = Badges.from(
            UserStatsDto(
                episodesCompleted = 51,
                secondsWatched = 11 * 3600,
                manga = MangaStatsDto(chaptersCompleted = 3),
                novel = NovelStatsDto(chaptersCompleted = 1),
            )
        ).associateBy { it.id }

        assertTrue(badges.getValue("first").earned)
        assertTrue(badges.getValue("marathon").earned)
        assertFalse(badges.getValue("legend").earned)
        assertTrue(badges.getValue("hours10").earned)
        assertTrue(badges.getValue("allround").earned)
        assertEquals(0.3f, badges.getValue("pages").fraction, 0.001f)
    }

    @Test
    fun `time ago reads in Turkish`() {
        val now = LocalDateTime.parse("2026-10-11T12:00:00")
        assertEquals("az önce", ago("2026-10-11 11:59:40", now))
        assertEquals("15 dk önce", ago("2026-10-11 11:45:00", now))
        assertEquals("3 sa önce", ago("2026-10-11 09:00:00", now))
        assertEquals("2 gün önce", ago("2026-10-09 10:00:00", now))
        assertEquals("", ago("bozuk", now))
    }

    @Test
    fun `the reader says how far and how much is left`() {
        assertEquals("%22 · 14 sayfa kaldı", readerProgressLabel(4, 18))
        assertEquals("%100 · Son sayfa", readerProgressLabel(18, 18))
        assertEquals("", readerProgressLabel(1, 0))
    }
}
