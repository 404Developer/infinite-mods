"""Pictures for the mods' screens, in the same hard-edged pixel art and colours as their blocks.

A machine's screen looks like the front of the machine, with buttons and lights on top.
Each painted pixel spans two layout units. The UI refers to X@2x.png as X.png and the
anchor sets the displayed size of a background.

This has what the screens share. A part is drawn from its outline: a mask of where it is, which
`relief` shades, lit along its upper left and dark along its lower right.
"""

from __future__ import annotations

from pathlib import Path

import numpy as np

from . import pixel as px
from .model import save_png
from .pixel import Ramp

Ink = tuple[Ramp, int]
"""A colour: a tone of a ramp."""


def save(img: np.ndarray, path: Path, *, sprite_sheet: bool = False) -> None:
    # All menus share the client's atlas. Store large backgrounds and animation
    # frames at layout resolution. Small controls keep their double density, as
    # do sprite sheets whose frame coordinates depend on the exact file size.
    height, width = img.shape[:2]
    scale = 4 if sprite_sheet or width * height <= 64 * 64 else 2
    save_png(np.repeat(np.repeat(img, scale, axis=0), scale, axis=1), path)


# --- outlines --------------------------------------------------------------------------------


def box(w: int, h: int, cut: int = 0, corners: str = "all") -> np.ndarray:
    """A rectangle, its corners (all of them, or those at its "top" or "bottom") cut by a slant
    `cut` pixels deep."""
    xx, yy = px.grid(w, h)
    side = np.minimum(xx, w - 1 - xx)
    mask = np.ones((h, w), dtype=bool)
    if corners in ("all", "top"):
        mask &= side + yy >= cut
    if corners in ("all", "bottom"):
        mask &= side + (h - 1 - yy) >= cut
    return mask


def disc(d: int) -> np.ndarray:
    xx, yy = px.grid(d, d)
    c = (d - 1) / 2
    return np.hypot(xx - c, yy - c) <= d / 2 - 0.15


def picture(pattern: tuple[str, ...], mark: str = "#") -> np.ndarray:
    """An outline drawn in text: wherever `mark` is."""
    return np.array([[c == mark for c in row] for row in pattern])


def shifted(mask: np.ndarray, dx: int, dy: int) -> np.ndarray:
    """The mask moved right by dx and down by dy."""
    out = np.zeros_like(mask)
    h, w = mask.shape
    out[max(0, dy) : h + min(0, dy), max(0, dx) : w + min(0, dx)] = mask[max(0, -dy) : h + min(0, -dy), max(0, -dx) : w + min(0, -dx)]
    return out


def shrunk(mask: np.ndarray) -> np.ndarray:
    """The mask without the pixels along its edge."""
    return mask & shifted(mask, 1, 0) & shifted(mask, -1, 0) & shifted(mask, 0, 1) & shifted(mask, 0, -1)


def placed(mask: np.ndarray, w: int, h: int, x: int, y: int) -> np.ndarray:
    """A mask as part of one that's w x h, its top left at (x, y)."""
    out = np.zeros((h, w), dtype=bool)
    out[y : y + mask.shape[0], x : x + mask.shape[1]] = mask
    return out


# --- painting --------------------------------------------------------------------------------


def clear(w: int, h: int) -> np.ndarray:
    return np.zeros((h, w, 4))


def ink(img: np.ndarray, mask: np.ndarray, colour: Ink) -> np.ndarray:
    """Colours in everything under a mask as big as the picture."""
    img[mask, :3] = colour[0](colour[1])
    img[mask, 3] = 1
    return img


def paste(img: np.ndarray, part: np.ndarray, x: int, y: int) -> np.ndarray:
    """Lays a part over a picture, its top left at (x, y); what falls outside is cut off."""
    h, w = img.shape[:2]
    ph, pw = part.shape[:2]
    x0, y0, x1, y1 = max(0, x), max(0, y), min(w, x + pw), min(h, y + ph)
    if x0 < x1 and y0 < y1:
        over = part[y0 - y : y1 - y, x0 - x : x1 - x]
        on = over[..., 3] > 0.5
        img[y0:y1, x0:x1][on] = over[on]
    return img


def relief(
    mask: np.ndarray,
    ramp: Ramp,
    tones,
    light: int | None = None,
    dark: int | None = None,
    rim: Ink | None = None,
) -> np.ndarray:
    """A raised part with this outline: lit along its upper left and dark along its lower right,
    inside a rim of one colour if it has one. The tones are its face's."""
    img = clear(mask.shape[1], mask.shape[0])
    face = mask
    if rim is not None:
        ink(img, mask, rim)
        face = shrunk(mask)
    t = np.broadcast_to(np.asarray(tones), mask.shape).copy()
    if dark is not None:
        t[face & ~(shifted(face, -1, 0) & shifted(face, 0, -1))] = dark
    if light is not None:
        t[face & ~(shifted(face, 1, 0) & shifted(face, 0, 1))] = light
    img[face, :3] = ramp.map(t)[face]
    img[face, 3] = 1
    return img


def well(w: int, h: int, ramp: Ramp, tones, deep: Ink, lip: Ink, cut: int = 0) -> np.ndarray:
    """A recess: dark along its upper left, where its edge shades it, and lit along its lower right."""
    mask = box(w, h, cut)
    img = clear(w, h)
    ink(img, mask, lip)
    ink(img, mask & ~(shifted(mask, 1, 0) & shifted(mask, 0, 1)), deep)
    face = shrunk(mask)
    img[face, :3] = ramp.map(np.broadcast_to(np.asarray(tones), mask.shape))[face]
    return img


def tiled(w: int, h: int, seed: int, base: int, tw: int = 6, th: int = 3, p: float = 0.22, up: float = 0.5) -> np.ndarray:
    """The tones of a face cut into tiles, some of them a tone off."""
    xx, yy = px.grid(w, h)
    return base + px.tiles(xx, yy, seed, tw=tw, th=th, p=p, up=up)


def symbol(pattern: tuple[str, ...], ramp: Ramp, tones: tuple[int, int, int], mark: str = "#") -> np.ndarray:
    """A picture drawn in text, wherever `mark` is: lit where nothing is above it, dark where
    nothing is below."""
    on = picture(pattern, mark)
    light, middle, dark = tones
    t = np.where(~shifted(on, 0, 1), light, np.where(~shifted(on, 0, -1), dark, middle))
    img = clear(on.shape[1], on.shape[0])
    img[on, :3] = ramp.map(t)[on]
    img[on, 3] = 1
    return img


def middle(outer: int, inner: int) -> int:
    """Where something `inner` wide starts, in the middle of something `outer` wide."""
    return (outer - inner) // 2


LOOKS = ("", "Hovered", "Pressed")
"""How a button looks: as it is, pointed at, and pressed."""

CROSS = (
    "##.....##",
    "###...###",
    ".###.###.",
    "..#####..",
    "...###...",
    "..#####..",
    ".###.###.",
    "###...###",
    "##.....##",
)
"""What's on the button that closes a screen."""
