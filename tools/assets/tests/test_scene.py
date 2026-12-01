"""The scene's cut-paper drawings (`scene/build_scene.py`, decisions 125, 126, 129): every file it writes is what it draws,
the drawings it replaced are gone from the sources, the runtime directory and the registry, the crests and the crowns are
masks of greys, and each crown's snow sits on its crown's top."""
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
sys.path.insert(0, str(TOOL_ROOT / "scene"))

import build_scene as scene  # noqa: E402
from paperscrape_assets.raster import same_output  # noqa: E402


class SceneTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.out = scene.build()

    def png(self, name):
        return np.array(Image.open(io.BytesIO(self.out[scene.RES / f"{name}.png"])).convert("RGBA")).astype(int)

    def test_every_file_is_the_generator_output(self):
        stale = [str(p) for p, data in self.out.items() if not same_output(p, data)]
        self.assertEqual([], stale, "run scene/build_scene.py --res --registry")

    def test_the_replaced_drawings_are_gone(self):
        names = {e["name"] for e in json.loads(scene.REGISTRY.read_text())["sprites"]}
        for n in scene.RETIRED:
            self.assertFalse((scene.SVG_DIR / f"{n}.svg").exists(), n)
            self.assertFalse((scene.RES / f"{n}.png").exists(), n)
            self.assertNotIn(n, names)

    def test_the_tinted_drawings_are_masks_of_greys(self):
        for n in ("wave_crest_body", "wave_crest_foam", "tree_canopy_oak", "tree_canopy_drop", "tree_canopy_poplar"):
            a = self.png(n)
            opaque = a[a[:, :, 3] == 255][:, :3]
            self.assertTrue((opaque.max(axis=1) - opaque.min(axis=1) <= 1).all(), n)

    def test_each_crowns_snow_sits_on_its_top(self):
        for kind in ("oak", "drop", "poplar"):
            crown = self.png(f"tree_canopy_{kind}")[:, :, 3] > 0
            snow = self.png(f"tree_canopy_{kind}_snowcap")[:, :, 3] > 0
            top = int(np.nonzero(crown.any(axis=1))[0].min())
            snow_top = int(np.nonzero(snow.any(axis=1))[0].min())
            self.assertLessEqual(abs(snow_top - top), 6, kind)

    def test_the_cloud_keeps_its_canvas_and_casts_its_shadow_down_and_right(self):
        a = self.png("cloud_body")
        self.assertEqual((396, 798), a.shape[:2])
        paper = (a[:, :, 3] == 255)
        shadow = (a[:, :, 3] > 0) & (a[:, :, 3] < 60)
        self.assertGreater(np.nonzero(shadow.any(axis=0))[0].max(), np.nonzero(paper.any(axis=0))[0].max())


if __name__ == "__main__":
    unittest.main()
