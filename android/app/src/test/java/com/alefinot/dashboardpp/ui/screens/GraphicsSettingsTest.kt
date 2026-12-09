package com.alefinot.dashboardpp.ui.screens

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * App Settings → General → **GRAPHICS**, end to end (maintainer, 2026-12-09: *"proper
 * graphics settings … so it runs smooth on low-end hardware without sacrificing quality
 * on high-end hardware"*).
 *
 * The settings surface crosses files that never import each other: the page that draws
 * the rows, the DataStore rows that remember them, the runtime that resolves them, and
 * the drawing surfaces that obey the answer. A future edit is free to delete any one of
 * the four and still compile, so the lane is walked here the same way
 * `AdaptiveQualitySettingTest` walks the AUTO QUALITY switch's. The resolution
 * arithmetic itself is pinned in `GraphicsProfilesTest`, and the ladder's ears in
 * `TierWatcherTest`.
 */
class GraphicsSettingsTest {

    @Test
    fun theGraphicsGroupSitsOnTheGeneralCard() {
        val page = moduleSource("SettingsScreen.kt")
        assertTrue(
            "the GRAPHICS group left App Settings — the app has no way to be told how it may draw",
            Regex("\"GRAPHICS\"").containsMatchIn(page),
        )
        assertTrue(
            "the profile dropdown is not connected to the store or the catalogue",
            Regex("settings\\.setGraphicsProfile\\(").containsMatchIn(page) &&
                Regex("settings\\.graphicsProfile").containsMatchIn(page) &&
                Regex("GraphicsProfiles\\.ALL").containsMatchIn(page),
        )
    }

    @Test
    fun theFourKnobsShowTheEffectiveValueAndCanFollowTheProfileAgain() {
        val page = moduleSource("SettingsScreen.kt")
        for (label in listOf("GLASS EFFECTS", "FIGURE GLIDE", "CHART DETAIL", "MAP WASH")) {
            assertTrue(
                "the $label row left the page",
                Regex("\"$label\"").containsMatchIn(page),
            )
        }
        assertTrue(
            "the rows stopped showing the effective value — a switch that claims the " +
                "profile's answer while the app draws something else is a lie about the screen",
            Regex("GraphicsRuntime\\.quality\\.(shadows|glides|charts|chrome)").containsMatchIn(page),
        )
        assertTrue(
            "flipping a switch stopped writing an explicit value — a row showing the " +
                "profile's answer must not write \"follow\" when the owner turns it off",
            Regex("settings\\.setGfx\\w+\\(on\\)").containsMatchIn(page),
        )
        assertTrue(
            "the FOLLOW PROFILE action is gone — a forced knob can never be handed back " +
                "to the profile",
            Regex("\"FOLLOW PROFILE\"").containsMatchIn(page) &&
                Regex("settings\\.setGfx\\w+\\(null\\)").containsMatchIn(page),
        )
    }

    @Test
    fun theStoreKeepsFiveKeysAndWarmsThemAtBoot() {
        val store = moduleFile("src/main/java/com/alefinot/dashboardpp/trips/Stores.kt")
        for (key in listOf("graphics_profile", "gfx_shadows", "gfx_glides", "gfx_charts", "gfx_chrome")) {
            assertTrue(
                "the $key key left the store — the row would forget its value",
                Regex("\"$key\"").containsMatchIn(store),
            )
        }
        assertTrue(
            "the graphics inputs are not read in one pass at boot — the first frame would " +
                "compose on the shipped default instead of the owner's tier",
            // The bare call inside `warm()`, not the definition: a store that keeps the
            // five keys but never reads them at boot warms nothing.
            Regex("(?m)^\\s*graphicsInputs\\(\\)\\s*$").containsMatchIn(store),
        )
    }

    @Test
    fun theDrawersObeyTheRuntime() {
        val tokens = moduleFile("src/main/java/com/alefinot/dashboardpp/ui/theme/HudTokens.kt")
        assertTrue(
            "the glass shadow stopped being gated on the resolved quality",
            Regex("GraphicsRuntime\\.quality\\.shadows").containsMatchIn(tokens),
        )
        val flow = moduleFile("src/main/java/com/alefinot/dashboardpp/ui/components/HudFlow.kt")
        assertTrue(
            "the figure glide stopped being gated on the resolved quality",
            Regex("GraphicsRuntime\\.quality\\.glides").containsMatchIn(flow),
        )
    }

    // ─── helpers (same walking-up search as AdaptiveQualitySettingTest) ────────────

    private fun moduleSource(name: String): String =
        moduleFile("src/main/java/com/alefinot/dashboardpp/ui/screens/$name")

    private fun moduleFile(relative: String): String {
        val f = File(moduleDir(), relative)
        assertTrue("cannot find $f", f.isFile)
        return f.readText()
    }

    private fun moduleDir(): File {
        val marker = "src/main/java/com/alefinot/dashboardpp/ui/screens"
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            for (cand in listOf(File(dir, "android/app"), File(dir, "app"), dir)) {
                if (File(cand, marker).isDirectory) return cand
            }
            dir = dir.parentFile
        }
        error("no app module found above ${System.getProperty("user.dir")}")
    }
}