package com.animeh.app.ui.shorts

import com.animeh.app.ui.screens.shorts.wellbeing.ScreenTimeGateVerdict
import com.animeh.app.ui.screens.shorts.wellbeing.evaluateScreenTimeGate
import com.animeh.app.ui.screens.shorts.wellbeing.isValidScreenTimePin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTimeGateLogicTest {

    @Test
    fun validatesFourDigitAsciiPinsOnly() {
        assertTrue(isValidScreenTimePin("0000"))
        assertTrue(isValidScreenTimePin("1234"))
        assertTrue(isValidScreenTimePin("9876"))

        assertFalse(isValidScreenTimePin(""))
        assertFalse(isValidScreenTimePin("123"))
        assertFalse(isValidScreenTimePin("12345"))
        assertFalse(isValidScreenTimePin("12a4"))
        assertFalse(isValidScreenTimePin("12 4"))
    }

    @Test
    fun evaluatesGatePriorityOrder() {
        // Inactive always returns Inactive even if blocked or break is due.
        assertEquals(
            ScreenTimeGateVerdict.Inactive,
            evaluateScreenTimeGate(active = false, limitBlocked = true, limitUnlocked = false, breakDue = true),
        )

        // Active + limit reached + not unlocked -> DailyLimitBlocked takes priority over break reminder.
        assertEquals(
            ScreenTimeGateVerdict.DailyLimitBlocked,
            evaluateScreenTimeGate(active = true, limitBlocked = true, limitUnlocked = false, breakDue = true),
        )

        // Active + limit unlocked -> allows break reminder if due, otherwise Allowed.
        assertEquals(
            ScreenTimeGateVerdict.BreakReminder,
            evaluateScreenTimeGate(active = true, limitBlocked = true, limitUnlocked = true, breakDue = true),
        )
        assertEquals(
            ScreenTimeGateVerdict.Allowed,
            evaluateScreenTimeGate(active = true, limitBlocked = true, limitUnlocked = true, breakDue = false),
        )

        // Active + under limit + no break -> Allowed.
        assertEquals(
            ScreenTimeGateVerdict.Allowed,
            evaluateScreenTimeGate(active = true, limitBlocked = false, limitUnlocked = false, breakDue = false),
        )
    }
}
