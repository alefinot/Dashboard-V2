package com.alefinot.dashboardpp.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.alefinot.dashboardpp.ui.screens.settings.normalizeHex
import com.alefinot.dashboardpp.ui.screens.settings.parseHex
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudeParamName
import com.alefinot.dashboardpp.ui.theme.hudGlass
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The app's colour picker: one modal, every `COLOR` row's way to a real colour.
 *
 * The row it serves ([com.alefinot.dashboardpp.ui.screens.settings.ColorControl]) used to
 * offer a typed hex and four preset chips — enough for an owner who knows `#ff8800`, thin
 * air for one who wants to *see* the colour. This is the picker those rows now open: a
 * saturation/value field over the whole of the current hue, a hue strip beneath it, the
 * live hex beside a preview swatch, and the house's two buttons at the foot. It is drawn
 * in the app's own modal vocabulary ([HudOverlayScrim] + [HudEnter] + `hudGlass`), the
 * same pieces the confirm dialog and the element sheet are built from, so it arrives and
 * feels like everything else on the page.
 *
 * Two rules carry over from the settings page it belongs to. **The commit is one path:**
 * the picker never writes a row itself — [onCommit] receives the normalised `#rrggbb` and
 * the caller's [com.alefinot.dashboardpp.ui.screens.settings.ConfigStore] debounces it
 * like every other edit, so a drag cannot spam the link. And **the hex keeps working:**
 * the typed figure stays editable in place (the page's rule that a value is a bare
 * figure, not a display), and a hex the unit stored — or an owner typed before the picker
 * existed — seeds the fields exactly.
 *
 * It is a window-level `Dialog` rather than an overlay in the row's composition because
 * the rows live inside the settings list's scroll: an overlay composed in a row is
 * clipped by the row and scrolls away with it. The dialog window is not, and the scrim
 * it draws is the page's own [HudColors.Scrim], so nothing about the look changes — only
 * the window it is painted in.
 */
@Composable
fun HudColorPicker(
    title: String,
    initialHex: String,
    onDismiss: () -> Unit,
    onCommit: (String) -> Unit,
) {
    // The seed: the stored hex when it parses, otherwise white — the picker always opens
    // on a colour it can show, never on a half-typed string it cannot.
    val seed = parseHex(initialHex) ?: Color.White
    val seedHsv = remember(seed) { rgbToHsv(seed.red, seed.green, seed.blue) }
    var hue by remember(seed) { mutableFloatStateOf(seedHsv[0]) }
    var sat by remember(seed) { mutableFloatStateOf(seedHsv[1]) }
    var bri by remember(seed) { mutableFloatStateOf(seedHsv[2]) }
    var hexText by remember(seed) { mutableStateOf(hsvToHex(seedHsv[0], seedHsv[1], seedHsv[2])) }

    // One place the live colour is spelled, so the swatch, the hex field and the commit
    // can never disagree about what the fields currently mean.
    val liveHex = hsvToHex(hue, sat, bri)
    val liveColor = parseHex(liveHex) ?: Color.White

    // A drag writes the hex field as it moves (the position sliders' rule: the number
    // under the finger is the number the finger is setting); a typed hex re-seeds the
    // fields on `Done`, and a half-typed one leaves them alone and re-spells the field.
    fun fieldsFromTyped() {
        val parsed = parseHex(hexText)
        if (parsed != null) {
            val hsv = rgbToHsv(parsed.red, parsed.green, parsed.blue)
            hue = hsv[0]; sat = hsv[1]; bri = hsv[2]
            hexText = hsvToHex(hsv[0], hsv[1], hsv[2])
        } else {
            hexText = liveHex
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        HudOverlayScrim {
            HudEnter(
                modifier = Modifier.fillMaxWidth().widthIn(max = 380.dp).padding(horizontal = 20.dp),
            ) {
                Column(Modifier.hudGlass().padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            title,
                            style = HudeParamName(),
                            color = HudColors.Cyan,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier.size(44.dp).hudPressable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Image(
                                HudIcons.Close,
                                contentDescription = "close the colour picker",
                                colorFilter = ColorFilter.tint(HudColors.TextDim),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    // The saturation/value field: the whole hue underneath, whitened to the
                    // left (saturation) and darkened to the bottom (value).
                    SVField(
                        hue = hue,
                        sat = sat,
                        bri = bri,
                        onChange = { s, v ->
                            sat = s; bri = v
                            hexText = hsvToHex(hue, s, v)
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    HueStrip(
                        hue = hue,
                        onChange = { h ->
                            hue = h
                            hexText = hsvToHex(h, sat, bri)
                        },
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(26.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(liveColor)
                                .border(1.dp, HudColors.Hairline, RoundedCornerShape(4.dp)),
                        )
                        HudInput(
                            value = hexText,
                            onValueChange = { raw ->
                                hexText = raw.filter { it.isDigit() || "abcdefABCDEF#".contains(it) }
                            },
                            modifier = Modifier.weight(1f).padding(start = 10.dp),
                            style = HudInputStyle.BARE,
                            textAlign = TextAlign.Center,
                            onDone = { fieldsFromTyped() },
                            onBlur = { fieldsFromTyped() },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(Modifier.weight(1f)) {
                            HudButton("DONE", style = HudButtonStyle.PRIMARY, glyph = HudIcons.Check) {
                                fieldsFromTyped()
                                onCommit(if (parseHex(hexText) != null) normalizeHex(hexText) else liveHex)
                                onDismiss()
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            HudButton(
                                "CANCEL",
                                style = HudButtonStyle.SECONDARY,
                                glyph = HudIcons.Close,
                                onClick = onDismiss,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The saturation/value field. [onChange] receives saturation and value, each 0..1, with
 * value flipped the way the field draws it: the top edge is full brightness, the bottom
 * edge black. A tap jumps, a drag follows — one gesture detector for both, because
 * `awaitEachGesture` starts on the first down exactly like a drag does.
 */
@Composable
private fun SVField(
    hue: Float,
    sat: Float,
    bri: Float,
    onChange: (Float, Float) -> Unit,
) {
    val current by rememberUpdatedState(onChange)
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.6f)
            .clip(RoundedCornerShape(8.dp))
            .tapOrDragField { pos, size ->
                val s = (pos.x / size.width).coerceIn(0f, 1f)
                val v = (1f - pos.y / size.height).coerceIn(0f, 1f)
                current(s, v)
            },
    ) {
        val hueColor = Color.hsv(hue, 1f, 1f)
        drawRect(hueColor)
        // Saturation runs left to right: white at the left edge (s = 0), pure hue at the
        // right (s = 1) — a white wash over the hue does exactly that.
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
        // Value runs top to bottom: full brightness at the top, black at the bottom.
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        // The thumb: a white ring with a dark outer ring, the picker's universal mark.
        val cx = sat * size.width
        val cy = (1f - bri) * size.height
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = 11.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(cx, cy), style = Stroke(2.dp.toPx()))
    }
}

/** The hue strip: every hue at full saturation and brightness, red wrapping to red. */
@Composable
private fun HueStrip(
    hue: Float,
    onChange: (Float) -> Unit,
) {
    val current by rememberUpdatedState(onChange)
    val stops = remember { List(7) { i -> Color.hsv((i * 60f) % 360f, 1f, 1f) } }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .tapOrDragField { pos, size ->
                current((360f * (pos.x / size.width)).coerceIn(0f, 359.99f))
            },
    ) {
        drawRect(Brush.horizontalGradient(stops))
        val cx = (hue / 360f) * size.width
        drawCircle(Color.Black.copy(alpha = 0.55f), radius = 11.dp.toPx(), center = Offset(cx, size.height / 2f), style = Stroke(1.5.dp.toPx()))
        drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(cx, size.height / 2f), style = Stroke(2.dp.toPx()))
    }
}

/**
 * Tap-or-drag on a field: the first down commits immediately (a tap jumps the thumb),
 * and every move afterwards follows the finger. One detector for both because a tap and
 * a drag are the same gesture to a thumb that wants the colour under it. The callback
 * receives the field's pixel size so each field can normalise its own way.
 */
private fun Modifier.tapOrDragField(onPoint: (Offset, IntSize) -> Unit): Modifier =
    this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            onPoint(down.position, size)
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.pressed } ?: break
                if (change.position == change.previousPosition) continue
                change.consume()
                onPoint(change.position, size)
            }
        }
    }

// ---------------------------------------------------------------------------
// The colour maths, kept away from Compose so a JVM test can hold it (the
// LayoutSimGeometry rule: pure numbers live where the tests can reach them).
// ---------------------------------------------------------------------------

/** RGB (each 0..1) to `[hue 0..360, saturation 0..1, value 0..1]`, the picker's fields. */
internal fun rgbToHsv(r: Float, g: Float, b: Float): FloatArray {
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    val h = when {
        d == 0f -> 0f
        max == r -> 60f * (((g - b) / d) % 6f)
        max == g -> 60f * (((b - r) / d) + 2f)
        else -> 60f * (((r - g) / d) + 4f)
    }
    val s = if (max == 0f) 0f else d / max
    return floatArrayOf(h, s, max)
}

/** The picker's fields back to `#rrggbb`, the form the unit stores. */
internal fun hsvToHex(h: Float, s: Float, v: Float): String {
    val hh = ((h % 360f) + 360f) % 360f
    val c = v * s
    val x = c * (1f - abs((hh / 60f) % 2f - 1f))
    val m = v - c
    val (r1, g1, b1) = when {
        hh < 60f -> Triple(c, x, 0f)
        hh < 120f -> Triple(x, c, 0f)
        hh < 180f -> Triple(0f, c, x)
        hh < 240f -> Triple(0f, x, c)
        hh < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return "#%02x%02x%02x".format(
        ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
        ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
        ((b1 + m) * 255f).roundToInt().coerceIn(0, 255),
    )
}