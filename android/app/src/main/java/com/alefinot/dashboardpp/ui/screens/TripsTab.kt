package com.alefinot.dashboardpp.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alefinot.dashboardpp.storage.StorageCopy
import com.alefinot.dashboardpp.trips.RecordingControlState
import com.alefinot.dashboardpp.trips.RecordingTap
import com.alefinot.dashboardpp.trips.canHold
import com.alefinot.dashboardpp.trips.tap
import com.alefinot.dashboardpp.trips.TripRuntime
import com.alefinot.dashboardpp.ui.components.HudBanner
import com.alefinot.dashboardpp.ui.components.HudPage
import com.alefinot.dashboardpp.ui.components.HudPageHeader
import com.alefinot.dashboardpp.ui.components.hudBytes
import com.alefinot.dashboardpp.ui.components.hudPressable
import com.alefinot.dashboardpp.ui.components.LocalEnterActive
import com.alefinot.dashboardpp.ui.components.ScanRing
import com.alefinot.dashboardpp.ui.components.hudDuration
import com.alefinot.dashboardpp.ui.components.hudNum
import com.alefinot.dashboardpp.ui.components.flow
import com.alefinot.dashboardpp.ui.components.hudPage
import com.alefinot.dashboardpp.ui.components.rememberHoldToAct
import com.alefinot.dashboardpp.ui.map.LiveRouteMap
import com.alefinot.dashboardpp.ui.map.RouteSketch
import com.alefinot.dashboardpp.trips.TripRuntimeState
import com.alefinot.dashboardpp.ui.theme.Hud
import com.alefinot.dashboardpp.ui.theme.HudBrushes
import com.alefinot.dashboardpp.ui.theme.HudMotion
import com.alefinot.dashboardpp.ui.theme.HudRadius
import com.alefinot.dashboardpp.ui.theme.hudCard
import com.alefinot.dashboardpp.ui.theme.HudeHeading
import com.alefinot.dashboardpp.ui.theme.HudeBody
import com.alefinot.dashboardpp.ui.theme.HudeCfgHelp
import com.alefinot.dashboardpp.ui.theme.HudeCfgLive
import com.alefinot.dashboardpp.ui.theme.HudeCfgNote
import com.alefinot.dashboardpp.ui.theme.HudePerfValue
import com.alefinot.dashboardpp.ui.theme.HudeSectionCaps
import com.alefinot.dashboardpp.ui.theme.HudeSectionTitle
import com.alefinot.dashboardpp.ui.theme.HudeTable
import com.alefinot.dashboardpp.viewmodel.TripFilterOption
import com.alefinot.dashboardpp.viewmodel.TripRow
import com.alefinot.dashboardpp.viewmodel.TripsViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.first

/**
 * Recorded drives (trip recording plan §5): newest first, one card per power
 * session. The recorder itself sits at the top as the recording card — always
 * present since 2.0.7/178, the live drive while one is being written and the
 * page's START when none is. The live card is never deletable, and it shows the
 * running numbers the recorder holds in RAM rather than re-reading the file it is
 * appending to.
 */
@OptIn(ExperimentalMaterial3Api::class) // PullToRefreshBox (issue #71) is the only call site
@Composable
fun TripsTab(
    vm: TripsViewModel,
    actions: TripRecordingActions,
    onOpen: (TripRow) -> Unit,
) {
    val rows by vm.rows.collectAsStateWithLifecycle()
    val visible by vm.visibleRows.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val options by vm.filterOptions.collectAsStateWithLifecycle()
    val runtime by TripRuntime.state.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val storage by vm.storageBytes.collectAsStateWithLifecycle()
    val elsewhere by vm.elsewhere.collectAsStateWithLifecycle()
    var refreshKey by remember { mutableStateOf(0) }

    // The pager keeps this page composed from the first frame on (see ConnectedTabs),
    // so composition is no longer the same event as arrival. The index pass runs once
    // as soon as the shell exists - that is the warm-up that makes the first swipe in
    // a paint rather than a folder walk under the finger - and again every time the
    // user actually gets here, which is what a fresh composition used to buy. The
    // counter goes down to the list with it: the reveal is keyed to a visit too.
    val inView = LocalEnterActive.current
    var visits by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { vm.refresh() }
    LaunchedEffect(inView, refreshKey, runtime.recording) {
        if (!inView) return@LaunchedEffect
        visits++
        // While recording, the sealed trips still need their summaries; the open file
        // is shown from the recorder's RAM instead.
        vm.refresh()
    }

    // Pull-to-refresh (issue #71): dragging the list down from its top re-walks the
    // folder exactly the way arriving on the tab does — the gesture bumps the same
    // `refreshKey` those visits use. The spinner is the gesture's own state, and it
    // stays open until the index pass this pull started has actually published:
    // `busy` goes true when a pass opens and false when its rows land, so waiting
    // for true-then-false cannot mistake a pass still running from before the pull,
    // nor close on the frame between the request and the walk opening.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled) {
        if (!pulled) return@LaunchedEffect
        vm.busy.first { it }
        vm.busy.first { !it }
        pulled = false
    }

    Column(
        Modifier.hudPage()
            .padding(horizontal = HudPage.Gutter)
            .padding(top = 10.dp),
    ) {
        // `.header`: the page's h2, the count as an `.ip-banner` pill, and the one line
        // about what the cards are. Centred in `.main-content` instead of a left-aligned
        // row across the whole 1920 px.
        HudPageHeader(title = "Trips") {
            HudBanner(
                // What the cards underneath actually are: when a filter is on, the
                // count says so instead of quietly shrinking.
                if (visible.size == rows.size) {
                    "${StorageCopy.drives(rows.size)}  ·  ${formatBytes(storage)}"
                } else {
                    "${visible.size} of ${StorageCopy.drives(rows.size)}  ·  ${formatBytes(storage)}"
                },
            )
            // The old line under the pill ("CSV in Documents/Dashboard++/trips") is gone — the
            // owner asked for the whole sentence off the header. The card's own Storage half
            // still names the folder and the trip detail page still names each file's folder.
            // Drives the recorder did not write here. A permission change moves where the app
            // writes, never where the drives are, so this line is what keeps the count in the
            // line above and the folder it names from contradicting each other.
            elsewhere?.let { strays ->
                Spacer(Modifier.height(4.dp))
                Text(
                    "+ ${StorageCopy.drives(strays.count)} from " +
                        "another folder: ${strays.path}",
                    color = Hud.textDim,
                    style = HudeCfgNote(),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // Narrow the list to one vehicle. The model decides when the row exists at
        // all: with a single vehicle and nothing untagged there is nothing to narrow,
        // and a control with one choice is decoration [plan §6].
        if (options.size > 1) {
            TripFilterChips(options, filter) { vm.setFilter(it) }
            Spacer(Modifier.height(10.dp))
        }

        if (message != null) {
            Text(message.orEmpty(), color = Hud.warning, style = HudeCfgHelp())
            Spacer(Modifier.height(8.dp))
        }

        // The recording card is the recorder's control (2.0.7/178): a press starts, pauses
        // or resumes the drive the card is showing, and a three-second press fills it red
        // and stops. It sits above the list and is always there - an idle card is how the
        // owner finds the recorder at all - and on a page with nothing to list it carries
        // the empty page's own sentence instead of a second card saying nothing.
        val idle = !runtime.recording && !runtime.paused && !runtime.polling
        val chip = options.firstOrNull { it.value == filter }
        RecordingCard(
            state = runtime,
            actions = actions,
            emptyNote = when {
                !idle || visible.isNotEmpty() -> null
                rows.isEmpty() -> "No trips recorded yet."
                chip == null -> "No drives match the current filter."
                else -> "No drives filed under ${chip.label}."
            },
            // Files exist; the filter is what hides them. Say which chip is on, and say
            // where the rest went, rather than presenting an empty page. The chip is always
            // offered while it hides rows (see filterOptionsFor), so the name is always
            // resolvable; the fallback is words rather than the filter's code, because a `?`
            // on screen is a bug the user has to read.
            emptyHint = if (idle && visible.isEmpty() && rows.isNotEmpty()) {
                "${rows.size} drive${if (rows.size == 1) "" else "s"} recorded \u00b7 pick ALL to see them."
            } else {
                null
            },
        )
        Spacer(Modifier.height(10.dp))

        // The list of drives, with the page's own staggered reveal. It is the flexing
        // child, so the header keeps its height and the list gets the rest — and it is
        // the pull target: the box only steals the drag when the list is already at the
        // top, so scrolling through the middle of the list is untouched.
        PullToRefreshBox(
            isRefreshing = pulled,
            onRefresh = {
                refreshKey++
                pulled = true
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            TripList(visible, visits, onOpen, Modifier.fillMaxSize())
        }
    }
}

/**
 * The filter chips. A chip takes the page's own card treatment at its smallest -
 * hairline box, `HudeSectionCaps` type - rather than a Material chip, which would be
 * the one element on this page that does not look like the rest of the app.
 */
@Composable
private fun TripFilterChips(options: List<TripFilterOption>, current: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { opt ->
            val on = opt.value == current
            // A filter's selected state moves: the chip the user picked fills and
            // brightens on the page's control clock, so the row tells the story of the
            // tap instead of swapping two palettes.
            val fill by animateColorAsState(
                if (on) Hud.accent.copy(alpha = 0.12f) else Hud.cardFill,
                tween(if (HudMotion.enabled) HudMotion.CONTROL_MS else 0, easing = HudMotion.Ease),
                label = "tripChipFill",
            )
            val edge by animateColorAsState(
                if (on) Hud.accentDim else Hud.cardHairline,
                tween(if (HudMotion.enabled) HudMotion.CONTROL_MS else 0, easing = HudMotion.Ease),
                label = "tripChipEdge",
            )
            val ink by animateColorAsState(
                if (on) Hud.accent else Hud.textMuted,
                tween(if (HudMotion.enabled) HudMotion.CONTROL_MS else 0, easing = HudMotion.Ease),
                label = "tripChipInk",
            )
            Box(
                Modifier
                    .hudPressable { onSelect(opt.value) }
                    .hudCard(
                        shape = HudRadius.FieldShape,
                        fill = fill,
                        borderColor = edge,
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    opt.label,
                    color = ink,
                    style = HudeSectionCaps(),
                )
            }
        }
    }
}

/**
 * The list of drives, revealed the way the page fades its body in (`pageFadeIn` on
 * the body) rather than row by row: a LazyColumn throws rows away and re-creates them
 * as they scroll, so a row-local entrance would replay on every scroll back - the
 * cost the design brief rules out. One ramp drives the whole list instead, each row
 * taking its slice of it by position, so a row scrolling back into view finds the ramp
 * already at 1 and costs nothing.
 *
 * The ramp belongs to a visit, not to composition. The page is kept composed between
 * visits so that arriving is a paint rather than a rebuild, so the counter that
 * re-arms it is counted by [TripsTab] off the pager's viewport flag
 * ([LocalEnterActive]) - and a scroll never re-arms it, because it never leaves the
 * view.
 *
 * With motion off the list starts revealed: the ramp would otherwise animate from
 * nothing, which is motion the user asked not to have.
 */
@Composable
private fun TripList(
    rows: List<TripRow>,
    visits: Int,
    onOpen: (TripRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The visit counter keys the ramp: a new visit starts it back at nothing, which is
    // what a freshly composed page used to do by itself. At zero visits - the page
    // composed at boot, the user somewhere else - the list sits unrevealed and
    // animates nothing until the user gets here.
    //
    // `rows.size` is part of the key because the alternative is a page that counts four
    // files and shows none. The visit and the index pass are separate events: arriving on
    // the tab increments the visit while the folder walk is still running, and a latch
    // armed only at the moment of the visit reads `rows` empty, never re-arms, and leaves
    // every card at alpha 0 forever. Observed on a real tablet - header `4 · 262 kB`,
    // filter ALL, an empty black list. An entrance animation may delay content; it may
    // not decide whether content exists.
    var revealed by remember(visits) { mutableStateOf(visits > 0 && !HudMotion.enabled) }
    LaunchedEffect(visits, rows.size) {
        if (visits > 0 && rows.isNotEmpty()) revealed = true
    }
    val staggered = minOf(rows.size, 8)
    val rampMs = (HudMotion.ENTRANCE_MS + HudMotion.STAGGER_MS * maxOf(staggered - 1, 0)).toFloat()
    val ramp by animateFloatAsState(
        if (revealed) 1f else 0f,
        tween(rampMs.toInt(), easing = LinearEasing),
        label = "tripsReveal",
    )
    LazyColumn(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 16.dp),
    ) {
        itemsIndexed(rows, key = { _, row -> row.file.absolutePath }) { i, row ->
            val start = (minOf(i, staggered - 1) * HudMotion.STAGGER_MS)
            TripCard(
                row,
                onOpen,
                reveal = ((ramp * rampMs - start) / HudMotion.ENTRANCE_MS).coerceIn(0f, 1f),
            )
        }
    }
}

/**
 * The recorder, as the one card the Trips page shows it in.
 *
 * It is always present since 2.0.7/178: while a drive is being written it is the live row it
 * always was, and while nothing is being written it is the page's START - one press opens a
 * new file, which is the same bargain the header pill offers on the Live page. Both gestures
 * are the same ones: a press means what `RecordingControlState.tap()` says, and a three-second
 * press fills the card red and stops it (`rememberHoldToAct`).
 *
 * The card is a fixed header ABOVE the trip list, so a drag on it scrolls no list: the hold
 * target is the card, not a row in the list that could move under the finger.
 */
@Composable
private fun RecordingCard(
    state: TripRuntimeState,
    actions: TripRecordingActions,
    emptyNote: String?,
    emptyHint: String?,
) {
    val summary = state.summary
    val control = RecordingControlState.of(
        recording = state.recording,
        paused = state.paused,
        polling = state.polling,
        watching = state.watching,
        canRecord = actions.canRecord,
    )
    val tap = control.tap()
    val hold = rememberHoldToAct(
        enabled = tap != RecordingTap.NONE,
        onTap = {
            when (tap) {
                RecordingTap.START -> actions.onStart()
                RecordingTap.PAUSE -> actions.onPause()
                RecordingTap.RESUME -> actions.onResume()
                RecordingTap.STOP -> actions.onStop()
                RecordingTap.NONE -> Unit
            }
        },
        onHold = if (control.canHold()) actions.onStop else null,
        tapLabel = when (tap) {
            RecordingTap.START -> "start recording a drive"
            RecordingTap.PAUSE -> "pause recording"
            RecordingTap.RESUME -> "resume recording"
            RecordingTap.STOP -> "stop recording"
            RecordingTap.NONE -> "recording unavailable"
        },
        holdLabel = "stop recording and seal this drive",
    )
    // No page rule for a live recording row, so it borrows the page's status
    // language: `#msg` plus `.msg-success` -- emerald hairline at 30%, emerald at
    // 8% as the wash, 8px radius. A paused drive is amber, the window before the first
    // sample wears the link's cyan, and an idle card the dim ink of a thing not running.
    // The idle card's hairline and wash are red (2.0.7/179): a recording surface that is
    // not recording is a warning about the drive, and it stays red on a fresh start too -
    // the state is the same state whether or not this session ever wrote a file.
    val stopped = control == RecordingControlState.START ||
        control == RecordingControlState.UNAVAILABLE
    val ink = when {
        state.paused -> Hud.warning
        state.recording -> Hud.success
        control == RecordingControlState.WAITING -> Hud.accent
        else -> Hud.textDim
    }
    val edge = if (stopped) Hud.danger else ink
    val borderAlpha = if (stopped) 0.55f else 0.3f
    val washAlpha = if (stopped) 0.12f else 0.08f
    Box(
        Modifier.fillMaxWidth()
            // `#msg`: 8px corners, the status strip's own fill under the state's wash,
            // its ink as the hairline at 30%. No shadow.
            .hudCard(fill = Hud.msg, borderColor = edge.copy(alpha = borderAlpha))
            .background(edge.copy(alpha = washAlpha), HudRadius.CardShape)
            .then(hold.modifier),
    ) {
        // The stop countdown, under the row's own content: the card is what fills, and
        // the figures it fills over stay readable while it does. The progress is read inside
        // the draw lambda, so a frame of the sweep costs no recomposition of the map beside
        // it; the ink is a palette colour, captured here because the draw scope is not a
        // composable context.
        val dangerInk = Hud.danger
        Canvas(Modifier.matchParentSize()) {
            val p = hold.progress()
            if (p > 0f) {
                drawRect(
                    dangerInk.copy(alpha = 0.40f),
                    size = Size(size.width * p.coerceIn(0f, 1f), size.height),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The drive's shape, drawing itself as the recorder appends it (live route
            // plan §4) - on the LEFT, the corner the sealed card this drive becomes
            // wears its sketch in, so the row reads as the card from the first glance.
            // The same 72 dp as that sketch; no labels, because a 72 dp map has no
            // margin to spend on words - and show-only (`interactive = false`): a status
            // picture, not a second map, so it never pans, zooms or shows the +/− slabs,
            // and it refuses every touch at its own door, leaving the gesture to the card.
            // A pause keeps the frozen line, and a stopped drive keeps the finished one
            // with its END dot (2.0.7/179): the row is the drive's picture until the next
            // START replaces it. Before the first fix there is no shape, and the words
            // stand alone.
            val route = state.liveRoute
            if (route.hasTrack) {
                LiveRouteMap(
                    route,
                    state.liveTrail,
                    writing = false,
                    Modifier.size(72.dp),
                    showLabels = false,
                    interactive = false,
                    // The yellow runs come along: a row's picture is the drive's whole story in 72
                    // dp, and a launch the owner made is part of it. It cannot be tapped here - the
                    // map refuses the touch at its own door - so the line is a fact in the picture,
                    // and the number is on the Live page, where the same line can be aimed at.
                    runs = state.accelRuns,
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // `#msg`'s own 13px, at the weight the page gives a line it wants
                    // read first (`.cfg-warn`, `.card h4`).
                    Text(
                        when {
                            state.paused -> "PAUSED"
                            state.recording -> "RECORDING"
                            control == RecordingControlState.WAITING -> "STARTING"
                            else -> "NOT RECORDING"
                        },
                        color = ink,
                        style = HudeSectionTitle(0f),
                    )
                    if (state.recording || state.paused) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            summary?.let { formatDuration(it.durationMs) } ?: "0:00:00",
                            color = Hud.textPrimary,
                            style = HudePerfValue(),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                when {
                    control == RecordingControlState.UNAVAILABLE ->
                        Text(actions.blocked, color = Hud.textDim, style = HudeCfgNote())
                    control == RecordingControlState.START ->
                        Text("Tap to start a drive.", color = Hud.textDim, style = HudeCfgNote())
                    control == RecordingControlState.WAITING ->
                        Text(
                            "Waiting for Dashboard++'s first sample.",
                            color = Hud.textDim,
                            style = HudeCfgNote(),
                        )
                    else -> TripFlowLine(state)
                }
                if (emptyNote != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(emptyNote, color = Hud.textPrimary, style = HudeBody())
                }
                if (emptyHint != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(emptyHint, color = Hud.textDim, style = HudeCfgNote())
                }
            }
        }
    }
}

/**
 * The recording row's live line: distance, speed, fuel, gliding.
 *
 * A leaf on purpose, exactly as the Live page's figures are ([com.alefinot.dashboardpp.ui.components.flow]):
 * this row carries the drive's 72 dp map, and a glide in the row's body would run that
 * map's update lambda sixty times a second to smooth a line of small muted text.
 */
@Composable
private fun TripFlowLine(state: TripRuntimeState) {
    val summary = state.summary
    val snap = state.snapshot
    val km = flow(summary?.distanceKm ?: 0.0)
    val kmh = flow(snap?.spd ?: 0.0)
    val litres = flow(summary?.fuelUsedL ?: 0.0)
    Text(
        buildString {
            append(hudNum(km, 2))
            append(" km · ")
            append(kmh.toInt().toString())
            append(" km/h · ")
            append(hudNum(litres, 2))
            append(" L")
        },
        color = Hud.textMuted,
        style = HudeCfgHelp(),
    )
}

@Composable
private fun TripCard(row: TripRow, onOpen: (TripRow) -> Unit, reveal: Float = 1f) {
    Box(
        Modifier.fillMaxWidth()
            // The list's shared ramp, in alpha and in an 8px rise -- `pageFadeIn`
            // lifts by exactly that much.
            .alpha(reveal)
            .offset { IntOffset(0, ((1f - reveal) * 8f).dp.roundToPx()) }
            .hudPressable { onOpen(row) }
            .hudCard()
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    // A trip row is tabular data, so it takes the page's `table` rule:
                    // 12px monospace, 0.5px tracking.
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(row.startMs)),
                    color = Hud.textPrimary,
                    style = HudeTable(),
                )
                Spacer(Modifier.weight(1f))
                VehicleBadge(row)
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                // The drive's shape, left of its numbers. Drawn only once the
                // background scan has an answer with at least two positions: a
                // one-point "route" is a dot, which the card's text already
                // describes better. No placeholder - the numbers are the card
                // until the shape arrives a moment later. A drive that was stopped for half an
                // hour in the middle still counts: two runs of two positions is a shape, and the
                // gap between them is the truth about the drive, not a hole to hide.
                val route = row.preview
                if (route != null && route.sumOf { it.size } >= 2) {
                    RouteSketch(route, Modifier.size(72.dp))
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    val s = row.summary
                    if (s == null) {
                        // The summary has not arrived from the file yet. A `…` is a word doing a
                        // spinner's job - the grammar's own words - so the row shows the app's
                        // waiting ring instead: nothing to count yet, so it turns rather than fills.
                        ScanRing(0f, Modifier.size(16.dp))
                    } else {
                        Text(
                            "${fmtOrDash(s.distanceKm, 2)} km · ${formatDuration(s.durationMs)}",
                            color = Hud.accent,
                            style = HudeTable(),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            buildString {
                                append("max ").append(fmtOrDash(s.maxSpeed, 0)).append(" km/h")
                                append(" · ").append(fmtOrDash(s.fuelUsedL, 2)).append(" L")
                                append(" · ").append(s.fixPct).append("% fix")
                                if (s.gaps > 0) {
                                    append(" · ").append(s.gaps).append(" gaps")
                                }
                            },
                            color = Hud.textMuted,
                            style = HudeCfgHelp(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleBadge(row: TripRow) {
    // The name is looked up live from the id in the file, so renaming a vehicle
    // relabels every one of its old drives at once, and a deleted card keeps showing
    // the name its own file recorded.
    //
    // The amber state is keyed on the *id*, not the label: a file can have an id and
    // still have no readable name (tagged while the card's name was blank, card since
    // deleted), and calling that "NO VEHICLE" would say the file knows nothing when it
    // knows the one thing that matters [plan §6].
    val unknown = row.vehicleId == null
    val label = if (unknown) "NO VEHICLE" else row.vehicleName ?: "UNNAMED"
    Box(
        Modifier
            .hudCard(
                shape = HudRadius.FieldShape,
                fill = if (unknown) Hud.msg else Hud.accent.copy(alpha = 0.08f),
                borderColor = if (unknown) Hud.warning.copy(alpha = 0.3f) else Hud.accentDim,
            )
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            label,
            color = if (unknown) Hud.warning else Hud.accent,
            style = HudeSectionCaps(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatBytes(bytes: Long): String = hudBytes(bytes)

private fun formatDuration(ms: Long): String = hudDuration(ms)

private fun fmtOrDash(value: Double?, places: Int): String = hudNum(value, places)
