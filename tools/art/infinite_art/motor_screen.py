"""A creative motor's screen: the motor's front. Brass pillars and cobalt enamel on a steel base, under
a lid with a brass trim and the end of its shaft; and on that a dial, with a cog turning on either
side of it, a counter that shows the motor's speed, and brass buttons that change it.
"""

from __future__ import annotations

import math
import re
from pathlib import Path

import numpy as np

from . import pixel as px
from .pixel import BRASS, COBALT, GRAPHITE, IVORY, RED, STEEL, TEAL
from .screen import CROSS, LOOKS, box, clear, disc, ink, middle, paste, picture, placed, relief, save, shifted, symbol, tiled, well

# Where everything is, in pixels of the picture: the screen's own layout puts the buttons and the
# parts that move at twice these.
SIZE = (244, 244)
LID = (9, 33)
"""The lid's top and bottom."""
TRIM = 39
"""The bottom of the brass trim under it."""
FLOOR = 224
"""The top of the base."""
PILLAR = 16
PLATE = (62, 14, 181, 28)
"""The plate the motor's name is on."""
CLOSE = (15, 15)
CLOSE_AT = (217, 14)

FACE = 65
"""How wide the dial's face is."""
DIAL = (122, 85)
"""The middle of the dial."""
BEZEL = 81
LEVELS = 48
"""How many steps the needle swings through, from rest to the top of the scale."""
SWEEP = 270.0

COG = 63
COGS = ((51, 85), (193, 85))
"""The middle of each cog."""
COG_TEETH = 12
COG_FRAMES = 18
"""Pictures of a cog, over a quarter of a turn."""
COG_ROW = 6

COUNTER = (77, 131, 166, 151)
DRUM = (13, 15)
"""One of the counter's drums, which has a digit on it, and where the first is."""
DRUM_AT = (80, 134)
DRUM_PITCH = 14
DESK = (23, 158, 220, 224)
"""The panel the buttons are on."""
STEP = (28, 19)
STEP_AT = (28, 173)
"""A button for a change of speed, and where the first is."""
STEP_PITCH = 32
REVERSE = (108, 19)
REVERSE_AT = (68, 198)


# --- the dial ----------------------------------------------------------------------------------


def _angle(share: float) -> float:
    """Which way the needle points, this far along the scale."""
    return math.radians(225.0 - SWEEP * share)


def _dial() -> np.ndarray:
    """A brass bezel round an ivory face, with a mark for every few steps of the scale: longer where
    the speed doubles, and red toward the top."""
    img = clear(BEZEL, BEZEL)
    c = (BEZEL - 1) / 2
    xx, yy = px.grid(BEZEL, BEZEL)
    dx, dy = xx - c, yy - c
    r = np.hypot(dx, dy)
    lit = -(dx + dy) / (np.maximum(r, 1) * math.sqrt(2))
    ring = np.select([lit > 0.55, lit > -0.15, lit > -0.7], [4, 3, 2], 1)
    lip = np.select([lit > 0.5, lit > -0.4], [1, 2], 4)
    edge = FACE / 2
    ink(img, disc(BEZEL), (BRASS, 0))
    outer = r <= BEZEL / 2 - 1.2
    img[outer, :3] = BRASS.map(ring)[outer]
    inner = r <= edge + 2.6
    img[inner, :3] = BRASS.map(lip)[inner]
    ink(img, r <= edge + 0.7, (BRASS, 0))
    for k in range(8):
        a = math.radians(22.5 + 45 * k)
        px.bolt(img, round(c + (edge + 4.6) * math.cos(a)) - 1, round(c + (edge + 4.6) * math.sin(a)) - 1, BRASS)

    face = r <= edge - 0.4
    t = np.full(r.shape, 2)
    t = np.where((r > edge - 3) & (lit > 0.2), 0, t)
    t = np.where((r > edge - 5) & (t == 2) & (lit > 0.35), 1, t)
    t = np.where((r > edge - 3) & (lit < -0.45), 3, t)
    t = np.where((np.abs(dx + dy + 17) < 2.5) & (r < edge - 9) & (lit > 0.5), 3, t)
    img[face, :3] = IVORY.map(t)[face]
    for k in range(25):
        a = _angle(k / 24)
        long = k % 4 == 0
        colour = (RED, 2) if k >= 20 else (GRAPHITE, 0)
        for rr in np.arange(edge - (9 if long else 6.5), edge - 3.4, 0.25):
            for side in (-0.75, 0.25) if long else (0.0,):
                x = c + rr * math.cos(a) - side * math.sin(a)
                y = c - rr * math.sin(a) - side * math.cos(a)
                px.put(img, *colour, math.floor(x + 0.5), math.floor(y + 0.5))
    # Screws that hold the face.
    for x in (-9, 9):
        px.rect(img, IVORY, 0, c + x, c + 17, c + x, c + 17)
    return img


def needle(level: int) -> np.ndarray:
    """The dial's needle, at one of its steps: red, its tip long and its tail heavy, on a brass cap.
    It casts a little shadow on the face."""
    a = _angle(level / LEVELS)
    c = (FACE - 1) / 2
    xx, yy = px.grid(FACE, FACE)
    dx, dy = xx - c, c - yy
    u = dx * math.cos(a) + dy * math.sin(a)
    v = np.abs(dy * math.cos(a) - dx * math.sin(a))
    pointer = (u >= 0) & (u <= 26) & (v <= 2.1 - 1.4 * u / 26)
    tail = (u < 0) & (u >= -10) & (v <= np.where(u < -5, 2.6, 1.5))
    mask = pointer | tail
    img = clear(FACE, FACE)
    shade = shifted(mask, 1, 2) & (np.hypot(dx, dy) < FACE / 2 - 3)
    ink(img, shade, (IVORY, 1))
    paste(img, relief(mask, RED, 2, light=3, dark=1), 0, 0)
    cap = relief(disc(11), BRASS, 3, light=4, dark=1, rim=(BRASS, 0))
    px.rect(cap, STEEL, 1, 4, 4, 6, 6)
    px.put(cap, STEEL, 4, 4, 4)
    px.put(cap, STEEL, 0, 6, 6)
    return paste(img, cap, int(c) - 5, int(c) - 5)


def _save_needles(folder: Path) -> None:
    """Saves the needle at each of its steps, with nothing empty round it: so the screen's layout
    has to say where on the face each goes, and this keeps that right."""
    layout = folder.with_suffix(".ui")
    text = layout.read_text(encoding="utf-8")
    for level in range(LEVELS + 1):
        img = needle(level)
        ys, xs = np.nonzero(img[..., 3])
        x0, y0, x1, y1 = xs.min(), ys.min(), xs.max() + 1, ys.max() + 1
        save(img[y0:y1, x0:x1], folder / f"Needle{level}@2x.png")
        place = f"(Left: {2 * x0}, Top: {2 * y0}, Width: {2 * (x1 - x0)}, Height: {2 * (y1 - y0)})"
        text, found = re.subn(rf"(Group #Needle{level} {{\s*Anchor: )\([^)]*\)", rf"\g<1>{place}", text)
        if found != 1:
            raise ValueError(f"{layout.name} has no place for needle {level}")
    layout.write_text(text, encoding="utf-8", newline="\n")


# --- the cogs ----------------------------------------------------------------------------------


def cog(turn: float) -> np.ndarray:
    """A brass cog, turned this many degrees clockwise: square teeth, a dark recess crossed by four
    spokes, and a hub on a square shaft."""
    c = (COG - 1) / 2
    xx, yy = px.grid(COG, COG)
    dx, dy = xx - c, yy - c
    r = np.hypot(dx, dy)
    turned = np.arctan2(dy, dx) - math.radians(turn)
    pitch = 2 * math.pi / COG_TEETH
    off = (turned + pitch / 2) % pitch - pitch / 2
    u, v = r * np.cos(off), np.abs(r * np.sin(off))
    teeth = (u > 20) & (u <= 30) & (v <= 4.7 - (u - 24) * 0.2)
    body = r <= 24.6
    mask = teeth | body
    # The same in each quarter: a quarter of a turn on, it looks as it did.
    tone = 2 + px.tiles(np.floor((turned % (math.pi / 2)) / (math.pi / 16)), np.floor(r / 4), 151, tw=2, th=1, p=0.5, up=0.75)
    img = relief(mask, BRASS, tone, light=4, dark=1, rim=(BRASS, 0))

    # The rim's inner edge, the recess, and the spokes across it.
    quarter = (turned + math.pi / 4) % (math.pi / 2) - math.pi / 4
    su, sv = r * np.cos(quarter), np.abs(r * np.sin(quarter))
    hole = (r <= 17.4) & ~((sv <= 2.6) & (su > 4)) & (r > 9.4)
    ink(img, hole, (GRAPHITE, 0))
    ink(img, hole & shifted(hole, 0, 1) & shifted(hole, 1, 0), (GRAPHITE, 1))
    spoke = (r <= 17.4) & (r > 9.4) & ~hole
    paste(img, relief(spoke, STEEL, 2, light=3, dark=1), 0, 0)
    ink(img, (r > 17.4) & (r <= 18.6) & (dx + dy > 0), (BRASS, 4))
    ink(img, (r > 17.4) & (r <= 18.6) & (dx + dy <= 0), (BRASS, 1))
    hub = r <= 9.4
    paste(img, relief(hub, BRASS, 3, light=4, dark=1, rim=(BRASS, 0)), 0, 0)
    # The square shaft, which turns with it.
    sx = np.abs(r * np.cos(turned))
    sy = np.abs(r * np.sin(turned))
    ink(img, np.maximum(sx, sy) <= 4.4, (BRASS, 0))
    ink(img, np.maximum(sx, sy) <= 3.2, (STEEL, 2))
    ink(img, np.maximum(sx, sy) <= 1.4, (STEEL, 1))
    return img


def cogs(backwards: bool = False) -> np.ndarray:
    """A sheet of a cog's pictures, as it turns clockwise: or the other way."""
    rows = -(-COG_FRAMES // COG_ROW)
    sheet = clear(COG * COG_ROW, COG * rows)
    for k in range(COG_FRAMES):
        step = (-k) % COG_FRAMES if backwards else k
        paste(sheet, cog(90.0 * step / COG_FRAMES), COG * (k % COG_ROW), COG * (k // COG_ROW))
    return sheet


# --- the counter -------------------------------------------------------------------------------

_DIGITS = (
    (".#####.", "##...##", "##...##", "##...##", "##...##", "##...##", "##...##", "##...##", "##...##", "##...##", ".#####."),
    ("...##..", "..###..", ".####..", "...##..", "...##..", "...##..", "...##..", "...##..", "...##..", "...##..", ".######"),
    (".#####.", "##...##", "##...##", ".....##", "....##.", "...##..", "..##...", ".##....", "##.....", "##.....", "#######"),
    (".#####.", "##...##", ".....##", ".....##", "..####.", ".....##", ".....##", ".....##", ".....##", "##...##", ".#####."),
    ("....##.", "...###.", "..####.", ".##.##.", "##..##.", "##..##.", "#######", "....##.", "....##.", "....##.", "....##."),
    ("#######", "##.....", "##.....", "##.....", "######.", ".....##", ".....##", ".....##", ".....##", "##...##", ".#####."),
    ("..####.", ".##....", "##.....", "##.....", "######.", "##...##", "##...##", "##...##", "##...##", "##...##", ".#####."),
    ("#######", "##...##", ".....##", "....##.", "....##.", "...##..", "...##..", "..##...", "..##...", "..##...", "..##..."),
    (".#####.", "##...##", "##...##", "##...##", ".#####.", "##...##", "##...##", "##...##", "##...##", "##...##", ".#####."),
    (".#####.", "##...##", "##...##", "##...##", "##...##", ".######", ".....##", ".....##", ".....##", "....##.", ".####.."),
)


def digit(number: int) -> np.ndarray:
    """A digit, as it's painted on a drum."""
    img = clear(*DRUM)
    on = picture(_DIGITS[number])
    part = ink(clear(on.shape[1], on.shape[0]), on, (GRAPHITE, 1))
    return paste(img, part, middle(DRUM[0], on.shape[1]), middle(DRUM[1], on.shape[0]))


def _drum() -> np.ndarray:
    """A drum with nothing on it: ivory, darker toward its top and bottom, where it turns away."""
    w, h = DRUM
    _, yy = px.grid(w, h)
    t = np.select([yy == 0, yy <= 2, yy == h - 1, yy >= h - 3], [0, 1, 0, 1], 2)
    t = np.where(yy == 4, 3, t)
    return px.image(IVORY, t)


def _counter() -> np.ndarray:
    x0, y0, x1, y1 = COUNTER
    w, h = x1 - x0 + 1, y1 - y0 + 1
    img = relief(box(w, h, 2), BRASS, tiled(w, h, 157, 3, p=0.2, up=0.3), light=4, dark=1, rim=(BRASS, 0))
    for k in range(3):
        x = DRUM_AT[0] + DRUM_PITCH * k - x0
        y = DRUM_AT[1] - y0
        px.rect(img, GRAPHITE, 0, x - 1, y - 1, x + DRUM[0], y + DRUM[1])
        paste(img, _drum(), x, y)
    x = DRUM_AT[0] + DRUM_PITCH * 3 - x0 + 1
    paste(img, well(w - x - 3, DRUM[1] + 2, GRAPHITE, 0, (BRASS, 0), (BRASS, 4)), x, DRUM_AT[1] - y0 - 1)
    return img


# --- the buttons -------------------------------------------------------------------------------


def step_button(look: str = "") -> np.ndarray:
    """A brass button; brighter pointed at, and sunk when pressed."""
    w, h = STEP
    seed = 163
    if look == "Pressed":
        img = relief(box(w, h, 2), BRASS, tiled(w, h, seed, 2, p=0.1, up=0.7), light=0, dark=3, rim=(BRASS, 0))
    else:
        base = 4 if look else 3
        img = relief(box(w, h, 2), BRASS, np.minimum(tiled(w, h, seed, base, p=0.1, up=0.7), 4), light=4, dark=1, rim=(BRASS, 0))
        if look:
            px.rect(img, IVORY, 3, 2, 1, w - 4, 1)
        px.rect(img, BRASS, 2, 2, h - 3, w - 3, h - 3)
    return img


_SWAP = (
    "...##..........",
    "..###..........",
    ".#############.",
    "##############.",
    ".#############.",
    "..###..........",
    "...##.....##...",
    "..........###..",
    ".#############.",
    ".##############",
    ".#############.",
    "..........###..",
    "..........##...",
)


def reverse_button(look: str = "") -> np.ndarray:
    """Red enamel in a brass frame, with arrows both ways."""
    w, h = REVERSE
    img = relief(box(w, h, 2), BRASS, 4 if look == "Hovered" else 3, light=4, dark=1, rim=(BRASS, 0))
    base, light, dark = (1, 0, 2) if look == "Pressed" else (3, 4, 2) if look else (2, 3, 1)
    face = relief(box(w - 6, h - 6, 1), RED, tiled(w - 6, h - 6, 167, base, p=0.18), light=light, dark=dark, rim=(BRASS, 0))
    paste(img, face, 3, 3)
    paste(img, symbol(_SWAP, IVORY, (3, 2, 1)), 9, 3)
    return img


def close_button(look: str = "") -> np.ndarray:
    """The button that closes the screen: brass, with a cross on it; red when pointed at."""
    w, h = CLOSE
    if look == "Pressed":
        img = relief(box(w, h, 2), RED, 1, light=0, dark=2, rim=(BRASS, 0))
    elif look:
        img = relief(box(w, h, 2), RED, 2, light=3, dark=1, rim=(BRASS, 0))
    else:
        img = relief(box(w, h, 2), BRASS, 3, light=4, dark=1, rim=(BRASS, 0))
    cross = symbol(CROSS, IVORY, (3, 2, 1)) if look else symbol(CROSS, BRASS, (0, 0, 0))
    return paste(img, cross, middle(w, 9), middle(h, 9))


# --- the front ---------------------------------------------------------------------------------


def _pillar(h: int, seed: int) -> np.ndarray:
    """A brass pillar, in lengths with a groove between them."""
    w = PILLAR
    img = relief(box(w, h), BRASS, tiled(w, h, seed, 3, tw=5, th=3, p=0.3, up=0.2), light=4, dark=1, rim=(BRASS, 0))
    px.rect(img, BRASS, 2, w - 4, 1, w - 3, h - 2)
    for y in range(22, h - 10, 29):
        px.rect(img, BRASS, 1, 1, y, w - 2, y)
        px.rect(img, BRASS, 0, 1, y + 1, w - 2, y + 1)
        px.rect(img, BRASS, 4, 1, y + 2, w - 4, y + 2)
    return img


def _lamp() -> np.ndarray:
    """A teal lamp in a brass ring."""
    img = relief(disc(9), BRASS, 2, light=4, dark=1, rim=(BRASS, 0))
    glass = relief(disc(5), TEAL, 1, light=2, dark=0)
    px.put(glass, TEAL, 3, 1, 1)
    return paste(img, glass, 2, 2)


def front() -> np.ndarray:
    """The whole screen, without its needle, cogs or digits."""
    w, h = SIZE
    img = clear(w, h)

    # The steel base, in two steps.
    paste(img, relief(box(w - 12, 8), STEEL, tiled(w - 12, 8, 173, 1, tw=8, p=0.2), light=2, dark=0, rim=(GRAPHITE, 0)), 6, FLOOR - 1)
    foot = relief(box(w, h - FLOOR - 4, 2), STEEL, tiled(w, h - FLOOR - 4, 179, 2, tw=9, p=0.28), light=4, dark=0, rim=(GRAPHITE, 0))
    for x in (6, w - 9):
        px.bolt(foot, x, 6, STEEL)
    paste(img, foot, 0, FLOOR + 4)

    # Enamel between brass pillars.
    body = relief(box(w - 40, FLOOR - TRIM + 2), COBALT, tiled(w - 40, FLOOR - TRIM + 2, 181, 2, tw=8, th=4, p=0.1, up=0.3), dark=1, rim=(COBALT, 0))
    px.rect(body, COBALT, 0, 1, 1, w - 42, 3)
    px.rect(body, COBALT, 1, 1, 4, w - 42, 6)
    px.rect(body, COBALT, 1, 1, 1, 3, FLOOR - TRIM)
    paste(img, body, 20, TRIM - 1)
    for x in (27, w - 29):
        for y in (TRIM + 9, DESK[1] - 9):
            px.rivet(img, x, y, BRASS)
            px.put(img, COBALT, 0, x + 2, y + 1)
            px.put(img, COBALT, 0, x + 2, y + 2)
            px.put(img, COBALT, 0, x + 1, y + 2)
    # The panel for the buttons: graphite, with a brass ledge over it.
    dx0, dy0, dx1, dy1 = DESK
    dw, dh = dx1 - dx0 + 1, dy1 - dy0 + 1
    paste(img, well(dw, dh, GRAPHITE, tiled(dw, dh, 227, 1, tw=8, th=4, p=0.12, up=0.8), (GRAPHITE, 0), (GRAPHITE, 4)), dx0, dy0)
    paste(img, relief(box(w - 40, 5), BRASS, 3, light=4, dark=1, rim=(BRASS, 0)), 20, dy0 - 4)
    for x, seed in ((8, 191), (w - 8 - PILLAR, 193)):
        paste(img, _pillar(FLOOR - TRIM + 2, seed), x, TRIM - 1)

    # The cogs' shadows, and the dial's.
    xx, yy = px.grid(w, h)
    for cx, cy in COGS:
        shade = (np.hypot(xx - cx - 1, yy - cy - 3) <= 29) & (img[..., 3] > 0)
        inside = (xx >= 24) & (xx < w - 24)
        img[shade & inside, :3] = COBALT(0)
        img[shade & ~inside, :3] = BRASS(0)
    cx, cy = DIAL
    ink(img, np.hypot(xx - cx - 2, yy - cy - 3) <= BEZEL / 2, (COBALT, 0))
    paste(img, _dial(), cx - BEZEL // 2, cy - BEZEL // 2)
    paste(img, _counter(), COUNTER[0], COUNTER[1])

    # The end of the shaft and its collar, on the lid.
    paste(img, relief(box(26, 8, 1, "top"), STEEL, 2, light=4, dark=1, rim=(GRAPHITE, 0)), middle(w, 26), 0)
    for x in (4, 10, 16):
        px.rect(img, STEEL, 1, middle(w, 26) + x + 1, 2, middle(w, 26) + x + 1, 5)
    paste(img, relief(box(64, 8, 2, "top"), BRASS, tiled(64, 8, 197, 3, p=0.2, up=0.3), light=4, dark=1, rim=(BRASS, 0)), middle(w, 64), 3)

    # The lid: enamel, with a brass trim.
    lw, lh = w - 8, LID[1] - LID[0] + 1
    lid = relief(box(lw, lh, 3, "top"), COBALT, tiled(lw, lh, 199, 2, tw=8, th=4, p=0.14, up=0.5), light=4, dark=0, rim=(COBALT, 0))
    px.rect(lid, COBALT, 3, 4, 2, lw - 5, 2)
    px.rect(lid, COBALT, 1, 1, lh - 4, lw - 2, lh - 2)
    paste(img, lid, 4, LID[0])
    trim = relief(box(w - 4, TRIM - LID[1] + 1), BRASS, tiled(w - 4, TRIM - LID[1] + 1, 211, 3, tw=7, p=0.25, up=0.2), light=4, dark=1, rim=(BRASS, 0))
    paste(img, trim, 2, LID[1])
    for x in range(10, w - 10, 28):
        px.rivet(img, x, LID[1] + 2, BRASS)
    nx0, ny0, nx1, ny1 = PLATE
    pw, ph = nx1 - nx0 + 1, ny1 - ny0 + 1
    ink(img, placed(box(pw, ph, 2), w, h, nx0 + 1, ny0 + 1), (COBALT, 0))
    paste(img, relief(box(pw, ph, 2), BRASS, tiled(pw, ph, 223, 3, tw=7, p=0.22, up=0.25), light=4, dark=1, rim=(BRASS, 0)), nx0, ny0)
    for x in (nx0 + 4, nx1 - 6):
        px.screw(img, x, ny0 + 6, BRASS)
        px.put(img, BRASS, 4, x + 1, ny0 + 7)
    for x in (44, w - 44 - 9):
        paste(img, _lamp(), x, LID[0] + 8)
    for x in (12, 32):
        for y in (LID[0] + 5, LID[1] - 8):
            px.rivet(img, x, y, BRASS)
    return img


def save_all(folder: Path) -> None:
    save(front(), folder / "Front@2x.png")
    save(cogs(), folder / "Cog@2x.png", sprite_sheet=True)
    save(cogs(backwards=True), folder / "Cog_Back@2x.png", sprite_sheet=True)
    _save_needles(folder)
    for number in range(10):
        save(digit(number), folder / f"Digit{number}@2x.png")
    for look in LOOKS:
        save(step_button(look), folder / f"Step{look}@2x.png")
        save(reverse_button(look), folder / f"Reverse{look}@2x.png")
        save(close_button(look), folder / f"Close{look}@2x.png")
