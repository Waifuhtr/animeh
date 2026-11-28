package com.animeh.app.ui.shorts

import com.animeh.app.data.remote.dto.ShortCreatorDto
import com.animeh.app.data.remote.dto.ShortKeywordFilterDto
import com.animeh.app.ui.screens.shorts.settings.KeywordValidationError
import com.animeh.app.ui.screens.shorts.settings.MAX_KEYWORD_FILTERS
import com.animeh.app.ui.screens.shorts.settings.MAX_KEYWORD_LENGTH
import com.animeh.app.ui.screens.shorts.settings.normaliseKeywordFilter
import com.animeh.app.ui.screens.shorts.settings.removeUnblockedUser
import com.animeh.app.ui.screens.shorts.settings.validateKeywordFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class TokSettingsLogicTest {

    @Test
    fun normaliseKeywordFilterUsesTurkishLowercase() {
        assertEquals("spoiler", normaliseKeywordFilter("  SPOİLER  "))
        assertEquals("izmir", normaliseKeywordFilter("İZMİR"))
        assertEquals("ışık", normaliseKeywordFilter("IŞIK"))
        assertEquals("çok boşluk", normaliseKeywordFilter("  çok   boşluk "))
    }

    @Test
    fun validateKeywordFilterEnforcesEmptyLengthDuplicateAndLimit() {
        val existing = listOf(ShortKeywordFilterDto(id = 1L, keyword = "spoiler"))

        assertEquals(KeywordValidationError.EMPTY, validateKeywordFilter("   ", existing))
        assertEquals(
            KeywordValidationError.TOO_LONG,
            validateKeywordFilter("a".repeat(MAX_KEYWORD_LENGTH + 1), existing),
        )
        assertEquals(
            KeywordValidationError.DUPLICATE,
            validateKeywordFilter("  SPOİLER ", existing),
        )
        assertEquals(
            KeywordValidationError.NONE,
            validateKeywordFilter("a".repeat(MAX_KEYWORD_LENGTH), existing),
        )

        val full = (1..MAX_KEYWORD_FILTERS).map { ShortKeywordFilterDto(id = it.toLong(), keyword = "k$it") }
        assertEquals(KeywordValidationError.LIMIT_REACHED, validateKeywordFilter("yeni", full))
    }

    @Test
    fun removeUnblockedUserFiltersOutTargetId() {
        val list = listOf(
            ShortCreatorDto(id = 1L, username = "a"),
            ShortCreatorDto(id = 2L, username = "b"),
            ShortCreatorDto(id = 3L, username = "c"),
        )
        assertEquals(listOf(1L, 3L), removeUnblockedUser(list, 2L).map { it.id })
    }
}
