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
    /** A card's hairline - the dark palette's single 7% weight (plan §3.1); in light a
     * fainter slate edge, because a white card already separates itself from the page. */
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
 * The two shipped palettes. [dark] is the identity theme and reads its values from
 * [HudColors] (the surviving copy of the deleted WebUI's tokens, provenance intact in
 * `Color.kt`); [light] is the daylight theme from the redesign plan §3.2.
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

    /**
     * The daylight theme (redesign plan §3.2): clean white surfaces with a slate ink,
     * and the brand cyan shifted to cyan-700 because `#00E5FF` fails AA contrast on
     * white. Translucency is dropped - a glass sheet over white content reads as
     * washed out - so the overlay family is opaque and the depth comes from soft
     * shadows and a slightly stronger hairline instead.
     */
    val light = HudPalette(
        name = "light",
        bg = Color(0xFFF2F5F9),
        bgAlt = Color(0xFFF2F5F9),
        surface = Color(0xFFFFFFFF),
        panel = Color(0xFFFFFFFF),
        cardFill = Color(0xFFFFFFFF),
        cardFillHover = Color(0xFFF8FAFC),
        cardHover = Color(0xFFF1F5F9),
        sheet = Color(0xFFFFFFFF),
        panelHead = Color(0xFFF1F5F9),
        panelFocus = Color(0xFFFFFFFF),
        msg = Color(0xFFF1F5F9),
        cardInner = Color(0xFFF8FAFC),
        track = Color(0xFFE4EAF2),
        field = Color(0xFFFFFFFF),
        fieldFocus = Color(0xFFFFFFFF),
        scrim = Color(0x660F172A),
        hairline = Color(0x1A0F172A),
        cardHairline = Color(0x140F172A),
        cardHairlineHover = Color(0x260F172A),
        hairlineActive = Color(0x660891B2),
        insetTop = Color(0x0FFFFFFF),
        shadow = Color(0x1F0F172A),
        accent = Color(0xFF0891B2),
        accentDim = Color(0x4D0891B2),
        blue = Color(0xFF2563EB),
        success = Color(0xFF059669),
        warning = Color(0xFFD97706),
        yellow = Color(0xFFCA8A04),
        danger = Color(0xFFE11D48),
        dangerDim = Color(0x14E11D48),
        partitionColors = HudColors.PartitionColors,
        textPrimary = Color(0xFF101828),
        textMuted = Color(0xFF46536B),
        textDim = Color(0xFF8A99B0),
        white = Color(0xFFFFFFFF),
    )
}