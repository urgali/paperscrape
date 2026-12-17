"""The crumpled paper's tile (`paper/build_paper_grain.py`, decision 2): the Kotlin source is the generator's output, the
tile's mean is exactly 128, it repeats without a seam, and no direction of its folds wins (a tile lit from
one side has 32 times more energy in its fullest direction than in its emptiest)."""
from __future__ import annotations

import base64
import re
import sys
import unittest
from pathlib import Path

import numpy as np

TOOL_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOL_ROOT / "paper"))

import build_paper_grain as grain  # noqa: E402


def direction_bands(b):
    """Share of the power in each 15° band of direction, waves from 2 across the tile to one every two points."""
    a = b.astype(np.float64) - b.mean()
    p = np.abs(np.fft.fft2(a)) ** 2
    f = np.fft.fftfreq(a.shape[0]) * a.shape[0]
    fy, fx = np.meshgrid(f, f, indexing="ij")
    r, ang = np.hypot(fx, fy), np.degrees(np.arctan2(fy, fx)) % 180
    m = (r >= 2) & (r <= a.shape[0] / 2)
    return np.array([p[m & (((ang - c + 7.5) % 180) < 15)].sum() for c in range(0, 180, 15)]), p, r, m


class PaperGrainTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.b = grain.tile_bytes()

    def test_the_kotlin_source_is_the_generator_output(self):
        self.assertTrue(grain.KOTLIN.exists())
        self.assertEqual(grain.kotlin_source(), grain.KOTLIN.read_text(), "run paper/build_paper_grain.py")

    def test_the_source_holds_the_tile_row_by_row(self):
        data = re.search(r'BASE64 = "([^"]+)"', grain.KOTLIN.read_text()).group(1)
        self.assertEqual(self.b.tobytes(), base64.b64decode(data))

    def test_the_mean_is_exactly_128_and_no_byte_saturates(self):
        self.assertEqual((grain.SIDE, grain.SIDE), self.b.shape)
        self.assertEqual(128 * grain.SIDE * grain.SIDE, int(self.b.astype(np.int64).sum()))
        self.assertGreater(int(self.b.min()), 0)
        self.assertLess(int(self.b.max()), 255)

    def test_it_repeats_without_a_seam(self):
        u = self.b.astype(float)
        neighbours = np.abs(np.diff(u, axis=1)).mean()
        self.assertLess(np.abs(u[:, -1] - u[:, 0]).mean(), 1.3 * neighbours)
        self.assertLess(np.abs(u[-1] - u[0]).mean(), 1.3 * np.abs(np.diff(u, axis=0)).mean())

    def test_no_direction_of_the_folds_wins(self):
        bands, _, _, _ = direction_bands(self.b)
        self.assertLess(bands.max() / bands.min(), 3.0)

    def test_it_has_the_fine_creases(self):
        _, p, r, m = direction_bands(self.b)
        wavelength_px = 2 * grain.SIDE / np.maximum(r, 1e-9)  # two pixels a point
        self.assertGreater(p[m & (wavelength_px < 8)].sum() / p[m].sum(), 0.25)


if __name__ == "__main__":
    unittest.main()
