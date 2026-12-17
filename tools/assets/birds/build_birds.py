#!/usr/bin/env python3
"""The birds of the sky: the swallow seen from the side, in six poses of its flight (decision 107),
and the settings' *Birds* icon drawn from it.

Each pose is a tintable mask (`TINTABLE`, `CANVAS_PIXELS`: a pixel of the drawing is a pixel of the screen) 57 x 54 px,
the bird's middle about the canvas's middle ([CX], [CY]), facing RIGHT -- the renderer mirrors it for a bird flying left. White for what
is near, a light grey (#E3E3E3) for the far wing, #F2F2F2 for the near wing below the body; flat papers, no outline, the
cut's wobble written into the points (`cut` of the sky-and-water drawings). The near wing turns round the body's long
axis from straight up to straight down -- [POSES]: 78, 40, 8, -30 and -62 degrees, and 4 for the glide, wings held out
-- and the far wing, behind the body, shows above the back only while the wings are up, as a band at least 2 px wide
([FAR_SHOULDER], [FAR_RAISE]).

It writes ``sources/svg/bird_swallow_<pose>.svg``; with ``--res`` the six PNGs into ``res/drawable-nodpi`` and the icon,
``app/.../ui/icons/Swallow.kt``: pose [ICON_POSE]'s papers, level, fitted [ICON_SPAN] units wide from x = 1 and centred
on y = 12 in a Material icon's 24 x 24 (`SwallowIconTest` works them out again); with ``--registry`` their rows of
``sources/sprites.json``, and it takes out the retired bird ([RETIRED]). ``--check`` writes nothing and fails, naming
every stale file (``tests/test_birds.py`` makes the same comparison).

Usage, from ``tools/assets`` with the venv's interpreter:

    python birds/build_birds.py [--res] [--registry] [--check]
"""
from __future__ import annotations

import math
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parent
sys.path.insert(0, str(ASSETS))
sys.path.insert(0, str(ASSETS / "concepts" / "skywater"))
from build_skywater_concepts import cut  # noqa: E402
from paperscrape_assets import raster  # noqa: E402
from paperscrape_assets.raster import same_output  # noqa: E402
from registry_rows import REGISTRY, measured_entry, rendered  # noqa: E402

REPO = ASSETS.parent.parent
SVG_DIR = ASSETS / "sources" / "svg"
RES = REPO / "app" / "src" / "main" / "res" / "drawable-nodpi"
ICON_KT = REPO / "app" / "src" / "main" / "kotlin" / "com" / "paperscrape" / "livewallpaper" / "ui" / "icons" / "Swallow.kt"

WHITE = "#FFFFFF"
NEAR2 = "#F2F2F2"
FAR = "#E3E3E3"

#: A bird the app does not draw (the swallow seen from below, one drawing flapped by mirroring): its files and its row go.
RETIRED = ["bird_body"]

#: The canvas, in px: whole multiples of the sprite grid's 3 px (`SpriteGeometryTest`).
W, H = 57, 54

#: The bird's middle on the canvas, in px: half a pixel right of the canvas's middle and a pixel below it, which the
#: renderer centres on the flight point.
CX, CY = 29.0, 28.0

#: The near wing's angle round the body's long axis, a pose each, in degrees: 90 straight up, 0 level (pointing at the
#: eye), -90 straight down. Poses 0 to 4 are the beat, up to down; pose 5 the glide, wings held out.
POSES = [78, 40, 8, -30, -62, 4]

#: The wing: its length and chord in px, and how far back its tip sweeps.
LENGTH, CHORD, SWEEP = 25.0, 9.0, 0.45

#: A wing's outline along its axis: u from the shoulder (0) to the tip (1), v across, + on the leading (front) edge, in
#: fractions of the wing's length and chord -- a slim sickle.
WING_SICKLE = [(0.0, 0.50), (0.22, 0.58), (0.45, 0.50), (0.68, 0.32), (0.86, 0.14), (1.0, 0.0), (0.84, -0.05),
               (0.62, -0.16), (0.40, -0.30), (0.18, -0.44), (0.0, -0.50)]

#: The far wing: its shoulder from the near one's, in px, and how much higher it is raised, in degrees: this far forward
#: and this high it shows as a band 2 to 3 px wide, thinner only at its tip; nearer the near wing, in poses 0 and 1, it
#: would be a strip a pixel wide along the near wing's leading edge (the 2-px rule, `tests/test_birds.py`).
FAR_SHOULDER = (3.2, -1.0)
FAR_RAISE = 18

#: The icon: the pose its papers are taken from (wings half raised) and how wide it stands in the icon's 24 units.
ICON_POSE = 1
ICON_SPAN = 22.0


def poly(points, fill, seed, amp=0.25):
    pts = cut(points, seed, amp)
    return '<polygon points="' + " ".join(f"{x:.2f},{y:.2f}" for x, y in pts) + f'" fill="{fill}"/>'


def svg(parts, comment):
    body = "\n".join(parts)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">\n'
            f'<!-- {comment} -->\n{body}\n</svg>\n')


def side_wing(shoulder, length, chord, angle, seed, fill):
    """A wing from ``shoulder`` turned ``angle`` degrees round the body's long axis, seen from the side: its tip goes up
    or down by length * sin(angle) and back by [SWEEP], so a level wing, pointing at the eye, shows only a short paper
    along the back. The leading edge is always towards the front (+x) or, level, upwards."""
    a = math.radians(angle)
    tx, ty = -SWEEP, -math.sin(a)
    n0 = math.hypot(tx, ty)
    d = (tx / n0, ty / n0)
    n = (-d[1], d[0])
    if n[0] < -1e-6 or (abs(n[0]) < 0.2 and n[1] > 0):
        n = (-n[0], -n[1])
    L = length * max(n0, 0.42)
    pts = [(shoulder[0] + d[0] * u * L + n[0] * v * chord, shoulder[1] + d[1] * u * L + n[1] * v * chord) for u, v in WING_SICKLE]
    return poly(pts, fill, seed)


def body_parts(cx, cy, k):
    """The slim body with its short beak, and the deep forked tail."""
    tail = [(cx - 8, cy - 1.0), (cx - 20, cy - 4.6), (cx - 25, cy - 5.4), (cx - 17, cy - 1.4), (cx - 21, cy + 2.6),
            (cx - 26, cy + 3.4), (cx - 15, cy + 1.6), (cx - 8, cy + 1.6)]
    body = [(cx - 10, cy - 0.4), (cx - 4, cy - 2.6), (cx + 3, cy - 3.4), (cx + 8, cy - 3.8), (cx + 11.5, cy - 3.2),
            (cx + 13.4, cy - 1.8), (cx + 16.4, cy - 1.0), (cx + 13.4, cy - 0.2), (cx + 11.0, cy + 1.6),
            (cx + 5, cy + 3.0), (cx - 3, cy + 2.6), (cx - 9, cy + 1.6)]
    # The seeds ("u1...") are the scissors' wobble of these papers: another seed would move every edge.
    return [poly(tail, WHITE, f"u1t{k}"), poly(body, WHITE, f"u1b{k}")]


def pose(k):
    """Pose [k]: the far wing (wings up only), the tail and the body, the near wing."""
    cx, cy = CX, CY
    near = POSES[k]
    sh = (cx + 2.0, cy - 2.2)
    parts = []
    if near > 15:
        parts.append(side_wing((sh[0] + FAR_SHOULDER[0], sh[1] + FAR_SHOULDER[1]), LENGTH * 0.86, CHORD * 0.85,
                               near + FAR_RAISE, f"u1f{k}", FAR))
    parts += body_parts(cx, cy, k)
    parts.append(side_wing(sh, LENGTH, CHORD, near, f"u1n{k}", WHITE if near > -10 else NEAR2))
    return svg(parts, f"bird_swallow_{k}: the swallow seen from the side, near wing {near} deg. "
                      f"Drawn by tools/assets/birds/build_birds.py; do not edit by hand.")


def icon_kotlin(svg_text: str) -> str:
    """`Swallow.kt`: the papers of [svg_text] in their order, fitted [ICON_SPAN] wide from x = 1, centred on y = 12."""
    import re
    papers = [[tuple(map(float, p.split(","))) for p in m.split()] for m in re.findall(r'points="([^"]+)"', svg_text)]
    xs = [x for p in papers for x, _ in p]
    ys = [y for p in papers for _, y in p]
    k = ICON_SPAN / (max(xs) - min(xs))
    cy = (max(ys) + min(ys)) / 2
    paths = []
    for p in papers:
        pts = [((x - min(xs)) * k + 1, (y - cy) * k + 12) for x, y in p]
        lines = [f"                moveTo({pts[0][0]:.3f}f, {pts[0][1]:.3f}f)"]
        lines += [f"                lineTo({x:.3f}f, {y:.3f}f)" for x, y in pts[1:]]
        paths.append("            materialPath {\n" + "\n".join(lines) + "\n                close()\n            }")
    return f'''package com.paperscrape.livewallpaper.ui.icons

import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * *Birds*' icon in the settings: the scene's own swallow, seen from the side with its wings half raised
 * (`tools/assets/sources/svg/bird_swallow_{ICON_POSE}.svg`), the one icon of the settings that is not Material's
 * (`DESIGN_NOTES.md` §9, "Icons", decision 107). Its {len(papers)} papers -- the far wing, the tail, the body, the near wing --
 * in one colour, as an icon is drawn, level, [SWALLOW_SPAN] wide from x = 1 and centred on y = 12 in the 24 x 24 of a
 * Material icon, so it stands as wide as its neighbours. **Generated** by `tools/assets/birds/build_birds.py` from the
 * drawing's points (`SwallowIconTest` works them out again): a redraw of the bird is a redraw of the icon.
 */
internal val Swallow: ImageVector
    get() {{
        _swallow?.let {{ return it }}
        return materialIcon(name = "PaperScrape.Swallow") {{
{chr(10).join(paths)}
        }}.also {{ _swallow = it }}
    }}

private var _swallow: ImageVector? = null

/** How wide the swallow stands in the icon's 24 units. */
internal const val SWALLOW_SPAN = {ICON_SPAN:.0f}f
'''


def build():
    out, entries = {}, []
    for k in range(len(POSES)):
        name = f"bird_swallow_{k}"
        text = pose(k)
        assert "--" not in text.split("<!--", 1)[1].split("-->", 1)[0]
        out[SVG_DIR / f"{name}.svg"] = text.encode()
        out[RES / f"{name}.png"] = raster.render_svg(text).png_bytes
        what = "the glide, wings held out" if k == 5 else f"pose {k} of the beat, the near wing at {POSES[k]} degrees"
        e = measured_entry(name, out[RES / f"{name}.png"], category="animal", tint="TINTABLE", season="all",
                           notes=f"The swallow seen from the side, facing right, {what}: a tintable mask (white near, "
                                 f"#E3E3E3 the far wing), CANVAS_PIXELS, its middle at the canvas's middle; the renderer "
                                 f"mirrors it for a bird flying left. Drawn by birds/build_birds.py.")
        e["scale"] = "CANVAS_PIXELS"
        entries.append(e)
    out[ICON_KT] = icon_kotlin(pose(ICON_POSE)).encode()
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
        if ((p.parent == RES or p == ICON_KT) and not res) or (p == REGISTRY and "--registry" not in argv):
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
