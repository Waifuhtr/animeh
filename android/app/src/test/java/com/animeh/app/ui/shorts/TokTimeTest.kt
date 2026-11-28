package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.feed.parseTokTime
import com.animeh.app.ui.screens.shorts.feed.tokAgo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TokTimeTest {
    private val base = parseTokTime("2026-11-20 12:00:00") ?: error("parse")

    @Test fun parsesBothShapes() {
        assertEquals(base, parseTokTime("2026-11-20T12:00:00+00:00"))
        assertNull(parseTokTime(""))
        assertNull(parseTokTime("dün"))
    }

    @Test fun shortForms() {
        val c = "2026-11-20 12:00:00"
        assertEquals("şimdi", tokAgo(c, base + 30_000))
        assertEquals("5dk", tokAgo(c, base + 5 * 60_000))
        assertEquals("3sa", tokAgo(c, base + 3 * 3_600_000))
        assertEquals("2g", tokAgo(c, base + 2 * 86_400_000L))
        assertEquals("2h", tokAgo(c, base + 15 * 86_400_000L))
        assertEquals("20.11.2026", tokAgo(c, base + 40 * 86_400_000L))
        assertNull(tokAgo("", base))
    }
}
