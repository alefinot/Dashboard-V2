package com.alefinot.dashboardpp.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The editor's edit rules against the sanitizer they mirror
 * (`src/layout.cpp:sanitizeWidgets`): nothing the draft layer produces may get a
 * widget dropped by the unit — snap, bounds, minimum, overlap, one-weather and
 * the element-used-once rule all have to hold *before* `layout.set`.
 */
class LayoutEditTest {

    private fun panel(
        x: Int = 0, y: Int = 0, w: Int = 64, h: Int = 64, title: String = "A",
        rows: Int = 2, cols: Int = 2, items: List<WidgetItem> = emptyList(),
    ) = Widget(Widget.KIND_PANEL, x, y, w, h, title = title, rows = rows, cols = cols, items = items)

    private fun doc(vararg ws: Widget) = LayoutDoc(widgets = ws.toList())

    @Test
    fun snapFloorsToTheGrid() {
        assertEquals(4, LayoutEdit.snap4(7))
        assertEquals(0, LayoutEdit.snap4(3))
        assertEquals(480, LayoutEdit.snap4(483))
        assertEquals(-4, LayoutEdit.snap4(-1))  // floor, not truncate — the clamp saves it
    }

    @Test
    fun moveSnapsAndStaysOnScreen() {
        val d = doc(panel(10, 10, 64, 64))
        val moved = LayoutEdit.move(d, 0, 113, 330)
        assertEquals(112, moved.widgets[0].x)
        // y clamped so the whole 64-high widget stays on the 320 panel.
        assertEquals(256, moved.widgets[0].y)
    }

    @Test
    fun moveCollidingOnBothAxesSlidesOnOneAxis() {
        val a = panel(100, 100, 64, 64, "A")
        val b = panel(0, 0, 64, 64, "B")
        // Target (108,108) collides with A; x alone (108,0) and y alone (0,108) do not,
        // and the x axis wins the fallback because it is tried first.
        val moved = LayoutEdit.move(doc(a, b), 1, 108, 108)
        assertEquals(108, moved.widgets[1].x)
        assertEquals(0, moved.widgets[1].y)
    }

    @Test
    fun moveIntoAWalledCornerIsRefusedUnchanged() {
        val b = panel(200, 100, 64, 64, "B")
        // A blocks the x-only fallback, C the y-only fallback, D the corner itself:
        // nothing is free, so the widget stays exactly where it was.
        val d = doc(
            panel(100, 100, 64, 64, title = "A"),
            panel(200, 200, 64, 64, title = "C"),
            panel(100, 200, 64, 64, title = "D"),
            b,
        )
        val moved = LayoutEdit.move(d, 3, 100, 200)
        assertEquals(d, moved)
    }

    @Test
    fun resizeKeepsMinimumAndEdge() {
        val d = doc(panel(0, 0, 100, 100))
        val grown = LayoutEdit.resize(d, 0, 490, 340)
        assertEquals(480, grown.widgets[0].w)
        assertEquals(320, grown.widgets[0].h)
        val shrunk = LayoutEdit.resize(d, 0, 3, 3)
        assertEquals(16, shrunk.widgets[0].w)
        assertEquals(16, shrunk.widgets[0].h)
    }

    @Test
    fun resizeBlockedByNeighbourRefuses() {
        val d = doc(
            panel(0, 0, 100, 100, "A"),
            panel(0, 104, 200, 216, "B"),   // wall below A
            panel(104, 0, 200, 100, title = "C"),  // wall right of A
        )
        // Growing A both ways hits both walls, and each single-axis fallback hits one.
        val grown = LayoutEdit.resize(d, 0, 300, 300)
        assertEquals(100, grown.widgets[0].w)
        assertEquals(100, grown.widgets[0].h)
    }

    @Test
    fun addPanelPicksAFreeSpotAndStopsAtTheCap() {
        var d = doc(panel(0, 0, 480, 316, "strip"))
        // The 160x112 default cannot fit in the 4 px left over under the strip.
        assertNull(LayoutEdit.addPanel(d))
        d = doc()
        val added = LayoutEdit.addPanel(d)
        assertNotNull(added)
        assertEquals(0, added!!.widgets[0].x)
        assertEquals(0, added.widgets[0].y)
        var full = LayoutDoc(widgets = (0..7).map { panel(0, it * 40, 64, 36, "w$it") })
        assertEquals(8, full.widgets.size)
        assertNull(LayoutEdit.addPanel(full))
    }

    @Test
    fun onlyOneWeatherCard() {
        val d = doc(Widget(Widget.KIND_WEATHER, 0, 288, 480, 32))
        assertNull(LayoutEdit.addWeather(d))
        assertNotNull(LayoutEdit.addWeather(doc()))
    }

    @Test
    fun addElementOnceAcrossTheWholeDocument() {
        val d = doc(panel(title = "A"), panel(100, 0, 64, 64, title = "B"))
        val once = LayoutEdit.addItem(d, 0, "speed")
        assertNotNull(once)
        // Second widget cannot claim what the first already placed.
        assertNull(LayoutEdit.addItem(once!!, 1, "speed"))
        // Weather owns its card whole; unknown ids are not on the palette.
        assertNull(LayoutEdit.addItem(doc(Widget(Widget.KIND_WEATHER, 0, 0, 480, 32)), 0, "speed"))
        assertNull(LayoutEdit.addItem(d, 0, "ghostDigits"))
    }

    @Test
    fun itemOrderIsThePlacementOrder() {
        var d = doc(panel(items = listOf(WidgetItem("speed"), WidgetItem("clock"), WidgetItem("ble"))))
        d = LayoutEdit.moveItem(d, 0, "ble", -2)
        assertEquals(listOf("ble", "speed", "clock"), d.widgets[0].items.map { it.id })
        // Coerced at the edges, never wraps.
        d = LayoutEdit.moveItem(d, 0, "ble", -9)
        assertEquals(listOf("ble", "speed", "clock"), d.widgets[0].items.map { it.id })
    }

    @Test
    fun spansClampToTheGridsOwnEdges() {
        var d = doc(panel(cols = 2, rows = 1, items = listOf(WidgetItem("speed", colSpan = 2, rowSpan = 2))))
        d = LayoutEdit.setSpan(d, 0, "speed", 9, 9)
        assertEquals(2, d.widgets[0].items[0].colSpan)
        assertEquals(1, d.widgets[0].items[0].rowSpan)
        // And shrinking the grid under a span re-clamps it, like the sanitizer does.
        val wide = doc(panel(cols = 3, items = listOf(WidgetItem("speed", colSpan = 3))))
        val narrowed = LayoutEdit.setStyle(wide, 0) { copy(cols = 2) }
        assertEquals(2, narrowed.widgets[0].items[0].colSpan)
    }

    @Test
    fun styleEditsNormalizeWhatTheSanitizerNormalizes() {
        val d = doc(panel())
        val s = LayoutEdit.setStyle(d, 0) {
            copy(
                title = "a\"b\\c",
                bg = "  #0F0F0F ",
                border = "not-a-color",
                titleColor = "#FFF",
                radius = 99,
                gap = 100,
                pad = -5,
            )
        }.widgets[0]
        assertEquals("abc", s.title)
        assertEquals("#0f0f0f", s.bg)
        assertEquals(Widget.DEFAULT_BORDER, s.border)
        assertEquals(Widget.DEFAULT_TITLE_COLOR, s.titleColor)
        assertEquals(8, s.radius)
        assertEquals(32, s.gap)
        assertEquals(0, s.pad)
    }

    @Test
    fun longTitlesAreCutToSixteenPrintables() {
        val long = LayoutEdit.sanitizeTitle("0123456789ABCDEFXYZ")
        assertEquals(16, long.length)
        assertEquals("", LayoutEdit.sanitizeTitle("\u0001\u007F"))
    }

    @Test
    fun removeWidgetShiftsNothingBehindTheSelectionWrong() {
        val d = doc(panel(0, 0, 64, 64, "A"), panel(100, 0, 64, 64, "B"), panel(200, 0, 64, 64, "C"))
        val r = LayoutEdit.remove(d, 0)
        assertEquals(listOf("B", "C"), r.widgets.map { it.title })
    }

    @Test
    fun weatherStyleFieldsStayAtTheFirmwaresShape() {
        val d = doc(Widget(Widget.KIND_WEATHER, 0, 288, 480, 32))
        val s = LayoutEdit.setStyle(d, 0) { copy(rows = 4, cols = 4, gap = 8, pad = 8) }
        assertEquals(1, s.widgets[0].rows)
        assertEquals(1, s.widgets[0].cols)
        assertEquals(0, s.widgets[0].gap)
        assertEquals(0, s.widgets[0].pad)
        assertTrue(s.widgets[0].items.isEmpty())
    }
}
