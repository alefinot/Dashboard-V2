package com.alefinot.dashboardpp.trips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The card's square is drawn from a bounded decimation of the file, so the two properties that
 * matter are that the shape never grows past its budget and that it still begins and ends where the
 * drive did. The codec has one job beyond the round trip: an empty route and a route that was never
 * scanned must not decode to the same thing.
 *
 * And since the shape is a [TrackRuns] — cut wherever the log held a hole — one more property is on
 * the list: neither halving nor the round trip may weld two pieces back into one line, because the
 * join across a hole is the ghost this whole shape exists to stop drawing.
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
        val preview = TrackPreview()
        repeat(500) { i -> preview.add(i * 1_000L, 48.0 + i * 0.001, 11.0 + i * 0.001) }
        val shape = preview.points().single()
        assertEquals(48.0, shape.first().lat, 0.0)
        assertEquals(11.0, shape.first().lon, 0.0)
        assertEquals(48.0 + 499 * 0.001, shape.last().lat, 0.0001)
        assertEquals(11.0 + 499 * 0.001, shape.last().lon, 0.0001)
    }

    @Test
    fun halvingKeepsADriveInsideItsBudget() {
        assertEquals(3, drive(3).points().single().size)
        val preview = TrackPreview(maxPoints = 4)
        // Five positions into a budget of four: the halve must leave 2, then the 5th fits.
        repeat(5) { i -> preview.add(i * 1_000L, 48.0 + i * 0.001, 11.0) }
        assertTrue(preview.points().single().size <= 4)
    }

    @Test
    fun aLoggedPauseBecomesItsOwnRunAndNeitherHalvingNorDecodingWeldsItShut() {
        // 300 positions, then an hour of silence, then 300 more — the shape of a commute with the
        // engine off in between. As one polyline that is a straight stroke across a city the car
        // never crossed while that timer ran.
        val preview = TrackPreview(maxPoints = 64)
        repeat(300) { i -> preview.add(i * 1_000L, 48.0 + i * 0.0002, 11.0) }
        repeat(300) { i -> preview.add(3_600_000L + i * 1_000L, 48.0 + i * 0.0002, 11.05) }

        val runs = preview.points()
        assertEquals(2, runs.size)
        assertTrue(runs.all { it.size >= 2 })
        assertTrue("halving must stay inside the budget", runs.sumOf { it.size } <= 64)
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

    @Test
    fun anEmptyRouteIsNotTheSameAsNoRoute() {
        val encoded = TrackPreviewCodec.encode(emptyList())
        assertEquals(TrackPreviewCodec.V, encoded)
        // The scan answered "this file has no GPS line" — a distinct answer from silence.
        assertEquals(emptyList<TrackPoint>(), TrackPreviewCodec.decode(TrackPreviewCodec.V))
        // Not a preview at all: the card keeps waiting for its scan.
        assertNull(TrackPreviewCodec.decode(""))
        assertNull(TrackPreviewCodec.decode("48.0,11.0"))
        assertNull(TrackPreviewCodec.decode("v2;48.0"))
    }

    @Test
    fun aCachedFlatLineIsNotReadAsAPreview() {
        // `v1` is the shape this replaced: one flat list, which drew a straight line across every
        // hole in the log. Reading it back would keep the ghost alive in every cached thumbnail, so
        // it decodes as "not scanned yet" and the card rebuilds itself from its file.
        assertNull(TrackPreviewCodec.decode("v1;48.0,11.0;48.1,11.1"))
    }
}
