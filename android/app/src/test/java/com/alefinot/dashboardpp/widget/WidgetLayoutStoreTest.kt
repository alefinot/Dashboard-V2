package com.alefinot.dashboardpp.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fetch/save/reset ladder, counted from a JVM test — which is why the RPC
 * half is a seam. "One dropped `layout.get` must not leave the editor showing
 * nothing" is a retry policy, and a retry policy nobody counts drifts.
 */
class WidgetLayoutStoreTest {

    private class FakeUnit : LayoutUnit {
        val docs = ArrayDeque<LayoutOutcome?>()
        var setCalls = 0
        var lastSet: LayoutDoc? = null
        var resetOk = true
        var resetCalls = 0

        /** When set, [get] announces itself and waits — a fetch held in flight. */
        var getGate: Pair<suspend () -> Unit, CompletableDeferred<Unit>>? = null
        var getCalls = 0

        override suspend fun get(): LayoutOutcome {
            getCalls++
            getGate?.let { (announce, held) ->
                announce()
                held.await()
            }
            if (docs.isEmpty()) return LayoutOutcome.error("no_more_answers")
            // A null queue entry models a silent link failure (timeout), not an answer.
            return docs.removeFirst() ?: LayoutOutcome.error("timeout")
        }

        override suspend fun set(doc: LayoutDoc): LayoutDoc? {
            setCalls++
            lastSet = doc
            return doc // The unit echoes what it accepted; these fakes accept all.
        }

        override suspend fun reset(): Boolean {
            resetCalls++
            return resetOk
        }
    }

    private fun doc(n: Int) = LayoutDoc(
        widgets = listOf(Widget(Widget.KIND_PANEL, 0, 0, 48 * n, 32 * n)),
    )

    private fun store(unit: LayoutUnit, delays: MutableList<Long> = mutableListOf()) =
        WidgetLayoutStore(unit, delayMs = { delays += it })

    @Test
    fun aLinkUpFetchesAndAdoptsTheDocument() = runBlocking {
        val unit = FakeUnit()
        unit.docs += LayoutOutcome.ok(doc(1))
        val store = store(unit)
        store.sync()
        val state = store.state.value
        assertTrue("state was ${state::class.simpleName}", state is WidgetLayoutState.Loaded)
        assertEquals(1, store.doc!!.widgets.size)
    }

    @Test
    fun aFailedFetchRetriesThreeTimesTenSecondsApart() = runBlocking {
        val unit = FakeUnit()
        unit.docs += null // try 1: timeout
        unit.docs += null // try 2: timeout
        unit.docs += LayoutOutcome.ok(doc(2)) // try 3 lands
        val delays = mutableListOf<Long>()
        val store = store(unit, delays)
        store.sync()
        assertTrue(store.state.value is WidgetLayoutState.Loaded)
        assertEquals(listOf(WidgetLayoutStore.RETRY_DELAY_MS, WidgetLayoutStore.RETRY_DELAY_MS), delays)
    }

    /** A pre-2.1.5 unit answers `unknown_method`; re-asking is asking a mute unit. */
    @Test
    fun aUnitWithoutTheRpcsIsNotRetried() = runBlocking {
        val unit = FakeUnit()
        unit.docs += LayoutOutcome.error("unknown_method", permanent = true)
        val delays = mutableListOf<Long>()
        val store = store(unit, delays)
        store.sync()
        assertTrue(store.state.value is WidgetLayoutState.Unavailable)
        assertEquals("the ladder ran against a unit that cannot answer", emptyList<Long>(), delays)
        assertEquals("unknown_method", (store.state.value as WidgetLayoutState.Unavailable).error)
    }

    @Test
    fun anExhaustedLadderKeepsTheLastGoodDocument() = runBlocking {
        val unit = FakeUnit()
        unit.docs += LayoutOutcome.ok(doc(3))
        val store = store(unit)
        store.sync()
        assertEquals(1, store.doc!!.widgets.size)
        // Next link: nothing answers. The old doc stays visible to the editor.
        store.sync()
        val state = store.state.value
        assertTrue(state is WidgetLayoutState.Unavailable)
        assertEquals(1, (state as WidgetLayoutState.Unavailable).last?.widgets?.size)
        assertEquals(1, store.doc!!.widgets.size)
    }

    /**
     * The unit sanitizes — a saved document is never quite what was sent (a drag
     * that ended off-grid gets snapped, a duplicate element dropped). The store
     * must adopt the echo, not the request, or the editor drifts off the truth.
     */
    @Test
    fun asaveAdoptsTheEchoNotTheRequest() = runBlocking {
        val echoed = LayoutDoc(
            widgets = listOf(Widget(Widget.KIND_PANEL, 8, 4, 200, 100, items = listOf(WidgetItem("speed")))),
        )
        val unit = object : LayoutUnit {
            override suspend fun get() = LayoutOutcome.error("no_answers")
            override suspend fun set(doc: LayoutDoc) = echoed
            override suspend fun reset() = true
        }
        val store = store(unit)
        val sent = LayoutDoc(
            widgets = listOf(Widget(Widget.KIND_PANEL, 7, 4, 200, 100, items = listOf(WidgetItem("speed")))),
        )
        val saved = store.save(sent)
        assertEquals(echoed, saved)
        assertEquals(echoed, store.doc)
    }

    @Test
    fun aFailedSaveChangesNothing() = runBlocking {
        val unit = object : LayoutUnit {
            override suspend fun get() = LayoutOutcome.ok(doc(1))
            override suspend fun set(doc: LayoutDoc): LayoutDoc? = throw IllegalStateException("link fell")
            override suspend fun reset() = false
        }
        val store = store(unit)
        store.sync()
        val before = store.doc
        assertNull(store.save(doc(9)))
        assertEquals(before, store.doc)
        assertFalse(store.reset())
        assertTrue(store.state.value is WidgetLayoutState.Loaded)
    }

    /**
     * After `layout.reset` the unit's screen is a derived starter this app has
     * never seen — and an empty backup would say "carry nothing", which is
     * honest: Unsynced until the next fetch describes the new truth.
     */
    @Test
    fun aResetLeavesNothingBelieved() = runBlocking {
        val unit = FakeUnit()
        unit.docs += LayoutOutcome.ok(doc(1))
        val store = store(unit)
        store.sync()
        assertTrue(store.reset())
        assertTrue(store.state.value is WidgetLayoutState.Unsynced)
        assertNull(store.doc)
        assertNull(store.exportJson(fetchIfNeeded = false))
    }

    @Test
    fun exportFetchesOnlyWhenItHasTo() = runBlocking {
        val unit = FakeUnit()
        unit.docs += LayoutOutcome.ok(doc(1))
        unit.docs += LayoutOutcome.ok(doc(2))
        val store = store(unit)

        // Unsynced: the export pulls once.
        val first = store.exportJson()
        assertTrue(first!!.contains("panel"))
        // Loaded: a second export rides the fetched document, no round trip.
        val second = store.exportJson()
        assertEquals(first, second)
        // The third document in the queue was never read: only one get happened.
        assertEquals(1, unit.docs.size)
    }

    /**
     * A `sync` while another `sync` is in flight folds away instead of
     * double-polling: the editor, a link-up and a backup export can all ask at
     * once, and the unit should answer once. The gate holds the first fetch
     * open so the second call genuinely arrives mid-flight — without a
     * suspension point the coroutines would run one fully, then the other.
     */
    @Test
    fun concurrentFetchesFoldIntoOne() = runBlocking {
        val unit = FakeUnit()
        unit.docs += LayoutOutcome.ok(doc(1))
        val store = store(unit)
        val inside = CompletableDeferred<Unit>()
        val held = CompletableDeferred<Unit>()
        val announce: suspend () -> Unit = { inside.complete(Unit) }
        unit.getGate = announce to held
        var second: Job
        coroutineScope {
            val first = launch { store.sync() }
            inside.await() // first fetch in flight, fetchMutex held
            second = launch { store.sync() }
            held.complete(Unit)
            first.join()
            second.join()
        }
        assertEquals("the unit was asked more than once", 1, unit.getCalls)
        assertTrue("state was ${store.state.value::class.simpleName}",
            store.state.value is WidgetLayoutState.Loaded)
    }
}
