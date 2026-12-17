#!/usr/bin/env python3
"""The crumpled paper laid over the whole scene ("Paper grain", decision 2, its folds lying in every
direction): the tile the renderer repeats over the street, generated from numbers, not drawn and not
taken from anyone's picture.

The tile is 120 x 120 points, each spread over 2 x 2 screen pixels (the 2-px rule: a one-pixel dot is not seen on the
BV6600), so 240 x 240 pixels; it repeats without seams because it is made of whole waves across the tile.

* the sheet's height ``h``: white noise shaped in frequency (amplitude ~ 1 / f^1.4, from one wave across the tile to one
  every four points), the same in every direction;
* the fine creases ``fine``: a second noise, from 16 waves across the tile to 60 (one every two points), almost flat in
  amplitude (f^-0.3) -- the small detail a crumpled sheet has between its big folds;
* the light: a direction that turns slowly across the tile (one and a half turns, following a third noise of one to
  three waves), so every fold is lit from its own side and no direction wins -- a sheet lit whole from one side (the
  top left) puts its folds nearly all oblique (32 times more in the fullest direction than in the emptiest);
* the relief: the slope of ``h`` and of ``fine`` towards that light (``fine`` weighs 1.7), plus the height itself; then
  mean exactly 0 and spread 1, written ``128 + 30 u`` in a byte, the mean of the bytes exactly 128 (the bytes nearest the
  rounding boundary moved by one).

It writes the Kotlin source the renderer reads, ``engine/PaperGrainTile.kt`` (the bytes in base64, row by row).
``--check`` writes nothing and fails unless that file is what this draws (``tests/test_paper_grain.py`` makes the same
comparison). ``--png <file>`` also saves the tile as a grey picture, for looking at it.

Usage, from ``tools/assets`` with the venv's interpreter:

    python paper/build_paper_grain.py [--check] [--png <file>]
"""
from __future__ import annotations

import base64
import sys
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent.parent
KOTLIN = REPO / "app" / "src" / "main" / "kotlin" / "com" / "paperscrape" / "livewallpaper" / "engine" / "PaperGrainTile.kt"

SIDE = 120  # points across the tile
SEED = 52412
ENCODE = 30.0  # byte = 128 + ENCODE * u
HEIGHT_EXP, FINE_LO, FINE_HI, FINE_EXP = 1.4, 16, 60, 0.3
FINE_WEIGHT, HEIGHT_WEIGHT, LIGHT_TURNS = 1.7, 1.0, 1.5


def _shaped(rng, lo, hi, exponent):
    """White noise shaped in frequency: waves from ``lo`` to about ``hi`` across the tile, amplitude ~ f^-exponent."""
    f = np.fft.fftfreq(SIDE) * SIDE
    r = np.hypot(f[None, :], f[:, None])
    amp = np.where((r >= lo) & (r > 0), np.maximum(r, 1.0) ** -exponent, 0.0) * np.exp(-(r / hi) ** 4)
    spec = (rng.normal(size=(SIDE, SIDE)) + 1j * rng.normal(size=(SIDE, SIDE))) * amp
    return _norm(np.real(np.fft.ifft2(spec)))


def _norm(u):
    u = u - u.mean()
    return u / u.std()


def _slope(h):
    """Central differences, wrapped: the tile repeats."""
    return (np.roll(h, -1, 1) - np.roll(h, 1, 1)) / 2, (np.roll(h, -1, 0) - np.roll(h, 1, 0)) / 2


def relief() -> np.ndarray:
    """The sheet as numbers ``u``: mean 0, spread 1."""
    rng = np.random.default_rng(SEED)
    height = _shaped(rng, 1, SIDE / 4, HEIGHT_EXP)
    fine = _shaped(rng, FINE_LO, FINE_HI, FINE_EXP)
    slow = _shaped(rng, 1, 3, 0.0)
    light = 2 * np.pi * LIGHT_TURNS * (slow - slow.min()) / (slow.max() - slow.min())
    c, s = np.cos(light), np.sin(light)
    hx, hy = _slope(height)
    fx, fy = _slope(fine)
    lit = _norm(c * hx + s * hy) + FINE_WEIGHT * _norm(c * fx + s * fy)
    return _norm(HEIGHT_WEIGHT * height + _norm(lit))


def tile_bytes() -> np.ndarray:
    """The tile's bytes, ``128 + 30 u``, their mean exactly 128, none at 0 or 255."""
    u = relief()
    exact = 128 + ENCODE * u
    b = np.clip(np.rint(exact), 0, 255).astype(np.int64)
    off = int(b.sum() - 128 * SIDE * SIDE)
    if off:
        order = np.argsort((exact - b).ravel())  # the most rounded-up first when the sum must come down
        idx = order[:abs(off)] if off > 0 else order[::-1][:abs(off)]
        flat = b.ravel()
        flat[idx] -= np.sign(off)
        b = flat.reshape(SIDE, SIDE)
    assert b.sum() == 128 * SIDE * SIDE and b.min() > 0 and b.max() < 255
    return b.astype(np.uint8)


def kotlin_source() -> str:
    data = base64.b64encode(tile_bytes().tobytes()).decode()
    return f'''package com.paperscrape.livewallpaper.engine

/**
 * The crumpled paper's tile ("Paper grain", `DESIGN_NOTES.md` §12, decision 2): {SIDE} x {SIDE} bytes `128 + 30 u`
 * (u: mean exactly 0, spread 1), row by row, in base64. Each byte is one point the renderer spreads over 2 x 2 pixels
 * ([PaperGrain.TILE_SCALE]). **Generated, not drawn by hand and not taken from anyone**: written by
 * `tools/assets/paper/build_paper_grain.py` (noise shaped in frequency, lit as a relief from a slowly turning light,
 * seed {SEED}); do not edit by hand.
 */
internal object PaperGrainTile {{
    const val SIDE = {SIDE}
    const val ENCODE = {ENCODE}f
    const val BASE64 = "{data}"
}}
'''


def main(argv) -> int:
    src = kotlin_source()
    if "--check" in argv:
        if not KOTLIN.exists() or KOTLIN.read_text() != src:
            print(f"stale: {KOTLIN.relative_to(REPO)}")
            return 1
        return 0
    if "--png" in argv:
        from PIL import Image
        Image.fromarray(tile_bytes(), "L").save(argv[argv.index("--png") + 1])
    KOTLIN.write_text(src)
    print(f"wrote {KOTLIN.relative_to(REPO)} ({len(src)} B)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
