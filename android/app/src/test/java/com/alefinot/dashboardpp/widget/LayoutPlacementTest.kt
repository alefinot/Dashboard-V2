package com.alefinot.dashboardpp.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The editor's preview geometry against the firmware's `updateWidgetFrame()`
 * (`src/ui.cpp:3114-3157`). These cases pin the contract the preview must keep:
 * if they ever disagree, the phone shows a screen the panel will not draw.
 */
class LayoutPlacementTest {

    private fun panel(
        title: String = "",
        x: Int = 0, y: Int = 0, w: Int = 200, h: Int = 120,
        rows: Int = 2, cols: Int = 2, gap: Int = 4, pad: Int = 8,
        items: List<WidgetItem> = emptyList(),
    ) = Widget(Widget.KIND_PANEL, x, y, w, h, title = title, rows = rows, cols = cols, gap = gap, pad = pad, items = items)

    @Test
    fun titledTitleBandReplacesTopPad() {
        val p = placeItems(panel(title = "Clock", y = 12, h = 120, pad = 8))
        // body: x + pad, y + 18; h - 18 - pad  (src/ui.cpp:3116-3119)
        assertEquals(8, p.body.x)
        assertEquals(30, p.body.y)
        assertEquals(184, p.body.w)
        assertEquals(94, p.body.h)  // 120 - 18 - 8
    }

    @Test
    fun noTitleNoBand() {
        val p = placeItems(panel(y = 12, h = 120, pad = 8))
        assertEquals(12, p.body.y)
        assertEquals(112, p.body.h)  // 120 - 0 - 8
    }

    @Test
    fun cellMathTruncatesLikeTheUnit() {
        // body 188 wide, 2 cols, 4 gap: (188 - 4)/2 = 92; body 101: (101-4)/2 = 48.
        val p = placeItems(panel(title = "t", x = 0, y = 0, w = 204, h = 120, pad = 8, gap = 4, cols = 2, rows = 2))
        assertEquals(92, p.cellW)
        val odd = placeItems(panel(w = 217, cols = 2))  // body 201: (201-4)/2 = 98
        assertEquals(98, odd.cellW)
    }

    @Test
    fun firstFitIsRowMajorAndClaimsWithoutGaps() {
        val p = placeItems(panel(
            title = "", x = 0, y = 0, w = 200, h = 120, pad = 0, gap = 4, rows = 2, cols = 2,
            items = listOf(WidgetItem("speed", colSpan = 2), WidgetItem("clock")),
        ))
        // speed takes row 0 full width; clock lands row 1 col 0. cw = (200-4)/2 = 98, ch = (120-4)/2 = 58.
        assertEquals(0, p.placed[0].rect.x)
        assertEquals(0, p.placed[0].rect.y)
        assertEquals(200, p.placed[0].rect.w)  // 2*98 + 4
        assertEquals(0, p.placed[1].rect.x)
        assertEquals(62, p.placed[1].rect.y)   // 58 + 4
    }

    @Test
    fun gridFullStopsTheRestHidden() {
        val items = (1..6).map { WidgetItem("sat") } // ids duplicate here on purpose: placement alone does not care
        val p = placeItems(panel(w = 200, h = 120, pad = 0, gap = 0, rows = 2, cols = 2, items = items))
        assertEquals(4, p.placed.size)
        assertEquals(2, p.unplaced.size)
    }

    @Test
    fun oversizedSpanFindsNoStartAndStaysHidden() {
        // rows=1, a rowSpan of 3: the firmware's `r + rs <= rows` loop never runs.
        val p = placeItems(panel(rows = 1, cols = 2, items = listOf(WidgetItem("odo", rowSpan = 3))))
        assertTrue(p.placed.isEmpty())
        assertEquals(1, p.unplaced.size)
    }

    @Test
    fun spanClampedToThreeStillFitsNoTwoColGrid() {
        // colSpan 9 -> 3, and cols=2 leaves no 3-wide start: hidden, exactly as the unit sees it.
        val p = placeItems(panel(cols = 2, rows = 1, pad = 0, gap = 0, w = 200, h = 120, items = listOf(WidgetItem("odo", colSpan = 9))))
        assertTrue(p.placed.isEmpty())
    }

    @Test
    fun degenerateGridDrawsChromeOnly() {
        val p = placeItems(panel(w = 40, h = 40, pad = 0, gap = 4, rows = 6, cols = 6, items = listOf(WidgetItem("sat"))))
        assertFalse(p.usable)
        // (40 - 5*4)/6 = 3 < 8 -> the unit draws the chrome and no cells.
        assertTrue(p.placed.isEmpty())
        assertEquals(1, p.unplaced.size)
    }

    @Test
    fun weatherOwnsItsCardWhole() {
        val w = Widget(Widget.KIND_WEATHER, 0, 288, 480, 32)
        val p = placeItems(w)
        assertFalse(p.usable)
        assertTrue(p.placed.isEmpty())
        assertTrue(p.unplaced.isEmpty())
    }

    @Test
    fun derivedBenchPanelMatchesTheUnit() {
        // The live derived layout on the bench unit: panel@8,4 464x284 with pad 4, gap 4,
        // rows 4 cols 5, first item speed 2x2 -> cw (464-8-16)/5 = 88, ch (284-4-12)/4 = 67.
        val p = placeItems(Widget(
            kind = Widget.KIND_PANEL, x = 8, y = 4, w = 464, h = 284,
            rows = 4, cols = 5, gap = 4, pad = 4,
            items = listOf(WidgetItem("speed", 2, 2), WidgetItem("ble")),
        ))
        assertEquals(88, p.cellW)
        assertEquals(67, p.cellH)
        assertEquals(CellRect(12, 4, 180, 138), p.placed[0].rect)
        // ble lands on the first free cell: row 0, col 2 -> (12 + 2*(88+4), 4).
        assertEquals(CellRect(196, 4, 88, 67), p.placed[1].rect)
    }
}
