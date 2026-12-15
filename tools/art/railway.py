"""Kinetic miniature freight railway. Run with python tools/art/railway.py."""

import math

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from infinite_art.render import render_icon

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Railway/"
SIGNS = (-1, 1)
TIES = (-12, -4, 4, 12)
GAUGE = 10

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
    "Switch_Rail": (1, ("Kinetic_Rail", 2), ("Kinetic_Cogwheel", 1), ("Kinetic_Contact", 1)),
    "Powered_Rail": (2, ("Kinetic_Rail", 2), ("Kinetic_Plate_Copper", 1), ("Ingredient_Crystal_Red", 1)),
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
    return grain(w, h, seed)


@b.painter
def chair(face, w, h, seed):
    plate = px.fill(w, h, GRAPHITE, 0)
    px.rivet(plate, 0, 0, BRASS)
    return plate


def sleeper(x, z, length, angle=0):
    tie = part("Sleeper", (x, 1, z), (length, 2, 4), COPPER, tone=1, top=timber())
    tie.rot = quat("y", angle)
    return tie


def clip(x, z):
    return part("Spike", (x, 2.5, z), (2, 1, 2), BRASS, top=chair())


def sleepers(kind):
    if kind == 1:
        # Halved joint under the tight inner curve. Short outrigger sleepers
        # brace the outside rail halfway between the three through timbers.
        out = [sleeper(0, -12, 22), sleeper(12, .5, 21, 90), clip(-8, -12), clip(12, 8)]
        for degrees, length in ((22.5, 6), (45, 16), (67.5, 6)):
            a = math.radians(degrees)
            c, s = math.cos(a), math.sin(a)
            radius = 27 - length / 2
            out.append(sleeper(16 - c * radius, -16 + s * radius, length, degrees))
            out.append(clip(16 - c * 25, -16 + s * 25))
        return out
    out = [sleeper(0, z, 22) for z in TIES]
    for z in TIES:
        for side in SIGNS:
            if kind == 2 and side == 1:
                continue
            out.append(clip(side * 8, z))
    if kind == 2:
        out.append(sleeper(13, 0, 22, 90))
        out.extend(clip(13, z) for z in (-8, 9))
    return out


def distances(kind, x, z):
    """Signed lateral distance to each rail, in a common grid at every seam."""
    straight = np.abs(x) - GAUGE / 2
    radius = np.hypot(16 - x, 16 + z if kind == 1 else 16 - z)
    curve = np.abs(radius - 16) - GAUGE / 2
    if kind == 1:
        return curve, None
    if kind == 2:
        return np.where(np.abs(curve) < np.abs(straight), curve, straight), (straight, curve)
    return straight, None


@b.spatial
def polish(face, w, h, where, seed, kind, turn):
    """One continuous highlight around the bend. Brass marks the selected route."""
    x, z = where[..., 0], where[..., 2]
    d, branch = distances(kind, x, z)
    strips = px.tiles(x, z, seed, 2, 5, .38)
    tones = np.select([d < -1, d > 0], [1, 2], default=4) + strips
    img = px.image(STEEL, tones)
    if branch is not None:
        selected = on_head(branch[int(turn)])
        img[..., :3] = np.where(selected[..., None], BRASS.map(tones), STEEL.map(tones - 2))
    return img


def on_head(d):
    # The inner wheel of a rigid pair runs a little wide at a bend. Extend
    # the inner lip by one texel on every section, including the approaches.
    return (d > -2) & (d < 1)


def rails(kind, turn):
    x, z = np.mgrid[-15.5:16, -15.5:16]
    d, branch = distances(kind, x, z)
    head = on_head(d) if branch is None else on_head(branch[0]) | on_head(branch[1])
    ramp = {3: COPPER, 4: COBALT, 5: BRASS}.get(kind, GRAPHITE)
    web = b.metal(ramp, 1)
    web["top"] = b.plain(ramp, tone=2)
    cap = b.metal(STEEL, 1)
    cap["top"] = polish(kind, turn)
    # Union before tessellating, so a crossing gets one frog and never
    # overlapping top faces. The rolling surface is at y=4.
    return sh.slab("Foot", np.abs(d) < 2, 2, 3, web) + sh.slab("Head", head, 3, 4, cap)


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
        part("SignalPlinth", (x, 1, 0), (4, 2, 4), STEEL),
        part("SignalSeat", (x, 2.5, 0), (4, 1, 6), BRASS),
        part("SignalPost", (x, 5, 0), (2, 4, 2), enamel),
        part("Bezel", (x, 7.5, 0), (4, 1, 4), BRASS),
        part("SignalGlass", (x, 10, 0), (4, 4, 4), colour, lit=True, **{"*": lens}),
        part("Hood", (x, 12.5, 0), (4, 1, 5), enamel),
        part("Finial", (x, 13.5, 0), (2, 1, 3), BRASS),
    ]


@b.painter
def approach(face, w, h, seed):
    img = px.fill(w, h, COBALT, 1)
    for x in range(w):
        y = 1 if x in (1, 2) else 2
        px.rect(img, IVORY, 3, x, y, x, y + 1)
    return img


def points(turn):
    """Throw the red lever in the slot and change the illuminated branch."""
    hand = Node("Throw", (-12, 4, 3 if turn else -3), children=[
        part("Handle", (0, 3, 0), (2, 6, 2), BRASS),
        part("Grip", (0, 7, 0), (4, 2, 3), RED),
        part("Marker", (0, 8.5, 0), (2, 1, 3), BRASS if turn else TEAL, lit=True),
    ])
    return [
        part("Approach", (0, 2.5, 12.5), (4, 1, 5), COBALT, top=approach()),
        part("Case", (-12, 2.5, 0), (4, 1, 12), COBALT),
        part("Slot", (-12, 3.5, 0), (4, 1, 10), GRAPHITE),
        *[part("Runner", (x, 4.5, 0), (1, 1, 10), BRASS) for x in (-13.5, -10.5)],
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


def accelerator(active):
    out = lantern(12, TEAL if active else RED, RED)
    out.append(part("Brake", (0, 2.5, 0), (6, 1, 28), RED))
    for x in (-8, 8):
        for z in (-8, 0, 8):
            out.append(part("Armature", (x, 2.5, z), (2, 1, 6), COPPER, top=windings()))
    for name, s in (("North", -1), ("South", 1)):
        strip = part(name, (0, 3.5, s * 7), (6, 1, 12), GRAPHITE, lit=active, top=boost(active))
        strip.slides = 8 if active else 0
        if s > 0:
            strip.rot = quat("y", 180)
        out.append(strip)
    out.append(part("BrakeShoe", (0, 3.5, 0), (6, 1, 2), BRASS))
    return out


@b.painter
def induction(face, w, h, seed, active):
    """Pressure switch with a square spiral and a contact in its centre."""
    img = px.fill(w, h, COBALT, 1)
    px.raised(img, TEAL if active else BRASS, 0, 0, w - 1, h - 1, 3, 2)
    px.rect(img, TEAL if active else RED, 2, 2, 2, w - 3, h - 3)
    px.rivet(img, w // 2 - 1, h // 2 - 1, IVORY)
    return img


def detector(active):
    out = lantern(12, TEAL if active else BRASS, COBALT)
    out.extend([
        part("Socket", (0, 2.5, 0), (4, 1, 16), COBALT),
        part("Plate", (0, 3.5, 0), (6, 1, 12), COBALT, top=induction(active), lit=active),
    ])
    for z in (-7, 7):
        out.append(part("Strip", (0, 3.5, z), (6, 1, 2), BRASS))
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


@b.spatial
def roof(face, w, h, where, seed):
    x, z = where[..., 0], where[..., 2]
    img = px.image(COBALT, 2 + px.tiles(x, z, seed, 3, 2, .3))
    trim = (np.abs(x) >= 11) | (np.abs(z) >= 4)
    img[trim, :3] = BRASS.map(np.where(z[trim] < 0, 4, 2))
    rivet = (np.abs(np.abs(x) - 9) < 1) & (np.abs(np.abs(z) - 2) < 1)
    img[rivet, :3] = BRASS.map(np.where(z[rivet] % 2 < 1, 4, 1))
    return img


def stop(state):
    """A pass-through dock. Leave 20 clear across and 26 up to the lintel."""
    lamp = ASPECTS[state][0]
    out = []
    for s in SIGNS:
        x = 12 * s
        out.extend([
            part("Plinth", (12.5 * s, 1, 0), (3, 2, 14), STEEL),
            part("Shoe", (x, 3, 0), (4, 2, 14), COBALT),
            part("Fillet", (x, 4.5, 0), (4, 1, 12), BRASS),
            part("Pillar", (x, 14, 0), (4, 18, 8), RED, right=louvers(), left=louvers()),
            part("Capital", (x, 24, 0), (4, 2, 10), COBALT),
            part("Collar", (x, 25.5, 0), (4, 1, 12), BRASS),
        ])
        for end in SIGNS:
            out.extend([
                part("Guide", (x, 10, 4.5 * end), (2, 10, 1), BRASS),
                part("Headstock", (x, 16, 5 * end), (4, 2, 2), COBALT),
                part("StopLight", (x, 19, 5 * end), (4, 4, 2), lamp, lit=True, **{"*": glass(lamp)}),
                part("Visor", (x, 22, 5.5 * end), (4, 2, 3), COBALT),
            ])
    out.extend([
        *sh.slab("Girder", sh.rounded(28, 10), 26, 27, b.metal(BRASS, 2)),
        *sh.slab("Lintel", sh.rounded(28, 10), 27, 31, b.metal(RED)),
        *sh.slab("Roof", sh.rounded(26, 10), 31, 32, {**b.metal(COBALT, 1), "top": roof()}),
    ])
    rotors = {}
    for z in SIGNS:
        out.append(part("Indicator", (0, 29.5, 6.5 * z), (16, 5, 3), GRAPHITE, lit=True,
                        front=board(state), back=board(state)))
        for x in SIGNS:
            name = ("Front" if z < 0 else "Rear") + ("West" if x < 0 else "East")
            # These little winches are keyed to the transfer pulse, facing both approaches.
            out.append(sh.standing("Drum", (11 * x, 29, 5 * z), "-Z" if z < 0 else "+Z", [
                *sh.slab("Reel", sh.disc(4), 0, 2, b.metal(BRASS, 2)),
                part("Key", (0, 2.5, 0), (2, 1, 2), STEEL),
                part("Pin", (0, 2.5, 1.5), (2, 1, 1), COBALT),
            ], spin=name))
            rotors[name] = ("z", x)
    return out, anim.turns(rotors, frames=18) if state == "Active" else None


def track(kind, state=""):
    b._made[0] = 72000 + 500 * kind
    out = sleepers(kind) + rails(kind, state == "Turn")
    motion = None
    if kind == 2:
        out.extend(points(state == "Turn"))
        if state:
            motion = slide("Throw", (0, 0, -6), (0, 0, 0), 6)
    elif kind == 3:
        out.extend(accelerator(state == "Active"))
        if state:
            motion = anim.sliding({name: (-8, 8) for name in ("North", "South")}, {}, frames=12)
    elif kind == 4:
        out.extend(detector(state == "Active"))
        if state:
            motion = slide("Plate", (0, 0, 0), (0, -.75, 0), 4)
    elif kind == 5:
        arch, motion = stop(state or "Load")
        out.extend(arch)
    return model(out), motion


@b.painter
def spokes(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 1)
    for i in range(4):
        px.put(img, RED, 3, i, i)
        px.put(img, RED, 2, i, 3 - i)
    return img


def axle():
    """Axis along X, at the origin. Travel turns both wheels together."""
    b._made[0] = 75500
    out = [part("Axle", (0, 0, 0), (7, 2, 2), STEEL)]
    for s in SIGNS:
        out.append(sh.standing("Wheel", (0, 0, 0), "-X" if s < 0 else "+X", [
            *sh.slab("Tread", sh.rounded(8, 8, (3, 1, 1)), 3.5, 5.5, b.metal(STEEL, 1)),
            part("Spokes", (0, 6, 0), (4, 1, 4), GRAPHITE, top=spokes()),
            *[part("Rim", (0, 6, z), (2, 1, 1), RED) for z in (-2.5, 2.5)],
            *[part("Rim", (x, 6, 0), (1, 1, 2), RED) for x in (-2.5, 2.5)],
            part("Hub", (0, 7, 0), (2, 1, 2), BRASS),
            part("Counterweight", (1.5, 7, 0), (1, 1, 2), RED),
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


def wagon(loaded=False):
    """Stay within |x| + |z| <= 16 so coupled cars can round adjacent bends."""
    b._made[0] = 75000
    out = [
        part("Frame", (0, 3.5, 0), (5, 3, 20), GRAPHITE),
        *sh.slab("Deck", sh.rounded(16, 20, (3, 2, 1)), 5, 7, b.metal(COBALT, 2)),
        part("Floor", (0, 7.5, 0), (12, 1, 14), COPPER, top=planking()),
    ]
    for s in SIGNS:
        out.extend([
            part("Buffer", (0, 3.5, 10.5 * s), (6, 3, 1), COBALT),
            part("Hitch", (0, 3.5, 11.5 * s), (3, 2, 1), STEEL),
            part("Side", (7 * s, 9, 0), (2, 4, 14), RED, left=enamel(), right=enamel()),
            part("End", (0, 9, 9 * s), (10, 4, 2), RED, front=enamel(), back=enamel()),
            part("SideTrim", (7 * s, 11.5, 0), (2, 1, 14), BRASS),
            part("EndTrim", (0, 11.5, 9 * s), (10, 1, 2), BRASS),
            part("Ledge", (0, 7.5, 7.5 * s), (10, 1, 1), BRASS),
            # The square bearing surrounds the shaft through its full revolution.
            part("BearingFoot", (0, -2, 6 * s), (6, 1, 5), STEEL),
            part("BearingCap", (0, 2, 6 * s), (6, 1, 5), STEEL),
            *[part("Bearing", (0, 0, 6 * s + k), (6, 3, 1), STEEL) for k in (-2, 2)],
        ])
        for x in SIGNS:
            lamp = IVORY if s < 0 else RED
            out.extend([
                part("Strap", (6 * x, 9.5, 7.5 * s), (2, 5, 1), BRASS),
                part("Headlight", (3 * x, 7.5, 10.5 * s), (2, 3, 1), lamp, lit=True,
                     front=glass(lamp), back=glass(lamp)),
            ])
    if loaded:
        out.extend([
            part("Crate", (0, 12, 0), (12, 8, 14), COPPER, top=planking(), **{"*": crate_side()}),
            part("Bill", (0, 16.5, 1), (8, 1, 6), IVORY, top=waybill()),
            *[part("Band", (s * 5, 16.5, 0), (2, 1, 14), BRASS) for s in SIGNS],
        ])
    return out


def assembled(loaded=False):
    parts = wagon(loaded)
    for name, z in (("Forward", -6), ("Aft", 6)):
        parts.append(Node(name, (0, 0, z), children=axle()))
    return model([Node("Wagon", (0, 4, 0), children=parts)])


def surfaces(kind, body):
    """Follow both branches through the frog, leaving the outer corners open.

    Moving controls have one fixed envelope throughout their stroke. The arch
    is hollow all the way through, even when its hoists are working.
    """
    boxes = []
    for box, rotation, origin in body._boxes():
        if box.name.startswith(("Sleeper", "Spike", "Foot_", "Head_", "Armature", "Approach")):
            half = np.abs(rotation) @ (np.asarray(box.extent) / 2)
            boxes.append((tuple(np.round(origin - half, 3)), tuple(np.round(origin + half, 3))))
    if kind == 2:
        boxes.extend([
            ((-14, 2, -6), (-10, 5, 6)), ((-13, 5, -4), (-11, 10, 4)),
            ((-14, 10, -4.5), (-10, 13, 4.5)),
        ])
    if kind in (3, 4):
        depth = 14 if kind == 3 else 8
        boxes.extend([
            ((-3, 2, -depth), (3, 4, depth)), ((10, 0, -2), (14, 2, 2)),
            ((10, 2, -3), (14, 3, 3)), ((11, 3, -1), (13, 7, 1)),
            ((10, 7, -2.5), (14, 14, 2.5)),
        ])
    if kind == 5:
        for x in (-12, 12):
            boxes.extend([
                ((x - 2, 0, -7), (x + 2, 5, 7)), ((x - 2, 5, -5), (x + 2, 15, 5)),
                ((x - 2, 15, -7), (x + 2, 23, 7)), ((x - 2, 23, -6), (x + 2, 26, 6)),
            ])
        boxes.extend([((-14, 26, -5), (14, 32, 5)), ((-13, 27, -8), (13, 32, 8))])
    return boxes


def check(name, body, poses=()):
    body.pack()
    b.write_report(name, body, px.KINETIC, poses)
    assert sh.count_nodes(body.nodes) <= 143


def item(name, body, pitch, yaw):
    key = "Kinetic_" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(body, pitch=pitch, yaw=yaw), COMMON / icon)
    count, *ingredients = RECIPES[name]
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block",
        **b.held_item(b.KINETIC, key, body, miniature=True, center_height=True),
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


def save_track(kind, name, states):
    key = "Kinetic_" + name
    base = FOLDER + name
    idle, _ = track(kind)
    check(key, idle)
    lo, hi = idle.bounds()
    assert np.all(lo >= np.array([-16, 0, -16]) - .001) and np.all(hi <= np.array([16, 32, 16]) + .001)
    mesh = idle.to_json()
    b.write_small_json(COMMON / (base + ".blockymodel"), mesh)
    save_png(idle.texture, COMMON / (base + ".png"))
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(surfaces(kind, idle)))
    definitions = {}
    for state in states:
        path = base + "_" + state
        if state == "Load":
            definitions[state] = {"CustomModelTexture": skin(base)}
            continue
        body, motion = track(kind, state)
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
        check(key + "_" + state, body, poses)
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
    data = item(name, idle, 27 if kind == 5 else 46, -30 if kind != 1 else 36)
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
        "CustomModel": base + ".blockymodel", "CustomModelTexture": skin(base),
        "HitboxType": key, "InteractionHitboxType": key,
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#B21E1E" if kind == 5 else "#8C8F94",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": {"KineticRail": {"Kind": kind}}},
        "InteractionHint": "kinetic.interactionHints.rail",
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticRailUse"}]}},
    }
    if definitions:
        block["State"] = {"Definitions": definitions}
    data["BlockType"] = block
    write_json(ITEMS / f"Items/Infinite/{key}.json", data)


def save_wagon():
    sample = assembled()
    poses = [{name: quat("x", a) for name in ("Forward", "Aft")} for a in (15, 30, 45, 90)]
    check("Kinetic_Cargo_Wagon", sample, poses)
    data = item("Cargo_Wagon", sample, 26, -124)
    data["MaxStack"] = 16
    write_json(ITEMS / "Items/Infinite/Kinetic_Cargo_Wagon.json", data)
    # For a moving carrier the chassis and both independent axles share a
    # datum at y=8/32. Never rescale or re-centre these three display meshes.
    for name, parts in (("Cargo_Wagon_Empty", wagon()), ("Cargo_Wagon_Loaded", wagon(True)), ("Rail_Wheel", axle())):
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
            save_track(kind, name, states)
        save_wagon()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_railway()
