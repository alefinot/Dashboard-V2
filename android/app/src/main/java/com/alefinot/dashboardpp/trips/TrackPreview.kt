package com.alefinot.dashboardpp.trips

import kotlin.math.roundToLong

/** One position of a trip's preview shape. */
data class TrackPoint(val lat: Double, val lon: Double)

/**
 * The shape of a drive, bounded so a card can draw it.
 *
 * The Trips list wants to show where a drive went without opening its detail
 * page, and the detail page's own reader parses the whole file (a 12 h trip is
 * ~43k lines), so this keeps a decimated copy instead. Every position is held
 * while the scan streams, and [points] then shares the budget out: each run
 * keeps its first and last position plus an even spread between them, and the
 * runs share the budget in proportion to their length.
 *
 * The evenness is the whole point. The rule this replaced dropped every second
 * position whenever the *total* crossed the budget, which is fair only to the
 * samples that arrive last: on a two-hour drive the earliest stretch was
 * halved over and over while later samples kept arriving, until each of its
 * runs was down to its two endpoints — and a card that draws a run as a
 * polyline renders those two endpoints as a straight chord across country the
 * drive travelled in pieces (bench, 2026-12-09: twelve log holes became
 * twelve one-kilometre chords cutting across the circuit). Halving nothing
 * until the end keeps every kept point a real position of the drive, spaced
 * evenly along the whole of it.
 *
 * The shape is a [TrackRuns], not a flat list: [RunAppender] cuts it wherever
 * the log holds a hole longer than [TripPolicy.GAP_MS], because a thumbnail
 * that bridges a pause draws a road the drive never used. Decimation picks
 * from inside each run and never joins two runs, so a 43 k-row drive with six
 * pauses still gets six lines at every budget.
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
     * Share [maxPoints] across [runs] by length: a run's share is proportional
     * to how much of the drive it holds, and within the run the kept positions
     * are spread evenly from its first to its last. A run whose share rounds to
     * one position is a dot the sketch skips, so when the budget cannot give
     * every run two points the starved runs simply drop out — losing a piece of
     * the drive is honest, a chord across it is not.
     */
    private fun decimate(runs: TrackRuns): TrackRuns {
        val total = runs.sumOf { it.size }
        if (total <= maxPoints) return runs
        val n = runs.size
        // Reserve a run's own first and last (two points) while the budget can
        // afford it, so a paused piece never vanishes; the remainder goes by
        // length. Beyond that the budget is purely proportional.
        val reserved = if (2L * n <= maxPoints) 2 * n else 0
        val shares = IntArray(n) { if (reserved > 0) 2 else 0 }
        val left = maxPoints - reserved
        if (left > 0) {
            // Largest-remainder apportionment: floor the proportional shares,
            // then hand the points the flooring left over to the largest
            // remainders, so the total lands exactly on the budget.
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
        }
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

    companion object {
        /**
         * The card's own ceiling: the sketch tile is 72 dp — about 200 px — and a
         * point denser than roughly one per two pixels is invisible, so more than
         * a few hundred buys the thumbnail nothing. It is four times the old
         * budget because the old one was shared unfairly (see the class doc), and
         * at 512 a two-hour, 120 km drive still lands a point every ~230 m while a
         * few-kilometre drive — the bench's usual demo laps — is kept whole. The
         * encoded form carries deltas instead of absolutes (see [TrackPreviewCodec]),
         * so the whole index stays around a megabyte across a folder of a hundred
         * and ninety drives.
         */
        const val MAX_POINTS = 512
    }
}

/**
 * Text form of a preview track for the summary cache, stored beside the file it
 * describes. `v3` alone means "this file was scanned and has no route" — a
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
 * Earlier versions are deliberately not decoded. `v1` — one flat list, the
 * shape that drew a straight line across every hole in the log — and `v2` —
 * runs halved until the drive's early stretches collapsed into chords across
 * country it never crossed — both read as "not scanned yet", so each card
 * rebuilds its shape once, from the file it belongs to.
 */
object TrackPreviewCodec {
    const val V = "v3"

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