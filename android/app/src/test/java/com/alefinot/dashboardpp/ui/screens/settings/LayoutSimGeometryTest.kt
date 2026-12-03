package com.alefinot.dashboardpp.ui.screens.settings

import com.alefinot.dashboardpp.ui.screens.settings.LayoutSimGeometry.AnchorX
import com.alefinot.dashboardpp.ui.screens.settings.LayoutSimGeometry.AnchorY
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
    fun rectPlacesTheHandleByItsAnchor() {
        // The centre/relative default the drag path uses is centre-X, top-Y: the
        // box hangs *down* from its anchor the way the firmware draws it, so the
        // left edge is anchorX - w/2 but the top edge *is* the anchor.
        val r = LayoutSimGeometry.rect(347.0, 69.0, 140.0, 110.0)
        assertEquals(277.0, r.left, 1e-9)
        assertEquals(69.0, r.top, 1e-9)
        assertEquals(417.0, r.right, 1e-9)
        assertEquals(179.0, r.bottom, 1e-9)
        assertTrue("the anchor sits on the top edge", r.contains(347.0, 69.0))

        // Each corner case of the anchor map.
        val left = LayoutSimGeometry.rect(10.0, 95.0, 12.0, 140.0, AnchorX.LEFT, AnchorY.TOP)
        assertEquals(10.0, left.left, 1e-9)
        assertEquals(95.0, left.top, 1e-9)
        val bottom = LayoutSimGeometry.rect(240.0, 160.0, 96.0, 20.0, AnchorX.CENTER, AnchorY.BOTTOM)
        assertEquals(192.0, bottom.left, 1e-9)
        assertEquals(140.0, bottom.top, 1e-9)
        val centered = LayoutSimGeometry.rect(240.0, 160.0, 96.0, 48.0, AnchorX.CENTER, AnchorY.CENTER)
        assertEquals(192.0, centered.left, 1e-9)
        assertEquals(136.0, centered.top, 1e-9)
    }

    @Test
    fun anchorMapMatchesTheFirmwareDebugBoxes() {
        // `src/ui.cpp`: bars start at `barX` (1358) and the BLE badge at `bleX`
        // (911) → left; the odometer hangs up off its anchor (2215) → bottom;
        // the weather card straddles it (2122) and the centre knob is the pivot
        // → centre; every other text row rests its top on `anchorY - 2` → top.
        assertEquals(AnchorX.CENTER to AnchorY.TOP, LayoutSimGeometry.anchor("speed"))
        assertEquals(AnchorX.CENTER to AnchorY.TOP, LayoutSimGeometry.anchor("clock"))
        assertEquals(AnchorX.LEFT to AnchorY.TOP, LayoutSimGeometry.anchor("ble"))
        assertEquals(AnchorX.LEFT to AnchorY.TOP, LayoutSimGeometry.anchor("barLeft"))
        assertEquals(AnchorX.LEFT to AnchorY.TOP, LayoutSimGeometry.anchor("barRight"))
        assertEquals(AnchorX.CENTER to AnchorY.BOTTOM, LayoutSimGeometry.anchor("odo"))
        assertEquals(AnchorX.CENTER to AnchorY.CENTER, LayoutSimGeometry.anchor("weather"))
        assertEquals(AnchorX.CENTER to AnchorY.CENTER, LayoutSimGeometry.anchor(LayoutElements.CENTER_ID))
        // rectFor is the (id → anchor → rect) join the canvas draws through.
        val r = LayoutSimGeometry.rectFor("barLeft", 10.0, 95.0, 12.0, 140.0)
        assertEquals(10.0, r.left, 1e-9)
        assertEquals(95.0, r.top, 1e-9)
    }

    @Test
    fun clockAndDateHangTheirBoxAboveTheAnchorByTheClearGap() {
        // `src/ui.cpp`: `timeClearOfsY = min(min(-18, digitTY1), ty1_sep_t) - 4`,
        // and the debug box top = `timeY + timeClearOfsY + 2` = `anchorY - 22`
        // (date's `ty1_sep` differs by 2). Measured off a SHOW_ELEMENT_BOUNDS
        // frame of the real face, the clock box top sits at 10 when its anchor
        // is `BIG_CENTER_Y + OFFSET_BIG_TIME_Y` = 32. Everything else: 0.
        assertEquals(-22.0, LayoutSimGeometry.clearOffsetY("clock"), 1e-9)
        assertEquals(-20.0, LayoutSimGeometry.clearOffsetY("date"), 1e-9)
        assertEquals(0.0, LayoutSimGeometry.clearOffsetY("speed"), 1e-9)
        assertEquals(0.0, LayoutSimGeometry.clearOffsetY("signature"), 1e-9)
        // rectFor folds the gap into the top the canvas draws.
        assertEquals(10.0, LayoutSimGeometry.rectFor("clock", 350.0, 32.0, 130.0, 33.0).top, 1e-9)
        assertEquals(15.0, LayoutSimGeometry.rectFor("date", 100.0, 35.0, 142.0, 35.0).top, 1e-9)
        // The bottom-anchored odometer is unaffected by a 0 gap.
        assertEquals(254.0, LayoutSimGeometry.rectFor("odo", 262.0, 286.0, 196.0, 32.0).top, 1e-9)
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
