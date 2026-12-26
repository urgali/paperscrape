"""The check that says when a committed report has stopped describing the shipped artwork.

A committed report can go stale without any test noticing, and the reason this is worth a file
of its own is the shape of the failure rather than its size.

A redraw that does not re-run `inventory` or `compare` leaves `reports/runtime-inventory.json`
and `reports/fidelity.json` describing the drawing it replaced: `palmtree_fronds` as a 120x120
canvas with a 120x111 content box, say, while the shipped drawing is 168x144 with content
157x119. **No verdict changes and no number looks wrong**, because a report that is internally
consistent about the wrong sprite is internally consistent: only measuring the PNG finds it, not
reading the file. A rule in a checklist is not a check.

So `validate` compares whatever of each report is a claim about a PNG -- the inventory's
per-file SHA-256 and fidelity's recorded reference size and content box -- against the file that
ships, and names the sprites. The cases below are about that contract: it must be silent on a
report that matches, and it must name the sprite and both geometries on a report that does not.

`comparison-sheet.png` is deliberately not compared: the rasteriser probe already guards the
toolchain that draws it.

**The third report** is `buildings/budget.json`, which writes itself into `buildings/`, not into
`reports/`. Its `shipped_perimeter` block is a claim about the same drawable set the other two
describe, so it is checked the same way -- and `buildings/budget.md`, which quotes those three
numbers back in a sentence, is checked against the JSON beside it, because two committed files
written by one statement can only come apart when somebody edits one of them.

Run from `tools/assets/`, with the asset venv active (`tools/assets/README.md`):

    python -m unittest discover -s tests
"""

from __future__ import annotations

import json
import re
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))
sys.path.insert(0, str(TOOL_ROOT / "tests"))

from _shipped import shipped_measurements  # noqa: E402
from paperscrape_assets import report  # noqa: E402

REPORTS_DIR = TOOL_ROOT / "reports"
BUILDINGS_DIR = TOOL_ROOT / "buildings"


class StaleReportTest(unittest.TestCase):

    @classmethod
    def setUpClass(cls) -> None:
        cls.measurements = shipped_measurements()

    def test_the_committed_reports_describe_the_shipped_artwork(self):
        """The state the tree must be delivered in."""
        self.assertEqual([], report.stale_reports(REPORTS_DIR, self.measurements))

    def _with_patched_reports(self, patch) -> list[str]:
        with tempfile.TemporaryDirectory() as tmp:
            scratch = Path(tmp)
            for name in ("runtime-inventory.json", "fidelity.json"):
                shutil.copy(REPORTS_DIR / name, scratch / name)
            patch(scratch)
            return report.stale_reports(scratch, self.measurements)

    def test_an_inventory_entry_left_behind_by_a_redraw_is_named(self):
        """A palm redrawn without a new `inventory`: the recorded geometry is the drawing the redraw replaced."""
        def patch(scratch: Path) -> None:
            path = scratch / "runtime-inventory.json"
            data = json.loads(path.read_text())
            for entry in data["sprites"]:
                if entry["name"] == "palmtree_fronds":
                    entry.update(sha256="0" * 64, width=120, height=120,
                                 content_width=120, content_height=111)
            path.write_text(json.dumps(data))

        problems = self._with_patched_reports(patch)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("palmtree_fronds", problems[0])
        # Both geometries, because "it is stale" is not actionable and "120x120 against 168x144" is.
        self.assertIn("120x120", problems[0])
        self.assertIn("168x144", problems[0])

    def test_a_fidelity_entry_left_behind_by_a_redraw_is_named(self):
        def patch(scratch: Path) -> None:
            path = scratch / "fidelity.json"
            data = json.loads(path.read_text())
            for result in data["results"]:
                if result["name"] == "palmtree_fronds":
                    result["reference_size"] = [120, 120]
            path.write_text(json.dumps(data))

        problems = self._with_patched_reports(patch)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("fidelity.json", problems[0])
        self.assertIn("palmtree_fronds", problems[0])

    def test_a_content_box_that_moved_without_the_canvas_is_caught_too(self):
        """A sprite cropped in place keeps its canvas and changes its box; the size check alone
        would miss it, which is why fidelity's bounding box is compared as well."""
        def patch(scratch: Path) -> None:
            path = scratch / "fidelity.json"
            data = json.loads(path.read_text())
            for result in data["results"]:
                if result["name"] == "tree_canopy_oak":
                    result["reference_bbox"] = [4, 4, 300, 190]
            path.write_text(json.dumps(data))

        problems = self._with_patched_reports(patch)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("tree_canopy_oak", problems[0])
        self.assertIn("content box", problems[0])

    def test_a_sprite_that_no_longer_ships_is_named_in_both_directions(self):
        def patch(scratch: Path) -> None:
            path = scratch / "runtime-inventory.json"
            data = json.loads(path.read_text())
            data["sprites"] = [e for e in data["sprites"] if e["name"] != "tree_trunk"]
            data["sprites"].append(dict(data["sprites"][0], name="a_sprite_that_was_deleted"))
            path.write_text(json.dumps(data))

        problems = self._with_patched_reports(patch)
        joined = "\n".join(problems)
        self.assertIn("a_sprite_that_was_deleted is recorded but no longer ships", joined)
        self.assertIn("tree_trunk ships but is not recorded", joined)

    def test_a_sprite_never_compared_with_its_source_is_named(self):
        """A new drawing whose `inventory` was run and whose `compare` was not."""
        def patch(scratch: Path) -> None:
            path = scratch / "fidelity.json"
            data = json.loads(path.read_text())
            data["results"] = [r for r in data["results"] if r["name"] != "tree_trunk"]
            path.write_text(json.dumps(data))

        self.assertEqual(["fidelity.json: tree_trunk ships but was not compared"], self._with_patched_reports(patch))

    def test_the_difference_of_two_sizes_is_all_red_and_of_two_equals_all_black(self):
        a = np.full((4, 6, 4), 255, np.uint8)
        colours = lambda image: {c for _, c in image.getcolors()}  # noqa: E731
        self.assertEqual({(255, 0, 0, 255)}, colours(report._difference_image(a, a[:3])))
        self.assertEqual({(0, 0, 0, 255)}, colours(report._difference_image(a, a)))

    def test_a_missing_report_is_not_a_stale_one(self):
        """A tree with no reports committed is a different question, and not this check's."""
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual([], report.stale_reports(Path(tmp), self.measurements))


class StaleBudgetTest(unittest.TestCase):
    """The third committed report, `buildings/budget.json`, and the markdown that quotes it."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.measurements = shipped_measurements()

    def _with_patched_budget(self, patch) -> list[str]:
        with tempfile.TemporaryDirectory() as tmp:
            scratch = Path(tmp)
            for name in ("budget.json", "budget.md"):
                shutil.copy(BUILDINGS_DIR / name, scratch / name)
            patch(scratch)
            return report.stale_reports(REPORTS_DIR, self.measurements, scratch)

    def test_the_committed_budget_describes_the_shipped_artwork(self):
        self.assertEqual([], self._with_patched_budget(lambda scratch: None))

    def test_a_perimeter_left_behind_by_a_redraw_is_named_with_both_numbers(self):
        """A building redrawn larger moves `decoded`, and this check is what says so."""
        def patch(scratch: Path) -> None:
            path = scratch / "budget.json"
            data = json.loads(path.read_text())
            data["shipped_perimeter"]["decoded"] = 3_000_000
            path.write_text(json.dumps(data))

        # Two problems, and deliberately: editing the JSON alone also puts it out of step with
        # the markdown beside it, and both facts are true and separately actionable.
        problems = self._with_patched_budget(patch)
        self.assertEqual(2, len(problems), problems)
        self.assertIn("buildings/budget.json: shipped_perimeter.decoded", problems[0])
        self.assertIn("3000000", problems[0])
        self.assertIn(str(report.budget_perimeter(self.measurements)["decoded"]), problems[0])
        self.assertIn("buildings/budget.md", problems[1])

    def test_a_png_added_to_the_perimeter_moves_the_file_count(self):
        def patch(scratch: Path) -> None:
            path = scratch / "budget.json"
            data = json.loads(path.read_text())
            data["shipped_perimeter"]["files"] = 45
            path.write_text(json.dumps(data))

        problems = self._with_patched_budget(patch)
        self.assertIn("shipped_perimeter.files", "\n".join(problems))

    def test_a_crop_that_leaves_the_canvas_alone_still_moves_the_uploaded_column(self):
        """`decoded` is the canvas and `uploaded_level0` is the ink box: a crop moves only one."""
        def patch(scratch: Path) -> None:
            path = scratch / "budget.json"
            data = json.loads(path.read_text())
            data["shipped_perimeter"]["uploaded_level0"] += 4
            path.write_text(json.dumps(data))

        problems = self._with_patched_budget(patch)
        self.assertEqual(2, len(problems), problems)
        self.assertIn("shipped_perimeter.uploaded_level0", problems[0])
        # `decoded` did not move, and is not reported: the two columns are independent claims.
        self.assertNotIn("shipped_perimeter.decoded", "\n".join(problems))

    def test_a_markdown_left_behind_when_the_json_was_refreshed_is_named(self):
        """The two files are written together; they come apart when one is edited by hand.

        The figure it corrupts is read out of the committed report rather than typed here: a
        literal in a fixture is a second copy of a number that has to be kept in step by hand, and
        it goes stale as soon as a building joins the perimeter -- which is the class of defect
        this whole module exists to catch.
        """
        def patch(scratch: Path) -> None:
            path = scratch / "budget.md"
            text = path.read_text()
            decoded = re.search(r"Shipped perimeter \(\d+ PNG[^)]*\): (\d+) B decoded", text)
            assert decoded is not None, "the perimeter line has to be there to be corrupted"
            path.write_text(text.replace(f"{decoded.group(1)} B decoded", "9999999 B decoded", 1))

        problems = self._with_patched_budget(patch)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("buildings/budget.md", problems[0])
        self.assertIn("9999999", problems[0])

    def test_a_markdown_whose_perimeter_line_is_gone_is_named_rather_than_passed(self):
        """A report that cannot be checked must not read as a report that checked out."""
        def patch(scratch: Path) -> None:
            path = scratch / "budget.md"
            path.write_text("# The neighbourhood's sprite bytes\n")

        problems = self._with_patched_budget(patch)
        self.assertEqual(1, len(problems), problems)
        self.assertIn("not there to be checked", problems[0])

    def test_no_budget_committed_is_not_a_stale_one(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual([], report.stale_reports(REPORTS_DIR, self.measurements, Path(tmp)))


if __name__ == "__main__":
    unittest.main()
