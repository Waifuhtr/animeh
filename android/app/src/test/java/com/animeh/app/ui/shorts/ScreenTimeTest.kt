package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.wellbeing.ScreenTime
import com.animeh.app.ui.screens.shorts.wellbeing.checkScreenTimePin
import com.animeh.app.ui.screens.shorts.wellbeing.hashScreenTimePin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ScreenTimeTest {

    private val zone = ZoneOffset.UTC
    private fun epoch(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        LocalDate.of(year, month, day).atTime(hour, 0).toInstant(zone).toEpochMilli()

    @Test
    fun resetsCounterWhenDayChanges() {
        var now = epoch(2026, 11, 27, 23)
        val st = ScreenTime(dailyLimitMin = 40, nowMs = { now }, zone = zone)

        st.addUsage(30 * 60_000L)
        assertEquals(30, st.usedTodayMinutes)
        assertEquals("tok_minutes_2026-11-27", st.storageKey())

        // Ertesi güne geçince günlük sayaç sıfırlanır.
        now = epoch(2026, 11, 28, 0)
        assertEquals(0, st.usedTodayMinutes)
        assertEquals("tok_minutes_2026-11-28", st.storageKey())
        assertFalse(st.shouldBlock())
    }

    @Test
    fun blocksAtDailyLimit() {
        val now = epoch(2026, 11, 27)
        val st = ScreenTime(dailyLimitMin = 60, nowMs = { now }, zone = zone)

        st.addUsage(59 * 60_000L)
        assertFalse(st.shouldBlock())
        assertTrue(st.shouldBlock(limitMin = 40))

        st.addUsage(60_000L)
        assertTrue(st.shouldBlock())
        assertFalse(st.shouldBlock(limitMin = 0))
    }

    @Test
    fun remindsOncePerInterval() {
        val now = epoch(2026, 11, 27)
        val st = ScreenTime(breakEveryMin = 10, nowMs = { now }, zone = zone)

        assertFalse(st.addUsage(5 * 60_000L))
        assertFalse(st.addUsage(4 * 60_000L))
        assertTrue(st.addUsage(1 * 60_000L)) // 10 dk: bir kez
        assertFalse(st.addUsage(5 * 60_000L)) // 15 dk: henüz değil
        assertFalse(st.shouldRemind(10)) // aynı eşikte tekrar tetiklenmez
        assertTrue(st.addUsage(5 * 60_000L)) // 20 dk: ikinci kez

        // Parametreli shouldRemind bağımsız kullanım
        val st2 = ScreenTime(nowMs = { now }, zone = zone)
        st2.addUsage(20 * 60_000L)
        assertTrue(st2.shouldRemind(20))
        assertFalse(st2.shouldRemind(20))
    }

    @Test
    fun restoreIgnoresOtherDayAndPinHashChecks() {
        val now = epoch(2026, 11, 27)
        val st = ScreenTime(nowMs = { now }, zone = zone)
        st.restore(LocalDate.of(2026, 11, 26), 50 * 60_000L)
        assertEquals(0, st.usedTodayMinutes)

        st.restore(LocalDate.of(2026, 11, 27), 25 * 60_000L)
        assertEquals(25, st.usedTodayMinutes)

        val hash = hashScreenTimePin("1234")
        assertNotEquals("1234", hash)
        assertTrue(checkScreenTimePin("1234", hash))
        assertFalse(checkScreenTimePin("9999", hash))
        assertTrue(checkScreenTimePin("anything", ""))
    }
}
