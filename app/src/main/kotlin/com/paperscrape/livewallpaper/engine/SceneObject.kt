package com.paperscrape.livewallpaper.engine

import kotlin.random.Random

/**
 * The kind of object placed in the scene. Drives its drawing, its size and which customization
 * category governs it.
 */
enum class SceneObjectType {
    CAR, HOUSE, TREE,
    SNOWMAN, GIFT, PALM_TREE, PARASOL, SKYSCRAPER, PENGUIN,
    EASTER_EGG, BUNNY,
    PUMPKIN,
    // Laid by the catalogue on the snowmen's places and never saved in a layout (`asSaved`): a build that
    // does not know the type would refuse the whole layout.
    SCARECROW,
}

/**
 * A stationary (but animated-in-place) object anchored to the hill's ground line at a continuous depth.
 *
 * [depthFraction] (0 farthest and smallest, 1 nearest and largest) decides both where it stands and how big it is
 * drawn ([SceneSpace.groundYFraction], [SceneSpace.depthScale]): within a category's narrow range a second fraction
 * for the size would move with the first. [tileFractionX] is its position along the object layer's tile, twice the
 * screen width, the period the hills tile on ([PaperRenderer.drawHillLayers]).
 *
 * [scale] is a **relative size variation around 1**, not a size: how big a house is belongs to houses
 * ([SceneSpace.SceneVariant]). A payload that stored the base size here is converted by the schema 1 -> 2 migration
 * in `CustomThemeData.kt`.
 *
 * [silhouette] is **which of its category's drawings this slot was dealt** ([SilhouetteDeal] says why it is
 * recorded). [UNDEALT] -- a random-theme layout, a theme saved without deals, a bare test candidate -- hashes the
 * drawing from the position.
 *
 * [savedTileX] is where the object stands in the street its theme saved, for one a stretch of that theme moves
 * ([EndlessStreets]): whether it stands at an amount is read there ([keepCandidate]), or an object saved because it stood
 * would be thinned a second time at each new place. [UNMOVED] for every other: it is read where it stands.
 */
data class StaticSceneObject(
    val type: SceneObjectType,
    val depthFraction: Float,
    val tileFractionX: Float,
    val scale: Float = 1f,
    val silhouette: Int = UNDEALT,
    val savedTileX: Float = UNMOVED,
) {
    /** The x the amounts read: the saved one, or its own. */
    val coinTileX: Float get() = if (savedTileX.isNaN()) tileFractionX else savedTileX

    companion object {
        /** No deal recorded: the drawing is hashed from the position. */
        const val UNDEALT = -1

        /** [savedTileX] of an object that stands where its street has it. */
        const val UNMOVED = Float.NaN
    }
}

/**
 * The vehicle types of the road. Only [PLAIN] takes the "Cars" category colours: the police car and the taxi are
 * the same tintable shells tinted with fixed constants in `drawCar`, the fire engine finished, non-tintable art, the
 * ambulance a white van the renderer draws from flat shapes (decision 121, [VehicleShapeTable]).
 *
 * [seatsTwo] is declared with the type, so a vehicle added later gets its answer here rather than from an exclusion
 * at a call site. The passenger is any of the four families, children included ([SeatedOccupants]); the fire engine
 * seats one because its cab glass is 19 units and holds one head, the ambulance one in its cab (decision 121).
 *
 * Which type drives in a slot is the fleet's deck's ([VehicleDeck], decision 123); a slot's own [CarObject.type], the
 * one a theme stores, is not what is drawn: it picks the plain cars that lend the parked cars their colours. No built-in
 * theme stores an [AMBULANCE]; a random theme's roll can store one ([RandomSceneGenerator.generateLayout]), and what is
 * drawn is the deck's card either way.
 */
enum class CarType(val seatsTwo: Boolean) {
    PLAIN(true),
    TAXI(true),
    POLICE(true),
    FIRE_TRUCK(false),
    AMBULANCE(false),
}

/**
 * A car that drives across the screen in its own loop, unaffected by home-screen parallax
 * scrolling: it lives on the road, not in the static background.
 */
data class CarObject(
    val laneYFraction: Float, // vertical position as a fraction of screen height
    val speedFraction: Float, // screen-widths per second
    val startDelaySeconds: Float,
    val color: Int,
    val reverse: Boolean = false,
    /** PLAIN for every call site that does not choose a vehicle. */
    val type: CarType = CarType.PLAIN,
)

/** The full set of interactive/decorative objects that belong to one theme's scene. */
data class SceneObjectLayout(
    val staticObjects: List<StaticSceneObject>,
    val cars: List<CarObject>,
    /**
     * How [staticObjects] are thinned by density: [DENSITY_SCHEME_FRACTION] for every generated
     * layout, and for a saved one whatever it was saved with (see [DENSITY_SCHEME_GRID]).
     */
    val densityScheme: Int = DENSITY_SCHEME_FRACTION,
    /**
     * A saved street's places among the houses that the loader moved, each to the place as the theme stores it
     * ([SceneObjectCatalog.placesClearedOnSavedStreet]); empty where nothing moved. The seven buildings take their
     * colours and people from the places as stored ([StorefrontStreet.identities]) and a save writes them back as
     * stored ([toJson]), so moving a place changes where it stands and nothing else.
     */
    val placesAsSaved: Map<StaticSceneObject, StaticSceneObject> = emptyMap(),
)

/**
 * Default per-theme object layouts. Every theme offers the same range for the 5 structural, user-editable categories
 * (houses, buildings, cars, umbrellas, trees): [CANDIDATES_PER_CATEGORY] slots each, generated rather than
 * hand-authored, so a quiet village or a dense city is the user's density sliders, not the theme. The seasonal
 * decorations are a second, independent set ([seasonalDecorationCandidates]), laid onto every theme by [layoutFor].
 */
object SceneObjectCatalog {

    /**
     * Forces a saved theme's traffic onto the lane pair the scene currently uses.
     *
     * **Lane position, speed, direction and loop slot are scene geometry, not theme data**: nothing in the app puts a
     * car anywhere but the canonical lanes ([SceneSpace]), so a stored lane coordinate is at best a stale copy of a
     * constant, and believed it would drag the painted road ([SceneObjectRenderer] derives it from the layout's lanes)
     * over the pavement. Moving a lane constant changes no schema shape, so this runs on **every** load. Kept: how many
     * cars, their colours and types. A car's lane comes from where it sat in its own theme's spread, so a two-lane
     * theme keeps its lanes; cars that all share one lane are alternated.
     */
    fun canonicaliseTraffic(cars: List<CarObject>): List<CarObject> {
        if (cars.isEmpty()) return cars
        val minLane = cars.minOf { it.laneYFraction }
        val maxLane = cars.maxOf { it.laneYFraction }
        val degenerate = maxLane - minLane < SceneSpace.MIN_ROAD_LANE_SPACING_FRACTION
        val midpoint = (minLane + maxLane) / 2f
        var nearCount = 0
        var farCount = 0
        return cars.mapIndexed { index, car ->
            val near = if (degenerate) index % 2 == 0 else car.laneYFraction >= midpoint
            val slot = if (near) nearCount++ else farCount++
            car.copy(
                laneYFraction = if (near) SceneSpace.ROAD_LANE_NEAR_Y_FRACTION else SceneSpace.ROAD_LANE_FAR_Y_FRACTION,
                speedFraction = if (near) SceneSpace.CAR_SPEED_NEAR else SceneSpace.CAR_SPEED_FAR,
                startDelaySeconds = CAR_LOOP_ENTRY_PROGRESS + CAR_LOOP_SPAN * slot / CAR_SLOTS_PER_LANE,
                // Direction follows the lane, so no two cars can meet head-on inside one.
                reverse = !near,
            )
        }
    }

    /**
     * A car candidate's own slot in the ten the road has: `queue slot * 2 + (near lane ? 0 : 1)`.
     *
     * **There are exactly ten in every theme**, the fact behind both [CarShell]'s body deal and [SeatedOccupants]'s:
     * anything hashed from a candidate's lane (one of two constants) and start delay (one of [CAR_SLOTS_PER_LANE]
     * points) chooses from ten values and can come out lopsided. This inverts the expression the candidate was
     * generated from, on the grid [canonicaliseTraffic] puts every stored theme on; a theme carrying more cars than
     * one loop holds wraps (the modulo) rather than piling the surplus onto one answer.
     */
    fun candidateIndexOf(spec: CarObject): Int {
        val slots = CAR_SLOTS_PER_LANE
        val raw = Math.round((spec.startDelaySeconds - CAR_LOOP_ENTRY_PROGRESS) * slots / CAR_LOOP_SPAN)
        val slot = ((raw % slots) + slots) % slots
        val near = spec.laneYFraction >= LANE_MIDPOINT
        return slot * 2 + if (near) 0 else 1
    }

    /** Halfway between the two lane constants: which side of it a car sits decides its lane. */
    private const val LANE_MIDPOINT =
        (SceneSpace.ROAD_LANE_NEAR_Y_FRACTION + SceneSpace.ROAD_LANE_FAR_Y_FRACTION) / 2f

    /**
     * **A car's lane as its identity reads it**: one of two fixed heights, 0.862 for the near lane and 0.834 for the far one,
     * whatever height the lanes are drawn at ([SceneSpace.ROAD_LANE_NEAR_Y_FRACTION] and [SceneSpace.ROAD_LANE_FAR_Y_FRACTION],
     * above the near row of decision 96). A car's colour coin and the frozen selection of `legacyKeepCar`, the repair's proof
     * of authorship, hash it with the car's start delay (`SceneCustomization.kt`): moving the lanes moves where the cars
     * drive, never which car is which, its colour or that proof.
     */
    fun identityLaneOf(spec: CarObject): Float =
        if (spec.laneYFraction >= LANE_MIDPOINT) IDENTITY_LANE_NEAR else IDENTITY_LANE_FAR

    private const val IDENTITY_LANE_NEAR = 0.862f
    private const val IDENTITY_LANE_FAR = 0.834f

    /** Same for every theme and every one of the 5 structural customizable categories -- see the
     * class doc. [seasonalDecorationCandidates] uses this same constant for its own categories. */
    const val CANDIDATES_PER_CATEGORY = 10

    /**
     * How far to the side of its house a parasol stands, as a fraction of the ground tile. Houses and parasols share
     * the slot grid (`(i + 0.5) / n`, jittered ±0.035) and the depth bands, so a parasol generated on its own would
     * stand in its house's doorway, and half a slot of phase still sits inside the jitters' sum: placed from its
     * house, its separation is one no jitter undoes (`GroundPilesAndParasolsTest`).
     */
    const val PARASOL_SIDE_OFFSET = 0.055f

    /**
     * How the cars of one lane are spaced around their loop. `progress` runs from -0.3 to 1.3 and wraps by subtracting
     * that 1.6 span, so a head start survives the wrap; the nth of a lane's [CAR_SLOTS_PER_LANE] cars starts one nth of
     * the span behind the one ahead, several car lengths at any screen size. `startDelaySeconds`, despite its name, is
     * this progress offset, subtracted from `progress` at construction.
     */
    const val CAR_LOOP_ENTRY_PROGRESS = 0.3f
    const val CAR_LOOP_SPAN = 1.6f
    const val CAR_SLOTS_PER_LANE = CANDIDATES_PER_CATEGORY / 2

    /**
     * The layout of [themeId] as a theme of it is saved and recognised: a built-in theme's street 0 (its plan,
     * [ShopPlanTable]) with its seasonal decorations. The wallpaper draws none of these as they are: its street is endless
     * ([EndlessStreets], decision 143), each stretch made from the theme's kind with a salt of its own; this is the street
     * a saved theme stores ([snapshotEntry][com.paperscrape.livewallpaper.ui.snapshotEntry]) and the one a saved built-in is
     * recognised by ([builtInSourceOf]).
     *  - **Random**: the street it was born with ([RandomSceneGenerator.generateLayout]).
     *  - **Saved from a random theme** (or imported from a file of one) **that knows it** ([CustomThemeEntry.randomSourceId],
     *    an override of a built-in's id too): that random theme's.
     *  - **Saved or imported**: the street as it was saved.
     */
    fun layoutFor(themeId: String, accentColor: Int): SceneObjectLayout {
        CustomThemeRegistry.randomSourceFor(themeId)?.let { random ->
            val born = RandomSceneGenerator.generateLayout(random, accentColor)
            return withEveryCategory(withTrees(born, random, random = true), random, accentColor) +
                seasonalDecorationCandidates(random, 0)
        }
        CustomThemeRegistry.overrideLayoutFor(themeId)?.let { saved ->
            return withEveryCategory(withTrees(withSeasonalDecorations(saved, themeId), themeId), themeId, accentColor)
        }
        val builtinLayout = builtinLayoutFor(themeId, accentColor)
        if (builtinLayout != null) return builtinLayout + seasonalDecorationCandidates(themeId, 0)
        CustomThemeRegistry.customEntry(themeId)?.let { entry ->
            return withEveryCategory(withTrees(withSeasonalDecorations(entry.layout, themeId), themeId), themeId, accentColor)
        }
        return SceneObjectLayout(staticObjects = emptyList(), cars = emptyList())
    }

    // ---- Every category on every street (`DESIGN_NOTES.md` decisions 102 and 104) ----------------------------------

    /** The kinds of the street a saved built-in gets back from its built-in ([withEveryCategory]). */
    private val STREET_KINDS = setOf(
        SceneObjectType.HOUSE, SceneObjectType.TREE, SceneObjectType.PALM_TREE, SceneObjectType.PARASOL, SceneObjectType.SKYSCRAPER,
    )

    /**
     * The built-in theme a saved layout was saved from, or null: by the seasonal decorations it carries (decision 89), or
     * else by its places among the houses ([StorefrontStreet.builtInStreetOf]), which every save of a built-in keeps --
     * so a theme saved before the decorations' candidates were saved is still found.
     */
    internal fun builtInSourceOf(saved: SceneObjectLayout): String? {
        val carried = saved.staticObjects.filter { isSeasonalDecorationCandidate(it) && it.type != SceneObjectType.SCARECROW }
        if (carried.isNotEmpty()) {
            // Every save holds street 0's decorations: a theme is saved from [layoutFor].
            val k = builtInDecorations.indexOfFirst { it.containsAll(carried) }
            if (k >= 0) return ThemeCatalog.ALL[k].id
        }
        return StorefrontStreet.builtInStreetOf(saved.staticObjects.filter { StorefrontStreet.isPlace(it) })
    }

    /**
     * [layout] with every category of the street, so no switch is locked because a theme has none (decision 102), and
     * cars where it has none (decision 104). A street that has a category keeps it as it is, but a random one whose trees,
     * houses or parasols keep none at the factory amount, which is given more beside them (decision 97).
     *  - **Saved from a built-in** ([builtInSourceOf]): the built-in's houses, trees, palms, parasols and towers the
     *    save left out, matched by kind and depth (the plan moves a candidate's x only, so a street saved before the
     *    plan moved it still matches) -- its trees and palms only where it kept one, else the ten [withTrees] gives it
     *    (decision 97) --, and its places only where it has none. A save left out what did not stand; the
     *    same coins keep the same ones standing, so at the saved amounts nothing new stands.
     *  - **From no built-in** (random, saved from a random, imported): from its own seed, the built-in streets' rules --
     *    the towers, the four places of a random street ([StorefrontStreet.RUN]) each moved to where its front is clear
     *    of what stands on the street, the trees [withTrees] gives it among them, as the built-in streets' are
     *    ([separateShopFrontages]: under 40 % covered, no trunk across it, a tree stepping aside only where no
     *    spot is clear), the houses in the built-in streets' two bands and a parasol beside each (beside those bands'
     *    places where it has no house); an added house across a place's front is left out (a parasol puts nothing in
     *    front of one), and so is an added place no spot leaves clear (the clearest stays where none is).
     *  - **No car**: the built-in streets' ten candidates, and with them the road.
     * What it adds starts off where the theme is born without it (`defaultCustomizationFor`); a saved theme keeps the
     * switches it was saved with. [salt] is a stretch's of the endless street ([EndlessStreets.randomStreet]), 0 for the
     * street a theme is born with: what is added is dealt from the theme's seed with it, the cars without it.
     */
    internal fun withEveryCategory(layout: SceneObjectLayout, themeId: String, accentColor: Int, salt: Int = 0): SceneObjectLayout {
        val objects = layout.staticObjects
        val seed = themeId.hashCode() xor salt
        val cars = layout.cars.ifEmpty { generateCarCandidates(themeId.hashCode() + 6, accentColor) }
        val source = builtInSourceOf(layout)
        if (source != null) {
            val full = builtinLayoutFor(source, accentColor) ?: return layout.copy(cars = cars)
            val hasPlace = objects.any { StorefrontStreet.isPlace(it) }
            // A street saved with no tree and no palm keeps the ten its own seed gives it ([withTrees], decision 97).
            val hasTrees = objects.any { it.type == SceneObjectType.TREE || it.type == SceneObjectType.PALM_TREE }
            val added = full.staticObjects.filter { c ->
                c.type in STREET_KINDS &&
                    (hasTrees || (c.type != SceneObjectType.TREE && c.type != SceneObjectType.PALM_TREE)) &&
                    if (StorefrontStreet.isPlace(c)) !hasPlace
                    else objects.none { it.type == c.type && kotlin.math.abs(it.depthFraction - c.depthFraction) < SAME_DEPTH }
            }
            return layout.copy(staticObjects = objects + added, cars = cars)
        }
        var street: List<StaticSceneObject> = objects
        val hasTower = objects.any { it.type == SceneObjectType.SKYSCRAPER && !StorefrontStreet.isPlace(it) }
        val hasPlace = objects.any { StorefrontStreet.isPlace(it) }
        if (!hasTower || !hasPlace) {
            val buildings = buildingCandidates(seed)
            if (!hasTower) street = street + buildings.filter { !StorefrontStreet.isPlace(it) }
            if (!hasPlace) {
                street = separateShopFrontages(street + buildings.filter { StorefrontStreet.isPlace(it) }.take(StorefrontStreet.RUN))
                // A place no spot of the street leaves clear -- its own houses, which never move, in the way all along --
                // is left out; the clearest stays where none is clear.
                val added = street.filter { StorefrontStreet.isPlace(it) }
                val blocked = added.filter { frontCoverage(street, it) > SHOP_MAX_OCCLUSION || frontCrossed(street, it) }
                val dropped = if (blocked.size == added.size) blocked - blocked.minBy { frontCoverage(street, it) } else blocked
                street = street.filter { o -> dropped.none { it === o } }
            }
        }
        val places = street.filter { StorefrontStreet.isPlace(it) }
        val dealtHouses = dealtHousesOf(seed, 0)
        // A random theme whose trees, houses or parasols -- its own, or those it is given -- keep none at the factory
        // amount is given more, beside its own, until one stands: with the switch on, as it ships or turned on, it shows
        // them, never none (decision 97). The trees: another seed's ten where neither its own nor [withTrees]'s stand, or
        // where a place parked by [separateShopFrontages] moved the one that did.
        val random = RandomSceneGenerator.isRandomThemeId(themeId)
        val scheme = layout.densityScheme
        fun standsNone(objects: List<StaticSceneObject>) = random && objects.none { standsAsShipped(it, scheme) }
        if (standsNone(street.filter { it.type == SceneObjectType.TREE || it.type == SceneObjectType.PALM_TREE })) {
            val before = street
            street = street + firstStanding(scheme, emptyList()) { k ->
                clearOf(places, before, generateStaticCandidates(SceneObjectType.TREE, seed + 5 + k * GIVEN_SEED_STEP, 0.18f..1.0f))
            }
        }
        var houses = street.filter { it.type == SceneObjectType.HOUSE }
        if (houses.isEmpty() || standsNone(houses)) {
            val before = street
            val given = clearOf(places, before, dealtHouses).let { first ->
                if (!standsNone(first)) first else firstStanding(scheme, first) { k -> clearOf(places, before, dealtHousesOf(seed, k)) }
            }
            houses = houses + given
            street = street + given
        }
        val ownParasols = street.filter { it.type == SceneObjectType.PARASOL }
        if (ownParasols.isEmpty() || standsNone(ownParasols)) {
            // Beside its houses; where it has none, beside the built-in streets' house places, and on a random theme
            // where none of those beside its houses stands, beside those places too.
            val beside = clearOf(places, street, parasolsBeside(houses, seed + 4))
            street = street + beside
            if (beside.isEmpty() || standsNone(beside)) {
                val before = street
                val first = clearOf(places, before, parasolsBeside(dealtHouses, seed + 4))
                street = street + if (!standsNone(first)) first else {
                    firstStanding(scheme, first) { k -> clearOf(places, before, parasolsBeside(dealtHousesOf(seed, k), seed + 4)) }
                }
            }
        }
        return layout.copy(staticObjects = street, cars = cars)
    }

    /**
     * The built-in streets' houses ([withEveryCategory]'s) from a street's own seed ([k] 0) or the [k]th after it, dealt by
     * its [seed]: where none of the first ten a random street is given would stand at the factory amount, the next ten.
     */
    private fun dealtHousesOf(seed: Int, k: Int): List<StaticSceneObject> = SilhouetteDeal.dealtAcross(
        generateSplitStaticCandidates(SceneObjectType.HOUSE, seed + 1 + k * GIVEN_SEED_STEP, 0.28f..0.48f, 0.62f..0.95f), seed,
    )

    /**
     * The first of [attempt]`(1)`, [attempt]`(2)`, ... of which one stands at the factory amount ([standsAsShipped]);
     * [first] -- the street's own ten, or none for the trees -- if none of [GIVEN_ATTEMPTS] does.
     */
    private inline fun firstStanding(scheme: Int, first: List<StaticSceneObject>, attempt: (Int) -> List<StaticSceneObject>): List<StaticSceneObject> {
        for (k in 1 until GIVEN_ATTEMPTS) {
            val next = attempt(k)
            if (next.any { standsAsShipped(it, scheme) }) return next
        }
        return first
    }

    /** How many sets of ten a random street is offered, its own first, before its own are kept ([firstStanding]); for the
     * trees, before none is added. */
    private const val GIVEN_ATTEMPTS = 16

    /** The step between the seeds [dealtHousesOf] and the trees' attempts try, one seed an attempt. */
    private const val GIVEN_SEED_STEP = 7919

    /** Whether [o] stands at the factory amount of its category ([SceneCustomization.DEFAULT], every category on). */
    private fun standsAsShipped(o: StaticSceneObject, scheme: Int): Boolean = SceneCustomization.DEFAULT.keepCandidate(o, scheme)

    /**
     * The street that settings stored for [themeId] before decisions 102 and 104 were drawn over, where it may lack a
     * category ([readAsDrawnBefore]): [stored], the layout stored beside them, or else the theme's own -- a random theme's
     * born street, a saved or imported theme's stored layout. Null for a built-in theme or a street saved from one, which
     * the catalogue completes from the built-in's own candidates.
     */
    internal fun streetDrawnBefore(themeId: String?, stored: SceneObjectLayout? = null): SceneObjectLayout? {
        if (stored != null) return stored.takeIf { builtInSourceOf(it) == null }
        if (themeId == null) return null
        if (RandomSceneGenerator.isRandomThemeId(themeId)) {
            val born = RandomSceneGenerator.born(themeId)
            return SceneObjectLayout(staticObjects = born.staticObjects, cars = List(born.carCount) { BORN_CAR })
        }
        val saved = CustomThemeRegistry.overrideLayoutFor(themeId) ?: CustomThemeRegistry.customEntry(themeId)?.layout ?: return null
        return saved.takeIf { builtInSourceOf(it) == null }
    }

    /** A stand-in for a born car in [streetDrawnBefore]: only how many there are is read. */
    private val BORN_CAR = CarObject(
        laneYFraction = SceneSpace.ROAD_LANE_NEAR_Y_FRACTION, speedFraction = SceneSpace.CAR_SPEED_NEAR,
        startDelaySeconds = CAR_LOOP_ENTRY_PROGRESS, color = 0, reverse = false, type = CarType.PLAIN,
    )

    /** Two candidates of one kind this close in depth are one ([withEveryCategory]); the candidates' depths are 0.02 or more apart. */
    private const val SAME_DEPTH = 1e-4f

    /**
     * Of [candidates], in their order, those that can stand on [street] beside the ones kept before them: none standing in
     * front of one of [places] that takes its front past [SHOP_MAX_OCCLUSION] covered by everything nearer, or crosses it
     * with a trunk -- the built-in streets' plan keeps neither ([separateShopFrontages]).
     */
    private fun clearOf(places: List<StaticSceneObject>, street: List<StaticSceneObject>, candidates: List<StaticSceneObject>): List<StaticSceneObject> {
        val kept = ArrayList<StaticSceneObject>()
        for (c in candidates) {
            val before = street + kept
            val trial = before + c
            val spoils = places.any { p ->
                c.depthFraction > p.depthFraction && (
                    frontCrossed(listOf(p, c), p) ||
                        frontCoverage(trial, p).let { it > SHOP_MAX_OCCLUSION && it > frontCoverage(before, p) + 1e-4f }
                    )
            }
            if (!spoils) kept += c
        }
        return kept
    }

    /**
     * [layout] with trees, if its street has no tree and no palm: a random, a saved or an imported theme can have none,
     * and *Show Trees* then has something to show (`DESIGN_NOTES.md` §12, decision 97). Ten candidates from the theme's own
     * seed by the rule the built-in streets plant theirs by -- one in each tenth of the tile, 0.18 to 1.0 deep -- in the
     * theme's colours, thinned by the Trees page's *Density* as every street's. **No trunk across a door**: a tree standing in front of a
     * place among the houses whose trunk would cross its front is left out, as the built-in streets' plan keeps it so.
     * A street that has trees or palms is left as it is, but for a [random] theme whose own keep none at the factory
     * amount, which is given the ten as well, beside its own. [salt] is a stretch's of the endless street, 0 for the street a theme is born with.
     */
    internal fun withTrees(layout: SceneObjectLayout, themeId: String, random: Boolean = false, salt: Int = 0): SceneObjectLayout {
        val own = layout.staticObjects.filter { it.type == SceneObjectType.TREE || it.type == SceneObjectType.PALM_TREE }
        // A random theme whose own trees keep none at the factory amount gets the ten too: a random theme with *Show
        // Trees* on shows trees as it ships, never none (decision 97). Its own trees stay where they are.
        val ownStand = if (random) own.any { SceneCustomization.DEFAULT.keepCandidate(it, layout.densityScheme) } else own.isNotEmpty()
        if (ownStand) return layout
        val places = layout.staticObjects.filter { StorefrontStreet.isPlace(it) }
        val trees = generateStaticCandidates(SceneObjectType.TREE, (themeId.hashCode() xor salt) + 5, 0.18f..1.0f)
            .filter { tree -> places.none { place -> trunkAcross(tree, place) } }
        return layout.copy(staticObjects = layout.staticObjects + trees)
    }

    /** Whether [tree] stands in front of [place] with its trunk across the place's front, at the reference viewport. */
    private fun trunkAcross(tree: StaticSceneObject, place: StaticSceneObject): Boolean {
        if (tree.depthFraction <= place.depthFraction) return false
        val trunk = occluderBoxes(tree).last()
        val front = frontRect(place)
        val tile = REF_SCREEN_W * 2f
        for (shift in floatArrayOf(-tile, 0f, tile)) {
            if (trunk[0] + shift < front[2] && trunk[2] + shift > front[0]) return true
        }
        return false
    }

    /**
     * The cars the **built-in** [themeId] defines, ignoring any saved override: what [repairBuiltInOverrides] compares
     * a damaged override with. Empty for an id that is not a built-in, so a standalone custom theme is never repaired.
     */
    internal fun builtinCarsFor(themeId: String, accentColor: Int): List<CarObject> =
        builtinLayoutFor(themeId, accentColor)?.cars.orEmpty()

    // --- Uniform candidate generation for the 5 structural categories ----------------------

    /**
     * [CANDIDATES_PER_CATEGORY] candidate slots for one category, spread along the tile with a little jitter so they
     * do not read as a grid, the same for the same seed; candidate `i` stands at [candidateDepth] in [depthRange].
     */
    private fun generateStaticCandidates(
        type: SceneObjectType,
        seed: Int,
        depthRange: ClosedFloatingPointRange<Float>,
    ): List<StaticSceneObject> {
        val rnd = Random(seed)
        val n = CANDIDATES_PER_CATEGORY
        return (0 until n).map { i ->
            val slot = (i + 0.5f) / n
            val jitter = (rnd.nextFloat() - 0.5f) * (1f / n) * 0.7f
            val tileFractionX = (slot + jitter).coerceIn(0.015f, 0.985f)
            StaticSceneObject(type, depthFraction = candidateDepth(i, n, depthRange), tileFractionX = tileFractionX, scale = sizeVariation(rnd))
        }
    }

    /** The depth of candidate [i] of [n] in [depthRange]: [generateStaticCandidates]'s, [isSeasonalDecorationCandidate]'s and [GENERATED_SCHOOL_DEPTH]'s. */
    private fun candidateDepth(i: Int, n: Int, depthRange: ClosedFloatingPointRange<Float>): Float =
        depthRange.start + (i / (n - 1).toFloat().coerceAtLeast(1f)) * (depthRange.endInclusive - depthRange.start)

    /**
     * One candidate's size variation, from one spread for every category ("some houses are bigger than others" says the
     * same whatever the category); how big the category is comes from [SceneSpace.SceneVariant].
     */
    private fun sizeVariation(rnd: Random): Float {
        val spread = SceneSpace.SIZE_VARIATION_SPREAD
        return (1f - spread / 2f + rnd.nextFloat() * spread).coerceAtLeast(SceneSpace.MIN_SIZE_VARIATION)
    }

    /**
     * One parasol per house, [PARASOL_SIDE_OFFSET] to its side, the side alternating by index (even indices to the right);
     * only the size roll is the parasol's own. The street's parasols are not drawn (decision 137): they stay in the
     * layouts and in the saved themes.
     */
    private fun parasolsBeside(houses: List<StaticSceneObject>, seed: Int): List<StaticSceneObject> {
        val rnd = Random(seed)
        return houses.mapIndexed { i, house ->
            val side = if (i % 2 == 0) 1f else -1f
            val x = (house.tileFractionX + side * PARASOL_SIDE_OFFSET).coerceIn(0.015f, 0.985f)
            StaticSceneObject(
                SceneObjectType.PARASOL,
                depthFraction = house.depthFraction,
                tileFractionX = x,
                scale = sizeVariation(rnd),
            )
        }
    }

    /**
     * [generateStaticCandidates] in two depth bands: even candidates in [backRange], near the hill crest, odd ones in
     * [frontRange], near the road, since one narrow band reads as flat. Density thinning keeps each candidate by its own
     * hash ([SceneCustomization.keepCandidate]), so both bands drain at the same expected rate.
     */
    private fun generateSplitStaticCandidates(
        type: SceneObjectType,
        seed: Int,
        backRange: ClosedFloatingPointRange<Float>,
        frontRange: ClosedFloatingPointRange<Float>,
    ): List<StaticSceneObject> {
        val rnd = Random(seed)
        val n = CANDIDATES_PER_CATEGORY
        val halfCount = (n / 2).coerceAtLeast(1)
        return (0 until n).map { i ->
            val slot = (i + 0.5f) / n
            val jitter = (rnd.nextFloat() - 0.5f) * (1f / n) * 0.7f
            val tileFractionX = (slot + jitter).coerceIn(0.015f, 0.985f)
            val range = if (i % 2 == 0) backRange else frontRange
            val withinBand = (i / 2) / (halfCount - 1).toFloat().coerceAtLeast(1f)
            val depthFraction = range.start + withinBand * (range.endInclusive - range.start)
            StaticSceneObject(type, depthFraction = depthFraction, tileFractionX = tileFractionX, scale = sizeVariation(rnd))
        }
    }

    /** The car candidates: five a lane, uniformly spaced around the loop, the lane by the candidate's index so every
     * theme offers both. **A car's lane decides its direction** (the near lane runs right), so no two cars meet
     * head-on in one lane; whether both lanes are populated is the density's ([CarSelection]: just above 0 one car, at 0 none).
     * The type is dealt per index from [CAR_TYPE_DEAL]: it is what the theme stores ([CarObject.type]); what drives in a
     * slot is the deck's card ([VehicleDeck], decision 123). */
    internal fun generateCarCandidates(seed: Int, accentColor: Int): List<CarObject> {
        val types = capSpecialsToOnePerType(dealtCarTypes(seed, CANDIDATES_PER_CATEGORY))
        return (0 until CANDIDATES_PER_CATEGORY).map { i ->
            val nearLane = i % 2 == 0
            val slot = i / 2 // position of this car within its own lane's queue
            CarObject(
                laneYFraction = if (nearLane) SceneSpace.ROAD_LANE_NEAR_Y_FRACTION else SceneSpace.ROAD_LANE_FAR_Y_FRACTION,
                // One speed per lane, so nothing in a queue drives through the car ahead; the far
                // lane's is derived from its depth.
                speedFraction = if (nearLane) SceneSpace.CAR_SPEED_NEAR else SceneSpace.CAR_SPEED_FAR,
                // Evenly spaced, and kept so by the wrap ([CarRuntime], `SceneObjectRenderer.update`).
                startDelaySeconds = CAR_LOOP_ENTRY_PROGRESS + CAR_LOOP_SPAN * slot / CAR_SLOTS_PER_LANE,
                color = accentColor, // live-recolored by SceneCustomization anyway (PLAIN only)
                // The near lane drives right; `reverse` sends a car left.
                reverse = !nearLane,
                type = types[i],
            )
        }
    }

    /**
     * At most one of each special type among the types a candidate set stores ([CarObject.type]): the first of each is
     * kept, and a surplus special becomes [CarType.PLAIN] and keeps its slot, lane, speed and colour. [CAR_TYPE_DEAL]
     * holds one police car, one taxi and one fire engine, so on a built-in theme this changes nothing;
     * `RandomSceneGenerator` rolls its types one by one and calls it, and a payload older than schema 4 is capped once
     * when it is read (`CustomThemeData`'s `migrateDuplicateSpecialVehicles`). The road shows at most one of each special
     * type whatever the types stored: what drives in a slot is the deck's card ([VehicleDeck], decision 123), held by one
     * slot at a time. The stored types pick the plain cars that lend the parked cars their colours.
     */
    internal fun capSpecialsToOnePerType(rolled: List<CarType>): List<CarType> {
        val seen = HashSet<CarType>()
        return rolled.map { type ->
            when {
                type == CarType.PLAIN -> type
                seen.add(type) -> type
                else -> CarType.PLAIN
            }
        }
    }

    /**
     * The ten types [generateCarCandidates] stores ([CarObject.type]), dealt across its ten slots: **the declared
     * weights, dealt exactly rather than rolled**, seven plain and one police car, one taxi and one fire engine, which is
     * 70/10/10/10 on ten slots ([SeededBalance.drawCount]'s argument, where the fraction comes out whole). What drives in
     * a slot is the deck's card ([VehicleDeck], decision 123), whatever the types stored.
     */
    private val CAR_TYPE_DEAL: List<CarType> = listOf(
        CarType.PLAIN, CarType.PLAIN, CarType.PLAIN, CarType.PLAIN,
        CarType.PLAIN, CarType.PLAIN, CarType.PLAIN,
        CarType.POLICE, CarType.TAXI, CarType.FIRE_TRUCK,
    )

    /** Which entry of [CAR_TYPE_DEAL] each of [slotCount] candidates gets. See [SilhouetteDeal]
     *  for why the expression is `(rotation + rank) % size` and not a rank alone. */
    private fun dealtCarTypes(seed: Int, slotCount: Int): List<CarType> {
        val size = CAR_TYPE_DEAL.size
        val rotation = (CandidateNoise.value(seed, 0, CH_CAR_TYPE_ROTATION) * size)
            .toInt().coerceIn(0, size - 1)
        return (0 until slotCount).map { slot ->
            val rank = SeededBalance.rankOf(
                seed, CH_CAR_TYPE, slot, slotCount, addressStride = 1, addressOffset = 0,
            )
            CAR_TYPE_DEAL[(rotation + rank) % size]
        }
    }

    /** Which slot gets which vehicle type. */
    private const val CH_CAR_TYPE = 52

    /** Where the type multiset starts, so a shorter inventory still varies by theme. */
    private const val CH_CAR_TYPE_ROTATION = 53

    /** The 5-category candidate set of a built-in street, [street] its row of [shopPlan]; Beach and Desert plant palms under the same
     * "Trees" settings ([SceneCustomization]'s `configFor`). The depth ranges use the **whole** 0..1 band, the road
     * standing below it by construction ([SceneSpace]):
     * - SKYSCRAPER: 0.0-0.80, towers below [SceneSpace.BUILDING_TOWER_MAX_DEPTH] and shop fronts above it;
     * - HOUSE: 0.28-0.48 and 0.62-0.95 ([generateSplitStaticCandidates]), each PARASOL at its house's depth;
     * - TREE or PALM_TREE: 0.18-1.0, past both house bands, so trees interleave with houses at every depth.
     */
    private fun uniformCandidates(themeId: String, street: List<StaticSceneObject>, accentColor: Int): SceneObjectLayout =
        SceneObjectLayout(staticObjects = street, cars = generateCarCandidates(themeId.hashCode() + 6, accentColor))

    /**
     * Every static object of a generated street, the shops still at their generated slots. Silhouettes are dealt
     * here, where the seed and the slot index are both in hand ([SilhouetteDeal]); the buildings' in
     * [buildingCandidates], after it settles which is a tower and which a place, since the catalogue follows from
     * that. The plan moves only `tileFractionX`, so it cannot disturb a deal. [salt], `xor`ed into the id's hash, is 0 for
     * street 0 and a stretch's own salt on the endless street ([EndlessStreets.builtInStreet]).
     */
    internal fun streetBeforeShops(themeId: String, treeType: SceneObjectType, salt: Int = 0): List<StaticSceneObject> {
        val seed = themeId.hashCode() xor salt
        val houses = SilhouetteDeal.dealtAcross(
            generateSplitStaticCandidates(SceneObjectType.HOUSE, seed + 1, 0.28f..0.48f, 0.62f..0.95f),
            seed,
        )
        return buildingCandidates(seed) +
            houses +
            generateStaticCandidates(treeType, seed + 5, 0.18f..1.0f) +
            parasolsBeside(houses, seed + 4)
    }

    // ---- Shop-front visibility ----------------------------------------------------------------------------------
    //
    // A frontage nobody can see is artwork nobody gets, and slot arithmetic per category keeps nothing nearer off a
    // shop: this pass does, at layout time, by moving the *shop* sideways (never its depth, which is what makes it a
    // shop). It measures the union of everything nearer over the ENTIRE front, buildings, crowns and trunks, and
    // no vertical member may cross the front: a single occluder's share, or the lower half alone, passes a trunk
    // planted over a door. Twin storefronts are not a matter of spacing (an object is on screen for more than half
    // the tile's scroll): which building stands in a place is the dice's ([BuildingDice]).

    /** The reference viewport the occlusion geometry is evaluated at, 1080x2340. The overlap
     * *fractions* barely move with aspect ratio, but they are not exactly invariant, so the
     * number in the rule names its frame. */
    private const val REF_SCREEN_W = 1080f
    private const val REF_SCREEN_H = 2340f

    /** Occlusion of a shop's WHOLE front (the union of every nearer box) above which it is moved, and the margin a
     * move aims under. */
    private const val SHOP_MAX_OCCLUSION = 0.40f
    private const val SHOP_TARGET_OCCLUSION = 0.32f

    /** How far past the shop's front edge a stepped-aside tree is pushed, in reference px. */
    private const val TREE_STEP_ASIDE_MARGIN_PX = 4f

    /**
     * The building candidates of a generated street, each with its silhouette dealt: **five places among the houses
     * and five towers** (`DESIGN_NOTES.md` decision 60). Six of the ten stand in the shop band (0.356 to 0.800);
     * [singleShopPerVariant] keeps the middle one of each third (0.444, 0.622, 0.800) and lays the other three on the
     * skyline at 0.05, 0.15 and 0.25, and [placesReturned] stands two of those back (0.356, 0.711). The school
     * third's 0.533 stays the tower at 0.15, the middle, whose depth is the same whether one or three interleave. The
     * crowns are dealt over the seven tower slots of the three-place street, so every tower has the height, colour
     * and crown it has there: the same skyline less two towers.
     *
     * A place's own silhouette, dealt over the five from its row's catalogue ([SilhouetteDeal.catalogueFor]), is what
     * a saved copy keeps; the built-in street takes its seven buildings' identity from [StorefrontStreet.identities].
     */
    private fun buildingCandidates(seed: Int): List<StaticSceneObject> {
        val generated = generateStaticCandidates(SceneObjectType.SKYSCRAPER, seed + 2, 0.0f..0.80f)
        val threePlaces = singleShopPerVariant(generated)
        // The crowns, dealt over the seven tower slots of the three-place street.
        val crowns = SilhouetteDeal.dealtAcross(threePlaces, seed)
        val fivePlaces = placesReturned(generated, threePlaces)
        val places = SilhouetteDeal.dealtAcross(fivePlaces.filter { isShop(it) }, seed)
        var next = 0
        return fivePlaces.mapIndexed { i, o -> if (isShop(o)) places[next++] else crowns[i] }
    }

    /**
     * [threePlaces] with the candidates it laid on the skyline back where they were generated, all but the middle
     * one, which keeps its tower depth. See [buildingCandidates].
     */
    private fun placesReturned(generated: List<StaticSceneObject>, threePlaces: List<StaticSceneObject>): List<StaticSceneObject> {
        val laidOnSkyline = generated.indices.filter { isShop(generated[it]) && !isShop(threePlaces[it]) }
        val staysTower = laidOnSkyline.getOrNull(laidOnSkyline.size / 2)
        return threePlaces.mapIndexed { i, o -> if (i in laidOnSkyline && i != staysTower) generated[i] else o }
    }

    /**
     * Keeps one shop-band candidate per row of the size table, the first step of [buildingCandidates]: the
     * depth-middle one of each row's band, since a band's extremes are the smallest and largest the street offers and
     * a shop should read as an ordinary building of its row. The others keep slot, x, size roll and category (so the
     * sliders govern the same ten candidates) and move to tower depths, interleaved between the generated ones.
     * **A row with no band here is never drawn**, and a census of the scene does not show its absence.
     */
    private fun singleShopPerVariant(candidates: List<StaticSceneObject>): List<StaticSceneObject> {
        val shopIndices = candidates.indices.filter {
            candidates[it].depthFraction >= SceneSpace.BUILDING_TOWER_MAX_DEPTH
        }
        fun middleByDepth(indices: List<Int>): Int? =
            indices.sortedBy { candidates[it].depthFraction }.let { if (it.isEmpty()) null else it[it.size / 2] }
        fun inBand(from: Float, to: Float): Int? = middleByDepth(
            shopIndices.filter { candidates[it].depthFraction >= from && candidates[it].depthFraction < to },
        )
        val kept = setOfNotNull(
            inBand(SceneSpace.BUILDING_TOWER_MAX_DEPTH, SceneSpace.RESTAURANT_MAX_DEPTH),
            inBand(SceneSpace.RESTAURANT_MAX_DEPTH, SceneSpace.SCHOOL_MAX_DEPTH),
            inBand(SceneSpace.SCHOOL_MAX_DEPTH, Float.POSITIVE_INFINITY),
        )
        val demotedCount = shopIndices.size - kept.size
        var rank = 0
        return candidates.mapIndexed { i, c ->
            if (i !in shopIndices || i in kept) c
            else c.copy(
                depthFraction = SceneSpace.BUILDING_TOWER_MAX_DEPTH * (2 * rank++ + 1) /
                    (2f * demotedCount.coerceAtLeast(1)),
            )
        }
    }

    /**
     * Half-width of a variant, in its own sprite units, as the occlusion pass models it: for the houses and the tower
     * the wider side of the ink over every piece of every slot, since a narrower model accepts fronts more covered
     * than it computes.
     */
    private fun halfWidthUnits(variant: SceneSpace.SceneVariant): Float = when (variant) {
        SceneSpace.SceneVariant.HOUSE_SMALL -> 58.7f
        SceneSpace.SceneVariant.HOUSE_LARGE -> 77.1f
        SceneSpace.SceneVariant.TOWER -> 35.9f
        // **A place is as wide as the widest of the six it is planned with** ([Storefront.PLANNED]; the hospital is
        // no wider), at the place's metre; [frontRects] keeps the six apart where the covered share is measured.
        SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.SCHOOL, SceneSpace.SceneVariant.BAR ->
            Storefront.PLANNED.maxOf { it.halfWidthUnits } * placeMetre(variant)
        // The plan's single crown ([PLANNED_TREE_CROWN]) spans x -50..51: the wider side governs a symmetric reach.
        SceneSpace.SceneVariant.TREE -> 51f
        // The palm leans: `CROWN_HALF_WIDTH` (28) is its crown's half-width about the crown's own centre, 7 units
        // right of the foot, and the lean side's ink reaches 34 units right of it (SpriteOccluderTable.PALM_CROWN).
        // A palm the step-aside parks to a shop's LEFT can overhang the front by up to 6 units less the 4 px margin.
        // The step-aside can run on any stretch of the endless street ([EndlessStreets.freed]) and on a street of no
        // built-in given places ([withEveryCategory]); there each front is measured again with the palm's leaning crown
        // ([occluderBoxes]): a stretch [EndlessStreets.worstFront] finds over the limit is made again, up to
        // [EndlessStreets.FRONT_TRIES] times, and [withEveryCategory] leaves out a place left over it (the clearest stays
        // where none is clear). The model stays as it is: changing it would move the stretches.
        SceneSpace.SceneVariant.PALM_TREE -> PalmSpriteLayout.CROWN_HALF_WIDTH
        else -> 0f
    }

    /**
     * How far, in units of its drawing, the widest shape the dice can give [o] reaches either side of its foot: a house's
     * or a tower's family's widest ([halfWidthUnits]); a place the widest of the seven at its metre; 0 for anything else.
     */
    internal fun inkHalfWidthUnits(o: StaticSceneObject): Float {
        val v = SceneObjectRenderer.variantFor(o)
        return when {
            isShop(o) -> Storefront.ALL.maxOf { it.halfWidthUnits } * placeMetre(v)
            o.type == SceneObjectType.HOUSE || o.type == SceneObjectType.SKYSCRAPER -> halfWidthUnits(v)
            else -> 0f
        }
    }

    internal fun isShop(o: StaticSceneObject) =
        o.type == SceneObjectType.SKYSCRAPER && o.depthFraction >= SceneSpace.BUILDING_TOWER_MAX_DEPTH

    /**
     * A place's metre: `spriteUnitsTall / unitsTall` of its own family, the scale any building standing in it is
     * drawn at (every piece of the neighbourhood is one metre a unit).
     */
    private fun placeMetre(variant: SceneSpace.SceneVariant): Float =
        variant.spriteUnitsTall / NeighbourhoodTable.FAMILIES.getValue(variant).unitsTall

    /**
     * Moves every shop to the nearest position where its front is neither covered past [SHOP_MAX_OCCLUSION] by the
     * union of every nearer box ([occluderBoxes]) nor crossed by a trunk, which splits the door however
     * little area it costs. Extents come from [SceneObjectRenderer.effectiveScaleFor], as the renderer's do.
     *  - **Nearest shop first**: a shop settles against what is nearer, so the deeper ones route around it.
     *  - **Positions are scanned, not nudged**: probes step out from the shop's slot a hundredth of the tile at a
     *    time, alternating sides, and the first uncrossed one under [SHOP_TARGET_OCCLUSION] wins (nudging away from
     *    the worst occluder oscillates between two houses); failing that, the nearest under the ceiling.
     *  - **Trees step aside as a last resort**: the shop parks at its least-covered probe and every tree touching
     *    its front moves clear. Houses never move, so the probes route around them; a parasol puts nothing in front of
     *    a shop ([occluderBoxes]). Up to five sweeps, until one moves nothing.
     * What stands in front of a shop does not move while its probes are scanned, so its boxes and trunks are measured once
     * a shop ([nearerBoxes], [nearerMembers]), not once a probe.
     */
    internal fun separateShopFrontages(objects: List<StaticSceneObject>): List<StaticSceneObject> {
        val out = objects.toMutableList()
        val byDepthNearestFirst = out.indices.sortedByDescending { out[it].depthFraction }
        repeat(5) {
            var moved = false
            for (i in byDepthNearestFirst) {
                val shop = out[i]
                if (!isShop(shop)) continue
                val boxes = nearerBoxes(out, shop)
                val members = nearerMembers(out, shop)
                if (coverageBy(boxes, shop) <= SHOP_MAX_OCCLUSION && !crossedBy(members, shop)) continue
                var best = shop.tileFractionX
                var bestCoverage = Float.MAX_VALUE
                var found = false
                var ceilingSlot: Float? = null
                for (step in 1..50) {
                    for (sign in intArrayOf(1, -1)) {
                        val candidate = shop.copy(
                            tileFractionX = (shop.tileFractionX + sign * step * 0.01f).mod(1f),
                        )
                        if (crossedBy(members, candidate)) continue
                        val covered = coverageBy(boxes, candidate)
                        if (covered <= SHOP_TARGET_OCCLUSION) {
                            out[i] = candidate
                            found = true
                            break
                        }
                        if (covered <= SHOP_MAX_OCCLUSION && ceilingSlot == null) {
                            ceilingSlot = candidate.tileFractionX
                        }
                        if (covered < bestCoverage) {
                            bestCoverage = covered
                            best = candidate.tileFractionX
                        }
                    }
                    if (found) break
                }
                if (!found && ceilingSlot != null) {
                    out[i] = shop.copy(tileFractionX = ceilingSlot)
                    found = true
                }
                if (!found) {
                    out[i] = shop.copy(tileFractionX = best)
                    val parked = out[i]
                    val f = frontRect(parked)
                    val cx = (f[0] + f[2]) / 2f
                    for (j in out.indices) {
                        val o = out[j]
                        if (o.type != SceneObjectType.TREE && o.type != SceneObjectType.PALM_TREE) continue
                        if (o.depthFraction <= parked.depthFraction) continue
                        val touches = occluderBoxes(o).any { box ->
                            val b = wrapBoxToward(box, cx)
                            b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3]
                        }
                        if (!touches) continue
                        val tile = REF_SCREEN_W * 2f
                        val reach = halfWidthUnits(SceneObjectRenderer.variantFor(o)) *
                            SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H)
                        val rawDx = (o.tileFractionX * tile - cx).mod(tile)
                        val dx = if (rawDx > tile / 2f) rawDx - tile else rawDx
                        val target = if (dx >= 0f) f[2] + reach + TREE_STEP_ASIDE_MARGIN_PX
                        else f[0] - reach - TREE_STEP_ASIDE_MARGIN_PX
                        out[j] = o.copy(tileFractionX = (target / tile).mod(1f))
                    }
                }
                moved = true
            }
            if (!moved) return out
        }
        return out
    }

    // ---- The plan of the places ---------------------------------------------------------------------------------
    //
    // Every built-in street has one skeleton: candidate i at slot (i + 0.5) / 10 and at a depth growing with i, so the
    // near trees and houses stand at the tile's right, where a trunk crosses a place's front at
    // nearly every spot. Places put only where the street leaves them clear would leave two thirds of a screen with
    // no building among the houses. So the plan lays the five **along the whole tile**, one in each fifth, at a phase
    // each street chooses and within [SLOT_REACHES] of its slot, and moves the trees in a place's way --
    // **never their number, colour, autumn tone, kind or whether they stand at the theme's density** ([relocated]);
    // houses never move. A street moves as few as its places allow. The street's parasols are not measured: none is
    // drawn in the street (decision 137), and the plan keeps no room for them.
    //
    // The twelve streets share out the frontage: no more than four themes put a place of one row of the size table
    // in one spot. Themes take turns, each choosing its best against the others' choices, until none moves
    // (`StorefrontFrontVisibilityTest`, `ShopFrontVisibilityTest`).
    //
    // **The plan is computed when the table is generated, not at start**: it depends only on constants of this code,
    // and would hold the main thread for hundreds of milliseconds. [ShopPlanTable] holds its answer; `ShopPlanTableTest`
    // runs [planStreets] on the JVM, fails unless the table is its output to the bit, and writes the table it should be.

    /** Every built-in street 0 with the plan applied ([ShopPlanTable]), made once: theme id to its static objects. */
    private val shopPlan: Map<String, List<StaticSceneObject>> by lazy {
        BUILT_IN_STREETS.associate { (id, tree) -> id to streetPlanned(streetBeforeShops(id, tree), ShopPlanTable.planFor(id)) }
    }

    /**
     * What the plan does to one built-in street: where its places stand, deepest first ([placeX]), and where each tree
     * it moved stands ([movedIndex] in the street as [streetBeforeShops] generates it, [movedX]).
     */
    internal class StreetPlan(val placeX: FloatArray, val movedIndex: IntArray, val movedX: FloatArray)

    /**
     * [objects] with the plan applied, or with its places parked by [separateShopFrontages] when [plan] is
     * null: a street the plan could not place, which the table leaves out.
     */
    private fun streetPlanned(objects: List<StaticSceneObject>, plan: StreetPlan?): List<StaticSceneObject> {
        if (plan == null) return separateShopFrontages(objects)
        val shops = shopIndicesDeepestFirst(objects)
        check(shops.size == plan.placeX.size) { "ShopPlanTable has ${plan.placeX.size} places for a street with ${shops.size}" }
        return objects.mapIndexed { i, o ->
            val j = shops.indexOf(i)
            val m = plan.movedIndex.indexOf(i)
            when {
                j >= 0 -> o.copy(tileFractionX = plan.placeX[j])
                m >= 0 -> o.copy(tileFractionX = plan.movedX[m])
                else -> o
            }
        }
    }

    /**
     * Built-in [themeId]'s street 0 laid out by [plan] in place of [ShopPlanTable]'s row: the planner's answer, or a plan
     * a test resource keeps. For the tests.
     */
    internal fun streetLaidOutBy(themeId: String, plan: StreetPlan): List<StaticSceneObject>? {
        val tree = BUILT_IN_STREETS.firstOrNull { it.first == themeId }?.second ?: return null
        return streetPlanned(streetBeforeShops(themeId, tree), plan)
    }

    /** The indices of [objects]' places, deepest first: the order the plan places them in. */
    private fun shopIndicesDeepestFirst(objects: List<StaticSceneObject>): List<Int> =
        objects.indices.filter { isShop(objects[it]) }.sortedBy { objects[it].depthFraction }

    /** A place's half-width as a share of the tile, at the reference viewport: the widest of the six. */
    internal fun halfTile(o: StaticSceneObject): Float =
        halfWidthUnits(SceneObjectRenderer.variantFor(o)) * SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H) / (REF_SCREEN_W * 2f)

    private fun circularGap(a: Float, b: Float): Float {
        val d = (a - b).mod(1f)
        return minOf(d, 1f - d)
    }

    /** The grid the plan places on: a two-hundredth of the tile, 7 px of the BV6600's 1 440. */
    private const val PLAN_STEPS = 200

    /**
     * The most of a front the plan lets be covered: a point under [SHOP_MAX_OCCLUSION], so a front stays inside the
     * rule however another measurement samples it (`StorefrontFrontVisibilityTest`'s grid reads a few tenths more).
     */
    private const val PLAN_MAX_OCCLUSION = SHOP_MAX_OCCLUSION - 0.01f

    /**
     * How far from its slot a place may stand, in [PLAN_STEPS]: 0.04 of the tile either side, wider for a street whose
     * places cannot all stand that near (New Year's two large front houses close its right third to every place).
     */
    private val SLOT_REACHES = intArrayOf(8, 12, 16, 20)

    /** The most streets whose places of one row of the size table may cover one spot: the twelve share out the frontage. */
    private const val MAX_STREETS_A_SPOT = 4

    /**
     * The tallest screen, height over width, the street is planned for: 21:9 and a little more. The scene scales with
     * the screen's height and the tile is two screens wide, so a building's share of the tile grows with this.
     */
    private const val TALLEST_SCREEN = 2.4f

    /** How far the plan looks for a moved tree's new spot, in steps of [MOVE_STEP] either side: 0.3 of the tile. */
    private const val MOVE_REACH = 3000
    private const val MOVE_STEP = 0.0001f

    /**
     * The period of a candidate's density draw along the tile ([densityFraction] is the fraction of `x * 7919` plus the
     * depth's term): an object moved by whole periods keeps its draw. A moved tree's spot is fine-tuned by them, at most
     * [TONE_REACH] either side, to keep its autumn tone ([SceneObjectRenderer.fallToneOf]).
     */
    private const val DENSITY_PERIOD = 1f / 7919f
    private const val TONE_REACH = 200

    /**
     * How far a moved tree's density draw ([densityFraction]) may go from its own: at the theme's density
     * it stands as it did, and at any other unless the slider is within this of its draw.
     */
    private const val MOVE_DENSITY_SLACK = 0.02

    /** How many of its best solutions a street keeps at each phase and order to answer the others with. */
    private const val SHORTLIST = 2

    /** How many spots each place tries at each slot: its best, by moves, tier and distance. */
    private const val SLOT_OPTIONS = 3

    private fun isMovable(o: StaticSceneObject): Boolean =
        o.type == SceneObjectType.TREE || o.type == SceneObjectType.PALM_TREE

    private fun overlaps(b: FloatArray, f: FloatArray): Boolean = b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3]

    /**
     * Both species a street's tree slots can stand as, the one it plants and the one the Palms switch puts in their
     * places (`DESIGN_NOTES.md` decisions 37 and 39): a place is planned clear of both.
     */
    private fun speciesOf(street: List<StaticSceneObject>, tree: SceneObjectType): List<List<StaticSceneObject>> {
        val other = if (tree == SceneObjectType.TREE) SceneObjectType.PALM_TREE else SceneObjectType.TREE
        return listOf(street, street.map { if (it.type == tree) it.copy(type = other) else it })
    }

    /**
     * What one object puts in front of a place, for the plan: [occluderBoxes], but a leafy tree both by the plan's single
     * crown ([PLANNED_TREE_CROWN]) and by the crown it draws ([drawnTreeBoxes]), so a front the plan clears is clear behind
     * the tree drawn and still clear by the measure a saved street is read with ([savedOccluderBoxes]); and a house as tall
     * as the renderer's deal draws it ([NeighbourhoodComposer.deal]), since a house dealt a storey more covers more of what
     * is behind.
     */
    private fun planOccluderBoxes(o: StaticSceneObject): List<FloatArray> {
        if (o.type == SceneObjectType.TREE) return occluderBoxes(o) + drawnTreeBoxes(o)
        return savedOccluderBoxes(o)
    }

    /**
     * What one object puts in front of a place of a saved street ([placesClearedOnSavedStreet]): [occluderBoxes], a tree
     * by the plan's single crown, but a house as tall as the renderer's deal draws it ([NeighbourhoodComposer.deal]).
     */
    private fun savedOccluderBoxes(o: StaticSceneObject): List<FloatArray> {
        if (o.type != SceneObjectType.HOUSE) return occluderBoxes(o)
        val v = SceneObjectRenderer.variantFor(o)
        val family = NeighbourhoodTable.FAMILIES.getValue(v)
        val deal = NeighbourhoodComposer.Deal()
        NeighbourhoodComposer.deal(family, o, deal)
        val top = drawnTopUnits(deal)
        val s = SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        val tall = maxOf(v.spriteUnitsTall, top * v.spriteUnitsTall / family.unitsTall)
        return listOf(floatArrayOf(x - halfWidthUnits(v) * s, g - tall * s, x + halfWidthUnits(v) * s, g))
    }

    /**
     * How tall the building [deal] holds draws above its foot, in its family's units: the top of its highest part, snow,
     * lamps and the people at its windows left out. [savedOccluderBoxes], [houseShapeMasks] and [allowedCovers] measure a
     * house by it.
     */
    private fun drawnTopUnits(deal: NeighbourhoodComposer.Deal): Float {
        var top = 0f
        for (i in 0 until deal.size) {
            val placed = deal[i]
            for (part in placed.piece.parts) {
                if (part.res == 0 || part.role == PartRole.SNOW || part.role == PartRole.LAMP || part.role == PartRole.OCCUPANTS) continue
                top = maxOf(top, -(placed.baseY + part.y))
            }
        }
        return top
    }

    /**
     * Whether place [place], standing at [x], keeps both rules for every front of the six buildings it is planned with
     * ([frontRects], two each) in each of [species] ([speciesOf] the street, each object where the plan has it, [absent]
     * left out): no trunk across it, at most [limit] covered by everything nearer, each object measured by [boxesOf] (the
     * plan's measure unless the caller hands the saved streets'). [limit] is [PLAN_MAX_OCCLUSION] unless the caller asks for
     * the rule itself.
     */
    private fun placeClear(
        species: List<List<StaticSceneObject>>,
        place: Int,
        x: Float,
        absent: Set<Int> = emptySet(),
        limit: Float = PLAN_MAX_OCCLUSION,
        boxesOf: (StaticSceneObject) -> List<FloatArray> = ::planOccluderBoxes,
    ): Boolean {
        for (v in species) {
            val shop = v[place].copy(tileFractionX = x)
            val env = frontRect(shop)
            val cx = (env[0] + env[2]) / 2f
            val boxes = ArrayList<FloatArray>()
            for (i in v.indices) {
                val o = v[i]
                if (i == place || i in absent || o.depthFraction <= shop.depthFraction) continue
                val m = verticalMemberBox(o)
                if (m != null && overlaps(wrapBoxToward(m, cx), env)) return false
                boxes += boxesOf(o)
            }
            if (frontRects(shop).maxOf { coveredShare(it, boxes) } > limit) return false
        }
        return true
    }

    /**
     * Place [place] of a street at grid step [k], against the street alone (no other place): null where the houses
     * alone cover a front past [PLAN_MAX_OCCLUSION]; otherwise the trees that would have to move -- every
     * trunk across its front in either species, then, while a front is covered past [SHOP_TARGET_OCCLUSION],
     * the one covering most of it, down to the target only with [toTarget] -- and whether the front is left in the
     * ceiling tier (covered between the two).
     */
    private fun spotFor(species: List<List<StaticSceneObject>>, place: Int, k: Int, toTarget: Boolean): Spot? {
        val x = k / PLAN_STEPS.toFloat()
        val blockers = java.util.TreeSet<Int>()
        for (v in species) {
            val shop = v[place].copy(tileFractionX = x)
            val env = frontRect(shop)
            val cx = (env[0] + env[2]) / 2f
            for (i in v.indices) {
                val o = v[i]
                if (!isMovable(o) || o.depthFraction <= shop.depthFraction) continue
                val m = verticalMemberBox(o) ?: continue
                if (overlaps(wrapBoxToward(m, cx), env)) blockers += i
            }
        }
        var ceiling = false
        for (v in species) {
            val shop = v[place].copy(tileFractionX = x)
            val fronts = frontRects(shop)
            val nearer = v.indices.filter { !isShop(v[it]) && v[it].depthFraction > shop.depthFraction }
            val fixed = nearer.filter { !isMovable(v[it]) }.flatMap { planOccluderBoxes(v[it]) }
            if (fronts.maxOf { coveredShare(it, fixed) } > PLAN_MAX_OCCLUSION) return null
            while (true) {
                val stay = nearer.filter { isMovable(v[it]) && it !in blockers }
                val boxes = fixed + stay.flatMap { planOccluderBoxes(v[it]) }
                val worst = fronts.maxBy { coveredShare(it, boxes) }
                val covered = coveredShare(worst, boxes)
                if (covered <= SHOP_TARGET_OCCLUSION) break
                if (!toTarget) {
                    if (covered <= PLAN_MAX_OCCLUSION) { ceiling = true; break }
                }
                val next = stay.maxByOrNull { coveredShare(worst, planOccluderBoxes(v[it])) }
                if (next == null || coveredShare(worst, planOccluderBoxes(v[next])) == 0f) {
                    if (covered <= PLAN_MAX_OCCLUSION) { ceiling = true; break }
                    return null
                }
                blockers += next
            }
        }
        return Spot(k, blockers.toIntArray(), ceiling)
    }

    /** One grid step a place may take: the trees it moves, and whether it is left in the ceiling tier. */
    private class Spot(val k: Int, val moves: IntArray, val ceiling: Boolean)

    /** Every way place [place] can stand at each grid step: with the fewest moves, and moved down to the target tier. */
    private fun placeSpots(species: List<List<StaticSceneObject>>, place: Int): Array<List<Spot>> =
        Array(PLAN_STEPS) { k ->
            val few = spotFor(species, place, k, toTarget = false)
            val clear = spotFor(species, place, k, toTarget = true)
            listOfNotNull(few, clear.takeIf { it != null && (few == null || !it.moves.contentEquals(few.moves)) })
        }

    /** One street's solution: its places' grid steps, deepest first, and what it moves and how. */
    private class Solution(val k: IntArray, val moves: IntArray, val ceilings: Int, val widestGap: Int, val offSlot: Int)

    /**
     * The plan itself, computed from scratch (see the section's comment): for each built-in street where its places
     * stand and which trees move where, or null for a street it could not place, whose places
     * [separateShopFrontages] then parks. Not called by the app, which reads its output from [ShopPlanTable].
     */
    internal fun planStreets(): Map<String, StreetPlan?> {
        class Street(
            val id: String,
            val tree: SceneObjectType,
            val objects: List<StaticSceneObject>,
            val places: List<Int>,
            val rows: List<SceneSpace.SceneVariant>,
            val half: FloatArray,
            val shortlist: List<Solution>,
        )
        val streets = BUILT_IN_STREETS.map { (id, tree) ->
            val objects = streetBeforeShops(id, tree)
            val places = shopIndicesDeepestFirst(objects)
            val species = speciesOf(objects, tree)
            val spots = places.map { placeSpots(species, it) }
            val half = FloatArray(places.size) { halfTile(objects[places[it]]) }
            // The slots' reach widens only for a street whose places cannot all stand within the narrowest.
            val shortlist = SLOT_REACHES.asSequence().map { shortlistFor(objects, places, half, spots, it) }.firstOrNull { it.isNotEmpty() }.orEmpty()
            Street(id, tree, objects, places, places.map { SceneObjectRenderer.variantFor(objects[it]) }, half, shortlist)
        }
        val n = streets.size
        /**
         * The most streets, this one included and the others at their choices [chosen], with a place of [row] over one
         * point of the front from [x] - [half] to [x] + [half]: what [MAX_STREETS_A_SPOT] bounds.
         */
        fun crowd(chosen: Array<Solution?>, t: Int, row: SceneSpace.SceneVariant, x: Float, half: Float): Int {
            val edges = ArrayList<Pair<Float, Int>>()
            for (u in 0 until n) {
                if (u == t) continue
                val s = chosen[u] ?: continue
                val st = streets[u]
                for (j in st.places.indices) {
                    if (st.rows[j] != row) continue
                    val raw = (s.k[j] / PLAN_STEPS.toFloat() - x).mod(1f)
                    val dx = if (raw > 0.5f) raw - 1f else raw
                    val lo = maxOf(dx - st.half[j], -half)
                    val hi = minOf(dx + st.half[j], half)
                    if (hi > lo) { edges += lo to 1; edges += hi to -1 }
                }
            }
            edges.sortWith(compareBy({ it.first }, { it.second }))
            var depth = 0
            var most = 0
            for ((_, d) in edges) { depth += d; most = maxOf(most, depth) }
            return most + 1
        }
        fun crowdOf(chosen: Array<Solution?>, t: Int, s: Solution): Int =
            streets[t].places.indices.maxOf { j -> crowd(chosen, t, streets[t].rows[j], s.k[j] / PLAN_STEPS.toFloat(), streets[t].half[j]) }
        // A solution's moves are tried only when it is about to be chosen, and the answer kept.
        val plans = Array(n) { HashMap<Solution, StreetPlan?>() }
        fun planOf(t: Int, s: Solution): StreetPlan? = plans[t].getOrPut(s) {
            val st = streets[t]
            relocated(st.id, st.tree, st.objects, st.places, FloatArray(st.places.size) { s.k[it] / PLAN_STEPS.toFloat() }, s.moves)
        }
        /**
         * The streets choosing in [order]: each in turn takes the first of its shortlist whose moves can be made and
         * that keeps every spot within [MAX_STREETS_A_SPOT], or else the least crowded, in rounds until nobody changes
         * (at most nine). Who chooses first gets the cheapest spots, so the plan tries several orders and keeps the one
         * that moves the fewest in all.
         */
        fun choose(order: List<Int>): Array<Solution?> {
            val chosen = arrayOfNulls<Solution>(n)
            for (round in 0..8) {
                var changed = 0
                for (t in order) {
                    var best: Solution? = null
                    var bestCrowd = Int.MAX_VALUE
                    for (s in streets[t].shortlist) {
                        val crowd = crowdOf(chosen, t, s)
                        if (crowd >= bestCrowd || planOf(t, s) == null) continue
                        best = s
                        bestCrowd = crowd
                        if (crowd <= MAX_STREETS_A_SPOT) break
                    }
                    if (best !== chosen[t]) { changed++; chosen[t] = best }
                }
                if (changed == 0) break
            }
            return chosen
        }
        fun cost(chosen: Array<Solution?>): IntArray = intArrayOf(
            chosen.count { it == null },
            (0 until n).maxOf { t -> chosen[t]?.let { crowdOf(chosen, t, it) } ?: 0 }.coerceAtLeast(MAX_STREETS_A_SPOT),
            chosen.sumOf { it?.moves?.size ?: 0 },
            chosen.sumOf { it?.ceilings ?: 0 },
        )
        val forward = (0 until n).toList()
        val orders = (0 until n).flatMap { r -> listOf(forward.drop(r) + forward.take(r), (forward.drop(r) + forward.take(r)).reversed()) }
        var best: Array<Solution?>? = null
        var bestCost: IntArray? = null
        for (order in orders) {
            val chosen = choose(order)
            val c = cost(chosen)
            val old = bestCost
            if (old == null || (0 until c.size).firstOrNull { c[it] != old[it] }?.let { c[it] < old[it] } == true) {
                best = chosen
                bestCost = c
            }
        }
        return streets.mapIndexed { t, st -> st.id to best!![t]?.let { planOf(t, it) } }.toMap()
    }

    /**
     * A street's best solutions, best first: the five slots a fifth of the tile apart at every phase, every
     * assignment of the places to them, each place within [reach] of its slot, clear of the nearer places'
     * bodies, and never five of them on one screen ([fiveOnAScreen]). Best: fewest trees moved,
     * then fewest fronts left in the ceiling tier, then the narrowest widest gap between two places, then
     * nearest the slots. [SHORTLIST] of each phase and each order of the places along the tile, so that a
     * street can answer the others' choices from anywhere along it.
     */
    private fun shortlistFor(
        objects: List<StaticSceneObject>,
        places: List<Int>,
        half: FloatArray,
        spots: List<Array<List<Spot>>>,
        reach: Int,
    ): List<Solution> {
        val p = places.size
        val slotStep = PLAN_STEPS / p
        val stacked = Array(p) { j -> BooleanArray(p) { i -> overlapsFrontAt(objects[places[j]], objects[places[i]]) } }
        val order = Comparator<Solution> { a, b -> if (better(a, b)) -1 else if (better(b, a)) 1 else 0 }
        val perms = permutations(p)
        val kept = Array(slotStep * perms.size) { java.util.TreeSet(order) }
        val chosenK = IntArray(p)
        val chosenSpot = arrayOfNulls<Spot>(p)
        // Each place's options at each slot: its [SLOT_OPTIONS] best spots within reach, fewest moves first.
        val options = Array(p) { j ->
            Array(PLAN_STEPS) { slot ->
                (-reach..reach)
                    .flatMap { d -> spots[j][Math.floorMod(slot + d, PLAN_STEPS)].map { it to kotlin.math.abs(d) } }
                    .sortedWith(compareBy({ it.first.moves.size }, { if (it.first.ceiling) 1 else 0 }, { it.second }, { it.first.k }))
                    .take(SLOT_OPTIONS)
                    .map { it.first }
            }
        }
        for (phase in 0 until slotStep) for ((pi, perm) in perms.withIndex()) {
            val bucket = kept[phase * perms.size + pi]
            fun extend(j: Int) {
                if (j == p) {
                    if (fiveOnAScreen(chosenK, half)) return
                    val moves = java.util.TreeSet<Int>()
                    for (s in chosenSpot) for (m in s!!.moves) moves += m
                    val sorted = chosenK.sorted()
                    var widest = 0
                    for (a in sorted.indices) {
                        val gap = if (a + 1 < p) sorted[a + 1] - sorted[a] else sorted[0] + PLAN_STEPS - sorted[a]
                        widest = maxOf(widest, gap)
                    }
                    var off = 0
                    for (i in 0 until p) {
                        val slot = (phase + perm[i] * slotStep) % PLAN_STEPS
                        val d = Math.floorMod(chosenK[i] - slot, PLAN_STEPS)
                        off += minOf(d, PLAN_STEPS - d)
                    }
                    bucket += Solution(chosenK.copyOf(), moves.toIntArray(), chosenSpot.count { it!!.ceiling }, widest, off)
                    if (bucket.size > SHORTLIST) bucket.pollLast()
                    return
                }
                val slot = phase + perm[j] * slotStep
                for (spot in options[j][slot % PLAN_STEPS]) {
                    val k = spot.k
                    var fits = true
                    for (i in 0 until j) {
                        if (chosenK[i] == k) { fits = false; break }
                        val gap = circularGap(k / PLAN_STEPS.toFloat(), chosenK[i] / PLAN_STEPS.toFloat())
                        if ((stacked[j][i] || stacked[i][j]) && gap < half[j] + half[i]) { fits = false; break }
                    }
                    if (!fits) continue
                    chosenK[j] = k
                    chosenSpot[j] = spot
                    extend(j + 1)
                }
            }
            extend(0)
        }
        return kept.flatMap { it }.sortedWith(order)
    }

    /**
     * Whether a screen can show all of a street's places at once (grid steps [k], half-widths [half]): whether some
     * gap between two neighbours, with their widest halves beside it, leaves the rest within half the tile on the
     * [TALLEST_SCREEN]. Four buildings on a screen can always differ, seven being dealt ([BuildingDice]); the plan
     * keeps a screen from showing five.
     */
    internal fun fiveOnAScreen(k: IntArray, half: FloatArray): Boolean {
        val stretch = TALLEST_SCREEN / (REF_SCREEN_H / REF_SCREEN_W)
        val order = k.indices.sortedBy { k[it] }
        for (a in order.indices) {
            val left = order[a]
            val right = order[(a + 1) % order.size]
            val gap = Math.floorMod(k[right] - k[left], PLAN_STEPS) / PLAN_STEPS.toFloat()
            // The others, from [right] round to [left], span the tile less this gap.
            if (1f - gap - (half[left] + half[right]) * stretch < 0.5f) return true
        }
        return false
    }

    /** Whether solution [a] ranks before [b]: fewer moved, fewer in the ceiling tier, narrower widest gap, nearer the slots, then by the grid steps. */
    private fun better(a: Solution, b: Solution): Boolean {
        if (a.moves.size != b.moves.size) return a.moves.size < b.moves.size
        if (a.ceilings != b.ceilings) return a.ceilings < b.ceilings
        if (a.widestGap != b.widestGap) return a.widestGap < b.widestGap
        if (a.offSlot != b.offSlot) return a.offSlot < b.offSlot
        for (i in a.k.indices) if (a.k[i] != b.k[i]) return a.k[i] < b.k[i]
        for (i in 0 until minOf(a.moves.size, b.moves.size)) if (a.moves[i] != b.moves[i]) return a.moves[i] < b.moves[i]
        return false
    }

    /** Whether the nearer place's body, standing where the deeper's front is, would overlap it: a property of the two depths. */
    private fun overlapsFrontAt(nearer: StaticSceneObject, deeper: StaticSceneObject): Boolean {
        if (nearer.depthFraction <= deeper.depthFraction) return false
        val f = frontRect(deeper.copy(tileFractionX = 0f))
        val b = frontRect(nearer.copy(tileFractionX = 0f))
        return b[3] > f[1] && b[1] < f[3]
    }

    private fun permutations(n: Int): List<IntArray> {
        val out = ArrayList<IntArray>()
        fun build(prefix: IntArray, used: BooleanArray) {
            if (prefix.size == n) { out += prefix; return }
            for (i in 0 until n) if (!used[i]) { used[i] = true; build(prefix + i, used); used[i] = false }
        }
        build(IntArray(0), BooleanArray(n))
        return out
    }

    /**
     * The street [id] with its places at [placeX] and the trees [moves] moved, as a [StreetPlan], or null
     * where one cannot be moved or a place is left outside the rules. A tree moves to the nearest spot, a [MOVE_STEP] at
     * a time up to [MOVE_REACH], where it is still the tree it was -- standing at the theme's density as it did, its
     * draw within [MOVE_DENSITY_SLACK], the same colour, autumn tone ([SceneObjectRenderer.fallToneOf]) and fir or not
     * ([SceneObjectRenderer.isFirSeed]) -- and where no place is crossed or covered past the rule because of it. Then
     * every place is measured again.
     */
    private fun relocated(
        id: String,
        tree: SceneObjectType,
        objects: List<StaticSceneObject>,
        places: List<Int>,
        placeX: FloatArray,
        moves: IntArray,
    ): StreetPlan? {
        val c = defaultCustomizationFor(id)
        val street = objects.toMutableList()
        for (j in places.indices) street[places[j]] = street[places[j]].copy(tileFractionX = placeX[j])
        val movedX = FloatArray(moves.size)
        for ((m, i) in moves.withIndex()) {
            val o = objects[i]
            fun sameObject(x: Float, tone: Boolean = false): Boolean {
                val moved = o.copy(tileFractionX = x)
                if (c.keepCandidate(moved) != c.keepCandidate(o)) return false
                if (kotlin.math.abs(densityFraction(moved) - densityFraction(o)) > MOVE_DENSITY_SLACK) return false
                if (colourCoinOf(moved) != colourCoinOf(o)) return false
                if (SceneObjectRenderer.isFirSeed(SceneObjectRenderer.idleSeedOf(moved)) != SceneObjectRenderer.isFirSeed(SceneObjectRenderer.idleSeedOf(o))
                ) return false
                if (tone &&
                    SceneObjectRenderer.fallToneOf(SceneObjectRenderer.idleSeedOf(moved)) != SceneObjectRenderer.fallToneOf(SceneObjectRenderer.idleSeedOf(o))
                ) return false
                return true
            }
            // The movers not yet placed are left out: each one is placed against the street as it will be.
            val pending = moves.drop(m + 1).toSet()
            fun clearOfPlaces(x: Float): Boolean {
                street[i] = o.copy(tileFractionX = x)
                val species = speciesOf(street, tree)
                return places.indices.all { j -> placeClear(species, places[j], placeX[j], pending) }
            }
            val found: Float? = (1..MOVE_REACH).asSequence().flatMap { s -> sequenceOf(s, -s) }
                .map { s -> (o.tileFractionX + s * MOVE_STEP).mod(1f) }
                .firstOrNull { x -> sameObject(x) && clearOfPlaces(x) }
                // And its autumn tone: from there, the nearest spot a whole period of its density draw
                // away ([DENSITY_PERIOD]) where it wears the tone it wore too.
                ?.let { x ->
                    (0..TONE_REACH).asSequence().flatMap { k -> if (k == 0) sequenceOf(0) else sequenceOf(k, -k) }
                        .map { k -> (x + k * DENSITY_PERIOD).mod(1f) }
                        .firstOrNull { y -> sameObject(y, tone = true) && clearOfPlaces(y) }
                }
            if (found == null) return null
            street[i] = o.copy(tileFractionX = found)
            movedX[m] = found
        }
        val species = speciesOf(street, tree)
        if (!places.indices.all { j -> placeClear(species, places[j], placeX[j]) }) return null
        return StreetPlan(placeX, moves.copyOf(), movedX)
    }

    // ---- The places of a saved street ---------------------------------------------------------------------------
    //
    // A saved theme, a theme file and a backup keep the street as it was saved, places included; any of the seven
    // buildings stands in any place, and a place stored for a narrower building can have a trunk across a wider one's
    // front (`StorefrontFrontVisibilityTest`). That place moves, only as far as it must, and nothing else of the theme
    // changes ([SceneObjectLayout.placesAsSaved]).

    /** How far a saved street's place is moved at most, in [SAVED_PLACE_STEP]s either side: half the tile. */
    private const val SAVED_PLACE_REACH = 500

    /** A saved street's place moves a thousandth of the tile at a time: 1.4 px of the BV6600. */
    private const val SAVED_PLACE_STEP = 0.001f

    /**
     * [objects], a saved street as stored, with each place among the houses where all six buildings keep both rules in
     * both species ([placeClear] by [savedOccluderBoxes], [SHOP_MAX_OCCLUSION]): a place that does stays; one that does not moves to the
     * nearest spot, a [SAVED_PLACE_STEP] at a time, that does by the plan's margin ([PLAN_MAX_OCCLUSION]) clear of the
     * other places, nearest place first. Nothing else moves, nor a place no spot clears; the same list back when
     * nothing moves. Run on every load (`sceneObjectLayoutFromJson`), with the same answer every time; the layout
     * remembers where the theme stored a moved place ([SceneObjectLayout.placesAsSaved]).
     */
    internal fun placesClearedOnSavedStreet(objects: List<StaticSceneObject>): List<StaticSceneObject> {
        val places = objects.indices.filter { isShop(objects[it]) }.sortedByDescending { objects[it].depthFraction }
        if (places.isEmpty()) return objects
        val plantsPalms = objects.any { it.type == SceneObjectType.PALM_TREE }
        val street = objects.toMutableList()
        var moved = false
        for (i in places) {
            val species = listOf(
                street,
                street.map {
                    when {
                        plantsPalms && it.type == SceneObjectType.PALM_TREE -> it.copy(type = SceneObjectType.TREE)
                        !plantsPalms && it.type == SceneObjectType.TREE -> it.copy(type = SceneObjectType.PALM_TREE)
                        else -> it
                    }
                },
            )
            val x0 = street[i].tileFractionX
            // Inside the rule as it stands: left where it is. Moved: where the plan would put it, a point inside.
            if (placeClear(species, i, x0, limit = SHOP_MAX_OCCLUSION, boxesOf = ::savedOccluderBoxes)) continue
            val half = halfTile(street[i])
            val found = (1..SAVED_PLACE_REACH).asSequence()
                .flatMap { k -> sequenceOf(k, -k) }
                .map { k -> (x0 + k * SAVED_PLACE_STEP).mod(1f) }
                .firstOrNull { x ->
                    places.none { j -> j != i && circularGap(x, street[j].tileFractionX) < half + halfTile(street[j]) } &&
                        placeClear(species, i, x, boxesOf = ::savedOccluderBoxes)
                }
            if (found != null) {
                street[i] = street[i].copy(tileFractionX = found)
                moved = true
            }
        }
        return if (moved) street else objects
    }

    /**
     * The depth every generated layout stands its school at (candidate 7 of ten, 0.6222), derived from the
     * generator's arithmetic ([candidateDepth] over [buildingCandidates]' band) as [singleShopPerVariant] chooses it, so
     * a school added by [missingSchoolFor] has a generated school's size and row.
     */
    internal val GENERATED_SCHOOL_DEPTH: Float = run {
        val n = CANDIDATES_PER_CATEGORY
        val inThird = (0 until n)
            .map { i -> candidateDepth(i, n, 0.0f..0.80f) }
            .filter { it >= SceneSpace.RESTAURANT_MAX_DEPTH && it < SceneSpace.SCHOOL_MAX_DEPTH }
            .sorted()
        inThird[inThird.size / 2]
    }

    /**
     * The school a saved layout lacks, or null when it needs none: when the layout has a building in the school's third
     * already, or no shop at all (a lone school would be the only commercial building of a scene that had none).
     *
     * A layout saved with only the objects that were **standing** (a save from before decision 102) and a shop band of
     * two halves has a restaurant at 0.4444, a bar at 0.7111 and nothing in the school's third; every tower it holds is
     * one the user sees, and promoting one would take it off their skyline. So **one** school is added, and nothing
     * saved moves, changes colour or changes drawing. It stands at [GENERATED_SCHOOL_DEPTH], silhouette 0 (the
     * school catalogue's only entry) and size 1 (the mean of the generator's roll, the one value that is not a
     * choice), at the hundredth-of-a-tile probe around the midpoint of the restaurant and the bar that keeps
     * [separateShopFrontages]' rules and:
     *  - moves no tree aside (the trees are the user's): failing every probe, it parks at its least-covered one;
     *  - covers no more of a saved shop's front than is covered already (the 40 % ceiling would let it half hide one);
     *  - hides least and is hidden least: its own front's covered share plus the most of any saved house's body it
     *    covers, since the frontage rules protect only shops. Ties go to the probe nearer the midpoint.
     */
    internal fun missingSchoolFor(objects: List<StaticSceneObject>): StaticSceneObject? {
        val commercial = objects.filter { it.type == SceneObjectType.SKYSCRAPER }
        if (commercial.any {
                it.depthFraction >= SceneSpace.RESTAURANT_MAX_DEPTH && it.depthFraction < SceneSpace.SCHOOL_MAX_DEPTH
            }
        ) {
            return null
        }
        val shops = commercial.filter { isShop(it) }
        if (shops.isEmpty()) return null
        val restaurant = shops.firstOrNull { it.depthFraction < SceneSpace.RESTAURANT_MAX_DEPTH }
        val bar = shops.firstOrNull { it.depthFraction >= SceneSpace.SCHOOL_MAX_DEPTH }
        val start = if (restaurant != null && bar != null) {
            // The midpoint of the shorter way round: the tile wraps, so 0.9 and 0.1 are 0.2 apart.
            val gap = (bar.tileFractionX - restaurant.tileFractionX).mod(1f)
            if (gap <= 0.5f) (restaurant.tileFractionX + gap / 2f).mod(1f)
            else (restaurant.tileFractionX - (1f - gap) / 2f).mod(1f)
        } else {
            ((restaurant ?: bar)!!.tileFractionX + 0.5f).mod(1f)
        }
        val base = StaticSceneObject(
            SceneObjectType.SKYSCRAPER,
            depthFraction = GENERATED_SCHOOL_DEPTH,
            tileFractionX = start,
            scale = 1f,
            silhouette = 0,
        )
        val deeperShops = shops.filter { it.depthFraction < base.depthFraction }
        val before = deeperShops.map { frontCoverage(objects, it) }
        fun sparesTheShops(candidate: StaticSceneObject): Boolean {
            val withSchool = objects + candidate
            return deeperShops.indices.all { k -> frontCoverage(withSchool, deeperShops[k]) <= before[k] + 1e-4f }
        }
        val housesBehind = objects.filter { it.type == SceneObjectType.HOUSE && it.depthFraction < base.depthFraction }
        fun housesHidden(candidate: StaticSceneObject): Float =
            housesBehind.maxOfOrNull { bodyCoveredBy(it, candidate) } ?: 0f
        var best: StaticSceneObject? = null
        var bestScore = Float.MAX_VALUE
        var leastCovered: StaticSceneObject? = null
        var leastCoverage = Float.MAX_VALUE
        for (step in 0..50) {
            for (sign in if (step == 0) intArrayOf(1) else intArrayOf(1, -1)) {
                val candidate = base.copy(tileFractionX = (start + sign * step * 0.01f).mod(1f))
                if (frontCrossed(objects, candidate) || !sparesTheShops(candidate)) continue
                val covered = frontCoverage(objects, candidate)
                if (covered < leastCoverage) {
                    leastCoverage = covered
                    leastCovered = candidate
                }
                if (covered > SHOP_MAX_OCCLUSION) continue
                // Strictly less, so the probe nearer the midpoint keeps a tie.
                val score = covered + housesHidden(candidate)
                if (score < bestScore) {
                    bestScore = score
                    best = candidate
                }
            }
        }
        return best ?: leastCovered ?: base
    }

    /** The share of [behind]'s drawn body that [front]'s body covers, nearest wrapped copy. */
    private fun bodyCoveredBy(behind: StaticSceneObject, front: StaticSceneObject): Float {
        val a = frontRect(behind)
        val b = wrapBoxToward(frontRect(front), (a[0] + a[2]) / 2f)
        val w = minOf(a[2], b[2]) - maxOf(a[0], b[0])
        val h = minOf(a[3], b[3]) - maxOf(a[1], b[1])
        if (w <= 0f || h <= 0f) return 0f
        return w * h / ((a[2] - a[0]) * (a[3] - a[1]))
    }

    /** The shop's full drawn front at the reference viewport: (left, top, right, bottom) px. */
    internal fun frontRect(shop: StaticSceneObject): FloatArray {
        val s = SceneObjectRenderer.effectiveScaleFor(shop, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(shop.depthFraction)
        val x = shop.tileFractionX * REF_SCREEN_W * 2f
        val v = SceneObjectRenderer.variantFor(shop)
        val half = halfWidthUnits(v) * s
        // A place: as tall as the tallest of the six at its metre, as wide as the widest ([halfWidthUnits]).
        // Each front reaches the ground, so a trunk crosses this box exactly when it crosses one of the six.
        val tall = if (isShop(shop)) Storefront.PLANNED.maxOf { it.family.unitsTall } * placeMetre(v) else v.spriteUnitsTall
        return floatArrayOf(x - half, g - tall * s, x + half, g)
    }

    /**
     * The fronts [shop] can show: for a place, those of the six buildings it is planned with ([buildingFronts] of
     * [Storefront.PLANNED], which says why the hospital is not one of them), so a front covered for any of them or over
     * its ink is measured covered; anything else its one [frontRect].
     */
    internal fun frontRects(shop: StaticSceneObject): List<FloatArray> {
        if (!isShop(shop)) return listOf(frontRect(shop))
        return buildingFronts(shop, Storefront.PLANNED)
    }

    // ---- The houses' shapes in front of a place (decision 141) ----------------------------------------------------

    /**
     * **Which shapes the dice may give each house that stands in front of a place** (`DESIGN_NOTES.md` §12, decision 141):
     * a bit for each shape of the house's size, from the first of
     * that size in [SilhouetteDeal.HOUSES] (the renderer's `alternatives`), for the houses that keep fewer than all; every
     * other house may take any. Every front of the seven buildings ([Storefront.ALL], declared and as drawn) in every place
     * stays covered at most [PLAN_MAX_OCCLUSION] **whatever each house in front of it rolls among its allowed shapes**.
     *
     * Each house is measured as the streets' tests measure it: as wide as its family's ink, as tall as the shape draws
     * (snow, lamps and busts left out), the taller of that and the family's own height. What else stands in front is
     * measured as the streets' plan measures it ([occluderBoxes]), a leafy tree by the crown it draws ([drawnTreeBoxes]),
     * with the trees and palms the street plants and with the *Palms* switch's swap. Worked out by lowering, one shape
     * at a time, the tallest a house may take among the houses over a front covered too much, the one covering most of it
     * first, until none is; a front its houses cannot clear at their lowest is left as it is (the test names it). Made when
     * a renderer is built, never on the draw path.
     */
    internal fun houseShapeMasks(objects: List<StaticSceneObject>): Map<StaticSceneObject, Int> {
        val places = objects.filter { isShop(it) }
        if (places.isEmpty()) return emptyMap()
        val smallCount = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_SMALL }
        val deal = NeighbourhoodComposer.Deal()
        val houses = objects.indices.filter { i ->
            val o = objects[i]
            val v = SceneObjectRenderer.variantFor(o)
            o.type == SceneObjectType.HOUSE && (v == SceneSpace.SceneVariant.HOUSE_SMALL || v == SceneSpace.SceneVariant.HOUSE_LARGE) &&
                places.any { it.depthFraction < o.depthFraction }
        }
        if (houses.isEmpty()) return emptyMap()
        // Each house's shapes of its size, by the height each draws, and the tallest it may take now.
        val talls = HashMap<Int, FloatArray>()
        val cap = HashMap<Int, Float>()
        for (i in houses) {
            val o = objects[i]
            val v = SceneObjectRenderer.variantFor(o)
            val family = NeighbourhoodTable.FAMILIES.getValue(v)
            val base = if (v == SceneSpace.SceneVariant.HOUSE_SMALL) 0 else smallCount
            val size = SilhouetteDeal.HOUSES.count { it.variant == v }
            talls[i] = FloatArray(size) { k ->
                NeighbourhoodComposer.deal(family, o.copy(silhouette = base + k), deal)
                maxOf(v.spriteUnitsTall, drawnTopUnits(deal) * v.spriteUnitsTall / family.unitsTall)
            }
            cap[i] = talls.getValue(i).max()
        }
        val fixed = gateVariants(objects)
        val fronts = places.map { p -> p to placeFronts(p) }
        // What stands in front of each place, and of those the houses whose height is being chosen: everything else is
        // clipped to each front once, here, and only the houses' boxes are clipped again at each step below. The union's
        // area does not depend on the boxes' order, so a front's cover is the one all the boxes together give. The union
        // is never more than the boxes' areas added up: a front whose boxes add up to clearly less than the rule is under
        // it, and its union is not worked out (most fronts, most steps).
        val behind = places.map { p -> objects.indices.filter { j -> objects[j] !== p && objects[j].depthFraction > p.depthFraction } }
        val housesBehind = behind.map { js -> js.filter { cap.containsKey(it) } }
        val fixedClipped = fronts.mapIndexed { pi, (_, rects) ->
            fixed.map { variant ->
                val boxes = near(rects, behind[pi].filter { !cap.containsKey(it) }.flatMap { variant[it] })
                rects.map { f -> clippedTo(f, boxes) }
            }
        }
        val fixedSums = fixedClipped.map { byVariant -> byVariant.map { byFront -> byFront.map { areaSum(it) } } }
        val leftAsIs = HashSet<Pair<Int, Int>>()
        while (true) {
            var worst: Triple<Int, Int, Float>? = null
            for ((pi, pf) in fronts.withIndex()) {
                val rects = pf.second
                val houseBoxes = near(rects, housesBehind[pi].map { houseBox(objects[it], cap.getValue(it)) })
                for ((vi, clipped) in fixedClipped[pi].withIndex()) {
                    for ((fi, f) in rects.withIndex()) {
                        if (pi to fi in leftAsIs) continue
                        val frontArea = (f[2] - f[0]) * (f[3] - f[1])
                        val bound = fixedSums[pi][vi][fi] + areaSum(clippedTo(f, houseBoxes))
                        if (bound < PLAN_MAX_OCCLUSION * frontArea * (1f - SUM_BOUND_SLACK)) continue
                        val c = coveredShare(f, houseBoxes, clipped[fi])
                        if (c > PLAN_MAX_OCCLUSION && (worst == null || c > worst.third)) worst = Triple(pi, fi, c)
                    }
                }
            }
            val (pi, fi) = worst ?: break
            val p = fronts[pi].first
            val f = fronts[pi].second[fi]
            // The house over this front whose box covers most of it and may still go lower.
            var lowest: Int? = null
            var most = 0f
            for (i in houses) {
                val o = objects[i]
                if (o.depthFraction <= p.depthFraction) continue
                val now = cap.getValue(i)
                if (talls.getValue(i).none { it < now - 1e-4f }) continue
                val c = coveredShare(f, listOf(houseBox(o, now)))
                if (c > most) { most = c; lowest = i }
            }
            if (lowest == null) { leftAsIs += pi to fi; continue }
            val now = cap.getValue(lowest)
            cap[lowest] = talls.getValue(lowest).filter { it < now - 1e-4f }.max()
        }
        val out = HashMap<StaticSceneObject, Int>()
        for (i in houses) {
            val t = talls.getValue(i)
            var mask = 0
            for (k in t.indices) if (t[k] <= cap.getValue(i) + 1e-4f) mask = mask or (1 shl k)
            if (mask != (1 shl t.size) - 1) out[objects[i]] = mask
        }
        return out
    }

    /**
     * The most any front of the seven buildings in a place of [objects] is covered, by [houseShapeMasks]' measure, with
     * every house at the tallest shape [masks] allow it (all of its size where it has no mask). For the tests.
     */
    internal fun worstAllowedCover(objects: List<StaticSceneObject>, masks: Map<StaticSceneObject, Int>): Float =
        allowedCovers(objects, masks).maxOrNull() ?: 0f

    /**
     * Each front's cover by [houseShapeMasks]' measure ([worstAllowedCover]), place by place, with the street's trees and
     * then with the *Palms* switch's swap, front by front: the same order for any [masks] of one street. [fronts] gives a
     * place's fronts, the gate's own by default; a test hands its own, so a front the gate leaves out is still measured.
     * For the tests.
     */
    internal fun allowedCovers(
        objects: List<StaticSceneObject>,
        masks: Map<StaticSceneObject, Int>,
        fronts: (StaticSceneObject) -> List<FloatArray> = ::placeFronts,
    ): FloatArray {
        val smallCount = SilhouetteDeal.HOUSES.count { it.variant == SceneSpace.SceneVariant.HOUSE_SMALL }
        val deal = NeighbourhoodComposer.Deal()
        val variants = gateVariants(objects)
        val boxesOf = objects.map { o ->
            val v = SceneObjectRenderer.variantFor(o)
            if (o.type != SceneObjectType.HOUSE || (v != SceneSpace.SceneVariant.HOUSE_SMALL && v != SceneSpace.SceneVariant.HOUSE_LARGE)) {
                null
            } else {
                val family = NeighbourhoodTable.FAMILIES.getValue(v)
                val base = if (v == SceneSpace.SceneVariant.HOUSE_SMALL) 0 else smallCount
                val size = SilhouetteDeal.HOUSES.count { it.variant == v }
                val mask = masks[o] ?: BuildingDice.ALL_FACES
                var tall = 0f
                for (k in 0 until size) {
                    if (mask and (1 shl k) == 0) continue
                    NeighbourhoodComposer.deal(family, o.copy(silhouette = base + k), deal)
                    tall = maxOf(tall, v.spriteUnitsTall, drawnTopUnits(deal) * v.spriteUnitsTall / family.unitsTall)
                }
                listOf(houseBox(o, tall))
            }
        }
        val covers = ArrayList<Float>()
        for (p in objects.filter { isShop(it) }) for (variant in variants) {
            val boxes = objects.indices.filter { objects[it] !== p && objects[it].depthFraction > p.depthFraction }
                .flatMap { boxesOf[it] ?: variant[it] }
            for (f in fronts(p)) covers += coveredShare(f, boxes)
        }
        return covers.toFloatArray()
    }

    /** A house at the reference viewport as tall as [tallUnits] (its drawing's units) and as wide as its family's ink. */
    private fun houseBox(o: StaticSceneObject, tallUnits: Float): FloatArray {
        val v = SceneObjectRenderer.variantFor(o)
        val s = SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        return floatArrayOf(x - halfWidthUnits(v) * s, g - tallUnits * s, x + halfWidthUnits(v) * s, g)
    }

    /** The fronts of the seven buildings in [place], each declared and as drawn ([buildingFronts] of [Storefront.ALL]). */
    private fun placeFronts(place: StaticSceneObject): List<FloatArray> = buildingFronts(place, Storefront.ALL)

    /**
     * Two fronts for each of [buildings] standing in [place], at the reference viewport: its own width at the place's
     * metre, as tall as its family declares and as tall as it draws ([Storefront.inkTallUnits]).
     */
    private fun buildingFronts(place: StaticSceneObject, buildings: Array<Storefront>): List<FloatArray> {
        val s = SceneObjectRenderer.effectiveScaleFor(place, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(place.depthFraction)
        val x = place.tileFractionX * REF_SCREEN_W * 2f
        val metre = placeMetre(SceneObjectRenderer.variantFor(place))
        return buildings.flatMap { b ->
            val half = b.halfWidthUnits * metre * s
            listOf(
                floatArrayOf(x - half, g - b.family.unitsTall * metre * s, x + half, g),
                floatArrayOf(x - half, g - b.inkTallUnits * metre * s, x + half, g),
            )
        }
    }

    /**
     * What each object but a house puts in front of a place, twice: with the trees and palms the street plants, and with
     * each tree a palm and each palm a tree (the *Palms* switch). Houses: none here. A leafy tree is measured by the crown
     * it draws ([drawnTreeBoxes]), as the streets' tests measure it; everything else as the plan measures it
     * ([occluderBoxes]).
     */
    private fun gateVariants(objects: List<StaticSceneObject>): List<List<List<FloatArray>>> =
        listOf(false, true).map { swap ->
            objects.map { o ->
                when {
                    o.type == SceneObjectType.HOUSE -> emptyList()
                    swap && o.type == SceneObjectType.TREE -> occluderBoxes(o.copy(type = SceneObjectType.PALM_TREE))
                    swap && o.type == SceneObjectType.PALM_TREE -> drawnTreeBoxes(o.copy(type = SceneObjectType.TREE))
                    o.type == SceneObjectType.TREE -> drawnTreeBoxes(o)
                    else -> occluderBoxes(o)
                }
            }
        }

    /**
     * What one object puts in front of a place as it is drawn, for the endless scene's stretches ([EndlessStreets]) and
     * its near row ([drawnNearExtent]): a leafy tree by its own crown ([drawnTreeBoxes]), anything else by [occluderBoxes].
     */
    internal fun drawnOccluderBoxes(o: StaticSceneObject): List<FloatArray> =
        if (o.type == SceneObjectType.TREE) drawnTreeBoxes(o) else occluderBoxes(o)

    /**
     * What a leafy tree puts in front of a place as it is drawn (decision 126): the crown of its kind and that crown's snow
     * ([TreeSpecies.of], the first three and the last three of [SpriteOccluderTable.TREE_CROWN]), turned where
     * [TreeSpecies.mirrored] turns the drawing, the bare branches unturned, and the trunk. Not the plan's single crown
     * ([PLANNED_TREE_CROWN]): a front the gate clears against that one can stand past the rule behind the crown drawn.
     */
    private fun drawnTreeBoxes(o: StaticSceneObject): List<FloatArray> {
        val s = SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        val seed = SceneObjectRenderer.idleSeedOf(o)
        val kind = when (TreeSpecies.of(seed)) {
            TreeSpecies.POPLAR -> 2
            TreeSpecies.DROP -> 1
            else -> 0
        }
        val t = SpriteOccluderTable.TREE_CROWN
        fun turn(b: SpriteOccluderTable.InkBox) =
            if (!TreeSpecies.mirrored(seed)) b else SpriteOccluderTable.InkBox(-b.contentRight, b.contentTop, -b.contentLeft, b.contentBottom, b.rowMax, b.columnMax)
        return crownBoxes(listOf(turn(t[kind]), turn(t[kind + 4]), t[3]), x, g, s) +
            floatArrayOf(x - 16f * s, g - 62f * s, x + 16f * s, g)
    }

    // ---- The near row, below the road ----------------------------------------------------------

    /**
     * How far along the tile the near row stands from the street it repeats: the same street, a third of a tile on,
     * so a house below the road is not the one above it.
     */
    const val NEAR_ROW_SHIFT = 0.31f

    /**
     * One object of the near row: [spec] is what stands there -- [source] moved [NEAR_ROW_SHIFT] along the tile, a house with its drawing
     * dealt from its new place ([StaticSceneObject.UNDEALT]) -- and [source] the street's candidate it repeats, whose
     * density coin and switches decide whether it stands.
     */
    class NearRowEntry(val source: StaticSceneObject, val spec: StaticSceneObject)

    /**
     * The near row of a layout (decision 105): its [objects], and its [shops] -- two of the street's places among the
     * houses, half a tile apart, moved [NEAR_ROW_SHIFT] along the tile and in their order across the tile, where the dice
     * deals the seven buildings (`BuildingDice`) -- with the place each repeats in [shopSources].
     */
    class NearRowPlan(
        val objects: List<NearRowEntry>,
        val shops: List<StaticSceneObject>,
        val shopSources: List<StaticSceneObject>,
    )

    /**
     * The near row of [layout], planned once from the whole layout, whatever the densities, so a slider adds or takes
     * away members of it and moves none: each member is a candidate of the street, kept or not by its own coin.
     *
     * - **What stands there**: every candidate of the street but the towers and the places among the houses -- its houses,
     *   trees, palms, parasols (which the renderer leaves out, decision 137) and seasonal decorations -- once,
     *   [NEAR_ROW_SHIFT] along the tile.
     * - **The places**: of the street's places among the houses, the two that stand nearest half a tile apart (the one, on
     *   a street with one) ([nearPlaces]), [NEAR_ROW_SHIFT] along the tile, where the dice deals the seven buildings
     *   (`BuildingDice`, never one on the screen in either row); the towers stay behind.
     * - **A place's front is left clear of what stands in front of it**: a candidate nearer in the street than a place,
     *   whose drawing reaches across the place's front, is left out of the near row; what stands behind a place stays, the
     *   building in front of it.
     * - **Two houses never stand one in front of the other**: two houses whose drawings overlap by more than half of the
     *   narrower read as one house drawn twice, so the one farther back in the street is left out.
     *
     * Widths are measured on the plan's reference screen (`REF_SCREEN_W` x `REF_SCREEN_H`, the narrowest common shape,
     * where a tile is shortest against the drawings): on a wider screen everything stands farther apart. **And at the near
     * row's plan size, [SceneSpace.NEAR_ROW_PLAN_SIZE], not at the size each is drawn at** ([nearExtent]): the near row
     * draws what is farther back in the street higher and smaller, from [SceneSpace.NEAR_ROW_SIZE_TOP] to
     * [SceneSpace.NEAR_ROW_SIZE_BOTTOM] by its line of feet (decision 119), but the plan -- which houses, trees and
     * decorations stand, the places' fronts kept clear -- is made at that one reference
     * size, so the same objects and buildings stand there as the street's own shapes ask, whatever line each is drawn
     * on. Measured at the drawn sizes, the rules would keep or drop other candidates on a few streets (Autumn's by a
     * house). So the rules hold at the plan size, not exactly as drawn: a house
     * far back, drawn small, can be covered by more than half by a nearer one drawn larger and still stand.
     */
    fun nearRowOf(layout: SceneObjectLayout): NearRowPlan {
        val tilePx = REF_SCREEN_W * 2f
        val places = StorefrontStreet.places(layout)
        // In their order across the tile once moved, so a place moved past the tile's end comes first: the renderer draws
        // them in that order, and the dice rolls them as they come on the screen.
        val shopSources = nearPlaces(places).sortedBy { nearX(it.tileFractionX) }
        val shops = shopSources.map { it.copy(tileFractionX = nearX(it.tileFractionX)) }
        val shopFronts = shops.map { nearExtent(it) ?: floatArrayOf(0f, 0f) }
        val kept = ArrayList<NearRowEntry>()
        for (source in layout.staticObjects) {
            if (source.type == SceneObjectType.SKYSCRAPER) continue
            val spec = source.copy(
                tileFractionX = nearX(source.tileFractionX),
                silhouette = if (source.type == SceneObjectType.HOUSE) StaticSceneObject.UNDEALT else source.silhouette,
            )
            val reach = nearExtent(spec) ?: floatArrayOf(0f, 0f)
            val acrossAPlace = shops.indices.any { k ->
                spec.depthFraction > shops[k].depthFraction &&
                    overlapPx(spec.tileFractionX, reach, shops[k].tileFractionX, shopFronts[k], tilePx) > 0f
            }
            if (!acrossAPlace) kept += NearRowEntry(source, spec)
        }
        // The houses, nearest in the street first: each keeps its place unless a house kept before it covers half of it.
        val houses = kept.filter { it.spec.type == SceneObjectType.HOUSE }.sortedByDescending { it.source.depthFraction }
        val standing = ArrayList<NearRowEntry>()
        val dropped = HashSet<NearRowEntry>()
        for (h in houses) {
            val hReach = nearExtent(h.spec) ?: continue
            val hidden = standing.any { o ->
                val oReach = nearExtent(o.spec) ?: return@any false
                val narrower = minOf(hReach[1] - hReach[0], oReach[1] - oReach[0])
                overlapPx(h.spec.tileFractionX, hReach, o.spec.tileFractionX, oReach, tilePx) > narrower / 2f
            }
            if (hidden) dropped += h else standing += h
        }
        kept.removeAll(dropped)
        return NearRowPlan(kept, shops, shopSources)
    }

    /** [x] moved [NEAR_ROW_SHIFT] along the tile, wrapped into `[0, 1)`. */
    private fun nearX(x: Float): Float = (x + NEAR_ROW_SHIFT) % 1f

    /**
     * Of [places] (in their order across the tile), the near row's: the two standing nearest half a tile apart, so the
     * near row shows about one place a screen; the one of a street with one; none of a street with none.
     */
    internal fun nearPlaces(places: List<StaticSceneObject>): List<StaticSceneObject> {
        if (places.size < 2) return places
        var best = 0 to 1
        var bestGap = -1f
        for (i in places.indices) for (j in i + 1 until places.size) {
            val d = places[j].tileFractionX - places[i].tileFractionX
            val gap = minOf(d, 1f - d)
            if (gap > bestGap + 1e-6f) { bestGap = gap; best = i to j }
        }
        return listOf(places[best.first], places[best.second])
    }

    /**
     * How far [o]'s drawing reaches left and right of its foot in the near row, in pixels of the plan's reference screen:
     * its occluding boxes ([occluderBoxes]) brought from the projection of its depth to the plan size,
     * [SceneSpace.NEAR_ROW_PLAN_SIZE] -- never to the size it is drawn at ([nearRowOf] says why). Null for what has none (a
     * seasonal decoration): its foot is all it takes up.
     */
    internal fun nearExtent(o: StaticSceneObject): FloatArray? {
        val boxes = occluderBoxes(o)
        if (boxes.isEmpty()) return null
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        val k = SceneSpace.NEAR_ROW_PLAN_SIZE / SceneSpace.depthScale(o.depthFraction)
        return floatArrayOf(boxes.minOf { it[0] - x } * k, boxes.maxOf { it[2] - x } * k)
    }

    /**
     * [nearExtent] as the row below the road is drawn, for the endless scene's plan of it ([EndlessNearRow]): a leafy tree by
     * its own crown ([drawnOccluderBoxes]), and the widest of the two species the *Palms* switch can put at a tree's or a
     * palm's spot. Null for what has none.
     */
    internal fun drawnNearExtent(o: StaticSceneObject): FloatArray? {
        val other = when (o.type) {
            SceneObjectType.TREE -> o.copy(type = SceneObjectType.PALM_TREE)
            SceneObjectType.PALM_TREE -> o.copy(type = SceneObjectType.TREE)
            else -> null
        }
        val boxes = drawnOccluderBoxes(o) + (other?.let { drawnOccluderBoxes(it) } ?: emptyList())
        if (boxes.isEmpty()) return null
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        val k = SceneSpace.NEAR_ROW_PLAN_SIZE / SceneSpace.depthScale(o.depthFraction)
        return floatArrayOf(boxes.minOf { it[0] - x } * k, boxes.maxOf { it[2] - x } * k)
    }

    /** How many pixels of the tile two spans share, each `[x + reach[0], x + reach[1]]`, across the tile's seam too. */
    private fun overlapPx(xa: Float, a: FloatArray, xb: Float, b: FloatArray, tilePx: Float): Float {
        var d = (xb - xa) * tilePx
        d -= Math.round(d / tilePx) * tilePx
        val left = maxOf(a[0], d + b[0])
        val right = minOf(a[1], d + b[1])
        return maxOf(0f, right - left)
    }

    /**
     * What one object puts between the viewer and anything behind it, as (left, top, right, bottom) boxes at the
     * reference viewport: a building its body; a tree and a palm a crown ([crownBoxes], an ink profile) AND
     * a vertical member -- the tree's 32x62-unit forked stem at TreeSpriteLayout.TRUNK_X/Y, the palm's leaning spindle.
     * The street's parasol puts nothing: none is drawn in the street (decision 137). Each number is the shipped sprite's content box at its blit origin; a trunk's is a strict
     * reading of a shape that narrows above its foot ([verticalMemberBox]), not a claim about where the ink is.
     */
    internal fun occluderBoxes(o: StaticSceneObject): List<FloatArray> {
        val v = SceneObjectRenderer.variantFor(o)
        val s = SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        return when (v) {
            // The plan's single crown, [PLANNED_TREE_CROWN], not the drawn ones (decision 126), which the plan adds itself.
            SceneSpace.SceneVariant.TREE ->
                crownBoxes(PLANNED_TREE_CROWN, x, g, s) +
                    floatArrayOf(x - 16f * s, g - 62f * s, x + 16f * s, g)
            // The crown is blitted at (-21,-82) on a 56x48-unit canvas; the trunk leans (its 21-unit canvas
            // at -8, the bark inside it at x 0.67..20), so its box is not symmetric about the foot.
            SceneSpace.SceneVariant.PALM_TREE ->
                crownBoxes(SpriteOccluderTable.PALM_CROWN, x, g, s) +
                    floatArrayOf(x - 8f * s, g - 58f * s, x + 13f * s, g)
            SceneSpace.SceneVariant.HOUSE_SMALL, SceneSpace.SceneVariant.HOUSE_LARGE,
            SceneSpace.SceneVariant.TOWER,
            -> listOf(floatArrayOf(x - halfWidthUnits(v) * s, g - v.spriteUnitsTall * s, x + halfWidthUnits(v) * s, g))
            // A place among the houses puts in front the widest and tallest of the six: whoever
            // stands there, nothing larger can.
            SceneSpace.SceneVariant.RESTAURANT, SceneSpace.SceneVariant.BAR, SceneSpace.SceneVariant.SCHOOL,
            -> listOf(frontRect(o))
            else -> emptyList()
        }
    }

    /**
     * The occluding rectangles of one foliage family, at the reference viewport.
     *
     * **A crown's canvas is not its ink**: a palm fan is about half ink, and a box of its whole 56x48-unit canvas
     * would declare the air solid and move a shop away from a frontage plainly legible behind it. [SpriteOccluderTable]
     * carries the ink profile, measured off the shipped PNGs by `tools/assets/build_occluder_table.py`; the *model* is
     * here, and written a second time in `ShopFrontVisibilityTest` rather than imported.
     *
     * The box is the drawing's content (not the two pixels of transparent guard `normalize` leaves for the filtered
     * blit), then no wider than its widest row and no taller than its tallest column, about the content's centre.
     * **The extremes, not the area**: a model by area shrinks a *filled* shape as hard as a sparse one (13 % off each
     * side of the oak's solid canopy) and moves shops for no visible reason, while a box touched along a full row and a
     * full column -- every convex filled silhouette -- is left unchanged and only a fan, whose rows are never full,
     * narrows. It is also the largest box, the least able to declare a shop visible that is not.
     *
     * A family is every drawing that may stand in that place (the palm's three fans; a leafy tree's crown, the bare
     * branches and, as drawn, the crown's snow), the crown being picked at draw time from the user's flags; the boxes
     * are a LIST, as [frontCoverage] takes an exact union and a bounding box would hand back air. **Not modelled**: the
     * crown's sway (up to four degrees), and a fir standing in a leafy tree's place.
     */
    private fun crownBoxes(
        family: List<SpriteOccluderTable.InkBox>,
        x: Float,
        g: Float,
        s: Float,
    ): List<FloatArray> = family.map { ink ->
        val cx = (ink.contentLeft + ink.contentRight) / 2f
        val cy = (ink.contentTop + ink.contentBottom) / 2f
        val halfW = (ink.contentRight - ink.contentLeft) * ink.rowMax / 2f
        val halfH = (ink.contentBottom - ink.contentTop) * ink.columnMax / 2f
        floatArrayOf(
            x + (cx - halfW) * s,
            g + (cy - halfH) * s,
            x + (cx + halfW) * s,
            g + (cy + halfH) * s,
        )
    }

    /**
     * **The plan's single crown** ([ShopPlanTable]), whatever kind the tree draws: from (-50,-118) to (51,-52) over the
     * ground (row and column full), and the bare branches.
     * The three kinds of tree drawn (decision 126) hide the shop fronts a little differently: the plan keeps every front
     * clear of both this crown and the one drawn ([planOccluderBoxes]), and a saved street's places are read against this
     * one alone ([savedOccluderBoxes]), so a saved copy of a built-in street loads with its places where it stored them.
     * `ShopFrontVisibilityTest` and `StorefrontFrontVisibilityTest` measure the crowns as drawn.
     */
    private val PLANNED_TREE_CROWN: List<SpriteOccluderTable.InkBox> = listOf(
        SpriteOccluderTable.InkBox(-50f, -118f, 51f, -52f, rowMax = 1f, columnMax = 1f),
        SpriteOccluderTable.InkBox(-39f, -118f, 43.666667f, -52f, rowMax = 0.487903f, columnMax = 0.797980f),
    )

    /** A tree's or a palm's trunk alone -- the box whose mere crossing of a front is the defect. */
    internal fun verticalMemberBox(o: StaticSceneObject): FloatArray? {
        val v = SceneObjectRenderer.variantFor(o)
        val s = SceneObjectRenderer.effectiveScaleFor(o, REF_SCREEN_H)
        val g = REF_SCREEN_H * SceneSpace.groundYFraction(o.depthFraction)
        val x = o.tileFractionX * REF_SCREEN_W * 2f
        return when (v) {
            // The forked stem is 32 units across at its flared foot and 62 tall: the full rectangle, though the V
            // narrows above the foot, because a box that under-reports the foot would let a trunk park on a doorway.
            SceneSpace.SceneVariant.TREE -> floatArrayOf(x - 16f * s, g - 62f * s, x + 16f * s, g)
            // The leaning trunk's own canvas, x -8..13 at this origin: the same strict reading as the TREE's.
            SceneSpace.SceneVariant.PALM_TREE -> floatArrayOf(x - 8f * s, g - 58f * s, x + 13f * s, g)
            else -> null
        }
    }

    /** The nearest wrapped copy of [box] relative to a front centred at [cx]. */
    internal fun wrapBoxToward(box: FloatArray, cx: Float): FloatArray {
        val shift = wrapShiftToward(box, cx)
        return floatArrayOf(box[0] + shift, box[1], box[2] + shift, box[3])
    }

    /** How far [wrapBoxToward] moves [box] along x. */
    private fun wrapShiftToward(box: FloatArray, cx: Float): Float {
        val tile = REF_SCREEN_W * 2f
        val boxCx = (box[0] + box[2]) / 2f
        val rawDx = (boxCx - cx).mod(tile)
        val dx = if (rawDx > tile / 2f) rawDx - tile else rawDx
        return (cx + dx) - boxCx
    }

    /** The covered share of the shop's whole front: exact area of the union of every nearer
     * occluding box, clipped to the front. Layout-time only -- never on the draw path. */
    private fun frontCoverage(objects: List<StaticSceneObject>, shop: StaticSceneObject): Float =
        coverageBy(nearerBoxes(objects, shop), shop)

    /** The occluding boxes of everything in [objects] nearer than [shop], in their order. */
    private fun nearerBoxes(objects: List<StaticSceneObject>, shop: StaticSceneObject): List<FloatArray> {
        val boxes = ArrayList<FloatArray>()
        for (o in objects) {
            if (o === shop || o.depthFraction <= shop.depthFraction) continue
            boxes.addAll(occluderBoxes(o))
        }
        return boxes
    }

    /** [frontCoverage] of [shop] by [boxes], the nearer boxes ([nearerBoxes]) measured once for every probe of a shop. */
    private fun coverageBy(boxes: List<FloatArray>, shop: StaticSceneObject): Float =
        frontRects(shop).maxOf { f -> coveredShare(f, boxes) }

    /**
     * The covered share of the front [f]: exact area of the union of [boxes] (each its nearest wrapped
     * copy) clipped to it. The worst of a place's fronts is its reading ([frontRects]).
     */
    internal fun coveredShare(f: FloatArray, boxes: List<FloatArray>): Float = coveredShare(f, boxes, emptyList())

    /** [coveredShare] of [boxes] together with [alreadyClipped], boxes [clippedTo] the front [f] before. */
    private fun coveredShare(f: FloatArray, boxes: List<FloatArray>, alreadyClipped: List<FloatArray>): Float {
        val clipped = ArrayList<FloatArray>(alreadyClipped)
        clipped.addAll(clippedTo(f, boxes))
        if (clipped.isEmpty()) return 0f
        return unionArea(clipped) / ((f[2] - f[0]) * (f[3] - f[1]))
    }

    /**
     * Those of [boxes] that can fall on any of a place's [fronts]: each moved to its copy nearest the fronts' middle
     * (they share it) and kept if it comes within a pixel of the space the fronts take together. What it leaves out
     * falls on none of them, so [clippedTo] would cut it away: only the work goes.
     */
    private fun near(fronts: List<FloatArray>, boxes: List<FloatArray>): List<FloatArray> {
        if (fronts.isEmpty() || boxes.isEmpty()) return boxes
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (f in fronts) { l = minOf(l, f[0]); t = minOf(t, f[1]); r = maxOf(r, f[2]); b = maxOf(b, f[3]) }
        val cx = (fronts[0][0] + fronts[0][2]) / 2f
        return boxes.filter { box ->
            val w = wrapBoxToward(box, cx)
            w[2] > l - 1f && w[0] < r + 1f && w[3] > t - 1f && w[1] < b + 1f
        }
    }

    /** The areas of [boxes] added up: never less than their union's. */
    private fun areaSum(boxes: List<FloatArray>): Float {
        var sum = 0f
        for (b in boxes) sum += (b[2] - b[0]) * (b[3] - b[1])
        return sum
    }

    /**
     * How far under the rule a front's added-up boxes must stay for [houseShapeMasks] to leave its union out: a margin
     * for the two sums' rounding, far above it (a float sum of a few dozen areas is off by parts in ten million).
     */
    private const val SUM_BOUND_SLACK = 1e-3f

    /** What of [boxes] (each its nearest wrapped copy) falls on the front [f], each cut to it. */
    private fun clippedTo(f: FloatArray, boxes: List<FloatArray>): List<FloatArray> {
        val cx = (f[0] + f[2]) / 2f
        val clipped = ArrayList<FloatArray>()
        for (box in boxes) {
            // [wrapBoxToward]'s shift, worked out in place: most boxes fall off the front, and none needs a copy to say so.
            val shift = wrapShiftToward(box, cx)
            val l = maxOf(box[0] + shift, f[0])
            val t = maxOf(box[1], f[1])
            val r = minOf(box[2] + shift, f[2])
            val bo = minOf(box[3], f[3])
            if (r > l && bo > t) clipped.add(floatArrayOf(l, t, r, bo))
        }
        return clipped
    }

    /** Whether any nearer trunk crosses the shop's front. */
    private fun frontCrossed(objects: List<StaticSceneObject>, shop: StaticSceneObject): Boolean =
        crossedBy(nearerMembers(objects, shop), shop)

    /** The trunks ([verticalMemberBox]) of everything in [objects] nearer than [shop]. */
    private fun nearerMembers(objects: List<StaticSceneObject>, shop: StaticSceneObject): List<FloatArray> {
        val members = ArrayList<FloatArray>()
        for (o in objects) {
            if (o === shop || o.depthFraction <= shop.depthFraction) continue
            members.add(verticalMemberBox(o) ?: continue)
        }
        return members
    }

    /** Whether any of [members] (each its nearest wrapped copy) crosses [shop]'s front. */
    private fun crossedBy(members: List<FloatArray>, shop: StaticSceneObject): Boolean {
        val f = frontRect(shop)
        val cx = (f[0] + f[2]) / 2f
        for (member in members) {
            val b = wrapBoxToward(member, cx)
            if (b[2] > f[0] && b[0] < f[2] && b[3] > f[1] && b[1] < f[3]) return true
        }
        return false
    }

    /** Exact area of a union of axis-aligned boxes: x-sweep over edge slabs, y-interval merge
     * per slab. The box counts here are single digits, so O(n^2) is nothing at layout time. */
    private fun unionArea(boxes: List<FloatArray>): Float {
        // One box, the usual case of a front: the sweep below would give its area, the same two subtractions and product.
        if (boxes.size == 1) boxes[0].let { return (it[3] - it[1]) * (it[2] - it[0]) }
        val xs = boxes.flatMap { listOf(it[0], it[2]) }.distinct().sorted()
        var area = 0f
        for (k in 0 until xs.size - 1) {
            val x0 = xs[k]
            val x1 = xs[k + 1]
            if (x1 <= x0) continue
            val mid = (x0 + x1) / 2f
            val strips = boxes.filter { mid > it[0] && mid < it[2] }.sortedBy { it[1] }
            var covered = 0f
            var curTop = Float.NaN
            var curBottom = Float.NEGATIVE_INFINITY
            for (s in strips) {
                if (curTop.isNaN() || s[1] > curBottom) {
                    if (!curTop.isNaN()) covered += curBottom - curTop
                    curTop = s[1]
                    curBottom = s[3]
                } else if (s[3] > curBottom) {
                    curBottom = s[3]
                }
            }
            if (!curTop.isNaN()) covered += curBottom - curTop
            area += covered * (x1 - x0)
        }
        return area
    }

    /**
     * The seasonal decorations' candidates, generated from a theme's id like the 5 uniform categories and shown,
     * thinned and coloured by the "Seasons & decorations" settings ([SceneCustomization]), so any of them can stand in
     * any theme; the scarecrows on the snowmen's places. The smallest objects in the scene (a rabbit is half a metre
     * tall), so they stand in the near half of the band, where they are still large enough to read.
     */
    internal fun seasonalDecorationCandidates(themeId: String, salt: Int = 0): List<StaticSceneObject> {
        val seed = themeId.hashCode() xor salt
        val snowmen = generateStaticCandidates(SceneObjectType.SNOWMAN, seed + 101, SEASONAL_DECORATION_DEPTHS)
        return snowmen +
            generateStaticCandidates(SceneObjectType.GIFT, seed + 102, SEASONAL_DECORATION_DEPTHS) +
            generateStaticCandidates(SceneObjectType.PENGUIN, seed + 104, SEASONAL_DECORATION_DEPTHS) +
            generateStaticCandidates(SceneObjectType.BUNNY, seed + 105, SEASONAL_DECORATION_DEPTHS) +
            generateStaticCandidates(SceneObjectType.EASTER_EGG, seed + 106, SEASONAL_DECORATION_DEPTHS) +
            generateStaticCandidates(SceneObjectType.PUMPKIN, seed + 107, SEASONAL_DECORATION_DEPTHS) +
            scarecrowsAt(snowmen)
    }

    /** The band [seasonalDecorationCandidates] places the decorations across: the near half of the scene. */
    private val SEASONAL_DECORATION_DEPTHS = 0.45f..1.0f

    /** The six decorations [seasonalDecorationCandidates] deals from a theme's id; the scarecrows stand on the snowmen's. */
    private val DEALT_DECORATIONS = setOf(
        SceneObjectType.SNOWMAN, SceneObjectType.GIFT, SceneObjectType.PENGUIN,
        SceneObjectType.BUNNY, SceneObjectType.EASTER_EGG, SceneObjectType.PUMPKIN,
    )

    /**
     * **A saved layout with its seasonal decorations: those of the theme it was saved from** (`DESIGN_NOTES.md` decision
     * 89). A layout saved from a built-in theme carries some or all of the decoration candidates that built-in
     * deals, never the scarecrows ([asSaved]): the built-in is found by them, and its whole set is laid in their place --
     * so a theme saved over itself, under a new name or imported stands its decorations where the built-in does, as many,
     * the scarecrows on the same snowmen, and its sliders reach every candidate. A layout whose decorations come from no
     * built-in -- one saved from a random theme -- keeps what it carries and is given the kinds it lacks from its own id,
     * the scarecrows on its snowmen; one that carries none is given them all.
     */
    private fun withSeasonalDecorations(saved: SceneObjectLayout, themeId: String): SceneObjectLayout {
        val carried = saved.staticObjects.filter { isSeasonalDecorationCandidate(it) }
        if (carried.isEmpty()) return saved + seasonalDecorationCandidates(themeId)
        for (dealt in builtInDecorations) {
            if (dealt.containsAll(carried)) {
                return saved.copy(staticObjects = saved.staticObjects.filter { !isSeasonalDecorationCandidate(it) }) + dealt
            }
        }
        val kinds = carried.mapTo(HashSet()) { it.type }
        val missing = seasonalDecorationCandidates(themeId).filter { it.type != SceneObjectType.SCARECROW && it.type !in kinds }
        if (SceneObjectType.SCARECROW in kinds) return saved + missing
        val snowmen = (if (SceneObjectType.SNOWMAN in kinds) carried else missing).filter { it.type == SceneObjectType.SNOWMAN }
        return saved + (missing + scarecrowsAt(snowmen))
    }

    /** The seasonal decorations' candidates each built-in theme deals ([seasonalDecorationCandidates]), in its order. */
    private val builtInDecorations: List<List<StaticSceneObject>> by lazy {
        ThemeCatalog.ALL.map { seasonalDecorationCandidates(it.id) }
    }

    /**
     * **Whether [spec] is one of the seasonal decorations' candidates** [layoutFor] deals from a theme's id: a scarecrow,
     * or one of the six at one of the ten depths [seasonalDecorationCandidates] gives, to the bit. A saved layout carries
     * them, by which [withSeasonalDecorations] finds the built-in they came from. The decorations a random theme rolls
     * at depths of their own ([RandomSceneGenerator.generateLayout]) are part of its street, not candidates.
     */
    internal fun isSeasonalDecorationCandidate(spec: StaticSceneObject): Boolean {
        if (spec.type == SceneObjectType.SCARECROW) return true
        if (spec.type !in DEALT_DECORATIONS) return false
        val n = CANDIDATES_PER_CATEGORY
        for (i in 0 until n) {
            if (candidateDepth(i, n, SEASONAL_DECORATION_DEPTHS) == spec.depthFraction) return true
        }
        return false
    }

    /**
     * **The scarecrows stand in the snowmen's places** (`DESIGN_NOTES.md` decision 80): one candidate on each snowman
     * candidate, only the type changed. Which stand is their own coin ([keepCandidate]); where the place's snowman
     * stands too, the renderer draws the scarecrow to one side ([SceneObjectRenderer.SCARECROW_ASIDE_METRES]).
     */
    internal fun scarecrowsAt(snowmen: List<StaticSceneObject>): List<StaticSceneObject> =
        snowmen.map { it.copy(type = SceneObjectType.SCARECROW) }

    private operator fun SceneObjectLayout.plus(flavor: List<StaticSceneObject>): SceneObjectLayout =
        copy(staticObjects = staticObjects + flavor)

    /** Returns null (rather than an empty layout) for unknown ids, so [layoutFor] can tell the
     * difference between "not a built-in id" and "a built-in id with an intentionally empty scene". */
    private fun builtinLayoutFor(themeId: String, accentColor: Int): SceneObjectLayout? {
        val street = shopPlan[themeId] ?: return null
        return uniformCandidates(themeId, street, accentColor)
    }

    /**
     * The twelve built-in streets, in the order the shop plan visits them, with the tree each plants: palms on Desert
     * and Beach (the type is the layout's, not the renderer's); Halloween's trees are bared by its flag.
     */
    internal val BUILT_IN_STREETS: List<Pair<String, SceneObjectType>> = listOf(
        "sunset" to SceneObjectType.TREE,
        "autumn" to SceneObjectType.TREE,
        "winter" to SceneObjectType.TREE,
        "desert" to SceneObjectType.PALM_TREE,
        "christmas" to SceneObjectType.TREE,
        "new_year" to SceneObjectType.TREE,
        "beach" to SceneObjectType.PALM_TREE,
        "city" to SceneObjectType.TREE,
        "tundra" to SceneObjectType.TREE,
        "easter" to SceneObjectType.TREE,
        "halloween" to SceneObjectType.TREE,
        "spring" to SceneObjectType.TREE,
    )
}
