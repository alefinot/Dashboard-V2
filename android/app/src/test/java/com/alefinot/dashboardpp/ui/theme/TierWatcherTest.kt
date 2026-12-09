package com.alefinot.dashboardpp.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the AUTO ladder may move, in both directions.
 *
 * The same timestamp-driven shape as `FrameRateWatcherTest` — what is checked is the
 * arithmetic, not a phone's mood — with the two rules the app-wide tier adds on top of
 * the route watcher's: stepping **up** costs five smooth seconds where stepping down
 * costs two slow ones (staying low is cheaper than stepping onto jank), and every step
 * is followed by a cooldown in which no step, either direction, can be earned.
 */
class TierWatcherTest {

    /**
     * Feed frames every [stepMs] from [fromMs] to [toMs]; return each step as the time it
     * was asked for paired with its direction, so a test can say "never down" and not
     * merely "never".
     */
    private fun runSteps(
        watcher: TierWatcher,
        fromMs: Long,
        toMs: Long,
        stepMs: Long,
    ): List<Pair<Long, TierWatcher.Step>> {
        val steps = ArrayList<Pair<Long, TierWatcher.Step>>()
        var t = fromMs
        while (t <= toMs) {
            val step = watcher.onFrame(t * NANOS_PER_MS)
            if (step != TierWatcher.Step.NONE) steps.add(t to step)
            t += stepMs
        }
        return steps
    }

    private fun timesOf(steps: List<Pair<Long, TierWatcher.Step>>, want: TierWatcher.Step): List<Long> =
        steps.filter { it.second == want }.map { it.first }

    @Test
    fun aPageThatHoldsSixtyFramesPerSecondNeverStepsDown() {
        val watcher = TierWatcher()

        val steps = runSteps(watcher, fromMs = 0, toMs = 20_000, stepMs = 16)

        // 60 fps can only ever earn the smooth side; the down side is what must never fire.
        assertTrue(
            "a 60 fps page asked for a step down: $steps",
            timesOf(steps, TierWatcher.Step.DOWN).isEmpty(),
        )
        // And the steps it does earn sit at least a cooldown apart.
        for (i in 1 until steps.size) {
            assertTrue(
                "two steps ${steps[i].first - steps[i - 1].first} ms apart — the cooldown leaked",
                steps[i].first - steps[i - 1].first >= TierWatcher.COOLDOWN_MS,
            )
        }
    }

    @Test
    fun theOpeningRampIsNotMeasured() {
        // A page whose first second and a half is a 10 fps slideshow — splash, tiles
        // decoding, the entrance — and then settles. That opening is not the drawing's
        // cost and must not cost the ladder a rung.
        val watcher = TierWatcher()

        val opening = runSteps(watcher, fromMs = 0, toMs = 1_500, stepMs = 100)
        val settled = runSteps(watcher, fromMs = 1_600, toMs = 20_000, stepMs = 16)

        assertTrue("the warm-up asked for a step: $opening", opening.isEmpty())
        // The settled phase runs at 60 fps, so it earns the smooth side — what must not
        // happen is the opening costing the ladder a rung down.
        assertTrue(
            "the opening ramp cost the ladder a rung: $settled",
            timesOf(settled, TierWatcher.Step.DOWN).isEmpty(),
        )
    }

    @Test
    fun aSustainedTenFramesPerSecondStepsDownOnFreshEvidenceOnly() {
        val watcher = TierWatcher()

        val steps = runSteps(watcher, fromMs = 0, toMs = 30_000, stepMs = 100)
        val downs = timesOf(steps, TierWatcher.Step.DOWN)

        // Warm-up, then two slow windows: the first step at 4 s. The cooldown (10 s) then
        // eats the evidence, so the next step needs two *fresh* slow windows: no step can
        // land closer than cooldown + one window after the last.
        assertEquals(4_000L, downs.first())
        for (i in 1 until downs.size) {
            assertTrue(
                "step $i came ${downs[i] - downs[i - 1]} ms after the last — inside the cooldown",
                downs[i] - downs[i - 1] >= TierWatcher.COOLDOWN_MS + TierWatcher.WINDOW_MS,
            )
        }
    }

    @Test
    fun oneSlowSecondIsForgiven() {
        val watcher = TierWatcher()

        val slow = runSteps(watcher, fromMs = 0, toMs = 3_000, stepMs = 100)
        val recovered = runSteps(watcher, fromMs = 3_100, toMs = 20_000, stepMs = 16)

        assertTrue("the first slow window already stepped: $slow", slow.isEmpty())
        // The recovered phase runs at 60 fps and earns the smooth side; the one slow
        // second must not have cost a rung down.
        assertTrue(
            "one slow second cost the ladder a rung: $recovered",
            timesOf(recovered, TierWatcher.Step.DOWN).isEmpty(),
        )
    }

    @Test
    fun aPageAtExactlyTheFloorIsNotPunished() {
        // 20 fps is the expected floor, not a failure: the step is for pages *below* it.
        val watcher = TierWatcher()

        val steps = runSteps(watcher, fromMs = 0, toMs = 12_000, stepMs = 50)

        assertTrue("a page holding exactly 20 fps was stepped: $steps", steps.isEmpty())
    }

    @Test
    fun fiveSmoothSecondsEarnAStepUp() {
        val watcher = TierWatcher()

        // 50 fps (a 20 ms frame), comfortably over the 45 fps "smooth enough" threshold,
        // and on window boundaries so the closes land on whole seconds.
        val steps = runSteps(watcher, fromMs = 0, toMs = 9_000, stepMs = 20)

        // Warm-up two seconds, then five whole smooth seconds: the first step up at 7 s.
        // The run ends at 9 s, inside the cooldown the 7 s step opened, so it is the only one.
        assertEquals(listOf(7_000L to TierWatcher.Step.UP), steps)
    }

    @Test
    fun fourSmoothSecondsAreNotEnough() {
        val watcher = TierWatcher()

        // Stop one window short of the up-strikes: nothing may be earned.
        val steps = runSteps(watcher, fromMs = 0, toMs = 6_900, stepMs = 20)

        assertTrue("four smooth seconds stepped the ladder up: $steps", steps.isEmpty())
    }

    @Test
    fun aMixedWindowResetsBothRuns() {
        // A window that is neither slow nor fast (here 40 fps) is evidence in neither
        // direction: it must break a slow run rather than let the run survive the gap.
        // The schedule is window-aligned — every phase uses a frame grid that lands a
        // frame on each 1000 ms boundary (the 10 ms, 25 ms and 100 ms grids all do), so
        // no window blends two phases and the verdicts below are exact.
        val watcher = TierWatcher()
        val steps = ArrayList<Pair<Long, TierWatcher.Step>>()
        fun feed(fromMs: Long, toMs: Long, stepMs: Long) {
            var t = fromMs
            while (t <= toMs) {
                val step = watcher.onFrame(t * NANOS_PER_MS)
                if (step != TierWatcher.Step.NONE) steps.add(t to step)
                t += stepMs
            }
        }

        feed(0, 2_000, 10)        // warm-up at 100 fps: discarded whole
        feed(2_100, 3_000, 100)   // one slow window: the slow run is 1
        feed(3_025, 5_000, 25)    // two 40 fps windows: neither evidence, the run resets
        feed(5_100, 6_000, 100)   // slow run back to 1
        feed(6_100, 7_000, 100)   // slow run to 2 → the one step down, at 7 s
        feed(7_010, 9_000, 10)    // fast, but inside the cooldown: nothing earned

        val downs = timesOf(steps, TierWatcher.Step.DOWN)
        assertEquals("expected exactly one step down, got $steps", 1, downs.size)
        // Had the 40 fps windows not reset the run, the slow second of [2,3) and the slow
        // second of [5,6) would have paired across the gap and stepped at 6 s; the honest
        // pair only completes after the reset, at 7 s.
        assertEquals(7_000L, downs[0])
        assertTrue(
            "a fast window inside the cooldown earned a step up: $steps",
            timesOf(steps, TierWatcher.Step.UP).isEmpty(),
        )
    }

    @Test
    fun theCooldownBlocksBothDirections() {
        val watcher = TierWatcher()
        // Step down at 4 s (two slow windows after warm-up), then immediately smooth: the
        // five fast seconds that follow fall inside the 10 s cooldown and earn nothing.
        val steps = ArrayList<Pair<Long, TierWatcher.Step>>()
        var t = 0L
        while (t <= 12_000) {
            val step = watcher.onFrame(t * NANOS_PER_MS)
            if (step != TierWatcher.Step.NONE) steps.add(t to step)
            t += if (t < 4_000) 100 else 16
        }

        assertEquals(listOf(4_000L to TierWatcher.Step.DOWN), steps)
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}