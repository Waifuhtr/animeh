package com.animeh.app.ui.shorts

import com.animeh.app.data.remote.dto.ShortCreatorDto
import com.animeh.app.data.remote.dto.ShortCreatorResultDto
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.data.remote.dto.ShortExploreTagDto
import com.animeh.app.data.remote.dto.ShortSearchDto
import com.animeh.app.data.remote.dto.ShortSoundDto
import com.animeh.app.data.remote.dto.ShortTagDto
import com.animeh.app.data.repository.ShortsRepository
import com.animeh.app.ui.screens.shorts.search.EXPLORE_TAG_STRIP_LIMIT
import com.animeh.app.ui.screens.shorts.search.TokSearchTab
import com.animeh.app.ui.screens.shorts.search.isSearchEmptyForTab
import com.animeh.app.ui.screens.shorts.search.mergeSearchPage
import com.animeh.app.ui.screens.shorts.search.sanitizeExploreStrips
import com.animeh.app.ui.screens.shorts.search.searchPageOffset
import com.animeh.app.ui.screens.shorts.search.searchTabForType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokSearchAndExploreLogicTest {

    @Test
    fun exploreStripsDropEmptyAndCapAtSix() {
        val nineVideos = (1L..9L).map { ShortDto(id = it) }
        val raw = listOf(
            ShortExploreTagDto(tag = "#anime", items = nineVideos),
            ShortExploreTagDto(tag = "   ", items = nineVideos),
            ShortExploreTagDto(tag = "amv", items = emptyList()),
        )
        val clean = sanitizeExploreStrips(raw)
        assertEquals(1, clean.size)
        assertEquals("anime", clean.first().tag)
        assertEquals(EXPLORE_TAG_STRIP_LIMIT, clean.first().items.size)
    }

    @Test
    fun searchTabsMapToRepositoryTypeConstants() {
        assertEquals(ShortsRepository.SEARCH_TOP, TokSearchTab.TOP.apiType)
        assertEquals(ShortsRepository.SEARCH_VIDEOS, TokSearchTab.VIDEOS.apiType)
        assertEquals(ShortsRepository.SEARCH_USERS, TokSearchTab.USERS.apiType)
        assertEquals(ShortsRepository.SEARCH_SOUNDS, TokSearchTab.SOUNDS.apiType)
        assertEquals(ShortsRepository.SEARCH_TAGS, TokSearchTab.TAGS.apiType)

        TokSearchTab.entries.forEach { tab ->
            assertEquals(tab, searchTabForType(tab.apiType))
        }
        assertEquals(TokSearchTab.TOP, searchTabForType("invalid"))
    }

    @Test
    fun searchPageOffsetMatchesActiveTabCollection() {
        val dto = ShortSearchDto(
            videos = listOf(ShortDto(id = 1), ShortDto(id = 2)),
            creators = listOf(ShortCreatorResultDto(ShortCreatorDto(id = 5))),
            sounds = listOf(ShortSoundDto(id = 1), ShortSoundDto(id = 2), ShortSoundDto(id = 3)),
            tags = listOf(ShortTagDto(tag = "a", key = "a"), ShortTagDto(tag = "b", key = "b"), ShortTagDto(tag = "c", key = "c"), ShortTagDto(tag = "d", key = "d")),
        )
        assertEquals(2, searchPageOffset(TokSearchTab.TOP, dto))
        assertEquals(2, searchPageOffset(TokSearchTab.VIDEOS, dto))
        assertEquals(1, searchPageOffset(TokSearchTab.USERS, dto))
        assertEquals(3, searchPageOffset(TokSearchTab.SOUNDS, dto))
        assertEquals(4, searchPageOffset(TokSearchTab.TAGS, dto))
    }

    @Test
    fun mergeSearchPageDeduplicatesPerTab() {
        val first = ShortSearchDto(
            videos = listOf(ShortDto(id = 1L), ShortDto(id = 2L)),
            creators = listOf(ShortCreatorResultDto(ShortCreatorDto(id = 10L))),
            sounds = listOf(ShortSoundDto(id = 20L)),
            tags = listOf(ShortTagDto(tag = "naruto", key = "naruto")),
            hasMore = true,
        )

        val mergedVideos = mergeSearchPage(
            TokSearchTab.VIDEOS,
            first,
            ShortSearchDto(videos = listOf(ShortDto(id = 2L), ShortDto(id = 3L)), hasMore = false),
        )
        assertEquals(listOf(1L, 2L, 3L), mergedVideos.videos.map { it.id })
        assertFalse(mergedVideos.hasMore)

        val mergedUsers = mergeSearchPage(
            TokSearchTab.USERS,
            first,
            ShortSearchDto(creators = listOf(ShortCreatorResultDto(ShortCreatorDto(id = 10L)), ShortCreatorResultDto(ShortCreatorDto(id = 11L)))),
        )
        assertEquals(listOf(10L, 11L), mergedUsers.creators.map { it.creator.id })

        val mergedSounds = mergeSearchPage(
            TokSearchTab.SOUNDS,
            first,
            ShortSearchDto(sounds = listOf(ShortSoundDto(id = 20L), ShortSoundDto(id = 21L))),
        )
        assertEquals(listOf(20L, 21L), mergedSounds.sounds.map { it.id })

        val mergedTags = mergeSearchPage(
            TokSearchTab.TAGS,
            first,
            ShortSearchDto(tags = listOf(ShortTagDto(tag = "naruto", key = "naruto"), ShortTagDto(tag = "bleach", key = "bleach"))),
        )
        assertEquals(listOf("naruto", "bleach"), mergedTags.tags.map { it.key })
    }

    @Test
    fun searchEmptyCheckMatchesSelectedTab() {
        val onlyTags = ShortSearchDto(tags = listOf(ShortTagDto(tag = "anime", key = "anime")))
        assertFalse(isSearchEmptyForTab(TokSearchTab.TOP, onlyTags))
        assertFalse(isSearchEmptyForTab(TokSearchTab.TAGS, onlyTags))
        assertTrue(isSearchEmptyForTab(TokSearchTab.VIDEOS, onlyTags))
        assertTrue(isSearchEmptyForTab(TokSearchTab.USERS, onlyTags))
        assertTrue(isSearchEmptyForTab(TokSearchTab.SOUNDS, onlyTags))
    }
}
