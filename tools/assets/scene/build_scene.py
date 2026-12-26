#!/usr/bin/env python3
"""The scene's cut-paper drawings: the sea's crests, the three trees, the paper stars and the cloud
(`DESIGN_NOTES.md` §12, decisions 120, 125 to 127 and 129), on the 3-px grid, `SCENE_UNITS`. The crests and the trees
are cut with `papercut.py` -- the scissors' wobble, the under-paper --, the cloud with the wobble over a shadow, and the
paper stars are exact shapes:

* **the crests** (decision 125): ``wave_crest_body``, a low wavelet leaning forward, 40 x 14 units, and ``wave_crest_foam``,
  the cream cap on its crest, on the same canvas; white masks with their under-paper at 78 % and 86 %, tinted by the
  renderer a paper lighter than the water (`WaveTint`);
* **the trees** (decision 126): three crowns of one paper each with a serrated leaf-cut edge, every under-paper laid
  first so no inner seam shows -- ``tree_canopy_oak``, three big lobes with a gap at the bottom where the limbs show;
  ``tree_canopy_drop``, an oval with a pointed top; ``tree_canopy_poplar``, tall and narrow -- tintable masks; the snow on
  each one's top under the winter palette, ``tree_canopy_<kind>_snowcap``, fixed art; and ``tree_trunk_limbs``, a tapered
  trunk whose three limbs rise into the oak's gap, fixed art. The bare tree of Halloween (``tree_trunk`` and
  ``tree_dead_branches``) is not drawn here;
* **the paper stars** (decision 120): ``star_paper_cross`` and ``star_paper_five``, a four-pointed cross and a five-pointed
  star ten units to the tip about the centre of a canvas 22 units across, white masks the renderer tints with each star's
  colour;
* **the cloud** (decision 129): ``cloud_body``, as the sun and the moon are cut -- one piece of paper by hand, the outline
  of [OLD_CLOUD] taken as a profile of the lobes' top edge and the base's bottom edge in facets 11 units wide, nudged by
  the scissors, two flat tones (the lighter an inner cut toward the upper left) and under it the paper's shadow lifted
  off the sky, the same outline moved (+6, +8), black at 13 %. Drawn at 93 % of [OLD_CLOUD] about its centre and 3 units
  higher, so the shadow stays on the canvas (266 x 132 units), a tintable mask.

It writes, from one run (and, with ``--res``, the PNGs rendered from the SVGs, deleting the retired drawings' files) the
SVGs into ``sources/svg/``; with ``--registry`` it rewrites their rows of ``sources/sprites.json`` (`registry_rows.py`)
and takes out the rows of the retired drawings ([RETIRED]: ``wave_tube_body``, ``wave_tube_crest``, ``tree_canopy``,
``tree_canopy_snowcap``). ``--check`` writes nothing and fails, naming every stale file, unless every file this writes is
what it draws and no retired drawing's SVG or PNG is left (``tests/test_scene.py`` makes the same comparison).

Usage, from ``tools/assets`` with the venv's interpreter:

    python scene/build_scene.py [--res] [--registry] [--check]
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parent
sys.path.insert(0, str(ASSETS))
import papercut as pc  # noqa: E402
from paperscrape_assets.raster import same_output  # noqa: E402
from registry_rows import REGISTRY, measured_entry, rendered  # noqa: E402

REPO = ASSETS.parent.parent
SVG_DIR = ASSETS / "sources" / "svg"
RES = REPO / "app" / "src" / "main" / "res" / "drawable-nodpi"
PX = 3  # SpriteBlitter.SPRITE_PIXELS_PER_UNIT

WHITE = "#FFFFFF"
G236, G247, G220 = "#ECECEC", "#F7F7F7", "#DCDCDC"
BARK, BARK_DARK, BARK_MID = "#8C5A38", "#533217", "#6B4326"
SNOW, SNOW_UNDER = "#FFFFFF", "#9FB0BD"

#: The retired drawings: ``--check`` fails while their files are there, ``--res`` deletes them, ``--registry`` takes out
#: their rows.
RETIRED = ["wave_tube_body", "wave_tube_crest", "tree_canopy", "tree_canopy_snowcap"]

#: The silhouette the cloud's outline is taken from: one wide ellipse for the base and five round lobes (cx, cy, rx, ry).
OLD_CLOUD = [(134, 108, 118, 22), (62, 82, 42, 42), (124, 58, 56, 56), (190, 74, 48, 48), (238, 98, 30, 30), (30, 104, 26, 26)]


def smooth(points, n=6):
    """A Catmull-Rom pass over a polyline: n cuts between two points (scissors following a curve)."""
    out = []
    p = [points[0]] + points + [points[-1]]
    for i in range(1, len(p) - 2):
        p0, p1, p2, p3 = p[i - 1], p[i], p[i + 1], p[i + 2]
        for k in range(n):
            t = k / n
            t2, t3 = t * t, t * t * t
            out.append(tuple(0.5 * ((2 * p1[j]) + (-p0[j] + p2[j]) * t + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * t2 +
                                    (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * t3) for j in (0, 1)))
    out.append(points[-1])
    return out


def leafy(cx, cy, rx, ry, n, inner, seed, top_narrow=0.0):
    """A crown cut as one leaf: n points out and n in (a serrated paper edge), narrower toward the top by top_narrow."""
    pts = []
    for k in range(2 * n):
        a = 2 * math.pi * k / (2 * n) + math.radians(-90)
        r = 1.0 if k % 2 == 0 else inner
        squeeze = 1.0 - top_narrow * max(0.0, -math.sin(a))
        pts.append((cx + rx * math.cos(a) * r * squeeze, cy + ry * math.sin(a) * r))
    return pc.cut(pts, seed, 0.35)


def leafy_edge(outline, seed):
    """A smooth outline given a serrated leaf-cut edge: every other point pulled in by 1.6 units toward the centre."""
    cx = sum(p[0] for p in outline) / len(outline)
    cy = sum(p[1] for p in outline) / len(outline)
    out = []
    for i, (x, y) in enumerate(outline):
        if i % 2:
            dx, dy = cx - x, cy - y
            n = math.hypot(dx, dy) or 1.0
            out.append((x + dx / n * 1.6, y + dy / n * 1.6))
        else:
            out.append((x, y))
    return pc.cut(out, seed, 0.3)


def snowcap_on(outline, top_y, depth, seed, box_bottom):
    """The snow lying on the top of an outline: its points above top_y + depth, closed by a dripping lower edge."""
    up = sorted((p for p in outline if p[1] < top_y + depth), key=lambda p: p[0])
    x0, x1 = up[0][0], up[-1][0]
    n = 9
    drips = [(x1 - (x1 - x0) * k / n, min(top_y + depth * (0.75 + 0.35 * ((k % 2) * 0.9)), box_bottom - 0.5)) for k in range(n + 1)]
    return pc.cut([(x, y - 0.6) for x, y in up] + drips, seed, 0.2)


def waves():
    hump = [(0.5, 13.6), (7, 11.6), (14, 8), (20.5, 4.8), (25.5, 3.8), (29.5, 5.0), (31.5, 7.2), (30.2, 8.6), (31.6, 10.6),
            (35, 12.8), (39.5, 13.6)]
    body = pc.Sheet()
    body.relief(pc.cut(smooth(hump, 4), "wave_crest_body", 0.25), WHITE, drop=(0.8, 1.0), k=0.78)
    cap_top = [(12.8, 8.0), (18, 5.0), (23.5, 3.2), (28.2, 3.6), (31.6, 5.6), (32.4, 8.0), (30.6, 9.0)]
    cap_in = [(29.8, 7.4), (28.4, 6.0), (24.6, 5.6), (19.4, 7.0), (14.2, 9.6)]
    foam = pc.Sheet()
    foam.relief(pc.cut(smooth(cap_top, 3) + smooth(cap_in, 3), "wave_crest_foam", 0.2), WHITE, drop=(0.5, 0.7), k=0.86)
    return [
        ("wave_crest_body", body.body(), (0, 0, 40, 14), "wave", "TINTABLE", "all",
         "a crest of the sea in bad weather, the body: a low wavelet leaning forward, a white mask over its under-paper"),
        ("wave_crest_foam", foam.body(), (0, 0, 40, 14), "wave", "TINTABLE", "all",
         "a crest of the sea in bad weather, the foam: the cream cap on the crest, a white mask over its under-paper"),
    ]


def trunk(sheet, base_w, top_w, height_top, forks, seed):
    """A trunk from the ground (y 62) up to height_top, flared at the foot, with forks (x end, y end, width)."""
    shaft = [(16 - base_w / 2 - 2.2, 62), (16 - base_w / 2, 58.5), (16 - top_w / 2, height_top), (16 + top_w / 2, height_top),
             (16 + base_w / 2, 58.5), (16 + base_w / 2 + 2.2, 62)]
    sheet.add(pc.move(pc.cut(shaft, seed, 0.2), 1.0, 0.6), BARK_DARK)
    sheet.add(pc.cut(shaft, seed, 0.2), BARK)
    for i, (x1, y1, w) in enumerate(forks):
        band = pc.capsule(16, height_top + 14, x1, y1, top_w * 0.9, w, n=2)
        sheet.add(pc.move(pc.cut(band, f"{seed}_fork{i}", 0.15), 0.8, 0.6), BARK_DARK)
        sheet.add(pc.cut(band, f"{seed}_fork{i}", 0.15), BARK)
    strip = [(16 + top_w * 0.1, height_top + 2), (16 + top_w / 2 - 0.3, height_top + 2), (16 + base_w / 2 - 0.4, 58),
             (16 + base_w * 0.12, 58)]
    sheet.add(pc.cut(strip, seed + "_shade", 0.15), BARK_MID)


def trees():
    out = []
    lobes = [leafy(30, 50, 26, 21, 12, 0.95, "oak_lobe1"),
             leafy(55, 30, 32, 26, 14, 0.95, "oak_lobe2", top_narrow=0.1),
             leafy(76, 47, 25, 22, 12, 0.95, "oak_lobe3")]
    oak = pc.Sheet()
    for o in lobes:
        oak.add(pc.move(o, 1.6, 2.2), G220)
    for o in lobes:
        oak.add(o, G236)
    oak.add(leafy(46, 22, 18, 11, 9, 0.93, "oak_light"), G247)
    oak.add(leafy(20, 46, 9, 7, 6, 0.92, "oak_light2"), G247)
    out.append(("tree_canopy_oak", oak.body(), (2, 0, 101, 78), "vegetation", "TINTABLE", "all",
                "the oak: three big lobes of one paper with a leaf-cut edge, a gap at the bottom where the limbs show, a tintable mask"))
    cap = pc.Sheet()
    for i, o in enumerate(lobes):
        top = min(p[1] for p in o)
        c = snowcap_on(o, top + 0.5, 8 if i == 1 else 6, f"oak_snow{i}", 40)
        cap.add(pc.move(c, 0.8, 1.2), SNOW_UNDER)
        cap.add(c, SNOW)
    out.append(("tree_canopy_oak_snowcap", cap.body(), (2, 0, 98, 40), "vegetation", "FIXED_ART", "winter",
                "the snow on the tops of the oak's lobes under the winter palette, fixed art"))

    drop_side = []
    for k in range(29):
        u = k / 28
        half = 31 * math.sin(math.pi * min(1.0, u)) ** 0.62 * (0.35 + 0.65 * min(1.0, u * 1.6))
        drop_side.append((52.5 + half, 6 + 70 * u))
    drop_outline = leafy_edge(drop_side + [(52.5 - (x - 52.5), y) for x, y in reversed(drop_side)], "drop_edge")
    drop = pc.Sheet()
    drop.add(pc.move(drop_outline, 1.4, 2.0), G220)
    drop.add(drop_outline, G236)
    drop.add(pc.cut([(52.5, 9)] + [(52.5 - (x - 52.5) * 0.82, y) for x, y in drop_side[2:-4]] + [(52.5, 64)], "drop_light", 0.25), G247)
    out.append(("tree_canopy_drop", drop.body(), (18, 0, 69, 78), "vegetation", "TINTABLE", "all",
                "the drop: an oval of one paper with a pointed top and a lighter half, a leaf-cut edge, a tintable mask"))
    cap = pc.Sheet()
    c = snowcap_on(drop_outline, 5.5, 10, "drop_snow", 30)
    cap.add(pc.move(c, 0.6, 1.0), SNOW_UNDER)
    cap.add(c, SNOW)
    out.append(("tree_canopy_drop_snowcap", cap.body(), (18, 0, 69, 30), "vegetation", "FIXED_ART", "winter",
                "the snow on the drop's top under the winter palette, fixed art"))

    side = []
    for k in range(25):
        u = k / 24
        half = 27 * math.sin(math.pi * min(1.0, u * 1.04)) ** 0.7 * (0.6 + 0.4 * u)
        side.append((52.5 + half, 2 + 82 * u))
    poplar_outline = leafy_edge(side + [(52.5 - (x - 52.5), y) for x, y in reversed(side)], "poplar_edge")
    poplar = pc.Sheet()
    poplar.add(pc.move(poplar_outline, 1.2, 1.6), G220)
    poplar.add(poplar_outline, G236)
    poplar.add(pc.cut([(52.5, 4)] + [(52.5 - (x - 52.5) * 0.85, y) for x, y in side[1:-2]] + [(52.5, 80)], "poplar_light", 0.25), G247)
    out.append(("tree_canopy_poplar", poplar.body(), (22, 0, 61, 86), "vegetation", "TINTABLE", "all",
                "the poplar: tall and narrow, one paper with a leaf-cut edge and a lighter half, a tintable mask"))
    cap = pc.Sheet()
    c = snowcap_on(poplar_outline, 2.5, 10, "poplar_snow", 30)
    cap.add(pc.move(c, 0.6, 1.0), SNOW_UNDER)
    cap.add(c, SNOW)
    out.append(("tree_canopy_poplar_snowcap", cap.body(), (22, 0, 61, 30), "vegetation", "FIXED_ART", "winter",
                "the snow on the poplar's top under the winter palette, fixed art"))

    t = pc.Sheet()
    trunk(t, 11.5, 6.0, 26, [(4.0, 2.0, 3.4), (28.0, 1.0, 3.4), (15.0, 0.0, 2.6)], "trunk_limbs")
    out.append(("tree_trunk_limbs", t.body(), (0, 0, 32, 62), "vegetation", "FIXED_ART", "all",
                "the trees' trunk: tapered, flared at the foot, three limbs rising into the oak's gap, fixed art"))
    return out


def cloud():
    def top_at(x):
        ys = [cy - ry * math.sqrt(max(0.0, 1 - ((x - cx) / rx) ** 2)) for cx, cy, rx, ry in OLD_CLOUD if abs(x - cx) < rx]
        return min(ys) if ys else None

    def bottom_at(x):
        ys = [cy + ry * math.sqrt(max(0.0, 1 - ((x - cx) / rx) ** 2)) for cx, cy, rx, ry in OLD_CLOUD if abs(x - cx) < rx]
        return max(ys) if ys else None

    xs = [x for x in range(2, 266) if top_at(x) is not None]
    x0, x1 = xs[0], xs[-1]
    steps = int((x1 - x0) / 11)
    top = [(x0 + (x1 - x0) * i / steps, top_at(x0 + (x1 - x0) * i / steps)) for i in range(steps + 1)]
    bot = [(x0 + (x1 - x0) * i / steps, bottom_at(x0 + (x1 - x0) * i / steps)) for i in range(steps, -1, -1)][1:-1]
    ox, oy, k = 132.0, 80.0, 0.93
    outline = pc.cut([(ox + (x - ox) * k, oy + (y - oy) * k - 3.0) for x, y in top + bot], "cloud_body", 1.1)
    inner = pc.cut([(ox - 9 + (x - ox) * 0.74, oy - 9 + (y - oy) * 0.7) for x, y in outline[::2]], "cloud_light", 0.8)
    s = pc.Sheet()
    s.pieces.append((pc.move(outline, 6, 8), "#000000", None))
    s.add(outline, "#EDEDED")
    s.add(inner, "#FFFFFF")
    body = s.body()
    body[0] = body[0].replace('fill="#000000"', 'fill="#000000" fill-opacity="0.13"')
    return [("cloud_body", body, (0, 0, 266, 132), "sky", "TINTABLE", "all",
             "the cloud, cut as the sun and the moon: one hand-cut paper in two tones over the paper's shadow lifted off the sky, a tintable mask")]


def stars():
    """The paper stars of the night sky (decision 120) as the renderer turns and sizes them: a cross of two thin diamonds,
    the second a quarter turn and 80 % of the first (the renderer puts its centre point on it, a disc), and a five-pointed
    star; white masks the renderer tints with each star's colour, drawn ten units to the star's radius."""
    k = 10.0
    diamond = [(-1, 0), (0, -0.24), (1, 0), (0, 0.24)]
    cross = pc.Sheet()
    cross.add([(x * k, y * k) for x, y in diamond], WHITE)
    cross.add([(-y * 0.8 * k, x * 0.8 * k) for x, y in diamond], WHITE)
    five = pc.Sheet()
    pts = []
    for i in range(10):
        a = math.radians(-90.0 + 36.0 * i)
        r = 1.0 if i % 2 == 0 else 0.45
        pts.append((r * k * math.cos(a), r * k * math.sin(a)))
    five.add(pts, WHITE)
    box = (-11, -11, 22, 22)
    return [
        ("star_paper_cross", cross.body(), box, "sky", "TINTABLE", "all",
         "a paper star, the cross: two thin diamonds a quarter turn apart, a white mask (its centre point is a disc); "
         "ten units to its radius"),
        ("star_paper_five", five.body(), box, "sky", "TINTABLE", "all",
         "a paper star, the five-pointed one, a white mask; ten units to its radius"),
    ]


def build():
    out, entries = {}, []
    for name, body, box, category, tint, season, note in waves() + trees() + cloud() + stars():
        comment = f"{name}: {note}. Drawn by tools/assets/scene/build_scene.py; do not edit by hand."
        out[SVG_DIR / f"{name}.svg"] = pc.svg_document(body, box, PX, comment.replace("--", "-")).encode()
        out[RES / f"{name}.png"] = pc.render_body(body, box, PX)
        entries.append(measured_entry(name, out[RES / f"{name}.png"], category=category, tint=tint, season=season,
                                      notes=f"{note[0].upper() + note[1:]}. Drawn by scene/build_scene.py."))
    out[REGISTRY] = rendered(entries, RETIRED).encode()
    return out


def main(argv) -> int:
    res, check = "--res" in argv, "--check" in argv
    out = build()
    if check:
        stale = [p for p, data in out.items() if not same_output(p, data)]
        stale += [p for n in RETIRED for p in (SVG_DIR / f"{n}.svg", RES / f"{n}.png") if p.exists()]
        for p in stale:
            print(f"stale: {p.relative_to(REPO)}")
        return 1 if stale else 0
    for p, data in out.items():
        if (p.parent == RES and not res) or (p == REGISTRY and "--registry" not in argv):
            continue
        p.write_bytes(data)
        print(f"wrote {p.relative_to(REPO)} ({len(data)} B)")
    if res:
        for n in RETIRED:
            for p in (SVG_DIR / f"{n}.svg", RES / f"{n}.png"):
                if p.exists():
                    p.unlink()
                    print(f"removed {p.relative_to(REPO)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
