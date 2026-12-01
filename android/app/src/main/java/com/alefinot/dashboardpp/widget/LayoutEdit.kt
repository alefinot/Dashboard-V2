package com.alefinot.dashboardpp.widget

/**
 * The editor's edits on a [LayoutDoc], with the firmware's rules applied early.
 *
 * The unit will sanitize anything it is sent (`src/layout.cpp:sanitizeWidgets`)
 * and echo what it accepted, so an editor that sent a nonsense document would not
 * corrupt anything — but an editor that *showed* nonsense for a round trip would
 * feel broken. So every edit here keeps the draft inside the sanitizer's rules:
 * the 4 px floor-snap, the 16 px minimum, the 480×320 bounds, the element-used-
 * once and one-weather rules, and no overlaps (the sanitizer drops an overlapping
 * widget whole, which is the one surprise an owner must never get from a drag).
 *
 * Where a gesture cannot be honoured the operation **refuses** — returns the
 * document unchanged (or null for creations) — instead of fighting the user for
 * the finger. `LayoutEditTest` pins every rule; the gesture layer just calls.
 */
object LayoutEdit {

    const val SCREEN_W = 480
    const val SCREEN_H = 320

    /** `WIDGET_SNAP` / `WIDGET_MIN` / `WIDGET_MAX` in `src/dashboard.h`. */
    const val SNAP = 4
    const val MIN_SIZE = 16
    const val MAX_WIDGETS = 8
    const val MAX_ITEMS = 18

    /** `WIDGET_TITLE_LEN - 1`: the sanitizer truncates titles to 16 printable chars. */
    const val TITLE_MAX = 16

    /**
     * Display names for the palette, mirroring the UI Layout section headers the
     * settings schema shows for the same elements (`element_header` ids in
     * `scripts/config_schema_presentation.json`), so the owner meets one name per
     * reading wherever they arrange the screen.
     */
    val PALETTE_LABELS = mapOf(
        "speed" to "Main Speed Number",
        "speedUnit" to "Speed Unit",
        "speedSource" to "Speed Source Icon",
        "clock" to "Clock",
        "date" to "Date",
        "odo" to "Odometer",
        "sat" to "Satellites",
        "tmr" to "Acceleration Timer",
        "bat" to "Battery",
        "avgSpeed" to "Average Speed",
        "maxSpeed" to "Max Speed",
        "avgKml" to "Average KML",
        "instKml" to "Instant KML",
        "fuelLtrs" to "Fuel LTRS",
        "signature" to "Signature",
        "ble" to "Bluetooth Icon",
        "barLeft" to "Left Bar (Engine Temp)",
        "barRight" to "Right Bar (Fuel)",
    )

    fun elementLabel(id: String): String = PALETTE_LABELS[id] ?: id

    /** Floor-snap to the 4 px grid, like the firmware's `snap4`. */
    fun snap4(v: Int): Int = v.floorDiv(SNAP) * SNAP

    /** A `#rrggbb` string, lowercased, or [fallback] when it does not read as one. */
    fun normalizeHex(raw: String, fallback: String): String {
        val s = raw.trim().lowercase()
        if (s.length == 7 && s[0] == '#' && s.substring(1).all { c ->
                (c in '0'..'9') || (c in 'a'..'f')
            }
        ) return s
        return fallback
    }

    /** Printable ASCII without quote/backslash, truncated to 16 — the sanitizer's title rule. */
    fun sanitizeTitle(raw: String): String =
        raw.take(TITLE_MAX).map { it.code }.filter { it in 0x20..0x7E && it != '"'.code && it != '\\'.code }
            .map { it.toChar() }.joinToString("")

    /** Element ids already claimed anywhere in the document (each may appear once). */
    fun usedElements(doc: LayoutDoc): Set<String> =
        doc.widgets.flatMap { it.items }.map { it.id }.toSet()

    /**
     * A free rect for a new widget of [w]×[h], scanning the 4 px grid
     * row-major, or null when the screen has no room left for it.
     */
    fun findFreeSpot(doc: LayoutDoc, w: Int, h: Int): Pair<Int, Int>? {
        for (y in 0..(SCREEN_H - h) step SNAP) {
            for (x in 0..(SCREEN_W - w) step SNAP) {
                if (overlapsNone(doc, -1, x, y, w, h)) return x to y
            }
        }
        return null
    }

    /** Add a default panel widget, or null when the screen is full. */
    fun addPanel(doc: LayoutDoc): LayoutDoc? {
        if (doc.widgets.size >= MAX_WIDGETS) return null
        val spot = findFreeSpot(doc, 160, 112) ?: return null
        val w = Widget(
            kind = Widget.KIND_PANEL,
            x = spot.first, y = spot.second, w = 160, h = 112,
            title = "Panel ${doc.widgets.count { !it.isWeather } + 1}",
        )
        return doc.copy(widgets = doc.widgets + w)
    }

    /** Add the one weather card, or null when one already exists or none fits. */
    fun addWeather(doc: LayoutDoc): LayoutDoc? {
        if (doc.widgets.size >= MAX_WIDGETS) return null
        if (doc.widgets.any { it.isWeather }) return null
        val spot = findFreeSpot(doc, 240, 32) ?: return null
        val w = Widget(
            kind = Widget.KIND_WEATHER,
            x = spot.first, y = spot.second, w = 240, h = 32,
        )
        return doc.copy(widgets = doc.widgets + w)
    }

    /** Drop one widget. The other indices shift; the caller moves the selection. */
    fun remove(doc: LayoutDoc, index: Int): LayoutDoc {
        if (index !in doc.widgets.indices) return doc
        return doc.copy(widgets = doc.widgets.filterIndexed { i, _ -> i != index })
    }

    /**
     * Move widget [index] so its top-left lands on ([x], [y]) — snapped, kept
     * fully on screen, never overlapping another widget.
     *
     * When the exact target collides the widget slides on one axis only (the
     * blocked axis keeps its old value) so a drag along a wall still works; a
     * target that collides on both axes is refused and the widget stays put.
     */
    fun move(doc: LayoutDoc, index: Int, x: Int, y: Int): LayoutDoc {
        val w = doc.widgets.getOrNull(index) ?: return doc
        val nx = snap4(x).coerceIn(0, SCREEN_W - w.w)
        val ny = snap4(y).coerceIn(0, SCREEN_H - w.h)
        val target = when {
            overlapsNone(doc, index, nx, ny, w.w, w.h) -> nx to ny
            overlapsNone(doc, index, nx, w.y, w.w, w.h) -> nx to w.y
            overlapsNone(doc, index, w.x, ny, w.w, w.h) -> w.x to ny
            else -> return doc
        }
        return replaceWidget(doc, index, w.copy(x = target.first, y = target.second))
    }

    /**
     * Resize widget [index] so its SE corner lands on ([right], [bottom]) —
     * snapped, never below the 16 px minimum, never past the panel edge, never
     * onto a neighbour (an attempted overlap simply keeps the far edge one grid
     * step back on the blocked axis, so a grow stops at the wall instead of
     * vanishing on the sanitizer).
     */
    fun resize(doc: LayoutDoc, index: Int, right: Int, bottom: Int): LayoutDoc {
        val w = doc.widgets.getOrNull(index) ?: return doc
        var nw = snap4(right - w.x).coerceIn(MIN_SIZE, SCREEN_W - w.x)
        var nh = snap4(bottom - w.y).coerceIn(MIN_SIZE, SCREEN_H - w.y)
        // The firmware clamps a corner that overran by shrinking the size to fit;
        // mirror that first so an out-of-bounds drag cannot look wrong for a frame.
        if (w.x + nw > SCREEN_W) nw = snap4(SCREEN_W - w.x)
        if (w.y + nh > SCREEN_H) nh = snap4(SCREEN_H - w.y)
        if (nw < MIN_SIZE || nh < MIN_SIZE) return doc
        when {
            overlapsNone(doc, index, w.x, w.y, nw, nh) -> {}
            overlapsNone(doc, index, w.x, w.y, w.w, nh) -> nw = w.w
            overlapsNone(doc, index, w.x, w.y, nw, w.h) -> nh = w.h
            else -> return doc
        }
        return replaceWidget(doc, index, w.copy(w = nw, h = nh))
    }

    /**
     * Apply a style edit, normalising the fields that carry a format (title,
     * colors, radius, grid bounds) on the way in.
     *
     * A rows/cols change also re-clamps every item span the way the sanitizer
     * would (`1..min(3, cols/rows)`): shrinking the grid under a 3-wide element
     * must not leave a span the unit will quietly rewrite behind the preview.
     */
    fun setStyle(doc: LayoutDoc, index: Int, patch: Widget.() -> Widget): LayoutDoc {
        val w = doc.widgets.getOrNull(index) ?: return doc
        var next = w.patch()
        next = next.copy(
            title = sanitizeTitle(next.title),
            bg = normalizeHex(next.bg, Widget.DEFAULT_BG),
            border = normalizeHex(next.border, Widget.DEFAULT_BORDER),
            titleColor = normalizeHex(next.titleColor, Widget.DEFAULT_TITLE_COLOR),
            radius = next.radius.coerceIn(0, 8),
            rows = next.rows.coerceIn(1, 6),
            cols = next.cols.coerceIn(1, 6),
            gap = next.gap.coerceIn(0, 32),
            pad = next.pad.coerceIn(0, 32),
        )
        if (next.isWeather) {
            // The weather card is owned whole; the sanitizer forces these back.
            next = next.copy(rows = 1, cols = 1, gap = 0, pad = 0, items = emptyList())
        } else {
            val maxCol = minOf(3, next.cols)
            val maxRow = minOf(3, next.rows)
            next = next.copy(items = next.items.map {
                it.copy(colSpan = it.colSpan.coerceIn(1, maxCol), rowSpan = it.rowSpan.coerceIn(1, maxRow))
            })
        }
        return replaceWidget(doc, index, next)
    }

    /**
     * Claim an element for widget [index], or null when the id is unknown, the
     * widget is the weather card, the element is already placed somewhere else,
     * or the widget has no room for another child.
     */
    fun addItem(doc: LayoutDoc, index: Int, id: String): LayoutDoc? {
        val w = doc.widgets.getOrNull(index) ?: return null
        if (w.isWeather || id !in LayoutJson.ELEMENT_IDS) return null
        if (w.items.size >= MAX_ITEMS) return null
        if (id in usedElements(doc)) return null
        return replaceWidget(doc, index, w.copy(items = w.items + WidgetItem(id)))
    }

    fun removeItem(doc: LayoutDoc, index: Int, id: String): LayoutDoc {
        val w = doc.widgets.getOrNull(index) ?: return doc
        return replaceWidget(doc, index, w.copy(items = w.items.filterNot { it.id == id }))
    }

    /** Reorder one item within its widget — placement order is list order. */
    fun moveItem(doc: LayoutDoc, index: Int, id: String, delta: Int): LayoutDoc {
        val w = doc.widgets.getOrNull(index) ?: return doc
        val from = w.items.indexOfFirst { it.id == id }
        if (from < 0) return doc
        val to = (from + delta).coerceIn(0, w.items.lastIndex)
        if (to == from) return doc
        val items = w.items.toMutableList()
        items.add(to, items.removeAt(from))
        return replaceWidget(doc, index, w.copy(items = items))
    }

    /** Set one item's span, clamped to what the widget's grid can hold. */
    fun setSpan(doc: LayoutDoc, index: Int, id: String, colSpan: Int, rowSpan: Int): LayoutDoc {
        val w = doc.widgets.getOrNull(index) ?: return doc
        val items = w.items.map {
            if (it.id != id) it else it.copy(
                colSpan = colSpan.coerceIn(1, minOf(3, w.cols)),
                rowSpan = rowSpan.coerceIn(1, minOf(3, w.rows)),
            )
        }
        return replaceWidget(doc, index, w.copy(items = items))
    }

    /** True when the rect touches no widget other than [except] (all, when negative). */
    private fun overlapsNone(doc: LayoutDoc, except: Int, x: Int, y: Int, w: Int, h: Int): Boolean =
        doc.widgets.noneIndexed { i, o -> i != except && rectsTouch(o.x, o.y, o.w, o.h, x, y, w, h) }

    private fun rectsTouch(ax: Int, ay: Int, aw: Int, ah: Int, bx: Int, by: Int, bw: Int, bh: Int): Boolean =
        ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah

    private fun List<Widget>.noneIndexed(predicate: (Int, Widget) -> Boolean): Boolean {
        forEachIndexed { i, v -> if (predicate(i, v)) return false }
        return true
    }

    private fun replaceWidget(doc: LayoutDoc, index: Int, w: Widget) =
        doc.copy(widgets = doc.widgets.mapIndexed { i, old -> if (i == index) w else old })
}
