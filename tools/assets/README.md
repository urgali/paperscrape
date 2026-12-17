# Asset source pipeline

Offline developer tooling. **Gradle never runs any of this**, and the app has no
dependency on it. It exists so that a sprite has a source other than the sprite
itself, and can be re-derived, re-scaled or corrected without editing pixels.

```
SVG source  ->  deterministic, version-pinned rasterisation  ->  PNG
```

## What this delivers, and what it does not

**It delivers** a committed source format, a rasterisation path whose output does
not depend on the machine it runs on, a registry covering every shipped sprite
including the ones with no source, and measurement that says how close a
regenerated sprite is to the one that ships.

**It does not** replace artwork. `render` never writes into
`app/src/main/res/drawable-nodpi/` and refuses a `--out` that points inside it:
replacing a shipped sprite changes what users see and needs a mockup and approval
first.

`normalize --apply` is the single exception, and the difference is the point
rather than a loophole. It does not produce artwork; it removes rows and columns
whose alpha is zero and reports the origin compensation each affected call site
needs. No visible pixel changes, and the arithmetic is reversible. Everything
else in `paperscrape_assets` is read-only with respect to the runtime directory;
the generators that write artwork there are listed under *Layout*.

## Setup

```bash
python3 -m venv ~/.venvs/paperscrape-assets    # once; any environment holding exactly these pins will do
. ~/.venvs/paperscrape-assets/bin/activate
cd tools/assets
pip install -r requirements.txt
python3 -m paperscrape_assets probe  # must report matches_expected: true
```

The toolchain those pins name: **resvg_py 0.4.0** (the rasteriser), **Pillow 13.0.0** and **numpy 2.4.4**, on the
system's Python (3.14.9 on 2026-11-08). Add `-B` to every `python3` command of this file, the `probe`
above included (`python3 -B …`), so no `__pycache__` is left in the tree.

There is no installed `paperscrape-assets` command: every command below is
`python3 -m paperscrape_assets <command>`, run from `tools/assets` in that environment
(`paperscrape-assets` is only the name its `--help` and the reports it writes print).

Run `probe` first, every time. It renders a fixed document and hashes the result
against the value pinned in `raster.py`. If it does not match, the rasteriser has
changed and **every fidelity figure under `reports/` was measured with a
different tool** — re-measure rather than trust them.

## Commands

| Command | What it does |
|---|---|
| `probe` | Fingerprints the toolchain against the pinned expectation |
| `inventory` | Measures the shipped PNGs into `reports/runtime-inventory.{json,md}` |
| `validate` | Checks `sources/sprites.json` against what actually ships, and against the Kotlin sources |
| `normalize` | Reports any sprite still carrying removable transparent padding; `--apply-trailing` crops the right and bottom, which needs no origin compensation; `--apply` crops all four sides, updates the registry and the SVG sources, and prints the origin compensations that must be applied in the same change |
| `fit <name>…` | Recovers rectangular geometry from a shipped PNG; `--emit` writes the SVG |
| `render` | Renders every SVG source into `staging/` |
| `compare` | Measures `staging/` against the shipped PNGs into `reports/` |
| `all` | probe, inventory, validate, normalize, render, compare |

One generator sits beside the module rather than inside it, on the pattern
`buildings/build_neighbourhood.py` set:

```bash
python3 build_occluder_table.py    # writes engine/SpriteOccluderTable.kt from the shipped PNGs
```

It measures the crowns the shop-front pass treats as occluders and writes the Kotlin table both
the pass and its test read, so neither holds a hand-typed rectangle. It refuses to write if a
declared drawing is not blitted at the origin it is declared at, if a drawing *is* blitted there
and is not declared, or if the parasol's rasterised fan disagrees with the exact pi/4 its geometry
gives. `SpriteOccluderTableFreshnessTest` (a JVM unit test, so CI runs it) re-measures every figure
it writes.

```bash
python3 -m paperscrape_assets all
python3 -m unittest discover -s tests
```

## Layout

```
requirements.txt          exact pins; ranges would let antialiasing drift
paperscrape_assets/
  raster.py               rasterisation, the toolchain probe, and encode_png, which writes every PNG
                          the tools write: rows unfiltered and zlib at 9, or Pillow's encoder where
                          that is smaller (always for an RGB image with a colour marked transparent)
  callsites.py            resolves sprite blit call sites in the Kotlin sources
  normalize.py            the padding and grid normalisation rule and its plan
  inventory.py            measurement of the shipped PNGs (read-only)
  registry.py             source specification schema and validation
  fit.py                  geometry recovery by measurement
  fidelity.py             comparison metrics and verdicts
  report.py               JSON, markdown and the visual comparison sheet
  cli.py                  command line entry point
sources/sprites.json      one entry per shipped sprite
sources/svg/              SVG sources
staging/                  rendered output (gitignored; never the runtime directory)
reports/                  measurements, committed as evidence
tests/                    tests that the fidelity criterion can fail
build_occluder_table.py   writes engine/SpriteOccluderTable.kt (above)
buildings/                the neighbourhood generator and its budget report
fir/                      the Christmas fir's generator
sleigh/                   Santa's sleigh and reindeer's generator
birds/                    the swallows' generator and the Birds icon's (build_birds.py)
paper/                    the paper grain's tile (build_paper_grain.py; writes engine/PaperGrainTile.kt)
moon/                     the Halloween moon's generator and its laughing face's
notification/             the update notification's small icon's generator
horseman/                 the Headless Horseman's generator
scarecrow/                the Halloween scarecrow's generator
halloween/                the Halloween decorations' generator: cobweb, jack-o'-lantern
vehicles/                 the cars' and the bus's generator (build_cars.py)
scene/                    the crests', the three trees', the paper stars' and the cloud's generator (build_scene.py)
papercut.py               the paper-cutout geometry the sleigh's, the moon's and the Halloween generators share (cut edges, under-papers, the 3-px grid)
concepts/                 the drawing scripts of the people, the lake and the sky, beside their proposals
```

The generators that write artwork into `res/` (into `drawable-nodpi`; the fir of the Christmas launcher icon and the
notification's icon into `drawable`):

- **The buildings.** From `tools/assets`, `python3 -m buildings.build_neighbourhood --res
  --registry --budget` draws every piece of the nine building families into `buildings/out/`
  (gitignored); `--res` copies them into the runtime directory and writes
  `engine/NeighbourhoodTable.kt`, `--registry` rewrites their entries in `sources/sprites.json`,
  and `--budget` writes `buildings/budget.json` and `budget.md`. `validate` checks the budget
  against the shipped PNGs, so neither file is edited by hand. The table also carries
  where the Christmas decorations hang -- each top piece's roofline, its highest point, each piece's
  front door with the outline its card was cut to -- measured off what the generator draws
  (`core.roofline_and_top`, `vocab.door` / `glass_door`): a redraw moves them with it.
- **The Christmas fir.** From `tools/assets`, `python3 fir/build_fir.py --res` draws the fir A from one
  geometry into `sources/svg/tree_fir.svg`, `tree_fir_snow.svg` and `tree_fir_star.svg`, renders them
  into the runtime directory, writes `engine/FirTable.kt` (the blit origins, the lights, the presents,
  the card's baubles) and the fir of `res/drawable/ic_launcher_christmas_foreground.xml` between its two
  markers; `--check` writes nothing and fails unless every committed output is what it draws
  (`tests/test_fir.py` makes the same comparison).
- **Santa's sleigh.** From `tools/assets`, `python3 sleigh/build_sleigh.py --res` draws the sleigh with Santa less his
  waving arm and his head (`santa_sleigh_body`), the arm (`santa_arm`), the head (`santa_head`) and the reindeer in four poses into `sources/svg/`, renders them into the runtime directory and writes
  `engine/SantaSleighTable.kt` (where each piece stands, the shoulder and the neck the renderer turns the arm and the head
  round, the cords' points, Rudolph's nose, the size the maintainer chose against the people); `--check` writes nothing and fails unless every committed output
  is what it draws, and `tests/test_sleigh.py` also erodes every colour of the group as the renderer draws it -- its cords
  included, in the drawer's own order, at every moment of the gallop -- for the 2 px rule on the BV6600 (every piece 2 px
  somewhere), and measures the buckle's four bars and its hole everywhere they show.
- **The Halloween moon.** `python3 moon/build_jack_moon.py --res` draws the full moon with the jack-o'-lantern's face cut
  out (`moon_jack_o_lantern`, a mask) and the light behind the face (`moon_jack_o_lantern_light`, fixed art, trimmed to the
  face, its orange rim a band of `RIM` all along every cut); `--check` as above, `tests/test_jack_moon.py`, which measures
  the rim everywhere -- no yellow nearer a cut's edge than 2 px of the BV6600's wallpaper --, every piece and cut and the
  paper between two cuts 2 px or more on the gallery card; the grin's teeth no test measures (the generator's docstring says how
  long they are: the first is 1.8 to 2.1 px on the card).
- **The laughing Halloween moon.** `python3 moon/build_jack_moon_laugh.py --res` draws, on `build_jack_moon.py`'s moon and
  with its rules, the face the moon shows for a moment when it laughs -- its eyes squeezed into two arches, the grin thrown
  open, the moon's own nose -- as `moon_jack_o_lantern_laugh` (a mask) and `moon_jack_o_lantern_laugh_light` (fixed art,
  its orange rim the moon's own, trimmed to the face); it writes no table, and prints where the light blits from the moon's
  centre, `PaperRenderer.HALLOWEEN_LAUGH_LIGHT_ORIGIN_X`/`_Y`. Every cut and the paper between two cuts 11 px of the 240 or
  more (2 px on the gallery card), and no cut leaving a piece of its own: the arches' ends are cut square (an arch ended in a
  point leaves a cut of 1 px apart). `--check`; `tests/test_jack_moon_laugh.py` measures all of it,
  the rim and the light's origin against `PaperRenderer`'s.
- **The Headless Horseman.** `python3 horseman/build_horseman.py --res` draws the horse without its legs and its legs, each
  in the four poses of the gallop, the rider in three pieces -- his body, the near arm that turns at the shoulder to throw,
  and the carved pumpkin he holds up and throws --, and his cape (`horseman_horse_0..3`, `horseman_legs_0..3`,
  `horseman_rider_body`, `horseman_rider_arm`, `horseman_rider_pumpkin`, `horseman_cape`, fixed art, `PART_LOCAL`), and
  writes `engine/HorsemanTable.kt` (where each piece blits, the seat and the bit in each pose, the rider's hand, shoulders,
  arm's pivot and pumpkin, the group's extent, the rider's height and the size, and `HORSEMAN_BAND_UNITS`, the narrowest
  band). The near shoulder is a round of coat over the collar's end, drawn for the throw: without it the turned arm
  uncovered slivers of the collar and the cape under 2 px.
  **Sized as Santa is**: the rider, from the top of his collar to the bottom of his boot, 1.3 pedestrians (about 49 px on
  the BV6600, 1.235 px a unit), so every band is drawn `round(2 / px a unit x 1.25, 2)` = 2.02 units or more and the reins
  2.5 px or more. `--check`; `--two-px` composes the group crisp in `HeadlessHorsemanDrawer`'s order -- the cape swung,
  the horse and the rider bobbing against each other, the reins included, the arm turned to every degree of the throw read
  off `HeadlessHorsemanEffect` -- at the moments of a stride and lists every piece under 2 px; `--rider-to-pedestrian R --out DIR` (or `--group-to-pedestrian G`) writes the whole set drawn for
  another size, its bands thickened for it, with its numbers and its 2 px report, into DIR and nothing into the tree.
  `tests/test_horseman.py` reads the order and the motion off the drawer and the throw's angles off the flight, and holds
  every piece of every colour 2 px at the moments of a stride that show every pose, bob and swing at its ends, with the arm
  at every degree of the throw (a turned pumpkin's papers to a disc 2 px across), the reins, the points the renderer hangs
  things on, the pumpkin's face, the pumpkin alone turned as it falls, and the rider's height.
- **The Halloween scarecrow.** `python3 scarecrow/build_scarecrow.py --res` draws `scarecrow` (on its pole, the pole's foot
  its bottom centre, `CONTENT_BOTTOM_CENTRE` as the snowman's) and `scarecrow_light` (the candle in the face's cuts, laid
  over it at night), and writes `engine/ScarecrowTable.kt` (where both blit from the pole's foot, the drawing's height in
  units, the 2.4 m it reads as, and `SCARECROW_BAND_UNITS`). Every band 4.5 units, 2.2 px on the BV6600 where a scarecrow stands
  farthest (a snowman's place, 0.45 deep, at the smallest size roll: 27.4 px tall, 0.481 px a unit). `--check`,
  `--two-px` (by day and at night); `tests/test_scarecrow.py` reads that place off the Kotlin sources.
- **The Halloween decorations.** `python3 halloween/build_halloween_deco.py --res` draws the decorations of the houses and
  the shops on the buildings' piece units -- `deco_cobweb` (a roof's left corner, one a building; the renderer
  mirrors it at the right), a white mask the renderer tints light on a dark wall and dark on a light one, the one turned
  into the other over the dusk and the dawn (`HalloweenDecorations.webTintOn`, `webTintAt`); `deco_jack_o_lantern` and `deco_jack_o_lantern_light` (its candle at night), fixed
  art -- and writes `engine/HalloweenDecorationTable.kt` (where each blits from the point it hangs from
  or stands on, and `DECORATION_BAND_UNITS`). Every band 2.59 units, 2.1 px on the BV6600 at the farthest house of the
  built-in streets (0.28 deep, the smallest size roll: 0.812 px a piece unit; the farthest of the places among the houses
  draws at 0.884 px a piece unit, and the decorations hang on no tower). **But the cobweb's threads**: four out of the corner
  and three rings across them, 2 units wide, 1.6 px at that house, an exception to the 2 px rule the maintainer chose
  (decision 128). `--check`, `--two-px` (the cobweb in both of its tints, the jack-o'-lantern by day and at night);
  `tests/test_halloween_decorations.py` reads that house off the Kotlin sources, holds the cobweb's threads at the width he
  chose, which a square test cannot see across the diagonal, and its two tints against the renderer's.
- **The cars and the bus.** `python3 vehicles/build_cars.py --res --registry` draws the compact, the saloon, the estate and
  the bus, each cut from two papers (decision 121): `car_body_<kind>` and `bus_body` (tintable masks of the two papers), `car_frames_<kind>` (the cream frame round
  every pane of a car, fixed art; the bus's frames and the bumpers are drawn by the renderer from `VehicleShapeTable`), `vehicle_wheel` and
  `vehicle_wheel_fire_truck` (a wheel of each size, fixed art the renderer turns with the road), `car_window_<kind>` and `bus_window` (the glass, fixed art, a little larger than its hole, the
  heads' air sized for the seated people at 90 % of a pedestrian, decision 122) and `<body>_snow` (the snow on the roof,
  fixed art), every one on its body's canvas with a unit of guard; it writes `engine/VehicleShapeTable.kt` (each body's
  blit origins, length, floor, wheels, panes, seats, belt and lamps, which `CarShell` reads) and, with `--registry`, the
  rows of `sources/sprites.json`. `--check` writes nothing and fails on a stale file; `tests/test_cars.py`.
- **The crests, the trees, the paper stars and the cloud.** `python3 scene/build_scene.py --res --registry` draws the sea's crests in bad
  weather (`wave_crest_body`, `wave_crest_foam`, two masks on one canvas, decision 125), the three kinds of leafy tree
  (`tree_canopy_oak`, `_drop`, `_poplar`, tintable masks, each with its snow `_snowcap` on one canvas and one origin, and
  `tree_trunk_limbs`, decision 126), the paper stars (`star_paper_cross`, `star_paper_five`, white masks the renderer tints,
  decision 120) and the cloud cut as the sun and the moon (`cloud_body`, decision 129); it retires the
  drawings these replace. `--check`; `tests/test_scene.py`. Run `build_occluder_table.py` after it: the crowns are the
  shop fronts' occluders.
- **The swallows.** `python3 birds/build_birds.py --res --registry` draws the swallow in six poses on a 57 x 54 px
  canvas (`sources/svg/bird_swallow_<pose>.svg`, tintable masks, facing right), renders them, writes the *Birds* icon
  `app/.../ui/icons/Swallow.kt` from one pose and their rows of `sources/sprites.json`; `--check`, `tests/test_birds.py`.
- **The paper grain.** `python3 paper/build_paper_grain.py` writes `engine/PaperGrainTile.kt`, the 240 x 240 tile of the
  crumpled paper laid over the scene, made from numbers (no SVG, no PNG): its mean is exactly 128; `--check`, `--png
  <file>` to look at it, `tests/test_paper_grain.py`.
- **The update notification's small icon.** `python3 notification/build_glyph.py` writes `res/drawable/ic_stat_update.xml`,
  a vector drawable -- not a PNG, so it has no entry in `sources/sprites.json` -- with every gap and band 2 px or more at
  17 and 24 dp on the BV6600 (density 2); `--check`, `--preview DIR`, `tests/test_glyph.py`.
- **The people.** Drawn by `concepts/people/build_people_concepts.py` and written by two scripts in
  `tools/`, run from the repository root in this order: `tools/generate_people_layers.py` writes
  every figure as fixed art plus up to four region masks, and `engine/PeopleLayerTable.kt`;
  `tools/update_people_registry.py` then rewrites the person entries of `sources/sprites.json`.
  The people seated at the bar's tables, those on the lake's shore in swimsuits and those walking on the dune in them are
  drawn by `concepts/people/build_seated_people.py` from the walkers' drawings and written by the same two scripts.
  `concepts/people/README.md` has the rest.

`concepts/people/`, `concepts/skywater/` and `concepts/rainbird/` hold the scripts that drew the
people; the dolphin and the sailboat; and the bird and the umbrella, each beside the proposals it drew (the cloud and the
crests come from `scene/build_scene.py`). An SVG in `sources/svg/` that one of them drew names it in its
opening comment.

## The registry covers every sprite, and says where each one comes from

`sources/sprites.json` has an entry for **every** shipped PNG — that is the rule, and
`tests/test_registry_coverage.py` enforces it. The three counts that go with it (entries, entries
with an SVG source, declared gaps) are printed by `python3 -m paperscrape_assets validate`; they
are not written here.

An entry's `source` says how to get its file back. A sprite rendered from a committed
SVG names it:

```json
{ "kind": "svg", "file": "tree_canopy_oak.svg" }
```

The other entries carry `source.kind = "none"`, which `validate` counts as gaps,
though nothing is lost: a generator writes each of them, and `source.reason` names
it. They are the people's layer files, which `tools/generate_people_layers.py`
writes as a fixed layer and up to four region weight masks per shape, and the
pieces of the nine building families, which `buildings/build_neighbourhood.py`
writes as a fixed layer and at most a wall and a glass mask — each decomposed from
the generator's own drawing of the shape. They have no SVG of their own because
`render` regenerates a sprite from an SVG, and a mask is a *view* of a drawing, not
a drawing: authoring one per region per shape would be exactly the duplication the
generators exist to remove. A person's `notes` say which region the file carries,
and a piece's suffix does (`_fx` fixed, `_mw` wall, `_mg` glass), so "how do I get
this file back" has an answer for every entry in the registry, which is what the
field is for.

`validate` fails if a shipped PNG has no entry, if an entry has no PNG, if
declared dimensions or `contentBox` disagree with the file, if a declared anchor
is not what its rule derives, if a referenced SVG is missing, if `usage`,
`scale`, `tint` or a determined anchor disagree with what the Kotlin sources
actually do, or if a committed report (`reports/runtime-inventory.json`,
`reports/fidelity.json`, `buildings/budget.json` and `budget.md`) no longer
describes the shipped PNGs.

It also fails on the two things a per-sprite check cannot see. A **variant group**
declared `DISTINCT` whose members are pixel-identical has lost the distinction it
names, and every per-sprite rule passes, because two copies of one picture
satisfy all of them. A group declared
`IDENTICAL_GAP` whose members have started to **differ** has gained artwork the
declaration has not caught up with, which is what makes a gap close itself instead
of being forgotten. And any pixel-identical pair that **no** group declares fails
outright: it is one drawing under two names, which is two decodes, two atlas
entries, and two files that can be edited apart in one place only.

## The manifest, and what it can and cannot check

Schema 4 declares `contentBox`, `anchorRule`, `anchor` and `season` for every
sprite, and the variant groups in a top-level `variants` array. `contentBox` is
re-measured on every run, so it cannot drift away from the PNG it describes.

**Every variant group is `DISTINCT`** (`validate`'s `variants:` line counts them). There is no
`IDENTICAL_GAP` group, and no pixel-identical pair anywhere in the shipped
set.

The point of comparing it to the Kotlin sources: a sprite's pixel
size, its scale convention and its origin are correct only together, and nothing in a
PNG records the convention, so the registry declares it and `validate` checks the
declaration against the code.

`callsites.py` resolves a blit call site syntactically — no dataflow analysis,
because a resolver that guesses is worse than one that admits it cannot see. A
sprite chosen from a lookup table, or an origin computed from the drawn object's
own dimensions, resolves to nothing and is reported as **unresolved**. An
unresolved item is never counted as agreement, and `validate` prints the coverage
on success rather than only on failure, one figure per check, on its lines:
`registry OK:` (every entry's `contentBox` checked against its PNG), `anchors:`,
`normalisation:`, `variants:` and `call-site check:` (the sprites whose scale and
tint, and whose origin, were compared with the code). The figures are read there,
not copied here.

## Anchors are declared, not inferred

An anchor cannot be read off the code: the only evidence is the origin a call site
blits the sprite at, and that origin is `placement - anchor` — one equation, two
unknowns. It collapses to the anchor alone only when the sprite is an object in
its own right; for a part of a composite the origin is a composition placement
carrying no anchor at all.

The V2 library declares the anchor at authoring time instead, and the generators
declare it for what they write, so every sprite carries one (`validate`'s
`anchors:` line), under four rules:

| Rule | Meaning |
|---|---|
| `CONTENT_BOTTOM_CENTRE` | Ground-anchored wholes, and every person |
| `SPRITE_CENTRE` | Sun, moon, star |
| `DECLARED_ATTACHMENT` | The palm: its three crowns at (84,78), its trunk at its foot (24,174) |
| `PART_LOCAL` | Parts whose offset the composite owns; origin (0,0) |

## Two declarations the registry does not take from the manifest

The V2 manifest is the source of truth for the artwork, not for what the code
does with it, and it disagreed with the call sites twice. It declared
`star_sparkle` `CANVAS_PIXELS`, which would draw the 180px sparkle three times too
large; the registry keeps `SCENE_UNITS`, because a *convention* is a fact about the
call site, the gallery card's tree lights and baubles (`ThemePreviewScene`), and that is where it lives (the entry's
`notes` say so). It declared `santa_sleigh_scene`, a sleigh that no longer ships, `SCENE_UNITS` where the call site then said
`CANVAS_PIXELS`, and there the manifest was right — the sprite had been redrawn on
the authoring grid — so the call site was changed to agree with it.

The rule the two cases share: **a scale convention is only ever correct together
with the PNG and the origin**, so when they disagree the answer comes from
whichever of the two was actually re-derived, never from whichever is easier to
edit.

## `fit`, and why it fits only rectangles

`fit` sweeps a rounded rectangle's corner radius against a shipped PNG's alpha
channel, keeps the value that minimises the error and reports it next to the
nearest multiple of `SPRITE_PIXELS_PER_UNIT`, in `reports/geometry-fit.json`;
`--emit` writes the result as an SVG source. The sprites recorded in that report
no longer ship.

Only rectangles and rounded rectangles are implemented, and that is the point
rather than a shortcoming. Those are determined by their canvas: one free
parameter, swept exhaustively, nothing left to choose. A canopy of overlapping
lobes has a free lobe count, free radii, free placement and a jitter seed —
"the fit that scored best" would be an invention presented as a recovery. Those
sprites are recorded as gaps.

## Verdicts

| Verdict | Meaning |
|---|---|
| `PIXEL_IDENTICAL` | All four channels match everywhere |
| `EDGE_EQUIVALENT` | Same shape and exact fill; the whole difference sits on the reference's own antialiased edge |
| `DIVERGENT` | The geometry was not recovered |

`alpha_iou` is reported but does **not** gate. An antialiased boundary is a fixed
share of a shape's *perimeter* while IoU divides by its *area*, so one absolute
threshold demands far more precision from a 60×12 sprite than from a 270×450 one.
See `fidelity.py` for the three conditions that do gate.

Run the tests before trusting a verdict. They pin the near misses in both
directions — a one-pixel displacement, a radius one grid unit off, a fill colour
off by one — because a criterion that cannot fail asserts nothing.

### What the pinned rasteriser does and does not reproduce

Every sprite with a committed SVG source compares `PIXEL_IDENTICAL` in the
committed `reports/fidelity.json`, with a largest alpha difference of 0.
`ShippedAgainstSourceTest` (`tests/test_fidelity.py`) keeps a looser bound across
the set as the guard: no pixel that is solid in one rendering and empty in the
other, so **no sprite's shape differs from its source**, and no single pixel's
coverage moving by as much as half.

Layered paper-cutout artwork is the case to know: where two opaque shapes meet,
the antialiased band lives in RGB at full alpha rather than in the alpha channel,
outside the band the edge conditions allow, so a rasteriser that resolves it
differently gets `DIVERGENT`. Read that verdict with the shape bounds above in mind.

## Padding and grid normalisation

A sprite's **normalised content box** is the union of the measured alpha bounding
boxes of its co-registered group, rounded outward to a multiple of
`SPRITE_PIXELS_PER_UNIT` — for every sprite, whichever scale convention positions
it. `normalize --apply` crops each sprite to that box, updates its `width`,
`height`, `contentBox` and derived `anchor` in the registry, rewrites the SVG
source's `viewBox` to match, and prints the origin compensation every affected
call site needs.

**Apply the compensations in the same change.** `SpriteBlitter` places the
bitmap's own pixel (0,0) at the caller's origin, so a crop without its
compensation moves the sprite by exactly the amount that was cropped. The tool
cannot make the Kotlin edit for you; it can only tell you the number, and
`validate` catches the omission only for the sprites whose anchor predicts an
origin.

`--apply-trailing` is the half that needs no compensation: it crops only the right
and the bottom, so pixel (0,0) and every drawn pixel keep their coordinates. It
leaves out the `SPRITE_CENTRE` sprites, which are placed by the centre of their
canvas, so any crop moves them.

Three parts of the rule look like details and are not:

- **Rounded outward, not to the measured box.** The compensation is
  `trim / unit`, and the blitter multiplies the origin by the same unit again at
  draw time. A trim of 17 px would give 5.667 units, which returns as 17.000002 —
  a sub-pixel origin, resampled because the blit paint carries
  `FILTER_BITMAP_FLAG`. Outward rounding keeps the compensation an exact integer,
  and a side that is trimmed keeps at least one transparent pixel, because that is
  the neighbour the bilinear filter reads at the edge: one to three pixels stay
  behind. That residue is deliberate.
- **Rounded to the sprite grid even for a raw-pixel sprite.** `unit` governs the
  compensation, not the grid: a `CANVAS_PIXELS` sprite writes its origin in
  pixels, but `SpriteGeometryTest` still requires its canvas to be a whole
  multiple of `SPRITE_PIXELS_PER_UNIT` (the swallows' 57 x 54 is 19 x 18 units).
- **The union covers a group, not a sprite.** Sprites chosen from a lookup table
  at draw time share one origin literal, so they must share one crop. Cropping
  each walk frame to its own box would need an origin per frame where there is one
  for all of them, and the frames would jitter horizontally against each other.
  Sprites that merely share an origin *value* — two call sites that happen to pass
  the same number — are not a group and each take their own crop.

`EXCLUSIONS` in `normalize.py` lists the sprites left alone, each with its reason.
An empty list there would be a claim that every sprite can be normalised, which is
not true: the canvas-anchored sky sprites are placed by the centre of their bitmap,
and the sun, the four moon phases and the carved Halloween moon share one origin
constant that would have to be split per sprite before any of them could be cropped.
The drawings a generator writes with their origins in the same run are there too (the fir's snow,
the cars' and the bus's glass and snow, the three crowns with their snow and the limbs, the crests,
the cloud): each lies on another drawing's canvas or is placed by a constant the generator writes,
with a unit of guard for the scissors on every side, and its test fails on any file that is not
the generator's output.

`normalize` runs in check form as part of `all`. Gradle never invokes this tooling,
so `SpriteGeometryTest` on the Kotlin side repeats the part of the invariant that has
to hold in the APK — every canvas on the grid, and the whole set inside its decoded
byte budget — where CI will actually run it.

## Proposal names

The concepts under `concepts/` and the drawings they became carry the names they were chosen
under. The tooling and the code's comments use the English names; older commits use the Italian
ones. The same drawing, under both names (and where it no longer ships, the name that drew it):

| English | Italian, in older commits | What it is |
|---|---|---|
| Broad Oak | «Quercia larga» | a tree that no longer ships (three kinds since decision 126) |
| Scissors | «Forbici» | the sun, moon and star sprites, concept B |
| Relief | «Rilievo» | the people and the boats and dolphins, concept B |
| Mirror | «Specchio» | the lake as a mirror of the sky, S1 |
| Puff | «Batuffolo» | a cloud that no longer ships (decision 129) |
| Dove | «Colomba» | a bird that no longer ships, concept A |
| Swallow | «Rondine» | the bird, B1 |
| Tube | «Tubo» | a storm wave that no longer ships (the crests, decision 125) |
| Coconut | «Cocco» | the palm, concept A |
| Cut-out | «Ritaglio» | the cars of before (decision 121 drew them again) |
| stencil, relief, doll, relief_eyes | `stampino`, `rilievo`, `bambola`, `rilievo_occhi` | the people concepts' folders and styles |
| silhouette, relief, openwork | `sagoma`, `rilievo`, `agiorno` | the sky-and-water concepts' folders and styles |

Two sets of the old names are still read by code, on purpose: the people's busts and the round-2
birds seed their wobble with the old style names, and the building groups `k2_t_gradini*`,
`k2_r_padiglione`, `k2_b_insegna`, `k2_b_smusso` and `k2_s_orologio_c` seed every card in their
group. Renaming them would redraw what they seed (shipped sprites, for the busts and the
buildings), so the generators keep the strings and say why beside them
(`build_people_concepts.py`, `build_skywater_round2.py`, `buildings/names.py`).
