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


def _generator_drum(w: int, h: int, step: int) -> np.ndarray:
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
    if step:
        # Recessed longitudinal ribs roll under the bands. Project each rivet onto the cylinder.
        for i in range(3):
            angle = math.tau * ((step - 1) / TOP_FRAMES + i / 3)
            if math.cos(angle) <= 0:
                continue
            y = round((h - 1) * (.5 + .42 * math.sin(angle)))
            for row, tone in ((y - 1, 4), (y, 0)):
                img[row, ~band[row], :3] = FRAME(tone)
            for x in (w // 6, w // 2, w * 5 // 6):
                px.rect(img, AMBER, 0, x - 3, y - 1, x + 3, y + 1)
                px.rect(img, AMBER, 4, x - 2, y - 1, x + 2, y)
    img[0, :, :3] = np.where(band[0, :, None], AMBER(0), FRAME(0))
    img[-1, :, :3] = FRAME(0)
    return img


def _generator_top(img: np.ndarray, step: int) -> None:
    w = SIZE[0]
    top = LID[0]
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 173, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 6)
    # The drum, between its brackets.
    paste(img, _generator_drum(98, 13, step), 46, 1)
    for x, ramp in ((36, FRAME), (143, AMBER)):
        bracket = relief(box(12, 17, 1, "top"), ramp, 2, light=4, dark=1, rim=(ramp, 0))
        paste(bracket, well(6, 6, FRAME, 1, (FRAME, 0) if ramp is FRAME else (AMBER, 0), (ramp, 3)), 3, 5)
        paste(img, bracket, x, 0)
    # The chimney.
    paste(img, relief(box(54, 6, 1, "top"), PEARL, tiled(54, 6, 179, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), 196, top - 10)
    paste(img, relief(box(38, 10), FRAME, tiled(38, 10, 181, 2, p=0.2), light=3, dark=0, rim=(FRAME, 0)), 204, 4)
    for y, tone in ((6, 3), (7, 2), (8, 1)):
        px.rect(img, AMBER, tone, 205, y, 240, y)
    if step:
        for i in range(6):
            x = 205 + 6 * i
            height = 1 + round(1 + math.sin(math.tau * (step / 8 - i / 5)))
            px.rect(img, AMBER, 4, x, 9 - height, x + 5, 8)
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


def _furnace_top(img: np.ndarray, step: int) -> None:
    w = SIZE[0]
    top = LID[0]
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 211, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 5)
    paste(img, relief(box(208, 7, 2, "top"), PEARL, tiled(208, 7, 223, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0)), 46, top - 9)
    # The fins, with the heat showing between them.
    glow = well(180, 5, AMBER, 1, (FRAME, 0), (FRAME, 3))
    px.rect(glow, AMBER, 3, 1, 2, 178, 2)
    paste(img, glow, 60, top - 13)
    for k in range(10):
        x = 60 + round(k * (180 - 11) / 9)
        fin = relief(box(11, 15, 1, "top"), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
        if step:
            # A wave of heat travels out from the middle. Sparks rise through the open vents.
            heat = (step - 1 - abs(2 * k - 9)) % TOP_FRAMES
            level = round(2 + 2 * math.cos(math.tau * heat / TOP_FRAMES))
            px.rect(fin, FRAME, 0, 3, 3, 7, 11)
            px.rect(fin, AMBER, level, 4, 8 - level, 6, 10)
            px.rect(fin, AMBER, level + 1, 4, 8 - level, 4, 10)
            if k < 9:
                px.rect(img, AMBER, level, x + 11, 7, x + 18, 10)
                px.rect(img, AMBER, 4, x + 11, 9, x + 18, 9)
                up = (step + k * 5) % 8
                paste(img, px.fill(2, 2, AMBER, 4 - up // 3), x + 14, 7 - up)
        paste(img, fin, x, 0)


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
    if top is not None:
        top(whole)
    return paste(whole, img, 0, rise)


TOP_FRAMES = 16


def _moving_front(folder: Path, top, panel, rise: int = 0) -> None:
    """Only the strip above the nameplate changes. Leave it clear even behind the parked pose."""
    save(front(None, panel, rise=rise), folder / "Front@2x.png")
    for step in range(TOP_FRAMES + 1):
        strip = clear(SIZE[0], LID[0] + rise)
        top(strip, step)
        assert not strip[:, :22, 3].any() and not strip[:, -22:, 3].any(), folder
        name = f"Top{step}" if step else "TopIdle"
        save(strip[:, 22:-22], folder / f"{name}@2x.png")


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
    """The two lamps either side of the hatch."""
    img = clear(*HOPPER_LAMPS)
    w, _ = HOPPER_LAMPS
    for x in (12, w - 19):
        lamp = relief(box(7, 6), EMERALD if lit else DEEP_TEAL, 2, light=3, dark=1 if lit else 0)
        if lit:
            px.rect(lamp, EMERALD, 4, 1, 1, 2, 2)
        paste(img, lamp, x, 2)
    return img


def _pulverizer_top(img: np.ndarray, step: int) -> None:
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
    # Through the inspection hatch, a pair of counter-rotating drums draws ore into the mill.
    paste(img, _plate(84, 30, 371), middle_ - 42, 9)
    hatch = well(72, 26, FRAME, 0, (FRAME, 0), (FRAME, 4))
    # The chevrons light in sequence as material travels inward.
    tones = tuple(3 if step and (step // 2 - i) % 4 == 0 else 1 for i in range(2))
    _chevrons(hatch, 4, 10, 2, tones)
    _chevrons(hatch[:, ::-1], 4, 10, 2, tones)
    if step:
        y = (step % 8) * 2 - 6
        for row, line in enumerate(_LUMP):
            for col, mark in enumerate(line):
                if mark != "." and 1 <= y + row <= 13:
                    px.put(hatch, *_LUMP_TONES[mark], 31 + col, y + row)
        for i in range(7):
            px.put(hatch, AMBER if i % 3 == 0 else PEARL, 2, 33 + i, 16 + (2 * step + 3 * i) % 8)
    for cx, direction in ((27, 1), (45, -1)):
        turn = direction * step * 180 / TOP_FRAMES + (22.5 if direction < 0 else 0)
        _roller(hatch, cx, 13, turn)
        angle = math.radians(turn)
        for sign in (-1, 1):
            x = cx + round(sign * 5 * math.cos(angle))
            y = 13 + round(sign * 5 * math.sin(angle))
            px.rect(hatch, AMBER, 3, x - 1, y - 1, x, y)
    paste(img, hatch, middle_ - 36, 11)
    paste(img, hopper_lamps(False), *HOPPER_AT)
    # The deck it all stands on.
    paste(img, relief(box(w - 44, 8, 2, "top"), FRAME, tiled(w - 44, 8, 373, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 22, top - 5)


# --- Grinder and assembler -----------------------------------------------------------------------


def _piece(img, x, y, w, h, ramp, tone=2, cut=1, seed=None):
    # Carry the same flecks along with a moving part.
    tones = tiled(w, h, 401 + x + 5 * y if seed is None else seed, tone, tw=4, th=2, p=.34)
    paste(img, relief(box(w, h, cut), ramp, tones, light=4, dark=1, rim=(FRAME, 0)), x, y)


def _sparks(img, x, y, step):
    """Two short arcs on each side of a contact point."""
    for i, reach in enumerate((-14, 10, -9, 15)):
        t = ((step + 3 * i) % 5 + 1) / 6
        paste(img, px.fill(2, 2, AMBER, 4 - int(3 * t)), x + round(reach * t), y - round((6 + i) * 4 * t * (1 - t)))


def _bridge(img, step):
    """The mill turns three shoes under the fixed bridge, in front of and behind the spindle."""
    for x in (53, 220):
        _piece(img, x, 12, 27, 35, DEEP_TEAL)
        _piece(img, x + 4, 16, 19, 29, PEARL)
        _piece(img, x + 6, 20, 15, 6, FRAME)
    _piece(img, 45, 9, 210, 13, PEARL, cut=3)
    for x in (52, 233):
        _piece(img, x, 8, 15, 15, AMBER)
        px.rect(img, FRAME, 1, x + 5, 13, x + 9, 17)
    for x, y, w, h, ramp in [(105, 5, 90, 16, DEEP_TEAL), (119, 2, 62, 7, FRAME), (130, 0, 40, 5, EMERALD),
                              (124, 10, 52, 11, FRAME), (132, 12, 36, 6, EMERALD if step else DEEP_TEAL)]:
        _piece(img, x, y, w, h, ramp)
    _piece(img, 82, 40, 136, 5, FRAME)
    _piece(img, 89, 39, 122, 4, PEARL)
    height = 25 + (round(2 * math.sin(math.tau * step / 8)) if step else -3)
    _piece(img, 138, 21, 24, height - 15, PEARL, seed=405)
    _piece(img, 91, height - 2, 118, 7, FRAME, seed=406)
    shoes = []
    for i in range(3):
        a = math.tau * (i / 3 + step / TOP_FRAMES)
        shoes.append((math.cos(a), 150 + round(44 * math.sin(a))))
    for depth, cx in sorted(shoes):
        y = min(28, height + round(3 * depth))
        _piece(img, cx - 17, y, 34, 10, FRAME, seed=407)
        _piece(img, cx - 15, y + 1, 30, 6, AMBER, 2 if depth >= 0 else 1, seed=408)
        _piece(img, cx - 10, y + 7, 20, 4, PEARL, seed=409)
        if step and y >= 27:
            _sparks(img, cx, 39, step)


def _arm(img, step):
    """The carriage extends from the shoulder. The wrist lowers only at the welds."""
    _piece(img, 188, 28, 46, 18, PEARL)
    _piece(img, 193, 8, 36, 25, FRAME)
    _piece(img, 198, 4, 26, 7, DEEP_TEAL)
    _piece(img, 204, 1, 14, 5, EMERALD if step else DEEP_TEAL)
    _piece(img, 71, 38, 88, 7, FRAME)
    _piece(img, 77, 36, 76, 5, DEEP_TEAL)
    for x in (86, 109, 132):
        _piece(img, x, 35, 12, 5, AMBER)
    x = (92, 92, 92, 92, 92, 100, 115, 115, 115, 125, 138, 138, 138, 132, 115, 99, 92)[step]
    drop = (0, 1, 4, 6, 4, 1, 3, 6, 4, 1, 3, 6, 4, 1, 0, 0, 0)[step]
    # A sleeve conceals the end of the sliding inner beam.
    _piece(img, x, 8, 83, 11, FRAME, seed=411)
    px.rect(img, PEARL, 1, x + 15, 12, x + 80, 14)
    _piece(img, 157, 6, 56, 16, PEARL)
    _piece(img, 151, 3, 19, 22, DEEP_TEAL)
    for at in (161, 211):
        _piece(img, at - 7, 7, 15, 15, AMBER)
        px.rect(img, FRAME, 1, at - 2, 12, at + 2, 16)
    _piece(img, x - 8, 14, 17, 10 + drop, FRAME, seed=412)
    _piece(img, x - 6, 21 + drop, 13, 6, AMBER, seed=413)
    _piece(img, x - 18, 4, 37, 16, PEARL, seed=414)
    _piece(img, x - 20, 1, 41, 7, FRAME, seed=415)
    _piece(img, x - 12, 9, 25, 9, DEEP_TEAL, seed=416)
    _piece(img, x - 8, 10, 17, 6, EMERALD if step else FRAME, seed=417)
    if drop >= 4:
        paste(img, px.fill(5, 10 - drop, EMERALD, 2), x - 2, 26 + drop)
        paste(img, px.fill(1, 10 - drop, EMERALD, 4), x, 26 + drop)
        _sparks(img, x, 36, step)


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

        _moving_front(folder, crown, draw, RISE)
        for step in range(1, 17):
            save(_pass(grinder, step), folder / f"Pass{step}@2x.png")


def _ladle(img, step):
    """Tip the crucible on its bearing, pour from the lip, then slide the mould out."""
    _piece(img, 66, 37, 168, 8, FRAME)
    _piece(img, 72, 16, 17, 26, PEARL)
    _piece(img, 77, 14, 45, 11, FRAME)
    _piece(img, 95, 37, 30, 7, DEEP_TEAL)
    _piece(img, 210, 20, 19, 21, PEARL)
    _piece(img, 213, 17, 13, 9, DEEP_TEAL)
    _piece(img, 216, 18, 7, 5, EMERALD if step else FRAME)
    # The lip is at (33, -5) relative to the bearing. Transform the metalwork and
    # the outlet about the same point so the stream never detaches as the pot tips.
    tilt = math.radians((0, 0, 3, 10, 18, 24, 24, 24, 24, 24, 24, 22, 17, 9, 3, 0, 0)[step])
    c, s = math.cos(tilt), math.sin(tilt)
    pot = clear(60, 24)
    _piece(pot, 8, 10, 36, 14, DEEP_TEAL, cut=3)
    _piece(pot, 3, 6, 45, 13, PEARL, cut=2)
    _piece(pot, 0, 1, 52, 9, FRAME, cut=2)
    _piece(pot, 42, 4, 18, 6, FRAME)
    px.rect(pot, AMBER, 3 if step else 0, 5, 3, 46, 6)
    if step:
        px.rect(pot, AMBER, 4, 6, 4, 45, 4)
        px.rect(pot, AMBER, 2, 45, 5, 45 + round(14 * tilt / math.radians(24)), 7)
    xx, yy = px.grid(84, 44)
    u = np.rint((xx - 40) * c + (yy - 19) * s).astype(int) + 26
    v = np.rint((yy - 19) * c - (xx - 40) * s).astype(int) + 11
    inside = (u >= 0) & (u < 60) & (v >= 0) & (v < 24)
    turned = clear(84, 44)
    turned[inside] = pot[v[inside], u[inside]]
    paste(img, turned, 80, 0)
    _piece(img, 110, 15, 21, 29, FRAME)
    _piece(img, 113, 12, 15, 15, AMBER)
    _piece(img, 117, 16, 7, 7, FRAME)
    # The mould stays underneath the stream until the last drop has landed.
    tray = 152 + (0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5, 18, 33, 20, 0)[step]
    _piece(img, tray - 21, 34, 43, 9, PEARL, seed=422)
    _piece(img, tray - 18, 33, 37, 7, FRAME, seed=423)
    if 5 <= step <= 14:
        span = min(14, 2 + (step - 5) * 2)
        px.rect(img, AMBER, 1, tray - span, 34, tray + span, 37)
        px.rect(img, AMBER, 4 if step <= 11 else 2, tray - span, 34, tray + span, 35)
    if 5 <= step <= 11:
        x = 120 + round(33 * c + 5 * s)
        y = 19 + round(33 * s - 5 * c)
        paste(img, px.fill(5, 35 - y, AMBER, 2), x - 2, y)
        paste(img, px.fill(2, 35 - y, AMBER, 4), x - 1, y)
        _sparks(img, x, 35, step)


def _centrifuge_top(img, step):
    """Four samples hang from the rotating rack. The shaft hides the back row."""
    for x in (75, 208):
        _piece(img, x, 16, 17, 30, FRAME)
        _piece(img, x - 3, 14, 23, 14, AMBER)
        px.rect(img, FRAME, 0, x + 5, 18, x + 11, 24)
    _piece(img, 96, 38, 108, 6, FRAME)
    positions = []
    for i in range(4):
        a = math.tau * (i / 4 + (step + 1) / TOP_FRAMES)
        positions.append((math.cos(a), 150 + round(43 * math.sin(a)), i))
    for rear in (True, False):
        if not rear:
            _piece(img, 138, 8, 24, 33, FRAME)
            _piece(img, 144, 10, 12, 26, PEARL)
            _piece(img, 132, 33, 36, 10, DEEP_TEAL)
        for depth, x, i in sorted(positions):
            if (depth < 0) != rear:
                continue
            y = 15 + round(5 * depth)
            _piece(img, x - 4, 10, 9, y - 6, FRAME, seed=430)
            _piece(img, x - 10, y, 21, 23, FRAME if rear else DEEP_TEAL, cut=3, seed=431)
            _piece(img, x - 7, y + 5, 15, 15, FRAME, seed=432)
            colour = AMBER if i == 0 else EMERALD
            level = round(2 + depth) if step else 0
            px.rect(img, colour, level, x - 5, y + 10, x + 5, y + 17)
            px.rect(img, colour, level + 1, x - 5, y + 9, x + 5, y + 10)
            px.rect(img, PEARL, 3 if not rear else 1, x - 4, y + 7, x - 3, y + 14)
            _piece(img, x - 11, y, 23, 6, AMBER if i == 0 else PEARL, 1 if rear else 3, seed=433)
    _piece(img, 70, 7, 160, 9, FRAME, cut=3)
    _piece(img, 81, 4, 138, 8, PEARL)
    _piece(img, 101, 2, 98, 8, DEEP_TEAL)
    _piece(img, 120, 0, 60, 6, EMERALD if step else FRAME)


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
        ("Centrifuge", _centrifuge_top, ((40, 74), (120, 59), (120, 90))),
    ):
        folder = pages / f"Circuitry_{name}"
        cast = name == "Foundry"

        def draw(img):
            paste(img, _plate(122, 68, 477), *PANEL[:2])
            for left, top in slots:
                _piece(img, left - 2, top - 2, 34, 34, PEARL)
                paste(img, slot(30, machine=True), left, top)
            paste(img, _refine(cast, 0), 76, 63)

        _moving_front(folder, crown, draw, RISE)
        for step in range(1, 17):
            save(_refine(cast, step), folder / f"Pass{step}@2x.png")


def digit_x(place: int, digits: int = DIGITS, first: int = DIGIT_AT[0]) -> int:
    """Where a digit of a display is, from the left, the first being 0."""
    commas = sum((digits - before) % 3 == 0 for before in range(1, place + 1))
    return first + place * DIGIT_PITCH + commas * COMMA


def _grade_lamp(on: bool) -> np.ndarray:
    ramp = EMERALD if on else FRAME
    lamp = ink(clear(8, 2), box(8, 2), (ramp, 1))
    px.rect(lamp, ramp, 3 if on else 2, 0, 0, 7, 0)
    if on:
        px.put(lamp, EMERALD, 4, 0, 0)
    return lamp


def nameplate_gauges(shared: Path) -> None:
    """Recessed inserts for the two vent bays beside the title. Each lamp marks a full grade."""
    grade = well(78, 16, FRAME, 0, (FRAME, 0), (PEARL, 4), cut=2)
    px.rect(grade, DEEP_TEAL, 0, 1, 2, 76, 9)
    for i in range(7):
        paste(grade, _grade_lamp(False), 5 + 10 * i, 11)
    save(grade, shared / "Grade@2x.png")
    save(_grade_lamp(True), shared / "GradeLamp@2x.png")

    detail = well(51, 16, FRAME, 0, (FRAME, 0), (PEARL, 4), cut=2)
    px.rect(detail, FRAME, 1, 1, 2, 49, 7)
    for x in (2, 47):
        for y in (4, 7, 10):
            px.rect(detail, AMBER, 2, x, y, x + 1, y + 1)
            px.put(detail, AMBER, 4, x, y)
    save(detail, shared / "GradeDetail@2x.png")


def save_all(pages: Path) -> None:
    """Saves the pictures of every machine's screen, in folders beside their layouts."""
    shared = pages / "Circuitry_Machine"
    nameplate_gauges(shared)
    save(slot(SLOT), shared / "Slot@2x.png")
    save(slot(MACHINE_SLOT, machine=True), shared / "MachineSlot@2x.png")
    for look in LOOKS:
        save(side_button(look, SIDE, SIDE_WELL), shared / f"Side{look}@2x.png")
    generator = pages / "Circuitry_Fuel_Generator"
    _moving_front(generator, _generator_top, _generator_panel)
    save(grate(), generator / "Grate@2x.png")
    for size in range(1, FLAME + 1):
        fire = flame(size)
        assert size == 1 or (fire[..., 3] >= flame(size - 1)[..., 3]).all(), f"fire {size} doesn't cover {size - 1}"
        save(fire, generator / f"Flame{size}@2x.png")
    furnace = pages / "Circuitry_Powered_Furnace"
    _moving_front(furnace, _furnace_top, _furnace_panel)
    for part in range(1, COIL + 1):
        save(coil(part), furnace / f"Coil{part}@2x.png")
    pulverizer = pages / "Circuitry_Pulverizer"
    save(slot(SLOT, machine=True), pulverizer / "Slot@2x.png")
    _moving_front(pulverizer, _pulverizer_top, _pulverizer_panel, RISE)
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
