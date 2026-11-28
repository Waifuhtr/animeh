package com.animeh.app.ui.shorts

import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortSoundDto
import com.animeh.app.ui.screens.shorts.search.pushRecent
import com.animeh.app.ui.screens.shorts.search.searchHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokSearchHistoryTest {

    @Test
    fun newestFirstAndDeduplicated() {
        var list = emptyList<String>()
        list = pushRecent(list, "naruto")
        list = pushRecent(list, "one piece")
        list = pushRecent(list, "  Naruto ")
        assertEquals(listOf("Naruto", "one piece"), list)
    }

    @Test
    fun cappedAtTen() {
        var list = emptyList<String>()
        repeat(15) { list = pushRecent(list, "q$it") }
        assertEquals(10, list.size)
        assertEquals("q14", list.first())
        assertEquals("q5", list.last())
    }

    @Test
    fun trimsAndIgnoresBlank() {
        val list = listOf("a", "b")
        assertEquals(list, pushRecent(list, "   "))
        assertEquals("çok boşluk", pushRecent(emptyList(), "  çok \n  boşluk ").first())
        assertEquals(100, pushRecent(emptyList(), "x".repeat(300)).first().length)
    }

    @Test
    fun hintPrefersFirstTagThenSound() {
        val sound = ShortSoundDto(title = "Orijinal ses")
        assertEquals("anime", searchHint(ShortDto(tags = listOf("#anime", "edit"), sound = sound)))
        assertEquals("Orijinal ses", searchHint(ShortDto(tags = listOf(" ", "#"), sound = sound)))
        assertNull(searchHint(ShortDto(sound = ShortSoundDto(title = "  "))))
        assertNull(searchHint(ShortDto()))
    }
}
