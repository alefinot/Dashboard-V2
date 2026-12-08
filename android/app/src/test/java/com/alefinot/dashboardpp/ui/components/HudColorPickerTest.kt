package com.alefinot.dashboardpp.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The picker's colour maths, held on a JVM the way the layout geometry is: the picker is
 * Compose, the conversion is not, and a conversion that drifts is a colour the unit draws
 * differently from the swatch the owner picked. What is pinned: the anchors (the unit's own
 * defaults), the round trip in both directions, and the output's shape (`#rrggbb`, lower
 * case, seven characters — the form `CFG_TABLE` stores and the row's parser reads).
 */
class HudColorPickerTest {

    @Test
    fun `the unit's default colours land on their own hues`() {
        // COLOR_TEMP_WARN's default is pure yellow (#ffff00) and the app's warning ink is
        // the same yellow; white and red anchor the other two ends.
        val yellow = rgbToHsv(1f, 1f, 0f)
        assertEquals(60f, yellow[0], 0.01f)
        assertEquals(1f, yellow[1], 0.001f)
        assertEquals(1f, yellow[2], 0.001f)

        val white = rgbToHsv(1f, 1f, 1f)
        assertEquals(0f, white[1], 0.001f) // grey: no saturation to speak of
        assertEquals(1f, white[2], 0.001f)

        val black = rgbToHsv(0f, 0f, 0f)
        assertEquals(0f, black[2], 0.001f) // black: no value to speak of
    }

    @Test
    fun `a hex survives the round trip through the fields`() {
        // The picker's whole promise: open on a stored hex, move nothing, commit — the
        // unit gets the same bytes back. Every anchor colour and a spread of hues.
        for (hex in listOf("#ffffff", "#ff0000", "#ffff00", "#00ff00", "#00e5ff", "#ff1744", "#64748b", "#123456")) {
            val r = hex.substring(1, 3).toInt(16) / 255f
            val g = hex.substring(3, 5).toInt(16) / 255f
            val b = hex.substring(5, 7).toInt(16) / 255f
            val hsv = rgbToHsv(r, g, b)
            assertEquals("round trip of $hex", hex, hsvToHex(hsv[0], hsv[1], hsv[2]))
        }
    }

    @Test
    fun `the fields survive the round trip back`() {
        // The other direction: a hue the owner drags to, spelled, re-seeded — the fields
        // come back to where the finger left them (within the 8-bit rounding of the hex).
        for ((h, s, v) in listOf(
            Triple(0f, 1f, 1f), Triple(120f, 0.5f, 0.8f), Triple(240f, 1f, 0.3f),
            Triple(359f, 0.9f, 1f), Triple(45f, 0.9f, 0.6f),
        )) {
            val hex = hsvToHex(h, s, v)
            val r = hex.substring(1, 3).toInt(16) / 255f
            val g = hex.substring(3, 5).toInt(16) / 255f
            val b = hex.substring(5, 7).toInt(16) / 255f
            val back = rgbToHsv(r, g, b)
            // Hue wraps, so the comparison is against the shorter way round the circle.
            val dh = kotlin.math.abs(back[0] - h).let { minOf(it, 360f - it) }
            assertTrue("hue drifted: $h -> $hex -> ${back[0]}", dh <= 1.5f)
            assertEquals("saturation drifted", s, back[1], 0.02f)
            assertEquals("value drifted", v, back[2], 0.02f)
        }
    }

    @Test
    fun `the output is the form the unit stores`() {
        // `#rrggbb`, lower case, seven characters — the row's parser reads exactly this,
        // and the store rejects anything else as a colour.
        for (h in listOf(0f, 37f, 90f, 180f, 270f, 359f)) {
            val hex = hsvToHex(h, 0.7f, 0.9f)
            assertEquals("shape of $hex", 7, hex.length)
            assertEquals("lower case", hex, hex.lowercase())
            assertTrue("hash", hex.startsWith("#"))
            assertTrue("six hex digits", hex.substring(1).all { it.isDigit() || it in "abcdef" })
        }
    }

    @Test
    fun `hue wraps at the ends and out-of-range values clamp`() {
        // The strip hands 0..360 and a drag can overshoot; the maths must not throw and
        // must land on the same colour the strip's ends show.
        assertEquals(hsvToHex(0f, 1f, 1f), hsvToHex(360f, 1f, 1f))
        assertEquals(hsvToHex(0f, 1f, 1f), hsvToHex(-360f, 1f, 1f))
        val out = hsvToHex(720f, 1f, 1f)
        assertEquals(7, out.length)
    }
}