"""The 2-px measures (``two_px.py``) on masks whose answer is known, so a measure grown lax cannot pass every drawing in
silence: the drawings' tests only see a measure that is too strict."""
from __future__ import annotations

import sys
import unittest
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from two_px import pieces, squares, thin_pieces  # noqa: E402


class TwoPxMeasureTest(unittest.TestCase):
    def test_a_staircase_one_pixel_wide_holds_no_square_two_pixels_across(self):
        # Each 2 x 2 window along it holds three of its four pixels.
        m = np.zeros((12, 13), dtype=bool)
        for i in range(12):
            m[i, i] = m[i, i + 1] = True
        self.assertFalse(squares(m, 2).any())
        self.assertTrue(squares(m, 1)[m].all())

    def test_a_band_two_pixels_wide_holds_two_and_not_three(self):
        m = np.zeros((8, 10), dtype=bool)
        m[3:5, 1:9] = True
        two = squares(m, 2)
        self.assertEqual([(3, x) for x in range(1, 8)], [tuple(p) for p in np.argwhere(two).tolist()])
        self.assertFalse(squares(m, 3).any())

    def test_pixels_that_touch_at_a_corner_only_are_two_pieces(self):
        m = np.zeros((4, 4), dtype=bool)
        m[1, 1] = m[2, 2] = True
        self.assertEqual([[(1, 1)], [(2, 2)]], pieces(m))
        m[1, 2] = True
        self.assertEqual([[(1, 1), (1, 2), (2, 2)]], pieces(m))

    def test_a_piece_is_followed_every_way_along_rows_and_columns(self):
        # From its first pixel row by row (top right) the piece is reached down, then left, then left again.
        m = np.zeros((4, 5), dtype=bool)
        m[1, 3] = m[2, 1] = m[2, 2] = m[2, 3] = True
        self.assertEqual([[(1, 3), (2, 3), (2, 2), (2, 1)]], pieces(m))
        m = np.zeros((4, 5), dtype=bool)
        m[1, 1] = m[2, 1] = m[2, 2] = m[2, 3] = m[1, 3] = True
        self.assertEqual(1, len(pieces(m)))

    def test_the_thin_pieces_are_the_bands_too_narrow_of_each_colour_and_no_corner(self):
        a = np.zeros((30, 40, 4), dtype=np.uint8)
        a[2:4, 1:21] = (255, 0, 0, 255)  # 2 px tall: too thin for 3
        a[8:11, 1:21] = (255, 0, 0, 255)  # 3 px: holds
        a[14:16, 1:6] = (0, 255, 0, 255)  # 10 px in all: a corner where papers meet
        a[20:22, 1:21] = (0, 0, 255, 128)  # not opaque
        image = Image.fromarray(a)
        self.assertEqual([("#FF0000", 40, (1, 20, 2, 3))], thin_pieces(image, 3))
        self.assertEqual([], thin_pieces(image, 2))
        # A turned colour is measured by a disc instead: 3 px hold no disc 5 px across.
        self.assertEqual(2, len(thin_pieces(image, 2, 5.0, frozenset({"#FF0000"}))))


if __name__ == "__main__":
    unittest.main()
