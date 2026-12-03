package com.alefinot.dashboardpp.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.alefinot.dashboardpp.ui.components.HudToggle
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudeCfgNote
import com.alefinot.dashboardpp.ui.screens.settings.ConfigStore.SettingsState

/**
 * The UI Layout group drawn as the screen it configures — the drag half of the
 * List ⟷ Visual pair.
 *
 * The list asks "is it shown, where is it, how many digits" in words; this
 * draws the same rows as boxes on a scaled picture of the panel so moving the
 * clock is dragging the clock, and hiding the odometer is tapping it. Nothing
 * here is a second source of truth: the elements, their rows and their windows
 * all come from [LayoutElements] as they do for the list, every committed
 * number goes through the same debounced [ConfigStore] (one `config.set` per
 * released gesture — never one per drag frame), and tapping a box opens the
 * very same [LayoutElementSheet] the list row opens. The math converting
 * finger to offset and back lives in [LayoutSimGeometry], tested without a
 * device.
 *
 * The boxes are **schematic handles** (see the note on
 * [LayoutSimGeometry.footprint]): a labeled rounded rectangle sized to read
 * like the dashboard and stay finger-sized, not a measurement of the drawn
 * text. Where an element has real `_WIDTH`/`_HEIGHT` rows (the weather widget,
 * the side bars) those rows size the box, so it resizes the moment the number
 * changes. The physical screen stays the authority on the actual pixels.
 */
@Composable
fun LayoutCanvas(
    elements: List<LayoutElement>,
    state: SettingsState,
    store: ConfigStore,
    enabled: Boolean,
    onOpen: (LayoutElement) -> Unit,
) {
    val (screenW, screenH) = LayoutElements.screenSize(state)
    val center = elements.firstOrNull { it.id == LayoutElements.CENTER_ID }
    val centerItem = center?.items?.firstOrNull { it.kind == ValueKind.XY }
    val centerX = centerItem?.let { number(state, it.key) } ?: (screenW / 2.0)
    val centerY = centerItem?.let { number(state, it.keyY ?: return@let 0.0) } ?: (screenH / 2.0)

    // Live drag deltas in canvas dp, per element id — preview only. Nothing
    // touches the store until the finger lifts, so a whole sweep of the screen
    // costs one write, exactly like the sheet's slider.
    val drags = remember { mutableStateMapOf<String, Offset>() }
    // A drag of the centre itself moves the whole cluster, because every other
    // element's absolute position is `center + offset` by definition.
    var centerDrag by remember { mutableStateOf(Offset.Zero) }

    val positioned = elements.filter { it.items.any { i -> i.kind == ValueKind.XY } }
    val unpositioned = elements.filterNot { it in positioned }

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            // The panel keeps the unit's aspect: whatever width the column
            // gives it, the height is that width × (screenH / screenW).
            .aspectRatio((screenW / screenH).toFloat()),
    ) {
        val scale = LayoutSimGeometry.scale(maxWidth.value.toDouble(), screenW)
        // A faint frame so the eye reads the panel's edges as the screen's
        // edges — the one rule a drag must respect, drawn rather than typed.
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .background(Color(0x0AFFFFFF), RoundedCornerShape(6.dp))
                .border(1.dp, HudColors.TextDim.copy(alpha = 0.35f), RoundedCornerShape(6.dp)),
        )

        // Relative elements first, then the centre handle on top: the knob has
        // to stay grabbable even when some element's box lands on it.
        for (element in positioned.filterNot { it.id == LayoutElements.CENTER_ID }) {
            CanvasElementBox(
                element = element,
                state = state,
                store = store,
                enabled = enabled,
                scale = scale,
                centerX = centerX,
                centerY = centerY,
                centerDrag = centerDrag,
                dragDelta = drags[element.id] ?: Offset.Zero,
                onDrag = { delta -> drags[element.id] = delta },
                onCommit = {
                    val delta = drags.remove(element.id) ?: Offset.Zero
                    commitDrag(element, state, store, scale, centerX, centerY, delta)
                },
                onOpen = { onOpen(element) },
            )
        }
        center?.let {
            CanvasElementBox(
                element = it,
                state = state,
                store = store,
                enabled = enabled,
                scale = scale,
                centerX = centerX,
                centerY = centerY,
                centerDrag = Offset.Zero,
                dragDelta = centerDrag,
                onDrag = { delta -> centerDrag = delta },
                onCommit = {
                    val delta = centerDrag
                    centerDrag = Offset.Zero
                    commitDrag(it, state, store, scale, centerX, centerY, delta)
                },
                onOpen = { onOpen(it) },
            )
        }
    }

    // Elements the schema gives no position row (Ghost Digits today) have no
    // place on the panel to draw — but hiding one is still one tap. They line
    // up as show/hide chips under the canvas instead of vanishing off it.
    val chipElements = unpositioned.filter { LayoutElements.toggleOf(it) != null }
    if (chipElements.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (element in chipElements) {
                val toggle = LayoutElements.toggleOf(element) ?: continue
                val on = LayoutElements.truthy(state.rows[toggle.key]?.value)
                HudToggle(
                    on = on,
                    label = "Show ${element.label}",
                    onToggle = { store.edit(toggle, it, null) },
                )
            }
        }
    }
}

/**
 * One element's box on the panel: its label inside a rounded rectangle at
 * `center + offset`, dimmed and dashed while the unit has it switched off,
 * dragged with the finger and committed on release.
 */
@Composable
private fun CanvasElementBox(
    element: LayoutElement,
    state: SettingsState,
    store: ConfigStore,
    enabled: Boolean,
    scale: Double,
    centerX: Double,
    centerY: Double,
    centerDrag: Offset,
    dragDelta: Offset,
    onDrag: (Offset) -> Unit,
    onCommit: () -> Unit,
    onOpen: () -> Unit,
) {
    val xy = element.items.firstOrNull { it.kind == ValueKind.XY } ?: return
    val offset = offsetOf(state, xy)
    // The centre and both side bars are absolute screen points on the unit
    // (`src/ui.cpp`); everything else hangs off the centre at `center + offset`.
    val isAbsolute = LayoutElements.isAbsolute(element.id)
    val isCenter = element.id == LayoutElements.CENTER_ID
    val absoluteX = if (isAbsolute) offset.first else LayoutSimGeometry.absolute(centerX, offset.first)
    val absoluteY = if (isAbsolute) offset.second else LayoutSimGeometry.absolute(centerY, offset.second)

    // Live preview: the pre-drag anchor plus the finger's delta — plus the
    // centre's own delta *only* for a relative element, since an absolute box
    // does not move when the centre moves. Raw, not clamped: the commit clamps,
    // and watching the box ride the finger exactly is the point.
    val followCenterX = if (isAbsolute) 0f else centerDrag.x
    val followCenterY = if (isAbsolute) 0f else centerDrag.y
    val previewX = absoluteX + (followCenterX + dragDelta.x) / scale
    val previewY = absoluteY + (followCenterY + dragDelta.y) / scale

    val (footW, footH) = LayoutSimGeometry.footprint(element.id)
    // An element with real size rows (weather, the bars) is drawn at them;
    // the table value is the fallback. A floor of finger-size dp keeps even a
    // 12 px sidebar grabbable — the handle is a handle, the unit draws the
    // truth.
    val widthPx = number(state, element.items.firstOrNull { it.key.endsWith("_WIDTH") }?.key)
        ?: footW
    val heightPx = number(state, element.items.firstOrNull { it.key.endsWith("_HEIGHT") }?.key)
        ?: footH
    val widthDp = (widthPx * scale).dp.coerceAtLeast(28.dp)
    val heightDp = (heightPx * scale).dp.coerceAtLeast(22.dp)
    // Where the anchor sits on *this* box, in device px. The firmware names a
    // corner/edge, not a centre (see [LayoutSimGeometry.anchor]): the bars and
    // BLE badge start at the anchor (left), the odometer hangs up off it
    // (bottom), the centre knob and weather card straddle it (centre), and the
    // rest rest their top on it. Draw the handle the same way or the whole
    // dashboard reads shifted by half a box against the real screen.
    val (anchorX, anchorY) = LayoutSimGeometry.anchor(element.id)
    // The DS-digit clock/date rows paint their box top above the anchor line by
    // the font's ascender clear-gap (see [LayoutSimGeometry.clearOffsetY]); the
    // rest sit at 0. The handle has to hang the same way or those two read ~20 px
    // low against the unit even though their X is exact.
    val clearY = LayoutSimGeometry.clearOffsetY(element.id)

    val hidden = LayoutElements.hiddenNow(element, state) == true
    val shape = RoundedCornerShape(4.dp)
    // Off reads as a ghosted outline: same box, dimmer line, no fill glow.
    val lineColor = if (hidden) HudColors.TextDim.copy(alpha = 0.4f) else HudColors.Cyan.copy(alpha = 0.8f)

    // The anchor in canvas *dp*: `previewX`/`previewY` are device px and `scale`
    // is canvas dp per device px, so the product is dp. The box's own corner is
    // then nudged off the anchor by whatever fraction of itself the firmware's
    // anchor names — half the width when centred, none when left, the full
    // height when the element hangs up off the anchor.
    val leftDp = (previewX * scale).dp -
        (if (anchorX == LayoutSimGeometry.AnchorX.LEFT) 0.dp else widthDp / 2)
    val topDp = (previewY * scale).dp - when (anchorY) {
        LayoutSimGeometry.AnchorY.TOP -> 0.dp
        LayoutSimGeometry.AnchorY.CENTER -> heightDp / 2
        LayoutSimGeometry.AnchorY.BOTTOM -> heightDp
    } + (clearY * scale).dp

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(widthDp, heightDp)
            .offset { IntOffset(leftDp.roundToPx(), topDp.roundToPx()) }
            .background(
                if (hidden) Color(0x08FFFFFF) else HudColors.Cyan.copy(alpha = 0.08f),
                shape,
            )
            .border(1.dp, lineColor, shape)
            .pointerInput(element.id, enabled) {
                detectTapGestures { onOpen() }
            }
            .pointerInput(element.id, enabled) {
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = { total = Offset.Zero; onDrag(total) },
                    onDrag = { change, amount ->
                        change.consume()
                        total += amount
                        onDrag(total)
                    },
                    onDragEnd = onCommit,
                    onDragCancel = onCommit, // a cancelled drag lands where the finger died, like the slider's release
                )
            },
    ) {
        // The centre's name does not fit its knob, and does not need to: the
        // crosshair says "everything hangs off me", and the list below the
        // canvas still spells the element out in words.
        Text(
            if (isCenter) "+" else element.label,
            style = HudeCfgNote(),
            color = if (hidden) HudColors.TextDim.copy(alpha = 0.5f) else HudColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// The small pure helpers the canvas reads through
// ---------------------------------------------------------------------------

private fun number(state: SettingsState, key: String?): Double? =
    key?.let { (state.rows[it]?.value as? Number)?.toDouble() }

/** The element's committed offset (or absolute position, for the centre). */
private fun offsetOf(state: SettingsState, xy: SchemaItem): Pair<Double, Double> = Pair(
    (state.rows[xy.key]?.value as? Number)?.toDouble() ?: 0.0,
    (state.rows[xy.key]?.yValue as? Number)?.toDouble() ?: 0.0,
)

/**
 * Turn a released drag into one committed row: the finger's canvas delta
 * becomes a device-px move of the anchor, [LayoutSimGeometry.commit] makes it
 * a whole pixel inside the axis window, and [ConfigStore.edit] writes the
 * `xy` pair once through its debounce. An absolute element (the centre, the
 * two side bars) commits its screen point; everything else commits the offset
 * against the centre — the two rules of [LayoutSimGeometry], not two copies.
 */
private fun commitDrag(
    element: LayoutElement,
    state: SettingsState,
    store: ConfigStore,
    scale: Double,
    centerX: Double,
    centerY: Double,
    delta: Offset,
) {
    val xy = element.items.firstOrNull { it.kind == ValueKind.XY } ?: return
    val (x, y) = offsetOf(state, xy)
    val isAbsolute = LayoutElements.isAbsolute(element.id)
    val absoluteX = if (isAbsolute) {
        x + delta.x / scale
    } else {
        LayoutSimGeometry.absolute(centerX, x) + delta.x / scale
    }
    val absoluteY = if (isAbsolute) {
        y + delta.y / scale
    } else {
        LayoutSimGeometry.absolute(centerY, y) + delta.y / scale
    }
    val xWindow = LayoutElements.axisWindow(element.id, xy, state, xAxis = true)
    val yWindow = LayoutElements.axisWindow(element.id, xy, state, xAxis = false)
    // An absolute element's window is already `0..span` (see [axisWindow]), so
    // commitCenter's "commit the point as-is" is exactly right for the bars too.
    val committed = if (isAbsolute) {
        LayoutSimGeometry.commitCenter(absoluteX, absoluteY, xWindow, yWindow)
    } else {
        LayoutSimGeometry.commitOffset(absoluteX, absoluteY, centerX, centerY, xWindow, yWindow)
    }
    // Same call the sheet's sliders make — the row clamps, debounces and
    // reports exactly the way every other number on the page does.
    if (committed.first != x || committed.second != y) {
        store.edit(xy, committed.first, committed.second)
    }
}
