"""Generates every model, texture, animation, icon and hitbox of the Infinite mods.

    python tools/art/build.py

The output is committed, so building the mods doesn't need Python. Art is made here, in code, so it
stays consistent across the family and anyone can restyle it in one place.

Everything is hard-edged pixel art at the game's own density, 32 texels to a block side: every
texel is a colour of its mod's ramps (infinite_art/pixel.py), and every part is built from chunky
stepped boxes (infinite_art/shapes.py). Sizes are in model units, a texel each. The build checks
the rules as it goes: no colour off the ramps, no flat patch wider than 8x8 texels, no stretched
texels, and no more nodes than the game takes.
"""

from __future__ import annotations

import copy
import json
import math
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))

from infinite_art import anim, battery_screen, control_screen, filter_screen, glyph, machine_screen, motor_screen, outline  # noqa: E402
from infinite_art import pixel as px  # noqa: E402
from infinite_art import shapes as sh  # noqa: E402
from infinite_art.model import SIDES, Box, Model, Node, hitbox_json, qmatrix, qmul, quat, save_png, write_json  # noqa: E402
from infinite_art.particles import write_drive_particles, write_fan_particles, write_liquid_splashes  # noqa: E402
from infinite_art.pixel import AMBER, BRASS, COBALT, COPPER, DEEP_TEAL, EMERALD, FRAME, GRAPHITE, IVORY, PEARL, RED, STEEL, TEAL, VIOLET  # noqa: E402
from infinite_art.render import render_icon  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
API = ROOT / "api/src/main/resources"
KINETIC = ROOT / "mods/kinetic/src/main/resources"
CIRCUITRY = ROOT / "mods/circuitry/src/main/resources"
SIGNALS = ROOT / "mods/signals/src/main/resources"

CORNERS = ((-1, -1), (1, -1), (-1, 1), (1, 1))

# A gauge's dial has DIAL_TICKS ticks over a 270-degree sweep, on the log scale of
# KineticAnimation.gaugeLevel: two for each doubling from 8 RPM, 256 at the top. Its needle moves in
# GAUGE_LEVELS steps (KineticAnimation.GAUGE_LEVELS), four to a tick, a step a tick of the server,
# so it swings rather than jumps; and each step is a stretch of GAUGE_TURNS turns of the rotor in the
# gauge's animation (KineticAnimation.GAUGE_TURNS).
DIAL_TICKS = 12
GAUGE_LEVELS = 48
GAUGE_TURNS = 4
GAUGE_SWEEP = 270.0
GAUGE_ANIMATION = "Blocks/Infinite/Gauge/Spin.blockyanim"


# --- painters: plumbing ----------------------------------------------------------------------

_made = [0]


def _seed() -> int:
    _made[0] += 1
    return 1000 + 37 * _made[0]


def painter(fn):
    """A face painter made from fn(face, w, h, seed, ...). Faces of one size share its picture."""

    def make(*args, **kwargs):
        seed = _seed()

        def paint(face, w, h):
            return fn(face, w, h, seed, *args, **kwargs)

        return paint

    return make


def spatial(fn):
    """A painter that also gets where each texel sits in the model: fn(face, w, h, where, seed, ...).
    The boxes of one part share its pattern, so a ring stays a ring across them."""

    def make(*args, **kwargs):
        seed = _seed()

        def paint(face, w, h, where):
            return fn(face, w, h, where, seed, *args, **kwargs)

        paint.spatial = True
        return paint

    return make


class Frame:
    """A part's own axes in the model: its centre, and how it is turned (local Y is its axis)."""

    def __init__(self, centre=(0.0, 0.0, 0.0), rot=None):
        self.centre = np.array(centre, dtype=float)
        self.m = qmatrix(rot) if rot is not None else np.eye(3)

    def local(self, where):
        p = (where - self.centre) @ self.m
        return p[..., 0], p[..., 1], p[..., 2]


MODEL = Frame()
ROTOR = Frame((0, 16, 0))


def _depth(mask: np.ndarray, border: bool = False) -> np.ndarray:
    """How many 4-connected steps each cell lies inside the mask: 0 on its outline, 99 outside."""
    p = np.pad(mask, 1, constant_values=border)
    d = np.full(p.shape, 99)
    cur, k = p.copy(), 0
    while cur.any() and k < 40:
        nxt = cur.copy()
        nxt[1:, :] &= cur[:-1, :]
        nxt[:-1, :] &= cur[1:, :]
        nxt[:, 1:] &= cur[:, :-1]
        nxt[:, :-1] &= cur[:, 1:]
        d[cur & ~nxt] = k
        cur, k = nxt, k + 1
    return d[1:-1, 1:-1]


class Outline:
    """Where each texel of a flat face lies in its part's outline: `edge`, steps in from the outer
    edge; `rim`, steps out from `hole` (where something stands on the face, or a hole in it)."""

    def __init__(self, mask: np.ndarray, frame: Frame = MODEL, hole: np.ndarray | None = None):
        self.w, self.d = mask.shape
        self.frame = frame
        self.edge = _depth(mask | hole if hole is not None else mask)
        self.rim = _depth(~hole, border=True) if hole is not None else np.full(mask.shape, 99)

    def at(self, where):
        a, h, b = self.frame.local(where)
        i = np.clip(np.floor(a + self.w / 2 + 1e-6).astype(int), 0, self.w - 1)
        j = np.clip(np.floor(b + self.d / 2 + 1e-6).astype(int), 0, self.d - 1)
        return self.edge[i, j], self.rim[i, j], a, h, b


def wall_u(face: str, a, b):
    """Where a texel lies along a wall, rising to the right as you face it."""
    return {"front": a, "back": -a, "right": -b, "left": b}.get(face, a)


def _row(h, y1):
    """Rows of a wall counted down from its top, which is at height y1."""
    return (int(round(y1)) - 1) - np.floor(h + 1e-6).astype(int)


def stamp(img, a, b, a0: int, b0: int, pattern: dict) -> None:
    """Paints pattern[(da, db)] at the texels lying in cell (a0 + da, b0 + db) of the face's plane."""
    fa, fb = np.floor(a + 1e-6).astype(int), np.floor(b + 1e-6).astype(int)
    for (da, db), colour in pattern.items():
        img[(fa == a0 + da) & (fb == b0 + db), :3] = colour


def rivet_pattern(ramp=BRASS) -> dict:
    return {(0, 0): ramp(ramp.top), (1, 0): ramp(ramp.key), (0, 1): ramp(ramp.key - 1), (1, 1): ramp(1)}


def bolt_pattern(ramp=STEEL) -> dict:
    tones = ((2, 3, 1), (3, 4, 1), (1, 1, 0))
    return {(i, j): ramp(t) for j, row in enumerate(tones) for i, t in enumerate(row)}


def screw_pattern(ramp=PEARL) -> dict:
    return {(0, 0): ramp(0), (1, 0): ramp(0), (0, 1): ramp(1), (1, 1): ramp(0)}


def glint_row(t, u, row, seed, row_index: int, tone: int, every: int = 6):
    """Bright 1-2 texel dashes along one row of a wall: light catching its upper edge."""
    cell = np.floor_divide(np.floor(u + 1e-6).astype(int), 2)
    hit = px.hash2(cell, row_index, seed) < 2.0 / every
    return np.where((row == row_index) & hit, tone, t)


def ring_glints(t, a, b, mask, seed, tone, share=0.3):
    """Bright dashes spread evenly round a turning part's edge: no side of it is lit more."""
    ang = np.degrees(np.arctan2(-b, a)) % 360
    cell = np.floor(ang / 15).astype(int)
    hit = px.hash2(cell, 5, seed) < share
    return np.where(mask & hit, tone, t)


def shaft_socket(a, b):
    """Where the shaft's stepped section lies, about a part's axis: where a shaft keys in."""
    aa, bb = np.abs(a), np.abs(b)
    return (aa < 4) & (bb < 4) & ~((aa > 3) & (bb > 3))


# --- painters: Kinetic -----------------------------------------------------------------------


@spatial
def enamel_wall(face, w, h, where, seed, ramp, frame, y0, y1, corner=None, shaded_top=True, decorate=None, streak=True):
    """A casing wall in glossy enamel: tiles a tone apart, a seam under whatever stands on it, a lit
    upper edge with glints, a highlight streak down wide walls, a dark foot; brass trim on the
    stepped corners (those beyond `corner`, x and z from the axis)."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    k = ramp.key
    t = k + px.tiles(u, hh, seed, tw=4, th=2, p=0.35, up=0.35)
    lit = 1 if shaded_top else 0
    if shaded_top:
        t = np.where(row == 0, 0, t)
    t = np.where(row == lit, k + 1, t)
    t = glint_row(t, u, row, seed, lit, ramp.top)
    t = np.where(row == lit + 1, np.minimum(t, k), t)
    t = np.where(row == n - 1, 0, t)
    t = np.where(row == n - 2, np.minimum(t, k - 1), t)
    ur = np.floor(u - u.min() + 1e-6).astype(int)
    if streak and w >= 10 and n >= 8:
        # The glossy streak: two texels wide, brightest near the top, ending well above the foot.
        s0 = max(2, w // 5)
        on = (ur >= s0) & (ur <= s0 + 1) & (row > lit + 1) & (row < n * 0.6)
        t = np.where(on, k + 1, t)
        t = np.where(on & (ur == s0) & (row < n * 0.35), ramp.top, t)
    img = px.image(ramp, t)
    if corner is not None:
        trim = (np.abs(a) > corner[0] - 1e-6) & (np.abs(b) > corner[1] - 1e-6)
        if trim.any():
            bt = np.where(np.floor(hh + 1e-6).astype(int) % 4 == 0, 2, 3)
            bt = np.where(row <= lit, 4, np.where(row >= n - 1, 0, bt))
            bt = np.where(shaded_top & (row == 0), 1, bt)
            img[trim, :3] = BRASS.map(bt)[trim]
    if decorate is not None:
        decorate(img, face, w, h)
    return img


@spatial
def enamel_top(face, w, h, where, seed, ramp, outline, rivets=(), shade=None):
    """The top of an enamel part: lit along its outer edge with glints, a dark lip where something
    stands on it, brass rivets. `shade` (a mask function of a and b) darkens where something
    overhangs it."""
    e, rim, a, _, b = outline.at(where)
    k = ramp.key
    t = k + px.tiles(a, b, seed, tw=4, th=3, p=0.35, up=0.35)
    t = np.where(e == 0, k + 1, np.where(e == 1, np.minimum(t, k), t))
    edge_glint = (e == 0) & (px.hash2(np.floor(a).astype(int) // 2, np.floor(b).astype(int) // 2, seed) < 0.3)
    t = np.where(edge_glint, ramp.top, t)
    t = np.where(rim == 0, 0, np.where(rim == 1, np.minimum(t, k - 1), t))
    if shade is not None:
        t = np.where(shade(a, b), np.minimum(t, k - 1), t)
    img = px.image(ramp, t)
    for ra, rb in rivets:
        stamp(img, a, b, ra, rb, rivet_pattern())
    return img


@spatial
def plinth_top(face, w, h, where, seed, outline, bolts=()):
    """A dark steel plinth seen from above: brushed tiles, a lit edge, hex bolts."""
    e, _, a, _, b = outline.at(where)
    t = 1 + px.tiles(a, b, seed, tw=3, th=2, p=0.4, up=0.3)
    t = np.where(e == 0, 2, np.where(e == 1, 1, t))
    t = np.where((e == 0) & (a + b < 0.5), 3, t)
    img = px.image(STEEL, t)
    for ba, bb in bolts:
        stamp(img, a, b, ba, bb, bolt_pattern())
    return img


@spatial
def steel_wall(face, w, h, where, seed, frame, y0, y1, dark=True):
    """A steel band's side: a lit upper lip, brushed tiles, a dark foot."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    base = 1 if dark else 2
    t = base + px.tiles(u, hh, seed, tw=3, th=2, p=0.4, up=0.4)
    t = np.where(row == 0, base + 2, np.where(row == n - 1, 0, t))
    return px.image(STEEL, t)


@spatial
def brass_wall(face, w, h, where, seed, frame, y0, y1, tone=2):
    """The side of a brass part: a lit upper edge, columns a tone apart (polished, not flat), a dark
    foot. `tone` sets how bright it is: 2 for walls that face the light, 1 for walls in the gaps."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    t = tone + px.tiles(u, np.zeros_like(u), seed, tw=2, th=4, p=0.5, up=0.5)
    if n >= 2:
        t = np.where(row == n - 1, 0, t)
    if n >= 4:
        t = np.where(row == n - 2, np.minimum(t, tone), t)
    t = np.where(row == 0, min(4, tone + 2), t)
    return px.image(BRASS, np.clip(t, 0, 4))


@spatial
def brass_face(face, w, h, where, seed, outline, lit=False, rivets=(), lip=1, bolts=()):
    """The flat face of a brass part: a bright outer edge, polished tiles, a dark lip round whatever
    stands on it. Turning parts get glints spread all round their edge; still (`lit`) ones are lit
    on their upper left and shadowed on their lower right. `rivets` (2 texels across) and `bolts`
    (3) are steel, each at the face cell of its top left."""
    e, rim, a, _, b = outline.at(where)
    t = 3 + px.tiles(a, b, seed, tw=2, th=2, p=0.45, up=0.35)
    t = np.where(e == 0, 3, t)
    if lit:
        t = np.where((e == 0) & (a + b < 0.5), 4, t)
        t = np.where((e == 0) & (a + b > 0.5), 2, t)
    else:
        t = ring_glints(t, a, b, e == 0, seed, 4, share=0.55)
    t = np.where(rim == 0, lip, np.where(rim == 1, np.minimum(t, 2), t))
    img = px.image(BRASS, t)
    for ra, rb in rivets:
        stamp(img, a, b, ra, rb, rivet_pattern(STEEL))
    for ba, bb in bolts:
        stamp(img, a, b, ba, bb, bolt_pattern())
    return img


@spatial
def socket_face(face, w, h, where, seed, outline):
    """A coupling's face: polished brass round the end of the steel shaft it holds."""
    e, _, a, _, b = outline.at(where)
    t = 3 + px.tiles(a, b, seed, tw=2, th=2, p=0.4, up=0.35)
    t = ring_glints(t, a, b, e == 0, seed, 4, share=0.55)
    end = shaft_socket(a, b)
    lip = shaft_socket(a * 0.8, b * 0.8) & ~end
    t = np.where(lip, 1, t)
    img = px.image(BRASS, t)
    aa, bb = np.abs(a), np.abs(b)
    st = np.where((aa > 3) | (bb > 3), 1, np.where((aa > 2) | (bb > 2), 3, 2))
    st = np.where((aa < 1) & (bb < 1), 0, st)
    img[end, :3] = STEEL.map(st)[end]
    return img


@painter
def tooth(face, w, h, seed, kind):
    """A gear tooth's face: a lit top, a mid end, dark flanks, darkest underneath."""
    if kind == "top":
        t = np.full((h, w), 3)
        t[0, :], t[:, 0] = 4, 4
        t[-1, :], t[:, -1] = 2, 2
    elif kind == "end":
        t = np.full((h, w), 2)
        t[0, :] = 4
        t[-1, :] = 0
        if h >= 4:
            t[1, :] = 3
    elif kind == "bar_top":
        # Two teeth end to end, the second turned half round: each lit along the same side as it turns.
        t = np.full((h, w), 3)
        half = w // 2
        t[0, half:], t[-1, half:] = 4, 2
        t[0, :half], t[-1, :half] = 2, 4
        t[:, 0], t[:, -1] = 2, 2
    elif kind == "flank":
        t = np.full((h, w), 1)
        t[0, :] = 2
        t[-1, :] = 0
    else:
        t = np.full((h, w), 0)
    return px.image(BRASS, t)


def tooth_paint() -> dict:
    flank = tooth(kind="flank")
    return {"top": tooth(kind="top"), "right": tooth(kind="end"), "front": flank, "back": flank, "bottom": tooth(kind="bottom")}


def tooth_bar_paint() -> dict:
    """Two opposite teeth in one bar: a tooth's faces at both ends."""
    end, flank = tooth(kind="end"), tooth(kind="flank")
    return {"top": tooth(kind="bar_top"), "bottom": tooth(kind="bottom"), "left": end, "right": end, "front": flank, "back": flank}


@spatial
def recess_face(face, w, h, where, seed, outline):
    """A dark recess seen from above: graphite, darkest in the shadow of the rim round it."""
    e, _, a, _, b = outline.at(where)
    t = 1 + px.tiles(a, b, seed, tw=2, th=2, p=0.3, up=0.5)
    t = np.where(e <= 0, 0, t)
    return px.image(GRAPHITE, t)


@spatial
def graphite_wall(face, w, h, where, seed, frame, y0, y1):
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    t = 1 + px.tiles(u, hh, seed, tw=2, th=2, p=0.4)
    t = np.where(row == 0, 2, np.where(row == n - 1, 0, t))
    return px.image(GRAPHITE, t)


@painter
def spoke_paint(face, w, h, seed, ramp=STEEL):
    """A chunky spoke: its top lit with a bright edge, its sides darker, a dark foot."""
    if face in ("top", "bottom"):
        t = np.full((h, w), 2)
        t[0, :], t[:, 0] = 3, 3
        t[-1, :], t[:, -1] = 1, 1
    else:
        t = np.full((h, w), 1)
        t[0, :] = 3
        t[-1, :] = 0
    return px.image(ramp, t)


@spatial
def shaft_wall(face, w, h, where, seed, frame, half=4, shadows=()):
    """One side of the stepped steel shaft: brushed in streaks along its length, dark steps at its
    corners, and down one face the highlight streak that shows it turning. `shadows` are (row,
    tone): lines where parts meet it."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    col = np.floor(u + 1e-6).astype(int)
    y = np.floor(hh + 1e-6).astype(int)
    seg = np.floor_divide(y + (px.hash2(col, 7, seed) * 14).astype(int), 14)
    v = px.hash2(col, seg, seed)
    t = np.where(v < 0.3, 0, np.where(v < 0.85, 1, 2))
    on_x = a > half - 0.01
    t = np.where(on_x & (np.abs(b) < 1), 4, np.where(on_x & (np.abs(b) < 2), 3, t))
    t = np.where(on_x & (np.abs(b) >= 2), np.maximum(t, 2), t)
    chamfer = (np.abs(a) > half - 1.01) & (np.abs(b) > half - 1.01)
    t = np.where(chamfer, 0, t)
    for row, tone in shadows:
        t = np.where(y == row, np.minimum(t, tone), t)
    return px.image(STEEL, t)


@spatial
def bar_end(face, w, h, where, seed, frame):
    """The end of the shaft: steel, its rim bright, the dark socket of its key in the middle."""
    a, _, b = frame.local(where)
    t = np.full(a.shape, 1)
    t = np.where((np.abs(a) > 3) | (np.abs(b) > 3), 2, t)
    t = np.where((np.abs(a) < 2) & (np.abs(b) < 2), 0, t)
    t = np.where((np.abs(a) < 1) & (np.abs(b) < 1), 1, t)
    return px.image(STEEL, t)


@spatial
def coil_wall(face, w, h, where, seed, frame, y0, y1, slots=4):
    """Copper windings: turns of wire alternating light and dark, a glint here and there, the dark
    slots of the armature (which show it turning), and a steel band at each end."""
    a, hh, b = frame.local(where)
    ang = np.degrees(np.arctan2(-b, a)) % 360
    y = np.floor(hh + 1e-6).astype(int)
    t = np.where(y % 2 == 0, 3, 2)
    cell = np.floor(ang / 7.5).astype(int)
    t = np.where((t == 3) & (px.hash2(cell, y, seed) < 0.3), 4, t)
    t = np.where((t == 2) & (px.hash2(cell, y, seed + 1) < 0.25), 1, t)
    pitch = 360 / slots
    off = np.abs(((ang - pitch / 2) % pitch) - pitch / 2)
    t = np.where(off < 5, 0, np.where(off < 9, 1, t))
    img = px.image(COPPER, t)
    img[y == int(round(y1)) - 1, :3] = STEEL(2)
    img[y == int(round(y0)), :3] = STEEL(1)
    return img


@spatial
def dial_face(face, w, h, where, seed, frame, radius, levels=DIAL_TICKS, danger=10):
    """A pressure gauge's ivory face: a tick for every reading (longer every other one, red at the
    top of the scale), shadowed under the bezel on its upper left and lit on its lower right, a
    gleam on its glass. No numbers."""
    a, _, b = frame.local(where)
    x, y = a, -b
    r = np.hypot(x, y)
    t = np.full(r.shape, 2)
    t = np.where((r >= radius - 1) & (y - x > 1), 1, t)
    t = np.where((r >= radius - 1) & (y - x < -3), 3, t)
    gleam = (r > radius - 4.5) & (r < radius - 2.5) & (y - x > radius * 0.75)
    t = np.where(gleam, 3, t)
    img = px.image(IVORY, t)
    for k in range(levels + 1):
        ang = math.radians(225.0 - GAUGE_SWEEP * k / levels)
        ink = RED(2) if k >= danger else GRAPHITE(0)
        reach = (radius - 1.5, radius - 2.5) if k % 2 == 0 else (radius - 1.5,)
        for rr in reach:
            stamp(img, x, y, int(math.floor(rr * math.cos(ang))), int(math.floor(rr * math.sin(ang))), {(0, 0): ink})
    return img


@painter
def needle_paint(face, w, h, seed, part="pointer"):
    """The gauge's needle: red enamel, its tip brightest; a brass cap over its pivot."""
    if part == "cap":
        t = np.full((h, w), 3)
        t[0, :], t[:, 0] = 4, 4
        t[-1, :], t[:, -1] = 1, 1
        return px.image(BRASS, t)
    t = np.full((h, w), 3 if face == "front" else 1)
    if face == "front" and h >= 4:
        t[0, :] = 4
        t[-2:, :] = 2
    return px.image(RED, t)


@painter
def lamp_glass(face, w, h, seed, ramp=TEAL):
    """An indicator lamp's glass: a bright core, a darker rim."""
    t = np.full((h, w), ramp.key)
    if face in ("front", "back", "top"):
        t[:, :] = ramp.key + 1
        t[0, 0] = ramp.top
        t[-1, :], t[:, -1] = ramp.key - 1, ramp.key - 1
    return px.image(ramp, t)


@painter
def plain(face, w, h, seed, ramp, tone=None, light=1, dark=1):
    """A small part in one material: raised, lit along its top and left, shadowed below and right."""
    k = ramp.key if tone is None else tone
    t = k + px.tiles(*px.grid(w, h), seed, tw=2, th=2, p=0.3)
    if h >= 2:
        t[0, :] = k + light
        t[-1, :] = k - dark
    if w >= 3:
        t[:, 0] = np.maximum(t[:, 0], k)
    return px.image(ramp, np.clip(t, 0, ramp.top))


@painter
def foot_paint(face, w, h, seed):
    """A brass foot: a lit cap with a bolt through it, dark at its base."""
    if face == "bottom":
        return px.image(BRASS, np.full((h, w), 1))
    if face == "top":
        t = np.full((h, w), 3)
        t[0, :], t[:, 0] = 4, 4
        t[-1, :], t[:, -1] = 2, 2
        img = px.image(BRASS, t)
        img[h // 2, w // 2, :3] = BRASS(0)
        return img
    t = np.full((h, w), 2)
    t[0, :] = 4
    t[-1, :] = 0
    t[1:-1, 0] = 3
    return px.image(BRASS, t)


@painter
def plate(face, w, h, seed, ramp=BRASS):
    """A riveted plate: a raised rim, a rivet at each end."""
    t = np.full((h, w), ramp.key) + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=0.3)
    img = px.image(ramp, np.clip(t, 0, ramp.top))
    if w >= 3 and h >= 3:
        px.raised(img, ramp, 0, 0, w - 1, h - 1)
    if w >= 8 and h >= 4:
        px.rivet(img, 1, h // 2 - 1, STEEL)
        px.rivet(img, w - 3, h // 2 - 1, STEEL)
    return img


# --- painters: Circuitry ---------------------------------------------------------------------


@spatial
def pearl_wall(face, w, h, where, seed, frame, y0, y1, seams=(), screws=()):
    """White steel: clean panels a tone apart, crisp lit edges, seams, recessed screws."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    ur = np.floor(u - u.min() + 1e-6).astype(int)
    t = 2 + px.tiles(u, hh, seed, tw=3, th=4, p=0.55, up=0.25)
    t = np.where(ur == 0, 4, np.where(ur == 1, np.maximum(t, 3), np.where(ur == ur.max(), np.minimum(t, 0), t)))
    t = np.where(row == 0, 4, np.where(row == n - 1, 0, np.where(row == n - 2, np.minimum(t, 1), t)))
    for s in seams:
        t = np.where(row == s, 0, np.where(row == s + 1, 3, t))
    img = px.image(PEARL, t)
    if w >= 4:
        cols = (ur == w // 2 - 1) | (ur == w // 2)
        for s in screws:
            img[(row == s) & cols, :3] = PEARL(0)
            img[(row == s + 1) & cols, :3] = PEARL(1)
    return img


@spatial
def pearl_top(face, w, h, where, seed, outline, screws=()):
    e, rim, a, _, b = outline.at(where)
    t = 2 + px.tiles(a, b, seed, tw=3, th=3, p=0.4, up=0.45)
    t = np.where(e == 0, 4, np.where(e == 1, np.maximum(t, 3), t))
    t = np.where(rim == 0, 0, np.where(rim == 1, np.minimum(t, 1), t))
    img = px.image(PEARL, t)
    for sa, sb in screws:
        stamp(img, a, b, sa, sb, screw_pattern())
    return img


@spatial
def frame_wall(face, w, h, where, seed, frame, y0, y1, strip=None, top_tone=4):
    """A graphite frame's side: a lit upper lip, tiles, a charcoal foot; `strip` puts a violet
    indicator strip (from, to) along its front."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    t = 2 + px.tiles(u, hh, seed, tw=3, th=2, p=0.35)
    t = np.where(row == 0, top_tone if n > 1 else 3, np.where(row == n - 1, 0, t))
    img = px.image(FRAME, t)
    if strip is not None and face == "front":
        x0, x1 = strip
        on = (u >= x0) & (u < x1) & (row < n - 1)
        img[on, :3] = VIOLET(1)
        img[on & (row == 0), :3] = VIOLET(3)
        img[on & (np.floor(u + 1e-6) == x1 - 1), :3] = VIOLET(0)
    return img


@spatial
def frame_top(face, w, h, where, seed, outline, lip_tone=1):
    """A graphite ledge seen from above: lit at its edge, a dark lip where something stands on it."""
    e, rim, a, _, b = outline.at(where)
    t = 2 + px.tiles(a, b, seed, tw=3, th=2, p=0.35)
    t = np.where(e == 0, 4, np.where(e == 1, 3, t))
    t = np.where(rim == 0, lip_tone, t)
    return px.image(FRAME, t)


@spatial
def core_wall(face, w, h, where, seed, frame, window=(6, 22), cells=((-6, -1), (1, 6))):
    """The battery's walls between its white pillars: graphite round a window of deep teal, with a
    teal inner frame round each cell's slot. Lit cells stand in the slots; an empty one is dark
    glass with a streak of reflection."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    y = np.floor(hh + 1e-6).astype(int)
    ui = np.floor(u + 1e-6).astype(int)
    t = 2 + px.tiles(u, hh, seed, tw=3, th=2, p=0.35)
    img = px.image(FRAME, t)
    lo, hi = window
    in_window = (y >= lo) & (y < hi) & (ui >= -7) & (ui < 7)
    img[in_window, :3] = DEEP_TEAL(3)
    in_slot = np.zeros(ui.shape, dtype=bool)
    for c0, c1 in cells:
        slot = (y >= lo) & (y < hi) & (ui >= c0) & (ui < c1)
        in_slot |= slot
        img[slot, :3] = DEEP_TEAL(0)
        img[slot & (ui == c0 + 1) & ((y - lo) % 5 != 4), :3] = DEEP_TEAL(1)
        img[slot & (ui == c1 - 1), :3] = FRAME(0)
    img[in_window & ~in_slot & (ui == -7), :3] = DEEP_TEAL(4)
    img[in_window & ~in_slot & (y == hi - 1), :3] = DEEP_TEAL(4)
    img[in_window & ~in_slot & (y == lo), :3] = DEEP_TEAL(1)
    return img


@painter
def bar_paint(face, w, h, seed, kind="bottom", screen=False):
    """A frame bar across the battery's window. The top one is a deep teal panel (with a violet
    screen let into it on the narrow sides); the bottom one graphite. Lit above, a charcoal shadow
    below."""
    ramp = DEEP_TEAL if kind == "top" else FRAME
    base = 1 if kind == "top" else 2
    t = base + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=0.35)
    if face == "front":
        t[0, :] = 3 if kind == "top" else 4
        t[-1, :] = 0
        if w >= 4:
            t[:, 0] = np.maximum(t[:, 0], base + 1)
            t[:, -1] = 0
    elif face == "top":
        t[:, :] = 3
        t[0, :] = 2
    else:
        t[:, :] = 0
    img = px.image(ramp, np.clip(t, 0, 4))
    if screen and face == "front" and w >= 8:
        c = w // 2
        px.rect(img, VIOLET, 1, c - 2, 0, c + 1, h - 1)
        px.rect(img, VIOLET, 3, c - 2, 0, c - 1, 0)
        px.put(img, VIOLET, 0, c + 1, h - 1)
    return img


@painter
def cell_paint(face, w, h, seed):
    """A lit cell: saturated emerald glass, darker at its edges, a pale hot core up its middle."""
    if face in ("front", "back"):
        cols = [1, 2, 3, 2, 0] if w == 5 else ([1] + [2] * max(0, w - 2) + [0])[:w]
        t = np.tile(np.array(cols)[None, :], (h, 1))
        if w == 5:
            t[0, 2] = 4
    elif face == "top":
        t = np.full((h, w), 3)
        t[:, 0] = 2
    elif face == "bottom":
        t = np.full((h, w), 0)
    else:
        t = np.full((h, w), 1)
        t[:, 0] = 2
    return px.image(EMERALD, t)


@spatial
def gem_paint(face, w, h, where, seed, frame):
    """The crown's core: a cross of white-hot light glowing out to darker green corners."""
    a, _, b = frame.local(where)
    if face == "top":
        m = np.maximum(np.abs(a), np.abs(b))
        cross = (np.abs(a) < 1) | (np.abs(b) < 1)
        t = np.where(cross & (m < 1), 4, np.where(cross & (m < 3), 3, np.where(m < 2, 2, 1)))
        t = np.where(~cross & (m >= 3), 0, t)
    else:
        t = np.full((h, w), 2)
        t[0, :] = 3
        t[-1, :] = 1
    return px.image(EMERALD, t)


@painter
def amber_cap(face, w, h, seed):
    """A solid amber corner cap, lit on its top and left, with a dark inset in each face."""
    t = np.full((h, w), 2)
    t[0, :] = 3
    t[:, 0] = np.maximum(t[:, 0], 3)
    t[-1, :] = 1
    t[:, -1] = np.minimum(t[:, -1], 1)
    if face == "top":
        t[0, :], t[:, 0] = 4, 4
    img = px.image(AMBER, t)
    if w >= 4 and h >= 3:
        cx = w // 2 - 1
        if face == "top":
            px.rect(img, FRAME, 0, cx, h // 2 - 1, cx + 1, h // 2)
            px.put(img, AMBER, 4, cx + 2, h // 2)
            px.put(img, AMBER, 4, cx, h // 2 + 1)
        else:
            px.rect(img, FRAME, 0, cx, 1, cx + 1, 1)
    return img


# --- the Kinetic parts -----------------------------------------------------------------------

SHAFT = sh.rounded(8, 8, (1,))
"""The shaft's section: eight texels across, its corners stepped."""

TEETH = tooth_paint()
TOOTH_BARS = tooth_bar_paint()


def around(d: int, inner: np.ndarray) -> np.ndarray:
    """A pixel circle d across with `inner` cut out of its middle."""
    m = sh.disc(d)
    o = (d - inner.shape[0]) // 2
    m[o : o + inner.shape[0], o : o + inner.shape[1]] &= ~inner
    return m


def hole_of(d: int, inner: np.ndarray) -> np.ndarray:
    """`inner` in the middle of a d x d mask: where something stands on, or goes through, a part."""
    m = np.zeros((d, d), dtype=bool)
    o = (d - inner.shape[0]) // 2
    m[o : o + inner.shape[0], o : o + inner.shape[1]] = inner
    return m


def shaft_parts(y0: float = -16, y1: float = 16, shadows=(), caps=True, name="Shaft") -> list[Box]:
    """The stepped steel shaft along the rotor's axis, from y0 to y1 (rotor space)."""
    end = bar_end(ROTOR)
    return sh.slab(name, SHAFT, y0, y1, {"top": end, "bottom": end, "*": shaft_wall(ROTOR, shadows=shadows)}, top=caps, bottom=caps)


def bearing_parts(name: str, y: float, d: int = 14, thick: int = 4) -> list[Box]:
    """A brass bearing collar on the shaft at y (rotor space), stepped: a graphite lip on each side
    of it where the shaft goes in."""
    ring = around(d, SHAFT)
    lip = around(10, SHAFT)
    y0, y1 = y - thick / 2, y + thick / 2
    face = brass_face(Outline(ring, ROTOR, hole=hole_of(d, sh.disc(10))))
    lip_face = plain(GRAPHITE, tone=3, light=1, dark=1)
    lip_wall = graphite_wall(ROTOR, 0, 1)
    return [
        *sh.slab(f"{name}_Ring", ring, y0, y1, {"top": face, "bottom": face, "*": brass_wall(ROTOR, y0, y1, tone=2)}),
        *sh.slab(f"{name}_Lip_Top", lip, y1, y1 + 1, {"top": lip_face, "*": lip_wall}, bottom=False),
        *sh.slab(f"{name}_Lip_Bottom", lip, y0 - 1, y0, {"bottom": lip_face, "*": lip_wall}, top=False),
    ]


def rotor(*children: Node) -> Node:
    """The node every Infinite spin animation turns: it must be named Rotor and sit on the axis."""
    return Node(anim.ROTOR, pos=(0, 16, 0), children=list(children))


# How far a part stands proud of another's face that would otherwise lie in the same plane: the game
# would draw both at one depth, and they would flicker.
PROUD = 0.1
# Brass seen from underneath, where a part overhangs.
UNDERSIDE = plain(BRASS, tone=1, light=0, dark=0)

# Turning sounds, from tools/sound: keep these in step with its GRAIN_EVERY and CRANK_EVERY. A
# machine's lasts 0.48 seconds and fades over 0.14, so the next starts 0.34 after it; the crank's
# ratchet clicks four times a turn, at 32 RPM.
MACHINE_SOUND_EVERY = 0.34
CRANK_SOUND_EVERY = 60 / 32 / 4

# Eight teeth on a cog and sixteen on a large cog: a quarter turn must hold whole teeth on both, or
# a large cog can't mesh with the cogs at all four of its diagonals at once (see KineticAnimation).
COG_TEETH = 8
COG_RIM, COG_HOLE, COG_HUB = 24, 18, 12
COG_TOOTH = [(11, 14, 7, 8 - 2 * PROUD), (14, 17, 5, 6)]


def cog_parts() -> list[Box]:
    """A cogwheel round the shaft: eight chunky stepped teeth on a thick brass rim, a dark recess
    crossed by four steel spokes, a brass hub standing proud of it.

    The teeth reach a texel past the block's edge, into the gaps of the next cogwheel's, and end
    well short of its rim; each narrows at its tip, so neighbours turned half a tooth apart (as
    KineticAnimation turns them) never touch as they turn.
    """
    rim = sh.ring(COG_RIM, COG_HOLE)
    rim_face = brass_face(Outline(rim, ROTOR, hole=~sh.disc(COG_RIM) | hole_of(COG_RIM, sh.disc(COG_HOLE))), lip=0)
    hub = around(COG_HUB, SHAFT)
    hub_face = brass_face(Outline(hub, ROTOR, hole=hole_of(COG_HUB, SHAFT)), lip=1)
    web = around(COG_HOLE, sh.disc(COG_HUB))
    web_face = recess_face(Outline(web, ROTOR, hole=hole_of(COG_HOLE, sh.disc(COG_HUB))))
    spoke = spoke_paint()
    return [
        *shaft_parts(shadows=((5, 1), (-6, 0))),
        *sh.slab("Hub", hub, -5, 5, {"top": hub_face, "bottom": hub_face, "*": brass_wall(ROTOR, -5, 5, tone=2)}),
        *sh.slab("Web", web, -1, 1, {"top": web_face, "bottom": web_face, "*": graphite_wall(ROTOR, -1, 1)}),
        Box("Spoke_X", size=(COG_HOLE, 4, 4), paint=spoke, faces=("front", "back", "top", "bottom")),
        Box("Spoke_Z", size=(4, 4, COG_HOLE), paint=spoke, faces=("left", "right", "top", "bottom")),
        *sh.slab("Rim", rim, -4, 4, {"top": rim_face, "bottom": rim_face, "*": brass_wall(ROTOR, -4, 4, tone=1)}),
        *sh.teeth("Tooth", COG_TEETH, COG_TOOTH, TEETH),
    ]


@spatial
def gear_face(face, w, h, where, seed, outline, r_hub, phase, rim_w=2, spokes=4):
    """The face of a small brass gear: a polished rim with glints round its edge and a dark lip,
    then a dark recess crossed by steel spokes round its hub."""
    e, _, a, _, b = outline.at(where)
    t = 3 + px.tiles(a, b, seed, tw=2, th=2, p=0.4, up=0.35)
    t = ring_glints(t, a, b, e == 0, seed, 4, share=0.6)
    t = np.where(e == rim_w - 1, np.minimum(t, 2), t)
    img = px.image(BRASS, t)
    r = np.hypot(a, b)
    recess = (e >= rim_w) & (r > r_hub - 0.01)
    shade = recess & (e == rim_w)
    img[recess, :3] = GRAPHITE(1)
    img[shade, :3] = GRAPHITE(0)
    if spokes:
        ang = np.radians(np.degrees(np.arctan2(-b, a)) - phase - 180 / spokes)
        pitch = 2 * np.pi / spokes
        off = np.abs(((ang + pitch / 2) % pitch) - pitch / 2) * r
        on = recess & (off < 0.9)
        img[on, :3] = STEEL(2)
        img[on & (off < 0.5) & ~shade, :3] = STEEL(3)
    return img


@spatial
def hub_face(face, w, h, where, seed, outline):
    """A gear's hub seen end on: a lit brass ring round the dark socket of its axle."""
    e, _, a, _, b = outline.at(where)
    t = np.where(e == 0, 3, 2)
    t = ring_glints(t, a, b, e == 0, seed, 4, share=0.6)
    img = px.image(BRASS, t)
    img[(np.abs(a) < 1) & (np.abs(b) < 1), :3] = GRAPHITE(0)
    return img


def face_gear(name: str, pos, facing: str, teeth: int, plate_d: int, hub_d: int, thick: int = 3, phase: float = 0.0, reach: int = 3, rim_w: int = 2, inset: float = 0.0) -> Node:
    """A brass gear standing on a casing's face at pos, its face turned to `facing`: a thick plate
    with chunky teeth round it, its recess and spokes painted on, a hub standing a texel proud.
    It turns in a node of its own, named `name`.

    Opposite teeth are one bar through the plate, which stands PROUD of them above and below so the
    two never draw in one plane. `inset` sets the teeth in further: for the smaller of two gears
    whose teeth pass between each other's. Everything is drawn underneath too, where the gear
    overhangs the casing's corners."""
    frame = Frame(pos, sh.FACING[facing])
    plate = sh.disc(plate_d)
    hub = sh.disc(hub_d)
    r = plate_d / 2
    face = gear_face(Outline(plate, frame), hub_d / 2, phase, rim_w=rim_w)
    parts = [
        *sh.slab(f"{name}_Plate", plate, -PROUD, thick + PROUD, {"top": face, "bottom": UNDERSIDE, "*": brass_wall(frame, 0, thick, tone=1)}),
        *sh.slab(f"{name}_Hub", hub, thick, thick + 1, {"top": hub_face(Outline(hub, frame)), "*": brass_wall(frame, thick, thick + 1, tone=2)}, bottom=False),
        *sh.bars(f"{name}_Tooth", teeth, r + reach, 2, thick - 2 * inset, TOOTH_BARS, phase, y=thick / 2),
    ]
    return sh.standing(name, pos, facing, parts, spin=name)


def phase_toward(facing: str, direction) -> float:
    """The turn about a standing part's own axis that points its first tooth along `direction`."""
    lx, _, lz = qmatrix(sh.FACING[facing]).T @ np.array(direction, dtype=float)
    return math.degrees(math.atan2(-lz, lx))


def plinth_parts(mask=None, y1: float = 2, bolts=()) -> list[Box]:
    """The dark steel plate a Kinetic machine stands on, bolted down."""
    mask = sh.rounded(30, 30, (2, 1)) if mask is None else mask
    return sh.slab("Plinth", mask, 0, y1, {"top": plinth_top(Outline(mask), bolts=bolts), "bottom": plinth_top(Outline(mask)), "*": steel_wall(MODEL, 0, y1)})


def feet_parts(at: float = 13, y0: float = 2, size: int = 3) -> list[Box]:
    """Brass feet at a casing's corners, bolted through."""
    paint = foot_paint()
    return [
        Box(f"Foot_{i}", pos=(sx * at, y0 + size / 2, sz * at), size=(size, size, size), paint=paint, faces=SIDES + ("top", "bottom"))
        for i, (sx, sz) in enumerate(CORNERS)
    ]


# --- writers ---------------------------------------------------------------------------------


def spin_poses(turns: dict[str, tuple[str, int]], steps=(1 / 48, 1 / 24, 1 / 16)) -> list[dict]:
    """Poses partway round an animation's loop, for the seam checks: {node: (axis, turns a loop)}."""
    return [{name: quat(axis, 360.0 * n * f) for name, (axis, n) in turns.items()} for f in steps]


def write_report(name: str, model: Model, ramps, poses=()) -> None:
    """Prints the model's numbers and stops the build if it breaks an art rule, or if any face would
    flicker or could be seen through, at rest or in any of `poses` (see Model.seams)."""
    r = model.report(ramps)
    flicker, see_through = model.seams(poses)
    print(
        f"  {name}: texture {model.texture.shape[1]}x{model.texture.shape[0]}, {len(model.placed)} faces, {r['nodes']} nodes, "
        f"widest flat {r['widest_flat']} ({r['widest_at']}), off-palette {r['off_palette']}, "
        f"{len(flicker)} flickering, {len(see_through)} see-through"
    )
    problems = []
    if flicker:
        problems.append(f"faces that flicker: {flicker[:4]}")
    if see_through:
        problems.append(f"faces you can see through: {see_through[:4]}")
    if r["off_palette"]:
        problems.append(f"{r['off_palette']} texels off the palette")
    if r["widest_flat"] > px.FLAT_MAX:
        problems.append(f"a flat patch {r['widest_flat']} wide at {r['widest_at']}")
    if r["stretched"]:
        problems.append(f"stretched texels on {r['stretched'][:4]}")
    if r["nodes"] > 255:
        problems.append(f"{r['nodes']} nodes")
    if problems:
        raise SystemExit(f"{name} breaks the art rules: " + "; ".join(problems))


MODELS: dict[str, tuple[Model, object]] = {}


def block(out: Path, mod: str, name: str, item_id: str, model: Model, hitbox, ramps, icon_rotation=None, poses=()):
    """Writes a block's model, texture, icon and hitbox: no hitbox if that's None, and no icon
    either if item_id is."""
    model.pack()
    write_report(item_id or f"{mod}_{name}", model, ramps, poses)
    model.save(out / f"Common/Blocks/Infinite/{mod}/{name}.blockymodel", out / f"Common/Blocks/Infinite/{mod}/{name}.png")
    if hitbox is not None:
        write_json(out / f"Server/Item/Block/Hitboxes/Infinite/{item_id}.json", hitbox_json(hitbox))
    if item_id is not None:
        save_png(render_icon(model, model_rotation=icon_rotation), out / f"Common/Icons/ItemsGenerated/{item_id}.png")
        MODELS[item_id] = (model, icon_rotation)


def tilt(axis: str, degrees: float) -> np.ndarray:
    return qmatrix(quat(axis, degrees))


def edit_item(out: Path, item_id: str, change) -> None:
    """Applies `change` to the block type of an item's definition, in place."""
    path = out / f"Server/Item/Items/Infinite/{item_id}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    change(data["BlockType"])
    write_json(path, data)


def edit_item_of_many_states(out: Path, item_id: str, change) -> None:
    """The same, for one with dozens of states: each goes on a line of its own."""
    path = out / f"Server/Item/Items/Infinite/{item_id}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    change(data["BlockType"])
    states = data["BlockType"]["State"]["Definitions"]
    data["BlockType"]["State"]["Definitions"] = {name: f"<{name}>" for name in states}
    text = json.dumps(data, indent=2)
    for name, state in states.items():
        text = text.replace(f'"<{name}>"', json.dumps(state))
    path.write_text(text + "\n", encoding="utf-8", newline="\n")


def write_small_json(path: Path, data: dict) -> None:
    """Without line breaks: for models there are dozens of."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")


def held_item(root: Path, name: str, model: Model, *, miniature=False, center_height=False) -> dict:
    """Keep the carried model and its texture together in the item atlas."""
    mod, part = name.split("_", 1)
    base = f"Items/Infinite/{mod}/{part}_Held"
    item = {"Model": base + ".blockymodel", "Texture": base + ".png"}
    mesh = model.to_json()
    if miniature:
        # The controller can be on the front or in a corner. Centre the finished machine
        # over the hand and fit its longest side into one block, keeping every UV intact.
        corners = np.concatenate([face.corners for face in model.placed if not face.box.hidden])
        lo, hi = corners.min(axis=0), corners.max(axis=0)
        origin = (lo + hi) / 2
        # A shallow machine sits below the first-person view if it rests on the grip floor.
        # Lift the whole rigid model by half the empty space in its one-block grip.
        span = float(max(hi - lo))
        origin[1] = origin[1] - span / 2 if center_height else lo[1]
        for node in mesh["nodes"]:
            for axis, offset in zip("xyz", origin):
                node["position"][axis] = round(node["position"][axis] - float(offset), 6)
        item["Scale"] = round(32 / span, 6)
        # A rigid grip pivot is added after the assembled parts. Preserve their
        # original identifiers so the carried and built hierarchies match.
        if len(mesh["nodes"]) == 1 and mesh["nodes"][0]["name"] == "Carry" and center_height:
            root_node = mesh["nodes"][0]
            assembly = copy.copy(model)
            assembly.nodes = model.nodes[0].children
            root_node["children"] = assembly.to_json()["nodes"]
            root_node["id"] = str(1 + sum(1 for _ in assembly._walk()))
    write_small_json(root / f"Common/{base}.blockymodel", mesh)
    save_png(model.texture, root / f"Common/{base}.png")
    return item


def carried_machine(name: str, model: Model) -> None:
    """Give a multiblock a static miniature of the same machine used for its world model."""
    key = "Circuitry_" + name
    path = CIRCUITRY / f"Server/Item/Items/Infinite/{key}.json"
    item = json.loads(path.read_text(encoding="utf-8"))
    item.update(held_item(CIRCUITRY, key, model, miniature=True))
    write_json(path, item)


def spin_states(animation: str) -> dict:
    """The Reverse state of a turning block, playing its own animation backwards."""
    return {"Reverse": {"CustomModelAnimation": animation.replace(".blockyanim", "_Reverse.blockyanim")}}


def gauge_item_states(b: dict) -> None:
    """A gauge plays the gauges' shared animation, and its Reverse state that animation backwards."""
    b["CustomModelAnimation"] = GAUGE_ANIMATION
    b["State"] = {"Definitions": spin_states(GAUGE_ANIMATION)}


# --- the API ---------------------------------------------------------------------------------


@painter
def grip_paint(face, w, h, seed):
    """The probe's grip: graphite ribs across it."""
    xx, yy = px.grid(w, h)
    t = np.where(xx % 3 == 0, 4, np.where(xx % 3 == 1, 2, 1))
    t[-1, :] = 0
    return px.image(GRAPHITE, t)


@painter
def crystal_paint(face, w, h, seed):
    t = np.full((h, w), 2)
    t[0, :], t[:, 0] = 3, 3
    t[-1, :], t[:, -1] = 1, 1
    if w >= 3 and h >= 3:
        t[1, 1] = 3
    return px.image(TEAL, t)


@painter
def jaw_paint(face, w, h, seed):
    """Polished steel: brushed along its length, a bright upper edge and a dark lower one, with a
    glint on the faces that catch the light."""
    xx, yy = px.grid(w, h)
    t = 2 + px.tiles(xx, yy, seed, tw=4, th=1, p=0.3, up=0.6)
    t[0, :] = 4
    t[-1, :] = 0
    t[:, 0] = np.maximum(t[:, 0], 3)
    t[:, -1] = np.minimum(t[:, -1], 1)
    if w >= 4 and h >= 4:
        t[1, 1], t[1, 2], t[2, 1] = 4, 4, 4
    return px.image(STEEL, t)


def wrench_parts() -> list[Node]:
    """The wrench, lying along X from its grip to its jaws: an open spanner, its head turned a little
    from the line of its handle, with a lamp of the probe's teal let into it."""
    head = [
        Box("Neck", pos=(-0.5, 0, 0), size=(3, 8, 4), paint=jaw_paint()),
        Box("Head", pos=(3.5, 0, 0), size=(5, 14, 5), paint=jaw_paint()),
        Box("Lamp", pos=(2.5, 0, 0), size=(3, 3, 6), paint=crystal_paint(), shading="fullbright"),
    ]
    for n, side in enumerate((1, -1)):
        head.append(Box(f"Jaw_{n}", pos=(8, side * 5, 0), size=(4, 4, 5), paint=jaw_paint()))
        head.append(Box(f"Tip_{n}", pos=(11, side * 4.5, 0), size=(2, 3, 4), paint=jaw_paint()))
    return [
        Box("Pommel", pos=(-13, 0, 0), size=(2, 6, 6), paint=plain(BRASS)),
        Box("Grip", pos=(-5, 0, 0), size=(14, 5, 5), paint=grip_paint()),
        Box("Collar", pos=(3, 0, 0), size=(2, 6, 6), paint=plain(BRASS)),
        Box("Shank", pos=(9.5, 0, 0), size=(11, 4, 3), paint=jaw_paint()),
        Node("Jaws", pos=(15, 0, 0), rot=quat("z", 18), children=head),
    ]


def hand_tool(name: str, parts: list[Node]) -> None:
    """A tool for the hand, held by the same attachment points as the game's own. Its parts lie
    along X, from the grip to the far end."""
    held = Node(name, pos=(0, -22, 0), rot=(-0.5, -0.5, 0.5, 0.5), children=parts)
    origin_item = Node("Origin_Item", pos=(0, -30.41, 7.78), rot=(-0.383, 0, 0, 0.924), children=[held])
    origin_projectile = Node("Origin_Projectile", pos=(0, 49, 16), rot=(0.383, 0, 0, 0.924), children=[origin_item])
    tool = Model([Node("R-Attachment", pos=(0, 13, 0), children=[origin_projectile])], fmt="character")
    tool.pack()
    write_report(f"Infinite_{name}", tool, px.KINETIC)
    tool.save(API / f"Common/Items/Infinite/{name}.blockymodel", API / f"Common/Items/Infinite/{name}.png")
    save_png(render_icon(tool, yaw=-90, pitch=0, model_rotation=tilt("x", -40)), API / f"Common/Icons/ItemsGenerated/Infinite_{name}.png")


def build_api():
    print("API")
    write_json(API / "Common/Blocks/Infinite/Rotor_Spin.blockyanim", anim.spin(False))
    write_json(API / "Common/Blocks/Infinite/Rotor_Spin_Reverse.blockyanim", anim.spin(True))
    gauges = API / "Common" / GAUGE_ANIMATION
    for old in gauges.parent.glob("Spin_*.blockyanim"):
        if old.name != "Spin_Reverse.blockyanim":
            old.unlink()  # one animation for each reading, before the needle moved in steps
    write_json(gauges, anim.gauge(GAUGE_LEVELS, GAUGE_SWEEP, GAUGE_TURNS))
    write_json(gauges.with_name("Spin_Reverse.blockyanim"), anim.gauge(GAUGE_LEVELS, GAUGE_SWEEP, GAUGE_TURNS, reverse=True))

    icons = API / "Common/Icons/ItemCategories"
    save_png(glyph.infinity(), icons / "Infinite.png")
    save_png(glyph.bolt(), icons / "Infinite-Power.png")
    save_png(glyph.gear(), icons / "Infinite-Transmission.png")
    save_png(glyph.pulse(), icons / "Infinite-Signals.png")
    save_png(glyph.press(), icons / "Infinite-Machines.png")
    save_png(glyph.crate(), icons / "Infinite-Logistics.png")
    save_png(glyph.ingot(), icons / "Infinite-Materials.png")
    save_png(glyph.probe(), icons / "Infinite-Tools.png")
    save_png(glyph.building(), icons / "Infinite-Building.png")

    hand_tool(
        "Probe",
        [
            Box("Grip", pos=(-4, 0, 0), size=(16, 5, 5), paint=grip_paint()),
            Box("Grip_Band", pos=(-12.5, 0, 0), size=(1, 6, 6), paint=plain(BRASS)),
            Box("Ferrule", pos=(5.5, 0, 0), size=(3, 6, 6), paint=plain(BRASS)),
            Box("Stem", pos=(12, 0, 0), size=(10, 3, 3), paint=plain(STEEL)),
            Box("Cage", pos=(18.5, 0, 0), size=(5, 8, 8), paint=plate(BRASS)),
            Box("Crystal", pos=(21, 0, 0), size=(5, 5, 5), rot=quat("x", 45), paint=crystal_paint(), shading="fullbright"),
        ],
    )
    made, _made[0] = _made[0], WRENCH_SEEDS
    hand_tool("Wrench", wrench_parts())
    _made[0] = made
    outline.save(API, "", "Infinite_Outline_In_The_Way", "In_The_Way", RED, 3, size=1.02)
    from industry_liquids import build_industry_liquids
    build_industry_liquids()
    from canisters import build_canisters
    build_canisters()


# --- Kinetic -----------------------------------------------------------------------------------

# The motor's gear train: on its front and back a 12-tooth gear meshes with an 8-tooth one up and
# across from it; each side has a 12-tooth gear of its own. A 12-tooth gear turns twice a loop and
# an 8-tooth one three times, so their teeth pass together. With 2-texel teeth reaching 3 past
# their plates, 14 apart, they interleave by a texel and never touch (checked by rasterizing the
# pair through a whole tooth's turn).
BIG = dict(teeth=12, plate_d=14, hub_d=6, rim_w=3)
SMALL = dict(teeth=8, plate_d=8, hub_d=4, rim_w=2)
MESH = 14.5  # between the pair's centres: their teeth interleave 2.5 deep and only graze in passing
BODY_Y = (2, 28)
BIG_TIP = BIG["plate_d"] / 2 + 3  # how far each gear's teeth reach from its centre
SMALL_TIP = SMALL["plate_d"] / 2 + 3
# The pair is as steep as the face allows: a tenth clear of the plinth below and the band above,
# whatever angle their teeth turn to; and centred across the face.
_RISE = (BODY_Y[1] - SMALL_TIP - 0.1) - (BODY_Y[0] + BIG_TIP + 0.1)
_RUN = math.sqrt(MESH**2 - _RISE**2)
BIG_AT = ((BIG_TIP - _RUN - SMALL_TIP) / 2, BODY_Y[0] + BIG_TIP + 0.1)
SMALL_AT = (BIG_AT[0] + _RUN, BIG_AT[1] + _RISE)
GEAR_FACES = {"Front": ("+Z", (1, 0, 0), (0, 0, 1)), "Back": ("-Z", (-1, 0, 0), (0, 0, -1))}
SIDE_GEARS = {"Right": ("+X", (1, 0, 0)), "Left": ("-X", (-1, 0, 0))}
MOTOR_TURNS: dict[str, tuple[str, int]] = {}


def motor_model() -> Model:
    """The creative motor: a tall cobalt gearbox. Brass trims its stepped corners and its lid;
    brass gears turn on every side, meshing in pairs on its front and back; its output is a brass
    coupling set into the lid, beside a teal lamp."""
    blue = COBALT
    y0, y1 = BODY_Y
    body = sh.rounded(24, 24, (2, 1))
    band = sh.rounded(26, 26, (2, 1))
    lid = sh.rounded(22, 22, (2, 1))
    coupling = sh.disc(14)
    face_z = 12

    def decorate(img, face, w, h):
        if w == 20:
            for x, y in ((1, 2), (w - 3, 2), (1, h - 5), (w - 3, h - 5)):
                px.rivet(img, x, y)

    band_outline = Outline(band, hole=hole_of(26, lid))
    lid_outline = Outline(lid, hole=hole_of(22, sh.disc(16)))
    rivets = [(-10, -10), (8, -10), (-10, 8), (8, 8)]

    @spatial
    def lid_top(face, w, h, where, seed):
        """The lid, solid under the coupling: the gap round it painted in, dark."""
        img = enamel_top(blue, lid_outline, rivets=rivets)(face, w, h, where)
        _, _, a, _, b = lid_outline.at(where)
        img[np.hypot(a, b) < 8.2, :3] = GRAPHITE(0)
        return img

    MOTOR_TURNS.clear()
    MOTOR_TURNS["Rotor"] = ("y", 1)
    gears = []
    for tag, (facing, right, normal) in GEAR_FACES.items():
        right, normal = np.array(right, float), np.array(normal, float)
        big = right * BIG_AT[0] + np.array([0, BIG_AT[1], 0]) + normal * face_z
        small = right * SMALL_AT[0] + np.array([0, SMALL_AT[1], 0]) + normal * face_z
        towards = small - big
        gears.append(face_gear(f"Gear_{tag}_Big", tuple(big), facing, phase=phase_toward(facing, towards), **BIG))
        gears.append(face_gear(f"Gear_{tag}_Small", tuple(small), facing, phase=phase_toward(facing, -towards) + 180 / SMALL["teeth"], inset=PROUD, **SMALL))
        MOTOR_TURNS[f"Gear_{tag}_Big"] = ("z", 2)
        MOTOR_TURNS[f"Gear_{tag}_Small"] = ("z", -3)
    for tag, (facing, normal) in SIDE_GEARS.items():
        at = np.array(normal, float) * face_z + np.array([0, (y0 + y1) / 2, 0])
        gears.append(face_gear(f"Gear_{tag}", tuple(at), facing, **BIG))
        MOTOR_TURNS[f"Gear_{tag}"] = ("x", 2 if tag == "Right" else -2)

    return Model(
        [
            *plinth_parts(bolts=[(-1, 12), (-1, -15), (12, -1), (-15, -1)]),
            *feet_parts(),
            *sh.slab("Body", body, y0, y1, {"*": enamel_wall(blue, MODEL, y0, y1, corner=(9, 9), decorate=decorate)}, top=False, bottom=False),
            *sh.slab("Band", band, y1, y1 + 1, {"top": brass_face(band_outline, lit=True), "bottom": brass_face(Outline(band, hole=hole_of(26, body)), lit=True), "*": brass_wall(MODEL, y1, y1 + 1, tone=3)}),
            *sh.slab("Lid", lid, y1 + 1, y1 + 3, {"top": lid_top(), "*": enamel_wall(blue, MODEL, y1 + 1, y1 + 3, shaded_top=False, streak=False)}, bottom=False),
            Box("Lamp", pos=(0, y1 + 2, 11.5), size=(2, 2, 1), paint=lamp_glass(), faces=("front", "top", "left", "right"), shading="fullbright"),
            *gears,
            rotor(*sh.slab("Coupling", coupling, 13, 16, {"top": socket_face(Outline(coupling, ROTOR)), "*": brass_wall(ROTOR, 13, 16, tone=2)}, bottom=False)),
        ]
    )


def dynamo_model() -> Model:
    """The dynamo: a red enamel drum on a steel plinth. Through windows in its side the copper
    armature turns; a brass rim trims its top, and on top a spoked brass flywheel takes the drive
    from the shaft. Terminals and a lamp on its front."""
    red = RED
    drum = sh.disc(26)
    c = np.arange(26) + 0.5 - 13
    cut = (np.abs(c)[:, None] < 6) | (np.abs(c)[None, :] < 6)
    pillars = drum & ~cut
    rim = sh.disc(28)
    lid = sh.disc(22)
    wheel = sh.ring(24, 18)
    hub = sh.disc(12)
    win = (7, 20)
    enamel = enamel_wall(red, MODEL, *win, shaded_top=True, streak=False)

    @spatial
    def pillar_wall(face, w, h, where, seed):
        """The drum's walls between its windows: enamel outside, trimmed in brass at the windows'
        edges; dark inside."""
        a, hh, b = MODEL.local(where)
        img = enamel(face, w, h, where)
        row = _row(hh, win[1])
        inner = np.minimum(np.abs(a), np.abs(b)) < 6.01
        dark = px.image(GRAPHITE, np.where(row == 0, 0, 1 + (px.hash2(np.floor(hh).astype(int), 3, seed) < 0.3)))
        img[inner] = dark[inner]
        edge = ~inner & (np.abs(wall_u(face, a, b)) < 7.01)
        bt = np.where(row == 0, 1, np.where(row == 1, 4, 3))
        img[edge, :3] = BRASS.map(bt)[edge]
        return img

    floor = Outline(drum)

    @spatial
    def drum_top(face, w, h, where, seed):
        """The drum's floor, seen through its windows: dark, lit at its rim."""
        e, _, a, _, b = floor.at(where)
        img = px.image(RED, np.where(e == 0, 3, 1))
        img[e >= 1, :3] = GRAPHITE(0)
        return img

    spoke = plain(RED, tone=2)
    spokes = [Box(f"Spoke_{i}", pos=(0, 13 - PROUD, 0), rot=quat("y", 60 * i), size=(18, 2 - 2 * PROUD, 2), paint=spoke) for i in range(3)]
    return Model(
        [
            *plinth_parts(),
            *feet_parts(),
            *sh.slab("Drum_Low", drum, 2, win[0], {"top": drum_top(), "*": enamel_wall(red, MODEL, 2, win[0], shaded_top=False, streak=False)}, bottom=False),
            *sh.slab("Pillar", pillars, *win, {"*": pillar_wall()}, top=False, bottom=False),
            *sh.slab("Drum_High", drum, win[1], 24, {"bottom": plain(GRAPHITE, tone=0, light=1, dark=0), "*": enamel_wall(red, MODEL, win[1], 24, shaded_top=False)}, top=False),
            *sh.slab("Rim", rim, 24, 25, {"top": brass_face(Outline(rim, hole=hole_of(28, lid)), lit=True), "bottom": brass_face(Outline(rim, hole=hole_of(28, drum)), lit=True), "*": brass_wall(MODEL, 24, 25, tone=3)}),
            *sh.slab("Lid", lid, 25, 27, {"top": enamel_top(red, Outline(lid), shade=lambda a, b: np.hypot(a, b) < 9.5), "*": enamel_wall(red, MODEL, 25, 27, shaded_top=False, streak=False)}, bottom=False),
            Box("Terminals", pos=(0, 4.5, 13.5), size=(10, 3, 1), paint=plain(GRAPHITE, tone=1)),
            *[Box(f"Terminal_{i}", pos=(sx * 3, 4.5, 14.5), size=(2, 2, 1), paint=plain(COPPER, tone=3), faces=("front", "top", "bottom", "left", "right")) for i, sx in enumerate((-1, 1))],
            Box("Lamp", pos=(0, 4.5, 14.5), size=(2, 2, 1), paint=lamp_glass(), faces=("front", "top", "bottom", "left", "right"), shading="fullbright"),
            rotor(
                *sh.slab("Coil", sh.disc(20), win[0] - 16, win[1] - 16, {"*": coil_wall(ROTOR, win[0] - 16, win[1] - 16)}, top=False, bottom=False),
                *sh.slab("Flywheel", wheel, 11, 14, {"top": brass_face(Outline(wheel, ROTOR, hole=~sh.disc(24) | hole_of(24, sh.disc(18))), lip=0), "bottom": brass_face(Outline(wheel, ROTOR)), "*": brass_wall(ROTOR, 11, 14, tone=2)}),
                *spokes,
                *sh.slab("Hub", hub, 11, 16, {"top": socket_face(Outline(hub, ROTOR)), "*": brass_wall(ROTOR, 11, 16, tone=2)}, bottom=False),
            ),
        ]
    )


def instrument_dial(tag: str, needle: str, dial_paint=dial_face) -> Node:
    """A pressure gauge on the case's front (the back one is the same, turned round): a brass
    bezel, an ivory face, a red needle on a node of its own for the gauge animations."""
    rot = quat("x", 90)
    back = tag == "Back"
    frame = Frame((0, 16, -7 if back else 7), qmul(quat("y", 180), rot) if back else rot)
    bezel = sh.ring(22, 16)
    bezel_face = brass_face(Outline(bezel, frame, hole=~sh.disc(22) | hole_of(22, sh.disc(16))), lit=True, lip=0)
    parts = [
        *sh.slab(f"Bezel_{tag}", bezel, 0, 2, {"top": bezel_face, "bottom": UNDERSIDE, "*": brass_wall(frame, 0, 2, tone=2)}),
        *sh.slab(f"Dial_{tag}", sh.disc(16), 0, 1, {"top": dial_paint(frame, 8)}, bottom=False, sides=False),
    ]
    arm = Node(
        f"{needle}_Arm",
        rot=quat("z", 225 - 90),
        children=[
            Box(f"{needle}_Pointer", pos=(0, 2.5, 0.5), size=(1, 8, 1), paint=needle_paint(), faces=("front", "left", "right", "top")),
            Box(f"{needle}_Weight", pos=(0, -2, 0.5 - PROUD), size=(2, 2, 1 - 2 * PROUD), paint=needle_paint(), faces=("front", "left", "right", "top", "bottom")),
        ],
    )
    cap_box = Box(f"{needle}_Cap", pos=(0, 0, 1.5), size=(2, 2, 1), paint=needle_paint(part="cap"))
    stood = Node(f"Dial_{tag}_Body", pos=(0, 16, 7), rot=rot, children=parts)
    return Node(f"Gauge_{tag}", rot=quat("y", 180) if back else quat("y", 0), children=[stood, Node(needle, pos=(0, 16, 8), children=[arm, cap_box])])

def gauge_model(red=RED, dial_paint=None) -> Model:
    """The speed gauge: a red enamel case round the shaft, trimmed in brass, with a pressure gauge
    on its front and back whose needle shows how fast the shaft turns. Another gauge gets its own
    case colour and dial: `dial_paint(frame, radius)` paints the dial's face."""
    dial_paint = dial_paint or dial_face
    case = sh.rounded(24, 14, (2, 1))
    cap = sh.rounded(20, 10, (1,))
    bearing = around(12, SHAFT)
    y0, y1 = 5, 27

    def decorate(img, face, w, h):
        if face in ("left", "right") and w == 10:
            px.rect(img, GRAPHITE, 0, 1, 6, w - 2, 15)
            px.vent(img, GRAPHITE, 1, 6, w - 2, 15)
        if face in ("front", "back") and w == 20:
            for x, y in ((0, 1), (w - 2, 1), (0, h - 4), (w - 2, h - 4)):
                px.rivet(img, x, y)

    # The bearings turn with the shaft (its corners would cut through them if they stood still), so
    # they are built round the rotor.
    b0, b1 = y0 - 16, y1 - 16
    bearing_face = brass_face(Outline(bearing, ROTOR, hole=hole_of(12, SHAFT)))
    return Model(
        [
            *sh.slab("Case", case, y0, y1, {"top": enamel_top(red, Outline(case, hole=np.pad(cap, 2))), "bottom": enamel_top(red, Outline(case)), "*": enamel_wall(red, MODEL, y0, y1, corner=(9, 4), shaded_top=False, decorate=decorate)}),
            *sh.slab("Cap_Top", cap, y1, y1 + 1, {"top": brass_face(Outline(cap), lit=True), "*": brass_wall(MODEL, y1, y1 + 1, tone=3)}, bottom=False),
            *sh.slab("Cap_Bottom", cap, y0 - 1, y0, {"bottom": brass_face(Outline(cap), lit=True), "*": brass_wall(MODEL, y0 - 1, y0, tone=2)}, top=False),
            instrument_dial("Front", "Needle", dial_paint),
            instrument_dial("Back", "Needle_Back", dial_paint),
            rotor(
                *shaft_parts(shadows=((14, 1), (-15, 0))),
                *sh.slab("Bearing_Top", bearing, b1 + 1, b1 + 3, {"top": bearing_face, "bottom": bearing_face, "*": steel_wall(ROTOR, b1 + 1, b1 + 3, dark=False)}),
                *sh.slab("Bearing_Bottom", bearing, b0 - 3, b0 - 1, {"bottom": bearing_face, "top": bearing_face, "*": steel_wall(ROTOR, b0 - 3, b0 - 1, dark=False)}),
            ),
        ]
    )


# --- 0.2: the large cogwheel, gearbox, hand crank, water wheel and stress gauge ------------------

LARGE_TEETH = 2 * COG_TEETH
LARGE_RIM, LARGE_HOLE, LARGE_HUB, LARGE_AXLE = 54, 42, 20, 10
# One step, its root hidden in the rim. Diagonally across the axis a cog's centre is 32 * sqrt(2)
# away: teeth any wider would graze its tooth roots as they pass, and any shorter would barely mesh
# with a large cog at right angles.
LARGE_TOOTH = (26, 31, 4, 4)


@spatial
def axle_end(face, w, h, where, seed, outline):
    """The end of a round steel axle: brushed steel, lit round its edge, a dark socket a shaft keys
    into. Round, so a shaft meets it alike at any angle."""
    e, _, a, _, b = outline.at(where)
    t = np.where(e == 0, 3, 2 + (px.hash2(np.floor(a).astype(int), np.floor(b).astype(int), seed) < 0.3))
    t = ring_glints(t, a, b, e == 0, seed, 4, share=0.5)
    img = px.image(STEEL, t)
    r = np.hypot(a, b)
    img[r < 3.2, :3] = GRAPHITE(0)
    return img


def large_cog_parts() -> list[Box]:
    """A large cogwheel, two blocks across: sixteen teeth on a heavy brass rim, a dark recess crossed
    by eight steel spokes, a brass hub ring, and a round steel axle from end to end.

    Its teeth stand half a tooth round from its model's axes. A cog has a tooth along its axes, so
    the same rest rule (KineticAnimation.restsOffset) meshes the two at all four diagonals. A large
    cog rests half its own (smaller) tooth from a shaft's angle on every other block, which a
    square axle would show where the shafts join it: its axle is round instead."""
    rim = sh.ring(LARGE_RIM, LARGE_HOLE)
    rim_face = brass_face(Outline(rim, ROTOR, hole=~sh.disc(LARGE_RIM) | hole_of(LARGE_RIM, sh.disc(LARGE_HOLE))), lip=0)
    axle = sh.disc(LARGE_AXLE)
    # The hub and the web are whole discs, the axle through them and the hub on the web: what they
    # hide of each other costs no boxes.
    hub = sh.disc(LARGE_HUB)
    hub_face = brass_face(Outline(hub, ROTOR, hole=hole_of(LARGE_HUB, axle)), lip=1)
    web = sh.disc(LARGE_HOLE)
    web_face = recess_face(Outline(web, ROTOR, hole=hole_of(LARGE_HOLE, sh.disc(LARGE_HUB))))
    end = axle_end(Outline(axle, ROTOR))
    spoke = spoke_paint()
    r0, r1, width, thick = LARGE_TOOTH
    # Four bars through the middle make eight spokes; the hub hides where they cross. The rim's
    # inside steps at the diagonals, so the diagonal bars reach a little further into it.
    spokes = [
        Box(f"Spoke_{k}", rot=quat("y", 45 * k), size=(LARGE_HOLE + 2 * (k % 2), 4, 4), paint=spoke, faces=("front", "back", "top", "bottom"))
        for k in range(4)
    ]
    return [
        *sh.slab("Axle", axle, -16, 16, {"top": end, "bottom": end, "*": steel_wall(ROTOR, -16, 16, dark=False)}),
        *sh.slab("Hub", hub, -4, 4, {"top": hub_face, "bottom": hub_face, "*": brass_wall(ROTOR, -4, 4, tone=2)}),
        *sh.slab("Web", web, -1, 1, {"top": web_face, "bottom": web_face, "*": graphite_wall(ROTOR, -1, 1)}, sides=False),
        *spokes,
        *sh.slab("Rim", rim, -3, 3, {"top": rim_face, "bottom": rim_face, "*": brass_wall(ROTOR, -3, 3, tone=1)}),
        *sh.teeth("Tooth", LARGE_TEETH, [(r0, r1, width, thick)], TEETH, phase=180 / LARGE_TEETH),
    ]


GEARBOX_GEAR = dict(teeth=12, plate_d=16, hub_d=8, rim_w=2)
# Looking at each side from outside, the gears its model's X axis points through turn
# counterclockwise when the gearbox turns forward, and the other two clockwise: the way bevel gears
# meshed in a ring round its axis turn. KineticNetworks' Node.speed is the first pair's.
GEARBOX_TURNS: dict[str, tuple[str, int]] = {"Gear_PX": ("x", 1), "Gear_NX": ("x", -1), "Gear_PZ": ("z", -1), "Gear_NZ": ("z", 1)}


def gearbox_model() -> Model:
    """The gearbox: a squat red enamel case, enamel lids in brass bands at both ends of its axis,
    and on each of its four sides a brass gear where a shaft plugs in, turning as bevel gears in a
    ring inside would turn them: each side the other way from its neighbours. Red, where the guide's
    is cobalt: the creative motor already wears that look."""
    red = RED
    body = sh.rounded(24, 24, (2, 1))
    band = sh.rounded(28, 28, (2, 1))
    lid = sh.rounded(22, 22, (2, 1))
    face = 12

    def decorate(img, face_name, w, h):
        if w == 20:
            for x, y in ((1, 1), (w - 3, 1), (1, h - 4), (w - 3, h - 4)):
                px.rivet(img, x, y)

    lid_top = enamel_top(red, Outline(lid), rivets=[(-9, -9), (7, -9), (-9, 7), (7, 7)])
    gears = []
    for name, facing, normal in (("Gear_PX", "+X", (1, 0, 0)), ("Gear_NX", "-X", (-1, 0, 0)), ("Gear_PZ", "+Z", (0, 0, 1)), ("Gear_NZ", "-Z", (0, 0, -1))):
        at = np.array(normal, float) * face + np.array([0.0, 16.0, 0.0])
        gears.append(face_gear(name, tuple(at), facing, **GEARBOX_GEAR))
    return Model(
        [
            *sh.slab("Lid_Bottom", lid, 0, 2, {"bottom": lid_top, "*": enamel_wall(red, MODEL, 0, 2, shaded_top=False, streak=False)}, top=False),
            *sh.slab("Band_Bottom", band, 2, 4, {"top": brass_face(Outline(band, hole=hole_of(28, body)), lit=True), "bottom": brass_face(Outline(band, hole=hole_of(28, lid)), lit=True), "*": brass_wall(MODEL, 2, 4, tone=2)}),
            *sh.slab("Body", body, 4, 28, {"*": enamel_wall(red, MODEL, 4, 28, corner=(9, 9), decorate=decorate)}, top=False, bottom=False),
            *sh.slab("Band_Top", band, 28, 30, {"top": brass_face(Outline(band, hole=hole_of(28, lid)), lit=True), "bottom": brass_face(Outline(band, hole=hole_of(28, body)), lit=True), "*": brass_wall(MODEL, 28, 30, tone=3)}),
            *sh.slab("Lid_Top", lid, 30, 32, {"top": lid_top, "*": enamel_wall(red, MODEL, 30, 32, shaded_top=False, streak=False)}, bottom=False),
            *gears,
        ]
    )


@painter
def grip_enamel(face, w, h, seed):
    """A crank's grip: red enamel, lit down one side, dark down the other, a glint near its top."""
    t = np.full((h, w), 2)
    t[:, 0] = 3
    t[:, -1] = 1
    t[-1, :] = 0
    if h >= 6 and w >= 3:
        t[1:3, 1] = 4
    return px.image(RED, t)


def crank_model() -> Model:
    """The hand crank: a steel bracket bolted to what it turns, and on its axle a brass arm with a
    red enamel grip and a brass knob. Its axle goes in at its back, so it drives what it's mounted
    on; it turns while someone holds it."""
    bracket = sh.rounded(18, 18, (2, 1))
    collar = around(12, SHAFT)
    grip = sh.rounded(4, 4, (1,))
    end = bar_end(ROTOR)
    collar_face = brass_face(Outline(collar, ROTOR, hole=hole_of(12, SHAFT)))
    arm_paint = {"top": plain(BRASS, tone=3, light=1, dark=1), "bottom": UNDERSIDE, "*": brass_wall(ROTOR, -4, -1, tone=2)}
    return Model(
        [
            *sh.slab("Bracket", bracket, 0, 3, {"top": plinth_top(Outline(bracket), bolts=[(-8, -8), (6, -8), (-8, 6), (6, 6)]), "bottom": plinth_top(Outline(bracket)), "*": steel_wall(MODEL, 0, 3)}),
            rotor(
                *sh.slab("Axle", SHAFT, -13, -4, {"top": end, "*": shaft_wall(ROTOR, shadows=((-11, 0),))}, bottom=False),
                *sh.slab("Collar", collar, -13, -10, {"top": collar_face, "*": brass_wall(ROTOR, -13, -10, tone=2)}, bottom=False),
                Box("Arm", pos=(5, -2.5, 0), size=(18, 3, 5), paint=arm_paint),
                *sh.slab("Grip", grip, -1, 10, {"*": grip_enamel()}, centre=(11, 0), bottom=False, top=False),
                Box("Knob", pos=(11, 10.5, 0), size=(5, 1, 5), paint={"top": plain(BRASS, tone=3, light=1, dark=1), "bottom": UNDERSIDE, "*": brass_wall(ROTOR, 10, 11, tone=3)}),
            ),
        ]
    )


WHEEL_PADDLES = 8
WHEEL_SHROUD = (7, 12)
WHEEL_SHROUD_Y = (11, 14)  # each shroud's faces, along the axle from the wheel's middle
WHEEL_ARM = 3.5  # how far each of a shroud's four arms runs from the axle, framing the hub: their sides between texels, clear of the plate's
WHEEL_PADDLE = (6, 15)
WHEEL_PADDLE_W = 26  # each paddle's width along the axle, just inside the shrouds' faces
PADDLE_HUB, WHEEL_PLATE = 10, 12  # across the hub, and the square plate over the arms' crossings


@spatial
def paddle_paint(face, w, h, where, seed, frame, cap_from, boards=RED):
    """A paddle: red enamel plates a tone apart along the axle with dark seams between them, darker
    toward the axle, and a brass cap from `cap_from` out from the axle to its outer end."""
    a, hh, b = frame.local(where)
    r = np.hypot(a, b)
    band = np.floor(hh + 1e-6).astype(int)
    t = np.where(np.floor_divide(band, 6) % 2 == 0, 2, 3)
    t = np.where(band % 6 == 5, 1, t)
    t = np.where(r < cap_from - 9, np.minimum(t, 1), t)
    if boards is not RED:
        t = np.where(band % 6 == 5, 1, 2 + px.tiles(r, band, seed, tw=5, th=1, p=.55))
    img = px.image(boards, t)
    cap = r >= cap_from
    tone = np.where(band % 6 == 5, 1, np.where(r >= cap_from + 1, 2, 3))
    img[cap, :3] = BRASS.map(tone)[cap]
    return img


@spatial
def shroud_paint(face, w, h, where, seed, frame, angle, r_in, r_out, rim, boards=RED):
    """A board of a water wheel's shroud, at `angle` round the axle: red enamel plates across its
    faces, dark at the inner edge, a dark seam and then brass trim at the outer; `rim`, a brass
    wall, round the rim; dark red where it faces the axle."""
    a, hh, b = frame.local(where)
    ux, _, uz = sh.turned((1, 0, 0), angle)
    out = a * ux + b * uz
    if face in ("top", "bottom"):
        t = 2 + px.tiles(a, b, seed, tw=3, th=2, p=0.35)
        t = np.where(out < r_in + 1, 1, t)
        t = np.where((out >= r_out - 3) & (out < r_out - 2), 0, t)
        img = px.image(boards, t)
        trim = out >= r_out - 2
        img[trim, :3] = BRASS.map(np.where(out >= r_out - 1, 4, 3))[trim]
        return img
    if face == "right":
        return rim(face, w, h, where)
    t = np.full((h, w), 1)
    t[0, :] = 2
    t[-1, :] = 0
    return px.image(boards, t)


@painter
def clamp_paint(face, w, h, seed, ramp=STEEL):
    """A clamp: a chunky steel block lit along its upper edges, a bolt through the middle of the
    faces across the axle."""
    t = np.full((h, w), 2)
    t[0, :], t[:, 0] = 3, 3
    t[-1, :], t[:, -1] = 1, 1
    img = px.image(ramp, t)
    if face in ("top", "bottom") and w >= 3 and h >= 3:
        x0, y0 = (w - 3) // 2, (h - 3) // 2
        for (i, j), colour in bolt_pattern(ramp).items():
            img[y0 + j, x0 + i, :3] = colour
    return img


def water_wheel_model(boards=RED) -> Model:
    """A one-block paddle wheel. Each brass cap runs just inside the channel wall."""
    r_in, r_out = WHEEL_SHROUD
    y_in, y_out = WHEEL_SHROUD_Y
    # The boards meet at the paddles; each is long enough to reach the next at the outer edge.
    board_len = math.ceil(2 * r_out * math.tan(math.radians(180 / WHEEL_PADDLES)))
    arm = spoke_paint()
    clamp = clamp_paint()
    # The arms run into the shroud, their ends hidden in its boards.
    arm_len = 2 * math.floor(math.sqrt(((r_in + r_out) / 2) ** 2 - WHEEL_ARM**2))
    plate = sh.rounded(WHEEL_PLATE, WHEEL_PLATE, (2, 1))
    k = WHEEL_ARM
    plate_face = brass_face(Outline(plate, ROTOR, hole=hole_of(WHEEL_PLATE, SHAFT)), bolts=[])
    hub = sh.disc(PADDLE_HUB)
    parts = [
        *shaft_parts(shadows=((y_out + 0.5, 1), (-y_out - 1.5, 0))),
        # The hub runs into the plates, which hide its ends.
        *sh.slab("Hub", hub, -y_in - 1, y_in + 1, {"*": brass_wall(ROTOR, -y_in - 1, y_in + 1, tone=1)}, top=False, bottom=False),
    ]
    for side, sign in (("A", 1), ("B", -1)):
        y = sign * (y_in + y_out) / 2
        s0, s1 = sorted((sign * y_in, sign * y_out))
        rim = brass_wall(ROTOR, s0, s1, tone=2)
        p0, p1 = sorted((sign * (y_in - 0.5), sign * (y_out + 0.5)))
        parts += sh.slab(f"Plate_{side}", plate, p0, p1, {"top": plate_face, "bottom": plate_face, "*": brass_wall(ROTOR, p0, p1, tone=2)})
        for j, (along, off) in enumerate((("x", k), ("x", -k), ("z", k), ("z", -k))):
            # Set half a texel into the shroud's faces, so theirs never meet its boards' in a plane.
            size = (arm_len, y_out - y_in - 1, 4) if along == "x" else (4, y_out - y_in - 1, arm_len)
            pos = (0, y, off) if along == "x" else (off, y - sign * .2, 0)
            parts.append(Box(f"Arm_{side}_{j}", pos=pos, size=size, paint=arm, faces=("front", "back", "top", "bottom") if along == "x" else ("left", "right", "top", "bottom")))
        for n in range(WHEEL_PADDLES):
            a = 180 / WHEEL_PADDLES + 360 * n / WHEEL_PADDLES
            # Neighbouring boards overlap at their ends: every other one a little thinner, so no
            # two faces lie in one plane.
            thin = 2 * PROUD if n % 2 else 0
            parts.append(Box(f"Board_{side}_{n}", pos=sh.turned(((r_in + r_out) / 2, y, 0), a), rot=quat("y", a),
                             size=(r_out - r_in, y_out - y_in - thin, board_len - thin), paint=shroud_paint(ROTOR, a, r_in, r_out, rim, boards)))
        for n in range(WHEEL_PADDLES):
            a = 360 * n / WHEEL_PADDLES
            parts.append(Box(f"Clamp_{side}_{n}", pos=sh.turned((r_out, y, 0), a), rot=quat("y", a), size=(5, y_out - y_in + 2, 5), paint=clamp))
    paddle = paddle_paint(ROTOR, WHEEL_PADDLE[1] - 3, boards)
    for n in range(WHEEL_PADDLES):
        a = 360 * n / WHEEL_PADDLES
        r0, r1 = WHEEL_PADDLE
        parts.append(Box(f"Paddle_{n}", pos=sh.turned(((r0 + r1) / 2, 0, 0), a), rot=quat("y", a), size=(r1 - r0, WHEEL_PADDLE_W, 3), paint=paddle))
    return Model([rotor(*parts)])


@spatial
def stress_dial_face(face, w, h, where, seed, frame, radius, levels=DIAL_TICKS):
    """A stress gauge's ivory face: a band round its scale, emerald for a light load, amber past
    half its capacity and red past three quarters, with a dark tick for every other reading. Shaded
    and lit as dial_face. No numbers."""
    a, _, b = frame.local(where)
    x, y = a, -b
    r = np.hypot(x, y)
    t = np.full(r.shape, 2)
    t = np.where((r >= radius - 1) & (y - x > 1), 1, t)
    t = np.where((r >= radius - 1) & (y - x < -3), 3, t)
    gleam = (r > radius - 4.5) & (r < radius - 3.5) & (y - x > radius * 0.75)
    t = np.where(gleam, 3, t)
    img = px.image(IVORY, t)
    along = (225.0 - np.degrees(np.arctan2(y, x))) % 360
    level = along / GAUGE_SWEEP * levels
    band = (r >= radius - 2.6) & (r < radius - 1.2) & (along <= GAUGE_SWEEP + 6)
    img[band & (level < levels / 2), :3] = EMERALD(1)
    img[band & (level >= levels / 2) & (level < levels * 3 / 4), :3] = AMBER(1)
    img[band & (level >= levels * 3 / 4), :3] = RED(2)
    for k in range(0, levels + 1, 2):
        ang = math.radians(225.0 - GAUGE_SWEEP * k / levels)
        rr = radius - 3.5
        stamp(img, x, y, int(math.floor(rr * math.cos(ang))), int(math.floor(rr * math.sin(ang))), {(0, 0): GRAPHITE(0)})
    return img


# --- 0.2: the millstone and the chute ----------------------------------------------------------


def furrows(a, b):
    """Which texels of a millstone's face lie in a furrow (0), on its lit edge (1) or on the land
    between (2): three parallel lines in each quarter, each quarter turned a quarter from the last,
    as millstones are dressed."""
    v = np.select([(a > 0) & (b >= 0), (a <= 0) & (b > 0), (a < 0) & (b <= 0)], [b, -a, -b], default=a)
    return np.floor(v + 1e-6).astype(int) % 3


@spatial
def stone_top(face, w, h, where, seed, outline, eye):
    """A millstone seen from above: stone in chips a tone apart, cut by its furrows, with a dark
    eye in the middle."""
    e, _, a, _, b = outline.at(where)
    line = furrows(a, b)
    t = 2 + px.tiles(a, b, seed, tw=2, th=2, p=0.45, up=0.5)
    t = np.where(e == 0, np.maximum(t, 3), t)
    t = np.where(line == 1, np.maximum(t, 3), t)
    t = np.where(line == 0, 0, t)
    img = px.image(STEEL, t)
    img[np.hypot(a, b) < eye, :3] = GRAPHITE(0)
    return img


@spatial
def stone_wall(face, w, h, where, seed, frame, y0, y1):
    """A millstone's side: chipped stone, lit along its upper edge, where its furrows run out."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    t = 2 + px.tiles(u, hh, seed, tw=2, th=2, p=0.5, up=0.35)
    t = np.where(row == 0, 3, t)
    t = np.where((furrows(a, b) == 0) & (row <= 1), 0, t)
    t = np.where(row >= int(round(y1 - y0)) - 1, 0, t)
    return px.image(STEEL, t)


@spatial
def tyre_wall(face, w, h, where, seed, frame, y0, y1, rivets=8):
    """The brass tyre round a millstone, with a steel rivet at every eighth of its way round: they
    show it turning."""
    a, hh, b = frame.local(where)
    row = _row(hh, y1)
    t = 2 + px.tiles(wall_u(face, a, b), np.zeros_like(a), seed, tw=2, th=4, p=0.4, up=0.6)
    t = np.where(row == 0, np.minimum(t + 1, 4), np.where(row == int(round(y1 - y0)) - 1, 1, t))
    img = px.image(BRASS, t)
    pitch = 360 / rivets
    ang = np.degrees(np.arctan2(-b, a)) % 360
    off = np.abs(((ang + pitch / 2) % pitch) - pitch / 2)
    img[off < 4, :3] = STEEL.map(np.where(row == 0, 4, 1))[off < 4]
    return img


@spatial
def pan_top(face, w, h, where, seed, outline, lip):
    """The pan a millstone turns in: a brass lip `lip` texels wide, lit on its upper left, round a
    dark recess."""
    e, _, a, _, b = outline.at(where)
    t = 3 + px.tiles(a, b, seed, tw=2, th=2, p=0.45, up=0.35)
    t = np.where((e == 0) & (a + b < 0.5), 4, np.where((e == 0) & (a + b > 0.5), 2, t))
    img = px.image(BRASS, t)
    img[e == lip, :3] = GRAPHITE(1)
    img[e > lip, :3] = GRAPHITE(0)
    return img


def millstone_model() -> Model:
    """The millstone: a cobalt drum bolted in brass on a round steel plinth. Round its middle turns
    a brass gear the size of a cogwheel's, for a cogwheel beside it to drive; above, in a brass-
    lipped pan, its stone turns with it, dressed with furrows and bound in a brass tyre, with a
    brass eye for grain to fall into."""
    blue = COBALT
    plinth, drum, gear = sh.disc(30), sh.disc(28), sh.disc(COG_RIM)
    pan, lip = sh.disc(26), sh.disc(28)
    stone, tyre, eye = sh.disc(20), sh.disc(22), sh.disc(8)
    rim_face = brass_face(Outline(gear, ROTOR))
    neck = graphite_wall(MODEL, 10, 22)
    bolted = plate()
    tyre_face = brass_face(Outline(tyre, ROTOR))

    @spatial
    def eye_top(face, w, h, where, seed):
        """The stone's eye: a brass ring round the dark hole grain falls into, a cross spanning it."""
        a, _, b = ROTOR.local(where)
        r = np.hypot(a, b)
        t = ring_glints(np.full(r.shape, 3), a, b, r > 3, seed, 4, share=0.5)
        img = px.image(BRASS, t)
        img[r < 2.9, :3] = GRAPHITE(0)
        img[(r < 2.9) & ((np.abs(a) < 1) | (np.abs(b) < 1)), :3] = BRASS(2)
        return img

    return Model(
        [
            *sh.slab("Plinth", plinth, 0, 2, {"top": plinth_top(Outline(plinth)), "bottom": plinth_top(Outline(plinth)), "*": steel_wall(MODEL, 0, 2)}),
            *sh.slab("Drum", drum, 2, 11, {"top": enamel_top(blue, Outline(drum), shade=lambda a, b: np.hypot(a, b) < 13), "*": enamel_wall(blue, MODEL, 2, 11, shaded_top=False)}, bottom=False),
            *[Box(f"Plate_{i}", pos=(sx * 14.5, 6, sz * 14.5), size=(1 if sx else 10, 5, 1 if sz else 10), paint=bolted) for i, (sx, sz) in enumerate(((0, 1), (0, -1), (1, 0), (-1, 0)))],
            # Seen only through the gaps above and below the gear: what its turning parts hang on.
            Box("Neck", pos=(0, 16, 0), size=(18, 12, 18), paint=neck, faces=SIDES),
            Box("Neck_X", pos=(0, 16, 0), size=(22, 12, 8), paint=neck, faces=SIDES),
            Box("Neck_Z", pos=(0, 16, 0), size=(8, 12, 22), paint=neck, faces=SIDES),
            *sh.slab("Pan", pan, 21, 25, {"bottom": enamel_top(blue, Outline(pan)), "*": enamel_wall(blue, MODEL, 21, 25, shaded_top=False)}, top=False),
            *sh.slab("Lip", lip, 25, 26, {"top": pan_top(Outline(lip), 2), "bottom": brass_face(Outline(lip, hole=hole_of(28, pan)), lit=True), "*": brass_wall(MODEL, 25, 26, tone=1)}),
            rotor(
                *sh.slab("Rim", gear, -4, 4, {"top": rim_face, "bottom": rim_face, "*": brass_wall(ROTOR, -4, 4, tone=1)}),
                *sh.teeth("Tooth", COG_TEETH, COG_TOOTH, TEETH),
                *sh.slab("Stone", stone, 10, 15, {"top": stone_top(Outline(stone, ROTOR), 3), "*": stone_wall(ROTOR, 10, 15)}, bottom=False),
                *sh.slab("Tyre", tyre, 11, 13, {"top": tyre_face, "bottom": tyre_face, "*": tyre_wall(ROTOR, 11, 13)}),
                *sh.slab("Eye", eye, 15, 16, {"top": eye_top(), "*": brass_wall(ROTOR, 15, 16, tone=2)}, bottom=False),
            ),
        ]
    )


@spatial
def pipe_wall(face, w, h, where, seed, frame, y0, y1, half):
    """The side of a square steel pipe: brushed along its length, a highlight down each side, dark
    at its stepped corners and in the shadow at its top."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    col = np.floor(u + 1e-6).astype(int)
    t = 2 + px.tiles(hh, u, seed, tw=4, th=1, p=0.5, up=0.4)
    t = np.where(col == -4, 4, np.where(col == -3, np.maximum(t, 3), t))
    t = np.where(col >= half - 4, np.minimum(t, 1), t)
    t = np.where((np.abs(a) > half - 1.01) & (np.abs(b) > half - 2.01) | (np.abs(b) > half - 1.01) & (np.abs(a) > half - 2.01), 1, t)
    t = np.where(row == 0, 0, np.where(row == 1, np.minimum(t, 1), t))
    return px.image(STEEL, t)


def chute_model() -> Model:
    """The chute: a square steel pipe flanged in brass, opening at its top into a red enamel funnel
    with a riveted brass rim, its mouth dark. Stacked, each chute's pipe drops into the next one's
    funnel."""
    red = RED
    pipe, flange = sh.rounded(18, 18, (2, 1)), sh.rounded(20, 20, (2, 1))
    funnel, mouth, rim = sh.rounded(26, 26, (2, 1)), sh.square_ring(26, 20, (2, 1)), sh.square_ring(28, 20, (2, 1))
    y_neck, y_floor, y_rim = 16, 23, 29

    def decorate(img, face, w, h):
        """Rivets at the corners of the funnel's plates, each plate in two boxes, one over the other."""
        if w == 20:
            for x in (1, w - 3):
                px.rivet(img, x, 2 if h == y_rim - y_floor else h - 4)

    enamel = enamel_wall(red, MODEL, y_neck, y_rim, corner=(10, 10), decorate=decorate)

    @spatial
    def mouth_wall(face, w, h, where, seed):
        """The funnel's wall round its mouth: enamel outside, dark inside."""
        a, hh, b = MODEL.local(where)
        img = enamel(face, w, h, where)
        inner = np.maximum(np.abs(a), np.abs(b)) < 10.01
        t = np.where(px.hash2(np.floor(a + b).astype(int), np.floor(hh).astype(int), seed) < 0.25, 2, 1)
        dark = px.image(GRAPHITE, t)
        img[inner] = dark[inner]
        return img

    @spatial
    def mouth_floor(face, w, h, where, seed):
        """The bottom of the funnel, stepping down to the dark pipe."""
        a, _, b = MODEL.local(where)
        d = np.maximum(np.abs(a), np.abs(b))
        img = px.image(STEEL, np.where(d > 9, 0, 1))
        img[d < 8, :3] = GRAPHITE(2)
        img[d < 7, :3] = GRAPHITE(1)
        img[d < 6, :3] = GRAPHITE(0)
        return img

    @spatial
    def pipe_end(face, w, h, where, seed):
        """The pipe's open end seen from below: a steel edge round the dark inside."""
        a, _, b = MODEL.local(where)
        d = np.maximum(np.abs(a), np.abs(b))
        img = px.image(BRASS, np.where(d > 9, 2, 3))
        img[d < 8, :3] = STEEL(1)
        img[d < 7, :3] = GRAPHITE(0)
        return img

    rim_rivets = [(sx * 12 - 1, sz * 12 - 1) for sx in (-1, 1) for sz in (-1, 1)]
    flange_face = brass_face(Outline(flange, hole=hole_of(20, pipe)), lit=True)
    return Model(
        [
            *sh.slab("Flange", flange, 0, 3, {"top": flange_face, "bottom": pipe_end(), "*": brass_wall(MODEL, 0, 3, tone=2)}),
            *sh.slab("Pipe", pipe, 3, y_neck, {"*": pipe_wall(MODEL, 3, y_neck, 9)}, top=False, bottom=False),
            *sh.slab("Collar", flange, 13, y_neck, {"bottom": flange_face, "*": brass_wall(MODEL, 13, y_neck, tone=2)}, top=False),
            *sh.slab("Funnel", funnel, y_neck, y_floor, {"top": mouth_floor(), "bottom": enamel_top(red, Outline(funnel)), "*": enamel}),
            *sh.slab("Mouth", mouth, y_floor, y_rim, {"*": mouth_wall()}, top=False, bottom=False),
            *sh.slab("Rim", rim, y_rim, 32, {"top": brass_face(Outline(rim, hole=hole_of(28, np.ones((20, 20), bool))), lit=True, lip=1, rivets=rim_rivets), "bottom": brass_face(Outline(rim)), "*": brass_wall(MODEL, y_rim, 32, tone=2)}),
        ]
    )


# The press's frame, and how a part on its shaft lies, which runs level through it.
AXLE = Frame((0, 16, 0), sh.FACING["+X"])
PRESS_SEEDS = 1200
PLATE_SEEDS = 1300
# How far its ram comes down: to just above the top of a depot two blocks under it.
PRESS_REACH = 37
# Its strokes, as KineticAnimation has them: the turns its shaft makes before the first, how many
# frames apart they are, and how many each takes (96 at 60 a turn are the Stroke, 1.6, in its item).
STROKE_IDLE_TURNS = 20
STROKE_SPAN = 121
STROKE_FRAMES = 96
DEPOT_TOP = 25
POST_AT = (9, 10.5)


@spatial
def rack_wall(face, w, h, where, seed, frame):
    """The press's ram: a steel bar, cut into teeth front and back, which show how far down it is."""
    a, hh, b = frame.local(where)
    y = np.floor(hh + 1e-6).astype(int)
    col = np.floor(wall_u(face, a, b) + 1e-6).astype(int)
    v = px.hash2(col, np.floor_divide(y + (px.hash2(col, 7, seed) * 12).astype(int), 12), seed)
    t = np.where(v < 0.35, 1, np.where(v < 0.85, 2, 3))
    t = np.where((np.abs(a) > 2.99) & (np.abs(b) > 2.99), 0, t)
    img = px.image(STEEL, t)
    teeth = (np.abs(b) > 2.99) & (np.abs(a) < 3)
    img[teeth & (y % 4 == 0), :3] = GRAPHITE(1)
    img[teeth & (y % 4 == 3), :3] = STEEL(4)
    img[teeth & (y % 4 == 1), :3] = STEEL(1)
    return img


def axle_gear(tag: str, y0: float, y1: float) -> list[Box]:
    """A gear on the shaft that runs through a machine, from y0 to y1 along it."""
    plate_d, teeth, reach = 16, 8, 2
    mask = around(plate_d, SHAFT)
    face = gear_face(Outline(sh.disc(plate_d), AXLE, hole=hole_of(plate_d, SHAFT)), 5, 0, rim_w=3)
    wall = brass_wall(AXLE, y0, y1, tone=1)
    return [
        *sh.slab(f"Gear_{tag}", mask, y0 - PROUD, y1 + PROUD, {"top": face, "bottom": face, "*": wall}),
        *sh.bars(f"Gear_{tag}_Tooth", teeth, plate_d / 2 + reach, 3, y1 - y0, TOOTH_BARS, y=(y0 + y1) / 2),
    ]


def press_model() -> Model:
    """The press: a beam of red enamel with brass blocks on its corners, open at its front and back,
    where its ram goes by: a toothed steel bar under a red cap, with a brass crosshead and a steel
    die at its foot. Its shaft runs through it, with a brass gear on it at each side."""
    low, high, slot = 10, 25, (12, 23)
    base, case, lid = sh.rounded(26, 30, (2, 1)), sh.rounded(24, 28, (2, 1)), sh.rounded(26, 30, (2, 1))
    sides = case.copy()
    sides[6:18, :] = False
    collar, cap, block_ = sh.disc(16), sh.disc(10), sh.rounded(5, 5, (1,))
    crosshead, die = sh.rounded(14, 14, (2, 1)), sh.rounded(12, 12, (2, 1))
    enamel = enamel_wall(RED, MODEL, low, high, streak=False)

    @spatial
    def wall(face, w, h, where, seed):
        """The beam's walls: enamel outside, dark in the slot."""
        a, hh, b = MODEL.local(where)
        img = enamel(face, w, h, where)
        inner = (np.abs(a) < 6.01) & (np.abs(b) < 13.99)
        t = np.where(px.hash2(np.floor(b).astype(int), np.floor(hh).astype(int), seed) < 0.3, 1, 0)
        img[inner] = px.image(GRAPHITE, t)[inner]
        return img

    @spatial
    def ledge(face, w, h, where, seed):
        """The floor and the ceiling of the slot: steel at its lip, dark inside."""
        _, _, b = MODEL.local(where)
        img = px.image(GRAPHITE, np.where(np.abs(b) > 9, 1, 0))
        img[np.abs(b) > 12, :3] = STEEL(2 if face == "top" else 0)
        return img

    trim = plain(BRASS, tone=3, light=1, dark=1)
    frame = []
    for tag, z in (("F", 14), ("B", -14)):
        for side, x in (("L", -6.6), ("R", 6.6)):
            frame.append(Box(f"Trim_{tag}_{side}", pos=(x, 17.5, z), size=(1, 13, 1), paint=trim))
        for end, y in (("Top", 23.6), ("Foot", 11.4)):
            frame.append(Box(f"Trim_{tag}_{end}", pos=(0, y, z), size=(12, 1, 1), paint=trim))

    end = bar_end(AXLE)
    stubs = {"top": end, "bottom": end, "*": shaft_wall(AXLE, shadows=((13, 1), (-14, 1)))}
    turning = [
        *sh.slab("Shaft_R", SHAFT, 12, 16, stubs, bottom=False),
        *sh.slab("Shaft_L", SHAFT, -16, -12, stubs, top=False),
        *axle_gear("R", 13.2, 15),
        *axle_gear("L", -15, -13.2),
    ]
    ram = [
        *sh.slab("Bar", SHAFT, 7, 48, {"*": rack_wall(MODEL)}, top=False, bottom=False),
        *sh.slab("Cap_Ring", sh.disc(10), 48, 49, {"bottom": UNDERSIDE, "*": brass_wall(MODEL, 48, 49, tone=3)}, top=False),
        *sh.slab("Cap", cap, 49, 53, {"top": enamel_top(RED, Outline(cap)), "*": enamel_wall(RED, MODEL, 49, 53, shaded_top=False, streak=False)}, bottom=False),
        *sh.slab("Crosshead", crosshead, 4, 7, {"top": brass_face(Outline(crosshead, hole=hole_of(14, SHAFT)), lit=True), "bottom": UNDERSIDE, "*": brass_wall(MODEL, 4, 7, tone=3)}),
        *sh.slab("Die", die, 0, 4, {"bottom": plinth_top(Outline(die)), "*": steel_wall(MODEL, 0, 4)}, top=False),
    ]
    blocks = []
    for i, (sx, sz) in enumerate(CORNERS):
        at = (sx * 9.5, sz * 11.5)
        lie = Frame((at[0], 0, at[1]))
        blocks += sh.slab(f"Block_{i}", block_, high + 3, high + 6, {"top": brass_face(Outline(block_, lie), lit=True), "*": brass_wall(lie, high + 3, high + 6, tone=2)}, centre=at, bottom=False)
    return Model(
        [
            *sh.slab("Base", base, low - 2, low, {"top": plinth_top(Outline(base)), "bottom": plinth_top(Outline(base)), "*": steel_wall(MODEL, low - 2, low)}),
            *sh.slab("Case_Low", case, low, slot[0], {"top": ledge(), "*": wall()}, bottom=False),
            *sh.slab("Case", sides, *slot, {"*": wall()}, top=False, bottom=False),
            *sh.slab("Case_High", case, slot[1], high, {"bottom": ledge(), "*": wall()}, top=False),
            *sh.slab("Lid", lid, high, high + 3, {"top": enamel_top(RED, Outline(lid, hole=hole_of_box(26, 30, 16, 16))), "bottom": plain(RED, tone=0, light=0, dark=0), "*": enamel_wall(RED, MODEL, high, high + 3, shaded_top=False, streak=False)}),
            *sh.slab("Collar", collar, high + 3, high + 5, {"top": pan_top(Outline(collar), 2), "*": brass_wall(MODEL, high + 3, high + 5, tone=2)}, bottom=False),
            *blocks,
            *frame,
            sh.standing(anim.ROTOR, (0, 16, 0), "+X", turning, spin=anim.ROTOR),
            Node("Ram", children=ram),
        ]
    )


def hole_of_box(w: int, d: int, hole_w: int, hole_d: int) -> np.ndarray:
    """A hole_w x hole_d rectangle in the middle of a w x d mask."""
    m = np.zeros((w, d), dtype=bool)
    i, j = (w - hole_w) // 2, (d - hole_d) // 2
    m[i : i + hole_w, j : j + hole_d] = True
    return m


def press_stroke() -> list[tuple[int, tuple]]:
    """Where the press's ram is as it strikes: faster and faster down for the first half of its
    stroke, held there till two thirds of it are gone, and steadily up again."""
    hit, rise = STROKE_FRAMES // 2, STROKE_FRAMES * 2 // 3
    falls = [(t, (0, -PRESS_REACH * (t / hit) ** 3, 0)) for t in (0, 12, 18, 23, 28, 32, 36, 39, 42, 45, 48)]
    return [(0, (0, 0, 0)), *falls[1:], (rise, (0, -PRESS_REACH, 0)), (STROKE_FRAMES, (0, 0, 0))]


def depot_model(posts: bool = False) -> Model:
    """The depot: a steel-topped stand of red enamel, trimmed in brass, with a brass lip round its
    top. With `posts`, four steel columns in brass collars stand on it, up to the machine over it."""
    red = RED
    top = DEPOT_TOP
    body, band, table, lip = sh.rounded(26, 26, (2, 1)), sh.rounded(28, 28, (2, 1)), sh.rounded(30, 30, (2, 1)), sh.square_ring(30, 28, (2, 1))
    boss, stud = sh.disc(12), sh.disc(6)
    edge = Outline(table)

    @spatial
    def bed(face, w, h, where, seed):
        """Its top: brushed steel, dark under the lip, round the square plate that things are pressed
        on, with a bolt in each corner."""
        e, _, a, _, b = edge.at(where)
        d = np.maximum(np.abs(a), np.abs(b))
        t = 2 + px.tiles(a, b, seed, tw=4, th=2, p=0.45, up=0.35)
        t = np.where(e <= 1, 0, t)
        t = np.where((d > 7) & (d < 8), 0, t)
        inside = d < 7
        t = np.where(inside, 1 + px.tiles(a, b, seed + 1, tw=3, th=3, p=0.4, up=0.5), t)
        t = np.where((d > 6) & inside, np.where(a + b < 0, 0, 3), t)
        img = px.image(STEEL, t)
        for ba in (-11, 8):
            for bb in (-11, 8):
                stamp(img, a, b, ba, bb, bolt_pattern())
        return img

    parts = [
        *plinth_parts(y1=3),
        *feet_parts(at=12.5, y0=3),
        *sh.slab("Body", body, 3, 18, {"*": enamel_wall(red, MODEL, 3, 18, corner=(10, 10))}, top=False, bottom=False),
        *sh.slab("Band", band, 18, 20, {"top": brass_face(Outline(band), lit=True), "bottom": brass_face(Outline(band, hole=hole_of(28, body)), lit=True), "*": brass_wall(MODEL, 18, 20, tone=2)}, top=False),
        *sh.slab("Table", table, 20, top, {"top": bed(), "bottom": plinth_top(Outline(table)), "*": steel_wall(MODEL, 20, top, dark=False)}),
        *sh.slab("Lip", lip, top, top + 1, {"top": brass_face(Outline(lip), lit=True), "*": brass_wall(MODEL, top, top + 1, tone=2)}, bottom=False),
    ]
    slats = (plain(STEEL, tone=2, light=2, dark=2), plain(STEEL, tone=2, light=2, dark=2), plain(BRASS, tone=3, light=1, dark=2))
    for tag, z in (("F", 1), ("B", -1)):
        for i, (y, out, slat) in enumerate(zip((6, 10, 14), (2, 2, 2), slats)):
            parts.append(Box(f"Slat_{tag}_{i}", pos=(0, y, z * (13 + out / 2)), size=(14, 2, out), paint=slat))
    for tag, (facing, _) in SIDE_GEARS.items():
        at = (13 if tag == "Right" else -13, 10.5, 0)
        lie = Frame(at, sh.FACING[facing])
        parts.append(
            sh.standing(
                f"Boss_{tag}",
                at,
                facing,
                [
                    *sh.slab("Boss", boss, 0, 1, {"top": brass_face(Outline(boss, lie, hole=hole_of(12, stud)), lip=1), "*": brass_wall(lie, 0, 1)}, bottom=False),
                    *sh.slab("Stud", stud, 1, 2, {"top": hub_face(Outline(stud, lie)), "*": brass_wall(lie, 1, 2)}, bottom=False),
                ],
            )
        )
    if posts:
        column, collar = sh.rounded(6, 6, (1,)), sh.rounded(8, 8, (1,))
        under = 2 * 32 + 8  # the bottom of the machine over it
        for i, (sx, sz) in enumerate(CORNERS):
            at = (sx * POST_AT[0], sz * POST_AT[1])
            lie = Frame((at[0], 0, at[1]))
            ring = Outline(collar, lie, hole=hole_of(8, column))
            for tag, y0, y1 in (("Low", top, top + 8), ("High", under - 6, under)):
                parts += sh.slab(f"Collar_{tag}_{i}", collar, y0, y1, {"top": brass_face(ring, lit=True), "bottom": brass_face(ring, lit=True), "*": brass_wall(lie, y0, y1, tone=2)}, centre=at, bottom=tag == "High")
            parts += sh.slab(f"Column_{i}", column, top + 8, under - 6, {"*": shaft_wall(lie, half=3)}, centre=at, top=False, bottom=False)
    return Model(parts)


# The metals that a press flattens the bars of.
PLATES = ("Bronze", "Copper", "Gold", "Iron")


@spatial
def sheet_paint(face, w, h, where, seed, ramp, outline):
    """Pressed metal: smooth, with a gleam across it, and lit along its upper left edges."""
    if face not in ("top", "bottom"):
        t = np.full((h, w), 1)
        t[0, :] = 3
        return px.image(ramp, t)
    e, _, a, _, b = outline.at(where)
    t = 2 + px.tiles(a, b, seed, tw=4, th=3, p=0.3, up=0.3)
    across = np.floor(a - b + 1e-6)
    t = np.where((across >= -1) & (across <= 2), 3, t)
    t = np.where((across >= 4) & (across <= 5), 3, t)
    t = np.where((e > 0) & (across >= 0) & (across <= 1), 4, t)
    t = np.where(e == 0, np.where(a + b < 0.5, 4, 1), t)
    return px.image(ramp, t)


@spatial
def rib_paint(face, w, h, where, seed, ramp, outline):
    """The raised edge pressed into a plate."""
    if face != "top":
        t = np.full((h, w), 1)
        return px.image(ramp, t)
    _, _, a, _, b = outline.at(where)
    t = np.where(a + b < 0.5, 4, 3)
    inner = np.maximum(np.abs(a), np.abs(b)) < 8
    t = np.where(inner, np.where(a + b < 0.5, 2, 3), t)
    return px.image(ramp, t)


def plate_model(ramp) -> Model:
    """A plate of pressed metal, as an item."""
    sheet, rib = sh.rounded(24, 24, (2, 1)), sh.square_ring(18, 14, (1,))
    return Model(
        [
            *sh.slab("Sheet", sheet, 0, 2, sheet_paint(ramp, Outline(sheet))),
            *sh.slab("Rib", rib, 2, 3, rib_paint(ramp, Outline(rib)), bottom=False),
        ]
    )


def build_plates() -> None:
    """The plates: all of one model, painted each its own metal."""
    folder = KINETIC / "Common/Items/Infinite"
    made, _made[0] = _made[0], 0
    for metal_name in PLATES:
        _made[0] = PLATE_SEEDS
        ramp = px.METALS[metal_name]
        model = plate_model(ramp)
        model.pack()
        write_report(f"Plate_{metal_name}", model, (ramp,))
        model.save(folder / "Plate.blockymodel", folder / f"Plate_{metal_name}.png")
        save_png(render_icon(model, pitch=48, margin=0.06), KINETIC / f"Common/Icons/ItemsGenerated/Kinetic_Plate_{metal_name}.png")
    _made[0] = made


def build_press() -> None:
    """The press, and the depot it works over."""
    ramps = px.KINETIC
    made, _made[0] = _made[0], PRESS_SEEDS
    press = press_model()
    down = {"Ram": (0, -PRESS_REACH, 0)}
    block(KINETIC, "Kinetic", "Press", "Kinetic_Press", press, [((-16, 8, -15), (16, 32, 15)), ((-7, 0, -7), (7, 8, 7))], ramps, poses=[down, *spin_poses({anim.ROTOR: ("x", 1)})])
    for reverse in (False, True):
        spin = anim.striking("Ram", press_stroke(), "x", STROKE_IDLE_TURNS, STROKE_SPAN, reverse)
        write_small_json(KINETIC / f"Common/Blocks/Infinite/Kinetic/Press_Spin{'_Reverse' if reverse else ''}.blockyanim", spin)
    stand = ((-15, 0, -15), (15, DEPOT_TOP + 1, 15))
    _made[0] = PRESS_SEEDS + 50
    block(KINETIC, "Kinetic", "Depot", "Kinetic_Depot", depot_model(), [stand], ramps)
    _made[0] = PRESS_SEEDS + 50
    block(KINETIC, "Kinetic", "Depot_Posts", None, depot_model(posts=True), None, ramps)
    _made[0] = made
    save_png(smoke_picture(), KINETIC / "Common/Particles/Textures/Infinite/Kinetic_Smoke.png")
    save_png(bits_picture(SPARKS), KINETIC / "Common/Particles/Textures/Infinite/Kinetic_Sparks.png")


# --- the belt ------------------------------------------------------------------------------------

BELT_SEEDS = 1400
# A belt's rubber runs BELT_R above and below the line its shafts lie on, and round its ends in
# three flat stretches: two on the slant, with an upright one between.
BELT_R, BELT_W = 9, 22
NOSE_AT = 8.479  # how far past its last shaft it starts to go round
NOSE_SLANT = 7.9 * math.sqrt(0.5)
NOSE = NOSE_AT + NOSE_SLANT  # and how far it comes out
# Its pattern repeats itself every so many texels, and five of those go by each turn of its shafts:
# a turn moves a belt two blocks and a half. On a slope each is a texel shorter, so that a whole
# number of them goes into a block there too.
LEVEL, SLANT = 16, 15
REPEATS = 5
SLOPE_RUN = 32 * math.sqrt(2)  # how long a block's share of a slope is
BEND = BELT_R * math.tan(math.radians(22.5))  # where the rubber bends between level and slope
BELT_LEVEL = Frame((0, 16, 0))
BELT_SLOPE = Frame((0, 16, 0), quat("x", -45))
BELT_SIDES = (("R", 1, "+X"), ("L", -1, "-X"))

_rubber: dict[tuple, object] = {}
BELT_SURFACE = GRAPHITE


def rubber(start: float, period: int):
    """A belt's rubber: dark, with a cleat across it twice each repeat, the first the lighter one.
    `start` is how far on the top of the face is, of what the belt brings past."""
    start = int(round(start)) % period

    def paint(face, w, h):
        u, v = px.grid(w, h)
        phase = (start + v) % period
        second = phase >= 8
        row = np.where(second, phase - 8, phase)
        t = 1 + px.tiles(u, row, BELT_SEEDS + 1 + second, tw=4, th=2, p=0.45, up=0.4)
        worn = px.hash2(u // 3, second, BELT_SEEDS) < 0.28
        t = np.where(row == 0, np.where(second, 3, 4) - worn, t)
        t = np.where(row == 1, np.where(second, 2, 3), t)
        t = np.where(row == 2, 0, t)
        t = np.where((u == 1) | (u == w - 2), np.minimum(t, 2), t)
        t = np.where((u == 0) | (u == w - 1), 0, t)
        return px.image(BELT_SURFACE, t)

    return _rubber.setdefault((start, period), paint)


def belt_sheet(name: str, start, end, at: float, period: int = LEVEL) -> Box:
    """A flat stretch of a belt, from one place to another the way it runs: (z, y) of each, from the
    line of the shafts. `at` is how far on it starts, of what the belt brings past."""
    (z0, y0), (z1, y1) = start, end
    turn = math.degrees(math.atan2(y0 - y1, z1 - z0))
    ny, nz = math.cos(math.radians(turn)), math.sin(math.radians(turn))
    return Box(
        name,
        pos=(0, (y0 + y1) / 2 - ny / 2, (z0 + z1) / 2 - nz / 2),
        rot=quat("x", turn),
        size=(BELT_W, 1, math.hypot(z1 - z0, y1 - y0)),
        paint=rubber(at, period),
        faces=("top",),
        double_sided=True,
        slides=period,
    )


@spatial
def rail_paint(face, w, h, where, seed, frame, pitch):
    """The steel rail along a belt, in lengths of half a block: pale, and lit along its outer edge."""
    a, hh, b = frame.local(where)
    t = 3 + px.tiles(b, a, seed, tw=4, th=2, p=0.4, up=0.3)
    if face == "top":
        t = np.where(np.abs(a) > 13, 4, np.where(np.abs(a) < 12, 2, t))
    elif face == "bottom":
        t = np.full(t.shape, 1)
    else:
        row = np.floor(10 - hh + 1e-6).astype(int)
        t = np.where(row == 0, 4, np.where(row == 1, 2, 1))
    along = np.floor(b + 1e-6).astype(int) % pitch
    t = np.where(along == 0, 1, np.where(along == 1, np.minimum(t + 1, 4), t))
    return px.image(STEEL, t)


@spatial
def belt_panel(face, w, h, where, seed, frame, slot):
    """The dark panel along a belt's side: in the shadow of its rail, with slots from slot[0] to
    slot[1] either side of its roller, each with a steel rod in it."""
    a, hh, b = frame.local(where)
    row = np.floor(7 - hh + 1e-6).astype(int)
    t = 1 + px.tiles(b, hh, seed, tw=4, th=2, p=0.4, up=0.5)
    t = np.where(row == 0, 0, np.where(row == 1, 3, np.where(row >= 14, 0, t)))
    z, y = np.abs(b), np.floor(hh + 1e-6).astype(int)
    within = (z > slot[0]) & (z < slot[1])
    t = np.where(within & (y >= -3) & (y <= 2), 0, t)
    t = np.where(within & (y == -4), 3, t)
    img = px.image(GRAPHITE, t)
    img[within & (y == 0), :3] = STEEL(2)
    img[within & (y == -1), :3] = STEEL(0)
    return img


@spatial
def belt_trim(face, w, h, where, seed, frame):
    """The brass along the foot of a belt's side."""
    a, hh, b = frame.local(where)
    t = 3 + px.tiles(b, np.zeros_like(b), seed, tw=3, th=1, p=0.5, up=0.2)
    if face == "bottom":
        t = np.full(t.shape, 1)
    elif face != "top":
        t = np.where(hh > -9, np.minimum(t + 1, 4), 1)
    return px.image(BRASS, t)


def belt_core(name: str, z0: float, z1: float) -> Box:
    """What's inside a belt: never seen but through a crack."""
    return Box(name, pos=(0, 0, (z0 + z1) / 2), size=(BELT_W, 2 * BELT_R - 2, z1 - z0), paint=plain(GRAPHITE, tone=0, light=0, dark=0))


def belt_sides(tag: str, frame: Frame, z0: float, z1: float) -> list[Box]:
    """A belt's sides from z0 to z1: on each a steel rail, a dark panel and a brass trim."""
    slope = frame is BELT_SLOPE
    rail, panel, trim = rail_paint(frame, 15 if slope else 16), belt_panel(frame, (8, 18) if slope else (7, 13)), belt_trim(frame)
    at, long = (z0 + z1) / 2, z1 - z0
    parts = []
    for side, way, _ in BELT_SIDES:
        out = "right" if way > 0 else "left"
        parts += [
            Box(f"Rail_{tag}_{side}", pos=(way * 12.5, 8.5, at), size=(3, 3, long), paint=rail),
            Box(f"Panel_{tag}_{side}", pos=(way * 12, -0.5, at), size=(2, 15, long), paint=panel, faces=(out, "front", "back")),
            Box(f"Trim_{tag}_{side}", pos=(way * 12.5, -9, at), size=(3, 2, long), paint=trim),
        ]
    return parts


def belt_runs(name: str, level=(), slope=()) -> list[Node]:
    """The parts of a belt that lie along it, level and on the slope, each from the line of its shafts."""
    nodes = []
    if level:
        nodes.append(Node(f"{name}_Level", pos=(0, 16, 0), children=list(level)))
    if slope:
        nodes.append(Node(f"{name}_Slope", pos=(0, 16, 0), rot=quat("x", -45), children=list(slope)))
    return nodes


def belt_turning(hub: tuple[float, float] | None) -> Node:
    """What turns with a belt, at its sides: where a shaft goes through it, a cobalt hub that reaches
    so far out, from and to, with a brass ring on it round the shaft's end; else a brass roller."""
    parts = []
    if hub:
        base, face = hub
        disc, ring, pin = sh.disc(16), sh.ring(10, 6), sh.disc(6)
        blue = enamel_top(COBALT, Outline(disc, AXLE, hole=hole_of(16, sh.disc(10))), rivets=[(-1, 5), (-1, -7), (5, -1), (-7, -1)])
        edge = plain(COBALT, tone=1, light=1, dark=1)
        brass = brass_face(Outline(ring, AXLE, hole=hole_of(10, pin)))
        end = axle_end(Outline(pin, AXLE))
        for tag, y0, y1, out, back in (("R", base, face, "top", "bottom"), ("L", -face, -base, "bottom", "top")):
            far = (face, 16) if y0 > 0 else (-16, -face)
            parts += sh.slab(f"Hub_{tag}", disc, y0, y1, {"*": edge, out: blue, back: plain(COBALT, tone=0, light=0, dark=0)})
            parts += sh.slab(f"Ring_{tag}", ring, *far, {"*": brass_wall(AXLE, *far, tone=2), out: brass}, **{back: False})
            parts += sh.slab(f"Pin_{tag}", pin, *far, {"*": end}, sides=False, **{back: False})
    else:
        roller, nut = sh.disc(10), sh.disc(4)
        brass = gear_face(Outline(roller, AXLE), 2, 0, rim_w=1)
        boss = hub_face(Outline(nut, AXLE))
        for tag, y0, out, back in (("R", 13, "top", "bottom"), ("L", -14, "bottom", "top")):
            far = (y0 + 1, y0 + 2) if y0 > 0 else (y0 - 1, y0)
            parts += sh.slab(f"Roller_{tag}", roller, y0, y0 + 1, {"*": brass_wall(AXLE, y0, y0 + 1, tone=2), out: brass}, **{back: False})
            parts += sh.slab(f"Nut_{tag}", nut, *far, {"*": brass_wall(AXLE, *far, tone=2), out: boss}, **{back: False})
    return sh.standing(anim.ROTOR, (0, 16, 0), "+X", parts, spin=anim.ROTOR)


def belt_middle_model(slope: bool, shaft: bool) -> Model:
    """A block of a belt between its ends; with a `shaft`, its hub in a brass ring on either side."""
    if slope:
        half, period, under, frame = SLOPE_RUN / 2, SLANT, 8, BELT_SLOPE
    else:
        half, period, under, frame = 16, LEVEL, 7, BELT_LEVEL
    run = [
        belt_sheet("Belt_Top", (-half, BELT_R), (half, BELT_R), 0, period),
        belt_sheet("Belt_Under", (half, -BELT_R), (-half, -BELT_R), under, period),
        belt_core("Core", -half, half),
        *belt_sides("Run", frame, -half, half),
    ]
    nodes = belt_runs("Run", **{"slope" if slope else "level": run})
    nodes.append(belt_turning((13, 14.9) if shaft else None))
    if shaft:
        # The neck under the ring, between the rail and the brass under the belt.
        ring, neck = sh.ring(22, 16), sh.ring(22, 16)
        neck[:4, :] = neck[18:, :] = False
        for side, _, facing in BELT_SIDES:
            lie = Frame((0, 16, 0), sh.FACING[facing])
            face = brass_face(Outline(ring, lie, hole=hole_of(22, sh.disc(16))), lit=True)
            boss = [
                *sh.slab(f"Boss_{side}", ring, 14.1, 15, {"top": face, "bottom": UNDERSIDE, "*": brass_wall(lie, 14, 15, tone=2)}),
                *sh.slab(f"Neck_{side}", neck, 13, 14.1, {"*": plain(BRASS, tone=1)}, top=False),
            ]
            nodes.append(sh.standing(f"Boss_{side}", (0, 16, 0), facing, boss))
    return Model(nodes)


def belt_end_model(way: int, slope: bool, feet: bool) -> Model:
    """An end of a belt: the one it starts from, if `way` is -1, or that it runs to. Its rubber
    goes round between two red cheeks, each with a brass arc round it and a cobalt hub on it; with
    `feet`, they stand on steel plates."""
    top, foot = BELT_R, -BELT_R
    slant = BELT_R - NOSE_SLANT
    # How far on the rubber is where it leaves the end for the rest of the belt, above, or comes
    # back below: to match how it arrives there from the next block.
    if way < 0:
        rounding = [
            ("Belt_Nose_0", (-NOSE_AT, foot), (-NOSE, -slant), 0 if slope else 1),
            ("Belt_Nose_1", (-NOSE, -slant), (-NOSE, slant), 8 if slope else 9),
            ("Belt_Nose_2", (-NOSE, slant), (-NOSE_AT, top), 15 if slope else 0),
        ]
    else:
        rounding = [
            ("Belt_Nose_0", (NOSE_AT, top), (NOSE, slant), 24),
            ("Belt_Nose_1", (NOSE, slant), (NOSE, -slant), 32),
            ("Belt_Nose_2", (NOSE, -slant), (NOSE_AT, foot), 39),
        ]
    level, sloping = [belt_sheet(*stretch) for stretch in rounding], []
    far = SLOPE_RUN / 2
    if not slope:
        level += belt_sides("Run", BELT_LEVEL, *sorted((-way * 8, -way * 16)))
        level.append(belt_core("Core", *sorted((way * NOSE_AT, -way * 16))))
        if way < 0:
            level += [belt_sheet("Belt_Top", (-NOSE_AT, top), (16, top), -24), belt_sheet("Belt_Under", (16, foot), (-NOSE_AT, foot), 7)]
        else:
            level += [belt_sheet("Belt_Top", (-16, top), (NOSE_AT, top), 0), belt_sheet("Belt_Under", (NOSE_AT, foot), (-16, foot), 47)]
    else:
        sloping += belt_sides("Rise", BELT_SLOPE, *sorted((-way * 2, -way * far)))
        sloping.append(belt_core("Core_Rise", *sorted((way * 2.5, -way * far))))
        level.append(belt_core("Core", *sorted((way * NOSE_AT, -way * 2.5))))
        if way < 0:
            level += [belt_sheet("Belt_Top", (-NOSE_AT, top), (-BEND, top), 23), belt_sheet("Belt_Under", (BEND, foot), (-NOSE_AT, foot), 4)]
            sloping += [belt_sheet("Belt_Rise", (BEND, top), (far, top), 11, SLANT), belt_sheet("Belt_Rise_Under", (far, foot), (-BEND, foot), 8, SLANT)]
        else:
            level += [belt_sheet("Belt_Top", (-BEND, top), (NOSE_AT, top), 12), belt_sheet("Belt_Under", (NOSE_AT, foot), (BEND, foot), 47)]
            sloping += [belt_sheet("Belt_Rise", (-far, top), (BEND, top), 0, SLANT), belt_sheet("Belt_Rise_Under", (-BEND, foot), (-far, foot), 4, SLANT)]
    nodes = belt_runs("Run", level, sloping)
    nodes.append(belt_turning((14.1, 14.9)))

    # The cheeks, seen from the side: from the arc's inside round the end to where the rails start.
    outer, inner = np.zeros((32, 32), dtype=bool), np.zeros((32, 32), dtype=bool)
    outer[5:27, 1:24] = sh.rounded(22, 46, (5, 3, 2, 1, 1))[:, :23]
    inner[8:24, 4:24] = sh.rounded(16, 40, (3, 1, 1))[:, :20]
    if way > 0:
        outer, inner = outer[:, ::-1], inner[:, ::-1]
    arc = outer & ~inner
    for side, sx, facing in BELT_SIDES:
        lie = Frame((0, 16, 0), sh.FACING[facing])
        red = enamel_top(RED, Outline(inner, lie, hole=hole_of(32, sh.disc(16))))
        brass = brass_face(Outline(arc, lie, hole=inner), lit=True)
        nodes.append(
            sh.standing(
                f"Cheek_{side}",
                (0, 16, 0),
                facing,
                [
                    *sh.slab(f"Cheek_{side}", inner, 10.9, 14.1, {"top": red, "bottom": plain(RED, tone=0, light=0, dark=0), "*": plain(RED, tone=1)}),
                    *sh.slab(f"Arc_{side}", arc, 10.9, 15, {"top": brass, "bottom": UNDERSIDE, "*": brass_wall(lie, 11, 15, tone=2)}),
                ],
            )
        )
        if feet:
            middle = way * 2
            sole, shoe = sh.rounded(8, 20, (1,)), sh.rounded(5, 18, (1,))
            lie = Frame((sx * 12, 0, middle))
            nodes += sh.slab(f"Sole_{side}", sole, 0, 2, {"top": plinth_top(Outline(sole, lie), bolts=[(-sx * 3 - 1.5 if sx > 0 else 1, -9), (-sx * 3 - 1.5 if sx > 0 else 1, 6)]), "bottom": plinth_top(Outline(sole, lie)), "*": steel_wall(lie, 0, 2)}, centre=(sx * 12, middle))
            nodes += sh.slab(f"Shoe_{side}", shoe, 2, 5, {"top": plain(RED, tone=1), "*": enamel_wall(RED, Frame((sx * 12.5, 0, middle)), 2, 5, shaded_top=False, streak=False)}, centre=(sx * 12.5, middle), bottom=False)
    if feet:
        nodes.append(Box("Brace", pos=(0, 3.5, way * 9), size=(20, 2, 2), paint=plain(BRASS, tone=3, light=1, dark=2)))
    return Model(nodes)


@painter
def tread(face, w, h, seed):
    """The outside of a rolled-up belt: a cleat across it at each step."""
    t = 1 + px.tiles(*px.grid(w, h), seed, tw=2, th=4, p=0.4, up=0.4)
    t[:, 0] = 3
    if w >= 5:
        t[:, w // 2] = 3
        t[:, w // 2 + 1] = 0
    t[0, :], t[-1, :] = 0, 0
    return px.image(GRAPHITE, t)


@spatial
def spiral(face, w, h, where, seed, frame):
    """The side of a rolled-up belt: turn upon turn of rubber."""
    a, _, b = frame.local(where)
    r, turn = np.hypot(a, b), np.arctan2(b, a) / (2 * math.pi)
    layer = r / 3.0 - turn
    part = layer - np.floor(layer)
    t = np.where(part < 0.34, 0, np.where(part > 0.7, 3, 2))
    t = np.where((t == 3) & (px.hash2(np.floor(a).astype(int) // 2, np.floor(b).astype(int) // 2, seed) < 0.3), 4, t)
    return px.image(GRAPHITE, t)


def belt_item_model() -> Model:
    """A belt, rolled up: dark rubber round a brass core, its end hanging out, with a brass clip."""
    roll, core = sh.disc(20), sh.disc(6)
    middle = (0, 10 + PROUD, -2)
    lie = Frame(middle, sh.FACING["+X"])
    side, hub = spiral(lie), hub_face(Outline(core, lie))
    rubber_flat = dict.fromkeys(("top", "bottom"), tread()) | {"*": plain(GRAPHITE, tone=1, light=1, dark=1)}
    parts = [
        *sh.slab("Roll", roll, -9, 9, {"top": side, "bottom": side, "*": tread()}),
        *sh.slab("Core_R", core, 9, 10, {"top": hub, "*": brass_wall(lie, 9, 10)}, bottom=False),
        *sh.slab("Core_L", core, -10, -9, {"bottom": hub, "*": brass_wall(lie, -10, -9)}, top=False),
    ]
    return Model(
        [
            sh.standing("Rolled", middle, "+X", parts),
            Box("Tail", pos=(0, 1.5, 7), size=(17.8, 3, 14), paint=rubber_flat, faces=("front", "left", "right", "top", "bottom")),
            Box("Clip", pos=(0, 1.5, 14.5), size=(20, 4, 3), paint=plain(BRASS, tone=3)),
        ]
    )


BELT_MODELS = {
    "Middle": lambda: belt_middle_model(False, False),
    "Pulley": lambda: belt_middle_model(False, True),
    "Start": lambda: belt_end_model(-1, False, True),
    "End": lambda: belt_end_model(1, False, True),
    "Start_Bare": lambda: belt_end_model(-1, False, False),
    "End_Bare": lambda: belt_end_model(1, False, False),
    "Slope_Middle": lambda: belt_middle_model(True, False),
    "Slope_Pulley": lambda: belt_middle_model(True, True),
    "Slope_Low": lambda: belt_end_model(-1, True, True),
    "Slope_High": lambda: belt_end_model(1, True, False),
}


def slope_boxes(under, over) -> list:
    """The shape of a block of a belt on a slope, in steps: at each z, from under(z) up to over(z)."""
    boxes = []
    for z in range(-16, 16, 4):
        y0, y1 = max(0, under(z + 2)), min(32, over(z + 2))
        boxes.append(((-15, y0, z), (15, y1, z + 4)))
    return boxes


BELT_BOXES = {
    "Middle": [((-14, 6, -16), (14, 25, 16))],
    "Pulley": [((-14, 6, -16), (14, 25, 16)), ((-16, 8, -8), (16, 24, 8))],
    "Start": [((-16, 0, -14), (16, 25, 16))],
    "End": [((-16, 0, -16), (16, 25, 14))],
    "Start_Bare": [((-15, 5, -15), (15, 27, 16))],
    "End_Bare": [((-15, 5, -16), (15, 27, 15))],
    "Slope_Middle": slope_boxes(lambda z: z + 3, lambda z: z + 29),
    "Slope_Pulley": slope_boxes(lambda z: z + 3, lambda z: z + 29),
    "Slope_Low": slope_boxes(lambda z: max(0, z + 3) if z > 8 else 0, lambda z: max(25, z + 29)),
    "Slope_High": slope_boxes(lambda z: min(5, z + 3), lambda z: min(25, z + 29)),
}


def belt_animation(model: Model, reverse: bool) -> dict:
    """Everything in a belt's block that moves: its rubber, and its rollers or hubs."""
    sheets = {node.name: (REPEATS * node.slides, node.slides) for node, _, _ in model._walk() if isinstance(node, Box) and node.slides}
    return anim.sliding(sheets, {anim.ROTOR: ("x", 1)}, reverse)


def build_belt() -> None:
    """The belt: the blocks it's made of, and the item it's put up with."""
    ramps = px.KINETIC
    made, _made[0] = _made[0], BELT_SEEDS + 10
    for name, make in BELT_MODELS.items():
        model = make()
        block(KINETIC, "Kinetic", f"Belt_{name}", None, model, None, ramps, poses=spin_poses({anim.ROTOR: ("x", 1)}))
        write_json(KINETIC / f"Server/Item/Block/Hitboxes/Infinite/Kinetic_Belt_{name}.json", hitbox_json(BELT_BOXES[name]))
        for reverse in (False, True):
            spin = belt_animation(model, reverse)
            write_small_json(KINETIC / f"Common/Blocks/Infinite/Kinetic/Belt_{name}_Spin{'_Reverse' if reverse else ''}.blockyanim", spin)
    item = belt_item_model()
    item.pack()
    write_report("Kinetic_Belt", item, ramps)
    folder = KINETIC / "Common/Items/Infinite"
    item.save(folder / "Belt.blockymodel", folder / "Belt.png")
    save_png(render_icon(item), KINETIC / "Common/Icons/ItemsGenerated/Kinetic_Belt.png")
    outline.save(KINETIC, "/Kinetic", "Kinetic_Outline_Shaft", "Shaft", BRASS, 3)
    outline.save(KINETIC, "/Kinetic", "Kinetic_Belt_Route", "Shaft", EMERALD, 3, .57)
    outline.save(KINETIC, "/Kinetic", "Kinetic_Belt_Blocked", "Shaft", RED, 3, .57)
    _made[0] = made
    from belt_finishes import belts
    belts()


# --- the fan -------------------------------------------------------------------------------------

FAN_SEEDS = 1500
# Its propeller turns five times as fast as the shaft at its back.
FAN_TURNS = {anim.ROTOR: ("y", 1), "Propeller": ("y", 5)}
FAN_OPENING = 22  # across the round opening at its front
FAN_FLOOR = 12  # how high the floor inside it is: the motor's casing, behind the propeller
FAN_FRONT = 28  # where its casing ends and the steel frame round its opening begins
FAN_HUB = (25, 30)  # where the propeller's hub is, up its axis: just inside the opening
FAN_BLADE = (3.5, 9.5)  # how far each blade reaches from the axis: clear of the opening's edge
FAN_BLADE_WIDE = 7
# How far each blade is turned about its length: turning counterclockwise, seen from the front, as
# the fan does when it blows, each pushes air out of the front.
FAN_PITCH = -25


def fan_model() -> Model:
    """The fan: a red enamel casing with brass on its stepped corners and round a vent in each side,
    its round opening at the front (the model's top) framed by a bolted steel octagon. In the dark
    inside, a brass propeller turns five times as fast as the shaft that keys into the brass
    coupling at its back. It looks the same whichever way it faces: nothing stands under it."""
    red = RED
    y0, y1 = 2, FAN_FRONT
    body = sh.rounded(30, 30, (2, 1))
    opening = sh.disc(FAN_OPENING)
    casing = body & ~hole_of(30, opening)
    octagon = sh.rounded(28, 28, (6, 5, 4, 3, 2, 1))
    frame = octagon & ~hole_of(28, opening)
    coupling = sh.disc(14)
    hub = sh.disc(8)
    inside = FAN_OPENING / 2 + 0.6
    enamel = enamel_wall(red, MODEL, y0, y1, corner=(12, 12))

    @spatial
    def casing_wall(face, w, h, where, seed):
        """Enamel outside, a brass-framed vent in each side; dark inside the opening, lit only
        near its mouth."""
        a, hh, b = MODEL.local(where)
        img = enamel(face, w, h, where)
        u = np.floor(wall_u(face, a, b) + 1e-6).astype(int)
        v = np.floor(hh + 1e-6).astype(int)
        flat = np.maximum(np.abs(a), np.abs(b)) > 14.9
        vent = flat & (u >= -5) & (u <= 4) & (v >= 9) & (v <= 22)
        rim = vent & ((u == -5) | (u == 4) | (v == 9) | (v == 22))
        slot = vent & ~rim & (u != -2) & (u != 1)
        bt = np.where((u == -5) | (v == 22), 3, np.where((u == 4) | (v == 9), 1, 2))
        img[vent, :3] = BRASS.map(bt)[vent]
        st = np.where(v == 10, 1, 0)
        img[slot, :3] = GRAPHITE.map(st)[slot]
        dark = np.maximum(np.abs(a), np.abs(b)) < inside
        depth = y1 - hh
        t = np.where(depth < 1, 2, np.where(depth < 3, 1, 0)) + (px.hash2(u, v, seed) < 0.25)
        t = np.where(depth > 14, np.minimum(t, 1), t)
        img[dark, :3] = GRAPHITE.map(np.clip(t, 0, 2))[dark]
        return img

    casing_top = Outline(casing, hole=hole_of(30, octagon))
    back = Outline(body, hole=hole_of(30, sh.disc(16)))

    @spatial
    def back_face(face, w, h, where, seed):
        """The back, riveted at its corners; the gap round the coupling dark."""
        img = enamel_top(red, back, rivets=[(-13, -13), (11, -13), (-13, 11), (11, 11)])(face, w, h, where)
        _, _, a, _, b = back.at(where)
        img[np.hypot(a, b) < 8.2, :3] = GRAPHITE(0)
        return img

    floor = Outline(opening, hole=hole_of(FAN_OPENING, sh.disc(4)))

    @spatial
    def floor_face(face, w, h, where, seed):
        """The floor inside, deep in shadow: a steel collar where the propeller's spindle comes out."""
        e, rim, a, _, b = floor.at(where)
        t = 1 + px.tiles(a, b, seed, tw=3, th=3, p=0.3, up=0.2)
        t = np.where(e <= 1, 0, np.minimum(t, 1))
        img = px.image(GRAPHITE, t)
        collar = np.hypot(a, b) < 3.4
        img[collar, :3] = STEEL.map(np.where(a + b < 0, 2, 1))[collar]
        return img

    frame_outline = Outline(frame, hole=hole_of(28, opening))

    @spatial
    def frame_top(face, w, h, where, seed):
        """The steel frame round the opening, bolted at its corners: lit along its outer edge, in
        shadow where it drops into the opening."""
        e, rim, a, _, b = frame_outline.at(where)
        t = 2 + px.tiles(a, b, seed, tw=3, th=2, p=0.4, up=0.3)
        t = np.where(e == 0, np.where(a + b < 0.5, 4, 3), t)
        t = np.where(rim == 0, 1, np.where(rim == 1, np.minimum(t, 2), t))
        img = px.image(STEEL, np.clip(t, 0, 4))
        for ba, bb in ((-11, -11), (8, -11), (-11, 8), (8, 8)):
            stamp(img, a, b, ba, bb, bolt_pattern())
        return img

    frame_side = steel_wall(MODEL, y1, y1 + 3)

    @spatial
    def frame_wall(face, w, h, where, seed):
        """Steel outside; darker where it lines the opening."""
        a, hh, b = MODEL.local(where)
        img = frame_side(face, w, h, where)
        lip = np.maximum(np.abs(a), np.abs(b)) < inside
        t = np.where(_row(hh, y1 + 3) == 0, 2, 1)
        img[lip, :3] = STEEL.map(t)[lip]
        return img

    blade_paint = plain(BRASS, tone=3)
    lo, hi = FAN_BLADE
    h0, h1 = (y - 16 for y in FAN_HUB)
    blades = [
        Box(
            f"Blade_{i}",
            pos=sh.turned(((lo + hi) / 2, (h0 + h1) / 2, 0), 45 + 90 * i),
            rot=qmul(quat("y", 45 + 90 * i), quat("x", FAN_PITCH)),
            size=(hi - lo, 1, FAN_BLADE_WIDE),
            paint=blade_paint,
        )
        for i in range(4)
    ]
    cap = sh.disc(4)
    hub_face = brass_face(Outline(hub, ROTOR, hole=hole_of(8, cap)))
    return Model(
        [
            *sh.slab("Back", body, y0, FAN_FLOOR, {"bottom": back_face(), "top": floor_face(), "*": casing_wall()}),
            *sh.slab("Casing", casing, FAN_FLOOR, y1, {"top": enamel_top(red, casing_top), "*": casing_wall()}, bottom=False),
            *sh.slab("Frame", frame, y1, y1 + 3, {"top": frame_top(), "*": frame_wall()}, bottom=False),
            rotor(*sh.slab("Coupling", coupling, -16, -14 + PROUD, {"bottom": socket_face(Outline(coupling, ROTOR)), "*": brass_wall(ROTOR, -16, -14, tone=2)}, top=False)),
            Node(
                "Propeller",
                pos=(0, 16, 0),
                children=[
                    Box("Spindle", pos=(0, (FAN_FLOOR - 1 + FAN_HUB[0]) / 2 - 16, 0), size=(3, FAN_HUB[0] - FAN_FLOOR + 1, 3), paint=plain(STEEL), faces=SIDES),
                    *sh.slab("Hub", hub, h0, h1, {"top": hub_face, "bottom": UNDERSIDE, "*": brass_wall(ROTOR, h0, h1, tone=2)}),
                    *sh.slab("Cap", cap, h1, h1 + 1, {"top": plain(BRASS, tone=3), "*": brass_wall(ROTOR, h1, h1 + 1, tone=3)}, bottom=False),
                    *blades,
                ],
            ),
        ]
    )


def build_fan() -> None:
    ramps = px.KINETIC
    made, _made[0] = _made[0], FAN_SEEDS
    fan_anim = "Blocks/Infinite/Kinetic/Fan_Spin.blockyanim"
    write_small_json(KINETIC / "Common" / fan_anim, anim.turns(FAN_TURNS))
    write_small_json(KINETIC / "Common" / fan_anim.replace(".blockyanim", "_Reverse.blockyanim"), anim.turns(FAN_TURNS, reverse=True))
    block(KINETIC, "Kinetic", "Fan", "Kinetic_Fan", fan_model(), [((-16, 0, -16), (16, 32, 16))], ramps, icon_rotation=FAN_ICON, poses=spin_poses(FAN_TURNS))
    _made[0] = made
    save_png(air_picture(), KINETIC / "Common/Particles/Textures/Infinite/Kinetic_Air.png")
    save_png(drops_picture(), KINETIC / "Common/Particles/Textures/Infinite/Kinetic_Drops.png")
    save_png(flame_picture(), KINETIC / "Common/Particles/Textures/Infinite/Kinetic_Flame.png")
    write_fan_particles(KINETIC)
    write_liquid_splashes(KINETIC)
    write_drive_particles(KINETIC)

    def fan_item(b):
        b["ParticleColor"] = "#b21e1e"
        b["CustomModelAnimation"] = fan_anim
        b["State"] = {"Definitions": spin_states(fan_anim)}
        kinetic = b["BlockEntity"]["Components"]["InfiniteKinetic"]
        kinetic.pop("SoundPitch", None)
        kinetic.update(Sound="SFX_Kinetic_Fan", SoundBySpeed="Bands", SoundEvery=MACHINE_SOUND_EVERY)

    edit_item(KINETIC, "Kinetic_Fan", fan_item)


# The fan's icon: its opening turned toward you, as the guide shows it.
FAN_ICON = tilt("x", 90)

# Wisps of air, four frames two by two: two thick, one thinner, one thinned out to a few specks.
# "#" is lit from above, "+" in its own shade.
WISPS = (
    ("........", "..#..#..", ".#.##...", "..###+#.", ".#.##+..", "...+#.+.", "..+..+..", "........"),
    ("........", "...#....", ".#.##.#.", "..####..", ".#.#++..", "..#..+..", "....+.+.", "........"),
    ("........", ".#...#..", "...##...", ".#.#+...", "....#.+.", "..+..+..", "........", "........"),
    ("........", ".#...#..", "...#....", ".#...+..", "....#...", "..+...+.", "....+...", "........"),
)


def particle_frames(img: np.ndarray) -> np.ndarray:
    """Four frames of eight pixels, two by two, each pixel made four across: the game shows no
    particle picture whose sides aren't a multiple of 32 pixels."""
    return np.repeat(np.repeat(img, 4, axis=0), 4, axis=1)


def air_picture() -> np.ndarray:
    """The wisps the fan's air carries, white and light grey: the particles tint and fade them."""
    shade = {"#": 1.0, "+": 0.72}
    img = np.zeros((16, 16, 4))
    for k, wisp in enumerate(WISPS):
        for j, row in enumerate(wisp):
            for i, mark in enumerate(row):
                if mark in shade:
                    img[8 * (k // 2) + j, 8 * (k % 2) + i] = (shade[mark],) * 3 + (1.0,)
    return particle_frames(img)


# Small flames, four frames two by two, the last dying down: what air blown through lava carries.
FLAMES = (
    ("........", "...r....", "...or...", "..roor..", "..oyyo..", "..ryyr..", "...dd...", "........"),
    ("........", "....r...", "...ro...", "..rooo..", "..oyyr..", "..ryyr..", "...dd...", "........"),
    ("........", "........", "...r....", "..roo...", "..oyyr..", "..ryyr..", "...dd...", "........"),
    ("........", "........", "........", "...r....", "..ror...", "..ryr...", "...d....", "........"),
)


def flame_picture() -> np.ndarray:
    """Small flames in amber, hottest at the heart: they glow, whatever the light."""
    tones = {"y": AMBER(4), "o": AMBER(2), "r": AMBER(1), "d": AMBER(0)}
    img = np.zeros((16, 16, 4))
    for k, flame in enumerate(FLAMES):
        for j, row in enumerate(flame):
            for i, mark in enumerate(row):
                if mark in tones:
                    img[8 * (k // 2) + j, 8 * (k % 2) + i] = (*tones[mark], 1.0)
    return particle_frames(img)


# Drops of water, one in each of four frames, two by two: what air blown through water carries.
DROPS = (
    ("........", "........", "...a....", "..abb...", "..bbc...", "...cc...", "........", "........"),
    ("........", "........", "........", "...ab...", "...bc...", "........", "........", "........"),
    ("........", "........", "...a....", "...b....", "...c....", "........", "........", "........"),
    ("........", "..a.....", "..c.....", "........", ".....a..", ".....c..", "........", "........"),
)


def drops_picture() -> np.ndarray:
    """Drops of water, in the mod's teal, lit from above: the particles fade them."""
    tones = {"a": TEAL(3), "b": TEAL(2), "c": TEAL(1)}
    img = np.zeros((16, 16, 4))
    for k, drop in enumerate(DROPS):
        for j, row in enumerate(drop):
            for i, mark in enumerate(row):
                if mark in tones:
                    img[8 * (k // 2) + j, 8 * (k % 2) + i] = (*tones[mark], 1.0)
    return particle_frames(img)


# --- 0.4: the mixer, the basin it mixes in, and the burner under that ---------------------------

MIXER_SEEDS = 1500
# How far its head comes down: a block, into the basin two blocks under it.
MIXER_REACH = 32
# Its head's moves, as KineticAnimation has them: the turns its head is held up, and then down, in
# its animation's first two stretches; how many frames apart its moves are; and how many turns each
# takes, the Dip in its item.
DIP_HOLD_TURNS = 8
DIP_SPAN = 121
MIXER_DIP = 1.0
# How fast its whisk turns against its shaft: held up, on its way, and down at work.
WHISK_RATIOS = (0.5, 1.0, 2.0)
# Where its whisk's top hangs from, at rest, and where the tube it hangs from ends.
WHISK_TOP = -8
TUBE_FOOT = -7
# How high a basin's floor is, where what it holds lies (Basin.FLOOR), and its brass rim.
BASIN_FLOOR = 6
BASIN_RIM = (24, 27)
# The ways a basin's spout points, as the basin code names them, and which way each is in the model.
SPOUTS = {"North": (0, -1), "East": (1, 0), "South": (0, 1), "West": (-1, 0)}


def whisk_parts() -> list[Node]:
    """The mixer's whisk, built down from its top at y=0: a brass collar on a steel post, four brass
    loops round it, and a brass foot."""
    collar, foot, post = sh.disc(8), sh.disc(6), np.ones((4, 4), dtype=bool)
    bar, arm = plain(BRASS, tone=3, light=1, dark=1), plain(BRASS, tone=2, light=1, dark=1)
    blades = []
    for k in range(4):
        turn = 90 * k
        for name, at, size, paint in (
            ("Loop_Top", (5.5, -4, 0), (5, 2, 2), arm),
            ("Loop_Side", (7, -9.5, 0), (2, 9, 2), bar),
            ("Loop_Foot", (5.5, -15, 0), (5, 2, 2), arm),
        ):
            blades.append(Box(f"{name}_{k}", pos=sh.turned(at, turn), rot=quat("y", turn), size=size, paint=paint))
    return [
        *sh.slab("Collar", collar, -3, 0, {"top": brass_face(Outline(collar, Frame((0, WHISK_TOP, 0)))), "bottom": UNDERSIDE, "*": brass_wall(Frame((0, WHISK_TOP, 0)), -3, 0, tone=2)}),
        *sh.slab("Post", post, -14, -3, {"*": shaft_wall(Frame((0, WHISK_TOP, 0)), half=2)}, top=False, bottom=False),
        *blades,
        *sh.slab("Foot", foot, -16, -14, {"bottom": brass_face(Outline(foot, Frame((0, WHISK_TOP, 0)))), "*": brass_wall(Frame((0, WHISK_TOP, 0)), -16, -14, tone=1)}),
    ]


def mixer_model() -> Model:
    """The mixer: a cobalt drum, hung from the shaft over it by a brass crown, with a brass gear
    round its middle for a cogwheel beside it to drive, and brass plates bolted round its foot.
    Under it, from a steel tube, hangs its whisk on a rod, which goes down into the basin under it
    as it mixes."""
    blue = COBALT
    base, drum, crown = sh.disc(26), sh.disc(24), sh.disc(26)
    gear, tube, end = sh.disc(COG_RIM), sh.rounded(6, 6, (1,)), sh.disc(8)
    rim_face = brass_face(Outline(gear, ROTOR))
    neck = graphite_wall(MODEL, 10, 22)
    bolted = plate()
    end_frame = Frame((0, TUBE_FOOT, 0))
    stub = {"top": bar_end(ROTOR), "*": shaft_wall(ROTOR)}
    rod = np.ones((4, 4), dtype=bool)
    head = Node("Head", children=[
        *sh.slab("Rod", rod, WHISK_TOP, 26, {"*": shaft_wall(MODEL, half=2)}, top=False, bottom=False),
        Node("Whisk", pos=(0, WHISK_TOP, 0), children=whisk_parts()),
    ])
    return Model(
        [
            *sh.slab("Base", base, 0, 2, {"top": plinth_top(Outline(base, hole=hole_of(26, tube))), "bottom": plinth_top(Outline(base, hole=hole_of(26, tube))), "*": steel_wall(MODEL, 0, 2)}),
            *sh.slab("Drum_Low", drum, 2, 11, {"top": enamel_top(blue, Outline(drum), shade=lambda a, b: np.hypot(a, b) < 11), "*": enamel_wall(blue, MODEL, 2, 11, shaded_top=False)}, bottom=False),
            *[Box(f"Plate_{i}", pos=(sx * 12.5, 6.5, sz * 12.5), size=(1 if sx else 10, 5, 1 if sz else 10), paint=bolted) for i, (sx, sz) in enumerate(((0, 1), (0, -1), (1, 0), (-1, 0)))],
            # Seen only through the gaps above and below the gear: what its turning parts hang on.
            Box("Neck", pos=(0, 16, 0), size=(18, 10, 18), paint=neck, faces=SIDES),
            Box("Neck_X", pos=(0, 16, 0), size=(22, 10, 8), paint=neck, faces=SIDES),
            Box("Neck_Z", pos=(0, 16, 0), size=(8, 10, 22), paint=neck, faces=SIDES),
            *sh.slab("Drum_High", drum, 21, 28, {"top": enamel_top(blue, Outline(drum, hole=hole_of(24, sh.disc(12)))), "bottom": plain(COBALT, tone=0, light=0, dark=0), "*": enamel_wall(blue, MODEL, 21, 28)}),
            *sh.slab("Crown", around(26, sh.disc(12)), 28, 30, {"top": brass_face(Outline(crown, hole=hole_of(26, sh.disc(12))), lit=True), "bottom": UNDERSIDE, "*": brass_wall(MODEL, 28, 30, tone=2)}),
            *sh.slab("Tube", tube, TUBE_FOOT + 1, 0, {"*": steel_wall(MODEL, TUBE_FOOT + 1, 0)}, top=False, bottom=False),
            *sh.slab("Tube_End", end, TUBE_FOOT, TUBE_FOOT + 1, {"top": brass_face(Outline(end, end_frame, hole=hole_of(8, tube)), lit=True), "bottom": brass_face(Outline(end, end_frame, hole=hole_of(8, rod)), lit=True), "*": brass_wall(MODEL, TUBE_FOOT, TUBE_FOOT + 1, tone=2)}),
            rotor(
                *sh.slab("Rim", gear, -4, 4, {"top": rim_face, "bottom": rim_face, "*": brass_wall(ROTOR, -4, 4, tone=1)}),
                *sh.teeth("Tooth", COG_TEETH, COG_TOOTH, TEETH),
                *sh.slab("Stub", SHAFT, 12, 16, stub, bottom=False),
            ),
            head,
        ]
    )


@spatial
def tub_wall(face, w, h, where, seed, outer, inner, y0, y1):
    """A basin's wall: cobalt enamel outside; inside, dark steel, stained toward its floor."""
    img = outer(face, w, h, where)
    a, hh, b = MODEL.local(where)
    inside = np.hypot(a, b) < 12.5
    if inside.any():
        img[inside] = inner(face, w, h, where)[inside]
    return img


def basin_model(spout: str | None = None, posts: bool = False) -> Model:
    """The basin: a round tub of cobalt enamel on a steel foot, with a brass rim and brass plates
    bolted round it, a steel floor inside for what it holds. With `spout`, a brass trough leads out
    of its rim that way, to pour what it makes onto a belt or depot a block lower beside it. With
    `posts`, four steel columns in brass collars stand on its rim, up to the mixer over it."""
    blue = COBALT
    base, wall, floor, rim = sh.disc(30), around(28, sh.disc(22)), sh.disc(22), around(30, sh.disc(22))
    lo, hi = BASIN_RIM
    walls = tub_wall(enamel_wall(blue, MODEL, 2, lo, shaded_top=False), steel_wall(MODEL, 2, lo), 2, lo)
    bolted = plate()
    parts = [
        *sh.slab("Base", base, 0, 2, {"top": plinth_top(Outline(base)), "bottom": plinth_top(Outline(base)), "*": steel_wall(MODEL, 0, 2)}),
        *sh.slab("Wall", wall, 2, lo, {"*": walls}, top=False, bottom=False),
        *sh.slab("Floor", floor, 2, BASIN_FLOOR, {"top": plinth_top(Outline(floor)), "*": steel_wall(MODEL, 2, BASIN_FLOOR)}, bottom=False, sides=False),
        *sh.slab("Rim", rim, lo, hi, {"top": brass_face(Outline(rim, hole=hole_of(30, sh.disc(22))), lit=True), "bottom": UNDERSIDE, "*": brass_wall(MODEL, lo, hi, tone=2)}),
        *[Box(f"Plate_{i}", pos=(sx * 14.5, 9, sz * 14.5), size=(1 if sx else 10, 8, 1 if sz else 10), paint=bolted) for i, (sx, sz) in enumerate(((0, 1), (0, -1), (1, 0), (-1, 0)))],
    ]
    if spout is not None:
        dx, dz = SPOUTS[spout]
        turn = math.degrees(math.atan2(-dz, dx))
        trough = plain(BRASS, tone=3, light=1, dark=1)
        side = plain(BRASS, tone=2, light=1, dark=1)
        # From the rim's edge, past the block's, over the block it pours into.
        for name, at, size, paint in (
            ("Spout_Floor", (18, lo - 1.5, 0), (6, 1, 6), trough),
            ("Spout_Left", (18, lo - 0.5, -3.5), (6, 3, 1), side),
            ("Spout_Right", (18, lo - 0.5, 3.5), (6, 3, 1), side),
        ):
            parts.append(Box(name, pos=sh.turned(at, turn), rot=quat("y", turn), size=size, paint=paint))
    if posts:
        # On the rim between its plates, clear of the whisk as it turns in the basin.
        column, collar = sh.rounded(6, 6, (1,)), sh.rounded(8, 8, (1,))
        under = 2 * 32  # the bottom of the mixer over it
        for i, (sx, sz) in enumerate(CORNERS):
            at = (sx * 10, sz * 10)
            lie = Frame((at[0], 0, at[1]))
            ring = Outline(collar, lie, hole=hole_of(8, column))
            for tag, y0, y1 in (("Low", hi, hi + 6), ("High", under - 6, under)):
                parts += sh.slab(f"Collar_{tag}_{i}", collar, y0, y1, {"top": brass_face(ring, lit=True), "bottom": brass_face(ring, lit=True), "*": brass_wall(lie, y0, y1, tone=2)}, centre=at)
            parts += sh.slab(f"Column_{i}", column, hi + 6, under - 6, {"*": shaft_wall(lie, half=3)}, centre=at, top=False, bottom=False)
    return Model(parts)


# The glow of a burner's coals: none, as it burns low, as it burns, and as it burns fiercely.
EMBERS = {
    None: (GRAPHITE, STEEL, 0.0),
    "Fading": (GRAPHITE, AMBER, 0.25),
    "Lit": (AMBER, AMBER, 0.6),
    "Hot": (TEAL, PEARL, 0.6),
}


@spatial
def coals_top(face, w, h, where, seed, outline, glow):
    """A bed of coals seen from above: chunks a tone apart with dark cracks between, glowing as
    hot as the burner burns."""
    body, light, share = EMBERS[glow]
    e, _, a, _, b = outline.at(where)
    t = 1 + px.tiles(a, b, seed, tw=2, th=2, p=0.5, up=0.5)
    cracks = px.hash2(np.floor(a + 1e-6).astype(int), np.floor(b + 1e-6).astype(int), seed) < 0.18
    img = px.image(GRAPHITE, np.where(cracks, 0, t))
    hot = px.hash2(np.floor(a / 2 + 1e-6).astype(int), np.floor(b / 2 + 1e-6).astype(int), seed + 7) < share
    if share:
        tone = np.where(px.hash2(np.floor(a + 1e-6).astype(int), np.floor(b + 1e-6).astype(int), seed + 3) < 0.5, 3, 4)
        img[hot & ~cracks, :3] = body.map(tone)[hot & ~cracks]
        img[hot & cracks, :3] = light.map(np.full(tone.shape, 2))[hot & cracks]
    img[e == 0, :3] = GRAPHITE(1)
    return img


def ember_finch(glow, hat):
    """A little bird with a coal crest, a brass beak and wings the colour of the fire."""
    body = TEAL if glow == "Hot" else COPPER
    plumage = COBALT if glow == "Hot" else RED
    tuft = PEARL if glow == "Hot" else AMBER
    bird = Node("Finch", pos=(0, 15, 0))
    bird.add(
        Box("Breast", pos=(0, -3, .5), size=(10, 6, 7), paint=plain(body, 2)),
        Box("Bib", pos=(0, -3, 4.5), size=(6, 4, 1), paint=plain(tuft, 3), shading="fullbright"),
        Box("Face", pos=(0, 2, 1), size=(12, 6, 10), paint=plain(body, 3)),
        Box("Bill", pos=(0, .5, 7.5), size=(2, 2, 3), paint=plain(BRASS, 3)),
        Box("Tail", pos=(0, -2, -6), size=(6, 2, 6), rot=quat("x", 28), paint=plain(plumage, 2)),
    )
    for sign, side in ((1, "R"), (-1, "L")):
        bird.add(Box("Wing" + side, pos=(sign * 6.5, -3, -.5), size=(3, 5, 8), rot=quat("z", sign * 13),
                     paint=plain(plumage, 3)))
        if hat == "Goggles":
            bird.add(Box("Rim" + side, pos=(sign * 3, 2.5, 6.5), size=(5, 5, 1), paint=plain(BRASS, 2)),
                     Box("Lens" + side, pos=(sign * 3, 2.5, 7.5), size=(3, 3, 1), paint=plain(TEAL, 2)))
        else:
            bird.add(Box("Eye" + side, pos=(sign * 3, 2.5, 6.5), size=(3, 3, 1), paint=plain(GRAPHITE, 0)))
        bird.add(Box("Spark" + side, pos=(sign * 3 - .5, 3, 8.5 if hat == "Goggles" else 7.5), size=(1, 1, 1),
                     paint=plain(PEARL, 3), shading="fullbright"))
    if hat == "Cap":
        bird.add(Box("Cap", pos=(0, 7, .5), size=(14, 4, 11), paint=plain(COBALT, 2)),
                 Box("Peak", pos=(0, 5.5, 7.5), size=(12, 1, 3), paint=plain(GRAPHITE, 1)),
                 Box("Badge", pos=(0, 7.5, 6.5), size=(3, 2, 1), paint=plain(BRASS, 3)))
    else:
        bird.add(Box("Crest", pos=(0, 7, -1), size=(3, 5, 5), rot=quat("x", -19),
                     paint=plain(tuft, 3), shading="fullbright"))
    return bird


def burner_model(glow: str | None = None, hat: str | None = None) -> Model:
    """The burner: a cage of steel bars between brass bands, on a steel foot, round a bed of coals,
    which glow as it burns. Its top band is the seat a basin stands on. Its node Fire is where its
    flames burn."""
    base, low, seat, bed = sh.disc(30), around(28, sh.disc(22)), around(30, sh.disc(22)), sh.disc(22)
    bar = plain(STEEL, tone=2, light=1, dark=1)
    bars = [
        Box(f"Bar_{k}", pos=sh.turned((12.5, 15.5, 0), 22.5 + 45 * k), rot=quat("y", 22.5 + 45 * k), size=(2, 21, 2), paint=bar)
        for k in range(8)
    ]
    return Model(
        [
            *sh.slab("Base", base, 0, 2, {"top": plinth_top(Outline(base)), "bottom": plinth_top(Outline(base)), "*": steel_wall(MODEL, 0, 2)}),
            *sh.slab("Band", low, 2, 5, {"top": brass_face(Outline(low, hole=hole_of(28, sh.disc(22))), lit=True), "*": brass_wall(MODEL, 2, 5, tone=2)}, bottom=False),
            *sh.slab("Coals", bed, 2, 6, {"top": coals_top(Outline(bed), glow), "*": graphite_wall(MODEL, 2, 6)}, bottom=False),
            *bars,
            *sh.slab("Seat", seat, 26, 30, {"top": brass_face(Outline(seat, hole=hole_of(30, sh.disc(22))), lit=True), "bottom": UNDERSIDE, "*": brass_wall(MODEL, 26, 30, tone=2)}),
            *([] if hat is None else [ember_finch(glow, hat)]),
            Node("Fire", pos=(0, 6, 0)),
        ]
    )


# The bits a mixer throws up out of its basin as it mixes, half a frame across, each of their pixels
# four of the picture's: grey, for the particles to tint the colour of what it's mixing.
MIX_BITS = (
    (".##.", "####", "+##+", ".++."),
    ("###.", "##+.", "#+-.", ".-.."),
    (".#..", "###+", "+#+-", ".+-."),
    ("##+.", "+#++", ".+-.", "...."),
)


def mix_bits_picture() -> np.ndarray:
    shade = {"#": 1.0, "+": 0.8, "-": 0.62}
    img = np.zeros((16, 16, 4))
    for k, bit in enumerate(MIX_BITS):
        for j, row in enumerate(bit):
            for i, mark in enumerate(row):
                if mark in shade:
                    img[8 * (k // 2) + 2 + j, 8 * (k % 2) + 2 + i] = (shade[mark],) * 3 + (1.0,)
    return particle_frames(img)


def build_burners():
    made = _made[0]
    ramps = px.KINETIC + (TEAL, AMBER, PEARL, COBALT, RED, COPPER)
    fires = {
        "Fading": ("#742", "Fire_Furnace_On", .24),
        "Lit": ("#b72", "Fire_Furnace_On", .39),
        "Hot": ("#59c", "Fire_Blue", .39),
    }
    states = {}
    for hat in ("", "Goggles", "Cap"):
        for glow in ("", *fires):
            _made[0] = MIXER_SEEDS + 120
            state = hat + glow
            name = "Burner" + ("_" + state if state else "")
            block(KINETIC, "Kinetic", name, None if state else "Kinetic_Burner", burner_model(glow or None, hat),
                  None if state else [((-15, 0, -15), (15, 30, 15))], ramps,
                  icon_rotation=tilt("y", 45) @ tilt("x", -14))
            if not state:
                continue
            path = f"Blocks/Infinite/Kinetic/{name}"
            view = {"CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}]}
            if glow:
                light, fire, scale = fires[glow]
                view.update(Light={"Color": light}, Particles=[{"SystemId": fire, "TargetNodeName": "Fire", "Scale": scale}])
            states[state] = view

    def burner_item(b):
        b["ParticleColor"] = "#3a3d42"
        b["State"] = {"Definitions": states}

    edit_item(KINETIC, "Kinetic_Burner", burner_item)
    _made[0] = made


def build_ember_cage():
    """An iron cage before a spirit moves in. The two fires share its open grate and flame socket."""
    made, _made[0] = _made[0], MIXER_SEEDS + 120
    item = "Kinetic_Ember_Cage"
    block(KINETIC, "Kinetic", "Ember_Cage", item, burner_model(), None, px.KINETIC + (TEAL, AMBER, PEARL))
    _made[0] = made


def build_mixer() -> None:
    """The mixer, its animations, and the basin and burner under it."""
    ramps = px.KINETIC
    made, _made[0] = _made[0], MIXER_SEEDS
    mixer = mixer_model()
    down = {"Head": (0, -MIXER_REACH, 0)}
    poses = [down, *spin_poses({anim.ROTOR: ("y", 1), "Whisk": ("y", 2)})]
    block(KINETIC, "Kinetic", "Mixer", "Kinetic_Mixer", mixer, [((-13, 0, -13), (13, 30, 13)), ((-4, 30, -4), (4, 32, 4))], ramps, poses=poses)
    mixer_anim = "Blocks/Infinite/Kinetic/Mixer_Spin.blockyanim"
    for reverse in (False, True):
        spin = anim.dipping("Head", "Whisk", "y", (0, -MIXER_REACH, 0), MIXER_DIP, DIP_HOLD_TURNS, DIP_SPAN, WHISK_RATIOS, reverse=reverse)
        write_small_json(KINETIC / "Common" / mixer_anim.replace(".blockyanim", "_Reverse.blockyanim" if reverse else ".blockyanim"), spin)

    def mixer_item(b):
        b["ParticleColor"] = "#123d8f"
        b["CustomModelAnimation"] = mixer_anim
        b["State"] = {"Definitions": spin_states(mixer_anim)}
        kinetic = b["BlockEntity"]["Components"]["InfiniteKinetic"]
        kinetic.update(Teeth=COG_TEETH, Dip=MIXER_DIP, Sound="SFX_Kinetic_Mixer", SoundBySpeed="Fixed", SoundEvery=MACHINE_SOUND_EVERY, SoundWhen="Working")

    edit_item(KINETIC, "Kinetic_Mixer", mixer_item)

    _made[0] = MIXER_SEEDS + 60
    tub = [((-15, 0, -15), (15, BASIN_RIM[1], 15))]
    block(KINETIC, "Kinetic", "Basin", "Kinetic_Basin", basin_model(), tub, ramps)
    spouts = {}
    for posts in (False, True):
        for way in (None, *SPOUTS):
            state = "_".join(([] if not posts else ["Posts"]) + ([] if way is None else ["Spout", way]))
            if not state:
                continue
            _made[0] = MIXER_SEEDS + 60
            block(KINETIC, "Kinetic", f"Basin_{state}", None, basin_model(way, posts), None, ramps)
            spouts[state] = {
                "CustomModel": f"Blocks/Infinite/Kinetic/Basin_{state}.blockymodel",
                "CustomModelTexture": [{"Texture": f"Blocks/Infinite/Kinetic/Basin_{state}.png", "Weight": 1}],
            }

    def basin_item(b):
        b["ParticleColor"] = "#123d8f"
        b["State"] = {"Definitions": spouts}

    edit_item(KINETIC, "Kinetic_Basin", basin_item)

    build_burners()
    build_ember_cage()
    save_png(mix_bits_picture(), KINETIC / "Common/Particles/Textures/Infinite/Kinetic_Mixing.png")
    _made[0] = made


WINDMILL_SEEDS = 1600
# How far from a windmill's axis a sail can be carried, in blocks either way across it: keep in step
# with KineticAnimation.ORBIT_REACH.
ORBIT_REACH = 10
SAIL_ANIMATIONS = "Blocks/Infinite/Kinetic/Sail"
SAIL_THICK = 4  # how deep the frame is, across the sail
SAIL_BAR = 3  # how wide each bar of its frame is
SAIL_CLAMP = 5  # each corner clamp's side, in the sail's plane
# The hub of the sail on a windmill's axis: an axle each way out of it, square, with a round brass cap
# on each end, a hair inside its block. The same both ways, as the sail may face either way; the
# bearing's boss reaches up to meet the near cap, a hair inside its own block, so the two never lie
# in one plane and flicker.
SAIL_AXLE = 4
SAIL_AXLE_LENGTH = 12
SAIL_CAP = 8
SAIL_FIXED = 1.9  # where each axle starts, inside the boss in the sail's middle
HUB = "Hub_"  # what only the hub's model shows
# Hidden marks, as far each way across the sail as a carried sail is ever drawn from its block (10
# blocks to the axis, and round it as far again and its corner): so that the game, which draws what
# a model's parts reach, draws a turning sail wherever its animation takes it.
SAIL_MARK = 25 * 32
MARK = "Mark_"
CONNECT_FRAMES = 30  # how long the hub takes to run out to the bearing, at 60 frames a second


def orbit_state(a: int, b: int) -> str:
    """The state of a carried block a and b blocks from its carrier's axis, along its model's X and
    Z: as KineticAnimation.orbitState names it."""
    def signed(n: int) -> str:
        return f"M{-n}" if n < 0 else str(n)

    return f"Orbit_{signed(a)}_{signed(b)}"


def windmill_bearing_model() -> Model:
    """The windmill's bearing: a stocky cobalt housing, brass on its stepped corners, on a bolted
    steel back plate, with a bolted brass collar round its top. In front turns a broad brass hub
    plate, ribbed in steel round a steel boss: the sails built on the block in front of it go round
    with it. At its back a shaft's end turns, coming out of the dark through the back plate."""
    blue = COBALT
    back, body = sh.rounded(30, 30, (2, 1)), sh.rounded(26, 26, (3, 2, 1))
    collar, hub, boss = sh.disc(28), sh.disc(30), sh.disc(12)
    hole = sh.disc(12)
    back_face = plinth_top(Outline(back, hole=hole_of(30, hole)), bolts=[(-13, -13), (10, -13), (-13, 10), (10, 10)])

    @spatial
    def recess(face, w, h, where, seed):
        """Inside the back plate's hole, round the shaft: dark, lit only at the hole's edge."""
        a, _, b = MODEL.local(where)
        r = np.hypot(a, b)
        return px.image(GRAPHITE, np.where(r > 5.2, 1, 0))

    hub_face = brass_face(Outline(hub, ROTOR, hole=hole_of(30, boss)))
    rib = plain(STEEL, tone=3, light=1, dark=2)
    return Model(
        [
            *sh.slab("Back", back & ~hole_of(30, hole), 0, 3, {"bottom": back_face, "top": plinth_top(Outline(back, hole=hole_of(30, body))), "*": steel_wall(MODEL, 0, 3)}),
            # The floor of the hole the shaft comes out of, a texel in.
            *sh.slab("Back_Hole", hole, 1, 3, {"bottom": recess()}, top=False, sides=False),
            *sh.slab("Body", body, 3, 21, {"top": enamel_top(blue, Outline(body, hole=sh.disc(28)[1:27, 1:27] & body)), "*": enamel_wall(blue, MODEL, 3, 21, corner=(10, 10))}, bottom=False),
            *sh.slab("Collar", collar, 21, 23, {"top": brass_face(Outline(collar), lit=True, bolts=[(-12, -2), (9, -2), (-2, -12), (-2, 9)]),
                                                "bottom": UNDERSIDE, "*": brass_wall(MODEL, 21, 23, tone=2)}),
            rotor(
                *shaft_parts(-16, -11),
                *sh.slab("Hub", hub, 7.5, 10.5, {"top": hub_face, "bottom": UNDERSIDE, "*": brass_wall(ROTOR, 7.5, 10.5, tone=2)}),
                # Sunk into the plate, so no face of theirs lies on its face.
                *[Box(f"Rib_{k}", pos=(0, 11, 0), rot=quat("y", 45 + 90 * k), size=(28, 2, 3), paint=rib, faces=("front", "back", "top", "left", "right")) for k in range(2)],
                # Up to the hub of the sail on its axis, as near the block's face as may be.
                *sh.slab("Boss", boss, 16 - PROUD - 6, 16 - PROUD, {"top": plinth_top(Outline(boss, ROTOR), bolts=[(-1, -1)]), "*": steel_wall(ROTOR, 16 - PROUD - 6, 16 - PROUD, dark=False)}, bottom=False),
            ),
        ]
    )


@painter
def sail_bar(face, w, h, seed):
    """A bar of a sail's frame: red enamel tiles, lit along one edge and dark along the other, a
    brass rivet every few texels along its broad faces."""
    t = 2 + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=0.35)
    if h >= 3:
        t[0, :] = 3
        t[-1, :] = 1
    if w >= 3:
        t[:, 0] = np.maximum(t[:, 0], 2)
    img = px.image(RED, np.clip(t, 0, RED.top))
    if face in ("top", "bottom") and min(w, h) >= 3:
        along = w >= h
        for k in range(3, max(w, h) - 2, 6):
            x, y = (k, h // 2) if along else (w // 2, k)
            img[y, x, :3] = BRASS(3)
            img[min(y + 1, h - 1) if along else y, x if along else min(x + 1, w - 1), :3] = BRASS(1)
    return img


@spatial
def canvas_paint(face, w, h, where, seed, fabric=IVORY):
    """Sail canvas, ivory, the same on both sides: three cloths sewn side by side along X, a dark
    seam stitched between each two, each billowing lighter down its middle; two rows of reef ties
    across; shadowed next to the frame round it and the batten across its middle."""
    a, _, b = ROTOR.local(where)
    fa = np.floor(a + 1e-6).astype(int)
    fb = np.floor(b + 1e-6).astype(int)
    t = np.full(fa.shape, 2)
    middle = np.isin(fa, (-10, -9, -1, 0, 8, 9))
    t = np.where(middle, 3, t)
    t = np.where(middle & (fb % 4 == 0), 2, t)
    ties = np.isin(fb, (-7, 6))
    t = np.where(ties & (fa % 2 == 0), 1, t)
    t = np.where(np.isin(fb, (-2, 1)), 1, t)
    t = np.where((np.abs(fa + 0.5) > 12) | (np.abs(fb + 0.5) > 12), 1, t)
    seam = np.isin(fa, (-5, 4))
    t = np.where(seam, 0, t)
    stitch = np.isin(fa, (-4, 5)) & (fb % 2 == 0)
    t = np.where(stitch, 1, t)
    return px.image(fabric, t)


def sail_model(cloth: bool, hub: bool = False, marks: bool = False, fabric=IVORY) -> Model:
    """A sail, flat across its model's Y, which faces along a windmill's axis; the same from both
    sides. A red enamel frame of four bars meets in a steel clamp at each corner. A sail spans it
    with ivory canvas, a brass batten across its middle; a bare frame has a red enamel cross
    instead, a steel boss where its bars cross. All under a node named Sail, in Rotor, which its
    animations move round the axis of what carries it."""
    k = SAIL_THICK
    inner = 16 - SAIL_BAR
    run = 2 * (16 - SAIL_CLAMP)
    at = 16 - SAIL_BAR / 2
    bar = sail_bar()
    parts: list[Node] = [
        Box("Bar_N", pos=(0, 0, -at), size=(run, k, SAIL_BAR), paint=bar, faces=("front", "back", "top", "bottom")),
        Box("Bar_S", pos=(0, 0, at), size=(run, k, SAIL_BAR), paint=bar, faces=("front", "back", "top", "bottom")),
        Box("Bar_W", pos=(-at, 0, 0), size=(SAIL_BAR, k, run), paint=bar, faces=("left", "right", "top", "bottom")),
        Box("Bar_E", pos=(at, 0, 0), size=(SAIL_BAR, k, run), paint=bar, faces=("left", "right", "top", "bottom")),
    ]
    clamp = clamp_paint()
    c = 16 - SAIL_CLAMP / 2
    parts += [Box(f"Clamp_{i}", pos=(sx * c, 0, sz * c), size=(SAIL_CLAMP, k + 2, SAIL_CLAMP), paint=clamp) for i, (sx, sz) in enumerate(CORNERS)]
    if cloth:
        span = 2 * inner + 1  # into the bars, so its edges never show
        parts += [
            Box("Canvas", pos=(0, 0, 0), size=(span, 1, span), paint=canvas_paint(fabric), faces=("top", "bottom")),
            Box("Batten", pos=(0, 0, 0), size=(span, 2, 2), paint=plain(BRASS, tone=3), faces=("front", "back", "top", "bottom")),
        ]
    else:
        span = 2 * inner + 1
        parts += [
            Box("Cross_X", pos=(0, 0, 0), size=(span, 2, 2), paint=sail_bar(), faces=("front", "back", "top", "bottom")),
            Box("Cross_Z", pos=(0, 0, 0), size=(2, 3, span), paint=sail_bar(), faces=("left", "right", "top", "bottom")),
            Box("Boss", pos=(0, 0, 0), size=(5, k, 5), paint=clamp_paint()),
        ]
    if hub:
        parts += hub_parts(cloth)
    nodes: list[Node] = [rotor(Node("Sail", children=parts))]
    if marks:
        nodes += [
            Box(f"{MARK}{i}", pos=(sx * SAIL_MARK, 16, sz * SAIL_MARK), size=(1, 1, 1), paint=plain(STEEL), hidden=True)
            for i, (sx, sz) in enumerate(CORNERS)
        ]
    return Model(nodes)


def hub_parts(cloth: bool) -> list[Node]:
    """The hub of the sail on a windmill's axis, its axle each way to its brass caps: one end meets
    the bearing's boss, whichever way the sail faces, and the other caps the windmill's front. A
    sail gets a steel boss in its middle for them; a frame has one."""
    parts: list[Node] = []
    if cloth:
        parts.append(Box(f"{HUB}Boss", pos=(0, 0, 0), size=(5, SAIL_THICK, 5), paint=clamp_paint()))
    middle = SAIL_FIXED + SAIL_AXLE_LENGTH / 2
    for way, name in ((-1, "Back"), (1, "Front")):
        parts.append(Box(f"{HUB}Axle_{name}", pos=(0, way * middle, 0), size=(SAIL_AXLE, SAIL_AXLE_LENGTH, SAIL_AXLE),
                         paint=plain(STEEL, tone=3), faces=("front", "back", "left", "right")))
        cap = SAIL_FIXED + SAIL_AXLE_LENGTH
        parts += sh.slab(f"{HUB}Cap_{name}", sh.disc(SAIL_CAP), *sorted((way * cap, way * (cap + 2))), plain(BRASS, tone=3))
    return parts


def sail_block(item_id: str, name: str, cloth: bool, hitbox, ramps) -> None:
    """A sail's three models, which share a texture: as it stands, as the hub on a windmill's axis,
    and carried round it, with the marks that keep the game drawing it. And its icon and hitbox."""
    _made[0] = WINDMILL_SEEDS + 60
    full = sail_model(cloth, hub=True, marks=True)
    full.pack()
    write_report(item_id, full, ramps)
    folder = KINETIC / "Common/Blocks/Infinite/Kinetic"
    save_png(full.texture, folder / f"{name}.png")
    data = full.to_json()

    def without(nodes, prefixes):
        return [dict(n, children=without(n["children"], prefixes)) for n in nodes if not n["name"].startswith(prefixes)]

    for suffix, dropped in (("", (HUB, MARK)), ("_Hub", (MARK,)), ("_Orbit", (HUB,))):
        write_json(folder / f"{name}{suffix}.blockymodel", dict(data, nodes=without(data["nodes"], dropped)))
    write_json(KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{item_id}.json", hitbox_json(hitbox))
    _made[0] = WINDMILL_SEEDS + 60
    shown = sail_model(cloth)
    shown.pack()
    save_png(render_icon(shown, model_rotation=tilt("x", 90)), KINETIC / f"Common/Icons/ItemsGenerated/{item_id}.png")
    MODELS[item_id] = (shown, tilt("x", 90))


def build_windmill() -> None:
    """The windmill's bearing, its sails, and the animations that carry them round."""
    ramps = px.KINETIC
    made, _made[0] = _made[0], WINDMILL_SEEDS
    block(KINETIC, "Kinetic", "Windmill_Bearing", "Kinetic_Windmill_Bearing", windmill_bearing_model(), [((-16, 0, -16), (16, 32, 16))], ramps, poses=spin_poses({anim.ROTOR: ("y", 1)}))
    spin = "Blocks/Infinite/Rotor_Spin.blockyanim"

    def bearing_item(b):
        b["ParticleColor"] = "#123d8f"
        b["CustomModelAnimation"] = spin
        b["State"] = {"Definitions": spin_states(spin)}

    edit_item(KINETIC, "Kinetic_Windmill_Bearing", bearing_item)

    orbits = {}
    for a in range(-ORBIT_REACH, ORBIT_REACH + 1):
        for b in range(-ORBIT_REACH, ORBIT_REACH + 1):
            if a == 0 and b == 0:
                continue
            name = orbit_state(a, b)
            path = f"{SAIL_ANIMATIONS}/{name}.blockyanim"
            write_small_json(KINETIC / "Common" / path, anim.orbit((a, b)))
            orbits[name] = {"CustomModelAnimation": path}
    hitbox = [((-16, 16 - SAIL_THICK / 2 - 1, -16), (16, 16 + SAIL_THICK / 2 + 1, 16))]
    connect = f"{SAIL_ANIMATIONS}/Connect.blockyanim"
    cap = SAIL_AXLE_LENGTH
    write_json(KINETIC / "Common" / connect, anim.telescoping(
        {f"{HUB}Axle_Back": (SAIL_AXLE_LENGTH, -1), f"{HUB}Axle_Front": (SAIL_AXLE_LENGTH, 1)},
        {box.name: (-cap if "Back" in box.name else cap) for box in hub_parts(False) if "Cap" in box.name},
        CONNECT_FRAMES))
    for item_id, name, cloth, colour in (("Kinetic_Sail", "Sail", True, "#f2e9d6"), ("Kinetic_Sail_Frame", "Sail_Frame", False, "#b21e1e")):
        sail_block(item_id, name, cloth, hitbox, ramps)
        model = f"Blocks/Infinite/Kinetic/{name}"

        def sail_item(b, colour=colour, model=model):
            b["ParticleColor"] = colour
            b["CustomModelAnimation"] = spin
            states = {state: dict(orbit, CustomModel=f"{model}_Orbit.blockymodel") for state, orbit in orbits.items()}
            # On the axis: the hub, turning there; and once, as the windmill starts, running out to its bearing.
            states[orbit_state(0, 0)] = {"CustomModel": f"{model}_Hub.blockymodel", "CustomModelAnimation": spin}
            states["Connect"] = {"CustomModel": f"{model}_Hub.blockymodel", "CustomModelAnimation": connect,
                                 "CustomModelAnimationSpeed": 1, "Looping": False}
            b["State"] = {"Definitions": states}

        edit_item_of_many_states(KINETIC, item_id, sail_item)
    from power_colours import sails
    sails()
    _made[0] = made


# --- 0.5: the drill -------------------------------------------------------------------------------

DRILL_SEEDS = 1700
DRILL_FRONT = 17  # where its casing ends: the steel bezel round the bit stands on it
DRILL_BEZEL = 2  # how thick the bezel is
DRILL_OPENING = 18  # across the bezel's opening, a texel clear of the bit's collar all round
# The bit's steps, from its collar out to its point: (across, from, to), up the model. Its point
# reaches past the block's front, into what it drills.
DRILL_STEPS = ((16, 17, 21), (14, 21, 23), (12, 23, 25), (10, 25, 27), (8, 27, 29), (6, 29, 31), (4, 31, 33), (2, 33, 35))
DRILL_FLUTES = 3  # spiral grooves round the bit
DRILL_TWIST = 0.05  # how far round a groove goes, in turns, for each texel it climbs
# Solid as far as its bezel; the bit stands out of the hitbox, for the drill to hurt what walks into it.
DRILL_HITBOX = [((-16, 0, -16), (16, DRILL_FRONT + DRILL_BEZEL, 16))]


def flute(a, hh, b):
    """How far round from the nearest of the bit's grooves each texel is, as a share of the way to the
    next (0 in a groove's middle): the grooves climb the bit in a spiral, so turning it they run."""
    turn = (np.degrees(np.arctan2(-b, a)) % 360) / 360
    return np.abs(((turn * DRILL_FLUTES + hh * DRILL_TWIST * DRILL_FLUTES) % 1) - 0.5) * 2


@spatial
def bit_wall(face, w, h, where, seed, frame, y1):
    """The side of a step of the drill's bit: bright steel cut by its spiral grooves, dark where they
    bite in and lit along their trailing edge, a lit lip at the step's top."""
    a, hh, b = frame.local(where)
    row = _row(hh, y1)
    t = 3 + px.tiles(wall_u(face, a, b), hh, seed, tw=2, th=2, p=0.4, up=0.4)
    groove = flute(a, hh, b)
    t = np.where(groove > 0.78, 0, np.where(groove > 0.66, 1, np.where(groove < 0.12, 4, t)))
    t = np.where((row == 0) & (groove <= 0.66), 4, t)
    return px.image(STEEL, np.clip(t, 0, 4))


@spatial
def bit_top(face, w, h, where, seed, outline):
    """A step of the bit seen from the front: steel, its grooves running in to the point, lit at its
    outer edge, in shadow where the next step stands on it."""
    e, rim, a, hh, b = outline.at(where)
    t = 3 + px.tiles(a, b, seed, tw=2, th=2, p=0.4, up=0.4)
    groove = flute(a, hh, b)
    t = np.where(groove > 0.78, 0, np.where(groove > 0.66, 1, t))
    t = np.where((e == 0) & (groove <= 0.66), 4, t)
    t = np.where(rim == 0, 1, t)
    return px.image(STEEL, np.clip(t, 0, 4))


def drill_model() -> Model:
    """The drill: a cobalt enamel casing, brass on its stepped corners and riveted at its back, where
    a shaft keys into its brass coupling. At its front (the model's top) a bolted brass collar rings
    a stepped steel bit, cut by spiral grooves that run as it turns, its point reaching past the
    block into what it drills; the bit and the coupling turn with the shaft. It looks the same
    whichever way it faces."""
    blue = COBALT
    y0, y1 = 2, DRILL_FRONT
    body = sh.rounded(30, 30, (2, 1))
    collar_d = DRILL_OPENING + 8
    opening = sh.disc(DRILL_OPENING)
    collar = sh.disc(collar_d) & ~hole_of(collar_d, opening)
    coupling = sh.disc(14)

    back = Outline(body, hole=hole_of(30, sh.disc(16)))

    @spatial
    def back_face(face, w, h, where, seed):
        """The back, riveted at its corners; the gap round the coupling dark."""
        img = enamel_top(blue, back, rivets=[(-13, -13), (11, -13), (-13, 11), (11, 11)])(face, w, h, where)
        _, _, a, _, b = back.at(where)
        img[np.hypot(a, b) < 8.2, :3] = GRAPHITE(0)
        return img

    front = Outline(body, hole=hole_of(30, sh.disc(collar_d)))
    front_paint = enamel_top(blue, front, rivets=[(-13, -13), (11, -13), (-13, 11), (11, 11)])

    @spatial
    def front_face(face, w, h, where, seed):
        """The casing's front round the collar; dark in the gap between the collar and the bit."""
        img = front_paint(face, w, h, where)
        _, _, a, _, b = front.at(where)
        img[np.hypot(a, b) < DRILL_OPENING / 2 + 0.6, :3] = GRAPHITE(0)
        return img

    collar_top = brass_face(Outline(collar, hole=hole_of(collar_d, opening)), lit=True, bolts=[(-10, -2), (8, -2), (-2, -10), (-2, 8)])
    collar_side = brass_wall(MODEL, y1, y1 + DRILL_BEZEL, tone=2)

    @spatial
    def collar_wall(face, w, h, where, seed):
        """Brass outside; dark where it lines the opening."""
        a, hh, b = MODEL.local(where)
        img = collar_side(face, w, h, where)
        inner = np.hypot(a, b) < DRILL_OPENING / 2 + 0.6
        img[inner, :3] = BRASS.map(np.where(_row(hh, y1 + DRILL_BEZEL) == 0, 1, 0))[inner]
        return img

    bit = []
    for i, (across, lo, hi) in enumerate(DRILL_STEPS):
        step = sh.disc(across)
        nxt = DRILL_STEPS[i + 1][0] if i + 1 < len(DRILL_STEPS) else None
        hole = hole_of(across, sh.disc(nxt)) if nxt else None
        top = bit_top(Outline(step, ROTOR, hole=hole))
        bit += sh.slab(f"Bit_{i}", step, lo - 16, hi - 16, {"top": top, "*": bit_wall(ROTOR, hi - 16)}, bottom=False)
    return Model(
        [
            *sh.slab("Casing", body, y0, y1, {"bottom": back_face(), "top": front_face(), "*": enamel_wall(blue, MODEL, y0, y1, corner=(12, 12))}),
            *sh.slab("Collar", collar, y1, y1 + DRILL_BEZEL, {"top": collar_top, "*": collar_wall()}, bottom=False),
            rotor(
                *sh.slab("Coupling", coupling, -16, -14 + PROUD, {"bottom": socket_face(Outline(coupling, ROTOR)), "*": brass_wall(ROTOR, -16, -14, tone=2)}, top=False),
                *bit,
            ),
        ]
    )


def build_drill() -> None:
    made, _made[0] = _made[0], DRILL_SEEDS
    block(KINETIC, "Kinetic", "Drill", "Kinetic_Drill", drill_model(), DRILL_HITBOX, px.KINETIC, icon_rotation=FAN_ICON, poses=spin_poses({anim.ROTOR: ("y", 1)}))
    _made[0] = made


# --- 0.5: crushing wheels, and the crushed ore they make -----------------------------------------

CRUSHING_SEEDS = 1800
CRUSHED_SEEDS = 1900
WHEEL_DRUM = 54  # across its stone drum
WHEEL_REACH = 31  # how far its ridges reach from the axle: a pair's pass two texels apart, in the middle of the gap
WHEEL_RIDGES = 16
WHEEL_RIDGE = 4  # how wide each ridge is
WHEEL_FACE = 13  # where its drum ends, from its middle along the axle
WHEEL_HUB = 30  # across the cobalt plate on each end
WHEEL_BOSS = 14  # across the brass boss on each plate, round the shaft
# The bolts round each plate, two texels across: six, a quarter of the way in from its edge.
WHEEL_BOLTS = tuple((int(round(10 * math.cos(math.radians(60 * k + 30)))) - 1, int(round(10 * math.sin(math.radians(60 * k + 30)))) - 1) for k in range(6))


@spatial
def crusher_face(face, w, h, where, seed, outline):
    """An end of a crushing wheel's drum: rough-dressed stone in chips a tone apart, jointed into
    eight blocks, lit at its outer edge, dark round the plate that stands on it."""
    e, rim, a, _, b = outline.at(where)
    t = 2 + px.tiles(a, b, seed, tw=3, th=2, p=0.45, up=0.5)
    ang = np.degrees(np.arctan2(-b, a)) % 45
    t = np.where((ang < 2.2) & (np.hypot(a, b) > WHEEL_HUB / 2 + 1), 0, t)
    t = np.where((ang >= 2.2) & (ang < 4.4) & (np.hypot(a, b) > WHEEL_HUB / 2 + 1), np.maximum(t, 3), t)
    t = np.where(e == 0, np.maximum(t, 3), t)
    t = np.where(rim == 0, 0, t)
    return px.image(STEEL, t)


@spatial
def tread_wall(face, w, h, where, seed, frame, y0, y1):
    """A crushing wheel's tread between its ridges: rough stone, lit along its upper edge, dark at its foot."""
    a, hh, b = frame.local(where)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    t = 1 + px.tiles(wall_u(face, a, b), hh, seed, tw=2, th=3, p=0.5, up=0.45)
    t = np.where(row == 0, 3, np.where(row == n - 1, 0, t))
    return px.image(STEEL, t)


@painter
def ridge(face, w, h, seed, kind):
    """A stone ridge on a crushing wheel's tread: lit at its tip, rough on its flanks, dark at its foot."""
    xx, yy = px.grid(w, h)
    t = 2 + px.tiles(xx, yy, seed, tw=2, th=2, p=0.45, up=0.45)
    if kind == "tip":
        t = np.where(yy == 0, 4, np.where(yy == h - 1, 1, np.maximum(t, 3)))
    elif kind == "flank":
        t = np.where(yy == 0, 2, np.where(yy == h - 1, 0, np.minimum(t, 2)))
    else:
        t = np.where((xx == 0) | (xx == w - 1), 3, t)
    return px.image(STEEL, np.clip(t, 0, 4))


def ridge_paint() -> dict:
    """Two opposite ridges in one bar: a ridge's tip at both ends."""
    tip, flank, end = ridge(kind="tip"), ridge(kind="flank"), ridge(kind="end")
    return {"top": end, "bottom": end, "left": tip, "right": tip, "front": flank, "back": flank}


def crushing_wheel_model() -> Model:
    """A crushing wheel: a drum of rough-dressed stone, near two blocks across and a block deep,
    gripping with sixteen stone ridges round its tread; on each end a cobalt plate bolted in
    brass, with a brass boss round the shaft. It all turns with the shaft. Two side by side meet in
    the middle of the block between them, their ridges passing a hair apart."""
    drum = sh.disc(WHEEL_DRUM)
    hub = sh.disc(WHEEL_HUB)
    boss = around(WHEEL_BOSS, SHAFT)
    f = WHEEL_FACE
    drum_face = crusher_face(Outline(drum, ROTOR, hole=hole_of(WHEEL_DRUM, hub)))
    hub_face = enamel_top(COBALT, Outline(hub, ROTOR, hole=hole_of(WHEEL_HUB, sh.disc(WHEEL_BOSS))), rivets=WHEEL_BOLTS)
    boss_face = brass_face(Outline(boss, ROTOR, hole=hole_of(WHEEL_BOSS, SHAFT)), lip=1)
    return Model(
        [
            rotor(
                *shaft_parts(),
                *sh.slab("Drum", drum, -f, f, {"top": drum_face, "bottom": drum_face, "*": tread_wall(ROTOR, -f, f)}),
                *sh.bars("Ridge", WHEEL_RIDGES, WHEEL_REACH, WHEEL_RIDGE, 2 * f - 2, ridge_paint()),
                *sh.slab("Hub_Top", hub, f, f + 2, {"top": hub_face, "*": enamel_wall(COBALT, ROTOR, f, f + 2, shaded_top=False)}, bottom=False),
                *sh.slab("Hub_Bottom", hub, -f - 2, -f, {"bottom": hub_face, "*": enamel_wall(COBALT, ROTOR, -f - 2, -f, shaded_top=False)}, top=False),
                *sh.slab("Boss_Top", boss, f + 2, 16, {"top": boss_face, "*": brass_wall(ROTOR, f + 2, 16, tone=2)}, bottom=False),
                *sh.slab("Boss_Bottom", boss, -16, -f - 2, {"bottom": boss_face, "*": brass_wall(ROTOR, -16, -f - 2, tone=2)}, top=False),
            )
        ]
    )


# Lumps of crushed ore, each from one corner to the other, in texels: four on the floor a texel
# apart, two sunk into them, and two strays. No two have faces in one plane where they meet, so
# none flicker.
CRUSHED_LUMPS = (
    ((-8, 0, -6), (-2, 4, 0)),
    ((-1, 0, -7), (5, 5, -2)),
    ((1, 0, -1), (8, 3, 6)),
    ((-7, 0, 1), (0, 4, 7)),
    ((-5, 2, -4), (2, 7, 2)),
    ((3, 2, 1), (7, 6, 5)),
    ((9, 0, -5), (11, 2, -3)),
    ((-10, 0, 4), (-8, 2, 6)),
)


@spatial
def crushed_lump(face, w, h, where, seed, ramp):
    """A lump of crushed ore: the metal glinting on its top, grey rock showing through here and
    there; darker down its sides, lit along their top edge, darkest at its foot."""
    a, hh, b = MODEL.local(where)
    ai, hi, bi = (np.floor(v + 1e-6).astype(int) for v in (a, hh, b))
    if face in ("top", "bottom"):
        n = px.hash2(ai, bi, seed)
        t = np.where(n < 0.25, 2, np.where(n < 0.8, 3, 4)) if face == "top" else np.zeros_like(ai)
        rock = (px.hash2(ai + 11, bi - 5, seed + 3) < 0.2) & (face == "top")
        stone = np.where(px.hash2(ai - 2, bi + 9, seed + 5) < 0.5, 2, 3)
    else:
        u = wall_u(face, ai, bi)
        n = px.hash2(u, hi, seed)
        row = _row(hh, hh.max() + 0.5)
        foot = hi == int(np.floor(hh.min() + 1e-6))
        t = np.where(n < 0.4, 1, 2)
        t = np.where(row == 0, 3, np.where(foot, 0, t))
        rock = (px.hash2(u + 7, hi + 3, seed + 3) < 0.2) & (row > 0) & ~foot
        stone = np.where(px.hash2(u - 4, hi, seed + 5) < 0.5, 1, 2)
    img = px.image(ramp, t)
    grey = px.image(STEEL, stone)
    img[rock] = grey[rock]
    return img


def crushed_model(ramp) -> Model:
    """Crushed ore, as an item: a little pile of lumps."""
    paint = crushed_lump(ramp)
    return Model([box_at(f"Lump_{k}", lo, hi, paint) for k, (lo, hi) in enumerate(CRUSHED_LUMPS)])


def build_crushing() -> None:
    """The crushing wheel; and the crushed ores it makes, all of one model, painted each its own metal."""
    made, _made[0] = _made[0], CRUSHING_SEEDS
    block(KINETIC, "Kinetic", "Crushing_Wheel", "Kinetic_Crushing_Wheel", crushing_wheel_model(), None, px.KINETIC, icon_rotation=tilt("x", 55), poses=spin_poses({anim.ROTOR: ("y", 1)}))
    folder = KINETIC / "Common/Items/Infinite"
    for metal_name in ORES:
        _made[0] = CRUSHED_SEEDS
        ramp = px.METALS[metal_name]
        model = crushed_model(ramp)
        model.pack()
        write_report(f"Crushed_{metal_name}", model, (ramp, STEEL))
        model.save(folder / "Crushed.blockymodel", folder / f"Crushed_{metal_name}.png")
        save_png(render_icon(model, margin=0.08), KINETIC / f"Common/Icons/ItemsGenerated/Kinetic_Crushed_{metal_name}.png")
    _made[0] = made


# --- Saw and harvester -------------------------------------------------------------------------


@painter
def field_panel(face, w, h, seed, enamel):
    """Bolt-on enamel panels with a brass bead and a shadow under the rolled edge."""
    xx, yy = px.grid(w, h)
    t = enamel.key + px.tiles(xx, yy, seed, tw=4, th=3, p=.38)
    t[(xx == 0) | (yy == 0)] = enamel.top
    t[(xx == w - 1) | (yy == h - 1)] = 0
    t[(xx == w - 2) | (yy == h - 2)] = 1
    img = px.image(enamel, t)
    if min(w, h) >= 8:
        for y in (1, h - 3):
            px.rect(img, BRASS, 2 if y == 1 else 1, 1, y, w - 2, y)
            for x in (2, w - 4):
                px.screw(img, x, y, BRASS)
    if w >= 14 and h >= 10 and face in SIDES:
        for y in range(5, h - 4, 3):
            px.rect(img, GRAPHITE, 0, 5, y, w - 6, y)
            px.rect(img, enamel, enamel.key + 1, 5, y + 1, w - 6, y + 1)
    return img


@spatial
def saw_disc(face, w, h, where, seed):
    """Polished steel with concentric tool marks, light on the rim and three dark expansion slots."""
    _, y, z = ROTOR.local(where)
    r, a = np.hypot(y, z), np.arctan2(y, z)
    glint = np.cos(2 * a + .31) + np.sin(4 * a + .2)
    t = np.where(glint > .75, 4, np.where(glint < -.75, 1, 3))
    t = np.where(r < 7, 2, t)
    t = np.where((r > 8) & (r < 9), t - 1, t)
    t = np.where(r > 11.9, 4, t)
    img = px.image(STEEL, t)
    img[(r > 9) & (np.cos(3 * a + .15 * r) > .985), :3] = GRAPHITE(0)
    return img


def saw_model() -> Model:
    pieces = []
    # The throat is four texels across. The disc turns clear of both cheeks and the lower drive.
    for sign, end in ((-1, "Left"), (1, "Right")):
        pieces.extend([
            Box(end + "Case", (8 * sign, 11, 0), size=(12, 20, 28), paint=field_panel(RED)),
            Box(end + "Foot", (9.75 * sign, 1, 0), size=(10, 2.04, 30), paint=plain(GRAPHITE)),
            Box(end + "Deck", (8 * sign, 22, 0), size=(12, 2, 32), paint=plain(BRASS, 2)),
            Box(end + "Slide", (8 * sign, 23.5, 0), size=(10, 1, 30), paint=field_panel(RED)),
            Box(end + "Guide", (sign * 3, 23.6, 0), size=(1, 1, 31), paint=plain(STEEL)),
            Box(end + "Inset", (14 * sign, 16, 0), size=(1, 12, 12), paint=plain(GRAPHITE)),
        ])
        for z in (-1, 1):
            pieces.extend([
                Box(end + "Rail" + str(z), (12.3 * sign, 11, z * 14), size=(4, 18, 2), paint=plain(BRASS)),
                Box(end + "Shoe" + str(z), (12.35 * sign, 4, z * 14), size=(5, 4, 3), paint=foot_paint()),
            ])
    steel = saw_disc()
    wheel = sh.slab("Blade", sh.disc(25), -1 - PROUD, 1 + PROUD,
                    {"top": steel, "bottom": steel, "*": plain(STEEL, 2)})
    wheel += sh.bars("Edge", 16, 15, 3, 2, plain(STEEL, 3))
    # Each side of the centre shaft comes out through a recessed brass socket.
    for sign, end in ((-1, "Left"), (1, "Right")):
        wheel += sh.slab(end + "Collar", sh.disc(10), sign * 15 - .5, sign * 15 + .5, plain(BRASS, 3))
        wheel += sh.slab(end + "Spindle", sh.disc(6), sign * 15 - 1, sign * 15 + 1, plain(STEEL))
    pieces.append(sh.standing("Blade", (0, 16, 0), "+X", wheel, spin="Spindle"))
    pieces.append(Node("Coupling", pos=(0, .4, 0), children=sh.slab("Socket", sh.disc(8), -.4, .4, plain(BRASS))))
    return Model(pieces)


def harvester_model() -> Model:
    pieces = [
        Box("Hood", (0, 18, -10), size=(30, 17, 9), paint=field_panel(COBALT)),
        Box("Crown", (0, 27, -10), size=(26, 2, 8), paint=field_panel(COBALT)),
        Box("Feed", (0, 9, -8), size=(26, 7, 6), paint=plain(GRAPHITE)),
        Box("Apron", (0, 4, 3), size=(29, 2, 20), paint=field_panel(COBALT)),
        Box("Comb", (0, 4, 13), size=(28, 2.1, 2), paint=plain(BRASS)),
    ]
    for x in range(-12, 13, 3):
        pieces.append(Box(f"Finger{x}", (x, 4, 14.5), size=(2, 1, 3), paint=plain(STEEL, 3)))
    for sign, end in ((-1, "Left"), (1, "Right")):
        pieces.extend([
            Box(end + "Support", (13.5 * sign, 15, 2), size=(3.02, 18, 14), paint=field_panel(COBALT)),
            Box(end + "Foot", (13 * sign, 2, -2), size=(4, 4, 20), paint=plain(GRAPHITE)),
            Box(end + "Band", (11 * sign, 25, -10), size=(3, 7, 10), paint=plain(BRASS)),
            Box(end + "Pin", (14 * sign, 16, 7), size=(3, 6, 6), paint=plain(BRASS, 3)),
        ])
    # Opposed spiders carry four slats down the front and back over the cutter bar.
    reel = sh.slab("Barrel", sh.disc(8), -12, 12, plain(COBALT))
    for sign in (-1, 1):
        reel += sh.bars(f"Arm{sign}", 4, 9, 3, 2, plain(BRASS, 3), y=sign * 10)
        reel += sh.slab(f"Ring{sign}", sh.disc(10), sign * 10 - 1.5, sign * 10 + 1.5, plain(BRASS))
    for k in range(4):
        angle = k * 90
        reel.append(Box(f"Rake{k}", sh.turned((8.5, 0, 0), angle), rot=quat("y", angle),
                        size=(2, 23, 2), paint=plain(STEEL, 2)))
        for i in range(-6, 7, 3):
            reel.append(Box(f"Tine{k}_{i}", sh.turned((9, i, 1.5), angle), rot=quat("y", angle),
                            size=(2, 1, 3), paint=plain(BRASS, 3)))
    pieces.append(sh.standing("Reel", (0, 16, 5), "+X", reel, spin="Reel"))
    # Only the two exposed axle ends turn with the reel.
    caps = []
    for side in (-1, 1):
        caps += sh.slab(f"Stub{side}", sh.disc(7), side * 15 - 1, side * 15 + 1, plain(STEEL))
    pieces.append(sh.standing("Axle", (0, 16, 0), "+X", caps, spin="Axle"))
    return Model(pieces)


TIMBER = {
    "Blackwood": (GRAPHITE, STEEL), "Darkwood": (COPPER, GRAPHITE), "Deadwood": (STEEL, IVORY),
    "Drywood": (IVORY, COPPER), "Goldenwood": (BRASS, IVORY), "Greenwood": (TEAL, BRASS),
    "Hardwood": (COPPER, BRASS), "Lightwood": (IVORY, BRASS), "Redwood": (RED, COPPER),
    "Softwood": (BRASS, COPPER), "Tropicalwood": (COPPER, IVORY),
}


@spatial
def timber_grain(face, w, h, where, seed, bark, core):
    x, y, z = MODEL.local(where)
    if face in ("top", "bottom"):
        r = np.maximum(np.abs(x - .5), np.abs(z + .5))
        img = px.image(core, 2 + np.floor(r).astype(int) % 2)
        img[r > 5, :3] = bark(1)
        img[(r > 1) & (r < 4) & (x < 0) & (z > 0), :3] = core(1)
        return img
    u = np.floor(x + z)
    tone = 2 + px.tiles(u, y, seed, tw=2, th=6, p=.55)
    tone = np.where((u + 1) % 5 == 0, 1, tone)
    tone = np.where(y < 7, 0, np.where(y > 25, 4, tone))
    img = px.image(bark, tone)
    stripe = (u % 7 == 0) & (y > 8) & (y < 23)
    img[stripe, :3] = core(2)
    return img


def build_timber() -> None:
    made = _made[0]
    for wood, colours in TIMBER.items():
        _made[0] = 10600
        model = Model(sh.slab("Timber", sh.disc(12), 6, 26, timber_grain(*colours)))
        model.pack()
        write_report("Stripped_" + wood, model, px.KINETIC)
        folder = KINETIC / "Common/Items/Infinite"
        model.save(folder / "Stripped.blockymodel", folder / f"Stripped_{wood}.png")
        save_png(render_icon(model, model_rotation=tilt("z", -55), margin=.08),
                 KINETIC / f"Common/Icons/ItemsGenerated/Kinetic_Stripped_{wood}.png")
    _made[0] = made


def build_field_tools() -> None:
    old, _made[0] = _made[0], 10200
    for name, make, turns, height in (
        ("Mechanical_Saw", saw_model, {"Spindle": ("x", 1), "Coupling": ("y", 1)}, 24),
        ("Harvester", harvester_model, {"Reel": ("x", 1), "Axle": ("x", 1)}, 27),
    ):
        model = make()
        block(KINETIC, "Kinetic", name, "Kinetic_" + name, model, [((-15, 0, -15), (15, height, 15))],
              px.KINETIC, poses=spin_poses(turns))
        for reverse in (False, True):
            clip = name + ("_Reverse" if reverse else "")
            write_json(KINETIC / f"Common/Blocks/Infinite/Kinetic/{clip}.blockyanim", anim.turns(turns, reverse))
    _made[0] = old


# --- Clutch and gearshift -----------------------------------------------------------------------


def transmission_model(clutch: bool, sequenced: bool = False) -> Model:
    """Two ends of a shaft. The clutch exposes its friction plates between the supports.
    The gearshift has a pair of eight-tooth gears in each inspection window."""
    colour = RED if clutch else COBALT
    cover = sh.rounded(24, 24, (2, 1))
    rim = sh.rounded(28, 26, (2, 1))
    end = sh.disc(14)
    enamel_face = enamel_top(colour, Outline(cover, hole=hole_of(24, end)),
                             rivets=[(-10, -10), (-10, 8), (8, -10), (8, 8)])
    parts = []
    for name, sign in (("Front", 1), ("Back", -1)):
        y = 4 if sign < 0 else 26
        band = 6 if sign < 0 else 24
        trim = brass_face(Outline(rim), lit=True)
        parts += [
            *sh.slab(name + "Lid", cover, y, y + 2, {
                "top": enamel_face, "bottom": enamel_face, "*": enamel_wall(colour, MODEL, y, y + 2, shaded_top=False)}),
            *sh.slab(name + "Trim", rim, band, band + 2, {
                "top": trim, "bottom": trim, "*": brass_wall(MODEL, band, band + 2)}),
        ]
        # The brass socket and protruding steel shaft turn together, flush with the next block.
        shaft = Node(name, (0, 16, 0))
        a, b = (12, 14) if sign > 0 else (-14, -12)
        hole = socket_face(Outline(end, ROTOR))
        shaft.add(*sh.slab(name + "Bearing", end, a, b, {
            "top": hole, "bottom": hole, "*": brass_wall(ROTOR, a, b)}))
        shaft.add(*shaft_parts(14, 16, name=name + "Stub") if sign > 0 else
                  shaft_parts(-16, -14, name=name + "Stub"))
        if clutch:
            shaft.add(*shaft_parts(4, 8, name=name + "Axle") if sign > 0 else
                      shaft_parts(-8, -4, name=name + "Axle"))
            plate = sh.disc(18)
            face = brass_face(Outline(plate, ROTOR), rivets=[(-1, -8), (6, -1), (-1, 6), (-8, -1)])
            a, b = (1, 4) if sign > 0 else (-4, -1)
            friction = sh.disc(16)
            shoe = recess_face(Outline(friction, ROTOR))
            jaw = Node(name + "Plate").add(
                *sh.slab(name + "Disc", plate, a, b, {
                    "top": face, "bottom": face, "*": brass_wall(ROTOR, a, b)}),
                *sh.slab(name + "Lining", friction, min(0, sign), max(0, sign), {
                    "top": shoe, "bottom": shoe, "*": graphite_wall(ROTOR, min(0, sign), max(0, sign))}),
            )
            # Steel keys on the rim make the driving plate easy to follow when the clutch opens.
            for i in range(4):
                jaw.add(Box(f"{name}Key{i}", sh.turned((9, (a + b) / 2, 0), i * 90),
                            rot=quat("y", i * 90), size=(2, 2, 4), paint=plain(STEEL, tone=2)))
            shaft.add(jaw)
        parts.append(shaft)
    if sequenced:
        return sequencer_case(parts)
    if clutch:
        for i, (sx, sz) in enumerate(CORNERS):
            parts.append(Box(f"Post{i}", (11 * sx, 16, 9 * sz), size=(4, 16, 4),
                             paint=enamel_wall(RED, MODEL, 8, 24), faces=SIDES))
    else:
        parts += sh.slab("Housing", sh.rounded(24, 20, (2, 1)), 8, 24, {
            "*": enamel_wall(COBALT, MODEL, 8, 24, corner=(9, 7))}, top=False, bottom=False)
        for side, direction, z in (("Near", "+Z", 10), ("Far", "-Z", -10)):
            for j in range(2):
                parts.append(face_gear(f"{side}{j}", (-6.5 + 13 * j, 16, z), direction, 8, 10, 4,
                                       phase=j * 22.5, reach=2, rim_w=1))

    handles = Node("Handles")
    selector = Node("Selector")
    for sign in (-1, 1):
        # A small flag along the trim repeats the switch position on the two other faces.
        parts += [
            Box(f"Bezel{sign}", (0, 26.25, 13 * sign), size=(12, 4, 2), paint=plain(BRASS, tone=2)),
            Box(f"Window{sign}", (0, 26, 14 * sign), size=(10, 3, 1), paint=plain(GRAPHITE, tone=1)),
            Box(f"Straight{sign}", (2.5, 26, 14.5 * sign), size=(4, 2, 1), paint=plain(TEAL, tone=3)),
            Box(f"Switched{sign}", (-2.5, 26, 14.5 * sign), size=(4, 2, 1), paint=plain(RED, tone=3)),
        ]
        selector.add(Box(f"Flag{sign}", (-2.5, 26, 15.5 * sign), size=(5, 3, 1), paint=plain(BRASS, tone=2)))
        material = plain(BRASS, tone=2, light=2)
        parts += [
            Box(f"Frame{sign}", (12 * sign, 16, 0), size=(2, 16, 12), paint=material),
            Box(f"Track{sign}", (13 * sign, 16, 0), size=(1, 14, 8), paint=plain(GRAPHITE, tone=1)),
            *[Box(f"Stop{sign}_{i}", (13.5 * sign, h, 0), size=(2, 2, 6),
                  paint=plain(TEAL if i else RED, tone=3)) for i, h in enumerate((12, 20))],
        ]
        handles.add(
            Box(f"Grip{sign}", (14 * sign, 12, 0), size=(2, 5, 10), paint=plain(COBALT if clutch else RED, light=2, dark=2)),
            Box(f"Latch{sign}", (15.5 * sign, 12, 0), size=(1, 3, 4), paint=foot_paint()),
        )
    return Model([*parts, handles, selector])


def transmission_turns(clutch: bool, variant: str) -> dict:
    """On the shifted pair, one end turns independently or counter to the other."""
    if clutch:
        turns = {}
        if variant != "ShiftedBack":
            turns["Front"] = ("y", 1)
        if variant != "Shifted":
            turns["Back"] = ("y", -1 if variant == "ShiftedOpposed" else 1)
        return turns
    back = -1 if variant else 1
    return {"Front": ("y", 1), "Back": ("y", back), "Near0": ("z", 1), "Near1": ("z", -1),
            "Far0": ("z", back), "Far1": ("z", -back)}


def transmission_moves(clutch: bool) -> dict:
    moves = {"Handles": (0, 8, 0), "Selector": (5, 0, 0)}
    if clutch:
        moves.update(FrontPlate=(0, 3, 0), BackPlate=(0, -3, 0))
    return moves


def build_transmissions() -> None:
    made = _made[0]
    for name, seed in (("Clutch", 2000), ("Gearshift", 2100)):
        _made[0] = seed
        clutch = name == "Clutch"
        model = transmission_model(clutch)
        variants = ["", "Shifted"]
        if clutch:
            variants += ["ShiftedBack", "ShiftedBoth", "ShiftedOpposed"]
        states, poses = {}, []
        for variant in variants:
            turns = transmission_turns(clutch, variant)
            moves = transmission_moves(clutch) if variant else {}
            poses.extend({**pose, **moves} for pose in spin_poses(turns))
            for reverse in (False, True):
                state = ("Reverse" if reverse else "") + variant
                path = f"Blocks/Infinite/Kinetic/{name}_{state or 'Spin'}.blockyanim"
                data = anim.turns(turns, reverse)
                for part, by in moves.items():
                    data["nodeAnimations"][part] = anim._track(position=[anim._offset(0, by)])
                write_small_json(KINETIC / "Common" / path, data)
                if state:
                    definition = {"CustomModelAnimation": path}
                    if variant:
                        definition["InteractionHint"] = "kinetic.interactionHints." + ("connect" if clutch else "straight")
                    states[state] = definition
        block(KINETIC, "Kinetic", name, "Kinetic_" + name, model,
              [((-14, 4, -14), (14, 28, 14)), ((-7, 0, -7), (7, 32, 7)), ((-16, 8, -6), (16, 24, 6)),
               ((-6, 24, -16), (6, 28, 16))],
              px.KINETIC, poses=poses)
        edit_item(KINETIC, "Kinetic_" + name, lambda b: b.update(State={"Definitions": states}))
    _made[0] = made


def sequencer_case(parts: list[Node]) -> Model:
    """Five brass keys on each side, with a red running indicator. Each exposed gear
    follows one half of the shaft, including while a program waits."""
    parts += sh.slab("Case", sh.rounded(24, 22, (2, 1)), 8, 24, {
        "*": enamel_wall(COBALT, MODEL, 8, 24, corner=(9, 8))}, top=False, bottom=False)
    pointer = Node("Indicator")
    for tag, sign in (("Near", 1), ("Far", -1)):
        parts.append(face_gear(tag, (0, 16, 11 * sign), "+Z" if sign > 0 else "-Z",
                               8, 12, 6, reach=1, phase=22.5))
        for i, x in enumerate((-10, 10)):
            parts.append(Box(f"{tag}Rivet{i}", (x, 16, 11 * sign), size=(2, 4, 2), paint=foot_paint()))
        parts += [
            Box(tag + "Frame", (12 * sign, 16, 0), size=(2, 14, 20), paint=plain(BRASS, light=2)),
            Box(tag + "Recess", (13 * sign, 16, 0), size=(1, 13, 18), paint=plain(GRAPHITE, tone=1)),
        ]
        for i in range(5):
            y = 11 + 2.5 * i
            parts += [
                Box(f"{tag}Key{i}", (14 * sign, y, 0), size=(2, 2, 11), paint=plain(BRASS, tone=2, light=2)),
                Box(f"{tag}Tip{i}", (15.5 * sign, y, (-3, 1, 3, 0, -2)[i]), size=(1, 2, 2),
                    paint=plain(TEAL if i < 4 else RED, tone=2, light=2)),
            ]
        pointer.add(Box(tag + "Flag", (14 * sign, 11, -7), size=(3, 2, 2), paint=plain(RED, tone=3)))
    parts.append(pointer)
    return Model(parts)


def sequencer_turns(variant: str) -> dict:
    front, back = 1, 1
    if variant.startswith("Idle"):
        front = 0 if variant == "IdleBack" else 1
        back = {"Idle": 0, "IdleOpposed": -1}.get(variant, 1)
    elif variant:
        factor = (2 if "Fast" in variant else 1) * (-1 if "Return" in variant else 1)
        if variant.startswith("Front"):
            back = factor
        else:
            front = factor
    return {name: (axis, n) for name, axis, n in (
        ("Front", "y", front), ("Back", "y", back), ("Near", "z", front), ("Far", "z", back)
    ) if n}


def speed_controller_model() -> Model:
    """A brass saddle with room for the tips of a crosswise large cog. The two short
    horizontal journals run in the ends of the saddle, below the arc of the teeth."""
    parts = plinth_parts()
    bed = sh.rounded(28, 24, (2, 1))
    parts += sh.slab("Bed", bed, 2, 12, {
        "top": plinth_top(Outline(bed)), "bottom": UNDERSIDE,
        "*": enamel_wall(COBALT, MODEL, 2, 12, corner=(11, 9))}, bottom=False)
    axle = Node(anim.ROTOR)
    for tag, sign in (("Front", 1), ("Back", -1)):
        # Two blue cheeks, with brass rails framing the slot and a dark steel lining.
        parts += [
            Box(tag + "Cheek", (0, 18, 8 * sign), size=(28, 12, 8),
                paint={"*": enamel_wall(COBALT, MODEL, 12, 24), "top": plain(COBALT)}),
            Box(tag + "Rail", (0, 25, 8 * sign), size=(30, 2, 8), paint=plain(BRASS, tone=2, light=2)),
            Box(tag + "Cap", (0, 27, 8 * sign), size=(26, 2, 6), paint=plain(COBALT, light=2)),
            Box(tag + "Liner", (0, 17, 4 * sign), size=(26, 10, 1), paint=plain(GRAPHITE, tone=2)),
        ]
        for i, x in enumerate((-11, 11)):
            parts.append(Box(f"{tag}Bolt{i}", (x, 28.5, 8 * sign), size=(2, 1, 2), paint=foot_paint()))
        dial = instrument_dial(tag, "Needle" if sign > 0 else "Needle_Back")
        dial.pos = (0, -2, sign * 5)
        parts.append(dial)
        for i, z in enumerate((-9, 9)):
            parts.append(Box(f"{tag}Brace{i}", (14 * sign, 13, z), size=(2, 20, 3), paint=plain(BRASS, tone=2)))
        parts.append(Box(tag + "Shoe", (14 * sign, 9.25, 0), size=(3, 6, 10), paint=plain(STEEL, tone=2)))
        a, b = (14, 16) if sign > 0 else (-16, -14)
        axle.add(Box(tag + "Journal", (0, (a + b) / 2, 0), size=(5, 2, 5), paint=plain(STEEL, tone=2)))
    parts.append(Node("Drive", (0, 16, 0), sh.FACING["+X"], [axle]))
    return Model(parts)


def build_controls() -> None:
    made, _made[0] = _made[0], 2200
    name = "Sequenced_Gearshift"
    model = transmission_model(False, sequenced=True)
    states, poses = {}, []
    variants = ["", "Idle", "IdleBack", "IdleBoth", "IdleOpposed"]
    variants += [end + mode for end in ("Front", "Back") for mode in ("Fast", "Return", "FastReturn")]
    for variant in variants:
        turns = sequencer_turns(variant)
        flag = (0, 0 if variant.startswith("Idle") else 10, 0)
        if variant in ("", "Idle", "FrontFastReturn"):
            poses.extend(dict(pose, Indicator=flag) for pose in spin_poses(turns))
        for reverse in (False, True):
            state = ("Reverse" if reverse else "") + variant
            path = f"Blocks/Infinite/Kinetic/{name}_{state or 'Spin'}.blockyanim"
            data = anim.turns(turns, reverse)
            data["nodeAnimations"]["Indicator"] = anim._track(position=[anim._offset(0, flag)])
            write_small_json(KINETIC / "Common" / path, data)
            if state:
                states[state] = {"CustomModelAnimation": path}
    block(KINETIC, "Kinetic", name, "Kinetic_" + name, model,
          [((-14, 4, -13), (14, 28, 13)), ((-7, 0, -7), (7, 32, 7)),
           ((-16, 9, -10), (16, 23, 10)), ((-9, 8, -15), (9, 24, 15))], px.KINETIC, poses=poses)
    edit_item_of_many_states(KINETIC, "Kinetic_" + name, lambda b: b.update(State={"Definitions": states}))
    _made[0] = 2300
    name = "Rotation_Speed_Controller"
    poses = [dict(p, **{n: quat("z", -GAUGE_SWEEP * level / GAUGE_LEVELS) for n in anim.NEEDLES})
             for p in spin_poses({anim.ROTOR: ("y", 1)}) for level in (0, 24, 48)]
    block(KINETIC, "Kinetic", name, "Kinetic_" + name, speed_controller_model(),
          [((-15, 0, -15), (15, 14, 15)), ((-15, 14, -15), (15, 27, -4)),
           ((-15, 14, 4), (15, 27, 15)), ((-16, 12, -3), (16, 19, 3))], px.KINETIC, poses=poses)
    edit_item(KINETIC, "Kinetic_" + name, gauge_item_states)
    _made[0] = made


def drive_controls():
    """Only a click with no assisted endpoint falls through to a client placement gesture."""
    folder = KINETIC / "Server/Item"
    action = "Kinetic_Place_Drive"
    modes = {mode + "Interactions": "Creative_Place_" + mode
             for mode in ("Replace", "Retype", "Extrude", "SurfaceDraw")}
    select = dict(Type="PlaceModeSelect", DefaultInteractions=action, FastPlaceInteractions=action, **modes)
    write_json(folder / f"RootInteractions/Infinite/{action}.json", {
        "Cooldown": dict(Id="BlockInteraction", Cooldown=.278, ClickBypass=True),
        "Settings": dict(Creative=dict(AllowSkipChainOnClick=True)),
        "Interactions": [dict(Type="UseBlock", Failed=select)],
    })
    write_json(folder / f"Interactions/Infinite/{action}.json", {
        "Type": "KineticPlaceDrive", "Failed": "Place_Drag",
        "Next": dict(Type="Simple", RunTime=.125,
                     Effects=dict(WaitForAnimationToFinish=False, ItemAnimationId="Build")),
    })
    # The encased versions inherit both settings from these definitions.
    for part in ("Shaft", "Cogwheel", "Large_Cogwheel"):
        path = folder / f"Items/Infinite/Kinetic_{part}.json"
        data = json.loads(path.read_text(encoding="utf-8"))
        data.setdefault("Interactions", {})["Secondary"] = action
        data["BlockType"].setdefault("PlacementSettings", {})["BlockPreviewVisibility"] = "AlwaysHidden"
        write_json(path, data)


def build_kinetic():
    from assembly import build_assembly
    from vault import build_vault
    print("Kinetic")
    ramps = px.KINETIC
    ROTOR_POSES = spin_poses({anim.ROTOR: ("y", 1)})
    # The needles at three readings, as the gauge's animations hold them, while the shaft turns.
    gauge_poses = [
        dict(pose, **{needle: quat("z", -GAUGE_SWEEP * level / GAUGE_LEVELS) for needle in anim.NEEDLES})
        for pose, level in zip(ROTOR_POSES, (16, 32, 48))
    ]
    # The collars turn with the shaft: they are clamped to it, and its corners would cut through
    # them if they stood still.
    shaft = Model([rotor(*shaft_parts(shadows=((11, 1), (4, 0), (-5, 1), (-12, 0))), *bearing_parts("Bearing_A", 8), *bearing_parts("Bearing_B", -8))])
    block(KINETIC, "Kinetic", "Shaft", "Kinetic_Shaft", shaft, [((-7, 0, -7), (7, 32, 7))], ramps, icon_rotation=tilt("z", -60), poses=ROTOR_POSES)
    edit_item(KINETIC, "Kinetic_Shaft", lambda b: b.update(ParticleColor="#8c8f94"))

    def turning_sound(b, sound, by_speed="Bands", every=None):
        """The sound a block makes while it turns (tools/sound makes them): a machine's comes in
        four, by speed, and plays again every MACHINE_SOUND_EVERY seconds."""
        kinetic = b["BlockEntity"]["Components"]["InfiniteKinetic"]
        kinetic.pop("SoundPitch", None)
        kinetic.update(Sound=sound, SoundBySpeed=by_speed, SoundEvery=MACHINE_SOUND_EVERY if every is None else every)

    cog = Model([rotor(*cog_parts())])
    block(KINETIC, "Kinetic", "Cogwheel", "Kinetic_Cogwheel", cog, [((-16, 12, -16), (16, 20, 16)), ((-4, 0, -4), (4, 32, 4))], ramps, icon_rotation=tilt("x", 55), poses=ROTOR_POSES)

    def cog_item(b):
        b["ParticleColor"] = "#d4af37"
        b["BlockEntity"]["Components"]["InfiniteKinetic"]["Teeth"] = COG_TEETH
        turning_sound(b, "SFX_Kinetic_Gears")

    edit_item(KINETIC, "Kinetic_Cogwheel", cog_item)

    motor = motor_model()
    motor_anim = "Blocks/Infinite/Kinetic/Creative_Motor_Spin.blockyanim"
    write_json(KINETIC / "Common" / motor_anim, anim.turns(MOTOR_TURNS))
    write_json(KINETIC / "Common" / motor_anim.replace(".blockyanim", "_Reverse.blockyanim"), anim.turns(MOTOR_TURNS, reverse=True))
    block(KINETIC, "Kinetic", "Creative_Motor", "Kinetic_Creative_Motor", motor, [((-16, 0, -16), (16, 32, 16))], ramps, poses=spin_poses(MOTOR_TURNS))

    def motor_item(b):
        b["ParticleColor"] = "#123d8f"
        b["CustomModelAnimation"] = motor_anim
        b["State"] = {"Definitions": spin_states(motor_anim)}
        turning_sound(b, "SFX_Kinetic_Motor")

    edit_item(KINETIC, "Kinetic_Creative_Motor", motor_item)

    block(KINETIC, "Kinetic", "Dynamo", "Kinetic_Dynamo", dynamo_model(), [((-16, 0, -16), (16, 32, 16))], ramps, poses=ROTOR_POSES)

    def dynamo_item(b):
        b["ParticleColor"] = "#b21e1e"
        b["CustomModelAnimation"] = "Blocks/Infinite/Rotor_Spin.blockyanim"
        b["State"] = {"Definitions": spin_states("Blocks/Infinite/Rotor_Spin.blockyanim")}
        turning_sound(b, "SFX_Kinetic_Dynamo")

    edit_item(KINETIC, "Kinetic_Dynamo", dynamo_item)

    block(KINETIC, "Kinetic", "Speed_Gauge", "Kinetic_Speed_Gauge", gauge_model(), [((-12, 2, -9), (12, 30, 9)), ((-4, 0, -4), (4, 32, 4))], ramps, poses=gauge_poses)

    def gauge_item(b):
        b["ParticleColor"] = "#b21e1e"
        b["BlockEntity"]["Components"]["InfiniteKinetic"]["Gauge"] = "Speed"
        gauge_item_states(b)
        from power_colours import speed_bands
        speed_bands(b)

    edit_item(KINETIC, "Kinetic_Speed_Gauge", gauge_item)

    block(KINETIC, "Kinetic", "Stress_Gauge", "Kinetic_Stress_Gauge", gauge_model(COBALT, stress_dial_face), [((-12, 2, -9), (12, 30, 9)), ((-4, 0, -4), (4, 32, 4))], ramps + (EMERALD, AMBER), poses=gauge_poses)

    def stress_gauge_item(b):
        b["ParticleColor"] = "#123d8f"
        b["BlockEntity"]["Components"]["InfiniteKinetic"]["Gauge"] = "Stress"
        gauge_item_states(b)

    edit_item(KINETIC, "Kinetic_Stress_Gauge", stress_gauge_item)

    large = Model([rotor(*large_cog_parts())])
    block(KINETIC, "Kinetic", "Large_Cogwheel", "Kinetic_Large_Cogwheel", large, [((-16, 13, -16), (16, 19, 16)), ((-6, 0, -6), (6, 32, 6))], ramps, icon_rotation=tilt("x", 55), poses=ROTOR_POSES)

    def large_item(b):
        b["ParticleColor"] = "#d4af37"
        b["BlockEntity"]["Components"]["InfiniteKinetic"]["Teeth"] = LARGE_TEETH
        b["BlockEntity"]["Components"]["InfiniteKinetic"]["Wide"] = True
        turning_sound(b, "SFX_Kinetic_Large_Gears")
        b["State"] = {"Definitions": spin_states("Blocks/Infinite/Rotor_Spin.blockyanim")}

    edit_item(KINETIC, "Kinetic_Large_Cogwheel", large_item)
    drive_controls()

    gearbox_anim = "Blocks/Infinite/Kinetic/Gearbox_Spin.blockyanim"
    write_json(KINETIC / "Common" / gearbox_anim, anim.turns(GEARBOX_TURNS))
    write_json(KINETIC / "Common" / gearbox_anim.replace(".blockyanim", "_Reverse.blockyanim"), anim.turns(GEARBOX_TURNS, reverse=True))
    block(KINETIC, "Kinetic", "Gearbox", "Kinetic_Gearbox", gearbox_model(), [((-16, 0, -16), (16, 32, 16))], ramps, poses=spin_poses(GEARBOX_TURNS))

    def gearbox_item(b):
        b["ParticleColor"] = "#b21e1e"
        b["CustomModelAnimation"] = gearbox_anim
        b["State"] = {"Definitions": spin_states(gearbox_anim)}
        turning_sound(b, "SFX_Kinetic_Gearbox")

    edit_item(KINETIC, "Kinetic_Gearbox", gearbox_item)

    block(KINETIC, "Kinetic", "Hand_Crank", "Kinetic_Hand_Crank", crank_model(), [((-9, 0, -9), (9, 3, 9)), ((-14, 3, -14), (14, 28, 14))], ramps, poses=ROTOR_POSES)

    def crank_item(b):
        b["ParticleColor"] = "#d4af37"
        b["State"] = {"Definitions": spin_states("Blocks/Infinite/Rotor_Spin.blockyanim")}
        # Its ratchet clicks four times a turn as it turns, not each time Use repeats.
        turning_sound(b, "SFX_Kinetic_Crank", by_speed="Fixed", every=CRANK_SOUND_EVERY)
        for interaction in b["Interactions"]["Use"]["Interactions"]:
            if interaction.get("Type") == "Kinetic_Crank":
                interaction.pop("Effects", None)

    edit_item(KINETIC, "Kinetic_Hand_Crank", crank_item)

    from large_wheel import small_wheel
    small_wheel()

    block(KINETIC, "Kinetic", "Millstone", "Kinetic_Millstone", millstone_model(), [((-16, 0, -16), (16, 32, 16))], ramps, poses=ROTOR_POSES)
    block(KINETIC, "Kinetic", "Chute", "Kinetic_Chute", chute_model(), [((-14, 16, -14), (14, 32, 14)), ((-10, 0, -10), (10, 16, 10))], ramps)
    build_press()
    build_plates()
    build_belt()
    build_routing()
    import kinetic_feed
    from threshold import build_threshold
    from infinite_art import threshold_screen
    feed_seed = _made[0]
    kinetic_feed.screens(KINETIC / "Common/UI/Custom/Pages/Infinite")
    build_threshold()
    threshold_screen.save_all(KINETIC / "Common/UI/Custom/Pages/Infinite")
    _made[0] = feed_seed
    build_fan()
    build_mixer()
    build_windmill()
    build_drill()
    build_field_tools()
    build_timber()
    build_crushing()
    build_transmissions()
    build_controls()
    control_screen.save_all(KINETIC / "Common/UI/Custom/Pages/Infinite")

    motor_screen.save_all(KINETIC / "Common/UI/Custom/Pages/Infinite/Kinetic_Motor_Speed")
    from encased import build as encased
    from large_wheel import main as large_wheel
    from valve import build_valve
    from flywheel import main as flywheel
    from chain_drive import build_chain_drives
    for part in ("Shaft", "Cogwheel", "Large_Cogwheel"):
        encased(part)
    from drive_supports import brackets, girders
    girders()
    brackets()
    large_wheel()
    build_valve()
    flywheel()
    build_chain_drives()
    build_mechanical_fluids()
    build_assembly()
    build_vault()


def build_mechanical_fluids():
    # When this script runs as __main__, the helpers still draw their seeds from the imported module.
    from build import _made as shared_seed
    from filling import build_filling
    from cased_pipes import build_pipes
    from glass_shells import build_glass_shells
    from filtered_pipe import build as filtered_pipes
    from fluid_valve import build_valve
    from hose_pulley import build as hose_pulley
    from kinetic_pipes import build_kinetic_pipes
    from steam_power import build_steam_power
    from basin_surface import build_basin_surface
    from architecture import build_workshop
    from worksite import build_kinetic_fittings
    import site_access
    import building_links
    import building_glass
    import stonework
    import copper_roof
    import zinc
    from instruments import build_instruments
    from kinetic_tanks import tank
    from linear_motion import build_linear_motion
    from bearings import build_bearings
    from handling import build_handling
    from kinetic_music import build_music
    from freight import build_freight
    from elevators import build_elevators
    from cabin_glue import build_cabin_glue
    from chain_conveyor import build_chain_conveyor
    from stock_market import build_stock_market
    from railway import build_railway
    from standard_rail import build_standard_rail
    from long_bogies import build_long_bogies
    from rail_couplers import build_rail_couplers
    from mobile_workshop import build_mobile_workshop
    from rail_fittings import build_rail_fittings
    from rail_grades import build as rail_grades
    from glue_marks import build_glue_marks
    from rail_bends import build_rail_bends
    from flex_track import build_flex_track
    from workshop_instruments import build_workshop_instruments
    from farm_provisions import build_farm_provisions
    from garden_vessels import build_garden_vessels
    from kitchen_fluids import build_kitchen_fluids
    from field_guide import build_field_guide
    from infinite_art.timetable_screen import build_timetable_screen
    from infinite_art import signal_desk_screen
    from blueprints import build_blueprints
    import workshop_kit
    from fan_parts import build_fan_parts
    from chute_slopes import build_slopes

    seed = shared_seed[0]
    try:
        build_kinetic_pipes()
        build_steam_power()
        build_basin_surface()
        build_workshop()
        build_kinetic_fittings()
        site_access.build()
        building_links.build()
        building_glass.build()
        stonework.build()
        copper_roof.build()
        zinc.build()
        build_instruments()
        build_workshop_instruments()
        signal_desk_screen.save_all(KINETIC / "Common/UI/Custom/Pages/Infinite")
        build_valve()
        tank()
        tank(creative=True)
        filtered_pipes()
        hose_pulley()
        build_filling()
        build_pipes()
        build_glass_shells()
        build_linear_motion()
        build_bearings()
        build_handling()
        build_music()
        build_freight()
        build_elevators()
        build_cabin_glue()
        build_chain_conveyor()
        build_stock_market()
        build_railway()
        build_standard_rail()
        build_long_bogies()
        build_rail_couplers()
        build_rail_fittings()
        rail_grades()
        build_glue_marks()
        build_rail_bends()
        build_flex_track()
        build_timetable_screen()
        build_mobile_workshop()
        build_blueprints()
        workshop_kit.build()
        build_fan_parts()
        build_slopes()
        build_farm_provisions()
        build_kitchen_fluids()
        build_garden_vessels()
        build_field_guide()
    finally:
        shared_seed[0] = seed


# --- Circuitry ---------------------------------------------------------------------------------

SIDE_TAGS = (("S", 0), ("E", 90), ("N", 180), ("W", 270))
CELLS = 8
CELL_X = (-3.5, 3.5)
CELL_Y0 = 6

TOP_BAR = bar_paint(kind="top")
TOP_BAR_SCREEN = bar_paint(kind="top", screen=True)
BOTTOM_BAR = bar_paint(kind="bottom")
CELL = cell_paint()
AMBER_CAP = amber_cap()


def battery_side(tag: str, degrees: float) -> Node:
    """One side of the battery, built facing +Z and turned into place: the frame bars above and
    below its window, and the cells that light with its charge, named Cell_<side>_<column>_<row>
    for its animations. Each cell is eight segments: lit together, they make one tall tube."""
    narrow = tag in ("E", "W")
    children: list[Node] = [
        Box(f"Bar_{tag}_Top", pos=(0, 23, 11.5), size=(14, 2, 1), paint=TOP_BAR_SCREEN if narrow else TOP_BAR, faces=("front", "top", "bottom")),
        Box(f"Bar_{tag}_Bottom", pos=(0, 5, 11.5), size=(14, 2, 1), paint=BOTTOM_BAR, faces=("front", "top", "bottom")),
    ]
    for col, cx in enumerate(CELL_X):
        for i in range(CELLS):
            children.append(
                Box(
                    f"Cell_{tag}_{col}_{i}",
                    pos=(cx, CELL_Y0 + 2 * i + 1, 11.5),
                    size=(5, 2, 1),
                    paint=CELL,
                    faces=("front", "top", "bottom", "left", "right"),
                    shading="fullbright",
                )
            )
    return Node(f"Side_{tag}", rot=quat("y", degrees), children=children)


def cell_names() -> list[tuple[str, int]]:
    """Every cell segment's node name, with its row: row i lights when the charge reaches i + 1 eighths."""
    return [(f"Cell_{tag}_{col}_{i}", i) for tag, _ in SIDE_TAGS for col in range(len(CELL_X)) for i in range(CELLS)]


def battery_model() -> Model:
    """The battery: a graphite cell framed in white steel. Its charge fills tall emerald cells on
    every side from the bottom up; on top, a stepped crown holds its glowing core in a raised
    graphite frame, between solid amber corner caps."""
    base = sh.rounded(30, 30, (2, 1))
    step = sh.rounded(28, 28, (2, 1))
    core = sh.rounded(22, 22, (1,))
    crown = sh.rounded(26, 26, (2, 1))
    ring = sh.square_ring(24, 16, (2, 1))
    frame = sh.square_ring(16, 8, (1,))
    gem = sh.rounded(8, 8, (1,))
    pillars = []
    for i, (sx, sz) in enumerate(CORNERS):
        m = np.ones((5, 5), dtype=bool)
        m[0 if sx < 0 else 4, 0 if sz < 0 else 4] = False
        pillars += sh.slab(f"Pillar_{i}", m, 3, 25, {"*": pearl_wall(MODEL, 3, 25, seams=(7, 15), screws=(2, 19))}, centre=(sx * 9.5, sz * 9.5), top=False, bottom=False)
    return Model(
        [
            *sh.slab("Base", base, 0, 2, {"top": frame_top(Outline(base, hole=hole_of(30, step))), "bottom": frame_top(Outline(base)), "*": frame_wall(MODEL, 0, 2, strip=(-4, 4))}),
            *sh.slab("Step", step, 2, 3, {"top": frame_top(Outline(step, hole=hole_of(28, core)), lip_tone=0), "*": frame_wall(MODEL, 2, 3)}, bottom=False),
            *sh.slab("Core", core, 3, 25, {"*": core_wall(MODEL)}, top=False, bottom=False),
            *pillars,
            *[battery_side(tag, degrees) for tag, degrees in SIDE_TAGS],
            *sh.slab("Crown", crown, 25, 27, {"top": frame_top(Outline(crown, hole=hole_of(26, sh.rounded(24, 24, (2, 1)))), lip_tone=0), "bottom": frame_top(Outline(crown)), "*": frame_wall(MODEL, 25, 27, top_tone=3)}),
            *sh.slab("Crown_Ring", ring, 27, 28, {"top": pearl_top(Outline(ring, hole=hole_of(24, np.ones((16, 16), bool)))), "*": pearl_wall(MODEL, 27, 28)}, bottom=False),
            *sh.slab("Core_Frame", frame, 27, 30, {"top": frame_top(Outline(frame, hole=hole_of(16, np.ones((8, 8), bool))), lip_tone=0), "*": frame_wall(MODEL, 27, 30)}, bottom=False),
            *sh.slab("Core_Floor", ~gem, 27, 28, {"top": plain(DEEP_TEAL, tone=1, light=0, dark=1)}, bottom=False, sides=False),
            *sh.slab("Core_Gem", gem, 27, 29, {"top": gem_paint(MODEL), "*": gem_paint(MODEL)}, bottom=False, shading="fullbright"),
            *[Box(f"Cap_{i}", pos=(sx * 10, 29.5, sz * 10), size=(4, 3, 4), paint={"bottom": plain(AMBER, tone=1, light=0, dark=0), "*": AMBER_CAP}) for i, (sx, sz) in enumerate(CORNERS)],
        ]
    )


# --- Circuitry: the machines -------------------------------------------------------------------


@painter
def metal_side(face, w, h, seed, ramp, tone, light, dark):
    """A machine part's side: lit along its top and left, shadowed along its foot and right."""
    t = tone + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=0.35)
    if w >= 3:
        t[:, 0] = np.maximum(t[:, 0], tone + 1)
        t[:, -1] = np.minimum(t[:, -1], tone - 1)
    if h >= 2:
        t[0, :] = tone + light
        t[-1, :] = tone - dark
    return px.image(ramp, np.clip(t, 0, ramp.top))


@painter
def metal_top(face, w, h, seed, ramp, tone):
    """A machine part's top: a lit rim round a tiled middle."""
    t = tone + 1 + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=0.3, up=0.2)
    t[0, :], t[-1, :], t[:, 0], t[:, -1] = (tone + 2,) * 4
    return px.image(ramp, np.clip(t, 0, ramp.top))


def metal(ramp, tone=None, light=2, dark=2) -> dict:
    """The paint of a machine's part that is all of one metal."""
    k = ramp.key if tone is None else tone
    return {"top": metal_top(ramp, k), "bottom": plain(ramp, tone=max(0, k - 2), light=0, dark=0), "*": metal_side(ramp, k, light, dark)}


@spatial
def panel_wall(face, w, h, where, seed, y0, y1, half, seams=(), screws=True, frame=MODEL):
    """A white panel between a machine's pillars, `half` a panel wide either side: in their shadow
    along its edges, with a screw in each corner."""
    a, hh, b = frame.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    ui = np.floor(u + 1e-6).astype(int)
    across = np.where(ui < 0, -1 - ui, ui)
    t = 2 + px.tiles(u, hh, seed, tw=4, th=3, p=0.5, up=0.45)
    t = np.where(row == 1, 4, t)
    t = np.where((across == half - 1) | (row == n - 1), 0, np.where((across == half - 2) & (row > 0), np.minimum(t, 1), t))
    t = np.where(row == 0, 0, t)
    for s in seams:
        t = np.where((row == s) & (across < half - 1), 0, np.where((row == s + 1) & (across < half - 1), 4, t))
    img = px.image(PEARL, t)
    if screws:
        for s in (2, n - 4):
            hole = (across >= half - 5) & (across <= half - 4) & (row >= s) & (row <= s + 1)
            img[hole, :3] = FRAME(2)
            img[hole & (row == s + 1) & (ui % 2 == 0), :3] = FRAME(3)
    return img


@painter
def slat(face, w, h, seed):
    """A louvre's slat: a bright edge over the dark."""
    t = np.full((h, w), 1)
    t[0, :] = 3
    t[0, :] += px.tiles(*px.grid(w, 1), seed, tw=3, th=1, p=0.4)[0]
    return px.image(FRAME, np.clip(t, 0, 4))


@painter
def dark_back(face, w, h, seed, ramp=FRAME):
    """The inside of a machine, seen through an opening: dark, darkest under its top edge."""
    t = np.clip(px.tiles(*px.grid(w, h), seed, tw=4, th=2, p=0.4, up=1.0), 0, 1)
    t[0, :] = 0
    t[:, 0] = 0
    return px.image(ramp, t)


@painter
def glow_bar(face, w, h, seed, middle=0.5, hot=4):
    """Fire behind a grate: white hot at its middle, dying down to a deep orange at its ends."""
    x = (np.arange(w) + 0.5) / w
    fall = np.abs(x - middle) * 2
    t = np.where(fall < 0.2, hot, np.where(fall < 0.45, hot - 1, np.where(fall < 0.75, hot - 2, hot - 3)))
    t = np.tile(np.clip(t, 0, 4), (h, 1)) + np.minimum(px.tiles(*px.grid(w, h), seed, tw=2, th=1, p=0.45), 0)
    if h >= 2:
        t[-1, :] -= 1
    return px.image(AMBER, np.clip(t, 0, 4))


@painter
def lamp(face, w, h, seed, lit):
    """A machine's lamp: emerald when it works, dark glass when it doesn't."""
    if not lit:
        t = np.full((h, w), 1)
        t[0, 0] = 3
        return px.image(DEEP_TEAL, t)
    t = np.full((h, w), 3)
    t[-1, :] = 2
    t[0, 0] = 4
    return px.image(EMERALD, t)


@spatial
def banded(face, w, h, where, seed, frame, bands):
    """A drum of graphite with solid amber bands round it, each a pair of heights up its axis; and a
    notch down its side, so it can be seen to turn."""
    a, y, b = frame.local(where)
    yi = np.floor(y + 1e-6).astype(int)
    edge = np.abs(np.abs(a) - np.abs(b)) < 1.2
    t = np.where(edge, 3, 2) + np.minimum(px.tiles(y, a + b, seed, tw=2, th=2, p=0.3), 0)
    img = px.image(FRAME, t)
    for y0, y1 in bands:
        on = (yi >= y0) & (yi < y1)
        tone = np.where(yi == y0, 2, np.where(yi == y1 - 1, 0, 1))
        img[on] = px.image(AMBER, tone)[on]
        notch = on & (a > 1.9) & (np.abs(b) < 1)
        img[notch, :3] = FRAME(0)
    if face in ("top", "bottom"):
        r = np.maximum(np.abs(a), np.abs(b))
        img = px.image(FRAME, np.where(r < 1, 0, np.where(r < 2, 4, 2)))
    return img


def box_at(name: str, lo, hi, paint, faces=SIDES + ("top", "bottom"), **more) -> Box:
    """A box from one corner to the other."""
    lo, hi = np.array(lo, dtype=float), np.array(hi, dtype=float)
    return Box(name, pos=tuple((lo + hi) / 2), size=tuple(hi - lo), paint=paint, faces=tuple(faces), **more)


def surround(name: str, outer, hole, z, paint) -> list[Box]:
    """A frame on a wall that faces +Z, four bars round a hole: `outer` and `hole` are each (x0, x1,
    y0, y1), and z how far out it starts and ends."""
    (x0, x1, y0, y1), (a0, a1, b0, b1), (z0, z1) = outer, hole, z
    upright = ("front", "left", "right")
    return [
        box_at(f"{name}_Top", (x0, b1, z0), (x1, y1, z1), paint, (*upright, "top", "bottom")),
        box_at(f"{name}_Bottom", (x0, y0, z0), (x1, b0, z1), paint, (*upright, "top", "bottom")),
        box_at(f"{name}_Left", (x0, b0, z0), (a0, b1, z1), paint, upright),
        box_at(f"{name}_Right", (a1, b0, z0), (x1, b1, z1), paint, upright),
    ]


def louvre(name: str, degrees: float, wall: float, half: float, y0: float, y1: float, pitch: int = 3) -> Node:
    """A louvred vent in a teal frame, on the wall `wall` out from the middle that faces +Z turned
    by `degrees`."""
    teal, blade = metal(DEEP_TEAL), slat()
    blade_top = plain(FRAME, tone=3, light=0, dark=0)
    hole = (-half + 2, half - 2, y0 + 2, y1 - 2)
    out = surround(name, (-half, half, y0, y1), hole, (wall, wall + 1), teal)
    out.append(box_at(f"{name}_Back", (hole[0], hole[2], wall - 0.9), (hole[1], hole[3], wall + 0.1), dark_back(), ("front",)))
    y = hole[3] - 2
    while y >= hole[2]:
        out.append(box_at(f"{name}_Slat_{len(out)}", (hole[0], y, wall - 0.4), (hole[1], y + 2, wall + 0.6), {"top": blade_top, "*": blade}, ("front", "top", "bottom")))
        y -= pitch
    return Node(name, rot=quat("y", degrees), children=out)


def machine_lamps(name: str, spots, z: float, size=(2, 2)) -> list[Box]:
    """A machine's lamps on its front, and what each looks like lit: that can't be seen until the
    machine's animation shows it."""
    w, h = size
    off, on = lamp(False), lamp(True)
    out = []
    for i, (x, y) in enumerate(spots):
        out.append(box_at(f"{name}_{i}", (x, y, z - 0.75), (x + w, y + h, z + 0.25), off, ("front", "left", "right", "top", "bottom")))
        out.append(box_at(f"{name}_Lit_{i}", (x - 0.05, y - 0.05, z - 0.65), (x + w + 0.05, y + h + 0.05, z + 0.35), on, ("front", "left", "right", "top", "bottom"), shading="fullbright", hidden=True))
    return out


def corner(name: str, x: float, z: float, way: tuple[int, int], y0: float, y1: float, size: int = 5, seams=(), screws=()) -> list[Box]:
    """A white pillar at a corner of a machine, the edge that's furthest out (`way`, along x and z)
    cut back."""
    m = np.ones((size, size), dtype=bool)
    m[0 if way[0] < 0 else -1, 0 if way[1] < 0 else -1] = False
    return sh.slab(name, m, y0, y1, {"*": pearl_wall(MODEL, y0, y1, seams=seams, screws=screws)}, centre=(x, z), top=False, bottom=False)


def machine_pillars(name: str, y0: float, y1: float, seams=(), screws=(), at: float = 10.5, size: int = 5) -> list[Box]:
    """A machine's four white corners."""
    return [box for i, (sx, sz) in enumerate(CORNERS) for box in corner(f"{name}_{i}", sx * at, sz * at, (sx, sz), y0, y1, size, seams, screws)]


def machine_foot() -> list[Box]:
    """The graphite plinth a machine stands on, three texels high."""
    base, step = sh.rounded(30, 30, (2, 1)), sh.rounded(28, 28, (2, 1))
    return [
        *sh.slab("Base", base, 0, 2, {"top": frame_top(Outline(base, hole=hole_of(30, step))), "bottom": frame_top(Outline(base)), "*": frame_wall(MODEL, 0, 2)}),
        *sh.slab("Step", step, 2, 3, {"top": frame_top(Outline(step, hole=hole_of(28, np.ones((26, 26), bool))), lip_tone=0), "*": frame_wall(MODEL, 2, 3)}, bottom=False),
    ]


def machine_deck(name: str, size: int, y0: float, y1: float, stands=None, under=True) -> list[Box]:
    """A graphite ledge right round a machine; `stands` is the outline of what stands on it."""
    m = sh.rounded(size, size, (2, 1))
    hole = hole_of(size, stands) if stands is not None else None
    return sh.slab(name, m, y0, y1, {"top": frame_top(Outline(m, hole=hole), lip_tone=0), "bottom": frame_top(Outline(m)), "*": frame_wall(MODEL, y0, y1, top_tone=3)}, bottom=under)


DRUM = Frame((0, 27, 9), sh.FACING["+X"])
FIRE = ("A", "B")


def generator_model() -> Model:
    """The fuel generator: a white body over a graphite firebox whose grate glows as it burns, with
    louvres either side. On its stepped graphite top, a banded drum that turns, and a chimney."""
    graphite, teal, dark = metal(FRAME), metal(DEEP_TEAL), metal(FRAME, tone=1)
    white = metal(PEARL, tone=2)
    body = np.ones((24, 24), dtype=bool)
    parts = [
        *machine_foot(),
        *sh.slab("Core", body, 3, 20, {"*": panel_wall(3, 20, 8)}, top=False, bottom=False),
        *machine_pillars("Pillar", 3, 20, seams=(12,), screws=(2,)),
        *machine_deck("Deck", 28, 20, 22, sh.rounded(24, 24, (2, 1))),
        *machine_deck("Deck_Step", 24, 22, 23, sh.rounded(10, 10, (1,)), under=False),
        louvre("Vent_E", 90, 12, 7, 4, 19),
        louvre("Vent_W", -90, 12, 7, 4, 19),
    ]
    # The firebox.
    mouth = (-9, 1, 4, 12)
    parts += surround("Firebox", (-11, 3, 2, 14), mouth, (12, 16), graphite)
    parts += [
        box_at("Firebox_Back", (-9, 4, 12), (1, 12, 13.1), dark_back(), ("front",)),
        box_at("Firebox_Hood", (-10, 14, 12), (2, 15, 14), graphite, ("front", "top", "left", "right")),
    ]
    for i, y in enumerate((6, 9)):
        parts.append(box_at(f"Grate_{i}", (-9, y, 14), (1, y + 1, 15), slat(), ("front", "back", "top", "bottom")))
    for v, look in enumerate(FIRE):
        for i, y in enumerate((4, 7, 10)):
            paint = glow_bar(middle=(0.4, 0.62)[v], hot=4 - (i == 2))
            parts.append(box_at(f"Fire_{look}_{i}", (-9, y - 0.05 * v, 13 + 0.1 * v), (1, y + 2 + 0.05 * v, 14 + 0.1 * v), paint, ("front", "top", "bottom"), shading="fullbright", hidden=True))
    # The pipe out of its side.
    parts += [
        box_at("Pipe_0", (3, 4, 13), (6, 7, 16), graphite, ("front", "back", "top", "bottom")),
        box_at("Pipe_1", (6, 3, 13), (9, 9, 16), dark),
        box_at("Pipe_Ring", (5.5, 9, 12), (9.5, 11, 16), AMBER_CAP),
        box_at("Pipe_2", (6, 11, 12), (9, 14, 16), graphite),
    ]
    # The lamps over it.
    parts += [box_at("Lamps", (3, 16, 12), (11, 19, 14), dark, ("front", "left", "right", "top", "bottom")), *machine_lamps("Lamp", ((4, 16.5), (7.5, 16.5)), 14)]
    # The drum.
    drum = sh.rounded(6, 6, (1,))
    bands = ((-8, -5), (-2, 1), (4, 7))
    parts.append(sh.standing("Drum", tuple(DRUM.centre), "+X", sh.slab("Drum", drum, -9, 9, {"*": banded(DRUM, bands)}, top=False, bottom=False), spin="Drum"))
    parts += [
        box_at("Bracket_W", (-11.5, 22, 5), (-8.5, 31, 13), graphite),
        box_at("Bracket_E", (8.5, 22, 5), (11.5, 28, 13), graphite),
        box_at("Bracket_Cap", (8.5, 28, 5), (11.5, 31, 13), AMBER_CAP),
    ]
    # The chimney.
    foot, stack, rim = sh.rounded(10, 10, (1,)), sh.rounded(8, 8, (1,)), sh.square_ring(10, 6, (1,))
    parts += [
        *sh.slab("Chimney_Foot", foot, 23, 25, {"top": pearl_top(Outline(foot, hole=hole_of(10, stack))), "*": pearl_wall(MODEL, 23, 25)}, bottom=False),
        *sh.slab("Chimney", stack, 25, 30, {"top": plain(FRAME, tone=0, light=0, dark=0), "*": frame_wall(MODEL, 25, 30)}, bottom=False),
        *sh.slab("Chimney_Band", sh.rounded(9, 9, (1,)), 26, 28, {"top": plain(AMBER, tone=2, light=0, dark=0), "bottom": plain(AMBER, tone=0, light=0, dark=0), "*": plain(AMBER, tone=1)}),
        *sh.slab("Chimney_Rim", rim, 30, 32, {"top": pearl_top(Outline(rim, hole=hole_of(10, np.ones((6, 6), bool)))), "bottom": frame_top(Outline(rim)), "*": metal_side(PEARL, 2, 2, 2)}),
        box_at("Ember", (-3, 29.3, -3), (3, 30.3, 3), glow_bar(), ("top",), shading="fullbright", hidden=True),
        Node("Smoke", pos=(0, 31, 0)),
    ]
    # The regulator behind it.
    parts += [
        box_at("Regulator", (-9, 23, -12), (9, 27, -6), graphite, ("front", "back", "left", "right", "top")),
        box_at("Regulator_Cap_0", (-7, 27, -11), (-1, 28, -7), teal, ("front", "back", "left", "right", "top")),
        box_at("Regulator_Cap_1", (1, 27, -11), (7, 28, -7), teal, ("front", "back", "left", "right", "top")),
    ]
    # The hatch at the back.
    hatch = surround("Hatch", (-6, 6, 4, 14), (-4, 4, 6, 12), (12, 13), graphite)
    hatch.append(box_at("Hatch_Door", (-4, 6, 11.6), (4, 12, 12.6), white, ("front",)))
    parts.append(Node("Hatch", rot=quat("y", 180), children=hatch))
    return Model(parts)


@spatial
def firebrick(face, w, h, where, seed, hot=None):
    """The inside of the furnace's oven: dark bricks. With `hot`, the heights its coils are at, how
    it looks by their light."""
    a, hh, b = MODEL.local(where)
    u = wall_u(face, a, b) if face in SIDES else a
    v = hh if face in SIDES else b
    ui, vi = np.floor(u + 1e-6).astype(int), np.floor(v + 1e-6).astype(int)
    course = np.floor_divide(vi, 3)
    joint = (vi % 3 == 0) | ((ui + 3 * (course % 2)) % 6 == 0)
    t = np.where(joint, 0, 1 + np.maximum(px.tiles(ui + 3 * (course % 2), vi, seed, tw=6, th=3, p=0.4, brick=False), 0))
    img = px.image(FRAME, t)
    if hot is not None:
        if face in SIDES:
            near = np.min([np.abs(hh - y) for y in hot], axis=0)
        else:
            near = np.full(hh.shape, 1.4)
        middle = np.abs(u) < 5
        img[~joint & (near < 2.2) & middle, :3] = AMBER(0)
        img[~joint & (near < 1.2) & middle & (np.abs(u) < 3), :3] = AMBER(1)
    return img


@painter
def coil(face, w, h, seed, lit):
    """A heating rod, with rings round it: dull until it's lit."""
    xx, yy = px.grid(w, h)
    ring = (xx + 1) % 4 == 0
    t = np.where(yy == 0, 4, 2) - np.where(ring, 2, 0) - np.where(((xx + 1) % 4 == 3) & (yy == 0), 1, 0)
    return px.image(AMBER if lit else FRAME, np.clip(t, 0, 4))


@painter
def hot_slot(face, w, h, seed):
    """A slot in a machine's side with fire behind it, hottest at its foot."""
    y = np.arange(h)
    t = np.tile(np.clip(np.round(3.4 - 3.2 * (h - 1 - y) / max(1, h - 1)), 0, 4).astype(int)[:, None], (1, w))
    return px.image(AMBER, np.clip(t + np.minimum(px.tiles(*px.grid(w, h), seed, tw=1, th=2, p=0.3), 0), 0, 4))


@painter
def small_screen(face, w, h, seed):
    """A small violet screen: a trace across it."""
    t = np.zeros((h, w), dtype=int)
    t[0, :] = 1
    for x in range(w):
        t[(h - 2) - (x * (h - 2)) // w if x % 3 else h // 2, x] = 3
    return px.image(VIOLET, t)


def heat_slots(name: str, degrees: float, wall: float, y0: float, y1: float) -> Node:
    """Three tall slots in a graphite frame, on the wall `wall` out from the middle that faces +Z
    turned by `degrees`: they glow with the heat inside."""
    graphite = metal(FRAME)
    out = surround(name, (-6, 6, y0, y1), (-4, 4, y0 + 2, y1 - 2), (wall, wall + 1), graphite)
    out.append(box_at(f"{name}_Back", (-4, y0 + 2, wall - 0.9), (4, y1 - 2, wall + 0.1), dark_back(), ("front",)))
    glow = hot_slot()
    for i, x in enumerate((-2, 1)):
        out.append(box_at(f"{name}_Bar_{i}", (x, y0 + 2, wall - 0.4), (x + 1, y1 - 2, wall + 0.6), {"*": metal_side(FRAME, 2, 1, 1)}, ("front", "left", "right")))
    for i, x in enumerate((-4, -1, 2)):
        out.append(box_at(f"{name}_Lit_{i}", (x, y0 + 2, wall - 0.8), (x + 2, y1 - 2, wall + 0.2), glow, ("front",), shading="fullbright", hidden=True))
    return Node(name, rot=quat("y", degrees), children=out)


COIL_ROWS = (41, 45, 49)


def furnace_half() -> list[Node]:
    """The lower half of the powered furnace: a white body, and the mouth its bars come out of."""
    graphite, teal, dark = metal(FRAME), metal(DEEP_TEAL), metal(FRAME, tone=1)
    white = metal(PEARL, tone=2)
    parts = [
        *machine_foot(),
        *sh.slab("Core", np.ones((24, 24), dtype=bool), 3, 28, {"*": panel_wall(3, 28, 8)}, top=False, bottom=False),
        *machine_pillars("Pillar", 3, 28, seams=(9, 18), screws=(3, 12)),
        *machine_deck("Belt_Foot", 28, 28, 30, sh.rounded(26, 26, (2, 1))),
        louvre("Vent_E", 90, 12, 7, 5, 26),
        louvre("Vent_W", -90, 12, 7, 5, 26),
    ]
    # The mouth, and its tray.
    parts += surround("Mouth", (-8, 8, 4, 16), (-6, 6, 7, 14), (12, 14), graphite)
    parts += [
        box_at("Mouth_Back", (-6, 7, 11.1), (6, 14, 12.1), dark_back(), ("front",)),
        box_at("Tray", (-5, 5, 13), (5, 7.1, 16), {"top": metal_top(FRAME, 1), "bottom": plain(FRAME, tone=0, light=0, dark=0), "*": metal_side(AMBER, 1, 1, 1)}),
        box_at("Tray_W", (-7, 5, 13), (-5, 8, 16), graphite),
        box_at("Tray_E", (5, 5, 13), (7, 8, 16), graphite),
    ]
    # The panel over it.
    parts += [
        box_at("Panel", (-8, 19, 12), (8, 26, 13.2), teal, ("front", "left", "right", "top", "bottom")),
        box_at("Screen_Frame", (2, 20, 12.8), (7, 25, 13.8), dark, ("front", "left", "right", "top", "bottom")),
        box_at("Screen", (3, 21, 13.1), (6, 24, 14), small_screen(), ("front", "left", "right", "top", "bottom"), shading="fullbright"),
        *machine_lamps("Lamp", ((-6.5, 21.5), (-3, 21.5)), 13.2),
    ]
    # The duct up its back.
    duct = [
        box_at("Duct", (-4, 4, 12), (4, 26, 14), graphite, ("front", "left", "right", "top", "bottom")),
        *[box_at(f"Clamp_{i}", (-5, y, 12), (5, y + 2, 15), white, ("front", "left", "right", "top", "bottom")) for i, y in enumerate((9, 20))],
    ]
    parts.append(Node("Duct", rot=quat("y", 180), children=duct))
    return parts


def furnace_model() -> Model:
    """The powered furnace, two blocks tall: its lower half, and over a graphite belt, an oven with
    three coils that glow as it smelts. Fins to cool it on top. The oven is a little narrower than
    the lower half, which it rises out of as the furnace unfolds (furnace_unfolds)."""
    parts = furnace_half()
    graphite, dark = metal(FRAME), metal(FRAME, tone=1)
    white = metal(PEARL, tone=2)
    # The belt, its lamps, and the ledge over it.
    parts += [
        Node("Belt", children=[
            *sh.slab("Belt", sh.rounded(26, 26, (1,)), 30, 34, {"*": frame_wall(MODEL, 30, 34, top_tone=0)}, top=False, bottom=False),
            *machine_lamps("Belt_Lamp", ((-7, 31), (-1, 31), (5, 31)), 13, (2, 2)),
        ]),
        Node("Belt_Top", children=machine_deck("Belt_Top", 28, 34, 36, sh.rounded(25, 25, (1,)))),
    ]
    # The oven: its back, its sides, and what's over and under its window.
    y0, y1 = 36, 56
    wall = panel_wall(y0, y1, 8)
    brick = firebrick()
    oven = [
        *machine_pillars("Post", y0, y1, seams=(10,), screws=(3,), size=4),
        box_at("Oven_Body", (-11.5, y0, -11.5), (11.5, y1, 5.5), wall, ("back", "left", "right")),
        box_at("Oven_W", (-11.5, y0, 5.5), (-7.5, y1, 11.5), wall, ("left", "front")),
        box_at("Oven_E", (7.5, y0, 5.5), (11.5, y1, 11.5), wall, ("right", "front")),
        box_at("Oven_Sill", (-7.5, y0, 5.5), (7.5, 40, 11.5), {"top": brick, "*": wall}, ("front", "top")),
        box_at("Oven_Lintel", (-7.5, 52, 5.5), (7.5, y1, 11.5), {"bottom": brick, "*": wall}, ("front", "bottom")),
        box_at("Oven_Back", (-7, 40, 5.1), (7, 52, 6.1), brick, ("front",)),
        box_at("Oven_Lining_W", (-8, 40, 5.5), (-7, 52, 11.5), brick, ("right",)),
        box_at("Oven_Lining_E", (7, 40, 5.5), (8, 52, 11.5), brick, ("left",)),
        Node("Window", children=surround("Window", (-9, 9, 38, 54), (-7, 7, 40, 52), (11.5, 13.5), graphite)),
    ]
    rows = tuple(y + 1 for y in COIL_ROWS)
    hot = firebrick(hot=rows)
    oven += [
        box_at("Glow_Back", (-7, 40, 5.3), (7, 52, 6.2), hot, ("front",), shading="fullbright", hidden=True),
        box_at("Glow_Sill", (-7, 39.2, 6.5), (7, 40.1, 11.5), hot, ("top",), shading="fullbright", hidden=True),
    ]
    off, on = coil(False), coil(True)
    for i, y in enumerate(COIL_ROWS):
        oven.append(box_at(f"Coil_{i}", (-7, y, 8), (7, y + 2, 10), off, ("front", "back", "top", "bottom")))
        oven.append(box_at(f"Coil_Lit_{i}", (-7, y - 0.1, 7.9), (7, y + 2.1, 10.1), on, ("front", "back", "top", "bottom"), shading="fullbright", hidden=True))
    oven += [heat_slots("Slots_E", 90, 11.5, 39, 53), heat_slots("Slots_W", -90, 11.5, 39, 53)]
    duct = [
        box_at("Duct_Pipe", (-4, 38, 11.5), (4, 54, 13.5), graphite, ("front", "left", "right", "top", "bottom")),
        *[box_at(f"Clamp_{i}", (-5, y, 11.5), (5, y + 2, 14.5), white, ("front", "left", "right", "top", "bottom")) for i, y in ((2, 41), (3, 49))],
    ]
    oven.append(Node("Duct_Upper", rot=quat("y", 180), children=duct))
    # The cap, and the fins that cool it.
    crown = sh.rounded(24, 24, (2, 1))
    fins = [
        *sh.slab("Crown", crown, 58, 59, {"top": pearl_top(Outline(crown, hole=hole_of(24, np.ones((18, 18), bool)))), "*": pearl_wall(MODEL, 58, 59)}, bottom=False),
        box_at("Heat_Sink", (-9, 59, -9), (9, 60, 9), dark, ("front", "back", "left", "right", "top")),
        *[box_at(f"Fin_{i}", (x, 60, -8), (x + 2, 63, 8), graphite, ("front", "back", "left", "right", "top")) for i, x in enumerate((-9, -5, -1, 3, 7))],
        *[box_at(f"Fin_Lit_{i}", (x, 59.2, -7), (x + 2, 60.2, 7), glow_bar(), ("top",), shading="fullbright", hidden=True) for i, x in enumerate((-7, -3, 1, 5))],
    ]
    oven += [*machine_deck("Cap", 28, 56, 58, crown), Node("Fins", children=fins)]
    parts.append(Node("Oven", children=oven))
    # The coil that a player puts on it, seen as it sinks into the machine.
    parts.append(Node("Drop", pos=(0, 32, 0), children=coil_parts("Drop_", hidden=True, fleeting=True)))
    return Model(parts)


def furnace_base_model() -> Model:
    """The furnace until it's built: its lower half, with a socket on top for its coil."""
    lid, well = sh.square_ring(28, 12, (2, 1)), np.ones((12, 12), dtype=bool)
    dark = metal(FRAME, tone=1)
    return Model([
        *furnace_half(),
        *sh.slab("Lid", lid, 30, 32, {"top": frame_top(Outline(lid, hole=hole_of(28, well)), lip_tone=0), "bottom": frame_top(Outline(lid)), "*": frame_wall(MODEL, 30, 32, top_tone=3)}),
        *sh.slab("Socket", sh.square_ring(16, 12), 32, 33, {"top": metal_top(PEARL, 1), "*": metal_side(PEARL, 2, 1, 1)}, bottom=False),
        box_at("Well", (-6, 29.5, -6), (6, 30.5, 6), dark, ("top",)),
        *[box_at(f"Contact_{i}", (x, 30, -3), (x + 2, 32, 3), metal(AMBER, tone=1), ("front", "back", "left", "right", "top")) for i, x in enumerate((-4, 2))],
    ])


FURNACE_UNFOLDS = 72
"""How many frames the furnace takes to unfold: its UnfoldTime."""


def furnace_unfolds(model: Model) -> dict:
    """How the furnace unfolds: the coil sinks into its lid, which rises with the oven under it;
    the belt comes up after that, and the window, slots and fins pop out."""
    rises, belt, pops = (20, 28), (21, 28), (54, 61)
    moves = {
        "Drop": [(3, 20, (0, 0, 0), (0, -29, 0), "in")],
        "Oven": [(*rises, (0, -26, 0), (0, -20, 0), "line"), (28, 54, (0, -20, 0), (0, 0, 0))],
        "Belt": [(*belt, (0, -2, 0), (0, 0, 0), "line")],
        "Belt_Top": [(*belt, (0, -3.75, 0), (0, 0, 0), "line")],
        "Window": [(*pops, (0, 0, -2.6), (0, 0, 0))],
        "Slots_E": [(*pops, (-1.6, 0, 0), (0, 0, 0))],
        "Slots_W": [(*pops, (1.6, 0, 0), (0, 0, 0))],
        "Duct_Upper": [(*pops, (0, 0, 3.6), (0, 0, 0))],
        "Fins": [(58, 68, (0, -7.2, 0), (0, 0, 0))],
    }
    shown = {}
    for box, _, _ in model._boxes():
        if box.fleeting:
            shown[box.name] = [(0, True), (21, False)]
        elif box.name.startswith(("Belt_Top", "Belt_Lamp")) or box.name.startswith("Belt_") and not box.name.startswith("Belt_Foot"):
            shown[box.name] = [(0, False)] if box.hidden else [(0, False), (21, True)]
        elif box.hidden:
            # Its lamps flash, once it's done.
            flashes = [(0, False), (62, True), (66, False), (69, True)]
            shown[box.name] = flashes if box.name.startswith("Lamp_") else [(0, False)]
    for i in range(3):
        shown[f"Belt_Lamp_Lit_{i}"] = [(0, False), (62, True), (66, False), (69, True)]
    return anim.unfolding(moves, shown, FURNACE_UNFOLDS)


# --- Circuitry: the pulverizer -------------------------------------------------------------------

# Its hopper, from the throat up: how wide each step of it is outside and inside, and from what
# height to what.
HOPPER = ((18, 14, 21, 23), (20, 16, 23, 25), (22, 18, 25, 27))
# What turns: the two rollers in the hopper, one against the other, so that what's between them is
# drawn down; and the drum in its side.
CRUSHERS = {"Roller_N": ("x", 2), "Roller_S": ("x", -2), "Drum": ("z", 2)}
PULVERIZER_LOOP = 120
# The lumps that drop into the hopper as it works: where each lands (x, z), how big it is, and the
# frame it starts at.
LUMPS = ((-3.5, -0.4, 4, 0), (3.5, 0.5, 3, 38), (-0.5, 0.2, 3, 74))
LUMP_FALLS, LUMP_SINKS = 10, 42


@spatial
def hopper_wall(face, w, h, where, seed, y0, y1, hole, ramp, tone):
    """A wall of the hopper, which is `hole` wide inside: metal outside, and graphite inside, darker
    further down."""
    a, hh, b = MODEL.local(where)
    u = wall_u(face, a, b)
    row = _row(hh, y1)
    n = int(round(y1 - y0))
    t = tone + px.tiles(u, hh, seed, tw=3, th=2, p=0.4)
    t = np.where(row == 0, tone + (1 if n <= 2 else 2), np.where((row == n - 1) & (n > 2), tone - 1, t))
    img = px.image(ramp, np.clip(t, 0, ramp.top))
    deep = np.where(hh > 27, 2, 1) + np.minimum(px.tiles(u, hh, seed + 1, tw=3, th=2, p=0.5), 0)
    inside = np.maximum(np.abs(a), np.abs(b)) < hole / 2 + 0.01
    img[inside] = px.image(FRAME, np.where(row == 0, deep + 1, deep))[inside]
    return img


@painter
def hazard(face, w, h, seed):
    """A hazard plate: broad slanting stripes, amber and graphite, worn here and there. Only ever on
    what's dangerous to touch."""
    xx, yy = px.grid(w, h)
    amber = (xx + yy) // 3 % 2 == 0
    worn = np.minimum(px.tiles(xx, yy, seed, tw=2, th=1, p=0.35), 0)
    img = px.image(FRAME, np.where(yy == 0, 2, 1) + worn)
    img[amber] = px.image(AMBER, np.clip(np.where(yy == 0, 2, 1) + worn, 0, 4))[amber]
    return img


@painter
def rubble(face, w, h, seed):
    """Broken ore: dark stone, flecked with amber."""
    xx, yy = px.grid(w, h)
    t = 2 + px.tiles(xx, yy, seed, tw=1, th=1, p=0.6)
    if face == "top":
        t += 1
    img = px.image(FRAME, np.clip(np.where(yy == h - 1, t - 1, t), 0, 4))
    fleck = px.hash2(xx, yy, seed + 7) < 0.16
    img[fleck] = px.image(AMBER, np.where(yy == 0, 1, 0))[fleck]
    return img


def toothed(name: str, centre, facing: str, length: float, discs, paints: dict) -> Node:
    """A roller with teeth, that turns about its own length: `discs` is where along that each of its
    rings of four teeth is."""
    children: list[Node] = [Box(f"{name}_Core", size=(3, length, 3), stretch=(1, 1 - 0.24 / length, 1), paint=paints["core"])]
    for k, y in enumerate(discs):
        children += sh.bars(f"{name}_Teeth_{k}", 4, 3.5, 2, 1.8, paints["teeth"], phase=45.0 * (k % 2), y=y)
    return sh.standing(name, centre, facing, children, spin=name)


def pulverizer_model() -> Model:
    """The pulverizer: a white body with a mouth that its dust comes out of, and a hopper on top
    with two toothed rollers turning in it. A third turns in an opening in its side, under a hazard
    plate; and on its back is the motor."""
    graphite, teal, dark, pale = metal(FRAME), metal(DEEP_TEAL), metal(FRAME, tone=1), metal(FRAME, tone=3)
    y0, y1 = 3, 18
    wall, inside, broken = panel_wall(y0, y1, 8), dark_back(), rubble()
    # The body, with the opening in its right side.
    parts: list[Node] = [
        *machine_foot(),
        box_at("Core", (-12, y0, -12), (5, y1, 12), {"right": inside, "*": wall}, SIDES),
        box_at("Core_Back", (5, y0, -12), (12, y1, -4), {"front": inside, "*": wall}, ("back", "right", "front")),
        box_at("Core_Front", (5, y0, 4), (12, y1, 12), {"back": inside, "*": wall}, ("front", "right", "back")),
        box_at("Core_Sill", (5, y0, -4), (12, 5, 4), {"top": broken, "*": wall}, ("right", "top")),
        box_at("Core_Lintel", (5, 12, -4), (12, y1, 4), {"bottom": inside, "*": wall}, ("right", "bottom")),
        *machine_pillars("Pillar", y0, y1, seams=(10,), screws=(2,)),
        *machine_deck("Deck", 28, 18, 20, np.ones((20, 20), dtype=bool)),
        louvre("Vent_W", -90, 12, 7, 4, 17),
    ]
    # The mouth, and the tray under it.
    parts += surround("Mouth", (-8, 8, 3, 14), (-5, 5, 6, 12), (12, 14), graphite)
    parts += [
        box_at("Mouth_Back", (-5, 6, 11.1), (5, 12, 12.1), inside, ("front",)),
        box_at("Mouth_Hood", (-7, 14, 12), (7, 16, 13), dark, ("front", "top", "left", "right")),
        box_at("Tray", (-5, 3, 14), (5, 5, 15), {"top": broken, "*": metal_side(AMBER, 1, 1, 1)}, ("front", "top", "bottom")),
        box_at("Tray_Lip", (-5, 2, 14.9), (5, 4, 15.9), teal, ("front", "back", "top", "bottom")),
        box_at("Cheek_W", (-8, 2, 14), (-5, 7, 16), pale),
        box_at("Cheek_E", (5, 2, 14), (8, 7, 16), pale),
        *[box_at(f"Spill_{i}", (x, y, z), (x + w, y + 1, z + 1), broken, ("front", "back", "top", "left", "right")) for i, (x, w, y, z) in enumerate(((-4, 3, 6, 13.1), (-1, 4, 5, 14.1), (2, 3, 6, 13.1)))],
    ]
    # The opening in its side, and what's round it.
    steel = {"core": metal(FRAME, tone=1, light=1, dark=1), "teeth": metal(PEARL, tone=1, light=2, dark=1)}
    guard = surround("Guard", (-6, 6, 3, 14), (-4, 4, 5, 12), (12, 13), graphite)
    guard += [
        box_at("Guard_Teal", (-8, 4, 12), (-6, 13, 12.8), teal, ("front", "left", "right", "top", "bottom")),
        box_at("Guard_Amber", (6, 5, 12), (8, 12, 12.8), {"*": metal_side(AMBER, 1, 1, 1)}, ("front", "left", "right", "top", "bottom")),
        box_at("Hazard", (-6, 14, 12), (6, 17, 13.2), hazard(), ("front", "left", "right", "top", "bottom")),
        *machine_lamps("Side_Lamp", ((-11.5, 13),), 13),
    ]
    parts.append(Node("Guard", rot=quat("y", 90), children=guard))
    parts.append(toothed("Drum", (9, 8.5, 0), "+Z", 8, (-2.5, 0, 2.5), steel))
    # The motor on its back.
    motor = [
        box_at("Motor", (-7, 5, 12), (7, 14, 15), graphite, ("front", "left", "right", "top", "bottom")),
        *[box_at(f"Motor_Fin_{i}", (x, 4, 12), (x + 2, 15, 16), dark, ("front", "left", "right", "top", "bottom")) for i, x in enumerate((-4, -1, 2))],
        box_at("Motor_Cap_W", (-9, 6, 12), (-7, 13, 15), AMBER_CAP, ("front", "left", "top", "bottom")),
        box_at("Motor_Cap_E", (7, 6, 12), (9, 13, 15), AMBER_CAP, ("front", "right", "top", "bottom")),
    ]
    parts.append(Node("Motor", rot=quat("y", 180), children=motor))
    # The hopper: its throat, its funnel, a teal band with lamps, and the rim.
    collar, band, rim = sh.square_ring(20, 14, (1,)), sh.square_ring(24, 20, ()), sh.square_ring(26, 20, (1,))
    parts.append(box_at("Pit", (-7, 19.1, -7), (7, 20.1, 7), inside, ("top",)))
    parts += sh.slab("Collar", collar, 20, 21, {"top": frame_top(Outline(collar)), "*": hopper_wall(20, 21, 14, FRAME, 2)}, bottom=False)
    for k, (wide, hole, foot, top) in enumerate(HOPPER):
        ring = sh.square_ring(wide, hole, ())
        parts += sh.slab(f"Funnel_{k}", ring, foot, top, {"top": plain(FRAME, tone=2, light=0, dark=0), "bottom": plain(PEARL, tone=0, light=0, dark=0), "*": hopper_wall(foot, top, hole, PEARL, 1)})
    parts += sh.slab("Band", band, 27, 30, {"top": plain(FRAME, tone=2, light=0, dark=0), "bottom": plain(DEEP_TEAL, tone=0, light=0, dark=0), "*": hopper_wall(27, 30, 20, DEEP_TEAL, 2)})
    parts += sh.slab("Rim", rim, 30, 32, {"top": pearl_top(Outline(rim, hole=hole_of(26, np.ones((20, 20), dtype=bool)))), "bottom": plain(FRAME, tone=1, light=0, dark=0), "*": hopper_wall(30, 32, 20, PEARL, 2)})
    cap = {"*": metal_side(PEARL, 2, 2, 1), "bottom": plain(PEARL, tone=0, light=0, dark=0)}
    parts += [box_at(f"Band_Cap_{i}", (sx * 10.7 - 1.5, 26.9, sz * 10.7 - 1.5), (sx * 10.7 + 1.5, 29.9, sz * 10.7 + 1.5), cap) for i, (sx, sz) in enumerate(CORNERS)]
    parts += [
        *machine_lamps("Band_Lamp", ((-8.5, 27.5), (6.5, 27.5)), 12),
        Node("Band_E", rot=quat("y", 90), children=machine_lamps("Band_E_Lamp", ((-8.5, 27.5), (6.5, 27.5)), 12)),
        box_at("Port", (-3, 23.1, 9.2), (3, 26.9, 12), dark, ("front", "left", "right", "top", "bottom")),
        box_at("Port_Dark", (-2, 24, 11.3), (2, 26, 12.3), {"*": metal_side(AMBER, 0, 1, 0)}, ("front", "left", "right", "top", "bottom")),
        box_at("Port_Lit", (-2.05, 23.95, 11.4), (2.05, 26.05, 12.4), glow_bar(), ("front", "left", "right", "top", "bottom"), shading="fullbright", hidden=True),
        # What turns the rollers.
        box_at("Drive", (-14, 20, -5), (-10.2, 27.2, 5), graphite, (*SIDES, "top")),
        box_at("Drive_Cap", (-14.6, 21, -3), (-12.6, 26, 3), AMBER_CAP, ("left", "front", "back", "top", "bottom")),
    ]
    parts += [
        toothed("Roller_N", (0, 22.6, -2.9), "+X", 14, (-5, -1, 3), steel),
        toothed("Roller_S", (0, 22.6, 2.9), "+X", 14, (-3, 1, 5), steel),
    ]
    # What's thrown in, and where its dust comes off.
    for i, (x, z, size, _) in enumerate(LUMPS):
        lump = Box(f"Lump_{i}_Rock", size=(size, size - 1, size), rot=quat("y", 25 + 40 * i), paint=broken, hidden=True, fleeting=True)
        parts.append(Node(f"Lump_{i}", pos=(x, 27, z), children=[lump]))
    parts.append(Node("Dust", pos=(0, 27, 0)))
    return Model(parts)


def lump_moves() -> tuple[dict, dict]:
    """How the lumps go as the pulverizer works, and when each is seen: it drops into the hopper,
    bounces on the rollers, and is drawn down between them."""
    moves, seen = {}, {}
    for i, (_, _, _, start) in enumerate(LUMPS):
        down, gone = start + LUMP_FALLS, start + LUMP_SINKS
        bounces = [(down + 4, (0.3, 1.2, 0)), (down + 8, (0, 0, 0)), (down + 11, (-0.3, 0.6, 0.2)), (down + 14, (0, -0.4, 0))]
        fall = [(start + f * LUMP_FALLS, (0, 8 * (1 - f * f), 0)) for f in (0, 0.25, 0.5, 0.75, 1)]
        moves[f"Lump_{i}"] = [*([(0, (0, 8, 0))] if start else []), *fall, *bounces, (gone, (0, -6.5, 0)), (PULVERIZER_LOOP - 1, (0, -6.5, 0))]
        seen[f"Lump_{i}_Rock"] = [(0, True)] if start == 0 else [(0, False), (start, True)]
        seen[f"Lump_{i}_Rock"].append((gone, False))
    return moves, seen


# --- Circuitry: the grinder and assembler ---------------------------------------------------------


def workshop_panel():
    """Use the same enamel grain before and after the lift, even on different texture sheets."""
    paint = metal_side(PEARL, 2, 2, 2)
    return lambda face, w, h: workshop_doors(paint(face, w, h), w, h)


def workshop_doors(img, w, h):
    """Divided pearl panels with recessed fasteners on each door."""
    if w >= 7 and h >= 7:
        n = max(1, round(w / 18))
        for i in range(n):
            x, end = i * w // n, (i + 1) * w // n
            if x:
                px.rect(img, FRAME, 1, x - 1, 0, x - 1, h - 1)
                px.rect(img, PEARL, 4, x, 1, x, h - 2)
            for u in (x + 2, end - 4):
                for v in (2, h - 4):
                    px.screw(img, u, v)
    return img


def enamel():
    return {**metal(PEARL, 2), "*": workshop_panel()}


def socket(name, x, y, z):
    """An amber corner cap, with a dark inset."""
    return [
        Box(name, (x, y, z), size=(6, 6, 6), paint=metal(AMBER)),
        Box(name + "_Bolt", (x, y, z + 3), size=(2, 2, 1), paint=metal(FRAME, 1)),
    ]


def workshop_base(grinder: bool) -> Model:
    """The single box placed first. A three-lug socket or twin rails show what it opens into."""
    frame, teal, white = metal(FRAME), metal(DEEP_TEAL), enamel()
    base = [
        *machine_foot(),
        Box("Shell", (0, 14, 0), size=(26, 22, 26), paint=white),
        *machine_deck("Rim", 28, 25, 28),
        Box("Inset", (0, 14, 13.5), size=(18, 12, 1), paint=teal),
        Box("Display", (0, 14, 14.5), size=(12, 6, 1), paint=small_screen(), shading="fullbright"),
        *[Box(f"Post_{i}", (x * 12.4, 14, z * 12.4), size=(4, 22, 4), paint=frame) for i, (x, z) in enumerate(CORNERS)],
        *[part for x in (-11.8, 11.8) for part in socket(f"Cap_{int(x)}", x, 24, 12)],
        *sh.slab("Deck", sh.rounded(24, 24, (2, 1)), 28, 30, teal),
    ]
    if grinder:
        base += sh.slab("Socket", sh.disc(14), 30, 31, frame)
        for i in range(3):
            base.append(Node(f"Lug_{i}", rot=quat("y", i * 120)).add(
                Box("Key", (0, 31, 9.5), size=(4, 2, 4), paint=metal(AMBER))))
    else:
        base += [Box(f"Rail_{x}", (x, 31, 0), size=(4, 2, 20), paint=frame) for x in (-8, 8)]
    base.append(Box("Cell", (0, 31, 0), size=(6, 2, 6), paint=lamp(True), shading="fullbright"))
    return Model(base)


def workbench(depth: int) -> list[Node]:
    """Full width base, with an inset delivery tray, control strip and side vents."""
    d = depth // 2
    frame, dark, teal, white = metal(FRAME), metal(FRAME, 1), metal(DEEP_TEAL), enamel()
    parts = [
        *sh.slab("Skid", sh.rounded(60, depth + 2, (2, 1)), 0, 3, frame),
        Box("Chassis", (0, 14, 0), size=(56, 22, depth - 2), paint={**teal, "left": workshop_panel(), "right": workshop_panel()}),
        Box("Casing", (0, 14, 0), size=(54, 20, depth), paint=white),
        *sh.slab("Deck", sh.rounded(60, depth + 2, (2, 1)), 25, 28, frame),
        Box("Lip", (0, 26.5, d + 1), size=(42, 1, 1), paint=teal),
        Box("Panel", (0, 14, d + .5), size=(32, 16, 1), paint=dark),
        Box("Bay", (-3, 13, d + 1.5), size=(19, 10, 1), paint=teal),
        Box("Chute", (-3, 13, d + 2), size=(15, 6, 1), paint=dark_back()),
        Box("Shelf", (-3, 9.15, d + 2), size=(16, 2, 2), paint=metal(PEARL, 1)),
        Box("Trim", (-3, 10.5, d + 2.7), size=(13, 1, 1), paint=metal(AMBER, 1)),
        Box("Screen", (11, 16, d + 1.5), size=(6, 6, 1), paint=small_screen(), shading="fullbright"),
        *machine_lamps("Console", [(8, 9), (12, 9)], d + 1),
        *machine_lamps("Lights", [(-12, 19), (-6, 19), (0, 19)], d + 1, size=(5, 2)),
        louvre("Vent_E", 90, 28, 9, 6, 22),
        louvre("Vent_W", -90, 28, 9, 6, 22),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        parts += [
            Box(f"Post_{i}", (25.9 * sx, 14, sz * (d - 2)), size=(5, 22, 6), paint=frame),
            Box(f"Trim_{i}", (26 * sx, 14, sz * (d + 1)), size=(3, 14, 1), paint=white),
            *socket(f"Guard_{i}", 26.5 * sx, 24, sz * (d - 1)),
        ]
    return parts


def grinder_model() -> Model:
    """A three-shoe rotary mill hanging from a bridge above a stepped grinding bed."""
    frame, dark, teal, white = metal(FRAME), metal(FRAME, 1), metal(DEEP_TEAL), enamel()
    parts = workbench(56)
    parts += [
        *sh.slab("Table", sh.rounded(42, 42, (5, 3, 2, 1, 1)), 28, 30, teal),
        *sh.slab("Bed", sh.rounded(38, 38, (4, 2, 1, 1)), 30, 32, dark),
        Box("Feed", (0, 29, 24), size=(30, 2, 6), paint=white),
        Box("Hatch", (0, 30, 24), size=(23, 1, 4), paint=frame),
        Box("Rack", (0, 30, -24), size=(40, 4, 6), paint=frame),
        Node("Work", (0, 35.2, 3.2)),
    ]
    arch = [
        *sh.slab("Crosshead", sh.rounded(60, 16, (2, 1)), 51, 56, white),
        Box("Web", (0, 50, 0), size=(42, 2, 13), paint=teal),
        Box("Ridge", (0, 57, 0), size=(52, 2, 12), paint=frame),
        *sh.slab("Drive", sh.rounded(24, 20, (3, 2, 1)), 56.5, 60.5, teal),
        Box("Cover", (0, 61.5, 0), size=(18, 2, 14), paint=white),
        Box("Crown", (0, 62.5, 0), size=(14, 1, 10), paint=dark),
        Box("Cell", (0, 63.5, 0), size=(10, 1, 6), paint=lamp(True), shading="fullbright"),
        Box("Lock", (0, 54, 9), size=(16, 8, 3), paint=frame),
        Box("Power", (0, 54, 11), size=(10, 2, 1), paint=lamp(True), shading="fullbright"),
    ]
    for i, sx in enumerate((-1, 1)):
        x = 25 * sx
        parts += [
            Box(f"Boot_{i}", (x, 31, 0), size=(8, 6, 20), paint=teal),
            Box(f"Lower_{i}", (x, 37, 0), size=(7, 10, 16), paint=white),
        ]
        arch += [
            Box(f"Ram_{i}", (x, 44, 0), size=(6, 14, 13), paint=frame),
            Box(f"Band_{i}", (x, 46, 0), size=(8, 4, 15), paint=teal),
            *socket(f"BridgeCap_{i}", x * .98, 53.5, 7),
        ]
    parts.append(Node("Bridge", children=arch))
    spindle = Node("Spindle", (0, 40, 0)).add(
        Box("Axle", (0, 5, 0), size=(8, 9, 8), paint=dark),
        Box("Motor", (0, 6, 0), size=(13, 5, 13), paint=white),
        Box("Field", (0, 3, 0), size=(12, 1, 12), paint=lamp(True), shading="fullbright"),
        Box("Boss", (0, -1, 0), size=(10, 7, 10), paint=teal),
    )
    rotor = Node("Runner")
    for i in range(3):
        rotor.add(Node(f"Arm_{i}", rot=quat("y", 120 * i)).add(
            Box(f"Spoke_{i}", (0, 0, 8), size=(5, 4, 12), paint=frame),
            Box(f"Shoe_{i}", (0, -2, 13), size=(8, 8, 7), paint=white),
            Box(f"Toe_{i}", (0, -5, 13), size=(9, 3, 8), paint=dark),
            Box(f"Latch_{i}", (0, 1, 13), size=(6, 3, 8), paint=metal(AMBER)),
            Box(f"Pin_{i}", (0, 2.25, 13), size=(2, 1, 2), paint=frame),
        ))
    parts.append(spindle.add(rotor))
    return Model([Node("Mill", (-16, 0, -16), children=parts)])


def assembler_model() -> Model:
    """A travelling column and two linked arms. The wrist keeps the tool upright over its jig."""
    frame, dark, teal, white = metal(FRAME), metal(FRAME, 1), metal(DEEP_TEAL), enamel()
    parts = workbench(24)
    parts += [
        Box("RailBed", (18, 29, 0), size=(20, 2, 24), paint=teal),
        *[Box(f"Guide_{i}", (x, 31, 0), size=(3, 2, 22), paint=metal(PEARL, 1)) for i, x in enumerate((13, 23))],
        *sh.slab("Jig", sh.rounded(30, 22, (2, 1)), 28, 30, teal, centre=(-9, 0)),
        Box("Bed", (-9, 31, 0), size=(24, 2, 18), paint=dark),
        *[Box(f"Clamp_{i}", (x, 32, 0), size=(3, 4, 14), paint=white) for i, x in enumerate((-21, 3))],
        *[Box(f"Groove_{i}", (-9, 32.5, z), size=(18, 1, 2), paint=frame) for i, z in enumerate((-6, 0, 6))],
        Node("Work", (-8, 35.2, 0)),
    ]
    carriage = Node("Carriage", (18, 48, 2)).add(
        Box("Slide", (0, -14, 0), size=(18, 4, 14), paint=frame),
        Box("Sleeve", (0, -10, 0), size=(14, 7, 12), paint=white),
        Box("Collar", (0, -6, 0), size=(15, 3, 13), paint=teal),
        Box("Mast", (0, -2, 0), size=(10, 6, 9), paint=dark),
        Box("Cylinder", (0, 0, 0), size=(12, 10, 12), paint=frame),
        *socket("Pivot", 0, 0, 5),
        Box("Crown", (0, 6, 0), size=(10, 2, 10), paint=teal),
        Box("Cell", (0, 7.5, 0), size=(6, 1, 6), paint=lamp(True), shading="fullbright"),
    )
    arm = Node("Arm").add(
        Box("Link", (-7, 1.75, 0), size=(12, 6, 7), paint=white),
        Box("Line", (-8, 2, 3.5), size=(7, 2, 1), paint=teal),
    )
    wrist = Node("Wrist", (-13, 3, 0)).add(
        Box("Fork", (-7, 0, 0), size=(14, 6, 8), paint=frame),
        Box("Joint", (0, 0, 0), size=(8, 9, 10), paint=teal),
        *socket("JointPin", 0, 0, 4),
        Box("Track", (-12, -4, 0), size=(18, 2, 5), paint=metal(PEARL, 1)),
        Box("TrackTop", (-12, 4, 0), size=(18, 2, 5), paint=white),
    )
    tool = Node("Printer", (-13, 0, 0)).add(
        Box("Head", (0, 0, 0), size=(10, 12, 10), paint=white),
        Box("Hood", (0, 6, 0), size=(12, 3, 12), paint=frame),
        Box("HeadPlate", (0, 0, 5), size=(8, 7, 2), paint=teal),
        Box("Lens", (0, 0, 6.5), size=(4, 3, 1), paint=lamp(True), shading="fullbright"),
        Box("Cap", (0, 8, 0), size=(8, 1, 8), paint=metal(AMBER)),
        Box("Chuck", (0, -7, 0), size=(8, 3, 8), paint=teal),
        Node("Tip", (0, -9, 0)).add(
            Box("Bit", (0, 0, 0), size=(5, 3, 4), paint=frame),
            Box("Ring", (0, -2, 0), size=(4, 1, 4), paint=metal(AMBER)),
            Box("Nozzle", (0, -3, 0), size=(2, 1, 2), paint=lamp(True), shading="fullbright"),
        ),
        Box("Arc", (0, -13.45, 0), size=(1, 2, 1), paint=lamp(True), shading="fullbright", hidden=True),
    )
    parts.append(carriage.add(arm.add(wrist.add(tool))))
    return Model([Node("Bench", (-16, 0, 0), children=parts)])


def workshop_motion(grinder: bool, frames: int) -> tuple[dict, dict]:
    """Animation keys in fractions of a job. Angles are measured about each joint's own pivot."""
    if grinder:
        # Eight shoes pass the front. The runner has threefold symmetry.
        angles = {
            "Runner": ("y", [(i / 24, 40 * i) for i in range(25)]),
            "Spindle": ("z", [(i / 36, 1.15 * math.sin(i * math.pi / 2)) for i in range(37)]),
        }
        offsets = {}
    else:
        joints = [(0, 0), (.458, 20), (.681, -18), (1, 0)]
        angles = {
            "Arm": ("z", joints),
            "Wrist": ("z", [(t, -angle) for t, angle in joints]),
            "Tip": ("y", [(i / 12, 60 * i) for i in range(13)]),
        }
        offsets = {
            "Carriage": [(t, (0, 0, z)) for t, z in ((0, 0), (.32, -3.8), (.6, -.25), (.792, -5.13), (1, 0))],
            "Printer": [(t, (x, 0, 0)) for t, x in ((0, 0), (.236, 2.25), (.486, -4), (.75, 2.25), (1, 0))],
        }
    moves = {k: [(round(t * frames), p) for t, p in keys] for k, keys in offsets.items()}
    turns = {k: [(round(t * frames), quat(axis, angle)) for t, angle in keys] for k, (axis, keys) in angles.items()}
    return moves, turns


def turn_joint(data: dict, joint: str, keys: list[tuple]) -> None:
    """Add rotation to a joint without discarding its existing travel or visibility."""
    track = data["nodeAnimations"].setdefault(joint, anim._track())
    track["orientation"] = [
        {"time": t, "delta": dict(zip("xyzw", q)), "interpolationType": "linear"} for t, q in keys
    ]


WORKSHOP_FIT = 72  # The first 1.2 seconds of either assembly, at 60 frames per second.


def workshop_fit(machine: Model, grinder: bool) -> tuple[Model, dict]:
    """Close the frames around the base and draw the actual coils and pistons into its deck.
    Keeping this separate from the working head keeps both animated models small."""
    rest = (0, 0, 0)
    depth = 56 if grinder else 24
    middle = (-16, 0, -16 if grinder else 0)
    # Reuse the actual case, including its paint, so the last and first poses match.
    bench = [n for n in machine.nodes[0].children if n.name.startswith(("Skid_", "Deck_", "Post_", "Guard_", "Chassis", "Casing"))]
    parts, moves, shown = [], {}, {}

    def part(name, pos, children, until):
        group = Node(name, pos, children=children)
        parts.append(group)
        for node, _, _ in Model(children)._walk():
            node.name = name + "_" + node.name
            if isinstance(node, Box):
                node.hidden = node.fleeting = True
                shown[node.name] = [(0, True), (until, False)]

    # Keep the face and corners of the placed control block. Its rounded edges and the feet
    # under the moving parts reduce to single plates as the frames close around them.
    frame = metal(FRAME)
    base = [n for n in workshop_base(grinder).nodes if n.name.startswith(("Shell", "Post_", "Cap_", "Inset", "Display"))]
    part("Control", rest, [
        *base,
        Box("Foot", (0, 1.5, 0), size=(30, 3, 30), paint=frame),
        Box("Top", (0, 27.5, 0), size=(28, 5, 28), paint=frame),
    ], 40)
    moves["Control"] = [(16, 40, rest, (-5, 0, -5 if grinder else 0), "in")]
    moves["Control_Top"] = [(18, 37, rest, (0, -4, 0))]

    def close_frame(bars, start, end):
        for node in bars:
            z = node.pos[2]
            # The narrow bench also draws both rows of corners in under its lid.
            dz = -5 * np.sign(z) if not grinder else 0
            dy = -6 if node.name.endswith("_1") else 0
            if dz or dy:
                moves[node.name] = [(start, end, rest, (0, dy, dz), "in")]

    # Only the outer rails need to be visible between neighbouring frames.
    for i, (sx, sz) in enumerate(CORNERS[:3] if grinder else [(-1, 0)]):
        name = f"Frame{i}"
        inside = ("EW"[sx > 0],) + (("SN"[sz > 0],) if sz else ())
        bars = [n for n in frame_model().nodes if not n.name.startswith(tuple(
            prefix + side for side in inside for prefix in ("Rail_", "Plate_")))]
        part(name, (16 * (sx - 1), 0, 16 * (sz - 1) if sz else 0), bars, 40)
        moves[name] = [(16, 40, rest, (-5 * sx, 0, -5 * sz), "in")]
        close_frame(bars, 12, 37)

    # A pair of shutters opens from the centre seam. The last pose has the same rounded deck,
    # corner posts and footprint as the first frame of the lift.
    for n in bench:
        shown[n.name] = [(0, False), (20 if n.name.startswith(("Skid_", "Deck_")) else 31, True)]
        if n.name.startswith("Deck_"):
            moves[n.name] = [(20, 38, (0, 4, 0), rest, "in")]
    for i, sign in enumerate((-1, 1)):
        name = f"Shutter{i}"
        bench.append(Box(name, (0, 14 + 5 * sign, 0), size=(54 - i, 10, depth - i), paint=enamel(), hidden=True, fleeting=True))
        shown[name] = [(0, False), (14, True), (31, False)]
        moves[name] = [(14, 31, (0, -5 * sign, 0), rest)]
    parts.append(Node("Case", middle, children=bench))

    for i in range(2 if grinder else 1):
        x = (i - 1) * 32 if grinder else 0
        lag = 5 * i
        name = f"Press{i}"
        part(name, (x, 32, -32 if grinder else 0), [
            Box("Foot", (0, 1.5, 0), size=(30, 3, 30), paint=frame),
            Node("Cylinder", (0, 1, 0), children=cylinder("A", cylinder_paints(), phase=0)),
        ], 48 + lag)
        shown[name + "_Foot"] = [(0, True), (31 + lag, False)]
        moves[name + "_Piston_A"] = [(2 + lag, 17 + lag, rest, (0, -4.5, 0), "in")]
        moves[name] = [(18 + lag, 47 + lag, rest, (0, -32, 0), "in")]
        if grinder:
            name = f"Coil{i}"
            part(name, (x, 32, 0), [
                Box("Foot", (0, 1.5, 0), size=(30, 3, 30), paint=frame),
                *coil_parts(),
            ], 59 + lag)
            shown[name + "_Foot"] = [(0, True), (41 + lag, False)]
            moves[name] = [(26 + lag, 58 + lag, rest, (0, -32, 0), "in")]
            for cap in ("Cap_W", "Cap_E", "Rail"):
                moves[name + "_" + cap] = [(16 + lag, 27 + lag, rest, (0, -4, 0))]
        else:
            upper = frame_model().nodes
            part("Upper", (-32, 32, 0), upper, 64)
            moves["Upper"] = [(24, 63, rest, (6, -32, 0), "in")]
            close_frame(upper, 5, 25)

    model = Model(parts)
    return model, anim.unfolding(moves, shown, WORKSHOP_FIT)


def workshop_unfold(model: Model, grinder: bool) -> dict:
    """Lift the mechanism out of the closed case, lock the tooling and test it before use."""
    end = (360 if grinder else 266) - WORKSHOP_FIT
    rest = (0, 0, 0)
    moves = {
        "Vent_E": [(9, 25, (-2, 0, 0), rest)],
        "Vent_W": [(9, 25, (2, 0, 0), rest)],
        "Lip": [(15, 24, (0, 0, -2), rest)],
        "Shelf": [(27, 42, (0, 0, -4), rest)],
        "Trim": [(27, 42, (0, 0, -4), rest)],
        "Screen": [(34, 46, (0, 0, -3), rest)],
    }
    for i, (_, side) in enumerate(CORNERS):
        moves[f"Trim_{i}"] = [(12, 22, (0, 0, -2 * side), rest)]

    def slide(names, start, stop, by):
        for box, _, _ in model._boxes():
            if box.name.startswith(names):
                moves[box.name] = [(start, stop, by, rest)]

    slide(("Panel", "Bay", "Chute", "Lights_", "Console_"), 4, 22, (0, 0, -3))
    if grinder:
        lift = [(0, 25, (0, -28.5, 0), (0, -21, 0), "line"), (25, 102, (0, -21, 0), rest)]
        moves["Bridge"] = lift
        moves["Spindle"] = lift
        # The two pistons raise the bridge in stages. The cap and its lamp come out last.
        slide("Boot_", 0, 23, (0, -6.5, 0))
        slide("Lower_", 16, 72, (0, -15, 0))
        slide(("Ridge", "Drive_"), 60, 91, (0, -5, 0))
        slide(("Cover", "Crown", "Cell"), 78, 104, (0, -8.5, 0))
        slide(("Lock", "Power"), 88, 100, (0, -2, -6))
        slide("BridgeCap_", 93, 108, (0, 0, -4))
        slide("Table_", 82, 105, (0, -2.5, 0))
        slide("Bed_", 96, 119, (0, -4.5, 0))
        slide(("Feed", "Hatch"), 152, 176, (0, -3, 0))
        slide("Rack", 174, 202, (0, -4.5, 0))
        moves["Runner"] = [(109, 129, (0, 2.5, 0), rest, "in"),
                           (224, 241, rest, (0, -1, 0), "in"), (241, 250, (0, -1, 0), rest)]
    else:
        moves["Carriage"] = [
            (0, 16, (0, -29, -6), (0, -24, -6), "line"),
            (16, 74, (0, -24, -6), (0, 0, -6)),
            (81, 135, (0, 0, -6), rest),
        ]
        slide("RailBed", 8, 26, (0, -2.5, 0))
        slide("Guide_", 20, 41, (0, -4.5, 0))
        slide("Jig_", 45, 63, (0, -2.5, 0))
        slide(("Bed", "Groove_"), 56, 74, (0, -5.5, 0))
        for i, side in enumerate((-1, 1)):
            out = (2 * side, 0, 0)
            moves[f"Clamp_{i}"] = [(69, 90, (2 * side, -6.5, 0), out), (127, 142, out, rest, "in")]
        moves["Printer"] = [(53, 98, (3, 0, 0), (-4, 0, 0)), (107, 148, (-4, 0, 0), rest)]
        moves["Tip"] = [(92, 117, (0, 4, 0), rest), (129, 140, rest, (0, -1, 0), "in"),
                        (140, 155, (0, -1, 0), rest)]

    shown = {}
    for box, _, _ in model._boxes():
        name = box.name
        if box.hidden:
            shown[name] = [(0, False)]
            if "Lit" in name:
                start = end - 44 + int(name[-1]) * 5
                shown[name] += [(start, True), (end - 22, False), (end - 12, True)]
        elif name in ("Power", "Field", "Cell", "Lens", "Nozzle"):
            shown[name] = [(0, False), (end - 49, True)]
        elif grinder and name.startswith(("Boot_", "Crosshead_")):
            shown[name] = [(0, False), (2, True)]
        elif grinder and name.startswith(("Lower_", "Ram_", "Band_")):
            # Each post is wider than the case. Reveal it inside the preceding sleeve.
            shown[name] = [(0, False), (26, True)]
    data = anim.unfolding(moves, shown, end)
    if grinder:
        # Index each of the three shoes over the bed, then seat the runner.
        index = [(0, -360)]
        for i in range(3):
            index += [(130 + i * 36 + t, -360 + i * 120 + a) for t, a in ((0, 0), (8, 20), (19, 88), (30, 120))]
        turn_joint(data, "Runner", [(t, quat("y", a)) for t, a in index])
    else:
        # The counter-rotation at the wrist keeps the tool vertical through its test stroke.
        for joint, direction in (("Arm", 1), ("Wrist", -1)):
            angles = [(0, 17), (22, 17), (54, -14), (74, -17), (107, -8), (138, 15), (154, 0)]
            turn_joint(data, joint, [(t, quat("z", a * direction)) for t, a in angles])
    return data


def workshop_animations(name: str, model: Model, grinder: bool) -> list[dict]:
    frames = 180 if grinder else 144
    moves, turns = workshop_motion(grinder, frames)
    dark = {box.name: [(0, False)] for box, _, _ in model._boxes() if box.hidden}
    save_animation(name + "_Off", model, anim.machine(dark, frames=frames))
    live = {key: [(0, True)] for key in dark}
    for i in range(3):
        live[f"Lights_Lit_{i}"] = [(0, i == 0), (frames // 3, i <= 1), (2 * frames // 3, True)]
    if not grinder:
        live["Arc"] = [(0, False), (39, True), (44, False), (53, True), (60, False), (95, True), (105, False)]
    on = anim.machine(live, frames=frames, moves=moves)
    for joint, keys in turns.items():
        turn_joint(on, joint, keys)
    save_animation(name + "_On", model, on)
    save_animation(name + "_Unfold", model, workshop_unfold(model, grinder))
    # Inspect the bed and head at both ends of their travel, as well as at rest.
    if grinder:
        return [{"Runner": quat("y", a), "Spindle": quat("z", tilt)} for a, tilt in ((35, -1.15), (77, 1.15))]
    return [{"Arm": quat("z", a), "Wrist": quat("z", -a), "Carriage": (0, 0, z), "Printer": (x, 0, 0),
             "Tip": quat("y", 30)} for a, z, x in ((20, -3, -4), (-18, -5.13, 2.25))]


def build_workshop() -> None:
    for name, make, seed in (("Grinder", grinder_model, 8600), ("Assembler", assembler_model, 8800)):
        grinder = name == "Grinder"
        _made[0] = seed
        model = make()
        poses = workshop_animations(name, model, grinder)
        block(CIRCUITRY, "Circuitry", name, "Circuitry_" + name, model, None, px.CIRCUITRY, poses=poses)
        carried_machine(name, model)
        _made[0] = seed
        block(CIRCUITRY, "Circuitry", name + "_Base", None, workshop_base(grinder), None, px.CIRCUITRY)
        _made[0] = seed
        fit, animation = workshop_fit(model, grinder)
        save_animation(name + "_Fit", fit, animation)
        block(CIRCUITRY, "Circuitry", name + "_Fit", None, fit, None, px.CIRCUITRY)
    flecks = tuple(tuple((x, y, EMERALD, tone) for x, y, _, tone in frame) for frame in SPARKS)
    save_png(bits_picture(flecks), CIRCUITRY / "Common/Particles/Textures/Infinite/Circuitry_Weld.png")
    build_concentrates()
    machine_screen.workshop_screens(CIRCUITRY / "Common/UI/Custom/Pages/Infinite")


def build_nuggets() -> None:
    """Pocket-sized metal blanks with a raised rim and a square maker's stamp."""
    folder = CIRCUITRY / "Common/Items/Infinite"
    for metal_name in ORES:
        _made[0] = 8920
        ramp = px.METALS[metal_name]
        parts = sh.slab("Blank", sh.rounded(14, 12, (3, 1)), 0, 3, metal(ramp, 1))
        parts += sh.slab("Rim", sh.rounded(12, 10, (2, 1)), 3, 5, metal(ramp, 2))
        parts += sh.slab("Seal", sh.rounded(8, 6, (1,)), 5, 6, metal(ramp, 0))
        parts.append(Box("Stamp", (0, 6.5, 0), size=(4, 1, 4), paint=metal(ramp, 3)))
        model = Model(parts)
        model.pack()
        write_report(f"Nugget_{metal_name}", model, (ramp,))
        model.save(folder / "Nugget.blockymodel", folder / f"Nugget_{metal_name}.png")
        save_png(render_icon(model, margin=.18), CIRCUITRY / f"Common/Icons/ItemsGenerated/Circuitry_Nugget_{metal_name}.png")


def build_reagents() -> None:
    """Small workshop materials shown in the player hand, trays and catalogue."""
    folder = CIRCUITRY / "Common/Items/Infinite"
    _made[0] = 8980
    clay = px.Ramp("Clay", ["#51212A", "#98483A", "#D97A4B", "#F7A651", "#FFE29B"], 2)
    parts = []
    for i, (x, y, z) in enumerate(((-5, 0, -4), (4, 0, -4), (0, 0, 4), (0, 6, -1))):
        parts += sh.slab(f"Pellet_{i}", sh.rounded(8, 8, (2, 1)), y, y + 5, metal(clay, 2), centre=(x, z))
        parts += sh.slab(f"Edge_{i}", sh.rounded(6, 6, (1,)), y + 5, y + 6, metal(clay, 3), centre=(x, z))
        parts.append(Box(f"Bore_{i}", (x, y + 6.5, z), size=(2, 1, 2), paint=metal(clay, 0)))
    model = Model(parts)
    model.pack()
    write_report("Catalyst_Bead", model, (clay,))
    model.save(folder / "Catalyst_Bead.blockymodel", folder / "Catalyst_Bead.png")
    save_png(render_icon(model, margin=.13), CIRCUITRY / "Common/Icons/ItemsGenerated/Circuitry_Catalyst_Bead.png")

    _made[0] = 8981
    rim = px.Ramp("Mount", ["#181934", "#343F64", "#526782", "#95B3B9", "#C3F1E9"], 2)
    light = px.Ramp("Focus", ["#492360", "#8647BA", "#CC69DE", "#FFB2E8", "#FFF5EF"], 2)
    pins = px.METALS["Gold"]
    parts = sh.slab("Foot", sh.rounded(16, 16, (4, 2, 1)), 0, 3, metal(rim, 1))
    parts += sh.slab("Socket", sh.rounded(12, 12, (2, 1)), 3, 5, metal(pins, 2))
    for i, (x, z) in enumerate(((0, -7), (7, 0), (0, 7), (-7, 0))):
        parts.append(Box(f"Jaw_{i}", (x, 7.5, z), size=(3, 9, 3), paint=metal(rim, 2)))
        parts.append(Box(f"Contact_{i}", (x, 13, z), size=(3, 2, 3), paint=metal(pins, 3)))
        parts.append(Box(f"Tip_{i}", (x, 15, z), size=(2, 2, 2), paint=metal(rim, 3)))
    for i, side in enumerate((2, 4, 6, 8, 6, 4, 2)):
        parts.append(Box(f"Focus_{i}", (0, 6 + i * 2, 0), size=(side, 2, side),
                         paint=metal(light, min(4, 1 + i // 2))))
    model = Model(parts)
    model.pack()
    write_report("Phase_Anchor", model, (rim, light, pins))
    model.save(folder / "Phase_Anchor.blockymodel", folder / "Phase_Anchor.png")
    save_png(render_icon(model, margin=.12), CIRCUITRY / "Common/Icons/ItemsGenerated/Circuitry_Phase_Anchor.png")

    def write_part(name, pieces, *colours):
        form = Model(pieces)
        form.pack()
        write_report(name, form, colours)
        form.save(folder / (name + ".blockymodel"), folder / (name + ".png"))
        save_png(render_icon(form, margin=.12), CIRCUITRY / f"Common/Icons/ItemsGenerated/Circuitry_{name}.png")

    _made[0] = 8982
    straw = px.Ramp("Straw", ["#5A3522", "#A56627", "#D69733", "#FFCB56", "#FFF393"], 2)
    binding = px.Ramp("Binding", ["#163331", "#26534A", "#348673", "#7CC683", "#C3E584"], 2)
    parts = []
    for n, x in enumerate((-4, 0, 4)):
        for j, z in enumerate((-4, 0, 4)):
            neck = 12 + (2 * n + j) % 3
            stem = f"Wheat_{n}_{j}"
            parts.append(Box(stem, (x, neck / 2, z), size=(3, neck, 3), paint=metal(straw, 1 + (n + j) % 2)))
            parts.append(Box(stem + "_Ear", (x, neck + 3, z), size=(4, 6, 4), paint=metal(straw, 2 + j % 2)))
            parts.append(Box(stem + "_Awn", (x, neck + 7, z), size=(2, 2, 2), paint=metal(straw, 3)))
    for i, side in enumerate((-6, 6)):
        parts.append(Box(f"Wrap_{i}", (side, 8, 0), size=(1, 4, 11), paint=metal(binding, 2)))
        parts.append(Box(f"Tie_{i}", (0, 8, side), size=(13, 4, 1), paint=metal(binding, 2)))
    parts.append(Box("Knot", (2, 8, 7.5), size=(4, 3, 2), paint=metal(binding, 3)))
    write_part("Packed_Wheat", parts, straw, binding)

    _made[0] = 8983
    resin = px.Ramp("RawResin", ["#264236", "#586935", "#99A339", "#D7D956", "#FCF7AB"], 2)
    parts = sh.slab("Pool", sh.rounded(18, 16, (4, 2, 1)), 0, 4, metal(resin, 1))
    for i, (x, z, size, height) in enumerate(((-3, 2, 8, 7), (4, -3, 6, 4), (4, 4, 6, 3), (-3, -5, 4, 3))):
        pieces = sh.slab(f"Lump_{i}", sh.rounded(size, size, (1,)), 4, 4 + height,
                         metal(resin, 2 + i % 2), centre=(x, z))
        parts += pieces
        parts.append(Box(f"Shine_{i}", (x - 1, height + 4.5, z), size=(2, 1, 2), paint=metal(resin, 4)))
    write_part("Raw_Resin", parts, resin)

    _made[0] = 8984
    stone = px.Ramp("RawSilicon", ["#222641", "#404361", "#65678D", "#929FC5", "#D1E1FF"], 2)
    parts = sh.slab("Ore", sh.rounded(16, 14, (3, 1)), 0, 5, metal(stone, 1))
    parts += sh.slab("Cleft", sh.rounded(12, 12, (3, 1)), 5, 8, metal(stone, 3), centre=(-1, 0))
    for i, (x, z, width, depth, height) in enumerate(((-3, -1, 6, 8, 7), (2, 1, 4, 6, 4), (-2, 4, 4, 2, 2))):
        parts.append(Box(f"Shard_{i}", (x, 8 + height / 2, z), size=(width, height, depth), paint=metal(stone, 2)))
        parts.append(Box(f"Plane_{i}", (x, 8.5 + height, z), size=(width - 2, 1, depth), paint=metal(stone, 4)))
    write_part("Raw_Silicon", parts, stone)

    _made[0] = 8985
    coals = px.Ramp("Embers", ["#361725", "#842337", "#DB3921", "#FF9729", "#FFF36A"], 2)
    parts = [Box("Filament", (0, 12, 0), size=(4, 24, 4), paint=metal(coals, 4))]
    for n in range(4):
        for side in (-1, 1):
            parts.append(Box(f"Track_{n}_{side}", (side * 3, 3 + n * 6, 0),
                             size=(2, 5, 6), paint=metal(coals, 1 + n % 2)))
            parts.append(Box(f"Rail_{n}_{side}", (0, 3 + n * 6, side * 3),
                             size=(4, 5, 2), paint=metal(coals, 2 + n % 2)))
    write_part("Ember_Rod", parts, coals)

    _made[0] = 8986
    parts = sh.slab("Base", sh.rounded(10, 10, (3, 1)), 0, 3, metal(coals, 0))
    parts += sh.slab("Charge", sh.rounded(14, 14, (4, 2, 1)), 3, 11, metal(coals, 2))
    parts += sh.slab("Band", sh.rounded(16, 16, (4, 2, 1)), 6, 8, metal(pins, 2))
    parts += sh.slab("Lid", sh.rounded(10, 10, (3, 1)), 11, 13, metal(coals, 1))
    for i, (x, z) in enumerate(((0, -7), (7, 0), (0, 7), (-7, 0))):
        parts.append(Box(f"Coal_{i}", (x, 7, z), size=(3, 4, 3), paint=metal(coals, 4)))
    parts.append(Box("Wick", (0, 15, 0), size=(4, 4, 4), paint=metal(coals, 3)))
    parts.append(Box("Flame", (1, 18, 0), size=(2, 2, 2), paint=metal(coals, 4)))
    write_part("Ember_Charge", parts, coals, pins)

    _made[0] = 8987
    parts = sh.slab("Handle", sh.rounded(12, 8, (2, 1)), 0, 11, metal(rim, 1))
    for j in range(3):
        parts += sh.slab(f"Grip_{j}", sh.rounded(14, 10, (3, 1)), 2 + j * 3, 3 + j * 3, metal(rim, 2))
    parts.append(Box("Lock", (0, 13, 0), size=(14, 4, 8), paint=metal(pins, 2)))
    parts.append(Box("Striker", (-4, 17, 0), size=(4, 5, 6), paint=metal(rim, 3)))
    parts.append(Box("Roller", (-4, 19, 0), size=(6, 4, 4), paint=metal(rim, 1)))
    parts.append(Box("Valve", (4, 16, 0), size=(6, 2, 6), paint=metal(coals, 1)))
    parts.append(Box("Pilot", (4, 19, 0), size=(4, 4, 4), paint=metal(coals, 3)))
    parts.append(Box("Spark", (4, 22, 0), size=(2, 2, 2), paint=metal(coals, 4)))
    write_part("Igniter", parts, coals, pins, rim)


def build_concentrates() -> None:
    """Compact faceted cakes and broken-off pieces in the ten metals' own colours."""
    folder = CIRCUITRY / "Common/Items/Infinite"
    for small in (False, True):
        kind = "Concentrate_Small" if small else "Concentrate"
        for metal_name in ORES:
            _made[0] = 8910
            ramp = px.METALS[metal_name]
            parts = []
            lumps = ((0, 0, 8, 6),) if small else ((-3, 3, 12, 9), (7, -4, 9, 7), (-2, -5, 7, 6))
            for k, (x, z, w, h) in enumerate(lumps):
                parts += sh.slab(f"Ore_{k}", sh.rounded(w, w - 2, (2, 1)), 0, h - 2, metal(ramp, 1), centre=(x, z))
                parts += sh.slab(f"Facet_{k}", sh.rounded(w - 3, w - 4, (1,)), h - 2, h, metal(ramp, 2), centre=(x + .5, z))
                parts.append(Box(f"Glint_{k}", (x, h + .5, z), size=(3, 1, 2), paint=metal(ramp, 3)))
            model = Model(parts)
            model.pack()
            write_report(f"{kind}_{metal_name}", model, (ramp,))
            model.save(folder / f"{kind}.blockymodel", folder / f"{kind}_{metal_name}.png")
            save_png(render_icon(model, margin=.22 if small else .08), CIRCUITRY / f"Common/Icons/ItemsGenerated/Circuitry_{kind}_{metal_name}.png")


# --- Circuitry: the dusts ------------------------------------------------------------------------

# The metals that have an ore to grind.
ORES = ("Adamantite", "Cobalt", "Copper", "Gold", "Iron", "Mithril", "Onyxium", "Prisma", "Silver", "Thorium")
# A heap of dust, from the floor up: how wide each layer is, how thick, and where its middle is.
HEAPS = {
    "Dust": ((18, 2, 0, 0), (14, 2, 0, 1), (10, 2, 1, 0), (6, 2, 0, 0), (3, 1, 0.5, 0.5)),
    "Dust_Small": ((10, 1, 0, 0), (8, 1, 0, 0), (6, 1, 0, 1), (4, 1, 0, 0), (2, 1, 0, 0)),
}
# How much of a dust's icon is left empty round it.
MARGINS = {"Dust": 0.08, "Dust_Small": 0.22}
# Grains that lie beside it.
STRAYS = {"Dust": ((-8, 8, 2), (9, -5, 2), (6, 9, 1)), "Dust_Small": ((5, 4, 1), (-8, 2, 2))}


@spatial
def grains(face, w, h, where, seed, ramp):
    """The outside of a heap of metal dust: bright grains here and there on top, darker down its sides."""
    a, hh, b = MODEL.local(where)
    ai, hi, bi = (np.floor(v + 1e-6).astype(int) for v in (a, hh, b))
    if face == "top":
        n = px.hash2(ai, bi, seed)
        t = np.where(n < 0.22, 1, np.where(n < 0.62, 2, np.where(n < 0.92, 3, 4)))
    else:
        n = px.hash2(wall_u(face, ai, bi), hi, seed)
        t = np.where(n < 0.3, 0, np.where(n < 0.8, 1, 2)) + (_row(hh, hh.max() + 0.5) == 0)
    return px.image(ramp, t)


def dust_model(kind: str, ramp) -> Model:
    """A heap of dust, as an item."""
    paint = grains(ramp)
    parts: list[Node] = []
    y = 0
    for k, (wide, thick, x, z) in enumerate(HEAPS[kind]):
        parts += sh.slab(f"Heap_{k}", sh.disc(wide), y, y + thick, paint, centre=(x, z), bottom=k == 0)
        y += thick
    parts += [box_at(f"Grain_{k}", (x, 0, z), (x + size, 1, z + size), paint) for k, (x, z, size) in enumerate(STRAYS[kind])]
    return Model(parts)


def build_alloy_dusts() -> None:
    """Use the same metals and bright inclusions as the cast stock."""
    from factory_parts import BANDS
    folder = CIRCUITRY / "Common/Items/Infinite"
    for name in ("Steel", "Spring_Steel", "Tool_Steel", "Carbide", "Cerametal", "Arc_Alloy", "Electrum",
                 "Mirror_Alloy", "Rose_Gold", "Silvered_Adamantite", "Starsteel"):
        base, glint = BANDS[name]
        ramp = px.Ramp(name, [*base.hex[:3], *glint.hex[-2:]], 2)
        _made[0] = DUST_SEEDS
        model = dust_model("Dust", ramp)
        model.pack()
        write_report(f"Dust_{name}", model, (ramp,))
        save_png(model.texture, folder / f"Dust_{name}.png")
        save_png(render_icon(model, margin=MARGINS["Dust"]), CIRCUITRY / f"Common/Icons/ItemsGenerated/Circuitry_Dust_{name}.png")
    _made[0] = DUST_SEEDS
    quartz = px.Ramp("Quartz", ["#395066", "#71929E", "#AAD4D6", "#DAF8F3", "#FFFEEF"], 2)
    model = dust_model("Dust", quartz)
    model.pack()
    write_report("Quartz_Dust", model, (quartz,))
    save_png(model.texture, folder / "Quartz_Dust.png")
    save_png(render_icon(model, margin=MARGINS["Dust"]), CIRCUITRY / "Common/Icons/ItemsGenerated/Circuitry_Quartz_Dust.png")


def build_dusts() -> None:
    """The dusts that ores are ground to. All of a kind have one model, painted each its own metal."""
    folder = CIRCUITRY / "Common/Items/Infinite"
    for kind in HEAPS:
        for metal_name in ORES:
            _made[0] = DUST_SEEDS
            ramp = px.METALS[metal_name]
            model = dust_model(kind, ramp)
            model.pack()
            write_report(f"{kind}_{metal_name}", model, (ramp,))
            model.save(folder / f"{kind}.blockymodel", folder / f"{kind}_{metal_name}.png")
            save_png(render_icon(model, margin=MARGINS[kind]), CIRCUITRY / f"Common/Icons/ItemsGenerated/Circuitry_{kind}_{metal_name}.png")


# --- Circuitry: the parts that machines are built from ------------------------------------------


@painter
def winding(face, w, h, seed):
    """Wire wound round a rod: lit along its top, dark between its turns."""
    xx, yy = px.grid(w, h)
    k = xx % 4
    t = np.where(k == 0, 2, 1) + (yy == 0) - (yy == h - 1)
    img = px.image(AMBER, np.clip(t, 0, 3))
    img[k == 3] = px.image(FRAME, np.where(yy == 0, 1, 0))[k == 3]
    return img


@painter
def barrel(face, w, h, seed):
    """The side of a piston's cylinder: white steel, with an amber band round it."""
    xx, yy = px.grid(w, h)
    t = 2 + px.tiles(xx, yy, seed, tw=3, th=3, p=0.4, up=0.4)
    if w >= 6:
        t[:, 0] = 4
        t[:, 1] = np.maximum(t[:, 1], 3)
        t[:, -2] = np.minimum(t[:, -2], 1)
        t[:, -1] = 0
    t[0, :], t[-1, :] = 4, 0
    img = px.image(PEARL, np.clip(t, 0, 4))
    band = (yy >= 4) & (yy < 9)
    amber = px.image(AMBER, np.select([yy == 4, yy == 7, yy == 8], [3, 1, 0], 2))
    img[band] = amber[band]
    if w >= 8:
        # A slot in the middle of it, as in an amber cap.
        px.rect(img, FRAME, 0, w // 2 - 2, 5, w // 2 + 1, 6)
        px.rect(img, AMBER, 3, w // 2 - 2, 7, w // 2 + 1, 7)
    img[yy == 3, :3] = PEARL(0)
    img[yy == 9, :3] = PEARL(4)
    return img


@painter
def piston_side(face, w, h, seed):
    """The side of a piston: white steel, with two rings let into it."""
    xx, yy = px.grid(w, h)
    t = 2 + px.tiles(xx, yy, seed, tw=3, th=2, p=0.3)
    if w >= 6:
        t[:, 0], t[:, -1] = 4, 1
    t[0, :], t[-1, :] = 4, 0
    img = px.image(PEARL, np.clip(t, 0, 4))
    for row in (2, 4):
        img[row, :, :3] = FRAME(0)
        if w >= 6:
            img[row, 0, :3] = FRAME(3)
    return img


@painter
def piston_top(face, w, h, seed):
    """The top of a piston: a white rim round a graphite plate, with an amber bolt through it."""
    xx, yy = px.grid(w, h)
    img = px.image(PEARL, np.full((h, w), 3) + px.tiles(xx, yy, seed, tw=3, th=2, p=0.3))
    if w < 8:
        return img
    img[(yy == 0) | (yy == h - 1), :3] = PEARL(4)
    plate = (xx >= 1) & (xx < w - 1) & (yy >= 2) & (yy < h - 2)
    img[plate] = px.image(FRAME, 2 + px.tiles(xx, yy, seed, tw=2, th=2, p=0.4))[plate]
    img[plate & (yy == 2), :3] = FRAME(0)
    cx, cy = w // 2, h // 2
    bolt = (np.abs(xx + 0.5 - cx) < 2) & (np.abs(yy + 0.5 - cy) < 2)
    img[bolt] = px.image(AMBER, np.where((xx == cx - 2) | (yy == cy - 2), 3, np.where((xx == cx + 1) | (yy == cy + 1), 1, 2)))[bolt]
    return img


@painter
def vent_panel(face, w, h, seed):
    """A vent in a teal frame, its slats painted on: where there's no room for real ones."""
    xx, yy = px.grid(w, h)
    if min(w, h) < 8:
        return px.image(DEEP_TEAL, np.full((h, w), 3 if face == "top" else 1))
    edge = np.minimum(np.minimum(xx, yy), np.minimum(w - 1 - xx, h - 1 - yy))
    t = 2 + px.tiles(xx, yy, seed, tw=3, th=2, p=0.35)
    t = np.where((edge == 0) & ((yy == 0) | (xx == 0)), 4, np.where(edge == 0, 1, t))
    img = px.image(DEEP_TEAL, np.clip(t, 0, 4))
    k = (yy - 2) % 3
    slats = px.image(FRAME, np.where(k == 0, 3 + np.maximum(px.tiles(xx, yy // 3, seed, tw=3, th=1, p=0.4), 0), np.where(k == 1, 1, 0)))
    img[edge >= 2] = slats[edge >= 2]
    shaded = (edge >= 2) & ((yy == 2) | (xx == 2))
    img[shaded, :3] = FRAME(0)
    return img


def frame_model() -> Model:
    """The machine frame: the part that machines are mostly made of. An open cube of white and
    graphite bars, between amber corners."""
    white, graphite = metal(PEARL, tone=2), metal(FRAME)
    plates = {"W": metal(DEEP_TEAL), "S": {"top": plain(AMBER, tone=2, light=0, dark=0), "*": metal_side(AMBER, 0, 2, 0)}}
    parts: list[Node] = []
    for i, (sx, sz) in enumerate(CORNERS):
        for j, y in enumerate((3, 29)):
            parts.append(Box(f"Cap_{i}_{j}", pos=(sx * 13, y, sz * 13), size=(6, 6, 6), paint=AMBER_CAP))
        parts.append(box_at(f"Post_{i}", (sx * 13 - 2, 6, sz * 13 - 2), (sx * 13 + 2, 26, sz * 13 + 2), graphite, SIDES))
    for j, y in enumerate((3, 29)):
        bar = white if j else graphite
        for s in (-1, 1):
            way = "WE"[s > 0], "NS"[s > 0]
            parts.append(box_at(f"Rail_{way[1]}_{j}", (-10, y - 2, s * 13 - 2), (10, y + 2, s * 13 + 2), bar, ("front", "back", "top", "bottom")))
            parts.append(box_at(f"Rail_{way[0]}_{j}", (s * 13 - 2, y - 2, -10), (s * 13 + 2, y + 2, 10), bar, ("left", "right", "top", "bottom")))
    for s in (-1, 1):
        parts.append(box_at(f"Plate_{'WE'[s > 0]}", (s * 12.5 - 0.5, 9, -11), (s * 12.5 + 0.5, 18, 11), plates["W"], ("left", "right", "top", "bottom")))
        parts.append(box_at(f"Plate_{'NS'[s > 0]}", (-11, 9, s * 12.5 - 0.5), (11, 18, s * 12.5 + 0.5), plates["S"], ("front", "back", "top", "bottom")))
    return Model(parts)


def coil_parts(name: str = "", **more) -> list[Box]:
    """A heating coil's own parts, over its foot: two white plates, and three rods between them
    wound with wire. They all go inside a machine's body (furnace_unfolds)."""
    graphite, wire, plate = metal(FRAME), winding(), pearl_wall(MODEL, 3, 26, seams=(11,), screws=(3, 17))
    ends = {"*": plate, "top": metal_top(PEARL, 2)}
    parts = [
        box_at(f"{name}Plate_W", (-11, 3, -7), (-7, 26, 7), ends, (*SIDES, "top"), **more),
        box_at(f"{name}Plate_E", (7, 3, -7), (11, 26, 7), ends, (*SIDES, "top"), **more),
        box_at(f"{name}Rail", (-11, 26, -5), (11, 28, 5), graphite, **more),
        box_at(f"{name}Cap_W", (-10, 28, -2), (-6, 31, 2), AMBER_CAP, (*SIDES, "top"), **more),
        box_at(f"{name}Cap_E", (6, 28, -2), (10, 31, 2), AMBER_CAP, (*SIDES, "top"), **more),
    ]
    for i, y in enumerate((5, 12, 19)):
        parts.append(box_at(f"{name}Rod_{i}", (-7, y, -2), (7, y + 4, 2), wire, ("front", "back", "top", "bottom"), **more))
    return parts


def part_foot(inner: int) -> list[Box]:
    """The graphite foot that a part stands on, three texels high, for what's `inner` across."""
    base, step = sh.rounded(30, 30, (2, 1)), sh.rounded(26, 26, (1,))
    return [
        *sh.slab("Base", base, 0, 2, {"top": frame_top(Outline(base, hole=hole_of(30, step))), "bottom": frame_top(Outline(base)), "*": frame_wall(MODEL, 0, 2)}),
        *sh.slab("Step", step, 2, 3, {"top": frame_top(Outline(step, hole=hole_of(26, np.ones((inner, inner), bool))), lip_tone=0), "*": frame_wall(MODEL, 2, 3)}, bottom=False),
    ]


def coil_model() -> Model:
    """The heating coil: a part that machines are built from."""
    return Model([*part_foot(22), *coil_parts()])


PISTON_AT = 23
"""How high over its cylinder's foot a piston's underside is, at the middle of its stroke."""
PISTON_REACH = 4.5
"""How far it goes either way."""


def cylinder_paints() -> dict:
    return {
        "barrel": {"*": barrel(), "top": metal_top(PEARL, 1)},
        "gland": metal(FRAME, tone=1),
        "rod": {"*": metal_side(PEARL, 2, 1, 1)},
        "head": {"*": piston_side(), "top": piston_top(), "bottom": plain(PEARL, tone=0, light=0, dark=0)},
        "foot": metal(FRAME),
    }


def cylinder(name: str, paints: dict, phase: float = 0.25) -> list[Node]:
    """A piston and the cylinder it goes up and down in, standing on the floor, with the piston
    `phase` of the way through its stroke."""
    barrel_mask, head = sh.rounded(18, 18, (3,)), sh.rounded(14, 14, (3,))
    y = PISTON_AT + PISTON_REACH * anim.stroke_start(phase)
    return [
        *sh.slab(f"Barrel_{name}", barrel_mask, 2, 16, paints["barrel"], bottom=False),
        box_at(f"Gland_{name}", (-6, 16, -6), (6, 18, 6), paints["gland"], (*SIDES, "top")),
        Node(f"Piston_{name}", pos=(0, y, 0), children=[
            box_at(f"Rod_{name}", (-3, -12, -3), (3, 0, 3), paints["rod"], SIDES),
            *sh.slab(f"Head_{name}", head, 0, 6, paints["head"]),
        ]),
    ]


def piston_model() -> Model:
    """The piston: a part that machines are built from."""
    paints = cylinder_paints()
    return Model([
        *part_foot(22),
        box_at("Seat", (-11, 1.9, -11), (11, 3.9, 11), paints["foot"], (*SIDES, "top")),
        Node("Cylinder", pos=(0, 1.9, 0), children=cylinder("A", paints)),
    ])


def chimney_parts(frame: Frame = MODEL) -> tuple[list[Box], list[Box]]:
    """A chimney standing on the floor: its foot and the wider part of its stack, and then the
    narrower part, that's inside the other until a machine unfolds."""
    foot, wide, narrow, rim = sh.rounded(24, 24, (2,)), sh.rounded(18, 18, (2,)), sh.rounded(12, 12, (1,)), sh.square_ring(16, 10, ())
    lower = [
        *sh.slab("Chimney_Foot", foot, 0, 3, {"top": metal_top(PEARL, 2), "bottom": plain(FRAME, tone=0, light=0, dark=0), "*": metal_side(PEARL, 2, 2, 2)}),
        *sh.slab("Chimney", wide, 3, 20, {"top": metal_top(FRAME, 2), "*": frame_wall(frame, 3, 20)}, bottom=False),
        *sh.slab("Chimney_Band", sh.rounded(20, 20, (2,)), 10, 13, {"top": plain(AMBER, tone=2, light=0, dark=0), "bottom": plain(AMBER, tone=0, light=0, dark=0), "*": plain(AMBER, tone=1)}),
    ]
    upper = [
        *sh.slab("Stack", narrow, 14, 29, {"top": plain(FRAME, tone=0, light=0, dark=0), "*": frame_wall(frame, 14, 29)}, bottom=False),
        *sh.slab("Chimney_Rim", rim, 28, 32, {"top": metal_top(PEARL, 2), "bottom": plain(FRAME, tone=1, light=0, dark=0), "*": metal_side(PEARL, 2, 2, 2)}),
    ]
    return lower, upper


def chimney_model() -> Model:
    """The chimney: a part that machines are built from."""
    lower, upper = chimney_parts()
    return Model([*lower, *upper])


def built_part_model() -> Model:
    """What's seen of a part once it's built into a machine: nothing. A block has to have some
    model, so this is a speck, inside the machine that hides it."""
    return Model([Box("Speck", pos=(0, 16, 0), size=(1, 1, 1), stretch=(0.02, 0.02, 0.02), paint=plain(FRAME, tone=0))])


# --- Circuitry: the large generator --------------------------------------------------------------

# It's three blocks wide, three deep and two high. The block it's built on is the one in the middle
# of its front, which is the model's own place: the rest is behind that, and to both sides.
LARGE = Frame((0, 0, -32))
ROWS = (0, -32, -64)
BANKS = {"W": -1, "E": 1}
LARGE_LOOP = 96
DRUM_LONG = Frame((0, 50.5, -16), sh.FACING["+Z"])


def plan(*areas) -> np.ndarray:
    """A plan of the large generator, with all that's in any of the areas: (x0, x1, z0, z1)."""
    m = np.zeros((96, 96), dtype=bool)
    for x0, x1, z0, z1 in areas:
        m[x0 + 48 : x1 + 48, z0 + 80 : z1 + 80] = True
    return m


def piston_phase(bank: str, row: int) -> float:
    """How far through its stroke each piston starts: one after another, right round."""
    return (row / 3 + (0.5 if bank == "E" else 0)) % 1


def console(front: float = 12) -> list[Node]:
    """The front of the large generator: a firebox whose grate glows as it burns, under a panel."""
    graphite, teal, dark = metal(FRAME), metal(DEEP_TEAL), metal(FRAME, tone=1)
    parts = [
        *surround("Firebox", (-12, 12, 3, 18), (-9, 9, 6, 15), (12, 16), graphite),
        box_at("Firebox_Back", (-9, 6, 12), (9, 15, 13.1), dark_back(), ("front",)),
        box_at("Firebox_Hood", (-10, 18, 12), (10, 19, 14), graphite, ("front", "top", "left", "right")),
        *[box_at(f"Grate_{i}", (-9, y, 14), (9, y + 1, 15), slat(), ("front", "back", "top", "bottom")) for i, y in enumerate((8, 11))],
    ]
    for v, look in enumerate(FIRE):
        for i, y in enumerate((6, 9, 12)):
            paint = glow_bar(middle=(0.38, 0.6)[v], hot=4 - (i == 2))
            parts.append(box_at(f"Fire_{look}_{i}", (-9, y - 0.05 * v, 13 + 0.1 * v), (9, y + 2 + 0.05 * v, 14 + 0.1 * v), paint, ("front", "top", "bottom"), shading="fullbright", hidden=True))
    parts += [
        box_at("Panel", (-12, 20, 12), (12, 26, 13.2), teal, ("front", "left", "right", "top", "bottom")),
        box_at("Screen_Frame", (4, 20.5, 12.6), (11, 25.5, 13.6), dark, ("front", "left", "right", "top", "bottom")),
        box_at("Screen", (5, 21.5, 13.1), (10, 24.5, 14), small_screen(), ("front", "left", "right", "top", "bottom"), shading="fullbright"),
        *machine_lamps("Lamp", ((-10.5, 22), (-6.5, 22), (-2.5, 22)), 13.2),
    ]
    return parts


def large_generator_model() -> Model:
    """The large generator: a white engine, three blocks each way, with a bank of three pistons
    either side of a spine that a banded drum turns on, and a chimney at the back. On its front, a
    firebox; on its sides, fans."""
    graphite, teal, dark, white = metal(FRAME), metal(DEEP_TEAL), metal(FRAME, tone=1), metal(PEARL, tone=2)
    under = plain(FRAME, tone=0, light=0, dark=0)
    # What stands on the deck, for the shadow round it.
    stands = plan(
        *[(32 * s - 11, 32 * s + 11, z - 11, z + 11) for s in BANKS.values() for z in ROWS],
        (-14, 14, -46, 13), (-12, 12, -76, -52),
    )
    ledge = plan((-46, 46, -78, 14), (-16, 16, -79, 16))
    deck_top = frame_top(Outline(ledge, LARGE, hole=stands), lip_tone=0)
    foot = {"top": metal_top(FRAME, 2), "bottom": under, "*": frame_wall(MODEL, 0, 3)}
    deck = {"top": deck_top, "bottom": under, "*": frame_wall(MODEL, 27, 30, top_tone=3)}

    def module(tag: str, faces, xs, zs, lift: float, wall) -> list[Box]:
        """A block of its body: a foot, a wall and a deck, each with how far it goes along x and z.
        They slide out of each other as it unfolds, so each kind is `lift` smaller all round."""
        (fx, wx, dx), (fz, wz, dz) = xs, zs
        return [
            box_at(f"Foot_{tag}", (fx[0], lift, fz[0]), (fx[1], 3 - lift, fz[1]), foot, (*faces, "top", "bottom")),
            box_at(f"Wall_{tag}", (wx[0], 3 - lift, wz[0]), (wx[1], 27 + lift, wz[1]), {"*": wall}, faces),
            box_at(f"Deck_{tag}", (dx[0], 27 + lift, dz[0]), (dx[1], 30 - lift, dz[1]), deck, (*faces, "top", "bottom")),
        ]

    def panel(x: float, z: float, half: int):
        return panel_wall(3, 27, half, seams=(11,), frame=Frame((x, 0, z)))

    along = (((-16, 15), (-16, 11), (-16, 14)), ((-48, -16),) * 3, ((-79, -48), (-76, -48), (-78, -48)))
    along_middle = (((-16, 16), (-16, 12), (-16, 16)), ((-48, -16),) * 3, ((-80, -48), (-77, -48), (-79, -48)))
    parts: list[Node] = [
        # The block at its front, that it all unfolds from.
        *module("C0", ("front", "left", "right"), ((-16, 16),) * 3, along_middle[0], 0, panel(0, -2, 14)),
        *[box_at(f"Cheek_{w}", (s * 14.5 - 1.5, 3, 12), (s * 14.5 + 1.5, 27, 14), {"*": pearl_wall(MODEL, 3, 27, seams=(12,), screws=(3, 18))}, ("front", "left", "right")) for w, s in BANKS.items()],
        *console(),
    ]
    middle = [
        module("C1", ("left", "right"), ((-15.9, 15.9),) * 3, along_middle[1], 0.04, panel(0, -32, 16)),
        module("C2", ("left", "right", "back"), ((-15.8, 15.8),) * 3, along_middle[2], 0.08, panel(0, -62, 15)),
    ]
    hatch = surround("Hatch", (-8, 8, 5, 22), (-6, 6, 7, 20), (77, 78), graphite)
    hatch.append(box_at("Hatch_Door", (-6, 7, 76.6), (6, 20, 77.6), teal, ("front",)))
    middle[1].append(Node("Hatch", rot=quat("y", 180), children=hatch))
    parts += [Node("Middle_1", children=middle[0]), Node("Middle_2", children=middle[1])]

    # The two sides.
    low, high = 2.88, 27.12
    vent, strip = vent_panel(), pearl_wall(MODEL, 3, 27, seams=(12,), screws=(3, 18))
    blade, hub, bars = metal(DEEP_TEAL, tone=3), AMBER_CAP, slat()
    for w, s in BANKS.items():
        out = "left" if s < 0 else "right"

        def reach(a, b):
            """From a to b out from the middle, on this side."""
            return tuple(sorted((s * a, s * b)))

        def side(name, x, y, z, paint, faces):
            (x0, x1), (y0, y1), (z0, z1) = reach(*x), y, z
            return box_at(name, (x0, y0, z0), (x1, y1, z1), paint, faces)

        xs = (reach(15, 47), reach(15, 44), reach(15, 46))
        rows = [
            module(f"{w}0", ("front", out), xs, along[0], 0.12, panel(s * 30, -2, 14)),
            module(f"{w}1", (out,), xs, along[1], 0.12, panel(s * 30, -32, 16)),
            module(f"{w}2", ("back", out), xs, along[2], 0.12, panel(s * 30, -62, 14)),
        ]
        rows[0] += corner(f"Corner_{w}0", s * 42.5, 9.5, (s, 1), low, high, seams=(12,), screws=(3, 18))
        rows[0].append(Node(f"Front_{w}", pos=(s * 28, 0, 0), children=[louvre(f"Vent_{w}", 0, 10.95, 9, 5, 25)]))
        rows[0].append(side(f"Vent_{w}0", (44, 45), (6, 24), (-12, 5), vent, (out, "front", "back", "top", "bottom")))
        rows[1] += [side(f"Strip_{w}{i}", (43, 45), (low, high), (z, z + 4), {"*": strip}, (out, "front", "back")) for i, z in enumerate((-18, -50))]
        fan = surround(f"Fan_Frame_{w}", (-11, 11, 4, 26), (-8, 8, 7, 23), (44, 46), graphite)
        fan += [
            box_at(f"Fan_Back_{w}", (-8, 7, 43.1), (8, 23, 44.1), dark_back(), ("front",)),
            Node(f"Fan_{w}", pos=(0, 15, 44.7), children=[
                Box(f"Blade_{w}0", size=(14, 4, 1), paint=blade),
                Box(f"Blade_{w}1", pos=(0, 0, 0.1), size=(4, 14, 1), paint=blade),
                Box(f"Hub_{w}", pos=(0, 0, 0.5), size=(5, 5, 1.8), paint=hub),
            ]),
            *[box_at(f"Fan_Bar_{w}{i}", (-8, y, 45.4), (8, y + 1, 46.4), bars) for i, y in enumerate((11, 18))],
        ]
        rows[1].append(Node(f"Fan_Wall_{w}", pos=(0, 0, -32), rot=quat("y", 90 * s), children=fan))
        rows[2] += corner(f"Corner_{w}2", s * 42.5, -74.5, (s, -1), low, high, seams=(12,), screws=(3, 18))
        rows[2].append(side(f"Vent_{w}2", (44, 45), (6, 24), (-69, -52), vent, (out, "front", "back", "top", "bottom")))
        rows[2].append(side(f"Vent_{w}3", (20, 37), (6, 24), (-77, -76), vent, ("back", "left", "right", "top", "bottom")))
        parts += [Node(f"Side_{w}{row}", children=boxes) for row, boxes in enumerate(rows)]

    # The pistons, each with a pipe to the spine, or to the chimney.
    paints = cylinder_paints()
    for w, s in BANKS.items():
        for row, z in enumerate(ROWS):
            name = f"{w}{row}"
            ends = (8, 24 if row == 2 else 21)
            x0, x1 = sorted((-s * ends[0], -s * ends[1]))
            f0, f1 = sorted((-s * 14, -s * 17))
            boxes = [
                box_at(f"Seat_{name}", (-11, 0, -11), (11, 2, 11), paints["foot"], (*SIDES, "top")),
                *cylinder(name, paints, piston_phase(w, row)),
                box_at(f"Pipe_{name}", (x0, 4, -2), (x1, 9, 3), dark, ("front", "back", "top", "bottom")),
                box_at(f"Pipe_Ring_{name}", (f0, 3, -3), (f1, 10, 4), AMBER_CAP),
            ]
            parts.append(Node(f"Cylinder_{name}", pos=(32 * s, 29.88, z), children=boxes))

    # The spine: a white housing, with a drum on it that turns.
    drum = sh.rounded(8, 8, (1,))
    bands = tuple((y, y + 4) for y in (-21, -13, -5, 3, 11, 18))
    spine = [
        box_at("Spine_Foot", (-14, 29.9, -46), (14, 32, 13), graphite, (*SIDES, "top")),
        box_at("Spine_Body", (-11, 32, -44), (11, 43, 11), {"*": panel_wall(32, 43, 11, screws=False), "left": panel_wall(32, 43, 28, frame=Frame((0, 0, -16))), "right": panel_wall(32, 43, 27, frame=Frame((0, 0, -16)))}, SIDES),
        box_at("Spine_Deck", (-13, 43, -46), (13, 45, 13), graphite),
        box_at("Spine_Panel", (-8, 34, 10.5), (8, 41, 12.5), teal, ("front", "left", "right", "top", "bottom")),
        *machine_lamps("Spine_Lamp", ((-6, 36.5), (-1, 36.5), (4, 36.5)), 12.5),
        sh.standing("Drum", tuple(DRUM_LONG.centre), "+Z", sh.slab("Drum", drum, -23, 23, {"*": banded(DRUM_LONG, bands)}, top=False, bottom=False), spin="Drum"),
        box_at("Bracket_S", (-6, 45, 6), (6, 56, 10), graphite),
        box_at("Bracket_N", (-6, 45, -43), (6, 56, -39), graphite),
        box_at("Bracket_Cap", (-4, 46.5, 9.5), (4, 54.5, 11.5), AMBER_CAP, ("front", "left", "right", "top", "bottom")),
        box_at("Flue", (-5, 33, -57), (5, 41, -44), dark, ("left", "right", "top", "bottom")),
    ]
    parts.append(Node("Spine", children=spine))

    # The chimney.
    lower, upper = chimney_parts(LARGE)
    upper.append(box_at("Ember", (-5, 28.3, -5), (5, 29.3, 5), glow_bar(), ("top",), shading="fullbright", hidden=True))
    upper.append(Node("Smoke", pos=(0, 31, 0)))
    parts.append(Node("Chimney", pos=(0, 29.92, -64), children=[*lower, Node("Stack", children=upper)]))
    return Model(parts)


def large_generator_base_model() -> Model:
    """The large generator until it's built: the block at the middle of its front, with a socket on
    each other side for the parts that go there."""
    graphite, dark = metal(FRAME), metal(FRAME, tone=1)
    lid = sh.square_ring(32, 12, (1,))
    parts = [
        *sh.slab("Foot", sh.rounded(32, 32, (1,)), 0, 3, {"top": metal_top(FRAME, 2), "bottom": plain(FRAME, tone=0, light=0, dark=0), "*": frame_wall(MODEL, 0, 3)}),
        box_at("Body", (-13, 3, -13), (13, 27, 12), {"*": panel_wall(3, 27, 11, seams=(11,))}, SIDES),
        *[box_at(f"Cheek_{w}", (s * 14.5 - 1.5, 3, 11), (s * 14.5 + 1.5, 27, 14), {"*": pearl_wall(MODEL, 3, 27, seams=(12,), screws=(3, 18))}, SIDES) for w, s in BANKS.items()],
        *[box_at(f"Post_{w}", (s * 12.5 - 2.5, 3, -15), (s * 12.5 + 2.5, 27, -10), {"*": pearl_wall(MODEL, 3, 27, seams=(12,), screws=(3, 18))}, SIDES) for w, s in BANKS.items()],
        *console(),
        *sh.slab("Deck", lid, 27, 30, {"top": frame_top(Outline(lid, hole=hole_of(32, np.ones((12, 12), bool))), lip_tone=0), "bottom": plain(FRAME, tone=0, light=0, dark=0), "*": frame_wall(MODEL, 27, 30, top_tone=3)}),
        *sh.slab("Socket", sh.square_ring(16, 12), 30, 31, {"top": metal_top(PEARL, 1), "*": metal_side(PEARL, 2, 1, 1)}, bottom=False),
        box_at("Well", (-6, 26, -6), (6, 28, 6), dark, ("top",)),
        box_at("Well_Gem", (-2, 28, -2), (2, 29, 2), metal(DEEP_TEAL), ("front", "back", "left", "right", "top")),
    ]
    for tag, degrees in SIDE_TAGS[1:]:
        wall = 13
        plug = surround(f"Plug_{tag}", (-8, 8, 7, 23), (-5, 5, 10, 20), (wall, wall + 2), graphite)
        plug.append(box_at(f"Plug_{tag}_Back", (-5, 10, wall - 0.9), (5, 20, wall + 0.1), dark_back(), ("front",)))
        plug.append(box_at(f"Plug_{tag}_Pin", (-2, 13, wall), (2, 17, wall + 1), metal(AMBER, tone=1), ("front", "left", "right", "top", "bottom")))
        parts.append(Node(f"Plug_{tag}", rot=quat("y", degrees), children=plug))
    return Model(parts)


LARGE_UNFOLDS = 180
"""How many frames the large generator takes to unfold: its UnfoldTime."""


def large_strokes() -> dict:
    """How its pistons go, as it runs."""
    return {f"Piston_{w}{row}": ((0, PISTON_REACH, 0), 2, piston_phase(w, row)) for w in BANKS for row in range(3)}


def large_unfolds(model: Model) -> dict:
    """How the large generator unfolds: its body slides out backwards, then to both sides; the
    cylinders and the spine rise out of that, then the pistons and the chimney, and its lamps flash."""
    moves: dict[str, list] = {}
    shown: dict[str, list] = {}

    def seen_from(node: Node, time: int) -> None:
        """Not seen until then: what's folded up in the body."""
        for child in node.children:
            seen_from(child, time)
        if isinstance(node, Box):
            shown[node.name] = [(0, False)] if node.hidden else [(0, False), (time, True)]

    here = (0, 0, 0)
    for row, (back, end) in enumerate(((0, 0), (29, 36), (58, 50))):
        if row:
            moves[f"Middle_{row}"] = [(8, end, (0, 0, back), here)]
        for w, s in BANKS.items():
            before = [(8, end, (-32 * s, 0, back), (-32 * s, 0, 0))] if row else []
            moves[f"Side_{w}{row}"] = [*before, (48, 78, (-32 * s, 0, 0), here)]
    moves["Spine"] = [(74, 104, (0, -25, 0), here)]
    seen_from(model.find("Spine"), 74)
    for w in BANKS:
        for row in range(3):
            start = 76 + 7 * row
            moves[f"Cylinder_{w}{row}"] = [(start, start + 22, (0, -21, 0), here)]
            seen_from(model.find(f"Cylinder_{w}{row}"), start)
            pop = 104 + 7 * row + (3 if w == "E" else 0)
            moves[f"Piston_{w}{row}"] = [(pop, pop + 12, (0, -17, 0), (0, 1.5, 0)), (pop + 12, pop + 18, (0, 1.5, 0), here)]
    moves["Chimney"] = [(96, 124, (0, -21, 0), here)]
    moves["Stack"] = [(122, 148, (0, -15, 0), here)]
    seen_from(model.find("Chimney"), 96)
    for box, _, _ in model._boxes():
        if "Lamp_Lit" in box.name:
            shown[box.name] = [(0, False), (152, True), (160, False), (166, True)]
        elif box.hidden:
            shown[box.name] = [(0, False)]
    return anim.unfolding(moves, shown, LARGE_UNFOLDS)


# --- Circuitry: the cable ----------------------------------------------------------------------

# A cable's sides, by the letters its states are named with (EnergyCable, in the order of the game's
# own directions): the axis each lies along (x, y, z) and which way.
CABLE_SIDES = {"D": (1, -1), "U": (1, 1), "N": (2, -1), "S": (2, 1), "W": (0, -1), "E": (0, 1)}
CABLE_RUNS = {"DU": 1, "NS": 2, "WE": 0}
"""Two sides a cable runs straight between, and the axis it runs along."""

AXIS_FACES = (("left", "right"), ("bottom", "top"), ("back", "front"))
FACE_AXIS = {face: axis for axis, faces in enumerate(AXIS_FACES) for face in faces}

# How far each part of a cable reaches to either side of its middle: the conduit's core; the
# conduit; and the thickest parts, the box where it turns or branches and the couplings.
CABLE_CORE, CABLE_THIN, CABLE_BOX = 1.5, 2.5, 3.5
# How far out along it each part ends: the conduit, and the coupling at each side it's joined on. A
# plug and its pin reach on into the block it's joined to: to a machine whose casing is set back
# from its side of the block, or inside the next cable's coupling, where they can't be seen. (The
# plug stops a little short of that coupling's end, or the two would flicker.)
CABLE_CONDUIT, CABLE_COUPLING, CABLE_PLUG, CABLE_PIN = 13, 16, 18.8, 22
# Where the arms start: inside the box, and a whole number of texels from where they end.
CABLE_ARM = 3
# Where, along one of its ends, is the sign that tells which way energy goes there; and the longer
# one that tells it goes both ways.
CABLE_SIGN = (6, 13)
CABLE_LONG_SIGN = (4, 13)
# How far from a cable's middle a player can point at it: a little past what there is to see.
CABLE_REACH = 4


def cable_box(name: str, axis: int, sign: int, along, across, paint, ends="", shading="standard") -> Box:
    """A box lying along an axis, from along[0] to along[1] out from the middle of the block; across
    it, over the two spans of `across` (the other axes, in order). `ends` says which of its ends are
    seen: the inner ("i"), the outer ("o")."""
    spans = {axis: sorted(sign * r for r in along)}
    others = [a for a in range(3) if a != axis]
    spans.update(zip(others, across))
    faces = [face for a in others for face in AXIS_FACES[a]]
    inner, outer = AXIS_FACES[axis] if sign > 0 else AXIS_FACES[axis][::-1]
    faces += [inner] * ("i" in ends) + [outer] * ("o" in ends)
    pos = tuple(sum(spans[a]) / 2 + (16 if a == 1 else 0) for a in range(3))
    size = tuple(spans[a][1] - spans[a][0] for a in range(3))
    return Box(name, pos=pos, size=size, paint=paint, faces=tuple(faces), shading=shading)


def cable_place(face: str, where, axis: int):
    """Where the texels of a long face of a cable lie: how far out along it, from the middle of the
    block; across it, positive where the light falls; and how far out from its middle the face is.
    Those across a part an odd number of texels wide are counted from its middle one."""
    p = where - np.array([0.0, 16.0, 0.0])
    other = 3 - axis - FACE_AXIS[face]
    c = p[..., other]
    if other != 1 and face not in ("top", "bottom"):
        c = -wall_u(face, p[..., 0], p[..., 2])
    return np.abs(p[..., axis]), np.floor(c + 1e-6).astype(int), np.abs(p[..., FACE_AXIS[face]])


def square_place(face: str, where):
    """Where the texels of a face square to the block lie from its middle, as you look at it: to the
    right, and up; and the larger of the two, whichever way."""
    p = where - np.array([0.0, 16.0, 0.0])
    if face in ("top", "bottom"):
        u, v = p[..., 0], p[..., 2] * (-1 if face == "top" else 1)
    else:
        u, v = wall_u(face, p[..., 0], p[..., 2]), p[..., 1]
    return u, v, np.maximum(np.abs(u), np.abs(v))


def edge_tones(face: str, u, v, at: float, top: int, left: int, right: int, bottom: int):
    """The tone of a square rim whose inner side is `at` from the middle: light from the upper left
    on a wall; `top` all round, and `bottom` all round, on a face that points up or down."""
    if face == "top":
        return np.full(u.shape, top)
    if face == "bottom":
        return np.full(u.shape, bottom)
    return np.where(v > at, top, np.where(v < -at, bottom, np.where(u < -at, left, right)))


@spatial
def conduit_wall(face, w, h, where, seed, axis, start):
    """A cable's graphite sheath, from `start` out: four thin rails, with the core showing between
    them. Lit along its upper edges, dark along its lower ones and where it meets another part."""
    r, c, n = cable_place(face, where, axis)
    if n.max() < CABLE_THIN - 0.5:  # A rail's side, over the core.
        t = np.full(r.shape, 3 if face == "top" else 0)
    else:
        t = np.full(r.shape, {"top": 3, "bottom": 1}[face]) if face in ("top", "bottom") else np.where(c > 0, 4, 1)
        t = t + px.tiles(np.floor(r), c, seed, tw=4, th=1, p=0.45, up=0.0)
    return px.image(FRAME, np.where((r > CABLE_CONDUIT - 1) | (r < start + 1), 0, t))


@spatial
def conduit_core(face, w, h, where, seed, axis, live):
    """What shows between the sheath's rails: emerald light running through it, with paler pulses,
    in the shade of the rails along its sides; or dark glass when there's none."""
    r, c, _ = cable_place(face, where, axis)
    pulse = np.floor(r).astype(int) % 6 < 2
    if not live:
        return px.image(DEEP_TEAL, np.where((c == 0) & pulse, 1, 0))
    if face == "top":
        t = np.where(c == 0, np.where(pulse, 4, 3), 1)
    elif face == "bottom":
        t = np.where(c == 0, np.where(pulse, 3, 2), 0)
    else:
        t = np.select([c > 0, c == 0], [0, np.where(pulse, 4, 3)], np.where(pulse, 2, 1))
    return px.image(EMERALD, t)


@spatial
def coupling_wall(face, w, h, where, seed, axis):
    """The white coupling where a cable is joined: lit along its upper edge, a dark seam where the
    next one meets it, a screw in the middle of each side."""
    r, c, n = cable_place(face, where, axis)
    e = np.floor(CABLE_COUPLING - r + 1e-6).astype(int)
    notch = n.max() < CABLE_BOX - 0.5  # Along its corners.
    if notch:
        t = np.where(c >= 0, 3, 0) if face not in ("top", "bottom") else np.full(r.shape, 3 if face == "top" else 0)
    elif face == "top":
        t = np.where(np.abs(c) == 2, 4, 3)
    elif face == "bottom":
        t = np.where(np.abs(c) == 2, 0, 1)
    else:
        t = np.select([c == 2, c == -1, c == -2], [4, 1, 0], 3)
    img = px.image(PEARL, np.where(e == 0, np.maximum(t - 2, 0), t))
    if not notch:
        img[(e == 1) & (c == 0), :3] = FRAME(1)
    return img


@spatial
def coupling_end(face, w, h, where, seed, live):
    """A coupling's end: white, round a dark mouth with the core's contact in it."""
    u, v, m = square_place(face, where)
    img = px.image(PEARL, edge_tones(face, u, v, 2.5, 3, 3, 1, 0))
    img[m < 2.5, :3] = FRAME(0)
    img[m < 1.5, :3] = EMERALD(2) if live else DEEP_TEAL(0)
    img[m < 0.5, :3] = EMERALD(4) if live else DEEP_TEAL(1)
    return img


@spatial
def plug_wall(face, w, h, where, seed, axis):
    """The graphite plug that reaches from a coupling into a machine, ribbed."""
    r, c, _ = cable_place(face, where, axis)
    rib = np.floor(3 * (r - CABLE_COUPLING) / (CABLE_PLUG - CABLE_COUPLING)).astype(int)
    if face == "top":
        t = np.select([rib == 0, rib == 1], [2, 1], 4)
    elif face == "bottom":
        t = np.select([rib == 0, rib == 1], [1, 0], 1)
    else:
        t = np.select([rib == 0, rib == 1], [1, 0], 2)
        t = np.where(c == 1, t + 2, np.where(c == -2, 0, t))
    return px.image(FRAME, t)


@spatial
def plug_end(face, w, h, where, seed):
    """A plug's end, round its pin."""
    u, v, m = square_place(face, where)
    t = np.where(m > 1, edge_tones(face, u, v, 1, 3, 3, 1, 0), 1)
    return px.image(FRAME, t)


@spatial
def pin_wall(face, w, h, where, seed, axis, live):
    """The pin on a plug's end, lit like the core it carries on from."""
    _, c, _ = cable_place(face, where, axis)
    t = np.where(c == 0, 4, 2) if live else np.where(c == 0, 1, 0)
    return px.image(EMERALD if live else DEEP_TEAL, t)


@spatial
def pin_end(face, w, h, where, seed, live):
    """The tip of a pin."""
    u, v, _ = square_place(face, where)
    glint = (u < 0) & (v > 0)
    t = np.where(glint, 4, 2) if live else np.where(glint, 1, 0)
    return px.image(EMERALD if live else DEEP_TEAL, t)


@spatial
def junction_wall(face, w, h, where, seed):
    """The box where a cable turns, branches or ends: a white panel on each side of a graphite
    frame, round a lamp or a conduit."""
    n = np.abs((where - np.array([0.0, 16.0, 0.0]))[..., FACE_AXIS[face]])
    u, v, m = square_place(face, where)
    if n.max() < CABLE_BOX - 0.5:  # The notch along its edges.
        return px.image(FRAME, edge_tones(face, u, v, 2.9, 4, 3, 1, 0))
    img = px.image(PEARL, edge_tones(face, u, v, 1.5, 4, 3, 2, 1))
    img[m < 1.5, :3] = FRAME(0)
    return img


@painter
def lamp_lens(face, w, h, seed, live):
    """The lamp on a junction's side: emerald glass, hot in its middle; dark glass when unlit."""
    if live:
        return px.image(EMERALD, np.array([[2, 3, 1], [3, 4, 2], [1, 2, 0]]))
    return px.image(DEEP_TEAL, np.array([[1, 2, 0], [2, 1, 0], [0, 0, 1]]))


# An arrow pointing right, as the sign on a cable's end has it on each side; and a shorter one, for
# a sign with two.
SIGN_ARROW = (
    "#....",
    "###..",
    "#####",
    "###..",
    "#....",
)
SIGN_SHORT_ARROW = (
    "#..",
    "##.",
    "###",
    "##.",
    "#..",
)
# Each kind of sign: where it is, and the arrows on it, from the cable's middle out. Each has its
# colour, as a battery's screen has it; and whether it points out from the cable, into the machine,
# or back.
SIGNS = {
    "Import": (CABLE_SIGN, ((SIGN_ARROW, TEAL, True),)),
    "Export": (CABLE_SIGN, ((SIGN_ARROW, AMBER, False),)),
    "Both": (CABLE_LONG_SIGN, ((SIGN_SHORT_ARROW, AMBER, False), (SIGN_SHORT_ARROW, TEAL, True))),
}


@spatial
def sign_wall(face, w, h, where, seed, axis, along, arrows):
    """A sign's side: arrows that light up, each in a window of graphite."""
    r, c, _ = cable_place(face, where, axis)
    x = np.floor(r - along[0] + 1e-6).astype(int)
    if face in ("top", "bottom"):
        t = np.full(r.shape, 3 if face == "top" else 0)
    else:
        t = np.select([c == 3, c == -3], [3, 0], 2)
    img = px.image(FRAME, t)
    start = 1
    for rows, ramp, out in arrows:
        arrow = np.array([[mark == "#" for mark in row] for row in rows])
        if not out:
            arrow = arrow[:, ::-1]
        window = (x >= start) & (x < start + arrow.shape[1]) & (np.abs(c) < 3)
        img[window, :3] = ramp(0)
        lit = np.zeros(r.shape, dtype=bool)
        lit[window] = arrow[2 - c[window], x[window] - start]
        img[lit, :3] = ramp(3)
        start += arrow.shape[1] + 1
    return img


@spatial
def sign_end(face, w, h, where, seed):
    """A sign's end, round the cable."""
    u, v, _ = square_place(face, where)
    return px.image(FRAME, edge_tones(face, u, v, 2.5, 3, 2, 1, 0))


def conduit(name: str, axis: int, sign: int, r0: float, r1: float, live: bool) -> list[Box]:
    """A length of cable: a graphite sheath of four rails round a core that lights."""
    wall, core = conduit_wall(axis, r0), conduit_core(axis, live)
    k, n = CABLE_CORE, CABLE_THIN
    spans = ((-n, -k), (k, n))
    rails = [cable_box(f"Rail_{name}_{i}", axis, sign, (r0, r1), (spans[i // 2], spans[i % 2]), wall) for i in range(4)]
    return [*rails, cable_box(f"Core_{name}", axis, sign, (r0, r1), ((-k, k), (-k, k)), core, shading="fullbright")]


def coupling(letter: str, live: bool) -> list[Box]:
    """The white coupling on a side that's joined, its corners stepped."""
    axis, sign = CABLE_SIDES[letter]
    paint = {"*": coupling_wall(axis), **dict.fromkeys(AXIS_FACES[axis], coupling_end(live))}
    along = (CABLE_CONDUIT, CABLE_COUPLING)
    k, n = CABLE_THIN, CABLE_BOX
    spans = (((-k, k), (-n, n)), ((-n, -k), (-k, k)), ((k, n), (-k, k)))
    return [cable_box(f"Coupling_{letter}_{i}", axis, sign, along, s, paint, ends="io") for i, s in enumerate(spans)]


def plug(letter: str, live: bool) -> list[Box]:
    """What reaches from a coupling into the block it's joined to: a plug, and the pin on its end."""
    axis, sign = CABLE_SIDES[letter]
    body = {"*": plug_wall(axis), **dict.fromkeys(AXIS_FACES[axis], plug_end())}
    pin = {"*": pin_wall(axis, live), **dict.fromkeys(AXIS_FACES[axis], pin_end(live))}
    return [
        cable_box(f"Plug_{letter}", axis, sign, (CABLE_COUPLING, CABLE_PLUG), ((-2, 2), (-2, 2)), body, ends="o"),
        cable_box(f"Pin_{letter}", axis, sign, (CABLE_PLUG, CABLE_PIN), ((-1, 1), (-1, 1)), pin, ends="o", shading="fullbright"),
    ]


def junction_lamp(letter: str, paint) -> Box:
    """The lamp on a junction's side, a hair proud of it."""
    axis, sign = CABLE_SIDES[letter]
    box = cable_box(f"Lamp_{letter}", axis, sign, (CABLE_BOX - 1 + PROUD, CABLE_BOX + PROUD), ((-1.5, 1.5), (-1.5, 1.5)), paint, ends="o", shading="fullbright")
    box.faces = box.faces[-1:]
    return box


def cable_sign(letter: str, kind: str) -> Box:
    """A sign on one of a cable's ends: that energy goes into the block there, comes out of it, or
    both. It can't be seen until the cable's animation shows it: all kinds are in the same place."""
    axis, sign = CABLE_SIDES[letter]
    along, arrows = SIGNS[kind]
    paint = {"*": sign_wall(axis, along, arrows), **dict.fromkeys(AXIS_FACES[axis], sign_end())}
    k = CABLE_BOX
    box = cable_box(f"{kind}_{letter}", axis, sign, along, ((-k, k), (-k, k)), paint, ends="io", shading="fullbright")
    box.hidden = True
    return box


class Cable:
    """Every part a cable can have, painted into one texture, and the models made of them."""

    def __init__(self, live: bool):
        # The arms' sides would lie in one plane with the notch along the box's edges: it's a hair proud.
        k = CABLE_BOX - 1 + PROUD
        wall = junction_wall()
        lens = lamp_lens(live)
        self.junction = [Box(f"Junction_{a}", pos=(0, 16, 0), size=tuple(2 * (CABLE_BOX if b == a else k) for b in range(3)), paint=wall) for a in range(3)]
        self.lamps = {letter: junction_lamp(letter, lens) for letter in CABLE_SIDES}
        self.arms = {letter: conduit(letter, *CABLE_SIDES[letter], CABLE_ARM, CABLE_CONDUIT, live) for letter in CABLE_SIDES}
        self.runs = {ends: conduit(ends, axis, 1, -CABLE_CONDUIT, CABLE_CONDUIT, live) for ends, axis in CABLE_RUNS.items()}
        self.couplings = {letter: coupling(letter, live) for letter in CABLE_SIDES}
        self.plugs = {letter: plug(letter, live) for letter in CABLE_SIDES}
        self.signs = {letter: {kind: cable_sign(letter, kind) for kind in SIGNS} for letter in CABLE_SIDES}
        parts = [*self.junction, *self.lamps.values()]
        for group in (self.arms, self.runs, self.couplings, self.plugs):
            for boxes in group.values():
                parts += boxes
        for kinds in self.signs.values():
            parts += kinds.values()
        self.whole = Model(parts)
        self.whole.pack()

    def model(self, sides: str, plugs=True, signs=()) -> Model:
        """The cable joined on these sides (letters, in order), with signs of these kinds on each."""
        if sides in self.runs:
            nodes = list(self.runs[sides])
        else:
            nodes = [*self.junction, *(self.lamps[s] for s in CABLE_SIDES if s not in sides)]
            for s in sides:
                nodes += self.arms[s]
        for s in sides:
            nodes += self.couplings[s] + (self.plugs[s] if plugs else []) + [self.signs[s][kind] for kind in signs]
        model = Model(nodes)
        own = {id(node) for node in nodes}
        model.placed = [p for p in self.whole.placed if id(p.box) in own]
        model.texture = self.whole.texture
        return model


def cable_hitbox(sides: str) -> list:
    """What a cable joined on these sides fills: out to the sides of its block, and not its plugs."""

    def span(lo, hi):
        return (lo[0], lo[1] + 16, lo[2]), (hi[0], hi[1] + 16, hi[2])

    k = CABLE_REACH
    out = []
    if sides not in CABLE_RUNS:
        out.append(span((-k,) * 3, (k,) * 3))
    for s in sides:
        axis, sign = CABLE_SIDES[s]
        lo, hi = [-k] * 3, [k] * 3
        if sides in CABLE_RUNS:
            lo[axis], hi[axis] = -CABLE_COUPLING, CABLE_COUPLING
        else:
            lo[axis], hi[axis] = sorted((sign * k, sign * CABLE_COUPLING))
        out.append(span(lo, hi))
        if sides in CABLE_RUNS:
            break
    return out


def cable_side_sets() -> list[str]:
    """Every set of sides a cable can join, as the letters its states are named with."""
    letters = list(CABLE_SIDES)
    return ["".join(s for i, s in enumerate(letters) if k >> i & 1) for k in range(1 << len(letters))]


def cable_signs() -> dict:
    """The animation that shows a cable's signs: three frames for every set of them there can be.
    A cable's number is the sum of its signs': those on its first side count 1 for an import, 2 for
    an export and 3 for both, on its second 4, 8 and 12, on its third 16, 32 and 48, and so on
    (EnergyCable.sign)."""
    ways = len(SIGNS) + 1
    sets = range(ways ** len(CABLE_SIDES))
    return anim.readings({
        f"{kind}_{letter}": [number // ways**i % ways == k for number in sets]
        for i, letter in enumerate(CABLE_SIDES)
        for k, kind in enumerate(SIGNS, 1)
    })


def cable_shapes(look: str) -> dict:
    """The state a cable goes to for each set of sides it's to join, for the game's own rules. Lit,
    it stays lit, and it keeps its signs."""
    sets = [sides or "None" for sides in cable_side_sets()]
    shapes = {name: {"State": f"{look if name != 'None' else 'Sides'}_{name}"} for name in sets}
    return {"Held": {"State": "default"}, **shapes}


def connection_rules(kind, blocks) -> dict:
    """Shape each new length and its neighbours on placement, including on the player's client.
    Match the channel's own tag and any individual blocks that expose a port in specific states."""
    tag = f"Infinite_{kind}"
    faces = {"D": "Down", "U": "Up", "N": "North", "S": "South", "W": "West", "E": "East"}

    def tagged(sides) -> dict:
        return {faces[s]: [tag] for s in sides}

    everywhere = tagged(CABLE_SIDES)
    shapes = {
        kind: {"Type": "TagPattern", "TagPattern": tag, "FaceTags": everywhere},
        "Held": {"Type": "Templated", "TemplateId": "Held", "FaceTags": everywhere},
    }
    for name, key in blocks.items():
        shapes[name] = {"Type": "Block", "Block": key, "FaceTags": everywhere}
    patterns = []
    # The first that fits is taken: those that join the most sides come first.
    for sides in sorted(cable_side_sets(), key=len, reverse=True):
        name = sides or "None"
        shapes[name] = {"Type": "Templated", "TemplateId": name, "FaceTags": everywhere}
        joined = {"Type": "FaceTag", "FaceTags": tagged(sides or CABLE_SIDES), "MatchType": "All" if sides else "Any"}
        patterns.append({"Rule": joined if sides else {"Type": "Not", "Rule": joined}, "Output": {"ShapeId": name}})
    return {"Shapes": shapes, "Patterns": patterns}


def cable_rules() -> dict:
    return connection_rules("Energy", {part: f"*{part}_State_Definitions_Built" for part in PARTS.values()})


def build_cable() -> None:
    """The cable: a model and a hitbox for every set of sides it can join, all in one texture, and
    in another like it but lit; and a model with signs on those sides too. Its default state, what
    it looks like in the hand, is a length of it joined to nothing."""
    folder = "Blocks/Infinite/Circuitry/Cable"
    looks = {}
    for look, live in (("Cable", False), ("Cable_Live", True)):
        _made[0] = CABLE_SEEDS
        looks[look] = Cable(live)
        save_png(looks[look].whole.texture, CIRCUITRY / f"Common/{folder}/{look}.png")
    dark, lit = looks.values()
    place = [[(p.box.name, p.face, p.x, p.y, p.w, p.h) for p in cable.whole.placed] for cable in (dark, lit)]
    assert place[0] == place[1], "the cable's two textures are laid out differently"

    ramps = px.CIRCUITRY + (TEAL,)
    report = lit.whole.report(ramps)
    dark_report = dark.whole.report(ramps)
    trouble = [f"{r['off_palette']} texels off the palette" for r in (report, dark_report) if r["off_palette"]]
    trouble += [f"a flat patch {r['widest_flat']} wide at {r['widest_at']}" for r in (report, dark_report) if r["widest_flat"] > px.FLAT_MAX]
    trouble += [f"stretched texels on {report['stretched'][:4]}"] * bool(report["stretched"])
    models = {"": dark.model("WE", plugs=False)}
    checked = list(models.items())
    for sides in cable_side_sets():
        name = sides or "None"
        models[f"_{name}"] = dark.model(sides)
        checked.append((f"_{name}", models[f"_{name}"]))
        if sides:
            models[f"_Flow_{name}"] = dark.model(sides, signs=SIGNS)
            # Only one of the signs on a side is ever seen.
            checked += [(f"_Flow_{name}", dark.model(sides, signs=[kind])) for kind in ("Import", "Both")]
    for name, model in checked:
        flicker, see_through = model.seams()
        if flicker or see_through:
            trouble.append(f"Cable{name}: {flicker[:2]} {see_through[:2]}")
    for name, model in models.items():
        write_small_json(CIRCUITRY / f"Common/{folder}/Cable{name}.blockymodel", model.to_json())
    signs = f"{folder}/Cable_Signs.blockyanim"
    write_small_json(CIRCUITRY / f"Common/{signs}", cable_signs())
    print(
        f"  Circuitry_Cable: two textures {lit.whole.texture.shape[1]}x{lit.whole.texture.shape[0]}, {len(models)} models of up to {max(len(m.nodes) for m in models.values())} nodes, "
        f"widest flat {report['widest_flat']}, off-palette {report['off_palette']}"
    )
    if trouble:
        raise SystemExit("Circuitry_Cable breaks the art rules: " + "; ".join(trouble))

    save_png(render_icon(lit.model("NS", plugs=False)), CIRCUITRY / "Common/Icons/ItemsGenerated/Circuitry_Cable.png")
    hitboxes = CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite/Circuitry_Cable"
    write_json(hitboxes / "Circuitry_Cable.json", hitbox_json(cable_hitbox("WE")))
    for sides in cable_side_sets():
        write_json(hitboxes / f"Circuitry_Cable_{sides or 'None'}.json", hitbox_json(cable_hitbox(sides)))

    def cable_item(b):
        b["ParticleColor"] = "#3a4046"
        b["CustomModel"] = f"{folder}/Cable.blockymodel"
        b["CustomModelTexture"] = [{"Texture": f"{folder}/Cable.png", "Weight": 1}]
        b["HitboxType"] = "Circuitry_Cable"
        rules = {"Type": "Patterned", "RuleSetId": "Circuitry_Cable"}
        b["ConnectedBlockRuleSet"] = {**rules, "TemplatedShapes": cable_shapes("Sides")}
        states = {}
        for sides in cable_side_sets():
            name = sides or "None"
            states[f"Sides_{name}"] = {"CustomModel": f"{folder}/Cable_{name}.blockymodel", "HitboxType": f"Circuitry_Cable_{name}"}
        light = {"CustomModelTexture": [{"Texture": f"{folder}/Cable_Live.png", "Weight": 1}]}
        # Its signs are shown by holding it still at a frame of their animation.
        still = {"CustomModelAnimation": signs, "CustomModelAnimationSpeed": 0, "Looping": True}
        for look, more in (("Live", light), ("Flow", still), ("LiveFlow", {**light, **still})):
            for sides in cable_side_sets()[1:]:
                state = {**states[f"Sides_{sides}"], **more, "ConnectedBlockRuleSet": {**rules, "TemplatedShapes": cable_shapes(look)}}
                if "Flow" in look:
                    state["CustomModel"] = f"{folder}/Cable_Flow_{sides}.blockymodel"
                states[f"{look}_{sides}"] = state
        b["State"] = {"Definitions": states}

    write_small_json(CIRCUITRY / "Server/Item/ConnectedBlockRuleSets/Circuitry_Cable.json", cable_rules())
    edit_item_of_many_states(CIRCUITRY, "Circuitry_Cable", cable_item)


# Where each mod's painters start counting their seeds: fixed, so adding a block to one mod never
# reshuffles the textures of another's.
CIRCUITRY_SEEDS = 131
CABLE_SEEDS = 400
WRENCH_SEEDS = 500
GENERATOR_SEEDS = 600
FURNACE_SEEDS = 700
PART_SEEDS = 800
LARGE_SEEDS = 900
PULVERIZER_SEEDS = 1000
DUST_SEEDS = 1100

# The parts that machines are built from, by what their outlines are called.
PARTS = {"Frame": "Circuitry_Machine_Frame", "Coil": "Circuitry_Heating_Coil", "Piston": "Circuitry_Piston", "Chimney": "Circuitry_Chimney"}


# Four puffs of smoke: white, for the effect they are in to colour.
PUFFS = (
    ("..####..", ".######.", "######+#", "#####+++", "####+++-", "+##+++--", ".++++--.", "..+---.."),
    ("...###..", ".#####+.", "#######+", "######++", ".####+++", "..##+++-", ".+++++-.", "...+--.."),
    (".###....", "######..", "#######.", "####+##+", ".##+++++", ".+++++--", "..++---.", "....--.."),
    ("...##...", "..####..", ".#####+.", "#####++.", "####+++-", ".##+++-.", ".+++--..", "..+-...."),
)


def smoke_picture() -> np.ndarray:
    """The puffs of smoke, two by two, each of their pixels four of the picture's across."""
    shade = {"#": 1.0, "+": 0.88, "-": 0.74}
    img = np.zeros((16, 16, 4))
    for k, puff in enumerate(PUFFS):
        for j, row in enumerate(puff):
            for i, mark in enumerate(row):
                if mark != ".":
                    img[8 * (k // 2) + j, 8 * (k % 2) + i] = (shade[mark],) * 3 + (1,)
    return np.repeat(np.repeat(img, 4, axis=0), 4, axis=1)


# The bits that fly up out of a pulverizer, and the sparks from under a press: (x, y, colour, tone).
GRIT = (
    ((0, 0, PEARL, 2), (1, 0, PEARL, 1), (0, 1, PEARL, 1), (1, 1, PEARL, 0)),
    ((0, 0, FRAME, 4), (1, 0, FRAME, 3), (0, 1, FRAME, 3)),
    ((0, 0, PEARL, 1), (1, 1, FRAME, 4)),
    ((0, 0, AMBER, 2), (1, 0, AMBER, 1), (1, 1, PEARL, 0)),
)
SPARKS = (
    ((0, 0, IVORY, 3), (1, 0, BRASS, 4)),
    ((0, 0, BRASS, 4),),
    ((0, 0, BRASS, 4), (1, 1, BRASS, 3)),
    ((0, 0, IVORY, 3), (0, 1, BRASS, 4), (1, 1, BRASS, 2)),
)


def bits_picture(bits) -> np.ndarray:
    """Four bits of something, two by two, each in the middle of its eight pixels."""
    img = np.zeros((16, 16, 4))
    for k, bit in enumerate(bits):
        for x, y, ramp, tone in bit:
            px.put(img, ramp, tone, 8 * (k % 2) + 3 + x, 8 * (k // 2) + 3 + y)
            img[8 * (k // 2) + 3 + y, 8 * (k % 2) + 3 + x, 3] = 1
    return particle_frames(img)


def save_animation(name: str, model: Model, data: dict) -> None:
    """Writes an animation of a machine's, once it's sure that each part it moves is the only one of
    its name: the game would move them all."""
    names = [node.name for node, _, _ in model._walk()]
    wrong = {part: names.count(part) for part in data["nodeAnimations"] if names.count(part) != 1}
    if wrong:
        raise SystemExit(f"{name} moves parts whose names aren't theirs alone: {wrong}")
    write_small_json(CIRCUITRY / f"Common/Blocks/Infinite/Circuitry/{name}.blockyanim", data)


def machine_looks(name: str, model: Model, frames: int, spins=None, flickers=None, strokes=None, moves=None) -> None:
    """The two animations of a machine: <name>_Off hides the parts that light up; <name>_On shows
    them (those in `flickers` now and again), turns those in `spins`, moves those in `strokes` to
    and fro, and those in `moves` as they say (anim.machine)."""
    hidden = [box for box, _, _ in model._boxes() if box.hidden]
    dark = {box.name: [(0, False)] for box in hidden}
    flickers = flickers or {}
    shown = {box.name: flickers.get(box.name, [(0, True)]) for box in hidden if not box.fleeting or box.name in flickers}
    save_animation(f"{name}_Off", model, anim.machine(dark, frames=frames))
    save_animation(f"{name}_On", model, anim.machine({**dark, **shown}, spins, frames, strokes, moves))


def build_machines() -> None:
    """The generator and the machines that run on what it makes."""
    cube = [((-16, 0, -16), (16, 32, 16))]
    folder = CIRCUITRY / "Common/Blocks/Infinite/Circuitry"
    _made[0] = GENERATOR_SEEDS
    generator = generator_model()
    block(CIRCUITRY, "Circuitry", "Fuel_Generator", "Circuitry_Fuel_Generator", generator, cube, px.CIRCUITRY, poses=spin_poses({"Drum": ("x", 1)}))
    # Its fire flickers: one look of it then the other, at no even pace.
    beats = (0, 9, 16, 30, 37, 52, 58, 75, 84)
    fire = {f"Fire_{look}_{i}": [(t, k % 2 == v) for k, t in enumerate(beats)] for v, look in enumerate(FIRE) for i in range(3)}
    machine_looks("Fuel_Generator", generator, 96, {"Drum": ("x", 1)}, fire)
    save_png(smoke_picture(), CIRCUITRY / "Common/Particles/Textures/Infinite/Circuitry_Smoke.png")

    _made[0] = FURNACE_SEEDS
    furnace = furnace_model()
    block(CIRCUITRY, "Circuitry", "Powered_Furnace", "Circuitry_Powered_Furnace", furnace, None, px.CIRCUITRY)
    carried_machine("Powered_Furnace", furnace)
    # The lamps on its belt light one after another.
    chase = {f"Belt_Lamp_Lit_{i}": [(0, i == 0), (16, i <= 1), (32, True), (64, i >= 1), (80, i >= 2)] for i in range(3)}
    machine_looks("Powered_Furnace", furnace, 96, None, chase)
    save_animation("Powered_Furnace_Unfold", furnace, furnace_unfolds(furnace))
    _made[0] = FURNACE_SEEDS
    block(CIRCUITRY, "Circuitry", "Powered_Furnace_Base", None, furnace_base_model(), None, px.CIRCUITRY)

    _made[0] = PULVERIZER_SEEDS
    pulverizer = pulverizer_model()
    block(CIRCUITRY, "Circuitry", "Pulverizer", "Circuitry_Pulverizer", pulverizer, cube, px.CIRCUITRY, poses=spin_poses(CRUSHERS))
    lumps, seen = lump_moves()
    machine_looks("Pulverizer", pulverizer, PULVERIZER_LOOP, CRUSHERS, seen, moves=lumps)
    save_png(bits_picture(GRIT), CIRCUITRY / "Common/Particles/Textures/Infinite/Circuitry_Grit.png")

    _made[0] = PART_SEEDS
    for name, part in (("Machine_Frame", frame_model), ("Heating_Coil", coil_model), ("Piston", piston_model), ("Chimney", chimney_model)):
        block(CIRCUITRY, "Circuitry", name, f"Circuitry_{name}", part(), None, px.CIRCUITRY)
    speck = built_part_model()
    speck.save(folder / "Built_Part.blockymodel", folder / "Built_Part.png")
    write_json(CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite/Circuitry_Machine_Part.json", hitbox_json(cube))
    for part in PARTS:
        outline.save(CIRCUITRY, "/Circuitry", f"Circuitry_Outline_{part}", part, EMERALD, 3)

    _made[0] = LARGE_SEEDS
    large = large_generator_model()
    strokes = large_strokes()
    # Its pistons at the top and the bottom of their strokes.
    ends = [{name: (0, PISTON_REACH * (way - anim.stroke_start(phase)), 0) for name, (_, _, phase) in strokes.items()} for way in (-1, 1)]
    spins = {"Drum": ("z", 1), "Fan_W": ("z", 3), "Fan_E": ("z", 3)}
    block(CIRCUITRY, "Circuitry", "Large_Generator", "Circuitry_Large_Generator", large, None, px.CIRCUITRY, poses=[*ends, *spin_poses(spins)])
    carried_machine("Large_Generator", large)
    lamps = {f"Spine_Lamp_Lit_{i}": [(0, i == 0), (16, i <= 1), (32, True), (64, i >= 1), (80, i >= 2)] for i in range(3)}
    machine_looks("Large_Generator", large, LARGE_LOOP, spins, {**fire, **lamps}, strokes)
    save_animation("Large_Generator_Unfold", large, large_unfolds(large))
    _made[0] = LARGE_SEEDS
    block(CIRCUITRY, "Circuitry", "Large_Generator_Base", None, large_generator_base_model(), None, px.CIRCUITRY)
    machine_screen.save_all(CIRCUITRY / "Common/UI/Custom/Pages/Infinite")


def build_reserve_bindings():
    """Bind the spare's matching action after generating the handheld and placed models."""
    for suffix in ("Battery", "High_Capacity_Battery", "Fluid_Tank", "Portable_Tank", "Portable_Tank_Large"):
        path = CIRCUITRY / f"Server/Item/Items/Infinite/Circuitry_{suffix}.json"
        data = json.loads(path.read_bytes())
        data.setdefault("Interactions", {})["Ability1"] = {
            "RequireNewClick": True, "Interactions": [{"Type": "CircuitryMatchReserve"}]}
        write_json(path, data)


def build_circuitry():
    print("Circuitry")
    _made[0] = CIRCUITRY_SEEDS
    block(CIRCUITRY, "Circuitry", "Battery", "Circuitry_Battery", battery_model(), [((-16, 0, -16), (16, 32, 16))], px.CIRCUITRY)
    for k in range(CELLS + 1):
        shown = {name: row < k for name, row in cell_names()}
        write_json(CIRCUITRY / f"Common/Blocks/Infinite/Circuitry/Battery_Charge_{k}.blockyanim", anim.visibility(shown))

    def battery_item(b):
        b["ParticleColor"] = "#e6e8ea"
        b["CustomModelAnimation"] = "Blocks/Infinite/Circuitry/Battery_Charge_0.blockyanim"
        b["Looping"] = True
        b["State"] = {
            "Definitions": {f"Charge_{k}": {"CustomModelAnimation": f"Blocks/Infinite/Circuitry/Battery_Charge_{k}.blockyanim"} for k in range(1, CELLS + 1)}
        }

    edit_item(CIRCUITRY, "Circuitry_Battery", battery_item)
    battery_screen.save_all(CIRCUITRY / "Common/UI/Custom/Pages/Infinite/Circuitry_Battery")
    build_cable()
    build_machines()
    build_dusts()
    build_nuggets()
    build_reagents()
    import sky_creature
    sky_creature.build()
    build_alloy_dusts()
    build_workshop()
    build_refinery()
    build_transport()
    from fluids import build_fluids
    from machine_reader import build_reader
    from pump_intake import build_pump_intake
    fluid_seed = _made[0]
    build_fluids()
    build_pump_intake()
    build_reader()
    _made[0] = fluid_seed
    from storage import build_storage
    from machine_modules import build_machine_modules
    from infinite_art import bank_screen, upgrade_screen
    build_storage()
    build_machine_modules()
    pages = CIRCUITRY / "Common/UI/Custom/Pages/Infinite"
    bank_screen.save_all(pages)
    upgrade_screen.save_all(pages)
    for machine in upgrade_screen.MACHINES:
        upgrade_screen.update_layout(pages / f"Circuitry_{machine}.ui")
    build_generator_towers()


def build_generator_towers():
    from fluid_generators import build_fluid_generators
    from oil_processing import build_oil_processing
    from world_liquids import build_world_liquids
    from industrial_lights import build_industrial_lights
    from compost import build_compost
    from infinite_art import crop_picker_screen, processing_screen, steam_screen, field_screen
    from steam_devices import build_steam_devices
    from field_devices import build_field_devices
    from industry_parts import build_industry_parts
    from architecture import build_factory
    from worksite import build_circuitry_fittings
    from infinite_art import fuel_generator_screen
    from core_parts import build_core_parts
    from equipment import build_equipment
    from mining import build_mining
    from mining_beam import build_mining_beam
    from quarry_prism import build_quarry_prism
    from quarry_flight import build_quarry_flight
    from transmission import build_transmission
    from line_effects import build_line_effects
    from part_shapes import build_part_shapes
    from augmentations import build_augmentations
    from arcane_research import build_arcane_station
    import factory_parts
    import field_gantry
    from fission import build_fission
    from infinite_art import fission_screen
    from field_instruments import generate as build_field_instruments
    from flight_gear import build_flight_gear
    from soul_work import generate as build_soul_work
    from forge import build_forge
    from industrial_storage import build_industrial_storage
    from powered_suit import build_powered_suit
    from production_addons import build_production_addons
    from crystal_plant import build_crystal_plant
    from field_accelerator import build_field_accelerator
    from industrial_ducts import build_industrial_ducts
    from module_splices import build_module_splices
    from machine_modules import build_supports
    from infinite_art.plant_screen import build_plant_screens
    from infinite_art.accelerator_screen import build_accelerator_screens
    from infinite_art.arcane_screen import build_arcane_screen
    import advanced_refining
    import arcane_devices
    import tempered_tools
    import mining_materials
    from infinite_art.upgrade_lab_screen import build_upgrade_lab_screen
    from infinite_art.forge_screen import build_forge_screen
    from infinite_art.case_screen import build_case_screen
    from infinite_art import mining_screen, charger_screen, drone_screen, transmission_screen

    build_fluid_generators()
    fuel_generator_screen.save_all(CIRCUITRY / "Common/UI/Custom/Pages/Infinite")
    crop_picker_screen.save_all(CIRCUITRY / "Common/UI/Custom/Pages/Infinite/Circuitry_Harvest_Module")
    build_oil_processing()
    build_world_liquids()
    build_steam_devices()
    build_field_devices()
    build_industry_parts()
    build_factory()
    build_circuitry_fittings()
    import factory_links
    factory_links.build()
    build_industrial_lights()
    build_compost()
    build_core_parts()
    build_equipment()
    build_mining()
    build_mining_beam()
    build_quarry_prism()
    build_quarry_flight()
    build_transmission()
    build_line_effects()
    from conduits import build as build_conduits
    build_conduits()
    build_augmentations()
    build_forge()
    build_industrial_storage()
    build_powered_suit()
    build_production_addons()
    build_module_splices()
    from advanced_workshop import build_workshop
    build_workshop()
    build_supports()
    build_industrial_ducts()
    build_crystal_plant()
    build_field_accelerator()
    arcane_devices.save_all()
    tempered_tools.save_all()
    mining_materials.save_all()
    build_part_shapes()
    build_upgrade_lab_screen()
    build_forge_screen()
    build_case_screen()
    build_plant_screens()
    build_accelerator_screens()
    build_arcane_screen()
    for screen in (processing_screen, steam_screen, field_screen, mining_screen, charger_screen, drone_screen, transmission_screen):
        screen.save_all(CIRCUITRY / "Common/UI/Custom/Pages/Infinite")
    advanced_refining.build()
    build_arcane_station()
    build_flight_gear()
    build_field_instruments()
    # Reads the generated Rune Loom page and base item definitions.
    build_soul_work()
    factory_parts.build()
    field_gantry.build()
    build_reserve_bindings()
    seed = _made[0]
    try:
        build_fission()
        fission_screen.panel()
        fission_screen.terminals()
    finally:
        _made[0] = seed


# --- Signals -------------------------------------------------------------------------------------


@painter
def solid(face, w, h, seed, ramp, tone):
    return px.fill(w, h, ramp, tone)


# A four-texel red conductor with a one-texel graphite edge on either side.
SIGNAL_SIDES = (("N", 0, -1), ("E", 1, 0), ("S", 0, 1), ("W", -1, 0))


@painter
def cable_trace(face, w, h, seed, tone, mask=None):
    """Keep the navy edges and use a single red across the conductor whenever powered."""
    img = px.fill(w, h, px.CARBON, 2)
    red = px.CABLE_RED(tone - 1)
    core = px.CABLE_RED(2) if tone == 2 else red
    if mask is None:
        # The six-texel side runs across the cable, including the short lip of a step.
        across = img if w == 6 else img.swapaxes(0, 1)
        across[:, 1:5, :3] = red
        across[:, 2:4, :3] = core
    else:
        img[1:5, 1:5, :3] = red
        img[2:4, 2:4, :3] = core
        for i in range(4):
            if mask & (1 << i):
                # Rotate the view so that the connected edge is at the top.
                edge = np.rot90(img, i)
                edge[0, 1:5, :3] = red
                edge[:2, 2:4, :3] = core
    return img


def cable_skin(tone: int) -> dict:
    return {"top": cable_trace(tone), "*": solid(px.CARBON, 2)}


def cable_ends(width: int, depth: int, skin: dict) -> list:
    """Straight runs from the centre piece to the edge of the block."""
    arms = []
    for name, x, z in SIGNAL_SIDES:
        length = 16 - (width if x else depth) // 2
        r = 16 - length / 2
        size = (length, 2, 6) if x else (6, 2, length)
        arms.append([Box(f"Lead_{name}", (x * r, 1, z * r), size=size, paint=skin, shading="fullbright")])
    return arms


@spatial
def switch_plate(face, w, h, where, seed, lever):
    """A single cut graphite plate. The toggle travels along a recessed centre line."""
    x, _, z = where.transpose(2, 0, 1)
    if face != "top":
        return px.fill(w, h, px.CARBON, 1)
    img = px.fill(w, h, px.CARBON, 3)
    if lever:
        img[(abs(x) < 2) & (abs(z) < 5), :3] = px.CARBON(0)
        img[(abs(x) < 1) & (abs(z) < 6), :3] = px.CARBON(0)
    return img


LEVER_STOP = 36
KEY_TRAVEL = 1.5


def signal_lever(on: bool) -> Model:
    """A slender satin metal toggle with a porcelain tip and a single light band."""
    parts = sh.slab("Plate", sh.rounded(10, 14, (1,)), 0, 2, switch_plate(True))
    stem = {"*": solid(px.CERAMIC, 1), "front": solid(px.CERAMIC, 3), "back": solid(px.CERAMIC, 3)}
    grip = {"*": solid(px.CERAMIC, 3), "top": solid(px.CERAMIC, 5)}
    band = solid(px.SCARLET, 4 if on else 2)
    handle = [
        Box("Pin", (0, 2.5, 0), size=(2, 5, 2), paint=stem),
        Box("Grip", (0, 6.5, 0), size=(4, 3, 3), paint=grip),
        Box("Band", (0, 8.5, 0), size=(4, 1, 3), paint=band, shading="fullbright"),
        Box("Tip", (0, 9.5, 0), size=(4, 1, 3), paint=grip),
    ]
    # Bake the end position into the child. The parent can make a single throw to zero
    # or stay perfectly still when only a neighbouring cable changes.
    pose = Node("Handle", rot=quat("x", LEVER_STOP if on else -LEVER_STOP), children=handle)
    parts.append(Node("Toggle", (0, 1.5, 0), children=[pose]))
    return Model(parts)


def signal_button(down: bool, cap=None) -> Model:
    """A low, chamfered key, of porcelain unless told otherwise. The short centre dash is the only indicator."""
    parts = sh.slab("Plate", sh.rounded(12, 10, (1,)), 0, 2, switch_plate(False))
    cap = cap or {"*": solid(px.CERAMIC, 2), "top": solid(px.CERAMIC, 4)}
    outline = sh.rounded(10, 7, (1,))
    outline[3:7, 3] = False
    key = sh.slab("Key", outline, 0, 2, cap)
    key.append(Box("Dash", (0, 1, 0), size=(4, 2, 1), paint=solid(px.SCARLET, 4 if down else 2),
                   shading="fullbright"))
    parts.append(Node("Plunger", (0, 2 - (KEY_TRAVEL if down else 0), 0), children=key))
    return Model(parts)


def switch_motion(lever: bool, on: bool) -> tuple[dict, list]:
    """One throw or one short press. Both settle at the pose already in the model."""
    if lever:
        sign = 1 if on else -1
        keys = []
        for t, angle in [(0, -2 * LEVER_STOP), (2, -60), (5, 3), (7, 0)]:
            q = quat("x", angle * sign)
            keys.append({"time": t, "delta": dict(zip("xyzw", q)), "interpolationType": "linear"})
        tracks = {"Toggle": anim._track(orientation=keys)}
        poses = [{"Toggle": quat("x", a * sign)} for a in range(-2 * LEVER_STOP, 4)]
    else:
        travel = (KEY_TRAVEL, .35, -.12, 0) if on else (-KEY_TRAVEL, -1, -.25, 0)
        keys = [anim._offset(t, (0, y, 0)) for t, y in enumerate(travel)]
        tracks = {"Plunger": anim._track(position=keys)}
        poses = [{"Plunger": (0, y, 0)} for y in np.linspace(min(travel), max(travel), 18)]
    return {"formatVersion": 1, "duration": keys[-1]["time"], "holdLastKeyframe": True, "nodeAnimations": tracks}, poses


@painter
def shell(face, w, h, seed, ramp, tone):
    """Satin housing with a one-texel bevel and an unbroken highlight."""
    img = px.fill(w, h, ramp, tone)
    if min(w, h) >= 2:
        px.border(img, ramp, 0, 0, w - 1, h - 1, tone + 1, tone + 1, tone - 1, tone - 1)
    return img


@spatial
def reel_winding(face, w, h, where, seed):
    """Five turns around the core. Line the grooves up across all the stepped facets."""
    x, y, z = where.transpose(2, 0, 1)
    r = np.hypot(x, z)
    row = np.floor(y - 4).astype(int) % 3
    tone = np.choose(row, [1, 3, 4]) + ((x > 1) & (x < 5)) + ((z < -1) & (z > -5))
    img = px.image(px.SCARLET, tone)
    img[r < 5, :3] = px.CARBON(2)
    return img


@spatial
def reel_cap(face, w, h, where, seed):
    x, y, z = where.transpose(2, 0, 1)
    r = np.hypot(x, z)
    if face not in ("top", "bottom"):
        img = px.image(px.CERAMIC, np.where((y > 22) | (y < 2), 4, 2))
        img[r < 5, :3] = px.CARBON(3)
        return img
    img = px.image(px.CERAMIC, np.where(r > 11, 4, 3))
    img[r < 6, :3] = px.CARBON(2)
    img[(r >= 6) & (r < 7), :3] = px.CERAMIC(1)
    for u, v in ((x, z), (z, -x), (-x, -z), (-z, x)):
        img[(abs(u) < 2) & (v > 8), :3] = px.SCARLET(3)
    return img


def wire_reel() -> Model:
    """Static held item. A hollow reel with an exposed cable end and a keyed plug."""
    rim = sh.ring(24, 8)
    cap = reel_cap()
    gasket = solid(px.CARBON, 1)
    parts = sh.slab("Lower", rim, 1, 3, cap)
    parts += sh.slab("GasketLow", rim, 3, 4, gasket)
    parts += sh.slab("Coil", sh.ring(20, 8), 4, 19, reel_winding())
    parts += sh.slab("GasketHigh", rim, 19, 20, gasket)
    parts += sh.slab("Upper", rim, 20, 23, cap)
    parts += [
        Box("Tail", (9, 14.5, 8), size=(3, 3, 10), paint=shell(px.SCARLET, 4)),
        Box("Sleeve", (9, 14.5, 13.5), size=(5, 5, 3), paint=shell(px.CARBON, 2)),
        Box("Plug", (9, 14.5, 16), size=(5, 3, 2), paint=shell(px.CERAMIC, 3)),
        Box("Contact", (9, 14.5, 17.5), size=(3, 1, 1), paint=solid(px.SCARLET, 4)),
    ]
    return Model(parts)


@painter
def signal_diffuser(face, w, h, seed, live):
    """One flush panel per side. Tint the unlit glass and soften the light at its edges."""
    y, x = np.indices((h, w))
    edge = np.minimum.reduce([x, y, w - 1 - x, h - 1 - y])
    u, v = abs(x - (w - 1) / 2), abs(y - (h - 1) / 2)
    radius = np.power(u ** 4 + v ** 4, .25)
    if live:
        tones = np.select([edge == 1, radius > 13, radius > 11, radius > 7.5, radius > 4.5],
                          [6, 7, 8, 9, 10], default=11)
    else:
        tones = np.select([edge == 1, radius > 13, radius > 10, radius > 4.5], [1, 2, 3, 4], default=5)
        tones += ((x + y <= 21) & (edge > 2)).astype(int)
    glint = ((y == 2) & (x >= 4) & (x <= 13)) | ((x == 2) & (y >= 4) & (y <= 7))
    tones[glint] = 11 if live else 5
    img = px.image(px.HONEY, tones)
    img[(edge == 0) | (u + v >= w - 4), :3] = px.CARBON(2)
    return img


def signal_lamp(live: bool) -> Model:
    return Model([Box("Lamp", (0, 16, 0), size=(32, 32, 32), paint=signal_diffuser(live),
                      shading="fullbright" if live else "standard")])


def build_switch(name: str, button=signal_button):
    """Use the same two poses for switches at rest and at the end of each movement."""
    lever = name == "Lever"
    folder = "Blocks/Infinite/Signals"
    out = SIGNALS / "Common" / folder
    icons = SIGNALS / "Common/Icons/ItemsGenerated"
    item = f"Signals_{name}"
    width, depth = (10, 14) if lever else (12, 10)
    boxes = [((-width / 2, 0, -depth / 2), (width / 2, 2 if lever else 4, depth / 2))]
    if lever:
        boxes.append(((-3, 2, -7), (3, 12, 7)))
    write_json(SIGNALS / f"Server/Item/Block/Hitboxes/Infinite/{item}.json", hitbox_json(boxes))

    # Preserve the original state order on existing worlds.
    definitions = {"On": None, "Off": None}
    for on in (False, True):
        action = "On" if on else "Off"
        still = "High" if on else "Low"
        if lever:
            body = signal_lever(on)
            pose = "Lever" if on else "Lever_Rest"
            texture = "Lever_On" if on else "Lever"
            hint = "turnOff" if on else "turnOn"
        else:
            body = button(on)
            pose = f"{name}_Down" if on else name
            texture = f"{name}_{action}"
            hint = "pressed" if on else "press"
        motion, poses = switch_motion(lever, on)
        arms = cable_ends(width, depth, cable_skin(5 if on else 2))
        model = Model(body.nodes + [box for arm in arms for box in arm])
        model.pack()
        write_report(f"{name}_{action}", model, px.SIGNALS, poses)
        write_json(out / f"{name}_{action}.blockyanim", motion)
        save_png(model.texture, out / f"{texture}.png")

        for mask in range(16):
            suffix = f"_{mask}" if mask else ""
            filename = f"{pose}{suffix}.blockymodel"
            variant = wire_variant(model, arms, [], mask, 0)
            write_small_json(out / filename, variant.to_json())
            look = {
                "CustomModel": f"{folder}/{filename}",
                "CustomModelTexture": [{"Texture": f"{folder}/{texture}.png", "Weight": 1}],
                "InteractionHint": f"signals.interactionHints.{hint}",
            }
            definitions[action + suffix] = {**look, "CustomModelAnimation": f"{folder}/{name}_{action}.blockyanim",
                                            "Looping": False}
            if mask or on:
                definitions[still + suffix] = look
            else:
                default = look
                save_png(render_icon(variant, yaw=-52 if lever else -32, pitch=34), icons / f"{item}.png")
                # A dropped or carried switch needs its own texture alongside the item model.
                # Pack the switch without the placed cable ends, then tilt the finished part.
                held = signal_lever(False) if lever else button(False)
                held.pack()
                write_report(name + "_Held", held, px.SIGNALS)
                held.nodes = [Node("Display", (0, 8, 0), rot=quat("x", 26), children=held.nodes)]
                path = SIGNALS / f"Common/Items/Infinite/Signals/{name}_Held"
                write_small_json(path.with_suffix(".blockymodel"), held.to_json())
                save_png(held.texture, path.with_suffix(".png"))

    def change(block):
        block.update(default)
        block["State"] = {"Definitions": definitions}

    edit_item_of_many_states(SIGNALS, item, change)


def build_signals():
    print("Signals")
    seed = _made[0]
    out = SIGNALS / "Common/Blocks/Infinite/Signals"
    for on in (False, True):
        state = "On" if on else "Off"
        lamp = signal_lamp(on)
        lamp.pack()
        write_report(f"Lamp_{state}", lamp, px.SIGNALS)
        lamp.save(out / f"Lamp_{state}.blockymodel", out / f"Lamp_{state}.png")
        if on:
            save_png(render_icon(lamp), SIGNALS / "Common/Icons/ItemsGenerated/Signals_Lamp.png")
    build_switch("Lever")
    build_switch("Button")
    build_logic()
    build_signal_wires()
    from gates import build_gates
    from signal_indicators import build_indicators
    build_gates()
    build_indicators()
    from input_sensors import build_input_sensors
    build_input_sensors()
    from compact_gates import build_compact_gates
    from memory_gates import build_memory_gates
    from timing_gates import build_timing_gates
    from signal_routes import build_routes
    from signal_channels import build_channels
    from signal_tubes import build_signal_tubes
    from signal_motion import build_signal_motion
    from surface_wire import build_surface_wire
    from signal_output_devices import build_signal_output_devices
    from sensing import build_sensing
    from architecture import build_fixtures
    from soldering import build_soldering
    build_compact_gates()
    build_memory_gates()
    build_timing_gates()
    build_routes()
    build_channels()
    build_signal_tubes()
    build_fixtures()
    from wooden_controls import build_wooden_controls
    build_wooden_controls()
    from toggle_lamp import build_toggle_lamp
    build_toggle_lamp()
    build_soldering()
    build_signal_motion()
    build_surface_wire()
    build_signal_output_devices()
    build_sensing()
    _made[0] = seed


def signal_wires(tone: int, raised: bool) -> dict[tuple[int, int], Model]:
    """Pack all sixteen centre patterns into one texture and keep just one in each model."""
    skin = cable_skin(tone)
    centres = [
        Box("Centre", (0, 1, 0), size=(6, 2, 6), shading="fullbright",
            paint={**skin, "top": cable_trace(tone, mask)})
        for mask in range(16)
    ]
    arms = cable_ends(6, 6, skin)
    climbs = []
    if raised:
        for name, x, z in SIGNAL_SIDES:
            # The whole profile turns up at y=2 and meets the next tread at y=34.
            broad = ("left", "right") if x else ("front", "back")
            paint = {**skin, **dict.fromkeys(broad, skin["top"])}
            size = (2, 32, 6) if x else (6, 32, 2)
            climbs.append([Box(f"Rise_{name}", (x * 15, 18, z * 15), size=size, paint=paint, shading="fullbright")])
    sheet = Model(centres + [p for side in arms + climbs for p in side])
    sheet.pack()
    return {(mask, rise): wire_variant(sheet, arms, climbs, mask, rise, centres)
            for mask in range(16) for rise in (range(1, 16) if raised else (0,)) if not rise & ~mask}


def wire_variant(whole, arms, climbs, mask, rise, centres=()):
    """Keep the shared UVs when selecting the junction and connected sides."""
    remove = {id(box) for group, enabled in ((arms, mask), (climbs, rise))
              for i, branch in enumerate(group) if not enabled & (1 << i) for box in branch}
    remove.update(id(box) for i, box in enumerate(centres) if i != mask)
    model = Model([n for n in whole.nodes if id(n) not in remove])
    model.placed = [p for p in whole.placed if id(p.box) not in remove]
    model.texture = whole.texture
    return model


def build_signal_wires():
    from infinite_art.wire_flow import Sheet
    folder = "Blocks/Infinite/Signals"
    out = SIGNALS / "Common" / folder
    hitboxes = SIGNALS / "Server/Item/Block/Hitboxes/Infinite"
    bands = {"Dark": 2, "Low": 3, "Warm": 4, "Bright": 5}
    reel = wire_reel()
    reel.pack()
    write_report("Wire_Reel", reel, px.SIGNALS)
    held = SIGNALS / "Common/Items/Infinite/Signals"
    reel.save(held / "Wire_Reel.blockymodel", held / "Wire_Reel.png")
    save_png(render_icon(reel, yaw=-28, pitch=26), SIGNALS / "Common/Icons/ItemsGenerated/Signals_Wire.png")
    states = {}

    def bounds(box):
        # Each straight piece has its own selection box. Only the visible bend reaches above the block.
        x, y, z = box.pos
        dx, dy, dz = (size / 2 for size in box.extent)
        return (x - dx, y - dy, z - dz), (x + dx, min(y + dy, 32), z + dz)

    def look(name, texture, live=False, suffix=""):
        appearance = {"CustomModel": f"{folder}/Wire_{name}{suffix}.blockymodel",
                      "CustomModelTexture": [{"Texture": f"{folder}/Wire_{texture}.png", "Weight": 1}],
                      "HitboxType": f"Signals_Wire_{name}"}
        if live:
            appearance.update(CustomModelAnimation=f"{folder}/Wire_Pulse_{name}.blockyanim", Looping=True)
        return appearance

    for raised in (False, True):
        prefix = "Step_" if raised else ""
        models = signal_wires(bands["Dark"], raised)
        sheet = Sheet(models)
        write_report(f"Wire_{prefix}Dark", models[15, 15 if raised else 0], px.SIGNALS)
        for index, band in enumerate(bands):
            texture = sheet.texture(index)
            assert not px.off_palette(texture, px.SIGNALS)
            save_png(texture, out / f"Wire_{prefix}{band}.png")

        for (mask, rise), model in models.items():
            name = f"{mask}Up{rise}" if rise else str(mask)
            write_small_json(out / f"Wire_Pulse_{name}.blockyanim", sheet.clip(model))
            write_json(hitboxes / f"Signals_Wire_{name}.json", hitbox_json([bounds(box) for box in model.nodes]))
            for inputs in range(mask + 1):
                if inputs & ~mask:
                    continue
                suffix = f"From{inputs}" if inputs else ""
                write_small_json(out / f"Wire_{name}{suffix}.blockymodel", sheet.mesh(model, mask, rise, inputs))
                for index, band in enumerate(bands):
                    if not index and (inputs or not mask):
                        continue
                    key = (inputs, raised, index, mask, rise)
                    states[key] = (band + name + suffix, look(name, prefix + band, index > 0, suffix))

    def line(b):
        b.update(look("0", "Dark"))
        b["InteractionHint"] = "signals.interactionHints.surfaceUse"
        b["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_SurfaceUse"}]}}
        # Keep the existing states in their original order, then add the directional layouts.
        b["State"] = {"Definitions": dict(states[key] for key in sorted(states))}

    edit_item_of_many_states(SIGNALS, "Signals_Wire", line)


# --- Circuitry: casting and separation -----------------------------------------------------------


def refinery_base(foundry: bool) -> Model:
    """A pair of casting jaws or a four-point coupling on the control block."""
    plate = [n for n in workshop_base(False).nodes if not n.name.startswith(("Rail_", "Cell"))]
    if foundry:
        for i, side in enumerate((-1, 1)):
            plate.append(Box(f"Jaw_{i}", (side * 7, 31, 0), size=(4, 2, 16), paint=metal(AMBER)))
        plate.append(Box("Core", (0, 30.5, 0), size=(6, 1, 12), paint=lamp(True), shading="fullbright"))
    else:
        plate.extend(sh.slab("Chuck", sh.disc(18), 30, 31, metal(FRAME)))
        for i, (sx, sz) in enumerate(CORNERS):
            plate.append(Box(f"Contact_{i}", (sx * 5, 31.5, sz * 5), size=(3, 1, 3), paint=metal(AMBER)))
        plate.append(Box("Core", (0, 31.5, 0), size=(6, 1, 6), paint=lamp(True), shading="fullbright"))
    return Model(plate)


def refinery_case(foundry: bool) -> Node:
    depth, z = (60, -16) if foundry else (28, 0)
    frame, white, teal = metal(FRAME), enamel(), metal(DEEP_TEAL)
    body = [
        *sh.slab("Foot", sh.rounded(30, depth + 2), 0, 3, frame, centre=(0, z)),
        Box("Insulator", (0, 13, z), size=(27, 20, depth - 1), paint=teal),
        Box("Body", (0, 13, z), size=(28, 18, depth - 2), paint=white),
        *sh.slab("Rim", sh.rounded(30, depth + 2), 23, 26, frame, centre=(0, z)),
        Box("Door", (0, 13, 14), size=(20, 17, 2), paint=teal),
        Box("Tray", (0, 10, 15), size=(14, 7, 1), paint=dark_back()),
        Box("Sill", (0, 7.25, 15.5), size=(12, 1, 1), paint=metal(PEARL)),
        Box("Monitor", (4, 17, 15), size=(6, 4, 1), paint=small_screen(), shading="fullbright"),
        *machine_lamps("Bank", [(-7, 16), (-4, 16), (-1, 16)], 15.25, (2, 3)),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        x, end = sx * 12, z + (depth / 2 - 2) * sz
        body += [
            Box(f"Post_{i}", (x, 13, end), size=(5, 20, 5), paint=frame),
            *socket(f"Stud_{i}", x * .98, 21.5, end + .2 * sz),
            Box(f"Insert_{i}", (x + 2.5 * sx, 12, end), size=(1, 9, 2), paint=teal),
        ]
    for side in (-1, 1):
        body.append(Box(f"Louvre_{side}", (side * 14, 13, 0), size=(1, 12, 13), paint=vent_panel()))
        if foundry:
            body += [
                Box(f"Power_{side}", (side * 14, 13, -30), size=(1, 15, 15), paint=teal),
                *[Box(f"Cell_{side}_{i}", (side * 14.5, 13, -30 + i * 4), size=(1, 11, 2), paint=lamp(True),
                      shading="fullbright") for i in (-1, 0, 1)],
            ]
    return Node("Cabinet", children=body)


def foundry_model() -> Model:
    """A ladle pivoting over a mould. The lip stops above its runner at 35 degrees."""
    frame, dark, teal, white, amber = metal(FRAME), metal(FRAME, 1), metal(DEEP_TEAL), enamel(), metal(AMBER)
    hot = glow_bar()
    stand = [
        Box("Cooler", (0, 39, -43), size=(20, 26, 6), paint=teal),
        Box("Stack", (0, 51, -43), size=(16, 12, 7), paint=white),
        Box("Top", (0, 58, -43), size=(18, 2, 8), paint=frame),
        Box("Crown", (0, 60, -43), size=(14, 2, 6), paint=teal),
        Box("Cell", (0, 62, -43), size=(10, 2, 4), paint=lamp(True), shading="fullbright"),
    ]
    for i, s in enumerate((-1, 1)):
        stand += [
            Box(f"Column_{i}", (s * 12, 37, -26), size=(5, 22, 13), paint=frame),
            Box(f"Shield_{i}", (s * 12, 37, -26), size=(6, 18, 10), paint=white),
            Box(f"Motor_{i}", (s * 12.3, 44, -26), size=(6, 10, 8), paint=teal),
            Box(f"Bearing_{i}", (s * 11.75, 44, -26), size=(8, 6, 6), paint=amber),
            Box(f"Hub_{i}", (s * 15.5, 44, -26), size=(1, 3, 3), paint=dark),
            Box(f"Hose_{i}", (s * 11.25, 32, -36), size=(3, 3, 11), paint=teal),
        ]
    pot = [
        *sh.slab("Bowl", sh.rounded(14, 15), -11, -6, dark),
        *sh.slab("Jacket", sh.rounded(17, 18), -6, 5, white),
        *sh.slab("Band", sh.rounded(18, 19), -4, -1, teal),
        *sh.slab("Mouth", sh.rounded(18, 20), 5, 8, frame),
        Box("Bath", (0, 8.25, 0), size=(13, 1, 15), paint=dark),
        Box("Melt", (0, 8.4, 0), size=(12, 1, 14), paint=hot, hidden=True, shading="fullbright"),
        Box("Lip", (0, 6, 16.5), size=(6, 2, 13), paint=frame),
        Box("Channel", (0, 7.82, 15), size=(4, 1, 15), paint=hot, hidden=True, shading="fullbright"),
    ]
    for i, s in enumerate((-1, 1)):
        pot += [
            Box(f"Curb_{i}", (s * 2.75, 8.25, 16), size=(1, 3, 13), paint=amber),
            Box(f"Wrap_{i}", (s * 5, -2.5, 9.5), size=(3, 2, 1), paint=amber),
        ]
    bed = [
        Box("Seat", (0, 27.5, -1), size=(23, 3, 25), paint=teal),
        Box("Liner", (0, 29.5, -1), size=(15, 1, 24), paint=dark),
        Box("Rail_L", (-9, 30, -1), size=(3, 2, 24), paint=white),
        Box("Rail_R", (9, 30, -1), size=(3, 2, 24), paint=white),
        Node("Slide", (0, 30, -4), children=[
            Box("Die", (0, 1, 0), size=(14, 2, 10), paint=frame),
            Box("Socket", (0, 2.25, 0), size=(12, 1, 7), paint=dark),
            Box("Ingot", (0, 2.5, 0), size=(11, 1, 5), paint=hot, hidden=True, shading="fullbright"),
            Box("Grip", (0, 1, 5.5), size=(7, 2, 1), paint=amber),
        ]),
    ]
    return Model([refinery_case(True), Node("Tower", children=stand), Node("Crucible", (0, 44, -26), children=pot),
                  Node("Track", children=bed), Box("Pour", (0, 35.3, -3.6), size=(2, 5, 2), paint=hot, hidden=True, shading="fullbright")])


def centrifuge_model() -> Model:
    """A balanced cross carries four sample tubes behind an open guard cage."""
    frame, teal, white, amber = metal(FRAME), metal(DEEP_TEAL), enamel(), metal(AMBER)
    drive = [
        *sh.slab("Flange", sh.rounded(25, 25, (5, 2)), 26, 28, teal),
        *sh.slab("Motor", sh.rounded(17, 17, (4,)), 28, 31, frame),
        Box("Shaft", (0, 42.5, 0), size=(4, 23, 4), paint=metal(PEARL)),
    ]
    top = [
        *sh.slab("Seal", sh.rounded(28, 28, (4, 2, 1)), 54, 56, frame),
        *sh.slab("Lid", sh.rounded(26, 26, (5, 2)), 56, 59, white),
        *sh.slab("Crown", sh.rounded(19, 19, (4, 2)), 59, 61, teal),
        *sh.slab("Cell", sh.rounded(12, 12, (3,)), 61, 63, lamp(True), shading="fullbright"),
        Box("Sensor", (0, 57.5, 13), size=(8, 2, 1), paint=metal(DEEP_TEAL)),
        Box("Indicator", (0, 57.5, 13.5), size=(6, 1, 1), paint=lamp(True), shading="fullbright", hidden=True),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        drive += [
            Box(f"Strut_{i}", (11 * sx, 39, 11 * sz), size=(3, 26, 3), paint=frame),
            Box(f"Boot_{i}", (11 * sx, 30, 11 * sz), size=(4, 8, 4), paint=white),
            Box(f"Catch_{i}", (11 * sx, 51.5, 11 * sz), size=(4, 5, 4), paint=amber),
            Box(f"Bolt_{i}", (11 * sx, 51.5, 13 * sz), size=(2, 2, 1), paint=frame),
        ]
    spin = [
        *sh.slab("Spindle", sh.rounded(8, 8, (2,)), -8, 8, teal),
        *sh.slab("Clutch", sh.rounded(10, 10, (2,)), -3, 3, frame),
    ]
    for i in range(4):
        spin.append(Node(f"Arm_{i}", rot=quat("y", i * 90), children=[
            Box(f"Brace_{i}", (0, 0, 6), size=(4, 3, 4), paint=white),
            Node(f"Sample_{i}", (0, 0, 9), children=[
                Box(f"Tube_{i}", (0, 0, 0), size=(5, 15, 4), paint=teal),
                Box(f"Holder_{i}", (0, 0, 0), size=(6, 4, 5), paint=frame),
                Box(f"Tip_{i}", (0, -8.5, 0), size=(4, 2, 4), paint=white),
                Box(f"Cap_{i}", (0, 7.5, 0), size=(6, 3, 5), paint=amber if i % 2 else white),
                Box(f"Window_{i}", (0, -4.75, 2), size=(3, 4, 1), paint=lamp(False)),
                Box(f"Glow_{i}", (0, -4.75, 2.15), size=(3, 4, 1), stretch=(1.03, 1.03, 1), paint=lamp(True), shading="fullbright", hidden=True),
                Box(f"Mark_{i}", (0, 4, 2), size=(3, 2, 1), paint=metal(PEARL)),
            ]),
        ]))
    return Model([refinery_case(False), Node("Drive", children=drive), Node("Spinner", (0, 42, 0), children=spin),
                  Node("Hood", children=top)])


REFINERY_FIT = 72
REFINERY_FRAMES = {"Foundry": 268, "Centrifuge": 350}


def refinery_fit(body: Node, foundry: bool) -> tuple[Model, dict]:
    """Retract the piston and windings into the plinth. Its last pose starts the second lift."""
    parts, moves, shown = [body], {}, {}
    rest = (0, 0, 0)

    def fold(label, at, boxes, stop):
        for n, _, _ in Model(boxes)._walk():
            n.name = f"{label}_{n.name}"
            if isinstance(n, Box):
                n.hidden = n.fleeting = True
                shown[n.name] = [(0, True), (stop, False)]
        parts.append(Node(label, at, children=boxes))

    frame = metal(FRAME)
    control = [n for n in refinery_base(foundry).nodes if n.name.startswith(("Shell", "Post_", "Cap_", "Inset", "Display"))]
    control += [Box("Foot", (0, 1.5, 0), size=(30, 3, 30), paint=frame),
                Box("Shutter", (0, 27.5, 0), size=(28, 5, 28), paint=metal(DEEP_TEAL))]
    fold("Base", rest, control, 37)
    moves["Base_Shutter"] = [(12, 32, rest, (0, -6, 0), "in")]
    if foundry:
        fold("Frame", (0, 0, -32), frame_model().nodes, 37)
        moves["Frame"] = [(10, 36, rest, (0, 0, 5), "in")]
        moves["Base"] = [(10, 36, rest, (0, 0, -5), "in")]
        fold("Coil", (0, 32, -32), coil_model().nodes, 66)
        moves["Coil"] = [(10, 30, rest, (0, -6, 4)), (30, 65, (0, -6, 4), (0, -31, 4), "in")]
        for n in ("Cap_W", "Cap_E", "Rail"):
            moves[f"Coil_{n}"] = [(5, 22, rest, (0, -6, 0))]
    fold("Ram", (0, 32, 0), piston_model().nodes, 59)
    # Seat the head flush with the two-block envelope before the piston retracts.
    moves["Ram_Piston_A"] = [(0, 18, (0, -3.4, 0), (0, -9, 0), "in")]
    moves["Ram"] = [(17, 27, rest, (0, -5, 0)), (29, 58, (0, -5, 0), (0, -31, 0), "in")]
    for n, _, _ in Model([body])._boxes():
        if n.hidden:
            shown[n.name] = [(0, False)]
        else:
            t = 23 if n.name.startswith(("Foot", "Rim", "Post", "Stud")) else 37
            shown[n.name] = [(0, False), (t, True)]
            if n.name.startswith("Rim"):
                moves[n.name] = [(23, 39, (0, 4.5, 0), rest, "in")]
            elif n.name.startswith(("Door", "Tray", "Sill", "Monitor", "Bank")):
                moves[n.name] = [(37, 58, (0, 0, -3), rest)]
    return Model(parts), anim.unfolding(moves, shown, REFINERY_FIT)


def refinery_lift(model: Model, foundry: bool, frames: int) -> dict:
    rest = (0, 0, 0)
    moves, shown = {}, {}
    if foundry:
        moves["Tower"] = [(0, 43, (0, -26, 0), rest)]
        moves["Crucible"] = [(5, 56, (0, -31, 0), (0, 2, 0)), (56, 68, (0, 2, 0), rest, "in")]
        moves["Track"] = [(14, 49, (0, -7, 0), rest)]
        moves["Slide"] = [(45, 74, rest, (0, 0, 8)), (80, 104, (0, 0, 8), rest, "in")]
        for name, drop in (("Stack", 11), ("Top", 15), ("Crown", 15), ("Cell", 16)):
            moves[name] = [(40, 84, (0, -drop, 0), rest)]
        for i, s in enumerate((-1, 1)):
            moves[f"Hub_{i}"] = [(63, 75, (-3 * s, 0, 0), rest, "in")]
            moves[f"Rail_{'LR'[i]}"] = [(24, 43, (-4 * s, 0, 0), rest)]
    else:
        # The motor comes up first. The lid follows the posts while the four tubes unseat.
        moves["Drive"] = [(7, 70, (0, -26, 0), rest)]
        moves["Hood"] = [(0, 7, (0, -33, 0), (0, -26, 0)),
                         (7, 70, (0, -26, 0), rest), (76, 95, rest, (0, 1, 0)), (95, 101, (0, 1, 0), rest, "in")]
        moves["Spinner"] = [(8, 86, (0, -26, 0), rest)]
        for box, _, _ in model._boxes():
            if box.name.startswith(("Crown_", "Cell_")):
                moves[box.name] = [(78, 111, (0, -6, 0), rest)]
        for i in range(4):
            moves[f"Sample_{i}"] = [(86 + 6 * i, 104 + 6 * i, (0, 0, -4), rest)]
    for box, _, _ in model._boxes():
        if box.hidden:
            shown[box.name] = [(0, False)]
            if box.name.startswith("Bank_Lit_"):
                t = frames - 48 + int(box.name[-1]) * 6
                shown[box.name] += [(t, True), (frames - 22, False), (frames - 14, True)]
            elif box.name.startswith("Glow_"):
                shown[box.name] += [(100 + 6 * int(box.name[-1]), True), (frames - 28, False)]
            elif box.name in ("Melt", "Indicator"):
                shown[box.name] += [(106, True), (frames - 30, False)]
        elif box.name == "Cell" or (not foundry and box.name.startswith("Cell_")):
            shown[box.name] = [(0, False), (frames - 61, True)]
        elif not foundry and box.name.startswith(("Catch_", "Bolt_", "Shaft")):
            shown[box.name] = [(0, False), (6, True)]
        elif box.name.startswith(("Column_", "Cooler", "Boot_", "Strut_", "Flange_")):
            shown[box.name] = [(0, False), (9 if not foundry else 1, True)]
    data = anim.unfolding(moves, shown, frames)
    if foundry:
        turns = [(0, -8), (56, -8), (70, 0), (104, 0), (123, 14), (131, 16), (146, 2), (154, 0)]
        turn_joint(data, "Crucible", [(t, quat("x", a)) for t, a in turns])
    else:
        # Three test turns, easing up to speed then braking at the index mark.
        keys = [(0, 0), (128, 0), (141, 17), (150, 54)]
        keys += [(156 + i * 4, 108 + i * 54) for i in range(17)]
        keys += [(227, 1026), (237, 1065), (253, 1080)]
        turn_joint(data, "Spinner", [(t, quat("y", a)) for t, a in keys])
    return data


def refinery_motion(name: str, model: Model) -> list[dict]:
    foundry = name == "Foundry"
    frames = 180 if foundry else 540
    dark = {box.name: [(0, False)] for box, _, _ in model._boxes() if box.hidden}
    save_animation(name + "_Off", model, anim.machine(dark))
    live = {n: [(0, True)] for n in dark}
    for i in range(3):
        live[f"Bank_Lit_{i}"] = [(0, i == 0), (frames // 3, i <= 1), (2 * frames // 3, True)]
    if foundry:
        live.update(Channel=[(0, False), (40, True), (108, False)], Pour=[(0, False), (51, True), (95, False)],
                    Ingot=[(0, False), (57, True), (148, False)])
        slide = [(t, (0, 0, z)) for t, z in ((0, 0), (106, 0), (112, 1), (134, 9), (150, 9), (175, 0))]
        data = anim.machine(live, frames=frames, moves={"Slide": slide})
        keys = [(0, 0), (14, 0), (22, 2), (43, 32), (51, 35), (95, 35), (103, 32), (126, 3), (135, 0)]
        turn_joint(data, "Crucible", [(t, quat("x", a)) for t, a in keys])
        poses = [{"Crucible": quat("x", a), "Slide": (0, 0, z)} for a, z in ((15, 0), (35, 0), (24, 3), (0, 9))]
    else:
        data = anim.machine(live, frames=frames)
        data["nodeAnimations"]["Spinner"] = anim._track(orientation=anim._turning("y", 18, frames))
        poses = [{"Spinner": quat("y", a)} for a in (10, 25, 45, 67)]
    save_animation(name + "_On", model, data)
    save_animation(name + "_Unfold", model, refinery_lift(model, foundry, REFINERY_FRAMES[name] - REFINERY_FIT))
    return poses


def build_refinery():
    for name, make, seed in (("Foundry", foundry_model, 9300), ("Centrifuge", centrifuge_model, 9400)):
        _made[0] = seed
        foundry = name == "Foundry"
        model = make()
        poses = refinery_motion(name, model)
        block(CIRCUITRY, "Circuitry", name, None, model, None, px.CIRCUITRY, poses=poses)
        carried_machine(name, model)
        # Show a complete working pose on the icon, including the stream from the tilted lip.
        icon = make()
        if foundry:
            icon.find("Crucible").rot = quat("x", 35)
        icon.pack()
        save_png(render_icon(icon), CIRCUITRY / f"Common/Icons/ItemsGenerated/Circuitry_{name}.png")
        _made[0] = seed
        block(CIRCUITRY, "Circuitry", name + "_Base", None, refinery_base(foundry), None, px.CIRCUITRY)
        _made[0] = seed
        fit, cycle = refinery_fit(model.nodes[0], foundry)
        save_animation(name + "_Fit", fit, cycle)
        block(CIRCUITRY, "Circuitry", name + "_Fit", None, fit, None, px.CIRCUITRY)

    refinery_materials()
    machine_screen.refinery_screens(CIRCUITRY / "Common/UI/Custom/Pages/Infinite")


def refinery_materials():
    """Faceted ore crystals, alloy billets, powdered carbon and a bound bundle of fibres."""
    folder = CIRCUITRY / "Common/Items/Infinite"
    products = CIRCUITRY / "Common/Icons/ItemsGenerated"

    def item(name, model_name, model, ramps):
        model.pack()
        write_report(name, model, ramps)
        model.save(folder / f"{model_name}.blockymodel", folder / f"{name}.png")
        save_png(render_icon(model, margin=.09), products / f"Circuitry_{name}.png")

    for ore in ORES:
        _made[0] = 9500
        ramp = px.METALS[ore]
        facets = []
        for i, (d, low, high, tone) in enumerate(((8, 0, 3, 1), (12, 3, 7, 1), (15, 7, 16, 2),
                                                    (12, 16, 19, 2), (8, 19, 22, 3), (4, 22, 24, 3))):
            facets += sh.slab(f"Facet_{i}", sh.rounded(d, d, (d // 4, 1) if d > 4 else (1,)), low, high, metal(ramp, tone))
        facets += [
            Box("Glint", (3, 13, 7.5), size=(2, 5, 1), paint=plain(ramp, 4)),
            Box("Flash", (1, 14.5, 7.5), size=(2, 2, 1), paint=plain(ramp, 4)),
        ]
        item(f"Crystal_{ore}", "Crystal", Model(facets), (ramp,))
    for name, ramp in (("Steel", px.Ramp("Steel", ["#12202F", "#2D465D", "#546D83", "#899EA9", "#CDE1EB"], 2)),
                       ("Electrum", px.Ramp("Electrum", ["#604023", "#AC753F", "#DFAC5B", "#FFE998", "#FFF7CB"], 2))):
        _made[0] = 9550
        billet = [
            *sh.slab("Foot", sh.rounded(24, 13, (2,)), 0, 3, metal(ramp, 1)),
            *sh.slab("Bar", sh.rounded(22, 12, (2,)), 3, 8, metal(ramp, 2)),
            *sh.slab("Crown", sh.rounded(20, 10, (2,)), 8, 10, metal(ramp, 3)),
            *[Box(f"Flute_{i}", (x, 10, 0), size=(3, 1, 8), paint=metal(ramp, 2)) for i, x in enumerate((-5, 5))],
        ]
        item("Ingot_" + name, "Alloy", Model(billet), (ramp,))
        if name == "Steel":
            (products.parent / "ResourceTypes").mkdir(exist_ok=True)
            (products.parent / "ResourceTypes/Circuitry_Steel_Bars.png").write_bytes(
                (products / "Circuitry_Ingot_Steel.png").read_bytes())
    _made[0] = DUST_SEEDS
    dust = dust_model("Dust", FRAME)
    dust.pack()
    assert json.loads((folder / "Dust.blockymodel").read_text()) == dust.to_json()
    write_report("Carbon_Dust", dust, (FRAME,))
    save_png(dust.texture, folder / "Carbon_Dust.png")
    save_png(render_icon(dust, margin=MARGINS["Dust"]), products / "Circuitry_Carbon_Dust.png")
    strands = [Box(f"Strand_{i}", (0, 2 + i // 3 * 3, 3 * (i % 3 - 1)), size=(24 - (i * 3 % 7), 3, 3),
                   paint=plain(FRAME, 1 + i % 3)) for i in range(8)]
    for i, x in enumerate((-6, 6)):
        strands.append(Box(f"Tie_{i}", (x, 5, 0), size=(3, 10, 10), paint=metal(DEEP_TEAL)))
    item("Carbon_Fibre", "Carbon_Fibre", Model(strands), px.CIRCUITRY)


# --- Circuitry item transport ---------------------------------------------------------------------


@painter
def pipe_socket_face(face, w, h, seed):
    """Recessed graphite socket and a small square of teal glass."""
    img = px.fill(w, h, FRAME, 2)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    px.inset(img, FRAME, 1, 1, w - 2, h - 2)
    px.rect(img, DEEP_TEAL, 1, 2, 2, w - 3, h - 3)
    px.border(img, DEEP_TEAL, 2, 2, w - 3, h - 3, 3, 2, 0, 0)
    px.rect(img, EMERALD, 2, 3, 3, w - 4, 3)
    return img


def item_pipes():
    """A central socket, independent arms and individually illuminated extraction bands."""
    _made[0] = 9900
    arms = []
    for letter, (axis, sign) in CABLE_SIDES.items():
        def tube(name, span, k, paint, bright=False):
            return cable_box(name + letter, axis, sign, span, ((-k, k), (-k, k)), paint,
                             "io", "fullbright" if bright else "standard")

        band = tube("Pull_", (7, 10), 5, shell(AMBER, 2), True)
        band.hidden = True
        arms.append([tube("Tube_", (5, 12), 4, shell(DEEP_TEAL, 2)),
                     tube("Rim_", (11, 12), 5, solid(FRAME, 1)),
                     tube("Cuff_", (12, 15), 5, shell(PEARL, 3)),
                     tube("Joint_", (15, 16), 5, solid(FRAME, 2)), band])
    whole = Model([Box("Hub", (0, 16, 0), size=(10, 10, 10), paint=pipe_socket_face()),
                   *(n for arm in arms for n in arm)])
    whole.pack()
    return [wire_variant(whole, arms, [], mask, 0) for mask in range(64)]


def filter_model():
    """A stack of emerald sieves with a pearl catch ring at the inventory end."""
    _made[0] = 9920
    parts = []
    for name, d, low, high, paint in (
            ("Socket", 12, 0, 4, metal(FRAME)),
            ("Skirt", 18, 4, 6, metal(DEEP_TEAL)),
            ("Cover", 22, 6, 10, metal(PEARL)),
            ("Seal", 20, 10, 12, metal(FRAME, 1)),
            ("Glass", 16, 12, 22, metal(DEEP_TEAL, 1)),
            ("Mesh1", 18, 13, 15, shell(EMERALD, 2)),
            ("Mesh2", 18, 17, 19, shell(EMERALD, 2)),
            ("Seal2", 20, 22, 24, metal(FRAME)),
            ("Plate", 24, 24, 29, metal(PEARL)),
            ("Gasket", 22, 29, 31, metal(DEEP_TEAL)),
            ("Latch", 18, 31, 32, metal(FRAME))):
        parts += sh.slab(name, sh.rounded(d, d), low, high, paint)
    for i, (u, v) in enumerate(CORNERS):
        parts.append(Box(f"Spar_{i}", (8 * u, 17, v * 8), size=(3, 14, 3), paint=metal(FRAME)))
        parts.append(Box(f"Clip_{i}", (8 * u, 20, v * 8), size=(4, 3, 4), paint=shell(AMBER, 2)))
    for i, letter in enumerate("NESW"):
        axis, sign = CABLE_SIDES[letter]
        parts.append(cable_box(f"Bezel_{i}", axis, sign, (9, 11), ((-4, 4), (-5, 5)), shell(FRAME, 2), "io"))
        parts.append(cable_box(f"Panel_{i}", axis, sign, (11, 12), ((-3, 3), (-4, 4)), shell(DEEP_TEAL, 1), "io"))
        for j, k in enumerate((3, 2, 1)):
            span = ((-k, k), (1 - 2 * j, 2 - 2 * j))
            parts.append(cable_box(f"Sieve_{i}_{j}", axis, sign, (12, 13), span if axis == 2 else span[::-1],
                                   solid(EMERALD, 3), "io", "fullbright"))
    return Model(parts)


@painter
def route_dial(face, w, h, seed, mode):
    """An equals sign, an overflow weir, or a clockwise arrow on the top of the splitter."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 0, 1, 4)
    px.border(img, DEEP_TEAL, 1, 1, w - 2, h - 2, 1, 1, 2)
    shapes = {
        "Strict": ((3, 4, 10, 5), (3, 8, 10, 9)),
        "Overflow": ((2, 7, 3, 10), (4, 9, 6, 10), (5, 3, 6, 9), (7, 3, 9, 4), (9, 5, 10, 7), (8, 7, 11, 7), (9, 8, 10, 8)),
        "Round": ((4, 3, 8, 4), (3, 4, 4, 9), (4, 9, 9, 10), (9, 8, 10, 9), (8, 2, 9, 5), (7, 5, 10, 6), (10, 4, 11, 5)),
    }
    for rect in shapes[mode]:
        px.rect(img, {"Strict": EMERALD, "Overflow": AMBER, "Round": VIOLET}[mode], 3, *rect)
    return img


def splitter_model(mode="Strict", outputs=0):
    _made[0] = 10000
    parts = []
    for name, d, low, high, paint in (
            ("Foot", 22, 0, 2, metal(FRAME)), ("Plinth", 26, 2, 5, metal(PEARL)),
            ("Bottom", 24, 5, 7, metal(DEEP_TEAL)), ("Body", 22, 7, 24, metal(FRAME, 1)),
            ("Top", 24, 24, 26, metal(DEEP_TEAL)), ("Rim", 26, 26, 29, metal(PEARL)),
            ("Housing", 20, 29, 31, metal(FRAME))):
        parts += sh.slab(name, sh.rounded(d, d), low, high, paint)
    parts.append(Box("Dial", (0, 31.5, 0), size=(14, 1, 14),
                     paint={"top": route_dial(mode), "*": solid(FRAME, 1)}, shading="fullbright"))
    for i, (u, v) in enumerate(CORNERS):
        parts.append(Box(f"Post_{i}", (u * 9, 15.5, v * 9), size=(5, 17, 5), paint=metal(PEARL, 2)))
    for i, letter in enumerate("NESW"):
        axis, sign = CABLE_SIDES[letter]
        output = bool(outputs & (1 << i))
        for name, a, b, k, paint in (("Seat", 11, 12, 7, metal(FRAME)),
                                     ("Light", 12, 14, 7, shell(AMBER if output else DEEP_TEAL, 2)),
                                     ("Plug", 14, 16, 6, pipe_socket_face())):
            parts.append(cable_box(name + letter, axis, sign, (a, b), ((-k, k), (-k, k)), paint, "io"))
        # Lights remain visible above connected pipes.
        for j, k in enumerate((3, 2, 1)):
            span = ((-k, k), (7 + j, 8 + j))
            parts.append(cable_box(f"Arrow_{i}_{j}", axis, sign, (12, 13), span if axis == 2 else span[::-1],
                                   solid(AMBER if output else FRAME, 3 if output else 2), "io", "fullbright"))
    return Model(parts)


def booster_model():
    _made[0] = 10100
    parts = []
    for name, d, low, high, paint in (
            ("Socket", 14, 0, 3, metal(FRAME)), ("Stripe", 18, 3, 5, metal(DEEP_TEAL)),
            ("Body", 22, 5, 13, metal(PEARL)), ("Collar", 20, 13, 15, metal(FRAME)),
            ("Drive", 12, 15, 17, metal(DEEP_TEAL)), ("Sleeve", 12, 21, 23, metal(DEEP_TEAL))):
        parts += sh.slab(name, sh.rounded(d, d), low, high, paint)
    for i, letter in enumerate("NESW"):
        axis, sign = CABLE_SIDES[letter]
        parts.append(cable_box("Grille_" + letter, axis, sign, (11, 12),
                               ((-6, 6), (-10, -4)) if axis == 2 else ((-10, -4), (-6, 6)), shell(FRAME, 1), "io"))
        for j, x in enumerate((-4, -1, 2)):
            span = ((x, x + 2), (-9, -5))
            parts.append(cable_box(f"Fin_{i}_{j}", axis, sign, (12, 13), span if axis == 2 else span[::-1],
                                   shell(DEEP_TEAL, 3), "io"))
    rotor = Node("Turbine", (0, 19, 0))
    rotor.add(*sh.slab("Ring", sh.disc(18), -2, 2, metal(FRAME)))
    for i in range(4):
        rotor.add(Node(f"Vane_{i}", rot=quat("y", i * 90), children=[
            Box(f"Brush_{i}", (0, 0, 9.5), size=(6, 4, 1), paint=shell(AMBER, 2)),
            Box(f"Pulse_{i}", (0, 0, 10.5), size=(4, 2, 1), paint=solid(EMERALD, 3), shading="fullbright")]))
    parts.append(rotor)
    parts.append(Node("Head", (0, 23, 0), children=[
        Box("Shaft", (0, -2, 0), size=(8, 4, 8), paint=metal(PEARL)),
        *sh.slab("Flange", sh.rounded(16, 16), 0, 2, metal(FRAME)),
        *sh.slab("Lock", sh.rounded(14, 14), 2, 4, metal(PEARL)),
        *sh.slab("Contact", sh.rounded(12, 12), 4, 5, metal(AMBER))]))
    return Model(parts)


def item_pipe_rules():
    # Stock furniture tags describe the style, so only match the actual inventory blocks.
    families = ("Ancient", "Crude", "Desert", "Feran", "Frozen_Castle", "Goblin", "Royal_Magic",
                "Human_Ruins", "Jungle", "Kweebec", "Lumberjack", "Scarak_Hive", "Tavern", "Temple_Dark",
                "Temple_Emerald", "Temple_Light", "Temple_Scarak", "Temple_Wind", "Village")
    blocks = [f"Furniture_{family}_Chest_{size}" for family in families for size in ("Small", "Large")]
    blocks += [f"Furniture_Christmas_Chest_Small{colour}" for colour in ("", "_Green", "_Red", "_RedDotted", "_White")]
    blocks += ["Furniture_Dungeon_Chest_Epic", "Furniture_Dungeon_Chest_Epic_Large",
               "Furniture_Dungeon_Chest_Legendary_Large", "Furniture_Goblin_ChestStolen_Small", "Furniture_Goblin_Coffer"]
    blocks += ["Bench_Campfire", "Bench_Furnace", "Bench_Salvage", "Bench_Tannery"]
    blocks += ["Circuitry_Fuel_Generator", "Circuitry_Pulverizer"]
    ports = {key: key for key in blocks}
    for name in ("Fuel_Generator", "Pulverizer", "Powered_Furnace", "Large_Generator", "Grinder", "Assembler",
                 "Foundry", "Centrifuge", "Machine_Frame", "Heating_Coil", "Piston", "Chimney"):
        key = f"Circuitry_{name}"
        info = json.loads((CIRCUITRY / f"Server/Item/Items/Infinite/{key}.json").read_text(encoding="utf-8"))
        for state in info["BlockType"]["State"]["Definitions"]:
            if state in {"Built", "Working", "WorkingLong", "Burning"}:
                ports[f"{name}_{state}"] = f"*{key}_State_Definitions_{state}"
    return connection_rules("ItemPort", ports)


def pipe_shapes(pulling=False):
    # Retain the extraction display when a new branch changes the mask. The server selects
    # individual bands and applies any faces closed with a wrench.
    shapes = {"Held": {"State": "default"}}
    for mask, sides in enumerate(cable_side_sets()):
        shapes[sides or "None"] = {"State": ("Pull" if mask and pulling else "Pipe") + str(mask)}
    return {"Type": "Patterned", "RuleSetId": "Circuitry_Item_Pipe", "TemplatedShapes": shapes}


def direct_control(block, hint):
    block["InteractionHint"] = "circuitry.interactionHints." + hint
    block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryDirectControl"}]}}


def build_transport():
    folder = "Blocks/Infinite/Circuitry/Transport"
    out = CIRCUITRY / "Common" / folder
    items = CIRCUITRY / "Server/Item/Items/Infinite"
    hitboxes = CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite"
    icons = CIRCUITRY / "Common/Icons/ItemsGenerated"

    def shape(name, model, boxes, texture=None, poses=()):
        if model.texture is None:
            model.pack()
        if texture is None:
            write_report(name, model, px.CIRCUITRY, poses)
            save_png(model.texture, out / f"{name}.png")
        else:
            assert model.seams() == ([], []), name
        write_small_json(out / f"{name}.blockymodel", model.to_json())
        key = "Circuitry_" + name
        write_json(hitboxes / f"{key}.json", hitbox_json(boxes))
        return {"CustomModel": f"{folder}/{name}.blockymodel",
                "CustomModelTexture": [{"Texture": f"{folder}/{texture or name}.png", "Weight": 1}],
                "HitboxType": key}

    def item(name, icon, look, ingredients, count=1, states=None, hint=None, attach=False, energy=False):
        key = "Circuitry_" + name
        save_png(render_icon(icon), icons / f"{key}.png")
        data = {
            "TranslationProperties": {"Name": f"circuitry.items.{key}.name", "Description": f"circuitry.items.{key}.description"},
            "Categories": ["Infinite.Machines"],
            "Icon": f"Icons/ItemsGenerated/{key}.png",
            "IconProperties": {"Scale": 0.58823, "Rotation": [22.5, 45, 22.5], "Translation": [0, -14]},
            "PlayerAnimationsId": "Block",
            "Recipe": {"Input": [{"ItemId": k, "Quantity": n} for k, n in ingredients],
                       "OutputQuantity": count,
                       "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
        }
        components = {key.replace("_", ""): {}}
        if energy:
            data["Tags"] = {"Infinite": ["Energy"]}
            components["InfiniteSides"] = {"Energy": dict.fromkeys(["Down", "Up", "North", "South", "West", "East"], "Import")}
        else:
            data["Tags"] = {"Infinite": ["ItemPort"]}
        block = data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **look,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#3a4046",
            "Gathering": {"Breaking": {"GatherType": "Benches"}}, "BlockEntity": {"Components": components},
        }
        if attach:
            block["VariantRotation"] = "DoublePipe"
        if hint:
            action = {"Type": "OpenCustomUI", "Page": {"Id": key}}
            block["InteractionHint"] = f"circuitry.interactionHints.{hint}"
            block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
        elif name in ("Item_Pipe", "Item_Splitter"):
            direct_control(block, "pipeEnd" if name == "Item_Pipe" else "splitter")
        write_json(items / f"{key}.json", data)
        if states:
            edit_item_of_many_states(CIRCUITRY, key, lambda b: b.update(State={"Definitions": states}))

    pipes = item_pipes()
    write_small_json(CIRCUITRY / "Server/Item/ConnectedBlockRuleSets/Circuitry_Item_Pipe.json", item_pipe_rules())
    pulling = pipe_shapes(True)
    write_report("Item_Pipe", pipes[63], px.CIRCUITRY)
    save_png(pipes[63].texture, out / "Pipe.png")
    write_json(out / "Pull.blockyanim", anim.readings({
        f"Pull_{s}": [bool(mask & 1 << i) for mask in range(64)] for i, s in enumerate(CABLE_SIDES)
    }))
    states = {}
    for mask, (sides, model) in enumerate(zip(cable_side_sets(), pipes)):
        boxes = [((-5, 11, -5), (5, 21, 5))]
        for letter in sides:
            axis, sign = CABLE_SIDES[letter]
            lo, hi = [-5, 11, -5], [5, 21, 5]
            lo[axis], hi[axis] = sorted((16 * (axis == 1) + sign * v for v in (5, 16)))
            boxes.append((lo, hi))
        look = shape(f"Pipe{mask}", model, boxes, "Pipe")
        states[f"Pipe{mask}"] = look
        if mask:
            states[f"Pull{mask}"] = {**look, "CustomModelAnimation": f"{folder}/Pull.blockyanim",
                                     "ConnectedBlockRuleSet": pulling,
                                     "CustomModelAnimationSpeed": 0, "Looping": True}
    # Keep the held pipe and its inventory icon free of extraction signs.
    held = Model([n for n in pipes[48].nodes if not n.hidden])
    held.placed = [p for p in pipes[48].placed if not p.box.hidden]
    held.texture = pipes[48].texture
    write_small_json(out / "Held.blockymodel", held.to_json())
    look = {**states["Pipe48"], "CustomModel": f"{folder}/Held.blockymodel", "ConnectedBlockRuleSet": pipe_shapes()}
    item("Item_Pipe", held, look, [("Ingredient_Fibre", 6), ("Ingredient_Bar_Iron", 3)], 6, states=states)

    screen = filter_model()
    look = shape("Item_Filter", screen, [((-6, 0, -6), (6, 4, 6)), ((-12, 4, -12), (12, 32, 12))])
    item("Item_Filter", screen, look, [("Ingredient_Fibre", 7), ("Ingredient_Crystal_Cyan", 1),
                                      ("Ingredient_Bar_Iron", 1)], hint="filter", attach=True)

    splitter = splitter_model()
    look = shape("Item_Splitter", splitter, [((-13, 0, -13), (13, 32, 13)),
                                           ((-16, 9, -7), (16, 23, 7)), ((-7, 9, -16), (7, 23, 16))])
    states = {}
    for mode in ("Strict", "Overflow", "Round"):
        for mask in range(16):
            variant = splitter_model(mode, mask)
            variant.pack()
            assert variant.to_json() == splitter.to_json()
            name = f"{mode}{mask}"
            texture = "Item_Splitter" if name == "Strict0" else name
            if name != "Strict0":
                save_png(variant.texture, out / f"{texture}.png")
            states[name] = {"CustomModelTexture": [{"Texture": f"{folder}/{texture}.png", "Weight": 1}]}
    item("Item_Splitter", splitter, look, [("Circuitry_Item_Pipe", 4), ("Circuitry_Item_Filter", 1)],
         states=states)

    booster = booster_model()
    poses = [{"Head": (0, i, 0)} for i in range(1, 5)]
    poses += [{"Head": (0, 4, 0), "Turbine": quat("y", i * 20)} for i in range(18)]
    look = shape("Pipe_Booster", booster, [((-11, 0, -11), (11, 15, 11)), ((-10, 15, -10), (10, 28, 10))], poses=poses)
    states = {}
    for state, head in {
            "Extending": ((0, 0), (2, 1), (4, 3), (6, 4)),
            "Retracting": ((0, 4), (2, 3), (4, 1), (6, 0)),
            "Ready": ((0, 4), (6, 4)),
            "Working": ((0, 4), (18, 4)),
    }.items():
        running = state == "Working"
        duration = head[-1][0]
        tracks = {"Head": anim._track(position=[anim._offset(t, (0, y, 0)) for t, y in head])}
        if running:
            tracks["Turbine"] = anim._track(orientation=anim._turning("y", 1, duration))
        write_json(out / f"Booster_{state}.blockyanim",
                   {"formatVersion": 1, "duration": duration, "holdLastKeyframe": not running, "nodeAnimations": tracks})
        states[state] = {"CustomModelAnimation": f"{folder}/Booster_{state}.blockyanim", "Looping": running}
    item("Pipe_Booster", booster, look, [("Circuitry_Item_Pipe", 6), ("Circuitry_Piston", 1), ("Circuitry_Cable", 2)],
         states=states, attach=True, energy=True)
    filter_screen.save_all(CIRCUITRY / "Common/UI/Custom/Pages/Infinite/Circuitry_Item_Filter")


@painter
def flow_mark(face, w, h, seed, state):
    img = px.fill(w, h, GRAPHITE, 1)
    px.border(img, BRASS, 0, 0, w - 1, h - 1, 4, 3, 1, 2)
    if state == "Paused":
        for x in (4, 8):
            px.rect(img, RED, 3, x, 3, x + 1, 10)
            px.rect(img, RED, 4, x, 3, x + 1, 3)
    else:
        for j, span in enumerate([2] * 5 + [5, 4, 3, 2, 1]):
            row = 2 + j if state == "" else 11 - j
            px.rect(img, BRASS, 4 if j in (0, 5) else 3, 7 - span, row, 6 + span, row)
    return img


@painter
def shingle(face, w, h, seed):
    img = px.fill(w, h, COPPER, 2)
    px.border(img, COPPER, 0, 0, w - 1, h - 1, 0, 3, 0, 1)
    px.rect(img, COPPER, 1, 1, 1, w - 2, 2)
    px.rivet(img, 1, 2, BRASS)
    px.rect(img, BRASS, 3, 0, h - 3, w - 1, h - 2)
    px.rect(img, BRASS, 4, 0, h - 3, 1, h - 3)
    return img


def shutters(name, y, z):
    leaf = {"front": shingle(), "back": shingle(), "*": plain(COPPER, tone=1)}
    return Node(name, (0, y, z), children=[
        Box("Shutter", (x, -7, 0), size=(4, 14, 1), paint=leaf) for x in (-6, -2, 2, 6)
    ])


def funnel_model(filtered, state="", shape=""):
    _made[0] = 11300
    body = metal(COBALT if filtered else RED)
    pivot = {"Retracted": -1, "Extended": -10, "Pushing": -11, "Pulling": -8}.get(shape, -6)
    parts = [
        Box("Flange", (0, 16, 14.5), size=(18, 18, 3), paint=metal(STEEL)),
        Box("Socket", (0, 16, 11), size=(14, 14, 4), paint=metal(BRASS)),
        Box("Bell", (0, 15, 7), size=(20, 20, 4), paint=body),
        Box("Throat", (0, 13, 4.5), size=(18, 18, 1), paint=metal(GRAPHITE, 1)),
        Box("Axle", (0, 18, pivot), size=(27, 3, 3), paint=metal(STEEL)),
        shutters("Flap", 17, pivot),
    ]
    for sign in (-1, 1):
        parts.extend([
            Box("Cheek", (11 * sign, 12, (pivot + 3) / 2), size=(4, 16, 7 - pivot), paint=body),
            Box("Brace", (11 * sign, 3, (pivot + 2) / 2), size=(5, 2, 8 - pivot), paint=metal(BRASS)),
            Box("Bearing", (14 * sign, 18, pivot), size=(2, 5, 5), paint=metal(BRASS)),
            Box("Pin", (15.5 * sign, 18, pivot), size=(1, 3, 3), paint=metal(STEEL)),
            Box("Edging", (11 * sign, 12, pivot - 2.5), size=(3, 13, 1), paint=metal(BRASS)),
            Box("Lock", (13.5 * sign, 11, 0), size=(1, 6, 5), paint=metal(STEEL)),
            Box("Rivet", (14.5 * sign, 11, 0), size=(1, 3, 3), paint=metal(BRASS)),
        ])
    if shape in ("Pushing", "Pulling"):
        # A loading tray points outwards. Its raised return lips point inwards on a collector.
        edge = -12 if shape == "Pushing" else -8
        parts.append(Box("Tongue", (0, 2.5, edge + 2), size=(16, 1, 7), paint=metal(STEEL)))
        for sign in (-1, 1):
            parts.append(Box("Guide", (7.5 * sign, 4, edge + 2), size=(1, 2, 7), paint=metal(BRASS)))
    parts += sh.slab("Brim", sh.rounded(28, 17), 20, 22, metal(BRASS), (0, -1.5))
    parts += sh.slab("Cowling", sh.rounded(26, 16), 22, 26, body, (0, -1))
    parts += sh.slab("Crown", sh.rounded(24, 16), 26, 27, body, (0, -1))
    parts.append(Box("Arrow", (0, 27.5, -1), size=(14, 1, 14),
                     paint={"top": flow_mark(state), "*": solid(BRASS, 1)}))
    for sign in (-1, 1):
        parts.append(Box("Rail", (9.5 * sign, 27.5, -1), size=(3, 1, 12), paint=metal(BRASS)))
    if filtered:
        parts.extend([
            Box("SampleFrame", (0, 24, -10), size=(10, 5, 2), paint=metal(BRASS)),
            Box("Sample", (0, 24, -11.5), size=(6, 3, 1), paint=metal(TEAL, 2)),
        ])
    return Model(parts)


def tunnel_model(sorter):
    _made[0] = 12300
    body = metal(COBALT if sorter else RED)
    parts = []
    for i in range(4):
        parts.append(Node("Port", rot=quat("y", 90 * i), children=[
            Box("Foot", (13, 1.5, -13), size=(6, 3, 6), paint=metal(STEEL)),
            Box("Post", (13, 11, -13), size=(5, 16, 5), paint=body),
            Box("Boot", (13, 4, -13), size=(6, 2, 6), paint=metal(BRASS)),
            Box("Cap", (13, 17, -13), size=(6, 4, 6), paint=metal(BRASS)),
            Box("Rod", (0, 17, -14), size=(20, 2, 2), paint=metal(STEEL)),
            shutters(f"Leaf{i}", 16, -14),
            Box("Panel", (0, 22, -15), size=(16, 4, 1), paint=metal(BRASS)),
            Box("Inlay", (0, 22, -15.5), size=(10, 2, 1), paint=metal(TEAL if sorter else STEEL)),
        ]))
    parts += sh.slab("Skirt", sh.rounded(32, 32), 19, 20, metal(BRASS))
    parts += sh.slab("Canopy", sh.rounded(30, 30), 20, 25, body)
    parts += sh.slab("Lip", sh.rounded(28, 28), 25, 27, metal(BRASS))
    parts += sh.slab("Dome", sh.rounded(26, 26), 27, 29, body)
    for x in (-9, 9):
        for z in (-9, 9):
            parts.append(Box("Stud", (x, 29.5, z), size=(3, 1, 3), paint=metal(STEEL)))
    if sorter:
        parts += sh.slab("Bezel", sh.rounded(14, 14, (4, 2, 1, 1)), 29, 31, metal(BRASS))
        parts += sh.slab("Glass", sh.rounded(10, 10), 31, 32, metal(TEAL))
        for i in range(4):
            parts.append(Node("Arm", rot=quat("y", 90 * i), children=[
                Box("Spoke", (0, 30, 9.5), size=(4, 2, 5), paint=metal(BRASS)),
            ]))
    else:
        parts += sh.slab("Hatch", sh.rounded(14, 14), 29, 30, metal(STEEL))
        parts.append(Box("Handle", (0, 31, 0), size=(10, 2, 4), paint=metal(BRASS)))
    return Model(parts)


def funnel_shapes(block, base, filtered):
    states = block["State"]["Definitions"]
    for shape in ("Retracted", "Extended", "Pushing", "Pulling"):
        path = base + "_" + shape
        folder = KINETIC / "Common"
        for variant in ("", "Feed", "Paused"):
            model = funnel_model(filtered, variant, shape)
            model.pack()
            key = shape + variant
            name = path + ("_" + variant if variant else "")
            if not variant:
                layout = model.to_json()
                write_small_json(folder / (path + ".blockymodel"), layout)
            assert model.to_json() == layout
            save_png(model.texture, folder / (name + ".png"))
            states[key] = {"CustomModel": path + ".blockymodel",
                           "CustomModelTexture": [{"Texture": name + ".png", "Weight": 1}]}
        for motion in ("Receiving", "Sending"):
            skin = states[shape + ("Feed" if motion == "Sending" else "")]
            states[shape + motion] = dict(states[motion], **skin)


def tunnel_windows(block):
    """Tuck selected shutters into the canopy while the rest continue to swing."""
    out = KINETIC / "Common/Blocks/Infinite/Kinetic"
    base = "Blocks/Infinite/Kinetic/Tunnel_Window"
    states = block["State"]["Definitions"]
    receiving = json.loads((out / "Belt_Tunnel_Receiving.blockyanim").read_text(encoding="utf-8"))
    for mask in range(1, 16):
        for suffix in ("", "Receiving"):
            tracks = copy.deepcopy(receiving["nodeAnimations"]) if suffix else {}
            # Pivots are wound counterclockwise from north, settings clockwise.
            for index in range(4):
                if mask & (1 << index):
                    keys = [{"time": 0, "delta": dict(zip("xyzw", quat("x", -90))), "interpolationType": "linear"}]
                    tracks[f"Leaf{(-index) % 4}"] = anim._track(
                        position=[anim._offset(0, (0, 7, 2))], orientation=keys)
            name = f"{mask}{suffix}"
            write_json(out / f"Tunnel_Window{name}.blockyanim", {
                "formatVersion": 1, "duration": 9 if suffix else 1, "holdLastKeyframe": True,
                "nodeAnimations": tracks})
            states["Open" + name] = {"CustomModelAnimation": base + name + ".blockyanim", "Looping": False}


def build_routing():
    from infinite_art import routing_screen

    made = _made[0]
    routing_screen.save_all(KINETIC / "Common/UI/Custom/Pages/Infinite")
    out = KINETIC / "Common/Blocks/Infinite/Kinetic"
    items = KINETIC / "Server/Item/Items/Infinite"
    for kind, name in enumerate(("Funnel", "Filtered_Funnel", "Belt_Tunnel", "Sorting_Tunnel")):
        item = "Kinetic_" + name
        advanced, tunnel = kind % 2 == 1, kind >= 2
        model = tunnel_model(advanced) if tunnel else funnel_model(advanced)
        pivots = [f"Leaf{i}" for i in range(4)] if tunnel else ["Flap"]
        sweep = -19 if tunnel else -35
        poses = [{n: quat("x", a) for n in pivots} for a in range(sweep, 0)]
        if not tunnel:
            poses += [{"Flap": quat("x", a)} for a in range(1, 36)]
        bounds = [((-16, 0, -16), (16, 32, 16))] if tunnel else [((-14, 2, -10), (14, 28, 9)), ((-9, 7, 9), (9, 25, 16))]
        block(KINETIC, "Kinetic", name, item, model, bounds, px.KINETIC, None if tunnel else tilt("y", 180), poses)
        data = json.loads((items / "Kinetic_Chute.json").read_text(encoding="utf-8"))
        data["TranslationProperties"] = {key: f"kinetic.items.{item}.{key.lower()}" for key in ("Name", "Description")}
        data["Icon"] = f"Icons/ItemsGenerated/{item}.png"
        cost = 2 if tunnel else 1
        inputs = [("Bar_Copper" if advanced else "Bar_Iron", cost), ("Fibre", cost)]
        data["Recipe"]["Input"] = [{"ItemId": "Ingredient_" + k, "Quantity": qty} for k, qty in inputs]
        if advanced:
            data["Recipe"]["Input"].extend([{"ItemId": "Kinetic_Plate_Brass", "Quantity": 1},
                                           {"ItemId": "Ingredient_Crystal_Cyan", "Quantity": 1}])
        data["Recipe"]["OutputQuantity"] = 2
        b = data["BlockType"]
        b.pop("Supporting", None)  # The chute is a support for chests. Belt fittings are not.
        b.pop("InteractionHint", None)
        b.pop("Interactions", None)
        base = "Blocks/Infinite/Kinetic/" + name

        def texture(suffix):
            return [{"Texture": base + suffix + ".png", "Weight": 1}]

        b.update(CustomModel=base + ".blockymodel", CustomModelTexture=texture(""), HitboxType=item,
                 BlockEntity={"Components": {"KineticBeltGate": {"Kind": kind}}},
                 ParticleColor="#123D8F" if advanced else "#B21E1E")
        if not tunnel:
            b["VariantRotation"] = "DoublePipe"
        if advanced or not tunnel:
            b["InteractionHint"] = "kinetic.interactionHints." + ("routing" if tunnel else "feedFunnel" if advanced else "reverseFunnel")
            action = {"Type": "Kinetic_Funnel_Flow"}
            b["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
        states = {}
        if not tunnel:
            for variant in ("Feed", "Paused"):
                variant_model = funnel_model(advanced, variant)
                variant_model.pack()
                assert variant_model.to_json() == model.to_json()
                save_png(variant_model.texture, out / f"{name}_{variant}.png")
                states[variant] = {"CustomModelTexture": texture("_" + variant)}
        for motion in (["Receiving"] if tunnel else ["Receiving", "Sending"]):
            angle = sweep if motion == "Receiving" else -sweep
            keys = [{"time": t, "delta": dict(zip("xyzw", quat("x", a))), "interpolationType": "linear"}
                    for t, a in ((0, 0), (2, angle), (4, .82 * angle), (7, 0), (8, .09 * angle), (9, 0))]
            write_json(out / f"{name}_{motion}.blockyanim", {
                "formatVersion": 1, "duration": 9, "holdLastKeyframe": False,
                "nodeAnimations": {n: anim._track(orientation=keys) for n in pivots}})
            states[motion] = {"CustomModelAnimation": base + "_" + motion + ".blockyanim", "Looping": False}
            if motion == "Sending":
                states[motion].update(states["Feed"])
        b["State"] = {"Definitions": states}
        if tunnel:
            tunnel_windows(b)
        else:
            funnel_shapes(b, base, advanced)
        write_json(items / f"{item}.json", data)
    _made[0] = made


# --- Signals controls ---------------------------------------------------------------------------

def signal_torch(lit):
    """A white ceramic collar with a dark visor when the inverter is off."""
    dark, white = px.CARBON, px.CERAMIC
    parts = sh.slab("Mount", sh.rounded(12, 12), 0, 2, solid(dark, 2))
    parts += sh.slab("Collar", sh.rounded(10, 10, (1,)), 2, 3, solid(white, 3))
    parts += [
        Box("Stem", (0, 7, 0), size=(5, 8, 5), paint=shell(dark, 3)),
        Box("Sleeve", (0, 8.5, 0), size=(6, 3, 6), paint=shell(white, 3)),
        Box("Lens", (0, 14, 0), size=(6, 6, 6), paint=solid(px.SCARLET, 4 if lit else 1), shading="fullbright"),
        Box("Rim", (0, 17.5, 0), size=(7, 1, 7), paint=solid(dark, 2)),
        Box("Tip", (0, 18.5, 0), size=(5, 1, 5), paint=solid(px.SCARLET, 4 if lit else 1), shading="fullbright"),
    ]
    return Model(parts)


@spatial
def pressure_pad(face, w, h, where, seed):
    x, _, z = where.transpose(2, 0, 1)
    if face != "top":
        return px.fill(w, h, px.CERAMIC, 1)
    img = px.fill(w, h, px.CERAMIC, 3)
    img[(abs(x) > 11) | (abs(z) > 11), :3] = px.CERAMIC(4)
    img[(abs(x) < 7) & (abs(z) < 7), :3] = px.CERAMIC(2)
    img[(abs(x) < 6) & (abs(z) < 6), :3] = px.CERAMIC(3)
    img[(abs(z) < 3) & (abs(x) < 4) & (np.floor(z) % 2 == 0), :3] = px.CARBON(4)
    return img


def signal_plate(down, pad=None):
    parts = sh.slab("Base", sh.rounded(28, 28), 0, 2, solid(px.CARBON, 2))
    cap = sh.slab("Pad", sh.rounded(24, 24), 0, 2, pad or pressure_pad())
    for side in (-1, 1):
        cap.append(Box("Status", (0, 1, side * 12.5), size=(12, 2, 1),
                       paint=solid(px.CABLE_RED, 4 if down else 1), shading="fullbright"))
    parts.append(Node("Plunger", (0, 2 - (KEY_TRAVEL if down else 0), 0), children=cap))
    return Model(parts)


@spatial
def comparator_surface(face, w, h, where, seed, subtract):
    x, _, z = where.transpose(2, 0, 1)
    if face != "top":
        return px.fill(w, h, px.CERAMIC, 1)
    img = px.fill(w, h, px.CERAMIC, 3)
    img[(abs(x) > 10) | (abs(z) > 12), :3] = px.CERAMIC(4)
    img[(abs(x) > 8) & (abs(z) < 2), :3] = px.CARBON(4)
    img[(abs(x) < 9) & (z > -10) & (z < -4), :3] = px.CARBON(1)
    # A graphite chevron points to the output. The mode mark stays visible without power.
    v = z - 10 + abs(x)
    img[(abs(x) < 6) & (v > -2) & (v <= 0), :3] = px.CARBON(1)
    img[(abs(x) < 4) & ((abs(z) < 1) if subtract else ((abs(z) >= 1) & (abs(z) < 3))), :3] = px.CARBON(1)
    return img


def signal_comparator(level, subtract=False):
    parts = sh.slab("Base", sh.rounded(24, 28), 0, 2, solid(px.CARBON, 2))
    parts += sh.slab("Panel", sh.rounded(22, 26), 2, 3, comparator_surface(subtract))
    for sign in (-1, 1):
        parts.extend([
            Box("Port", (sign * 14, 1, 0), size=(4, 2, 6), paint=solid(px.CARBON, 2)),
            Box("PortLight", (sign * 14, 2.5, 0), size=(4, 1, 2),
                paint=solid(px.SCARLET, 3 if subtract else 1), shading="fullbright"),
            Box("Terminal", (0, 1, 15 * sign), size=(6, 2, 2), paint=cable_skin(5 if level and sign == 1 else 2),
                shading="fullbright"),
        ])
    for i in range(15):
        parts.append(Box("Segment", (i - 7, 3.5, -7), size=(1, 1, 3), shading="fullbright",
                         paint=solid(px.CABLE_RED, 4) if i < level else solid(px.CARBON, 3)))
    parts.append(Box("Light", (0, 3.5, 11.5), size=(6, 1, 1), paint=solid(px.SCARLET, 4 if level else 1),
                     shading="fullbright"))
    return Model(parts)


@painter
def repeater_track(face, w, h, seed, active, phase):
    """A dark rail that fills from the rear toward the output in four sections."""
    img = px.fill(w, h, px.CARBON, 3)
    for j in range(4):
        y = j * 6
        if active != (j < phase):
            px.rect(img, px.CABLE_RED, 4, 0, y, w - 1, y + 4)
        px.rect(img, px.CARBON, 1, 0, y + 5, w - 1, y + 5)
    return img


@painter
def repeater_delay(face, w, h, seed, delay):
    img = px.fill(w, h, px.CARBON, 1)
    for i in range(4):
        x = 3 * i
        colour = px.CERAMIC if i < delay else px.CARBON
        px.rect(img, colour, 5 if i < delay else 3, x, 1, x + 1, 3)
    return img


@painter
def repeater_window(face, w, h, seed, active, phase, locked):
    """Two broad chevrons on a graphite bed. A locked line keeps the front arrow."""
    img = px.fill(w, h, px.CARBON, 2)
    px.border(img, px.CARBON, 0, 0, w - 1, h - 1, 0, 1, 4, 3)
    for i in range(2):
        if i == 0 and locked:
            px.border(img, px.HONEY, 4, 1, 7, 4, 8)
            px.rect(img, px.HONEY, 7, 3, 3, 8, 6)
            px.rect(img, px.CARBON, 1, 5, 4, 6, 5)
            continue
        lit = active != (phase >= 2 + i)
        for x in range(1, w - 1):
            y = 1 + i * 7 + (min(x, w - 1 - x) - 1) * 3 // 4
            px.rect(img, px.CABLE_RED if lit else px.CARBON, 4 if lit else 5, x, y, x, y + 2)
    return img


def signal_repeater(level, delay=1, locked=False, phase=0):
    active = level > 0
    parts = sh.slab("Base", sh.rounded(24, 28), 0, 2, solid(px.CARBON, 2))
    parts += sh.slab("Panel", sh.rounded(22, 26), 2, 3, solid(px.CERAMIC, 3))
    track = {"top": repeater_track(active, phase), "*": solid(px.CARBON, 2)}
    for sign in (-1, 1):
        terminal = active if sign == 1 else active != (phase > 0)
        parts.extend([
            Box("Port", (sign * 14, 1, 0), size=(4, 2, 6), paint=solid(px.CARBON, 2)),
            Box("Lock", (sign * 14, 2.5, 0), size=(4, 1, 2),
                paint=solid(px.HONEY, 7) if locked else solid(px.SCARLET, 1), shading="fullbright"),
            Box("Terminal", (0, 1, 15 * sign), size=(6, 2, 2), paint=cable_skin(5 if terminal else 2),
                shading="fullbright"),
            Box("Rail", (sign * 8.5, 3.5, 0), size=(3, 1, 24), paint=track, shading="fullbright"),
        ])
    parts.append(Box("Arrows", (0, 3.5, 1.5), size=(12, 1, 15), shading="fullbright",
                     paint={"top": repeater_window(active, phase, locked), "*": solid(px.CARBON, 1)}))
    parts.append(Box("Output", (0, 3.5, 11), size=(10, 1, 2), shading="fullbright",
                     paint=solid(px.CABLE_RED, 4) if active else solid(px.CARBON, 2)))
    parts.append(Box("Delay", (0, 3.5, -9.5), size=(12, 1, 5), shading="fullbright",
                     paint={"top": repeater_delay(delay), "*": solid(px.CARBON, 1)}))
    return Model(parts)


def repeater_states():
    # Keep the established state order. Transitions are extra pictures of the same stationary block.
    for locked in (False, True):
        for delay in range(1, 5):
            for level in (0, 15):
                state = f"{'Locked' if locked else 'Delay'}{delay}{'On' if level else 'Off'}"
                yield state, signal_repeater(level, delay, locked), f"delay{delay}"
    for delay in range(1, 5):
        for level, edge in ((0, "Rise"), (15, "Fall")):
            for phase in range(1, 5):
                yield f"{edge}{delay}_{phase}", signal_repeater(level, delay, phase=phase), f"delay{delay}"


def logic_item(name, kind, model, bounds, rest, states, ingredients, hint=None, rotation=None):
    """The hand and belt get an independent still model with a dedicated texture."""
    item = "Signals_" + name
    files = SIGNALS / "Server/Item/Items/Infinite"
    base = "Items/Infinite/Signals/" + name + "_Held"
    model.pack()
    write_report(item, model, px.SIGNALS)
    save_png(render_icon(model, yaw=-30, pitch=40), SIGNALS / f"Common/Icons/ItemsGenerated/{item}.png")
    if kind != 0:
        model.nodes = [Node("Display", (0, 9, 0), rot=quat("x", 26), children=model.nodes)]
    write_small_json(SIGNALS / f"Common/{base}.blockymodel", model.to_json())
    save_png(model.texture, SIGNALS / f"Common/{base}.png")
    write_json(SIGNALS / f"Server/Item/Block/Hitboxes/Infinite/{item}.json", hitbox_json(bounds))
    data = json.loads((files / "Signals_Lamp.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {key: f"signals.items.{item}.{key.lower()}" for key in ("Name", "Description")}
    data.update(Icon=f"Icons/ItemsGenerated/{item}.png", Model=base + ".blockymodel", Texture=base + ".png")
    data["Recipe"]["Input"] = [{"ItemId": k, "Quantity": qty} for k, qty in ingredients]
    data["Recipe"]["OutputQuantity"] = 1
    block_type = data["BlockType"]
    block_type.update(rest, HitboxType=item, BlockEntity={"Components": {"InfiniteSignalLogic": {"Kind": kind}}},
                      State={"Definitions": states})
    if rotation:
        block_type["VariantRotation"] = rotation
    if hint:
        block_type.update(InteractionHint="signals.interactionHints." + hint,
                          Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Switch"}]}})
    write_json(files / f"{item}.json", data)


def plate_states(name, factory, width, moving):
    """Every wiring variant of a plate or torch, at rest and in motion."""
    base = "Blocks/Infinite/Signals/"
    out = SIGNALS / "Common" / base
    states = {}
    for on in (False, True):
        action = "On" if on else "Off"
        pose = name + "_" + action
        arms = cable_ends(width, width, cable_skin(5 if on else 2))
        whole = Model(factory(on).nodes + [box for arm in arms for box in arm])
        whole.pack()
        motion, poses = switch_motion(False, on) if moving else (None, [])
        write_report(pose, whole, px.SIGNALS, poses)
        save_png(whole.texture, out / f"{pose}.png")
        if motion:
            write_json(out / f"{pose}.blockyanim", motion)
        for mask in range(16):
            suffix = f"_{mask}" if mask else ""
            variant = wire_variant(whole, arms, [], mask, 0)
            write_small_json(out / f"{pose + suffix}.blockymodel", variant.to_json())
            state = {"CustomModel": base + pose + suffix + ".blockymodel",
                     "CustomModelTexture": [{"Texture": base + pose + ".png", "Weight": 1}]}
            if on and not moving:
                state["Light"] = {"Color": "#A12"}
            if moving:
                states[action + suffix] = dict(state, CustomModelAnimation=base + pose + ".blockyanim", Looping=False)
            if mask or on:
                states[("High" if on else "Low") + suffix] = state
            else:
                rest = state
    return rest, states


def build_logic():
    seed = _made[0]
    base = "Blocks/Infinite/Signals/"
    out = SIGNALS / "Common" / base
    copper = ("Ingredient_Bar_Copper", 1)
    red = ("Ingredient_Crystal_Red", 1)
    iron = ("Ingredient_Bar_Iron", 1)
    torch = ("Signals_Torch", 1)

    def look(model, texture):
        return {"CustomModel": base + model + ".blockymodel",
                "CustomModelTexture": [{"Texture": base + texture + ".png", "Weight": 1}]}

    for plate, name in ((False, "Torch"), (True, "Pressure_Plate")):
        factory = signal_plate if plate else signal_torch
        rest, states = plate_states(name, factory, 28 if plate else 12, plate)
        bounds = [((-14, 0, -14), (14, 4, 14))] if plate else [((-6, 0, -6), (6, 3, 6)), ((-4, 3, -4), (4, 19, 4))]
        logic_item(name, 3 if plate else 0, factory(False), bounds, rest, states,
                   [iron, red] if plate else [("Ingredient_Stick", 1), red], rotation=None if plate else "Pipe")

    for comparator, name in ((False, "Repeater"), (True, "Comparator")):
        states = {}
        model = signal_comparator(0) if comparator else signal_repeater(0)
        model.pack()
        write_small_json(out / f"{name}.blockymodel", model.to_json())
        options = [(f"{'Subtract' if sub else 'Compare'}{level}", signal_comparator(level, sub),
                    "subtract" if sub else "compare") for sub in (False, True) for level in range(16)] if comparator else list(repeater_states())
        for i, (state, variant, hint) in enumerate(options):
            variant.pack()
            assert model.to_json() == variant.to_json()
            texture = name + "_" + state
            save_png(variant.texture, out / f"{texture}.png")
            info = look(name, texture)
            if i:
                states[state] = dict(info, InteractionHint="signals.interactionHints." + hint)
            else:
                rest = info
        ingredients = [iron, copper, ("Signals_Torch", 2), red] if comparator else [copper, torch, red]
        logic_item(name, 2 if comparator else 1, model, [((-12, 0, -14), (12, 4, 14))],
                   rest, states, ingredients, options[0][2], "All")
    _made[0] = seed


if __name__ == "__main__":
    from infinite_art.wearable_check import check_wearables
    build_api()
    build_kinetic()
    build_circuitry()
    build_signals()
    check_wearables()
