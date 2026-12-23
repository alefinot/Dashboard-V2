package com.alefinot.dashboardpp.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudeMetric
import com.alefinot.dashboardpp.ui.theme.HudeMetricUnit
import com.alefinot.dashboardpp.ui.theme.HudePerfValue
import com.alefinot.dashboardpp.ui.theme.HudeSectionTitle
import com.alefinot.dashboardpp.ui.theme.HudeFormLabel
import com.alefinot.dashboardpp.ui.theme.hudCard
import kotlin.math.max
import kotlin.math.min

/**
 * One labelled value in the Live card wall, built from `.perf-card`: that tile's
 * fill (`rgba(18,25,38,.8)`), hairline, 8px corners and 12px padding, with no
 * shadow of its own - the page shadows overlays, not tiles. Inside it, the page's
 * own pairing: a `h4` title in cyan Outfit at 13px/700/0.2px, and the figure in
 * `.perf-value`'s monospace at weight 600.
 *
 * The page has no live-data tile at all (its LIVE numbers stay on the dashboard's
 * own 3.2" screen), so this is the closest thing it does have: a small surface with
 * a cyan title and a monospace figure. The unit takes `label`'s muted 12px.
 */
@Composable
fun StatCell(
    label: String,
    value: String,
    unit: String = "",
    accent: Color = HudColors.Cyan,
    dim: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.hudCard(fill = HudColors.CardInner).padding(12.dp),
    ) {
        Column {
            // The accent drives state, not decoration: a faulted or stale reading
            // tints the title, the way the page puts its status colours on a border
            // and a label rather than on a fill.
            Text(label, color = accent, style = HudeSectionTitle(0.2f / 13f))
            Text(
                value,
                color = if (dim) HudColors.TextDim else HudColors.TextPrimary,
                style = HudePerfValue(),
            )
            if (unit.isNotEmpty()) {
                Text(
                    unit,
                    color = HudColors.TextMuted,
                    style = HudeFormLabel(),
                )
            }
        }
    }
}

/**
 * Sparkline over an indexed series. The caller decides how to decimate (plan
 * §6: cap the polyline near 2000 points), so this stays a pure painter.
 *
 * `domain` pins the vertical scale. Left alone the painter scales to the series, which is
 * what a trip chart wants (a 4 k-sample route has one shape and the screen should show all of
 * it); a five-minute battery trace wants the opposite, because a 12.4-12.7 V window stretched
 * to fill the box reads as a flat line and hides both the sag and the margin. `mark` draws a
 * dashed rule at a figure inside that domain - the limit the number is being judged against.
 */
/** The dashed rule's pattern, built once instead of on every draw. */
private val SparkMarkEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))

@Composable
fun Sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    line: Color = HudColors.Cyan,
    fill: Color? = null,
    strokeWidth: Float = 2f,
    zeroBaseline: Boolean = true,
    domain: ClosedFloatingPointRange<Double>? = null,
    mark: Double? = null,
    markColor: Color = HudColors.Red,
) {
    // The scale scans the whole series; do it once per series, not once per draw.
    val scale = remember(values, domain) { sparkScale(values, domain) }
    Canvas(modifier.fillMaxWidth()) {
        if (values.size < 2) return@Canvas
        val lo = scale.start
        val hi = scale.endInclusive
        val span = if (hi - lo < 1e-6) 1.0 else hi - lo
        val w = size.width
        val h = size.height
        val stepX = w / (values.size - 1)
        fun yFor(v: Double): Float =
            (h - ((v - lo) / span) * h * 0.92f - h * 0.04f).toFloat()

        if (zeroBaseline) {
            drawLine(
                color = HudColors.CyanDim.copy(alpha = 0.35f),
                start = Offset(0f, h - 1f),
                end = Offset(w, h - 1f),
                strokeWidth = 1f,
            )
        }
        // The rule the figure is judged against, dashed so it cannot be mistaken for the
        // trace. Only drawn when it falls inside the painted scale: a limit the series never
        // approaches is not information, and a line clipped to the top edge reads as "at the
        // limit", which is the opposite of the truth.
        if (mark != null && mark in lo..hi) {
            drawLine(
                color = markColor.copy(alpha = 0.45f),
                start = Offset(0f, yFor(mark)),
                end = Offset(w, yFor(mark)),
                strokeWidth = 1f,
                pathEffect = SparkMarkEffect,
            )
        }
        // One pass over the series builds both the trace and its fill, instead of
        // scanning the values twice to build two paths.
        val path = Path()
        val area = if (fill != null) Path().apply { moveTo(0f, h) } else null
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = yFor(v)
            if (i == 0) {
                path.moveTo(x, y)
                area?.lineTo(0f, y)
            } else {
                path.lineTo(x, y)
                area?.lineTo(x, y)
            }
        }
        if (area != null) {
            area.lineTo(w, h)
            area.close()
            drawPath(
                area,
                brush = Brush.verticalGradient(listOf(fill!!.copy(alpha = 0.35f), fill.copy(alpha = 0.02f))),
            )
        }
        drawPath(path, color = line, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

/**
 * The vertical scale a [Sparkline] paints into, as a pure function so the rule that decides it
 * can be tested without a canvas.
 *
 * A pinned [domain] is used exactly as it was given — that is the whole point of passing one.
 * Otherwise the scale is the series' own low and high, with one exception: a series that does not
 * move has no span, and dividing by a unit span parks its line on the bottom edge of the box,
 * where a flat trace is indistinguishable from no trace (a drive at a steady altitude drew an
 * empty-looking ALTITUDE card on the bench, 2026-11-08). Half a unit of air on each side puts
 * that line in the middle, which is what a flat line is supposed to look like.
 */
internal fun sparkScale(
    values: List<Double>,
    domain: ClosedFloatingPointRange<Double>?,
): ClosedFloatingPointRange<Double> {
    domain?.let { return it }
    val lo = values.minOrNull() ?: return 0.0..1.0
    val hi = values.maxOrNull() ?: return 0.0..1.0
    return if (hi - lo < 1e-6) (lo - 0.5)..(hi + 0.5) else lo..hi
}

/**
 * Radial speedometer, drawn the way the ESP's own gauge reads: a 270° sweep with
 * the number in the middle. The arc is vector-drawn, so it stays crisp at any
 * screen size and costs no bitmaps.
 *
 * It says no name. It used to carry a `label` over the figure, and on the Live page - where
 * it is the only thing inside a 96 dp dial in a shelf over a map - `SPEED` was the one word
 * the page had no use for: the dial is the page's speed, and the word took a line of the
 * circle it was drawn inside (maintainer, 2026-11-19). Three lines are left, and they are
 * all facts about the reading: the figure, its [unit], and [note] under it.
 *
 * [note] is the quieter line under [unit] - the Live page puts its measurement source
 * there. It used to be spelled into the unit's own string ("km/h · HALL"), which read as one
 * five-word unit; a source is a fact about the reading, so it gets the line under it.
 */
@Composable
fun HudGauge(
    value: Double,
    fullScale: Double,
    unit: String,
    modifier: Modifier = Modifier,
    accent: Color = HudColors.Cyan,
    note: String? = null,
) {
    val clamped = max(0.0, min(value, fullScale))
    // A new figure arrives once a second, so the gauge glides for exactly that long and at
    // exactly one speed - the same rule as every other live figure on the page
    // (ui/components/HudFlow.kt), and the same gate: off the pager's screen it snaps, and
    // costs no frames. The old ease-out burst (HudMotion.GAUGE_MS) settled in 300 ms and
    // then sat still for 700, which the maintainer's "no steps" complaint reads as a pulse;
    // a needle that travels the whole second in pace with the numbers around it does not.
    // Both animations are value-triggered - with no new sample the gauge holds still.
    val fraction by animateFloatAsState(
        (clamped / fullScale).toFloat().coerceIn(0f, 1f),
        flowSpec(),
        label = "gaugeSweep",
    )
    val shownValue by animateFloatAsState(
        clamped.toFloat(),
        flowSpec(),
        label = "gaugeFigure",
    )
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.09f
            val radius = size.minDimension / 2f - stroke
            val center = Offset(size.width / 2f, size.height / 2f)
            val start = 135f
            val sweep = 270f
            drawArc(
                color = Color(0x2600E5FF),        // rgba(0,229,255,.15) - the unfilled sweep
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                topLeft = Offset(center.x - radius, center.y - radius),
            )
            drawArc(
                color = accent,
                startAngle = start,
                sweepAngle = sweep * fraction,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                topLeft = Offset(center.x - radius, center.y - radius),
            )
            // Tick at the sweep ends, so an empty gauge still reads as a gauge.
            val tick = PathEffect.dashPathEffect(floatArrayOf(stroke * 0.4f, stroke))
            drawArc(
                color = HudColors.TextDim.copy(alpha = 0.5f),
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = 1.5f, cap = StrokeCap.Butt, pathEffect = tick),
                size = androidx.compose.ui.geometry.Size(radius * 1.62f, radius * 1.62f),
                topLeft = Offset(center.x - radius * 0.81f, center.y - radius * 0.81f),
            )
        }
        Column(
            // The three lines sit a little low inside the dial on purpose: [note]'s line then
            // lands on the line that joins the two ends of the sweep, which is where the eye
            // reads the arc as finished (maintainer, 2026-11-19 - "the hall word stays aligned
            // with the ends of the arc"). Centred in the ring, it parked visibly above that line.
            Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 12.dp, top = 18.dp, bottom = 6.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
        ) {
            Text(
                // `.speed-value` - the 44px monospace figure the dashboard itself
                // puts in the middle of its gauge, in the accent colour.
                shownValue.toInt().toString(),
                color = accent,
                style = HudeMetric(),
            )
            Text(unit, color = HudColors.TextMuted, style = HudeMetricUnit())
            if (note != null) {
                Text(note, color = HudColors.TextDim, style = HudeMetricUnit())
            }
        }
    }
}
