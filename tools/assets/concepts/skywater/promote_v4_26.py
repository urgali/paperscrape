#!/usr/bin/env python3
"""Writes a set of sky-and-water sources into ``tools/assets/sources/svg/``.

**Not a step of today's pipeline, and it would overwrite shipped sources.** None of the five
sources it writes is the shipped one: the shipped cloud is drawn by ``scene/build_scene.py``, the
shipped birds are the swallows of ``birds/build_birds.py`` (no sprite named ``bird_body`` ships),
and the shipped dolphin, hull and sail are cropped to their content. Running it puts other
drawings over the shipped sources, and the asset tooling's tests fail on them. It therefore
refuses to write unless it is asked to in so many words:

    python concepts/skywater/promote_v4_26.py --overwrite-shipped-sources

run from ``tools/assets`` with the pinned venv, and only to reproduce the drawings it holds.

**This writes SVG sources only.** The shipped PNG is whatever
``python -m paperscrape_assets render`` makes of them, which is the whole point of the pipeline:
nothing is copied out of a concept directory, and the artwork can be re-derived from the source
at any later size. It also prints the registry fields (`width`, `height`, `contentBox`) each
sprite needs in ``sources/sprites.json``, measured off the render rather than declared.

What it writes, from the concepts beside it:

* cloud **C1 "Puff"**, edge feathered 1.5 units (``build_skywater_round4.py``);
* bird **A "Dove"** at 51x21 px, ~1.3 person heights (``build_skywater_round4.py``);
* the dolphin, the hull and the sail of concept **B "Relief"** (``build_skywater_concepts.py``).

The sea, **S1 "Mirror"**, is the renderer's and not a sprite, so it has no source here.

The one difference from the concept artwork is the dolphin's body tones, **derived** rather than
picked: `LakeContrastTest` holds the derivation and the gate. The concept's back, `#4A6A84`, on a
`#15495C` night sea is **CIELab dE 1.53 from the water in its worst case**, measured over every
surface the eleven dolphin-drawing themes can paint across the whole day/night sweep, clear and
storm: the animal disappears at night and under storm. The derived light warm grey is at
**dE 17.97**, against a gate of **10.16** set between the floor the invisible back gives (1.53)
and the signal the animal's own belly gives (18.78).
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
TOOL_ROOT = HERE.parent.parent
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(TOOL_ROOT))

from build_skywater_concepts import UNIT, emit_svg, dolphin, hull, sail  # noqa: E402
from build_skywater_round4 import BIRD_AXIS, BIRD_H, BIRD_W, bird_svg, cloud_svg  # noqa: E402
from paperscrape_assets import raster  # noqa: E402
from paperscrape_assets.inventory import measure_raster  # noqa: E402

SVG_DIR = TOOL_ROOT / "sources" / "svg"

#: The lake animal's papers, derived in `LakeContrastTest` and not chosen by eye. Three of the
#: four differ from `dolphin`'s defaults: the back and its under-paper, because the defaults are
#: invisible on the water, and the belly's under-paper, because the default is the one paper under
#: the gate (dE 9.11). The belly keeps the default -- at 18.78 it is the *signal arm* of the
#: derivation and moving it would move the gate with it.
SHIPPED_DOLPHIN_BACK = "#BAA8AE"
SHIPPED_DOLPHIN_UNDER = "#917F84"
SHIPPED_BELLY_UNDER = "#E6CED7"

#: C1 "Puff": the feather of the cloud's edge, in canvas units.
CLOUD_BLUR_UNITS = 1.5


def sources() -> list[tuple[str, str, tuple[int, int]]]:
    """(name, svg, expected size) for the five sprites this script writes."""
    out = [
        ("bird_body", bird_svg("dove"), (BIRD_W, BIRD_H)),
        ("cloud_body", cloud_svg(CLOUD_BLUR_UNITS), (798, 396)),
    ]
    for sprite in (
        dolphin("relief", back=SHIPPED_DOLPHIN_BACK, under=SHIPPED_DOLPHIN_UNDER,
                belly_under=SHIPPED_BELLY_UNDER),
        hull("relief"),
        sail("relief"),
    ):
        out.append((
            sprite.name,
            emit_svg(sprite, "relief"),
            (int(sprite.width_units * UNIT), int(sprite.height_units * UNIT)),
        ))
    return out


def main() -> int:
    if "--overwrite-shipped-sources" not in sys.argv[1:]:
        print("promote_v4_26.py would overwrite shipped sources: none of the five it writes is the shipped one.\n"
              "Pass --overwrite-shipped-sources to do that anyway (to reproduce its drawings only).", file=sys.stderr)
        return 2
    fields = {}
    for name, svg, expected in sources():
        rendered = raster.render_svg(svg)
        if rendered.size != expected:
            raise SystemExit(f"{name}: renders {rendered.size}, expected {expected}")
        (SVG_DIR / f"{name}.svg").write_text(svg + "\n", encoding="utf-8")
        measured = measure_raster(name, rendered)
        fields[name] = {
            "width": expected[0],
            "height": expected[1],
            "contentBox": list(measured.content_bbox),
        }
        print(f"  {name:14s} {expected[0]}x{expected[1]} content {list(measured.content_bbox)}")
    print()
    print("registry fields for sources/sprites.json:")
    print(json.dumps(fields, indent=1))
    print()
    print(f"bird flap axis is canvas row {BIRD_AXIS}; the blit origin is (-25, -15).")
    print("now: python -m paperscrape_assets render, then install staging/ into res/drawable-nodpi/")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
