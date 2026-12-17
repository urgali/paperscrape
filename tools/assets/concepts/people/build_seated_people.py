"""The people who sit and lie, and those who walk in a swimsuit (``DESIGN_NOTES.md`` §12, decisions 136 and 137).

Drawn by the people's own hand (``build_people_concepts``, style ``relief_eyes``) and written into layers by
``tools/generate_people_layers.py`` with every other person, into ``engine/PeopleLayerTable.kt`` (``SEAT``, ``SWIM_SEAT``,
``SWIM_LIE``, ``SWIM_WALK``):

- **at the bar's tables**, sitting side on (``person_<family>_<season>_seat<pose>``, summer and winter): from the standing
  walker (frame 1) of each family and season, the body lowered onto the chair, the legs redrawn (thigh level, shin down, shoe)
  and the front arm: pose 0 a hand on the table, pose 1 the cup at the mouth;
- **under the parasols on the lake's shore**, in a swimsuit (``person_<family>_swim_seat0`` on the deckchair,
  ``person_<family>_swim_seat2`` lying on a towel, head to the left): the summer figure, the man and the boy bare-chested in
  trunks of the trousers' colour (the bottom region), the woman and the girl in the summer dress taken up to the hips (the
  top region), arms and legs of skin, barefoot, no belt;
- **on the dune**, the summer pedestrian's three steps in a swimsuit (``person_<family>_swim_walk<step>``), on the
  pedestrians' own canvas and anchor (19.5, 84), trimmed with them.

The pieces keep the region names of the people (``L1``, ``L2``, ``A1``, ``Hd1``, ``F0``, ``F1``); a piece repainted in skin
takes the suffix ``N``, the skin region's (``build_people_concepts._PIECE_REGION``), so the skin, the hair, the shirt and the
trousers take their colours as the pedestrians do (``PeopleColours``).

The drawings are the ones of decisions 136 and 137, pixel for pixel: round tables, striped parasols and deckchairs, the
people under them in swimsuits.
"""
from __future__ import annotations

import math

import build_people_concepts as bpc

#: Where the chair is and the feet stand on the seated canvas (52 x 85 units), before the trim.
SEAT_ANCHOR = (20.0, 81.0)

#: The lying figure's middle and the towel under it on its canvas (96 x 40 units), before the trim.
LIE_ANCHOR = (50.0, 36.0)

CHAIR_WIDTH = 52  # units: the thigh and the forward arm reach past the walker's 41

_TOP_PIECES = ("B", "sh", "A0", "A1", "A1b")
_ARM_PIECES = ("A0", "A1", "A1b")
_BOTTOM_PIECES = ("L1", "L2")


def region_bases(kind: str, season: str) -> dict:
    """The people's own [bpc.region_bases], and the swimsuit's: no shirt for him, no trousers for her."""
    if season != "swim":
        return bpc.region_bases(kind, season)
    b = bpc.region_bases(kind, "summer")
    if kind in ("man", "boy"):
        b[bpc.REGION_TOP] = None
    else:
        b[bpc.REGION_BOTTOM] = None
    return b


def skin_shade(kind: str, t: float) -> str:
    """The skin moved [t] towards DARK, or the nearest t (by hundredths) whose rounding the layers' check accepts."""
    if t <= 0.0:
        return bpc.SKIN[kind]
    for d in (0.0, 0.01, -0.01, 0.02, -0.02, 0.03, -0.03, 0.04, -0.04, 0.05, -0.05):
        c = bpc.shade(bpc.SKIN[kind], round(t + d, 2))
        try:
            bpc.shade_weight(c, bpc.SKIN[kind])
            return c
        except SystemExit:
            continue
    raise SystemExit(f"no shade of {bpc.SKIN[kind]} near {t}")


def _to_skin(p, kind: str, base: str) -> None:
    """A piece painted a shade of [base] repainted the same shade of skin, and moved into the skin region."""
    w = bpc.shade_weight(p.fill, base) if base else 1.0
    p.fill = skin_shade(kind, 1.0 - w)
    p.piece = p.piece + "N"


def swim_parts(parts, kind: str, hip_y: float) -> list:
    """The summer figure's parts in a swimsuit: see the module's doc. [hip_y] is where the legs start."""
    gar = bpc.SUMMER[kind]
    out = []
    for p in parts:
        if p.piece.endswith("belt"):
            continue
        if p.piece.endswith(("F0", "F1")):
            far = p.piece.endswith("F0")
            p.fill = skin_shade(kind, 0.14) if far else bpc.SKIN[kind]
            p.piece = p.piece + "N"
        elif kind in ("man", "boy") and p.piece.endswith(_TOP_PIECES):
            _to_skin(p, kind, gar["top"])
        elif kind in ("man", "boy") and p.piece.endswith(_BOTTOM_PIECES):
            _to_skin(p, kind, gar["bottom"])
        elif p.piece.endswith(_ARM_PIECES):
            _to_skin(p, kind, gar["top"])
        elif p.piece.endswith("B") and kind in ("woman", "girl"):
            # The dress taken up to the hips: a swimsuit.
            p.points = [(x, min(y, hip_y + 3.0)) for x, y in p.points]
        out.append(p)
    return out


def trunks(s, kind: str, x0: float, x1: float, y0: float, y1: float, seed: str) -> None:
    """His bathing trunks, in the trousers' colour (the bottom region): a band over the hips."""
    s.add(bpc.cut([(x0, y0), (x1, y0 + 0.5), (x1, y1), (x0, y1)], seed + "tL1"), bpc.SUMMER[kind]["bottom"])


def seated(kind: str, season: str, pose: int):
    swim = season == "swim"
    w = bpc.walker_relief(kind, "summer" if swim else season, 1)
    adult = bpc.ADULT[kind]
    gar = (bpc.SUMMER if season in ("summer", "swim") else bpc.WINTER)[kind]
    skin = bpc.SKIN[kind]
    leg_col = gar["bottom"] or skin
    seed = f"person_{kind}_{season}_seat{pose}"
    s = bpc.Sprite(seed, CHAIR_WIDTH, 85)
    cx, ground = SEAT_ANCHOR
    legs = [p for p in w.parts if p.piece.endswith(("L1", "L2", "F0", "F1"))]
    hip_old = min(y for p in legs if p.piece.endswith(("L1", "L2")) for _, y in p.points) + 2
    shin = 15.0 if adult else 11.0
    thigh = 19.0 if adult else 14.0
    leg_w = 6.5 if adult else 5.5
    if pose == 2:
        # Lying under the parasol on a towel: the standing figure turned a quarter, head to the left.
        if swim:
            w.parts = swim_parts(w.parts, kind, hip_old)
            if kind in ("man", "boy"):
                lx = [x for p in w.parts if p.piece.endswith(("L1N", "L2N")) for x, y in p.points if y < hip_old + 6]
                t = bpc.Sprite(seed, 1, 1)
                trunks(t, kind, min(lx) - 0.5, max(lx) + 0.5, hip_old - 4.0, hip_old + (9.0 if adult else 7.0), seed)
                # Over the legs, under the arm that hangs in front of the hip.
                at = max(i for i, p in enumerate(w.parts) if p.piece.endswith(("L1N", "L2N"))) + 1
                w.parts[at:at] = t.parts
        return lying(w, kind, season, seed)
    hip = ground - shin - 2
    drop = hip - hip_old
    # The back arm (A0, Hd0) and the front arm (A1, Hd1) are redrawn; the rest comes down onto the chair.
    keep = [p for p in w.parts if p not in legs and p.opacity is None and not p.piece.endswith(("A0", "Hd0", "A1", "Hd1"))]
    shoulder = None
    for p in w.parts:
        if p.piece.endswith("A1"):
            shoulder = min(y for _, y in p.points) - 2 + drop
    # The far leg behind the body, darker and a little back; the near one in front of the coat's hem.
    def leg(i, dx, dy, col):
        kx = cx + thigh + dx
        s.add(bpc.cut([(cx - 4 + dx, hip - leg_w / 2 + dy), (kx + 1, hip - leg_w / 2 + dy), (kx + 2.5, hip + leg_w / 2 + dy),
                       (cx - 4 + dx, hip + leg_w / 2 + dy)], seed + f"L{i + 1}"), col)
        s.add(bpc.cut(bpc.quad(kx - 1.5, hip + dy, leg_w - 0.5, kx - 1.0, ground - 1 + dy * 0.3, leg_w - 1), seed + f"kL{i + 1}"), col)
        s.add(bpc.cut(bpc.oval(kx + 1.5, ground - 0.5 + dy * 0.3, 5.0, 2.6, 10), seed + f"F{i}", 0.25),
              gar["shoe"] if i else bpc.shade(gar["shoe"], 0.14))
    leg(0, -2.5, -1.0, bpc.shade(leg_col, 0.14))
    for p in keep:
        p.points = [(x, y + drop) for x, y in p.points]
        s.parts.append(p)
    leg(1, 0.0, 0.0, leg_col)
    if swim:
        s.parts = swim_parts(s.parts, kind, hip)
        if kind in ("man", "boy"):
            trunks(s, kind, cx - 6.0, cx + thigh * 0.45, hip - leg_w / 2 - 4.0, hip + leg_w / 2 + 0.5, seed)
    if w.head is not None:
        hx, hy, rx, ry = w.head
        s.head = (hx, hy + drop, rx, ry)
    sleeve = gar["top"] if not swim else bpc.SKIN[kind]
    aw = 5.5 if adult else 4.5
    sx = cx + (11.5 if adult else 9.5) - 1.5
    sy = shoulder if shoulder is not None else hip - 25
    # Back arm along the body, darker.
    arm = "A0N" if swim else "A0"
    s.add(bpc.cut(bpc.quad(sx - 4, sy + 2, aw, sx - 2, sy + 2 + (18 if adult else 13), aw - 0.5), seed + arm), skin_shade(kind, 0.16) if swim else bpc.shade(sleeve, 0.16))
    elbow = (sx + 1, sy + (12 if adult else 9))
    if pose == 0:
        hand = (sx + (14 if adult else 11), elbow[1] + 1)
    else:
        hand = (sx + (8 if adult else 6), sy - (2 if adult else 1))
    s.add(bpc.cut(bpc.quad(sx, sy + 2, aw, elbow[0], elbow[1], aw - 0.5), seed + ("A1N" if swim else "A1")), sleeve)
    s.add(bpc.cut(bpc.quad(elbow[0], elbow[1], aw - 0.5, hand[0], hand[1], aw - 1), seed + ("A1bN" if swim else "A1b")), sleeve)
    s.add(bpc.cut(bpc.oval(hand[0], hand[1], 3.2, 3.2, 10), seed + "Hd1", 0.25), skin)
    if pose == 1:
        # The cup in the hand: drawn bigger than life (7 x 6 units, about 2.5 px on the BV6600) or it would not read.
        cxu, cyu = hand[0] + 2.0, hand[1] - 3.5
        s.add(bpc.cut([(cxu - 3, cyu - 3), (cxu + 3.5, cyu - 3), (cxu + 3, cyu + 3), (cxu - 2.5, cyu + 3)], seed + "cup", 0.15), bpc.CREAM)
    return s


def lying(w, kind: str, season: str, seed: str):
    """On a towel, on the back: the walker, legs as they stand, turned a quarter turn about its middle (head left)."""
    s = bpc.Sprite(seed, 96, 40)
    keep = [p for p in w.parts if p.opacity is None]
    ang = -math.pi / 2  # head to the left
    ox, oy = 20.0, 50.0
    for p in keep:
        pts = []
        for x, y in p.points:
            dx, dy = x - ox, y - oy
            rx = dx * math.cos(ang) - dy * math.sin(ang)
            ry = dx * math.sin(ang) + dy * math.cos(ang)
            pts.append((rx + 48 + 4, ry + 24))
        p.points = pts
        s.parts.append(p)
    if w.head is not None:
        hx, hy, rx_, ry_ = w.head
        dx, dy = hx - ox, hy - oy
        s.head = (dx * math.cos(ang) - dy * math.sin(ang) + 52, dx * math.sin(ang) + dy * math.cos(ang) + 24, ry_, rx_)
    return s


def swim_walker(kind: str, frame: int):
    """The summer pedestrian's step [frame] in a swimsuit (see the module's doc)."""
    w = bpc.walker_relief(kind, "summer", frame)
    legs = [p for p in w.parts if p.piece.endswith(("L1", "L2"))]
    hip = min(y for p in legs for _, y in p.points) + 2
    w.parts = swim_parts(w.parts, kind, hip)
    if kind in ("man", "boy"):
        lx = [x for p in w.parts if p.piece.endswith(("L1N", "L2N")) for x, y in p.points if y < hip + 6]
        t = bpc.Sprite("t", 1, 1)
        trunks(t, kind, min(lx) - 0.5, max(lx) + 0.5, hip - 4.0, hip + (9.0 if bpc.ADULT[kind] else 7.0), f"person_{kind}_swim_walk{frame}")
        at = max(i for i, p in enumerate(w.parts) if p.piece.endswith(("L1N", "L2N"))) + 1
        w.parts[at:at] = t.parts
    w.name = f"person_{kind}_swim_walk{frame}"
    return w


def shapes(style: str) -> tuple[list, list]:
    """The seated and lying shapes, and the swimsuit walkers, untrimmed: (on their own canvases, on the walkers' canvas)."""
    seated_shapes = []
    for kind in bpc.KINDS:
        for season in ("summer", "winter"):
            for pose in (0, 1):
                seated_shapes.append(bpc.faced(seated(kind, season, pose), style))
        for pose in (0, 2):
            seated_shapes.append(bpc.faced(seated(kind, "swim", pose), style))
    walkers = [bpc.faced(swim_walker(kind, frame), style) for kind in bpc.KINDS for frame in range(3)]
    return seated_shapes, walkers
