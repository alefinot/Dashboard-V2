package com.alefinot.dashboardpp.widget

import com.alefinot.dashboardpp.ble.BleJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The codec half of the `layout.*` contract (AGENTS.md rule 17): a document the
 * firmware serialized must parse to exactly what it says, and the app's palette
 * must name exactly the ids the firmware's `widgetElemByName` answers.
 */
class LayoutJsonTest {

    /** The document shape `layout.get` answers with — written by `serializeWidgets`. */
    private val firmwareDoc = """
        {"v":1,"widgets":[
          {"id":1,"kind":"panel","x":8,"y":4,"w":464,"h":284,"bg":"#0f0f0f","border":"#454545","radius":4,
           "rows":4,"cols":5,"gap":4,"pad":4,"items":[
             {"id":"speed","colSpan":2,"rowSpan":2},
             {"id":"clock","colSpan":1,"rowSpan":1}
           ]},
          {"id":2,"kind":"weather","x":0,"y":288,"w":480,"h":32,"bg":"#0f0f0f","border":"#454545","radius":4}
        ],"natural":[
          {"id":"speed","w":216,"h":112},
          {"id":"sat","w":44,"h":24}
        ]}
    """.trimIndent()

    @Test
    fun afirmwareDocumentParsesToWhatItSays() {
        val doc = LayoutJson.parse(firmwareDoc) ?: throw AssertionError("parse returned null")
        assertEquals(1, doc.version)
        assertEquals(2, doc.widgets.size)

        val panel = doc.widgets[0]
        assertEquals(Widget.KIND_PANEL, panel.kind)
        assertEquals(8, panel.x)
        assertEquals(464, panel.w)
        assertEquals(4, panel.rows)
        assertEquals(5, panel.cols)
        assertEquals(2, panel.items.size)
        assertEquals("speed", panel.items[0].id)
        assertEquals(2, panel.items[0].colSpan)
        assertEquals(2, panel.items[0].rowSpan)
        assertEquals("", panel.title)

        val weather = doc.widgets[1]
        assertTrue(weather.isWeather)
        assertEquals(32, weather.h)
        assertTrue("the weather card never carries items", weather.items.isEmpty())

        assertEquals(mapOf("speed" to (216 to 112), "sat" to (44 to 24)), doc.natural)
    }

    /**
     * A round trip through [LayoutJson.encode] is what `layout.set` sends; the
     * unit must read back the same model. Natural sizes are a live report and
     * must not ride along into a write.
     */
    @Test
    fun encodeReadsBackAsTheSameModel() {
        val parsed = LayoutJson.parse(firmwareDoc)!!
        val roundTripped = LayoutJson.parse(LayoutJson.encodeText(parsed))
            ?: throw AssertionError("round trip did not parse")
        assertEquals(parsed.widgets, roundTripped.widgets)
        assertEquals(1, roundTripped.version)
        assertTrue("natural sizes leaked into a write", roundTripped.natural.isEmpty())
    }

    /**
     * Rule 17 as a build gate: the palette ids must match `kElemNames` in
     * `src/layout.cpp` verbatim, in order. A renamed element id with no test
     * like this is a silently missing element on the screen.
     */
    @Test
    fun thePaletteNamesExactlyTheFirmwareIds() {
        val source = File(findRepoRoot(), "src/layout.cpp")
        assertTrue("cannot find src/layout.cpp from ${File(".").absolutePath}", source.exists())
        val text = source.readText()
        val start = text.indexOf("kElemNames[WELEM_COUNT]")
        assertTrue("kElemNames table not found in src/layout.cpp", start >= 0)
        val body = text.substring(start, text.indexOf('}', start))
        val firmwareIds = Regex("\"([^\"]+)\"").findAll(body).map { it.groupValues[1] }.toList()
        assertEquals("app palette drifted from the firmware's element table", firmwareIds, LayoutJson.ELEMENT_IDS)
    }

    /** The unit's sanitizer drops a bad widget or item; the parser mirrors that. */
    @Test
    fun malformedPiecesDegradeLikeTheFirmwareDoes() {
        val doc = LayoutJson.parse(
            """{"v":1,"widgets":[
              {"kind":"hologram","x":0,"y":0,"w":100,"h":100},
              {"kind":"panel","x":0,"y":0,"w":100,"h":100,"items":[
                {"id":"nosuchelem"},{"id":"speed","colSpan":9},"nope"
              ]},
              "not a widget"
            ]}""",
        ) ?: throw AssertionError("parse returned null")
        assertEquals(1, doc.widgets.size)
        assertEquals(listOf("speed"), doc.widgets[0].items.map { it.id })
        // Spans are clamped to the same 1..3 band the firmware clamps to; the
        // unit additionally clamps to the widget's own grid, which is its call.
        assertEquals(3, doc.widgets[0].items[0].colSpan)
    }

    @Test
    fun nonDocumentsAreRejected() {
        assertNull(LayoutJson.parse("this is not json"))
        assertNull(LayoutJson.parse("""[1,2]"""))
        assertNull(LayoutJson.parse("""{"v":1}""")) // no widgets array at all
    }

    /** A widget with no optional fields reads back with the firmware's defaults. */
    @Test
    fun defaultsMatchTheFirmware() {
        val doc = LayoutJson.parse("""{"widgets":[{"x":4,"y":8,"w":40,"h":40,"items":[]}]}""")!!
        val w = doc.widgets[0]
        assertEquals(Widget.KIND_PANEL, w.kind)
        assertEquals(Widget.DEFAULT_BG, w.bg)
        assertEquals(Widget.DEFAULT_BORDER, w.border)
        assertEquals(Widget.DEFAULT_TITLE_COLOR, w.titleColor)
        assertEquals(4, w.radius)
        assertEquals(2, w.rows)
        assertEquals(2, w.cols)
        assertEquals(4, w.gap)
        assertEquals(8, w.pad)
    }

    private fun findRepoRoot(): File {
        var dir = File(".").absoluteFile
        while (dir.parentFile != null && !File(dir, "platformio.ini").exists()) dir = dir.parentFile
        return dir
    }
}
