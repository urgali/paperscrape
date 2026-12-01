"""The cars and the bus (`vehicles/build_cars.py`, decisions 121 to 123): every file it writes is what it draws, the
bodies keep the family's plans, the seated people are at 90 %, the bus is 61 units tall, every pane is cut inside its
body and the snow sits on its roof."""
from __future__ import annotations

import io
import sys
import unittest
from pathlib import Path

import numpy as np
from PIL import Image

TOOL_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOL_ROOT))
sys.path.insert(0, str(TOOL_ROOT / "vehicles"))

import build_cars as cars  # noqa: E402
from paperscrape_assets.raster import same_output  # noqa: E402


class CarsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.out, cls.rows = cars.build()

    def test_every_file_is_the_generator_output(self):
        stale = [str(p) for p, data in self.out.items() if not same_output(p, data)]
        self.assertEqual([], stale, "run vehicles/build_cars.py --res --registry")

    def test_the_family_keeps_its_plans_and_the_bus_is_61_tall(self):
        lengths = {g["name"]: g["x1"] - g["x0"] for g, _ in self.rows}
        self.assertEqual({"compact": 92, "saloon": 108, "estate": 124, "bus": 210}, lengths)
        tall = {g["name"]: cars.GROUND - g["roof"] for g, _ in self.rows}
        for name in ("compact", "saloon", "estate"):
            self.assertAlmostEqual(46.6, tall[name], places=2)
        self.assertEqual(61.0, tall["bus"])

    def test_the_people_sit_at_ninety_percent(self):
        self.assertEqual(0.9, cars.SEATED_SHARE)
        for g, _ in self.rows:
            self.assertAlmostEqual(cars.SILL + cars.SILL_DROP, g["sill"])
            self.assertAlmostEqual(g["sill"] - 4.0 * cars.SEATED_SHARE, g["belt"])

    def test_every_pane_is_cut_inside_its_body(self):
        for g, origins in self.rows:
            x, y, w, h = origins["body"]
            for pane in g["panes"]:
                for px, py in pane:
                    self.assertTrue(x < px < x + w and y < py < y + h, (g["name"], px, py))

    def test_the_snow_sits_on_the_roof(self):
        for g, origins in self.rows:
            x, y, w, h = origins["snow"]
            self.assertLessEqual(y, g["roof"])
            self.assertGreaterEqual(y + h, g["roof"])

    def test_the_bodies_are_masks_of_greys(self):
        for g, _ in self.rows:
            name = "bus_body" if g["name"] == "bus" else f"car_body_{g['name']}"
            a = np.array(Image.open(io.BytesIO(self.out[cars.RES / f"{name}.png"])).convert("RGBA")).astype(int)
            opaque = a[a[:, :, 3] == 255][:, :3]
            self.assertTrue((np.abs(opaque[:, 0] - opaque[:, 1]) <= 1).all() and (np.abs(opaque[:, 1] - opaque[:, 2]) <= 1).all(), name)


if __name__ == "__main__":
    unittest.main()
