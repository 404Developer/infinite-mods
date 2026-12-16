"""Crystal tower, stackable prism rings, cell reclamation bench and crystal cartridges."""

import copy
import json

import numpy as np

import build as b
import storage
from infinite_art import anim, outline, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, CABLE_RED, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from mining import miniature
from oil_processing import check_motion, rounded, snapshot
from steam_devices import frame, identify

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
BOXES = ROOT / "Server/Item/Block/Hitboxes/Infinite"
PATH = "Blocks/Infinite/Circuitry/CrystalPlant/"
BASE = "Crystal_Reactor"
RING = "Prism_Ring"
BENCH = "Cell_Reclaimer"
ROD = "Prism_Rod"
KEY = "Circuitry_"
RAMPS = (*px.CIRCUITRY, TEAL, COPPER, CABLE_RED)
REST = (0, 0, 0)
AXIS = (0, 0, -32)
FIT, RISE, RUN = 60, 120, 120
IDLE, LIVE, WARN, BROKEN = range(4)


@b.painter
def jewel(face, w, h, seed, ramp, cracked=False):
    """Hard angled facets, a bright reflected slash and a vein in a depleted stone."""
    x, y = px.grid(w, h)
    u = (2 * x + 1) * 13 // (2 * w)
    v = (2 * y + 1) * 13 // (2 * h)
    shade = np.array([0, 1, 3, 2, 1, 1, 3, 3, 2, 1, 0, 2, 1])[u]
    shade += (v < 4) - (v > 9).astype(int)
    shade += (v < u - 2) & (v * 2 > u - 3)
    img = px.image(ramp, shade)
    glint = ((x + y == w // 2) | ((v + u > 6) & (v + u < 10) & (u < 6)))
    img[glint, :3] = PEARL(4) if not cracked else PEARL(0)
    if cracked:
        vein = np.array([9, 8, 7, 5, 6, 7, 8, 5, 4, 3, 4, 5, 6])[v]
        img[abs(u - vein) <= 1, :3] = FRAME(0)
        img[(u == vein) | ((v == 7) & (u > 9)), :3] = CABLE_RED(4)
    return img


@b.painter
def panel(face, w, h, seed, mode, ring=False):
    """A cut gem inside two charge bars. The alarm replaces it with an amber chevron."""
    x, y = px.grid(w, h)
    u, v = abs(x - w // 2), y - h // 2
    img = px.image(FRAME, (y == 0).astype(int) + (x % 5 == 0))
    icon = (u + abs(v) == 3) | ((u + abs(v) <= 1) & (not ring))
    if mode == WARN:
        icon = ((u == (v + 3) // 2) & (v >= -3) & (v <= 3)) | ((u == 0) & (v == 2))
    elif mode == BROKEN:
        icon = (abs(v) == u) & (u < 4)
    bar = (abs(v) < 2) & (u > 5) & (u < w // 2 - 1) & (u % 3 != 0)
    img[bar, :3] = (TEAL, EMERALD, CABLE_RED, FRAME)[mode](3)
    img[icon, :3] = (VIOLET, PEARL, AMBER, CABLE_RED)[mode](4)
    img[(abs(v) == 3) & (u > 4) & (u < w // 2 - 1), :3] = DEEP_TEAL(3)
    return img


@b.spatial
def etching(face, w, h, where, seed, ring):
    """Eight paired copper paths meet a stepped register on the tower floor."""
    x, _, z = b.Frame(AXIS).local(where)
    radius = np.hypot(x, z).astype(int)
    u = np.maximum(abs(x), abs(z)).astype(int)
    v = np.minimum(abs(x), abs(z)).astype(int)
    noise = px.tiles(x, z, seed, tw=4, th=3, p=.43)
    img = px.image(DEEP_TEAL if ring else FRAME, 2 + noise)
    mask = ((radius % 6) == 1) & (radius < 36)
    img[mask | (v % 9 == 8), :3] = FRAME(1)
    img[(radius == 18) | (radius == 32), :3] = COPPER(3)
    img[(radius == 33) & (u % 4 < 2), :3] = AMBER(3)
    trace = ((v == 8) | (u - v == 4)) & (radius > 16) & (radius < 39)
    img[trace, :3] = COPPER(4)
    img[(v == 9) & (u > 13) & (u < 38), :3] = FRAME(0)
    img[(u > 42) & (v < 31), :3] = PEARL(1)
    for a, c in ((39, 7), (32, 25), (26, 10), (20, 17)):
        eye = np.maximum(abs(u - a), abs(v - c))
        img[eye < 2, :3] = FRAME(0)
        img[eye == 0, :3] = PEARL(3)
    return img


def glow(name, pos, size, ramp, active=True):
    return Box(name, pos, size=size, paint=jewel(ramp), shading="fullbright" if active else "standard")


def beacon(mode):
    return (DEEP_TEAL, EMERALD, AMBER, CABLE_RED)[mode]


@b.painter
def rails(face, w, h, seed, mode, ring):
    """An overhead way to read each ring, even when standing above a tall stack."""
    x, y = px.grid(w, h)
    img = px.image(DEEP_TEAL if ring else FRAME, 2 + px.tiles(x, y, seed, tw=3, th=2))
    x = np.minimum(x, w - 1 - x)
    img[(y == 0) | (y == h - 1), :3] = PEARL(1) if ring else FRAME(3)
    img[(x < 5) & (x % 2 == 1), :3] = FRAME(0)
    img[(x > 5) & (y == 2), :3] = beacon(mode)(3)
    img[(x == 9 + abs(y - 2)) | (x == 6 + abs(y - 2)), :3] = PEARL(4)
    return img


def command(ring):
    """Match the workshop's closed case. An open collar marks an expansion ring."""
    parts = [n for n in b.workshop_base(False).nodes if not n.name.startswith(("Rail_", "Cell"))]
    parts += rounded("Seat", 0, 0, 20, 20, 30, 31, b.metal(DEEP_TEAL), (4, 4, 2, 2))
    for i in range(4):
        a = 90 * i
        parts.append(Box("Tab" + str(i), sh.turned((0, 31.5, 7), a), rot=quat("y", a),
                         size=(8, 1, 3), paint=b.metal(PEARL if ring else COPPER)))
    parts.append(glow("Marker", (0, 31.5, 0), (7, 1, 7), TEAL if ring else VIOLET))
    return Model(parts)


def prism_rod():
    parts = [
        *rounded("Foot", 0, 0, 22, 22, 0, 3, b.metal(FRAME), (4, 4, 2, 2)),
        *rounded("Boot", 0, 0, 16, 16, 3, 6, b.enamel(), (4, 4, 2, 2)),
        Box("Charge", (0, 6.5, 0), size=(12, 1, 12), paint=b.metal(COPPER)),
        glow("Crystal", (0, 16, 0), (8, 18, 8), VIOLET),
        Box("Head", (0, 26, 0), size=(12, 2, 12), paint=b.metal(COPPER)),
        *rounded("Latch", 0, 0, 16, 16, 27, 30, b.enamel(), (4, 4, 2, 2)),
        glow("Cap", (0, 31, 0), (9, 2, 9), TEAL),
    ]
    for i in range(4):
        a = 90 * i
        parts += [
            Box("Guard", sh.turned((5.5, 16, 5.5), a), size=(2, 20, 2), paint=b.metal(DEEP_TEAL)),
            Box("Link", sh.turned((5.5, 16, 5.5), a), size=(3, 4, 3), paint=b.metal(COPPER)),
        ]
    return identify(Model(parts))


# All tower nodes are relative to the rod. The controller sits one block forward.
EDGE = (15, 15, 13, 13, 11, 11, 9, 9, 7, 7, 5, 5, 3, 3, 1)
GRID = (-32, 0, 32)


@b.painter
def coupling(face, w, h, seed, trim):
    """Four corner bolts, a bright compression ring and a dark square keyway."""
    x, y = px.grid(w, h)
    u, v = np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y)
    bevel = np.minimum(np.minimum(u, v), u + v - 1)
    light = (y < h // 2).astype(int) + (x < w // 2)
    img = px.image(FRAME, light + 1)
    edge = (bevel == 1) | ((bevel == 0) & (u + v > 3))
    img[edge] = px.image(trim, 1 + light)[edge]
    img[(u == 1) & (v == 1), :3] = PEARL(4)
    img[bevel == 2, :3] = FRAME(0)
    img[bevel == 3, :3] = DEEP_TEAL(3)
    img[bevel >= 4, :3] = FRAME(0)
    img[(u >= w // 2 - 1) & (v == 3), :3] = COPPER(4)
    return img


def flange(face, trim):
    return {**b.metal(FRAME), face: coupling(trim)}


def plinth(ring):
    parts = [
        *rounded("Foot", 0, 0, 86, 86, .88, 2, b.metal(FRAME), EDGE[2:]),
        *rounded("Shell", 0, 0, 90, 90, 2, 6, b.metal(DEEP_TEAL) if ring else b.enamel(), EDGE),
        *rounded("Table", 0, 0, 92, 92, 6, 8, {**b.metal(FRAME), "top": etching(ring)}, EDGE),
    ]
    sole = flange("bottom", COPPER)
    for x in GRID:
        for z in GRID:
            parts.append(Box("Drain", (x, .44, z), size=(12, .88, 12), paint=sole))
    for i in range(4):
        angle = 45 + i * 90
        parts.append(Box("Clasp", sh.turned((0, 4, 51), angle), rot=quat("y", angle),
                         size=(12, 4.2, 6), paint=b.metal(PEARL if ring else COPPER)))
    return Node("Case", children=parts)


def pier(i, mode, ring):
    """Guide cylinder, sliding outer sleeve, and a visible status strip on both sides."""
    live = mode in (LIVE, WARN)
    trim = PEARL if ring else COPPER
    metal = b.metal(DEEP_TEAL) if ring else b.enamel()
    parts = [
        Box("Socket", (0, 10, 38), size=(16, 4, 13), paint=b.metal(FRAME)),
        Box("FootTrim", (0, 12.5, 38), size=(14, 1, 11), paint=b.metal(trim)),
        Box("Guide", (0, 19.5, 38), size=(11, 13, 9), paint=b.metal(DEEP_TEAL)),
        Box("Sleeve", (0, 23.5, 38), size=(14, 7, 11), paint=metal),
        Box("Inset", (0, 19, 43.75), size=(8, 14, 2), paint=b.metal(FRAME)),
        glow("Light", (0, 19, 45.25), (4, 11, 1), beacon(mode), live),
        Box("Brace", (0, 22.5, 31.5), size=(10, 5, 2), paint=b.metal(trim)),
    ]
    for s in (-1, 1):
        parts.append(Box("Winding", (s * 5.86, 16.5, 38), size=(2, 7, 7.16), paint=b.metal(COPPER)))
    return Node("Pier" + str(i), rot=quat("y", 45 + 90 * i), children=parts)


def rim(i, mode, ring):
    """The eight crown segments interlock on the diagonal guide caps."""
    diagonal = i % 2
    y = 26 if diagonal else 25.5
    band = b.metal(DEEP_TEAL) if ring else b.enamel()
    parts = [
        Box("RingRail", (0, y + 2, 38), size=(33, 4, 8), paint=band),
        Box("Foil", (0, y + 4.5, 38), size=(32, 1, 7), paint=b.metal(COPPER)),
        Box("Lip", (0, y + 5.4, 38), size=(26, .8, 5), paint={**b.metal(FRAME), "top": rails(mode, ring)}),
        glow("Crown", (0, y + 2, 42.5), (21, 2, 1), beacon(mode), mode in (LIVE, WARN)),
    ]
    if ring:
        parts.append(glow("Inner", (0, y + 2, 33.5), (20, 2, 1), VIOLET, mode != BROKEN))
    return Node("Segment" + str(i), rot=quat("y", 45 * i), children=parts)


def interfaces(ring):
    """Each side union sits at the connection axis with a deep foot in the deck."""
    parts = []
    brace = b.metal(DEEP_TEAL if ring else PEARL)
    for i, trim in enumerate((PEARL, COPPER, PEARL, TEAL)):
        a = i * 90
        face = flange("front", trim)
        for x in GRID:
            parts += [
                Box("Pedestal", sh.turned((x, 13.25, 41.7), a), rot=quat("y", a),
                    size=(9, 15, 6.2), paint=brace),
                Box("Union", sh.turned((x, 16, 46.4), a), rot=quat("y", a), size=(12, 12, 3.2), paint=face),
            ]
    return Node("Ports", children=parts)


def readout(mode, ring):
    """Keep the alarm and charge readout visible below an attached line."""
    return Node("Readout", children=[
        Box("Console", (0, 5.5, 43.2), size=(26, 8, 6), paint=b.metal(DEEP_TEAL if ring else FRAME)),
        Box("Display", (0, 5.5, 47.1), size=(23, 7, 1.8), paint={**b.metal(FRAME), "front": panel(mode, ring)},
            shading="fullbright"),
    ])


def bridge(mode, ring):
    """The nine upper sockets rise on the crown. A pair of rails carries the middle one."""
    parts = []
    plate = flange("top", TEAL)
    seat = b.metal(COPPER)
    for x in GRID:
        for z in GRID:
            paint = seat if x or z else b.metal(beacon(mode))
            parts += [
                Box("Collector", (x, 30.5, z), size=(12, 3, 12), paint=plate),
                Box("Ferrule", (x, 27.375, z), size=(6, 3.25, 6), paint=paint),
            ]
    for x in (-16, 16):
        parts.append(Box("Crossbar", (x, 30.5, 0), size=(20, 2, 3),
                         paint={**b.metal(DEEP_TEAL if ring else PEARL), "top": rails(mode, ring)}))
    return Node("Bridge", children=parts)


def heart(mode, ring):
    """The jewel hovers between two yokes, inside a counter-rotating satellite carrier."""
    live = mode in (LIVE, WARN)
    ramp = (VIOLET, VIOLET if not ring else TEAL, AMBER, FRAME)[mode]
    dais = [
        *rounded("Reel", 0, 0, 32, 32, 8, 10, b.metal(COPPER), (8, 8, 6, 6, 4, 4, 2, 2)),
        *rounded("Seat", 0, 0, 26, 26, 10, 11, b.metal(DEEP_TEAL), (6, 6, 4, 4, 2, 2)),
    ]
    gem = []
    # The stepping creates two unequal crowns around a broad waist. On a failed
    # tower the top shatters sideways and the split catches a thin red glint.
    for k, (bottom, top, width) in enumerate(((12, 14, 5), (14, 16, 10), (16, 18, 14), (18, 21, 16),
                                               (21, 22, 12), (22, 23, 8), (23, 24, 4))):
        x = (k - 3) * 1.1 if mode == BROKEN and k > 3 else 0
        gem.append(Box(f"Prism{k}", (x, .5 * (bottom + top), 0), rot=quat("y", 24), size=(width, top - bottom, width),
                       paint=jewel(ramp, mode == BROKEN), shading="fullbright" if live else "standard"))
    rotor = []
    for i in range(4):
        a = 90 * i
        satellite = [
            Box("Skid", (0, 10, 22), size=(10, 3, 8), paint=b.metal(FRAME)),
            Box("Fork", (0, 12, 22), size=(8, 1, 7), paint=b.metal(COPPER)),
            glow("Shard", (0, 17, 22), (6, 9, 5), beacon(mode) if mode != IDLE else TEAL, live),
            glow("Tip", (0, 22.5, 22), (3, 2, 3), ramp, live),
        ]
        rotor.append(Node(f"Star{i}", rot=quat("y", a), children=satellite))
    return Node("Dais", children=[
        *dais, Node("Orbit", children=rotor),
        Node("Lift", children=[Node("Gem", children=gem)]),
        Node("Focus", (0, 20, 0)),
    ])


def tower(ring=False, mode=IDLE):
    return identify(Model([Node("Tower", AXIS, children=[
        plinth(ring), interfaces(ring), readout(mode, ring), bridge(mode, ring),
        *[pier(i, mode, ring) for i in range(4)],
        *[rim(i, mode, ring) for i in range(8)],
        heart(mode, ring),
    ])]))


def charge(model, ring, alarm):
    duration = RUN // 2 if alarm else RUN
    blink = {}
    if alarm:
        for p, _, _ in model._boxes():
            if p.name.startswith(("Light", "Crown")):
                blink[p.name] = [(0, True), (13, False), (19, True), (32, False), (54, True)]
    motion = [(0, REST), (duration // 4, (0, 1.25, 0)), (duration // 2, REST),
              (3 * duration // 4, (0, -.67, 0)), (duration - 1, REST)]
    direction = -1 if ring else 1
    return anim.machine(blink, {"Orbit": ("y", direction), "Gem": ("y", -direction)},
                        frames=duration, moves={"Lift": motion})


def fitting(full, ring):
    """The guide sleeves nest, then the common enamel case closes over the assembly."""
    control = command(ring)
    for p in list(control.nodes):
        if p.name.startswith(("Shell", "Post_")):
            x, _, z = p.pos
            width = p.size[0]
            p.pos, p.size = (x, 8.5, z), (width - .22, 11, width - .22)
            control.nodes.append(Box("Outer" + p.name, (x, 19.45, z), size=(width, 11, width), paint=p.paint))
    parts = [Node("Controller", (0, 0, 32), children=control.nodes), Node("Rod", children=prism_rod().nodes)]
    for i, (x, z) in enumerate((x, z) for x in (-1, 0, 1) for z in (-1, 0, 1) if x or z < 0):
        side = "E" if x > 0 else "W" if x < 0 else "N"
        rib = frame(i, side)
        rib.pos = x * 32, 0, z * 32
        parts.append(rib)
    for node in parts:
        for p in node.children:
            p.name = node.name + "_" + p.name
            p.hidden = p.fleeting = True
    case = copy.deepcopy(full.find("Case"))
    inner = [*rounded("Liner", 0, 0, 83, 83, 6, 11.75, b.metal(DEEP_TEAL), (12,) * 12),
             *rounded("Band", 0, 0, 81, 81, 11.75, 17.5, b.metal(FRAME), (12,) * 12)]
    for p in inner:
        p.hidden = p.fleeting = True
    body = identify(Model([Node("Tower", AXIS, children=[*parts, case, *inner])]))
    shown, moves = {}, {}
    seat = 35
    for node in parts:
        for p in node.children:
            shown[p.name] = [(0, True), (seat, False)]
            if node.name == "Controller":
                if p.pos[1] >= 23 or "Outer" in p.name:
                    moves[p.name] = [(3, seat - 1, REST, (0, -11.5, 0), "in")]
                elif p.name in ("Controller_Inset", "Controller_Display"):
                    moves[p.name] = [(5, seat - 1, REST, (0, -4.6, -.15), "in")]
            elif node.name == "Rod":
                if p.pos[1] >= 25:
                    moves[p.name] = [(5, seat - 1, REST, (0, -11.17, 0), "in")]
                elif p.pos[1] >= 14:
                    moves[p.name] = [(6, seat - 1, REST, (0, -5.87, 0), "in")]
            elif "Sleeve" in p.name or ("Rail_" in p.name and p.name.endswith("_1")):
                moves[p.name] = [(2 if node.pos[0] and node.pos[2] else 7, seat - 1, REST, (0, -11.5, 0), "in")]
            elif "Plate_" in p.name:
                moves[p.name] = [(1, 17, REST, (0, 6.24, 0))]
                shown[p.name] = [(0, True), (17, False)]
    for p in case.children:
        shown[p.name] = [(0, False), (seat, True)]
        if p.name.startswith("Table_"):
            moves[p.name] = [(seat, 57, (0, 11.5, 0), REST, "in")]
    for p in inner:
        distance = 5.81 if p.name.startswith("Liner") else 11.5
        moves[p.name] = [(seat, 57, REST, (0, -distance, 0), "in")]
        shown[p.name] = [(0, False), (seat, True), (57, False)]
    return body, anim.unfolding(moves, shown, FIT)


def unfold(model):
    """Bring the shutters up on four telescopic piers, levitate the prism, test both bearings."""
    moves, shown = {}, {}

    def hatch(tag, start, end, dy):
        group = model.find(tag)
        moves[tag] = [(start, end, (0, -dy, 0), REST)]
        for box, _, _ in Model([group])._boxes():
            shown[box.name] = [(0, False), (start, True)]
            if box.name.startswith(("Light", "Crown")):
                shown[box.name].extend([(94, False), (99, True), (104, False), (111, True)])

    hatch("Ports", 2, 23, 3.2)
    hatch("Readout", 18, 23, 1)
    hatch("Bridge", 11, 55, 19.23)
    for i in range(4):
        t = 6 + (i % 2) * 5
        hatch(f"Pier{i}", t, 54, 7.85)
        # Lift all interlocking rails together, keeping the half-step overlap.
        hatch(f"Segment{i * 2 + 1}", 11, 55, 19.23)
        hatch(f"Segment{i * 2}", 11, 55, 19.23)
        for box in model.find(f"Pier{i}").children:
            depth = 11.11 if box.name.startswith(("Sleeve", "Brace")) else 4.02
            if box.name.startswith(("Sleeve", "Brace", "Guide", "Light", "Inset")):
                moves[box.name] = [(t, 54, (0, -depth, 0), REST)]
    hatch("Dais", 28, 52, 7.76)
    moves["Lift"] = [(28, 69, (0, -3.78, 0), REST), (78, 91, REST, (0, 1.25, 0)),
                     (98, 115, (0, 1.25, 0), REST, "in")]
    motion = anim.unfolding(moves, shown, RISE)
    for tag, sign in (("Orbit", 1), ("Gem", -1)):
        angles = [(0, 0), (52, 0), (64, 40), (75, 125), (85, 220), (98, 312), (112, 360)]
        b.turn_joint(motion, tag, [(t, quat("y", sign * a)) for t, a in angles])
    return motion


def jaw(sign, live):
    """The insulating fork travels with the short copper plunger."""
    name = "Left" if sign < 0 else "Right"
    return Node(name, children=[
        Box("Piston", (12 * sign, 17, 0), size=(6, 4, 6), paint=b.metal(COPPER)),
        Box("Jaw", (8.8 * sign, 17, 0), size=(3, 10, 10), paint=b.metal(FRAME)),
        glow("Clamp", (8.8 * sign, 17, 5.5), (3, 6, 1), EMERALD if live else DEEP_TEAL, live),
        Box("Electrode", (6.8 * sign, 17, 0), size=(1, 6, 7), paint=b.metal(TEAL if live else COPPER)),
    ])


def reclaimer(live=False):
    mode = LIVE if live else IDLE
    parts = [
        *rounded("Base", 0, 0, 30, 30, 1, 3, b.metal(FRAME), (5, 4, 3, 2, 1)),
        Box("Drain", (0, .5, 0), size=(12, 1, 12), paint=flange("bottom", COPPER)),
        *rounded("Skirt", 0, 0, 28, 28, 3, 8, b.enamel(), (4, 4, 2, 2)),
        *rounded("Tray", 0, 0, 30, 30, 8, 9, b.metal(DEEP_TEAL), (6, 6, 4, 4, 2, 2)),
        Box("Badge", (0, 5.3, 15), size=(17, 7, 2), paint={**b.metal(FRAME), "front": panel(mode)}, shading="fullbright"),
        Box("Expel", (0, 5.5, -15), size=(17, 5, 2), paint=b.vent_panel()),
        *rounded("Socket", 0, 0, 14, 14, 9, 11, b.metal(COPPER), (4, 3, 2, 1)),
        glow("Platen", (0, 11.5, 0), (9, 1, 9), beacon(mode), live),
        *rounded("Cowl", 0, 0, 30, 22, 25, 29, b.enamel(), (5, 4, 3, 2, 1)),
        *rounded("Lid", 0, 0, 28, 20, 29, 30, b.metal(DEEP_TEAL), (4, 3, 2, 1)),
        Box("Mouth", (0, 30.5, 0), size=(16, 1, 14), paint=b.metal(COPPER)),
        Box("Feed", (0, 31.5, 0), size=(12, 1, 12), paint=flange("top", TEAL)),
        Box("Union", (0, 16, 15), size=(10, 10, 2), paint=flange("front", VIOLET if live else PEARL)),
        Box("Pedestal", (0, 14.5, 11.5), size=(5, 11, 5), paint=b.metal(DEEP_TEAL)),
        Box("Return", (0, 16, -15), size=(12, 12, 2), paint=flange("back", TEAL)),
        Box("Manifold", (0, 17, -11.5), size=(7, 16, 5), paint=b.metal(DEEP_TEAL)),
        Box("Intake", (0, 24, 0), size=(11, 2, 9), paint=b.metal(FRAME)),
        glow("Test", (0, 26.5, 11.5), (14, 2, 1), beacon(mode), live),
        Node("Target", (0, 17, 0), children=[
            glow("CrystalLow", (0, -3.5, 0), (3, 2, 3), TEAL, live),
            glow("CrystalMid", REST, (6, 5, 6), VIOLET if live else DEEP_TEAL, live),
            glow("CrystalHigh", (0, 3.5, 0), (3, 2, 3), TEAL, live),
        ]),
    ]
    for s in (-1, 1):
        parts.extend([
            Box("Post", (12.75 * s, 17, 0), size=(4, 16, 12), paint=b.metal(FRAME)),
            Box("Channel", (12.75 * s, 17, 7), size=(3, 15, 2), paint=b.metal(COPPER)),
            Box("Glove", (12.75 * s, 12, 0), size=(6, 6, 15), paint=b.enamel()),
            Box("Guide", (12.75 * s, 22, 0), size=(6, 6, 15), paint=b.enamel()),
            Box("SocketSide", (15 * s, 16, 0), size=(2, 12, 12.2),
                paint=flange("right" if s > 0 else "left", COPPER)),
            jaw(s, live),
        ])
    return identify(Model(parts))


def reclaim_motion():
    press = [(0, 0), (20, .4), (30, 1.78), (73, 1.78), (90, .4), (109, 0)]
    moves = {tag: [(time, (sign * x, 0, 0)) for time, x in press] for tag, sign in (("Right", -1), ("Left", 1))}
    return anim.machine({}, {"Target": ("y", -1)}, frames=RUN, moves=moves)


def cell(kind):
    spent = kind == "Faded_Cell"
    charged = kind == "Resonant_Cell"
    case = FRAME if spent else PEARL if charged else COPPER
    stone = FRAME if spent else EMERALD if charged else VIOLET
    pieces = [
        *rounded("Boot", 0, 0, 14, 14, 0, 3, b.metal(FRAME), (3, 2, 1)),
        *rounded("Seal", 0, 0, 16, 16, 3, 5, b.metal(case), (4, 3, 2, 1)),
        *rounded("Lock", 0, 0, 16, 16, 18, 21, b.metal(case), (4, 3, 2, 1)),
        Box("Plug", (0, 22, 0), size=(9, 2, 9), paint=b.metal(DEEP_TEAL)),
        glow("Top", (0, 23.5, 0), (5, 1, 5), stone, not spent),
        Box("Heart", (0, 11.5, 0), size=(10, 13, 10), paint=jewel(stone, spent),
            shading="standard" if spent else "fullbright"),
    ]
    for i in range(4):
        a = i * 90
        pieces.append(Box("Rod", sh.turned((5.5, 11.5, 5.5), a), size=(2, 13, 2), paint=b.metal(DEEP_TEAL)))
        if charged:
            pieces.append(Box("Rune", sh.turned((0, 11.5, 6), a), size=(4, 4, 2),
                              rot=qmul(quat("y", a), quat("z", 45)),
                              paint=jewel(VIOLET), shading="fullbright"))
    if spent:
        for i in (7, 10):
            pieces += rounded("Retainer", 0, 0, 14, 14, i, i + 1, b.metal(COPPER, 0), (3, 2, 1))
    elif charged:
        pieces.extend([Box("Prong", (x, 23.5, 0), size=(2, 5, 4), paint=b.metal(COPPER)) for x in (-6, 6)])
    return identify(Model(pieces))


def flakes():
    """A fan of broken gem leaves, each with a crystalline mint edge."""
    parts = []
    for x, y, z, length, angle, ramp in ((0, 10, -3, 18, -6, VIOLET), (-5, 7, 0, 13, 30, TEAL),
                                          (5, 7, .5, 12, -38, VIOLET), (1, 6, 4, 10, -12, EMERALD)):
        parts.append(Node("Leaf", (x, y, z), rot=quat("z", angle), children=[
            glow("Facet", REST, (5, length, 3), ramp),
            glow("Edge", (0, length / 2 + 1, 0), (3, 2, 2), ramp),
            glow("Tip", (0, length / 2 + 2.5, 0), (1, 1, 1), EMERALD),
        ]))
    parts.extend(rounded("Heart", 0, 0, 13, 10, 0, 3, jewel(VIOLET), (3, 2, 1)))
    return identify(Model(parts))


def effects():
    """Little drifting lozenges and a separate, sharper warning flare."""
    root = ROOT / "Server/Particles/Infinite/Circuitry"

    def span(lo, hi):
        return {"Min": lo, "Max": hi}

    for alarm in (False, True):
        name = KEY + ("Prism_Flare" if alarm else "Prism_Glint")
        path = f"Particles/Textures/Infinite/{name}.png"
        art = np.zeros((32, 32, 4))
        x, y = px.grid(32, 32)
        r = abs(x - 16) + abs(y - 16)
        mask = (r < 9) | ((abs(x - 16) < 2) & (abs(y - 16) < 14))
        if not alarm:
            mask |= ((abs(y - 16) < 2) & (abs(x - 16) < 13))
        art[mask, :3] = CABLE_RED(4) if alarm else VIOLET(2)
        art[r < 6, :3] = AMBER(3) if alarm else TEAL(3)
        art[r < 3, :3] = PEARL(4)
        art[mask, 3] = 1
        save_png(art, COMMON / path)
        spawner = {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LinearFiltering": False,
            "ParticleRotateWithSpawner": False, "LightInfluence": 0,
            "MaxConcurrentParticles": 5, "ParticleLifeSpan": span(.25, .45) if alarm else span(.46, .78),
            "SpawnRate": span(7, 9) if alarm else span(4, 6), "TotalParticles": span(-1, -1),
            "EmitOffset": {"X": span(-.48, .48), "Y": span(-.18, .04), "Z": span(-.48, .48)},
            "InitialVelocity": {"Speed": span(.44, .75), "Yaw": span(-180, 180),
                                "Pitch": span(12, 42) if alarm else span(31, 68)},
            "Particle": {
                "Texture": path, "FrameSize": {"Width": 32, "Height": 32}, "UVOption": "RandomFlipUV",
                "ScaleRatioConstraint": "OneToOne",
                "InitialAnimationFrame": {"Opacity": 1, "Scale": {"X": span(.11, .21)}},
                "Animation": {"0": {"Opacity": 0}, "20": {"Opacity": 1},
                              "62": {"Opacity": .85}, "100": {"Opacity": 0}},
            },
        }
        write_json(root / "Spawners" / f"{name}.particlespawner", spawner)
        write_json(root / f"{name}.particlesystem", {
            "Spawners": [{"SpawnerId": name, "FixedRotation": True}], "CullDistance": 48, "BoundingRadius": 2,
        })


def appearance(name, motion=None):
    look = {"CustomModel": PATH + name + ".blockymodel",
            "CustomModelTexture": [{"Texture": PATH + name + ".png", "Weight": 1}]}
    if motion:
        look["CustomModelAnimation"] = PATH + motion + ".blockyanim"
    return look


def save(name, model):
    model.pack()
    b.write_report(name, model, RAMPS)
    b.write_small_json(COMMON / PATH / (name + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / PATH / (name + ".png"))


def shape(block, key, model, bench=False):
    """A fitted loose object, with the full stroke and turning clearance at the bench."""
    bounds = []
    for p, rot, at in model._boxes():
        half = np.abs(rot) @ (np.asarray(p.extent) / 2)
        lo, hi = at - half, at + half
        if bench and p.name.startswith(("Piston", "Jaw", "Clamp", "Electrode")):
            if at[0] > 0:
                lo[0] -= 1.78
            else:
                hi[0] += 1.78
        if bench and p.name.startswith("Crystal"):
            width = np.hypot(half[0], half[2])
            lo[[0, 2]], hi[[0, 2]] = -width, width
        bounds.append((lo, hi))
    write_json(BOXES / f"{key}.json", hitbox_json(bounds))
    block.update(HitboxType=key, InteractionHitboxType=key)


def check_connections(model, tier):
    """Each exposed block centre must carry a flat face as wide as a pipe union."""
    grid = GRID if tier else (0,)
    centre = np.array([0, 16, -32 if tier else 0])
    reach = np.array([48, 16, 48] if tier else [16, 16, 16])
    expected = set()
    for x in grid:
        for z in grid:
            for sign in (-1, 1):
                expected.add((x, 16 * sign, z))
                expected.add((x, 0, reach[2] * sign))
                expected.add((reach[0] * sign, 0, z))

    for box, rotation, at in model._boxes():
        if box.hidden or not np.allclose(np.abs(rotation).sum(axis=0), 1):
            continue
        half = np.abs(rotation) @ np.array(box.extent) / 2
        offset = at - centre
        for axis in np.flatnonzero(np.isclose(np.abs(offset) + half, reach)):
            if min(half[(axis + 1) % 3], half[(axis + 2) % 3]) >= 5 - 1e-6:
                face = offset.copy()
                face[axis] = np.sign(face[axis]) * reach[axis]
                # Quarter-turn quaternions are stored to six decimals.
                expected.discard(tuple(face.round(3)))
    assert not expected, f"Missing flush couplings at {sorted(expected)}"


def craft(name, ingredients):
    item = storage.template("Machine_Frame", name, 1, ingredients)
    block = item["BlockType"]
    del block["BlockEntity"]
    del block["State"]
    return item


def place(item, name, model, assembled=False):
    key = KEY + name
    item.update(miniature(name, key, model) if assembled else b.held_item(ROOT, key, model))
    save_png(b.render_icon(model, yaw=-28, pitch=33 if assembled else 22, margin=.035), COMMON / item["Icon"])
    write_json(ITEMS / f"{key}.json", item)


def sides(mode):
    return {"Energy": dict.fromkeys(("Down", "Up", "North", "South", "West", "East"), mode)}


def interaction(assembled):
    action = {"Type": "Infinite_Assembly"} if assembled else {"Type": "OpenCustomUI", "Page": {"Id": KEY + BENCH}}
    return {"Use": {"RequireNewClick": True, "Interactions": [action]}}


def register_tier(name, cabinet, idle):
    ring = name == RING
    bill = [(KEY + "Machine_Frame", 2), (KEY + "Ingot_Steel", 4),
            (KEY + "Prism_Wafer", 2), (KEY + "Fluid_Pipe", 4)] if ring else [
        (KEY + "Machine_Frame", 2), (KEY + "Logic_Array", 1), (KEY + "Prism_Matrix", 1),
        (KEY + "Battery_Cell", 2), (KEY + "Fluid_Pipe", 2)]
    item = craft(name, bill)
    item["Tags"] = {"Infinite": ["Energy", "FluidPort", "ItemPort"]}
    block = item["BlockType"]
    block.update(appearance(name + "_Base"), VariantRotation="NESW", Interactions=interaction(True),
                 InteractionHint="circuitry.interactionHints.unbuilt")
    shape(block, KEY + name, cabinet)
    components = {
        ("CircuitryPrismRing" if ring else "CircuitryCrystalReactor"): {},
        "InfiniteAssembly": {
            "Key": {"F": KEY + "Machine_Frame", "R": KEY + ROD}, "Layers": [["FFF", "FRF", "F*F"]],
            "FitTime": FIT / 60, "UnfoldTime": (FIT + RISE) / 60, "Screen": KEY + BASE,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam",
        },
    }
    if not ring:
        components["InfiniteSides"] = sides("Export")
    block["BlockEntity"] = {"Components": components}
    states = {
        "Fit": appearance(name + "_Fit", name + "_Fit"),
        "Unfold": appearance(name, name + "_Unfold"),
        "Built": appearance(name),
        "Fault": {**appearance(name + "_Fault"), "Light": {"Color": "#300"}},
    }
    for state, tint, effect in (("Working", "#168" if ring else "#439", "Glint"), ("Warning", "#922", "Flare")):
        mesh = name + "_" + state
        props = {**appearance(mesh, mesh), "Looping": True, "Light": {"Color": tint},
                 "Particles": [{"SystemId": KEY + "Prism_" + effect, "TargetNodeName": "Focus"}]}
        if not ring:
            props["AmbientSoundEventId"] = "SFX_" + KEY + BASE + ("_Warning" if state == "Warning" else "")
        states[state] = props
    for props in states.values():
        props["InteractionHint"] = "circuitry.interactionHints.machine"
    block["State"] = {"Definitions": states}
    place(item, name, idle, assembled=True)


def register_rod():
    b._made[0] = 76240
    model = prism_rod()
    save(ROD, model)
    name = KEY + ROD
    item = craft(ROD, [(KEY + "Ingot_Steel", 2), (KEY + "Prism_Wafer", 1), ("Ingredient_Bar_Copper", 2)])
    item["MaxStack"] = 100
    block = item["BlockType"]
    block.update(appearance(ROD))
    shape(block, name, model)
    guide = KEY + "Outline_" + ROD
    block["BlockEntity"] = {"Components": {"InfinitePart": {"Outline": guide}}}
    block["State"] = {"Definitions": {"Built": {
        "CustomModel": "Blocks/Infinite/Circuitry/Built_Part.blockymodel",
        "CustomModelTexture": [{"Texture": "Blocks/Infinite/Circuitry/Built_Part.png", "Weight": 1}],
        "InteractionHint": "circuitry.interactionHints.machine", "Interactions": interaction(True),
    }}}
    outline.DRAWINGS[ROD] = (
        "...########...", "..##########..", "...#......#...", "...#..##..#...",
        "...#.####.#...", "...########...", "...#.####.#...", "...#..##..#...",
        "...#......#...", "..##########..", ".############.",
    )
    try:
        outline.save(ROOT, "/Circuitry", guide, ROD, VIOLET, 3)
    finally:
        del outline.DRAWINGS[ROD]
    place(item, ROD, model)


def register_reclaimer():
    key = KEY + BENCH
    b._made[0] = 76800
    idle = reclaimer()
    b._made[0] = 76800
    live = reclaimer(True)
    check_connections(idle, False)
    check_connections(live, False)
    save(BENCH, idle)
    save(BENCH + "_Working", live)
    motion = reclaim_motion()
    check_motion(BENCH, live, motion, (0, 12, 29, 30, 61, 81, 93, 113))
    b.save_animation("CrystalPlant/" + BENCH + "_Working", live, motion)
    item = craft(BENCH, [(KEY + "Machine_Frame", 1), (KEY + "Servo_Motor", 2),
                         (KEY + "Logic_Array", 1), (KEY + "Optic_Lens", 1)])
    item["Tags"] = {"Infinite": ["Energy", "ItemPort"]}
    block = item["BlockType"]
    block.update(appearance(BENCH), VariantRotation="NESW", Interactions=interaction(False),
                 InteractionHint="circuitry.interactionHints.machine")
    shape(block, key, idle, bench=True)
    block["BlockEntity"] = {"Components": {"CircuitryCellReclaimer": {}, "InfiniteSides": sides("Import")}}
    motion_name = BENCH + "_Working"
    block["State"] = {"Definitions": {"Working": {
        **appearance(motion_name, motion_name), "Looping": True, "Light": {"Color": "#165"},
        "AmbientSoundEventId": "SFX_" + key,
    }}}
    place(item, BENCH, idle)


def register_materials():
    for i, name in enumerate(("Prism_Cell", "Faded_Cell", "Resonant_Cell", "Star_Flakes")):
        b._made[0] = 77200 + 100 * i
        key = KEY + name
        model = flakes() if name == "Star_Flakes" else cell(name)
        model.pack()
        b.write_report(key, model, RAMPS)
        item = json.loads((ITEMS / "Refining/Circuitry_Ingot_Steel.json").read_bytes())
        item["TranslationProperties"] = {tag: f"circuitry.items.{key}.{tag.lower()}" for tag in ("Name", "Description")}
        item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
        item.update(b.held_item(ROOT, key, model))
        if name == "Prism_Cell":
            item["Recipe"] = craft(name, [(KEY + "Prism_Dust", 2), ("Ingredient_Bar_Copper", 1),
                                          (KEY + "Ingot_Steel", 1)])["Recipe"]
        save_png(b.render_icon(model, yaw=-28, pitch=22, margin=.05), COMMON / item["Icon"])
        write_json(ITEMS / "Refining" / f"{key}.json", item)


def build_tier(ring):
    name = RING if ring else BASE
    b._made[0] = 78400
    cabinet = command(ring)
    variants = []
    for mode in (IDLE, LIVE, WARN, BROKEN):
        b._made[0] = 78500
        variant = tower(ring, mode)
        check_connections(variant, True)
        variants.append(variant)
    idle, active, alarm, fault = variants
    b._made[0] = 78400
    folded, close = fitting(idle, ring)
    rise = unfold(idle)
    live = charge(active, ring, False)
    warning = charge(alarm, ring, True)

    def pose(model):
        return {p.name: (p.extent, tuple(at.round(4)), tuple(rot.ravel().round(4))) for p, rot, at in model._boxes()}

    assert pose(snapshot(folded, close, FIT - 1)) == pose(snapshot(idle, rise, 0))
    assert pose(snapshot(idle, rise, RISE - 1)) == pose(idle) == pose(active) == pose(alarm)
    for running, motion in ((active, live), (alarm, warning)):
        assert pose(snapshot(running, motion, 0)) == pose(running) == pose(snapshot(running, motion, motion["duration"]))
    for suffix, mesh in (("_Base", cabinet), ("_Fit", folded), ("", idle), ("_Working", active),
                         ("_Warning", alarm), ("_Fault", fault)):
        save(name + suffix, mesh)
    for suffix, mesh, motion, times in (
            ("_Fit", folded, close, (0, 16, 27, 30, 34, 35, 49, 55, 59)),
            ("_Unfold", idle, rise, (6, 13, 21, 26, 27, 33, 35, 36, 39, 40, 43, 68, 95, 116)),
            ("_Working", active, live, (0, 17, 36, 49, 82, 108)),
            ("_Warning", alarm, warning, (8, 14, 18, 32, 57))):
        check_motion(name + suffix, mesh, motion, times)
        b.save_animation("CrystalPlant/" + name + suffix, mesh, motion)
    register_tier(name, cabinet, idle)


def build_crystal_plant():
    seed = b._made[0]
    try:
        effects()
        register_materials()
        register_rod()
        register_reclaimer()
        build_tier(False)
        build_tier(True)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_crystal_plant()
