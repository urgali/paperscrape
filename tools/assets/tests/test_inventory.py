"""The inventory's two colour counts, which `reports/runtime-inventory.json` records for every sprite.

`inventory.measure_image` counts the colours of the opaque pixels (red, green and blue alone), which
`reports/runtime-inventory.md` prints too, and the distinct pixels (all four channels). No other test reads the
counts, so these cases hold them on images whose colours are known: two colours that differ only where one channel's
bits meet the next's, a colour that is opaque in one pixel and half transparent in another, transparent pixels of two
colours, an image with no opaque pixel at all and one that is opaque everywhere.

Run from `tools/assets/`: python3 -m unittest discover -s tests
"""
from __future__ import annotations

import sys
import unittest
from pathlib import Path

import numpy as np
from PIL import Image

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))

from paperscrape_assets import inventory  # noqa: E402


def measured(pixels: np.ndarray) -> inventory.SpriteMeasurement:
    return inventory.measure_image("colours", Image.fromarray(pixels), file_bytes=0, sha256="")


class ColourCountTest(unittest.TestCase):

    def test_every_channel_tells_two_colours_apart(self):
        a = np.zeros((4, 6, 4), dtype=np.uint8)
        a[0, 0] = (1, 0, 0, 255)       # red's lowest bit ...
        a[0, 1] = (0, 128, 0, 255)     # ... and green's highest: one integer if red stood a bit lower
        a[0, 2] = (200, 100, 50, 255)
        a[1, 0] = (1, 0, 0, 128)       # the first colour again, half transparent
        a[2, 0] = (5, 5, 5, 0)         # a transparent pixel of another colour than the background's
        m = measured(a)
        # The opaque colours: (1, 0, 0), (0, 128, 0), (200, 100, 50).
        self.assertEqual(3, m.opaque_rgb_count)
        # Every pixel by its four channels: the three opaque ones, the half-transparent one and the two transparent ones.
        self.assertEqual(6, m.distinct_colour_count)
        self.assertFalse(m.fully_opaque)

    def test_an_image_with_no_opaque_pixel_counts_no_opaque_colour(self):
        a = np.zeros((3, 3, 4), dtype=np.uint8)
        a[1, 1] = (10, 20, 30, 254)
        m = measured(a)
        self.assertEqual(0, m.opaque_rgb_count)
        self.assertEqual(2, m.distinct_colour_count)

    def test_a_fully_opaque_image_is_named_so(self):
        a = np.full((3, 3, 4), 255, dtype=np.uint8)
        m = measured(a)
        self.assertTrue(m.fully_opaque)
        self.assertEqual(1, m.opaque_rgb_count)
        self.assertEqual(1, m.distinct_colour_count)


if __name__ == "__main__":
    unittest.main()
