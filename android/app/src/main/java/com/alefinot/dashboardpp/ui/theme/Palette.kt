package com.alefinot.dashboardpp.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * One complete set of the app's semantic colour slots, for one theme.
 *
 * The redesign (plan `APP-UI-REDESIGN-2026-12-08`) moved every screen off the raw
 * `HudColors` palette and onto slots with a job: `bg`, `cardFill`, `accent`,
 * `textMuted`… A screen no longer knows - and must not care - whether it is being drawn
 * in the dark identity theme or the light daylight one; it asks [Hud] for a slot and
 * gets whatever the active palette says. The two palettes below are the only places in
 * the app that still name colours.
 *
 * The slot names are the old `HudColors` names with their first letter lowercased, so
 * the migration was mechanical; the three renames are the ones whose old name named a
 * colour rather than a role: `Cyan`→`accent`, `Green`→`success`, `Amber`→`warning`
 * (`Red`→`danger` too, and `TextMuted`/`TextDim` kept their names - they were already
 * roles).
 */
data class HudPalette(
    /** Debug label only - never read by a screen. */
    val name: String,

    // ── Grounds ─────────────────────────────────────────────────────────────
    /** The page body, behind every card and the system-bar insets. */
    val bg: Color,
    /** Alternate ground; same as [bg] in both shipped palettes, kept as a slot. */
    val bgAlt: Color,
    /** The opaque Material surface (M3 requires one; the glass family is translucent). */
    val surface: Color,

    // ── Sheets & cards ──────────────────────────────────────────────────────
    /** The frosted overlay family: dialogs, option sheets, the search bar. */
    val panel: Color,
    /** `.card` - the surface most panels are built from. */
    val cardFill: Color,
    /** `.card` while its options list is open (the page's `details[open]` fill). */
    val cardFillHover: Color,
    /** A card under a pointer / a selected row. */
    val cardHover: Color,
    /** `.acc-collapser` - the option list, opaque by the old page's decision. */
    val sheet: Color,
    /** A panel's header band (`details summary`). */
    val panelHead: Color,
    /** A search field while it has focus. */
    val panelFocus: Color,
    /** The status strip's fill (`#msg`). */
    val msg: Color,
    /** A tile inside a card (`.perf-card`). */
    val cardInner: Color,

    // ── Recesses & fields ───────────────────────────────────────────────────
    /** The empty part of a bar: a recess in the tile, darker than the card. */
    val track: Color,
    /** `input[type=text|number]` / `select` fill. */
    val field: Color,
    /** The same field while it has focus. */
    val fieldFocus: Color,
    /** Behind a modal dialog. */
    val scrim: Color,

    // ── Edges & shadows ─────────────────────────────────────────────────────
    /** The hairline on overlays and fields. */
    val hairline: Color,
    /** A card's hairline - the same single 7% weight as [hairline] (plan §3.1). */
    val cardHairline: Color,
    /** A card's hairline while selected/pressed. */
    val cardHairlineHover: Color,
    /** A panel that is active or focused - the accent-tinted edge. */
    val hairlineActive: Color,
    /** The 1px inset top highlight that makes a flat fill read as a glass sheet. */
    val insetTop: Color,
    /** `--card-shadow`: Compose takes an alpha, not a blur radius. */
    val shadow: Color,

    // ── Accents & status ────────────────────────────────────────────────────
    /** The brand accent: active states, focus rings, key figures. */
    val accent: Color,
    /** The quiet accent of borders, tracks and unselected chrome. */
    val accentDim: Color,
    /** Secondary accent (the old `--accent-blue`). */
    val blue: Color,
    /** "Good": connected, recorded, within range. */
    val success: Color,
    /** "Careful": warnings, pending states. */
    val warning: Color,
    /** The power-ramp middle yellow (the unit's `COLOR_TEMP_WARN`). */
    val yellow: Color,
    /** "Stop": errors, faults, danger actions. */
    val danger: Color,
    /** A warning strip's fill. */
    val dangerDim: Color,
    /** The Performance Monitor's partition palette - five slices to tell apart, not five meanings. */
    val partitionColors: List<Color>,

    // ── Ink ─────────────────────────────────────────────────────────────────
    val textPrimary: Color,
    val textMuted: Color,
    val textDim: Color,
    /** Pure white - reserved for text/ink painted *on* the accent or on imagery. */
    val white: Color,
)

/**
 * The shipped palette. [dark] is the identity theme and reads its values from
 * [HudColors] (the surviving copy of the deleted WebUI's tokens, provenance intact in
 * `Color.kt`).
 *
 * The redesign plan (`APP-UI-REDESIGN-2026-12-08`) §3.2 also specified a daylight
 * palette and a System/Dark/Light picker; the maintainer saw the light sweep on the
 * bench on 2026-12-08 and ordered it deleted the same day, so this is the only palette
 * that ships. The slot layer and its one consumer ([Hud]) stay - they are what keeps
 * every screen palette-agnostic - but nothing resolves a second palette any more.
 */
object HudPalettes {

    val dark = HudPalette(
        name = "dark",
        bg = HudColors.Bg,
        bgAlt = HudColors.BgAlt,
        surface = Color(0xFF101622),
        panel = HudColors.Panel,
        cardFill = HudColors.CardFill,
        cardFillHover = HudColors.CardFillHover,
        cardHover = HudColors.CardHover,
        sheet = HudColors.Sheet,
        panelHead = HudColors.PanelHead,
        panelFocus = HudColors.PanelFocus,
        msg = HudColors.Msg,
        cardInner = HudColors.CardInner,
        track = HudColors.Track,
        field = HudColors.Field,
        fieldFocus = HudColors.FieldFocus,
        scrim = HudColors.Scrim,
        hairline = HudColors.Hairline,
        cardHairline = HudColors.CardHairline,
        cardHairlineHover = HudColors.CardHairlineHover,
        hairlineActive = HudColors.HairlineActive,
        insetTop = HudColors.InsetTop,
        shadow = HudColors.Shadow,
        accent = HudColors.Cyan,
        accentDim = HudColors.CyanDim,
        blue = HudColors.Blue,
        success = HudColors.Green,
        warning = HudColors.Amber,
        yellow = HudColors.Yellow,
        danger = HudColors.Red,
        dangerDim = HudColors.RedDim,
        partitionColors = HudColors.PartitionColors,
        textPrimary = HudColors.TextPrimary,
        textMuted = HudColors.TextMuted,
        textDim = HudColors.TextDim,
        white = HudColors.White,
    )
}