#!/usr/bin/env python3
"""The cars and the bus: a small car of two papers, its people seated at 90 % of a pedestrian (decisions 121 and
122).

The family of decisions 121 and 122: every vehicle but the fire engine is cut from **two papers, each over its under-paper**,
as the sleigh and the houses are -- a white cabin (the upper paper) over a light grey slab (the lower paper, with a darker
rocker band along its foot) -- and the panes cut through both. Both papers are one **greyscale mask** the renderer tints
with the car's colour, so the cabin reads a shade lighter than the slab. A real small car: a low roof, a short cabin, a
long bonnet and boot; the people seated in it at [SEATED_SHARE] of a pedestrian, scaled about the seats' centre on the
sill, the sill 3.5 units lower than a full-size occupant's, so the door covers their shoulders up to the jaw and their
heads stand where the glass leaves the air above them.

Three bodies (nose to tail 92, 108 and 124 units, the wheels as [PLANS] places them) and the bus, 210 units: one plan
each, written by one function so the four share every rule.

It writes, from one run (and, with ``--res``, the seventeen PNGs rendered from the SVGs):

* ``sources/svg/car_body_{compact,saloon,estate}.svg`` and ``bus_body.svg`` -- the two papers, tintable masks;
* ``sources/svg/car_window_{compact,saloon,estate}.svg`` and ``bus_window.svg`` -- the glass, fixed art: a pane a
  little larger than its hole, a darker band along its top;
* ``sources/svg/car_body_{compact,saloon,estate}_snow.svg`` and ``bus_body_snow.svg`` -- the snow on the roof under the
  winter palette (decision 116), fixed art in the roof snow's three tones;
* ``sources/svg/car_frames_{compact,saloon,estate}.svg`` -- the cream frame round every pane of each car, fixed art;
* ``sources/svg/vehicle_wheel.svg`` and ``vehicle_wheel_fire_truck.svg`` -- a wheel of each size, fixed art the renderer
  turns with the road;
* ``app/.../engine/VehicleShapeTable.kt`` -- the ambulance (decision 121: a van with its roof
  raised, a cab for one person, and short, 120 x 59): a
  high-roof white van **drawn by the renderer from flat shapes**, no drawing of its own -- its outline, its windscreen,
  the rectangles of its cab, box, band and cross, its roof bar and wheels, all in the cars' units; and where each blits, the panes the cream frames go round, the belt the door
  is redrawn from over the shoulders, the roof the light bar and the sign stand on, the lamps, the bumpers, the wheels.

The bus's cream frames and the paper bumpers are drawn by the renderer from that table (`SceneObjectRenderer.drawCar`):
shapes of a flat colour, no memory.

``--registry`` rewrites the seventeen sprites' rows of ``sources/sprites.json``, measured off the PNGs (`registry_rows.py`).
``--check`` writes nothing and fails, naming every stale file, unless every file this writes is what it draws
(``tests/test_cars.py`` makes the same comparison).

Usage, from ``tools/assets`` with the venv's interpreter:

    python vehicles/build_cars.py [--res] [--registry] [--check]
"""
from __future__ import annotations

import io
import math
import sys
from pathlib import Path

import numpy as np
from PIL import Image

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parent
sys.path.insert(0, str(ASSETS))
import papercut as pc  # noqa: E402
from paperscrape_assets.raster import same_output  # noqa: E402
from registry_rows import REGISTRY, measured_entry, rendered  # noqa: E402

REPO = ASSETS.parent.parent
SVG_DIR = ASSETS / "sources" / "svg"
RES = REPO / "app" / "src" / "main" / "res" / "drawable-nodpi"
TABLE = REPO / "app" / "src" / "main" / "kotlin" / "com" / "paperscrape" / "livewallpaper" / "engine" / "VehicleShapeTable.kt"
PX = 3  # SpriteBlitter.SPRITE_PIXELS_PER_UNIT

#: The road under the wheels, in the vehicle's units (`SceneObjectRenderer.VEHICLE_GROUND_Y_UNITS`).
GROUND = 37.0
#: The share of a pedestrian a seated person is drawn at: 90 % (decision 122).
SEATED_SHARE = 0.9
#: The full-size occupant's seats and sill, the numbers `SceneObjectRenderer.CAR_HEAD_X_UNITS`, `CAR_PASSENGER_X_UNITS`
#: and `CAR_SILL_Y_UNITS` start from: the seated people are scaled about their centre and moved down by [SILL_DROP].
DRIVER_X, PASSENGER_X, SILL = -7.75, 13.75, 13.0
#: How much lower than a full-size occupant's the seated people's sill is: the door covers them to the jaw.
SILL_DROP = 3.5
#: How much further back the estate's side pane reaches than the cars' rear corner, in units.
ESTATE_SIDE_PANE_EXTRA = 3.6
#: The wheels' radius (decision 121).
WHEEL_R = 9.0

WHITE = "#FFFFFF"
LOWER = "#E0E0E0"
ROCKER = "#D6D6D6"
GLASS = "#B9CBD9"
#: The cream frame round every pane (`SceneObjectRenderer.CAR_FRAME_COLOUR`), half over the paper and half over the hole.
FRAME = "#F2E8D2"
FRAME_W = 1.1
#: The wheel: a disc of ink, a smaller disc of cream card, and a cut across the card (the renderer turns it with the road).
TYRE, HUB = "#2B2A33", "#EDE3CC"
HUB_RATIO, CUT_HUB_SHARE, CUT_HALF_W = 0.46, 0.8, 1.15
#: The fire engine's wheel radius (`SceneObjectRenderer.FIRE_TRUCK_WHEEL_RADIUS_UNITS`).
FIRE_TRUCK_WHEEL_R = 11.0
GLASS_SHADE = "#8FA4B5"
SNOW_UNDER, SNOW_MAIN, SNOW_SHADE = "#9FB0BD", "#FFFFFF", "#DDE7EF"

#: The plans: nose, tail, front and rear wheel, and how far the seats sit from the family's (the cabin's own offset).
PLANS = {
    "compact": (-47, 45, -30, 30, 2.0),
    "saloon": (-55, 53, -37, 37, 0.0),
    "estate": (-63, 61, -41, 40, 1.0),
}
BUS_PLAN = (-105, 105, -74, 70)
#: The bus's roof: 61 units from it to the road (the size table's row, decision 123).
BUS_ROOF = -24.0
#: The bus's side windows' left edges, each 26 units wide, behind the windscreen.
BUS_WINDOWS = (-72, -40, -8, 24, 56)

NOTES = {
    "body": "two papers over their under-papers, a white cabin over a light grey slab with a rocker band, the panes cut through both; a tintable mask",
    "window": "the glass: a pane a little larger than its hole, a darker band along its top; fixed art",
    "snow": "the snow on the roof under the winter palette (decision 116), fixed art in the roof snow's three tones",
    "frames": "the cream frame round every pane, half over the paper and half over the hole; fixed art",
    "wheel": "a wheel: a disc of ink, a smaller disc of cream card and a cut across it, turned by the renderer with the road; fixed art",
}


def arc(cx, cy, r, a0, a1, n):
    return [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * k / n)),
             cy + r * math.sin(math.radians(a0 + (a1 - a0) * k / n))) for k in range(n + 1)]


def slab_foot(x0, wf, wr):
    """The lower paper's foot: flat at 29.5, the wheel arches cut up into it."""
    wy = GROUND - WHEEL_R
    base = [(x0 + 3.5, 29.5)]
    for wx in (wf, wr):
        base += [(wx - WHEEL_R - 2.6, 29.5)] + arc(wx, wy + 0.4, WHEEL_R + 1.7, 180, 360, 8) + [(wx + WHEEL_R + 2.6, 29.5)]
    return base


def car(name):
    """One body's plan: its two papers, its panes and the points the renderer reads."""
    x0, x1, wf, wr, s = PLANS[name]
    k = SEATED_SHARE
    c = 3.0 + s                                 # the seats' centre
    sill = SILL + SILL_DROP
    belt = sill - 4.0 * k                       # the door to the jaw
    top = sill - 25.0 * k                       # the glass 25 x k above the sill: the air above the heads
    roof = top - 3.6
    hx, px_ = c + (DRIVER_X - 3.0) * k, c + (PASSENGER_X - 3.0) * k
    pa0, pa1 = c - 2.0, c + 1.0                 # the pillar between the two side panes
    gtf, gtr = hx - 8.5, px_ + 8.5              # the glass's top front and rear corners
    gbf = gtf - 16.0                            # the windscreen's foot
    front = [(gbf, belt), (gtf, top), (pa0, top), (pa0, belt)]
    if name == "compact":
        panes = [front, [(pa1, top), (gtr, top), (gtr + 9, belt - 1.5), (gtr + 9, belt), (pa1, belt)]]
        back = [(gtr + 2.4, roof), (gtr + 4.8, roof + 1.5), (x1 - 1.5, belt - 1.0), (x1 - 1.5, belt + 1.5)]
    elif name == "saloon":
        panes = [front, [(pa1, top), (gtr, top), (gtr + 8, belt), (pa1, belt)]]
        back = [(gtr + 2.4, roof), (gtr + 4.8, roof + 1.5), (gtr + 12.5, belt - 1.0), (gtr + 12.5, belt + 1.5)]
    else:
        # The estate's side pane reaches [ESTATE_SIDE_PANE_EXTRA] past the cars' rear corner: its rear pillar is upright,
        # and the widest seated bust needs 15 % of a head of glass behind it (decision 122).
        gtr += ESTATE_SIDE_PANE_EXTRA
        q0 = gtr + 3.0
        panes = [front, [(pa1, top), (gtr, top), (gtr, belt), (pa1, belt)],
                 [(q0, top), (x1 - 12, top), (x1 - 7, belt - 4), (x1 - 7, belt), (q0, belt)]]
        back = [(x1 - 9, roof), (x1 - 6.5, roof + 1.5), (x1 - 1.0, belt - 1.0), (x1 - 1.0, belt + 1.5)]
    cabin = [(gbf - 3.4, belt + 1.5), (gtf - 2.4, roof + 1.4), (gtf + 0.6, roof)] + back
    slab = slab_foot(x0, wf, wr) + [(x1 - 3.5, 29.5), (x1 - 0.2, 26.5), (x1 + 0.3, belt + 3.5)] + \
        arc(x1 - 4, belt + 3.5, 4, 0, -90, 3)[1:] + [(gbf + 2, belt - 1.2), (x0 + 6, belt + 1.5)] + \
        arc(x0 + 5, belt + 5.5, 4.2, 255, 180, 3)[1:] + [(x0 - 0.5, 26.5)]
    return dict(name=name, x0=x0, x1=x1, wf=wf, wr=wr, seat=s, sill=sill, belt=belt, top=top, roof=roof, panes=panes,
                papers=[("cabin", cabin, WHITE), ("slab", slab, LOWER)], roof_pts=cabin,
                lamp_front=(x0 - 0.8, belt + 3.0), lamp_rear=(x1 - 3.0, belt + 1.5), bumper=(23.5, 28.5),
                livery_y=belt + 2.0)


def bus():
    """The bus's plan: a long box with a raked windscreen, five side windows."""
    x0, x1, wf, wr = BUS_PLAN
    k = SEATED_SHARE
    sill = SILL + SILL_DROP
    belt, top = sill - 4.0 * k, sill - 25.0 * k
    panes = [[(-103.5, belt), (-98, -17.0), (-80, -17.0), (-80, belt)]] + \
            [[(a, top), (a + 26, top), (a + 26, belt), (a, belt)] for a in BUS_WINDOWS]
    cabin = [(-105.2, belt + 1.5), (-100, BUS_ROOF + 3.5), (-96, BUS_ROOF), (100.5, BUS_ROOF), (104, BUS_ROOF + 3),
             (104.8, belt + 1.5)]
    slab = slab_foot(x0, wf, wr) + [(x1 - 3, 29.5), (x1 + 0.3, 26), (x1 + 0.3, belt - 1.2), (x0 - 0.3, belt - 1.2),
                                        (x0 - 0.5, 26)]
    return dict(name="bus", x0=x0, x1=x1, wf=wf, wr=wr, seat=0.0, sill=sill, belt=belt, top=top, roof=BUS_ROOF, panes=panes,
                papers=[("cabin", cabin, WHITE), ("slab", slab, LOWER)], roof_pts=cabin,
                lamp_front=(x0 - 0.8, belt + 3.0), lamp_rear=(x1 - 3.0, belt + 2.0), bumper=(23.5, 28.5),
                livery_y=belt + 2.0)


def body_sheet(g):
    s = pc.Sheet()
    cuts = {pname: pc.cut(pts, f"vehicle_{g['name']}_{pname}", 0.22) for pname, pts, _ in g["papers"]}
    for pname, pts, colour in g["papers"]:
        s.relief(cuts[pname], colour, drop=(1.6, 1.8), k=0.72)
        if pname == "slab":
            s.clip("slab", [cuts["slab"]])
            s.add([(g["x0"] - 2, 24.0), (g["x1"] + 2, 24.0), (g["x1"] + 2, 31.0), (g["x0"] - 2, 31.0)], ROCKER, "slab")
    return s


def frame_of(g):
    xs = [p[0] for _, pts, _ in g["papers"] for p in pts]
    ys = [p[1] for _, pts, _ in g["papers"] for p in pts]
    return (math.floor(min(xs)) - 2, math.floor(min(ys)) - 2, math.ceil(max(xs) - min(xs)) + 6,
            math.ceil(max(ys) - min(ys)) + 6)


def render_body(g):
    s = body_sheet(g)
    holes = "".join(f'<path d="{pc.d(p)}" fill="black"/>' for p in g["panes"])
    inner = ['<mask id="m"><rect x="-300" y="-300" width="600" height="600" fill="white"/>' + holes + "</mask>",
             '<g mask="url(#m)">'] + s.body() + ["</g>"]
    return inner, pc.content_box(s.body(), frame_of(g), PX, margin=3)


def grow(poly, gr):
    cx = sum(p[0] for p in poly) / len(poly)
    cy = sum(p[1] for p in poly) / len(poly)
    out = []
    for x, y in poly:
        dx, dy = x - cx, y - cy
        n = math.hypot(dx, dy) or 1
        out.append((x + dx / n * gr * 1.4, y + dy / n * gr * 1.4))
    return out


def render_glass(g):
    s = pc.Sheet()
    for i, p in enumerate(g["panes"]):
        grown = grow(p, 0.5)
        s.add(grown, GLASS)
        s.clip(f"g{i}", [grown])
        xs = [q[0] for q in p]
        top = min(q[1] for q in p)
        s.add([(min(xs) - 3, top - 2), (max(xs) + 3, top - 2), (max(xs) + 3, top + 2.4), (min(xs) - 3, top + 2.4)],
              GLASS_SHADE, f"g{i}")
    xs = [q[0] for pn in g["panes"] for q in pn]
    ys = [q[1] for pn in g["panes"] for q in pn]
    box = (math.floor(min(xs)) - 2, math.floor(min(ys)) - 2, math.ceil(max(xs)) - math.floor(min(xs)) + 4,
           math.ceil(max(ys)) - math.floor(min(ys)) + 4)
    return s.body(), box


def render_frames(g):
    """The cream frame round every pane: one quad an edge, [FRAME_W] each side of it, as the panes' outlines give them."""
    s = pc.Sheet()
    for p in g["panes"]:
        cx = sum(q[0] for q in p) / len(p)
        cy = sum(q[1] for q in p) / len(p)
        for i in range(len(p)):
            (ax, ay), (bx, by) = p[i], p[(i + 1) % len(p)]
            nx, ny = -(by - ay), bx - ax
            n = math.hypot(nx, ny)
            nx, ny = nx / n, ny / n
            if (ax - cx) * nx + (ay - cy) * ny < 0:
                nx, ny = -nx, -ny
            w = FRAME_W
            s.add([(ax - nx * w, ay - ny * w), (bx - nx * w, by - ny * w), (bx + nx * w, by + ny * w),
                   (ax + nx * w, ay + ny * w)], FRAME)
    xs = [q[0] for pn in g["panes"] for q in pn]
    ys = [q[1] for pn in g["panes"] for q in pn]
    box = (math.floor(min(xs)) - 3, math.floor(min(ys)) - 3, math.ceil(max(xs)) - math.floor(min(xs)) + 6,
           math.ceil(max(ys)) - math.floor(min(ys)) + 6)
    return s.body(), box


def circle(r, n=72):
    return [(r * math.cos(2 * math.pi * k / n), r * math.sin(2 * math.pi * k / n)) for k in range(n)]


def render_wheel(r):
    """A wheel of radius [r] about (0, 0): the tyre, the hub, the cut across the hub, unturned."""
    s = pc.Sheet()
    s.add(circle(r), TYRE)
    hub = r * HUB_RATIO
    s.add(circle(hub), HUB)
    c = hub * CUT_HUB_SHARE
    s.add([(-c, -CUT_HALF_W), (c, -CUT_HALF_W), (c, CUT_HALF_W), (-c, CUT_HALF_W)], TYRE)
    e = math.ceil(r) + 1
    return s.body(), (-e, -e, 2 * e, 2 * e)


def roof_span(g):
    pts = g["roof_pts"]
    ry = min(p[1] for p in pts)
    roof = [p for p in pts if p[1] <= ry + 2.5]
    return min(p[0] for p in roof), max(p[0] for p in roof), ry


def render_snow(g):
    a, z, roof = roof_span(g)
    top = []
    n = 8 if z - a < 80 else 20
    for k in range(n + 1):
        x = a - 1.2 + (z - a + 2.4) * k / n
        top.append((x, roof - 3.2 - (0.9 if 0 < k < n else 0.0) + (0.6 if k % 2 else 0)))
    cap = pc.cut([(a - 2.2, roof + 1.4)] + top + [(z + 2.2, roof + 1.4), (z - 1, roof + 0.4), (a + 1, roof + 0.4)],
                 f"vehicle_{g['name']}_snow", 0.25)
    s = pc.Sheet()
    s.add(pc.move(cap, 1.0, 1.0), SNOW_UNDER)
    s.add(cap, SNOW_MAIN)
    s.clip("c", [cap])
    s.add([(a - 4, roof - 0.6), (z + 4, roof - 0.6), (z + 4, roof + 3), (a - 4, roof + 3)], SNOW_SHADE, "c")
    return s.body(), (math.floor(a) - 4, math.floor(roof) - 6, math.ceil(z) - math.floor(a) + 8, 9)


def names(g):
    base = "bus_body" if g["name"] == "bus" else f"car_body_{g['name']}"
    glass = "bus_window" if g["name"] == "bus" else f"car_window_{g['name']}"
    frames = None if g["name"] == "bus" else f"car_frames_{g['name']}"
    return base, glass, base + "_snow", frames


def f(v) -> str:
    return f"{round(float(v), 2)}f"


def build():
    """Everything this writes, as {path: bytes}, and each vehicle's numbers."""
    out, rows, entries = {}, [], []
    for g in [car(n) for n in PLANS] + [bus()]:
        body_name, glass_name, snow_name, frames_name = names(g)
        origins = {}
        for part, (sprite, (body, box)) in {
            "body": (body_name, render_body(g)),
            "glass": (glass_name, render_glass(g)),
            "snow": (snow_name, render_snow(g)),
            "frames": (frames_name, render_frames(g)),
        }.items():
            if sprite is None:
                # The bus's frames stay shapes the renderer draws: a drawing of them would take the texture memory past
                # its ceiling (decision 64).
                origins[part] = (0, 0, 0, 0)
                continue
            what = NOTES["window" if part == "glass" else part]
            comment = f"{sprite}: {what}. Drawn by tools/assets/vehicles/build_cars.py; do not edit by hand."
            out[SVG_DIR / f"{sprite}.svg"] = pc.svg_document(body, box, PX, comment.replace("--", "-")).encode()
            out[RES / f"{sprite}.png"] = pc.render_body(body, box, PX)
            origins[part] = box
            if part == "body":
                alpha = np.array(Image.open(io.BytesIO(out[RES / f"{sprite}.png"])).convert("RGBA"))[:, :, 3]
                origins["ink_bottom"] = box[1] + (int(np.nonzero(alpha.max(axis=1))[0].max()) + 1) / PX
            entries.append(measured_entry(
                sprite, out[RES / f"{sprite}.png"], category="vehicle",
                tint="TINTABLE" if part == "body" else "FIXED_ART", season="winter" if part == "snow" else "all",
                notes=f"{what[0].upper() + what[1:]}. Drawn by vehicles/build_cars.py with its blit origin in VehicleShapeTable.",
            ))
        rows.append((g, origins))
    for sprite, r in (("vehicle_wheel", WHEEL_R), ("vehicle_wheel_fire_truck", FIRE_TRUCK_WHEEL_R)):
        body, box = render_wheel(r)
        what = NOTES["wheel"]
        comment = f"{sprite}: {what}. Drawn by tools/assets/vehicles/build_cars.py; do not edit by hand."
        out[SVG_DIR / f"{sprite}.svg"] = pc.svg_document(body, box, PX, comment.replace("--", "-")).encode()
        out[RES / f"{sprite}.png"] = pc.render_body(body, box, PX)
        entries.append(measured_entry(sprite, out[RES / f"{sprite}.png"], category="vehicle", tint="FIXED_ART", season="all",
                                      notes=f"{what[0].upper() + what[1:]}. Drawn by vehicles/build_cars.py."))
    out[TABLE] = kotlin_table(rows).encode()
    out[REGISTRY] = rendered(entries).encode()
    return out, rows


# ---- the ambulance (decision 121): a high-roof van drawn by the renderer from these shapes, in the cars' units ----
AMB_NOSE, AMB_TAIL, AMB_ROOF = -60.0, 60.0, -22.0
AMB_CAB = (-29.0, -13.0)  # the cab's pane, left and right
AMB_WHEELS = (-39.0, 38.0)  # front and rear wheel centres
AMB_SHADOW_SHARE = 0.42  # the shadow's half length, a share of the van's length (the cars': about the same)
#: The paper, nose to tail round the roof: a short bonnet, a raked windscreen, the high box.
AMB_BODY = [(AMB_NOSE, 29.0), (AMB_NOSE, 13.0), (AMB_NOSE + 6, 9.0), (-45.0, 6.5), (-35.0, AMB_ROOF + 3),
            (-31.0, AMB_ROOF), (AMB_TAIL - 2, AMB_ROOF), (AMB_TAIL, AMB_ROOF + 2), (AMB_TAIL, 29.0)]
#: The under-paper: the same outline moved (1.4, 1.4), as every paper's.
AMB_UNDER_SHIFT = 1.4
#: The windscreen, a quad along the rake.
AMB_SCREEN = [(-43.5, 6.0), (-34.0, AMB_ROOF + 5), (-30.5, AMB_ROOF + 5), (-39.0, 6.0)]
#: The colour roles of [AMB_PARTS]' rectangles, in the renderer's order (`SceneObjectRenderer.AMBULANCE_COLOURS`).
AMB_ROLES = ("glass", "white", "frame", "frost", "under", "slab", "rocker", "red")
#: The rectangles drawn after the driver, (role, left, top, right, bottom), in drawing order: the door's paper over the
#: shoulders, the cream frame round the cab's pane, the box's frosted window and the sliding door's seams, the slab and
#: the rocker under the band, the red band, the thin band under the roof, the cross on the box.
AMB_PARTS = [
    ("white", AMB_CAB[0] - 1, 12.9, AMB_CAB[1] + 1, 22.0),
    ("frame", AMB_CAB[0] - 1, AMB_ROOF + 5, AMB_CAB[1] + 1, AMB_ROOF + 6.6),
    ("frame", AMB_CAB[0] - 1, 11.9, AMB_CAB[1] + 1, 13.5),
    ("frame", AMB_CAB[0] - 1, AMB_ROOF + 5, AMB_CAB[0] + 0.6, 13.5),
    ("frame", AMB_CAB[1] - 0.6, AMB_ROOF + 5, AMB_CAB[1] + 1, 13.5),
    ("frost", -4.0, AMB_ROOF + 7, 12.0, 3.0),
    ("frame", -5.0, AMB_ROOF + 6, 13.0, AMB_ROOF + 7.4),
    ("frame", -5.0, 2.2, 13.0, 3.6),
    ("under", -10.0, AMB_ROOF + 3, -9.0, 27.0),
    ("under", 18.0, AMB_ROOF + 3, 19.0, 27.0),
    ("under", AMB_TAIL - 3, AMB_ROOF + 3, AMB_TAIL - 2.2, 27.0),
    ("slab", AMB_NOSE + 1, 22.0, AMB_TAIL, 27.5),
    ("rocker", AMB_NOSE + 4, 27.5, AMB_TAIL - 1, 29.0),
    ("red", AMB_NOSE, 15.5, AMB_TAIL, 20.5),
    ("red", -28.0, AMB_ROOF + 2.2, AMB_TAIL - 1, AMB_ROOF + 4.2),
    ("red", 36.0, -13.0, 42.0, 5.0),
    ("red", 30.0, -7.0, 48.0, -1.0),
]
#: The cab's glass behind the driver: (left, top, right, bottom).
AMB_CAB_GLASS = (AMB_CAB[0], AMB_ROOF + 6, AMB_CAB[1], 12.9)
#: The bar over the cab (two blue lamps on a dark base), left and right, and the rear corner lamp's box.
AMB_BAR = (-30.0, -10.0)
AMB_REAR_LAMP = (AMB_TAIL - 9.0, AMB_TAIL - 2.0)
#: The lamps' seats, as the cars' lenses: front (x, y) and rear (x, y).
AMB_LAMP_FRONT = (AMB_NOSE - 0.8, 11.0)
AMB_LAMP_REAR = (AMB_TAIL - 3.0, 10.5)
#: The snow on its roof under the winter palette: left and right.
AMB_SNOW = (-32.0, AMB_TAIL - 1.0)
#: The paper bumpers' top and bottom (the van's stand a unit higher than the cars').
AMB_BUMPER = (22.5, 28.5)


def ambulance_lines() -> list:
    """The ambulance's rows of the table."""
    def pts(points):
        return "floatArrayOf(" + ", ".join(f"{f(x)}, {f(y)}" for x, y in points) + ")"
    under = [(x + AMB_UNDER_SHIFT, y + AMB_UNDER_SHIFT) for x, y in AMB_BODY]
    parts = ", ".join(f"{f(float(AMB_ROLES.index(r)))}, {f(l)}, {f(t)}, {f(rr)}, {f(b)}" for r, l, t, rr, b in AMB_PARTS)
    return [
        "",
        "    /**",
        "     * The ambulance (decision 121): a high-roof white van drawn by the renderer from these flat shapes, no drawing of",
        "     * its own; in the cars' units, nose at -x, the road at y 37.",
        "     */",
        f"    const val AMBULANCE_NOSE_X_UNITS = {f(AMB_NOSE)}",
        f"    const val AMBULANCE_TAIL_X_UNITS = {f(AMB_TAIL)}",
        f"    const val AMBULANCE_LENGTH_UNITS = {f(AMB_TAIL - AMB_NOSE)}",
        f"    const val AMBULANCE_ROOF_Y_UNITS = {f(AMB_ROOF)}",
        f"    const val AMBULANCE_UNITS_TALL = {f(GROUND - AMB_ROOF)}",
        f"    const val AMBULANCE_WHEEL_FRONT_X_UNITS = {f(AMB_WHEELS[0])}",
        f"    const val AMBULANCE_WHEEL_REAR_X_UNITS = {f(AMB_WHEELS[1])}",
        f"    const val AMBULANCE_SHADOW_HALF_LENGTH_UNITS = {f(round(AMB_SHADOW_SHARE * (AMB_TAIL - AMB_NOSE), 4))}",
        f"    const val AMBULANCE_CAB_LEFT_X_UNITS = {f(AMB_CAB[0])}",
        f"    const val AMBULANCE_CAB_RIGHT_X_UNITS = {f(AMB_CAB[1])}",
        f"    const val AMBULANCE_BAR_LEFT_X_UNITS = {f(AMB_BAR[0])}",
        f"    const val AMBULANCE_BAR_RIGHT_X_UNITS = {f(AMB_BAR[1])}",
        f"    const val AMBULANCE_REAR_LAMP_LEFT_X_UNITS = {f(AMB_REAR_LAMP[0])}",
        f"    const val AMBULANCE_REAR_LAMP_RIGHT_X_UNITS = {f(AMB_REAR_LAMP[1])}",
        f"    const val AMBULANCE_SNOW_LEFT_X_UNITS = {f(AMB_SNOW[0])}",
        f"    const val AMBULANCE_SNOW_RIGHT_X_UNITS = {f(AMB_SNOW[1])}",
        f"    const val AMBULANCE_BUMPER_TOP_Y_UNITS = {f(AMB_BUMPER[0])}",
        f"    const val AMBULANCE_BUMPER_BOTTOM_Y_UNITS = {f(AMB_BUMPER[1])}",
        "    /** The lamps' seats: front x, y, rear x, y. */",
        f"    val AMBULANCE_LAMPS = floatArrayOf({f(AMB_LAMP_FRONT[0])}, {f(AMB_LAMP_FRONT[1])}, {f(AMB_LAMP_REAR[0])}, {f(AMB_LAMP_REAR[1])})",
        "    /** The cab's glass behind the driver: left, top, right, bottom. */",
        "    val AMBULANCE_CAB_GLASS = floatArrayOf(" + ", ".join(f(v) for v in AMB_CAB_GLASS) + ")",
        "    /** The paper's outline, x, y pairs, and its under-paper's. */",
        f"    val AMBULANCE_BODY = {pts(AMB_BODY)}",
        f"    val AMBULANCE_UNDER = {pts(under)}",
        "    /** The windscreen, x, y pairs. */",
        f"    val AMBULANCE_SCREEN = {pts(AMB_SCREEN)}",
        "    /**",
        "     * The rectangles drawn after the driver, five floats each: the colour's role (" + ", ".join(f"{i} {r}" for i, r in enumerate(AMB_ROLES)) + "),",
        "     * left, top, right, bottom.",
        "     */",
        f"    val AMBULANCE_PARTS = floatArrayOf({parts})",
    ]


def kotlin_table(rows) -> str:
    def arr(key):
        return "floatArrayOf(" + ", ".join(f(v) for v in key) + ")"

    lines = [
        "package com.paperscrape.livewallpaper.engine",
        "",
        "/**",
        " * Where every part of the cars and the bus stands, in the vehicle's units (nose at -x, the road at y 37), written by",
        " * `tools/assets/vehicles/build_cars.py` from the drawings it draws (decisions 121 to 123): do not edit by hand, run the",
        " * generator. Each array holds one value a body, in [CarShell]'s order -- the compact, the saloon, the estate, the bus.",
        " */",
        "internal object VehicleShapeTable {",
        "    /** The share of a pedestrian a seated person is drawn at (decision 122). */",
        f"    const val SEATED_SHARE = {f(SEATED_SHARE)}",
        "",
        "    /** How much lower than a full-size occupant's the seated people's sill is, in units. */",
        f"    const val SILL_DROP_UNITS = {f(SILL_DROP)}",
        "",
        "    /** The wheels' radius, in units. */",
        f"    const val WHEEL_RADIUS_UNITS = {f(WHEEL_R)}",
        "",
    ]
    fields = [
        ("BODY_X_UNITS", "the body sprite's blit origin: its SVG viewBox minimum", lambda g, o: o["body"][0]),
        ("BODY_Y_UNITS", None, lambda g, o: o["body"][1]),
        ("GLASS_X_UNITS", "the glass sprite's blit origin", lambda g, o: o["glass"][0]),
        ("GLASS_Y_UNITS", None, lambda g, o: o["glass"][1]),
        ("SNOW_X_UNITS", "the roof snow's blit origin", lambda g, o: o["snow"][0]),
        ("SNOW_Y_UNITS", None, lambda g, o: o["snow"][1]),
        ("FRAMES_X_UNITS", "the panes' cream frames' blit origin", lambda g, o: o["frames"][0]),
        ("FRAMES_Y_UNITS", None, lambda g, o: o["frames"][1]),
        ("UNITS_TALL", "roof to wheel contact", lambda g, o: GROUND - g["roof"]),
        ("INK_BOTTOM_Y_UNITS", "where the body's ink ends below: the floor a wheelless car stands on", lambda g, o: o["ink_bottom"]),
        ("LENGTH_UNITS", "nose to tail", lambda g, o: g["x1"] - g["x0"]),
        ("NOSE_X_UNITS", "the nose and the tail, where the paper bumpers stand", lambda g, o: g["x0"]),
        ("TAIL_X_UNITS", None, lambda g, o: g["x1"]),
        ("WHEEL_FRONT_X_UNITS", "the wheels' centres", lambda g, o: g["wf"]),
        ("WHEEL_REAR_X_UNITS", None, lambda g, o: g["wr"]),
        ("SEAT_OFFSET_X_UNITS", "how far this cabin's seats sit from the family's", lambda g, o: g["seat"]),
        ("BELT_Y_UNITS", "the belt: the door is redrawn from here down over the seated shoulders", lambda g, o: g["belt"]),
        ("LIVERY_Y_UNITS", "where the police stripe and the taxi's chequer stand", lambda g, o: g["livery_y"]),
        ("ROOF_Y_UNITS", "the roof's top, where the light bar and the sign stand", lambda g, o: g["roof"]),
        ("ROOF_CENTRE_X_UNITS", "the middle of the roof's flat run", lambda g, o: (roof_span(g)[0] + roof_span(g)[1]) / 2),
        ("LAMP_FRONT_X_UNITS", "where the two shared lamp lenses land", lambda g, o: g["lamp_front"][0]),
        ("LAMP_FRONT_Y_UNITS", None, lambda g, o: g["lamp_front"][1]),
        ("LAMP_REAR_X_UNITS", None, lambda g, o: g["lamp_rear"][0]),
        ("LAMP_REAR_Y_UNITS", None, lambda g, o: g["lamp_rear"][1]),
        ("BUMPER_TOP_Y_UNITS", "the paper bumpers' top and bottom", lambda g, o: g["bumper"][0]),
        ("BUMPER_BOTTOM_Y_UNITS", None, lambda g, o: g["bumper"][1]),
    ]
    for name, doc, get in fields:
        if doc:
            lines.append(f"    /** {doc[0].upper() + doc[1:]}. */")
        lines.append(f"    val {name} = {arr([get(g, o) for g, o in rows])}")
    lines.append("")
    lines.append("    /** Each body's panes, every pane its outline (x, y pairs): the holes the cream frames go round. */")
    lines.append("    val PANES: Array<Array<FloatArray>> = arrayOf(")
    for g, _ in rows:
        panes = ", ".join("floatArrayOf(" + ", ".join(f"{f(x)}, {f(y)}" for x, y in p) + ")" for p in g["panes"])
        lines.append(f"        arrayOf({panes}),")
    lines.append("    )")
    lines.extend(ambulance_lines())
    lines.append("}")
    return "\n".join(lines) + "\n"


def main(argv) -> int:
    res, check = "--res" in argv, "--check" in argv
    out, rows = build()
    if check:
        stale = [p for p, data in out.items() if not same_output(p, data)]
        for p in stale:
            print(f"stale: {p.relative_to(REPO)}")
        return 1 if stale else 0
    for p, data in out.items():
        if (p.parent == RES and not res) or (p == REGISTRY and "--registry" not in argv):
            continue
        p.write_bytes(data)
        print(f"wrote {p.relative_to(REPO)} ({len(data)} B)")
    total = 0
    for g, o in rows:
        for part in ("body", "glass", "snow", "frames"):
            if names(g)[3] is None and part == "frames":
                continue
            w, h = o[part][2] * PX, o[part][3] * PX
            total += w * h * 4
            print(f"{names(g)[('body', 'glass', 'snow', 'frames').index(part)]}: {w} x {h} px at ({o[part][0]}, {o[part][1]}) units")
    print(f"decoded: {total} B")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
