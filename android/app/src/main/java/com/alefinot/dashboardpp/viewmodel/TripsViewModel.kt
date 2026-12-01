package com.alefinot.dashboardpp.viewmodel

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import com.alefinot.dashboardpp.storage.AppRoot
import com.alefinot.dashboardpp.trips.CachedSummary
import com.alefinot.dashboardpp.trips.RecorderSettings
import com.alefinot.dashboardpp.trips.TrackPoint
import com.alefinot.dashboardpp.trips.TripDetail
import com.alefinot.dashboardpp.trips.TripDetailReader
import com.alefinot.dashboardpp.trips.TripExport
import com.alefinot.dashboardpp.trips.TripFormat
import com.alefinot.dashboardpp.trips.TripIndex
import com.alefinot.dashboardpp.trips.TripReader
import com.alefinot.dashboardpp.trips.TripStore
import com.alefinot.dashboardpp.trips.TripSummary
import com.alefinot.dashboardpp.trips.TrackRuns
import com.alefinot.dashboardpp.trips.TripTag
import com.alefinot.dashboardpp.trips.TripTagReader
import com.alefinot.dashboardpp.vehicles.VehicleStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One row in the Trips list. `summary` is null until it has been computed. */
data class TripRow(
    val file: File,
    val startMs: Long,
    val sizeBytes: Long,
    val summary: TripSummary?,
    /**
     * The drive's shape for the card's square, from the summary cache. Null
     * means "not scanned yet" — an empty list is the answer "this file has no
     * GPS route", and the two are not the same thing.
     *
     * Cut into runs, because the shape of a drive is not one line: see [TrackRuns].
     */
    val preview: TrackRuns? = null,
    /** Who the file says the drive belongs to, from its `#vehicle=` line. */
    val vehicleId: String? = null,
    /**
     * The name to show for that vehicle: the card's name today when the card still
     * exists, otherwise the name written in the file when the drive happened. A
     * rename therefore does not rewrite history, and deleting a vehicle does not
     * erase its drives [plan §6].
     */
    val vehicleName: String? = null,
    /** The eFuse MAC that dashboard reported, when the file recorded one. */
    val eff: String? = null,
    /** Is that id still a card in the garage? False for a file whose card was deleted. */
    val inGarage: Boolean = false,
)

/** One chip in the Trips filter row. */
data class TripFilterOption(val value: String, val label: String)

/**
 * The Trips tab's model: list (from the summary cache, not by re-reading every
 * CSV), delete, share, and detail loading. All file work runs on the IO
 * dispatcher — a 12 h trip is ~43k lines, and parsing that on the main thread
 * would jank the tab.
 */
class TripsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = TripStore(app)
    private val index = TripIndex(app)
    private val export = TripExport(app)
    private val settings = RecorderSettings(app)
    private val vehicles = VehicleStore(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _rows = MutableStateFlow<List<TripRow>>(emptyList())
    val rows: StateFlow<List<TripRow>> = _rows

    /**
     * App Settings → Live Map → RENDERING → **AUTO QUALITY**, read as Compose state by the detail page:
     * whether a page that cannot hold 20 fps may draw its route at a coarser rung. Default on —
     * the step only ever happens on a page that is already too slow to read (see
     * `ui/map/AdaptiveQuality.kt`).
     */
    val adaptiveQuality: Flow<Boolean> = settings.adaptiveQuality

    private val _filter = MutableStateFlow(RecorderSettings.FILTER_ALL)
    val filter: StateFlow<String> = _filter

    private val _options = MutableStateFlow<List<TripFilterOption>>(emptyList())
    val filterOptions: StateFlow<List<TripFilterOption>> = _options

    /**
     * The rows the list actually draws: every row the index pass found, narrowed by
     * the filter. Kept in the model rather than the screen because the header's
     * count has to agree with the cards underneath it.
     */
    private val _visible = MutableStateFlow<List<TripRow>>(emptyList())
    val visibleRows: StateFlow<List<TripRow>> = _visible

    init {
        scope.launch {
            try {
                _filter.value = settings.tripFilter.first()
            } catch (e: Exception) {
                // An unreadable preference means no filter, which is the default.
            }
        }
        scope.launch {
            combine(_rows, _filter) { r, f -> applyFilter(r, f) }.collect { _visible.value = it }
        }
    }

    /** ALL, a vehicle id, or UNKNOWN. Remembered, so the list opens as you left it. */
    fun setFilter(value: String) {
        if (value == _filter.value) return
        _filter.value = value
        scope.launch {
            try {
                settings.setTripFilter(value)
            } catch (e: Exception) {
                // Worst case the filter is not remembered; the list still works.
            }
        }
    }

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val _storageBytes = MutableStateFlow(0L)

    /**
     * Bytes of recorded CSV, as counted by the last index pass. Deliberately a flow
     * rather than a function that walks the folder: the Trips header shows it, and a
     * directory walk in a composition runs on the UI thread on every recomposition of
     * that header - which, now that the page stays composed, would include every
     * second the recorder reports while the user is looking at another page.
     */
    val storageBytes: StateFlow<Long> = _storageBytes

    private val _shared = MutableStateFlow(false)

    /**
     * Whether the drive files are in `Documents/Dashboard++/` or in the app's own
     * folder, as the Trips header says it. Carried as a flow for the same reason
     * [storageBytes] is — a header line that asked [com.alefinot.dashboardpp.storage.AppRoot]
     * directly would create a folder on the volume during composition, on a page the
     * pager keeps composed from the first frame — and it rides along with the index
     * pass, which is already on the IO dispatcher and already walking that folder.
     */
    val shared: StateFlow<Boolean> = _shared

    private val _elsewhere = MutableStateFlow<Elsewhere?>(null)

    /**
     * Drives the list is showing from a folder the recorder is *not* writing to right now,
     * and where those files are. A drive is recorded wherever the grant pointed at the time,
     * so an install really does hold drives from both roots, and the list reads both
     * ([com.alefinot.dashboardpp.trips.TripStore.dirs]) so a permission change never hides
     * one. This is the line that says so, naming the other folder; without it the count in
     * the header and the folder in the line above disagree.
     *
     * Carried as a flow for the same reason [shared] is — the other folder's path is only
     * known after the walk, and the Trips pager keeps this page composed.
     */
    val elsewhere: StateFlow<Elsewhere?> = _elsewhere

    /** How many drives live in a folder other than the one in use, and that folder's path. */
    data class Elsewhere(val count: Int, val path: String)

    /**
     * One walk's verdict about where the listed files sit: how many the folder in use holds, and
     * the rest. The Trips header shows the total plus the remainder; the App settings Storage card
     * names one folder, so it shows [here] alone and only admits [elsewhere] as its own sentence.
     * Published from the same pass so the two pages cannot disagree about the split.
     */
    data class TripCounts(val here: Int, val elsewhere: Elsewhere?)

    private val _tripCounts = MutableStateFlow(TripCounts(0, null))

    /** The split above, as of the last index pass; see [countsFor]. */
    val tripCounts: StateFlow<TripCounts> = _tripCounts

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            _busy.value = true
            val files = store.trips()
            val cached = try {
                index.cached().first()
            } catch (e: Exception) {
                emptyMap()
            }
            // Route shapes ride the same pass: a card whose preview is missing is
            // scanned in the background below, exactly like a missing summary.
            val previews = try {
                index.cachedPreviews().first()
            } catch (e: Exception) {
                emptyMap()
            }
            // Live names, resolved by id: the tag in the file only carries the name
            // the card had at the time, so a rename shows up everywhere at once and
            // a deleted card falls back to that copy instead of disappearing.
            val names = try {
                vehicles.all().first().associate { it.id to it.name }
            } catch (e: Exception) {
                emptyMap()
            }
            val rows = files.map { f ->
                val hit = cached[f.absolutePath]
                val fresh = hit != null && TripIndex.fresh(f, hit)
                val tag = tagOf(f, hit, fresh)
                if (fresh) {
                    // A row the cache already agrees with keeps its summary.
                    index.reseat(f, hit!!, tag)
                }
                // The card is labelled with the drive's start from the file
                // name, not the mtime: a live trip's mtime moves every second,
                // and a sealed one marks the end of the drive, not its start.
                TripRow(
                    f,
                    TripStore.startMsOf(f.name) ?: f.lastModified(),
                    f.length(),
                    if (fresh) hit!!.summary else null,
                    preview = previews[f.absolutePath],
                    vehicleId = tag?.vehicleId,
                    vehicleName = tag?.let { names[it.vehicleId] ?: it.name.ifBlank { null } },
                    eff = tag?.eff?.takeIf { it.isNotBlank() && it != TripFormat.UNKNOWN_EFF },
                    inGarage = tag?.vehicleId?.let { names.containsKey(it) } ?: false,
                )
            }
            _rows.value = rows
            _options.value = filterOptionsFor(rows, names, _filter.value)
            if (_filter.value != RecorderSettings.FILTER_ALL &&
                _filter.value != RecorderSettings.FILTER_UNKNOWN &&
                rows.none { it.vehicleId == _filter.value }
            ) {
                // A remembered filter can point at a vehicle that has no drives left,
                // or at a card that was deleted. Holding it would show an empty list
                // labelled with an id the user has never seen, so the filter goes back
                // to ALL - which is the one thing on screen they can act on.
                _filter.value = RecorderSettings.FILTER_ALL
            }
            _storageBytes.value = files.sumOf { it.length() }
            // Read from the same walk that counted the files, so the header's "where" and
            // its "how much" cannot disagree about which folder they are describing.
            _shared.value = AppRoot.isSharedAvailable(getApplication())
            val counts = countsFor(files, store.dir())
            _tripCounts.value = counts
            _elsewhere.value = counts.elsewhere
            index.retain(files.map { it.absolutePath }.toSet())
            _busy.value = false
            // Any file whose summary or route shape is missing gets scanned in
            // the background and pushed back into the list, so the tab paints
            // instantly and fills in the numbers and the card's square a moment
            // later. A drive recorded before previews existed is scanned once.
            backfill(rows.filter { it.summary == null || it.preview == null })
        }
    }

    /**
     * The tag for one file, from the cache row when that row knows it, otherwise
     * from line 1 - the only case in which a badge costs anything at all, and one
     * line, never a second walk over the samples.
     */
    private fun tagOf(file: File, hit: CachedSummary?, fresh: Boolean): TripTag? {
        if (hit != null && fresh && hit.tagKnown) return hit.tag
        return TripTagReader.read(file)
    }

    companion object {
        /** Which rows survive the filter. A vehicle id matches its own drives only. */
        fun applyFilter(rows: List<TripRow>, filter: String): List<TripRow> = when {
            filter == RecorderSettings.FILTER_ALL -> rows
            filter == RecorderSettings.FILTER_UNKNOWN -> rows.filter { it.vehicleId == null }
            else -> rows.filter { it.vehicleId == filter }
        }

        /**
         * The chips: ALL, one per vehicle that actually has drives, and UNKNOWN when
         * something has no tag (a file from before this app wrote one, or a drive with
         * no card selected). Empty when there is nothing to narrow: one vehicle and no
         * untagged files is already a filtered list, and a control with one choice is
         * decoration.
         *
         * The one exception is the filter that is **on**. A filter hides rows, so the
         * chip carrying it has to stay on screen while it does - otherwise the Trips page
         * can sit at `0 of 3` with no control anywhere to turn it off. That state was
         * reached on a real tablet: `UNKNOWN` remembered from an earlier session, every
         * remaining file recorded under a card since, and the chip row judged itself
         * decoration and vanished. `activeFilter` is only consulted when it actually
         * hides something, which is what keeps the decoration rule standing for a filter
         * that matches the whole list.
         *
         * Reached through the class rather than an instance because the rule worth
         * pinning down is "when does this control exist at all", and building a
         * ViewModel needs an Android context that has nothing to do with that rule.
         */
        internal fun filterOptionsFor(
            rows: List<TripRow>,
            names: Map<String, String>,
            activeFilter: String = RecorderSettings.FILTER_ALL,
        ): List<TripFilterOption> {
            val ids = rows.mapNotNull { it.vehicleId }.distinct().toMutableList()
            var unknown = rows.any { it.vehicleId == null }
            if (activeFilter != RecorderSettings.FILTER_ALL &&
                applyFilter(rows, activeFilter).size < rows.size
            ) {
                if (activeFilter == RecorderSettings.FILTER_UNKNOWN) unknown = true
                else if (!ids.contains(activeFilter)) ids.add(activeFilter)
            }
            if (ids.size + (if (unknown) 1 else 0) < 2) return emptyList()
            val out = ArrayList<TripFilterOption>()
            out.add(TripFilterOption(RecorderSettings.FILTER_ALL, "ALL"))
            // Vehicles in the order their drives first appear in the list, newest
            // first. Ids are never shown to the user, so a vehicle whose card is gone
            // still gets a chip - its drives are exactly what a filter for it finds.
            ids.forEach { id -> out.add(TripFilterOption(id, names[id] ?: NO_CARD_LABEL)) }
            if (unknown) out.add(TripFilterOption(RecorderSettings.FILTER_UNKNOWN, "UNKNOWN"))
            return out
        }

        /** A vehicle named in a file that no longer has a card in the garage. */
        private const val NO_CARD_LABEL = "(no card)"

        /** Exposed for the settings screen's "open the folder" affordance. */
        fun tripsDir(app: Application): File = TripStore(app).dir()

        /** The path of the folder a file sits in, resolved the way the comparison needs it. */
        private fun parentOf(f: File): String = f.parentFile?.let { p ->
            runCatching { p.canonicalPath }.getOrDefault(p.absolutePath)
        } ?: ""

        /**
         * The drives in [files] that are not in the folder being written to, and where they
         * are. Computed from the walk that built the list, so the sentence cannot name a
         * folder the list is not showing rows from, and it costs nothing: the files are
         * already in hand.
         */
        /**
         * The list the Trips tab shows, split by where its files actually sit: how many the folder
         * in use holds, and how many came from somewhere else (naming that somewhere). One walk's
         * decision, returned as a pair, because the Trips header and the App settings Storage card
         * both need the two numbers and must not arrive at different ones: the card names a single
         * folder, so it may only claim the files that are inside it.
         */
        fun countsFor(files: List<File>, writingTo: File): TripCounts {
            val here = runCatching { writingTo.canonicalPath }.getOrDefault(writingTo.absolutePath)
            val strays = files.filter { parentOf(it) != here }
            return TripCounts(
                here = files.size - strays.size,
                elsewhere = strays.firstOrNull()?.let {
                    Elsewhere(strays.size, it.parentFile?.absolutePath ?: "")
                },
            )
        }

        fun elsewhereFor(files: List<File>, writingTo: File): Elsewhere? =
            countsFor(files, writingTo).elsewhere
    }

    /**
     * The one background scan pass in flight. A refresh cannot start a second:
     * the pass reads whole CSV files, and a phone with a full folder of drives
     * has a hundred and seventy of them.
     */
    private var backfill: Job? = null

    /**
     * Scan the rows whose cache is incomplete, **one file at a time**.
     *
     * This used to launch a coroutine per row, which on a real device meant
     * 175 CSV files open at once and their samples allocated together: the
     * allocator went to 1 M objects / 50 MB, every thread stalled in a blocking
     * GC and MIUI killed the app before it ever painted. Serially, the same
     * folder costs a second or two in the background and the cards fill in as
     * each row lands.
     */
    private fun backfill(rows: List<TripRow>) {
        if (rows.isEmpty() || backfill?.isActive == true) return
        backfill = scope.launch(Dispatchers.IO) {
            for (row in rows) {
                if (!isActive) return@launch
                scanRow(row)
            }
        }
    }

    private suspend fun scanRow(row: TripRow) {
        val scan = TripReader.scan(row.file.absolutePath)
        val summary = scan.summary ?: return
        try {
            index.put(
                row.file.absolutePath,
                row.file.lastModified(),
                row.file.length(),
                summary,
                TripTagReader.read(row.file),
                preview = scan.track,
            )
        } catch (e: Exception) {
            // The cache is an optimisation; failing it costs only the re-read.
        }
        _rows.value = _rows.value.map {
            if (it.file == row.file) it.copy(summary = summary, preview = scan.track) else it
        }
    }

    /**
     * One recorded drive, read off disk on the IO dispatcher.
     *
     * `suspend` on purpose: the page used to call this from its own composition, and a 43 k-row
     * file turned the first frame into a full parse. It now paints its shell immediately and fills
     * in when this returns (see `TripDetailScreen`'s loading state).
     *
     * No cache: every open re-reads the file, so a drive can never be shown from a copy that no
     * longer matches the disk (maintainer, 2026-11-24).
     *
     * [TripRow.summary], when the list already has one, is passed only as the answer for a file
     * that yields no readable row at all — a revoked grant or a truncated file still shows the
     * figures the list knew, exactly as it did before, instead of claiming the drive is gone.
     */
    suspend fun detail(row: TripRow): TripDetail? = withContext(Dispatchers.IO) {
        TripDetailReader.read(row.file, row.summary)
    }

    fun delete(row: TripRow) {
        scope.launch(Dispatchers.IO) {
            val deleting = row.file.absolutePath == openTripPath()
            if (deleting) {
                _message.value = "CAN'T DELETE THE TRIP BEING RECORDED"
                return@launch
            }
            row.file.delete()
            index.retain(store.trips().map { it.absolutePath }.toSet())
            _message.value = null
            refresh()
        }
    }

    fun deleteAll() {
        scope.launch(Dispatchers.IO) {
            val open = openTripPath()
            var blocked = false
            store.trips().forEach { f ->
                if (f.absolutePath == open) blocked = true else f.delete()
            }
            try {
                index.retain(emptySet())
            } catch (e: Exception) {
                // ignore
            }
            _message.value = if (blocked) "KEPT THE TRIP BEING RECORDED" else null
            refresh()
        }
    }

    /** The file the recorder is writing, if any — it must never be deleted. */
    private fun openTripPath(): String? =
        com.alefinot.dashboardpp.trips.TripRuntime.state.value.takeIf { it.recording }?.tripPath

    fun shareCsv(row: TripRow): Intent = export.shareIntent(row.file, "text/csv")

    fun shareGpx(row: TripRow): Intent {
        export.prune()
        return export.shareIntent(export.gpx(row.file), "application/gpx+xml")
    }

    fun consumeMessage() {
        _message.value = null
    }
}
