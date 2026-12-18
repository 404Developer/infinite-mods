"""Kinetic freight railway. Run with python tools/art/railway.py."""

import math

import numpy as np

import build as b
from held_rails import held_track
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from infinite_art.render import render_icon

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Railway/"
SIGNS = (-1, 1)
TIES = (-8, 8)
GAUGE = 62
TIE_WIDTH = 88
PIVOT = 16
OUTER = PIVOT + GAUGE / 2
INNER = GAUGE / 2 - PIVOT

# Order matches KineticRail.Kind. An approach from +Z to the points continues
# north by default. The loose bend instead connects the north and east edges.
TRACKS = (
    ("Rail", ()),
    ("Curved_Rail", ()),
    ("Switch_Rail", ("Turn",)),
    ("Powered_Rail", ("Active",)),
    ("Detector_Rail", ("Active",)),
    ("Rail_Stop", ("Load", "Unload", "Waiting", "Active", "Blocked")),
)
RECIPES = {
    "Rail": (8, ("Kinetic_Plate_Iron", 2), ("Wood_Planks", 3)),
    "Curved_Rail": (2, ("Kinetic_Rail", 2)),
    "Crossing_Rail": (1, ("Kinetic_Rail", 2), ("Kinetic_Plate_Iron", 1)),
    "Switch_Rail": (1, ("Kinetic_Rail", 2), ("Kinetic_Cogwheel", 1), ("Kinetic_Contact", 1)),
    "Powered_Rail": (2, ("Kinetic_Rail", 2), ("Kinetic_Plate_Copper", 1), ("Ingredient_Crystal_Red", 1)),
    "Controller_Rail": (2, ("Kinetic_Rail", 2), ("Kinetic_Analog_Lever", 1), ("Kinetic_Plate_Copper", 1)),
    "Detector_Rail": (1, ("Kinetic_Rail", 1), ("Kinetic_Contact", 1)),
    "Rail_Stop": (1, ("Kinetic_Rail", 1), ("Kinetic_Funnel", 1), ("Kinetic_Cogwheel", 1), ("Kinetic_Plate_Bronze", 1)),
    "Cargo_Wagon": (1, ("Kinetic_Shaft", 2), ("Kinetic_Plate_Iron", 2), ("Wood_Planks", 2), ("Kinetic_Cogwheel", 1)),
}


def part(name, pos, size, ramp, *, tone=None, lit=False, **faces):
    return Box(name, pos, size=size, shading="fullbright" if lit else "standard",
               paint={**b.metal(ramp, tone), **faces})


def model(parts):
    """Give the paired castings distinct names and keep all animation pivots unique."""
    body = Model(parts)
    seen = {}
    for node, _, _ in body._walk():
        n = seen.get(node.name, 0)
        seen[node.name] = n + 1
        if n:
            node.name += f"_Copy{n}"
    return body


def grain(w, h, seed, light=False):
    """Oiled wood grain, end checks and worn ridges on each board."""
    x, y = px.grid(w, h)
    tone = (2 if light else 1) + px.tiles(x, y, seed, 6, 1, .58)
    board = px.image(COPPER, tone)
    px.raised(board, COPPER, 0, 0, w - 1, h - 1, 3 if light else 2, 0)
    for i in range(1, h - 1, 3):
        px.glints(board, COPPER, i, seed + i, 9, 3, 3 if light else 2)
        px.put(board, COPPER, 0, 1 if i % 2 else w - 2, i)
    return board


@b.painter
def timber(face, w, h, seed):
    img = grain(w, h, seed)
    # A saw cut at each end, then the pair of countersunk tie bolts.
    if w >= 24 and h >= 6:
        for end in (2, w - 4):
            px.rivet(img, end, h // 2 - 1, STEEL)
        px.rect(img, COPPER, 0, 0, 1, 4, 1)
        px.rect(img, COPPER, 0, w - 6, h - 2, w - 1, h - 2)
    return img


@b.painter
def chair(face, w, h, seed):
    plate = px.fill(w, h, GRAPHITE, 1)
    px.raised(plate, STEEL, 0, 0, w - 1, h - 1, 2, 0)
    px.rivet(plate, w // 2 - 1, h // 2 - 1, BRASS)
    return plate


def sleeper(x, z, length, angle=0):
    # The shallow recess below each tie leaves room for the cast frog at a junction.
    tie = part("Sleeper", (x, 1.0625, z), (length, 1.875, 8), COPPER, tone=1, top=timber())
    tie.rot = quat("y", angle)
    return tie


def clip(x, z, angle=0):
    # Stagger the bracket from the stepped edge of a bend, below the flange.
    height = .875 if angle else 1
    shoe = part("Spike", (x, 2 + height / 2, z), (4, height, 5), BRASS, top=chair())
    shoe.rot = quat("y", angle)
    return shoe


def sleepers(kind):
    if kind == 1:
        # Radiate the timbers from the axle pivot. Wide ends carry the running
        # rail, narrower necks stop short of one another under the pivot plate.
        out = []
        for angle in range(9, 90, 18):
            c, s = math.cos(math.radians(angle)), math.sin(math.radians(angle))

            def at(r):
                return PIVOT - r * c, -PIVOT + r * s

            out.append(sleeper(*at(44), 32, angle))
            x, z = at(21)
            neck = part("Sleeper", (x, 1.0625, z), (14, 1.875, 4), COPPER, tone=1, top=timber())
            neck.rot = quat("y", angle)
            out.append(neck)
            out.extend(clip(*at(r), angle) for r in (OUTER - 5, OUTER + 5))
        out.extend([
            part("Pivot", (4, 1.125, -4), (24, 2.25, 24), GRAPHITE, top=diverter(True)),
            part("Anchor", (14, 2.75, -14), (6, 1, 6), BRASS, top=chair()),
        ])
        return out

    switch = kind == 2
    out = []
    for z in TIES:
        out.append(sleeper(-14, z, 60) if switch else sleeper(0, z, TIE_WIDTH))
        for side in (-1,) if switch else SIGNS:
            out.extend(clip(side * x, z) for x in (GAUGE / 2 - 5, GAUGE / 2 + 5))
    if switch:
        # The east leg's sleepers run across here. Carry the through rail on
        # its own stringer in the gap between them.
        out.append(part("Stringer", (31, 1, 0), (6, 2, 31.75), COPPER, top=timber()))
        out.extend(part("Link", (22.0625, 1.09375, z), (12.125, 2.0625, 4), GRAPHITE, top=chair())
                   for z in TIES)
    if kind == 0:
        out.append(part("TieBar", (0, 1.0625, 0), (12, 1.875, 8), GRAPHITE, top=chair()))
    return out


def distances(kind, x, z, half_gauge=GAUGE / 2):
    """Distance to the running lines. Bend is NE. Turnout diverges from S to E."""
    straight = np.abs(x) - half_gauge
    if kind not in (1, 2):
        return straight, None
    radius = np.hypot(PIVOT - x, PIVOT + z if kind == 1 else PIVOT - z)
    curve = radius - (PIVOT + half_gauge)
    if kind == 1:
        return curve, None
    return np.where(np.abs(curve) < np.abs(straight), curve, straight), (straight, curve)


@b.spatial
def polish(face, w, h, where, seed, kind, turn, half_gauge=GAUGE / 2):
    """A bright running strip with a rolled edge and a dark inner groove."""
    x, z = where[..., 0], where[..., 2]
    d, branch = distances(kind, x, z, half_gauge)
    strips = px.tiles(x, z, seed, 2, 5, .3)
    tones = np.select([d < -1, d > 1, d > 0], [1, 2, 3], default=4) + strips
    img = px.image(STEEL, tones)
    if branch is not None:
        selected = np.abs(branch[int(turn)]) < 2
        img[..., :3] = np.where(selected[..., None], BRASS.map(tones), STEEL.map(tones - 1))
    return img


@b.spatial
def crossing(face, w, h, where, seed, bend, selected, inner=INNER, span=31):
    """A forged diamond with intersecting flangeways and a radiused check rail."""
    x, z = where[..., 0], np.abs(where[..., 2])
    u, v = x - PIVOT, z - PIVOT
    r = np.hypot(u, v)
    tone = 1 + px.tiles(x, z, seed, 4, 2, .45)
    img = px.image(GRAPHITE, tone)

    def paint(mask, ramp, light):
        img[mask, :3] = ramp.map((light + tone - 1)[mask])

    edge = np.minimum.reduce([u, v, span - u, span - v])
    paint((edge < 1) | ((r > inner - 7) & (r < inner - 5)), BRASS, 2)
    paint((edge > 1) & (edge < 2), STEEL, 1)
    inset = 4.5 if span == 31 else 2.5
    bolts = np.hypot(np.abs(u - span / 2) - (span / 2 - inset), np.abs(v - span / 2) - (span / 2 - inset))
    paint(bolts < 2, GRAPHITE, 0)
    paint(bolts < 1.25, BRASS, 3)
    # The adjacent straight rails cross behind the wheel's centre of turn.
    # Keep a flat diamond here for the wheel at either end of the axle.
    for d in (u - inner, v - inner):
        paint(np.abs(d) < 3, GRAPHITE, 0)
        paint(np.abs(d) < 2, STEEL, np.where(d < 0, 3, 2))
    if bend:
        d = r - inner
        paint(np.abs(d) < 3, GRAPHITE, 0)
        paint(np.abs(d) < 2, BRASS if selected else STEEL, np.where(d < 0, 4, 2))
    elif selected:
        paint(np.abs(u - inner) < 2, BRASS, np.where(u < inner, 4, 2))
    # Taper the unused heels into a pair of brass fishplates.
    for a, d in (((u, v), (v, u)) if bend else ((u, v),)):
        toe = (np.abs(d - inner) < 3) & (a > span - 7)
        paint(toe, GRAPHITE, 1)
        paint(toe & (a < span - 2) & (np.abs(d - inner) < 2), BRASS, 2)
        paint(toe & (np.abs(a - (span - 4)) < 1), STEEL, 4)
    return img


def rails(kind, turn, *, half_gauge=GAUGE / 2, frog_span=31, movable_points=False):
    # The common section ends exactly on the cell boundaries. The curve's
    # outer running line has radius 47 or 38. Its inside wheel turns about a
    # pivot *inside* the gauge, over the intersection of the two approaches.
    branch = kind in (1, 2)
    x, z = np.mgrid[-43.5:44, -43.5:44]
    straight = (np.abs(z) < PIVOT) & (kind != 1)
    curve = (x < PIVOT) & ((z > -PIVOT) if kind == 1 else (z < PIVOT)) & branch
    radius = np.hypot(PIVOT - x, PIVOT + z if kind == 1 else PIVOT - z)

    def strip(half):
        through = straight & (np.abs(np.abs(x) - half_gauge) < half)
        diverging = curve & (np.abs(radius - (PIVOT + half_gauge)) < half)
        if movable_points and kind == 2 and half == 2 and not turn:
            # Withdraw the tongue under the straight route. Leave a three-texel
            # flangeway between the rail head and the diverging check rail.
            diverging &= x >= 5 - half_gauge
        return through | diverging

    ramp = {3: COPPER, 4: COBALT, 5: BRASS}.get(kind, GRAPHITE)
    web = b.metal(ramp, 1)
    web["top"] = b.plain(ramp, tone=2)
    cap = b.metal(STEEL, 1)
    cap["top"] = polish(kind, turn, half_gauge)
    # Lift the switch casting 1/16 texel clear of the north branch. Union
    # both paths before meshing to leave one continuous sliding surface.
    lift = .0625 if kind == 2 else 0
    out = sh.slab("Foot", strip(3), 2, 3 + lift, web)
    out.extend(sh.slab("Head", strip(2), 3 + lift, 4 + lift, cap))
    if kind == 2:
        # The north saddle reaches over the next cell. Stagger the casting
        # edges from the integer grid of the brake, sensor or station under it.
        # Deform the shared cuts together, keeping the terminal planes fixed.
        for segment in out:
            x, y, z = segment.pos
            w, h, d = segment.size
            if segment.name.startswith("Foot") and z - d / 2 < -PIVOT:
                y -= lift / 2
                h += lift
            x0, x1 = (v + (.125 if 7 - half_gauge <= v < PIVOT else 0) for v in (x - w / 2, x + w / 2))
            z0, z1 = (v - (.125 if v < -PIVOT else 0) for v in (z - d / 2, z + d / 2))
            segment.pos = ((x0 + x1) / 2, y, (z0 + z1) / 2)
            segment.size = (x1 - x0, h, z1 - z0)
    if branch:
        for sign in (-1,) if kind == 1 else SIGNS:
            bend = kind == 1 or sign == 1
            x = PIVOT + frog_span / 2
            face = crossing(bend, kind == 2 and turn == bend, half_gauge - PIVOT, frog_span)
            out.append(part("Frog", (x, 2.0625, sign * x), (frog_span + .25, 4.125, frog_span + .25),
                            GRAPHITE, top=face))
    return out


def slide(name, start, end, frames):
    keys = [anim._offset(0, start), anim._offset(frames, end)]
    return {"formatVersion": 1, "duration": frames, "holdLastKeyframe": True,
            "nodeAnimations": {name: anim._track(position=keys)}}


@b.painter
def glass(face, w, h, seed, colour):
    img = px.fill(w, h, colour, 2)
    px.raised(img, colour, 0, 0, w - 1, h - 1, colour.top, 1)
    px.put(img, IVORY, 3, 1, 1)
    return img


def lantern(x, colour, enamel):
    """Side-mounted double aspect, outside the wagon's swept width."""
    lens = glass(colour)
    return [
        part("SignalPlinth", (x, 3, 0), (6, 2, 14), STEEL),
        part("SignalSeat", (x, 4.5, 0), (6, 1, 8), BRASS),
        part("SignalPost", (x, 7.5, 0), (4, 5, 4), enamel),
        part("Bezel", (x, 10.5, 0), (6, 1, 6), BRASS),
        part("SignalGlass", (x, 14, 0), (6, 6, 6), colour, lit=True, **{"*": lens}),
        part("Hood", (x, 17.5, 0), (7, 1, 7), enamel),
        part("Finial", (x, 18.5, 0), (4, 1, 3), BRASS),
    ]


@b.painter
def approach(face, w, h, seed):
    img = px.fill(w, h, COBALT, 1)
    for x in range(w):
        y = 1 if x in (1, 2) else 2
        px.rect(img, IVORY, 3, x, y, x, y + 1)
    return img


@b.painter
def diverter(face, w, h, seed, bend, turn=False):
    """Inset quadrant for a loose corner or an illuminated set of points."""
    x, y = px.grid(w, h)
    img = px.image(GRAPHITE, 1 + px.tiles(x, y, seed, 3, 3, .5))
    px.raised(img, STEEL, 0, 0, w - 1, h - 1, 3, 0)
    for u in (2, w - 4):
        for v in (2, h - 4):
            px.rivet(img, u, v, BRASS)
    r = np.hypot(w - x - .5, (y if bend else h - 1 - y) + .5)
    img[np.abs(r - 14) < 5, :3] = GRAPHITE(0)
    img[np.abs(r - 14) < 4, :3] = COBALT(2)
    img[np.abs(r - 14) < 2, :3] = BRASS(3) if bend or turn else STEEL(1)
    if bend:
        for i in (2, 6, 10):
            px.rect(img, IVORY, 2, i, i, i + 1, i + 1)
    else:
        straight = STEEL(1) if turn else TEAL(3)
        img[(np.abs(x - 7.5) < 2) & (y >= 4), :3] = straight
        for d in range(5):
            img[2 + d, 7 - d:9 - d, :3] = straight
            img[2 + d, 7 + d:9 + d, :3] = straight
            img[7 - d:9 - d, w - 3 - d, :3] = BRASS(4) if turn else STEEL(1)
            img[7 + d:9 + d, w - 3 - d, :3] = BRASS(4) if turn else STEEL(1)
    return img


def points(turn, x=-41):
    """Move the handle clear of the wheel flanges and light the selected route."""
    hand = Node("Throw", (x, 5, 3 if turn else -3), children=[
        part("Handle", (0, 3, 0), (2, 6, 2), BRASS),
        part("Grip", (0, 7, 0), (5, 2, 3), RED),
        part("Marker", (0, 8.5, 0), (3, 1, 3), BRASS if turn else TEAL, lit=True),
    ])
    return [
        part("Selector", (0, 2.5, 0), (22, 1, 22), COBALT, top=diverter(False, turn), lit=True),
        part("Approach", (0, 2.5, 13.5), (4, 1, 5), COBALT, top=approach()),
        part("Rod", ((x - 8) / 2, 1.5, 0), (-x - 12, 1, 2), STEEL),
        part("Case", (x, 3, 0), (6, 2, 14), COBALT),
        part("Slot", (x, 4.5, 0), (4, 1, 10), GRAPHITE),
        *[part("Runner", (x + d, 5.5, 0), (1, 1, 10), BRASS) for d in (-1.5, 1.5)],
        hand,
    ]


@b.painter
def windings(face, w, h, seed):
    img = px.fill(w, h, COPPER, 1)
    for z in range(0, h, 3):
        px.rect(img, COPPER, 3, 0, z, w - 1, z)
        px.rect(img, COPPER, 0, 0, z + 2, w - 1, z + 2)
    return img


@b.painter
def boost(face, w, h, seed, active):
    """Eight-texel repeats. The two rows lead away from the central brake."""
    x, y = px.grid(w, h)
    d = (y - np.floor(np.abs(x - (w - 1) / 2))).astype(int) % 8
    img = px.image(GRAPHITE, np.where(d == 2, 0, 1))
    ramp = TEAL if active else RED
    glow = d < 2
    img[glow, :3] = ramp.map(np.where(d[glow] == 0, ramp.top, 2))
    return img


def controller(state, x, width):
    active = state.endswith("Active")
    reverse = 1 if state.startswith("Reverse") else -1
    ramp = TEAL if active else RED
    if x == 12:
        import compact_rail
        out = compact_rail.lantern(x, ramp, COBALT)
    else:
        out = lantern(x, ramp, COBALT)
    out.append(part("Brake", (0, 2.5, 0), (width, 1, 28), COBALT))
    # Three raised arrows, with their tips pointing toward the selected exit.
    step = width // 3
    for z in (-9, 0, 9):
        out.append(part("Plate", (0, 3.5, z - reverse * 2), (step, 1, 3), BRASS))
        for i in range(3):
            out.append(part("Indicator", (0, 3.5, z + reverse * i), (width - step * i, 1, 1),
                            ramp, tone=4 if active else 2, lit=active))
    for sign in SIGNS:
        if x == 12:
            for z in (-8, 0, 8):
                out.append(part("Armature", (sign * 8, 2.5, z), (2, 1, 6), COPPER, top=windings()))
        else:
            out.append(part("Armature", (sign * (width / 2 + 2), 2.5, 0), (4, 1, 26), COPPER, top=windings()))
    return out


def accelerator(active, x=42, winding_width=8):
    out = lantern(x, TEAL if active else RED, RED)
    out.append(part("Brake", (0, 2.5, 0), (16, 1, 28), RED))
    for side in SIGNS:
        for z in (-8, 0, 8):
            out.append(part("Armature", ((8 + winding_width / 2) * side, 2.5, z),
                            (winding_width, 1, 6), COPPER, top=windings()))
        out.append(part("Bus", ((9 + winding_width) * side, 2.5, 0), (2, 1, 26), BRASS, top=chair()))
    for name, s in (("North", -1), ("South", 1)):
        strip = part(name, (0, 3.5, s * 7), (14, 1, 12), GRAPHITE, lit=active, top=boost(active))
        strip.slides = 8 if active else 0
        if s > 0:
            strip.rot = quat("y", 180)
        out.append(strip)
    out.append(part("BrakeShoe", (0, 3.5, 0), (16, 1, 2), BRASS))
    return out


@b.painter
def induction(face, w, h, seed, active):
    """Pressure switch with a square spiral and a contact in its centre."""
    img = px.fill(w, h, COBALT, 0)
    px.raised(img, STEEL, 0, 0, w - 1, h - 1, 3, 1)
    for edge in (2, 4):
        px.raised(img, TEAL if active else COPPER, edge, edge, w - edge - 1, h - edge - 1, 3, 2)
        px.put(img, COBALT, 0, edge + 1, edge)
        px.put(img, TEAL if active else COPPER, 2, edge, edge - 1)
    px.rect(img, TEAL if active else RED, 2, 5, 6, 8, 9)
    px.rivet(img, w // 2 - 1, h // 2 - 1, IVORY)
    return img


def detector(active, x=42):
    out = lantern(x, TEAL if active else BRASS, COBALT)
    out.extend([
        part("Socket", (0, 2.5, 0), (16, 1, 22), COBALT),
        part("Plate", (0, 3.5, 0), (14, 1, 16), COBALT, top=induction(active), lit=active),
    ])
    for z in (-9, 9):
        out.append(part("Strip", (0, 3.5, z), (16, 1, 2), BRASS))
    for x in (-10, 10):
        out.append(part("RailCase", (x, 2.5, 0), (4, 1, 18), GRAPHITE, top=windings()))
    return out


ASPECTS = {
    "Load": (TEAL, (" >   < ", "  > <  ", " >   < ")),
    "Unload": (IVORY, (" <   > ", "<     >", " <   > ")),
    "Waiting": (BRASS, ("  # #  ", "  # #  ", "  # #  ")),
    "Active": (TEAL, (" # # # ", "  # # #", " # # # ")),
    "Blocked": (RED, ("  # #  ", "   #   ", "  # #  ")),
}


@b.painter
def board(face, w, h, seed, state):
    img = px.fill(w, h, GRAPHITE, 0)
    px.inset(img, BRASS, 0, 0, w - 1, h - 1, 1, 3)
    colour, rows = ASPECTS[state]
    for y, row in enumerate(rows):
        for x, cell in enumerate(row):
            if cell != " ":
                u, v = w // 2 - 7 + 2 * x, h // 2 - 1 + y
                px.rect(img, colour, colour.top, u, v, u + 1, v)
    return img


@b.painter
def louvers(face, w, h, seed):
    img = px.fill(w, h, RED, 2)
    px.raised(img, RED, 0, 0, w - 1, h - 1)
    px.vent(img, RED, 1, h // 2 - 4, w - 2, h // 2 + 4, 2)
    for z in (1, h - 3):
        px.rivet(img, w // 2 - 1, z)
    return img


@b.painter
def roof(face, w, h, seed):
    img = px.image(COBALT, 2 + px.tiles(*px.grid(w, h), seed, 3, 2, .3))
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 4, 2)
    for i in (1, h - 3):
        for j in (1, w - 3):
            px.rivet(img, j, i, STEEL)
    for i in range(5, h - 4, 3):
        px.rect(img, COBALT, 0, 2, i, w - 3, i)
    return img


def stop(state, tower=44):
    """Two loading towers. Leave the full gauge and the entire carriage deck clear."""
    lamp = ASPECTS[state][0]
    out = [
        part("Register", (0, 2.5, 0), (22, 1, 16), RED),
        part("Indicator", (0, 3.5, 0), (18, 1, 7), GRAPHITE, lit=True, top=board(state)),
    ]
    for z in SIGNS:
        out.append(part("Scuff", (0, 3.5, z * 6), (20, 1, 2), BRASS, top=chair()))
    rotors = {}
    # A Standard tower can straddle the perpendicular rail beside a switch.
    # Stagger the lip of its plinth clear of that rail's top and side faces.
    lip = .0625 if tower == 36 else 0
    # Keep the wide coach's 40-texel corner guards clear in motion as well as at the stop.
    cap, eave = (8, 9) if tower == 36 else (7, 7.75)
    for s in SIGNS:
        x = tower * s
        out.extend([
            part("Plinth", (x, 3 + lip / 2, 0), (8, 2 + lip, 24 - 2 * lip), STEEL),
            part("Shoe", (x, 5 + lip / 2, 0), (8, 2 - lip, 22), COBALT),
            part("Fillet", (x, 6.5, 0), (8, 1, 20), BRASS),
            part("Pillar", (x, 14, 0), (6, 14, 16), RED, right=louvers(), left=louvers()),
            part("Capital", (x, 21.5, 0), (cap, 1, 20), BRASS),
            part("Lintel", (x, 25, 0), (cap, 6, 18), COBALT,
                 left=board(state), right=board(state)),
            part("Eave", (x, 28.5, 0), (eave, 1, 22), BRASS),
            part("Roof", (x, 30, 0), (cap, 2, 22), COBALT, top=roof()),
        ])
        for end in SIGNS:
            out.extend([
                part("Guide", (x, 9, 9 * end), (4, 4, 2), BRASS),
                part("StopLight", (x, 25, 10 * end), (6, 6, 2), lamp, lit=True,
                     front=glass(lamp), back=glass(lamp)),
                part("Visor", (x, 28.5, 12 * end), (cap, 1, 2), COBALT),
                part("Spindle", (x, 16, 8.5 * end), (6, 8, 1), GRAPHITE),
            ])
            # The winding drum on each face spins with the transfer pulse.
            name = ("Front" if end < 0 else "Rear") + ("West" if s < 0 else "East")
            out.append(sh.standing("Drum", (x, 16, 9 * end), "-Z" if end < 0 else "+Z", [
                *sh.slab("Reel", sh.disc(6), 0, 3, b.metal(BRASS, 2)),
                part("Key", (0, 3.5, 0), (2, 1, 2), STEEL),
                part("Pin", (0, 3.5, 2), (2, 1, 2), COBALT),
            ], spin=name))
            rotors[name] = ("z", s)
    return out, anim.turns(rotors, frames=18) if state == "Active" else None


def track(kind, state="", *, standard=False):
    b._made[0] = (126000 if standard else 72000) + 500 * kind
    if standard:
        import standard_rail
        out = standard_rail.track_bed(kind, state == "Turn")
    else:
        out = sleepers(kind) + rails(kind, state == "Turn")
    motion = None
    if kind == 2:
        out.extend(points(state == "Turn", -35 if standard else -41))
        if state:
            motion = slide("Throw", (0, 0, -6), (0, 0, 0), 6)
    elif kind == 3:
        out.extend(accelerator(state == "Active", 35, 5) if standard else accelerator(state == "Active"))
        if state:
            motion = anim.sliding({name: (-8, 8) for name in ("North", "South")}, {}, frames=12)
    elif kind == 4:
        out.extend(detector(state == "Active", 35 if standard else 42))
        if state:
            motion = slide("Plate", (0, 0, 0), (0, -.75, 0), 4)
    elif kind == 5:
        arch, motion = stop(state or "Load", 36 if standard else 44)
        out.extend(arch)
    elif kind == 10:
        out.extend(controller(state, 35 if standard else 42, 12 if standard else 18))
    elif kind == 6 and standard:
        motion = standard_rail.signal(out, state)
    return model(out), motion


@b.painter
def spokes(face, w, h, seed, offset, width, depth):
    """Steel tyre, recessed cobalt webs, brass spokes and a white timing stripe."""
    x, y = px.grid(w, h)
    u = offset + ((x + .5) / w - .5) * width
    v = ((y + .5) / h - .5) * depth
    r = np.hypot(u, v)
    spoke = np.cos(8 * np.arctan2(u, v))
    img = px.image(STEEL, np.where(u + v < 0, 4, 2))
    img[r < 6.1, :3] = COBALT(2)
    img[r < 5.2, :3] = GRAPHITE(0)
    img[(r < 5.2) & (spoke > -.2), :3] = COPPER(2)
    img[(r < 5.2) & (spoke > .4), :3] = BRASS(4)
    img[(v < -3.5) & (np.abs(u) < 1), :3] = IVORY(3)
    img[r < 3, :3] = COBALT(1)
    return img


def axle(standard=False):
    """One paired drum casting. The inner guide and tyre match the bogie profile."""
    import rail_fittings as fit
    import standard_bogies as running
    import standard_rail
    b._made[0] = 75500
    t = standard_rail.HALF_GAUGE if standard else fit.TREAD_CENTER
    for radius, profile in ((8, running.GUIDE), (7, running.TYRE)):
        assert all(math.hypot(end, half) <= radius for end, half in profile)
    out = [part("Axle", (0, 0, 0), (2 * t - 9, 3, 3), STEEL)]
    for s in SIGNS:
        out.append(sh.standing("Wheel", (0, 0, 0), "-X" if s < 0 else "+X", [
            *fit.wheel_band("Lip", t - 4.5, t - 2.5, running.GUIDE),
            *fit.wheel_band("Tread", t - 2.5, t + 2.5, running.TYRE, spokes=spokes),
            part("Hub", (0, t + 3.5, 0), (4, 2, 4), BRASS, top=running.hub()),
            part("Counterweight", (0, t + 3.5, 4), (6, 2, 2), RED),
            part("Crankpin", (0, t + 3.5, -3), (2, 2, 2), IVORY),
        ]))
    return out


@b.painter
def enamel(face, w, h, seed):
    img = px.image(RED, 2 + px.tiles(*px.grid(w, h), seed, 3, 2, .35))
    px.raised(img, RED, 0, 0, w - 1, h - 1)
    for x in (1, w - 3):
        px.rivet(img, x, 1)
    px.rect(img, RED, 1, 5, 2, w - 6, 2)
    px.rect(img, RED, 3, 5, 1, w - 6, 1)
    px.rect(img, BRASS, 1, w // 2 - 2, 0, w // 2 + 1, 3)
    px.rivet(img, w // 2 - 1, 1)
    return img


def boards(w, h, seed):
    img = grain(w, h, seed, True)
    for y in range(0, h, 4):
        px.rect(img, COPPER, 0, 0, y, w - 1, y)
        for x in (1, w - 2):
            px.put(img, STEEL, 1, x, y + 2)
    return img


@b.painter
def planking(face, w, h, seed):
    return boards(w, h, seed)


@b.painter
def crate_side(face, w, h, seed):
    img = boards(w, h, seed)
    px.raised(img, COPPER, 0, 0, w - 1, h - 1)
    for x in range(1, w - 1):
        y = 1 + (h - 3) * x // (w - 1)
        px.rect(img, COPPER, 3, x, y - 1, x, y)
        px.put(img, COPPER, 0, x, y + 1)
    for x in (2, w - 4):
        px.rect(img, BRASS, 1, x, 0, x + 1, h - 1)
        px.rect(img, BRASS, 3, x, 0, x, h - 1)
        px.rivet(img, x, 1, STEEL)
    return img


@b.painter
def waybill(face, w, h, seed):
    img = px.fill(w, h, IVORY, 2)
    px.raised(img, IVORY, 0, 0, w - 1, h - 1)
    for x in (1, 3, 4):
        px.rect(img, STEEL, 1, x, 2, x, h - 2 - (x % 2))
    px.rivet(img, w - 3, 1, RED)
    return img


@b.painter
def cargo_deck(face, w, h, seed):
    """Two recessed anchor channels with brass tie-down rings in the timber."""
    img = boards(w, h, seed)
    for x in (4, w - 8):
        px.rect(img, GRAPHITE, 0, x, 1, x + 3, h - 2)
        px.raised(img, STEEL, x, 1, x + 3, h - 2, 3, 1)
        for y in (3, h // 2 - 1, h - 5):
            px.rivet(img, x + 1, y, BRASS)
    for i in range(4):
        for x in (w // 2 - 7 + i, w // 2 + 5 - i):
            px.rect(img, IVORY, 2, x, h // 2 - 4 + i, x + 1, h // 2 - 3 + i)
            px.rect(img, IVORY, 3, x, h // 2 + 2 - i, x + 1, h // 2 + 3 - i)
    return img


@b.painter
def caution(face, w, h, seed):
    x, y = px.grid(w, h)
    stripe = (x + y) % 6 < 3
    img = px.image(GRAPHITE, np.where(y == 0, 2, 0))
    img[stripe, :3] = BRASS.map(np.where(y[stripe] == 0, 4, 2))
    for u in (1, w - 3):
        px.rivet(img, u, 0, STEEL)
    return img


def wagon(loaded=False, *, standard=False):
    """Freight casting with a flush mounting deck and paired lashed crates."""
    import rail_fittings as fit
    import standard_bogies as running
    out = running.frame(False, standard)
    b._made[0] = 75000
    for piece in out:
        if piece.name == "CartBed":
            piece.name = "CargoBed"
            piece.paint["top"] = cargo_deck()
        elif piece.name == "Buffer":
            piece.paint = {**b.metal(COBALT), "front": fit.beam_face(COBALT), "back": fit.beam_face(COBALT)}
        elif piece.name == "Sill":
            piece.paint = {**b.metal(COBALT), "front": caution(), "back": caution()}
        elif piece.name == "Bolster" or piece.name.startswith("Saddle_"):
            piece.paint = b.metal(COBALT)
        elif piece.name == "RubRail":
            piece.paint = {**b.metal(BRASS), "left": caution(), "right": caution()}
    if loaded:
        # The frame sits eight texels above the rail base. The bands and
        # manifest top out at forty, flush with the loaded contact shape.
        half = 12 if standard else 16
        for side in SIGNS:
            x = side * half
            out.append(part("Crate", (x, 25.5, 0), (2 * half - 2, 11, 22), COPPER,
                            top=planking(), **{"*": crate_side()}))
            for edge in SIGNS:
                strap = x + edge * (half - 5)
                out.append(part("Band", (strap, 31.5, 0), (2, 1, 24), BRASS))
                for end in SIGNS:
                    out.append(part("Buckle", (strap, 25.5, end * 11.5), (2, 11, 1), BRASS,
                                    front=chair(), back=chair()))
        out.append(part("Bill", (half, 31.5, 1), (10, 1, 8), IVORY, top=waybill()))
    return out


def assembled(loaded=False, *, standard=True):
    parts = wagon(loaded, standard=standard)
    for name, z in (("Forward", 8), ("Aft", -8)):
        parts.append(Node(name, (0, 3, z), children=axle(standard)))
    return model([Node("Wagon", (0, 8, 0), children=parts)])


def surfaces(kind, body):
    """The two through sleepers and the control plate occupy the track cell.

    A hitbox crossing an edge claims the neighbouring block. Leave the rail
    overhang and side equipment visual so adjacent bends and containers fit.
    """
    boxes = [((-16, 0, -16), (16, 2, 16))]
    if kind in (6, 7):
        return boxes  # Signal and assembler supply their own control plates.
    for box, rotation, origin in body._boxes():
        if box.name.startswith(("Approach", "Pivot", "Anchor", "Selector", "Brake", "Armature",
                                "North", "South", "Plate", "Socket", "Strip", "RailCase",
                                "Register", "Indicator", "Scuff")):
            half = np.abs(rotation) @ (np.asarray(box.extent) / 2)
            low = np.maximum(origin - half, [-16, 2, -16])
            high = np.minimum(origin + half, [16, 32, 16])
            if np.all(high > low + .001):
                boxes.append((tuple(np.round(low, 3)), tuple(np.round(high, 3))))
    return boxes


def check(name, body, poses=(), *, palette=px.KINETIC):
    body.pack()
    b.write_report(name, body, palette, poses)
    assert sh.count_nodes(body.nodes) <= 143


def recipe(recipes, name):
    if name == "Standard_Rail":
        return 8, ("Kinetic_Plate_Iron", 3), ("Wood_Planks", 4), ("Kinetic_Plate_Bronze", 1)
    if name == "Wide_Rail":
        return 8, ("Kinetic_Plate_Iron", 4), ("Wood_Planks", 6), ("Kinetic_Plate_Bronze", 1)
    prefix, _, base = name.partition("_")
    if prefix not in ("Standard", "Wide"):
        return recipes[name]
    count, *parts = recipes[base]
    return (count, *((f"Kinetic_{prefix}_Rail" if item == "Kinetic_Rail" else item, n) for item, n in parts))


def item(name, body, pitch, yaw, recipes=RECIPES, *, is_track=False):
    key = "Kinetic_" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(body, pitch=pitch, yaw=yaw), COMMON / icon)
    count, *ingredients = recipe(recipes, name)
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block",
        **(held_track(key, body) if is_track else b.held_item(b.KINETIC, key, body, miniature=True, center_height=True)),
        "Categories": ["Infinite.Logistics"],
        "Recipe": {
            "Input": [{("ResourceTypeId" if part == "Wood_Planks" else "ItemId"): part, "Quantity": n}
                      for part, n in ingredients],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def skin(base):
    return [{"Texture": base + ".png", "Weight": 1}]


def save_track(kind, name, states, *, wide=False, standard=False):
    definitions = {}
    if standard:
        from functools import partial
        import standard_rail
        make, profile = partial(track, standard=True), standard_rail.surfaces
        if kind in (0, 1):
            from rail_bends import standard_sweeps
            definitions.update(standard_sweeps(name))
        name = "Standard_" + name
    elif wide:
        make, profile = track, surfaces
        name = "Wide_" + name
    else:
        import compact_rail
        make, profile = compact_rail.track, compact_rail.surfaces
    palette = px.KINETIC
    recipes = RECIPES
    if kind == 6:
        import rail_fittings
        palette += (px.EMERALD, px.AMBER)
        recipes = rail_fittings.RECIPES
    key = "Kinetic_" + name
    base = FOLDER + name
    if kind == 9:
        from rail_junctions import crossing
        idle = crossing(standard, wide)
    else:
        idle, _ = make(kind)
    check(key, idle, palette=palette)
    lo, hi = idle.bounds()
    depth = 48 if kind in (1, 2, 9) else 16
    assert np.all(lo >= np.array([-48, 0, -depth]) - .001) and np.all(hi <= np.array([48, 32, depth]) + .001)
    mesh = idle.to_json()
    b.write_small_json(COMMON / (base + ".blockymodel"), mesh)
    save_png(idle.texture, COMMON / (base + ".png"))
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(profile(kind, idle)))
    for state in states:
        path = base + "_" + state
        if state == "Load":
            definitions[state] = {"CustomModelTexture": skin(base)}
            continue
        body, motion = make(kind, state)
        poses = []
        if motion:
            targets = motion["nodeAnimations"]
            assert all(body.find(name) for name in targets)
            if kind == 2:
                poses = [{"Throw": (0, 0, z)} for z in (-6, -3)]
            elif kind == 4:
                poses = [{"Plate": (0, -.75, 0)}]
            elif kind == 5:
                poses = [{node: quat("z", angle) for node in targets} for angle in (30, 45, 90)]
            elif kind == 6:
                poses = list(rail_fittings.poses(body, motion))
        check(key + "_" + state, body, poses, palette=palette)
        variant = {"CustomModelTexture": skin(path)}
        save_png(body.texture, COMMON / (path + ".png"))
        if body.to_json() != mesh:
            b.write_small_json(COMMON / (path + ".blockymodel"), body.to_json())
            variant["CustomModel"] = path + ".blockymodel"
        if motion:
            b.write_small_json(COMMON / (path + ".blockyanim"), motion)
            variant.update(CustomModelAnimation=path + ".blockyanim", CustomModelAnimationSpeed=1,
                           Looping=not motion["holdLastKeyframe"])
        definitions[state] = variant
    if kind == 9:
        path = base + "_Junction"
        body = crossing(standard, wide, junction=True)
        check(key + "_Junction", body, palette=palette)
        b.write_small_json(COMMON / (path + ".blockymodel"), body.to_json())
        save_png(body.texture, COMMON / (path + ".png"))
        definitions["Junction"] = {"CustomModel": path + ".blockymodel", "CustomModelTexture": skin(path)}
    if kind == 2:
        from rail_junctions import handed
        handed(COMMON, ITEMS, key, base, definitions)
    data = item(name, idle, {5: 27, 6: 26}.get(kind, 46), -30 if kind != 1 else 36, recipes, is_track=True)
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
        "CustomModel": base + ".blockymodel", "CustomModelTexture": skin(base),
        "HitboxType": key, "InteractionHitboxType": key,
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#B21E1E" if kind == 5 else "#8C8F94",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": {"KineticRail": {"Kind": kind}}},
        "InteractionHint": "kinetic.interactionHints.railSignal" if kind == 6 else "kinetic.interactionHints.rail",
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticRailUse"}]}},
    }
    if standard:
        block["BlockEntity"]["Components"]["KineticRail"]["Standard"] = True
    elif wide:
        block["BlockEntity"]["Components"]["KineticRail"]["Wide"] = True
    if definitions:
        block["State"] = {"Definitions": definitions}
    data["BlockType"] = block
    write_json(ITEMS / f"Items/Infinite/{key}.json", data)


def save_wagon():
    sample = assembled()
    poses = [{name: quat("x", a) for name in ("Forward", "Aft")} for a in (15, 30, 45, 90)]
    check("Kinetic_Cargo_Wagon", sample, poses)
    data = item("Cargo_Wagon", sample, 26, 35)
    data["MaxStack"] = 16
    write_json(ITEMS / "Items/Infinite/Kinetic_Cargo_Wagon.json", data)
    import compact_rail
    # The same paid wagon renders at the gauge of the hosting track.
    save_vehicle("Cargo_Wagon_Empty", compact_rail.wagon(), data)
    save_vehicle("Cargo_Wagon_Loaded", compact_rail.wagon(True), data)
    save_vehicle("Rail_Wheel", compact_rail.axle(), data)
    for prefix, standard in (("Standard_", True), ("Wide_", False)):
        save_vehicle(prefix + "Cargo_Wagon_Empty", wagon(standard=standard), data)
        save_vehicle(prefix + "Cargo_Wagon_Loaded", wagon(True, standard=standard), data)
        save_vehicle(prefix + "Rail_Wheel", axle(standard), data)


def save_vehicle(name, parts, data):
    key = "Kinetic_" + name
    body = model(parts)
    check(key, body)
    write_json(ITEMS / f"Items/Infinite/{key}.json", {
        "TranslationProperties": {"Name": data["TranslationProperties"]["Name"]},
        "Variant": True, "Icon": data["Icon"],
        **b.held_item(b.KINETIC, key, body),
        "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
    })


def build_railway():
    seed = b._made[0]
    try:
        for kind, (name, states) in enumerate(TRACKS):
            save_track(kind, name, states, wide=False)
            save_track(kind, name, states, wide=True)
        for wide in (False, True):
            save_track(9, "Crossing_Rail", (), wide=wide)
            save_track(10, "Controller_Rail", ("Active", "Reverse", "ReverseActive"), wide=wide)
        save_wagon()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_railway()
