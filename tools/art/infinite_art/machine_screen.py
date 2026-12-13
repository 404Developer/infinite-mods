"""The screens of Circuitry's machines. Each is its machine's front, opened up: pearl pillars under
the machine's own top, and in the window between them, on a circuit board of deep teal, what it
works on, a display of the energy it holds, and a button for each of its sides. Under the window a
drawer is pulled out, with what the player carries.
"""

from __future__ import annotations

import math
from pathlib import Path

import numpy as np

from . import pixel as px
from .battery_screen import CLOSE_AT, COMMA, DIGIT_PITCH, DIGITS, PLATE, board, pillar, side_button
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL
from .screen import LOOKS, box, clear, ink, paste, placed, relief, save, tiled, well

# Where everything is, in pixels of the picture: the screens' own layouts put the buttons, the slots
# and the parts that light up at twice these.
SIZE = (300, 372)
LID = (20, 40)
"""The lid's top and bottom."""
STRIP = 47
"""The bottom of the graphite strip under it."""
WINDOW = (25, 47, 274, 190)
"""The window's outer edges."""
BOARD = (30, 52, 269, 185)
"""The circuit board in it."""
PANEL = (34, 55, 155, 122)
"""Where the machine itself is."""
DISPLAY = (160, 55, 265, 122)
DIGIT_AT = (170, 60)
"""Where the display's first digit is."""
DISPLAY_BAR = 92
"""The line across the display, between what it holds and what goes in and out."""
STATUS = (34, 125, 265, 139)
"""The strip that says how the machine is getting on."""
SIDE = (37, 42)
"""A button for one of the machine's sides."""
SIDE_AT = (34, 142)
SIDE_PITCH = 39
SIDE_WELL = (3, 11, 33, 39)
DRAWER = (6, 195, 293, 362)
SLOT = 28
"""How big a slot for something the player carries is, and how far apart they are."""
SLOT_PITCH = 30
SLOTS_AT = (16, 204)
HOTBAR_Y = 326
MACHINE_SLOT = 30
"""How big one of the machine's own slots is."""

CLOSE = (CLOSE_AT[0], LID[0] + 3)
"""Where the button that closes the screen is."""


# --- the machines' slots ------------------------------------------------------------------------


def slot(size: int, machine: bool = False) -> np.ndarray:
    """A slot: dark, lit along its lower right; one of the machine's own is dark glass."""
    if machine:
        return well(size, size, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4))
    img = well(size, size, FRAME, 1, (FRAME, 0), (FRAME, 4))
    # Darker toward its upper left, where its edge shades it.
    px.rect(img, FRAME, 0, 1, 1, size - 2, 2)
    px.rect(img, FRAME, 0, 1, 1, 2, size - 2)
    return img


def _slot_frame() -> np.ndarray:
    """The pearl frame round one of the machine's slots."""
    n = MACHINE_SLOT + 6
    img = relief(box(n, n, 2), PEARL, tiled(n, n, 157, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0))
    return paste(img, slot(MACHINE_SLOT, machine=True), 3, 3)


def _plate(w: int, h: int, seed: int) -> np.ndarray:
    """A graphite plate, a screw in each corner."""
    img = relief(box(w, h, 1), FRAME, tiled(w, h, seed, 2, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0))
    for x in (2, w - 4):
        for y in (2, h - 4):
            px.screw(img, x, y, FRAME)
            px.put(img, FRAME, 4, x + 1, y + 1)
    return img


_CHEVRON = ("#...", "##..", ".##.", "..##", ".##.", "##..", "#...")


def _chevrons(img: np.ndarray, x: int, y: int, count: int, tones=(0, 1, 2)) -> None:
    """Arrowheads pointing right, each brighter than the last."""
    for k in range(count):
        for j, row in enumerate(_CHEVRON):
            for i, mark in enumerate(row):
                if mark == "#":
                    px.put(img, AMBER, tones[min(k, len(tones) - 1)], x + 5 * k + i, y + j)


# --- the generator -----------------------------------------------------------------------------

FLAME = 8
"""How many sizes its fire burns at, the biggest when it has just been lit."""
GEN_SLOT_AT = (43, 79)
"""Where its slot is."""
FIRE_AT = (99, 64)
"""Where the fire is, and how big."""
FIRE = (48, 48)

# The tongues of the fire: where each is, how tall, how wide to either side, and which way its tip
# leans.
_TONGUES = ((4, 21, 7, 1), (14, 36, 9, -2), (25, 47, 10, 2), (36, 33, 9, -1), (44, 23, 7, -2))


def _fire_shape(share: float, narrow: float = 0.0, size: tuple[int, int] = FIRE, tongues=_TONGUES) -> np.ndarray:
    """Where the fire is at a share of its height; or the part of it that's `narrow` in from its
    edge and as much lower."""
    w, h = size
    xx, yy = px.grid(w, h)
    up = h - 1 - yy
    on = up < 5 * share - narrow * 0.6
    for at, tall, wide, lean in tongues:
        tall = tall * share - narrow * 1.7
        wide = wide - narrow
        if tall <= 0 or wide <= 0:
            continue
        rise = np.clip(up / tall, 0, 1)
        # Broad at the foot, swelling a little, then drawn out to a tip.
        reach = wide * np.where(rise < 0.25, 0.9 + 0.4 * rise, 1.0 - (np.maximum(rise - 0.25, 0) / 0.75) ** 1.4)
        on |= (np.abs(xx - at - lean * rise**2) <= reach - 0.4) & (up < tall)
    return on


def flame(size: int) -> np.ndarray:
    """The fire, at one of its sizes from 1 up: deep orange at its edges, to a pale heart. Each
    covers all those smaller."""
    img = clear(*FIRE)
    share = 0.3 + 0.7 * size / FLAME
    for tone, narrow in ((0, 0), (1, 1.2), (2, 2.8), (3, 5), (4, 7.2)):
        ink(img, _fire_shape(share, narrow), (AMBER, tone))
    return img


def grate() -> np.ndarray:
    """The bars in front of the fire."""
    w, h = FIRE
    img = clear(w, h)
    for y in (14, 30):
        for j, tone in enumerate((0, 4, 2, 1, 0)):
            bar = np.zeros((h, w), dtype=bool)
            bar[y + j, :] = True
            ink(img, bar, (FRAME, tone))
    return img


def _bricks(w: int, h: int, seed: int) -> np.ndarray:
    """Dark bricks."""
    xx, yy = px.grid(w, h)
    course = yy // 5
    u = xx + 5 * (course % 2)
    joint = (yy % 5 == 4) | (u % 10 == 9)
    t = np.where(joint, 0, 1 + np.maximum(px.tiles(u, yy, seed, tw=10, th=5, p=0.3, brick=False), 0))
    return px.image(FRAME, t)


def _mouth(w: int, h: int, seed: int) -> np.ndarray:
    """An opening in a heavy graphite frame, dark bricks inside."""
    ow, oh = w + 12, h + 12
    img = relief(box(ow, oh, 3), FRAME, tiled(ow, oh, seed, 3, tw=4, th=3, p=0.2, up=0.4), light=4, dark=1, rim=(FRAME, 0))
    ink(img, placed(box(w + 4, h + 4), ow, oh, 4, 4), (FRAME, 0))
    px.rect(img, FRAME, 4, 4, h + 8, w + 7, h + 8)
    px.rect(img, FRAME, 3, w + 8, 4, w + 8, h + 7)
    paste(img, _bricks(w, h, seed + 1), 6, 6)
    # Shade from the frame, along the top.
    for y, tone in ((6, 0), (7, 0)):
        px.rect(img, FRAME, tone, 6, y, w + 5, y)
    return img


def _generator_panel(img: np.ndarray) -> None:
    x0, y0, x1, y1 = PANEL
    paste(img, _plate(x1 - x0 + 1, y1 - y0 + 1, 163), x0, y0)
    sx, sy = GEN_SLOT_AT
    paste(img, _slot_frame(), sx - 3, sy - 3)
    fx, fy = FIRE_AT
    paste(img, _mouth(FIRE[0], FIRE[1], 167), fx - 6, fy - 6)
    # The chute from the slot to the fire.
    cx, cy = sx + MACHINE_SLOT + 3, sy + 9
    chute = well(fx - 5 - cx, 13, FRAME, 0, (FRAME, 0), (FRAME, 4))
    paste(img, chute, cx, cy)
    _chevrons(img, cx + 2, cy + 3, 2, tones=(1, 2))


def _drum(w: int, h: int) -> np.ndarray:
    """A graphite drum with amber bands, on its side."""
    xx, yy = px.grid(w, h)
    share = yy / (h - 1)
    t = np.select([share < 0.1, share < 0.3, share < 0.55, share < 0.8], [2, 4, 3, 2], 1)
    img = px.image(FRAME, t)
    band = np.zeros((h, w), dtype=bool)
    for k in range(3):
        x = round((k + 0.5) * w / 3) - 6
        band[:, x : x + 12] = True
        img[:, [x - 1, x + 12], :3] = FRAME(0)
    amber = px.image(AMBER, np.select([share < 0.1, share < 0.3, share < 0.55, share < 0.8], [2, 4, 3, 2], 1))
    img[band] = amber[band]
    img[0, :, :3] = np.where(band[0, :, None], AMBER(0), FRAME(0))
    img[-1, :, :3] = FRAME(0)
    return img


def _generator_top(img: np.ndarray) -> None:
    w = SIZE[0]
    top = LID[0]
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 173, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 6)
    # The drum, between its brackets.
    paste(img, _drum(98, 13), 46, 1)
    for x, ramp in ((36, FRAME), (143, AMBER)):
        bracket = relief(box(12, 17, 1, "top"), ramp, 2, light=4, dark=1, rim=(ramp, 0))
        paste(bracket, well(6, 6, FRAME, 1, (FRAME, 0) if ramp is FRAME else (AMBER, 0), (ramp, 3)), 3, 5)
        paste(img, bracket, x, 0)
    # The chimney.
    paste(img, relief(box(54, 6, 1, "top"), PEARL, tiled(54, 6, 179, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), 196, top - 10)
    paste(img, relief(box(38, 10), FRAME, tiled(38, 10, 181, 2, p=0.2), light=3, dark=0, rim=(FRAME, 0)), 204, 4)
    for y, tone in ((6, 3), (7, 2), (8, 1)):
        px.rect(img, AMBER, tone, 205, y, 240, y)
    paste(img, relief(box(46, 6, 1), PEARL, tiled(46, 6, 191, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), 200, 0)


# --- the furnace -------------------------------------------------------------------------------

COIL = 8
"""How many parts its coils light up in, from left to right."""
IN_AT = (40, 74)
"""Where its slots are: what goes in, and what comes out."""
OUT_AT = (120, 74)
OVEN_AT = (79, 65)
"""Where the inside of its oven is, and how big."""
OVEN = (32, 48)

_RODS = (6, 21, 36)


def _rods(img: np.ndarray, ramp) -> None:
    """Three heating rods across the oven, with rings round them."""
    w, _ = OVEN
    for y in _RODS:
        for j, tone in enumerate((3, 4, 3, 2, 1, 0)):
            px.rect(img, ramp, tone, 0, y + j, w - 1, y + j)
        for x in range(3, w, 8):
            px.rect(img, ramp, 1, x, y, x + 1, y + 5)
            px.rect(img, ramp, 0, x + 1, y, x + 1, y + 5)


def oven(lit: bool) -> np.ndarray:
    """The inside of the oven: coils across dark bricks, that glow when it's lit."""
    w, h = OVEN
    img = _bricks(w, h, 193)
    if lit:
        _, yy = px.grid(w, h)
        near = np.min([np.abs(yy - (y + 2.5)) for y in _RODS], axis=0)
        joint = np.isclose(img[..., :3], FRAME(0)).all(axis=-1)
        img[(near < 7) & ~joint, :3] = AMBER(0)
        img[(near < 4.6) & ~joint, :3] = AMBER(1)
    _rods(img, AMBER if lit else FRAME)
    return img


def coil(part: int) -> np.ndarray:
    """One part of the oven, lit: the first is 1, at its left."""
    n = OVEN[0] // COIL
    return oven(True)[:, (part - 1) * n : part * n]


def _furnace_panel(img: np.ndarray) -> None:
    x0, y0, x1, y1 = PANEL
    paste(img, _plate(x1 - x0 + 1, y1 - y0 + 1, 197), x0, y0)
    ox, oy = OVEN_AT
    w, h = OVEN
    paste(img, _mouth(w, h, 199), ox - 6, oy - 6)
    paste(img, oven(False), ox, oy)
    for x, y in (IN_AT, OUT_AT):
        paste(img, _slot_frame(), x - 3, y - 3)


def _furnace_top(img: np.ndarray) -> None:
    w = SIZE[0]
    top = LID[0]
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 211, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 5)
    paste(img, relief(box(208, 7, 2, "top"), PEARL, tiled(208, 7, 223, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), 46, top - 9)
    # The fins, with the heat showing between them.
    glow = well(180, 5, AMBER, 1, (FRAME, 0), (FRAME, 3))
    px.rect(glow, AMBER, 3, 1, 2, 178, 2)
    paste(img, glow, 60, top - 13)
    for k in range(10):
        fin = relief(box(11, 15, 1, "top"), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
        paste(img, fin, 60 + round(k * (180 - 11) / 9), 0)


# --- the large generator -------------------------------------------------------------------------

RISE = 24
"""How much taller its screen is than the others: its pistons stand on the lid, so everything from
there down is as much lower on it."""
LARGE_PANEL = (34, 55, 147, 122)
LARGE_DISPLAY = (152, 55, 265, 122)
LARGE_DIGITS = 7
LARGE_DIGIT_AT = (157, 60)
FUELS = 3
FUEL_AT = (44, 60)
"""Where the first of its slots is, and how far apart they are."""
FUEL_PITCH = 32
FIREBOX_AT = (45, 99)
"""Where the inside of its firebox is, and how big."""
FIREBOX = (92, 19)
FIRES = 2
"""How many looks its fire has."""
STROKES = 8
"""How many pictures there are of its pistons, through one stroke."""
STROKE_AT = (26, 0)
"""Where those are, and how big."""
STROKE = (248, 18)
LAMPS_AT = (137, 27)
"""Where its lamps are, and how big."""
LAMPS = (26, 7)

# Where each piston's cylinder is, from the left of the screen, and how far through its stroke the
# piston starts: as on the block itself (piston_phase, in the art's build).
_CYLINDERS = ((26, 2 / 3), (58, 1 / 3), (90, 0), (182, 1 / 2), (214, 5 / 6), (246, 1 / 6))
_CYLINDER = 28
_PISTON = (22, 10)
_REACH = 8

_WIDE_TONGUES = (
    ((2, 13, 7, 2), (13, 20, 9, -2), (25, 14, 8, 2), (37, 22, 10, -3), (49, 15, 8, 2), (60, 21, 10, 3), (71, 14, 8, -2), (82, 19, 9, 2), (91, 12, 7, -2)),
    ((3, 17, 8, -2), (14, 14, 8, 2), (24, 21, 10, 2), (36, 15, 8, 2), (47, 22, 10, -3), (58, 14, 8, -2), (69, 20, 10, 2), (80, 14, 8, -2), (90, 17, 8, 2)),
)


def firebox(look: int) -> np.ndarray:
    """The inside of the firebox, behind its bars: dark bricks, and the fire in one of its looks,
    the first being 1; or none at 0."""
    w, h = FIREBOX
    img = _bricks(w, h, 257)
    px.rect(img, FRAME, 0, 0, 0, w - 1, 1)
    if look:
        for tone, narrow in ((0, 0), (1, 1.2), (2, 2.6), (3, 4.4), (4, 6)):
            ink(img, _fire_shape(0.8, narrow, FIREBOX, _WIDE_TONGUES[look - 1]), (AMBER, tone))
    for y in (6, 13):
        for j, tone in enumerate((4, 1, 0)):
            px.rect(img, FRAME, tone, 0, y + j, w - 1, y + j)
    return img


def strokes(picture: int) -> np.ndarray:
    """The pistons at one moment of their stroke, the first being 1."""
    img = clear(*STROKE)
    pw, ph = _PISTON
    for x, phase in _CYLINDERS:
        share = (1 - math.cos(2 * math.pi * ((picture - 1) / STROKES + phase))) / 2
        y = _REACH - round(_REACH * share)
        left = x - STROKE_AT[0] + (_CYLINDER - pw) // 2
        rod = relief(box(10, STROKE[1] - y - ph + 1), PEARL, 2, light=3, dark=0, rim=(FRAME, 0))
        paste(img, rod, left + 6, y + ph - 1)
        head = relief(box(pw, ph, 1), PEARL, 3, light=4, dark=1, rim=(FRAME, 0))
        for groove in (3, 6):
            px.rect(head, FRAME, 1, 1, groove, pw - 2, groove)
        px.rect(head, AMBER, 2, 8, 0, pw - 9, 0)
        paste(img, head, left, y)
    return img


def lamps() -> np.ndarray:
    """Its lamps, lit."""
    img = clear(*LAMPS)
    for x in (0, 10, 20):
        lamp = relief(box(6, 7), EMERALD, 2, light=3, dark=1)
        px.rect(lamp, EMERALD, 4, 1, 1, 2, 2)
        paste(img, lamp, x, 0)
    return img


def _cylinder(img: np.ndarray, x: int, bottom: int, seed: int) -> None:
    """One of the cylinders, from in front, standing on `bottom`."""
    n = _CYLINDER
    paste(img, relief(box(n, 4, 1, "top"), FRAME, 2, light=4, dark=1, rim=(FRAME, 0)), x, bottom - 4)
    barrel = relief(box(n - 4, 14), PEARL, tiled(n - 4, 14, seed, 3, tw=4, p=0.25), light=4, dark=1, rim=(FRAME, 0))
    paste(barrel, relief(box(n - 6, 6), AMBER, 2, light=3, dark=0), 1, 5)
    px.rect(barrel, FRAME, 0, (n - 4) // 2 - 3, 7, (n - 4) // 2 + 2, 8)
    px.rect(barrel, AMBER, 3, (n - 4) // 2 - 3, 9, (n - 4) // 2 + 2, 9)
    paste(img, barrel, x + 2, bottom - 17)
    paste(img, relief(box(20, 5, 1, "top"), FRAME, 1, light=3, dark=0, rim=(FRAME, 0)), x + 4, bottom - 21)


def _large_panel(img: np.ndarray) -> None:
    x0, y0, x1, y1 = LARGE_PANEL
    paste(img, _plate(x1 - x0 + 1, y1 - y0 + 1, 241), x0, y0)
    # Its slots, in one frame, over the firebox.
    n = MACHINE_SLOT + 6
    w = n + (FUELS - 1) * FUEL_PITCH
    x, y = FUEL_AT
    paste(img, relief(box(w, n, 2), PEARL, tiled(w, n, 251, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), x - 3, y - 3)
    for k in range(FUELS):
        paste(img, slot(MACHINE_SLOT, machine=True), x + k * FUEL_PITCH, y)
    x, y = FIREBOX_AT
    w, h = FIREBOX
    mouth = relief(box(w + 8, h + 8, 2), FRAME, tiled(w + 8, h + 8, 263, 3, tw=4, th=3, p=0.2, up=0.4), light=4, dark=1, rim=(FRAME, 0))
    paste(mouth, well(w + 2, h + 2, FRAME, 0, (FRAME, 0), (FRAME, 4)), 3, 3)
    paste(mouth, firebox(0), 4, 4)
    paste(img, mouth, x - 4, y - 4)


def _large_top(img: np.ndarray) -> None:
    w = SIZE[0]
    top = LID[0] + RISE
    # The chimney, behind all the rest.
    paste(img, relief(box(34, 16), FRAME, tiled(34, 16, 269, 1, tw=6, th=4, p=0.25, up=0.5), light=3, dark=0, rim=(FRAME, 0)), 133, 4)
    for y, tone in ((12, 3), (13, 2), (14, 1)):
        px.rect(img, AMBER, tone, 134, y, 165, y)
    paste(img, relief(box(42, 8, 1), PEARL, tiled(42, 8, 271, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), 129, 0)
    # The spine, with the end of the drum on it, between the cylinders.
    paste(img, relief(box(56, 18, 1, "top"), PEARL, tiled(56, 18, 277, 3, tw=7, th=4, p=0.22), light=4, dark=1, rim=(FRAME, 0)), 122, 22)
    paste(img, relief(box(60, 5, 1), FRAME, 2, light=4, dark=1, rim=(FRAME, 0)), 120, 19)
    cap = relief(box(22, 15, 1, "top"), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
    paste(cap, relief(box(14, 12, 1), AMBER, 2, light=4, dark=1, rim=(AMBER, 0)), 4, 2)
    px.rect(cap, FRAME, 0, 9, 6, 13, 8)
    px.rect(cap, AMBER, 3, 9, 9, 13, 9)
    paste(img, cap, 139, 6)
    glass = well(LAMPS[0] + 6, LAMPS[1] + 4, DEEP_TEAL, 1, (DEEP_TEAL, 0), (DEEP_TEAL, 4))
    for x in (3, 13, 23):
        paste(glass, relief(box(6, 7), DEEP_TEAL, 2, light=3, dark=0), x, 2)
    paste(img, glass, LAMPS_AT[0] - 3, LAMPS_AT[1] - 2)
    # The deck they all stand on.
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 281, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 5)
    for k, (x, _) in enumerate(_CYLINDERS):
        _cylinder(img, x, top - 5, 283 + k)


# --- the front ---------------------------------------------------------------------------------


def front(top, panel, display_at=DISPLAY, rise: int = 0) -> np.ndarray:
    """A machine's whole screen, with nothing lit: `top` and `panel` draw what's only that
    machine's. `rise` is how much taller than the others it is, over its lid."""
    w, h = SIZE
    img = clear(w, h)

    # The foot, and the drawer on it.
    foot = relief(box(w, 14, 2), FRAME, tiled(w, 14, 227, 2, tw=8, p=0.16, up=0.5), light=4, dark=1, rim=(FRAME, 0))
    for x in (6, w - 8):
        px.screw(foot, x, 6, FRAME)
        px.put(foot, FRAME, 4, x + 1, 7)
    paste(img, foot, 0, h - 14)
    x0, y0, x1, y1 = DRAWER
    paste(img, relief(box(x1 - x0 + 1, y1 - y0 + 1, 1), FRAME, tiled(x1 - x0 + 1, y1 - y0 + 1, 229, 2, tw=8, p=0.12), light=4, dark=1, rim=(FRAME, 0)), x0, y0)
    # A line between the hotbar and the rest.
    px.rect(img, DEEP_TEAL, 3, SLOTS_AT[0], HOTBAR_Y - 3, SLOTS_AT[0] + 8 * SLOT_PITCH + SLOT - 1, HOTBAR_Y - 3)
    px.rect(img, FRAME, 0, SLOTS_AT[0], HOTBAR_Y - 2, SLOTS_AT[0] + 8 * SLOT_PITCH + SLOT - 1, HOTBAR_Y - 2)

    # The ledge the drawer comes out under.
    paste(img, relief(box(w - 4, 9, 1), FRAME, tiled(w - 4, 9, 239, 2, tw=8, p=0.15, up=0.7), light=4, dark=0, rim=(FRAME, 0)), 2, WINDOW[3] - 2)

    # The pillars, and the window between them.
    x0, y0, x1, y1 = WINDOW
    for x, seed in ((9, 97), (w - 26, 101)):
        paste(img, pillar(y1 - STRIP + 1, seed), x, STRIP)
    ww, wh = x1 - x0 + 1, y1 - y0 + 1
    paste(img, relief(box(ww, wh), FRAME, 1, light=3, dark=0, rim=(FRAME, 0)), x0, y0)
    paste(img, well(ww - 6, wh - 6, DEEP_TEAL, 2, (DEEP_TEAL, 1), (DEEP_TEAL, 4)), x0 + 3, y0 + 3)
    bx0, by0, bx1, by1 = BOARD
    paste(img, board(bx1 - bx0 + 1, by1 - by0 + 1), bx0, by0)
    px.rect(img, FRAME, 0, bx0, by0, bx1, by0)
    px.rect(img, FRAME, 0, bx0, by0, bx0, by1)

    panel(img)
    x0, y0, x1, y1 = display_at
    dw, dh = x1 - x0 + 1, y1 - y0 + 1
    display = relief(box(dw, dh, 1), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
    paste(display, well(dw - 4, dh - 4, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 3)), 2, 2)
    px.rect(display, DEEP_TEAL, 1, 8, DISPLAY_BAR - y0, dw - 9, DISPLAY_BAR - y0)
    paste(img, display, x0, y0)
    x0, y0, x1, y1 = STATUS
    sw, sh = x1 - x0 + 1, y1 - y0 + 1
    status = relief(box(sw, sh, 1), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
    paste(status, well(sw - 4, sh - 4, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 3)), 2, 2)
    paste(img, status, x0, y0)

    # The graphite strip under the lid.
    paste(img, relief(box(w - 8, STRIP - LID[1] + 2, 1, "bottom"), FRAME, tiled(w - 8, STRIP - LID[1] + 2, 103, 2, tw=8, p=0.15), light=4, dark=1, rim=(FRAME, 0)), 4, LID[1] - 1)

    # The lid: pearl, with the plate for the machine's name in the middle.
    lw, lh = w - 4, LID[1] - LID[0] + 1
    lid = relief(box(lw, lh, 2), PEARL, tiled(lw, lh, 113, 3, tw=7, th=4, p=0.25), light=4, dark=1, rim=(FRAME, 0))
    for x in (30, lw - 31):
        px.rect(lid, PEARL, 0, x, 1, x, lh - 2)
        px.rect(lid, PEARL, 4, x + 1, 2, x + 1, lh - 2)
    paste(img, lid, 2, LID[0])
    for x in (6, 24):
        for y in (LID[0] + 4, LID[1] - 5):
            px.screw(img, x, y, PEARL)
    for x in (40, w - 41 - 33):
        paste(img, well(34, 11, FRAME, 1, (FRAME, 0), (PEARL, 4)), x, LID[0] + 5)
        for y in range(LID[0] + 7, LID[0] + 15, 3):
            px.rect(img, FRAME, 4, x + 2, y, x + 31, y)
            px.rect(img, FRAME, 0, x + 2, y + 1, x + 31, y + 1)
    nx0, _, nx1, _ = PLATE
    ny0 = LID[0] + 3
    paste(img, well(nx1 - nx0 + 1, 15, FRAME, 0, (FRAME, 0), (PEARL, 4), cut=2), nx0, ny0)
    for x in (nx0 + 5, nx1 - 7):
        px.rect(img, EMERALD, 2, x, ny0 + 6, x + 2, ny0 + 8)
        px.put(img, EMERALD, 4, x, ny0 + 6)
        px.put(img, EMERALD, 1, x + 2, ny0 + 8)

    # What's on top of the machine is behind its lid.
    whole = clear(w, h + rise)
    top(whole)
    return paste(whole, img, 0, rise)


def generator_front() -> np.ndarray:
    return front(_generator_top, _generator_panel)


def furnace_front() -> np.ndarray:
    return front(_furnace_top, _furnace_panel)


def large_generator_front() -> np.ndarray:
    return front(_large_top, _large_panel, LARGE_DISPLAY, RISE)


# --- the pulverizer ------------------------------------------------------------------------------

# Its hopper stands on its lid, so its screen is as much taller as the large generator's.
MADE_AT = ((120, 59), (120, 90))
"""Where the slots for what it has made are. What goes in has the furnace's place."""
GRIND_AT = (79, 65)
"""Where the inside of its mill is, and how big."""
GRIND = (32, 48)
GRINDS = 24
"""How many pictures there are of it grinding one thing, from start to end."""
HOPPER_AT = (69, 6)
"""Where its hopper's lit lamps are, and how big that is."""
HOPPER_LAMPS = (162, 26)

# Its rollers: where the middle of each is, and which way it turns.
_ROLLERS = ((7, 24, 1), (25, 24, -1))
_ROLLER = 9.6
"""How far its teeth reach from its middle."""
_ROLLER_TEETH = 8


def _roller(img: np.ndarray, cx: float, cy: float, turn: float) -> None:
    """A toothed roller, seen from its end: steel, lit from its upper left."""
    h, w = img.shape[:2]
    xx, yy = px.grid(w, h)
    dx, dy = xx + 0.5 - cx, yy + 0.5 - cy
    r = np.hypot(dx, dy)
    angle = np.degrees(np.arctan2(dy, dx)) - turn
    pitch = 360 / _ROLLER_TEETH
    from_tooth = np.abs((angle + pitch / 2) % pitch - pitch / 2)
    lit = (-0.6 * dx - 0.8 * dy) / np.maximum(r, 1)
    steel = px.image(PEARL, np.clip(np.round(1.6 + 1.9 * lit), 0, 4))
    hub = px.image(FRAME, np.clip(np.round(2.4 + 1.8 * lit), 1, 4))
    # Each tooth is as wide as it's far out, down to a blunt tip.
    tooth = (r < _ROLLER) & (np.radians(from_tooth) * r < 2.6 - 0.28 * (r - 6))
    # A dark edge keeps the two apart where they meet.
    img[(r < 7.4) | ((r < _ROLLER + 0.9) & (np.radians(from_tooth) * r < 3.4 - 0.28 * (r - 6))), :3] = FRAME(0)
    for where, look in ((tooth, steel), (r < 6.6, steel), (r < 4.4, hub)):
        img[where] = look[where]
    img[(r >= 1.6) & (r < 4.4) & (np.abs((angle + 45) % 90 - 45) < 16), :3] = FRAME(0)
    img[r < 1.6, :3] = PEARL(2)


_LUMP = (
    "..++##....",
    ".++#*###..",
    "+##**####.",
    "+####*##*-",
    "##*####*#-",
    ".#**####--",
    "..####*--.",
    "....---...",
)
_LUMP_TONES = {"#": (PEARL, 1), "+": (PEARL, 2), "-": (PEARL, 0), "*": (AMBER, 2)}


def grind(picture: int) -> np.ndarray:
    """The inside of the mill at one moment of grinding a lump of ore, from 1 to GRINDS; at 0, with
    nothing in it. The lump drops in and is drawn down between the rollers, and its dust heaps up."""
    w, h = GRIND
    img = _bricks(w, h, 307)
    px.rect(img, FRAME, 0, 0, 0, w - 1, 1)
    share = picture / GRINDS
    if picture:
        # The lump: it drops, bounces, and then goes down bit by bit.
        fall = min(1.0, picture / 4)
        y = -8 + 17 * fall**2 - (2 if picture == 5 else 1 if picture == 6 else 0)
        if picture > 7:
            y += 17 * (picture - 7) / (GRINDS - 9) + (picture % 2)
        for j, row in enumerate(_LUMP):
            for i, mark in enumerate(row):
                at = round(y) + j
                if mark != "." and 0 <= at < 25 and picture < GRINDS - 1:
                    px.put(img, *_LUMP_TONES[mark], 11 + i, at)
    for cx, cy, way in _ROLLERS:
        _roller(img, cx, cy, way * 360 * share + (22.5 if way < 0 else 0))
    if picture > 7:
        # Dust falls from between them...
        for k in range(8):
            at = 30 + (k * 5 + picture * 3) % 17
            x = 14 + int(px.hash2(k, picture // 2, 311) * 5) - 1
            px.put(img, *((AMBER, 2) if k % 4 == 0 else (PEARL, k % 2)), x, at)
        # ...and heaps up.
        tall = 1 + 7 * (picture - 7) / (GRINDS - 7)
        for x in range(w):
            top = tall - abs(x - 15.5) * 0.5 + (float(px.hash2(x, 3, 313)) - 0.5)
            for up in range(max(0, round(top))):
                last = up == round(top) - 1
                px.put(img, *((AMBER, 1) if (x * 5 + up * 3) % 11 == 0 else (PEARL, 1 if last else 0)), x, h - 1 - up)
    return img


def _pulverizer_panel(img: np.ndarray) -> None:
    x0, y0, x1, y1 = PANEL
    paste(img, _plate(x1 - x0 + 1, y1 - y0 + 1, 317), x0, y0)
    paste(img, _slot_frame(), IN_AT[0] - 3, IN_AT[1] - 3)
    # The mill.
    w, h = GRIND
    mouth = relief(box(w + 12, h + 12, 3), FRAME, tiled(w + 12, h + 12, 331, 3, tw=4, th=3, p=0.2, up=0.4), light=4, dark=1, rim=(FRAME, 0))
    paste(mouth, well(w + 4, h + 4, FRAME, 0, (FRAME, 0), (FRAME, 4)), 4, 4)
    paste(mouth, grind(0), 6, 6)
    paste(img, mouth, GRIND_AT[0] - 6, GRIND_AT[1] - 6)
    # The two slots for what it makes, in one frame.
    x, y = MADE_AT[0]
    tall = MADE_AT[1][1] - y + SLOT + 6
    paste(img, relief(box(SLOT + 6, tall, 2), PEARL, tiled(SLOT + 6, tall, 337, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), x - 3, y - 3)
    for x, y in MADE_AT:
        paste(img, slot(SLOT, machine=True), x, y)


def _hopper_row(img: np.ndarray, half: int, y: int, h: int, ramp, tone: int, seed: int, light: int, dark: int) -> None:
    """A step of the hopper, `half` as wide either side of its middle."""
    w = 2 * half
    paste(img, relief(box(w, h, 1), ramp, tiled(w, h, seed, tone, tw=7, th=3, p=0.22), light=light, dark=dark, rim=(FRAME, 0)), SIZE[0] // 2 - half, y)


def hopper_lamps(lit: bool) -> np.ndarray:
    """The lamps on the hopper, and the window into it."""
    img = clear(*HOPPER_LAMPS)
    w, h = HOPPER_LAMPS
    for x in (12, w - 19):
        lamp = relief(box(7, 6), EMERALD if lit else DEEP_TEAL, 2, light=3, dark=1 if lit else 0)
        if lit:
            px.rect(lamp, EMERALD, 4, 1, 1, 2, 2)
        paste(img, lamp, x, 2)
    glass = np.zeros((h, w), dtype=bool)
    glass[16:22, w // 2 - 9 : w // 2 + 9] = True
    ink(img, glass, (AMBER, 1 if lit else 0))
    if lit:
        for inset, tone in ((2, 2), (5, 3), (8, 4)):
            px.rect(img, AMBER, tone, w // 2 - 9 + inset, 17, w // 2 + 8 - inset, 20)
    return img


def _pulverizer_top(img: np.ndarray) -> None:
    w = SIZE[0]
    top = LID[0] + RISE
    middle_ = w // 2
    # What turns the rollers, at the hopper's side.
    paste(img, relief(box(34, 24, 1, "top"), FRAME, tiled(34, 24, 347, 2, tw=6, th=4, p=0.25, up=0.5), light=4, dark=1, rim=(FRAME, 0)), 56, top - 27)
    cap = relief(box(16, 16, 1), AMBER, 2, light=4, dark=1, rim=(AMBER, 0))
    px.rect(cap, FRAME, 0, 6, 6, 9, 8)
    px.rect(cap, AMBER, 3, 6, 9, 9, 9)
    paste(img, cap, 60, top - 23)
    # The hopper: its funnel, from the lid up, then the band and the rim.
    paste(img, relief(box(126, 6, 1, "top"), FRAME, tiled(126, 6, 349, 2, tw=8, p=0.2), light=4, dark=1, rim=(FRAME, 0)), middle_ - 63, top - 9)
    for k, half in enumerate((58, 65, 72)):
        _hopper_row(img, half, top - 15 - 6 * k, 7, PEARL, 2, 353 + k, 3, 0)
    _hopper_row(img, 79, top - 37, 11, DEEP_TEAL, 2, 359, 3, 0)
    for s in (-1, 1):
        post = relief(box(9, 11, 1), PEARL, 3, light=4, dark=1, rim=(FRAME, 0))
        paste(img, post, middle_ - 79 if s < 0 else middle_ + 70, top - 37)
    _hopper_row(img, 84, top - 44, 8, PEARL, 3, 367, 4, 1)
    port = relief(box(26, 12, 1), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
    paste(img, port, middle_ - 13, top - 25)
    paste(img, hopper_lamps(False), *HOPPER_AT)
    # The deck it all stands on.
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 373, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 5)


def pulverizer_front() -> np.ndarray:
    return front(_pulverizer_top, _pulverizer_panel, rise=RISE)


# --- Grinder and assembler -----------------------------------------------------------------------


def _piece(img, x, y, w, h, ramp, tone=2, cut=1):
    tones = tiled(w, h, 401 + x + 5 * y, tone, tw=4, th=2, p=.34)
    paste(img, relief(box(w, h, cut), ramp, tones, light=4, dark=1, rim=(FRAME, 0)), x, y)


def _bridge(img):
    for x in (53, 220):
        _piece(img, x, 12, 27, 35, DEEP_TEAL)
        _piece(img, x + 4, 16, 19, 29, PEARL)
        _piece(img, x + 6, 20, 15, 6, FRAME)
    _piece(img, 45, 9, 210, 13, PEARL, cut=3)
    for x in (52, 233):
        _piece(img, x, 8, 15, 15, AMBER)
        px.rect(img, FRAME, 1, x + 5, 13, x + 9, 17)
    for x, y, w, h, ramp in [(105, 5, 90, 19, DEEP_TEAL), (119, 2, 62, 7, FRAME), (130, 0, 40, 5, EMERALD),
                               (124, 12, 52, 14, FRAME), (132, 15, 36, 7, EMERALD), (131, 26, 38, 17, PEARL)]:
        _piece(img, x, y, w, h, ramp)
    for x in (91, 132, 173):
        _piece(img, x, 32, 36, 14, FRAME)
        _piece(img, x + 3, 31, 30, 7, AMBER)


def _arm(img):
    for x, y, w, h, ramp in [
        (187, 28, 46, 18, PEARL), (192, 8, 36, 25, FRAME), (197, 4, 26, 7, DEEP_TEAL),
        (203, 1, 14, 5, EMERALD), (130, 11, 80, 14, PEARL), (88, 5, 60, 14, FRAME),
        (122, 2, 27, 26, DEEP_TEAL), (68, 7, 41, 22, PEARL), (65, 1, 47, 9, FRAME),
        (74, 13, 29, 10, DEEP_TEAL), (79, 15, 19, 6, EMERALD), (76, 29, 25, 6, FRAME),
        (81, 35, 15, 5, AMBER), (86, 40, 5, 6, EMERALD),
    ]:
        _piece(img, x, y, w, h, ramp)
    for x, y in ((128, 8), (201, 13)):
        _piece(img, x, y, 15, 15, AMBER)
        px.rect(img, FRAME, 1, x + 5, y + 5, x + 9, y + 9)


def _pass(grinder: bool, step: int):
    """One job on the front panel. A light climbs the right edge as the head works."""
    img = well(18, 48, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4))
    _piece(img, 2, 36, 12, 5, FRAME)
    px.rect(img, EMERALD, 2, 15, 44 - 2 * step, 15, 44)
    if grinder:
        _piece(img, 5, 5, 6, 11, PEARL)
        for k in range(3):
            x = 8 + round(4 * math.sin(math.tau * (k / 3 + step / 16)))
            _piece(img, x - 3, 15, 6, 10, AMBER)
        for k in range(6):
            px.rect(img, PEARL, k % 4, 3 + k * 2, 33 - (3 * k + step) % 7, 4 + k * 2, 35)
    else:
        x = 4 + round(3 * math.sin(math.tau * step / 16))
        _piece(img, 2, 6, 12, 5, FRAME)
        _piece(img, x, 10, 9, 12, PEARL)
        _piece(img, x + 1, 20, 7, 6, AMBER)
        if step:
            px.rect(img, EMERALD, 3, x + 4, 26, x + 4, 35)
            px.rect(img, EMERALD, 2, 3, 33, 3 + step * 10 // 16, 35)
    return img


def workshop_screens(pages: Path):
    for name, crown, x, slots in (
        ("Grinder", _bridge, 72, ((40, 74), (92, 59), (123, 59), (107, 90))),
        ("Assembler", _arm, 101, ((38, 59), (69, 59), (38, 90), (69, 90), (122, 74))),
    ):
        folder = pages / f"Circuitry_{name}"
        grinder = name == "Grinder"

        def draw(img):
            paste(img, _plate(122, 68, 411), *PANEL[:2])
            for left, top in slots:
                _piece(img, left - 2, top - 2, 34, 34, PEARL)
                paste(img, slot(30, machine=True), left, top)
            paste(img, _pass(grinder, 0), x, 65)

        save(front(crown, draw, rise=RISE), folder / "Front@2x.png")
        for step in range(1, 17):
            save(_pass(grinder, step), folder / f"Pass{step}@2x.png")


def _ladle(img):
    for x, y, w, h, ramp in (
        (98, 2, 104, 12, FRAME), (102, 0, 96, 7, DEEP_TEAL), (121, 1, 58, 4, EMERALD),
        (106, 10, 88, 23, PEARL), (113, 27, 74, 13, DEEP_TEAL), (132, 21, 36, 21, FRAME),
        (141, 24, 18, 18, AMBER), (146, 25, 8, 16, FRAME),
    ):
        _piece(img, x, y, w, h, ramp)
    for x in (67, 194):
        _piece(img, x, 13, 39, 28, FRAME)
        _piece(img, x + 5, 17, 29, 23, PEARL)
        _piece(img, x + 11, 17, 17, 17, AMBER)
        px.rect(img, FRAME, 1, x + 16, 22, x + 22, 28)


def _drum(img):
    for x in (75, 208):
        _piece(img, x, 16, 17, 30, FRAME)
        _piece(img, x - 3, 14, 23, 14, AMBER)
        px.rect(img, FRAME, 0, x + 5, 18, x + 11, 24)
    _piece(img, 70, 9, 160, 9, FRAME, cut=3)
    _piece(img, 81, 6, 138, 8, PEARL)
    _piece(img, 101, 2, 98, 9, DEEP_TEAL)
    _piece(img, 120, 0, 60, 6, EMERALD)
    for i, x in enumerate((98, 126, 154, 182)):
        _piece(img, x, 18, 20, 27, DEEP_TEAL)
        _piece(img, x + 4, 26, 12, 11, EMERALD)
        _piece(img, x - 1, 18, 22, 6, PEARL if i % 2 else AMBER)


def _refine(cast: bool, step: int):
    """The moving section of the screen. A rising strip at the foot also gives a linear reading."""
    img = well(38, 52, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 4))
    if cast:
        n = min(6, step, 16 - step)
        _piece(img, 7, 8 + n, 24, 8, PEARL)
        _piece(img, 10, 5 + n, 18, 5, FRAME)
        _piece(img, 14, 14 + n, 10, 5, AMBER)
        _piece(img, 6, 36, 26, 6, FRAME)
        if 5 <= step <= 12:
            px.rect(img, AMBER, 3, 17, 18 + n, 20, 37)
            px.rect(img, AMBER, 4, 18, 18 + n, 18, 37)
        if step >= 5:
            k = min(9, step - 4)
            px.rect(img, AMBER, 3, 19 - k, 36, 18 + k, 38)
    else:
        _piece(img, 16, 5, 6, 38, FRAME)
        _piece(img, 4, 21, 30, 6, PEARL)
        for i in range(4):
            a = math.tau * (i / 4 + step / 16)
            x, y = round(19 + math.sin(a) * 11), round(22 + math.cos(a) * 11)
            _piece(img, x - 4, y - 5, 8, 11, FRAME)
            px.rect(img, AMBER if i == 0 else EMERALD, 3 if step else 1, x - 2, y - 3, x + 1, y + 3)
        _piece(img, 15, 19, 8, 7, PEARL)
    px.rect(img, FRAME, 1, 3, 45, 34, 48)
    if step:
        px.rect(img, EMERALD, 2, 3, 45, 2 + 2 * step, 48)
        px.rect(img, EMERALD, 4, 3, 45, 2 + 2 * step, 45)
    return img


def refinery_screens(pages: Path):
    for name, crown, slots in (
        ("Foundry", _ladle, ((40, 59), (40, 90), (120, 74))),
        ("Centrifuge", _drum, ((40, 74), (120, 59), (120, 90))),
    ):
        folder = pages / f"Circuitry_{name}"
        cast = name == "Foundry"

        def draw(img):
            paste(img, _plate(122, 68, 477), *PANEL[:2])
            for left, top in slots:
                _piece(img, left - 2, top - 2, 34, 34, PEARL)
                paste(img, slot(30, machine=True), left, top)
            paste(img, _refine(cast, 0), 76, 63)

        save(front(crown, draw, rise=RISE), folder / "Front@2x.png")
        for step in range(1, 17):
            save(_refine(cast, step), folder / f"Pass{step}@2x.png")


def digit_x(place: int, digits: int = DIGITS, first: int = DIGIT_AT[0]) -> int:
    """Where a digit of a display is, from the left, the first being 0."""
    commas = sum((digits - before) % 3 == 0 for before in range(1, place + 1))
    return first + place * DIGIT_PITCH + commas * COMMA


def save_all(pages: Path) -> None:
    """Saves the pictures of every machine's screen, in folders beside their layouts."""
    shared = pages / "Circuitry_Machine"
    save(slot(SLOT), shared / "Slot@2x.png")
    save(slot(MACHINE_SLOT, machine=True), shared / "MachineSlot@2x.png")
    for look in LOOKS:
        save(side_button(look, SIDE, SIDE_WELL), shared / f"Side{look}@2x.png")
    generator = pages / "Circuitry_Fuel_Generator"
    save(generator_front(), generator / "Front@2x.png")
    save(grate(), generator / "Grate@2x.png")
    for size in range(1, FLAME + 1):
        fire = flame(size)
        assert size == 1 or (fire[..., 3] >= flame(size - 1)[..., 3]).all(), f"fire {size} doesn't cover {size - 1}"
        save(fire, generator / f"Flame{size}@2x.png")
    furnace = pages / "Circuitry_Powered_Furnace"
    save(furnace_front(), furnace / "Front@2x.png")
    for part in range(1, COIL + 1):
        save(coil(part), furnace / f"Coil{part}@2x.png")
    pulverizer = pages / "Circuitry_Pulverizer"
    save(slot(SLOT, machine=True), pulverizer / "Slot@2x.png")
    save(pulverizer_front(), pulverizer / "Front@2x.png")
    save(hopper_lamps(True), pulverizer / "Lamps@2x.png")
    for picture in range(1, GRINDS + 1):
        save(grind(picture), pulverizer / f"Grind{picture}@2x.png")
    large = pages / "Circuitry_Large_Generator"
    save(large_generator_front(), large / "Front@2x.png")
    save(lamps(), large / "Lamps@2x.png")
    for picture in range(1, STROKES + 1):
        save(strokes(picture), large / f"Stroke{picture}@2x.png")
    for look in range(1, FIRES + 1):
        save(firebox(look), large / f"Fire{look}@2x.png")
