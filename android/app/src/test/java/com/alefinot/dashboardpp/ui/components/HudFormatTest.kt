package com.alefinot.dashboardpp.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class HudFormatTest {

    @Test
    fun formatFixedMatchesStringFormatForHudValues() {
        val values = listOf(0.0, 0.04, 0.05, 0.15, 1.0, 12.34, 12.35, 42.0, 99.95, 100.0, 123.456, -1.25, -0.05)
        for (v in values) {
            for (places in 0..3) {
                assertEquals(
                    String.format(Locale.US, "%.${places}f", v),
                    formatFixed(v, places),
                )
            }
        }
    }

    @Test
    fun hudNumStillDashesForMissingValues() {
        assertEquals("—", hudNum(null))
    }
}
