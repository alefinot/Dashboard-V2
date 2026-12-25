package com.alefinot.dashboardpp.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.alefinot.dashboardpp.R

// Chakra Petch (SIL OFL 1.1, bundled in res/font) carries every role: display headings,
// body copy and the data readouts. The WebUI asked for Outfit, Inter and JetBrains Mono
// with system fallbacks; on 2026-12-25 the maintainer chose Chakra Petch across the board.
// The family stops at Bold (700), so the 800 headings resolve to 700; its digits are
// proportional (the font has no `tnum` feature), so big numeric readouts can shift a little
// as values change. The license ships in assets/licenses/ChakraPetch-OFL.txt.
val ChakraPetch = FontFamily(
    Font(R.font.chakra_petch_regular, FontWeight.W400),
    Font(R.font.chakra_petch_medium, FontWeight.W500),
    Font(R.font.chakra_petch_semibold, FontWeight.W600),
    Font(R.font.chakra_petch_bold, FontWeight.W700),
)

val HudeDisplayFamily = ChakraPetch
val HudeBodyFamily = ChakraPetch
val HudeMonoFamily = ChakraPetch

/**
 * The startup screen's wordmark — an app-owned screen, so this is the one
 * style in the file with no CSS rule behind it.
 */
val HudeSplash = TextStyle(
    fontFamily = HudeDisplayFamily,
    fontWeight = FontWeight.W800,
    fontSize = 34.sp,
    letterSpacing = (-0.75).sp,
    lineHeight = 34.sp,
)

/**
 * The page's type scale, measured off the WebUI's CSS rather than invented.
 *
 * They are functions of one number, the letter-spacing in em: a style is a name
 * plus a size plus a tracking value, and carrying the size around in the call
 * site would put the page's numbers back in the hands of every screen. Pass 1 to
 * take the page's tracking.
 *
 * The headings are the page's own: `HudeHeading` is `h2` (the only heading the
 * page writes), and `HudeSectionTitle` is `.card h4` — the page has no h1, h3 or
 * h5 rule, so a screen heading painted any other way is the app arguing with its
 * own WebUI. The h2 is filled by `HudBrushes.title`.
 */
fun HudeSectionTitle(spacingEm: Float = 0.04f) = TextStyle(
    fontFamily = HudeDisplayFamily,
    fontSize = 13.sp,
    fontWeight = FontWeight.W700,
    letterSpacing = spacingEm.em,
)

/** `h2`: 26px, 800, -0.5px — `LIVE`, `TRIPS`, filled by `HudBrushes.title`. */
fun HudeHeading(spacingEm: Float = -0.5f / 26f) = TextStyle(
    fontFamily = HudeDisplayFamily,
    fontSize = 26.sp,
    fontWeight = FontWeight.W800,
    letterSpacing = spacingEm.em,
    lineHeight = 30.sp,
)

/** `label`: 12px, 500, --text-muted. */
fun HudeFormLabel(spacingEm: Float = 0.04f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W500,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `.param-name`: 13px, 700, 1.45 line-height. */
fun HudeParamName(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 13.sp,
    fontWeight = FontWeight.W700,
    letterSpacing = spacingEm.em,
    lineHeight = 19.sp,
)

/** `.param-value`: 12px, 0.3px tracking, 1.4 line-height. */
fun HudeParamValue(spacingEm: Float = 0.3f / 12f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W500,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/**
 * A bare value: the figure a settings row or a form field shows and edits in place.
 *
 * Nothing in the Web UI matches it, and it is not meant to. The app's editable figures
 * were 12px inside a bordered box, and the box — its fill, its hairline, its 6x10
 * padding — was the whole affordance. The maintainer took every value box off the app on
 * 2026-11-16, and once the box is gone a 12px figure that its own 13px label is allowed
 * to outweigh is not a control anyone can see. So the value steps up to 17px, one band
 * above the setting name it belongs to, at the medium weight the page already uses for a
 * value that is meant to be read rather than read past.
 *
 * `lineHeight` stays at 22px on purpose: a taller figure is wanted, a taller row is not.
 */
fun HudeBareValue(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 17.sp,
    fontWeight = FontWeight.W500,
    letterSpacing = spacingEm.em,
    lineHeight = 22.sp,
)

/** `p`: 13px, 500, 1.55 line-height — the page's paragraph. */
fun HudeBody(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 13.sp,
    fontWeight = FontWeight.W500,
    letterSpacing = spacingEm.em,
    lineHeight = 20.sp,
)

/** `table`: 12px monospace, 0.5px tracking. */
fun HudeTable(spacingEm: Float = 0.5f / 12f) = TextStyle(
    fontFamily = HudeMonoFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W400,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `#live-display .speed-value`: 44px monospace, 700, 0.05em tracking. */
fun HudeMetric(spacingEm: Float = 0.05f) = TextStyle(
    fontFamily = HudeMonoFamily,
    fontSize = 44.sp,
    fontWeight = FontWeight.W700,
    letterSpacing = spacingEm.em,
    lineHeight = 48.sp,
)

/** The same figure's unit label: 11px, 600, 0.15em, --text-dim. */
fun HudeMetricUnit(spacingEm: Float = 0.15f) = TextStyle(
    fontFamily = HudeDisplayFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.W600,
    letterSpacing = spacingEm.em,
    lineHeight = 14.sp,
)

/**
 * `.section-title`: 11px, 700, uppercase, 0.8px tracking, `--accent-cyan`. The
 * page uses it to name a group inside a card; the app uses it for the same job
 * (callers pass already-uppercased strings, so `text-transform` stays in the CSS).
 */
fun HudeSectionCaps(spacingEm: Float = 0.8f / 11f) = TextStyle(
    fontFamily = HudeDisplayFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.W700,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `.perf-label`: 12px, `--text-muted`, and no weight of its own - the body's 400. */
fun HudePerfLabel(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W400,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `.cfg-note`: 11px, `--text-dim`, 1.5 line-height - the line under a setting. */
fun HudeCfgNote(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.W400,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/**
 * `.cfg-help`: same 11px and line-height as `.cfg-note`, in `--text-muted`
 * instead of `--text-dim`, because the page rewrites these lines live (scan
 * status, excitation reading) and they should read as content, not as advice.
 */
fun HudeCfgHelp(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.W400,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `.cfg-live`: 12px `--text-muted`, the value line inside a card. */
fun HudeCfgLive(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W400,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `.cfg-live strong`: 12px monospace, 700, `#fff`. */
fun HudeCfgLiveStrong(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeMonoFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W700,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/**
 * `.perf-value`: `color: #fff; font-weight: 600; font-family: 'JetBrains Mono'`.
 * It declares no size - it inherits 12px from `.perf-row`, which is a two-column
 * row, not a tile. A tile's figure is its only content, so the app takes the
 * page's 13px body band at the same weight and family; that one step is the only
 * number here not read straight off the rule.
 */
fun HudePerfValue(spacingEm: Float = 0.5f / 13f) = TextStyle(
    fontFamily = HudeMonoFamily,
    fontSize = 13.sp,
    fontWeight = FontWeight.W600,
    letterSpacing = spacingEm.em,
    lineHeight = 18.sp,
)

/**
 * `.perf-row .perf-value` at the size it actually inherits: the rule declares no
 * size of its own and `.perf-row` says 12px, so inside a monitor row the figure
 * is 12px. [HudePerfValue]'s 13px is the tile band, where the figure is the only
 * thing on the surface - the row is a pairing, and both halves stay at 12px.
 */
fun HudePerfRowValue(spacingEm: Float = 0.5f / 12f) = TextStyle(
    fontFamily = HudeMonoFamily,
    fontSize = 12.sp,
    fontWeight = FontWeight.W600,
    letterSpacing = spacingEm.em,
    lineHeight = 17.sp,
)

/** `button`: 13px, 600 — the words on an action, in the body family. */
fun HudeButtonLabel(spacingEm: Float = 0f) = TextStyle(
    fontFamily = HudeBodyFamily,
    fontSize = 13.sp,
    fontWeight = FontWeight.W600,
    letterSpacing = spacingEm.em,
)

fun HudeTypography(): Typography = Typography(
    // The Material slots exist so Material3 components inside our own composables
    // (Chip, TextButton inside HudButton, OutlinedTextField) inherit the page's
    // text rather than Material's defaults. No screen reads these directly — the
    // screens call the tokens above by name.
    displayLarge = HudeSplash,
    displayMedium = HudeHeading(),
    displaySmall = HudeHeading(),
    headlineLarge = HudeHeading(),
    headlineMedium = HudeHeading(),
    headlineSmall = HudeSectionTitle(),
    titleLarge = HudeHeading(),
    titleMedium = HudeSectionTitle(),
    titleSmall = HudeSectionTitle(),
    bodyLarge = HudeBody(),
    bodyMedium = HudeBody(),
    bodySmall = HudeCfgNote(),
    labelLarge = HudeButtonLabel(),
    labelMedium = HudeFormLabel(),
    labelSmall = HudeSectionCaps(),
)
