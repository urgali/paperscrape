"""The swallow (`birds/build_birds.py`, decision 107): every file it writes is what it draws, the retired bird is in none of
the sources, the runtime directory and the registry, each pose is a tintable mask of greys on one canvas, the icon is drawn
from pose 1, and no paper of any pose is a piece under 2 px (the 2-px rule, on screen: the swallow is drawn at its own
pixels, `CANVAS_PIXELS`), measured with a disc 2 px across, as for a turned paper (the renderer leans the bird), on the
crisp render, each colour's pieces joined across a gap of a pixel; and the far wing, where it shows, is a band a 2-px disc covers
but at its two ends."""
from __future__ import annotations

import io
import json
import sys
import unittest
from pathlib import Path

import numpy as np
from PIL import Image

TOOL_ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOL_ROOT))
sys.path.insert(0, str(TOOL_ROOT / "birds"))
sys.path.insert(0, str(TOOL_ROOT / "tests"))

import build_birds as birds  # noqa: E402
from paperscrape_assets.raster import render_svg, same_output  # noqa: E402
from test_sleigh import erode_disc  # noqa: E402


def pieces8(m):
    """The pieces of mask [m], a pixel joined to every pixel within one of it (a gap of one pixel bridged): on screen a pixel
    touching a paper at a corner, or one the crisp render cut off a point's tip, is the paper's tapering end, not a piece of
    its own (the antialiased drawing joins them with a faint run, the lower prong of the tail being one)."""
    seen = np.zeros_like(m)
    H, W = m.shape
    out = []
    for y in range(H):
        for x in range(W):
            if m[y, x] and not seen[y, x]:
                stack, pts = [(y, x)], []
                seen[y, x] = True
                while stack:
                    a, b = stack.pop()
                    pts.append((a, b))
                    for da in (-2, -1, 0, 1, 2):
                        for db in (-2, -1, 0, 1, 2):
                            c, d = a + da, b + db
                            if 0 <= c < H and 0 <= d < W and m[c, d] and not seen[c, d]:
                                seen[c, d] = True
                                stack.append((c, d))
                out.append(pts)
    return out


class BirdsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.out = birds.build()
        cls.names = [f"bird_swallow_{k}" for k in range(len(birds.POSES))]

    def png(self, name):
        return np.array(Image.open(io.BytesIO(self.out[birds.RES / f"{name}.png"])).convert("RGBA")).astype(int)

    def crisp(self, name):
        text = self.out[birds.SVG_DIR / f"{name}.svg"].decode().replace("<svg ", '<svg shape-rendering="crispEdges" ', 1)
        return np.array(Image.open(io.BytesIO(render_svg(text).png_bytes)).convert("RGBA")).astype(int)

    def test_every_file_is_the_generator_output(self):
        stale = [str(p) for p, data in self.out.items() if not same_output(p, data)]
        self.assertEqual([], stale, "run birds/build_birds.py --res --registry")

    def test_the_replaced_bird_is_gone(self):
        names = {e["name"] for e in json.loads(birds.REGISTRY.read_text())["sprites"]}
        for n in birds.RETIRED:
            self.assertFalse((birds.SVG_DIR / f"{n}.svg").exists(), n)
            self.assertFalse((birds.RES / f"{n}.png").exists(), n)
            self.assertNotIn(n, names)
        for n in self.names:
            self.assertIn(n, names)

    def test_six_poses_on_one_canvas_tintable_greys(self):
        for n in self.names:
            with self.subTest(pose=n):
                a = self.png(n)
                self.assertEqual((birds.H, birds.W), a.shape[:2])
                ink = a[:, :, 3] > 0
                rgb = a[:, :, :3][ink]
                self.assertTrue((rgb.max(axis=1) - rgb.min(axis=1) <= 1).all(), "a grey mask")
                self.assertGreater(rgb.mean(), 220, "light enough to take the tint")
                ys, xs = np.nonzero(ink)
                self.assertTrue(xs.min() > 0 and ys.min() > 0 and xs.max() < birds.W - 1 and ys.max() < birds.H - 1,
                                "the ink inside the canvas, the middle the registration")

    def test_the_beat_runs_from_wings_up_to_wings_down(self):
        tops = [int(np.nonzero(self.png(n)[:, :, 3] > 0)[0].min()) for n in self.names[:5]]
        bottoms = [int(np.nonzero(self.png(n)[:, :, 3] > 0)[0].max()) for n in self.names[:5]]
        self.assertEqual(sorted(tops), tops, f"the wing's top goes down pose by pose: {tops}")
        self.assertEqual(sorted(bottoms), bottoms, f"the wing's bottom goes down pose by pose: {bottoms}")

    def test_the_icon_is_pose_one(self):
        self.assertEqual(1, birds.ICON_POSE)
        self.assertEqual(birds.icon_kotlin(birds.pose(birds.ICON_POSE)).encode(), self.out[birds.ICON_KT])

    def test_no_paper_of_any_pose_is_a_piece_under_two_pixels(self):
        for n in self.names:
            with self.subTest(pose=n):
                a = self.crisp(n)
                ink = a[:, :, 3] > 0
                colours = {tuple(c) for c in a[:, :, :3][ink]}
                thin = []
                for c in colours:
                    m = ink & (a[:, :, :3] == np.array(c)).all(axis=2)
                    fits = erode_disc(m, 2.0)
                    for piece in pieces8(m):
                        if not any(fits[y, x] for y, x in piece):
                            thin.append((c, len(piece), piece[0]))
                self.assertEqual([], thin, "a paper no 2-px disc fits in")

    def test_the_far_wing_is_a_band_not_a_strip(self):
        shown = 0
        for n in self.names:
            a = self.crisp(n)
            m = (a[:, :, 3] > 0) & (a[:, :, 0] == int(birds.FAR[1:3], 16))
            if not m.any():
                continue
            shown += 1
            with self.subTest(pose=n):
                covered = dilate_disc(erode_disc(m, 2.0), 2.0) & m
                self.assertLessEqual(int((m & ~covered).sum()), 8,
                                     f"{int(m.sum())} px of far wing, {int((m & ~covered).sum())} no 2-px disc covers")
        # The far wing shows while the wings are up: poses 0 and 1 at least, or this test measured nothing.
        self.assertGreaterEqual(shown, 2, "poses showing the far wing")


def dilate_disc(m, d):
    r = d / 2
    k = int(r)
    out = np.zeros_like(m)
    p = np.pad(m, k)
    for dy in range(-k, k + 1):
        for dx in range(-k, k + 1):
            if dx * dx + dy * dy <= r * r:
                out |= p[k + dy:k + dy + m.shape[0], k + dx:k + dx + m.shape[1]]
    return out


if __name__ == "__main__":
    unittest.main()
