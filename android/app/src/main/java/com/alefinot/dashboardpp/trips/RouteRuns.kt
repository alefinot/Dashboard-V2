package com.alefinot.dashboardpp.trips

/**
 * A drive's drawn line, cut into **runs**: stretches of positions the vehicle travelled in one
 * piece.
 *
 * A sealed trip file shares one filename, not one continuous line. Between two of its rows the log
 * can hold a hole — a pause, a BLE link that dropped, a unit carried to another vehicle — and a
 * polyline drawn straight through that hole is a claim about a road the ESP never went down. On the
 * bench files the widest such bridge measured 209 km inside a drive whose own track never got more
 * than a few hundred metres from its start, and the card sketch drew it as the drive's shape.
 *
 * The live map already refuses this: [LiveTrack.startSegment] opens a new segment rather than join
 * across a pause. A sealed drive used to be handed to the card sketch and the detail map as one
 * flat list, so the same drive looked continuous on the live page and stitched at its own gaps
 * afterwards. Every drawn line of a recorded drive is therefore a [TrackRuns], never a
 * `List<TrackPoint>`.
 */
typealias TrackRuns = List<List<TrackPoint>>

/**
 * Appends positions and starts a new run wherever the log has a hole.
 *
 * The hole is the one the trip summary already counts: more than [TripPolicy.GAP_MS] between
 * consecutive logged positions, on the phone's own clock (see [TripAccumulator]'s gap pass). So the
 * line a page draws and the LOG GAPS figure printed under it are two answers from one rule, which
 * is the only way the owner can tell a cut apart from a corner.
 *
 * **Time** is the test, not distance. A 14 s hole at 90 km/h is 350 m of real road, and joining it
 * would be a guess about where the vehicle spent those seconds; the summary already calls that hole
 * a gap, and the line now agrees. Conversely two positions 40 km apart one second after another
 * would be a poisoned row, not a drive — and no hole is needed to see it.
 *
 * Gaps are measured between *logged positions*, while the summary measures them between *rows*: on
 * a stretch where the unit lost fix entirely, the drawn line cuts once at each edge of the blind
 * run, which is what a line can honestly do with no positions inside it.
 */
class RunAppender(private val gapMs: Long = TripPolicy.GAP_MS) {
    private val runs = ArrayList<MutableList<TrackPoint>>(4)

    /** Clock of the last accepted position; [Long.MIN_VALUE] until the first one arrives. */
    private var lastTs = Long.MIN_VALUE

    /** Positions held across every run. */
    var size = 0
        private set

    /**
     * Append one position, opening a new run when the log's silence before it says the line may not
     * bridge. Rejected exactly as the map rejects it — a unit with no fix reports 0,0, which is not
     * a place on Earth — so no caller can put a dot in the ocean by accident.
     */
    fun add(tsMs: Long, lat: Double, lon: Double) {
        if (!lat.isFinite() || !lon.isFinite()) return
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return
        if (lat == 0.0 && lon == 0.0) return
        // A phone clock that steps backwards (an NTP correction) is not a hole: silence is measured
        // forward only, or a corrected clock would shred a drive into one-point runs.
        val run = runs.lastOrNull()
        if (run == null || tsMs - lastTs > gapMs) {
            runs.add(mutableListOf(TrackPoint(lat, lon)))
        } else {
            run.add(TrackPoint(lat, lon))
        }
        size++
        lastTs = tsMs
    }

    /** The finished line: runs in file order, each with at least one position. */
    fun runs(): TrackRuns = runs.map { it.toList() }

    /**
     * Halve every run, keeping its oldest position, every other one after it, and its newest.
     *
     * `internal`: this is the ceiling rule of [TrackPreview], which cannot let a thumbnail grow past
     * its budget, and the only reason a caller may want to shrink a line it is still appending to.
     *
     * Each run keeps its own first *and* last position. Keeping the first is what stops halving from
     * welding two runs back together; keeping the last is what keeps the run drawn at all — a piece
     * of a drive reduced to a single position is a dot, and a dot is below the lowest quality the
     * card sketches at, so a drive that was halved a few times would quietly lose the pieces it
     * paused between.
     */
    internal fun halve() {
        size = 0
        for (run in runs) {
            if (run.size < 2) {
                size += run.size
                continue
            }
            val last = run[run.size - 1]
            var kept = 0
            var i = 0
            while (i < run.size) {
                run[kept++] = run[i]
                i += 2
            }
            if (run[kept - 1] != last) run[kept++] = last
            while (run.size > kept) run.removeAt(run.size - 1)
            size += run.size
        }
    }
}
