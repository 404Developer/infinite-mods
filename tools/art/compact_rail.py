"""Existing compact railway meshes, in 32 texels per block.

The two gauges use the same state machine, recipes for rolling stock and
rail mounting points. The small gauge keeps its close-set wheel centres.
"""

import math

import numpy as np

import build as b
import railway as rail
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Node, quat
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from railway import ASPECTS, SIGNS, approach, board, boost, crate_side, enamel, glass, grain, louvers, model, part, planking, slide, waybill, windings
from rail_fittings import ORIGIN, SIDES, chequer, direction, motion


TIES = (-12, -4, 4, 12)


GAUGE = 10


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
    elif kind == 10:
        out.extend(rail.controller(state, 12, 6))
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
            lamp = IVORY if s > 0 else RED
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
    if kind in (3, 4, 10):
        depth = 8 if kind == 4 else 14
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


INDICATIONS = (RED, px.AMBER, px.EMERALD)


LAMP_HEIGHTS = (26.5, 19.5, 12.5)


@b.painter
def aspect(face, w, h, seed, row):
    """Five-texel glass. Read stop, caution and proceed by the mark as well as colour and height."""
    assert w == h == 5
    if row is None:
        glass = px.fill(w, h, GRAPHITE, 0)
        px.raised(glass, GRAPHITE, 0, 0, 4, 4, 1, 0)
        px.put(glass, GRAPHITE, 2, 1, 1)
        return glass
    colour = INDICATIONS[row]
    glass = px.fill(w, h, colour, 2)
    px.raised(glass, colour, 0, 0, 4, 4, 3, 1)
    if row == 0:
        px.rect(glass, IVORY, 3, 1, 2, 3, 2)
    elif row == 1:
        px.rect(glass, IVORY, 3, 2, 0, 2, 2)
        px.put(glass, IVORY, 3, 2, 4)
    else:
        for x in range(5):
            px.put(glass, IVORY, 3, x, 1 + abs(x - 2))
    return glass


@b.painter
def slide_guide(face, w, h, seed):
    """Two enamel edges, a dark slot and brass stops for the side repeater."""
    img = px.fill(w, h, GRAPHITE, 0)
    for x in (0, w - 1):
        px.rect(img, COBALT, 2, x, 0, x, h - 1)
        for y in (3, 10, 17):
            px.put(img, BRASS, 3, x, y)
    for x in (1, w - 2):
        px.rect(img, STEEL, 1, x, 0, x, h - 1)
    return img


def signal(state):
    """The arrow points along -Z. Both faces, the side carriage and the cap repeat one aspect."""
    b._made[0] = 92200
    row = ("", "Approach", "Clear").index(state)
    active = INDICATIONS[row]
    marker = aspect(row)
    pieces = sleepers(6) + rails(6, False) + [
        part("Approach", (0, 3, 10), (6, 2, 10), COBALT, top=direction()),
        part("Footing", (13, 1.5, 0), (4, 3, 7), GRAPHITE),
        part("Flange", (12.5, 3.5, 0), (7, 1, 6), BRASS),
        part("Mast", (12.5, 6, 0), (3, 4, 3), STEEL),
        part("Collar", (12.5, 8.5, 0), (5, 1, 5), COBALT),
        part("Backboard", (12.5, 19.5, 0), (5, 21, 6), GRAPHITE, left=slide_guide(), right=slide_guide()),
        part("Crown", (12.5, 30.5, 0), (7, 1, 8), BRASS),
        part("Cap", (12.5, 31.5, 0), (5, 1, 5), active, top=marker, lit=True),
        Node("Shoe", (12.5, LAMP_HEIGHTS[row], 0), children=[
            part("Repeater", (3 * s, 0, 0), (1, 5, 5), active, left=marker, right=marker, lit=True)
            for s in SIGNS
        ]),
    ]
    for i, y in enumerate(LAMP_HEIGHTS):
        on = row == i
        lens = marker if on else aspect(None)
        for s in SIGNS:
            pieces.extend([
                part("Rim", (12.5, y, 3.5 * s), (7, 7, 1), BRASS if on else GRAPHITE, tone=2),
                part("Lens", (12.5, y, 4.5 * s), (5, 5, 1), active if on else GRAPHITE,
                     front=lens, back=lens, lit=on),
                part("Visor", (12.5, y + 3, 5 * s), (7, 1, 2), GRAPHITE),
            ])
    body = model(pieces)
    hit = surfaces(6, body) + [
        ((11, 0, -3.5), (15, 3, 3.5)), ((9, 3, -3), (16, 4, 3)),
        ((11, 4, -1.5), (14, 8, 1.5)), ((10, 8, -2.5), (15, 9, 2.5)),
        ((9, 9, -4), (16, 31, 4)), ((10, 31, -2.5), (15, 32, 2.5)),
        *[((10, y - 2.5, z), (15, y + 2.5, z + 1)) for y in LAMP_HEIGHTS for z in (-5, 4)],
        *[((9, y + 2.5, z), (16, y + 3.5, z + 2)) for y in LAMP_HEIGHTS for z in (-6, 4)],
    ]
    travel = LAMP_HEIGHTS[0] - LAMP_HEIGHTS[row]
    return body, hit, motion({"Shoe": (0, travel, 0)}, 6) if travel else None


def cart_works(state):
    """Locking jaws on cross slides. The pads stop at the flat sides of a car's underframe."""
    b._made[0] = 92600
    locked = state == "On"
    pieces = sleepers(7) + rails(7, False)
    moves, supports = {}, []
    lamp = RED if locked else TEAL
    for s, side in SIDES:
        x = 13.5 * s
        jaw = side + "Jaw"
        pieces += [
            part("Anvil", (x, 2, 0), (5, 4, 17), COBALT),
            part("Guide", (s * 12, 5, 0), (8, 2, 15), STEEL),
            part("Gearbed", (s * 12, 6.5, 0), (8, 1, 12), GRAPHITE),
            Node(jaw, (s * (10 if locked else 14), 7, 0), children=[
                part("Shoe", (0, .5, 0), (4, 1, 11), BRASS),
                part("Jaw", (0, 5, 0), (3, 8, 10), COBALT),
                part("Gripper", (-1.5 * s, 7, 0), (1, 3, 8), GRAPHITE),
                part("Lid", (0, 9.5, 0), (4, 1, 10), BRASS, top=chequer()),
                part("Indicator", (0, 5, 5.5), (3, 3, 1), lamp, lit=True),
                part("Indicator", (0, 5, -5.5), (3, 3, 1), lamp, lit=True),
                part("Badge", (1.5 * s, 5, 0), (1, 4, 6), GRAPHITE, left=chequer(), right=chequer()),
            ]),
        ]
        for z in SIGNS:
            pieces.append(part("Ram", (12 * s, 6.5, 6.5 * z), (8, 1, 1), BRASS))
        moves[jaw] = (4 * s, 0, 0)
        supports.extend([
            ((x - 2.5, 0, -8.5), (x + 2.5, 4, 8.5)),
            ((12 * s - 4, 4, -7.5), (12 * s + 4, 7, 7.5)),
            ((12 * s - 4, 7, -6), (12 * s + 4, 17, 6)),
        ])
    body = model(pieces)
    return body, surfaces(7, body) + supports, motion(moves, 12) if locked else None


@b.painter
def spider(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 1)
    for i in range(w):
        for j in range(h):
            if i == j or i + j == w - 1:
                px.put(img, COPPER, 3, i, j)
    return img


def wheelset():
    """Rolling radius four, gauge ten. Paired counterweights make the pitch visible even at walking pace."""
    b._made[0] = 93200
    pieces = [part("Shaft", ORIGIN, (7, 2, 2), STEEL)]
    for s in SIGNS:
        pieces.append(sh.standing("Wheel", ORIGIN, "-X" if s < 0 else "+X", [
            *sh.slab("Tyre", sh.rounded(8, 8, (3, 1, 1)), 3.5, 5.5, b.metal(STEEL, 1)),
            part("Spider", (0, 6, 0), (4, 1, 4), GRAPHITE, top=spider()),
            *[part("Rim", (0, 6, 2.5 * v), (2, 1, 1), RED) for v in SIGNS],
            *[part("Rim", (2.5 * v, 6, 0), (1, 1, 2), COBALT) for v in SIGNS],
            part("Journal", (0, 7, 0), (2, 1, 2), BRASS),
            part("Balance", (0, 7, 1.5), (2, 1, 1), RED),
            part("Pin", (0, 7, -1.5), (1, 1, 1), IVORY),
        ]))
    return pieces


@b.painter
def suspension(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    for row in range(3):
        px.rect(img, STEEL, 3 - row, 2 + row * 2, 1 + row, w - 3 - row * 2, 1 + row)
        px.put(img, STEEL, 2 - row, 1 + row * 2, row)
        px.put(img, STEEL, 2 - row, w - 2 - row * 2, row)
    for x in (0, w - 2):
        px.rivet(img, x, 1, COPPER)
    px.rect(img, BRASS, 2, w // 2 - 1, 0, w // 2, h - 1)
    px.rivet(img, w // 2 - 1, 1)
    return img


@b.painter
def kingpin(face, w, h, seed):
    x, y = px.grid(w, h)
    r = np.hypot(x + .5 - w / 2, y + .5 - h / 2)
    img = px.image(BRASS, np.select([r < 2, r < 3, r < 4], [2, 0, 4], default=2))
    for a in range(1, 8, 2):
        px.rivet(img, round(w / 2 - 1 + 5 * math.cos(a * math.pi / 4)),
                 round(h / 2 - 1 + 5 * math.sin(a * math.pi / 4)), STEEL)
    return img


def frame(bogie, paint=None):
    """The top stays below the freight station lintel. Mounts add their own eight-unit bolster."""
    b._made[0] = 93600 if bogie else 94000
    enamel = paint or (COBALT if bogie else RED)
    pieces = [
        part("Spine", (0, 3.5, 0), (5, 3, 20), GRAPHITE),
        *sh.slab("Pan", sh.rounded(16, 18, (2, 1)), 5, 7, b.metal(enamel)),
        part("Beam", (0, 9, 0), (14, 4, 14), STEEL if bogie else COPPER, front=rail.planking(), back=rail.planking()),
    ]
    for s in SIGNS:
        pieces.extend([
            part("Cap", (0, -2, 6 * s), (6, 1, 5), STEEL),
            *[part("Yoke", (0, .5, 6 * s + k), (6, 4, 1), GRAPHITE) for k in (-2, 2)],
            # Short heads and inset corners clear coupled cars on consecutive opposite bends.
            part("Drawbar", (0, 3.5, 10.5 * s), (5, 2, 1), STEEL),
            part("Hitch", (0, 3.5, 11.5 * s), (3, 3, 1), BRASS),
            part("End", (0, 8.5, 8 * s), (10, 3, 2), enamel),
            part("Spring", (7.5 * s, 9, 0), (1, 4, 14), GRAPHITE, left=suspension(), right=suspension()),
        ])
        for k in SIGNS:
            lamp = IVORY if s > 0 else RED
            pieces.append(part("Light", (3.5 * k, 8.5, 9.5 * s), (3, 3, 1), lamp,
                               front=rail.glass(lamp), back=rail.glass(lamp), lit=True))
    if bogie:
        pieces += [
            *sh.slab("BaseRing", sh.disc(16), 11, 12, b.metal(BRASS)),
            *sh.slab("Turntable", sh.disc(14), 12, 14, b.metal(GRAPHITE)),
            *sh.slab("Shoulder", sh.disc(16), 14, 15, b.metal(COBALT, 3)),
            part("Bearing", (0, 15.5, 0), (12, 1, 12), BRASS, top=kingpin()),
        ]
        for s in SIGNS:
            pieces += [
                part("Key", (7.5 * s, 13, 0), (1, 2, 3), STEEL),
                part("Key", (0, 13, 7.5 * s), (3, 2, 1), STEEL),
            ]
    else:
        pieces += [
            *sh.slab("Floor", sh.rounded(16, 18), 11, 13, b.metal(COPPER)),
            part("Bed", (0, 14.5, 0), (12, 3, 14), COPPER, top=rail.planking()),
        ]
        for s in SIGNS:
            pieces += [
                part("Rim", (7 * s, 14, 0), (2, 2, 14), RED, left=rail.enamel(), right=rail.enamel()),
                part("EndTrim", (0, 14.5, 8 * s), (12, 3, 2), RED),
                part("Rail", (7 * s, 15.5, 0), (2, 1, 14), BRASS),
                *[part("Clamp", (6.5 * s, 14, 7.5 * k), (1, 2, 1), BRASS) for k in SIGNS],
            ]
    return pieces


def riser():
    """Fore and aft pads straddle the station's lintel when the bogie is docked."""
    b._made[0] = 94300
    pieces = [part("Socket", (0, 16.5, 0), (6, 1, 22), STEEL)]
    for s in SIGNS:
        z = 10 * s
        pieces += [
            part("Saddle", (0, 18, z), (8, 2, 2), COBALT),
            part("Thrust", (0, 20.5, z), (6, 3, 2), GRAPHITE),
            *[part("Strip", (3.5 * k, 20.5, z), (1, 3, 2), BRASS) for k in SIGNS],
            part("Mount", (0, 23, z), (8, 2, 2), BRASS),
        ]
    return pieces
