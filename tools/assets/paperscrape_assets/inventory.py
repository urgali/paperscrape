"""Measurement of the shipped runtime PNGs.

This module only reads. It is what lets a claim about the asset set be checked
rather than repeated: a figure about the shipped PNGs -- size, decoded bytes,
padding -- comes from here, is written to `reports/runtime-inventory.md`, and can be
re-derived by running the tool again.

Two measurements are worth explaining.

**Decoded bytes** are ``width * height * 4``, not the file size. Android decodes
into ``ARGB_8888`` regardless of how well the PNG compressed, so a small file
with a large canvas costs full price in memory, which is why the asset set takes
a small fraction on disk of what it takes decoded.

**Transparent padding** is measured against the alpha bounding box, so a sprite
with no alpha channel at all reports zero padding rather than being skipped. A
PNG saved without an alpha channel is fully opaque by definition, which is a real
property of the asset and not a missing measurement.
"""

from __future__ import annotations

import hashlib
import io
from dataclasses import asdict, dataclass
from pathlib import Path

import numpy as np
from PIL import Image

from .raster import Raster

#: An asset's authoring oversample. Mirrors `SpriteBlitter.SPRITE_PIXELS_PER_UNIT`
#: on the Kotlin side; a sprite in the SCENE_UNITS convention is authored at this
#: multiple of its on-screen size, so its pixel dimensions should be a multiple
#: of it.
SPRITE_PIXELS_PER_UNIT = 3


@dataclass(frozen=True)
class SpriteMeasurement:
    """Everything measurable about one PNG, with no interpretation applied."""

    name: str
    width: int
    height: int
    mode: str
    has_alpha_channel: bool
    file_bytes: int
    decoded_bytes: int
    content_bbox: tuple[int, int, int, int] | None
    content_width: int
    content_height: int
    #: Share of the content box that carries ink, and the fullest row and column of the same
    #: profile, as fractions of the box; written to `reports/runtime-inventory.json`. The crowns'
    #: occlusion geometry (`SpriteOccluderTable.kt`) is measured with the same ink rule by
    #: `build_occluder_table.py` and re-measured by `SpriteOccluderTableFreshnessTest`.
    content_coverage: float
    content_row_max: float
    content_column_max: float
    #: The same profile at two bands (upper half, lower half of the content box): each band's own
    #: coverage and the x of its ink centroid, as fractions of the content box.
    content_band_coverage: tuple[float, float]
    content_band_centre_x: tuple[float, float]
    transparent_padding_bytes: int
    transparent_padding_fraction: float
    opaque_rgb_count: int
    distinct_colour_count: int
    fully_opaque: bool
    on_grid: bool
    sha256: str
    #: SHA-256 of the **decoded RGBA pixels**, not of the file.
    #:
    #: The duplicate check compares this rather than :attr:`sha256`, as the rasterizer probe
    #: does: a file digest measures the compressor too. Two files holding the identical drawing,
    #: written by different encoder settings or at different times, get different file digests,
    #: and a check keyed on them could not find one drawing under two names.
    pixels_sha256: str

    def as_dict(self) -> dict[str, object]:
        return asdict(self)


def _content_profile(
    alpha: np.ndarray,
    bbox: tuple[int, int, int, int] | None,
) -> tuple[float, float, float, tuple[float, float], tuple[float, float]]:
    """The ink profile of the content box: how much of it is solid, and where.

    **A pixel counts as ink at alpha > 0, not at alpha = 255.** An antialiased edge stops part of
    the light behind it, and an occlusion box is a claim about what is hidden; counting only the
    fully opaque pixels would give `palmtree_fronds` 0.4750 instead of 0.5104 and declare less
    solid than the drawing has. Weighting each pixel by its own alpha instead -- the physically
    exact reading -- gives 0.4932, between the two and within 2% of the figure used: the choice
    is visible in the third decimal and nowhere else, and the generous one is the safe one for a
    rule whose failure mode is declaring a shop unhidden when it is hidden.

    Returns the whole-box coverage, the fullest single row and the fullest single column (each as
    a fraction of the box's width and height), and the same coverage plus the ink's centre of x
    for the upper and lower halves of the box.
    """
    if bbox is None:
        return 0.0, 0.0, 0.0, (0.0, 0.0), (0.5, 0.5)
    ink = alpha[bbox[1]:bbox[3], bbox[0]:bbox[2]] > 0
    height, width = ink.shape
    if height == 0 or width == 0:
        return 0.0, 0.0, 0.0, (0.0, 0.0), (0.5, 0.5)
    coverage = float(ink.sum()) / (height * width)
    row_max = float(ink.sum(axis=1).max()) / width
    column_max = float(ink.sum(axis=0).max()) / height

    band_coverage: list[float] = []
    band_centre_x: list[float] = []
    for index in range(2):
        top = (index * height) // 2
        bottom = ((index + 1) * height) // 2
        band = ink[top:bottom]
        rows = bottom - top
        band_coverage.append(float(band.sum()) / (rows * width) if rows else 0.0)
        columns = band.sum(axis=0)
        total = float(columns.sum())
        if total:
            centre = float((columns * (np.arange(width) + 0.5)).sum()) / total / width
        else:
            centre = 0.5
        band_centre_x.append(centre)

    return (
        coverage,
        row_max,
        column_max,
        (band_coverage[0], band_coverage[1]),
        (band_centre_x[0], band_centre_x[1]),
    )


def measure_image(name: str, image: Image.Image, file_bytes: int, sha256: str) -> SpriteMeasurement:
    rgba = image.convert("RGBA")
    pixels = np.array(rgba)
    pixels_sha256 = hashlib.sha256(pixels.tobytes()).hexdigest()
    alpha = pixels[..., 3]
    width, height = rgba.size

    bbox = rgba.getchannel("A").getbbox()
    if bbox is None:
        content_w = content_h = 0
    else:
        content_w = bbox[2] - bbox[0]
        content_h = bbox[3] - bbox[1]

    coverage, row_max, column_max, band_coverage, band_centre_x = _content_profile(alpha, bbox)

    decoded = width * height * 4
    padding = decoded - content_w * content_h * 4

    # Each colour as one integer -- RGB in 24 bits, RGBA in the pixel's own 32 -- so counting the
    # distinct ones is a flat unique rather than a row-by-row one.
    opaque = alpha == 255
    rgb = (pixels[..., 0].astype(np.uint32) << 16) | (pixels[..., 1].astype(np.uint32) << 8) | pixels[..., 2]
    opaque_rgb_count = int(len(np.unique(rgb[opaque])))
    distinct = int(len(np.unique(pixels.view(np.uint32))))

    return SpriteMeasurement(
        name=name,
        width=width,
        height=height,
        mode=image.mode,
        has_alpha_channel=image.mode in ("RGBA", "LA") or "transparency" in image.info,
        file_bytes=file_bytes,
        decoded_bytes=decoded,
        content_bbox=tuple(bbox) if bbox else None,
        content_width=content_w,
        content_height=content_h,
        content_coverage=coverage,
        content_row_max=row_max,
        content_column_max=column_max,
        content_band_coverage=band_coverage,
        content_band_centre_x=band_centre_x,
        transparent_padding_bytes=padding,
        transparent_padding_fraction=(padding / decoded) if decoded else 0.0,
        opaque_rgb_count=opaque_rgb_count,
        distinct_colour_count=distinct,
        fully_opaque=bool(opaque.all()),
        on_grid=(width % SPRITE_PIXELS_PER_UNIT == 0 and height % SPRITE_PIXELS_PER_UNIT == 0),
        sha256=sha256,
        pixels_sha256=pixels_sha256,
    )


def measure_file(path: Path) -> SpriteMeasurement:
    data = path.read_bytes()
    with Image.open(io.BytesIO(data)) as image:
        return measure_image(
            name=path.stem,
            image=image,
            file_bytes=len(data),
            sha256=hashlib.sha256(data).hexdigest(),
        )


def measure_raster(name: str, raster: Raster) -> SpriteMeasurement:
    image = Image.fromarray(raster.pixels, mode="RGBA")
    return measure_image(
        name=name,
        image=image,
        file_bytes=len(raster.png_bytes),
        sha256=raster.sha256,
    )


def measure_directory(directory: Path) -> list[SpriteMeasurement]:
    return [measure_file(p) for p in sorted(directory.glob("*.png"))]


def duplicate_groups(measurements: list[SpriteMeasurement]) -> dict[str, list[str]]:
    """Names grouped by content hash, keeping only groups with more than one."""
    by_hash: dict[str, list[str]] = {}
    for m in measurements:
        # Keyed on the **pixel** digest, not the file's: two encodings of one drawing have
        # different file bytes, and a count keyed on the file would miss them.
        by_hash.setdefault(m.pixels_sha256, []).append(m.name)
    return {h: sorted(names) for h, names in by_hash.items() if len(names) > 1}
