package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.feed.quickEmojis
import org.junit.Assert.assertEquals
import org.junit.Test

class TokCommentsTest {

    @Test
    fun quickEmojisInPlanOrder() {
        val emojis = quickEmojis()
        assertEquals(8, emojis.size)
        assertEquals(listOf("😂", "😍", "🥰", "😭", "🔥", "👏", "😮", "🙏"), emojis)
        assertEquals(emojis.size, emojis.toSet().size)
    }
}
