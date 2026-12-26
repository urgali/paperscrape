"""Writes a generator's own rows of `sources/sprites.json`: one entry a sprite it draws, measured off the PNG it rendered.

The registry is sorted by name and written as `json.dumps(..., indent=1)` with a final newline, as every other writer of
it leaves it; an entry the generator no longer draws is taken out by naming it in ``retired``. Used by the generators
that take ``--registry`` (`vehicles/build_cars.py`, `scene/build_scene.py`, `birds/build_birds.py`).
"""
from __future__ import annotations

import io
import json
from pathlib import Path

import numpy as np
from PIL import Image

REGISTRY = Path(__file__).resolve().parent / "sources" / "sprites.json"


def measured_entry(name: str, png: bytes, *, category: str, tint: str, season: str, notes: str,
                   svg: str | None = None) -> dict:
    """The registry entry of sprite [name] whose PNG bytes are [png]: its size and its content box from the alpha."""
    image = Image.open(io.BytesIO(png)).convert("RGBA")
    alpha = np.array(image)[:, :, 3]
    ys, xs = np.where(alpha > 0)
    box = [int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1]
    return {
        "name": name, "category": category, "width": image.width, "height": image.height, "contentBox": box,
        "scale": "SCENE_UNITS", "tint": tint, "usage": "referenced", "anchorRule": "PART_LOCAL", "anchor": [0, 0],
        "season": season, "source": {"kind": "svg", "file": svg or f"{name}.svg"}, "notes": notes,
    }


def rendered(entries: list[dict], retired: list[str] = ()) -> str:
    """The registry's text with [entries] in place of the rows of the same names and [retired] taken out."""
    data = json.loads(REGISTRY.read_text())
    replace = {e["name"]: e for e in entries}
    rows = [replace.pop(e["name"], e) for e in data["sprites"] if e["name"] not in retired]
    rows += list(replace.values())
    data["sprites"] = sorted(rows, key=lambda e: e["name"])
    return json.dumps(data, indent=1) + "\n"
