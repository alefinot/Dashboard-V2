package com.alefinot.dashboardpp.ui.screens.settings

/**
 * The coordinate math behind the UI Layout canvas — kept away from Compose so
 * [LayoutSimGeometryTest] can hold it on a JVM.
 *
 * The canvas is a picture of the unit's display, and the firmware already owns
 * the geometry it has to match: every element is drawn at `BIG_CENTER + OFFSET_*`
 * (`src/ui.cpp` — the speed number at line 1064, the BLE badge at 904, the clock
 * at 980), while `BIG_CENTER` itself is an absolute point on the panel. So one
 * element's screen position is `absolute(center, offset)` and the offset a drag
 * implies is its inverse, `offsetFromAbsolute(absolute, center)`. The value
 * ranges are not invented here either: [LayoutElements.axisWindow] computes the
 * window (screen for `center`, half a screen either side for offsets, cut down
 * to the firmware band), and this file only promises that a committed number is
 * a whole pixel *inside* that window — the same promise the sheet's sliders
 * make, and for the same reason: a slider must never be able to ask for a value
 * the unit would silently clamp.
 *
 * The rounding, [snap], is deliberately the identical expression to
 * `PositionBlock.commitDrag` in `LayoutElementControls.kt` (half away from
 * zero, truncating like the firmware's own integer casts). Two commit paths on
 * one setting that round differently would let a canvas drag and a slider drag
 * land on different pixels from the same thumb position, and the owner would
 * blame whichever screen they tried first.
 *
 * The sizes in [footprint] are **schematic handles**, not measurements of the
 * hardware: the canvas draws a labeled box to grab, and the fact that matters
 * — where the element is — is the real `OFFSET_*` number the drag commits. The
 * physical screen stays the authority on how big the drawn text actually is;
 * the firmware's own `SHOW_ELEMENT_BOUNDS` debug overlay is the ground truth
 * for footprints. Elements that carry real `_WIDTH`/`_HEIGHT` rows (the weather
 * widget, the side bars) should be measured from those rows on screen rather
 * than from this table.
 */
object LayoutSimGeometry {

    /** The box a fallback (or a future, unknown) element is drawn with, in device px. */
    const val DEFAULT_FOOTPRINT_W = 48.0
    const val DEFAULT_FOOTPRINT_H = 24.0

    /** The centre handle is a knob, not a label — it has to read as "grab me". */
    const val CENTER_FOOTPRINT_W = 24.0
    const val CENTER_FOOTPRINT_H = 24.0

    /**
     * Canvas dp per device px for a panel [canvasWidth] dp wide showing a
     * [screenWidth]-px face. A zero or absent screen width yields 1:1 rather
     * than dividing by nothing — the canvas then draws an unreadable 480 dp
     * panel, which is a visible bug, not an invisible NaN.
     */
    fun scale(canvasWidth: Double, screenWidth: Double): Double =
        if (screenWidth > 0.0) canvasWidth / screenWidth else 1.0

    /** A distance measured on the canvas, in device px. */
    fun toDevice(canvasDelta: Double, scale: Double): Double =
        if (scale > 0.0) canvasDelta / scale else canvasDelta

    /** A distance in device px, in canvas dp. */
    fun toCanvas(deviceDelta: Double, scale: Double): Double = deviceDelta * scale

    /** Where the firmware draws a relative element: `BIG_CENTER + OFFSET_*`. */
    fun absolute(center: Double, offset: Double): Double = center + offset

    /** The offset an element whose anchor sits at [absolute] has against [center]. */
    fun offsetFromAbsolute(absolute: Double, center: Double): Double = absolute - center

    /**
     * Round to a whole pixel, halves away from zero — the exact expression
     * `PositionBlock.commitDrag` uses, so both commit paths agree pixel for
     * pixel. `NaN` becomes 0 the way the store's own coercion does, because a
     * drag that somehow produced one must still commit *something* sane.
     */
    fun snap(value: Double): Double =
        if (value.isNaN()) 0.0 else (if (value > 0) value + 0.5 else value - 0.5).toInt().toDouble()

    /** Pin [value] into [window]; a NaN reads as the window's lower edge. */
    fun clamp(value: Double, window: ClosedFloatingPointRange<Double>): Double {
        if (value.isNaN()) return window.start
        if (value < window.start) return window.start
        if (value > window.endInclusive) return window.endInclusive
        return value
    }

    /**
     * The number a released drag writes: a whole pixel, inside the window.
     *
     * The final [clamp] is the last word, so an overshoot lands exactly on the
     * band edge the unit would clamp to — never a pixel past it. This assumes
     * the window's edges are whole pixels, which [LayoutElements.axisWindow]
     * guarantees: both its screen span (from `DISPLAY_WIDTH`/`_HEIGHT`) and the
     * firmware band edges arrive as integers.
     */
    fun commit(draft: Double, window: ClosedFloatingPointRange<Double>): Double =
        clamp(snap(draft), window)

    /**
     * The offset a drag commits for a **relative** element whose anchor was
     * released at screen position [absoluteX]/[absoluteY], against the current
     * centre — one rounded pixel per axis, inside [xWindow]/[yWindow].
     */
    fun commitOffset(
        absoluteX: Double,
        absoluteY: Double,
        centerX: Double,
        centerY: Double,
        xWindow: ClosedFloatingPointRange<Double>,
        yWindow: ClosedFloatingPointRange<Double>,
    ): Pair<Double, Double> = Pair(
        commit(offsetFromAbsolute(absoluteX, centerX), xWindow),
        commit(offsetFromAbsolute(absoluteY, centerY), yWindow),
    )

    /** The offset a drag commits for the **centre** itself: absolute, `0..span`. */
    fun commitCenter(
        absoluteX: Double,
        absoluteY: Double,
        xWindow: ClosedFloatingPointRange<Double>,
        yWindow: ClosedFloatingPointRange<Double>,
    ): Pair<Double, Double> = Pair(commit(absoluteX, xWindow), commit(absoluteY, yWindow))

    /**
     * Where the firmware's `BIG_CENTER + OFFSET_*` number sits **on** the drawn
     * box, per axis — read straight from the `SHOW_ELEMENT_BOUNDS` overlay in
     * `src/ui.cpp`, which is the only authority on it:
     *
     * - **X** is centre (`applyAlign(..., elementW, ALIGN_CENTER)` → `anchorX - w/2`)
     *   for every element except the BLE badge (`bleX` at 911) and the two side
     *   bars (`barX - 2` at 1358), which sit at their stored number — left.
     * - **Y** is the box top (`top = anchorY - 2`: speed 1171, unit 826, sig 838,
     *   sat 1571, tmr 1629, bars 1358) for almost everything; the odometer hangs
     *   **up** off its anchor (`odoY = anchorY - h_odo_max - ds15_refY1` at 2215 →
     *   the anchor is the box bottom); and the weather card is **centred**
     *   (`wy = anchorY - ch/2` at 2122). The centre knob is the pivot itself, so
     *   it is centred on the absolute point.
     *
     * Getting this wrong in either axis shifts the whole dashboard by half a box
     * — which is what the on-screen comparison caught.
     */
    fun anchor(elementId: String): Pair<AnchorX, AnchorY> = when (elementId) {
        LayoutElements.CENTER_ID -> AnchorX.CENTER to AnchorY.CENTER
        "ble" -> AnchorX.LEFT to AnchorY.TOP
        "barLeft", "barRight" -> AnchorX.LEFT to AnchorY.TOP
        "odo" -> AnchorX.CENTER to AnchorY.BOTTOM
        "weather" -> AnchorX.CENTER to AnchorY.CENTER
        else -> AnchorX.CENTER to AnchorY.TOP
    }

    /** Which edge/cross of the drawn box the anchor number names, on the X axis. */
    enum class AnchorX { LEFT, CENTER }

    /** Which edge/cross of the drawn box the anchor number names, on the Y axis. */
    enum class AnchorY { TOP, CENTER, BOTTOM }

    /**
     * How far the drawn box's **top** sits above the `BIG_CENTER_Y + OFFSET_*`
     * anchor line, in device px — a negative number means the box hangs *up*.
     *
     * Only the two big DS-DIGIT rows do this: `src/ui.cpp` computes
     * `timeClearOfsY = min(min(-18, digitTY1), ty1_sep_t) - 4` and draws the
     * element (and its `SHOW_ELEMENT_BOUNDS` box) at `timeY + timeClearOfsY + 2`
     * = `anchorY + (min term) - 2`, because the seven-segment glyphs have an
     * ascender that clears the baseline the offset names. Measured off a
     * `SHOW_ELEMENT_BOUNDS` frame of the real face: the clock box top lands 22 px
     * above `240 + OFFSET_BIG_TIME_Y`, the date box 20 px above its anchor (their
     * `ty1_sep` differ by the 2 px). Every other row — signature, speed, the KML
     * / fuel / battery numbers — rests its top on the anchor, so it is 0.
     *
     * Ignoring this drew the clock and date handles ~20 px too low against the
     * unit, the one placement error the on-screen diff caught after every anchor
     * was otherwise confirmed correct.
     */
    fun clearOffsetY(elementId: String): Double = when (elementId) {
        "clock" -> -22.0
        "date" -> -20.0
        else -> 0.0
    }

    /**
     * The draw/hit box of one element: a [width]×[height] px rectangle placed so
     * its anchor edge/cross lands on (`absoluteX`, [absoluteY]), per [anchorX]/
     * [anchorY]. This is the single rule the canvas draws through and the test
     * pins — so the schematic box and the firmware's real box cannot drift apart.
     */
    fun rect(
        absoluteX: Double,
        absoluteY: Double,
        width: Double,
        height: Double,
        anchorX: AnchorX = AnchorX.CENTER,
        anchorY: AnchorY = AnchorY.TOP,
        yClearOffset: Double = 0.0,
    ): RectPx {
        val left = when (anchorX) {
            AnchorX.LEFT -> absoluteX
            AnchorX.CENTER -> absoluteX - width / 2.0
        }
        val top = when (anchorY) {
            AnchorY.TOP -> absoluteY
            AnchorY.CENTER -> absoluteY - height / 2.0
            AnchorY.BOTTOM -> absoluteY - height
        } + yClearOffset
        return RectPx(left, top, width, height)
    }

    /** The draw/hit box of [elementId] at its anchor — [anchor], [clearOffsetY], [rect], joined. */
    fun rectFor(
        elementId: String,
        absoluteX: Double,
        absoluteY: Double,
        width: Double,
        height: Double,
    ): RectPx {
        val (ax, ay) = anchor(elementId)
        return rect(absoluteX, absoluteY, width, height, ax, ay, clearOffsetY(elementId))
    }

    /**
     * The handle size for an element id, in device px, measured directly from a
     * sharp, near head-on photograph of the real 480×320 face (the element
     * number plus its small `AVE`/`MAX`/`1ST`/`KM/H`/`KM/L` label badge, which
     * is part of the drawn element). Every box now reads at the size the
     * dashboard actually paints: the seven-segment speed number, the `KM/H`
     * unit, the four number+badge rows (`52 AVE KM/H`, `94 MAX KM/H`,
     * `99.5 AVE KM/L`, `3.4 1ST KM/L`), the `0.13s` timer and the `22802.9`
     * odometer were all visibly too small against the real digits before.
     *
     * An id the table does not know (a future firmware element) still falls
     * back to the default rather than drawing a zero-size box nobody can tap.
     */
    fun footprint(elementId: String): Pair<Double, Double> = when (elementId) {
        LayoutElements.CENTER_ID -> CENTER_FOOTPRINT_W to CENTER_FOOTPRINT_H
        "speed" -> 168.0 to 105.0
        "speedUnit" -> 126.0 to 42.0
        "speedSource" -> 96.0 to 38.0
        "clock" -> 130.0 to 33.0
        "date" -> 142.0 to 35.0
        "odo" -> 196.0 to 32.0
        "sat" -> 38.0 to 32.0
        "tmr" -> 145.0 to 34.0
        "bat" -> 110.0 to 30.0
        "avgSpeed" -> 128.0 to 38.0
        "maxSpeed" -> 128.0 to 38.0
        "avgKml" -> 140.0 to 38.0
        "instKml" -> 140.0 to 38.0
        "fuelLtrs" -> 86.0 to 30.0
        "signature" -> 250.0 to 20.0
        "fps" -> 96.0 to 14.0
        "ghost" -> 110.0 to 38.0
        "ble" -> 34.0 to 32.0
        "weather" -> 96.0 to 40.0
        "barLeft" -> 12.0 to 140.0
        "barRight" -> 12.0 to 140.0
        else -> DEFAULT_FOOTPRINT_W to DEFAULT_FOOTPRINT_H
    }

    /** An axis-aligned box in device px — [rect]'s answer, free of Compose. */
    data class RectPx(val left: Double, val top: Double, val width: Double, val height: Double) {
        val right: Double get() = left + width
        val bottom: Double get() = top + height

        /** Does the point (device px) fall inside, edges included? */
        fun contains(x: Double, y: Double): Boolean =
            x in left..right && y in top..bottom
    }
}
