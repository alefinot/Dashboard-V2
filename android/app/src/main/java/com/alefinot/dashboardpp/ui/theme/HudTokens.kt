package com.alefinot.dashboardpp.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shape and motion taken from the ESP Web UI's CSS, so the native screens and the
 * WebView page are built from one set of numbers instead of two that happen to
 * look alike. Each entry names the rule it came from.
 *
 * There is no elevation scale: the page has exactly two shadows
 * (`--card-shadow` 0 8px 32px on a card, `box-shadow: 0 2px 8px` on a button), and
 * they are the `elevation` arguments of `hudGlass` and `HudButton`. The touch
 * target sizes are Android's, not the page's - see `HudToggle`.
 */
/**
 * Android's touch-target floor, not the page's: the Web UI is clicked with a mouse,
 * and its `.card button` is 9 px of padding around 13 px of text. On a phone mounted
 * at the bars that is a target the rider has to look at to hit, so every control the
 * app draws grows to this without its drawing changing size (the visual box stays
 * the page's; the clickable box around it reaches 48 dp).
 */
object HudTouch {
    /** Material's minimum touch target. */
    val Min = 48.dp

    /**
     * What a button is drawn at. The maintainer had the app's buttons brought down from
     * [Min] on 2026-11-08 — *"the buttons are too tall"* — after the same instruction had
     * already returned the settings steppers to the page's 30 dp squares.
     *
     * 36 dp is the page's own height with a floor under it: 9 px of vertical padding around
     * 13 px of label is ~31 dp, so the button is drawn as `button` draws it and the box is
     * lifted only far enough that it cannot collapse when a label wraps or a style changes.
     * Two steps down from Material's 48, one step above the ± steppers, and the reason the
     * ESP setup page's four action buttons and a vehicle card's three now sit inside a phone
     * screenful instead of below it.
     *
     * Not every control follows it. A toggle's hit box and a settings row's `reset` stay at
     * [Min], because those grow *silently* — their drawing is 18 dp and 18 dp, so the extra
     * height buys reach without costing the page a line. A button's height is its drawing.
     */
    val Button = 36.dp
}

object HudRadius {
    /** `.card`, `.perf-card`, `#msg`, `button`: border-radius 8px. */
    val Card = 8.dp
    /** `.confirm-dialog`, `details`: 12px. */
    val Overlay = 12.dp
    /** `#searchBar`, `.acc-collapser`: 10px. */
    val Row = 10.dp
    /** `input[type=text|number]`, `select`: 6px. */
    val Field = 6.dp
    /** `.ip-banner`: pill. */
    val Pill = 30.dp
    /** `.adv-switch` track: 18px tall, radius 9px. */
    val Toggle = 9.dp

    val CardShape = RoundedCornerShape(Card)
    val OverlayShape = RoundedCornerShape(Overlay)
    val RowShape = RoundedCornerShape(Row)
    val FieldShape = RoundedCornerShape(Field)
    val PillShape = RoundedCornerShape(Pill)
}

/**
 * The spacing scale the Web UI actually uses. Its CSS repeats four numbers over and
 * over - 8 px inside a card, 12 px in a `.form-row`, 16 px of page gutter, 24 px
 * between panels - and the app had been writing those (and a dozen one-off values
 * next to them) as literals in 20 files. Names, not new numbers: the ladder is the
 * page's, and nothing here is allowed to invent a step between two of these.
 *
 * `Gap` is what a `Row`/`Column` of siblings uses; `Tile` is the padding inside a
 * `.card`; `Page` is `HudPage.Gutter`, repeated here so a caller that already imports
 * the theme needs one import.
 */
object HudSpace {
    /** Hairline separation - `.perf-row`'s 3 px rounded up to the app's 4. */
    val Hair = 4.dp

    /** The gap between two siblings in a strip or a row of controls. */
    val Gap = 8.dp

    /** `.form-row { gap: 12px }` and `.perf-card { padding: 12px }`. */
    val Tile = 12.dp

    /** `.main-content { padding: 16px 12px }` - the app's page gutter. */
    val Page = 16.dp

    /** The gap between two panels, and a dialog's content padding. */
    val Panel = 24.dp

    /** One step of the stagger a list uses as it arrives. */
    val Stack = 6.dp
}

/**
 * The Web UI's motion vocabulary: one easing curve everywhere
 * (`cubic-bezier(.16, 1, .3, 1)` - a strong ease-out that arrives fast and settles
 * slowly), and durations chosen for a phone rather than a desktop page: a 0.28 s
 * arrival, 0.16-0.22 s for controls, 0.5 s for a bar that changes width. The page's
 * original 0.5 s entrance and 0.8 s bar were written for a page being loaded once;
 * on a device that changes tabs every few seconds they read as hesitation.
 * Compose honours the system "animator duration scale", so turning animations off in
 * Developer Options turns all of this off with no code here.
 */
object HudMotion {
    /** `cubic-bezier(0.16, 1, 0.3, 1)` - used by every transition in the page. */
    val Standard = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

    /** CSS `ease`, which is what the page uses for its plain property transitions. */
    val Ease = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

    /** `animation: pageFadeIn`, retimed from 0.5 s to a phone's 0.28 s. */
    const val ENTRANCE_MS = 280

    /** `.confirm-dialog`, `button:hover/active`: 0.25 s on the page, 0.2 s here. */
    const val SHORT_MS = 200

    /** border/colour transitions on inputs, selects, `.form-row button`. */
    const val CONTROL_MS = 220

    /** `.adv-switch` and `.reset-btn`: 0.2 s on the page, 0.16 s here. */
    const val SWITCH_MS = 160

    /**
     * A button's press-in. The page's `:active` transition is 0.25 s, which on glass
     * reads as the control hesitating under the finger; the press has to be on the
     * next frame and the release can take its time.
     */
    const val PRESS_MS = 90

    /**
     * The app's own motion switch, mirrored here from the app's preferences (see
     * ConnectedTabs, which collects `RecorderSettings.motionEnabled` into it) so the
     * theme can read a flag without owning a store. It is a Compose state object on
     * purpose: flipping it recomposes the callers that read `enabled`, so the switch
     * takes effect on the next thing the user touches rather than on the next
     * restart.
     *
     * The system's animator duration scale needs no code here: Compose multiplies
     * every duration it runs by `MotionDurationScale`, which is that setting
     * (androidx's changelog for compose-ui 1.2.0-alpha05 records the change), so a
     * device with animation scale turned off already stops here.
     */
    private val _prefEnabled = mutableStateOf(true)

    /** Motion the app may use: the user's switch. */
    val enabled: Boolean get() = _prefEnabled.value

    /** Written by the screen that collects the preference (see ConnectedTabs). */
    fun setPrefEnabled(on: Boolean) {
        if (_prefEnabled.value != on) _prefEnabled.value = on
    }

    /**
     * The tab pill travelling between labels, and the pager travelling with it.
     * Short enough that a tap lands before the eye expects the page to have moved;
     * long enough that the two pages are legible on the way.
     */
    const val TAB_MS = 240

    /**
     * A distant tab tap fades the page area out before the pager cuts to the target,
     * then lets the arriving page's own entrance bring the content back while the
     * bar's sheet finishes travelling. This is only the leaving half: a cut is never
     * a flash, and the two halves still read as one move because this is short.
     */
    const val FADE_OUT_MS = 100

    /** `pageFadeIn`: the 8px rise that comes with every entrance on the page. */
    const val RISE_DP = 8

    /** `.perf-bar-fill`: `transition: width 0.8s ease`, shortened to 0.5 s. */
    const val BAR_MS = 500

    /** `#sel-panel`: `animation: selFadeIn 0.15s ease-out`. */
    const val REVEAL_MS = 150

    /**
     * Stagger between list rows arriving for the first time. The page has no
     * staggered list (its panels appear whole), so this is the app's own number,
     * chosen small enough that a nine-row wall settles inside one page entrance.
     */
    const val STAGGER_MS = 18

    /**
     * How long a gauge figure takes to travel to a new value. The page has no
     * gauge, so this number is ours; it sits between the page's two live-motion
     * rules - 0.3 s for a control, 0.8 s for `.perf-bar-fill` changing width - so a
     * value arriving once a second never snaps and is never still moving when the
     * next sample lands. Nothing here loops: the arc is idle between samples.
     */
    const val GAUGE_MS = 300
}

/**
 * The page's gradients, written the way the CSS writes them (135deg runs from the
 * top-left corner to the bottom-right, which is what Compose's default linear
 * gradient does across the same box).
 */
object HudBrushes {
    /** `button` - the default action, `linear-gradient(135deg, rgba(0,229,255,.15), rgba(41,121,255,.25))`. */
    val button: Brush by lazy {
        Brush.linearGradient(listOf(Color(0x2600E5FF), Color(0x402979FF)))
    }

    /** `button:hover` - the brightened state, and the one a touch press uses. */
    val buttonActive: Brush by lazy {
        Brush.linearGradient(listOf(Color(0x4D00E5FF), Color(0x732979FF)))
    }

    /** `.btn-secondary` - a flat fill, `rgba(30,41,59,.7)`, not a gradient. */
    val secondary = Color(0xB31E293B)

    /** `.btn-warning`. */
    val warning: Brush by lazy {
        Brush.linearGradient(listOf(Color(0x33FF9100), Color(0x4DD84315)))
    }

    /** `.btn-danger`. */
    val danger: Brush by lazy {
        Brush.linearGradient(listOf(Color(0x33FF1744), Color(0x4CC62828)))
    }

    /**
     * `h2`: `background: linear-gradient(135deg, #ffffff 30%, #00e5ff)` with
     * `background-clip: text`. Applied as a text brush, Compose resolves the
     * offsets against the text layout's own bounds - the same box the CSS paints
     * the gradient into. White holds to 30% the way the CSS stop does.
     */
    val title: Brush by lazy {
        Brush.linearGradient(
            0f to HudColors.White,
            0.3f to HudColors.White,
            1f to HudColors.Cyan,
        )
    }
}

/**
 * The page's frosted **overlay** family - `#searchBar`, `.confirm-dialog`,
 * `details` - as Compose draws it: `--bg-card` over black, a 1px `--border-color`
 * hairline, `--card-shadow` (`0 8px 32px rgba(0,0,0,.4)`) and its second half,
 * `inset 0 1px 0 rgba(255,255,255,.05)`, as a light down the inside top edge.
 *
 * `.card` is a different recipe - different fill, fainter hairline, no shadow at
 * all - and lives in `hudCard`. Naming both, instead of one "glass" modifier used
 * everywhere, is what keeps the page's two families distinguishable in the app;
 * the first pass here conflated them and made every card float.
 *
 * `wash` is the colour layer between the fill and the edge treatments - the page
 * stacks `background-color` and `background-image` in that order too.
 *
 * The CSS's `backdrop-filter: blur(12px)` needs `RenderEffect`, API 31+, and the
 * pixels behind the sheet, so it is not drawn here; the translucency, hairline and
 * shadow are what the page contributes over its flat black body, and they are what
 * matches on every Android version.
 *
 * The shadow and the inset highlight are the family's two cost centres, and they are
 * what the graphics tier's *glass effects* knob drops: a shadow is a blur pass over
 * every pixel under the sheet — the most expensive thing a Modifier can draw — and a
 * wall of glass cards each paying for one is exactly what a low-end phone cannot hold.
 * The fill, the wash and the hairline stay at every tier: flat draws, and they are
 * what makes the card read as the page's overlay family at all.
 */
@Composable
fun Modifier.hudGlass(
    shape: Shape = HudRadius.OverlayShape,
    fill: Color = HudColors.Panel,
    borderColor: Color = HudColors.Hairline,
    elevation: Dp = 12.dp,
    highlight: Float = 0.05f,
    wash: Brush? = null,
): Modifier {
    val shadows = GraphicsRuntime.quality.shadows
    return this
        .then(
            if (shadows) {
                Modifier.shadow(elevation, shape, clip = false, ambientColor = HudColors.Shadow, spotColor = HudColors.Shadow)
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(fill)
        .then(if (wash != null) Modifier.background(wash) else Modifier)
        .then(
            if (shadows && highlight > 0f) {
                Modifier.background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = highlight),
                        0.35f to Color.Transparent,
                    ),
                )
            } else {
                Modifier
            },
        )
        .border(1.dp, borderColor, shape)
}

/**
 * `.card`: `rgba(22,30,46,.6)`, a 1px hairline at `rgba(255,255,255,.05)`, 8px
 * corners, 12x14 of padding. No shadow and no inset highlight - the page puts
 * `--card-shadow` on overlays and menus, never on a card, so `elevation 0` here is
 * a reading of the rule, not an omission: a wall of cards each dropping a 32px
 * shadow is not what the page looks like.
 *
 * `.card:hover` brightens the fill to `rgba(26,36,56,.8)` and the hairline to
 * `.12`. There is no hover on a touch screen, so the caller decides what the
 * brightened state means (a selected row, a pressed row) and animates it on the
 * page's own 0.2s, so a change never snaps.
 *
 * A card has no shadow to give up (the page's own rule), so the only thing the
 * graphics tier's *glass effects* knob takes from one is its highlight gradient, for
 * the callers that pass it — the same gradient the overlay family draws, gated by the
 * same knob so the two families never disagree about what "glass" means.
 */
@Composable
fun Modifier.hudCard(
    shape: Shape = HudRadius.CardShape,
    fill: Color = HudColors.CardFill,
    borderColor: Color = HudColors.CardHairline,
    wash: Brush? = null,
    highlight: Float = 0f,
): Modifier {
    val shadows = GraphicsRuntime.quality.shadows
    return this
        .clip(shape)
        .background(fill)
        .then(if (wash != null) Modifier.background(wash) else Modifier)
        .then(
            if (shadows && highlight > 0f) {
                Modifier.background(
                    Brush.verticalGradient(
                        0f to Color.White.copy(alpha = highlight),
                        0.35f to Color.Transparent,
                    ),
                )
            } else {
                Modifier
            },
        )
        .border(1.dp, borderColor, shape)
}
