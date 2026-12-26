# Sky-and-water drawings

The scripts that drew the dolphin and the sailboat (hull and sail) the app ships, beside their
proposals. Run them from `tools/assets`, in the tooling's environment ([Setup](../../README.md#setup)).
The cloud the app ships comes from `scene/build_scene.py` and the swallows from `birds/build_birds.py`.

- **`build_skywater_concepts.py`** draws the bird, the cloud, the dolphin, the hull and the sail
  in three styles, `silhouette`, `relief` and `openwork`, and writes `<style>/svg/<name>.svg` and
  `.png` and `<style>/sprites.concept.json`; with no argument it builds all three. The `relief`
  dolphin, hull and sail are the drawings that ship. Every other script here, and the rainbird
  script, imports from it.
- **`build_skywater_round2.py`**, **`_round3.py`** and **`_round4.py`** draw further proposals of the
  cloud and the bird into `round2/`, `round3/` and `round4/`; none of them ships.
- **`promote_v4_26.py`** wrote the chosen drawings into `sources/svg/`, with the dolphin's papers
  derived for contrast on the water (`LakeContrastTest`). It refuses to run without
  `--overwrite-shipped-sources`: the shipped dolphin, hull and sail are cropped to their content, and the bird and the
  cloud it writes are not the shipped ones, so running it would put drawings back that the app does not draw.

So the shipped dolphin, hull and sail differ from `relief/svg/` only in their cropped canvas
(`width`, `height`, `viewBox`) and, for the dolphin, in those derived papers. The round-2 birds
seed their wobble with the style names they were first drawn under (`SEED_STYLE` in
`build_skywater_round2.py`); changing those strings would redraw them.
