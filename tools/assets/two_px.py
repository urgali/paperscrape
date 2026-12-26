"""The measures the generators' ``--two-px`` reports and the 2-px tests share (``tests/_two_px.py`` takes its pieces, squares
and discs from here): a drawing rendered without antialiasing, the pieces of one colour of it, and how wide a piece is.

A piece is a run of a mask's pixels joined along rows and columns; it holds a width where a square (or, for a paper the
renderer turns, a disc) that wide lies wholly inside the mask at one of its pixels.
"""
from __future__ import annotations

import math
import sys
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))
from paperscrape_assets.raster import render_svg  # noqa: E402


def crisp_image(svg: str) -> Image.Image:
    """[svg] rendered without antialiasing: every pixel one paper's, so a band's width is its own."""
    return Image.fromarray(render_svg(svg.replace("<svg ", '<svg shape-rendering="crispEdges" ', 1)).pixels)


def pieces(mask: np.ndarray) -> list[list[tuple[int, int]]]:
    """The 4-connected pieces of [mask], each as its pixels (row, column)."""
    seen = np.zeros_like(mask)
    H, W = mask.shape
    out = []
    for y, x in zip(*(a.tolist() for a in np.nonzero(mask))):
        if seen[y, x]:
            continue
        queue = deque([(y, x)])
        seen[y, x] = True
        pts = []
        while queue:
            a, b = queue.popleft()
            pts.append((a, b))
            for c, d in ((a + 1, b), (a - 1, b), (a, b + 1), (a, b - 1)):
                if 0 <= c < H and 0 <= d < W and mask[c, d] and not seen[c, d]:
                    seen[c, d] = True
                    queue.append((c, d))
        out.append(pts)
    return out


def squares(mask: np.ndarray, k: int) -> np.ndarray:
    """True at the top-left corner of every k x k square lying wholly inside [mask]."""
    H, W = mask.shape
    corners = np.zeros((H, W), dtype=bool)
    if H < k or W < k:
        return corners
    c = np.zeros((H + 1, W + 1), dtype=np.int64)
    c[1:, 1:] = np.cumsum(np.cumsum(mask.astype(np.int64), 0), 1)
    corners[:H - k + 1, :W - k + 1] = (c[k:, k:] - c[:-k, k:] - c[k:, :-k] + c[:-k, :-k]) == k * k
    return corners


def discs(mask: np.ndarray, side: float) -> np.ndarray:
    """True at the middle of every disc [side] px across lying wholly inside [mask] (the pixels within half of it of the
    middle): a turned band's measure, which an upright square's is not -- a band [side] wide turned 45 degrees holds a disc
    [side] across and an upright square of only 0.71 of it."""
    r = side / 2
    reach = int(math.floor(r))
    H, W = mask.shape
    padded = np.pad(mask, reach)
    out = np.ones_like(mask)
    for dy in range(-reach, reach + 1):
        for dx in range(-reach, reach + 1):
            if dx * dx + dy * dy <= r * r:
                out &= padded[reach + dy:reach + dy + H, reach + dx:reach + dx + W]
    return out


def thin_pieces(image: Image.Image, k: int, disc: float | None = None, turned_colours: frozenset[str] = frozenset()):
    """Every piece of one colour of [image] (its opaque pixels) that holds no k x k square anywhere -- or, for a colour in
    [turned_colours] (a paper turned off the upright), no disc [disc] px across --, as (colour, pixels, (x0, x1, y0, y1));
    pieces under 12 pixels are the corners where three papers meet."""
    a = np.array(image).astype(np.int64)
    opaque = a[:, :, 3] == 255
    keys = (a[:, :, 0] << 16) | (a[:, :, 1] << 8) | a[:, :, 2]
    found = []
    for key in np.unique(keys[opaque]):
        mask = opaque & (keys == key)
        colour = "#%06X" % int(key)
        ok = discs(mask, disc) if disc is not None and colour in turned_colours else squares(mask, k)
        for pts in pieces(mask):
            if len(pts) >= 12 and not any(ok[p] for p in pts):
                ys, xs = [p[0] for p in pts], [p[1] for p in pts]
                found.append((colour, len(pts), (min(xs), max(xs), min(ys), max(ys))))
    return found
