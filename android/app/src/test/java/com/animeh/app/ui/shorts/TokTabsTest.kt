package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.theme.TokTab
import org.junit.Assert.assertEquals
import org.junit.Test

class TokTabsTest {

    @Test
    fun createIsAction() {
        assertEquals(listOf(TokTab.Create), TokTab.entries.filter { it.isAction })
    }

    @Test
    fun routesUnique() {
        val routes = TokTab.entries.map { it.route }
        assertEquals(routes.size, routes.toSet().size)
    }
}
