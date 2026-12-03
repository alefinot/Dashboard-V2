package com.alefinot.dashboardpp.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The coordinate math the UI Layout canvas commits through.
 *
 * The canvas is only honest if it moves elements the way `src/ui.cpp` draws
 * them — `BIG_CENTER + OFFSET_*`, the centre absolute and everything else a
 * half-screen offset, a released drag a whole pixel inside the window the
 * sheet's sliders offer. Those are the rules [LayoutSimGeometry] holds, so
 * those are the rules tested, including that its rounding is byte-for-byte the
 * rule `PositionBlock.commitDrag` already uses.
 */
class LayoutSimGeometryTest {

    private val offsetWindowX = -240.0..240.0
    private val offsetWindowY = -160.0..160.0
    private val centerWindowX = 0.0..480.0
    private val centerWindowY = 0.0..320.0

    // ---- the scale -----------------------------------------------------------

    @Test
    fun scaleMapsCanvasDpToDevicePx() {
        // A 360 dp panel showing the default 480 px face: three quarters of a dp per pixel.
        assertEquals(0.75, LayoutSimGeometry.scale(360.0, 480.0), 1e-9)
        assertEquals(135.0, LayoutSimGeometry.toCanvas(180.0, 0.75), 1e-9)
        assertEquals(180.0, LayoutSimGeometry.toDevice(135.0, 0.75), 1e-9)
    }

    @Test
    fun aScreenWidthNobodySetMapsToOneInsteadOfNaN() {
        assertEquals(1.0, LayoutSimGeometry.scale(360.0, 0.0), 1e-9)
        assertEquals(10.0, LayoutSimGeometry.toDevice(10.0, 0.0), 1e-9)
    }

    // ---- the firmware's own equation -----------------------------------------

    @Test
    fun absoluteIsCenterPlusOffsetAndBack() {
        // The line src/ui.cpp draws with: BIG_CENTER_X + OFFSET_BIG_SPEED_NUM_X.
        assertEquals(347.0, LayoutSimGeometry.absolute(240.0, 107.0), 1e-9)
        assertEquals(107.0, LayoutSimGeometry.offsetFromAbsolute(347.0, 240.0), 1e-9)
        // Negative offsets pull left/up of the centre like any other number.
        assertEquals(149.0, LayoutSimGeometry.absolute(240.0, -91.0), 1e-9)
        assertEquals(-91.0, LayoutSimGeometry.offsetFromAbsolute(149.0, 240.0), 1e-9)
    }

    // ---- the commit rule -------------------------------------------------------

    @Test
    fun snapIsHalvesAwayFromZeroTheSameAsPositionBlock() {
        // (if (v > 0) v + 0.5 else v - 0.5).toInt() — the expression the sheet's
        // slider already commits with; both paths must land on the same pixel.
        assertEquals(3.0, LayoutSimGeometry.snap(2.5), 1e-9)
        assertEquals(-3.0, LayoutSimGeometry.snap(-2.5), 1e-9)
        assertEquals(2.0, LayoutSimGeometry.snap(2.4), 1e-9)
        assertEquals(-2.0, LayoutSimGeometry.snap(-2.4), 1e-9)
        assertEquals(0.0, LayoutSimGeometry.snap(0.0), 1e-9)
        assertEquals(0.0, LayoutSimGeometry.snap(Double.NaN), 1e-9)
    }

    @Test
    fun commitLandsOnAWholePixelInsideTheWindow() {
        assertEquals(60.0, LayoutSimGeometry.commit(59.6, offsetWindowX), 1e-9)
        // An overshoot lands exactly on the band edge, never a pixel past it —
        // the unit would silently clamp anything further, and a slider must
        // not be able to ask for what the unit would not keep.
        assertEquals(240.0, LayoutSimGeometry.commit(500.4, offsetWindowX), 1e-9)
        assertEquals(-240.0, LayoutSimGeometry.commit(-500.4, offsetWindowX), 1e-9)
        assertEquals(0.0, LayoutSimGeometry.commit(-5.0, centerWindowX), 1e-9)
        assertEquals(480.0, LayoutSimGeometry.commit(481.0, centerWindowX), 1e-9)
    }

    @Test
    fun aDragCommitsTheOffsetTheFingerImpliesAgainstTheCentre() {
        // Finger at absolute 300 while the centre sits at 240: the element's
        // offset is +60, one rounded pixel, both axes.
        val (x, y) = LayoutSimGeometry.commitOffset(300.2, 69.4, 240.0, 160.0, offsetWindowX, offsetWindowY)
        assertEquals(60.0, x, 1e-9)
        assertEquals(-91.0, y, 1e-9)

        // Dragged past the half-screen window: it sticks to the edge the unit
        // would clamp to, not further.
        val (ox, oy) = LayoutSimGeometry.commitOffset(900.0, 400.0, 240.0, 160.0, offsetWindowX, offsetWindowY)
        assertEquals(240.0, ox, 1e-9)
        assertEquals(160.0, oy, 1e-9)
    }

    @Test
    fun theCentreCommitsAbsoluteInRangeNotAnOffset() {
        // BIG_CENTER ranges over the screen (0..span), not around its middle:
        // the same exception LayoutElements.axisWindow draws.
        val (x, y) = LayoutSimGeometry.commitCenter(241.6, 159.4, centerWindowX, centerWindowY)
        assertEquals(242.0, x, 1e-9)
        assertEquals(159.0, y, 1e-9)
    }

    // ---- the hit box -----------------------------------------------------------

    @Test
    fun rectCentresTheHandleOnTheAnchor() {
        val r = LayoutSimGeometry.rect(347.0, 69.0, 140.0, 110.0)
        assertEquals(277.0, r.left, 1e-9)
        assertEquals(14.0, r.top, 1e-9)
        assertEquals(417.0, r.right, 1e-9)
        assertEquals(124.0, r.bottom, 1e-9)
        assertTrue(r.contains(347.0, 69.0))
        assertTrue("edges count as inside", r.contains(277.0, 14.0))
        assertFalse(r.contains(276.0, 69.0))
    }

    // ---- the schematic table ---------------------------------------------------

    @Test
    fun everyElementInTheAssetHasAPositiveHandle() {
        // A future firmware element is not on the table yet — it must still get
        // a finger-sized box, so assert the real asset's ids all do, known or
        // fallen back.
        val ids = SettingsFixtures.asset.groups
            .flatMap { g -> g.cards.flatMap { c -> c.items } }
            .mapNotNull { it.elementId }
            .distinct()
        assertTrue("the asset names no elements?", ids.isNotEmpty())
        for (id in ids) {
            val (w, h) = LayoutSimGeometry.footprint(id)
            assertTrue("$id has a zero-width handle", w > 0.0)
            assertTrue("$id has a zero-height handle", h > 0.0)
        }
    }

    @Test
    fun theCentreHandleIsAKnobAndAnUnknownIdFallsBack() {
        assertEquals(
            LayoutSimGeometry.CENTER_FOOTPRINT_W to LayoutSimGeometry.CENTER_FOOTPRINT_H,
            LayoutSimGeometry.footprint(LayoutElements.CENTER_ID),
        )
        assertEquals(
            LayoutSimGeometry.DEFAULT_FOOTPRINT_W to LayoutSimGeometry.DEFAULT_FOOTPRINT_H,
            LayoutSimGeometry.footprint("element_nobody_drew_yet"),
        )
    }
}
