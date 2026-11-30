package com.alefinot.dashboardpp.widget

import com.alefinot.dashboardpp.ble.BleJson

/**
 * The widget-mode layout document — the Kotlin half of a contract the firmware
 * owns.
 *
 * The unit's model is `WidgetDef`/`WidgetItem` (`src/dashboard.h`), its rules are
 * the sanitizer in `src/layout.cpp`, and its wire format is what `layout.get`
 * answers and what `layout.set` takes as its `p` object (AGENTS.md rule 17: these
 * names, this JSON shape and the README method table change together). The
 * firmware keeps the right to snap, clamp or drop anything inside a document it
 * is given, so **the reply to `layout.set`, not the request, is the truth** —
 * every caller here adopts the echoed document into state.
 *
 * This file is pure JSON in, data classes out: it is parsed with [BleJson]
 * (numbers arrive as `Double`), and every field carries the firmware's own
 * default so a document missing an optional key still models what the unit will
 * draw with it.
 */

/** One element placed in a panel widget's grid, in the unit's element-id strings. */
data class WidgetItem(
    val id: String,
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
)

/**
 * One widget: a rounded card on the 480×320 panel.
 *
 * [kind] is `"panel"` or `"weather"` — a kind the firmware has no renderer for
 * never reaches this class (its sanitizer drops the widget, and [LayoutJson.parse]
 * drops it again on the way in). A weather widget owns its card whole: no grid,
 * no items, whatever `items` the JSON carried.
 */
data class Widget(
    val kind: String,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val title: String = "",
    val bg: String = DEFAULT_BG,
    val border: String = DEFAULT_BORDER,
    val titleColor: String = DEFAULT_TITLE_COLOR,
    val radius: Int = 4,
    /** Grid rows for a panel; always 1 for weather, which has no grid. */
    val rows: Int = 2,
    val cols: Int = 2,
    val gap: Int = 4,
    val pad: Int = 8,
    val items: List<WidgetItem> = emptyList(),
) {
    val isWeather: Boolean get() = kind == KIND_WEATHER

    companion object {
        const val KIND_PANEL = "panel"
        const val KIND_WEATHER = "weather"

        /** The weather card's look, which is also every new widget's baseline. */
        const val DEFAULT_BG = "#0f0f0f"
        const val DEFAULT_BORDER = "#454545"
        const val DEFAULT_TITLE_COLOR = "#ffffff"
    }
}

/**
 * A whole layout document, as `layout.get` answers it and `layout.set` takes it.
 *
 * [natural] is a live report, not part of the screen: the last rendered natural
 * size per element id, present only for elements measured since the unit booted.
 * The editor uses it to warn about cells smaller than their content; it is never
 * sent back (the unit ignores it in a set, and [LayoutJson.encode] does not
 * write it).
 */
data class LayoutDoc(
    val version: Int = LayoutJson.DOC_VERSION,
    val widgets: List<Widget> = emptyList(),
    val natural: Map<String, Pair<Int, Int>> = emptyMap(),
)

object LayoutJson {

    /** The only document version this firmware speaks; `layout.set` refuses others. */
    const val DOC_VERSION = 1

    /**
     * The element ids the firmware's `kElemNames` table answers
     * (`src/layout.cpp:widgetElemByName`). An id not in this list is dropped by
     * the unit's sanitizer, so the editor builds its palette from here and a
     * mismatch is a build-time red test, not a silently missing element.
     */
    val ELEMENT_IDS = listOf(
        "speed", "speedUnit", "speedSource", "clock", "date", "odo", "sat", "tmr",
        "bat", "avgSpeed", "maxSpeed", "avgKml", "instKml", "fuelLtrs", "signature",
        "ble", "barLeft", "barRight",
    )

    /** The weather widget is a kind, never an element — it must not join the palette. */
    const val WEATHER_KIND = Widget.KIND_WEATHER

    /**
     * Reads a document from any map shape (a parsed `layout.get` result, a
     * backup's `WLAY` object). Malformed pieces degrade the way the unit's own
     * sanitizer degrades: a bad widget or item is dropped, an unknown kind is
     * dropped, a non-document is null.
     */
    fun parse(fields: Map<*, *>?): LayoutDoc? {
        if (fields == null) return null
        val widgetsRaw = fields["widgets"] as? List<*> ?: return null
        val widgets = ArrayList<Widget>(widgetsRaw.size)
        for (raw in widgetsRaw) {
            val w = raw as? Map<*, *> ?: continue
            val kind = w["kind"] as? String ?: Widget.KIND_PANEL
            if (kind != Widget.KIND_PANEL && kind != WEATHER_KIND) continue
            val x = w.int("x") ?: continue
            val y = w.int("y") ?: continue
            val wi = w.int("w") ?: continue
            val hi = w.int("h") ?: continue
            val items = if (kind == WEATHER_KIND) {
                emptyList()  // The weather card is owned whole; children are noise.
            } else {
                (w["items"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
                    .mapNotNull { item ->
                        val id = item["id"] as? String ?: return@mapNotNull null
                        // Mirror `src/layout.cpp:249`: an id the firmware's element
                        // table does not name is dropped, not carried as a mystery.
                        if (id !in ELEMENT_IDS) return@mapNotNull null
                        WidgetItem(
                            id,
                            (item.int("colSpan") ?: 1).coerceIn(1, 3),
                            (item.int("rowSpan") ?: 1).coerceIn(1, 3),
                        )
                    }
            }
            widgets += Widget(
                kind = kind,
                x = x,
                y = y,
                w = wi,
                h = hi,
                title = (w["title"] as? String).orEmpty(),
                bg = (w["bg"] as? String) ?: Widget.DEFAULT_BG,
                border = (w["border"] as? String) ?: Widget.DEFAULT_BORDER,
                titleColor = (w["titleColor"] as? String) ?: Widget.DEFAULT_TITLE_COLOR,
                radius = (w.int("radius") ?: 4).coerceIn(0, 8),
                rows = (w.int("rows") ?: 2).coerceIn(1, 6),
                cols = (w.int("cols") ?: 2).coerceIn(1, 6),
                gap = (w.int("gap") ?: 4).coerceIn(0, 32),
                pad = (w.int("pad") ?: 8).coerceIn(0, 32),
                items = items,
            )
        }
        val natural = LinkedHashMap<String, Pair<Int, Int>>()
        (fields["natural"] as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
            .mapNotNull { n ->
                val id = n["id"] as? String ?: return@mapNotNull null
                val nw = n.int("w") ?: return@mapNotNull null
                val nh = n.int("h") ?: return@mapNotNull null
                id to (nw to nh)
            }
            .forEach { (id, size) -> natural[id] = size }
        return LayoutDoc(
            version = (fields.int("v") ?: DOC_VERSION),
            widgets = widgets,
            natural = natural,
        )
    }

    /** [parse] for raw text. */
    fun parse(text: String): LayoutDoc? = parse(BleJson.obj(text))

    /**
     * The document as a `layout.set` payload / a backup's `WLAY` value.
     *
     * Deterministic and always complete — every field written even at its default,
     * unlike the unit's own canonical serialization, which omits what it can. A
     * fuller document than the truth is not a problem (the unit clamps and echoes),
     * and a stable shape is what makes the round-trip testable.
     */
    fun encode(doc: LayoutDoc): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        out["v"] = doc.version
        out["widgets"] = doc.widgets.map { w ->
            val m = LinkedHashMap<String, Any?>()
            m["kind"] = w.kind
            m["x"] = w.x
            m["y"] = w.y
            m["w"] = w.w
            m["h"] = w.h
            if (w.title.isNotEmpty()) m["title"] = w.title
            m["bg"] = w.bg
            m["border"] = w.border
            m["radius"] = w.radius
            if (w.title.isNotEmpty()) m["titleColor"] = w.titleColor
            if (!w.isWeather) {
                m["rows"] = w.rows
                m["cols"] = w.cols
                m["gap"] = w.gap
                m["pad"] = w.pad
                m["items"] = w.items.map { item ->
                    linkedMapOf(
                        "id" to item.id,
                        "colSpan" to item.colSpan,
                        "rowSpan" to item.rowSpan,
                    )
                }
            }
            m
        }
        return out
    }

    /** [encode] as compact JSON text, for a backup document's `WLAY` value. */
    fun encodeText(doc: LayoutDoc): String = BleJson.encode(encode(doc))

    private fun Map<*, *>.int(key: String): Int? = (this[key] as? Double)?.toInt()
}
