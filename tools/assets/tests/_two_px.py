"""The measures the 2-px tests of the generated drawings share: the pieces of a mask, and how wide a piece is.

A piece is a run of a mask's pixels joined along rows and columns; it holds a width where a square (or, for a paper the
renderer turns, a disc) that wide lies wholly inside the mask at one of its pixels. The pieces, the squares, the discs
and the drawing without antialiasing are the generators' own (`two_px.py`, one copy for both); what only the tests measure is here. Not a test module: discovery
collects `test*.py` only.
"""
from __future__ import annotations

import re
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from two_px import crisp_image, pieces, squares  # noqa: E402,F401  (re-exported for the tests)
from two_px import discs as erode_disc  # noqa: E402,F401  ([m] eroded by a disc [d] px across: where a disc that wide fits)


def erode(m, r):
    """[m] eroded [r] times by the 3 x 3 square: True where a square 2r + 1 px across, centred there, lies inside [m]."""
    out = m.copy()
    for _ in range(r):
        p = np.pad(out, 1, constant_values=False)
        out = (p[1:-1, 1:-1] & p[:-2, 1:-1] & p[2:, 1:-1] & p[1:-1, :-2] & p[1:-1, 2:]
               & p[:-2, :-2] & p[2:, 2:] & p[:-2, 2:] & p[2:, :-2])
    return out


def largest_square(m, pts):
    """The side of the largest upright square the piece [pts] of [m] holds, in px."""
    lo, hi = 0, 64
    while lo < hi:
        k = (lo + hi + 1) // 2
        ok = squares(m, k)
        if any(ok[p] for p in pts):
            lo = k
        else:
            hi = k - 1
    return lo


def narrowest_piece(image, smallest=12):
    """The smallest of the largest squares the pieces of one colour of [image] hold (pieces under [smallest] px left out)."""
    a = np.array(image).astype(np.int64)
    opaque = a[:, :, 3] == 255
    keys = (a[:, :, 0] << 16) | (a[:, :, 1] << 8) | a[:, :, 2]
    out = 1 << 30
    for key in np.unique(keys[opaque]):
        m = opaque & (keys == key)
        for pts in pieces(m):
            if len(pts) >= smallest:
                out = min(out, largest_square(m, pts))
    return out


def grow(m, r):
    """[m] grown [r] times by the pixels beside each of its pixels along rows and columns."""
    out = m.copy()
    for _ in range(r):
        p = np.pad(out, 1, constant_values=False)
        out = (p[1:-1, 1:-1] | p[:-2, 1:-1] | p[2:, 1:-1] | p[1:-1, :-2] | p[1:-1, 2:])
    return out


def colour_mask(a, colour):
    """True where the RGBA array [a] is opaque and exactly [colour] (`#RRGGBB`)."""
    rgb = np.array([int(colour[i:i + 2], 16) for i in (1, 3, 5)])
    return (np.abs(a[:, :, :3].astype(int) - rgb).sum(axis=2) == 0) & (a[:, :, 3] == 255)


def table_value(text, name):
    """The value of `const val [name] = ...f` in the Kotlin [text]."""
    return float(re.search(rf"const val {name} = (-?[0-9.]+)f", text).group(1))


def table_array(text, name):
    """The values of `val [name] = floatArrayOf(...)` in the Kotlin [text]."""
    values = re.search(rf"val {name} = floatArrayOf\(([^)]*)\)", text).group(1)
    return [float(v) for v in values.replace("f", "").split(",")]
