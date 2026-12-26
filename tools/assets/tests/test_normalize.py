"""Tests for the padding and grid normalisation rule.

The rule has one job that matters -- crop away what is not drawn, and leave the
composed result identical -- and two ways to get it wrong that no picture would
show. Cropping to the measured box makes the origin compensation fractional,
which the blitter turns back into a sub-pixel position. Cropping each member of
a lookup group to its own box moves the members relative to each other, which is
a visible jitter in a walk cycle and nothing at all in a still frame.

So the cases here are near misses rather than obvious errors: a box one pixel
off the grid, a group whose members disagree by one unit, a sprite that should
not be touched at all. A test that only rejected nonsense would pass both of
those mistakes.

Run from `tools/assets/`:

    python3 -m unittest discover -s tests -v
"""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import numpy as np
from PIL import Image

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))
sys.path.insert(0, str(TOOL_ROOT / "tests"))

from _shipped import shipped_measurements  # noqa: E402
from paperscrape_assets import cli, inventory, normalize, registry  # noqa: E402

REPO_ROOT = TOOL_ROOT.parent.parent
KOTLIN_SOURCES = REPO_ROOT / "app/src"
REGISTRY_PATH = TOOL_ROOT / "sources/sprites.json"

UNIT = normalize.SPRITE_PIXELS_PER_UNIT


def measurement(name: str, size: tuple[int, int], box: tuple[int, int, int, int]):
    """A measurement carrying only the fields the planner reads."""
    width, height = size
    return inventory.SpriteMeasurement(
        name=name,
        width=width,
        height=height,
        mode="RGBA",
        has_alpha_channel=True,
        file_bytes=0,
        decoded_bytes=width * height * 4,
        content_bbox=box,
        content_width=box[2] - box[0],
        content_height=box[3] - box[1],
        # The planner reads none of the ink profile, but the measurement carries no optional
        # fields: a coverage that could default to zero is a coverage that could ship as zero.
        content_coverage=1.0,
        content_row_max=1.0,
        content_column_max=1.0,
        content_band_coverage=(1.0, 1.0),
        content_band_centre_x=(0.5, 0.5),
        transparent_padding_bytes=0,
        transparent_padding_fraction=0.0,
        opaque_rgb_count=1,
        distinct_colour_count=2,
        fully_opaque=False,
        on_grid=True,
        sha256="",
        pixels_sha256="",
    )


class NormalisedBoxTest(unittest.TestCase):
    """The rounding, which is what keeps the compensation an integer."""

    def test_a_box_already_on_the_grid_still_gains_a_guard_cell(self):
        """**The opposite would be the defect.**

        *"A box already on the grid is left alone"* would expect
        `(6, 6, 96, 120)` back unchanged -- the tightest crop the grid allows. That is
        exactly the case `normalised_box`'s guard-column rule exists for: every one of
        those four edges sits on the ink, so the crop would take away the transparent
        pixel the bilinear filter reads at the drawing's edge, and the rasterised edge
        would change without anything having moved. Measured at 6 pixels per frame in
        three lake goldens; see that function's docstring.

        It is also the clearest statement of what the rule does: one grid cell out on all
        four sides, and the crop is still a crop -- 120x126 becomes 96x120.
        """
        self.assertEqual(
            (3, 3, 99, 123),
            normalize.normalised_box([(6, 6, 96, 120)], (120, 126)),
        )

    def test_a_box_off_the_grid_is_rounded_outward_never_inward(self):
        # 7,8 -> 6,6 and 97,119 -> 99,120: every edge moves away from the content,
        # so no drawn pixel can be cropped by the rounding.
        self.assertEqual(
            (6, 6, 99, 120),
            normalize.normalised_box([(7, 8, 97, 119)], (120, 126)),
        )

    def test_rounding_never_leaves_the_canvas(self):
        self.assertEqual(
            (0, 0, 120, 126),
            normalize.normalised_box([(1, 1, 119, 125)], (120, 126)),
        )

    def test_the_compensation_is_an_exact_integer_number_of_units(self):
        # The whole reason for rounding outward: the blitter multiplies the origin
        # by the same unit again, so a compensation of 17/3 comes back as 17.000002
        # and lands the sprite on a sub-pixel position.
        for left in range(0, 60):
            box = normalize.normalised_box([(left, 0, 90, 90)], (90, 90))
            plan = normalize.Normalisation(
                key="probe", members=("probe",), unit=UNIT,
                size=(90, 90), box=box, origin_site=None,
            )
            self.assertEqual(
                plan.compensation[0],
                int(plan.compensation[0]),
                f"a content box starting at {left} gives a fractional compensation",
            )


class GroupTest(unittest.TestCase):
    """The union, which is what keeps the members of a lookup group registered."""

    FRAMES = {
        "person_a_walk0": (116, 65, 184, 248),
        "person_a_walk1": (116, 65, 184, 248),
        "person_a_walk2": (107, 65, 197, 248),  # the mid-stride frame, wider both ways
        "person_a_walk3": (116, 65, 184, 248),
    }

    def _plan(self):
        measurements = {
            name: measurement(name, (300, 300), box) for name, box in self.FRAMES.items()
        }
        scales = dict.fromkeys(self.FRAMES, "SCENE_UNITS")
        return normalize.plan(measurements, scales, set(self.FRAMES))

    def test_the_frames_of_a_walk_cycle_form_one_group(self):
        plans = self._plan()
        self.assertEqual(1, len(plans))
        self.assertEqual("person_walk", plans[0].key)
        self.assertEqual(tuple(sorted(self.FRAMES)), plans[0].members)

    def test_every_member_is_cropped_by_the_same_rectangle(self):
        plan = self._plan()[0]
        # The union covers the widest frame, so the narrower ones keep a margin.
        # That margin is what holds them in place relative to each other.
        self.assertEqual((105, 63, 198, 249), plan.box)
        self.assertEqual((93, 186), plan.new_size)

    def test_a_per_frame_crop_would_move_the_frames_against_each_other(self):
        # Not the behaviour under test -- the behaviour being ruled out. Cropping
        # each frame to its own box shifts walk2's own origin 3 units from the
        # others', and one shared origin literal cannot absorb two different shifts.
        own = {
            name: normalize.normalised_box([box], (300, 300))
            for name, box in self.FRAMES.items()
        }
        shifts = {box[0] // UNIT for box in own.values()}
        self.assertEqual(
            {35, 38}, shifts,
            "the frames were expected to disagree; if they no longer do, this test "
            "has stopped exercising the case the group rule exists for",
        )

    def test_a_group_whose_members_fill_the_canvas_is_not_cropped(self):
        # The window occupants: four busts on one canvas, chosen from a lookup table
        # and blitted through one origin. Individually each leaves margin; between
        # them they reach every edge, so the union has nothing to remove and
        # cropping them to their own boxes would move each occupant relative to the
        # others.
        #
        # The moon phases would say the same thing more neatly, and are not usable here: the
        # canvas-anchored sky set is in `EXCLUSIONS`, so `plan` skips them and the case
        # would pass for the wrong reason.
        heads = {
            "person_man_summer_head_window": (0, 0, 180, 120),
            "person_woman_summer_head_window": (21, 0, 180, 162),
            "person_boy_summer_head_window": (0, 42, 159, 162),
            "person_girl_summer_head_window": (30, 0, 180, 162),
        }
        measurements = {n: measurement(n, (180, 162), b) for n, b in heads.items()}
        plans = normalize.plan(
            measurements, dict.fromkeys(heads, "SCENE_UNITS"), set(heads)
        )
        self.assertEqual(1, len(plans))
        self.assertTrue(plans[0].is_noop)
        self.assertEqual([], normalize.pending(plans))

    def test_members_of_a_group_must_share_a_canvas(self):
        measurements = {
            "person_a_walk0": measurement("person_a_walk0", (300, 300), (10, 10, 20, 20)),
            "person_a_walk1": measurement("person_a_walk1", (300, 288), (10, 10, 20, 20)),
        }
        with self.assertRaises(ValueError):
            normalize.plan(
                measurements,
                dict.fromkeys(measurements, "SCENE_UNITS"),
                set(measurements),
            )


class GuardColumnTest(unittest.TestCase):
    """A trimmed side keeps a transparent pixel, because the filter reads it.

    `normalised_box`'s own docstring carries the reasoning and the measurement. These
    are the four cases it turns on, plus the one it must leave alone.
    """

    def box_for(self, size, ink):
        return normalize.normalised_box([ink], size)

    def test_ink_starting_on_a_grid_line_keeps_a_column(self):
        # Without the rule this is (27, 0, 207, 180) and the mast's left edge lands on
        # the canvas edge. `sailboat_sail`, exactly.
        self.assertEqual((24, 0, 207, 180), self.box_for((210, 180), (27, 0, 206, 180)))

    def test_ink_starting_on_a_grid_line_keeps_a_row(self):
        # `dolphin_body`: the top margin is 6, a whole number of grid cells.
        self.assertEqual((3, 3, 345, 174), self.box_for((345, 174), (4, 6, 345, 174)))

    def test_a_side_that_already_has_a_margin_is_not_widened(self):
        # 8 is not a multiple of 3, so rounding down already leaves two columns.
        self.assertEqual((6, 0, 252, 51), self.box_for((252, 51), (8, 0, 252, 51)))

    def test_ink_that_reaches_the_canvas_edge_is_left_alone(self):
        """The crop is not what removed that margin, and there is none to preserve.

        Each of these sides already clamps: the ink touches the canvas edge in the drawing itself.
        Widening the canvas to invent a margin would be a change to the artwork's
        rendered edge in the opposite direction, which is the thing the rule exists to
        avoid.
        """
        self.assertEqual((3, 0, 345, 174), self.box_for((345, 174), (4, 0, 345, 174)))

    def test_a_trailing_edge_on_the_grid_keeps_a_column_too(self):
        self.assertEqual((0, 0, 93, 120), self.box_for((120, 120), (0, 0, 90, 120)))

    def test_the_rule_never_removes_artwork(self):
        """Whatever it does, the box still contains every ink pixel."""
        for size, ink in (
            ((345, 174), (4, 6, 345, 174)),
            ((210, 180), (27, 0, 206, 180)),
            ((252, 51), (8, 0, 252, 51)),
            ((120, 120), (0, 0, 90, 120)),
            ((120, 120), (12, 12, 90, 90)),
        ):
            box = self.box_for(size, ink)
            self.assertLessEqual(box[0], ink[0], f"{size} {ink}: left edge cuts ink")
            self.assertLessEqual(box[1], ink[1], f"{size} {ink}: top edge cuts ink")
            self.assertGreaterEqual(box[2], ink[2], f"{size} {ink}: right edge cuts ink")
            self.assertGreaterEqual(box[3], ink[3], f"{size} {ink}: bottom edge cuts ink")
            self.assertEqual(0, (box[2] - box[0]) % UNIT, "width left the grid")
            self.assertEqual(0, (box[3] - box[1]) % UNIT, "height left the grid")


class ScopeTest(unittest.TestCase):
    """What the planner refuses to touch, and why it refuses."""

    def test_an_excluded_sprite_is_never_planned(self):
        name = "palmtree_fronds"
        self.assertIn(name, normalize.excluded_names())
        measurements = {name: measurement(name, (102, 176), (0, 70, 102, 176))}
        plans = normalize.plan(measurements, {name: "SCENE_UNITS"}, {name})
        self.assertEqual([], plans)

    def test_every_exclusion_states_a_reason(self):
        for exclusion in normalize.EXCLUSIONS:
            self.assertTrue(exclusion.reason.strip(), f"{exclusion.name} has no reason")

    def test_a_sprite_no_call_site_references_is_left_alone(self):
        # There is no origin to compensate, so cropping it would be a change with
        # nothing keeping it correct.
        name = "house_window"
        measurements = {name: measurement(name, (180, 36), (14, 0, 167, 36))}
        self.assertEqual([], normalize.plan(measurements, {name: "SCENE_UNITS"}, set()))

    def test_the_unit_follows_the_scale_convention(self):
        self.assertEqual(UNIT, normalize.unit_for("SCENE_UNITS"))
        self.assertEqual(1, normalize.unit_for("CANVAS_PIXELS"))


class TrailingCropTest(unittest.TestCase):
    """The crop that costs nothing, and the three ways it could stop being free.

    The whole claim of `normalize.trailing` is that pixel (0,0) does not move, so
    no origin, anchor or content box needs to move with it. Each test below breaks
    one leg of that: a box that no longer starts at zero, a canvas that leaves the
    grid, and a sprite whose anchor is its canvas rather than its drawing.
    """

    def plan_for(self, size, box, scale="SCENE_UNITS", rule="PART_LOCAL"):
        plans = normalize.plan(
            {"s": measurement("s", size, box)}, {"s": scale}, {"s"}
        )
        return normalize.trailing_plan(plans, {"s": rule})

    def test_the_crop_never_moves_the_bitmaps_own_origin(self):
        (item,) = self.plan_for((120, 120), (12, 12, 90, 90))
        self.assertEqual(0, item.box[0])
        self.assertEqual(0, item.box[1])
        self.assertEqual((0.0, 0.0), item.compensation)

    def test_the_retained_canvas_stays_on_the_grid(self):
        """Rounded outward, so a content edge one pixel past the grid keeps a row."""
        (item,) = self.plan_for((120, 120), (0, 0, 91, 91))
        self.assertEqual((93, 93), item.new_size)

    def test_the_grid_applies_to_raw_pixel_sprites_too(self):
        """`SpriteGeometryTest` makes no exception for `CANVAS_PIXELS`."""
        (item,) = self.plan_for((90, 42), (0, 0, 88, 26), scale="CANVAS_PIXELS")
        self.assertEqual((90, 27), item.new_size)

    def test_a_canvas_anchored_sprite_is_left_alone(self):
        """`SPRITE_CENTRE` moves when the canvas does, even if no drawn pixel does."""
        self.assertEqual([], self.plan_for((120, 120), (12, 12, 90, 90), rule="SPRITE_CENTRE"))

    def test_a_sprite_with_no_trailing_padding_is_not_a_target(self):
        self.assertEqual([], self.plan_for((120, 120), (12, 12, 120, 120)))


#: How many normalisation targets still carry padding a compensated crop would remove: zero.
#: What is left uncropped is `EXCLUSIONS`, each entry with its reason: among them the
#: canvas-anchored sky sprites, whose origin constants would have to be split per sprite, the
#: palm crowns, `tree_dead_branches`, which shares the leafy crown's origin, and the drawings
#: whose generator owns the canvas.
KNOWN_PENDING_CROP_COUNT = 0


class ShippedSetTest(unittest.TestCase):
    """The invariant on what actually ships, not on a fixture."""

    def setUp(self):
        self.specs = registry.load(REGISTRY_PATH)
        self.measurements = shipped_measurements()
        self.referenced = normalize.referenced_names(KOTLIN_SOURCES)

    def test_nothing_in_scope_still_carries_removable_padding(self):
        plans = normalize.plan(
            self.measurements,
            {s.name: s.scale for s in self.specs},
            self.referenced,
        )
        pending = normalize.pending(plans)
        # **None** outside `EXCLUSIONS`, which lists what is left uncropped on purpose, each
        # with its reason; so this reads as a guard: a new sprite that ships with padding, or a
        # crop that is undone, fails here.
        #
        # Cropping is not a standalone change: every crop shifts the sprite's content
        # inside its own box, so each one needs its blit origin compensated in the
        # same commit, and a mistake there is a visibly misplaced sprite -- a task with a
        # device look attached, not something to slip into a tooling fix.
        #
        # Pinned as a count rather than waved through: a new padded sprite, or an
        # exclusion taken off a sprite that carries padding, both show up here.
        self.assertEqual(
            KNOWN_PENDING_CROP_COUNT,
            len(pending),
            "the set of croppable targets changed; if that was intended, update "
            "KNOWN_PENDING_CROP_COUNT and compensate every origin you cropped",
        )

    def test_every_exclusion_names_a_sprite_that_ships(self):
        # An exclusion is a reason not to crop one sprite, and it is never re-read: nothing
        # fails when the sprite it names stops shipping, unless this test reads every exclusion
        # against the shipped set.
        stale = sorted(normalize.excluded_names() - set(self.measurements))
        self.assertEqual(
            [], stale,
            "these exclusions name sprites that no longer ship; remove them, and any "
            "reason that points at them",
        )

    def test_the_registry_still_describes_the_shipped_pixels(self):
        # The crop and the declaration are one change: this is the assertion that
        # fails if a PNG is normalised and the manifest is not.
        for spec in self.specs:
            measured = self.measurements[spec.name]
            self.assertEqual(
                (spec.width, spec.height), (measured.width, measured.height),
                f"{spec.name}: registry and PNG disagree on the canvas",
            )
            self.assertEqual(
                spec.content_box, measured.content_bbox,
                f"{spec.name}: registry and PNG disagree on the content box",
            )


class CropGuardTest(unittest.TestCase):
    """`normalize --apply` stops before writing anything when its crop would cut drawn pixels."""

    BOX = (6, 6, 24, 24)

    def crop(self, folder: Path, ink_at: tuple[int, int] | None) -> None:
        """Crops a 30 x 30 sprite with a block of ink inside `BOX` -- and, at [ink_at], one faint pixel
        outside it -- through `cli._crop_targets`, with every path it writes to pointed into [folder]."""
        pixels = np.zeros((30, 30, 4), dtype=np.uint8)
        pixels[8:20, 8:20] = (200, 100, 50, 255)
        if ink_at is not None:
            pixels[ink_at] = (200, 100, 50, 7)
        Image.fromarray(pixels).save(folder / "guarded.png")
        target = normalize.Normalisation(
            key="guarded", members=("guarded",), unit=UNIT, size=(30, 30), box=self.BOX, origin_site=None
        )
        with mock.patch.object(cli, "RUNTIME_DIR", folder), \
                mock.patch.object(cli, "SVG_DIR", folder / "svg"), \
                mock.patch.object(cli, "REGISTRY_PATH", folder / "sprites.json"), \
                mock.patch.object(cli, "_rewritten_registry_geometry", lambda *_: ""):
            cli._crop_targets([target], [])

    def test_ink_outside_the_box_on_any_side_stops_the_crop(self):
        # One pixel with alpha 7 beyond each side of the box in turn, the corner too: every one
        # is cut by the crop, so every one stops it, and the sprite on disk is left as it was.
        for side, at in (("left", (10, 2)), ("top", (2, 10)), ("right", (10, 27)),
                         ("bottom", (27, 10)), ("top-left corner", (1, 1))):
            with self.subTest(side=side), tempfile.TemporaryDirectory() as tmp:
                folder = Path(tmp)
                with self.assertRaises(SystemExit) as stopped:
                    self.crop(folder, at)
                self.assertIn("alpha 7", str(stopped.exception))
                self.assertEqual((30, 30), _size(folder / "guarded.png"))

    def test_a_crop_of_padding_alone_goes_through(self):
        # The guard's other half: with nothing outside the box the crop is written.
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            self.crop(folder, None)
            self.assertEqual((18, 18), _size(folder / "guarded.png"))


def _size(path: Path) -> tuple[int, int]:
    with Image.open(path) as image:
        return image.size


if __name__ == "__main__":
    unittest.main()
