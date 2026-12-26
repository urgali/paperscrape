"""The shipped PNGs, measured once for the whole run. Not a test module: discovery collects `test*.py` only.

Every test that reads the measurements of `res/drawable-nodpi` takes them from here; no test writes there, and a
`SpriteMeasurement` is frozen, so one measuring pass serves them all.
"""
from __future__ import annotations

import functools
import sys
from pathlib import Path

TOOL_ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(TOOL_ROOT))

from paperscrape_assets import inventory  # noqa: E402

RUNTIME_DIR = TOOL_ROOT.parent.parent / "app/src/main/res/drawable-nodpi"


@functools.lru_cache(maxsize=1)
def _measured() -> tuple[inventory.SpriteMeasurement, ...]:
    return tuple(inventory.measure_directory(RUNTIME_DIR))


def shipped_measurements() -> dict[str, inventory.SpriteMeasurement]:
    """Every shipped PNG's measurement by name, in a new dict at each call."""
    return {m.name: m for m in _measured()}
