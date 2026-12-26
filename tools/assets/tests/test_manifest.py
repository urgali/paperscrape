"""Tests for the manifest checks: the declaration, and its comparison to the code.

A check that cannot fail asserts nothing, and these checks exist precisely
because an anchor recorded in the wrong scale convention ships with nothing
else failing. So every case here is a
near miss -- a bounding box off by one pixel, an anchor off by one unit, a scale
convention swapped, a tint class swapped -- because those are the mistakes a
permissive check would wave through. The obviously-wrong cases are not
interesting; a check that only catches those is not a check.

The other half is the resolver's honesty. It must classify a call site it cannot
read as *unresolved* and never as agreement, so there are cases here for the
constructs it genuinely cannot see: a sprite chosen from a lookup table, and an
origin computed from the drawn object's own dimensions.

Run from `tools/assets/`:

    python3 -m unittest discover -s tests -v
"""

from __future__ import annotations

import json
import sys
import tempfile
import unittest
from pathlib import Path

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))

from paperscrape_assets import callsites, registry  # noqa: E402

REPO_ROOT = TOOL_ROOT.parent.parent
KOTLIN_SOURCES = REPO_ROOT / "app/src"
REGISTRY_PATH = TOOL_ROOT / "sources/sprites.json"


def _reached_only_by_lookup(name: str) -> bool:
    """Sprites a static resolver cannot reach, and the reason each one cannot.

    The person set is chosen from `PeopleLayerTable`'s tables (`WALK`, `CARRY`, `WINDOW`,
    `CAR`) by kind, season and frame; the moons by phase; the sleigh and its reindeer by
    `SantaSleighTable` (the sleigh's, the arm's, the head's and the four poses' resources are the
    table's, which `build_sleigh.py` writes); the scarecrow by `ScarecrowTable` (which
    `scarecrow/build_scarecrow.py` writes: its `X`/`Y` are its anchor, the pole's foot, and
    `tests/test_scarecrow.py` holds that they are). None of them is ever named literally at a blit,
    so there is nothing to attribute -- which is why they are excused here rather than counted as
    agreeing. `star_sparkle` is the gallery card's baubles alone, the wallpaper's stars being drawn shapes
    (decision 120): the card places it by its ink's centre on the fir's and the palm's points
    (`ThemePreviewScenes.SPARKLE_INK_X/Y`), from its lists of parts, and the wallpaper never blits it.

    `SpriteReachabilityTest` fails on a sprite nothing blits, unless the registry declares it an orphan with a note; the
    ones it declares are people's drawings, which the `person_` prefix here excuses too.
    """
    return (
        name.startswith("person_")
        or name.startswith("moon_")
        or name in ("santa_sleigh_body", "santa_arm", "santa_head")
        or name.startswith("santa_reindeer_")
        or name == "scarecrow"
        or name == "star_sparkle"
    )


def entry(**overrides) -> dict:
    """A minimal well-formed registry entry, before the case under test edits it."""
    base = {
        "name": "test_sprite",
        "category": "house",
        "width": 210,
        "height": 210,
        "contentBox": [0, 0, 210, 210],
        "scale": "SCENE_UNITS",
        "tint": "TINTABLE",
        "usage": "referenced",
        "anchorRule": "CONTENT_BOTTOM_CENTRE",
        # In the sprite's own pixels, which is the unit the registry declares an
        # anchor in: 210x210 with full-bleed content puts the bottom centre at
        # (105, 210), not [35, 70] -- the same point in local units, which a comparison
        # converting the wrong way would agree with.
        "anchor": [105.0, 210.0],
        "source": {"kind": "none", "reason": "test fixture"},
        "notes": "",
    }
    base.update(overrides)
    return base


def load_entries(entries: list[dict]) -> list[registry.SpriteSpec]:
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "sprites.json"
        path.write_text(
            json.dumps({"schemaVersion": registry.SCHEMA_VERSION, "sprites": entries}),
            encoding="utf-8",
        )
        return registry.load(path)


class Site:
    """Stand-in for a resolved call site, so a case can state one directly."""

    def __init__(self, scale=None, tint="TINTABLE", origin=None, file="Test.kt"):
        self.scale = scale
        self.tint = tint
        self.origin = origin
        self.file = file


class AnchorDerivationTest(unittest.TestCase):
    def test_bottom_centre_is_the_content_base_not_the_canvas_base(self):
        # 3px of transparent padding below the content is 1 unit of difference.
        # Reading the canvas instead of the content puts the object 1 unit into
        # the ground, which is exactly the class of error the declared box exists
        # to remove.
        anchor = registry.derive_anchor(
            "CONTENT_BOTTOM_CENTRE", (3, 3, 99, 141), (102, 144)
        )
        self.assertEqual(anchor, (51.0, 141.0))

    def test_sprite_centre_is_the_bitmap_centre_whatever_the_content_does(self):
        # Not None when the content is off the bitmap's centre: that would conflate
        # two statements. SPRITE_CENTRE says the sprite is placed by
        # its bitmap centre; it says nothing about where the ink sits inside it. A
        # crescent moon's content is off-centre by construction and is still placed
        # by the bitmap centre, and a condition on the ink would call four such
        # declarations broken.
        self.assertEqual(
            registry.derive_anchor("SPRITE_CENTRE", (6, 6, 186, 187), (192, 192)),
            (96.0, 96.0),
        )
        self.assertEqual(
            registry.derive_anchor("SPRITE_CENTRE", (6, 6, 186, 186), (192, 192)),
            (96.0, 96.0),
        )

    def test_an_anchor_is_derived_in_pixels_not_local_units(self):
        # Content boxes and anchors are both measured off the PNG, so the derivation
        # has to answer in the same unit the registry declares. Converting to local
        # units here and comparing against a pixel declaration would make every 3x
        # oversampled sprite disagree with itself by a factor of three.
        self.assertEqual(
            registry.derive_anchor("CONTENT_BOTTOM_CENTRE", (12, 12, 78, 252), (90, 252)),
            (45.0, 252.0),
        )

    def test_undetermined_derives_nothing(self):
        self.assertIsNone(
            registry.derive_anchor("UNDETERMINED", (0, 0, 10, 10), (10, 10))
        )


class SchemaTest(unittest.TestCase):
    def test_an_undetermined_rule_may_not_carry_an_anchor(self):
        with self.assertRaises(registry.RegistryError):
            load_entries([entry(anchorRule="UNDETERMINED", anchorReason="none", anchor=[1.0, 2.0])])

    def test_an_undetermined_rule_needs_a_reason(self):
        with self.assertRaises(registry.RegistryError):
            load_entries([entry(anchorRule="UNDETERMINED", anchor=None)])

    def test_a_determined_rule_may_not_carry_a_reason(self):
        with self.assertRaises(registry.RegistryError):
            load_entries([entry(anchorReason="should not be here")])

    def test_an_empty_content_box_is_rejected(self):
        with self.assertRaises(registry.RegistryError):
            load_entries([entry(contentBox=[10, 10, 10, 40])])

    def test_schema_version_1_is_no_longer_accepted(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "sprites.json"
            path.write_text(json.dumps({"schemaVersion": 1, "sprites": []}), encoding="utf-8")
            with self.assertRaises(registry.RegistryError):
                registry.load(path)


class RuntimeComparisonTest(unittest.TestCase):
    def check(self, entries, sizes, boxes):
        return registry.validate_against_runtime(
            load_entries(entries),
            runtime_names={e["name"] for e in entries},
            measured_sizes=sizes,
            measured_content_boxes=boxes,
            svg_dir=TOOL_ROOT / "sources/svg",
        )

    def test_a_content_box_off_by_one_pixel_fails(self):
        problems = self.check(
            [entry()], {"test_sprite": (210, 210)}, {"test_sprite": (0, 0, 210, 209)}
        )
        self.assertTrue(any("contentBox" in p for p in problems), problems)

    def test_a_matching_content_box_passes(self):
        problems = self.check(
            [entry()], {"test_sprite": (210, 210)}, {"test_sprite": (0, 0, 210, 210)}
        )
        self.assertEqual(problems, [])

    def test_a_png_exported_blank_fails(self):
        problems = self.check([entry()], {"test_sprite": (210, 210)}, {"test_sprite": None})
        self.assertEqual(["test_sprite: registry declares contentBox [0, 0, 210, 210], PNG has no ink"], problems)

    def test_an_anchor_off_by_one_unit_fails(self):
        problems = self.check(
            [entry(anchor=[105.0, 213.0])],
            {"test_sprite": (210, 210)},
            {"test_sprite": (0, 0, 210, 210)},
        )
        self.assertTrue(any("anchor" in p for p in problems), problems)

    def test_an_anchor_left_at_the_other_scale_convention_fails(self):
        # The artwork is unchanged and the anchor is a real point on it, but recorded
        # in the wrong convention: the fixture declares pixels, so the wrong
        # convention is local units.
        problems = self.check(
            [entry(anchor=[35.0, 70.0])],
            {"test_sprite": (210, 210)},
            {"test_sprite": (0, 0, 210, 210)},
        )
        self.assertTrue(any("anchor" in p for p in problems), problems)


class CallSiteComparisonTest(unittest.TestCase):
    def check(self, entries, sites):
        return registry.validate_against_callsites(load_entries(entries), sites)

    def test_a_swapped_scale_convention_fails(self):
        problems, unresolved = self.check(
            [entry()],
            {"test_sprite": [Site(scale="CANVAS_PIXELS", origin=(-35.0, -70.0))]},
        )
        self.assertTrue(any("scale" in p for p in problems), problems)
        self.assertEqual(unresolved, {})

    def test_a_swapped_tint_class_fails(self):
        problems, _ = self.check(
            [entry()],
            {"test_sprite": [Site(scale="SCENE_UNITS", tint="FIXED_ART", origin=(-35.0, -70.0))]},
        )
        self.assertTrue(any("tint" in p for p in problems), problems)

    def test_an_origin_that_contradicts_the_anchor_fails(self):
        problems, _ = self.check(
            [entry()],
            {"test_sprite": [Site(scale="SCENE_UNITS", origin=(-35.0, -69.0))]},
        )
        self.assertTrue(any("origin" in p for p in problems), problems)

    def test_an_agreeing_call_site_passes(self):
        problems, unresolved = self.check(
            [entry()],
            {"test_sprite": [Site(scale="SCENE_UNITS", origin=(-35.0, -70.0))]},
        )
        self.assertEqual((problems, unresolved), ([], {}))

    def test_a_sprite_with_no_call_site_is_unresolved_not_passing(self):
        problems, unresolved = self.check([entry()], {})
        self.assertEqual(problems, [])
        self.assertIn("test_sprite", unresolved)

    def test_an_unresolvable_origin_is_unresolved_not_passing(self):
        problems, unresolved = self.check(
            [entry()], {"test_sprite": [Site(scale="SCENE_UNITS", origin=None)]}
        )
        self.assertEqual(problems, [])
        self.assertIn("test_sprite", unresolved)

    def test_an_unresolvable_scale_is_unresolved_not_passing(self):
        problems, unresolved = self.check(
            [entry()], {"test_sprite": [Site(scale=None, origin=(-35.0, -70.0))]}
        )
        self.assertEqual(problems, [])
        self.assertIn("test_sprite", unresolved)


class ResolverTest(unittest.TestCase):
    """The resolver against synthetic Kotlin, including what it must not read."""

    def resolve(self, source: str):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "Renderer.kt"
            path.write_text(source, encoding="utf-8")
            return callsites.scan_file(path)

    def test_a_wrapper_binds_the_scale_its_body_passes(self):
        sites, _ = self.resolve(
            """
            private fun drawSprite(canvas: Canvas, resId: Int, x: Float, y: Float) {
                sprites.draw(canvas, resId, x, y, SpriteScale.SCENE_UNITS)
            }
            fun body(canvas: Canvas) {
                drawSprite(canvas, R.drawable.house_small_wall, -35f, -70f)
            }
            """
        )
        self.assertEqual(len(sites), 1)
        self.assertEqual(sites[0].scale, "SCENE_UNITS")
        self.assertEqual(sites[0].origin, (-35.0, -70.0))
        self.assertEqual(sites[0].tint, "FIXED_ART")

    def test_an_ordinary_drawing_function_is_not_mistaken_for_a_wrapper(self):
        # It takes a Canvas and contains exactly one blit, which is all a looser
        # rule would look at -- and treating it as a wrapper would swallow the
        # only call site the sprite has.
        sites, unattributed = self.resolve(
            """
            private fun drawCloud(canvas: Canvas, alpha: Int) {
                sprites.drawTinted(canvas, R.drawable.cloud_body, -245f, -150f,
                    SpriteScale.SCENE_UNITS, color, alpha)
            }
            """
        )
        self.assertEqual([s.sprite for s in sites], ["cloud_body"])
        self.assertEqual(unattributed, [])

    def test_a_sprite_from_a_lookup_table_is_unattributed(self):
        sites, unattributed = self.resolve(
            """
            fun body(canvas: Canvas) {
                val resId = personWalkDrawables[kindIdx][seasonIdx][frame]
                sprites.draw(canvas, resId, -50f, -95f, SpriteScale.SCENE_UNITS)
            }
            """
        )
        self.assertEqual(sites, [])
        self.assertEqual([u.expression for u in unattributed], ["resId"])

    def test_a_computed_origin_resolves_to_no_origin(self):
        sites, _ = self.resolve(
            """
            fun body(canvas: Canvas) {
                sprites.drawTinted(canvas, R.drawable.skyscraper_wall, -width / 2f, -height,
                    SpriteScale.SCENE_UNITS, wallColor)
            }
            """
        )
        self.assertEqual(len(sites), 1)
        self.assertIsNone(sites[0].origin)

    def test_a_named_constant_origin_is_resolved(self):
        sites, _ = self.resolve(
            """
            const val STAR_SPRITE_ORIGIN_UNITS = -32f
            val STAR_SPRITE_SCALE = SpriteScale.SCENE_UNITS
            fun body(canvas: Canvas) {
                sprites.drawTinted(canvas, R.drawable.star_sparkle, STAR_SPRITE_ORIGIN_UNITS,
                    STAR_SPRITE_ORIGIN_UNITS, STAR_SPRITE_SCALE, color, alpha)
            }
            """
        )
        self.assertEqual(sites[0].origin, (-32.0, -32.0))
        self.assertEqual(sites[0].scale, "SCENE_UNITS")

    def test_an_identity_tint_is_read_as_fixed_art(self):
        # White multiplies to nothing, so the sprite keeps its own colours: a made-up
        # call site, read as fixed art whatever the sprite (`draw` takes an alpha of its own).
        sites, _ = self.resolve(
            """
            fun body(canvas: Canvas) {
                sprites.drawTinted(canvas, R.drawable.santa_sleigh_body, -340f, -140f,
                    SpriteScale.CANVAS_PIXELS, 0xFFFFFFFF.toInt(), alpha)
            }
            """
        )
        self.assertEqual(sites[0].tint, "FIXED_ART")

    def test_a_real_colour_stays_tintable(self):
        sites, _ = self.resolve(
            """
            fun body(canvas: Canvas) {
                sprites.drawTinted(canvas, R.drawable.cloud_body, -245f, -150f,
                    SpriteScale.SCENE_UNITS, 0xFFAABBCC.toInt())
            }
            """
        )
        self.assertEqual(sites[0].tint, "TINTABLE")

    def test_a_commented_out_call_is_not_a_call_site(self):
        sites, unattributed = self.resolve(
            """
            // sprites.draw(canvas, R.drawable.house_small_wall, -35f, -70f, SpriteScale.SCENE_UNITS)
            /* sprites.draw(canvas, R.drawable.bar_wall, -45f, -55f, SpriteScale.SCENE_UNITS) */
            """
        )
        self.assertEqual((sites, unattributed), ([], []))


class ShippedSourcesTest(unittest.TestCase):
    """The resolver against the sources as they actually are.

    Coverage is pinned by naming what cannot be reached, not by a count: a bare
    number would have to be edited by whoever reduced the coverage, which is the
    opposite of a check.
    """

    @classmethod
    def setUpClass(cls):
        # Read once for the class: no test changes the sites or the specs.
        cls.sites, cls.unattributed = callsites.scan_sources(KOTLIN_SOURCES)
        cls.specs = registry.load(REGISTRY_PATH)

    def test_the_only_unreadable_blits_are_the_known_runtime_lookups(self):
        # Every unreadable blit passes a sprite chosen at runtime rather than named
        # literally -- a lookup table index, a phase, a conditional. There is nothing
        # for a static resolver to attribute, and a sprite reached only this way is
        # reported as unresolved rather than counted as checked.
        for site in self.unattributed:
            self.assertTrue(
                # `drawSeatedOccupant` is one blit serving both
                # of a car's seats, and a seated bust is not one drawable: it is a row of
                # `PeopleLayerTable.CAR` -- fixed art plus a mask per colourable region -- and the
                # blit that reaches here names `slots[PeopleLayerTable.FIXED]`, chosen at the two
                # call sites in `drawCar`. Same shape as every other lookup on this list: the
                # sprite is named by a table rather than by a literal, so a call-site scanner
                # cannot resolve it and is not meant to.
                site.expression == "slots[PeopleLayerTable.FIXED]"
                or site.expression == "drawable"
                or site.expression == "phaseSprite"
                or site.expression == "resId"
                # `scatterPiles` is one loop drawing either drift sprite, chosen by its
                # caller: `drawGroundPiles` passes `R.drawable.snow_pile` or
                # `R.drawable.leaf_pile` literally and the loop is written once rather
                # than twice. Same shape as the lookups above -- the sprite is named at
                # the call site, not at the blit.
                # A car's body and its glass are chosen from `CarShell`, which the
                # runtime resolves once per vehicle from the vehicle's own identity. Same shape
                # as the lookups above -- the sprite is named in the enum, not at the blit.
                or site.expression == "shell.bodyRes"
                or site.expression == "shell.glassRes"
                or site.expression == "shell.framesRes"
                # A building is a stack of pieces dealt from `NeighbourhoodTable`, and the
                # composer blits `part.res` -- the sprite named by the table, for whichever piece
                # this instance was dealt. The same shape as every lookup above: named by a table
                # rather than at the blit, so a static resolver cannot attribute it and is not
                # meant to. The table itself is what states where each sprite goes, and
                # `PreviewRendererAgreementTest` checks the two things that read it agree.
                or site.expression == "part.res"
                # Santa's sleigh is drawn from `SantaSleighTable`, which `build_sleigh.py` writes beside its
                # drawings: the sleigh's, Santa's arm's and his head's resources are the table's constants and each
                # reindeer's pose its array's entry (`DEER_RES[pose]`, caught by the "[" below). Named by a table, as above.
                or site.expression in ("SantaSleighTable.SLEIGH_RES", "SantaSleighTable.ARM_RES", "SantaSleighTable.HEAD_RES")
                # The Headless Horseman, the scarecrow and the Halloween decorations are drawn from the tables their
                # generators write beside their drawings (`HorsemanTable`, `ScarecrowTable`, `HalloweenDecorationTable`):
                # each resource is the table's constant, and `HeadlessHorsemanDrawer.piece` blits whichever of the table's
                # resources its caller passes it (`res`: the pose's legs and horse, the rider). Named by a table, as above.
                or site.expression.startswith(("HorsemanTable.", "ScarecrowTable.", "HalloweenDecorationTable."))
                or (site.expression == "res" and site.file.endswith("HeadlessHorsemanDrawer.kt"))
                or "R.drawable." in site.expression
                or "[" in site.expression,
                f"unreadable blit that is not a runtime lookup: {site.expression}",
            )

    def test_every_sprite_placed_by_its_own_anchor_is_blitted(self):
        # Only the sprites whose anchor predicts an origin. A PART_LOCAL sprite sits
        # wherever the drawing that contains it puts it, and a DECLARED_ATTACHMENT is
        # positioned by the joint it attaches to; comparing either against its own
        # anchor would compare unrelated numbers.
        # That the origin is the anchor's is the next test's (`validate_against_callsites`).
        for spec in self.specs:
            if spec.predicts_origin and not self.sites.get(spec.name):
                self.assertTrue(
                    _reached_only_by_lookup(spec.name),
                    f"{spec.name} declares an anchor and nothing blits it",
                )

    def test_the_registry_agrees_with_the_sources_on_scale_tint_and_origin(self):
        problems, _ = registry.validate_against_callsites(self.specs, self.sites)
        self.assertEqual(problems, [])



if __name__ == "__main__":
    unittest.main()
