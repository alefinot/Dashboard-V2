package com.alefinot.dashboardpp.widget

import android.content.Context
import android.util.Log
import com.alefinot.dashboardpp.ble.BleApi
import com.alefinot.dashboardpp.ble.BleRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The app's half of the widget layout: one fetched document per link, pushed
 * back only when the owner edits it.
 *
 * The shape is the weather coordinator's ([com.alefinot.dashboardpp.weather.WeatherCoordinator]),
 * on purpose: the question "what is on the unit's screen right now" has to be
 * answerable from any screen without any of them owning a round trip, and two
 * fetchers would mean two documents believed at once. The unit is the one who
 * decides what a valid layout is, so every path here ends the same way — parse
 * the unit's echoed document and adopt it. That covers the sanitiser quietly
 * snapping a drag that ended off-grid, dropping a duplicated element, and a
 * future firmware that adds bounds nobody thought of yet.
 *
 * The RPC half is a seam ([LayoutUnit]), for the same reason the coordinator's
 * HTTP half is: fetch-and-retry logic has to be countable from a JVM test
 * without a radio.
 */
interface LayoutUnit {
    suspend fun get(): LayoutOutcome
    suspend fun set(doc: LayoutDoc): LayoutDoc?
    suspend fun reset(): Boolean
}

/**
 * The result of one `layout.get` round trip: a document, or why there is none.
 *
 * [permanent] is the unit's own `unknown_method` — the firmware predates the
 * `layout.*` RPCs (pre-2.1.5 units), and re-asking it ten seconds later is
 * asking the same question of a unit that never learned the answer. Everything
 * else (timeout, link down, a reply that will not parse) is worth the ladder.
 */
data class LayoutOutcome(val doc: LayoutDoc?, val error: String? = null, val permanent: Boolean = false) {
    companion object {
        fun ok(doc: LayoutDoc) = LayoutOutcome(doc)
        fun error(code: String, permanent: Boolean = false) = LayoutOutcome(null, code, permanent)
    }
}

/**
 * Production [LayoutUnit]: the three `layout.*` RPCs on the shared link.
 *
 * This is also where the field trace lives: the store is a JVM-tested class and
 * cannot touch `android.util.Log`, but every decision it makes goes through one
 * of these three round trips, so the log tells the whole story — a layout that
 * was never fetched, a unit too old to answer, a save the unit snapped.
 */
class BleLayoutUnit(private val api: BleApi) : LayoutUnit {

    companion object {
        /** Field trace tag (same family as `DPP-CONN`). */
        const val LOG_TAG = "DPP-WIDGET"
    }

    override suspend fun get(): LayoutOutcome {
        val reply = api.layoutGetReply()
        val outcome = when {
            reply.ok -> LayoutJson.parse(reply.fields)?.let { LayoutOutcome.ok(it) }
                ?: LayoutOutcome.error("bad_reply")
            reply.error == "unknown_method" -> LayoutOutcome.error("unknown_method", permanent = true)
            else -> LayoutOutcome.error(reply.error ?: "failed")
        }
        val doc = outcome.doc
        Log.i(
            LOG_TAG,
            "layout.get -> " + if (doc != null) {
                "${doc.widgets.size} widget(s) " +
                    doc.widgets.joinToString("; ") { "${it.kind}@${it.x},${it.y} ${it.w}x${it.h}" }
            } else {
                "error ${outcome.error}" + if (outcome.permanent) " (permanent)" else ""
            },
        )
        return outcome
    }

    override suspend fun set(doc: LayoutDoc): LayoutDoc? {
        val echoed = api.layoutSet(doc)
        Log.i(
            LOG_TAG,
            "layout.set sent ${doc.widgets.size} widget(s) -> " +
                (echoed?.let { "accepted ${it.widgets.size} widget(s)" } ?: "REFUSED"),
        )
        return echoed
    }

    override suspend fun reset(): Boolean {
        val ok = api.layoutReset().ok
        Log.i(LOG_TAG, "layout.reset -> ${if (ok) "cleared" else "failed"}")
        return ok
    }
}

/** Where the store stands between the app and one unit's stored layout. */
sealed interface WidgetLayoutState {
    /** Nothing fetched this link; [WidgetLayoutStore.exportJson] must fetch first. */
    data object Unsynced : WidgetLayoutState

    /** A `layout.get` is in flight. */
    data object Loading : WidgetLayoutState

    /**
     * The unit's document, adopted whole from its last `layout.get` or
     * `layout.set` echo. [stored] is false only for a unit that has never been
     * told a layout — widget mode is drawing a derived starter, and the editor's
     * "use current classic layout" offer is about to make that permanent.
     */
    data class Loaded(val doc: LayoutDoc, val stored: Boolean) : WidgetLayoutState

    /** Every fetch attempt failed. A previous [Loaded] doc is kept for the editor. */
    data class Unavailable(val error: String, val last: LayoutDoc?) : WidgetLayoutState
}

/**
 * The process-wide widget layout store.
 *
 * [sync] is what a link-up calls; it retries the same way the weather feed does
 * — three tries, ten seconds apart — because a unit that has just come up is
 * busy and one dropped `layout.get` should not leave the editor showing nothing.
 */
class WidgetLayoutStore(
    private val unit: LayoutUnit,
    /** Injected so the retry ladder is testable without sleeping. */
    private val delayMs: suspend (Long) -> Unit = { kotlinx.coroutines.delay(it) },
) {

    companion object {
        /** Same ladder as the weather feed: three tries, ten seconds apart. */
        const val RETRY_DELAY_MS = 10_000L
        const val MAX_ATTEMPTS = 3
    }

    /** One fetch at a time; concurrent [sync] calls fold into the running one. */
    private val fetchMutex = Mutex()

    /** Writes wait for each other and for a fetch, but never fold away. */
    private val writeMutex = Mutex()

    private val _state = MutableStateFlow<WidgetLayoutState>(WidgetLayoutState.Unsynced)
    val state: StateFlow<WidgetLayoutState> = _state.asStateFlow()

    /** The document last confirmed by the unit, if any. */
    val doc: LayoutDoc?
        get() = when (val s = _state.value) {
            is WidgetLayoutState.Loaded -> s.doc
            is WidgetLayoutState.Unavailable -> s.last
            else -> null
        }

    /**
     * Fetch once per link-up, retrying like the weather feed. Concurrent calls
     * fold into the running one; a failure keeps any previously adopted document
     * in [state] so the editor can still open on something honest.
     */
    suspend fun sync() {
        if (!fetchMutex.tryLock()) return
        try {
            // Snapshot before the state moves to Loading: a failed fetch keeps
            // whatever this store last believed, and read *after* the move it
            // would always be null.
            val previous = doc
            _state.value = WidgetLayoutState.Loading
            var lastError = "timeout"
            for (attempt in 1..MAX_ATTEMPTS) {
                if (attempt > 1) delayMs(RETRY_DELAY_MS)
                val outcome = try {
                    unit.get()
                } catch (e: Exception) {
                    LayoutOutcome.error("link_threw")
                }
                outcome.doc?.let {
                    // A unit that has nothing stored answers a valid empty document;
                    // "stored" is not in the payload, so the state says true for the
                    // document we can actually see. The editor learns "no layout yet"
                    // from widgets.isEmpty(), which is the same fact.
                    _state.value = WidgetLayoutState.Loaded(it, stored = true)
                    return
                }
                lastError = outcome.error ?: "failed"
                // A unit that has no `layout.get` will never have one this link; the
                // ladder is for a unit that is merely busy, not one that is mute.
                if (outcome.permanent) break
            }
            _state.value = WidgetLayoutState.Unavailable(lastError, previous)
        } finally {
            fetchMutex.unlock()
        }
    }

    /**
     * Push an edited document and adopt the unit's echo. Null when the link
     * failed or the unit answered with nothing parseable; state keeps the old
     * document in that case — an unconfirmed save is not a save.
     */
    suspend fun save(newDoc: LayoutDoc): LayoutDoc? {
        writeMutex.withLock {
            val echoed = try {
                unit.set(newDoc)
            } catch (e: Exception) {
                null
            } ?: return null
            _state.value = WidgetLayoutState.Loaded(echoed, stored = true)
            return echoed
        }
    }

    /**
     * Forget the stored layout on the unit. The unit then re-derives a starter
     * document from the classic dashboard the next time widget mode draws, which
     * is the firmware's contract, not this app's guess — hence plain Unsynced:
     * whatever is on the screen now is no longer described here.
     */
    suspend fun reset(): Boolean {
        writeMutex.withLock {
            val ok = try {
                unit.reset()
            } catch (e: Exception) {
                false
            }
            if (ok) _state.value = WidgetLayoutState.Unsynced
            return ok
        }
    }

    /**
     * The layout for a config backup, as JSON text — or null when there is no
     * document to carry. [fetchIfNeeded] tries one round trip first (a backup
     * opened minutes after a link-up still has the fetched document; a restore
     * straight onto a fresh link does not).
     */
    suspend fun exportJson(fetchIfNeeded: Boolean = true): String? {
        if (fetchIfNeeded && _state.value is WidgetLayoutState.Unsynced) sync()
        return doc?.let { LayoutJson.encodeText(it) }
    }

    /**
     * Put a backup's layout back: sanitize on the unit (via `layout.set`) rather
     * than trusting the file, and adopt the echo like every other write path.
     */
    suspend fun apply(parsed: LayoutDoc): Boolean = save(parsed) != null
}

/**
 * One store for the whole process, same shape as `WeatherRuntime`: the editor,
 * the settings tab and a config backup all read the same fetched document, and
 * a per-screen store would ask the unit the same question twice.
 */
object WidgetLayoutRuntime {

    @Volatile
    private var instance: WidgetLayoutStore? = null

    fun store(context: Context): WidgetLayoutStore =
        instance ?: synchronized(this) {
            instance ?: WidgetLayoutStore(BleLayoutUnit(BleApi(BleRuntime.link(context))))
                .also { instance = it }
        }
}
