"""The spectrum bench, fitting cradle and six removable augment chips."""

import copy
import json

import numpy as np

import build as b
import industry_parts as parts
import storage
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, Node, hitbox_json, qmatrix, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, METALS, PEARL, TEAL, VIOLET
from oil_processing import check_motion, corner_bar, rounded, snapshot
from steam_devices import identify

RESEARCH, AUGMENT = "Research_Station", "Augmentation_Station"
LAYERS = {RESEARCH: [["*F"], ["FF"]], AUGMENT: [["FFF", "F*F"], ["FFF", "F F"]]}
RECIPES = {
    RESEARCH: [("Circuitry_Machine_Frame", 1), ("Circuitry_Optic_Lens", 2),
               ("Circuitry_Processor", 1), ("Circuitry_Ingot_Electrum", 2)],
    AUGMENT: [("Circuitry_Machine_Frame", 2), ("Circuitry_Servo_Motor", 2),
              ("Circuitry_Logic_Array", 1), ("Circuitry_Carbon_Sheet", 2)],
}
ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
FOLDER = "Blocks/Infinite/Circuitry/Lab/"
ITEMS = ROOT / "Server/Item/Items/Infinite"
FX = ROOT / "Server/Particles/Infinite/Circuitry"
GOLD, RED = METALS["Gold"], px.SCARLET
RAMPS = px.CIRCUITRY + (TEAL, GOLD, RED)
FIT, RISE, CYCLE = 60, 120, 120
REST = (0, 0, 0)


@b.painter
def crystal(face, w, h, seed, ramp, live):
    """A cut optical surface with a dark girdle and a bright reflected edge."""
    x, y = px.grid(w, h)
    u, v = np.abs(2 * x - w + 1), np.abs(2 * y - h + 1)
    edge = np.maximum(u, v)
    t = 1 + (y < x).astype(int) + (x + y < w) + int(live)
    img = px.image(ramp, np.clip(t, 0, ramp.top))
    img[(u > v) & (x < w / 2), :3] = ramp(ramp.top)
    img[edge >= min(w, h) - 1, :3] = ramp(0)
    img[(v == u) & (y < h / 2), :3] = PEARL(4)
    return img


@b.painter
def indicators(face, w, h, seed, ramp, live):
    x, y = px.grid(w, h)
    u, v = (x, y) if w >= h else (y, x)
    img = px.image(ramp if live else DEEP_TEAL, 1 + int(live) + (v == 0))
    img[u % 5 == 0, :3] = FRAME(0)
    img[(u % 5 == 1) & (v == 0), :3] = PEARL(4) if live else ramp(2)
    return img


@b.painter
def dial(face, w, h, seed, ramp, live):
    x, y = px.grid(w, h)
    img = px.image(FRAME, 1 + px.tiles(x, y, seed, tw=2, th=2))
    curve = ((x * 3 // 4) % max(1, h - 3)) + 1
    img[(x % 3 == 0) | (y % 3 == 0), :3] = DEEP_TEAL(1)
    img[y == curve, :3] = ramp(3 if live else 2)
    img[(x > w - 5) & (y < 3), :3] = AMBER(2)
    return px.inset(img, FRAME, 0, 0, w - 1, h - 1)


@b.spatial
def pad(face, w, h, where, seed, lab, live):
    """Concentric landing marks painted continuously across the stepped lid."""
    x, _, z = b.Frame((16, 0, 0) if lab else (0, 0, -6)).local(where)
    u, v = abs(x).astype(int), abs(z).astype(int)
    radius = np.floor(np.hypot(x, z)).astype(int)
    img = px.image(FRAME, 2 + px.tiles(x, z, seed))
    accent = TEAL if lab else EMERALD
    outer = 12 if lab else 18
    img[(u % 12 == 0) & (v > 7), :3] = FRAME(0)
    img[(u % 12 == 1) & (v > 7), :3] = FRAME(3)
    img[(radius == outer) | (radius == outer - 5), :3] = FRAME(0)
    img[(radius == outer - 1) | (radius == outer - 2), :3] = accent(3 if live else 1)
    img[(u + v < 11) & (u + v >= 8), :3] = PEARL(2)
    img[(u < 2) & (v < 2), :3] = accent(3)
    img[(radius < outer + 1) & (radius > outer - 5) & ((u < 2) | (v < 2)), :3] = AMBER(2)
    for a, c in ((outer + 2, 5), (outer + 6, 5)):
        pin = (u == a) & (v == c)
        img[pin, :3] = PEARL(3)
    return img


def metal(name, pos, size, ramp, tone=None, **faces):
    return Box(name, pos, size=size, paint={**b.metal(ramp, tone), **faces})


def glow(name, pos, size, ramp, live):
    return Box(name, pos, size=size, paint=indicators(ramp, live),
               shading="fullbright" if live else "standard")


def controller(name):
    """The established workshop case, with a key matching the finished mechanism."""
    lab = name == RESEARCH
    nodes = [n for n in b.workshop_base(False).nodes if not n.name.startswith(("Rail_", "Cell"))]
    for s in (-1, 1):
        nodes.append(metal("Catch", (s * 8, 31, 0), (3, 2, 16 if lab else 12), AMBER))
    nodes.append(Box("Pilot", (0, 31, 0), rot=quat("y", 45), size=(8, 2, 8),
                     paint=crystal(TEAL if lab else EMERALD, True), shading="fullbright"))
    return identify(Model(nodes))


def case(lab, live):
    x, z, w, d, h = (16, 0, 60, 28, 19) if lab else (0, -16, 92, 60, 10)
    steps = (5, 3, 2, 1) if lab else (8, 6, 4, 3, 2, 1)
    band = 3 if lab else 2
    accent = TEAL if lab else EMERALD
    wall = b.enamel()
    base = [
        *rounded("Skid", x, z, w, d, 0, band, b.metal(FRAME, 1), steps),
        *rounded("Body", x, z, w-4, d-4, band, h-band, wall, (4, 2, 1)),
        *rounded("Deck", x, z, w, d, h-band, h,
                 {**b.metal(FRAME), "top": pad(lab, live)}, steps),
    ]
    if lab:
        base += [
            metal("Bezel", (0, 9.5, 13), (16, 11, 2), DEEP_TEAL),
            Box("Readout", (0, 10, 14.5), size=(12, 8, 1), paint=dial(accent, live), shading="fullbright"),
            metal("Port", (22, 10, 13), (20, 8, 2), FRAME, 1),
            metal("Slot", (22, 10, 14.5), (14, 3, 1), FRAME, 0),
            metal("Lip", (22, 8, 15), (14, 1, 2), AMBER),
            glow("Status", (22, 14.5, 13.15), (18, 2, 2), accent, live),
            Box("Cooler", (16, 9.5, -12.5), size=(32, 9, 1), paint=b.vent_panel()),
        ]
    else:
        base += [metal("Bezel", (0, 5, 13), (24, 6, 2), DEEP_TEAL),
                 glow("Status", (0, 5, 14.5), (20, 3, 1), accent, live)]
    for s in (-1, 1):
        base.append(Box("Exhaust", (x + s*(w/2 - 1.5), h/2, z), rot=quat("y", s*90),
                        size=(14 if lab else 34, h-2*band, 1), paint=b.vent_panel()))
        for edge in (-1, 1):
            base.append(Box("Lock", (x + s*(w/2 - (5.24 if lab else 7.24)), h-band-1, z + edge*(d/2-4.21)),
                            size=(6, 5, 6), paint=b.amber_cap()))
    return Node("Case", children=base)


def spoke(name, angle, radius, depth, size, ramp, tone=None, lit=False):
    """A tangential part at the given clock angle, facing the operator."""
    q = quat("z", angle)
    return Box(name, tuple(qmatrix(q) @ (0, radius, depth)), rot=q, size=size,
               paint=b.metal(ramp, tone), shading="fullbright" if lit else "standard")


def research(live=False):
    """A two-axis instrument. Four orbiting lenses examine a suspended sample."""
    supports = []
    for s in (-1, 1):
        x = 16 + 24*s
        supports.extend([
            metal("Seat", (x, 21, 0), (11, 4, 20), DEEP_TEAL),
            metal("Rail", (x, 30, 0), (8, 16, 13), FRAME),
            metal("Sleeve", (x, 30, 0), (9, 12, 15), PEARL),
            glow("Gauge", (x, 30, 8), (4, 9, 1), TEAL, live),
            metal("Pivot", (x, 42, 0), (9.8, 12, 13.82), DEEP_TEAL),
            metal("Hub", (x, 42, 7.9), (7.8, 8, 2), AMBER),
            metal("Bolt", (x, 42, 9.4), (4, 4, 1), FRAME),
            metal("Return", (x, 41, -7.4), (6, 8, 1), FRAME, 1),
        ])
    # Alternating shingle depths keep neighbouring angled plates on separate planes.
    hoop, rotor = [], []
    for i in range(16):
        a = i*22.5
        hoop.append(spoke("Arc", a, 19, .12*(i % 2), (8, 4, 8), PEARL if i % 4 else DEEP_TEAL))
        if i % 4 != 0:
            hoop.append(spoke("Inlay", a, 19, 4.5, (5, 2, 1), TEAL if i % 2 else AMBER, 2, live))
    for i in range(12):
        rotor.append(spoke("Race", i*30, 15.3, .15*(i % 2), (9, 2, 6), FRAME))
    for i in range(4):
        a = i*90 + 45
        rotor += [spoke("Cartridge", a, 13, 0, (6, 5, 7), AMBER),
                  spoke("Sensor", a, 10.5, .1, (4, 2, 5), TEAL, 2, live),
                  spoke("Lens", a, 13, 4, (4, 3, 1), DEEP_TEAL if not live else EMERALD, 3, live)]
    sample = Box("Facets", rot=quat("z", 45), size=(10, 10, 9), paint=crystal(TEAL, live), shading="fullbright")
    head = Node("Optics", (16, 42, 0), children=[
        *hoop, Node("Scanner", children=rotor), Node("GemLift", children=[Node("Sample", children=[sample])]),
        Node("Glints", (0, -4, 5)),
    ])
    return identify(Model([case(True, live), Node("Stands", children=supports), head]))


def augmentation(live=False):
    """An open fitting bay with mirrored tool slides and a rear calibration dial."""
    pylons, carriages = [], []
    for s, tag in ((-1, "L"), (1, "R")):
        x = 32*s
        pylons += [
            *rounded("Shoe", x, -15.18, 22, 54, 10, 14, b.metal(DEEP_TEAL), (3,)),
            metal("Mount", (x, 18, -32), (17, 8, 19), FRAME),
            metal("Column", (x, 26.5, -32), (15, 9, 17), PEARL),
            metal("Joint", (x, 33, -32), (16, 4, 18), AMBER),
            metal("Cover", (x, 39, -32), (14, 8, 16), PEARL),
            metal("Sleeve", (x, 47, -32), (16, 8, 18), DEEP_TEAL),
            Box("Inlet", (x, 26.5, -41), size=(10, 7, 1), paint=b.vent_panel()),
            metal("Conduit", (s*26, 17, -15), (6, 6, 21), FRAME),
            metal("Tie", (s*26, 17, -15), (7, 7, 4), AMBER),
            metal("Heel", (x, 18, 0), (16, 8, 16), PEARL),
            metal("Hydraulic", (x, 26, 0), (12, 8, 12), FRAME),
            metal("Fork", (x, 32, 0), (14, 5, 15), DEEP_TEAL),
            glow("Stroke", (x, 26, 6.5), (6, 5, 1), EMERALD, live),
            metal("Cable", (x, 41, -15), (8, 7, 22), FRAME),
            *rounded("Jack", x, -1, 13, 16, 34.5, 43.5, b.enamel(), (3,)),
            metal("Cap", (x, 45, -1), (10, 3, 12), DEEP_TEAL),
            Box("Locknut", (x, 39, 8), size=(7, 7, 2), paint=b.amber_cap()),
        ]
        jaw = [
            metal("Rod", (s*31.25, 39, -1), (12, 5, 7), FRAME, 3),
            metal("Cuff", (s*26, 39, -1), (5, 8, 11), AMBER),
            metal("Contact", (s*23, 39, -1), (2, 6, 8), DEEP_TEAL),
            glow("Tip", (s*21.5, 39, -1), (1, 4, 6), EMERALD, live),
        ]
        carriages.append(Node("Slide" + tag, children=jaw))

    crown = Node("Bridge", children=[
        *rounded("BridgeFoot", 0, -32, 74, 16, 51, 54, b.metal(FRAME), (3,)),
        *rounded("BridgeTop", 0, -32, 78, 18, 54, 59, b.enamel(), (4, 2)),
        *rounded("Brow", 0, -32, 44, 14, 59, 62, b.metal(DEEP_TEAL), (3,)),
        glow("Beacon", (0, 63, -32), (24, 2, 8), EMERALD, live),
        metal("Monitor", (0, 55, -22), (22, 8, 2), FRAME),
        Box("Console", (0, 55, -20.5), size=(18, 6, 1),
            paint=dial(EMERALD, live), shading="fullbright"),
        Box("Radiator", (0, 56, -41.5), size=(36, 5, 1), paint=b.vent_panel()),
    ])
    race, orbit = [], []
    for i in range(12):
        a = i*30
        race.append(spoke("Yoke", a, 17, .16*(i % 2), (10, 5, 8), DEEP_TEAL if i % 3 else FRAME))
        if i % 6:
            race.append(spoke("Strip", a, 17, 4.5, (6, 3, 1), EMERALD, 3 if live else 1, live))
        if i % 4 == 0:
            orbit += [spoke("Shuttle", a, 13.5, 1, (7, 5, 7), PEARL),
                      spoke("Energizer", a, 12, 5, (5, 3, 1), AMBER, 3, live)]
    halo = Node("Halo", (0, 32, -31), children=[
        *race, Node("Orbit", children=orbit), Node("Glints", (0, -6, 4)),
    ])
    pedestal = metal("Stand", (0, 13, -31), (19, 6, 13), FRAME)
    return identify(Model([case(False, live), Node("Supports", children=[pedestal, *pylons]),
                           halo, crown, *carriages]))


def working(name):
    if name == RESEARCH:
        return anim.machine({}, {"Scanner": ("z", 1), "Sample": ("y", -1)}, frames=CYCLE,
                            strokes={"GemLift": ((0, .75, 0), 2, 0)})
    # The probes advance together, hold for the calibration pulse, then park.
    reach = ((0, 0), (8, 0), (20, 2), (36, 5), (55, 5), (69, 3), (80, 5), (90, 5), (110, 0))
    return anim.machine({}, {"Orbit": ("z", -1)}, frames=CYCLE, moves={
        "SlideL": [(t, (v, 0, 0)) for t, v in reach],
        "SlideR": [(t, (-v, 0, 0)) for t, v in reach],
    })


def fit(name, chassis):
    """Nest the uprights and close the sliding workshop case around the assembly."""
    lab = name == RESEARCH
    parts, shown, moves = [], {}, {}
    lower = {"*": corner_bar(False), "bottom": b.amber_cap()}
    upper = {"*": corner_bar(True), "top": b.amber_cap()}

    def retract(group):
        for p, _, _ in Model([group])._boxes():
            p.pos = tuple(a + b for a, b in zip(p.pos, group.pos))
            p.hidden = p.fleeting = True
            shown[p.name] = [(0, True), (35, False)]
            parts.append(p)

    # The control face stays on the stationary lower shell as the lid slides in.
    front = [
        metal("Boot", (0, 1.5, 0), (29, 3, 29), FRAME),
        metal("Control", (0, 9.55, 0), (26, 13, 26), PEARL),
        metal("Upper", (0, 20, 0), (25, 10, 25), PEARL),
        metal("Socket", (0, 27.5, 0), (28, 5, 28), DEEP_TEAL),
        metal("Runners", (0, 31, 0), (17, 2, 11), FRAME),
        metal("Window", (0, 13, 13.61), (18, 10, 1.22), DEEP_TEAL),
        Box("ReadoutFit", (0, 13, 14.5), size=(12, 6, 1), paint=b.small_screen(), shading="fullbright"),
    ]
    for i, (x, z) in enumerate(b.CORNERS):
        front.append(Box(f"Trim{i}", (12.4*x, 14, 12.4*z), size=(4, 22, 4), paint=upper))
    retract(Node("ConsoleFit", children=front))
    for tag in ("Upper", "Socket", "Runners"):
        moves[tag] = [(5, 33, REST, (0, -7.76, 0), "in")]

    # Adjacent frame pairs share a centre sleeve. The two rails latch on
    # the way down, leaving enough space for the stepped deck to settle.
    columns = [(0, 0), (1, 0)] if lab else [(x, z) for x in (-1, 0, 1) for z in (-1, 0) if x or z]
    for i, (x, z) in enumerate(columns):
        tag = f"Rack{i}"
        elevated = lab and i == 0
        stages = [(40, 15, 5.82, 25), (55.5, 16, 6, 38)] if elevated else [
            (11, 21, 5.8, 0), (32, 22, 6, 19), (53, 21, 6.2, 37.8)]
        bars = []
        for j, (height, length, size, travel) in enumerate(stages):
            group = f"{tag}_{j}"
            posts = [Box(f"{group}_{k}", (a*12.58, height, c*12.58), size=(size, length, size),
                         paint=upper if j == len(stages)-1 else lower)
                     for k, (a, c) in enumerate(b.CORNERS)]
            edge = (12.45 + .18*j) * (1 if z == 0 else -1)
            posts.append(metal(group + "Rail", (0, height + 5.68, edge), (20, 4, 4), PEARL))
            if j == len(stages)-1:
                outside = 12.6 if x > 0 else -12.6
                posts.append(metal(group + "Rear", (0, height + 5.68, -edge), (20, 4, 4), PEARL))
                posts.append(metal(group + "Side", (outside, height + 5.68, 0), (4, 4, 20), PEARL))
            bars.extend(posts)
            if travel:
                for p in posts:
                    moves[p.name] = [(2+i, 33, REST, (0, -travel, 0), "in")]
        rack = Node(tag, (x*32, 0, z*32), children=bars)
        retract(rack)

    parts.append(copy.deepcopy(chassis))
    lift = 7.64 if lab else 14.65
    for p, _, _ in Model([chassis])._boxes():
        shown[p.name] = [(0, False), (35, True)]
        if p.name.startswith("Deck_"):
            moves[p.name] = [(35, 57, (0, lift, 0), REST, "in")]
    x, z = (16, 0) if lab else (0, -16)
    for i in range(1 if lab else 2):
        y = 19.62 if lab else 11.16 + 7.65*i
        w, d = (53, 21) if lab else (84-i, 52-i)
        liner = metal(f"Liner{i}", (x, y, z), (w, 8, d), DEEP_TEAL)
        liner.hidden = liner.fleeting = True
        parts.append(liner)
        shown[liner.name] = [(0, False), (35, True), (57, False)]
        moves[liner.name] = [(35, 57, REST, (0, -7.46*(i+1), 0), "in")]
    return Model(parts), anim.unfolding(moves, shown, FIT)


def unfold(name, model):
    """Raise the mechanism through the seated plate and run a calibration stroke."""
    lab = name == RESEARCH
    floor = 19 if lab else 10
    moves, shown = {}, {}
    for group in model.nodes[1:]:
        start = (0, -56, 0)
        mid = (0, -29.14, 0)
        moves[group.name] = [(3, 32, start, mid, "in"), (32, 74, mid, REST)]
    # Reveal each sleeve only as it emerges from its socket. All of the
    # optical parts travel together, retaining their original pivots.
    travel = anim.unfolding(moves, {}, RISE)["nodeAnimations"]
    for group in model.nodes[1:]:
        track = travel[group.name]["position"]
        t = [k["time"] for k in track]
        depth = [k["delta"]["y"] for k in track]
        for p, r, at in Model([group])._boxes():
            dy = np.abs(r[1]) @ np.asarray(p.extent) / 2
            low, high = at[1] - dy, at[1] + dy
            reveal = int(np.ceil(np.interp(max(floor - high + .05, -low), depth, t)))
            shown[p.name] = [(0, False), (reveal, True)]
    if not lab:
        for side, tag in ((1, "SlideL"), (-1, "SlideR")):
            test = (4.5*side, 0, 0)
            moves[tag] += [(76, 91, REST, test), (95, 111, test, REST)]
    else:
        moves["GemLift"] = [(77, 91, REST, (0, .75, 0)), (91, 107, (0, .75, 0), REST)]
    shown["Status"] = [(0, True), (95, False), (99, True), (104, False), (108, True)]
    up = anim.unfolding(moves, shown, RISE)
    joint = "Scanner" if lab else "Orbit"
    b.turn_joint(up, joint, [(t, quat("z", angle)) for t, angle in
                              ((0, 0), (63, 0), (77, -17), (94, 42), (110, -3), (116, 0))])
    return up


def check_handoff(full, seated, close, rise):
    def layout(model):
        return {p.name: (p.extent, tuple(np.round(o, 4)), tuple(np.round(m.ravel(), 4)))
                for p, m, o in model._boxes()}

    assert layout(snapshot(seated, close, FIT-1)) == layout(snapshot(full, rise, 0))
    assert layout(snapshot(full, rise, RISE-1)) == layout(full)
    check_motion("Frame seating", seated, close, (0, 13, 23, 34, 35, 47, 59))
    check_motion("Unfold", full, rise, (0, 17, 22, 38, 49, 58, 74, 92, 106, 119))


# The glyph is cut into the front face of each chip. The matching edge colour
# remains visible when the chip lies face down or is viewed from the side.
CHIPS = {
    "Prospector": (AMBER, (
        "....#....", "...###...", "..##.##..", ".##...##.", "##..#..##",
        ".#######.", "..##.##..", "...###...", "....#....")),
    "Magnet": (RED, (
        "###...###", "###...###", ".........", "###...###", "###...###",
        "###...###", ".###.###.", "..#####..", "...###...")),
    "Recycler": (EMERALD, (
        "....#....", "..####...", ".#####...", "##..#..##", "##.....##",
        "##..#..##", "...#####.", "...####..", "....#....")),
    "Reserve": (TEAL, (
        "....#....", "...###...", "..#####..", "..##.##..", ".##...##.",
        "##.....##", "##.....##", ".##...##.", "..#####..")),
    "Conduit": (GOLD, (
        ".....##..", "....##...", "...##....", "..###....", ".#######.",
        "....###..", "....##...", "...##....", "..##.....")),
    "Surveyor": (VIOLET, (
        ".........", "...###...", ".##...##.", "##..#..##", "#..###..#",
        "##..#..##", ".##...##.", "...###...", ".........")),
}


@b.painter
def glyph(face, w, h, seed, name):
    ramp, rows = CHIPS[name]
    x, y = px.grid(w, h)
    img = px.image(FRAME, 1 + ((x + y) % 6 == 0))
    px.raised(img, ramp, 0, 0, w-1, h-1)
    for v, row in enumerate(rows):
        for u, mark in enumerate(row):
            if mark == "#":
                px.put(img, ramp, ramp.top if u+v < 8 else ramp.top-1, u+2, v+2)
    return img


@b.painter
def traces(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(DEEP_TEAL, 1 + px.tiles(x, y, seed))
    trace = np.abs(x - w//2) + np.maximum(0, y - 6)
    img[(trace % 4 == 2) & (y > 1), :3] = DEEP_TEAL(3)
    img[(trace % 4 == 2) & (y == 2), :3] = GOLD(3)
    return px.raised(img, FRAME, 0, 0, w-1, h-1)


def chip(name):
    ramp, _ = CHIPS[name]
    body = [
        metal("Board", (0, 10, 0), (15, 16, 3), FRAME, back=traces()),
        metal("Die", (0, 10, 2), (13, 13, 1), FRAME, front=glyph(name)),
        metal("Tab", (0, 18.5, 0), (11, 1, 3), ramp),
        metal("Connector", (0, 1.5, 0), (11, 1, 2), DEEP_TEAL),
    ]
    for x in (-5, -2.5, 0, 2.5, 5):
        body.append(metal("Pin", (x, 1.5, 0), (2, 3, 4), GOLD))
    for x in (-8, 8):
        body.append(metal("Key", (x, 11, 0), (1, 10, 3), ramp))
        for y in (6, 16):
            body.append(metal("Clip", (x, y, 0), (2, 2, 4), PEARL))
    return identify(Model(body))


def build_chip(name):
    key = "Circuitry_Chip_" + name
    model = chip(name)
    model.pack()
    b.write_report(key, model, RAMPS)
    data = json.loads((parts.ITEMS / "Circuitry_Logic_Array.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {"Name": f"circuitry.items.{key}.name",
                                     "Description": f"circuitry.items.{key}.description"}
    data.update(b.held_item(ROOT, key, model), MaxStack=16, Icon=f"Icons/ItemsGenerated/{key}.png")
    save_png(b.render_icon(model, yaw=-21, pitch=18, margin=.055), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def effect(lab):
    """A few refracted glints above the sample or rising calibration marks."""
    name = "Circuitry_Spectrum" if lab else "Circuitry_Calibration"
    ramp = TEAL if lab else EMERALD
    texture = f"Particles/Textures/Infinite/{name}.png"
    x, y = px.grid(32, 32)
    u, v = abs(x-15.5), abs(y-15.5)
    if lab:
        distance = u + v
        mask = (distance < 9) | ((u < 1) & (v < 14)) | ((u < 12) & (v < 1))
    else:
        distance = abs(u + y - 17)
        mask = (distance < 3) & (u < 11)
        mask |= (abs(u + y - 24) < 2) & (u < 6)
    sprite = np.zeros((32, 32, 4))
    sprite[mask, :3] = ramp(2)
    sprite[mask & (distance < 5), :3] = ramp(3)
    sprite[mask & (distance < 2), :3] = PEARL(4)
    sprite[mask, 3] = 1
    save_png(sprite, COMMON / texture)

    def spread(a, c):
        return {"Min": a, "Max": c}

    reach = .14 if lab else .23
    emitter = {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
        "ParticleRotateWithSpawner": False, "LinearFiltering": False, "LightInfluence": 0,
        "ParticleLifeSpan": spread(.32, .65), "SpawnRate": spread(5, 8),
        "TotalParticles": spread(-1, -1), "MaxConcurrentParticles": 6,
        "EmitOffset": {"X": spread(-reach, reach), "Y": spread(0, .12), "Z": spread(-.05, .05)},
        "InitialVelocity": {"Speed": spread(.35, .68), "Yaw": spread(-180, 180), "Pitch": spread(68, 90)},
        "Particle": {
            "Texture": texture, "FrameSize": {"Width": 32, "Height": 32},
            "ScaleRatioConstraint": "OneToOne",
            "Animation": {"0": {"Opacity": 0}, "24": {"Opacity": 1}, "100": {"Opacity": 0}},
            "InitialAnimationFrame": {"Scale": {"X": spread(.09, .17)}, "Opacity": 1},
        },
    }
    write_json(FX / "Spawners" / f"{name}.particlespawner", emitter)
    write_json(FX / f"{name}.particlesystem", {"Spawners": [{"SpawnerId": name, "FixedRotation": True}],
                                               "CullDistance": 48})
    return name


def look(label, animation=None):
    state = {"CustomModel": FOLDER + label + ".blockymodel",
             "CustomModelTexture": [{"Texture": FOLDER + label + ".png", "Weight": 1}]}
    if animation:
        state["CustomModelAnimation"] = FOLDER + animation + ".blockyanim"
    return state


def case_hitbox(name):
    """Fit the workshop shell, display, four uprights and raised catches."""
    loose = [
        ((-15, 0, -13), (15, 3, 13)), ((-14, 0, -14), (14, 3, 14)),
        ((-13, 0, -15), (13, 3, 15)), ((-13, 3, -13), (13, 25, 13)),
        ((-9, 8, 13), (9, 20, 14)), ((-6, 11, 14), (6, 17, 15)),
        ((-14, 25, -13), (14, 28, 13)), ((-13, 25, -14), (13, 28, 14)),
        ((-12, 28, -11), (12, 30, 11)), ((-11, 28, -12), (11, 30, 12)),
        ((-6, 30, -6), (6, 32, 6)),
    ]
    depth = 8 if name == RESEARCH else 6
    for s in (-1, 1):
        loose.append(((8*s - 1.5, 30, -depth), (8*s + 1.5, 32, depth)))
        loose.append(((11.8*s - 3, 21, 9), (11.8*s + 3, 27, 15.5)))
        for z in (-12.4, 12.4):
            loose.append(((12.4*s - 2, 3, z-2), (12.4*s + 2, 25, z+2)))
    box = "Circuitry_" + name + "_Base"
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{box}.json", hitbox_json(loose))
    return box


def publish(name, full):
    lab = name == RESEARCH
    key = "Circuitry_" + name
    data = storage.template("Machine_Frame", name, 1, RECIPES[name])
    data.update(b.held_item(ROOT, key, full, miniature=True, center_height=True))
    data["Tags"] = {"Infinite": ["Energy", "ItemPort"]}
    save_png(b.render_icon(full, yaw=-31, pitch=21, margin=.035), COMMON / data["Icon"])

    # The final part pass supplies the fitted surfaces of the completed structure.
    box = case_hitbox(name)
    block = data["BlockType"]
    block.update(look(name + "_Base"), VariantRotation="NESW", HitboxType=box, InteractionHitboxType=box,
                 InteractionHint="circuitry.interactionHints.unbuilt")
    block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Infinite_Assembly"}]}}
    block["BlockEntity"]["Components"] = {
        "CircuitryLab": {"Research": lab},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": LAYERS[name],
            "FitTime": FIT/60, "UnfoldTime": (FIT+RISE)/60, "Screen": key,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam",
        },
    }
    states = {
        "Fit": look(name + "_Fit", name + "_Fit"),
        "Unfold": look(name, name + "_Unfold"),
        "Built": look(name),
        "Working": {
            **look(name + "_On", name + "_On"), "Looping": True,
            "AmbientSoundEventId": "SFX_" + key, "Light": {"Color": "#158" if lab else "#163"},
            "Particles": [{"SystemId": effect(lab), "TargetNodeName": "Glints"}],
        },
    }
    for state in states.values():
        state["InteractionHint"] = "circuitry.interactionHints.machine"
    block["State"] = {"Definitions": states}
    write_json(ITEMS / f"{key}.json", data)


def save(label, model):
    model.pack()
    assert len(list(model._walk())) <= 143, label
    b.write_report(label, model, RAMPS)
    b.write_small_json(COMMON / FOLDER / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / FOLDER / f"{label}.png")


def build_station(name, factory):
    b._made[0] = 54000
    full = factory(False)
    b._made[0] = 54000
    live = factory(True)
    seated, close = fit(name, full.nodes[0])
    rise, cycle = unfold(name, full), working(name)
    check_handoff(full, seated, close, rise)
    check_motion(name, live, cycle, (0, 12, 26, 47, 63, 75, 94, 110))
    for label, model in (("_Base", controller(name)), ("_Fit", seated), ("", full), ("_On", live)):
        save(name + label, model)
    for label, model, clip in (("_Fit", seated, close), ("_Unfold", full, rise), ("_On", live, cycle)):
        b.save_animation("Lab/" + name + label, model, clip)
    publish(name, full)


def build_augmentations():
    initial = b._made[0]
    try:
        build_station(RESEARCH, research)
        build_station(AUGMENT, augmentation)
        for name in CHIPS:
            b._made[0] = 54100
            build_chip(name)
    finally:
        b._made[0] = initial


if __name__ == "__main__":
    build_augmentations()
