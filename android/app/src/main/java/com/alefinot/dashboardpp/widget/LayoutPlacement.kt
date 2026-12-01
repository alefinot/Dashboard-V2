package com.alefinot.dashboardpp.widget

/**
 * The app's copy of the firmware's placement geometry.
 *
 * `updateWidgetFrame()` (`src/ui.cpp`) decides where every element sits inside a
 * widget: the title band, the padded body, the uniform cell grid, and the
 * row-major first-fit that hands cells to items in list order. The unit draws the
 * screen; this file only has to *predict* it, for the editor's preview and its
 * overflow warnings — the unit's echo stays ground truth (`layout.set` replies
 * with the accepted document, and the store adopts it).
 *
 * The two implementations must agree px for px, so every constant and every
 * truncation here is copied from `src/ui.cpp:3114-3157` deliberately: integer
 * division that rounds toward zero, the 8 px degeneracy floor, spans clamped to
 * 1..3 **after** the grid loop skips an oversized span. `LayoutPlacementTest`
 * pins the cases.
 */

/** A px rect on the 480×320 panel. */
data class CellRect(val x: Int, val y: Int, val w: Int, val h: Int)

/** One item that found cells, with the rect those cells occupy. */
data class PlacedItem(val item: WidgetItem, val rect: CellRect)

/**
 * The outcome of running one widget's items through its grid, exactly as
 * `updateWidgetFrame()` runs them.
 *
 * [usable] is false when the grid is degenerate (a cell below 8 px): the firmware
 * draws the chrome and nothing else, and the preview must say the same thing
 * rather than inventing a grid the panel will not show. [unplaced] items are
 * hidden by design — the grid was full before their turn came.
 */
data class Placement(
    val body: CellRect,
    val cellW: Int,
    val cellH: Int,
    val usable: Boolean,
    val placed: List<PlacedItem>,
    val unplaced: List<WidgetItem>,
)

/** The title band height — `WIDGET_TITLE_H` in `src/ui.cpp`; 0 without a title. */
const val WIDGET_TITLE_H = 18

/** The title band this widget's geometry uses. */
fun titleHeight(widget: Widget): Int = if (widget.title.isNotEmpty()) WIDGET_TITLE_H else 0

/**
 * Run [w]'s items through the firmware's row-major first-fit scan.
 *
 * Mirrors `src/ui.cpp:3114-3157` line for line: body inside the side/bottom pads
 * with the title band replacing the top pad; uniform cells with the gaps between;
 * degenerate below an 8 px cell; items earlier in the list claim cells first; a
 * span too big for the grid never places (the scan's bounds skip it) and the item
 * stays hidden. Weather widgets have no grid — they own their card whole.
 */
fun placeItems(w: Widget): Placement {
    val titleH = titleHeight(w)
    val body = CellRect(w.x + w.pad, w.y + titleH, w.w - 2 * w.pad, w.h - titleH - w.pad)
    if (w.isWeather) return Placement(body, 0, 0, false, emptyList(), emptyList())

    val rows = w.rows.coerceIn(1, 6)
    val cols = w.cols.coerceIn(1, 6)
    val gap = w.gap.coerceIn(0, 32)
    // Integer division toward zero, exactly as C++ computes it on the unit.
    val cw = (body.w - (cols - 1) * gap) / cols
    val ch = (body.h - (rows - 1) * gap) / rows
    if (cw < 8 || ch < 8) return Placement(body, cw, ch, false, emptyList(), w.items)

    val owner = IntArray(rows * cols) { -1 }
    val placed = ArrayList<PlacedItem>(w.items.size)
    val unplaced = ArrayList<WidgetItem>()

    for ((k, it) in w.items.withIndex()) {
        val cs = it.colSpan.coerceIn(1, 3)
        val rs = it.rowSpan.coerceIn(1, 3)

        // Row-major scan for the first free block, same bounds as the firmware's
        // `r + rs <= rows`: an oversized span finds no start row and stays hidden.
        var r0 = -1
        var c0 = -1
        rscann@ for (r in 0..rows - rs) {
            for (c in 0..cols - cs) {
                var free = true
                rr@ for (rr in r until r + rs) {
                    for (cc in c until c + cs) {
                        if (owner[rr * cols + cc] != -1) {
                            free = false
                            break@rr
                        }
                    }
                }
                if (free) {
                    r0 = r; c0 = c
                    break@rscann
                }
            }
        }
        if (r0 < 0) {
            unplaced += it
            continue
        }
        for (rr in r0 until r0 + rs) for (cc in c0 until c0 + cs) owner[rr * cols + cc] = k

        placed += PlacedItem(
            it,
            CellRect(
                body.x + c0 * (cw + gap),
                body.y + r0 * (ch + gap),
                cs * cw + (cs - 1) * gap,
                rs * ch + (rs - 1) * gap,
            ),
        )
    }
    return Placement(body, cw, ch, true, placed, unplaced)
}
