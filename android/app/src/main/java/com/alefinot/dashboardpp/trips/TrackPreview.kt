package com.alefinot.dashboardpp.trips

import kotlin.math.cos
import kotlin.math.roundToLong

/** One position of a trip's preview shape. */
data class TrackPoint(val lat: Double, val lon: Double)

/**
 * The shape of a drive, bounded so a card can draw it.
 *
 * The Trips list wants to show where a drive went without opening its detail
 * page, and the detail page's own reader parses the whole file (a 12 h trip is
 * ~43k lines), so this keeps a decimated copy instead. The decimation is
 * **spatial**: a position survives only while it lies further than a tolerance
 * from every position kept before it, and the tolerance climbs (doubling) for
 * as long as the skeleton still overflows the budget. That is the shape a
 * thumbnail can honestly draw - the drive's own geography at a resolution the
 * tile's pixels can show - and it is the only rule that collapses a drive
 * which drove the same road over and over: a twelve-hour demo lap left running
 * covers 706 km of the same 5.8 km circuit (bench, 2026-12-04), and every rule
 * that spends its budget per sample - halving, a stride, a sequential thin -
 * spends it four points per lap, drawing the circuit as a quadrilateral.
 *
 * The shape is a [TrackRuns], not a flat list: [RunAppender] cuts it wherever
 * the log holds a hole longer than [TripPolicy.GAP_MS], because a thumbnail
 * that bridges a pause draws a road the drive never used. The skeleton picks
 * from inside each run, pins the drive's first position, gives a drive that
 * ended on covered ground a piece of its own for that last position, and never
 * joins two runs, so a 43 k-row drive with six pauses still gets six lines at
 * every budget.
 */
class TrackPreview(
    private val maxPoints: Int = MAX_POINTS,
    gapMs: Long = TripPolicy.GAP_MS,
) {
    private val appender = RunAppender(gapMs)

    fun add(tsMs: Long, lat: Double, lon: Double) {
        appender.add(tsMs, lat, lon)
    }

    /**
     * The finished shape, inside the budget. Idempotent and pure: the same
     * positions added in the same order always decimate to the same runs.
     */
    fun points(): TrackRuns = decimate(appender.runs())

    /**
     * The skeleton of [runs] at [toleranceM]: position by position, keeping the
     * ones no kept position is closer than [toleranceM] to. A run's own first
     * and last position are kept whatever the rule says - they are the drive's
     * ends, and the card pins its start and end dots to them. The grid of kept
     * positions is shared by every run, so a drive that returns to ground it
     * already covered does not draw that ground twice.
     */
    private fun skeletonize(runs: TrackRuns, toleranceM: Double): TrackRuns {
        val cellDeg = toleranceM / METRES_PER_DEG
        val kept = HashMap<Long, ArrayList<TrackPoint>>()
        val out = ArrayList<List<TrackPoint>>(runs.size)
        for (run in runs) {
            val mine = ArrayList<TrackPoint>()
            for ((i, p) in run.withIndex()) {
                // The drive's first position is pinned: it is the green dot and the
                // stroke out of it is the road the drive left on, never a chord.
                val pinned = i == 0
                if (pinned || !coveredBy(kept, p, toleranceM, cellDeg)) {
                    val key = cellKey(p, cellDeg)
                    kept.getOrPut(key) { ArrayList(1) }.add(p)
                    mine.add(p)
                }
            }
            out.add(mine)
            // The drive's last position: pinned into the run while the stroke to it
            // stays within the ladder's own coarseness, but a position that ends on
            // ground already covered, a stroke's length away from the last kept one,
            // would draw a line across country - so it leaves as a piece of its own,
            // the dot the card draws at the end and nothing more.
            val last = run[run.size - 1]
            if (mine.isNotEmpty() && mine.last() !== last && coveredBy(kept, last, toleranceM, cellDeg)) {
                val anchor = mine[mine.size - 1]
                if (metresBetween(anchor, last) > 2.0 * toleranceM) {
                    out.add(listOf(last))
                } else {
                    kept.getOrPut(cellKey(last, cellDeg)) { ArrayList(1) }.add(last)
                    mine.add(last)
                }
            }
        }
        return out
    }

    /** Metres between two positions, at the latitude each of them lies on. */
    private fun metresBetween(a: TrackPoint, b: TrackPoint): Double {
        val dy = (a.lat - b.lat) * METRES_PER_DEG
        val dx = (a.lon - b.lon) * METRES_PER_DEG * cos(Math.toRadians((a.lat + b.lat) / 2.0))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** True when a position already kept lies within [toleranceM] of [p]: the 3x3 cells around it. */
    private fun coveredBy(
        kept: HashMap<Long, ArrayList<TrackPoint>>,
        p: TrackPoint,
        toleranceM: Double,
        cellDeg: Double,
    ): Boolean {
        val latCell = floorDiv(p.lat, cellDeg)
        val lonCell = floorDiv(p.lon, cellDeg)
        val tol2 = toleranceM * toleranceM
        val mPerDegLon = METRES_PER_DEG * cos(Math.toRadians(p.lat))
        for (dLat in -1..1) {
            for (dLon in -1..1) {
                val bucket = kept[cellKey(latCell + dLat, lonCell + dLon)] ?: continue
                for (q in bucket) {
                    val dy = (q.lat - p.lat) * METRES_PER_DEG
                    val dx = (q.lon - p.lon) * mPerDegLon
                    if (dx * dx + dy * dy <= tol2) return true
                }
            }
        }
        return false
    }

    /** The cell a position falls in; [cellDeg] is the cell's edge in degrees of latitude. */
    private fun cellKey(p: TrackPoint, cellDeg: Double): Long =
        cellKey(floorDiv(p.lat, cellDeg), floorDiv(p.lon, cellDeg))

    /**
     * A cell's coordinates as one key. Cell indices stay under a million in
     * absolute value at every tolerance the ladder reaches, so the product is
     * injective well past what a drive can produce.
     */
    private fun cellKey(latCell: Double, lonCell: Double): Long =
        latCell.toLong() * 1_000_003L + lonCell.toLong()

    private fun floorDiv(v: Double, edge: Double): Double = Math.floor(v / edge)

    /**
     * Share [maxPoints] across [runs] by length: a run's share is proportional
     * to how much of the drive it holds, and within the run the kept positions
     * are spread evenly from its first to its last. This is the last resort for
     * a shape no tolerance shrinks inside the budget (a parking-lot log that
     * doubles back on itself thousands of times): the skeleton at the coarsest
     * tolerance, walked evenly, so every run keeps its own ends.
     */
    private fun spreadEvenly(runs: TrackRuns): TrackRuns {
        val total = runs.sumOf { it.size }
        if (total <= maxPoints) return runs
        val n = runs.size
        val shares = IntArray(n)
        val left = maxPoints
        val base = IntArray(n)
        var given = 0
        for (i in 0 until n) {
            base[i] = (left.toLong() * runs[i].size / total).toInt()
            given += base[i]
        }
        var rest = left - given
        val byRemainder = (0 until n).sortedByDescending { (left.toLong() * runs[it].size) % total }
        for (i in byRemainder) {
            if (rest == 0) break
            base[i]++
            rest--
        }
        for (i in 0 until n) shares[i] += base[i]
        val out = ArrayList<List<TrackPoint>>(n)
        for (i in 0 until n) {
            val run = runs[i]
            val share = shares[i].coerceAtMost(run.size)
            if (share <= 0) continue
            out.add(evenSlice(run, share))
        }
        return out
    }

    /** [share] positions of [run], evenly spread, always including its first and last. */
    private fun evenSlice(run: List<TrackPoint>, share: Int): List<TrackPoint> {
        if (run.size <= share) return run
        if (share == 1) return listOf(run.first())
        val out = ArrayList<TrackPoint>(share)
        val last = run.size - 1
        for (i in 0 until share) {
            // i = 0 lands on the first, i = share - 1 on the last, and the step
            // is >= 1 sample wherever the run is long enough for its share.
            out.add(run[(i.toLong() * last / (share - 1)).toInt()])
        }
        return out
    }

    /**
     * The skeleton at the finest tolerance that fits the budget, and the even
     * walk over it when no tolerance does.
     */
    private fun decimate(runs: TrackRuns): TrackRuns {
        if (runs.sumOf { it.size } <= maxPoints) return runs
        var tolerance = BASE_TOLERANCE_M
        var skeleton = skeletonize(runs, tolerance)
        while (skeleton.sumOf { it.size } > maxPoints && tolerance < MAX_TOLERANCE_M) {
            tolerance *= 2.0
            skeleton = skeletonize(runs, tolerance)
        }
        if (skeleton.sumOf { it.size } <= maxPoints) return skeleton
        return spreadEvenly(skeleton)
    }

    companion object {
        /**
         * The card's own ceiling: the sketch tile is 72 dp — about 200 px — and a
         * point denser than roughly one per two pixels is invisible, so more than
         * a few hundred buys the thumbnail nothing.
         */
        const val MAX_POINTS = 512

        /**
         * The skeleton's first tolerance, in metres: above the ~15 m a one-second
         * fix moves at town speed, so a crawl's fixes are not all kept as "new
         * ground", and low enough that a lap driven at speed keeps its corners.
         * It only ever climbs (doubling) while the skeleton overflows [MAX_POINTS].
         */
        const val BASE_TOLERANCE_M = 16.0

        /** The last rung of the climb; past it the budget wins and the line is walked evenly. */
        const val MAX_TOLERANCE_M = 512.0

        /** Metres in one degree of latitude; the GPS the files carry is quoted in degrees. */
        const val METRES_PER_DEG = 111_320.0
    }
}

/**
 * Text form of a preview track for the summary cache, stored beside the file it
 * describes. `v4` alone means "this file was scanned and has no route" — a
 * deliberate answer that keeps a fix-less drive from being re-read on every
 * list pass. A *missing* row is the one and only "not scanned yet".
 *
 * Positions are integers in hundred-thousandths of a degree (the ~1 m the old
 * five-decimal form carried, and still under GPS noise): the first position of
 * each run is absolute, every later one a delta from the position before it,
 * which is what keeps a 512-point row around four kilobytes instead of ten.
 * Runs are separated by `|`, positions within a run by `;`, the two fields of
 * a position by `,`.
 *
 * Earlier versions are deliberately not decoded: `v1` drew one flat polyline
 * across every hole in the log, `v2` halved runs until the drive's early
 * stretches collapsed into chords, `v3` decimated per sample and so spent a
 * multi-lap drive's budget four points per lap. All three are stale answers of
 * superseded rules, so they read as "not scanned yet" and each card rebuilds
 * its shape once, from the file it belongs to.
 */
object TrackPreviewCodec {
    const val V = "v4"

    /** One hundred-thousandths of a degree: the resolution the shape is stored at. */
    private const val MICRO = 100_000.0

    fun encode(runs: TrackRuns): String {
        if (runs.isEmpty()) return V
        return buildString(runs.sumOf { it.size } * 12) {
            append(V)
            for (run in runs) {
                append('|')
                var prevLat = 0L
                var prevLon = 0L
                for ((j, p) in run.withIndex()) {
                    val lat = micro(p.lat)
                    val lon = micro(p.lon)
                    if (j > 0) append(';')
                    append(lat - prevLat)
                    append(',')
                    append(lon - prevLon)
                    prevLat = lat
                    prevLon = lon
                }
            }
        }
    }

    /** Null when the text is not a preview; an empty list when it holds no route. */
    fun decode(text: String): TrackRuns? {
        if (!text.startsWith(V)) return null
        if (text.length == V.length) return emptyList()
        val out = ArrayList<MutableList<TrackPoint>>()
        for (run in text.substring(V.length + 1).split('|')) {
            if (run.isEmpty()) return null
            val points = ArrayList<TrackPoint>()
            // Accumulated in microdegrees, integers all the way: the round trip
            // is exact at the stored resolution, with no float drift along a run.
            var latMicro = 0L
            var lonMicro = 0L
            for (part in run.split(';')) {
                val pair = part.split(',')
                if (pair.size != 2) return null
                val dLat = pair[0].toLongOrNull() ?: return null
                val dLon = pair[1].toLongOrNull() ?: return null
                latMicro += dLat
                lonMicro += dLon
                points.add(TrackPoint(latMicro / MICRO, lonMicro / MICRO))
            }
            out.add(points)
        }
        return out
    }

    /** A position in hundred-thousandths of a degree — about a metre, under GPS noise. */
    private fun micro(v: Double): Long = (v * MICRO).roundToLong()
}