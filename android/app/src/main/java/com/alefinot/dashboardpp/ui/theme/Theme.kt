package com.alefinot.dashboardpp.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * Material's colour scheme mapped from the active [HudPalette].
 *
 * `surface` is the palette's opaque sheet colour: a Material surface must be opaque
 * (it sits under text and ripple), while the app's own panels use the translucent
 * `panel` slot through `Modifier.hudGlass`. The `on*` roles follow the same reading as
 * before the redesign: ink on the accent is the ground colour, body text on a surface
 * is [HudPalette.textPrimary].
 */
private fun hudDarkColorScheme(p: HudPalette) = darkColorScheme(
    primary = p.accent,
    onPrimary = p.bg,
    secondary = p.accentDim,
    onSecondary = p.textPrimary,
    error = p.danger,
    onError = p.bg,
    background = p.bg,
    onBackground = p.textPrimary,
    surface = p.surface,
    onSurface = p.textPrimary,
    onSurfaceVariant = p.textMuted,
    outline = p.textMuted,
    outlineVariant = p.hairline,
)

/**
 * The app's one theme wrapper: provides the active palette to every [Hud] accessor
 * below it, and builds Material's scheme from the same palette so the two can never
 * drift apart.
 *
 * Before the redesign this function hard-coded the dark scheme from `HudColors`; the
 * redesign plan (`APP-UI-REDESIGN-2026-12-08`) routes it through [HudPalettes] so the
 * light theme (and the System/Dark/Light switch that picks between them) is a change
 * here and nowhere else.
 */
@Composable
fun HudTheme(content: @Composable () -> Unit) {
    val palette = HudPalettes.dark
    CompositionLocalProvider(LocalHudPalette provides palette) {
        MaterialTheme(
            colorScheme = hudDarkColorScheme(palette),
            typography = HudeTypography(),
            content = content,
        )
    }
}

/**
 * The page has no ripple anywhere: pressing a `button` scales it to 0.98 and its
 * fill brightens. The app copies that (see HudButton) instead of putting a ripple
 * into the same control, so there is no ripple theme to set - Material's default
 * indication is never reached, because the components pass `indication = null`.
 */