"""Pictures for the mods' screens, in the same hard-edged pixel art and colours as their blocks.

Each is drawn small, a pixel of it to every two of the screen's, and saved at twice the screen's
size, as the game's own are: a file named X@2x.png is the picture that a screen calls X.png.
"""

from __future__ import annotations

from pathlib import Path

import numpy as np

from . import pixel as px
from .model import save_png
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL

SCALE = 4
"""How many pixels of the file each pixel drawn is, across."""


def save(img: np.ndarray, path: Path) -> None:
    save_png(np.repeat(np.repeat(img, SCALE, axis=0), SCALE, axis=1), path)


def _clear(w: int, h: int) -> np.ndarray:
    return np.zeros((h, w, 4))


def _cut_corners(img: np.ndarray) -> np.ndarray:
    for y in (0, -1):
        for x in (0, -1):
            img[y, x] = 0
    return img


def _plate(w: int, h: int, seed: int, base: int = 2, light: int = 4) -> np.ndarray:
    """A sheet of graphite: a dark outline, lit along its top and left."""
    xx, yy = px.grid(w, h)
    img = px.image(FRAME, base + px.tiles(xx, yy, seed, tw=4, th=2, p=0.14, up=0.6))
    px.border(img, FRAME, 1, 1, w - 2, h - 2, top=light, left=min(light, base + 1), bottom=max(0, base - 1), right=max(0, base - 1))
    px.border(img, FRAME, 0, 0, w - 1, h - 1, top=0)
    return img


# --- the battery's ---------------------------------------------------------------------------

SIDE = (48, 42)
"""A button for one of a block's sides, and the well in it that shows what that side does."""
SIDE_WELL = (4, 11, 43, 39)

CELLS = 8
CELL = (22, 15)
"""A lit cell, and where the first is in the gauge and how far apart they stand."""
CELL_AT = (8, 12)
CELL_PITCH = 19
GAUGE = (38, 172)


def side_button(look: str = "") -> np.ndarray:
    """One side of a block: a graphite plate with a dark well let into it. Pointed at, its rim
    lights up teal; pressed, it sinks."""
    w, h = SIDE
    img = _plate(w, h, 61, base=1 if look == "Pressed" else 2, light=1 if look == "Pressed" else 4)
    x0, y0, x1, y1 = SIDE_WELL
    xx, yy = px.grid(x1 - x0 + 1, y1 - y0 + 1)
    img[y0 : y1 + 1, x0 : x1 + 1, :3] = FRAME.map(np.where(px.tiles(xx, yy, 67, tw=6, th=2, p=0.18) < 0, 1, 0))
    px.border(img, FRAME, x0, y0, x1, y1, top=0, left=0, bottom=3, right=3)
    for x, y in ((2, 2), (w - 4, 2)):
        px.screw(img, x, y, FRAME)
        px.put(img, FRAME, 4, x + 1, y + 1)
    if look == "Hovered":
        px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, top=4, left=4, bottom=3, right=3)
        px.border(img, DEEP_TEAL, 1, 1, w - 2, h - 2, top=2, left=2, bottom=1, right=1)
    return _cut_corners(img)


# What a side does, as seen from outside the block: # is drawn, with light on its upper edges.
_IMPORT = (
    "....####....",
    "....####....",
    "....####....",
    "..########..",
    "...######...",
    "....####....",
    ".....##.....",
    "............",
    "##........##",
    "##........##",
    "############",
    "############",
)
_EXPORT = (
    ".....##.....",
    "....####....",
    "...######...",
    "..########..",
    "....####....",
    "....####....",
    "....####....",
    "............",
    "##........##",
    "##........##",
    "############",
    "############",
)
_OFF = (
    "............",
    ".##......##.",
    ".###....###.",
    "..###..###..",
    "...######...",
    "....####....",
    "....####....",
    "...######...",
    "..###..###..",
    ".###....###.",
    ".##......##.",
    "............",
)


def _icon(pattern: tuple[str, ...], ramp: px.Ramp, tones: tuple[int, int, int]) -> np.ndarray:
    """A picture from a pattern: lit where nothing is above it, dark where nothing is below."""
    on = np.array([[c == "#" for c in row] for row in pattern])
    above = np.vstack([np.zeros((1, on.shape[1]), dtype=bool), on[:-1]])
    below = np.vstack([on[1:], np.zeros((1, on.shape[1]), dtype=bool)])
    light, middle, dark = tones
    img = _clear(on.shape[1], on.shape[0])
    tone = np.where(~above, light, np.where(~below, dark, middle))
    img[on, :3] = ramp.map(tone)[on]
    img[on, 3] = 1
    return img


def import_icon() -> np.ndarray:
    return _icon(_IMPORT, TEAL, (3, 2, 1))


def export_icon() -> np.ndarray:
    return _icon(_EXPORT, AMBER, (4, 2, 1))


def off_icon() -> np.ndarray:
    return _icon(_OFF, PEARL, (2, 0, 0))


def _cap(img: np.ndarray, x: int, y: int) -> None:
    """One of the amber caps on a battery's corners."""
    px.rect(img, AMBER, 2, x, y, x + 5, y + 5)
    px.border(img, AMBER, x, y, x + 5, y + 5, top=4, left=3, bottom=1, right=1)
    px.rect(img, FRAME, 0, x + 2, y + 2, x + 3, y + 3)


def gauge() -> np.ndarray:
    """A battery, opened up to show the slots its cells stand in: a graphite frame with amber caps
    on its corners, round a deep teal panel."""
    w, h = GAUGE
    img = _plate(w, h, 71)
    x0, y0 = CELL_AT
    cw, ch = CELL
    # The panel, and a lit edge round it.
    top, bottom = y0 - 2, y0 + (CELLS - 1) * CELL_PITCH + ch + 1
    xx, yy = px.grid(cw + 6, bottom - top + 1)
    img[top : bottom + 1, x0 - 3 : x0 + cw + 3, :3] = DEEP_TEAL.map(2 + px.tiles(xx, yy, 73, tw=4, th=3, p=0.25, up=0.3))
    px.border(img, DEEP_TEAL, x0 - 3, top, x0 + cw + 2, bottom, top=1, left=1, bottom=4, right=3)
    px.border(img, FRAME, x0 - 4, top - 1, x0 + cw + 3, bottom + 1, top=0, left=0, bottom=3, right=3)
    for k in range(CELLS):
        y = y0 + k * CELL_PITCH
        # A slot: dark glass, with a streak of light down it and its lower lip lit.
        px.rect(img, DEEP_TEAL, 0, x0 - 1, y - 1, x0 + cw, y + ch)
        px.border(img, FRAME, x0 - 1, y - 1, x0 + cw, y + ch, top=0, left=0)
        px.rect(img, DEEP_TEAL, 3, x0 - 1, y + ch, x0 + cw, y + ch)
        px.rect(img, DEEP_TEAL, 2, x0 + cw, y - 1, x0 + cw, y + ch - 1)
        for i in range(ch - 4):
            px.rect(img, DEEP_TEAL, 1, x0 + 5 - i // 3, y + 2 + i, x0 + 6 - i // 3, y + 2 + i)
    for x in (2, w - 8):
        for y in (2, h - 8):
            _cap(img, x, y)
    # The core of its crown.
    px.rect(img, FRAME, 0, w // 2 - 5, 3, w // 2 + 4, 6)
    px.rect(img, EMERALD, 2, w // 2 - 4, 4, w // 2 + 3, 5)
    px.rect(img, EMERALD, 4, w // 2 - 1, 4, w // 2, 5)
    px.rect(img, EMERALD, 1, w // 2 - 4, 5, w // 2 - 3, 5)
    px.rect(img, EMERALD, 1, w // 2 + 2, 5, w // 2 + 3, 5)
    return _cut_corners(img)


def cell() -> np.ndarray:
    """A lit cell: emerald, darker at its edges, with a pale hot core."""
    w, h = CELL
    xx, yy = px.grid(w, h)
    dx, dy = np.abs(xx - (w - 1) / 2), np.abs(yy - (h - 1) / 2)
    t = np.full((h, w), 2)
    t = np.where((dx < 8) & (dy < 4) & (dx + dy < 10), 3, t)
    t = np.where((dx < 5) & (dy < 2) & (dx + dy < 6), 4, t)
    t[-2, :], t[:, -2] = np.minimum(t[-2, :], 1), np.minimum(t[:, -2], 1)
    t[-1, :], t[:, -1] = 0, 0
    t[0, :], t[:, 0] = 3, np.maximum(t[:, 0], 2)
    t[2, 2:5], t[3, 2] = 4, 4
    return px.image(EMERALD, t)


def save_battery(folder: Path) -> None:
    """The pictures on a battery's screen."""
    save(gauge(), folder / "Gauge@2x.png")
    save(cell(), folder / "Cell@2x.png")
    for look in ("", "Hovered", "Pressed"):
        save(side_button(look), folder / f"Side{look}@2x.png")
    save(import_icon(), folder / "Import@2x.png")
    save(export_icon(), folder / "Export@2x.png")
    save(off_icon(), folder / "Off@2x.png")
