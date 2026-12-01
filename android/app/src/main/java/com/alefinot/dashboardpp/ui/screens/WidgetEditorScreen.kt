package com.alefinot.dashboardpp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import com.alefinot.dashboardpp.ui.components.HudButton
import com.alefinot.dashboardpp.ui.components.HudButtonStyle
import com.alefinot.dashboardpp.ui.components.HudConfirmDialog
import com.alefinot.dashboardpp.ui.components.HudEnter
import com.alefinot.dashboardpp.ui.components.HudIcons
import com.alefinot.dashboardpp.ui.components.HudInput
import com.alefinot.dashboardpp.ui.components.HudInputStyle
import com.alefinot.dashboardpp.ui.components.HudOverlayScrim
import com.alefinot.dashboardpp.ui.components.HudSelectMenu
import com.alefinot.dashboardpp.ui.components.HudSlider
import com.alefinot.dashboardpp.ui.components.HudStepButton
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudeCfgNote
import com.alefinot.dashboardpp.ui.theme.HudeFormLabel
import com.alefinot.dashboardpp.ui.theme.HudeHeading
import com.alefinot.dashboardpp.ui.theme.hudGlass
import com.alefinot.dashboardpp.widget.LayoutDoc
import com.alefinot.dashboardpp.widget.LayoutEdit
import com.alefinot.dashboardpp.widget.LayoutJson
import com.alefinot.dashboardpp.widget.Widget
import com.alefinot.dashboardpp.widget.WidgetItem
import com.alefinot.dashboardpp.widget.WidgetLayoutState
import com.alefinot.dashboardpp.widget.WidgetLayoutStore
import com.alefinot.dashboardpp.widget.placeItems

/**
 * The widget-layout canvas editor (Phase 5 of the widget-mode plan).
 *
 * A full-screen overlay, opened from the Widget Layout card, drawing the unit's
 * 480×320 panel as a scaled canvas: drag the cards, grow them from the SE handle,
 * pick elements from the palette onto a grid. Nothing here ships half-formed to
 * the unit: [LayoutEdit] refuses edits the firmware's sanitizer would punish (an
 * overlap, an off-screen corner, a duplicated element), and SAVE goes through
 * [WidgetLayoutStore.save], which adopts the unit's echo of the *accepted*
 * document — the echo, never the request, is what the draft becomes.
 *
 * The preview is a layout preview, not a second dashboard: cards show their real
 * bg/border/radius/title and each element its real cell, labelled — the element
 * renderers live on the unit. An element whose last live footprint from the unit
 * (`natural`) is bigger than its cell is drawn amber: the panel will clip it.
 *
 * This is the pattern the app already owns for full-screen surfaces: state in
 * `AppShell`, a [HudOverlayScrim] here, a paired [BackHandler] so the system bar
 * asks before throwing away an unsaved draft.
 */
@Composable
fun WidgetEditorScreen(
    store: WidgetLayoutStore,
    onClose: () -> Unit,
) {
    val state by store.state.collectAsStateWithLifecycle()

    // The draft is what the canvas shows; `base` is the document it started from
    // (the unit's, after the last successful fetch or save). Dirty is a plain
    // data-class compare — the store's SAVE adoption replaces both with the echo,
    // so "unsaved" always means "differs from what the unit acknowledged".
    var draft by remember { mutableStateOf<LayoutDoc?>(null) }
    var base by remember { mutableStateOf<LayoutDoc?>(null) }
    var selected by remember { mutableStateOf(-1) }
    var hint by remember { mutableStateOf<String?>(null) }
    var hintBad by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf(-1) }

    val scope = rememberCoroutineScope()
    val st = state

    // Seed once from the unit. A link that failed after a known layout still gets
    // that last layout on the canvas — the owner can edit, and SAVE will fail loudly.
    LaunchedEffect(st) {
        if (draft != null) return@LaunchedEffect
        when (st) {
            is WidgetLayoutState.Loaded -> {
                draft = st.doc
                base = st.doc
            }
            is WidgetLayoutState.Unavailable -> st.last?.let {
                draft = it
                base = it
                hint = "Showing the last layout fetched from the unit; the link is down."
                hintBad = true
            }
            else -> Unit
        }
    }

    // Two BackHandlers, the vehicle editor's order: while a dialog is up the system
    // bar closes the dialog; otherwise it either asks about the unsaved draft or closes.
    BackHandler(enabled = confirmLeave || pendingDelete >= 0) {
        confirmLeave = false
        pendingDelete = -1
    }
    BackHandler(enabled = true) {
        if (draft != null && draft != base) confirmLeave = true else onClose()
    }

    HudOverlayScrim {
        HudEnter(
            Modifier.fillMaxWidth().widthIn(max = 640.dp)
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            durationMs = 220,
            riseDp = 8,
            scaleFrom = 0.98f,
        ) {
            Column(Modifier.hudGlass(fill = HudColors.Bg, elevation = 16.dp, highlight = 0f)) {
                // ---- header: what this screen is, and the two ways out ----
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("WIDGET LAYOUT", style = HudeHeading(), modifier = Modifier.weight(1f))
                    val dirty = draft != null && draft != base
                    HudButton("SAVE", style = HudButtonStyle.PRIMARY, glyph = HudIcons.Check, enabled = dirty) {
                        val d = draft ?: return@HudButton
                        scope.launch {
                            // store.save() returns the unit's *echo* of what it accepted, or
                            // null when the link failed — a null echo is not a save, and the
                            // draft says so rather than pretending.
                            val echo = store.save(d)
                            if (echo != null) {
                                draft = echo
                                base = echo
                                hint = "Saved. The unit is drawing the accepted layout."
                                hintBad = false
                            } else {
                                hint = "The unit did not answer — nothing was changed."
                                hintBad = true
                            }
                        }
                    }
                    HudButton("CLOSE", style = HudButtonStyle.SECONDARY, glyph = HudIcons.Close) {
                        if (dirty) confirmLeave = true else onClose()
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(HudColors.Hairline))

                Column(
                    Modifier.weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // ---- link status: whose layout is on the canvas ----
                    LinkStatus(st, onRetry = { scope.launch { store.sync() } })

                    hint?.let {
                        Text(
                            it,
                            style = HudeCfgNote(),
                            color = if (hintBad) HudColors.Amber else HudColors.TextMuted,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    val d = draft
                    if (d == null) {
                        // Unavailable seeded nothing (never had a layout) and the
                        // first fetch is still out — say so where the canvas goes.
                        if (st is WidgetLayoutState.Unavailable) {
                            Text(
                                "This unit has no layout in hand yet. " +
                                    if (st.error.isNotBlank()) "Link says: ${st.error}." else "Retry when the link is ready.",
                                style = HudeCfgNote(),
                                color = HudColors.Amber,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            )
                        }
                    } else {
                        // ---- the canvas ----
                        LayoutPreview(
                            doc = d,
                            selected = selected,
                            onSelect = { selected = it },
                            onMove = { i, x, y -> draft = LayoutEdit.move(d, i, x.roundToInt(), y.roundToInt()) },
                            onResize = { i, r, b -> draft = LayoutEdit.resize(d, i, r.roundToInt(), b.roundToInt()) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        PreviewCaption(d, selected)

                        // ---- widgets: one chip per card, and the two ways to add ----
                        WidgetChipRow(
                            doc = d,
                            selected = selected,
                            onSelect = { selected = it },
                            onAddPanel = {
                                val added = LayoutEdit.addPanel(d)
                                if (added != null) {
                                    draft = added
                                    selected = added.widgets.lastIndex
                                    hint = null
                                } else {
                                    hint = "No room for another panel — every free spot is taken."
                                    hintBad = true
                                }
                            },
                            onAddWeather = {
                                val added = LayoutEdit.addWeather(d)
                                if (added != null) {
                                    draft = added
                                    selected = added.widgets.lastIndex
                                    hint = null
                                } else {
                                    hint = if (d.widgets.any { it.isWeather }) {
                                        "The weather widget is the one card that may appear only once."
                                    } else {
                                        "No room for the weather strip on this screen."
                                    }
                                    hintBad = true
                                }
                            },
                        )

                        // ---- the selected widget: style, grid, elements ----
                        val w = d.widgets.getOrNull(selected)
                        if (w == null && selected >= 0) {
                            selected = -1
                        } else if (w != null) {
                            WidgetDetail(
                                doc = d,
                                index = selected,
                                widget = w,
                                onChange = { draft = it },
                                onHint = { msg ->
                                    hint = msg
                                    hintBad = msg != null
                                },
                                onDelete = { pendingDelete = selected },
                            )
                        }
                    }
                }
            }
        }

        if (confirmLeave) {
            HudConfirmDialog(
                message = "Leave without saving? The unit still has the last saved layout.",
                onConfirm = { confirmLeave = false; onClose() },
                onDismiss = { confirmLeave = false },
                confirmLabel = "LEAVE",
                cancelLabel = "KEEP EDITING",
                confirmStyle = HudButtonStyle.DANGER,
                confirmGlyph = HudIcons.Close,
                cancelGlyph = HudIcons.Check,
            )
        }
        if (pendingDelete >= 0) {
            HudConfirmDialog(
                message = "Remove this widget? Its elements go back to hidden.",
                onConfirm = {
                    draft?.let { draft = LayoutEdit.remove(it, pendingDelete) }
                    selected = -1
                    pendingDelete = -1
                },
                onDismiss = { pendingDelete = -1 },
                confirmLabel = "DELETE",
                confirmStyle = HudButtonStyle.DANGER,
                confirmGlyph = HudIcons.Bin,
            )
        }
    }
}

/** One line: what the unit reported, or why this canvas is working blind. */
@Composable
private fun LinkStatus(state: WidgetLayoutState, onRetry: () -> Unit) {
    val (text, color) = when (state) {
        is WidgetLayoutState.Loaded ->
            "Live from the unit." to (if (state.stored) HudColors.Green else HudColors.TextMuted)
        WidgetLayoutState.Loading -> "Fetching the unit's layout…" to HudColors.TextMuted
        WidgetLayoutState.Unsynced -> "Not fetched yet." to HudColors.TextMuted
        is WidgetLayoutState.Unavailable ->
            "Link: ${state.error}" to HudColors.Amber
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, style = HudeFormLabel(), color = color, modifier = Modifier.weight(1f))
        if (state is WidgetLayoutState.Unavailable || state is WidgetLayoutState.Unsynced) {
            HudButton("RETRY", style = HudButtonStyle.SECONDARY, glyph = HudIcons.Reset) { onRetry() }
        }
    }
}

/** A short technical line under the canvas: geometry of the selection, hidden elements. */
@Composable
private fun PreviewCaption(doc: LayoutDoc, selected: Int) {
    val w = doc.widgets.getOrNull(selected)
    val caption = if (w == null) {
        "${doc.widgets.size}/8 widgets · drag a card to move, the SE handle to resize"
    } else {
        val p = placeItems(w)
        val hidden = (p.unplaced).map { LayoutEdit.elementLabel(it.id) }
        buildString {
            append(w.title.ifEmpty { if (w.isWeather) "WEATHER" else "PANEL" })
            append(" · ${w.x},${w.y} ${w.w}×${w.h}")
            if (!w.isWeather) {
                append(if (p.usable) " · cell ${p.cellW}×${p.cellH}" else " · cells too small — the panel draws this card empty")
                if (hidden.isNotEmpty()) append(" · hidden: ${hidden.joinToString()}")
            }
        }
    }
    Text(
        caption,
        style = HudeCfgNote(),
        color = HudColors.TextDim,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * The scaled 480×320 canvas.
 *
 * Drag semantics mirror the firmware's rules through [LayoutEdit]: a move that
 * would overlap is refused, so the card simply stops moving — it never jumps and
 * never disappears. The SE handle is a finger-sized square at the selected card's
 * bottom-right; everything else on a card drags the card.
 */
@Composable
private fun LayoutPreview(
    doc: LayoutDoc,
    selected: Int,
    onSelect: (Int) -> Unit,
    onMove: (Int, Float, Float) -> Unit,
    onResize: (Int, Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val docNow = rememberUpdatedState(doc)
    val selectedNow = rememberUpdatedState(selected)
    val panelInk = Color(0xFF05070B)
    // The density the pointer reach is measured in, and one Paint for the whole
    // canvas layer — the draw loop mutates its color/style/size and resets the
    // alignment, so no allocation lands per frame.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val paint = remember {
        android.graphics.Paint().apply { isAntiAlias = true }
    }

    BoxWithConstraints(modifier.aspectRatio(1.5f)) {
        // Canvas px per panel px. 480 panel px fill the available width; the
        // aspect ratio guarantees the 320 fits the same way.
        val scale = constraints.maxWidth / 480f
        // Grow-handle reach, measured in panel px so the hit test matches the drawn square.
        val handlePanel = with(density) { 18.dp.toPx() } / scale

        Canvas(
            Modifier.fillMaxWidth().aspectRatio(1.5f)
                .background(panelInk)
                .pointerInput(scale) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val x0 = down.position.x / scale
                        val y0 = down.position.y / scale
                        val d = docNow.value
                        val hit = d.widgets.indexOfLast { it.touches(x0, y0) }
                        if (hit < 0) {
                            onSelect(-1)
                            return@awaitEachGesture
                        }
                        onSelect(hit)
                        val w0 = d.widgets[hit]
                        val resizing = kotlin.math.abs(x0 - (w0.x + w0.w)) <= handlePanel &&
                            kotlin.math.abs(y0 - (w0.y + w0.h)) <= handlePanel
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val dx = (change.position.x - down.position.x) / scale
                            val dy = (change.position.y - down.position.y) / scale
                            if (resizing) {
                                onResize(hit, w0.x + w0.w + dx, w0.y + w0.h + dy)
                            } else {
                                onMove(hit, w0.x + dx, w0.y + dy)
                            }
                            change.consume()
                        }
                    }
                },
        ) {
            val s = scale
            val n = drawContext.canvas.nativeCanvas

            fun hex(c: String): Int = try {
                android.graphics.Color.parseColor(c)
            } catch (e: Exception) {
                android.graphics.Color.GRAY
            }

            // Rect fills/strokes all go through the native canvas: Compose's own
            // draw primitives here have no stroke parameter, and one Paint with a
            // swapped style is cheaper than four drawLine calls per box anyway.
            fun fillRect(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
                paint.style = android.graphics.Paint.Style.FILL
                paint.color = color
                n.drawRect(left, top, right, bottom, paint)
            }

            fun fillRoundRect(
                left: Float, top: Float, right: Float, bottom: Float,
                r: Float, color: Int,
            ) {
                paint.style = android.graphics.Paint.Style.FILL
                paint.color = color
                n.drawRoundRect(left, top, right, bottom, r, r, paint)
            }

            fun strokeRoundRect(
                left: Float, top: Float, right: Float, bottom: Float,
                r: Float, color: Int, width: Float,
            ) {
                paint.style = android.graphics.Paint.Style.STROKE
                paint.strokeWidth = width
                paint.color = color
                n.drawRoundRect(left, top, right, bottom, r, r, paint)
                paint.style = android.graphics.Paint.Style.FILL
            }

            fun strokeRect(left: Float, top: Float, right: Float, bottom: Float, color: Int, width: Float) {
                paint.style = android.graphics.Paint.Style.STROKE
                paint.strokeWidth = width
                paint.color = color
                n.drawRect(left, top, right, bottom, paint)
                paint.style = android.graphics.Paint.Style.FILL
            }

            // The panel itself, as a hairline box: this is the whole screen.
            strokeRect(0f, 0f, size.width, size.height, HudColors.Hairline.toArgb(), 1f)

            doc.widgets.forEachIndexed { i, w ->
                val l = w.x * s
                val t = w.y * s
                val rr = (w.x + w.w) * s
                val b = (w.y + w.h) * s
                val rad = w.radius * s
                fillRoundRect(l, t, rr, b, rad, hex(w.bg))
                strokeRoundRect(l, t, rr, b, rad, hex(w.border), 1.5f)

                // The title band sits where the firmware draws it: inside the top
                // edge, 18 panel px when a title exists at all.
                if (w.title.isNotEmpty()) {
                    paint.color = hex(w.titleColor)
                    paint.textAlign = android.graphics.Paint.Align.LEFT
                    paint.textSize = 11f * s
                    n.drawText(w.title, (w.x + 4) * s, (w.y + 13) * s, paint)
                }

                if (w.isWeather) {
                    paint.color = android.graphics.Color.WHITE
                    paint.textAlign = android.graphics.Paint.Align.CENTER
                    paint.textSize = 11f * s
                    n.drawText("WEATHER", (l + rr) / 2f, (t + b) / 2f + 4f * s, paint)
                } else {
                    val p = placeItems(w)
                    if (p.usable) {
                        p.placed.forEach { pl ->
                            val natural = doc.natural[pl.item.id]
                            val overflow = natural != null &&
                                (natural.first > pl.rect.w || natural.second > pl.rect.h)
                            val cl = pl.rect.x * s
                            val ct = pl.rect.y * s
                            val cr = (pl.rect.x + pl.rect.w) * s
                            val cb = (pl.rect.y + pl.rect.h) * s
                            fillRect(
                                cl, ct, cr, cb,
                                if (overflow) HudColors.Amber.copy(alpha = 0.10f).toArgb()
                                else android.graphics.Color.argb(20, 255, 255, 255),
                            )
                            strokeRect(
                                cl, ct, cr, cb,
                                if (overflow) HudColors.Amber.toArgb()
                                else HudColors.TextDim.copy(alpha = 0.55f).toArgb(),
                                1f,
                            )
                            paint.color = if (overflow) {
                                android.graphics.Color.rgb(0xFF, 0x91, 0x00)
                            } else {
                                android.graphics.Color.rgb(0xE2, 0xE8, 0xF0)
                            }
                            paint.textAlign = android.graphics.Paint.Align.CENTER
                            paint.textSize = 9f * s
                            n.drawText(
                                LayoutEdit.elementLabel(pl.item.id),
                                (cl + cr) / 2f,
                                (ct + cb) / 2f + 3f * s,
                                paint,
                            )
                        }
                    }
                }

                if (i == selectedNow.value) {
                    strokeRoundRect(l, t, rr, b, rad, HudColors.Cyan.toArgb(), 2f)
                    // The SE grow handle, finger-sized in panel units.
                    val hs = handlePanel * 0.6f
                    fillRect(rr - hs, b - hs, rr, b, HudColors.Cyan.toArgb())
                }
            }
            paint.textAlign = android.graphics.Paint.Align.LEFT
        }
    }
}

private fun Widget.touches(x: Float, y: Float): Boolean =
    x >= this.x && x <= this.x + w && y >= this.y && y <= this.y + h

/** `#rrggbb` -> Color, gray on anything the sanitizer would have refused anyway. */
private fun hudHex(raw: String): Color = try {
    Color(android.graphics.Color.parseColor(raw))
} catch (e: Exception) {
    Color(0xFF808080)
}

/** The widget picker: one chip per card plus the two add buttons. */
@Composable
private fun WidgetChipRow(
    doc: LayoutDoc,
    selected: Int,
    onSelect: (Int) -> Unit,
    onAddPanel: () -> Unit,
    onAddWeather: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        doc.widgets.forEachIndexed { i, w ->
            val name = when {
                w.isWeather -> "WEATHER"
                w.title.isNotEmpty() -> w.title
                else -> "PANEL ${i + 1}"
            }
            val isSel = i == selected
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (isSel) HudColors.CyanDim else HudColors.Field)
                    .border(
                        1.dp,
                        if (isSel) HudColors.Cyan else HudColors.Hairline,
                        CircleShape,
                    )
                    .clickable { onSelect(i) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    name,
                    style = HudeFormLabel(),
                    color = if (isSel) HudColors.Cyan else HudColors.TextMuted,
                    maxLines = 1,
                )
            }
        }
        HudButton("ADD PANEL", style = HudButtonStyle.SECONDARY, glyph = HudIcons.Plus, enabled = doc.widgets.size < LayoutEdit.MAX_WIDGETS) { onAddPanel() }
        HudButton(
            "ADD WEATHER",
            style = HudButtonStyle.SECONDARY,
            glyph = HudIcons.Droplet,
            enabled = doc.widgets.size < LayoutEdit.MAX_WIDGETS && doc.widgets.none { it.isWeather },
        ) { onAddWeather() }
    }
}

/**
 * Everything editable about one widget: look, grid, elements, and the delete.
 *
 * The weather card gets look only — its content is the firmware's own drawing,
 * so there is no grid and no palette to offer for it.
 */
@Composable
private fun WidgetDetail(
    doc: LayoutDoc,
    index: Int,
    widget: Widget,
    onChange: (LayoutDoc) -> Unit,
    onHint: (String?) -> Unit,
    onDelete: () -> Unit,
) {
    val w = widget

    Column(
        Modifier.fillMaxWidth()
            .clip(HudRadiusField)
            .background(HudColors.Sheet)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (w.isWeather) "WEATHER CARD" else "PANEL — STYLE",
                style = HudeFormLabel(),
                color = HudColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            HudButton("DELETE", style = HudButtonStyle.DANGER, glyph = HudIcons.Bin) { onDelete() }
        }

        // ---- colors and title ----
        if (!w.isWeather) {
            Text("Title", style = HudeCfgNote(), color = HudColors.TextDim)
            HudInput(
                value = w.title,
                onValueChange = { raw ->
                    onChange(LayoutEdit.setStyle(doc, index) { copy(title = raw) })
                },
                style = HudInputStyle.FIELD,
                placeholder = "none",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Text("Radius ${w.radius}px", style = HudeCfgNote(), color = HudColors.TextDim)
        HudSlider(
            value = w.radius.toFloat(),
            onValueChange = { v -> onChange(LayoutEdit.setStyle(doc, index) { copy(radius = v.roundToInt()) }) },
            valueRange = 0f..8f,
            steps = 7,
            modifier = Modifier.fillMaxWidth(),
        )

        ColorField("Fill", w.bg) { onChange(LayoutEdit.setStyle(doc, index) { copy(bg = it) }) }
        ColorField("Border", w.border) { onChange(LayoutEdit.setStyle(doc, index) { copy(border = it) }) }
        if (!w.isWeather) {
            ColorField("Title color", w.titleColor) {
                onChange(LayoutEdit.setStyle(doc, index) { copy(titleColor = it) })
            }
        }

        // ---- grid + elements: panels only ----
        if (!w.isWeather) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(HudColors.Hairline))

            StepperRow("Rows", w.rows, 1, 6) { v -> onChange(LayoutEdit.setStyle(doc, index) { copy(rows = v) }) }
            StepperRow("Columns", w.cols, 1, 6) { v -> onChange(LayoutEdit.setStyle(doc, index) { copy(cols = v) }) }
            StepperRow("Gap", w.gap, 0, 32, step = 4) { v -> onChange(LayoutEdit.setStyle(doc, index) { copy(gap = v) }) }
            StepperRow("Padding", w.pad, 0, 32, step = 4) { v -> onChange(LayoutEdit.setStyle(doc, index) { copy(pad = v) }) }

            val p = placeItems(w)
            if (p.unplaced.isNotEmpty()) {
                Text(
                    "Hidden by the grid: ${p.unplaced.joinToString { LayoutEdit.elementLabel(it.id) }} — " +
                        "more cells or smaller spans bring them back.",
                    style = HudeCfgNote(),
                    color = HudColors.Amber,
                )
            }

            Box(Modifier.fillMaxWidth().height(1.dp).background(HudColors.Hairline))

            if (w.items.isEmpty()) {
                Text("No elements on this card yet.", style = HudeCfgNote(), color = HudColors.TextDim)
            }
            w.items.forEachIndexed { pos, item ->
                val natural = doc.natural[item.id]
                val cell = p.placed.firstOrNull { it.item.id == item.id }?.rect
                val tooBig = natural != null && cell != null &&
                    (natural.first > cell.w || natural.second > cell.h)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            LayoutEdit.elementLabel(item.id),
                            style = HudeFormLabel(),
                            color = HudColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                tooBig -> "natural ${natural!!.first}×${natural.second} — clipped in this cell"
                                natural != null -> "natural ${natural.first}×${natural.second}"
                                else -> "no size reported yet"
                            },
                            style = HudeCfgNote(),
                            color = if (tooBig) HudColors.Amber else HudColors.TextDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Spans are cycle buttons: W2 means "two columns wide". Clamping
                    // to the grid's own width lives in LayoutEdit.setSpan.
                    HudButton(
                        "W${item.colSpan}",
                        style = HudButtonStyle.SECONDARY,
                        glyph = HudIcons.Chip,
                    ) {
                        val next = (item.colSpan % minOf(3, w.cols)) + 1
                        onChange(LayoutEdit.setSpan(doc, index, item.id, next, item.rowSpan))
                    }
                    HudButton(
                        "H${item.rowSpan}",
                        style = HudButtonStyle.SECONDARY,
                        glyph = HudIcons.Frame,
                    ) {
                        val next = (item.rowSpan % minOf(3, w.rows)) + 1
                        onChange(LayoutEdit.setSpan(doc, index, item.id, item.colSpan, next))
                    }
                    HudStepButton(HudIcons.Chevron, "Move $pos earlier", pos > 0) {
                        onChange(LayoutEdit.moveItem(doc, index, item.id, -1))
                    }
                    HudStepButton(HudIcons.Chevron, "Move $pos later", pos < w.items.lastIndex) {
                        onChange(LayoutEdit.moveItem(doc, index, item.id, +1))
                    }
                    HudStepButton(HudIcons.Minus, "Remove ${LayoutEdit.elementLabel(item.id)}", true) {
                        onChange(LayoutEdit.removeItem(doc, index, item.id))
                    }
                }
            }

            val used = LayoutEdit.usedElements(doc)
            val free = LayoutJson.ELEMENT_IDS.filter { it !in used }
            if (free.isNotEmpty()) {
                HudSelectMenu(
                    triggerLabel = "ADD ELEMENT",
                    items = free,
                    label = { LayoutEdit.elementLabel(it) },
                    isSelected = { false },
                    onPick = { id ->
                        val added = LayoutEdit.addItem(doc, index, id)
                        if (added != null) onChange(added) else onHint("That element could not be placed here.")
                    },
                    enabled = w.items.size < LayoutEdit.MAX_ITEMS,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text("Every element is already placed.", style = HudeCfgNote(), color = HudColors.TextDim)
            }
        }
    }
}

/**
 * One hex color: a text field plus the app's preset swatches.
 *
 * Typing a partial color keeps the field's own text (so "#0" does not turn into
 * the fallback mid-keystroke); the widget only adopts complete, valid values, and
 * the presets are the fast road for the handful the firmware's house palette uses.
 */
@Composable
private fun ColorField(label: String, value: String, onPick: (String) -> Unit) {
    var text by androidx.compose.runtime.remember(indexKey(label, value)) { mutableStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = HudeCfgNote(), color = HudColors.TextDim)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HudInput(
                value = text,
                onValueChange = { raw ->
                    text = raw
                    if (LayisHex(raw)) onPick(raw.lowercase())
                },
                onDone = {
                    val norm = LayoutEdit.normalizeHex(text, value)
                    text = norm
                    if (norm != value) onPick(norm)
                },
                style = HudInputStyle.FIELD,
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                modifier = Modifier.weight(1f),
            )
            PRESETS.forEach { hex ->
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(hudHex(hex))
                        .border(1.dp, HudColors.Hairline, CircleShape)
                        .clickable {
                            text = hex
                            onPick(hex)
                        },
                )
            }
        }
    }
}

/** The firmware's house palette: the two defaults, and the accent set the HUD uses. */
private val PRESETS = listOf("#0f0f0f", "#454545", "#00e5ff", "#ff9100", "#ff1744", "#ffffff")

private fun LayisHex(raw: String): Boolean {
    val s = raw.trim().lowercase()
    return s.length == 7 && s[0] == '#' && s.substring(1).all { (it in '0'..'9') || (it in 'a'..'f') }
}

private fun indexKey(label: String, value: String): String = "$label|$value"

/** label − value + , with the value clamped to the sanitizer's own bounds. */
@Composable
private fun StepperRow(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    step: Int = 1,
    onChange: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = HudeFormLabel(), color = HudColors.TextMuted, modifier = Modifier.weight(1f))
        HudStepButton(HudIcons.Minus, "Less $label", value > min) { onChange(value - step) }
        Text("$value", style = HudeFormLabel(), color = HudColors.TextPrimary)
        HudStepButton(HudIcons.Plus, "More $label", value < max) { onChange(value + step) }
    }
}

private val HudRadiusField = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
