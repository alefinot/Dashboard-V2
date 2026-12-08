package com.alefinot.dashboardpp.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The palette of the ESP's own Web UI, copied from the CSS custom properties that
 * were in `src/webui.html` (`--bg-base`, `--bg-card`, `--border-color`,
 * `--accent-*`, `--text-*`). The app and the page are meant to read as one
 * product, so the values came from the page rather than from a matching guess.
 *
 * The page is deleted (BLE-only firmware), so these values are the surviving copy
 * and this file is now the source of the palette. The line numbers below are where
 * each was read, in the last revision that had the page (recoverable with
 * `git show 7104bf96^:src/webui.html`, the commit before the step 0 cleanup).
 *
 * Since the app UI redesign (`APP-UI-REDESIGN-2026-12-08`) this object is the
 * **dark palette definition**: [HudPalettes.dark] reads every slot from it, and the
 * light palette lives beside it in `Palette.kt`. Screens no longer reference
 * `HudColors` directly - they ask [Hud] for a semantic slot - so this file is read
 * by exactly one consumer, and editing a value here changes the dark theme only.
 *
 * The redesign's step 3 (plan §3.1) refined the values away from the page's: a
 * layered blue-black instead of pure black, solid surfaces instead of translucency,
 * and softened semantics. The page's own numbers are kept in the comments where they
 * still explain a slot's job; the values themselves are the plan's.
 */
object HudColors {
    /** The page body: a blue-black, less halation around the neon on OLED than #000. */
    val Bg = Color(0xFF070B12)
    val BgAlt = Color(0xFF070B12)

    /**
     * `--bg-card` rgba(16,22,34,.75) - the frosted sheet the page puts on its
     * overlays: `#searchBar`, `.confirm-dialog`, `.ip-banner`. It is not the fill
     * of `.card` (see `CardFill` below): the page has two different fills, and
     * only the overlays carry `backdrop-filter: blur(12px)` plus `--card-shadow`.
     * The blur sits on a flat black body, so what is actually visible is the
     * translucency, the hairline and the shadow; `Modifier.hudGlass` reproduces
     * those three, which is what matches - and it works below API 31, where a
     * real blur would not.
     */
    val Panel = Color(0xFF162032)
    /** `.card` - the surface the page builds most of itself from; solid, plan §3.1. */
    val CardFill = Color(0xFF101827)
    /** `.card:hover` - the open list's fill, one lift above the card. */
    val CardFillHover = Color(0xFF161F30)
    /** `.acc-collapser` - the option list, opaque by the page's own decision. */
    val Sheet = Color(0xFF162032)
    /** `details summary` - a panel's header band. */
    val PanelHead = Color(0xFF121A28)
    /** `#searchBar:focus` - a search field while it has focus. */
    val PanelFocus = Color(0xFF182234)
    /** `--bg-card-hover` - what a card looks like under a pointer. */
    val CardHover = Color(0xFF141C2B)
    /** `#msg:not(:empty)` - the status strip's fill. */
    val Msg = Color(0xFF0E1520)
    /** `.perf-card` - a tile inside a card: a recess, darker than the card. */
    val CardInner = Color(0xFF0C121C)
    /**
     * `--bg-tertiary` - the empty part of a `.perf-bar`, and the "free" slice of the
     * flash bar. It is darker than a card on purpose: the page draws a bar as a recess
     * in the tile, not as a second surface on top of it.
     */
    val Track = Color(0xFF0A101B)
    /** `--bg-input` - the fill of `input[type=text|number]` and `select`. */
    val Field = Color(0xFF0D1420)
    /** `input:focus` - the same field while it has focus. */
    val FieldFocus = Color(0xFF131B2A)
    /** `#confirm-overlay` - behind a modal dialog. */
    val Scrim = Color(0xBF05080F)

    /** The hairline: one weight, white at 7% (plan §3.1), on every surface edge. */
    val Hairline = Color(0x12FFFFFF)
    /** A card's hairline - the same single weight as [Hairline]. */
    val CardHairline = Color(0x12FFFFFF)
    /** `.card:hover` border - the hairline lifted while selected or pressed. */
    val CardHairlineHover = Color(0x26FFFFFF)
    /** `details[open]` border - a panel that is active or focused. */
    val HairlineActive = Color(0x4000E5FF)
    /** The 1px inset top highlight that makes a flat fill read as a glass sheet. */
    val InsetTop = Color(0x0FFFFFFF)
    /** `--card-shadow` rgba(0,0,0,.4) - Compose takes an alpha, not a blur radius. */
    val Shadow = Color(0x66000000)

    /** `--accent-cyan` */
    val Cyan = Color(0xFF00E5FF)
    /** rgba(0,229,255,.3) - the quiet cyan of borders, tracks and unselected chrome. */
    val CyanDim = Color(0x4D00E5FF)
    /** `--accent-blue` */
    val Blue = Color(0xFF2979FF)
    /** The softened semantics of plan §3.1: the neon's duty, not its volume. */
    val Green = Color(0xFF2DD4A0)
    val Amber = Color(0xFFFFB020)
    /**
     * The unit's `COLOR_TEMP_WARN` default (`#ffff00`), which is also the yellow its
     * battery digits hold between the red and green zones. The WebUI palette this file
     * copies had no yellow — `Amber` is its orange — and the two power bars on the Live
     * page ramp through one, so the value came off the firmware rather than off a guess.
     */
    val Yellow = Color(0xFFFFFF00)
    val Red = Color(0xFFFF4D6D)
    /** A warning strip's fill: the new danger at the page's own 8%. */
    val RedDim = Color(0x14FF4D6D)

    /**
     * The Performance Monitor's partition palette, in the order the old page's
     * `updatePerf()` cycled through it: purple, amber, cyan, blue, emerald. These
     * are not the accent tokens - the page wanted five slices a reader can tell
     * apart at 8 px, not five meanings - so they keep their own Tailwind values.
     */
    val PartitionColors = listOf(
        Color(0xFFA855F7),
        Color(0xFFF59E0B),
        Color(0xFF06B6D4),
        Color(0xFF3B82F6),
        Color(0xFF10B981),
    )

    /** The three inks of plan §3.1: blue-shifted slate instead of Tailwind slate. */
    val TextPrimary = Color(0xFFEAF1F9)
    val TextMuted = Color(0xFF9DB0C4)
    val TextDim = Color(0xFF5E7189)
    val White = Color(0xFFFFFFFF)
}
