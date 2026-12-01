package com.alefinot.dashboardpp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.alefinot.dashboardpp.ble.BleJson
import com.alefinot.dashboardpp.ui.components.HudButton
import com.alefinot.dashboardpp.ui.components.HudButtonStyle
import com.alefinot.dashboardpp.ui.components.HudIcons
import com.alefinot.dashboardpp.ui.components.HudInput
import com.alefinot.dashboardpp.ui.components.HudInputStyle
import com.alefinot.dashboardpp.ui.screens.settings.ConfigStore
import com.alefinot.dashboardpp.ui.theme.HudColors
import com.alefinot.dashboardpp.ui.theme.HudeCfgNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The settings page's actions — the ones that are not a row.
 *
 * The unit's own page puts each of these inside the card it belongs to (the trip reset sits
 * in the Trip Reset card above the row that decides whether trips reset themselves), so the
 * app does the same, and an action that is not in the card next to its settings is an action
 * somebody has to go looking for. They used to live on a page of their own called TOOLS;
 * that page is gone, and each control came back to the card it belongs to.
 *
 * Every control here is an RPC the unit answers over the link. (The firmware push used to be
 * the one exception that lived here too — `firmwareUpdate` — until the card moved to App
 * Settings on 2026-11-09; the settings page is now only settings, and `FirmwareUpdateControl`
 * composes itself there.)
 *
 * Each one wears the mark its verb has in [HudIcons], beside the word rather than instead of it:
 * these are single controls loose on a long card, not a fixed line of peers with room for a
 * caption under the glyph, so they keep the word the header line keeps its caption. Two pairs of
 * them share a mark: this page's restart is the reboot prompt's, and its commit is the same accept
 * the vehicle editor's SAVE wears — which is the whole reason the marks exist.
 */
@Composable
internal fun WidgetControl(
    widget: String,
    store: ConfigStore,
    enabled: Boolean,
    /** The action currently waiting for a second press; one at a time, on purpose. */
    confirm: String?,
    onConfirm: (String?) -> Unit,
    onNote: (String) -> Unit,
    odoText: String,
    onOdo: (String) -> Unit,
    noiseLine: String,
    onNoise: (String) -> Unit,
    scope: CoroutineScope,
    /** Opens the canvas editor; null hides the OPEN button (a surface with no editor to open). */
    onOpenLayoutEditor: (() -> Unit)? = null,
) {
    when (widget) {
        "tripReset" -> TripResetControl(store, enabled, confirm, onConfirm, onNote, scope)
        "odometerSet" -> OdometerControl(store, enabled, odoText, onOdo, onNote, scope)
        "ambientCalibrate" -> Unit // the READ action on the value rows is the whole control
        "noiseBench" -> NoiseBenchControl(store, enabled, noiseLine, onNoise, scope)
        "tempCalibrate" -> NoLiveReadingControl("engine temperature", enabled)
        "batteryCalibrate" -> NoLiveReadingControl("battery voltage", enabled)
        // Phase 1 of widget mode (WIDGET-MODE-PLAN): the unit stores and serves
        // the layout document (layout.get/set/reset). The canvas editor (Phase 5)
        // draws it and is what this button opens — the editor reads/writes the
        // layout itself through the store, so this card only says what the toggle
        // does and hands off to the editor.
        "widgetLayout" -> Column(Modifier.fillMaxWidth()) {
            Text(
                "Widget mode replaces the dashboard with the widgets below. Arrange them on " +
                    "the canvas: drag to place, pull the corner to resize, drop elements from " +
                    "the palette. The unit keeps the layout; SAVE writes it.",
                style = HudeCfgNote(),
                color = HudColors.TextMuted,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            )
            if (onOpenLayoutEditor != null) {
                HudButton(
                    "OPEN EDITOR",
                    style = HudButtonStyle.SECONDARY,
                    glyph = HudIcons.Cog,
                    modifier = Modifier.padding(top = 2.dp),
                    onClick = onOpenLayoutEditor,
                )
            }
        }
        else -> Text(
            "no control for \"$widget\"",
            style = HudeCfgNote(),
            color = HudColors.Amber,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
    }
}

/**
 * The trip reset, on the card that also holds `TRIP_AUTO_RESET`.
 *
 * Two presses, because the trip distance is the one number a driver may still want: the unit
 * does not ask, so the app does. The confirmation is cleared as soon as it is acted on, so
 * the button cannot be pressed a second time by accident afterwards.
 *
 * The two presses are drawn apart as well as worded apart. The first is a plain secondary button
 * wearing the circular arrow; the second turns amber, the ink this app reserves for "armed — this
 * one does it". Both presses carry the arrow, because both are the same act seen from either side
 * of the finger.
 */
@Composable
private fun TripResetControl(
    store: ConfigStore,
    enabled: Boolean,
    confirm: String?,
    onConfirm: (String?) -> Unit,
    onNote: (String) -> Unit,
    scope: CoroutineScope,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        HudButton(
            label = if (confirm == "trip.reset") "CONFIRM" else "RESET TRIP",
            // Amber only on the press that does it: the first press arms, and the ink is what says
            // so without a word being added to the line.
            style = if (confirm == "trip.reset") HudButtonStyle.WARNING else HudButtonStyle.SECONDARY,
            enabled = enabled,
            glyph = HudIcons.Reset,
            onClick = {
                if (confirm != "trip.reset") {
                    onConfirm("trip.reset")
                } else {
                    scope.launch {
                        val r = store.action("trip.reset")
                        onConfirm(null)
                        onNote(if (r.ok) "trip reset" else "trip reset refused: ${r.error}")
                    }
                }
            },
        )
    }
}

/**
 * Set the odometer. The unit answers `odo.set` with the value it stored, so the note reports
 * that number and not the one that was typed — they can differ, and the unit's is the true
 * one.
 */
@Composable
private fun OdometerControl(
    store: ConfigStore,
    enabled: Boolean,
    odoText: String,
    onOdo: (String) -> Unit,
    onNote: (String) -> Unit,
    scope: CoroutineScope,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    ) {
        HudInput(
            value = odoText,
            onValueChange = { raw -> onOdo(raw.filter { it.isDigit() || it == '.' }) },
            modifier = Modifier.width(140.dp),
            style = HudInputStyle.BARE,
            placeholder = "km",
        )
        HudButton(
            label = "SET ODOMETER",
            // Amber, as it was: this overwrites the one distance the unit cannot get back. The
            // mark beside it is the accept the rest of the app wears for "commit what is in front
            // of you", so the two channels agree that this press stores something.
            style = HudButtonStyle.WARNING,
            enabled = enabled && odoText.toDoubleOrNull() != null,
            glyph = HudIcons.Check,
            onClick = {
                scope.launch {
                    val km = odoText.toDoubleOrNull() ?: return@launch
                    val r = store.action("odo.set", BleJson.params("km" to km))
                    onNote(
                        if (r.ok) {
                            "odometer set to ${(r.fields["km"] as? Number)?.toDouble() ?: km} km"
                        } else {
                            "odometer set refused: ${r.error}"
                        },
                    )
                }
            },
        )
    }
}

/**
 * Stores the unit's current ambient reading as one calibration point (`cal.ambient`).
 *
 * `cal.ambient` reports `adjusted` when the other point moved too (the unit keeps the two points
 * a fixed distance apart), and the note says so, because a capture that moved a value nobody
 * touched looks like a bug unless the screen mentions it. The read is forced afterwards: the rows
 * of this same card just changed on the unit. What is stored is whatever the sensor says at the
 * instant the mark is pressed — the firmware assigns `ambientLightValue` to the point's row
 * (`bt_rpc.cpp`) — so the number on the card after the re-read is the number that just went into
 * the row, not the one that was on the screen when the finger landed.
 */
internal fun captureAmbientPoint(
    store: ConfigStore,
    which: String,
    scope: CoroutineScope,
    onNote: (String) -> Unit,
) {
    scope.launch {
        val r = store.action("cal.ambient", BleJson.params("which" to which))
        onNote(
            if (r.ok) {
                "$which point captured" +
                    if (r.fields["adjusted"] == true) " (the other point moved too)"
                    else ""
            } else {
                "capture refused: ${r.error}"
            },
        )
        store.syncIfNeeded(force = true)
    }
}

/**
 * The jitter bench, on its own card.
 *
 * The unit runs the bench between display frames, so the app starts it and then polls the
 * snapshot until the unit says `done` — and says what it is doing the whole time, because a
 * button that appears to do nothing for ten seconds is a button people press twice.
 */
@Composable
private fun NoiseBenchControl(
    store: ConfigStore,
    enabled: Boolean,
    noiseLine: String,
    onNoise: (String) -> Unit,
    scope: CoroutineScope,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            HudButton(
                label = "RUN",
                style = HudButtonStyle.SECONDARY,
                enabled = enabled,
                // The bench runs for ten seconds on the unit's side and answers nothing until it
                // is asked, so this is the app's clearest "press once, then it is working" — which
                // is what the triangle means everywhere else in the app.
                glyph = HudIcons.Play,
                onClick = {
                    scope.launch {
                        val start = store.action("noise", BleJson.params("start" to true))
                        if (!start.ok) {
                            onNoise("could not start: ${start.error}")
                            return@launch
                        }
                        // Polled rather than waited for: the unit runs the bench between display
                        // frames and answers `status` as it goes. Each poll republishes the line,
                        // because a button that appears to do nothing for ten seconds is a button
                        // people press twice.
                        var line = "started…"
                        var round = 0
                        while (round++ < 20) {
                            delay(1500)
                            val r = store.action("noise")
                            if (!r.ok) {
                                line = "lost the unit mid-run: ${r.error}"
                                break
                            }
                            val status = r.fields["status"] as? String ?: "?"
                            val runs = (r.fields["runs"] as? Number)?.toInt() ?: 0
                            line = "$status · $runs runs"
                            onNoise(line)
                            if (status == "done") break
                        }
                        onNoise(line)
                    }
                },
            )
        }
        Text(
            "last run: $noiseLine",
            style = HudeCfgNote(),
            color = HudColors.TextDim,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/**
 * The two "match to reference" calibrations the unit's own page offers for the temperature and
 * the battery, on the cards that only carry their offset rows.
 *
 * The unit's version subtracts a live reading from a reference the driver types and puts the
 * difference in the offset row; that needs telemetry, and this page holds configuration, so the
 * app draws no button here — `SettingsPageBenchFindingsTest` pins that. With a link the card is
 * just its offset row, so this draws nothing; with no link the row says so, because a disabled
 * row on a settings page otherwise reads as a row that refuses to change.
 */
@Composable
private fun NoLiveReadingControl(what: String, enabled: Boolean) {
    if (!enabled) {
        Text(
            "$what calibration needs a link",
            style = HudeCfgNote(),
            color = HudColors.TextDim,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        )
    }
}
