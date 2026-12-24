"""Linear Kinetic machinery, grips and the short-lived parts inside an extended drive."""

from copy import copy
from itertools import product

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmatrix, quat, save_png, write_json
from infinite_art.pixel import AMBER, BRASS, COBALT, COPPER, EMERALD, GRAPHITE, IVORY, RED, STEEL, TEAL

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Linear"
RAMPS = px.KINETIC + (EMERALD, AMBER)
SIGNS = (-1, 1)
CORNERS = tuple(product(SIGNS, repeat=2))
RACK_FACES = {"Down": "-Y", "Up": "+Y", "North": "-Z", "South": "+Z", "West": "-X", "East": "+X"}


def part(name, pos, size, metal, tone=None, lit=False):
    return Box(name, pos, size=size, paint=b.metal(metal, tone), shading="fullbright" if lit else "standard")


def plate(name, width, start, end, metal, steps=(2, 1), depth=None):
    return sh.slab(name, sh.rounded(width, depth or width, steps), start, end, b.metal(metal))


def bolts(radius, y, metal=BRASS, span=2):
    return [part("Stud", (s * radius, y, t * radius), (span, 1, span), metal, 3) for s, t in CORNERS]


def model(parts):
    body = Model(parts)
    # Keep animation targets stable and give the repeated fasteners separate names.
    names = {}
    for node, _, _ in body._walk():
        n = names.get(node.name, 0)
        names[node.name] = n + 1
        if n:
            node.name += f"_Copy{n}"
    return body


@b.painter
def inset_panel(face, w, h, seed, metal):
    """Oil-dark recesses, hand-set fasteners and a highlight at the folded lower edge."""
    x, y = px.grid(w, h)
    img = px.image(metal, 2 + px.tiles(x, y, seed, tw=4, th=3, p=.45))
    px.raised(img, metal, 0, 0, w - 1, h - 1)
    px.inset(img, metal, 2, 2, w - 3, h - 3)
    if min(w, h) >= 14:
        for u, v in product((2, w - 4), (2, h - 4)):
            px.rivet(img, u, v, BRASS)
    return img


@b.painter
def resin(face, w, h, seed):
    """Jade resin with darker submerged pockets and broken reflections along its skin."""
    x, y = px.grid(w, h)
    f = np.cos(x * .54 + .9 * np.sin(y * .7)) + np.sin(y * .53 + np.cos(x * .61 + seed))
    tones = np.digitize(f, [-1.25, -.2, 1.2]) + px.tiles(x, y, seed, tw=3, th=2, p=.24)
    img = px.image(EMERALD, np.clip(tones, 0, 3))
    px.raised(img, EMERALD, 0, 0, w - 1, h - 1, light=3, dark=0)
    if min(w, h) >= 8:
        px.inset(img, EMERALD, 1, 1, w - 2, h - 2, deep=2, lip=1)
        for i in range(2, w - 3, 7):
            j = int(px.hash2(i, h, seed) * (h - 6)) + 2
            px.rect(img, EMERALD, 4, i, j, i + 1, j)
            px.put(img, EMERALD, 3, i + 2, j - 1)
        px.rect(img, IVORY, 3, 2, 1, 5, 1)
    return img


@b.painter
def braid(face, w, h, seed):
    x, y = px.grid(w, h)
    strand = (y - x) % 4
    tones = np.choose(strand, [0, 2, 4, 3])
    return px.image(BRASS, np.where(px.hash2(x // 3, y // 4, seed) < .17, tones - 1, tones))


@b.spatial
def winding(face, w, h, where, seed):
    """One continuous line winds around all the steps of the winch drum."""
    x, y, z = b.Frame((0, 16, 0), sh.FACING["+X"]).local(where)
    turn = np.arctan2(z, x) / (2 * np.pi)
    strand = np.floor(y + 4 * turn).astype(int) % 4
    tone = np.choose(strand, [0, 2, 4, 3])
    twist = np.floor(48 * turn - 2 * y).astype(int) % 5
    return px.image(BRASS, tone - (twist == 0) - (np.abs(y) > 7))


@b.spatial
def contact_face(face, w, h, where, seed, on):
    """A recessed copper contact with a bright glass witness around the central pin."""
    x, _, z = b.ROTOR.local(where)
    r = np.hypot(x, z)
    img = px.image(AMBER if on else COPPER, 2 + px.tiles(x, z, seed, 2, 2, p=.35))
    img[r > 6, :3] = BRASS(4)
    img[(r >= 4) & (r < 5), :3] = IVORY(3) if on else COPPER(0)
    img[r < 3, :3] = AMBER(4) if on else COPPER(3)
    img[(r < 2) & (x + z < 0), :3] = IVORY(3 if on else 2)
    return img


def stub_axle():
    frame = b.Frame((0, 16, 0), sh.FACING["+X"])
    cap = b.bar_end(frame)
    return sh.slab("Axle", b.SHAFT, -16, 16, {"top": cap, "bottom": cap, "*": b.shaft_wall(frame)})


def pinion(side, at=11, teeth=8):
    """Brass teeth on a recessed hub, built around local Y before the drive turns onto X."""
    mid = side * at
    parts = sh.slab("Wheel", sh.disc(16), mid - 1.5, mid + 1.5, b.metal(BRASS))
    parts += sh.teeth("Tooth", teeth, [(6.5, 10.5, 4, 2)], b.metal(BRASS, 3), y=mid,
                      faces=("left", "right", "front", "back", "top", "bottom"))
    for k in range(4):
        angle = 22.5 + k * 90
        parts.append(Box("Key", sh.turned((6.6, mid + side * 2, 0), angle), rot=quat("y", angle),
                         size=(2, 1, 3), paint=b.metal(RED if k == 0 else GRAPHITE)))
    parts += sh.slab("Boss", sh.disc(10), mid + side * 2 - .5, mid + side * 2 + .5, b.metal(COPPER))
    return parts


def cross_axis(children):
    return sh.standing("Drive", (0, 16, 0), "+X", children, spin="Rotor")


def piston(sticky):
    b._made[0] = 53000
    parts = [
        cross_axis(stub_axle() + pinion(-1) + pinion(1)),
        Box("Cylinder", (0, 16, 0), size=(18, 24, 22), paint=inset_panel(COBALT)),
        *plate("Rear", 26, 1, 4, COBALT, (3, 2, 1)),
        *sh.slab("Tail", sh.square_ring(16, 8), 0, 1, b.metal(BRASS)),
        *bolts(10, .5, STEEL),
        *plate("Crown", 26, 28, 30, RED, (3, 2, 1)),
        *sh.slab("Socket", sh.square_ring(22, 10, (3, 1)), 30, 31, b.metal(BRASS)),
        # Recess the seat by a sixteenth of a texel. Even the first fraction
        # of a stroke then has a separate contact plane for the moving pads.
        *sh.slab("Bushing", sh.square_ring(14, 8), 31, 31.9375, b.metal(STEEL)),
        part("Bore", (0, 30.5, 0), (10, 1, 10), GRAPHITE),
    ]
    for x, z in CORNERS:
        parts.append(Box("Foot", (8 * x, 31.46875, 8 * z), size=(4, .9375, 4),
                         paint=resin() if sticky else b.metal(COBALT)))
    slides = []
    for sign in SIGNS:
        # Both crossheads run in visible guides. The pole socket stays flush with the block face.
        if sticky:
            parts += [Box("GumBand", (0, 29, 13.5 * sign), size=(16, 2, 1), paint=resin()),
                      Box("GumBand", (13.5 * sign, 29, 0), size=(1, 2, 16), paint=resin())]
        parts += [part("Way", (0, 16, 11.5 * sign), (12, 20, 1), GRAPHITE),
                  part("Bar", (0, 16, 12.5 * sign), (4, 18, 1), STEEL)]
        for x in (-7, 7):
            parts.append(part("Guide", (x, 16, 12 * sign), (2, 24, 2), BRASS))
            for y in (5, 27):
                parts.append(part("Clip", (x, y, 13.5 * sign), (4, 2, 1), RED))
        slides += [part("Shoe", (0, 16, 14 * sign), (16, 5, 2), RED),
                   part("Drift", (0, 16, 15.5 * sign), (7, 3, 1), BRASS)]
        for x in (-6, 6):
            slides.append(part("Key", (x, 16, 15.5 * sign), (2, 2, 1), STEEL))
    parts.append(Node("Crosshead", children=slides))
    return model(parts)


@b.painter
def rack_slots(face, w, h, seed, back):
    """A recessed brass way between two steel rails, indexed from the tail."""
    x, y = px.grid(w, h)
    t = h - 1 - y
    # A half-slot at either end mates with its neighbour even when a pole
    # was fitted end for end. The pitch carries through the shorter head.
    phase = np.minimum(t, 31 - t) % 4
    inner = np.minimum(x, w - 1 - x)
    img = px.image(GRAPHITE, np.where(phase == 0, 0, 2))
    bars = (phase == 1) | (phase == 2)
    shine = (phase == 2) * 2 + (inner >= 2) + (inner == 3) - (inner == 1)
    img[bars, :3] = BRASS.map(1 + shine[bars])
    if back:
        cuff = np.minimum(t, h - 1 - t)
        copper = (cuff >= 3) & (cuff <= 4)
        img[copper, :3] = COPPER.map(1 + (cuff[copper] == 4) + (inner[copper] == 3))
    rim = inner == 0
    img[rim, :3] = STEEL.map(2 + bars[rim] + (phase[rim] == 2) - (phase[rim] == 0))
    return img


def rack(length, back=False):
    # A flush guide clears the eight-unit sockets at both ends. One continuous
    # surface keeps long racks cheap to draw and has no lip to catch on a seal.
    end = inset_panel(STEEL)
    return [Box("Rack", (0, length / 2, 0), size=(8, length, 8),
                paint={"*": rack_slots(back), "top": end, "bottom": end})]


@b.spatial
def platen(face, w, h, where, seed, sticky):
    """Four raised corner pads and a recessed steel or jade plug."""
    x, _, z = b.ROTOR.local(where)
    u, v = np.abs(x), np.abs(z)
    r = np.maximum(u, v)
    img = px.image(STEEL, 2 + (r == 7) + (r == 5) + px.tiles(u, v, seed))
    plug = r < 4
    img[plug, :3] = (EMERALD if sticky else GRAPHITE).map(3 - r[plug])
    pads = np.maximum(np.abs(u - 8), np.abs(v - 8))
    seat = pads <= 2
    img[seat, :3] = (EMERALD if sticky else COBALT).map(4 - pads[seat])
    return img


def piston_head(sticky):
    b._made[0] = 53100
    # The four pads cover the matching feet of the fixed crown. The backing
    # clears the socket by an eighth of a texel as the shoe starts to slide.
    contact = np.zeros((21, 21), dtype=bool)
    contact[3:-3, 3:-3] = True
    for i, j in product((0, 16), repeat=2):
        contact[i:i + 5, j:j + 5] = True
    front = b.metal(STEEL)
    front["top"] = platen(sticky)
    parts = [
        *rack(21),
        *sh.slab("Keeper", sh.disc(15), 21, 24, b.metal(BRASS)),
        *plate("End", 17, 24, 28.125, COBALT),
        *plate("Lip", 23, 28.125, 29.125, STEEL, (3, 2, 1)),
        *plate("Press", 25, 29.125, 31.125, BRASS, (3, 2, 1)),
        *sh.slab("Pad", contact, 31.125, 32, front),
    ]
    if sticky:
        for sign in SIGNS:
            parts += [Box("Seam", (0, 30.125, 13 * sign), size=(14, 2, 1), paint=resin()),
                      Box("Seam", (13 * sign, 30.125, 0), size=(1, 2, 14), paint=resin())]
    return model(parts)


def cable(length):
    return Box("Cord", (0, length / 2, 0), size=(4, length, 4), paint=braid())


def hook():
    b._made[0] = 53200
    # Open clevis on a wide, stepped magnetic shoe.
    foot = [part("Swage", (0, 14, 0), (6, 6, 6), COPPER),
            part("CrossPin", (0, 18, 0), (7, 2, 4), STEEL),
            *plate("Pole", 18, 24, 26, STEEL), *plate("Heel", 22, 26, 30, RED),
            *plate("Grip", 20, 30, 32, GRAPHITE, (3, 2, 1))]
    for sign in SIGNS:
        foot += [part("Ear", (5 * sign, 20.5, 0), (3, 7, 6), BRASS),
                 part("Pin", (5 * sign, 19, 3.5), (2, 2, 1), STEEL),
                 part("Tongue", (0, 28, 11.5 * sign), (10, 2, 1), BRASS)]
    return model([cable(12), Node("Foot", children=foot)])


def pulley():
    b._made[0] = 53300
    wheel = stub_axle() + pinion(1, 11)
    wheel += sh.slab("Wind", sh.disc(16), -8, 8, {"*": winding(), "top": b.plain(STEEL), "bottom": b.plain(STEEL)})
    for sign in SIGNS:
        wheel += sh.slab("Lip", sh.disc(20), sign * 8.5 - .5, sign * 8.5 + .5, b.metal(RED))
    wheel += sh.slab("Ratchet", sh.disc(18), -12, -10, b.metal(COPPER))
    for i in range(6):
        wheel += [Box("RatchetPin", sh.turned((7, -12.5, 0), i * 60), rot=quat("y", i * 60),
                      size=(2, 1, 2), paint=b.metal(BRASS))]
    parts = [
        cross_axis(wheel),
        *plate("Bed", 30, 2, 4, COBALT, (3, 1)),
        *sh.slab("Throat", sh.disc(12), 0, 2, b.metal(BRASS)),
        part("Guide", (0, 5, 0), (10, 2, 12), STEEL),
        *plate("Roof", 20, 28, 30, RED, (2, 1), 20),
        part("Loop", (0, 31, 0), (14, 2, 5), BRASS),
    ]
    for x, z in CORNERS:
        parts += [part("Spar", (12 * x, 18, 13 * z), (4, 20, 4), COBALT),
                  part("Boot", (12 * x, 6, 13 * z), (5, 4, 5), BRASS),
                  part("Rivet", (12 * x, 28.5, 13 * z), (3, 1, 3), BRASS)]
    for sign in SIGNS:
        parts += [part("TopRail", (0, 27, 13 * sign), (20, 2, 4), COBALT),
                  part("Arch", (12 * sign, 28.5, 0), (4, 3, 22), RED),
                  part("Sill", (0, 5, 13 * sign), (20, 2, 3), COPPER),
                  part("Guard", (0, 12, 12 * sign), (20, 2, 2), STEEL)]
    parts.append(Node("Traveler", children=[
        part("Traveller", (0, 12, 14), (7, 5, 2), RED),
        part("Eye", (0, 12, 15.5), (3, 3, 1), BRASS),
        part("Retainer", (0, 12, 10), (5, 4, 2), BRASS),
    ]))
    return model(parts)


def gantry():
    """A two-start lead screw in an open four-rail carriage guide."""
    b._made[0] = 53400
    screw = [*b.shaft_parts(), *sh.slab("Core", sh.disc(12), -13.5, 13.5, b.metal(STEEL))]
    for i in range(14):
        for start in (0, 180):
            angle = i * 45 + start
            screw.append(Box("Thread", sh.turned((7.5, i * 2 - 13, 0), angle), rot=quat("y", angle),
                             size=(5, 2, 7), paint=b.metal(BRASS if start == 0 else COPPER)))
    parts = [b.rotor(*screw)]
    for y in (1.5, 30.5):
        parts += [*sh.slab("Runner", sh.square_ring(32, 24, (3, 2, 1)), y - 1.5, y + 1.5, b.metal(COBALT)),
                  *sh.slab("Chuck", sh.square_ring(24, 10, ()), y - .5, y + .5, b.metal(STEEL))]
    for x, z in CORNERS:
        parts += [part("Rail", (13 * x, 16, 13 * z), (4, 26, 4), COBALT),
                  part("Slide", (15.5 * x, 16, 13 * z), (1, 26, 3), STEEL),
                  part("Slide", (13 * x, 16, 15.5 * z), (3, 26, 1), STEEL)]
        for y in (4.5, 27.5):
            parts.append(part("Clamp", (12 * x, y, 12 * z), (4, 2, 4), BRASS))
    return model(parts)


def loading_face(y, sticky):
    """A brass mount with four coloured pads marking the face that takes a load."""
    parts = [*plate("Lip", 30, y, y + 2, BRASS, (3, 2, 1)),
             Box("Platen", (0, y + 2.5, 0), size=(22, 1, 22), paint=inset_panel(STEEL)),
             *bolts(12, y + 2.5, COPPER)]
    for x, z in CORNERS:
        parts.append(Box("Grip", (5 * x, y + 3.5, 5 * z), size=(8, 1, 8),
                         paint=resin() if sticky else inset_panel(RED)))
    return parts


def carriage():
    b._made[0] = 53500
    parts = [*plate("Truck", 30, 8, 11, STEEL), *plate("Skirt", 28, 11, 14, COBALT),
             Box("Bridge", (0, 20, 0), size=(22, 12, 22), paint=inset_panel(COBALT)),
             *plate("Saddle", 26, 26, 28, RED), *loading_face(28, False)]
    for sign in SIGNS:
        rollers = [part("Axle", (0, 0, 0), (4, 28, 4), STEEL)]
        for side in SIGNS:
            y = 10 * side
            rollers += [*sh.slab("Roller", sh.disc(8), y - 3, y + 3, b.metal(GRAPHITE)),
                        *sh.slab("Flange", sh.disc(8), side * 13.5 - .5, side * 13.5 + .5, b.metal(BRASS)),
                        part("Pin", (0, side * 15, 0), (4, 2, 4), COPPER)]
        parts += [sh.standing("AxleSet", (0, 4, 9 * sign), "+X", rollers),
                  part("Journal", (0, 5.5, sign * 9), (9, 5, 8), COBALT),
                  part("GripBar", (0, 20, sign * 12), (18, 4, 2), BRASS),
                  part("Inset", (0, 20, sign * 13.5), (10, 2, 1), GRAPHITE)]
    for x, z in CORNERS:
        parts.append(part("Runner", (11 * x, 20, 11 * z), (4, 12, 4), COPPER))
    return model(parts)


@b.painter
def staves(face, w, h, seed):
    """Golden staves held together by enamel ironwork."""
    x, y = px.grid(w, h)
    grain = px.tiles(x, y, seed, tw=2, th=8, p=.45)
    tone = np.where(x % 6 == 0, 0, np.where(x % 6 == 1, 3, 2 + grain))
    tone[(y < 2) | (y >= h - 2)] = 1
    return px.image(COPPER, tone)


def chassis():
    b._made[0] = 53600
    parts = [*plate("Foot", 32, 0, 3, COBALT), *plate("Wash", 30, 3, 4, BRASS),
             Box("Staves", (0, 15, 0), size=(30, 22, 30), paint=staves()),
             *plate("End", 32, 26, 28, COBALT), *loading_face(28, True)]
    for sign in SIGNS:
        for axis in ("x", "z"):
            x, z = (sign * 15.5, 0) if axis == "x" else (0, sign * 15.5)
            parts += [part("Band", (x, 14, z), (1, 5, 26) if x else (26, 5, 1), COBALT)]
            for offset in (-7, 7):
                for y in (8, 21):
                    parts.append(part("Tie", (x if x else offset, y, z if z else offset),
                                      (1, 2, 2) if x else (2, 2, 1), BRASS))
    for x, z in CORNERS:
        parts += [part("Corner", (x * 14.5, 15, z * 14.5), (3, 20, 3), COBALT)]
    return model(parts)


def adhesive():
    b._made[0] = 53700
    parts = [Box("Gum", (0, 16, 0), size=(30, 30, 30), paint=resin())]
    for sign in SIGNS:
        for axis in range(3):
            position = [0, 16, 0]
            position[axis] += 15.5 * sign
            shape = [22, 22, 22]
            shape[axis] = 1
            parts.append(Box("Film", tuple(position), size=tuple(shape), paint=resin()))
    for x, y, z in product(SIGNS, repeat=3):
        parts.append(part("Clip", (14 * x, 16 + 14 * y, 14 * z), (4, 4, 4), BRASS))
    return model(parts)


def switch(contact, on):
    """A spring contact or locking shoe, both with witness lights on every side."""
    b._made[0] = 53800 if contact else 53900
    colour = COBALT if contact else RED
    width = 22 if contact else 26
    parts = [
        *plate("Base", width + 4, 0, 3, STEEL),
        *plate("Rim", width + 2, 3, 5, BRASS),
        Box("Housing", (0, 10, 0), size=(width, 10, width), paint=inset_panel(colour)),
        *plate("Band", width + 2, 15, 17, colour),
        *sh.slab("Ring", sh.disc(18), 17, 19, b.metal(BRASS)),
        part("Spindle", (0, 22, 0), (10, 6, 10), STEEL),
    ]
    for sign in SIGNS:
        k = (width / 2 + .5) * sign
        parts += [part("Signal", (0, 10, k), (10, 3, 1), AMBER if on else GRAPHITE, 3 if on else 1, on),
                  part("Signal", (k, 10, 0), (1, 3, 10), AMBER if on else GRAPHITE, 3 if on else 1, on)]
    if contact:
        y = 22 if on else 25
        head = [*sh.slab("Button", sh.disc(18), y, y + 4, b.metal(RED)),
                *sh.slab("Trim", sh.disc(20), y + 4, y + 5, b.metal(BRASS)),
                *sh.slab("Lens", sh.disc(14), y + 5, y + 7,
                         {**b.metal(AMBER if on else COPPER, 3), "top": contact_face(on)},
                         shading="fullbright" if on else "standard")]
        parts += [*sh.slab("Spring", sh.square_ring(14, 10), 20, 21, b.metal(COPPER))]
    else:
        y = 24 if on else 19
        head = [part("Clutch", (0, y + 2, 0), (16, 4, 16), COPPER),
                *plate("Brake", 26, y + 4, y + 6, BRASS),
                Box("Suction", (0, y + 7, 0), size=(22, 2, 22), paint=resin())]
        for x, z in CORNERS:
            parts += [part("Pin", (10 * x, 20, 10 * z), (3, 6, 3), STEEL)]
    return model([*parts, Node("Plunger", children=head)])


def box(width, low, high, depth=None):
    half = width / 2
    deep = (depth or width) / 2
    return ((-half, low, -deep), (half, high, deep))


def recipe(amount, **parts):
    ingredients = [{"ResourceTypeId" if key == "Wood_Planks" else "ItemId": key, "Quantity": qty}
                   for key, qty in parts.items()]
    return {"Input": ingredients, "OutputQuantity": amount,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]}


def clip(name, tracks):
    path = f"{FOLDER}/{name}.blockyanim"
    b.write_small_json(COMMON / path, tracks)
    return path


def stroke(name, target, start, frames):
    arc = anim.unfolding({target: [(0, frames - 1, (0, start, 0), (0, 0, 0))]}, {}, frames)
    return {"CustomModelAnimation": clip(name, arc), "CustomModelAnimationSpeed": 1, "Looping": False}


def moving_parts(mechanism):
    if mechanism == "Piston":
        return "Crosshead", (0, 5, 0)
    if mechanism == "Pulley":
        return "Traveler", (5, 0, 0)
    return None, None


def drive(block, mechanism):
    # One turn per 60 frames in either direction. Both followers trace the same phase as the shaft.
    axis = "y" if mechanism == "Gantry" else "x"
    target, reach = moving_parts(mechanism)
    for sign in (1, -1):
        strokes = {target: (tuple(sign * n for n in reach), 1, 0)} if target else {}
        tracks = anim.machine({}, spins={"Rotor": (axis, sign)}, strokes=strokes)
        path = clip(mechanism + ("_Spin" if sign == 1 else "_Reverse"), tracks)
        if sign == 1:
            block.update(CustomModelAnimation=path, CustomModelAnimationSpeed=0, Looping=True)
        else:
            block["State"] = {"Definitions": {"Reverse": {"CustomModelAnimation": path}}}
    return {"Shape": "Shaft", "Axis": axis.upper(), "Impact": 0 if axis == "y" else 4,
            "Sound": "SFX_Kinetic_Gears", "SoundBySpeed": "Bands", "SoundEvery": b.MACHINE_SOUND_EVERY}


def shell(name, body, hit, poses=()):
    key = "Kinetic_" + name
    path = f"{FOLDER}/{name}"
    body.pack()
    b.write_report(key, body, RAMPS, poses)
    assert sum(1 for _ in body._walk()) <= 143
    lo, hi = body.bounds()
    assert np.all(lo >= np.array([-16, 0, -16]) - .001) and np.all(hi <= np.array([16, 32, 16]) + .001)
    b.write_small_json(COMMON / (path + ".blockymodel"), body.to_json())
    save_png(body.texture, COMMON / (path + ".png"))
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(hit))
    return {"CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
            "HitboxType": key}


def _check_sliding_pose(mesh, direction, path):
    """Keep the exported mesh in block space. GantryDisplays handles the item entity's facing."""
    # Check the named face and the twist separately. A half-turn around the tool
    # axis can leave the bit pointing correctly while flipping the harvester comb.
    face = {"Down": (0, -1, 0), "Up": (0, 1, 0), "North": (0, 0, -1),
            "South": (0, 0, 1), "West": (-1, 0, 0), "East": (1, 0, 0)}[direction]
    right = (0, -face[0], 0) if face[0] else (1, 0, 0)
    root, = mesh["nodes"]
    basis = qmatrix(tuple(root["orientation"][k] for k in "xyzw"))
    origin = np.array([root["position"][k] for k in "xyz"])
    assert np.allclose(basis[:, :2].T, (right, face), atol=2e-6, rtol=0), f"{path} has the wrong facing or twist"
    assert np.allclose(origin + 16 * basis[:, 1], 0, atol=5e-5), f"{path} is off centre"


def sliding_items(name, body, item, *, loaded=None):
    """Mask just the block's rendering and centre its full-size mesh on each display."""
    states = item["BlockType"].setdefault("State", {"Definitions": {}})["Definitions"]
    assert ("Full" in states) == (loaded is not None), name
    states["Sliding"] = {"DrawType": "Empty"}
    if name == "Adhesive_Block":
        # Keep a docked container usable through its invisible full-block support.
        states["SlidingStorage"] = {"DrawType": "Empty", "InteractionHint": "server.interactionHints.openDoor",
                                    "Interactions": {"Use": "Open_Container"}}
    # The held model moves its grip and can rescale the mesh. Only reuse its atlas.
    folder = "Items/Infinite/Kinetic/Sliding"
    textures = {"": item["Texture"]}
    if loaded is not None:
        # A full store has the same geometry and UVs with a different fill indicator.
        textures["_Full"] = f"{folder}/{name}_Full.png"
        save_png(loaded.texture, COMMON / textures["_Full"])
    names = [node.name for node, _, _ in body._walk()]
    # The saw and both sockets already have a moving part named Slide.
    pivot = "Travel" if "Slide" in names else "Slide"
    assert len(set(names + [pivot])) == len(names) + 1 <= 143, name
    for direction, axis in RACK_FACES.items():
        # The block origin is on the floor. Turn around its centre while keeping every
        # child pivot, face and packed UV identical to the stationary part.
        turn = sh.FACING[axis]
        origin = tuple(qmatrix(turn).round() @ (0, -16, 0))
        prop = copy(body)
        prop.nodes = [Node(pivot, origin, turn, body.nodes)]
        path = f"{folder}/{name}_{direction}.blockymodel"
        mesh = prop.to_json()
        _check_sliding_pose(mesh, direction, path)
        b.write_small_json(COMMON / path, mesh)
        for suffix, texture in textures.items():
            key = f"Kinetic_Sliding_{name}{suffix}_{direction}"
            write_json(ITEMS / f"Items/Infinite/{key}.json", {
                "TranslationProperties": {"Name": item["TranslationProperties"]["Name"]},
                "Icon": item["Icon"], "Variant": True,
                "Model": path, "Texture": texture,
                "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
            })


def emit(name, body, hit, craft=None, *, mechanism=None, rack_part=False, gantry_load=False,
         arrival=False, actuator=None, pitch=26, yaw=-43):
    key = "Kinetic_" + name
    hidden = craft is None
    components = {}
    poses = []
    if mechanism:
        target, reach = moving_parts(mechanism)
        for deg in (15, 45, 90, 135, 180, 225, 270, 315):
            pose = {"Rotor": quat("y" if mechanism == "Gantry" else "x", deg)}
            if target:
                pose[target] = tuple(n * np.sin(np.radians(deg)) for n in reach)
            poses.append(pose)
    if arrival:
        poses = [{"Foot": (0, -n, 0)} for n in (4, 2, 1)]
    gather = {"GatherType": "Benches"}
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        **shell(name, body, hit, poses),
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#25D48A" if name == "Adhesive_Block" else "#D4AF37",
        "Gathering": {"Breaking": gather},
    }
    if name != "Adhesive_Block":
        block["VariantRotation"] = "NESW" if name == "Rope_Pulley" else "DoublePipe"
    if mechanism:
        components["InfiniteKinetic"] = drive(block, mechanism)
    if name == "Gantry_Carriage":
        components["InfiniteKinetic"] = {"Shape": "Face", "Axis": "Y", "Impact": 0}
    if mechanism or actuator:
        components["KineticLinearDrive"] = {"Limit": 384} if name == "Rope_Pulley" else {}
    if actuator:
        active, active_hit, start = actuator
        steps = [{"Plunger": (0, dy, 0)} for dy in range(start, 0, -1 if start > 0 else 1)]
        on = shell(name + "_On", active, active_hit, steps)
        on.update(stroke(name + "_Engage", "Plunger", start, 9))
        block["State"] = {"Definitions": {"On": on}}
    if hidden or rack_part:
        components["KineticLinearPart"] = {}
    if hidden:
        gather["DropList"] = "Empty"
        if arrival:
            block.update(stroke("Seat", "Foot", -4, 3))
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(body, yaw=yaw, pitch=pitch), COMMON / icon)
    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon, "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, body, miniature=True, center_height=True),
        "BlockType": block,
    }
    if hidden:
        item["Variant"] = True
    else:
        item["Categories"] = ["Infinite.Machines"]
        item["Recipe"] = craft
    if name == "Linear_Chassis":
        block["InteractionHint"] = "kinetic.interactionHints.chassis"
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_Chassis"}]}}
    if name == "Gantry_Shaft":
        item["Interactions"] = {"Secondary": "Kinetic_Place_Drive"}
        block["PlacementSettings"] = {"BlockPreviewVisibility": "AlwaysHidden"}
    if rack_part or gantry_load:
        sliding_items(name, body, item)
    if components:
        block["BlockEntity"] = {"Components": components}
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)


def build_linear_motion():
    seed = b._made[0]
    try:
        _build_blocks()
    finally:
        b._made[0] = seed


def build_pistons():
    piston_hit = [box(26, 0, 4), box(18, 4, 28, 32), box(28, 5, 27, 22), box(32, 11, 21, 10), box(28, 28, 32)]
    emit("Mechanical_Piston", piston(False), piston_hit,
         recipe(1, Kinetic_Cogwheel=1, Kinetic_Shaft=1, Kinetic_Extension_Pole=1, Kinetic_Plate_Iron=2),
         mechanism="Piston", yaw=-50)
    emit("Sticky_Mechanical_Piston", piston(True), piston_hit,
         recipe(1, Kinetic_Mechanical_Piston=1, Kinetic_Adhesive_Block=1), mechanism="Piston", yaw=-50)
    b._made[0] = 53150
    emit("Extension_Pole", model(rack(32, True)), [box(8, 0, 32), box(10, 3, 5, 12), box(10, 27, 29, 12)],
         recipe(4, Kinetic_Shaft=2, Ingredient_Bar_Bronze=1), rack_part=True, yaw=-29)
    b._made[0] = 53150
    emit("Piston_Rod", model(rack(32)), [box(8, 0, 32)], rack_part=True)
    for sticky in (False, True):
        emit("Sticky_Piston_Head" if sticky else "Piston_Head", piston_head(sticky),
             [box(8, 0, 21), box(16, 21, 24), box(30 if sticky else 28, 24, 32)], rack_part=True)


def _build_blocks():
    build_pistons()
    emit("Rope_Pulley", pulley(), [box(12, 0, 2), box(31, 2, 30, 32), box(32, 11, 21, 10), box(14, 30, 32, 5)],
         recipe(1, Kinetic_Shaft=1, Kinetic_Cogwheel=1, Kinetic_Plate_Bronze=2, Ingredient_Fibre=6),
         mechanism="Pulley", yaw=-30, pitch=19)
    rails = [((x - 3, 3, z - 3), (x + 3, 29, z + 3)) for x, z in product((-13, 13), repeat=2)]
    emit("Gantry_Shaft", gantry(), [box(32, 0, 3), box(22, 3, 29), box(32, 29, 32), *rails],
         recipe(2, Kinetic_Shaft=2, Kinetic_Plate_Iron=1, Kinetic_Plate_Bronze=1), mechanism="Gantry", pitch=19)
    trucks = [((-16, 0, z - 4), (16, 8, z + 4)) for z in (-9, 9)]
    emit("Gantry_Carriage", carriage(), [*trucks, box(30, 8, 14), box(26, 14, 28, 28), box(30, 28, 32)],
         recipe(1, Kinetic_Rugged_Frame=1, Kinetic_Cogwheel=1, Kinetic_Plate_Iron=2), gantry_load=True, pitch=20)
    emit("Linear_Chassis", chassis(), [box(32, 0, 32)],
         recipe(4, Wood_Planks=4, Kinetic_Plate_Bronze=1, Kinetic_Adhesive_Block=1), gantry_load=True)
    emit("Adhesive_Block", adhesive(), [box(32, 0, 32)], recipe(2, Ingredient_Tree_Sap=2, Ingredient_Fibre=2),
         gantry_load=True)
    for contact in (False, True):
        name = "Contact" if contact else "Sticker"
        if contact:
            hit = [box(26, 0, 17), box(18, 17, 22)]
            off_hit = hit + [box(14, 22, 25), box(20, 25, 32)]
            on_hit = hit + [box(20, 22, 29)]
            craft = recipe(2, Kinetic_Plate_Copper=2, Ingredient_Bar_Iron=1, Ingredient_Crystal_Red=1)
        else:
            hit = [box(30, 0, 17), box(24, 17, 23)]
            off_hit = hit + [box(26, 23, 27)]
            on_hit = hit + [box(16, 23, 28), box(26, 28, 32)]
            craft = recipe(1, Kinetic_Mechanical_Piston=1, Kinetic_Adhesive_Block=1, Ingredient_Crystal_Red=1)
        emit(name, switch(contact, False), off_hit, craft, actuator=(switch(contact, True), on_hit, 3 if contact else -5))
    pulley_parts()


def pulley_parts():
    b._made[0] = 53200
    emit("Pulley_Rope", model([cable(32)]), [box(4, 0, 32)], gantry_load=True)
    emit("Pulley_Hook", hook(), [box(4, 0, 11), box(6, 11, 17), box(13, 17, 24, 8), box(22, 24, 32, 24)],
         arrival=True, gantry_load=True)


if __name__ == "__main__":
    build_linear_motion()
