package com.alefinot.dashboardpp.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat

/**
 * The look the owner picked in App Settings → General → APPEARANCE. [SYSTEM] follows
 * the phone's own dark-mode setting; the other two pin the app regardless of it.
 *
 * The stored row is the enum's name (see `RecorderSettings.KEY_THEME`); a row this
 * build does not know - an empty first install, or a value from a build that offered
 * more - resolves to [SYSTEM], the same leniency the map style gives an unknown id.
 */
enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
    ;

    companion object {
        fun fromStored(stored: String?): ThemeMode =
            values().firstOrNull { it.name == stored } ?: SYSTEM
    }
}

/**
 * The chosen [ThemeMode], mirrored from the app's preferences the way
 * [HudMotion] mirrors the motion switch and `MapStylePref` mirrors the map ground:
 * DataStore never answers synchronously, so a theme that asked it directly would draw
 * its first frame on the default and swap palettes a beat later.
 *
 * [com.alefinot.dashboardpp.MainActivity] seeds it during the splash, the picker in
 * App Settings writes the store and this object together, and `ConnectedTabs` keeps it
 * true whenever the store changes - so the shell recomposes the instant the owner
 * picks, with no restart. A Compose state object, so reading [current] from a
 * composable subscribes it.
 */
object ThemePref {
    private val _current = mutableStateOf(ThemeMode.SYSTEM)

    val current: ThemeMode get() = _current.value

    /** Written with the stored row, on the warm read and on every pick. */
    fun set(stored: String?) {
        val next = ThemeMode.fromStored(stored)
        if (next != _current.value) _current.value = next
    }
}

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

/** The same mapping on Material's light scheme - one palette, one reading, both ways. */
private fun hudLightColorScheme(p: HudPalette) = lightColorScheme(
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
 * redesign plan (`APP-UI-REDESIGN-2026-12-08`) routes it through [HudPalettes], picked
 * by [ThemePref] - [ThemeMode.SYSTEM] resolving against the phone's own setting.
 *
 * The page has no ripple anywhere: pressing a `button` scales it to 0.98 and its
 * fill brightens. The app copies that (see HudButton) instead of putting a ripple
 * into the same control, so there is no ripple theme to set - Material's default
 * indication is never reached, because the components pass `indication = null`.
 */
@Composable
fun HudTheme(content: @Composable () -> Unit) {
    val dark = when (ThemePref.current) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val palette = if (dark) HudPalettes.dark else HudPalettes.light
    // The system bars follow the palette. Edge-to-edge is enforced from API 35, so the
    // bars are transparent and the app paints behind them ([DashboardRoot]'s ground is
    // what shows through); what the phone adds there is the icon contrast, and it must
    // flip with the theme or a light page carries white, invisible status icons. Below
    // 35 the window's own bar colours still count, and the XML theme's dark ones would
    // sit as a dark strip over a light app - so they are repainted to the palette's
    // ground there, and left alone on 35+ where the platform ignores them.
    val activity = LocalContext.current.unwrapActivity()
    val view = LocalView.current
    // A change of the resolved look re-enters the app cleanly instead of updating the
    // tree in place. Bench, 2026-12-08 (Mi 9 Lite, MIUI): flipping the palette live
    // left nodes of the open page painting the previous palette's ink, and the
    // recreate-the-page-content attempt traded that for entrances stuck mid-fade -
    // the in-place update of a static composition local misbehaves somewhere under
    // this shell, and both halves of the screen ended up disagreeing. Re-entering is
    // the one path this tree has never misrendered on (a cold start), so every
    // palette change - the picker's pick, or SYSTEM following the phone - takes it.
    // The cost is the session's transient UI state (open page, scroll, editor); the
    // shell's own state (the BLE link, the store, the paired vehicles) lives in the
    // process and survives. The first composition of an activity is exempt: that is
    // the cold start, which is already clean.
    val seenFirst = remember { mutableStateOf(true) }
    LaunchedEffect(dark) {
        if (seenFirst.value) {
            seenFirst.value = false
            return@LaunchedEffect
        }
        activity?.recreate()
    }
    // statusBarColor/navigationBarColor are deprecated by the platform from 35, where
    // the guard below skips them; the suppression covers the pre-35 branch only.
    @Suppress("DEPRECATION")
    LaunchedEffect(dark, palette, activity) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, view)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        if (Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = palette.bg.toArgb()
            window.navigationBarColor = palette.bg.toArgb()
        }
    }
    CompositionLocalProvider(LocalHudPalette provides palette) {
        MaterialTheme(
            colorScheme = if (dark) hudDarkColorScheme(palette) else hudLightColorScheme(palette),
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