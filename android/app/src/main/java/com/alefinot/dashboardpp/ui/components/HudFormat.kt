package com.alefinot.dashboardpp.ui.components

import java.util.Locale

/**
 * Shared number and duration formatting for the native screens. Fixed to
 * Locale.US: these strings appear in trip tables and must not change shape with
 * the phone's locale (a comma decimal would also stop matching the CSV, which
 * is deliberately written with dots).
 */
fun hudDuration(ms: Long): String {
    val total = ms / 1000
    return String.format(Locale.US, "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
}

fun hudBytes(bytes: Long): String = when {
    bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    bytes >= 1024 -> String.format(Locale.US, "%.0f kB", bytes / 1024.0)
    else -> "$bytes B"
}

fun hudNum(value: Double?, places: Int = 1): String =
    if (value == null) "—" else formatFixed(value, places)

/**
 * Fixed-decimal formatting without `String.format`'s locale/pattern machinery.
 * The live figures call this once per animation frame, so the cheaper path
 * matters; the result is the same string `String.format(Locale.US, "%.Nf", v)`
 * produces for the values the HUD draws (round-half-up, dot separator).
 */
fun formatFixed(value: Double, places: Int): String {
    if (!value.isFinite()) return String.format(Locale.US, "%.${places}f", value)
    val scale = when (places) {
        0 -> 1L
        1 -> 10L
        2 -> 100L
        3 -> 1_000L
        else -> Math.round(Math.pow(10.0, places.toDouble())).toLong()
    }
    // Round half away from zero, like printf: Math.round rounds half toward
    // positive infinity, which disagrees with String.format on negative halves.
    val magnitude = Math.floor(kotlin.math.abs(value) * scale.toDouble() + 0.5).toLong()
    val sign = if (value < 0) "-" else ""
    if (places <= 0) return sign + magnitude.toString()
    val intPart = magnitude / scale
    val fracPart = (magnitude % scale).toString().padStart(places, '0')
    return "$sign$intPart.$fracPart"
}
