package com.alefinot.dashboardpp.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat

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
 * redesign plan (`APP-UI-REDESIGN-2026-12-08`) routes it through [HudPalettes]. The
 * plan also carried a light palette and a System/Dark/Light picker; the maintainer
 * saw the light sweep on the bench on 2026-12-08 and ordered it deleted the same day
 * ("delete light mode is obscene"), so the app is dark-only again and [HudPalettes]
 * ships exactly one palette. The slot layer stays - it is what keeps the screens
 * palette-agnostic - but nothing picks between palettes any more.
 *
 * The page has no ripple anywhere: pressing a `button` scales it to 0.98 and its
 * fill brightens. The app copies that (see HudButton) instead of putting a ripple
 * into the same control, so there is no ripple theme to set - Material's default
 * indication is never reached, because the components pass `indication = null`.
 */
@Composable
fun HudTheme(content: @Composable () -> Unit) {
    val palette = HudPalettes.dark
    // The system bars follow the palette. Edge-to-edge is enforced from API 35, so the
    // bars are transparent and the app paints behind them ([DashboardRoot]'s ground is
    // what shows through); what the phone adds there is the icon contrast. The app is
    // dark-only, so the icons are the light kind over a dark ground. Below 35 the
    // window's own bar colours still count and are repainted to the palette's ground
    // (the XML theme's dark ones would otherwise sit as a strip of a different dark);
    // on 35+ they are left alone, where the platform ignores them.
    val activity = LocalContext.current.unwrapActivity()
    val view = LocalView.current
    // statusBarColor/navigationBarColor are deprecated by the platform from 35, where
    // the guard below skips them; the suppression covers the pre-35 branch only.
    @Suppress("DEPRECATION")
    LaunchedEffect(palette, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, view)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = palette.bg.toArgb()
            window.navigationBarColor = palette.bg.toArgb()
        }
    }
    CompositionLocalProvider(LocalHudPalette provides palette) {
        MaterialTheme(
            colorScheme = hudDarkColorScheme(palette),
            typography = HudeTypography(),
        ) {
            content()
        }
    }
}

/**
 * The Activity behind the composition's context, for the window-level calls the theme
 * makes (the system bars). The context is usually the activity itself; a theme wrapper
 * around it is peeled so a wrapped composition still finds its window.
 */
private fun Context.unwrapActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.unwrapActivity()
    else -> null
}