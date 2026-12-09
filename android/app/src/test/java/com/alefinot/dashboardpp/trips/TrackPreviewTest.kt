package com.alefinot.dashboardpp.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The card's square is drawn from a bounded decimation of the file, so the properties that matter
 * are that the shape never grows past its budget, that it still begins and ends where the drive
 * did, that the line stays within its tolerance of every stretch the drive covered, and — the one
 * no per-sample rule can hold — that driving the same road twice does not spend the budget twice:
 * a multi-lap drive collapses to the outline of the ground it covered, once. The codec has one job
 * beyond the round trip: an empty route and a route that was never scanned must not decode to the
 * same thing, and a cached shape from a superseded version must not survive, because the card would
 * keep drawing what the old rule got wrong.
 *
 * And since the shape is a [TrackRuns] — cut wherever the log held a hole — one more property is on
 * the list: neither decimation nor the round trip may weld two pieces back into one line, because
 * the join across a hole is the ghost this whole shape exists to stop drawing.
 */
class TrackPreviewTest {

    /** Positions one second apart: a drive that never stopped logging, so never cut. */
    private fun drive(n: Int): TrackPreview {
        val preview = TrackPreview()
        repeat(n) { i ->
            preview.add(i * 1_000L, 48.0 + i * 0.0001, 11.0 + i * 0.0001)
        }
        return preview
    }

    /** [laps] closed circles of ~1430 m at ~4 m a sample: a demo lap left running, in miniature. */
    private fun laps(preview: TrackPreview, laps: Int) {
        repeat(laps) { lap ->
            repeat(360) { j ->
                val a = 2.0 * Math.PI * j / 360.0
                preview.add(
                    (lap * 360 + j) * 1_000L,
                    45.62 + 0.002 * sin(a),
                    9.29 + 0.003 * cos(a) / cos(Math.toRadians(45.62)),
                )
            }
        }
    }

    /** Metres between two preview positions, on the bench's latitude. */
    private fun metresBetween(a: TrackPoint, b: TrackPoint): Double {
        val dy = (a.lat - b.lat) * 111_320.0
        val dx = (a.lon - b.lon) * 111_320.0 * cos(Math.toRadians(45.62))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    @Test
    fun aLongDriveNeverExceedsThePointBudget() {
        val shape = drive(1_000).points()
        assertTrue(shape.sumOf { it.size } in 2..TrackPreview.MAX_POINTS)
    }

    @Test
    fun theFirstAndTheNewestPositionAreKept() {
        // More positions than the budget, so the decimation is the thing under test.
        val n = TrackPreview.MAX_POINTS + 212
        val preview = TrackPreview()
        repeat(n) { i -> preview.add(i * 1_000L, 48.0 + i * 0.001, 11.0 + i * 0.001) }
        val runs = preview.points()
        val first = runs.first().first()
        val last = runs.last().last()
        assertEquals(48.0, first.lat, 0.0)
        assertEquals(11.0, first.lon, 0.0)
        assertEquals(48.0 + (n - 1) * 0.001, last.lat, 0.0001)
        assertEquals(11.0 + (n - 1) * 0.001, last.lon, 0.0001)
    }

    /**
     * The 729 km bench case in miniature (2026-12-04: twelve hours, 706 km, the same circuit a
     * hundred and twenty times): the budget is spent on the ground the drive covered, once, so
     * doubling the laps must not change the outline at all. Every per-sample rule - halving, a
     * stride, a sequential thin - spends it four points per lap instead and draws the circuit as a
     * polygon of chords.
     */
    @Test
    fun repeatedLapsCollapseToTheOutlineOnce() {
        val forty = TrackPreview()
        laps(forty, 40)
        val eighty = TrackPreview()
        laps(eighty, 80)
        val a = forty.points()
        val b = eighty.points()
        assertTrue("the outline must stay inside the budget", a.sumOf { it.size } <= TrackPreview.MAX_POINTS)
        assertTrue(
            "80 laps drew ${b.sumOf { it.size }} points against 40 laps' ${a.sumOf { it.size }}",
            abs(b.sumOf { it.size } - a.sumOf { it.size }) <= 2,
        )
        assertTrue("a lap is an outline, not a dot", a.sumOf { it.size } in 20..TrackPreview.MAX_POINTS)
    }

    /**
     * The tolerance is the promise the card makes: every position the drive logged lies within a
     * couple of tolerances of a drawn position, and no drawn stroke is longer than the ladder can
     * ever make it. (Bench, 2026-12-09: the halving rule this replaced left chords of 493 m across
     * a 6.6 km lap and of a kilometre across a 123 km one.)
     */
    @Test
    fun theDrawnLineStaysWithinItsToleranceOfEveryStretch() {
        val preview = TrackPreview()
        laps(preview, 2)
        val shape = preview.points().flatten()
        val raw = ArrayList<TrackPoint>()
        repeat(2 * 360) { j ->
            val a = 2.0 * Math.PI * j / 360.0
            raw.add(TrackPoint(45.62 + 0.002 * sin(a), 9.29 + 0.003 * cos(a) / cos(Math.toRadians(45.62))))
        }
        var worstCoverage = 0.0
        for (p in raw) {
            var nearest = Double.MAX_VALUE
            for (q in shape) nearest = min(nearest, metresBetween(p, q))
            worstCoverage = maxOf(worstCoverage, nearest)
        }
        assertTrue(
            "a logged position sat ${worstCoverage.toInt()} m from the drawn line",
            worstCoverage <= 2.0 * TrackPreview.BASE_TOLERANCE_M,
        )
        var widestStroke = 0.0
        for (run in preview.points()) {
            for (i in 0 until run.size - 1) {
                widestStroke = maxOf(widestStroke, metresBetween(run[i], run[i + 1]))
            }
        }
        assertTrue("a drawn stroke spanned ${widestStroke.toInt()} m", widestStroke <= 40.0)
    }

    /**
     * A drive that finishes on ground it already covered (a commute home, a lap left
     * running to its end): the card's red dot still sits where the drive ended, but the
     * stretch between the last kept position and it is not drawn as a stroke across the
     * ground - it leaves as a piece of its own, which the sketch renders as the dot and
     * nothing more.
     */
    @Test
    fun aDriveThatEndsOnCoveredGroundDotsTheEndInsteadOfStrokingAcrossIt() {
        val preview = TrackPreview()
        laps(preview, 2)
        // Walk back over the last hundred samples: every one of them is ground the
        // outline above already covered, so none of them is new.
        repeat(100) { k ->
            val j = 359 - k
            val a = 2.0 * Math.PI * j / 360.0
            preview.add(
                (720 + k) * 1_000L,
                45.62 + 0.002 * sin(a),
                9.29 + 0.003 * cos(a) / cos(Math.toRadians(45.62)),
            )
        }
        val runs = preview.points()
        assertTrue("the outline plus the end's own piece", runs.size in 2..3)
        assertEquals("the end leaves as a dot, not a stroke", 1, runs.last().size)
        val endAngle = 2.0 * Math.PI * 260 / 360.0
        assertEquals(45.62 + 0.002 * sin(endAngle), runs.last().single().lat, 1e-9)
        for (run in runs.dropLast(1)) {
            for (i in 0 until run.size - 1) {
                assertTrue(
                    "a stroke crossed the covered ground: ${metresBetween(run[i], run[i + 1]).toInt()} m",
                    metresBetween(run[i], run[i + 1]) <= 40.0,
                )
            }
        }
    }

    /**
     * A drive that retraces ground the outline already draws and then leaves it
     * far away (bench, 2026-12-09: 49 km of repeated laps between two kept
     * corners of a 235 km run): the line closes at the jump instead of bridging
     * it with a chord across the ground, and both pieces keep their own shape.
     */
    @Test
    fun aJumpOverAlreadyDrawnGroundClosesTheLineInsteadOfBridgingIt() {
        val preview = TrackPreview()
        // Three kilometres straight up, sampled at ~11 m: new ground, kept.
        repeat(300) { i -> preview.add(i * 1_000L, 45.0 + i * 0.0001, 9.0) }
        // Back down over the same road to the start: every sample is ground the
        // line above already draws, so none of them is kept.
        repeat(300) { i -> preview.add((300 + i) * 1_000L, 45.0299 - i * 0.0001, 9.0) }
        // Then three kilometres off sideways from the start: new ground again,
        // kept - and its first position sits three kilometres of path away from
        // the last kept one, the top of the line that just got retraced.
        repeat(100) { i -> preview.add((600 + i) * 1_000L, 45.0, 9.0 + i * 0.0004) }

        val runs = preview.points()
        assertTrue("the jump must split the line", runs.size >= 2)
        var widest = 0.0
        for (run in runs) {
            for (i in 0 until run.size - 1) {
                widest = maxOf(widest, metresBetween(run[i], run[i + 1]))
            }
        }
        assertTrue(
            "a stroke spanned ${widest.toInt()} m across drawn ground",
            widest <= TrackPreview.JUMP_FACTOR * TrackPreview.BASE_TOLERANCE_M,
        )
        // The kilometre the drive left on is still drawn, as one of the pieces.
        assertTrue(
            "the outline lost its kilometre: runs are " + runs.map { it.size },
            runs.any { run -> metresBetween(run.first(), run.last()) > 900.0 },
        )
    }

    /**
     * A drive too small to decimate still must not draw a bad fix as road: the
     * sample a hundred kilometres away leaves as a dot of its own and the
     * line resumes where the drive actually was (bench, 2026-12-09: a
     * 229-point drive carried a 209 km spike straight across its thumbnail).
     */
    @Test
    fun aBadFixOnASmallDriveLeavesAsADotInsteadOfASpike() {
        val preview = TrackPreview()
        repeat(200) { i -> preview.add(i * 1_000L, 45.0 + i * 0.0001, 9.0) }
        preview.add(200_000L, 45.9, 9.0)
        repeat(200) { i -> preview.add((201 + i) * 1_000L, 45.0 + i * 0.0001, 9.0) }

        val runs = preview.points()
        assertEquals("the spike cuts the line in three pieces", 3, runs.size)
        assertEquals("the fix itself leaves as a dot", listOf(TrackPoint(45.9, 9.0)), runs[1])
        assertEquals(200, runs[0].size)
        assertEquals(200, runs[2].size)
        assertEquals(45.0, runs.first().first().lat, 0.0)
        assertEquals(45.0 + 199 * 0.0001, runs.last().last().lat, 0.0001)
    }

    @Test
    fun decimationKeepsADriveInsideItsBudget() {
        assertEquals(3, drive(3).points().single().size)
        val preview = TrackPreview(maxPoints = 4)
        // Five positions into a budget of four: the shape lands on four or fewer.
        repeat(5) { i -> preview.add(i * 1_000L, 48.0 + i * 0.001, 11.0) }
        assertTrue(preview.points().single().size <= 4)
    }

    @Test
    fun aLoggedPauseBecomesItsOwnRunAndNeitherDecimationNorDecodingWeldsItShut() {
        // 300 positions, then an hour of silence, then 300 more — the shape of a commute with the
        // engine off in between. As one polyline that is a straight stroke across a city the car
        // never crossed while that timer ran.
        val preview = TrackPreview(maxPoints = 64)
        repeat(300) { i -> preview.add(i * 1_000L, 48.0 + i * 0.0002, 11.0) }
        repeat(300) { i -> preview.add(3_600_000L + i * 1_000L, 48.0 + i * 0.0002, 11.05) }

        val runs = preview.points()
        assertEquals(2, runs.size)
        assertTrue(runs.all { it.size >= 2 })
        assertTrue("decimation must stay inside the budget", runs.sumOf { it.size } <= 64)
        // Each piece keeps the drive's own ends: the first position it held and the last.
        assertEquals(48.0, runs[0].first().lat, 0.0)
        assertEquals(48.0 + 299 * 0.0002, runs[0].last().lat, 0.0001)
        assertEquals(48.0, runs[1].first().lat, 0.0)
        assertEquals(48.0 + 299 * 0.0002, runs[1].last().lat, 0.0001)
        // The cut sits where the drive's own silence was: the two runs are elsewhere from each other
        // and never joined, so the widest jump inside a run is one sample step, not the hour.
        val decoded = TrackPreviewCodec.decode(TrackPreviewCodec.encode(runs))
        assertEquals(runs, decoded)
        assertEquals(2, decoded!!.size)
    }

    /** More runs than the budget can give lines to: the pieces stay the drive's pieces. */
    @Test
    fun moreRunsThanTheBudgetNeverWeldsThePiecesTogether() {
        val preview = TrackPreview(maxPoints = 4)
        repeat(3) { r ->
            repeat(10) { i -> preview.add(r * 3_600_000L + i * 1_000L, 48.0 + i * 0.0001, 11.0 + r) }
        }
        val runs = preview.points()
        assertTrue(runs.sumOf { it.size } <= 4)
        for (run in runs) {
            // The source runs are a degree of longitude apart: a piece holding two of
            // them is a weld, and refusing those is the whole shape's reason to exist.
            assertEquals(1, run.map { it.lon }.toSet().size)
        }
    }

    @Test
    fun positionsTheUnitCannotReportAreRejected() {
        val preview = TrackPreview()
        preview.add(0, Double.NaN, 11.0)
        preview.add(1_000, 91.0, 11.0)
        preview.add(2_000, 48.0, 181.0)
        preview.add(3_000, 48.0, Double.POSITIVE_INFINITY)
        // A unit with no fix reports 0,0: that is "no position", not the Gulf of Guinea.
        preview.add(4_000, 0.0, 0.0)
        preview.add(5_000, 48.13, 11.57)
        assertEquals(listOf(listOf(TrackPoint(48.13, 11.57))), preview.points())
    }

    @Test
    fun encodeAndDecodeRoundTripTheWholeShape() {
        val original = drive(40).points()
        val decoded = TrackPreviewCodec.decode(TrackPreviewCodec.encode(original))
        assertNotNull(decoded)
        assertEquals(original.size, decoded!!.size)
        for (i in original.indices) {
            assertEquals(original[i].size, decoded[i].size)
            for (j in original[i].indices) {
                assertEquals(original[i][j].lat, decoded[i][j].lat, 1e-5)
                assertEquals(original[i][j].lon, decoded[i][j].lon, 1e-5)
            }
        }
    }

    /** The shape that actually reaches the cache is a decimated one; it must survive the codec too. */
    @Test
    fun aDecimatedShapeRoundTripsThroughTheCodec() {
        val original = drive(2_000).points()
        val decoded = TrackPreviewCodec.decode(TrackPreviewCodec.encode(original))
        assertNotNull(decoded)
        assertEquals(original.size, decoded!!.size)
        for (i in original.indices) {
            assertEquals(original[i].size, decoded[i].size)
            for (j in original[i].indices) {
                assertTrue(abs(original[i][j].lat - decoded[i][j].lat) <= 1e-5)
                assertTrue(abs(original[i][j].lon - decoded[i][j].lon) <= 1e-5)
            }
        }
    }

    @Test
    fun anEmptyRouteIsNotTheSameAsNoRoute() {
        val encoded = TrackPreviewCodec.encode(emptyList())
        assertEquals(TrackPreviewCodec.V, encoded)
        // The scan answered "this file has no GPS line" — a distinct answer from silence.
        assertEquals(emptyList<TrackPoint>(), TrackPreviewCodec.decode(TrackPreviewCodec.V))
        // Not a preview at all: the card keeps waiting for its scan.
        assertNull(TrackPreviewCodec.decode(""))
        assertNull(TrackPreviewCodec.decode("48.0,11.0"))
        assertNull(TrackPreviewCodec.decode("v4;48.0"))
    }

    @Test
    fun aCachedFlatLineIsNotReadAsAPreview() {
        // `v1` is a shape this replaced: one flat list, which drew a straight line across every
        // hole in the log. Reading it back would keep the ghost alive in every cached thumbnail, so
        // it decodes as "not scanned yet" and the card rebuilds itself from its file.
        assertNull(TrackPreviewCodec.decode("v1;48.0,11.0;48.1,11.1"))
    }

    @Test
    fun aCachedShapeFromASupersededRuleIsNotReadAsAPreview() {
        // `v2` halved runs until the drive's early stretches collapsed into chords,
        // `v3` spent a multi-lap drive's budget per sample, and `v4` bridged a
        // repeat-lap drive's covered stretches with chords across the outline. All
        // are stale answers of superseded rules, not previews, so they rebuild
        // once from the file they describe.
        assertNull(TrackPreviewCodec.decode("v2|4563005,9288623;4563010,9288630|4562990,9288700"))
        assertNull(TrackPreviewCodec.decode("v3|4563005,9288623;4563010,9288630"))
        assertNull(TrackPreviewCodec.decode("v4|4563005,9288623;4563010,9288630"))
    }
}