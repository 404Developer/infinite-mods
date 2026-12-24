"""Atomic Forge, from an eight-frame collar to a four-jaw induction press."""

import copy
import json

import numpy as np

import build as b
import storage
from core_parts import carry_plate
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from industry_parts import brushed, contacts, tracks
from mining import machined, miniature
from oil_processing import check_motion, rounded, snapshot
from steam_devices import frame, identify

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
BLOCKS = "Blocks/Infinite/Circuitry/Forge/"
NAME = "Atomic_Forge"
KEY = "Circuitry_" + NAME
COPPER = px.METALS["Copper"]
COBALT = px.METALS["Cobalt"]
ONYX = px.METALS["Onyxium"]
PRISMA = px.METALS["Prisma"]
RAMPS = (*px.CIRCUITRY, COPPER, TEAL, COBALT, ONYX, PRISMA)
FIT, RISE, CYCLE = 60, 120, 120
STROKE = 5.5
LIFT = 4
REST = (0, 0, 0)


@b.spatial
def tooling(face, w, h, where, seed):
    """An unbroken inlaid circuit, air slots and fiducials cut into the stepped bed."""
    x, _, z = b.Frame(REST).local(where)
    u = np.maximum(abs(x), abs(z)).astype(int)
    v = np.minimum(abs(x), abs(z)).astype(int)
    r = np.hypot(x, z).astype(int)
    noise = px.tiles(x, z, seed, tw=4, th=3, p=.42)
    img = px.image(FRAME, 2 + noise)
    rim = np.maximum(u, (u + v + 14) // 2)
    img[(rim == 45) | (rim == 42), :3] = FRAME(4)
    img[(rim == 44) | (r == 18) | (r == 36), :3] = FRAME(0)
    img[(rim == 43) | (r == 19), :3] = DEEP_TEAL(4)
    img[(r == 20) & (v % 4 == 1), :3] = PEARL(1)
    track = (v >= 12) & (v < 16) & (u > 17) & (u < 41)
    img[track, :3] = FRAME(0)
    img[track & (v == 14), :3] = COPPER(2)
    img[track & (v == 13), :3] = COPPER(4)
    slots = (u >= 31) & (u <= 40) & (v >= 18) & (v <= 24)
    img[slots, :3] = FRAME(0)
    img[slots & (u % 3 == 1), :3] = FRAME(3)
    img[slots & (v == 24), :3] = FRAME(4)
    for a, c in ((41, 14), (16, 14), (28, 20), (40, 30)):
        pin = np.maximum(abs(u - a), abs(v - c))
        img[pin < 2, :3] = FRAME(0)
        img[pin == 0, :3] = AMBER(3)
    return img


@b.painter
def channel(face, w, h, seed, live):
    """A row of glass tiles showing standby, heating or quenching."""
    x, y = px.grid(w, h)
    u, v = (x, y) if w >= h else (y, x)
    t = np.minimum(u, max(w, h) - u - 1) % 5
    edge = np.minimum(v, min(w, h) - v - 1)
    ramp = DEEP_TEAL if not live else TEAL if live == "Cooling" else AMBER
    img = px.image(ramp, 1 + int(bool(live)) + (edge > 0) + (v == 0))
    img[t == 0, :3] = FRAME(0)
    img[(t == 1) & (edge > 0), :3] = PEARL(4) if live else EMERALD(2)
    return img


@b.painter
def facet(face, w, h, seed, live):
    """Long facets catch a streak of light as the charge turns in the throat."""
    x, y = px.grid(w, h)
    tone = np.array([1, 2, 3, 3, 2, 1, 0])[x * 7 // w] + (x + y < w)
    ramp = TEAL if live == "Cooling" else AMBER if live else EMERALD
    if face == "top":
        tone = np.maximum(tone, 2)
    img = px.image(ramp, tone)
    img[(tone >= 4) | (x + y == w // 2), :3] = PEARL(4)
    if live:
        img[(x >= w // 3) & (x < w * 2 // 3), :3] = PEARL(4)
    return img


def tiles(name, pos, size, live):
    return Box(name, pos, size=size, paint=channel(live), shading="fullbright" if live else "standard")


def case():
    rim = (12, 12, 10, 10, 8, 8, 6, 6, 4, 4, 2, 2)
    dark = b.metal(FRAME)
    parts = [
        *rounded("Foot", 0, 0, 90, 90, 0, 3, dark, rim),
        *rounded("Shell", 0, 0, 86, 86, 3, 10, b.enamel(), rim[2:]),
        *rounded("Deck", 0, 0, 92, 92, 10, 12, {**dark, "top": tooling()}, rim),
    ]
    for i in range(4):
        angle = 45 + 90 * i
        parts.append(Box("Latch", sh.turned((0, 6.44, 52), angle), rot=quat("y", angle),
                         size=(14, 6.88, 5), paint=b.amber_cap()))
    return Node("Case", children=parts)


def apron(live):
    parts = [
        Box("Console", (0, 6.5, 44), size=(34, 7, 2), paint=b.metal(DEEP_TEAL)),
        Box("Gauge", (-4, 6.5, 45.5), size=(22, 7, 1), paint=b.dark_back()),
        tiles("Light", (-4, 7, 46.5), (20, 4, 1), live),
        Box("Screen", (12, 6.5, 45.5), size=(7, 7, 1), paint=b.small_screen(), shading="fullbright"),
        Box("Intake", (0, 6.5, -44), size=(40, 7, 2), paint=b.vent_panel()),
    ]
    for s in (-1, 1):
        parts += [
            Box("Filter", (s * 44, 6.5, 0), size=(2, 7, 36), paint=b.vent_panel()),
            Box("Slot", (s * 25, 6.5, 43.5), size=(12, 7, 1), paint=b.vent_panel()),
            Box("Socket", (s * 26, 6.5, -43.5), size=(8, 7, 1), paint=b.amber_cap()),
        ]
    return Node("Apron", children=parts)


def manifold(i, live):
    """Four diagonal water jackets between the slides, each with a finned heat exchanger."""
    return Node(f"Feed{i}", rot=quat("y", i * 90 + 45), children=[
        Box("Gutter", (0, 13, 35), size=(14, 2, 32), paint=b.metal(FRAME, 1)),
        Box("Pipe", (0, 16, 28), size=(8, 4, 16), paint=b.metal(COPPER)),
        Box("Baffle", (0, 16.5, 22), size=(11, 5, 3), paint=b.metal(DEEP_TEAL)),
        Box("Tank", (0, 16.5, 42), size=(16, 5, 16), paint=b.metal(DEEP_TEAL)),
        Box("Fins", (0, 20, 42), size=(13, 2, 12), paint={**b.metal(PEARL), "top": b.vent_panel()}),
        tiles("Window", (0, 18.5, 29), (4, 1, 9), live),
    ])


def press(i, live):
    """Two runners, a fixed hydraulic socket and a sliding ceramic-backed copper ram."""
    head = Node(f"Ram{i}", children=[
        Box("Piston", (0, 19, 39), size=(9, 6, 10), paint=machined()),
        *rounded("Tool", 0, 30, 20, 10, 14, 23, b.enamel(), (2, 2)),
        Box("Belt", (0, 24, 30), size=(18, 2, 9), paint=b.metal(DEEP_TEAL)),
        tiles("Readout", (0, 25.5, 30), (12, 1, 5), live),
        Box("Die", (0, 19, 23.5), size=(14, 8, 3), paint=b.metal(COPPER)),
        Box("Cap", (0, 23.5, 23.5), size=(14, 1, 3), paint=b.metal(AMBER)),
    ])
    slide = Node(f"Slide{i}", children=[
        *[Box("Guide", (s * 6, 13, 29), size=(4, 2, 20), paint=machined()) for s in (-1, 1)],
        Box("Stop", (0, 18, 41), size=(19, 12, 8), paint=b.metal(FRAME, 1)),
        Box("Cowling", (0, 25, 41), size=(17, 2, 7.78), paint=b.metal(PEARL, 1)),
        Box("Jack", (0, 18, 45.5), size=(13, 8, 1), paint=b.metal(DEEP_TEAL)),
        Box("Plug", (0, 18, 46.9), size=(7, 6, 2), paint=b.amber_cap()),
        head,
    ])
    return Node(f"Press{i}", rot=quat("y", i * 90), children=[slide])


def crucible(live):
    """A fixed collar, rotating induction ring and independently counter-rotating centre."""
    ring = sh.slab("Coil", sh.ring(30, 20), 15, 21, b.metal(COPPER))
    for i in range(8):
        a = 45 * i
        shoe = Box("Shoe", sh.turned((0, 22, 12.5), a), rot=quat("y", a), size=(8, 2, 5),
                   paint=b.metal(FRAME if i % 2 else AMBER))
        gauge = tiles("Segment", sh.turned((0, 23.5, 12.5), a), (6, 1, 3), live)
        gauge.rot = shoe.rot
        ring.extend([shoe, gauge])
    gem = [
        Box("Shaft", (0, 14, 0), size=(9, 12, 9), paint=machined()),
        *rounded("Seat", 0, 0, 14, 14, 20, 22, b.metal(FRAME), (3, 2, 1)),
        *rounded("Crown", 0, 0, 12, 12, 22, 23, b.metal(AMBER), (2, 2)),
        *sh.slab("Crystal", sh.rounded(10, 10, (2, 2)), 23, 27, facet(live), shading="fullbright"),
        Box("Focus", (0, 27.5, 0), size=(6, 1, 6), paint=facet(live), shading="fullbright"),
    ]
    return Node("Hearth", children=[
        *rounded("Bearing", 0, 0, 32, 32, 12, 15, b.metal(DEEP_TEAL), (8, 8, 6, 6, 4, 4, 2, 2)),
        Node("Rotor", children=ring),
        Node("Lift", children=[Node("Spindle", children=gem)]),
    ])


def assembled(live=False):
    seed = b._made[0]
    try:
        b._made[0] = 61500
        return identify(Model([
            case(), apron(live),
            *[manifold(i, live) for i in range(4)],
            *[press(i, live) for i in range(4)],
            crucible(live),
        ]))
    finally:
        b._made[0] = seed


def working(cooling=False):
    """Strike in opposite pairs twice per revolution. Open all four dies for quenching."""
    moves = {}
    for i in range(4):
        if cooling:
            travel = [(0, 0), (25, 1), (54, 2), (74, 2), (96, .5), (115, 0)]
        else:
            lead = 23 * (i % 2)
            travel = [(t + lead + j, z) for j in (0, 60)
                      for t, z in ((0, 0), (9, 1), (15, STROKE), (19, STROKE), (26, 1), (32, 0))]
        moves[f"Ram{i}"] = [(t, (0, 0, -z)) for t, z in travel]
    lift = [(0, 0), (22, 1), (42, LIFT), (89, LIFT), (110, 1), (119, 0)] if cooling else [
        (t + j, y) for j in (0, 60) for t, y in ((0, 0), (15, LIFT), (41, LIFT), (51, 1), (58, 0))]
    moves["Lift"] = [(t, (0, y, 0)) for t, y in lift]
    return anim.machine({}, {"Rotor": ("y", -1 if cooling else 1), "Spindle": ("y", 1 if cooling else -2)},
                        frames=CYCLE, moves=moves)


def controller():
    """A socket with four short copper contacts marks the centre of the floor plan."""
    parts = [p for p in b.workshop_base(False).nodes if not p.name.startswith(("Rail_", "Cell"))]
    parts += rounded("Hub", 0, 0, 18, 18, 30, 31, b.metal(FRAME), (4, 4, 2, 2))
    for i in range(4):
        a = 90 * i
        parts.append(Box(f"Jaw{i}", sh.turned((0, 31.5, 6), a), rot=quat("y", a),
                         size=(7, 1, 4), paint=b.metal(COPPER)))
    parts.append(Box("Pilot", (0, 31.5, 0), size=(6, 1, 6), paint=facet(False), shading="fullbright"))
    return Model(parts)


def fitting(full):
    """The upper rails and controller sleeve telescope down under a common closing lid."""
    cabinet = controller()
    for p in list(cabinet.nodes):
        if p.name.startswith(("Shell", "Post_")):
            x, _, z = p.pos
            width = p.size[0]
            p.pos = x, 8.5, z
            p.size = width - .22, 11, width - .22
            cabinet.nodes.append(Box("Slide_" + p.name, (x, 19.45, z), size=(width, 11, width), paint=p.paint))
    parts = [Node("Control", children=cabinet.nodes)]
    for i, (x, z) in enumerate((x, z) for x in (-1, 0, 1) for z in (-1, 0, 1) if x or z):
        side = "S" if z > 0 else "N" if z < 0 else "E" if x > 0 else "W"
        rib = frame(i, side)
        rib.pos = x * 32, 0, z * 32
        parts.append(rib)
    for node in parts:
        for p in node.children:
            p.name = node.name + "_" + p.name
            p.fleeting = p.hidden = True
    bed = copy.deepcopy(full.find("Case"))
    liner = rounded("Liner", 0, 0, 80, 80, 9.5, 19.4, b.metal(DEEP_TEAL), (8, 8, 6, 6, 4, 4, 2, 2))
    for p in liner:
        p.fleeting = p.hidden = True
    model = identify(Model([*parts, bed, *liner]))
    shown, moves = {}, {}
    seat = 34
    for node in parts:
        for p in node.children:
            shown[p.name] = [(0, True), (seat, False)]
            if node.name == "Control":
                if p.pos[1] >= 23 or "Slide_" in p.name:
                    moves[p.name] = [(4, seat - 1, REST, (0, -10.5, 0), "in")]
                elif p.name in ("Control_Inset", "Control_Display"):
                    moves[p.name] = [(7, seat - 1, REST, (0, -4.9, -.17), "in")]
            elif "Sleeve" in p.name or ("Rail_" in p.name and p.name.endswith("_1")):
                lead = 3 if node.pos[0] and node.pos[2] else 8
                moves[p.name] = [(lead, seat - 1, REST, (0, -10.1, 0), "in")]
            elif "Plate_" in p.name:
                moves[p.name] = [(1, 17, REST, (0, 6.3, 0))]
                shown[p.name] = [(0, True), (18, False)]
    for p in bed.children:
        shown[p.name] = [(0, False), (seat, True)]
        if p.name.startswith("Deck_"):
            moves[p.name] = [(seat, 56, (0, 9.4, 0), REST, "in")]
    for p in liner:
        moves[p.name] = [(seat, 56, REST, (0, -9.4, 0), "in")]
        shown[p.name] = [(0, False), (seat, True), (56, False)]
    return model, anim.unfolding(moves, shown, FIT)


def unfolding(full):
    """Release the heat exchangers, bring up opposed slides, then test the coil and both axes."""
    shown, moves = {}, {}

    def reveal(group, t):
        for part, _, _ in Model([full.find(group)])._boxes():
            shown[part.name] = [(0, False), (t, True)]

    reveal("Apron", 1)
    for p in full.find("Apron").children:
        x, _, z = p.pos
        inset = (-2.36 * np.sign(x), 0, 0) if not z else (0, 0, -4.15 * np.sign(z))
        moves[p.name] = [(1, 21, inset, REST)]
    for i in range(4):
        start = 5 + i * 3
        feed = f"Feed{i}"
        reveal(feed, start)
        moves[feed] = [(start, start + 23, (0, -9.17, 0), REST)]
        start = 17 + 9 * (i % 2)
        slide = f"Slide{i}"
        reveal(slide, start)
        moves[slide] = [(start, start + 28, (0, -11.57, -5.23), REST)]
        for p, _, _ in Model([full.find(slide)])._boxes():
            if p.name.startswith(("Belt", "Readout", "Cowling")):
                moves[p.name] = [(start + 7, start + 33, (0, -2.28, 0), REST)]
            elif p.name.startswith(("Jack", "Plug")):
                moves[p.name] = [(start + 18, start + 33, (0, 0, -5.29), REST)]
        t = 71 + 14 * (i % 2)
        moves[f"Ram{i}"] = [(t, t + 9, REST, (0, 0, -STROKE), "in"),
                            (t + 12, t + 27, (0, 0, -STROKE), REST)]
    reveal("Hearth", 25)
    for p in full.find("Hearth").children:
        if p.name.startswith("Bearing_"):
            moves[p.name] = [(25, 40, (0, -3.28, 0), REST)]
    moves["Rotor"] = [(32, 62, (0, -12.21, 0), REST)]
    # The shaft engages inside the bearing as the socket lifts clear of the lid.
    shown["Shaft"] = [(0, False), (48, True)]
    moves["Spindle"] = [(39, 69, (0, -16.24, 0), REST)]
    moves["Lift"] = [(71, 81, REST, (0, LIFT, 0)), (96, 114, (0, LIFT, 0), REST, "in")]
    for name in shown:
        if name.startswith(("Readout", "Light")):
            shown[name] += [(94, False), (98, True), (104, False), (108, True)]
    data = anim.unfolding(moves, shown, RISE)
    turns = [(0, 0), (48, 0), (57, 20), (68, 78), (79, 168), (90, 259), (101, 331), (112, 360)]
    for joint, sign in (("Rotor", 1), ("Spindle", -1)):
        b.turn_joint(data, joint, [(t, quat("y", sign * a)) for t, a in turns])
    return data


@b.spatial
def silicon(face, w, h, where, seed):
    """Scribe lanes across a polished wafer, with bands of interference colour."""
    x, _, z = np.floor(where).astype(int).transpose(2, 0, 1)
    line = ((x - 2) % 5 == 0) | ((z - 2) % 5 == 0)
    band = (2 * x + z + 5) % 28
    img = px.image(COBALT, 2 + (band < 12) + (x % 5 == 1))
    img[band < 5, :3] = VIOLET(1)
    img[band == 4, :3] = VIOLET(3)
    img[band > 20, :3] = TEAL(2)
    img[band == 21, :3] = PEARL(4)
    img[line, :3] = COBALT(0)
    img[line & (x % 5 == 2) & (z % 5 == 2), :3] = PRISMA(3)
    return img


def wafer():
    # A flat on the front is the registration edge for the die saw.
    rim, plate = sh.disc(26), sh.disc(24)
    rim[:, -2:] = False
    plate[:, -2:] = False
    return Model([
        *sh.slab("Backing", rim, 0, 1, b.metal(COBALT)),
        *sh.slab("Film", rim, 1, 2, b.metal(PRISMA)),
        *sh.slab("Wafer", plate, 2, 3, {**b.metal(COBALT), "top": silicon()}),
        Box("Mark", (0, 2.5, 10.5), size=(4, 1, 1), paint=b.metal(AMBER)),
    ])


def processor():
    """Twin sapphire dies, a violet bridge, exposed pin banks and a clipped substrate."""
    parts = [
        *rounded("Base", 0, 0, 22, 22, 1, 3, {**b.metal(ONYX), "top": tracks(), "bottom": contacts()}),
        *rounded("Frame", 0, 0, 18, 16, 3, 4, b.metal(AMBER), (1,)),
        *rounded("Carrier", 0, 0, 16, 14, 4, 5, b.metal(ONYX, 1), (1,)),
    ]
    for i in range(4):
        a = 90 * i
        for x in range(-8, 9, 2):
            parts.append(Box("Pin", sh.turned((x, 1, 11.5), a), rot=quat("y", a),
                             size=(1, 2, 4), paint=b.metal(AMBER)))
        parts.append(Box("Contact", sh.turned((9, 3.5, 9), a), size=(2, 1, 2), paint=b.metal(PEARL)))
    for x in (-4, 4):
        parts.append(Box("Die", (x, 6, 0), size=(6, 2, 11), paint={**b.metal(COBALT), "top": silicon()}))
    parts += [
        Box("Bridge", (0, 6.5, 0), size=(2, 3, 8), paint=b.metal(VIOLET)),
        Box("Focus", (0, 8.5, 0), size=(4, 1, 4), paint=facet(False), shading="fullbright"),
    ]
    return Model(parts)


@b.spatial
def starlight(face, w, h, where, seed):
    """A four-point casting mark with a fine plasma-blue vein through the billet."""
    x, _, z = np.floor(where).astype(int).transpose(2, 0, 1)
    u, v = abs(x + .5), abs(z + .5)
    ray = np.minimum(u, v) * 3 + u + v
    img = px.image(ONYX, 2 + ((x + z) % 7 < 3) + (v == 4.5))
    img[(v == .5) | (ray < 9), :3] = VIOLET(1)
    img[(ray < 7) | (u == .5), :3] = TEAL(3)
    img[ray < 6, :3] = PRISMA(4)
    img[(u == 6.5) & (v == 2.5), :3] = VIOLET(3)
    return img


def ingot(star):
    """A stepped mould with a coloured seam and a stamped or ribbed cap."""
    metal, edge = (ONYX, VIOLET) if star else (PEARL, COPPER)
    parts = []
    for name, w, d, bottom, top, paint in (
        ("Foot", 24, 14, 0, 2, brushed(metal, 1)),
        ("Seam", 24, 14, 2, 3, b.metal(edge)),
        ("Casting", 22, 12, 3, 7, brushed(metal, 2)),
        ("Crest", 20, 10, 7, 9, {"*": brushed(metal, 3), "top": starlight() if star else brushed(metal, 3)}),
    ):
        parts.extend(rounded(name, 0, 0, w, d, bottom, top, paint))
    if star:
        parts.append(Box("Spark", (0, 9.5, 0), size=(3, 1, 3), paint=b.metal(PRISMA, 3)))
    else:
        parts += rounded("Stamp", 0, 0, 14, 8, 9, 10, b.metal(FRAME, 1), (1,))
        for x in (-4, 0, 4):
            parts.append(Box("Stripe", (x, 10.5, 0), rot=quat("y", -24),
                             size=(2, 1, 6), paint=b.metal(AMBER if x else COPPER)))
    return Model(parts)


def products():
    for i, (name, factory, pitch) in enumerate((
        ("Silicon_Wafer", wafer, 48),
        ("Phase_Processor", processor, 47),
        ("Ingot_Cerametal", lambda: ingot(False), 34),
        ("Ingot_Starsteel", lambda: ingot(True), 37),
    )):
        b._made[0] = 61700 + 200 * i
        key = "Circuitry_" + name
        model = identify(factory())
        model.pack()
        b.write_report(key, model, RAMPS)
        # These four products are made by the forge. Only the controller belongs at a workbench.
        data = json.loads((ITEMS / "Refining/Circuitry_Ingot_Electrum.json").read_bytes())
        data["TranslationProperties"] = {p: f"circuitry.items.{key}.{p.lower()}" for p in ("Name", "Description")}
        data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
        flat = name in ("Silicon_Wafer", "Phase_Processor")
        data.update(carry_plate(key, model) if flat else b.held_item(ROOT, key, model))
        save_png(b.render_icon(model, yaw=-26, pitch=pitch, margin=.045), COMMON / data["Icon"])
        write_json(ITEMS / "Refining" / f"{key}.json", data)


def effects():
    """Short hot flecks fly out of the crucible. The water quench raises thin curls of steam."""
    root = ROOT / "Server/Particles/Infinite/Circuitry"

    def span(lo, hi):
        return {"Min": lo, "Max": hi}

    for steam in (False, True):
        name = KEY + ("_Steam" if steam else "_Sparks")
        texture = f"Particles/Textures/Infinite/{name}.png"
        sprite = np.zeros((32, 32, 4))
        x, y = px.grid(32, 32)
        if steam:
            # A broken, hooked ribbon with a small wisp shearing off the crest.
            u = abs(x - np.array([18, 15, 13, 14, 17, 18, 17, 15])[y // 4])
            mask = (u < 4) & (y > 2) & (y < 29)
            mask |= (abs(x - 22) + abs(y - 6) < 3)
            sprite[mask, :3] = PRISMA(3)
            sprite[mask & (u <= 1), :3] = PEARL(4)
        else:
            r = abs(x - 16) * 2 + abs(y - 16)
            mask = (r <= 9) | (abs(x - 10) + abs(y - 23) <= 2)
            sprite[mask, :3] = AMBER(1)
            sprite[r <= 7, :3] = AMBER(3)
            sprite[r <= 4, :3] = PEARL(4)
        sprite[mask, 3] = 1
        save_png(sprite, COMMON / texture)
        spawner = {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
            "LinearFiltering": False, "ParticleRotateWithSpawner": False,
            "LightInfluence": .45 if steam else 0,
            "MaxConcurrentParticles": 9 if steam else 12,
            "ParticleLifeSpan": span(.48, .79) if steam else span(.24, .43),
            "SpawnRate": span(7, 10) if steam else span(17, 24),
            "TotalParticles": span(-1, -1),
            "EmitOffset": {"X": span(-.26, .26), "Y": span(-.05, .03), "Z": span(-.26, .26)},
            "InitialVelocity": {
                "Speed": span(.62, 1.13) if steam else span(1.46, 2.65),
                "Yaw": span(-180, 180), "Pitch": span(67, 88) if steam else span(32, 75),
            },
            "Particle": {
                "Texture": texture, "FrameSize": {"Width": 32, "Height": 32},
                "UVOption": "RandomFlipUV", "ScaleRatioConstraint": "OneToOne",
                "InitialAnimationFrame": {
                    "Opacity": 1, "Scale": {"X": span(.27, .43) if steam else span(.13, .22)},
                },
                "Animation": {"0": {"Opacity": .1 if steam else 1}, "25": {"Opacity": .55 if steam else 1},
                              "60": {"Opacity": .29 if steam else .87}, "100": {"Opacity": 0}},
            },
        }
        if not steam:
            spawner["Attractors"] = [{"LinearAcceleration": {"X": 0, "Y": -8, "Z": 0}}]
        write_json(root / "Spawners" / f"{name}.particlespawner", spawner)
        write_json(root / f"{name}.particlesystem", {
            "Spawners": [{"SpawnerId": name, "FixedRotation": True}], "CullDistance": 48, "BoundingRadius": 2,
        })


def appearance(suffix="", animation=None):
    path = BLOCKS + NAME
    result = {
        "CustomModel": path + suffix + ".blockymodel",
        "CustomModelTexture": [{"Texture": path + suffix + ".png", "Weight": 1}],
    }
    if animation:
        result["CustomModelAnimation"] = path + animation + ".blockyanim"
    return result


def install(idle):
    data = storage.template("Machine_Frame", NAME, 1, [
        ("Circuitry_Machine_Frame", 3), ("Circuitry_Capacitor", 2),
        ("Circuitry_Ingot_Silvered_Adamantite", 1), ("Circuitry_Plastic", 2), ("Circuitry_Logic_Array", 1),
    ])
    # Tilt the entire low machine up over the grip, including the four edge sockets.
    data.update(miniature(NAME, KEY, idle))
    data["Tags"] = {"Infinite": ["Energy", "FluidPort", "ItemPort"]}
    block = data["BlockType"]
    block.update(appearance("_Base"), VariantRotation="NESW", InteractionHint="circuitry.interactionHints.unbuilt")
    block["BlockEntity"] = {"Components": {
        "CircuitryAtomicForge": {},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": [["FFF", "F*F", "FFF"]],
            "FitTime": FIT / 60, "UnfoldTime": (FIT + RISE) / 60,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam", "Screen": KEY,
        },
        "InfiniteSides": {"Energy": dict.fromkeys(("Up", "Down", "North", "South", "West", "East"), "Import")},
    }}
    block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Infinite_Assembly"}]}}
    states = {
        "Fit": appearance("_Fit", "_Fit"),
        "Unfold": appearance(animation="_Unfold"),
        "Built": appearance(),
    }
    for state, suffix, tint, sound, effect in (
        ("Working", "_On", "#951", "", "_Sparks"),
        ("Cooling", "_Cooling", "#278", "_Cooling", "_Steam"),
    ):
        states[state] = {
            **appearance(suffix, suffix), "Looping": True, "Light": {"Color": tint},
            "AmbientSoundEventId": "SFX_" + KEY + sound,
            "Particles": [{"SystemId": KEY + effect, "TargetNodeName": "Focus"}],
        }
    for props in states.values():
        props["InteractionHint"] = "circuitry.interactionHints.machine"
    block["State"] = {"Definitions": states}
    save_png(b.render_icon(idle, yaw=-32, pitch=35, margin=.035), COMMON / data["Icon"])
    write_json(ITEMS / f"{KEY}.json", data)


def build_forge():
    seed = b._made[0]
    try:
        b._made[0] = 62500
        idle, hot, cold = (assembled(mode) for mode in (False, True, "Cooling"))
        fit, close = fitting(idle)
        up, heat, quench = unfolding(idle), working(), working(True)

        def pose(model):
            return {p.name: (p.extent, tuple(at.round(5)), tuple(rot.ravel().round(5)))
                    for p, rot, at in model._boxes()}

        assert pose(snapshot(fit, close, FIT - 1)) == pose(snapshot(idle, up, 0))
        assert pose(snapshot(idle, up, RISE - 1)) == pose(idle) == pose(hot) == pose(cold)
        for model, cycle in ((hot, heat), (cold, quench)):
            assert pose(snapshot(model, cycle, 0)) == pose(model) == pose(snapshot(model, cycle, CYCLE))
        for suffix, model in (("_Base", controller()), ("_Fit", fit), ("", idle), ("_On", hot), ("_Cooling", cold)):
            model.pack()
            b.write_report(NAME + suffix, model, RAMPS)
            b.write_small_json(COMMON / BLOCKS / f"{NAME}{suffix}.blockymodel", model.to_json())
            save_png(model.texture, COMMON / BLOCKS / f"{NAME}{suffix}.png")
        for suffix, model, motion, frames in (
            ("_Fit", fit, close, (0, 17, 33, 34, 47, 56)),
            ("_Unfold", idle, up, (11, 28, 40, 51, 66, 83, 94, 113)),
            ("_On", hot, heat, (15, 23, 40, 51)),
            ("_Cooling", cold, quench, (22, 54, 88)),
        ):
            check_motion(NAME + suffix, model, motion, frames)
            b.save_animation("Forge/" + NAME + suffix, model, motion)
        install(idle)
        effects()
        products()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_forge()
