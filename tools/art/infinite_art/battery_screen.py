"""A battery's screen: the battery's front, opened up. Pearl pillars stand on a graphite base, under a
lid with an amber cap at each end and a glowing core between them; and in the window, on a circuit
board of deep teal, are its cells, a display of what it holds, and a button for each of its sides.
"""

from __future__ import annotations

from pathlib import Path

import numpy as np

from . import pixel as px
from .pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from .screen import CROSS, LOOKS, box, clear, ink, middle, paste, picture, placed, relief, save, shrunk, symbol, tiled, well

# Where everything is, in pixels of the picture: the screen's own layout puts the buttons and the
# parts that light up at twice these.
SIZE = (300, 252)
LID = (14, 34)
"""The lid's top and bottom."""
STRIP = 41
"""The bottom of the graphite strip under it."""
WINDOW = (25, 41, 274, 233)
"""The window's outer edges."""
BOARD = (30, 46, 269, 228)
"""The circuit board in it."""
GAUGE = (34, 50, 73, 224)
DISPLAY = (81, 50, 265, 88)
SIDE = (44, 42)
"""A button for one of the battery's sides."""
SIDE_AT = (81, 93)
"""Where the first would be, top left, and how far apart they are."""
SIDE_PITCH = (47, 45)
SIDE_WELL = (3, 11, 40, 39)
"""The well in a button, which shows what that side does."""

CELLS = 8
CELL = (22, 15)
CELL_AT = (43, 60)
"""Where the top cell is, and how far apart they stand."""
CELL_PITCH = 20

DIGIT = (11, 19)
DIGITS = 6
DIGIT_AT = (87, 56)
"""Where the display's first digit is, how far apart they are, and where the comma is."""
DIGIT_PITCH = 14
COMMA = 4

CLOSE = (15, 15)
CLOSE_AT = (275, 17)
PLATE = (90, 17, 209, 31)
"""The plate the battery's name is on."""


def digit_x(place: int) -> int:
    """Where a digit of the display is, from the left, the first being 0."""
    return DIGIT_AT[0] + place * DIGIT_PITCH + (COMMA if place >= 3 else 0)


# --- the display's digits ----------------------------------------------------------------------

# The seven parts of a digit, as letters.
_SEGMENTS = (
    "..aaaaaaa..",
    ".aaaaaaaaa.",
    "f.aaaaaaa.b",
    "ff.......bb",
    "fff.....bbb",
    "fff.....bbb",
    "fff.....bbb",
    "ff.......bb",
    "f.ggggggg.b",
    ".ggggggggg.",
    "e.ggggggg.c",
    "ee.......cc",
    "eee.....ccc",
    "eee.....ccc",
    "eee.....ccc",
    "ee.......cc",
    "e.ddddddd.c",
    ".ddddddddd.",
    "..ddddddd..",
)
SEGMENTS = "abcdefg"


def segment(letter: str) -> np.ndarray:
    """One part of a digit, lit: emerald, with a pale core."""
    on = picture(_SEGMENTS, letter)
    img = ink(clear(*DIGIT), on, (EMERALD, 2))
    return ink(img, shrunk(on), (EMERALD, 3))


_COMMA = ("##", "##", ".#", "#.")


def comma() -> np.ndarray:
    return ink(clear(2, 4), picture(_COMMA), (EMERALD, 2))


def _display() -> np.ndarray:
    """Dark glass in a graphite frame, with the parts of its digits that aren't lit just to be seen."""
    x0, y0, x1, y1 = DISPLAY
    w, h = x1 - x0 + 1, y1 - y0 + 1
    img = relief(box(w, h, 1), FRAME, 2, light=4, dark=1, rim=(FRAME, 0))
    paste(img, well(w - 4, h - 4, DEEP_TEAL, 0, (FRAME, 0), (FRAME, 3)), 2, 2)
    for place in range(DIGITS):
        x, y = digit_x(place) - x0, DIGIT_AT[1] - y0
        for letter in SEGMENTS:
            on = picture(_SEGMENTS, letter)
            part = ink(clear(*DIGIT), on, (DEEP_TEAL, 1))
            paste(img, part, x, y)
    paste(img, ink(clear(2, 4), picture(_COMMA), (DEEP_TEAL, 1)), digit_x(3) - COMMA - 1 - x0, DIGIT_AT[1] + DIGIT[1] - 3 - y0)
    # A bar between what it holds and what goes in and out.
    bar = digit_x(DIGITS) - x0 + 1
    px.rect(img, DEEP_TEAL, 1, bar, 5, bar, h - 6)
    return img


# --- the cells ---------------------------------------------------------------------------------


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


def _gauge() -> np.ndarray:
    """The slots the cells stand in: a graphite frame round a deep teal panel."""
    gx, gy, x1, y1 = GAUGE
    w, h = x1 - gx + 1, y1 - gy + 1
    img = relief(box(w, h, 1), FRAME, tiled(w, h, 71, 2, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0))
    x0, y0 = CELL_AT[0] - gx, CELL_AT[1] - gy
    cw, ch = CELL
    top, bottom = y0 - 4, y0 + (CELLS - 1) * CELL_PITCH + ch + 3
    panel = well(cw + 10, bottom - top + 1, DEEP_TEAL, tiled(cw + 10, bottom - top + 1, 73, 2, tw=4, p=0.25, up=0.3), (DEEP_TEAL, 1), (DEEP_TEAL, 4))
    ink(img, placed(box(cw + 12, bottom - top + 3), w, h, x0 - 6, top - 1), (FRAME, 0))
    paste(img, panel, x0 - 5, top)
    for k in range(CELLS):
        y = y0 + k * CELL_PITCH
        # A slot: dark glass, with a streak of light down it and its lower lip lit.
        px.rect(img, DEEP_TEAL, 0, x0 - 1, y - 1, x0 + cw, y + ch)
        px.border(img, FRAME, x0 - 1, y - 1, x0 + cw, y + ch, top=0, left=0)
        px.rect(img, DEEP_TEAL, 3, x0 - 1, y + ch, x0 + cw, y + ch)
        px.rect(img, DEEP_TEAL, 2, x0 + cw, y - 1, x0 + cw, y + ch - 1)
        for i in range(ch - 4):
            px.rect(img, DEEP_TEAL, 1, x0 + 5 - i // 3, y + 2 + i, x0 + 6 - i // 3, y + 2 + i)
    for x in (2, w - 4):
        for y in (2, h - 4):
            px.screw(img, x, y, FRAME)
            px.put(img, FRAME, 4, x + 1, y + 1)
    return img


# --- the buttons -------------------------------------------------------------------------------


def side_button(look: str = "") -> np.ndarray:
    """One of the battery's sides: a pearl plate with a dark well let into it. Pointed at, its rim
    lights up; pressed, it sinks."""
    w, h = SIDE
    if look == "Pressed":
        img = relief(box(w, h, 2), PEARL, tiled(w, h, 61, 2, p=0.2), light=0, dark=3, rim=(FRAME, 0))
    else:
        img = relief(box(w, h, 2), PEARL, tiled(w, h, 61, 3, p=0.2), light=4, dark=1, rim=(FRAME, 0))
    x0, y0, x1, y1 = SIDE_WELL
    ww, wh = x1 - x0 + 1, y1 - y0 + 1
    paste(img, well(ww, wh, FRAME, np.where(tiled(ww, wh, 67, 0, p=0.18) < 0, 1, 0), (FRAME, 0), (PEARL, 4) if look != "Pressed" else (PEARL, 1)), x0, y0)
    px.border(img, FRAME, x0 + 1, y0 + 1, x1 - 1, y1 - 1, top=0, left=0, bottom=2, right=2)
    for x in (3, w - 5):
        px.screw(img, x, 4, PEARL)
    if look == "Hovered":
        edge = box(w, h, 2)
        for tone in (2, 1):
            within = shrunk(edge)
            ink(img, edge & ~within, (EMERALD, tone))
            edge = within
    return img


# What a side does, as seen from outside the block.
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


def close_button(look: str = "") -> np.ndarray:
    """The button that closes the screen: a graphite plate with a cross on it, amber when pointed at."""
    w, h = CLOSE
    base, light, dark = (1, 0, 3) if look == "Pressed" else (2, 4, 1)
    img = relief(box(w, h, 2), FRAME, base, light=light, dark=dark, rim=(FRAME, 0))
    ramp, tones = (AMBER, (3, 2, 1)) if look else (PEARL, (4, 3, 1))
    cross = symbol(CROSS, ramp, tones)
    return paste(img, cross, middle(w, 9), middle(h, 9))


# --- the front ---------------------------------------------------------------------------------


def _cap() -> np.ndarray:
    """One of the amber caps on the battery's corners."""
    img = relief(box(17, 17), AMBER, 2, light=4, dark=1, rim=(AMBER, 0))
    px.rect(img, AMBER, 3, 2, 2, 13, 2)
    px.rect(img, AMBER, 3, 2, 2, 2, 13)
    paste(img, well(9, 9, FRAME, 0, (AMBER, 0), (AMBER, 3)), 4, 4)
    px.rect(img, FRAME, 2, 7, 7, 10, 10)
    return img


def _pillar(h: int, seed: int) -> np.ndarray:
    """A pearl pillar, in blocks with seams between them."""
    w = 17
    img = relief(box(w, h), PEARL, tiled(w, h, seed, 3, tw=5, th=3, p=0.25), light=4, dark=1, rim=(FRAME, 0))
    px.rect(img, PEARL, 2, w - 4, 1, w - 3, h - 2)
    px.rect(img, PEARL, 1, w - 2, 1, w - 2, h - 2)
    for y in range(24, h - 12, 38):
        px.rect(img, FRAME, 2, 1, y, w - 2, y)
        px.rect(img, PEARL, 0, 1, y - 1, w - 2, y - 1)
        px.rect(img, PEARL, 4, 1, y + 1, w - 3, y + 1)
        for x in (3, w - 6):
            px.screw(img, x, y + 5, PEARL)
    return img


def _board(w: int, h: int) -> np.ndarray:
    """The circuit board: deep teal, with rows of holes."""
    xx, yy = px.grid(w, h)
    return px.image(DEEP_TEAL, np.where((xx % 7 == 4) & (yy % 7 == 4), 1, 0))


def _trace(img: np.ndarray, *points: tuple[int, int], tone: int = 2) -> None:
    """A line on the circuit board, by these points: level, upright or at a slant of 45 degrees."""
    for (ax, ay), (bx, by) in zip(points, points[1:]):
        n = max(abs(bx - ax), abs(by - ay))
        for i in range(n + 1):
            px.put(img, DEEP_TEAL, tone, ax + (bx - ax) * i // max(1, n), ay + (by - ay) * i // max(1, n))


def front() -> np.ndarray:
    """The whole screen, with nothing lit."""
    w, h = SIZE
    img = clear(w, h)

    # The base, in two steps, with a violet lamp let into it.
    paste(img, relief(box(w - 16, 9), FRAME, tiled(w - 16, 9, 83, 1, p=0.15, up=0.7), light=3, dark=0, rim=(FRAME, 0)), 8, h - 23)
    foot = relief(box(w, 17, 2), FRAME, tiled(w, 17, 89, 2, tw=8, p=0.16, up=0.5), light=4, dark=1, rim=(FRAME, 0))
    for x in (6, w - 8):
        px.screw(foot, x, 7, FRAME)
        px.put(foot, FRAME, 4, x + 1, 8)
    paste(img, foot, 0, h - 17)
    lamp = well(64, 7, VIOLET, 1, (FRAME, 0), (FRAME, 4))
    px.rect(lamp, VIOLET, 2, 1, 1, 46, 2)
    px.rect(lamp, VIOLET, 0, 50, 1, 62, 5)
    px.rect(lamp, VIOLET, 0, 1, 5, 62, 5)
    px.rect(lamp, VIOLET, 3, 3, 2, 12, 2)
    paste(img, lamp, middle(w, 64), h - 12)

    # The pillars, and the window between them.
    x0, y0, x1, y1 = WINDOW
    for x, seed in ((9, 97), (w - 26, 101)):
        paste(img, _pillar(y1 - STRIP + 1, seed), x, STRIP)
    ww, wh = x1 - x0 + 1, y1 - y0 + 1
    paste(img, relief(box(ww, wh), FRAME, 1, light=3, dark=0, rim=(FRAME, 0)), x0, y0)
    paste(img, well(ww - 6, wh - 6, DEEP_TEAL, 2, (DEEP_TEAL, 1), (DEEP_TEAL, 4)), x0 + 3, y0 + 3)
    bx0, by0, bx1, by1 = BOARD
    bw, bh = bx1 - bx0 + 1, by1 - by0 + 1
    paste(img, _board(bw, bh), bx0, by0)
    px.rect(img, FRAME, 0, bx0, by0, bx1, by0)
    px.rect(img, FRAME, 0, bx0, by0, bx0, by1)

    # Lines on it, from the cells to the buttons for the top, the left and the bottom.
    x = GAUGE[2]
    sx, sy = SIDE_AT
    across, down = SIDE_PITCH
    for i in range(4):
        turn = sx + 8 + 4 * i
        start, end = sy + SIDE[1] - 16 + 4 * i, sy + 10 + 4 * i
        _trace(img, (x, start), (turn, start), (turn + start - end, end), (sx + across, end))
        _trace(img, (x, sy + down + 14 + 4 * i), (sx, sy + down + 14 + 4 * i))
        start, end = sy + 2 * down + 16 - 4 * i, sy + 2 * down + SIDE[1] - 10 - 4 * i
        _trace(img, (x, start), (turn, start), (turn + end - start, end), (sx + across, end))
    paste(img, _gauge(), GAUGE[0], GAUGE[1])
    paste(img, _display(), DISPLAY[0], DISPLAY[1])

    # The graphite strip under the lid.
    paste(img, relief(box(w - 8, STRIP - LID[1] + 2, 1, "bottom"), FRAME, tiled(w - 8, STRIP - LID[1] + 2, 103, 2, tw=8, p=0.15), light=4, dark=1, rim=(FRAME, 0)), 4, LID[1] - 1)

    # The crown on the lid, with its core.
    paste(img, relief(box(w - 92, 9, 2, "top"), FRAME, tiled(w - 92, 9, 107, 1, tw=8, p=0.12, up=0.8), light=3, dark=0, rim=(FRAME, 0)), 46, 7)
    paste(img, relief(box(w - 132, 11, 2, "top"), FRAME, tiled(w - 132, 11, 109, 2, tw=8, p=0.14, up=0.6), light=4, dark=1, rim=(FRAME, 0)), 66, 2)
    core = well(52, 7, EMERALD, 2, (FRAME, 0), (FRAME, 4))
    px.rect(core, EMERALD, 1, 1, 1, 6, 5)
    px.rect(core, EMERALD, 1, 45, 1, 50, 5)
    px.rect(core, EMERALD, 1, 1, 5, 50, 5)
    px.rect(core, EMERALD, 3, 12, 2, 39, 4)
    px.rect(core, EMERALD, 4, 19, 3, 32, 3)
    paste(img, core, middle(w, 52), 4)

    # The lid: pearl, with the plate for the battery's name in the middle.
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
    nx0, ny0, nx1, ny1 = PLATE
    paste(img, well(nx1 - nx0 + 1, ny1 - ny0 + 1, FRAME, 0, (FRAME, 0), (PEARL, 4), cut=2), nx0, ny0)
    for x in (nx0 + 5, nx1 - 7):
        px.rect(img, EMERALD, 2, x, ny0 + 6, x + 2, ny0 + 8)
        px.put(img, EMERALD, 4, x, ny0 + 6)
        px.put(img, EMERALD, 1, x + 2, ny0 + 8)

    for x in (6, w - 23):
        paste(img, _cap(), x, 0)
    return img


def save_all(folder: Path) -> None:
    save(front(), folder / "Front@2x.png")
    save(cell(), folder / "Cell@2x.png")
    for letter in SEGMENTS:
        save(segment(letter), folder / f"Segment{letter.upper()}@2x.png")
    save(comma(), folder / "Comma@2x.png")
    for look in LOOKS:
        save(side_button(look), folder / f"Side{look}@2x.png")
        save(close_button(look), folder / f"Close{look}@2x.png")
    save(symbol(_IMPORT, TEAL, (3, 2, 1)), folder / "Import@2x.png")
    save(symbol(_EXPORT, AMBER, (4, 2, 1)), folder / "Export@2x.png")
    save(symbol(_OFF, PEARL, (2, 0, 0)), folder / "Off@2x.png")
