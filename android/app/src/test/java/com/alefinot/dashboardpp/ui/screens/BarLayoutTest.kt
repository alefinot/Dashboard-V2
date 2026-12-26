package com.alefinot.dashboardpp.ui.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.alefinot.dashboardpp.ui.components.HudGlyphSize
import com.alefinot.dashboardpp.ui.components.HudIcons
import com.alefinot.dashboardpp.ui.components.circle
import com.alefinot.dashboardpp.ui.components.contourPoints
import com.alefinot.dashboardpp.ui.components.signedArea
import com.alefinot.dashboardpp.ui.components.subpaths
import com.alefinot.dashboardpp.ui.components.vertices
import kotlin.math.absoluteValue
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bar and the pager, as data instead of as a row of composables.
 *
 * The order of the bar used to be written twice: once as `BarSlots` for the row of
 * icons and once as `BarPages` for the swipe order, with a comment explaining why they
 * differed (the Coming Soon slot advertised a screen that did not exist, so it had to
 * stay out of the pager). Two lists and a carve-out is how a hole in the middle of the
 * app becomes invisible: the centre of the bar was a gauge, and the page it sat on was
 * four slots away.
 *
 * One list now, and these tests are what keep it that way â€” that the centre slot is the
 * vehicle page, that the app opens on it, and that every slot is a page.
 */
class BarLayoutTest {

    @Test
    fun `the bar and the swipe order are one list, and nothing is missing from it`() {
        assertEquals(
            listOf(AppTab.LIVE, AppTab.TRIPS, AppTab.VEHICLES, AppTab.WEB, AppTab.SETTINGS),
            BarLayout.pages,
        )
        // Five slots, five pages. The old bar had a slot with no page behind it; a slot
        // you can tap that goes nowhere is a dead end wearing an icon.
        assertEquals(BarLayout.pages.size, AppTab.values().size)
        for (tab in AppTab.values()) {
            assertTrue("$tab", BarLayout.pages.contains(tab))
        }
    }

    @Test
    fun `the vehicle page is the centre slot and the page the app opens on`() {
        // Five slots means index 2 is the middle, and the middle of this bar has always
        // been the thing the app is mostly in. That argument now belongs to the garage:
        // it is where a connection is made, and every other page needs it.
        assertEquals(AppTab.VEHICLES, BarLayout.centre)
        assertEquals(2, BarLayout.pages.indexOf(BarLayout.centre))
        assertEquals(BarLayout.centre, BarLayout.home)
        assertEquals(2, BarLayout.homePage)
    }

    @Test
    fun `all five slots share one treatment, centre included`() {
        // 2026-12-25 (maintainer's order): the centre used to be larger, heavier and
        // always-cyan (`colored`). Fully unified now — same size, box, weight and tint
        // path for every slot, so a dimmed ESP slot reads as unusable next to a cyan
        // one, and the centre is the home page, not a bigger icon.
        for (tab in BarLayout.pages) {
            val g = BarLayout.glyph(tab)
            assertEquals("$tab weight", 1f, g.weight, 0f)
            assertEquals("$tab size", HudGlyphSize.Action, g.size)
            assertEquals("$tab size", 22.dp, g.size.dp)
            assertEquals("$tab box", 48.dp, g.box)
            assertFalse("$tab colored", g.colored)
        }
    }

    @Test
    fun `every slot keeps its name as the accessibility description`() {
        // The bar replaced words with icons, so the words have to survive somewhere a
        // screen reader can reach, and a touch target that reads as "unlabelled" is a
        // regression nobody would notice until it was reported.
        for (tab in AppTab.values()) {
            assertTrue("$tab", BarLayout.glyph(tab).desc.isNotBlank())
        }
    }

    @Test
    fun `the vehicle mark is drawn on the same grid as the others`() {
        // Same 24-unit viewport, same language of filled bodies: a borrowed icon from another set
        // would be a second visual language in a bar that already has one.
        assertEquals(24f, HudIcons.Garage.viewportWidth, 0f)
        assertEquals(24f, HudIcons.Garage.viewportHeight, 0f)
    }

    /**
     * The garage the bar and the cards draw, completely revisited 2026-12-26 (maintainer: the
     * gabled front "looks like a house right now"): no gable, no chimney, no windows — a flat
     * roof slab whose eaves overhang the walls, an open front grounded on the base line, the
     * door rolled up at the head of the opening, and a car standing on the ground inside it.
     * The car is the app's subject made visible; the shelter around it is what makes it a
     * garage rather than a road.
     *
     * The floors are stated at 18 dp — the `GO TO GARAGE` button, the smallest size the mark
     * is drawn at (one unit ~2.05 px on the bench phone) — so the jamb daylight, the cabin-to-
     * rolled-door gap and the wheels stay visible there as well as at the card cover's 30 dp.
     */
    @Test
    fun `the garage is a car standing inside an open front`() {
        val subs = subpaths(HudIcons.GarageData)
        assertEquals("shelter, open bore, rolled door, car, two wheels", 6, subs.size)

        // The shelter: a flat roof slab over two walls, one silhouette wound as ink.
        val shell = contourPoints(subs[0])
        assertTrue("the garage leaves the 24-unit grid",
            shell.all { it.x in 0f..24f && it.y in 0f..24f })
        assertTrue("the shelter does not wind as ink", signedArea(shell) > 0.0)
        val left = shell.minOf { it.x }
        val right = shell.maxOf { it.x }
        assertEquals("the front is off the grid's axis", 12f, (left + right) / 2f, 0.01f)
        // The eaves: the slab overhangs the walls on both sides — the one line that tells a
        // garage front from a house pentagon, and with the car inside it, from a house anyway.
        val walls = shell.filter { it.y > 7.7f }
        val wallLeft = walls.minOf { it.x }
        val wallRight = walls.maxOf { it.x }
        assertTrue("the roof does not overhang the walls, so this is a shed, not a garage front",
            wallLeft - left >= 1.4f && right - wallRight >= 1.4f)

        // The bore: daylight cut through the shelter, grounded on the base line so the car
        // stands *in* the garage and not on a stripe above the ground.
        val bore = contourPoints(subs[1])
        assertTrue("the bore winds with the shelter, so the front has no opening",
            signedArea(bore) < 0.0)
        val boreLeft = bore.minOf { it.x }
        val boreRight = bore.maxOf { it.x }
        val baseLine = shell.maxOf { it.y }
        assertTrue("the bore does not reach the ground, so the car floats",
            bore.maxOf { it.y } >= baseLine - 0.01f)
        assertEquals("the bore is not centred on the front", 12f,
            (boreLeft + boreRight) / 2f, 0.01f)

        // The rolled door: an ink band across the head of the opening — the door seen rolled
        // up, which is what keeps the opening from reading as a plain doorway into a house.
        val door = contourPoints(subs[2])
        assertTrue("the rolled door winds against the bore, so the opening is empty",
            signedArea(door) > 0.0)
        assertTrue("the rolled door is not across the head of the bore",
            door.minOf { it.y } <= bore.minOf { it.y } + 0.01f)

        // The car: ink inside the bore's daylight, with the set's floor of daylight between
        // it and the jambs and the rolled door, so nothing fuses at 18 dp.
        val car = contourPoints(subs[3])
        assertTrue("the car winds against the bore, so the garage is empty",
            signedArea(car) > 0.0)
        assertTrue("the car pokes out of the bore",
            car.all { it.x > boreLeft && it.x < boreRight && it.y > bore.minOf { it.y } })
        assertTrue("the car touches a jamb, so it fuses with the wall at 18 dp",
            car.minOf { it.x } - boreLeft >= 0.75f && boreRight - car.maxOf { it.x } >= 0.75f)
        val cabinGap = car.minOf { it.y } - door.maxOf { it.y }
        assertTrue("the cabin sits $cabinGap under the rolled door, so they read as one mass",
            cabinGap >= 2.0f)

        // The wheels: two discs whose bottoms stand on the base line, their upper halves
        // overlapping the car's base so NonZero merges them into one car on the ground.
        val wheels = subs.subList(4, 6).map { circle(it) }
        for ((i, w) in wheels.withIndex()) {
            assertTrue("wheel $i winds against the car, so it is a hole, not a wheel",
                w.sign > 0.0)
            assertTrue("a r${w.radius} wheel is a speck at 18 dp", w.radius >= 1.2f)
            assertTrue("wheel $i does not stand on the ground line",
                w.centre.y + w.radius >= baseLine - 0.1f)
            assertTrue("wheel $i does not overlap the car's base, so it reads as a separate mark",
                w.centre.y <= car.maxOf { it.y } + 0.01f && w.centre.y > car.minOf { it.y })
        }
        assertEquals("the wheels are not evenly placed about the front",
            (wheels[0].centre.x + wheels[1].centre.x) / 2f, 12f, 0.01f)

        // Pixels at 18 dp, the smallest size the mark is drawn at: the front carries the
        // mark, so it gets the biggest floor; the car is the thing that must be recognised.
        val px = 49f / 24f   // 18 dp on the bench phone
        assertTrue("${(right - left) * px}px of front is a shed", (right - left) * px >= 36f)
        assertTrue("${(boreRight - boreLeft) * px}px of opening is a slot",
            (boreRight - boreLeft) * px >= 15f)
        assertTrue("${(car.maxOf { it.x } - car.minOf { it.x }) * px}px of car is a hair at 18 dp",
            (car.maxOf { it.x } - car.minOf { it.x }) * px >= 15f)
    }

    /**
     * A cog is legible when its teeth stand clear of the root circle with daylight between
     * them, so that is what is measured - not the picture, but the geometry that makes it.
     * Six trapezoids, 3.0 units of tooth height on a 7.0-unit root (redrawn 2026-12-25,
     * bottom-bar restyle): the gap at the root is ~28 degrees of the 60-degree pitch, wide
     * enough to count teeth at the 18 dp settings headers, where eight teeth fused into
     * the wall.
     */
    @Test
    fun `the settings glyph is a cog with teeth, not a ring with spokes`() {
        val cog = subpaths(HudIcons.CogOutline)
        assertEquals("the gear body, and the axis hole", 2, cog.size)

        val teeth = vertices(cog.first())
        assertEquals("six teeth, four corners each", 24, teeth.size)
        val reach = teeth.map { hypot(it.x - 12f, it.y - 12f) }
        val tip = reach.maxOrNull()!!
        val root = reach.minOrNull()!!
        assertTrue("teeth tips reach only $tip from the centre: at the bar's 22 dp a gear with " +
            "no radial bite is a blob", tip >= 9.9f)
        assertTrue("teeth are $tip-$root = ${tip - root} units tall; under ~2.5 the teeth and " +
            "the ring wall fuse, which is the drawing the maintainer rejected",
            tip - root >= 2.5f)
        assertEquals("two tips per tooth", 12, reach.count { it > root + 1f })

        val body = signedArea(teeth)
        val bore = circle(cog[1])
        assertTrue(
            "the axis hole winds with the body (${bore.sign}), so it fills and the cog loses " +
                "the one feature that says 'cog' rather than 'nut'",
            bore.sign * body < 0.0,
        )
    }

    /**
     * Trips, completely revisited 2026-12-26 (maintainer: "a map with a pin on it and a path
     * to that pin"): a folded map whose face carries a route of daylight and a pin standing in
     * a halo of daylight cut around it. The sheet is ink; the halo and the route are daylight
     * wound against it; the pin is ink again — a second path, because a subpath winding against
     * the sheet would cut, and the pin has to fill.
     */
    @Test
    fun `the trips glyph is a folded map with a route ending at a pin`() {
        val subs = subpaths(HudIcons.TripsData)
        assertEquals("sheet, halo, route", 3, subs.size)

        // The sheet: the folded silhouette, ink, zigzagged top and bottom the way a tri-fold
        // map does when you hold it up.
        val sheet = contourPoints(subs[0])
        assertTrue("the map leaves the 24-unit grid",
            sheet.all { it.x in 0f..24f && it.y in 0f..24f })
        assertTrue("the sheet does not wind as ink", signedArea(sheet) > 0.0)
        assertEquals("the map is off the grid's axis", 12f,
            (sheet.minOf { it.x } + sheet.maxOf { it.x }) / 2f, 0.01f)
        assertTrue("the map is only ${sheet.maxOf { it.x } - sheet.minOf { it.x }} units wide",
            sheet.maxOf { it.x } - sheet.minOf { it.x } >= 17f)
        val top = sheet.filter { it.y < 12f }
        assertTrue("the sheet's edge does not zigzag, so it is a rectangle, not a folded map",
            top.any { it.y <= 5.0f } && top.any { it.y >= 7.0f })

        // The halo: daylight wound against the sheet, standing wholly on the sheet's face —
        // the ring that keeps the pin from fusing into the map it stands on.
        val halo = contourPoints(subs[1])
        assertTrue("the halo winds with the sheet, so the pin fuses into the map",
            signedArea(halo) < 0.0)
        assertTrue("the halo hangs off the sheet",
            halo.all { it.x > sheet.minOf { it.x } && it.x < sheet.maxOf { it.x } &&
                it.y > sheet.minOf { it.y } && it.y < sheet.maxOf { it.y } })

        // The route: daylight too — a path painted *on* the sheet would vanish once the bar
        // tints the mark, so it is cut through it — sweeping from the sheet's low left corner
        // up to the pin.
        val route = contourPoints(subs[2])
        assertTrue("the route winds with the sheet, so the path is painted over",
            signedArea(route) < 0.0)
        assertTrue("the route hangs off the sheet",
            route.all { it.x > sheet.minOf { it.x } && it.x < sheet.maxOf { it.x } &&
                it.y > sheet.minOf { it.y } && it.y < sheet.maxOf { it.y } })
        val start = route.minByOrNull { it.x }!!
        assertTrue("the route does not start low ($start), so there is no journey to take",
            start.y > 15f)
        // The route must stop clear of the halo, or the two cuts merge into one and the pin
        // loses its ring of daylight. Measured edge-to-edge, not by bounding boxes: the two
        // overlap in x, and the contract is the gap between them.
        val gap = contourDistance(route, halo)
        assertTrue("the route sits $gap from the halo, so the cuts merge and the pin loses " +
            "its ring of daylight", gap >= 0.5f)

        // The pin: ink, standing inside the halo's cut so a ring of daylight keeps it off the
        // sheet's face, on the map's right-hand panel where the journey ends.
        val pin = contourPoints(HudIcons.TripsPinData)
        assertTrue("the pin winds as a cut, so it cancels into the halo",
            signedArea(pin) > 0.0)
        assertTrue("the pin does not stand inside the halo",
            pin.all { it.x >= halo.minOf { it.x } && it.x <= halo.maxOf { it.x } &&
                it.y >= halo.minOf { it.y } - 0.01f && it.y <= halo.maxOf { it.y } })
        assertTrue("the pin is not standing on the map's right-hand panel",
            pin.minOf { it.x } > 12f)
    }

    /**
     * Shortest distance between two contours read as polygons — what separates the route's
     * end from the halo's flank. Arcs are chords here (the same reading [signedArea] uses),
     * which understates a bulging flank by a fraction of a unit; the floor below is set with
     * that understatement in mind.
     */
    private fun contourDistance(a: List<Offset>, b: List<Offset>): Float {
        fun pointSeg(p: Offset, s: Offset, e: Offset): Float {
            val dx = e.x - s.x
            val dy = e.y - s.y
            val len2 = dx * dx + dy * dy
            // A contour that closes on itself spells its first point out twice; the
            // zero-length segment between them is no segment at all.
            if (len2 == 0f) return hypot(p.x - s.x, p.y - s.y)
            val t = (((p.x - s.x) * dx + (p.y - s.y) * dy) / len2).coerceIn(0f, 1f)
            return hypot(p.x - (s.x + t * dx), p.y - (s.y + t * dy))
        }
        var best = Float.MAX_VALUE
        for (i in a.indices) {
            for (j in b.indices) {
                best = minOf(
                    best,
                    pointSeg(a[i], b[j], b[(j + 1) % b.size]),
                    pointSeg(b[j], a[i], a[(i + 1) % a.size]),
                )
            }
        }
        return best
    }

    /**
     * The ESP chip, redrawn 2026-12-25: the ring's bore now carries a die, ink inside
     * daylight — wound as ink against the hole, so it fills instead of closing the bore.
     */
    @Test
    fun `the chip glyph is a ring with a die in its bore`() {
        val subs = subpaths(HudIcons.ChipData)
        assertEquals("the ring, its bore, and the die", 3, subs.size)
        assertTrue("the ring does not wind as ink", signedArea(contourPoints(subs[0])) > 0.0)
        assertTrue("the bore winds with the ring, so the chip is a solid square",
            signedArea(contourPoints(subs[1])) < 0.0)
        val die = contourPoints(subs[2])
        assertTrue("the die winds with the bore, so it is daylight, not ink",
            signedArea(die) > 0.0)
        val bore = contourPoints(subs[1])
        assertEquals("the die is off the chip's axis", 12f,
            (die.minOf { it.x } + die.maxOf { it.x }) / 2f, 0.01f)
        assertTrue("the die touches the bore's wall, so the chip reads as a frame",
            die.minOf { it.x } - bore.minOf { it.x } >= 3.0f &&
                bore.maxOf { it.x } - die.maxOf { it.x } >= 3.0f &&
                die.minOf { it.y } - bore.minOf { it.y } >= 3.0f &&
                bore.maxOf { it.y } - die.maxOf { it.y } >= 3.0f)
    }

    /**
     * The link mark a vehicle card carries in its lower corner (see [HudIcons.LinkOn]): two
     * interlocked rings say "this phone holds a session", one ring and a broken join say otherwise.
     * Like every glyph here a hole is a contour wound against the body, never a lighter fill painted
     * over it, so the card shows through the ring's eye.
     */
    @Test
    fun `the link glyph is rings that wind to open`() {
        val linked = subpaths(HudIcons.LinkOnData)
        assertEquals("two rings, each an outer disc and a hole", 4, linked.size)
        val on = linked.map(::circle)
        // Order is outer, hole, outer, hole.
        for (i in listOf(0, 2)) {
            assertEquals("ring $i off-centre in y", 12f, on[i].centre.y, 0.01f)
            assertTrue("ring $i outer does not wind as ink", on[i].sign > 0.0)
            assertTrue(
                "the hole in ring $i winds with its outer, so the link fills solid",
                on[i].sign * on[i + 1].sign < 0.0,
            )
            assertTrue(
                "a ${on[i].radius - on[i + 1].radius}-unit link wall closes up at the corner's 16 dp",
                on[i].radius - on[i + 1].radius >= 2f,
            )
        }
        // They must overlap to read as one chain, yet stay two rings rather than one blob.
        val gap = on[2].centre.x - on[0].centre.x
        assertTrue("the rings sit $gap apart and never touch â€” two discs, not a link", gap < 2f * on[0].radius)
        assertTrue("one ring reaches past the other's centre; it is a blob, not two links", gap > on[0].radius)

        val unlinked = subpaths(HudIcons.LinkOffData)
        assertEquals("one ring: an outer disc and its hole", 2, unlinked.size)
        val off = unlinked.map(::circle)
        assertTrue("the unlinked ring winds with its hole, so it is solid", off[0].sign * off[1].sign < 0.0)
        // The break stands where the far link used to be: two short strokes.
        assertEquals("the broken join is two marks", 2, Regex("M").findAll(HudIcons.LinkOffBreak).count())
    }

    /**
     * The EDIT pen (see [HudIcons.Edit]) is a clicky ballpoint pen (maintainer's order,
     * 2026-12-08). It carries no interior hole on purpose — at the card corner's ~18 dp anything
     * finer than the clicker step, the clip's gap and the cone is the mush the glyph set exists to
     * avoid — so what is pinned is that it is two closed solid bodies (the body and its clip), on
     * the shared 24 grid, pointing to the lower-left.
     */
    @Test
    fun `the edit glyph is a solid pen on the shared grid`() {
        assertEquals(24f, HudIcons.Edit.viewportWidth, 0f)
        assertEquals(24f, HudIcons.Edit.viewportHeight, 0f)
        val body = subpaths(HudIcons.EditData)
        assertEquals("a pen is its body and its clip", 2, body.size)
        val pts = body.flatMap(::vertices)
        assertTrue("the mark runs off the 24-unit grid", pts.all { it.x in 0f..24f && it.y in 0f..24f })
        // Every body is a closed silhouette with area — a degenerate sub-path is a hairline the
        // phone's anti-aliasing would swallow.
        for (sub in body) {
            assertTrue("a pen part is degenerate", signedArea(vertices(sub)).absoluteValue > 1f)
        }
        // The point is the leftmost vertex, and it sits low: the pen points to the lower-left.
        val tip = pts.minByOrNull { it.x }!!
        assertTrue("the pen does not point to the lower-left ($tip)", tip.x < 6f && tip.y > 18f)
    }

}

// The path-data readers these tests share (subpaths, vertices, signedArea, circle) live in
// ui/components/PathReading.kt, next to the glyph set they measure - the same winding rule is
// asserted about marks that live nowhere near the bar.
