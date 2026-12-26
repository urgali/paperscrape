package com.paperscrape.livewallpaper.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * That somebody is actually behind the glass of a non-residential building.
 *
 * A building whose drawing never asks [WindowOccupants] shows nobody, whatever [WindowOccupants] answers, and no test
 * over [WindowOccupants] can see that: the missing thing is a call, and a missing call is only visible from outside
 * the callee. Hence the two shapes of test below: one reads the renderer's own source for the call site and the roster
 * it is handed, and the others hold the table every building is composed from (every piece with windows asks for its
 * occupants, every family's pane counts) and the deal over a three-pane frontage, which is never empty. Who stands at
 * the restaurant, the school and the bar of every built-in street is `WindowPeopleCountTest`'s.
 *
 * ### Why the source-reading test is not a hack
 *
 * `SceneObjectRenderer` needs a `Context` and a `Canvas`, so a JVM test cannot call it; the
 * device-side `PeopleGoldenTest` shows the pixels, but a golden tells you *that* a frame changed
 * rather than *which building kind lost its people*. Reading the source is how this project
 * already pins claims of the form "no code anywhere does X" -- see `SkinToneAssetsTest`, which
 * fails if a skin preference key appears in any `.kt` file.
 */
class CommercialWindowPeopleTest {

    // -------------------------------------------------- the call sites exist

    /**
     * Every piece that declares windows carries an `OCCUPANTS` part: a building whose drawing has none shows nobody,
     * whatever [WindowOccupants] answers. One composer draws all ten families, and whether a building asks for occupants is
     * a property of its **pieces**, so it is asked of the table, over every deal: a new family, or a new piece with a window
     * on it, is covered the day it is added -- every family of the table, the six with a row of the size table
     * (`NeighbourhoodTable.FAMILIES`) and the shop, the two stations and the hospital
     * (`NeighbourhoodTable.STOREFRONTS`, [everyFamily]).
     */
    @Test
    fun `every piece that declares windows asks for its occupants`() {
        for ((variant, family) in everyFamily) {
            for ((slotIndex, slot) in family.slots.withIndex()) {
                for (piece in slot.options + slot.heights) {
                    if (piece.windows.isEmpty()) continue
                    assertTrue(
                        "$variant slot $slotIndex has a piece with ${piece.windows.size} windows " +
                            "and no OCCUPANTS part, so nobody can ever stand in them",
                        piece.parts.any { it.role == PartRole.OCCUPANTS },
                    )
                }
            }
        }
    }

    @Test
    fun `every family has somebody to put somewhere`() {
        // A family all of whose deals have zero windows is a building nobody is ever in.
        for ((variant, family) in everyFamily) {
            val counts = windowCounts(family)
            assertTrue("$variant can be dealt with no windows at all: $counts", counts.min() > 0)
        }
    }

    /**
     * The people are dealt over the **building's** windows, not a piece's.
     *
     * Occupancy is a count dealt across a building's panes, so dealing it over a piece's own two
     * windows instead of the building's four would deal the wrong number and no assertion about
     * [WindowOccupants] would notice; the count reaches the drawing through the building's
     * roster, made from its whole deal (`giveRoster`). The index the occupants' branch passes has to
     * be the building-wide one for the same reason -- two pieces both numbering their windows from zero
     * would put the same person in both.
     */
    @Test
    fun `the occupant call site is given the building's own numbering`() {
        val lines = rendererCode
        val at = lines.indexOfFirst { it.startsWith("PartRole.OCCUPANTS ->") }
        assertTrue("no OCCUPANTS branch in SceneObjectRenderer.kt", at >= 0)
        val branch = lines.subList(at, minOf(at + 12, lines.size))
        assertTrue(
            "the index must be the building-wide one; found:\n${branch.joinToString("\n")}",
            "val firstWindow = if (bar) BarTerrace.upperWindowsBefore(deal, index) else placed.firstWindow" in branch,
        )
        // The total reaches the people through the building's roster and its windows,
        // both made from the whole building's deal when the list is built (`giveRoster`): the plan is
        // dealt over the building's windows, and the layout measures every one of them.
        val start = lines.indexOfFirst { it.startsWith("private fun giveRoster(") }
        assertTrue("no giveRoster in SceneObjectRenderer.kt", start >= 0)
        val end = lines.subList(start + 1, lines.size).indexOfFirst { it.startsWith("private fun ") }
        val give = if (end < 0) lines.subList(start, lines.size) else lines.subList(start, start + 1 + end)
        // The bar's people stand at its first floor's windows alone (decision 136), so its roster is dealt over those and
        // every other building's over the whole deal.
        assertTrue(
            "the roster must be dealt over the building's total, not a piece's; found:\n${give.joinToString("\n")}",
            "val rosterDeal = if (bar) barUpperDeal else deal" in give &&
                "r.roster = WindowRoster.plan(themeSeed, buildingSeed, rosterDeal.windowCount, rosterDeal.paneCount, people, house = house)" in give,
        )
        assertTrue(
            "and the windows measured must be the whole building's; found:\n${give.joinToString("\n")}",
            "r.windowLayout = WindowWalk.layoutOf(rosterDeal, open = !house)" in give,
        )
    }

    /** The pane counts the artwork actually declares, per family and per deal. */
    @Test
    fun `the declared pane counts match the artwork`() {
        // **The windows a person may stand at, and the windows their number is dealt over.**
        // Every window of a storey is the same and holds a person (decision 54), so a small house's
        // storey has two and a large house's three; the people a building shows are dealt over one
        // window a storey (`BuildingPiece.people`, `WindowPeopleCountTest`).
        assertEquals(
            "a small house draws one window, or three with its storey",
            listOf(1, 3), windowCounts(family(SceneSpace.SceneVariant.HOUSE_SMALL)),
        )
        assertEquals(
            "and deals its people over one or two",
            listOf(1, 2), peopleCounts(family(SceneSpace.SceneVariant.HOUSE_SMALL)),
        )
        assertEquals(
            "a large house five or eight",
            listOf(5, 8), windowCounts(family(SceneSpace.SceneVariant.HOUSE_LARGE)),
        )
        assertEquals(
            "and deals its people over three or four",
            listOf(3, 4), peopleCounts(family(SceneSpace.SceneVariant.HOUSE_LARGE)),
        )
        // **The tower's windows a person can be seen in are its hall's, and that is the drawing, not a
        // bug.** Its other windows are stamped rows far too small to hold a figure. Six (decision 51):
        // the hall's four windows over the canopy and the two beside the door, on every one of the three
        // bodies.
        assertEquals(
            "the tower's hall windows are six",
            listOf(6), windowCounts(family(SceneSpace.SceneVariant.TOWER)),
        )
        assertEquals(
            "the restaurant's frontage is three panes",
            listOf(3), windowCounts(family(SceneSpace.SceneVariant.RESTAURANT)),
        )
        assertEquals(
            "the bar with the signboard draws four, the corner bar five (two upstairs each)",
            listOf(4, 5), windowCounts(family(SceneSpace.SceneVariant.BAR)),
        )
        assertEquals(
            "and both deal their people over three",
            listOf(3), peopleCounts(family(SceneSpace.SceneVariant.BAR)),
        )
        assertEquals(
            "the school eight, its people over its four below",
            listOf(8) to listOf(4),
            windowCounts(family(SceneSpace.SceneVariant.SCHOOL)) to peopleCounts(family(SceneSpace.SceneVariant.SCHOOL)),
        )
        // The shop and the two stations, which have no row of the size table of their own.
        assertEquals(
            "the shop five, its people over three",
            listOf(5) to listOf(3),
            windowCounts(storefront(Storefront.SHOP)) to peopleCounts(storefront(Storefront.SHOP)),
        )
        assertEquals(
            "the fire station four, its people over two",
            listOf(4) to listOf(2),
            windowCounts(storefront(Storefront.FIRE_STATION)) to peopleCounts(storefront(Storefront.FIRE_STATION)),
        )
        assertEquals(
            "the police station six, its people over three",
            listOf(6) to listOf(3),
            windowCounts(storefront(Storefront.POLICE_STATION)) to peopleCounts(storefront(Storefront.POLICE_STATION)),
        )
        // The hospital (decision 62), which has no row of the size table of its own either.
        assertEquals(
            "the hospital eight, its people over three",
            listOf(8) to listOf(3),
            windowCounts(storefront(Storefront.HOSPITAL)) to peopleCounts(storefront(Storefront.HOSPITAL)),
        )
        assertEquals(
            "every family of the table is read here: the six with a row, the shop, the two stations and the hospital",
            10, everyFamily.size,
        )
    }

    /**
     * Every window a bust may stand in is a box the piece declares, and the generator refuses to
     * render a piece whose declared box leaves the wall it is cut into (`tools/assets/tests/
     * test_neighbourhood.py`). A pane's centre and the sprite it is drawn on are generated from that
     * one declaration, so no hand-written centre is held against a hand-measured sprite.
     *
     * What is worth checking here is that a declared box is a box somebody fits in.
     */
    @Test
    fun `every declared window is a real opening above the ground`() {
        for ((variant, family) in everyFamily) {
            for (slot in family.slots) {
                for (piece in slot.options + slot.heights) {
                    for (window in piece.windows) {
                        assertTrue(
                            "$variant declares a ${window.w}x${window.h} window, which is not an opening",
                            window.w > 0f && window.h > 0f,
                        )
                        // `y` is the box's top edge in the piece's own frame, where the foot is 0
                        // and up is negative, so a window whose bottom reaches the ground line is
                        // one somebody would be standing in the floor of.
                        assertTrue(
                            "$variant declares a window at y=${window.y} that reaches the ground",
                            window.y + window.h < 0f,
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------ the places and the deal

    /**
     * Every built-in theme has places in the restaurant's or the bar's row of the size table, over the real layouts at
     * the real default customisation; who stands at the buildings the dice deals into them is `WindowPeopleCountTest`'s.
     */
    @Test
    fun `every built-in theme has a place in the restaurant's or the bar's row`() {
        for (theme in ThemeCatalog.ALL) {
            assertTrue("${theme.id} draws no commercial building at all", commercialBuildings(theme.id) > 0)
        }
    }

    /**
     * A three-pane frontage is never empty.
     *
     * A coin per window would leave the bar with nobody 21.6% of the time; dealing a count
     * across the panes makes `floor(3 * 0.40 + u)` either one or two and never zero.
     */
    @Test
    fun `a bar always has somebody in it`() {
        for (seed in (0 until 400).map { "theme-$it".hashCode() }) {
            for (b in 0 until 40) {
                val count = WindowOccupants.occupantCount(
                    seed, b * 100_003,
                    peopleCounts(family(SceneSpace.SceneVariant.BAR)).single(),
                    WindowBuildingKind.COMMERCIAL,
                )
                assertTrue("an empty bar at seed $seed building $b", count >= 1)
                assertTrue("an overfull bar at seed $seed building $b", count <= 2)
            }
        }
    }

    /** And the count a building is given is really the number of its windows that are occupied. */
    @Test
    fun `the dealt count is the number of windows that come out occupied`() {
        for (kind in WindowBuildingKind.entries) {
            for (windows in listOf(1, 2, 3, 4, 16)) {
                for (seed in (0 until 60).map { "theme-$it".hashCode() }) {
                    for (b in 0 until 20) {
                        val buildingSeed = b * 100_003
                        val dealt = WindowOccupants.occupantCount(seed, buildingSeed, windows, kind)
                        val actual = (0 until windows).count {
                            WindowOccupants.isOccupied(seed, buildingSeed, it, windows, kind)
                        }
                        assertEquals("$kind with $windows windows", dealt, actual)
                    }
                }
            }
        }
    }

    // ----------------------------------------------------------------- helpers

    private fun family(variant: SceneSpace.SceneVariant) = NeighbourhoodTable.FAMILIES.getValue(variant)

    private fun storefront(storefront: Storefront) = NeighbourhoodTable.STOREFRONTS.getValue(storefront)

    /**
     * Every family of the table, named: the six with a row of the size table, and the four that have none (the
     * shop, the fire station, the police station and the hospital, decision 62) -- the restaurant, the school and the bar are the
     * same families in both maps, read once.
     */
    private val everyFamily: List<Pair<String, BuildingFamily>> =
        (NeighbourhoodTable.FAMILIES.map { (v, f) -> v.name to f } + NeighbourhoodTable.STOREFRONTS.map { (s, f) -> s.name to f })
            .distinctBy { System.identityHashCode(it.second) }

    /** Every distinct number of windows a family can be dealt, ascending. */
    private fun windowCounts(family: BuildingFamily): List<Int> = counts(family) { it.windows.size }

    /** Every distinct number of windows a family's people can be dealt over, ascending. */
    private fun peopleCounts(family: BuildingFamily): List<Int> = counts(family) { it.people }

    private fun counts(family: BuildingFamily, of: (BuildingPiece) -> Int): List<Int> {
        var counts = listOf(0)
        for (slot in family.slots) {
            val next = mutableSetOf<Int>()
            for (sofar in counts) {
                // A slot with heights draws one of them, not its dealt option (the towers).
                for (option in slot.heights.ifEmpty { slot.options }) {
                    for (repeats in slot.repeatMin..slot.repeatMax) {
                        next += sofar + of(option) * repeats
                    }
                }
            }
            counts = next.toList()
        }
        return counts.sorted()
    }

    /**
     * How many places among the houses kept at the default customisation are in the restaurant's or the bar's row of
     * the size table ([SceneObjectRenderer.variantFor]).
     */
    private fun commercialBuildings(themeId: String): Int {
        val customization = defaultCustomizationFor(themeId)
        return SceneObjectCatalog.layoutFor(themeId, ThemeCatalog.byId(themeId).accentColor).staticObjects.count { spec ->
            val variant = SceneObjectRenderer.variantFor(spec)
            customization.keepCandidate(spec) &&
                (variant == SceneSpace.SceneVariant.BAR || variant == SceneSpace.SceneVariant.RESTAURANT)
        }
    }

    private companion object {

        /**
         * `SceneObjectRenderer.kt`'s lines, each trimmed and without its comment: the code, compared whole. Gradle's
         * working directory is a default, not a guarantee, so walk up to find the tree.
         */
        val rendererCode: List<String> by lazy {
            var dir: File? = File(".").absoluteFile
            while (dir != null) {
                for (prefix in listOf("", "app/")) {
                    val candidate = File(
                        dir,
                        "${prefix}src/main/kotlin/com/paperscrape/livewallpaper/engine/SceneObjectRenderer.kt",
                    )
                    if (candidate.isFile) return@lazy candidate.readLines().map { it.substringBefore("//").trim() }
                }
                dir = dir.parentFile
            }
            throw AssertionError("could not locate SceneObjectRenderer.kt from ${File(".").absolutePath}")
        }
    }
}
