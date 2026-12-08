package com.alefinot.dashboardpp.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.alefinot.dashboardpp.trips.TrackRuns
import com.alefinot.dashboardpp.ui.theme.Hud
import com.alefinot.dashboardpp.ui.theme.HudRadius

/**
 * The card-sized shape of a drive: its runs in the HUD's cyan, a green dot at
 * the start and a red one at the end, on the same inset tile the detail page
 * gives its charts. Vector only, on purpose — a real map per row would mean a
 * tile fetcher, a thread and a bitmap cache behind every card in a scrolling
 * list, and it would draw nothing at all with no data connection. The basemap
 * is the detail page's job; this is the "where did it go" answer at a glance.
 *
 * A run is drawn as a line of its own and never joined to the next one, which is the difference
 * between this sketch and the one it replaced: a sealed drive is one *file*, not one continuous
 * [TrackRuns], and a path that walked its whole point list drew a stroke straight across a pause,
 * a link dropout, or a unit that went home in a different vehicle. The card is small, and that
 * line was long — the thumbnail was the most visible place the app told a story about a road this
 * drive never used.
 */
@Composable
fun RouteSketch(runs: TrackRuns, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(HudRadius.CardShape)
            .background(Hud.cardInner)
            .border(1.dp, Hud.cardHairline, HudRadius.CardShape),
    ) {
        // Read in the composable body: the Canvas draw scope is not a composable context.
        val accentInk = Hud.accent
        val startInk = Hud.success
        val endInk = Hud.danger
        Canvas(Modifier.fillMaxSize()) {
            if (runs.sumOf { it.size } < 2) return@Canvas
            // 7 dp keeps a dot's radius plus its edge inside the tile.
            val projected = TrackFit.projectRuns(runs, size.width, size.height, inset = 7.dp.toPx())
            if (projected.isEmpty()) return@Canvas

            val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            for (run in projected) {
                if (run.size < 2) continue
                val path = Path()
                run.forEachIndexed { i, p ->
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, color = accentInk, style = stroke)
            }
            // The drive's own start and end, not a run's: the first position that exists and the
            // last one, wherever the log happened to stop.
            val first = projected.firstOrNull { it.isNotEmpty() }?.first()
            val last = projected.lastOrNull { it.isNotEmpty() }?.last()
            if (first != null && last != null) {
                val dot = 2.6.dp.toPx()
                drawCircle(startInk, radius = dot, center = first)
                drawCircle(endInk, radius = dot, center = last)
            }
        }
    }
}
