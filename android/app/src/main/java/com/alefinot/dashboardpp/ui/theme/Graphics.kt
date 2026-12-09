package com.alefinot.dashboardpp.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive

/**
 * The app's graphics quality vocabulary: what a tier means, how the owner's profile and
 * overrides resolve into one, and the single place the resolved answer lives.
 *
 * The maintainer asked for graphics settings that keep the app smooth on low-end hardware
 * without sacrificing quality on high-end (2026-12-09). The answer is a ladder of three
 * tiers over five knobs, each knob gating one cost centre the app already pays:
 *
 * - [GraphicsQuality.shadows] — the glass shadow and gradient highlight layers every
 *   shelf and card draws ([hudGlass], [hudCard]); the biggest static overdraw there is.
 * - [GraphicsQuality.glides] — the continuous figure glide ([com.alefinot.dashboardpp.ui.components.flowSpec])
 *   and with it the gauge needle, which rides the same spec; off, every figure snaps.
 * - [GraphicsQuality.charts] — the trend chart's envelope resolution: one bucket per
 *   pixel of plot, or one per two (see `TrendChart`).
 * - [GraphicsQuality.chrome] — the map's scrim and vignette wash (`MapGroundOverlay`).
 * - [GraphicsQuality.memoryTiles] — osmdroid's in-memory tile cache count.
 *
 * The tiers differ by one decision each, so the ladder reads as a story: BALANCED is HIGH
 * without the shadows; LOW is BALANCED without the motion and the wash, on halved charts
 * and leaner tile memory. HIGH is today's drawing, untouched.
 */
enum class GraphicsTier { HIGH, BALANCED, LOW }

/**
 * The resolved bundle every drawing surface reads — never the profile, never the tier
 * alone. A consumer asks one question ("may I draw this?") and gets one boolean or one
 * count; the profile-to-knob arithmetic happens once, here, and is tested there.
 */
data class GraphicsQuality(
    val shadows: Boolean,
    val glides: Boolean,
    val charts: Boolean,
    val chrome: Boolean,
    /** osmdroid's memory tile cache count; the library default is 9. */
    val memoryTiles: Int,
)

/**
 * The owner-facing catalogue and the pure resolution rules: profile id → tier, tier →
 * quality, and the override pass that forces individual knobs on top.
 *
 * Nothing here touches Android or storage — the store (`RecorderSettings`) keeps the raw
 * rows and hands them over, and [GraphicsRuntime] is the only thing that holds state.
 * That split is what lets the whole resolution be tested with plain JVM asserts.
 */
object GraphicsProfiles {

    /** One row of the settings dropdown: the id the store keeps, and the words on screen. */
    data class Option(val id: String, val label: String, val note: String)

    /**
     * The profile ids. [ID_AUTO] is the shipped default and the one id that resolves to no
     * tier — it lets the runtime ladder move. The store keeps these as plain strings
     * (`RecorderSettings` does not import this file); an id this build does not know is
     * not an error and reads as AUTO, the same tolerance the map ground picker has.
     */
    const val ID_AUTO = "auto"
    const val ID_HIGH = "high"
    const val ID_BALANCED = "balanced"
    const val ID_LOW = "low"

    /** The dropdown's rows, in the order the owner meets them. */
    val ALL = listOf(
        Option(
            ID_AUTO, "Auto",
            "Starts at full quality and steps down only if the phone cannot hold the frames.",
        ),
        Option(
            ID_HIGH, "High",
            "Everything on: glass effects, figure glides, full chart detail, map wash.",
        ),
        Option(
            ID_BALANCED, "Balanced",
            "No glass shadows; everything else on.",
        ),
        Option(
            ID_LOW, "Low",
            "No shadows, no figure glides, reduced charts and map wash; the lightest tile memory.",
        ),
    )

    /** The tier a profile id pins, or null for AUTO (and for an id this build never knew). */
    fun tierOf(id: String): GraphicsTier? = when (id) {
        ID_HIGH -> GraphicsTier.HIGH
        ID_BALANCED -> GraphicsTier.BALANCED
        ID_LOW -> GraphicsTier.LOW
        else -> null
    }

    /** True while the owner's profile leaves the ladder free to move. */
    fun isAuto(id: String): Boolean = tierOf(id) == null

    /** What each tier costs and keeps. The numbers osmdroid starts with are the middle row. */
    fun qualityFor(tier: GraphicsTier): GraphicsQuality = when (tier) {
        GraphicsTier.HIGH -> GraphicsQuality(
            shadows = true, glides = true, charts = true, chrome = true, memoryTiles = 24,
        )
        GraphicsTier.BALANCED -> GraphicsQuality(
            shadows = false, glides = true, charts = true, chrome = true, memoryTiles = 9,
        )
        GraphicsTier.LOW -> GraphicsQuality(
            shadows = false, glides = false, charts = false, chrome = false, memoryTiles = 6,
        )
    }

    /**
     * The owner's per-knob decisions. A null knob follows the tier; a non-null knob is
     * forced, in either direction, above the tier — an owner who turns figure glides back
     * on at LOW gets them, and one who turns shadows off at HIGH keeps them off.
     */
    data class Overrides(
        val shadows: Boolean? = null,
        val glides: Boolean? = null,
        val charts: Boolean? = null,
        val chrome: Boolean? = null,
    )

    /** Nothing forced — every knob follows the tier. */
    val NONE = Overrides()

    /** The tier's quality with the forced knobs applied. */
    fun apply(quality: GraphicsQuality, overrides: Overrides): GraphicsQuality = quality.copy(
        shadows = overrides.shadows ?: quality.shadows,
        glides = overrides.glides ?: quality.glides,
        charts = overrides.charts ?: quality.charts,
        chrome = overrides.chrome ?: quality.chrome,
    )
}

/**
 * The one place the resolved [GraphicsQuality] lives, read by every drawing surface.
 *
 * The [HudMotion] pattern: the shell collects the owner's rows from the store and writes
 * them in here; consumers read [quality] as Compose state, so a profile pick or an
 * adaptive step recomposes exactly the surfaces that draw differently, with no restart
 * and no second source of truth.
 *
 * The AUTO ladder starts at HIGH — quality parity with the app's previous drawing until
 * a frame clock proves otherwise — and the rung it reached **persists** across
 * AUTO↔manual switches: an owner who drops to LOW by hand and comes back to AUTO returns
 * to the tier the phone last proved it could hold, not to a fresh HIGH it may not hold.
 * The route-only AUTO QUALITY switch made the same promise ("a spent rung is not reset")
 * and the two should not disagree.
 */
object GraphicsRuntime {

    private var profileId = GraphicsProfiles.ID_AUTO
    private var overrides = GraphicsProfiles.NONE
    private var autoTier = GraphicsTier.HIGH

    private val _quality = mutableStateOf(GraphicsProfiles.qualityFor(GraphicsTier.HIGH))

    /** The bundle every drawing surface reads. */
    val quality: GraphicsQuality get() = _quality.value

    /** True while the profile leaves the ladder free to move (AUTO, or an id it never knew). */
    val auto: Boolean get() = GraphicsProfiles.isAuto(profileId)

    /** The tier in force: the owner's pinned one, or wherever the ladder stands. */
    val tier: GraphicsTier
        get() = if (auto) autoTier else GraphicsProfiles.tierOf(profileId) ?: GraphicsTier.HIGH

    /**
     * The shell's write of everything the owner chose. [profile] is the store's raw id and
     * [o] its forced knobs; both may be the shipped defaults before the store has answered.
     */
    fun setInputs(profile: String, o: GraphicsProfiles.Overrides) {
        profileId = profile
        overrides = o
        recompute()
    }

    /**
     * One rung of the ladder, and only under AUTO — a manual profile is the owner's answer
     * and the frame clock has nothing to add to it. At either end of the ladder the call
     * is a no-op, so a caller can fire steps without checking where the ladder stands.
     */
    fun stepAuto(down: Boolean) {
        if (!auto) return
        val next = when {
            down && autoTier != GraphicsTier.LOW -> GraphicsTier.entries[autoTier.ordinal + 1]
            !down && autoTier != GraphicsTier.HIGH -> GraphicsTier.entries[autoTier.ordinal - 1]
            else -> return
        }
        autoTier = next
        recompute()
    }

    private fun recompute() {
        _quality.value = GraphicsProfiles.apply(GraphicsProfiles.qualityFor(tier), overrides)
    }
}

/**
 * When the AUTO ladder may move: timestamps in, one step out.
 *
 * The arithmetic is the route watcher's (`ui/map/AdaptiveQuality.kt`, same floor, same
 * warm-up, same one-step-per-window rule) with the second direction the app-wide tier
 * needs — and the two directions are deliberately not symmetric:
 *
 * - **Down** is cheap to earn: two whole seconds below [LOW_FPS] after the warm-up. A
 *   page that cannot draw is a page the owner is watching stutter, and it should not
 *   have to stutter for long before the app answers.
 * - **Up** is expensive to earn: five whole seconds at or above [HIGH_FPS]. A phone that
 *   merely had one busy minute — a tile storm, a GC run, the camera moving — has not
 *   proved it can hold the next tier; staying one rung low costs less than stepping up
 *   onto jank the moment the evidence thins.
 * - A **cooldown** after every step, either direction: the frames right after a change
 *   belong to the change (a newly enabled shadow costs a beat to settle), and a ladder
 *   that can step every second is a ladder the eye can see moving.
 *
 * Kept apart from the composable that feeds it — the same reasoning as
 * [com.alefinot.dashboardpp.ui.map.FrameRateWatcher] — so the rule is tested with
 * timestamps instead of a phone's mood.
 */
class TierWatcher(
    private val lowFps: Double = LOW_FPS,
    private val highFps: Double = HIGH_FPS,
    private val warmupMs: Long = WARMUP_MS,
    private val windowMs: Long = WINDOW_MS,
    private val downStrikes: Int = DOWN_STRIKES,
    private val upStrikes: Int = UP_STRIKES,
    private val cooldownMs: Long = COOLDOWN_MS,
) {
    /** What a closed window earned. [NONE] is the common answer; a step is rare. */
    enum class Step { NONE, DOWN, UP }

    private var firstFrameNs = Long.MIN_VALUE
    private var windowStartNs = 0L
    private var frames = 0
    private var slowWindows = 0
    private var fastWindows = 0
    private var cooldownUntilNs = 0L

    /**
     * @return the step this frame's window closed with, or [Step.NONE]. One step per
     *   closed window, never both directions in the same window, and never inside the
     *   cooldown — a caller can act on a non-[Step.NONE] answer without throttling itself.
     */
    fun onFrame(nowNs: Long): Step {
        if (firstFrameNs == Long.MIN_VALUE) {
            // The first callback only starts the clock: it is not a frame the page drew.
            firstFrameNs = nowNs
            windowStartNs = nowNs
            frames = 0
            return Step.NONE
        }
        frames++
        val windowMsElapsed = (nowNs - windowStartNs) / NANOS_PER_MS
        if (windowMsElapsed < windowMs) return Step.NONE

        // A window that opens inside the warm-up is thrown away whole rather than measured
        // from a moment nothing had settled yet: the app's first seconds are a splash, a
        // map framing and an entrance, none of which is the page's drawing cost.
        val counting = windowStartNs - firstFrameNs >= warmupMs * NANOS_PER_MS
        val fps = frames * 1_000.0 / windowMsElapsed
        frames = 0
        windowStartNs = nowNs
        if (!counting) {
            slowWindows = 0
            fastWindows = 0
            return Step.NONE
        }

        // Inside the cooldown the windows are still counted, but the evidence they hold
        // is discarded: after a step, only fresh seconds can move the ladder again.
        if (nowNs < cooldownUntilNs) {
            slowWindows = 0
            fastWindows = 0
            return Step.NONE
        }

        if (fps < lowFps) {
            slowWindows++
            fastWindows = 0
        } else if (fps >= highFps) {
            fastWindows++
            slowWindows = 0
        } else {
            // Between the two thresholds is neither evidence: a page at 30 fps is holding
            // fine and has not proved smoothness. Both runs reset.
            slowWindows = 0
            fastWindows = 0
        }

        if (slowWindows >= downStrikes) {
            slowWindows = 0
            fastWindows = 0
            cooldownUntilNs = nowNs + cooldownMs * NANOS_PER_MS
            return Step.DOWN
        }
        if (fastWindows >= upStrikes) {
            slowWindows = 0
            fastWindows = 0
            cooldownUntilNs = nowNs + cooldownMs * NANOS_PER_MS
            return Step.UP
        }
        return Step.NONE
    }

    companion object {
        /** The floor the route watcher uses, and the app-wide tier's: below it, a step. */
        const val LOW_FPS = 20.0

        /** "Smooth enough to earn the next tier back" — a phone at 60 Hz clears it easily. */
        const val HIGH_FPS = 45.0

        /** The app's first seconds are not its drawing cost (same rule as the route watcher). */
        const val WARMUP_MS = 2_000L

        /** How long one FPS reading covers. */
        const val WINDOW_MS = 1_000L

        /** Consecutive slow windows before a step down (the route watcher's two). */
        const val DOWN_STRIKES = 2

        /** Consecutive fast windows before a step up — harder to earn than a step down. */
        const val UP_STRIKES = 5

        /** Silence after any step, either direction: the change itself settles first. */
        const val COOLDOWN_MS = 10_000L

        private const val NANOS_PER_MS = 1_000_000L
    }
}

/**
 * Feeds the shell's frame clock to the ladder while AUTO is in force.
 *
 * The loop reads the frame clock rather than a timer because the frame clock is what a
 * dropped frame *is*: a slow draw delays the next callback, so a second of wall-clock
 * with nineteen callbacks in it is a page drawing at nineteen frames per second — and a
 * page drawing nothing at all (screen off, nothing invalidating) simply measures nothing,
 * which is the correct reading of "no evidence either way".
 *
 * Dormant unless [auto]: a pinned profile is the owner's answer and the clock has nothing
 * to add to it. Same shape as the route detail page's driver
 * ([com.alefinot.dashboardpp.ui.map.rememberAdaptiveRouteLevel]); the two watch different
 * things and are deliberately not merged — one steps a route's rung, this steps the
 * app-wide tier.
 */
@Composable
fun GraphicsTierWatchDriver(auto: Boolean) {
    LaunchedEffect(auto) {
        if (!auto) return@LaunchedEffect
        val watcher = TierWatcher()
        // The first callback only starts the clock: it is not a frame the page drew.
        watcher.onFrame(withFrameNanos { it })
        while (isActive) {
            val frame = withFrameNanos { it }
            when (watcher.onFrame(frame)) {
                TierWatcher.Step.DOWN -> GraphicsRuntime.stepAuto(down = true)
                TierWatcher.Step.UP -> GraphicsRuntime.stepAuto(down = false)
                TierWatcher.Step.NONE -> Unit
            }
        }
    }
}