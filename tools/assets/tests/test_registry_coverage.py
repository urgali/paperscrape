"""Tests for the one contract the registry exists to keep: it describes the shipped set.

`sources/sprites.json` holds one entry per shipped PNG. That is not a convenience,
it is the format's job -- a registry listing only the sprites somebody remembered to
add reads as complete while omitting exactly the sprites nobody is looking after.

When it stops being true, the three tools that read the registry each report it
differently: `validate` lists the unregistered sprites, `normalize` stops on a
`KeyError` at the first one it plans, and the committed inventory report goes on
describing the set it measured. Three symptoms of one cause, and these tests name the
cause.

So the cases here are about the relation between the two sets rather than about
either one's size. A count would have to be edited by whoever broke it, which is the
opposite of a check: every assertion below states a rule that a new sprite either
satisfies or fails, whatever the totals happen to be.

Run from `tools/assets/`:

    python3 -m unittest discover -s tests -v
"""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))

from paperscrape_assets import registry  # noqa: E402

REPO_ROOT = TOOL_ROOT.parent.parent
RUNTIME_DIR = REPO_ROOT / "app/src/main/res/drawable-nodpi"
REGISTRY_PATH = TOOL_ROOT / "sources/sprites.json"


def shipped_names() -> set[str]:
    return {p.stem for p in RUNTIME_DIR.glob("*.png")}


class ShippedCoverageTest(unittest.TestCase):
    """The registry and the drawable directory describe the same set of sprites."""

    def setUp(self):
        self.specs = registry.load(REGISTRY_PATH)
        self.by_name = {s.name: s for s in self.specs}
        self.shipped = shipped_names()

    def test_every_shipped_png_has_a_registry_entry(self):
        # A sprite can reach `res/drawable-nodpi` from an art pass or from a generator,
        # and only the registry records which -- so an unregistered PNG is a sprite
        # nothing in the tooling can say anything about. This also covers the planner:
        # `normalize.plan` looks up a scale convention for every sprite it plans, with no
        # default, and only a registered sprite has one.
        self.assertEqual(sorted(self.shipped - set(self.by_name)), [])

    def test_every_registry_entry_has_a_shipped_png(self):
        # The other direction, the opposite mistake: a declaration kept alive after the
        # artwork it describes was deleted, so every measurement made against it is made
        # against nothing.
        self.assertEqual(sorted(set(self.by_name) - self.shipped), [])


if __name__ == "__main__":
    unittest.main()
