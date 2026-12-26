"""Padding and grid normalisation: the rule, and the plan it produces.

Transparent padding on a shipped sprite is decoded, held and blitted for no
visual result, and outside `EXCLUSIONS` no referenced sprite carries any
(`test_normalize` fails on one that does). Removing it is not a redraw: cropping rows and columns whose
alpha is zero changes no visible pixel. What it does change is where the bitmap's
own pixel (0,0) sits, and `SpriteBlitter` places exactly that pixel at the
caller's origin. So a crop is only correct together with a compensation at the
call site, and this module exists so that the pair is derived by one rule rather
than sprite by sprite.

The rule
--------
The **normalised content box** of a sprite is the union of the measured alpha
bounding boxes of its co-registered group, rounded outward to a multiple of
`SPRITE_PIXELS_PER_UNIT` whatever its scale convention. The sprite is cropped to that box, and its call site's
origin is compensated by ``trim / unit``.

Two parts of that need their reason recorded, because both look like details and
neither is.

**Why rounded outward, and not to the measured box.** The compensation is
``trim / unit``, and the blitter multiplies the origin by the same ``unit`` again
when it blits. Round to the measured box and a trim of, say, 17 px gives a
compensation of 5.667 units, which comes back as 17.000002 rather than 17 -- a
sub-pixel origin, resampled because the blit paint carries `FILTER_BITMAP_FLAG`.
Rounding outward keeps the compensation an exact integer, at the price of leaving
up to `unit - 1` pixels of padding. That padding is load-bearing for alignment, the
one padding a shipped sprite may keep, and it is *outward* because rounding
inward would crop artwork.

**Why the union over a group.** Some sprites are selected from a lookup table at
draw time -- the walk and carry frames, the window occupants, the car drivers -- so every
member is blitted through one origin literal. Trimming each member to its own box
would need one origin per member, which does not exist and would be a per-sprite
constant patching what one rule decides; the walk frames would jitter horizontally, since the mid-stride
`walk2` reaches further left than the others. The union is the box that keeps every member
registered against every other while still removing the padding they all share.

Sprites that share an origin *value* are not a group. `tree_canopy_oak` and
`tree_canopy_oak_snowcap` are both blitted at `TreeSpriteLayout`'s crown origin, but from
two separate call sites, so each would take its own trim and its own compensation.
A group is defined by one call site serving many sprites, not by two call sites
agreeing on a number.

What this module does not do
----------------------------
It does not touch anchors. An anchor is `placement - anchor` away from the origin;
every entry declares one today, nothing here resolves one, and nothing here changes
what a placement means. For the box-derived anchor rules the invariant
``origin == -anchor`` survives a crop untouched, because the anchor is derived from the
content box and both sides move by the same amount -- `validate` checks that
rather than taking it on trust.
"""

from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path

from .inventory import SPRITE_PIXELS_PER_UNIT, SpriteMeasurement

Box = tuple[int, int, int, int]


@dataclass(frozen=True)
class Group:
    """Sprites that must be cropped by one rectangle because one origin serves them all."""

    key: str
    members: tuple[str, ...]
    origin_site: str
    reason: str


@dataclass(frozen=True)
class Exclusion:
    """A sprite deliberately left as it ships, and why."""

    name: str
    reason: str


def _matching(names: set[str], predicate) -> tuple[str, ...]:
    """The names in ``names`` that ``predicate`` accepts, sorted."""
    return tuple(sorted(n for n in names if predicate(n)))


def co_registered_groups(names: set[str]) -> list[Group]:
    """The lookup-selected groups present in the given sprite set.

    A group is the sprites a lookup table chooses among, so that one origin literal
    positions all of them. Membership is a pattern rather than a list on purpose: a
    walk frame added to the table later belongs to the same group by construction,
    and a list would silently leave it out.
    """
    definitions = (
        (
            "person_walk",
            lambda n: n.startswith("person_") and ("_walk" in n or "_carry" in n),
            "SceneObjectRenderer.drawPersonLayers",
            "Every walk and carry frame of every kind and season, and each of its layers, is "
            "chosen from PeopleLayerTable and blitted through one origin. The frames do not share "
            "a content box -- the mid-stride frame reaches further to both sides -- so a per-frame "
            "crop would move the figure between frames. The carrying frames are in the same group "
            "and must be: a walker swaps a `_carry` frame in for its `_walk` frame at the same "
            "origin, so a crop that moved one against the other would make the figure jump the "
            "moment it put an umbrella up.",
        ),
        (
            "person_head_window",
            lambda n: "_head_window" in n,
            "SceneObjectRenderer.drawWindowOccupant",
            "Occupant busts and their layers are chosen from PeopleLayerTable.WINDOW and blitted "
            "through one origin, so they must stay registered against the window frame they are "
            "drawn into. Matched by substring rather than by suffix so a shape's layers (`_fx` "
            "and its masks) land in the same group as the shape.",
        ),
        (
            "person_head_car",
            lambda n: "_head_car" in n,
            "SceneObjectRenderer.drawSeatedOccupant",
            "The vehicle occupants: a bust and its layers, chosen from PeopleLayerTable.CAR and "
            "blitted through one CONTENT_BOTTOM_CENTRE origin on the sill, so a crop would move "
            "the seat with the season. Matched by substring so a shape's layers stay registered "
            "against each other, exactly as person_head_window above.",
        ),
        (
            "person_seat",
            lambda n: n.startswith("person_") and "_seat" in n and "_swim_seat2" not in n,
            "SceneObjectRenderer.drawBarTables",
            "The people sitting at the bar's tables and on the lake's deckchairs (`_swim_seat0`, drawSwimmer): every pose "
            "of every family and season, and each of its layers, is chosen from PeopleLayerTable.SEAT or SWIM_SEAT and blitted "
            "through one origin, PeopleLayerTable.SEAT_X and SEAT_GROUND_Y, the seat's. The poses do not share a content box "
            "-- the cup raised to the mouth reaches higher -- so a per-pose crop would move the sitter when it drinks. Matched "
            "by substring so a shape's layers stay registered against each other.",
        ),
        (
            "person_swim_lie",
            lambda n: n.startswith("person_") and "_swim_seat2" in n,
            "SceneObjectRenderer.drawSwimmer",
            "The people lying on a towel on the lake's shore: each kind's layers, chosen from PeopleLayerTable.SWIM_LIE and "
            "blitted through one origin, PeopleLayerTable.LIE_X and LIE_GROUND_Y, the towel's middle, so a shape's layers stay "
            "registered against each other and every kind lies on its towel alike.",
        ),
    )
    groups = []
    for key, predicate, site, reason in definitions:
        members = _matching(names, predicate)
        if members:
            groups.append(Group(key=key, members=members, origin_site=site, reason=reason))
    return groups


#: Sprites this normalisation deliberately leaves alone. Each entry is a decision
#: with a reason, not an oversight: an empty exclusion list would be a claim that
#: every sprite can be normalised, which is not true. Every entry names a sprite that
#: ships: a reason for a sprite that is gone is a reason nobody can check, and
#: `test_normalize.ShippedSetTest` fails on one.
EXCLUSIONS: tuple[Exclusion, ...] = (
    Exclusion(
        "palmtree_fronds",
        "A 168x144 canvas whose margin IS the registration: all three "
        "crowns are drawn around one DECLARED_ATTACHMENT at (84, 78) px, which is where the "
        "blades converge and which drawPalmTree blits negated, so cropping to the ink would move "
        "the crown against the trunk and against the other two crowns. The same registration crop "
        "pumpkin_face refuses, for the same reason.",
    ),
    Exclusion(
        "tree_fir_snow",
        "The fir A's snow: fir/build_fir.py trims it to its content on the 3x grid and writes "
        "its own blit origin (FirTable.SNOW_X/SNOW_Y, beside the fir's FIR_X/FIR_Y) in the same run, so "
        "rounded outward there is nothing to crop here, and the generator owns its canvas: "
        "tests/test_fir.py fails on any of its files that is not the generator's output.",
    ),
    *(
        Exclusion(
            name,
            "The canvas is the clump's footprint, not its ink: the margins around the heads are "
            "the spacing that keeps two adjacent clumps from touching, and the stems stand on the "
            "bottom edge so the blit origin puts them on the ground line. Cropping to the ink "
            "would move both. The pair share one canvas and one origin so the renderer can swap "
            "them on the seasonal palette, which is a second reason neither may be cropped alone.",
        )
        for name in ("ground_flowers_bloom", "ground_flowers_dry")
    ),
    Exclusion(
        "palmtree_fronds_dead",
        "Halloween's crown for the palm. Shares palmtree_fronds' canvas and declared attachment "
        "so the two blit at one origin; cropping it alone would separate them. Its content fills "
        "only about half that canvas -- a crown that has collapsed back down the trunk occupies "
        "less than a live one -- and that is the price of the shared origin, not padding.",
    ),
    Exclusion(
        "palmtree_fronds_frost",
        "The winter palette's crown for the palm: a whole frosted crown, drawn instead of the live "
        "one, on the same canvas at the same declared attachment. The reason not to crop is that "
        "registration: cropping it alone would move it against the trunk and the other two crowns.",
    ),
    *(
        Exclusion(
            name,
            "Anchored on its canvas rather than on its drawing (`SPRITE_CENTRE`), and placed by a "
            "constant this normalisation is not allowed to split. `CELESTIAL_DISC_ORIGIN_UNITS` "
            "positions the sun and all four moon phases from one number, and their content boxes "
            "differ, so cropping each to its own would need that constant separated per sprite and "
            "the anchor rule changed with it -- an anchor-model decision, not padding removal. "
            "`SkySpriteAnchoringTest` pins the relationship between each canvas and its origin.",
        )
        for name in (
            "sun_body", "moon_full", "moon_half", "moon_gibbous", "moon_crescent", "moon_jack_o_lantern",
            "moon_jack_o_lantern_laugh",
        )
    ),
    Exclusion(
        "moon_jack_o_lantern_light",
        "The light inside the Halloween moon's face: moon/build_jack_moon.py trims it to its content with a guard "
        "pixel on every side, rounded up to the 3-px grid, and computes the origin it blits at from the moon's centre "
        "(PaperRenderer.HALLOWEEN_LIGHT_ORIGIN_X/Y, which tests/test_jack_moon.py compares with it), so there is "
        "nothing to crop here and the generator owns its canvas.",
    ),
    Exclusion(
        "moon_jack_o_lantern_laugh_light",
        "The light inside the laughing Halloween moon's face: moon/build_jack_moon_laugh.py trims it to its content "
        "with a guard pixel on every side, rounded up to the 3-px grid, and writes the origin it blits at from the moon's "
        "centre (PaperRenderer.HALLOWEEN_LAUGH_LIGHT_ORIGIN_X/Y, which tests/test_jack_moon_laugh.py compares with it), so "
        "there is nothing to crop here and the generator owns its canvas.",
    ),
    Exclusion(
        "sun_glow",
        "`SPRITE_CENTRE`, and its padding is one pixel on each side of a 396x396 canvas. Rounded "
        "outward to the sprite grid that removes nothing at all, so there is no crop to make.",
    ),
    Exclusion(
        "star_sparkle",
        "Only the gallery card draws it, as the fir's and a lit palm's baubles, placed by the centre "
        "of its ink on its 60-unit canvas (`ThemePreviewScenes.SPARKLE_INK_X/Y`); the wallpaper's stars "
        "are drawn shapes (decision 120). A crop would move the canvas those two constants are expressed "
        "against."
    ),
    Exclusion(
        "pumpkin_face",
        "Drawn on `pumpkin_body`'s canvas at `pumpkin_body`'s origin so the carved face registers "
        "with the fruit exactly. Its content is the eyes and the grin, which sit well inside the "
        "pumpkin, so the margin around them *is* the body it is cut into: cropping it would leave "
        "the face to be positioned against the body by a second constant, which would have to stay "
        "in step with both canvases. `SpriteCanvasConventionTest` declares the same margin load-bearing.",
    ),
    Exclusion(
        "tree_dead_branches",
        "Halloween's bare crown, blitted at the leafy crown's origin (`TreeSpriteLayout.DEAD_BRANCHES_X == "
        "CANOPY_X`) so its limbs meet the trunk where the crown does and a redraw has to move both or "
        "neither: its 11-unit leading margin *is* that shared origin, and cropping it would turn the "
        "equality into a derived offset.",
    ),
    *(
        Exclusion(
            name,
            "Drawn by vehicles/build_cars.py on the canvas of the body it lies on, a unit of guard on every "
            "side for the scissors' wobble, and blitted at that body's origin (`CarShell`, from "
            "`VehicleShapeTable`, which the same run writes): the snow on the roof and the glass behind the "
            "people register with the body by sharing it. The generator owns the canvas: "
            "tests/test_cars.py and `--check` fail on any file that is not its output.",
        )
        for name in (
            "car_body_compact_snow", "car_body_saloon_snow", "car_body_estate_snow", "bus_body_snow",
            "car_window_compact", "car_window_saloon", "car_window_estate", "bus_window",
            "car_frames_compact", "car_frames_saloon", "car_frames_estate",
        )
    ),
    *(
        Exclusion(
            name,
            "A wheel drawn by vehicles/build_cars.py about its own centre, a unit of guard round the tyre, and "
            "blitted at minus its reach so the renderer turns it about that centre "
            "(`SceneObjectRenderer.CAR_WHEEL_SPRITE_REACH_UNITS`, `FIRE_TRUCK_WHEEL_SPRITE_REACH_UNITS`): a crop "
            "would move the centre it turns about.",
        )
        for name in ("vehicle_wheel", "vehicle_wheel_fire_truck")
    ),
    *(
        Exclusion(
            name,
            "A paper star drawn by scene/build_scene.py about its own centre, ten units to its radius, and blitted "
            "at minus its reach so the star field turns and sizes it about that centre "
            "(`StarField.SPRITE_REACH`): a crop would move the centre it turns about.",
        )
        for name in ("star_paper_cross", "star_paper_five")
    ),
    *(
        Exclusion(
            name,
            "A pose of the swallow drawn by birds/build_birds.py, which owns the canvas (tests/test_birds.py and `--check` "
            "fail on any file that is not its output): the six poses share one 57x54 px canvas whose middle is the flight "
            "point (`PaperRenderer.BIRD_SPRITE_ORIGIN_X/Y_PX`), which the lean turns about and a bird flying left is "
            "mirrored about, and the wings rise and fall inside it. Cropping a pose to its ink would move it against the "
            "others, and the bird would jump between beats.",
        )
        for name in ("bird_swallow_0", "bird_swallow_1", "bird_swallow_2", "bird_swallow_3", "bird_swallow_4", "bird_swallow_5")
    ),
    *(
        Exclusion(
            name,
            "Drawn by scene/build_scene.py, which owns the canvas (tests/test_scene.py and `--check` fail on any "
            "file that is not its output). Each tree's crown and its snow share one canvas and one origin "
            "(`TreeSpriteLayout`: CANOPY_X, DROP_X, POPLAR_X), and the limbs stand at the trunk's, so the "
            "snow sits on the leaves and the leaves on the limbs by sharing them; cropping one alone "
            "would separate them. Cropping a pair as a group would move origins the occluder table and "
            "the falling leaves read (`build_occluder_table.py`, `TreeSpecies`).",
        )
        for name in (
            "tree_canopy_oak", "tree_canopy_oak_snowcap", "tree_canopy_drop", "tree_canopy_drop_snowcap",
            "tree_canopy_poplar", "tree_canopy_poplar_snowcap", "tree_trunk_limbs",
        )
    ),
    *(
        Exclusion(
            name,
            "The crest *Creste di carta*'s two masks, drawn by scene/build_scene.py on one 40x14-unit canvas "
            "and blitted at one origin (`PaperRenderer.drawWaveItem`), so the foam lies on its crest; "
            "cropping one alone would separate them.",
        )
        for name in ("wave_crest_body", "wave_crest_foam")
    ),
    Exclusion(
        "cloud_body",
        "Drawn by scene/build_scene.py, which owns the canvas, and placed by its content's centre "
        "(`CloudCoverage.CLOUD_CONTENT_CENTRE_X/Y_UNITS`, written from the same drawing), which "
        "`CloudCoverage` measures the sky's cover against: a crop would move the canvas that constant "
        "is expressed against.",
    ),
)


def excluded_names() -> set[str]:
    return {e.name for e in EXCLUSIONS}


def unit_for(scale: str) -> int:
    """The grid one of this sprite's local units is worth, in pixels."""
    return SPRITE_PIXELS_PER_UNIT if scale == "SCENE_UNITS" else 1


def normalised_box(boxes: list[Box], size: tuple[int, int]) -> Box:
    """The union of `boxes`, rounded outward to the sprite grid and clamped to the canvas.

    The rounding grid is `SPRITE_PIXELS_PER_UNIT` for **every** sprite, not only the
    `SCENE_UNITS` ones. The compensation is another matter -- a `CANVAS_PIXELS`
    sprite's origin is written in pixels, so its trim converts one for one -- but the
    canvas itself has to stay a whole multiple of the grid on both axes whatever
    convention positions it, because `SpriteGeometryTest` requires that of the whole
    shipped set and makes no exception. Rounding a `CANVAS_PIXELS` sprite to its own
    pixel instead can leave a canvas that is off the grid on both axes.
    Rounding outward can only leave padding behind, never remove artwork, and a trim
    that is a multiple of the grid is still a whole number of pixels.

    ### The guard column, and why cropping to the ink is not free

    Rounding to the grid and stopping there would leave a sprite whose ink begins
    exactly on a grid line with its drawing touching the new canvas edge. That
    looks like the tightest correct crop and it is not correct, because **the transparent
    margin is not empty space -- it is the neighbour the bilinear filter reads.**

    Every `SCENE_UNITS` sprite is blitted through a scaling matrix with filtering on. At
    the destination pixel that straddles the drawing's edge, the sampler reads the ink
    column and the transparent column beside it and blends them. Crop that column away
    and there is nothing beside the ink any more, so the sampler **clamps to the edge**
    and reads the ink column twice. The edge comes out heavier. Nothing has moved -- the
    ink is at the same coordinates in the sprite's own space, and the origin compensation
    keeps it there on screen -- but the rasterised edge is not the one it was.

    Measured on the BV6600: cropped to the grid alone, `dolphin_body`, `sailboat_hull` and
    `sailboat_sail` changed **6 pixels in each of three lake goldens**, up to 70 levels on a
    single contour pixel, in scenes where every other pixel of 288 000 was identical. The
    two sprites that lost their whole margin on a side are the ones that did it.

    So the rule is: **a side that is trimmed keeps at least one transparent pixel.** It
    costs one grid cell of canvas per trimmed side and it makes the crop provably free
    rather than cheap-and-nearly-free, which is the difference between a normalisation
    and a change to the artwork.

    A side whose ink already touches the canvas edge is untouched: no margin exists there
    to preserve, the sampler clamps there whatever the crop does, and the crop is not what
    makes it.
    """
    if not boxes:
        raise ValueError("a normalised box needs at least one content box")
    width, height = size
    grid = SPRITE_PIXELS_PER_UNIT
    ink_left = min(b[0] for b in boxes)
    ink_top = min(b[1] for b in boxes)
    ink_right = max(b[2] for b in boxes)
    ink_bottom = max(b[3] for b in boxes)

    left = ink_left // grid * grid
    top = ink_top // grid * grid
    right = -(-ink_right // grid) * grid
    bottom = -(-ink_bottom // grid) * grid

    # **A sprite's transparent margin is not waste; it is what the filter reads.**
    #
    # The reasoning is in the guard-column section of the docstring above. On a side the
    # crop actually trims, the result must leave at least one transparent pixel between the
    # ink and the new canvas edge. A side whose ink already reaches the edge is left alone --
    # there is no margin to preserve and the crop is not the thing that removes it.
    if left == ink_left and ink_left > 0:
        left -= grid
    if top == ink_top and ink_top > 0:
        top -= grid
    if right == ink_right and ink_right < width:
        right += grid
    if bottom == ink_bottom and ink_bottom < height:
        bottom += grid
    return (max(0, left), max(0, top), min(width, right), min(height, bottom))


@dataclass(frozen=True)
class Normalisation:
    """One crop, and the origin compensation that has to go with it."""

    key: str
    members: tuple[str, ...]
    unit: int
    size: tuple[int, int]
    box: Box
    origin_site: str | None

    @property
    def new_size(self) -> tuple[int, int]:
        return (self.box[2] - self.box[0], self.box[3] - self.box[1])

    @property
    def compensation(self) -> tuple[float, float]:
        """Units to add to the call site's origin, exact by construction."""
        return (self.box[0] / self.unit, self.box[1] / self.unit)

    @property
    def is_noop(self) -> bool:
        return self.new_size == self.size

    @property
    def recovered_bytes(self) -> int:
        before = self.size[0] * self.size[1]
        after = self.new_size[0] * self.new_size[1]
        return (before - after) * 4 * len(self.members)


def referenced_names(kotlin_root: Path) -> set[str]:
    """Every name written after ``R.drawable.`` in the Kotlin sources under ``kotlin_root``.

    Read from the sources themselves, so a drawable reached only through a lookup table
    counts as long as the table names it.
    """
    names: set[str] = set()
    for path in kotlin_root.rglob("*.kt"):
        for chunk in path.read_text(encoding="utf-8").split("R.drawable.")[1:]:
            end = 0
            while end < len(chunk) and (chunk[end].isalnum() or chunk[end] == "_"):
                end += 1
            names.add(chunk[:end])
    return names


def plan(
    measurements: dict[str, SpriteMeasurement],
    scales: dict[str, str],
    referenced: set[str],
) -> list[Normalisation]:
    """Every normalisation the rule produces for the given sprite set.

    Sprites with no reference from the Kotlin sources are skipped: there is no
    call site to compensate, so cropping one would be a change with nobody to
    keep it correct. Whether those sprites should exist at all is a separate
    question, and answering it by quietly cropping them would be the wrong way
    round.
    """
    excluded = excluded_names()
    names = set(measurements) - excluded
    grouped: set[str] = set()
    results: list[Normalisation] = []

    for group in co_registered_groups(names):
        members = tuple(n for n in group.members if n in referenced)
        grouped.update(group.members)
        if not members:
            continue
        sizes = {(measurements[n].width, measurements[n].height) for n in members}
        if len(sizes) != 1:
            raise ValueError(
                f"{group.key}: members must share a canvas, found {sorted(sizes)}"
            )
        units = {unit_for(scales[n]) for n in members}
        if len(units) != 1:
            raise ValueError(
                f"{group.key}: members must share a scale convention, found {sorted(units)}"
            )
        size = sizes.pop()
        unit = units.pop()
        boxes = [measurements[n].content_bbox for n in members if measurements[n].content_bbox]
        results.append(
            Normalisation(
                key=group.key,
                members=members,
                unit=unit,
                size=size,
                box=normalised_box(boxes, size),
                origin_site=group.origin_site,
            )
        )

    for name in sorted(names - grouped):
        if name not in referenced:
            continue
        measurement = measurements[name]
        box = measurement.content_bbox
        if box is None:
            continue
        unit = unit_for(scales[name])
        size = (measurement.width, measurement.height)
        results.append(
            Normalisation(
                key=name,
                members=(name,),
                unit=unit,
                size=size,
                box=normalised_box([box], size),
                origin_site=None,
            )
        )
    return results


def pending(plans: list[Normalisation]) -> list[Normalisation]:
    """The normalisations that still have something to remove."""
    return [p for p in plans if not p.is_noop]


#: Anchor rules whose anchor is the *canvas* rather than the drawing inside it.
#: A trailing crop changes the canvas, so it moves their anchor and is not free.
CANVAS_ANCHORED_RULES = ("SPRITE_CENTRE",)


def trailing(item: Normalisation) -> Normalisation:
    """The part of ``item``'s crop that costs nothing at the call site.

    The full rule removes padding on all four sides and pays for it with an origin
    compensation, because `SpriteBlitter` puts the bitmap's pixel (0,0) on the
    caller's origin and cropping the left or the top moves what that pixel is. The
    trailing crop removes padding on the **right and bottom only**. Pixel (0,0) is
    untouched, every drawn pixel keeps the coordinates it had, and no call site,
    anchor or content box moves. Nothing outside `GlTextureAtlas` and
    `CanvasSceneTarget` reads a sprite's dimensions at all, and both derive
    everything they need from the bitmap they are handed.

    That makes this the half of the padding that can be removed without the
    re-anchoring decision the rest of it needs, and without a device to confirm
    afterwards that nothing moved -- because nothing can have.

    Two conditions still apply.

    **Rounded outward to the sprite grid, for every sprite and not only the `SCENE_UNITS`
    ones.** `SpriteGeometryTest` requires every shipped canvas to be a whole
    multiple of `SpriteBlitter.SPRITE_PIXELS_PER_UNIT` on both axes, and it makes
    no exception for the raw-pixel convention. Rounding outward can only leave
    padding behind, never remove artwork.

    **Not for a canvas-anchored sprite.** `SPRITE_CENTRE` says the sprite is placed
    by the centre of its bitmap, so changing the bitmap's width or height moves the
    anchor even though no drawn pixel moved. Those sprites are left to the full
    rule -- see `CANVAS_ANCHORED_RULES`.
    """
    grid = SPRITE_PIXELS_PER_UNIT
    right = -(-item.box[2] // grid) * grid
    bottom = -(-item.box[3] // grid) * grid
    box = (0, 0, min(item.size[0], right), min(item.size[1], bottom))
    return Normalisation(
        key=item.key,
        members=item.members,
        unit=item.unit,
        size=item.size,
        box=box,
        origin_site=item.origin_site,
    )


def trailing_plan(
    plans: list[Normalisation],
    anchor_rules: dict[str, str],
) -> list[Normalisation]:
    """Every trailing crop worth performing, in the order `plan` produced them."""
    results = []
    for item in plans:
        if any(anchor_rules[n] in CANVAS_ANCHORED_RULES for n in item.members):
            continue
        candidate = trailing(item)
        if not candidate.is_noop:
            results.append(candidate)
    return results
