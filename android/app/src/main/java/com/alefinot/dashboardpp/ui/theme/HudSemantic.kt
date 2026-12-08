package com.alefinot.dashboardpp.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * The palette the composition below [HudTheme] is drawn in. Provided by [HudTheme]
 * and read by every accessor on [Hud]; the default keeps a stray read outside the
 * theme on the identity (dark) palette instead of crashing a frame.
 */
val LocalHudPalette = staticCompositionLocalOf { HudPalettes.dark }

/**
 * The app's one colour surface: semantic slots, resolved from the active palette.
 *
 * This is the replacement for reaching into `HudColors` directly - the redesign plan
 * (`APP-UI-REDESIGN-2026-12-08`) moved all 560 call sites onto it so that a screen
 * asks for a *role* (`Hud.accent`, `Hud.cardFill`) and never names a colour. The
 * pattern is the one Material itself uses for `MaterialTheme.colorScheme`: a plain
 * object whose property getters are composable, so `Hud.bg` reads like a constant at
 * the call site and still follows the theme.
 *
 * Non-composable code (osmdroid paints, chart canvases, helpers that take a `Color`)
 * cannot reach through here; the composable above such a code path reads the slot and
 * passes the value down.
 */
object Hud {

    // ── Grounds ─────────────────────────────────────────────────────────────
    val bg: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.bg

    val bgAlt: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.bgAlt

    val surface: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.surface

    // ── Sheets & cards ──────────────────────────────────────────────────────
    val panel: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.panel

    val cardFill: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.cardFill

    val cardFillHover: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.cardFillHover

    val cardHover: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.cardHover

    val sheet: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.sheet

    val panelHead: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.panelHead

    val panelFocus: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.panelFocus

    val msg: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.msg

    val cardInner: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.cardInner

    // ── Recesses & fields ───────────────────────────────────────────────────
    val track: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.track

    val field: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.field

    val fieldFocus: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.fieldFocus

    val scrim: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.scrim

    // ── Edges & shadows ─────────────────────────────────────────────────────
    val hairline: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.hairline

    val cardHairline: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.cardHairline

    val cardHairlineHover: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.cardHairlineHover

    val hairlineActive: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.hairlineActive

    val insetTop: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.insetTop

    val shadow: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.shadow

    // ── Accents & status ────────────────────────────────────────────────────
    val accent: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.accent

    val accentDim: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.accentDim

    val blue: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.blue

    val success: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.success

    val warning: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.warning

    val yellow: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.yellow

    val danger: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.danger

    val dangerDim: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.dangerDim

    val partitionColors: List<Color>
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.partitionColors

    // ── Ink ─────────────────────────────────────────────────────────────────
    val textPrimary: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.textPrimary

    val textMuted: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.textMuted

    val textDim: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.textDim

    val white: Color
        @Composable @ReadOnlyComposable
        get() = LocalHudPalette.current.white
}