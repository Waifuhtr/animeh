package com.animeh.app.ui.shorts

import com.animeh.app.core.AppError
import com.animeh.app.data.remote.dto.ShortDto
import com.animeh.app.ui.screens.shorts.profile.COLLECTION_NAME_MAX_LENGTH
import com.animeh.app.ui.screens.shorts.profile.CollectionNameError
import com.animeh.app.ui.screens.shorts.profile.PIN_LIMIT_CODE
import com.animeh.app.ui.screens.shorts.profile.TokProfileTab
import com.animeh.app.ui.screens.shorts.profile.appendUniqueShorts
import com.animeh.app.ui.screens.shorts.profile.applyPinUpdate
import com.animeh.app.ui.screens.shorts.profile.coerceProfileTab
import com.animeh.app.ui.screens.shorts.profile.formatTokCount
import com.animeh.app.ui.screens.shorts.profile.isPinLimitError
import com.animeh.app.ui.screens.shorts.profile.shouldLoadNextPage
import com.animeh.app.ui.screens.shorts.profile.validateCollectionName
import com.animeh.app.ui.screens.shorts.profile.visibleProfileTabs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokProfileLogicTest {

    @Test
    fun ownerSeesAllFiveTabs() {
        val tabs = visibleProfileTabs(
            isSelf = true,
            hasPublicCollections = false,
            likedPublic = false,
        )
        assertEquals(
            listOf(
                TokProfileTab.VIDEOS,
                TokProfileTab.PRIVATE,
                TokProfileTab.REPOSTS,
                TokProfileTab.FAVORITES,
                TokProfileTab.LIKED,
            ),
            tabs,
        )
    }

    @Test
    fun strangerSeesOnlyPublicTabs() {
        assertEquals(
            listOf(TokProfileTab.VIDEOS, TokProfileTab.REPOSTS),
            visibleProfileTabs(isSelf = false, hasPublicCollections = false, likedPublic = false),
        )
        assertEquals(
            listOf(TokProfileTab.VIDEOS, TokProfileTab.REPOSTS, TokProfileTab.FAVORITES),
            visibleProfileTabs(isSelf = false, hasPublicCollections = true, likedPublic = false),
        )
        assertEquals(
            listOf(TokProfileTab.VIDEOS, TokProfileTab.REPOSTS, TokProfileTab.LIKED),
            visibleProfileTabs(isSelf = false, hasPublicCollections = false, likedPublic = true),
        )
        assertEquals(
            listOf(TokProfileTab.VIDEOS, TokProfileTab.REPOSTS, TokProfileTab.FAVORITES, TokProfileTab.LIKED),
            visibleProfileTabs(isSelf = false, hasPublicCollections = true, likedPublic = true),
        )
    }

    @Test
    fun coerceProfileTabFallsBackToVideosWhenHidden() {
        val strangerTabs = visibleProfileTabs(isSelf = false, hasPublicCollections = false, likedPublic = false)
        assertEquals(TokProfileTab.VIDEOS, coerceProfileTab(TokProfileTab.PRIVATE, strangerTabs))
        assertEquals(TokProfileTab.REPOSTS, coerceProfileTab(TokProfileTab.REPOSTS, strangerTabs))
    }

    @Test
    fun pinLimitErrorRecognisedFromCodeOrTechnical() {
        assertTrue(isPinLimitError(AppError.Message("Limit aşıldı", code = PIN_LIMIT_CODE)))
        assertTrue(isPinLimitError(AppError.Server("409 pin_limit")))
        assertFalse(isPinLimitError(AppError.Forbidden("Yetki yok")))
        assertFalse(isPinLimitError(AppError.Network()))
    }

    @Test
    fun applyPinUpdateMovesPinnedVideosToTop() {
        val list = listOf(
            ShortDto(id = 1L, pinned = false),
            ShortDto(id = 2L, pinned = false),
            ShortDto(id = 3L, pinned = false),
        )
        val pinned = applyPinUpdate(list, shortId = 3L, pinned = true, pinnedAt = "2026-11-28 00:00:00")
        assertEquals(listOf(3L, 1L, 2L), pinned.map { it.id })
        assertTrue(pinned.first().pinned)

        val unpinned = applyPinUpdate(pinned, shortId = 3L, pinned = false, pinnedAt = null)
        assertFalse(unpinned.any { it.pinned })
    }

    @Test
    fun collectionNameValidationEnforcesBounds() {
        assertEquals(CollectionNameError.EMPTY, validateCollectionName("   "))
        assertEquals(CollectionNameError.NONE, validateCollectionName("  Favori Dövüşler "))
        assertEquals(CollectionNameError.NONE, validateCollectionName("a".repeat(COLLECTION_NAME_MAX_LENGTH)))
        assertEquals(CollectionNameError.TOO_LONG, validateCollectionName("a".repeat(COLLECTION_NAME_MAX_LENGTH + 1)))
    }

    @Test
    fun paginationThresholdRespectsGuards() {
        assertFalse(shouldLoadNextPage(lastVisibleIndex = 10, itemCount = 21, loading = false, appending = false, endReached = false))
        assertTrue(shouldLoadNextPage(lastVisibleIndex = 15, itemCount = 21, loading = false, appending = false, endReached = false))
        assertFalse(shouldLoadNextPage(lastVisibleIndex = 20, itemCount = 21, loading = true, appending = false, endReached = false))
        assertFalse(shouldLoadNextPage(lastVisibleIndex = 20, itemCount = 21, loading = false, appending = true, endReached = false))
        assertFalse(shouldLoadNextPage(lastVisibleIndex = 20, itemCount = 21, loading = false, appending = false, endReached = true))
        assertFalse(shouldLoadNextPage(lastVisibleIndex = 0, itemCount = 0, loading = false, appending = false, endReached = false))
    }

    @Test
    fun appendUniqueShortsDeduplicatesIds() {
        val current = listOf(ShortDto(id = 1L), ShortDto(id = 2L))
        val incoming = listOf(ShortDto(id = 2L), ShortDto(id = 3L), ShortDto(id = 4L))
        assertEquals(listOf(1L, 2L, 3L, 4L), appendUniqueShorts(current, incoming).map { it.id })
    }

    @Test
    fun formatTokCountFormatsTurkishUnits() {
        assertEquals("0", formatTokCount(-5L))
        assertEquals("42", formatTokCount(42L))
        assertEquals("999", formatTokCount(999L))
        assertEquals("1B", formatTokCount(1_000L))
        assertEquals("1,5B", formatTokCount(1_500L))
        assertEquals("125B", formatTokCount(125_400L))
        assertEquals("2M", formatTokCount(2_000_000L))
        assertEquals("2,4M", formatTokCount(2_400_000L))
    }
}
