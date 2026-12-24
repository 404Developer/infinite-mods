"""Deep Drill, Mining Laser, Prospector and reusable ore nodes for the workshop."""

import copy
import json
import math

import numpy as np

import build as b
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, qmatrix, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from oil_processing import check_motion, corner_bar, lamp, rounded, snapshot
from steam_devices import frame as frame_posts, identify, unfold

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
BLOCKS = "Blocks/Infinite/Circuitry/Mining/"
PARTICLES = ROOT / "Server/Particles/Infinite/Circuitry"
DRILL, LASER = "Deep_Drill", "Mining_Laser"
PLANS = {
    DRILL: [["FFF", "FFF", "F*F"], ["FFF", "FFF", "FFF"], ["FFF", "FFF", "FFF"]],
    LASER: [["F", "*"]],
}
METALS = ("Iron", "Copper", "Gold", "Cobalt", "Silver", "Thorium", "Adamantite", "Mithril", "Onyxium", "Prisma", "Uranium")
MINERALS = {
    "Charcoal": ("Ingredient_Charcoal", "Iron", ("#090E19", "#161B24", "#262D38", "#525765", "#A39BA4")),
    "RedCrystal": ("Ingredient_Crystal_Red", "Copper", ("#4D1129", "#992139", "#ED3141", "#FF7160", "#FFE69F")),
    "BlueCrystal": ("Ingredient_Crystal_Blue", "Copper", ("#191347", "#222E91", "#2257D5", "#468EF7", "#BFDFFF")),
    "Emerald": ("Rock_Gem_Emerald", "Gold", ("#062D28", "#096048", "#0AA561", "#4ADC77", "#DEFFB8")),
    "Diamond": ("Rock_Gem_Diamond", "Gold", ("#345F8F", "#469DCE", "#77D7ED", "#D6F9FF", "#FFFFFF")),
}
ORE_COLORS = {**px.METALS, "Uranium": px.EMERALD,
              **{key: px.Ramp(key, list(shades), 2) for key, (_, _, shades) in MINERALS.items()}}
RAMPS = (*px.CIRCUITRY, TEAL, *(ORE_COLORS[m] for m in (*METALS, *MINERALS)))
FIT, RISE, CYCLE = 60, 120, 120
REST = (0, 0, 0)


@b.painter
def indicator(face, w, h, seed, live):
    """A row of backlit segments under a common bevel."""
    x, y = px.grid(w, h)
    u, v = (x, y) if w > h else (y, x)
    ribs = np.minimum(u, max(w, h) - 1 - u) % 6
    img = px.image(EMERALD if live else DEEP_TEAL, 1 + int(live) + (v == 1))
    img[ribs == 0, :3] = FRAME(0)
    img[(ribs == 1) & (v == 1), :3] = EMERALD(4) if live else DEEP_TEAL(3)
    return img


@b.painter
def machined(face, w, h, seed):
    """A polished piston with two dark grooves at each end."""
    x, y = px.grid(w, h)
    u, v = (x, y) if h > w else (y, x)
    cap = np.minimum(v, max(h, w) - 1 - v)
    img = px.image(PEARL, np.array([0, 2, 4, 2, 1, 0])[u * 6 // min(w, h)])
    img[(cap == 2) | (cap == 4), :3] = FRAME(1)
    return img


@b.painter
def glass(face, w, h, seed, live):
    """An emerald switch under faceted glass, lit even at rest."""
    x, y = px.grid(w, h)
    d = np.minimum(np.minimum(x, w - x - 1), np.minimum(y, h - y - 1))
    img = px.image(EMERALD, np.where(d == 0, 0, 1 + int(live) + (y < h / 2)))
    img[(x + y < 6) & (d > 0), :3] = EMERALD(4)
    img[(x + y == 9) & (d > 1), :3] = EMERALD(3)
    return img


def controller(name):
    """The same workshop case as the processors, with a socket or two lens rails on top."""
    parts = [p for p in b.workshop_base(False).nodes if not p.name.startswith(("Rail_", "Cell"))]
    if name == DRILL:
        parts += rounded("Chuck", 0, 0, 17, 17, 30, 31, b.metal(FRAME), (5, 3, 2, 1, 1))
        for i in range(4):
            a = 90 * i
            parts.append(Box(f"Jaw{i}", sh.turned((0, 31.5, 6), a), rot=quat("y", a),
                             size=(6, 1, 4), paint=b.metal(AMBER)))
    else:
        for i, x in enumerate((-7, 7)):
            parts.append(Box(f"Guide{i}", (x, 31, 0), size=(3, 2, 18), paint=machined()))
        parts.append(Box("Prism", (0, 30.5, 0), size=(6, 1, 14), paint=b.metal(TEAL)))
    parts.append(lamp("Pilot", (0, 31.5, 0), (5, 1, 5)))
    return Model(parts)


@b.spatial
def drill_plate(face, w, h, where, seed):
    """A single bolted throat and stepped return grilles across the deck seams."""
    x, _, z = b.Frame((0, 0, -32)).local(where)
    u, v = np.abs(x).astype(int), np.abs(z).astype(int)
    distance = np.maximum(u, v)
    tone = px.tiles(x, z, seed, tw=3, th=3, p=.45)
    img = px.image(FRAME, 2 + tone)
    img[(distance == 45) | (distance == 24), :3] = FRAME(4)
    img[(distance == 19) | (distance == 23), :3] = FRAME(0)
    img[(distance > 19) & (distance < 23)] = px.image(DEEP_TEAL, 3 + tone)[(distance > 19) & (distance < 23)]
    img[(distance == 21) & (np.minimum(u, v) % 8 < 2), :3] = PEARL(1)
    slots = (v >= 29) & (v < 39) & (u < 17)
    img[slots, :3] = FRAME(0)
    img[slots & (u % 3 == 1), :3] = FRAME(3)
    img[slots & (v == 29), :3] = DEEP_TEAL(3)
    img[slots & (v == 38), :3] = FRAME(4)
    img[(u == v) & (v > 24), :3] = FRAME(0)
    img[(u == v + 1) & (v > 24), :3] = FRAME(3)
    for cx, cz in ((24, 39), (39, 24), (20, 28), (28, 20)):
        pin = np.maximum(abs(u - cx), abs(v - cz))
        img[pin < 2, :3] = FRAME(0)
        img[pin == 0, :3] = PEARL(0)
    return img


def deck(label, width, opening, y0, y1, paint, steps):
    """A stepped square with a clear vertical bore for the entire travel of the screw."""
    shape = sh.rounded(width, width, steps)
    offset = (width - opening) // 2
    shape[offset:-offset, offset:-offset] = False
    parts = sh.slab(label, shape, y0, y1, paint)
    if label == "Shell":
        for part in parts:
            z = part.pos[2]
            if z:
                inside = "back" if z > 0 else "front"
                part.paint = {**paint, inside: b.metal(DEEP_TEAL, 1)["*"]}
    return parts


def drill_case():
    dark = b.metal(FRAME)
    parts = [
        *rounded("Foot", 0, 0, 92, 92, 0, 4, dark, (6, 6, 4, 4, 2, 2)),
        *deck("Shell", 86, 38, 4, 20, b.enamel(), (4, 4, 2, 2)),
        *deck("Deck", 92, 38, 20, 24, {**dark, "top": drill_plate()}, (6, 6, 4, 4, 2, 2)),
    ]
    for i, (sx, sz) in enumerate(b.CORNERS):
        parts += [
            Box(f"Corner{i}", (sx * 39.4, 12, sz * 39.4), size=(7, 16, 7), paint=dark),
            Box(f"Lock{i}", (sx * 39.7, 19, sz * 39.7), size=(8, 8, 8), paint=b.amber_cap()),
        ]
    return Node("Case", children=parts)


def trim(live):
    """One inset output tray on the front, louvers and coolant returns on the other faces."""
    dark, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    parts = [
        Box("Console", (0, 12, 44), size=(38, 16, 2), paint=dark),
        Box("Escutcheon", (-4, 12, 45.5), size=(24, 12, 1), paint=teal),
        Box("Tray", (-4, 11, 46.5), size=(20, 7, 1), paint=b.dark_back()),
        Box("Lip", (-4, 8, 47.5), size=(21, 2, 1), paint=b.metal(AMBER)),
        Box("Screen", (13, 14, 45.5), size=(8, 8, 1), paint=b.small_screen(), shading="fullbright"),
        Box("Light", (-4, 16.5, 46.5), size=(20, 2, 1), paint=indicator(live), shading="fullbright"),
        Box("RearVent", (0, 12, -43.5), size=(46, 12, 1), paint=b.vent_panel()),
    ]
    for s in (-1, 1):
        parts.append(Box("Filter", (s * 43.5, 12, 0), size=(1, 12, 42), paint=b.vent_panel()))
        for z in (-29, 29):
            parts.append(Box("Condenser", (s * 43.5, 12, z), size=(1, 10, 10),
                             paint=indicator(live), shading="fullbright" if live else "standard"))
        parts.append(Box("Vent", (s * 27, 12, 43.5), size=(12, 12, 1), paint=b.vent_panel()))
        parts.append(Box("Intake", (s * 28, 12, -43.5), size=(8, 9, 1), paint=b.amber_cap()))
    return Node("Trim", children=parts)


def guides(live):
    """Four overlapping stages keep the overhead crossbeam connected all the way up."""
    parts = []
    for s in (-1, 1):
        x = s * 33
        parts += [
            Box("PylonFoot", (x, 27, 0), size=(21, 6, 28), paint=b.metal(DEEP_TEAL)),
            Box("Pylon", (x, 35, 0), size=(17, 20, 22), paint=b.enamel()),
            Box("Rail", (x, 52, 0), size=(13, 22, 17), paint=b.metal(DEEP_TEAL, 1)),
            Box("Column", (x, 70, 0), size=(10, 22, 12), paint=machined()),
            Box("Shoe", (x, 43.5, 0), size=(18.22, 4, 23), paint=b.metal(FRAME)),
            Box("Window", (x, 35.5, 11.5), size=(11, 10, 1), paint=b.vent_panel()),
            Box("Level", (s * 41.75, 36, 0), size=(1, 9, 14), paint=indicator(live),
                shading="fullbright" if live else "standard"),
        ]
    return Node("Guides", children=parts)


def crossbeam(live):
    """Full-span bridge with an inspection lens above the hydraulic feed shaft."""
    dark, teal = b.metal(FRAME), b.metal(DEEP_TEAL)
    parts = [
        *rounded("Bridge", 0, 0, 85, 24, 80, 84, dark, (4, 4, 2, 2)),
        *rounded("Cover", 0, 0, 82, 22, 84, 90, b.enamel(), (3, 2)),
        *rounded("Crown", 0, 0, 32, 28, 90, 93, teal, (4, 4, 2, 2)),
        Box("Gasket", (0, 93.5, 0), size=(21, 1, 18), paint=dark),
        Box("Cell", (0, 95, 0), size=(18, 2, 15), paint=glass(live), shading="fullbright"),
        Box("Ram", (0, 72, 0), size=(11, 16, 11), paint=machined()),
    ]
    for s in (-1, 1):
        parts.append(Box("Radiator", (29 * s, 90.5, 0), size=(18, 1, 15), paint=b.vent_panel()))
        for z in (-9, 9):
            parts.append(Box("Latch", (38.45 * s, 86.18, z), size=(7, 7, 7), paint=b.amber_cap()))
    return Node("BridgeLift", children=parts)


def spindle():
    """One continuous flight. Successive steps follow the pitch and narrow towards the tip."""
    steel, brass = b.metal(FRAME, 3), b.metal(AMBER, 2)
    parts = [
        Box("Spine", (0, 31, 0), size=(10.78, 18, 10.78), paint=steel),
        Box("SpineTop", (0, 50, 0), size=(11, 20, 11), paint=steel),
        Box("Point", (0, 20.5, 0), size=(8, 5, 8), paint=b.metal(PEARL, 2)),
        Box("Chuck", (0, 60, 0), size=(19, 4, 19), paint=b.metal(DEEP_TEAL)),
    ]
    for i in range(18):
        a = 30 * i - 22
        radius = min(15, 7 + 2 * i)
        # The tangential slope joins the neighbouring section as it rises.
        rot = qmul(quat("y", a), quat("z", 11))
        parts.append(Box(f"Flight{i}", sh.turned((0, 23 + i * 2, radius / 2 + 1), a),
                         rot=rot, size=(min(9, radius), 4, radius - 2), paint=brass))
    for i in range(4):
        a = 90 * i
        parts.append(Box(f"Dog{i}", sh.turned((0, 59, 10), a), rot=quat("y", a),
                         size=(6, 5, 4), paint=b.amber_cap()))
    return Node("Rotor", children=parts)


def carriage(live):
    """The screw and both sliding shoes ride on one yoke."""
    parts = [
        *rounded("Motor", 0, 0, 36, 30, 62, 75, b.enamel(), (6, 6, 4, 4, 2, 2)),
        *rounded("MotorSeal", 0, 0, 32, 28, 75, 79, b.metal(DEEP_TEAL), (4, 2)),
        Box("Gauge", (0, 68, 15.5), size=(24, 9, 1), paint=b.metal(FRAME, 1)),
        Box("DriveBand", (0, 68, 16.5), size=(20, 4, 1), paint=indicator(live), shading="fullbright"),
        Box("Cooler", (0, 68, -15.5), size=(24, 10, 1), paint=b.vent_panel()),
        spindle(),
    ]
    for s in (-1, 1):
        parts += [
            Box("Arm", (22 * s, 68, 0), size=(14, 10, 16), paint=b.metal(FRAME)),
            Box("Runner", (33 * s, 69, 0), size=(18, 14, 20), paint=b.metal(DEEP_TEAL)),
            Box("Clamp", (33 * s, 69, 10.54), size=(12, 8, 1.22), paint=b.amber_cap()),
        ]
    return Node("Carriage", children=parts)


def drill(live):
    # The controller is the middle of the front row.
    parts = [drill_case(), trim(live), guides(live), crossbeam(live), carriage(live), Node("Well", (0, 16, 0))]
    return identify(Model([Node("Derrick", (0, 0, -32), children=parts)]))


def drill_controller_boxes(full):
    """Clip the stationary deck and console to the front controller's own cell."""
    boxes = []
    for part, rot, at in full._boxes():
        half = np.abs(rot) @ (np.asarray(part.extent) / 2)
        lo = np.maximum(at - half, (-16, 0, -16))
        hi = np.minimum(at + half, (16, 32, 16))
        if np.all(hi > lo):
            assert np.array_equal(rot, np.eye(3)) and hi[1] <= 24, part.name
            boxes.append((tuple(lo), tuple(hi)))
    return boxes


@b.painter
def lens(face, w, h, seed, live):
    """Concentric rings and a stepped light reflection inside the optical glass."""
    x, y = px.grid(w, h)
    u, v = x - (w - 1) / 2, y - (h - 1) / 2
    r = np.sqrt(u * u + v * v)
    image = px.image(TEAL, np.where(r < 3.5, 1 + int(live), 0))
    image[(r > 4) & (r < 5.3), :3] = TEAL(3 if live else 1)
    image[r < 2.3, :3] = TEAL(3 if live else 2)
    image[(r < 1.2) | ((u + v < -2) & (u < 0) & (v < 0) & (r < 3.5)), :3] = PEARL(4)
    image[r > 5.3, :3] = DEEP_TEAL(0)
    return image


def laser_case():
    parts = [
        *rounded("Foot", 0, 0, 30, 62, 0, 2, b.metal(FRAME), (4, 2, 1, 1)),
        *rounded("Shell", 0, 0, 27, 58, 2, 8, b.enamel(), (3, 2, 1)),
        *rounded("Deck", 0, 0, 30, 62, 8, 10, b.metal(FRAME, 1), (4, 2, 1, 1)),
        Box("Socket", (0, 5, 29.5), size=(14, 6, 1), paint=b.metal(DEEP_TEAL)),
        Box("Slot", (0, 5, 30.5), size=(10, 3, 1), paint=b.dark_back()),
    ]
    for sx, sz in b.CORNERS:
        parts.append(Box("Lock", (sx * 11.38, 6, sz * 26.7), size=(6, 6, 6), paint=b.amber_cap()))
    return Node("Case", children=parts)


def optical_bench(live):
    """Rails and the broad coolant saddle share the same bed."""
    teal, steel = b.metal(DEEP_TEAL), b.metal(PEARL, 1)
    parts = [
        *rounded("Track", 0, 10, 19, 36, 10, 11, teal, (3, 2, 1)),
        Box("Rack", (0, 11.5, 10), size=(11.24, 1, 33), paint={**b.metal(FRAME), "top": b.vent_panel()}),
    ]
    for s in (-1, 1):
        parts += [
            Box("Sill", (s * 11.86, 11.5, 10.25), size=(5, 3, 38), paint=teal),
            Box("Slide", (s * 11.75, 14, 8.5), size=(3, 2, 35), paint=steel),
            Box("Stop", (s * 11.75, 14.5, 28), size=(6, 5, 5), paint=b.amber_cap()),
            Box("Fuse", (s * 13.75, 5, -1), size=(1, 4, 38), paint=indicator(live),
                shading="fullbright" if live else "standard"),
        ]
    return Node("Tracks", children=parts)


def thermal_pack(live):
    """A stepped heat sink and two transfer pipes behind the optical stage."""
    dark, teal = b.metal(FRAME), b.metal(DEEP_TEAL)
    parts = [
        *rounded("Boot", 0, -19, 28, 19, 10, 13, teal, (4, 2, 1)),
        *rounded("Cabinet", 0, -19, 26, 17, 13, 25, b.enamel(), (3, 2, 1)),
        Box("Exhaust", (0, 19, -28), size=(17, 10, 1), paint=b.vent_panel()),
        *rounded("Radiator", 0, -19, 28, 18, 25, 27, dark, (4, 2)),
        *rounded("Shoulder", 0, -19, 15, 14, 27, 29, teal, (2, 1)),
        Box("Gasket", (0, 29.5, -19), size=(12, 1, 12), paint=dark),
        Box("Cell", (0, 31, -19), size=(10, 2, 9), paint=glass(live), shading="fullbright"),
        Box("Coupler", (0, 20, -10), size=(12, 11, 3), paint=dark),
        Box("Feed", (0, 20, -4), size=(6, 6, 13), paint=machined()),
    ]
    for s in (-1, 1):
        parts += [
            Box("Manifold", (s * 13.5, 19, -19), size=(2, 10, 12), paint=teal),
            Box("Screen", (s * 14.6, 19, -19), size=(1, 6, 8), paint=b.small_screen(), shading="fullbright"),
            Box("Conduit", (s * 8.25, 19, -5), size=(3, 4, 14), paint=b.metal(AMBER, 1)),
            Box("Band", (s * 8.25, 19, -9.33), size=(5, 6, 4), paint=teal),
        ]
        for i in range(2):
            parts.append(Box("Fin", (s * (9 + 2 * i), 28.5, -19), size=(1, 3, 12), paint=dark))
    return Node("Cooler", children=parts)


def objective(live):
    """A travelling microscope stage. The focus ring turns inside the carriage."""
    dark, teal = b.metal(FRAME), b.metal(DEEP_TEAL)
    body = [
        *rounded("Saddle", 0, 0, 22, 14, 13, 17, dark, (2, 1)),
        *rounded("ShellTop", 0, 0, 21, 13, 17, 27, b.enamel(), (3, 1, 1)),
        *rounded("Bonnet", 0, 0, 17, 12, 27, 29, teal, (3, 2, 1)),
        Box("Light", (0, 29.5, 0), size=(12, 1, 6), paint=indicator(live), shading="fullbright"),
        Box("FocusRod", (0, 20, -11.75), size=(4, 4, 12), paint=b.metal(TEAL)),
        Box("Pivot", (0, 18.2, 6.15), size=(7, 11, 2), paint=dark),
    ]
    for s in (-1, 1):
        body += [
            Box("Bearing", (s * 11.8, 16.62, 0), size=(6, 4, 13), paint=teal),
            Box("Link", (s * 8.25, 19, -12), size=(2, 3, 14), paint=machined()),
            Box("Wing", (s * 11.62, 20.5, 0), size=(5, 7, 10), paint=b.metal(FRAME)),
            Box("Handle", (s * 14, 21.1, 0), size=(3, 5, 7), paint=b.amber_cap()),
        ]
    # A rotating bezel clears both slide stops by more than one unit.
    bezel = sh.slab("Outer", sh.rounded(18, 18, (5, 3, 2, 1, 1)), -2, 1, dark)
    bezel += sh.slab("Inner", sh.rounded(14, 14, (4, 2, 1, 1)), 1, 3, teal)
    for i in range(6):
        a = i * 60
        bezel.append(Box(f"Tooth{i}", sh.turned((0, 2, 8.18), a), rot=quat("y", a),
                         size=(4, 3, 2), paint=b.metal(AMBER if i % 2 else PEARL, 2)))
    bezel.append(Box("Iris", (0, 3.5, 0), size=(11, 1, 11),
                     paint=lens(live), shading="fullbright" if live else "standard"))
    rotor = Node("Rotor", (0, 9, 2), children=[Node("Axis", rot=quat("x", 90), children=bezel)])
    body.append(Node("LensHinge", (0, 13, 7.15), children=[rotor]))
    return Node("Carriage", (0, 0, 9), children=body)


def laser(live):
    parts = [laser_case(), optical_bench(live), thermal_pack(live), objective(live)]
    return identify(Model([Node("Optics", (0, 0, -16), children=parts)]))


def frame_layer(row):
    """Neighbouring frame corners dock into common uprights before the layers nest."""
    parts = []
    post = {"*": corner_bar(), "top": b.amber_cap(), "bottom": b.amber_cap()}
    seats = (-44, -16, 16, 44)
    # Narrower inner tiers slide down inside the guides of the lower deck.
    trim = row * .115
    for x in seats:
        for z in seats:
            w = (6 if abs(x) == 44 else 8) - trim
            d = (6 if abs(z) == 44 else 8) - trim
            if row == 0 and abs(x) == 16 and z == 44:
                continue
            parts.append(Box("Upright", (x, 16, z), size=(w, 31, d), paint=post))
    for i, y in enumerate((3, 29)):
        paint = b.enamel() if i else b.metal(FRAME)
        for n in seats:
            if not i and abs(n) < 44:
                continue
            parts.append(Box("Tie", (n, y, 0), size=(4 - trim, 4, 88 - trim), paint=paint))
            if row == 0 and n == 44:
                for s in (-1, 1):
                    parts.append(Box("Lintel", (30 * s, y + .19, n), size=(28, 4, 4), paint=paint))
            else:
                parts.append(Box("Rail", (0, y + .19, n), size=(88 - trim, 4, 4 - trim), paint=paint))
    return Node(f"Layer{row}", (0, row * 32, 0), children=parts)


def fit_controller(name):
    """The top and screen retract ahead of the walls."""
    parts = [
        Box("Foot", (0, 1.5, 0), size=(28, 3, 28), paint=b.metal(FRAME)),
        Box("Shell", (0, 14, 0), size=(26, 22, 26), paint=b.enamel()),
        Box("Rim", (0, 26.5, 0), size=(28, 3, 28), paint=b.metal(FRAME)),
        Box("Plate", (0, 29, 0), size=(24, 2, 24), paint=b.metal(DEEP_TEAL)),
        Box("Display", (0, 14, 13.5), size=(12, 6, 1), paint=b.small_screen(), shading="fullbright"),
        Box("Seat", (0, 30.5, 0), size=(15, 1, 15), paint=b.metal(AMBER if name == DRILL else TEAL)),
        lamp("Pilot", (0, 31.5, 0), (6, 1, 6)),
    ]
    for x, z in b.CORNERS:
        parts.append(Box("Post", (12.1 * x, 14.12, 12.1 * z), size=(4, 22, 4), paint=corner_bar()))
    if name == LASER:
        for p in list(parts):
            if p.name in ("Shell", "Post"):
                x, _, z = p.pos
                w = p.size[0]
                p.pos = x, 8, z
                p.size = w - .23, 10, w - .23
                parts.append(Box("Sleeve", (x, 19, z), size=(w, 12, w), paint=p.paint))
    return Node("Control", (0, 0, 32 if name == DRILL else 16), children=parts)


def fitting(name, assembly):
    """Draw in the controller and stack, then seat the rim on the permanent cabinet."""
    big = name == DRILL
    delay = 29 if big else 35
    control = fit_controller(name)
    if big:
        frames = [frame_layer(i) for i in range(3)]
    else:
        frames = [frame_posts(0, "N")]
        frames[0].pos = (0, 0, -16)
    # Prefix transient boxes before assigning tracks. The case names must survive the handoff.
    for part in [control, *frames]:
        for box in part.children:
            box.name = part.name + "_" + box.name
            box.hidden = box.fleeting = True
    case = copy.deepcopy(assembly.find("Case"))
    liner = Box("Liner", (0, 23.65 if big else 12.4, 0), size=(81, 8, 81) if big else (25, 10, 53),
                paint=b.metal(DEEP_TEAL), hidden=True, fleeting=True)
    model = identify(Model([Node("Bed", (0, 0, -32 if big else -16), children=[control, *frames, case, liner])]))
    shown, moves = {}, {}
    for box in control.children:
        shown[box.name] = [(0, True), (delay, False)]
        if box.name.startswith("Control_Display"):
            moves[box.name] = [(5, delay - 1, REST, (0, -4.64, -.54), "in")]
        elif box.pos[1] > 24 or "Sleeve" in box.name:
            moves[box.name] = [(3, delay - 1, REST, (0, -4.32 if big else -11.36, 0), "in")]
    for i, frame in enumerate(frames):
        end = delay + 12 * i
        if big:
            if i:
                moves[frame.name] = [(2 + i * 4, end - 1, REST, (0, -32 * i + .34, 0), "in")]
        else:
            moves[frame.name] = [(2, 23, REST, (0, 0, 1.22))]
        for box in frame.children:
            shown[box.name] = [(0, True), (end, False)]
            if not big:
                if "Sleeve" in box.name or ("Rail_" in box.name and box.name.endswith("_1")):
                    moves[box.name] = [(3, 33, REST, (0, -12.72, 0), "in")]
                elif "Plate_" in box.name:
                    moves[box.name] = [(3, 19, REST, (0, 5.24, 0))]
                    shown[box.name] = [(0, True), (19, False)]
    # The deck glides down over a short inner sleeve as the last row disappears into it.
    lift = 7.26 if big else 9.23
    for box in case.children:
        shown[box.name] = [(0, False), (delay, True)]
        if box.name.startswith("Deck_"):
            moves[box.name] = [(delay, 57, (0, lift, 0), REST, "in")]
    shown["Liner"] = [(0, False), (delay, True), (57, False)]
    moves["Liner"] = [(delay, 57, REST, (0, -6.83, 0), "in")]
    return model, anim.unfolding(moves, shown, FIT)


def drill_start(model):
    """Raise the bridge on nested sleeves. Pick up the screw in sections from the well."""
    moves, stages = {}, {}
    lift = ((3, -72), (14, -59), (28, -40), (42, -22), (57, -5), (68, 0))

    def slide(label, low, offset=0):
        keys = [(t, min(0, max(low, y + offset))) for t, y in lift]
        moves[label] = [(t, u, (0, y, 0), (0, v, 0), "line")
                        for (t, y), (u, v) in zip(keys, keys[1:])]

    stages["Trim"] = 2
    for box in model.find("Trim").children:
        x, _, z = box.pos
        retract = (-math.copysign(2.23, x), 0, 0) if abs(x) > 42 else (0, 0, -math.copysign(4.83, z))
        moves[box.name] = [(4, 21, retract, REST)]
    for box in model.find("Guides").children:
        stages[box.name] = 2
        if box.name.startswith("Column"):
            slide(box.name, -57.39, 0)
        elif box.name.startswith("Rail"):
            slide(box.name, -40, 18)
        else:
            slide(box.name, -22, 15.6)
    slide("BridgeLift", -72)
    stages["BridgeLift"] = 3
    stages["Ram"] = 16
    slide("Carriage", -72)
    stages["Carriage"] = 13
    for box in model.find("Rotor").children:
        # Reveal each rotary part once its lower edge clears the floor of the cabinet.
        y = box.pos[1] - box.size[1] / 2 - 1
        stages[box.name] = next(t for t in range(3, 69) if y + np.interp(t, *zip(*lift)) >= 0)
    # The slender lower shaft starts nested inside the upper one, keeping the flight supported.
    stages["Spine"] = 29
    moves["Spine"] = [(28, 44, (0, 18.22, 0), REST, "line")]
    moves["Carriage"] += [(71, 86, REST, (0, -9, 0), "in"), (88, 109, (0, -9, 0), REST)]
    return unfold(model, moves, stages, "y", [(0, 0), (56, 0), (65, 16), (74, 73), (83, 153),
                                               (92, 249), (101, 328), (113, 360)])


def laser_start(model):
    """Raise the rail pair first, then seat the heat sink and test the focusing travel."""
    moves, stages = {}, {}
    for p in model.find("Tracks").children:
        if p.name.startswith("Fuse"):
            side = -1 if p.pos[0] > 0 else 1
            moves[p.name] = [(3, 18, (side * 1.44, 0, 0), REST)]
        elif p.name.startswith(("Rack", "Track_")):
            moves[p.name] = [(54, 68, (0, -3.32, 0), REST)]
        else:
            moves[p.name] = [(2, 26, (0, -7.31, 0), REST)]
        stages[p.name] = 2
    # Park the head back along the rails until the glass swings up clear of the front stops.
    for name, z in (("Cooler", 0), ("Carriage", -4.65)):
        moves[name] = [(15, 38, (0, -13.51, z), (0, -8.54, z), "line"),
                       (39, 58, (0, -8.54, z), (0, 0, z))]
    stages.update(Cooler=15, Carriage=15, Pivot=21, LensHinge=42)
    for name in ("Cooler", "Carriage"):
        for part in model.find(name).children:
            if part.name.startswith(("Boot_", "Saddle_", "Bearing", "Cabinet_")):
                stages[part.name] = 36
            if part.name.startswith(("Manifold", "Screen", "Handle")):
                # Seat the side controls from the inside after their supports clear the plinth.
                stages[part.name] = 44
                inset = -math.copysign(5.68 if part.name.startswith("Handle") else 3.45, part.pos[0])
                moves[part.name] = [(44, 59, (inset, 0, 0), REST)]
            if part.name.startswith(("Fin", "Shoulder", "Gasket", "Cell", "Radiator")):
                moves[part.name] = [(15, 53, (0, -6.32, 0), REST)]
    moves["Carriage"] += [(58, 68, (0, 0, -4.65), REST, "in"), (68, 86, REST, (0, 0, 8.85)),
                          (89, 112, (0, 0, 8.85), REST, "in")]
    up, down = unfold(model, moves, stages, "z", [(0, 0), (65, 0), (71, 25), (80, 119),
                                                  (89, 227), (99, 322), (110, 360)])
    angles = [(0, 90), (43, 90), (48, 78), (54, 44), (60, 8), (65, 0), (RISE - 1, 0)]
    b.turn_joint(up, "LensHinge", [(t, quat("x", angle)) for t, angle in angles])
    b.turn_joint(down, "LensHinge", [(RISE - 1 - t, quat("x", angle)) for t, angle in reversed(angles)])
    return up, down


def operating(name):
    if name == DRILL:
        # A cutting stroke, a short chip-clearing lift, then a brisk return to the stop.
        heights = ((0, 0), (10, -1), (28, -5), (44, -9), (50, -7), (77, -12),
                   (84, -12), (92, -10), (106, -2), (114, 0))
        return anim.machine({}, {"Rotor": ("y", 2)}, frames=CYCLE,
                            moves={"Carriage": [(t, (0, y, 0)) for t, y in heights]})
    travel = ((0, 0), (8, 1), (21, 7.7), (28, 8.85), (48, 8.85), (62, 5.5),
              (73, 8.85), (93, 8.85), (108, 1.8), (116, 0))
    pulse = [(0, False), (20, True), (25, False), (29, True), (48, False),
             (69, True), (74, False), (78, True), (93, False)]
    return anim.machine({"Light": pulse}, {"Rotor": ("z", -1)}, frames=CYCLE,
                        moves={"Carriage": [(t, (0, 0, v)) for t, v in travel]})


@b.painter
def seam(face, w, h, seed, metal):
    """Coarse, broken ore in a basalt pocket. Each metal has its own fracture pattern."""
    u, v = px.grid(w, h)
    dx, dy = np.minimum(u, w - 1 - u), np.minimum(v, h - 1 - v)
    edge = np.minimum(dx, dy)
    image = px.image(FRAME, 1 + px.tiles(u, v, seed, tw=4, th=3, p=.66))
    # Ochre, blue and iron facets each have a dark lower edge and an individual glint.
    ramp = ORE_COLORS[metal]
    shift = (*METALS, *MINERALS).index(metal)
    chips = ((8, 7, 4), (17, 5, 2), (21, 10, 4), (13, 13, 3), (7, 18, 3),
             (17, 20, 5), (23, 23, 2), (6, 24, 2), (11, 24, 2), (24, 16, 2))
    for i, (cx, cy, r) in enumerate(chips):
        x = u - cx - ((i * shift + 1) % 3 - 1)
        y = v - cy - ((i + shift) % 3 - 1)
        # Break round inclusions across an angled cleavage line.
        a = np.maximum(abs(x), abs(y))
        cut = np.maximum(a, (abs(x) + abs(y) + 1) * 2 // 3)
        ore = cut <= r
        tone = np.where(y < 0, 3, 2) + (x < -1) - ((x - y) % 5 == 0)
        tone = np.where(cut == r, np.where(y < 0, 4, 0), tone)
        image[cut == r + 1, :3] = FRAME(0)
        image[ore] = px.image(ramp, tone)[ore]
        image[(x == -1) & (y == 1 - r), :3] = PEARL(4)
    image[edge == 0, :3] = FRAME(1)
    image[(edge == 1) & (dx + dy >= 7), :3] = DEEP_TEAL(3)
    image[dx + dy < 7, :3] = FRAME(3)
    image[dx + dy == 7, :3] = FRAME(0)
    return image


def deposit(metal):
    """One movable ore matrix, strapped on all twelve edges, clamped at the corners."""
    sides = {f: seam(metal) for f in ("top", "bottom", "left", "right", "front", "back")}
    parts = [Box("Matrix", size=(30, 30, 30), paint=sides)]
    for x, z in b.CORNERS:
        for s in (-1, 1):
            parts.append(Box("Lock", (x * 13.5, s * 13.5, z * 13.5), size=(5, 5, 5), paint=b.amber_cap()))
        for axis in range(3):
            at = [14.5 * x, 14.5 * z]
            at.insert(axis, 0)
            size = [3, 3]
            size.insert(axis, 22)
            parts.append(Box("Edge", tuple(at), size=tuple(size), paint=b.metal(DEEP_TEAL, 1)))
    return identify(Model([Node("Node", (0, 16, 0), children=parts)]))


@b.painter
def sonar(face, w, h, seed):
    """A bright sweep with two returns, no lettering on the handheld display."""
    x, y = px.grid(w, h)
    u, v = x - w // 2, y - h // 2
    r = np.sqrt(u ** 2 + v ** 2)
    img = px.image(DEEP_TEAL, ((r.astype(int) % 3 == 0) | (u == 0) | (v == 0)).astype(int))
    img[(u >= 0) & (v <= 0) & (u + v <= 0), :3] = DEEP_TEAL(3)
    img[(u >= 0) & (v + u == 0), :3] = EMERALD(3)
    img[(r < 1) | ((u == 2) & (v == -3)), :3] = EMERALD(4)
    img[(u == -3) & (v == 1), :3] = AMBER(3)
    return px.border(img, FRAME, 0, 0, w - 1, h - 1, 0, 1, 3, 2)


def prospector():
    """An open pickup loop and a two-sided display on a ribbed grip."""
    dark, teal, pearl = b.metal(FRAME), b.metal(DEEP_TEAL), b.metal(PEARL)
    parts = [
        Box("Grip", (-5, 0, 0), size=(14, 5, 5), paint=dark),
        Box("Heel", (-13, 0, 0), size=(2, 6, 6), paint=teal),
        Box("Ferrule", (3, 0, 0), size=(2, 7, 7), paint=b.metal(AMBER)),
        Box("Shell", (10, 0, 0), size=(12, 13, 6), paint=pearl),
        Box("Controls", (10.85, 0, 0), size=(10, 10, 7), paint=teal),
        Box("Face", (11, 0, 0), size=(9, 9, 8), paint=sonar(), shading="fullbright"),
        Box("Switch", (4.81, 0, 0), size=(2, 4, 7.2), paint=b.metal(AMBER)),
        Box("Collar", (17.08, 0, 0), size=(2.24, 8, 5), paint=teal),
    ]
    for i in range(4):
        parts.append(Box("Rib", (-9.5 + i * 3, 0, 0), size=(1, 6, 6), paint=b.metal(FRAME, 3)))
    for s in (-1, 1):
        parts += [
            Box("Trim", (10, s * 6.6, 0), size=(8, 1, 4), paint=dark),
            Box("Catch", (16, s * 5, 0), size=(4, 4, 4), paint=b.amber_cap()),
        ]
    loop = sh.slab("Loop", sh.ring(15, 9), -1.5, 1.5, teal)
    loop += sh.slab("Winding", sh.ring(13, 9), 1.5, 2.5, b.metal(AMBER))
    loop += sh.slab("Return", sh.ring(13, 9), -2.5, -1.5, b.metal(AMBER))
    parts.append(Node("Pickup", (25, 0, 0), rot=quat("x", 90), children=loop))
    parts.append(lamp("Tip", (32, 0, 0), (2, 4, 4)))
    instrument = Node("Prospector", (0, -22, 0), (-.5, -.5, .5, .5), children=parts)
    origin = Node("Origin_Item", (0, -30.41, 7.78), (-.383, 0, 0, .924), children=[instrument])
    mount = Node("Origin_Projectile", (0, 49, 16), (.383, 0, 0, .924), children=[origin])
    return identify(Model([Node("R-Attachment", (0, 13, 0), children=[mount])], fmt="character"))


def effects():
    """One cold glint at the exposed rock and warm, short-lived chips in the drill well."""
    for glint in (False, True):
        name = "Circuitry_Mining_Glint" if glint else "Circuitry_Drill_Embers"
        texture = f"Particles/Textures/Infinite/{name}.png"
        sprite = np.zeros((32, 32, 4))
        x, y = px.grid(32, 32)
        u, v = np.abs(x - 15.5), np.abs(y - 15.5)
        if glint:
            mask = (u + v < 7) | ((u < 1) & (v < 14)) | ((v < 1) & (u < 11))
            sprite[mask, :3] = TEAL(2)
            sprite[mask & (u + v <= 5), :3] = TEAL(3)
            sprite[mask & (u + v <= 3), :3] = PEARL(4)
        else:
            mask = (u + v < 10) & (u < 6)
            sprite[mask, :3] = AMBER(1)
            sprite[mask & (u + v < 7), :3] = AMBER(3)
            sprite[mask & (u + v < 4), :3] = PEARL(4)
        sprite[mask, 3] = 1
        save_png(sprite, COMMON / texture)

        def span(a, c):
            return {"Min": a, "Max": c}

        spawner = {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LinearFiltering": False,
            "ParticleRotateWithSpawner": False, "LightInfluence": 0,
            "MaxConcurrentParticles": 1 if glint else 13,
            "ParticleLifeSpan": span(.13, .2) if glint else span(.36, .58),
            "SpawnRate": span(1, 1) if glint else span(18, 22),
            "TotalParticles": span(1, 1) if glint else span(-1, -1),
            "Particle": {
                "Texture": texture, "FrameSize": {"Width": 32, "Height": 32},
                "ScaleRatioConstraint": "OneToOne", "UVOption": "RandomFlipUV",
                "Animation": {"0": {"Opacity": 1}, "60": {"Opacity": .94}, "100": {"Opacity": 0}},
                "InitialAnimationFrame": {
                    "Scale": {"X": span(.18, .27) if glint else span(.1, .2)}, "Opacity": 1,
                },
            },
        }
        system = {"Spawners": [{"SpawnerId": name, "FixedRotation": True}], "CullDistance": 130 if glint else 60}
        if glint:
            spawner["SpawnBurst"] = True
            system.update(LifeSpan=.35, BoundingRadius=1)
        else:
            spawner["EmitOffset"] = {"X": span(-.56, .56), "Y": span(-.1, .33), "Z": span(-.56, .56)}
            spawner["InitialVelocity"] = {"Speed": span(1.45, 2.7), "Yaw": span(-180, 180), "Pitch": span(45, 86)}
            spawner["Attractors"] = [{"LinearAcceleration": {"X": 0, "Y": -8, "Z": 0}}]
        write_json(PARTICLES / "Spawners" / f"{name}.particlespawner", spawner)
        write_json(PARTICLES / f"{name}.particlesystem", system)


def look(label, animation=None):
    data = {
        "CustomModel": BLOCKS + label + ".blockymodel",
        "CustomModelTexture": [{"Texture": BLOCKS + label + ".png", "Weight": 1}],
    }
    if animation:
        data["CustomModelAnimation"] = BLOCKS + animation + ".blockyanim"
    return data


def save(label, model):
    model.pack()
    assert len(list(model._walk())) <= 143
    b.write_report(label, model, RAMPS)
    b.write_small_json(COMMON / BLOCKS / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / BLOCKS / f"{label}.png")


def miniature(name, key, full):
    if name == DRILL:
        return b.held_item(ROOT, key, full, miniature=True)
    # Tip the low bench up over the hand as a unit. Keep the original box UVs.
    turn = quat("x", -36)
    held = copy.copy(full)
    held.nodes = [Node("Carry", rot=turn, children=full.nodes)]
    held.placed = [copy.copy(face) for face in full.placed]
    for face in held.placed:
        face.corners = face.corners @ qmatrix(turn).T
    return b.held_item(ROOT, key, held, miniature=True, center_height=True)


RECIPES = {
    DRILL: [("Circuitry_Machine_Frame", 3), ("Circuitry_Ingot_Carbide", 2),
            ("Circuitry_Servo_Motor", 2), ("Circuitry_Logic_Array", 1)],
    LASER: [("Circuitry_Machine_Frame", 3), ("Circuitry_Servo_Motor", 2),
            ("Circuitry_Ingot_Electrum", 1), ("Circuitry_Optic_Lens", 1)],
}


def install_machine(name, full):
    key = "Circuitry_" + name
    data = storage.template("Machine_Frame", name, 1, RECIPES[name])
    data.update(miniature(name, key, full))
    data["Tags"] = {"Infinite": ["Energy", "ItemPort"]}
    block = data["BlockType"]
    block.update(look(name + "_Base"), VariantRotation="NESW", InteractionHint="circuitry.interactionHints.unbuilt")
    block["BlockEntity"] = {"Components": {
        "CircuitryMiningMachine": {"Kind": "DRILL" if name == DRILL else "LASER"},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": PLANS[name], "FitTime": FIT / 60,
            "UnfoldTime": (FIT + RISE) / 60, "Sound": "SFX_Circuitry_Unfold_Large",
            "Particles": "Circuitry_Unfold_Steam", "Screen": key,
        },
        "InfiniteSides": {"Energy": dict.fromkeys(("Down", "Up", "North", "South", "West", "East"), "Import")},
    }}
    block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Infinite_Assembly"}]}}
    active = name + "_On"
    states = {
        "Fit": look(name + "_Fit", name + "_Fit"),
        "Unfold": look(active, name + "_Unfold"),
        "Fold": look(active, name + "_Fold"),
        "Built": look(name),
        "Working": {**look(active, active), "Looping": True, "Light": {"Color": "#841" if name == DRILL else "#168"},
                    "AmbientSoundEventId": "SFX_" + key},
    }
    if name == DRILL:
        hitbox = key + "_Deck"
        write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{hitbox}.json", b.hitbox_json(drill_controller_boxes(full)))
        for state in ("Built", "Working"):
            states[state].update(HitboxType=hitbox, InteractionHitboxType=hitbox)
        states["Working"]["Particles"] = [{"SystemId": "Circuitry_Drill_Embers", "TargetNodeName": "Well"}]
    for state, props in states.items():
        props["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if state == "Fold" else "machine")
    block["State"] = {"Definitions": states}
    save_png(b.render_icon(full, yaw=-30 if name == DRILL else -38, pitch=21, margin=.04), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def install_deposit(metal):
    name = "Resource_Node_" + metal
    key = "Circuitry_" + name
    model = deposit(metal)
    save(name, model)
    ore = "Circuitry_Raw_Uranium" if metal == "Uranium" else "Ore_" + metal
    bar = "Circuitry_Uranium_Pellet" if metal == "Uranium" else "Ingredient_Bar_" + metal
    if metal in MINERALS:
        ore, binding, _ = MINERALS[metal]
        bar = "Ingredient_Bar_" + binding
    recipe = [(ore, 8), (bar, 4),
              ("Circuitry_Machine_Frame", 1), ("Circuitry_Carbon_Sheet", 1)]
    data = storage.template("Machine_Frame", name, 1, recipe)
    data.update(b.held_item(ROOT, key, model))
    block = data["BlockType"]
    block.pop("BlockEntity")
    block.pop("State")
    block.update(look(name), ParticleColor=ORE_COLORS[metal].hex[2])
    save_png(b.render_icon(model, yaw=-34, pitch=26, margin=.05), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def install_prospector():
    model = prospector()
    model.pack()
    key = "Circuitry_Prospector"
    b.write_report(key, model, RAMPS)
    data = json.loads((b.API / "Server/Item/Items/Infinite/Infinite_Probe.json").read_text(encoding="utf-8"))
    data.update(b.held_item(ROOT, key, model))
    data["TranslationProperties"] = {field: f"circuitry.items.{key}.{field.lower()}" for field in ("Name", "Description")}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    data["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "Circuitry_Prospect"}]}}
    data["Recipe"]["Input"] = [{"ItemId": part, "Quantity": n} for part, n in (
        ("Ingredient_Bar_Copper", 3), ("Ingredient_Bar_Iron", 2), ("Ingredient_Crystal_Cyan", 1), ("Circuitry_Cable", 2))]
    save_png(b.render_icon(model, yaw=-76, pitch=4, margin=.04, model_rotation=b.tilt("x", -40)), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def build_machine(name, factory, start):
    def layout(model):
        return {p.name: (p.extent, tuple(np.round(at, 5)), tuple(np.round(rot.ravel(), 5)))
                for p, rot, at in model._boxes()}

    b._made[0] = 50600
    idle = factory(False)
    b._made[0] = 50600
    active = factory(True)
    fit, close = fitting(name, active)
    up, down = start(active)
    cycle = operating(name)

    # Keep the seated base across the state change and end both directions at an exact pose.
    assert layout(snapshot(fit, close, FIT - 1)) == layout(snapshot(active, up, 0))
    assert layout(snapshot(active, down, RISE - 1)) == layout(snapshot(active, up, 0))
    assert layout(snapshot(active, up, RISE - 1)) == layout(idle) == layout(active)
    assert layout(snapshot(active, down, 0)) == layout(active)
    assert layout(snapshot(active, cycle, CYCLE)) == layout(snapshot(active, cycle, 0))
    for label, model in ((name + "_Base", controller(name)), (name + "_Fit", fit),
                         (name, idle), (name + "_On", active)):
        save(label, model)
    check_motion(name, fit, close, (0, 19, 33, 44, 56, 59))
    check_motion(name, active, up, (3, 14, 27, 38, 55, 71, 89, 119))
    check_motion(name, active, cycle, (0, 19, 41, 66, 83, 106))
    for suffix, model, motion in (("_Fit", fit, close), ("_Unfold", active, up),
                                  ("_Fold", active, down), ("_On", active, cycle)):
        b.save_animation("Mining/" + name + suffix, model, motion)
    install_machine(name, idle)


def mineral_nodes():
    """Separate paint seeds keep the metal machines and the five mineral cases reproducible."""
    seed = b._made[0]
    try:
        b._made[0] = 54740
        for mineral in MINERALS:
            install_deposit(mineral)
    finally:
        b._made[0] = seed


def build_mining():
    seed = b._made[0]
    try:
        b._made[0] = 51600
        effects()
        install_prospector()
        for metal in METALS:
            install_deposit(metal)
        build_machine(DRILL, drill, drill_start)
        build_machine(LASER, laser, laser_start)
        mineral_nodes()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_mining()
