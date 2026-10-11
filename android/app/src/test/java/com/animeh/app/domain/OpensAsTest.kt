package com.animeh.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpensAsTest {

    @Test
    fun `an anime episode with stray pages still opens the player`() {
        // The live bug: manga pages attached to an anime episode sent
        // "devam et" to the reader, on somebody else's chapter.
        assertEquals(KIND_ANIME, opensAs(KIND_ANIME, pageCount = 6))
    }

    @Test
    fun `the work's kind decides`() {
        assertEquals(KIND_MANGA, opensAs(KIND_MANGA, pageCount = 0))
        assertEquals(KIND_NOVEL, opensAs(KIND_NOVEL, pageCount = 3))
    }

    @Test
    fun `pages decide only when the kind is unknown`() {
        assertEquals(KIND_MANGA, opensAs("", pageCount = 4))
        assertEquals(KIND_ANIME, opensAs("", pageCount = 0))
    }

    @Test
    fun `remaining label says minutes on an episode and percent on a chapter`() {
        fun item(kind: String, position: Int, duration: Int) = ContinueItem(
            workId = 1, workKind = kind, workTitle = "", workSlug = "", posterUrl = "",
            episodeId = 1, episodeNumber = 1, seasonNumber = 1, episodeTitle = "", thumbnailUrl = "",
            progress = Progress(position, duration, completed = false),
        )

        assertEquals("18 dk kaldı", item(KIND_ANIME, 400, 1440).remainingLabel)
        assertEquals("%50", item(KIND_MANGA, 9, 18).remainingLabel)
        assertNull(item(KIND_ANIME, 400, 0).remainingLabel)
    }
}
