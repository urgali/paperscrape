"""The variant declaration, and what it is allowed to say about the shipped bytes.

Phase 3.6. The property under test is the one every other check in this tooling
is blind to: two sprites that exist *in order to differ* satisfy every per-sprite
rule -- size, content box, anchor, scale, tint -- while being the same file, and
therefore while the feature they implement does nothing at all. That is not
hypothetical. v73 shipped seasonal outfits for window occupants and car drivers
with the summer and winter head PNGs byte-identical, and nothing failed for two
releases.

So the cases here are about the two directions a declaration can go wrong, plus
the one thing Phase 3.4 must not let back in.
"""

from __future__ import annotations

import json
import re
import sys
import tempfile
import unittest
from pathlib import Path

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))

from paperscrape_assets import registry  # noqa: E402

REGISTRY_PATH = TOOL_ROOT / "sources/sprites.json"
PEOPLE_TABLE = TOOL_ROOT.parent.parent / "app/src/main/kotlin/com/paperscrape/livewallpaper/engine/PeopleLayerTable.kt"


def group(**overrides) -> dict:
    """A minimal well-formed variant group, before the case under test edits it."""
    base = {
        "id": "test_group",
        "axis": "season",
        "members": ["sprite_summer", "sprite_winter"],
        "state": "DISTINCT",
        "reason": "test fixture",
    }
    base.update(overrides)
    return base


def load_groups(groups: list[dict], sprite_names: set[str] | None = None):
    names = {"sprite_summer", "sprite_winter", "sprite_autumn"} if sprite_names is None else sprite_names
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory) / "sprites.json"
        path.write_text(
            json.dumps({"schemaVersion": registry.SCHEMA_VERSION, "variants": groups, "sprites": []}),
            encoding="utf-8",
        )
        return registry.load_variants(path, names)


class VariantDocumentTest(unittest.TestCase):
    """What the document itself has to say before its claims are worth checking."""

    def test_a_well_formed_group_loads(self):
        groups = load_groups([group()])
        self.assertEqual(len(groups), 1)
        self.assertEqual(groups[0].members, ("sprite_summer", "sprite_winter"))
        self.assertTrue(groups[0].must_differ)

    def test_an_unknown_axis_is_rejected(self):
        with self.assertRaises(registry.RegistryError):
            load_groups([group(axis="weather")])

    def test_an_unknown_state_is_rejected(self):
        with self.assertRaises(registry.RegistryError):
            load_groups([group(state="PROBABLY_FINE")])

    def test_a_group_needs_a_reason_even_when_it_is_distinct(self):
        """A `DISTINCT` claim is still a claim about the artwork.

        Whoever later decides a change has broken the distinction needs to know
        what the distinction was meant to be, so the reason is required in both
        states rather than only for the gap.
        """
        with self.assertRaises(registry.RegistryError):
            load_groups([group(reason="")])

    def test_a_group_of_one_is_rejected(self):
        with self.assertRaises(registry.RegistryError):
            load_groups([group(members=["sprite_summer"])])

    def test_a_member_with_no_registry_entry_is_rejected(self):
        with self.assertRaises(registry.RegistryError):
            load_groups([group(members=["sprite_summer", "sprite_nonexistent"])])

    def test_a_sprite_may_not_belong_to_two_groups(self):
        """Otherwise two declarations could contradict each other about one file."""
        with self.assertRaises(registry.RegistryError):
            load_groups(
                [
                    group(id="a", members=["sprite_summer", "sprite_winter"]),
                    group(id="b", members=["sprite_summer", "sprite_autumn"]),
                ]
            )

    def test_duplicate_group_ids_are_rejected(self):
        with self.assertRaises(registry.RegistryError):
            load_groups([group(), group(members=["sprite_autumn", "sprite_winter"])])


class VariantAgainstBytesTest(unittest.TestCase):
    """The declaration held to the files, in both directions."""

    def check(self, groups, digests):
        return registry.validate_variants(load_groups(groups), digests)

    def test_a_distinct_group_whose_members_differ_passes(self):
        self.assertEqual(
            self.check([group()], {"sprite_summer": "a", "sprite_winter": "b"}), []
        )

    def test_a_distinct_group_whose_members_are_identical_fails(self):
        """The v73 defect, stated as a check."""
        problems = self.check([group()], {"sprite_summer": "a", "sprite_winter": "a"})
        self.assertEqual(len(problems), 1)
        self.assertIn("declared DISTINCT", problems[0])

    def test_a_distinct_group_with_two_of_three_members_identical_names_the_two(self):
        problems = self.check(
            [group(members=["sprite_summer", "sprite_autumn", "sprite_winter"])],
            {"sprite_summer": "a", "sprite_autumn": "b", "sprite_winter": "a"},
        )
        self.assertEqual(len(problems), 1)
        self.assertIn("sprite_summer, sprite_winter are", problems[0])

    def test_a_declared_gap_that_is_still_a_gap_passes(self):
        self.assertEqual(
            self.check(
                [group(state="IDENTICAL_GAP")], {"sprite_summer": "a", "sprite_winter": "a"}
            ),
            [],
        )

    def test_a_declared_gap_whose_artwork_has_arrived_fails(self):
        """The direction that makes the gap self-closing.

        Drawing the missing sprite should produce a failure that says the
        declaration is now stale -- otherwise the gap is closed in the artwork and
        stays open in the registry, and the next reader is told a lie by a file
        that passes its own checks.
        """
        problems = self.check(
            [group(state="IDENTICAL_GAP")], {"sprite_summer": "a", "sprite_winter": "b"}
        )
        self.assertEqual(len(problems), 1)
        self.assertIn("move the group to DISTINCT", problems[0])

    def test_an_undeclared_byte_identical_pair_fails(self):
        """What Phase 3.4 removed, and what must not come back.

        A duplicate outside a variant group is one drawing reached through two
        names: two decodes, two atlas entries, and two files that can be edited
        apart in one place only.
        """
        problems = self.check([group()], {"sprite_summer": "a", "sprite_winter": "b", "other": "a"})
        self.assertEqual(len(problems), 1)
        self.assertIn("no variant group declares them", problems[0])

    def test_a_member_with_no_shipped_png_is_not_double_reported(self):
        """`validate_against_runtime` already reports it as a missing PNG."""
        self.assertEqual(self.check([group()], {"sprite_summer": "a"}), [])


#: Every row of `PeopleLayerTable`: the drawables of one person in one pose.
PEOPLE_ROWS = [
    re.findall(r"R\.drawable\.(\w+)", row)
    for row in re.findall(r"intArrayOf\(([^)]*)\)", PEOPLE_TABLE.read_text(encoding="utf-8"))
]

#: Why a seasonal sprite may have no partner in the other season.
#:
#: The rule this file is built on -- *a sprite whose name carries a season is a variant by
#: construction* -- assumes both seasons ship. Four things can make that untrue, and
#: every one of them is a statement about the drawing rather than an omission:
#:
#:  - `head_window`: the winter window busts ship but are not split into layers. Indoors the season
#:    index is always 0 -- the hat belongs to the street, not to the room behind the pane -- so no
#:    draw path selects one;
#:  - `_mh` on the boy: in winter what he has on his head is his own coat's hood, drawn in the
#:    coat's paint, so it belongs to the shirt region and he has no head region at all;
#:  - `_mb` on the woman and the girl: in summer they have no lower garment -- their legs are
#:    painted in their own skin -- so the trouser region is empty and the skin region covers it;
#:  - a layer that is **byte for byte** a layer another shape already ships is written once and
#:    shared, which is what `SpriteVariantTest` requires of any two identical sprites. The carrying
#:    pose is the walking pose with one arm redrawn, so it shares the walker's head and trouser
#:    masks.
#:
#: Stated as reasons and checked as a rule below, rather than kept as a list of names: a list would
#: go stale the first time a region appears or disappears, which is exactly the class of change this
#: file exists to catch.
def unpaired_reason(name: str) -> str | None:
    """Why [name] has no partner in the other season, or `None` if it should have one."""
    if "head_window" in name:
        return "a winter window bust is not split into layers: no draw path selects one"
    if name.endswith("_mh") and "_boy_" in name:
        return "the winter boy's hood is his coat, so he has no head region"
    if name.endswith("_mb") and ("_woman_" in name or "_girl_" in name):
        return "a summer dress has no trousers; those legs are the skin region"
    other = (name.replace("_summer_", "_winter_") if "_summer_" in name
             else name.replace("_winter_", "_summer_"))
    # The remaining case: the partner's bytes are another shape's, so it was not written twice, and the partner's row of
    # `PeopleLayerTable` names that shape's layer.
    shape, layer = other.rsplit("_", 1)
    rows = [row for row in PEOPLE_ROWS if f"{shape}_fx" in row]
    if rows and all(other not in row and any(n.endswith(f"_{layer}") for n in row) for row in rows):
        return "the partner layer is byte-identical to another shape's and is shared with it"
    return None


class ShippedVariantsTest(unittest.TestCase):
    """The declaration as it actually ships."""

    def setUp(self):
        self.specs = registry.load(REGISTRY_PATH)
        self.groups = registry.load_variants(REGISTRY_PATH, {s.name for s in self.specs})

    def test_every_unpaired_seasonal_sprite_has_a_reason_and_really_is_unpaired(self):
        """Coverage stated as a rule, not as a count, and the exception is checked, not trusted.

        A sprite whose name carries a season is a variant by construction: it belongs to a variant group, or the missing
        partner has a reason. Two ways round: a sprite excused from the rule above must have **no** partner shipping in
        the other season -- otherwise the excuse is hiding a pair somebody forgot to declare -- and
        the absence must fall into one of the four documented classes. If a winter window bust is
        ever drawn again, or the boy ever takes his hood off, this fails and the reason has to go.
        """
        names = {s.name for s in self.specs}
        claimed = {member for g in self.groups for member in g.members}
        for name in sorted(n for n in names if "_summer_" in n or "_winter_" in n):
            if name in claimed:
                continue
            reason = unpaired_reason(name)
            self.assertIsNotNone(reason, f"{name} is neither paired nor explained")
            other = (name.replace("_summer_", "_winter_") if "_summer_" in name
                     else name.replace("_winter_", "_summer_"))
            self.assertNotIn(
                other, names,
                f"{name} is excused as '{reason}' but {other} ships, so the pair is undeclared",
            )

    def test_no_variant_group_is_still_an_open_gap(self):
        """Every seasonal pair is really drawn, so nothing may be declared identical.

        An open gap is a seasonal pair whose two entries point at the same artwork
        because the other season was never drawn. The asset library draws both
        seasons of every person's head, so the list of open gaps stays empty.
        """
        # Keyed on the state rather than on ``not must_differ``: there is a third state,
        # ``IDENTICAL_BY_CONSTRUCTION``, and such a group is also "not must_differ" while being
        # the opposite of an open gap -- an identity that is correct and permanent. Reading it as
        # a gap would turn arithmetic into a bug.
        self.assertEqual([], sorted(g.id for g in self.groups if g.state == "IDENTICAL_GAP"))

class ByConstructionIdentityTest(unittest.TestCase):
    """No identity by construction is declared, and no per-skin-tone copy ships.

    A character tinted to a shipped PaperScrape colour in a copy of its own would be pixel-identical
    to that copy by definition, an identity only the pixel-based duplicate check sees. There is no
    such copy: a person is drawn as fixed art plus one weight mask per colourable region and the tone
    arrives at the blit.

    An identity that comes back is either a real duplicate or a declaration nobody pruned, and both
    are worth failing on. `tools/assets/sources/sprites.json` is generated for the people by
    `tools/update_people_registry.py`, so a stale declaration is a script defect and this is what
    would report it.
    """

    def setUp(self):
        specs = registry.load(REGISTRY_PATH)
        self.groups = registry.load_variants(REGISTRY_PATH, {s.name for s in specs})

    def test_no_identity_survives_the_tone_variants_that_produced_them(self):
        declared = [g for g in self.groups if g.state == "IDENTICAL_BY_CONSTRUCTION"]
        self.assertEqual(
            [], sorted(g.id for g in declared),
            "an identity is declared but the tone copies it pairs are gone. Either a tone variant "
            "has been reintroduced -- in which case it needs a reason, not a declaration -- or the "
            "registry carries a group nobody pruned",
        )

    def test_no_sprite_is_a_tone_copy_any_more(self):
        """The other half of the same statement, read off the shipped set rather than the table."""
        specs = registry.load(REGISTRY_PATH)
        tones = sorted(s.name for s in specs if "_skin" in s.name)
        self.assertEqual(
            [], tones,
            "a per-skin-tone copy is shipping again. v4.30 replaced them with weight masks "
            "resolved at the blit; adding one back is a decision about the whole people system",
        )


if __name__ == "__main__":
    unittest.main()
