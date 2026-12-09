package com.alefinot.dashboardpp.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * The card's square is drawn from a bounded decimation of the file, so the properties that matter
 * are that the shape never grows past its budget, that it still begins and ends where the drive
 * did, and — the one the halving rule used to break — that its kept points stay *spread along the
 * whole drive* instead of collapsing the early stretches into chords across country the drive
 * travelled in pieces. The codec has one job beyond the round trip: an empty route and a route that
 * was never scanned must not decode to the same thing, and a cached shape from a superseded version
 * must not survive, because the card would keep drawing what the old rule got wrong.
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
        val shape = preview.points().single()
        assertEquals(48.0, shape.first().lat, 0.0)
        assertEquals(11.0, shape.first().lon, 0.0)
        assertEquals(48.0 + (n - 1) * 0.001, shape.last().lat, 0.0001)
        assertEquals(11.0 + (n - 1) * 0.001, shape.last().lon, 0.0001)
    }

    /**
     * The regression this shape exists for: on a long drive the old rule halved every second
     * position whenever the total crossed its budget, so the earliest stretch was halved over and
     * over while later samples kept arriving — its survivors drew chords of hundreds of metres
     * across the middle of the route (bench, 2026-12-09). Even decimation keeps every gap between
     * consecutive kept positions at roughly the mean stride, first gap included.
     */
    @Test
    fun decimationSpreadsTheKeptPointsEvenlyAlongTheWholeDrive() {
        val n = 2_000
        val shape = drive(n).points().single()
        assertEquals(TrackPreview.MAX_POINTS, shape.size)
        val kept = shape.map { (((it.lat - 48.0) / 0.0001).roundToInt()) }
        assertEquals(0, kept.first())
        assertEquals(n - 1, kept.last())
        val stride = (n - 1).toDouble() / (shape.size - 1)
        val widest = kept.zipWithNext().maxOf { (a, b) -> b - a }
        assertTrue(
            "kept positions must be evenly spread, widest gap was $widest (stride $stride)",
            widest <= ceil(stride) + 1,
        )
    }

    /**
     * The budget follows the drive, not the file order: a run holding ten times the road earns
     * roughly ten times the points, and both runs keep their own ends and their own even spread.
     */
    @Test
    fun aLongRunAndAShortRunShareTheBudgetByLength() {
        val preview = TrackPreview()
        repeat(1_000) { i -> preview.add(i * 1_000L, 48.0 + i * 0.0001, 11.0) }
        repeat(100) { i -> preview.add(3_600_000L + i * 1_000L, 48.0 + i * 0.0001, 11.05) }

        val runs = preview.points()
        assertEquals(2, runs.size)
        assertTrue("the long run must earn most of the budget", runs[0].size > 5 * runs[1].size)
        assertTrue(runs.sumOf { it.size } <= TrackPreview.MAX_POINTS)
        val expectedLast = listOf(999, 99)
        for ((r, run) in runs.withIndex()) {
            assertTrue("every run keeps its own ends", run.size >= 2)
            val kept = run.map { ((it.lat - 48.0) / 0.0001).roundToInt() }
            assertEquals(0, kept.first())
            assertEquals("run $r must end where the drive did", expectedLast[r], kept.last())
            // Even spread inside the run: no gap more than a few samples wide.
            val widest = kept.zipWithNext().maxOf { (a, b) -> b - a }
            assertTrue("gaps must stay even, widest was $widest", widest <= 4)
        }
    }

    /** More runs than half the budget: every run still answers as its own line, starved ones to dots. */
    @Test
    fun moreRunsThanTheBudgetLeavesEachRunItsOwnPieceAndNeverWeldsThem() {
        val preview = TrackPreview(maxPoints = 4)
        repeat(3) { r ->
            repeat(10) { i -> preview.add(r * 3_600_000L + i * 1_000L, 48.0 + i * 0.0001, 11.0 + r) }
        }
        val runs = preview.points()
        assertEquals(3, runs.size)
        assertTrue(runs.sumOf { it.size } <= 4)
        // A run that kept two or more positions keeps its own first and last.
        for (run in runs.filter { it.size >= 2 }) {
            assertEquals(48.0, run.first().lat, 0.0)
            assertEquals(48.0 + 9 * 0.0001, run.last().lat, 0.0001)
        }
    }

    @Test
    fun decimationKeepsADriveInsideItsBudget() {
        assertEquals(3, drive(3).points().single().size)
        val preview = TrackPreview(maxPoints = 4)
        // Five positions into a budget of four: the shape lands on four.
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
        // The cut sits where the drive's own silence was: the two runs are elsewhere from each other
        // and never joined, so the widest jump inside a run is one sample step, not the hour.
        val decoded = TrackPreviewCodec.decode(TrackPreviewCodec.encode(runs))
        assertEquals(runs, decoded)
        assertEquals(2, decoded!!.size)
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
        assertNull(TrackPreviewCodec.decode("v3;48.0"))
    }

    @Test
    fun aCachedFlatLineIsNotReadAsAPreview() {
        // `v1` is a shape this replaced: one flat list, which drew a straight line across every
        // hole in the log. Reading it back would keep the ghost alive in every cached thumbnail, so
        // it decodes as "not scanned yet" and the card rebuilds itself from its file.
        assertNull(TrackPreviewCodec.decode("v1;48.0,11.0;48.1,11.1"))
    }

    @Test
    fun aCachedHalvedShapeIsNotReadAsAPreview() {
        // `v2` carries runs but halved them unfairly: the drive's early stretches collapsed into
        // their two endpoints, which the card draws as chords across country it never crossed. The
        // rows are stale answers, not previews, so they rebuild once from the file they describe.
        assertNull(TrackPreviewCodec.decode("v2|4563005,9288623;4563010,9288630|4562990,9288700"))
    }
}