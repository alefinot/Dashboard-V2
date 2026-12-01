package com.alefinot.dashboardpp.trips

import java.util.Locale

/** One position of a trip's preview shape. */
data class TrackPoint(val lat: Double, val lon: Double)

/**
 * The shape of a drive, bounded so a card can draw it.
 *
 * The Trips list wants to show where a drive went without opening its detail
 * page, and the detail page's own reader parses the whole file (a 12 h trip is
 * ~43k lines). A card has room for a few dozen segments, so this keeps a
 * decimated copy instead: once [maxPoints] positions are held, every second one
 * is dropped before the next is appended. The first position never moves and
 * the newest sample is always the last point, which is all a thumbnail needs.
 *
 * The shape is a [TrackRuns], not a flat list: [RunAppender] cuts it wherever the log holds a hole
 * longer than [TripPolicy.GAP_MS], because a thumbnail that bridges a pause draws a road the drive
 * never used. Halving keeps each run's own first position, so decimating cannot weld two runs back
 * together — a 43 k-row drive with six pauses still gets six lines at every budget.
 */
class TrackPreview(
    private val maxPoints: Int = MAX_POINTS,
    gapMs: Long = TripPolicy.GAP_MS,
) {
    private val appender = RunAppender(gapMs)

    fun add(tsMs: Long, lat: Double, lon: Double) {
        if (appender.size >= maxPoints) appender.halve()
        appender.add(tsMs, lat, lon)
    }

    fun points(): TrackRuns = appender.runs()

    companion object {
        /**
         * Enough to keep a 40 km drive recognisable (a point roughly every
         * 300 m) while the encoded form stays around 1.5 kB in the index cache.
         */
        const val MAX_POINTS = 128
    }
}

/**
 * Text form of a preview track for the summary cache, stored beside the file it
 * describes. `v2` alone means "this file was scanned and has no route" — a
 * deliberate answer that keeps a fix-less drive from being re-read on every
 * list pass. A *missing* row is the one and only "not scanned yet".
 *
 * Runs are separated by `|`, positions within a run by `;`. `v1` — one flat list, the shape that
 * drew a straight line across every hole in the log — is deliberately not decoded: a cached `v1`
 * row reads as "not scanned yet", so each card rebuilds its shape once, from the file it belongs to.
 */
object TrackPreviewCodec {
    const val V = "v2"

    fun encode(runs: TrackRuns): String {
        if (runs.isEmpty()) return V
        return buildString(runs.sumOf { it.size } * 20) {
            append(V)
            for ((i, run) in runs.withIndex()) {
                append('|')
                for ((j, p) in run.withIndex()) {
                    if (j > 0) append(';')
                    append(d(p.lat))
                    append(',')
                    append(d(p.lon))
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
            for (part in run.split(';')) {
                val pair = part.split(',')
                if (pair.size != 2) return null
                val lat = pair[0].toDoubleOrNull() ?: return null
                val lon = pair[1].toDoubleOrNull() ?: return null
                points.add(TrackPoint(lat, lon))
            }
            out.add(points)
        }
        return out
    }

    /** 5 decimals is about a metre: under GPS noise, so the shape is unchanged. */
    private fun d(v: Double) = String.format(Locale.US, "%.5f", v)
}
