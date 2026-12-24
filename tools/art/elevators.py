"""A winding engine, a travelling lift deck and its landing furniture."""

from copy import copy
from itertools import product

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from linear_motion import box, cross_axis, inset_panel, model, part, plate, recipe, stub_axle


COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Elevator"
PREFIX = "Kinetic_Elevator_"
METALS = px.KINETIC + (AMBER,)
SIDES = (-1, 1)
CORNERS = tuple(product(SIDES, repeat=2))
LIGHTS = {"": COPPER, "On": TEAL, "Up": TEAL, "Down": AMBER}
GATE_FRAMES = 12


@b.spatial
def spool(face, w, h, where, seed):
    """Layers of twisted rope on the drum, continuing across the curved steps."""
    a, x, z = b.Frame((0, 16, 0), sh.FACING["+X"]).local(where)
    angle = np.arctan2(z, a) / (2 * np.pi)
    turn = np.floor(x + 4 * angle).astype(int) % 4
    strand = np.floor(52 * angle - x).astype(int) % 4
    tint = np.choose(turn, [0, 2, 4, 3]) - (strand == 0) - (np.abs(x) >= 7)
    img = px.image(BRASS, tint)
    img[turn == 0, :3] = COPPER(0)
    return img


@b.painter
def wire_rope(face, w, h, seed):
    """Each face starts and ends on the same four-strand repeat."""
    x, y = px.grid(w, h)
    helix = (x + y) % 4
    tint = np.choose(helix, [0, 3, 4, 2]) - (x == w - 1)
    img = px.image(BRASS, tint)
    img[(x - y) % 4 == 1, :3] = COPPER(2)
    return img


def line(name, pos, length):
    return Box(name, pos, size=(4, length, 4), paint={**b.metal(STEEL), "*": wire_rope()})


def cable(end):
    # Each link finishes on the same braid phase. The ferrule keys into
    # the socket of the physical roof anchor or its open-car counterpart.
    pieces = sh.slab("Line", sh.rounded(6, 6, (1,)), 20 if end else 0, 32,
                     {**b.metal(STEEL), "*": wire_rope()})
    if end:
        pieces += [
            *plate("Pin", 6, 10, 12, STEEL),
            *plate("Foot", 12, 12, 14, RED),
            *plate("Ferrule", 10, 14, 19, COBALT),
            *plate("Collar", 12, 19, 21, BRASS),
            *plate("Sleeve", 8, 21, 23, STEEL),
        ]
        for s in SIDES:
            pieces += [part("Stud", (0, 16.5, s * 5.5), (4, 3, 1), BRASS),
                       part("Stud", (s * 5.5, 16.5, 0), (1, 3, 4), BRASS)]
    return model(pieces)


@b.spatial
def grip(face, w, h, where, seed):
    """A flush brass grip with raised steel ridges under a passenger's boots."""
    x, _, z = b.MODEL.local(where)
    radius = np.hypot(x, z)
    ridge = (x + z) % 4
    img = px.image(BRASS, np.where(z < 0, 4, 2))
    img[radius < 8, :3] = BRASS(0)
    inside = radius < 7
    img[inside, :3] = STEEL.map(np.choose(ridge[inside].astype(int), [0, 2, 4, 2]))
    return img


def footing():
    # At item scale one, 0.2 model units leave 3 mm above foot level.
    return model(sh.slab("Tread", sh.disc(19), -.8, .2, {**b.metal(BRASS), "top": grip()}))


@b.spatial
def soffit(face, w, h, where, seed):
    """The face seen from the deck has a recessed bearing and four tie bars."""
    x, _, z = b.MODEL.local(where)
    u, v = np.abs(x), np.abs(z)
    radius = np.hypot(x, z)
    img = px.image(COBALT, 2 + px.tiles(u, v, seed))
    img[np.maximum(u, v) > 15, :3] = COBALT(0)
    img[(np.abs(u - v) < 2) & (u + v < 28), :3] = STEEL(1)
    img[(np.abs(u - v) < 1) & (u + v < 28), :3] = BRASS(3)
    img[radius < 10, :3] = COBALT(0)
    img[radius < 9, :3] = BRASS.map(2 + (z[radius < 9] < 0))
    img[radius < 7, :3] = GRAPHITE(0)
    img[radius < 6, :3] = RED.map(2 + (x[radius < 6] > 0))
    img[radius < 4, :3] = STEEL(3)
    img[(radius < 4) & (v < 1), :3] = GRAPHITE(1)
    return img


def anchor():
    """A cross-bolted roof plate and a tapered brass socket for the cable end."""
    pieces = [
        *sh.slab("Bed", sh.rounded(32, 32, (3, 2, 1)), 0, 3, {**b.metal(COBALT), "bottom": soffit()}),
        *plate("Plinth", 22, 3, 5, STEEL, (5, 3, 2, 1)),
        *plate("Keeper", 20, 5, 8, RED, (5, 3, 2, 1)),
        *sh.slab("Socket", sh.disc(16), 8, 10, b.metal(BRASS)),
        *sh.slab("Collet", sh.disc(12), 10, 12, b.metal(GRAPHITE)),
    ]
    for x, z in CORNERS:
        pieces += [
            part("Clamp", (x * 12, 4.5, z * 12), (6, 3, 6), BRASS),
            part("Pin", (x * 12, 6.5, z * 12), (4, 1, 4), STEEL),
        ]
    for s in SIDES:
        pieces += [
            part("Rail", (s * 13.5, 4.5, 0), (5, 3, 10), COBALT),
            part("Rail", (0, 4.5, s * 13.5), (10, 3, 5), COBALT),
            part("Band", (s * 14.5, 6.5, 0), (3, 1, 8), BRASS),
            part("Band", (0, 6.5, s * 14.5), (8, 1, 3), BRASS),
        ]
    return model(pieces)


def sling(wide):
    """Four slim tension rods join the walking plate to the overhead socket."""
    pieces = []
    # Put the rods on the outer brass corner studs whenever a full car is present.
    span = 44 if wide else 13
    for x, z in CORNERS:
        a, c = x * span, z * span
        pieces += [
            part("Shoe", (a, 1, c), (6, 2, 6), STEEL),
            part("Cuff", (a, 3.5, c), (5, 3, 5), COBALT),
            part("Lock", (a, 6, c), (4, 2, 4), BRASS),
            part("Rod", (a, 32, c), (2, 50, 2), STEEL),
            part("Lock", (a, 58, c), (4, 2, 4), BRASS),
            part("Cap", (a, 60.5, c), (5, 3, 5), COBALT),
            part("Head", (a, 63, c), (6, 2, 6), STEEL),
        ]
        if wide:
            # A diagonal spar over each corner leaves the doorways open.
            pieces += [
                Box("Spar", (29 * x, 66.5, 29 * z), rot=quat("y", -45 * x * z),
                    size=(44, 4, 4), paint=b.metal(COBALT)),
                Box("Spine", (29 * x, 69, 29 * z), rot=quat("y", -45 * x * z),
                    size=(35, 1, 2), paint=b.metal(BRASS)),
                part("Joint", (a, 65, c), (5, 2, 5), COPPER),
                part("Stud", (a, 69, c), (4, 1, 4), BRASS),
            ]
    return model(pieces)


@b.painter
def deck_wall(face, w, h, seed):
    """A continuous brass belt above blue enamel, with louvres between the cast ribs."""
    x, y = px.grid(w, h)
    img = px.image(COBALT, 2 + px.tiles(x, y, seed, tw=5, th=3, p=.45))
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    px.inset(img, COBALT, 4, 2, w - 5, h - 3)
    for u in (0, w - 4):
        px.rect(img, STEEL, 1, u, 0, u + 3, h - 1)
        px.raised(img, STEEL, u, 0, u + 3, h - 1)
        for v in (2, h - 4):
            px.rivet(img, u + 1, v)
    for i in range(3):
        v = 5 + i * 4
        px.rect(img, GRAPHITE, 0, 9, v, 22, v + 1)
        px.rect(img, COBALT, 4, 10, v + 2, 21, v + 2)
    for u in (6, w - 8):
        px.rect(img, BRASS, 1, u, 5, u + 1, h - 6)
        px.rect(img, BRASS, 4, u, 5, u, h - 7)
    return img


@b.spatial
def edging(face, w, h, where, seed):
    """The same border on the platform and its control panel, even at four-way joins."""
    x, _, z = b.ROTOR.local(where)
    u, v = np.floor(16 - np.abs(x)), np.floor(16 - np.abs(z))
    rim = np.minimum(u, v)
    img = px.image(COBALT, 2 + px.tiles(u, v, seed))
    img[rim == 0, :3] = STEEL(2)
    img[rim == 1, :3] = BRASS(3)
    img[rim == 2, :3] = COBALT(0)
    cap = (u + v <= 8) & (rim >= 2)
    img[cap, :3] = BRASS.map(1 + ((u + v)[cap] % 3))
    img[(u == 3) & (v == 3), :3] = IVORY(3)
    img[(rim == 5) & (np.abs(x) < 10), :3] = BRASS(2)
    return img


@b.painter
def tread(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(COBALT, 2 + px.tiles(x, y, seed))
    # Shallow alternating grip bars catch the light on the walking surface.
    for i, j in product(range(3), range(4)):
        u, v = 3 + i * 8, 1 + 5 * j
        for k in range(3):
            a = u + (k if i % 2 else 2 - k)
            px.rect(img, COBALT, 0, a, v + k, a + 2, v + k)
            px.put(img, STEEL, 3, a + 1, v + k)
    px.inset(img, COBALT, 0, 0, w - 1, h - 1)
    for x in (1, w - 3):
        for y in (1, h - 3):
            px.rivet(img, x, y)
    return img


@b.painter
def lens(face, w, h, seed, state):
    """A large arrow in flight, a diamond at the landing and paired keys at rest."""
    x, y = px.grid(w, h)
    u, v = x - (w - 1) / 2, y - (h - 1) / 2
    ax, ay = np.abs(u), np.abs(v)
    img = px.image(GRAPHITE, 1 + px.tiles(x, y, seed, tw=3, th=3, p=.25))
    px.raised(img, BRASS, 0, 0, w - 1, h - 1)
    if w > 10:
        px.inset(img, COPPER, 1, 1, w - 2, h - 2)
    radius = min(w, h) // 2 - (2 if w > 10 else 1)
    if state in ("Up", "Down"):
        along = v if state == "Up" else -v
        arrow = ((along <= 0) & (ax <= along + radius + .5)) | ((along > 0) & (ax <= max(1, radius // 3)))
        arrow &= ay < radius
        rim = (along <= 0) & (ax > along + radius - .8)
        img[arrow, :3] = LIGHTS[state].map(3 + (u[arrow] < 0) - (along[arrow] > radius - 2))
        img[arrow & rim, :3] = IVORY(3)
    elif state == "On":
        gleam = ax + ay
        img[(gleam <= radius) & (gleam > radius - 2), :3] = TEAL(3)
        img[(ay < 1) & (ax <= radius - 1), :3] = IVORY(3)
        if w > 10:
            img[(ay < 2) & (ax < 2), :3] = TEAL(4)
    else:
        # Two unlit chevrons surround a single red enamel key.
        chevron = (ax + ay <= radius) & (ax + ay > radius - 2) & (ay >= radius * .45)
        img[chevron, :3] = BRASS.map(3 + (v[chevron] < 0))
        button = (ax <= radius * .6) & (ay <= max(1, radius // 4))
        img[button, :3] = RED.map(2 + (v[button] < 0) + (u[button] < 0))
    return img


@b.painter
def strip(face, w, h, seed, state):
    x, y = px.grid(w, h)
    if state == "On":
        image = px.image(TEAL, np.where((x == 1) & (y % 5 != 4), 4, 1))
    else:
        phase = (y if state == "Up" else -y) % 10
        image = px.image(GRAPHITE, 1 + (phase > 5).astype(int))
        band = (phase < 5) & ((x == 1) | (phase > 0))
        image[band, :3] = LIGHTS[state].map(4 - phase[band] // 2 - (x[band] != 1))
        if state:
            image[phase == 1, :3] = IVORY(3)
    return image


def light_strip(side, pos, state, upright=False):
    # The travelling reflection runs up or down the rail. Only expose the
    # lamp face so the animation can't scroll onto the edge of the housing.
    return Box("RailLightL" if side < 0 else "RailLightR", pos,
               size=(3, 20, 1) if upright else (3, 1, 20),
               faces=("front",) if upright else ("top",), slides=10 if state in ("Up", "Down") else 0,
               paint=strip(state), shading="fullbright" if state else "standard")


def deck(controls, state=""):
    pieces = [
        Box("Sole", (0, 1.5, 0), size=(32, 3, 32), paint={**b.metal(STEEL), "bottom": inset_panel(COBALT)}),
        Box("Apron", (0, 13, 0), size=(32, 20, 32), paint={**b.metal(COBALT), "*": deck_wall()}),
        part("Band", (0, 24, 0), (32, 2, 32), BRASS),
        part("Sill", (0, 28, 0), (32, 6, 32), COBALT),
    ]
    border = np.ones((32, 32), dtype=bool)
    border[3:29, 6:26] = False
    pieces += sh.slab("Inlay", border, 31, 32, {**b.metal(COBALT), "top": edging()})
    if controls:
        pieces.append(Box("Pad", (0, 31.5, 0), size=(20, 1, 20), faces=("top",), paint=lens(state),
                          shading="fullbright" if state else "standard"))
        for s in SIDES:
            pieces.append(light_strip(s, (11.5 * s, 31.5, 0), state))
    else:
        pieces.append(Box("Tread", (0, 31.5, 0), size=(26, 1, 20), faces=("top",), paint=tread()))
    return model(pieces)


def drum():
    # Local Y becomes the shaft axis. A brass drive wheel and a red brake
    # wheel flank the rope bed, leaving both steel ends exposed.
    parts = stub_axle()
    parts += sh.slab("Wind", sh.disc(16), -8, 8, {**b.metal(COPPER), "*": spool()})
    for s in SIDES:
        y = 9 * s
        parts += plate("Cheek", 19, y - 1, y + 1, RED, (5, 3, 2))
    parts += plate("Brake", 17, -12, -10, GRAPHITE, (4, 2, 1))
    parts += plate("Drive", 17, 10, 12, BRASS, (4, 2, 1))
    parts += sh.teeth("Tooth", 8, [(7, 11, 4, 3)], b.metal(BRASS), y=11.625,
                      faces=("left", "right", "front", "back", "top", "bottom"))
    for s in SIDES:
        y = 12.5 * s
        parts += plate("Well", 13, y - .5, y + .5, GRAPHITE, (3, 1))
        for i in range(4):
            a = 90 * i
            parts.append(Box("Spoke", sh.turned((6, s * 13.5, 0), a), rot=quat("y", a),
                             size=(4, 1, 2), paint=b.metal(RED if s < 0 else STEEL)))
        y = 14 * s
        parts += sh.slab("Boss", sh.disc(10), y - 1, y + 1, b.metal(BRASS))
    return cross_axis(parts)


def pulley():
    pieces = [
        drum(),
        *plate("Skirt", 30, 2, 4, COBALT, (4, 2, 1, 1)),
        *sh.slab("Fairlead", sh.disc(12), 0, 2, b.metal(BRASS)),
        *plate("Throat", 10, 4, 8, GRAPHITE),
        part("Guide", (0, 5, 10), (17, 2, 6), COPPER),
        *plate("Canopy", 30, 28, 30, COBALT, (4, 2, 1, 1)),
        *plate("Hood", 20, 30, 32, RED, (3, 1), depth=14),
        Box("Spindle", (0, 11, 13.5), size=(26, 2, 2), paint=b.metal(STEEL)),
        Box("Backrail", (0, 19, -13), size=(24, 3, 3), paint=b.metal(COPPER)),
    ]
    for x, z in CORNERS:
        pieces += [
            part("Pier", (13 * x, 16, 13 * z), (4, 16, 4), COBALT),
            part("Heel", (12.5 * x, 6, 13 * z), (6, 4, 5), BRASS),
            part("Tie", (12.5 * x, 26, 13 * z), (6, 4, 5), RED),
            part("Fastener", (13 * x, 26, 15.5 * z), (3, 2, 1), BRASS),
        ]
    for s in SIDES:
        pieces += [
            part("Lintel", (0, 26.5, 13 * s), (19, 3, 4), COBALT),
            part("Bridge", (14.5 * s, 26.5, 0), (2, 3, 19), COBALT),
            part("Rib", (0, 31, 9 * s), (14, 2, 2), BRASS),
            part("Keeper", (12 * s, 31, 0), (3, 2, 8), BRASS),
            part("Journal", (12 * s, 11, 13.5), (4, 4, 4), RED),
        ]
    # The lead screw traverses the guide eye while the rope winds.
    pieces.append(Node("Traveler", children=[
        line("Feed", (0, 11, 9), 10),
        part("Slide", (0, 11, 12.5), (7, 6, 3), RED),
        part("Eye", (0, 11, 14.5), (5, 4, 1), BRASS),
        part("Pin", (0, 11, 15.5), (2, 2, 1), STEEL),
    ]))
    return model(pieces)


@b.spatial
def crown(face, w, h, where, seed, indicator):
    x, _, z = b.MODEL.local(where)
    u, v = np.floor(np.abs(x)), np.floor(np.abs(z))
    img = px.image(COBALT, 2 + px.tiles(u, v, seed))
    edge = np.minimum(13 - u, 6 - v)
    img[edge < 1, :3] = COBALT(0)
    img[(edge == 1) & (u + v < 17), :3] = BRASS(3)
    for i in (9, 10):
        img[(u == i) & (v < 3), :3] = STEEL(13 - i)
    if indicator:
        img[(u < 7) & (v < 4), :3] = RED(2)
        img[(u < 6) & (v == 3), :3] = RED(4)
        img[(u < 5) & (v == 1), :3] = RED(0)
    else:
        # Two copper pads connect to the repeater directly above.
        pad = (u >= 2) & (u < 7) & (v < 3)
        img[pad, :3] = COPPER.map(1 + (x[pad] < 0) + (z[pad] < 0))
        img[(u == 4) & (v < 2), :3] = BRASS(4)
    return img


def station(indicator, state=""):
    # The brass collars meet so the call button and its optional indicator
    # stack into a single column. Recess both lights behind raised guards.
    pieces = [
        *plate("Base", 28, 0, 2, COBALT, depth=14),
        *sh.slab("Crown", sh.rounded(28, 14), 30, 32, {**b.metal(COBALT), "top": crown(indicator)}),
        part("Collar", (0, 2.5, 0), (26, 1, 12), BRASS),
        part("Cornice", (0, 29.5, 0), (26, 1, 12), BRASS),
        Box("Cabinet", (0, 16, 0), size=(24, 26, 10),
            paint={**b.metal(COBALT), "back": inset_panel(COBALT)}),
        part("Mount", (0, 16, 5.5), (18, 26, 1), COBALT),
    ]
    for s in SIDES:
        pieces += [
            part("Guard", (13 * s, 16, .5), (2, 26, 11), BRASS if indicator else STEEL),
            light_strip(s, (10.5 * s, 16, 5.5), state, True),
        ]
        for y in (4.5, 27.5):
            pieces += [
                part("Clamp", (10.5 * s, y, 5.5), (3, 3, 1), COPPER),
                part("Bolt", (10.5 * s, y, 6.5), (2, 2, 1), BRASS),
            ]
        pieces += [
            part("Rib", (6 * s, 16, -5.5), (2, 18, 1), BRASS),
            part("BackCap", (0, 16 + 10 * s, -5.5), (14, 2, 1), STEEL),
        ]

    if indicator:
        # A tall front lens and a smaller rear repeater. The front signal
        # lug remains visible with another indicator or wall behind it.
        pieces += [
            Box("Glass", (0, 16, 7), size=(18, 20, 2),
                paint={**b.metal(BRASS), "front": lens(state)}, shading="fullbright" if state else "standard"),
            Box("Repeat", (0, 16, -6), size=(10, 14, 2),
                paint={**b.metal(BRASS), "back": lens(state)}, shading="fullbright" if state else "standard"),
            part("Output", (0, 4.5, 7), (10, 3, 2), COPPER),
            part("Terminal", (0, 4.5, 8.5), (6, 2, 1), RED, 3 if state == "On" else 1, state == "On"),
            part("Lintel", (0, 27.5, 7), (14, 3, 2), BRASS),
        ]
    else:
        # The key projects beyond the bezel. When the car arrives it
        # depresses briefly and the lit diamond stays visible until departure.
        pieces += [
            sh.standing("Bezel", (0, 16, 6), "+Z", [
                *plate("Rim", 18, 0, 2, BRASS, (4, 2, 1)),
                *plate("Socket", 16, 2, 3, GRAPHITE, (4, 2, 1)),
            ]),
            Node("Push", children=[
                sh.standing("Button", (0, 16, 9), "+Z", [*plate("Key", 14, 0, 3, RED, (3, 1))]),
                Box("Face", (0, 16, 12.5), size=(10, 10, 1),
                    paint={**b.metal(RED), "front": lens(state)}, shading="fullbright" if state else "standard"),
            ]),
            part("Socket", (0, 16, -5.5), (10, 10, 1), COPPER),
            part("Plug", (0, 16, -6.5), (6, 6, 1), STEEL),
        ]
        for s in SIDES:
            pieces += [
                part("Lip", (0, 16 + 11 * s, 7), (14, 2, 2), BRASS),
                part("Slot", (0, 16 + 11 * s, 8.5), (8, 1, 1), GRAPHITE),
            ]
    return model(pieces)


def gate(opened):
    """Two banks of interlocking leaves nest between the front and rear jambs."""
    pieces, moves, hit = [], {}, []
    for s in SIDES:
        post = 14.5 * s
        hit.append(((post - 1.5, 0, -8), (post + 1.5, 32, 8)))
        for z in SIDES:
            pieces += [
                part("Post", (post, 16, z * 6), (3, 26, 2), COBALT),
                part("Rail", (post, 15, z * 7.5), (1, 18, 1), BRASS),
                part("Brake", (post, 4, z * 7.5), (3, 2, 1), RED),
                part("Light", (post, 27, z * 7.5), (3, 3, 1), TEAL if opened else AMBER, 3, True),
            ]
        pieces += [
            part("Boot", (post, 1.5, 0), (3, 3, 16), STEEL),
            part("Capital", (post, 30.5, 0), (3, 3, 16), BRASS),
        ]
        for k in range(5):
            # Adjacent bars overlap by half a texel and have separate tracks
            # in depth. The innermost pair carries the two halves of the lock.
            x, z = s * (1.5 + 2.5 * k), 2 * k - 4
            leaf = [
                part("Lower", (0, 5, 0), (3, 4, 2), BRASS),
                part("Upper", (0, 26, 0), (3, 4, 2), RED),
                part("Band", (0, 28.5, 0), (3, 1, 2), BRASS),
            ]
            if k:
                leaf += [
                    part("Picket", (0, 14, 0), (2, 14, 2), STEEL),
                    part("Rivet", (0, 22, 0), (3, 2, 2), COPPER),
                    part("Tip", (0, 23.5, 0), (2, 1, 2), STEEL),
                ]
            else:
                leaf += [
                    part("Spine", (0, 10, 0), (3, 6, 2), COBALT),
                    part("Lock", (0, 16, 0), (3, 6, 2), BRASS),
                    part("Spine", (0, 21.5, 0), (3, 5, 2), COBALT),
                ]
            name = ("West" if s < 0 else "East") + str(k)
            resting = post if opened else x
            pieces.append(Node(name, (resting, 0, z), children=leaf))
            offset = (x - post) if opened else (post - x)
            moves[name] = [(0, GATE_FRAMES - 1, (offset, 0, 0), (0, 0, 0))]
            if not opened:
                hit.append(((x - 1.5, 3, z - 1), (x + 1.5, 29, z + 1)))
    return model(pieces), moves, hit


def clip(name, tracks):
    path = f"{FOLDER}/{name}.blockyanim"
    b.write_small_json(COMMON / path, tracks)
    return path


def pack(name, body, poses=()):
    body.pack()
    b.write_report(PREFIX + name, body, METALS, poses)
    assert sum(1 for _ in body._walk()) <= 143
    lo, hi = body.bounds()
    assert np.all(lo >= np.array([-16, 0, -16]) - .001) and np.all(hi <= np.array([16, 32, 16]) + .001)


def shell(name, body, poses=(), shared_model=None):
    pack(name, body, poses)
    path = f"{FOLDER}/{name}"
    mesh = path + ".blockymodel"
    if shared_model:
        # The two directions share an identical packed layout.
        other, mesh = shared_model
        assert body.to_json() == other.to_json()
    else:
        b.write_small_json(COMMON / mesh, body.to_json())
    save_png(body.texture, COMMON / (path + ".png"))
    return {"CustomModel": mesh, "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}]}


def collision(name, bounds):
    key = PREFIX + name
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
    return {"HitboxType": key, "InteractionHitboxType": key}


def emit(name, body, skin, states, craft, *, pitch=20, yaw=-31):
    key = PREFIX + name
    structure = name in ("Anchor", "Post", "Girder")
    components = {} if structure else {"KineticElevatorStop": {}}
    if structure:
        states["Sliding"] = {"DrawType": "Empty", "Material": "Solid",
                             "HitboxType": key, "InteractionHitboxType": key}
    if name == "Pulley":
        components = {
            "KineticElevator": {},
            "InfiniteKinetic": {"Shape": "Shaft", "Axis": "X", "Impact": 4, "Sound": "SFX_Kinetic_Gears",
                                "SoundBySpeed": "Bands", "SoundEvery": b.MACHINE_SOUND_EVERY},
        }
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        **skin,
    }
    if states:
        block["State"] = {"Definitions": states}
    if components:
        block["BlockEntity"] = {"Components": components}
    block.update({
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#174389",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
    })
    if not structure and name not in ("Controls", "Platform"):
        block["VariantRotation"] = "NESW"
    hint = {"Pulley": "Brake", "Controls": "Ride", "Contact": "Call"}.get(name)
    if hint:
        block["InteractionHint"] = f"kinetic.interactionHints.elevator{hint}"
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_UseElevator"}]}}
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(body, yaw=yaw, pitch=pitch), COMMON / icon)
    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Machines"], "Recipe": craft, "PlayerAnimationsId": "Block",
        "Icon": icon, "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        **b.held_item(b.KINETIC, key, body, miniature=True, center_height=True),
        "BlockType": block,
    }
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)
    return item


def display(name, body, item=None, moving=False, *, pivot=16):
    """An origin-centred item display can cross a block boundary without a visual jump."""
    prop = copy(body)
    prop.nodes = [Node("Slide", (0, -pivot, 0), children=body.nodes)]
    key = ("Kinetic_Sliding_Elevator_" if item is not None else PREFIX) + name
    path = f"Items/Infinite/Kinetic/Elevator/{name}"
    b.write_small_json(COMMON / (path + ".blockymodel"), prop.to_json())
    if item is None:
        icon = f"Icons/ItemsGenerated/{key}.png"
        save_png(b.render_icon(body, yaw=-27, pitch=56 if name == "Footing" else 16), COMMON / icon)
        label = "kinetic.items." + (key if name == "Footing" else PREFIX + "Cable") + ".name"
    else:
        icon, label = item["Icon"], item["TranslationProperties"]["Name"]
    if item is not None and not moving:
        texture = item["Texture"]
    else:
        texture = path + ".png"
        save_png(body.texture, COMMON / texture)
    write_json(ITEMS / f"Items/Infinite/{key}.json", {
        "TranslationProperties": {"Name": label}, "Icon": icon, "Variant": True,
        "Model": path + ".blockymodel", "Texture": texture,
        "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
    })


def rigging():
    b._made[0] = 63000
    body = pulley()
    poses = [{"Rotor": quat("x", deg), "Traveler": (5 * np.sin(np.radians(deg)), 0, 0)}
             for deg in (15, 45, 90, 135, 180, 225, 270, 315)]
    skin = shell("Pulley", body, poses)
    # Keep the open windows between the drum and pillars clear. The moving
    # winch occupies its swept volume, including the guide and exposed axle.
    bounds = [
        box(12, 0, 2), box(30, 2, 4), box(27, 4, 28, 18), box(27, 8, 24, 24),
        box(30, 10, 22, 12), box(32, 11, 21, 10), box(31, 25, 28, 30),
        box(30, 28, 30), box(20, 30, 32, 20), box(27, 30, 32, 8),
        ((-8.5, 4, 7), (8.5, 14, 16)), ((-14, 9, 11), (14, 13, 15.5)),
        ((-12, 17.5, -14.5), (12, 20.5, -11.5)),
    ]
    for x, z in CORNERS:
        bounds.append(((12.5 * x - 3, 4, 13 * z - 2.5), (12.5 * x + 3, 28, 13 * z + 2.5)))
    skin.update(collision("Pulley", bounds))
    states = {}
    for sign in (1, -1):
        motion = anim.machine({}, spins={"Rotor": ("x", sign)}, strokes={"Traveler": ((5 * sign, 0, 0), 1, 0)})
        if sign == 1:
            skin.update(CustomModelAnimation=clip("Wind", motion), CustomModelAnimationSpeed=0, Looping=True)
        else:
            states["Reverse"] = {"CustomModelAnimation": clip("Unwind", motion)}
    emit("Pulley", body, skin, states,
         recipe(1, Kinetic_Rope_Pulley=1, Kinetic_Precision_Drive=1, Kinetic_Plate_Bronze=2, Ingredient_Fibre=4),
         yaw=-42, pitch=18)
    for end in (False, True):
        b._made[0] = 64000
        name = "Cable_End" if end else "Cable"
        body = cable(end)
        pack(name, body)
        display(name, body)


def cabin_parts():
    """Columns meet the low brass rail on the underside of the cable socket."""
    b._made[0] = 64000
    post = [
        *plate("Foot", 20, 0, 2, COBALT), *plate("Shoe", 16, 2, 4, BRASS),
        *plate("Column", 12, 4, 28, GRAPHITE), *plate("Crown", 16, 28, 30, BRASS),
        *plate("Capital", 20, 30, 32, COBALT),
    ]
    for s in SIDES:
        for x, z in ((s, 0), (0, s)):
            def stripe(tag, y, out, w, h, metal, lit=False):
                size = (1, h, w) if x else (w, h, 1)
                post.append(part(tag, (x * out, y, z * out), size, metal, lit=lit))
            stripe("Runner", 16, 6.5, 6, 24, BRASS)
            stripe("Channel", 16, 7.5, 4, 19, COBALT)
            stripe("Light", 16, 8.5, 2, 11, AMBER, True)
    girder = [*plate("Rail", 32, 0, 3, COBALT, (3, 2, 1)),
              *plate("Gilt", 29, 3, 4, BRASS), *plate("Casing", 26, 4, 6, GRAPHITE)]
    for x, z in CORNERS:
        girder += [part("Strap", (x * 10, 6.5, z * 10), (5, 1, 5), COBALT),
                   part("Stud", (x * 10, 7.5, z * 10), (3, 1, 3), BRASS)]
    for s in SIDES:
        girder += [part("Clip", (s * 15, 4.5, 0), (2, 3, 10), BRASS),
                   part("Clip", (0, 4.5, s * 15), (10, 3, 2), BRASS)]
    for name, pieces, bounds, craft in (
        ("Post", post, [box(20, 0, 4), box(18, 4, 28), box(20, 28, 32)],
         recipe(4, Ingredient_Bar_Iron=3, Kinetic_Plate_Bronze=1)),
        ("Girder", girder, [box(32, 0, 6), box(26, 6, 8)],
         recipe(3, Kinetic_Plate_Iron=2, Ingredient_Bar_Bronze=1)),
    ):
        body = model(pieces)
        skin = shell(name, body)
        skin.update(collision(name, bounds))
        item = emit(name, body, skin, {}, craft, pitch=22 if name == "Post" else 42)
        display(name, body, item)


def suspension():
    b._made[0] = 64100
    body = anchor()
    skin = shell("Anchor", body)
    # No block entity or support dependency. The glued roof transports the
    # real plate just like its building blocks, even on a partial trip.
    bounds = [box(32, 0, 3), box(22, 3, 8), box(16, 8, 10), box(12, 10, 12),
              box(32, 3, 7, 10), box(10, 3, 7, 32)]
    for a, c in CORNERS:
        bounds.append(((a * 12 - 3, 3, c * 12 - 3), (a * 12 + 3, 7, c * 12 + 3)))
    skin.update(collision("Anchor", bounds))
    item = emit("Anchor", body, skin, {},
                recipe(1, Kinetic_Linear_Chassis=1, Kinetic_Plate_Bronze=2, Ingredient_Bar_Iron=2), pitch=28)
    display("Anchor", body, item)
    for wide in (False, True):
        b._made[0] = 64200
        name = "Sling_Wide" if wide else "Sling"
        frame = sling(wide)
        frame.pack()
        b.write_report(PREFIX + name, frame, METALS)
        display(name, frame, item, moving=True, pivot=32)
    b._made[0] = 64300
    disc = footing()
    disc.pack()
    b.write_report(PREFIX + "Footing", disc, METALS)
    display("Footing", disc, pivot=0)


def gates():
    states = {}
    for opened in (False, True):
        b._made[0] = 65000
        name = "Gate_Open" if opened else "Gate"
        body, moves, hit = gate(opened)
        poses = [{n: (steps[0][2][0] * t, 0, 0) for n, steps in moves.items()} for t in (.25, .5, .75, 1)]
        look = shell(name, body, poses)
        look.update(collision(name, hit))
        look.update(CustomModelAnimation=clip(name, anim.unfolding(moves, {}, GATE_FRAMES)),
                    CustomModelAnimationSpeed=1, Looping=False)
        if opened:
            states["Open"] = look
        else:
            closed, skin = body, look
    states["Sliding"] = {"DrawType": "Empty"}
    states["SlidingOpen"] = {"DrawType": "Empty", "HitboxType": states["Open"]["HitboxType"],
                             "InteractionHitboxType": states["Open"]["InteractionHitboxType"]}
    emit("Gate", closed, skin, states, recipe(2, Kinetic_Plate_Iron=2, Kinetic_Cogwheel=1, Ingredient_Bar_Bronze=1),
         yaw=-23, pitch=13)


def landings():
    # A single native hard collision carries walkers. The little brass plate is
    # concealed inside the floor. Its hit box expands to cover the actual deck.
    write_json(b.KINETIC / "Server/Models/Infinite/Kinetic_Elevator_Surface.json", {
        "Model": "Items/Infinite/Kinetic/Elevator/Footing.blockymodel",
        "Texture": "Items/Infinite/Kinetic/Elevator/Footing.png",
        "HitBox": {"Min": {"X": -.5, "Y": 0, "Z": -.5}, "Max": {"X": .5, "Y": .125, "Z": .5}},
        "EyeHeight": .0625,
    })
    # Keep the old solid shapes for unoccupied, orphaned and saved cars.
    partial = {}
    for height in range(1, 32):
        legacy = height % 8 == 0
        state = f"Sliding{height // 8}" if legacy else f"SlidingStep{height}"
        key = PREFIX + (f"Deck_{height // 8}" if legacy else f"Deck_Step_{height}")
        hit = hitbox_json([box(32, 0, height)])
        # A 1/32 boundary is exact and may need five decimal places.
        hit["Boxes"][0]["Max"]["Y"] = height / 32
        write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hit)
        partial[state] = {"DrawType": "Empty", "Material": "Solid", "HitboxType": key, "InteractionHitboxType": key}
    lights = {}
    for state, travel in (("Up", -20), ("Down", 20)):
        tracks = anim.sliding({k: (travel, 10) for k in ("RailLightL", "RailLightR")}, {})
        lights[state] = clip("Travel_" + state, tracks)
    press = anim.unfolding({"Push": [(0, 5, (0, 0, 0), (0, 0, -1.5)),
                                    (5, 13, (0, 0, -1.5), (0, 0, 0))]}, {}, 14)
    recipes = {
        "Platform": recipe(4, Kinetic_Linear_Chassis=1, Kinetic_Plate_Iron=2, Wood_Planks=4),
        "Controls": recipe(1, Kinetic_Elevator_Platform=1, Kinetic_Control_Circuit=1,
                           Kinetic_Plate_Bronze=1, Kinetic_Contact=1),
        "Contact": recipe(1, Kinetic_Contact=1, Kinetic_Plate_Copper=1, Kinetic_Plate_Bronze=1),
        "Indicator": recipe(1, Kinetic_Plate_Copper=2, Kinetic_Plate_Bronze=1, Ingredient_Crystal_Cyan=1),
    }
    for name, craft in recipes.items():
        floor = name in ("Platform", "Controls")
        indicator = name == "Indicator"
        states, bodies = {}, {}
        variants = ("",) if name == "Platform" else ("", "Up", "Down", "On")
        for state in variants:
            b._made[0] = 66000 if floor else 67000
            body = deck(name == "Controls", state) if floor else station(indicator, state)
            bodies[state] = body
            poses = [{"Push": (0, 0, -z)} for z in (.75, 1.5)] if name == "Contact" and state == "On" else []
            shared = (bodies["Up"], states["Up"]["CustomModel"]) if state == "Down" else None
            look = shell(name + ("_" + state if state else ""), body, poses, shared)
            if not state:
                skin = look
                continue
            if state in lights:
                look.update(CustomModelAnimation=lights[state], CustomModelAnimationSpeed=1, Looping=True)
            elif poses:
                look.update(CustomModelAnimation=clip("Press", press), CustomModelAnimationSpeed=1, Looping=False)
            states[state] = look

        if floor:
            hit = collision(name, [box(32, 0, 32)])
            states["Sliding"] = {"DrawType": "Empty", "Material": "Solid", **hit}
            states.update(partial)
            # While the car carries walkers, leave the block target at the visible
            # floor and recess the solid backup so it can't stair-step the client.
            for height in range(1, 33):
                key = PREFIX + f"Undertray_{height}"
                if name == "Platform":
                    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", {"Boxes": [{
                        "Min": {"X": 0, "Y": (height - 32) / 32, "Z": 0},
                        "Max": {"X": 1, "Y": (height - 22) / 32, "Z": 1},
                    }]})
                target = hit if height == 32 else list(partial.values())[height - 1]
                states[f"SlidingRide{height}"] = {"DrawType": "Empty", "Material": "Solid",
                                                "HitboxType": key, "InteractionHitboxType": target["HitboxType"]}
        else:
            bounds = [box(28, 0, 2, 14), box(28, 2, 30, 12), box(28, 30, 32, 14),
                      ((-5, 9, -7), (5, 23, -6)), ((-9, 3, 6), (9, 29, 9))]
            if not indicator:
                bounds.extend([((-7, 9, 9), (7, 23, 12)), ((-5, 11, 12), (5, 21, 13))])
            hit = collision(name, bounds)
        skin.update(hit)
        item = emit(name, bodies[""], skin, states, craft, pitch=45 if floor else 16, yaw=-31 if floor else -24)
        if floor:
            display(name, bodies[""], item)
            if name == "Controls":
                for state in (*lights, "On"):
                    display(name + "_" + state, bodies[state], item, moving=True)


def build_elevators():
    seed = b._made[0]
    try:
        rigging()
        cabin_parts()
        suspension()
        landings()
        gates()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_elevators()
