package com.alefinot.dashboardpp.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The graphics resolution, end to end but for the phone: which tier a profile pins, what
 * each tier costs, and how the owner's forced knobs land on top.
 *
 * The runtime part ([GraphicsRuntime]) is Compose state on purpose — the same pattern
 * `HudMotion` uses — and snapshot state works on plain JVM, so the ladder's rules (the
 * starting rung, the step, the persistence across AUTO↔manual switches) are tested here
 * with the same asserts as the pure catalogue. When the frame clock's half of the story
 * is tested, it is `TierWatcherTest`'s job: timestamps in, steps out.
 */
class GraphicsProfilesTest {

    @Test
    fun theCataloguePinsTheRightTierAndToleratesTheUnknown() {
        assertEquals(GraphicsTier.HIGH, GraphicsProfiles.tierOf(GraphicsProfiles.ID_HIGH))
        assertEquals(GraphicsTier.BALANCED, GraphicsProfiles.tierOf(GraphicsProfiles.ID_BALANCED))
        assertEquals(GraphicsTier.LOW, GraphicsProfiles.tierOf(GraphicsProfiles.ID_LOW))
        // AUTO is the id that leaves the ladder free, and an id this build never knew must
        // read the same way — a stale row from a future build cannot brick the drawing.
        assertNull(GraphicsProfiles.tierOf(GraphicsProfiles.ID_AUTO))
        assertNull(GraphicsProfiles.tierOf("something-from-the-future"))
        assertTrue(GraphicsProfiles.isAuto(GraphicsProfiles.ID_AUTO))
        assertTrue(GraphicsProfiles.isAuto("something-from-the-future"))
        assertFalse(GraphicsProfiles.isAuto(GraphicsProfiles.ID_LOW))
    }

    @Test
    fun theTiersCostWhatTheTableSays() {
        val high = GraphicsProfiles.qualityFor(GraphicsTier.HIGH)
        assertTrue(high.shadows && high.glides && high.charts && high.chrome)
        val balanced = GraphicsProfiles.qualityFor(GraphicsTier.BALANCED)
        // BALANCED is HIGH minus the shadows, one decision at a time.
        assertFalse(balanced.shadows)
        assertTrue(balanced.glides && balanced.charts && balanced.chrome)
        val low = GraphicsProfiles.qualityFor(GraphicsTier.LOW)
        assertFalse(low.shadows)
        assertFalse(low.glides)
        assertFalse(low.charts)
        assertFalse(low.chrome)
        // The tile memory ladder: leaner than the osmdroid default (9) at the bottom,
        // above it at the top.
        assertTrue(low.memoryTiles < 9)
        assertEquals(9, balanced.memoryTiles)
        assertTrue(high.memoryTiles > 9)
    }

    @Test
    fun aNullKnobFollowsTheTierAndAForcedOneWinsBothWays() {
        val low = GraphicsProfiles.qualityFor(GraphicsTier.LOW)
        val high = GraphicsProfiles.qualityFor(GraphicsTier.HIGH)

        // Nothing forced: the tier's answer, untouched.
        assertEquals(low, GraphicsProfiles.apply(low, GraphicsProfiles.NONE))

        // Forced back on above a tier that dropped it.
        val glidingLow = GraphicsProfiles.apply(low, GraphicsProfiles.Overrides(glides = true))
        assertTrue(glidingLow.glides)
        assertFalse(glidingLow.shadows) // the other knobs still follow the tier

        // Forced off above a tier that keeps it.
        val shadowlessHigh = GraphicsProfiles.apply(high, GraphicsProfiles.Overrides(shadows = false))
        assertFalse(shadowlessHigh.shadows)
        assertTrue(shadowlessHigh.glides)
    }

    @Test
    fun theRuntimeStartsAtHighAndFollowsTheOwnersProfile() {
        val runtime = freshRuntime()
        // The shipped state: AUTO, nothing forced — which is today's drawing, HIGH.
        assertEquals(GraphicsTier.HIGH, runtime.tier)
        assertEquals(GraphicsProfiles.qualityFor(GraphicsTier.HIGH), runtime.quality)
        assertTrue(runtime.auto)

        runtime.setInputs(GraphicsProfiles.ID_LOW, GraphicsProfiles.NONE)
        assertEquals(GraphicsTier.LOW, runtime.tier)
        assertEquals(GraphicsProfiles.qualityFor(GraphicsTier.LOW), runtime.quality)
        assertFalse(runtime.auto)
    }

    @Test
    fun theLadderStepsOneRungAtATimeAndStopsAtTheEnds() {
        val runtime = freshRuntime()
        runtime.setInputs(GraphicsProfiles.ID_AUTO, GraphicsProfiles.NONE)

        runtime.stepAuto(down = true)
        assertEquals(GraphicsTier.BALANCED, runtime.tier)
        runtime.stepAuto(down = true)
        assertEquals(GraphicsTier.LOW, runtime.tier)
        // The bottom of the ladder holds: a third step changes nothing.
        runtime.stepAuto(down = true)
        assertEquals(GraphicsTier.LOW, runtime.tier)

        runtime.stepAuto(down = false)
        assertEquals(GraphicsTier.BALANCED, runtime.tier)
        runtime.stepAuto(down = false)
        assertEquals(GraphicsTier.HIGH, runtime.tier)
        // And the top holds the same way.
        runtime.stepAuto(down = false)
        assertEquals(GraphicsTier.HIGH, runtime.tier)
    }

    @Test
    fun overridesRideWhicheverTierIsInForce() {
        val runtime = freshRuntime()
        runtime.setInputs(
            GraphicsProfiles.ID_LOW,
            GraphicsProfiles.Overrides(glides = true, chrome = false),
        )
        assertTrue(runtime.quality.glides)
        assertFalse(runtime.quality.chrome)

        // A manual profile ignores the ladder entirely ...
        runtime.setInputs(GraphicsProfiles.ID_HIGH, GraphicsProfiles.NONE)
        assertEquals(GraphicsTier.HIGH, runtime.tier)
        runtime.stepAuto(down = true)
        assertEquals("a manual profile is the owner's answer", GraphicsTier.HIGH, runtime.tier)
    }

    @Test
    fun theLadderRungPersistsAcrossManualSwitches() {
        val runtime = freshRuntime()
        runtime.setInputs(GraphicsProfiles.ID_AUTO, GraphicsProfiles.NONE)
        runtime.stepAuto(down = true)
        runtime.stepAuto(down = true)
        assertEquals(GraphicsTier.LOW, runtime.tier)

        // The owner drops to BALANCED by hand, then comes back to AUTO: the phone gets the
        // rung it last proved, not a fresh HIGH it may not hold (the route AUTO QUALITY
        // switch's promise — a spent rung is not reset).
        runtime.setInputs(GraphicsProfiles.ID_BALANCED, GraphicsProfiles.NONE)
        assertEquals(GraphicsTier.BALANCED, runtime.tier)
        runtime.setInputs(GraphicsProfiles.ID_AUTO, GraphicsProfiles.NONE)
        assertEquals(GraphicsTier.LOW, runtime.tier)
    }

    /**
     * [GraphicsRuntime] is a process-wide object and these tests must not share its state,
     * so every test starts from a known one by walking it back: AUTO, nothing forced, the
     * ladder at its top.
     */
    private fun freshRuntime(): GraphicsRuntime {
        GraphicsRuntime.setInputs(GraphicsProfiles.ID_AUTO, GraphicsProfiles.NONE)
        while (GraphicsRuntime.tier != GraphicsTier.HIGH) GraphicsRuntime.stepAuto(down = false)
        return GraphicsRuntime
    }
}