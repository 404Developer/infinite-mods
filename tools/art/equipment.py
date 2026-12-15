"""Induction charger, portable cells and powered workshop tools."""

import math

import numpy as np

import build as b
import steam_devices as devices
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, qmatrix, qmul, quat, save_png, write_json
from infinite_art.particles import span, spawner
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from oil_processing import check_motion, lamp, rounded


STATION = "Charge_Station"
MOTOR, CELL = "Induction_Motor", "Cell_Cartridge"
DRILL, FORESTRY, BANK, PACK = "Electric_Drill", "Forestry_Tool", "Power_Bank", "Utility_Pack"
LEVELS = ("", "_Low", "_Half", "_Full")
ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
RAMPS = px.CIRCUITRY + (COPPER, TEAL)

# All of the powered equipment leaves the bench empty. No charged item is an ingredient.
RECIPES = {
    STATION: [("Machine_Frame", 1), ("Cable", 2), ("Fluid_Pipe", 1), ("Processor", 1)],
    MOTOR: [("Ingot_Steel", 1), ("Field_Winding", 2), ("Ingot_Electrum", 1)],
    CELL: [("Battery_Cell", 1), ("Carbon_Fibre", 2), ("Cable", 1)],
    DRILL: [(MOTOR, 1), (CELL, 1), ("Ingot_Steel", 2), ("Ingot_Carbide", 1)],
    FORESTRY: [(MOTOR, 1), (CELL, 1), ("Ingot_Steel", 2), ("Ingot_Spring_Steel", 2)],
    BANK: [(CELL, 2), ("Field_Winding", 1), ("Silicon", 1), ("Ingot_Steel", 2)],
    PACK: [(CELL, 2), ("Power_Pack", 2), ("Carbon_Sheet", 1), ("Superconductor", 2)],
}


def ingredients(name):
    return [("Circuitry_" + material, n) for material, n in RECIPES[name]]


@b.painter
def fins(face, w, h, seed):
    """Small louvers with a rolled rim and highlights down the left edge."""
    x, y = px.grid(w, h)
    img = px.image(FRAME, np.where(y % 2 == 0, 0, 2 + (x + seed) % 3))
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 3, 2, 0, 1)
    return img


@b.spatial
def windings(face, w, h, where, seed, on):
    """Concentric copper turns cut by four bent leads and a second set of shorter taps."""
    r, a = sh.polar(where, (0, 0, 0))
    lane = (a + 7 * r + 12) % 90
    img = px.image(COPPER, np.where((r % 2) < 1, 3, 1))
    img[(r <= 5) | (r >= 10), :3] = FRAME(1)
    img[(lane < 34) | ((lane >= 52) & (lane < 78) & (r > 7)), :3] = DEEP_TEAL(0)
    glass = EMERALD if on else DEEP_TEAL
    img[(lane > 6) & (lane < 25) & (r < 10), :3] = glass(2)
    img[(lane > 59) & (lane < 71) & (r > 7), :3] = glass(4 if on else 3)
    return img


def induction_pad(on):
    """The two standing rails and four bumpers sit above a recessed induction rotor."""
    graphite, teal, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.enamel()
    deck = sh.rounded(32, 32, (5, 3, 2, 1, 1))
    parts = [
        *sh.slab("Foot", deck, 0, 2, graphite),
        *rounded("Seal", 0, 0, 30, 30, 2, 3, teal, (4, 2, 1, 1)),
        *rounded("Case", 0, 0, 28, 28, 3, 11, white, (4, 2, 1, 1)),
        *sh.slab("Deck", deck, 11, 13, {**graphite, "top": b.frame_top(b.Outline(deck))}),
        Box("Bus", (0, 7, -14.5), size=(14, 6, 1), paint=fins()),
        Box("Socket", (0, 7, -15.5), size=(6, 5, 1), paint=b.metal(COPPER)),
        Box("Console", (0, 7, 14.5), size=(16, 6, 1), paint=teal),
        Box("Monitor", (-4, 7, 15.5), size=(6, 4, 1), paint=b.small_screen(), shading="fullbright"),
        Box("Track", (3.75, 7, 15.25), size=(8, 4, 1), paint=graphite),
        lamp("Slider", (1.5, 7, 15.5), (2, 2, 1), on),
    ]
    for sx, sz in b.CORNERS:
        parts += [
            Box("Post", (sx * 12.35, 7, sz * 12.35), size=(5, 8, 5), paint=white),
            Box("Guard", (sx * 12.63, 13, sz * 12.63), size=(5, 6, 5), paint=b.amber_cap()),
        ]
    for sign in (-1, 1):
        parts += [
            Box("Inlet", (sign * 14.5, 7, 0), size=(1, 5, 14), paint=fins()),
            Box("Rail", (sign * 13.5, 14, 0), size=(3, 2, 20), paint=teal),
            Box("Tread", (sign * 13.5, 15.5, 0), size=(3, 1, 18), paint=white),
            Box("Bridge", (0, 14, sign * 13.5), size=(20, 2, 3), paint=teal),
            lamp("Cell", (0, 15.5, sign * 13.5), (14, 1, 2), on),
        ]
    rotor = sh.slab("Coil", sh.disc(22), 13, 14, {**graphite, "top": windings(on)},
                    shading="fullbright" if on else "standard")
    for i in range(4):
        rotor.append(Node("Pickup", rot=quat("y", i * 90), children=[
            Box("Contact", (0, 14.5, 8), size=(5, 1, 4), paint=b.metal(COPPER)),
            lamp("Brush", (0, 15.5, 8), (3, 1, 2), on),
        ]))
    parts += [
        Node("Inductor", children=rotor),
        *sh.slab("Hub", sh.disc(10), 14, 15, white),
        lamp("Core", (0, 15, 0), (6, 2, 6), on),
    ]
    return devices.identify(Model(parts))


def induction_cycle(model):
    return anim.machine({}, {"Inductor": ("y", 1)}, frames=120, strokes={
        "Core": ((0, .35, 0), 4, .25),
        "Slider": ((2.5, 0, 0), 2, -.25),
    })


def build_pad():
    pad = devices.device(STATION, induction_pad, induction_cycle)
    lo, hi = (-16, 0, -16), (16, 16, 16)
    assert np.allclose(pad.bounds(), (lo, hi))
    # Raise the half-height item into view and show the induction plate in the hand.
    turn = quat("x", 22)
    basis = qmatrix(turn)
    offset = np.array([0, 16, 0]) - basis @ [0, 8, 0]
    pad.nodes = [Node("Carry", tuple(offset), rot=turn, children=pad.nodes)]
    for p in pad.placed:
        p.corners = p.corners @ basis.T + offset
    devices.item(STATION, pad, {"CircuitryChargeStation": {}}, ingredients(STATION),
                 ["Energy", "ItemPort", "FluidPort"], [(lo, hi)], yaw=-32)


def charge_particles():
    """Single glint at the item socket, burst of four sparks around a pair of boots."""
    folder = ROOT / "Server/Particles/Infinite/Circuitry"
    for spark in (True, False):
        key = "Circuitry_Charge_" + ("Spark" if spark else "Fleck")
        art = np.zeros((32, 96, 4))
        x, y = px.grid(32, 32)
        for index, length in enumerate((12, 9, 6)):
            tile = art[:, index * 32:(index + 1) * 32]
            if spark:
                # A stepped fork thins to a small glint over its lifetime.
                dx = x - (17 - (y - 4) // 4 + 4 * (y > 15))
                line = (abs(dx) <= 2) & (abs(y - 16) < length)
                line |= (abs(y - 16) <= 1) & (abs(x - 16) < 5)
            else:
                u, v = abs(x - 16), abs(y - 16)
                line = (u + v < length // 2 + 2) | ((np.minimum(u, v) < 2) & (np.maximum(u, v) < length))
            tile[line, :3] = TEAL(2) if spark else EMERALD(2)
            tile[line, 3] = 1
            tile[line & (abs(x - 16) <= 2) & (abs(y - 16) <= 4), :3] = EMERALD(4)
        save_png(art, COMMON / "Particles/Textures/Infinite" / f"{key}.png")
        count = 4 if spark else 1
        data = spawner(
            key + ".png", 0, (.18, .31), (count, count), (0, 0),
            start={"Scale": {"X": span(.08, .14)}, "Opacity": 1},
            animation={
                "0": {"FrameIndex": span(0, 0), "Opacity": 1},
                "36": {"FrameIndex": span(1, 1)},
                "66": {"FrameIndex": span(2, 2), "Opacity": 1},
                "100": {"Opacity": 0, "Scale": {"X": span(.45, .45)}},
            },
            attractor={"LinearAcceleration": {"X": 0, "Y": -.8 if spark else 0, "Z": 0}},
            speed=(.32, .48) if spark else (0, 0), pitch=(-90, 90),
        )
        dx, dy = (.35, .2) if spark else (.6, .6)
        data["EmitOffset"] = {"X": span(-dx, dx), "Y": span(-dy, dy), "Z": span(-dx, dx)}
        data["SpawnRate"] = span(120, 120)
        write_json(folder / "Spawners" / f"{key}.particlespawner", data)
        write_json(folder / f"{key}.particlesystem",
                   {"Spawners": [{"SpawnerId": key, "FixedRotation": True}], "CullDistance": 50})


@b.painter
def knurl(face, w, h, seed):
    """Ridged rubber grip, with a shallow diagonal across the knurling."""
    x, y = px.grid(w, h)
    t = 1 + ((x + y // 2) % 3 == 0) - (y % 3 == 0)
    return px.border(px.image(FRAME, t), FRAME, 0, 0, w - 1, h - 1, 3, 2, 0, 0)


@b.painter
def cell_glass(face, w, h, seed, charge, index):
    """A lit bar, a polished lower seal and a broken reflection on the glass."""
    on = charge > index
    ramp = DEEP_TEAL if not on else AMBER if charge == 1 else EMERALD
    x, y = px.grid(w, h)
    t = np.full((h, w), 2 if on else 1)
    t[(y + x // 2) % 8 == 2] += 1
    t[:, 0] += 1
    t[-1, :] -= 1
    if w > 2:
        t[:, -1] -= 1
    t[0, 0] = 4 if on else 3
    return px.image(ramp, t)


def cell(name, pos, size, charge, index):
    return Box(name, pos, size=size, paint=cell_glass(charge, index), shading="fullbright")


def meter(pos, angle, charge):
    """Three glass bars in a graphite recess. A gauge can face the wearer or a bystander."""
    return Node("Gauge", pos, rot=quat("y", angle), children=[
        Box("Bezel", size=(10, 6, 1), paint=b.metal(FRAME, 1)),
        *[cell("Level", (3 * (i - 1), 0, .75), (2, 4, 1), charge, i) for i in range(3)],
    ])


def induction_motor():
    """An open four-pole motor with copper windings between stepped end bells."""
    dark, metal, teal = b.metal(FRAME), b.metal(PEARL, 2), b.metal(DEEP_TEAL)
    body = [
        *sh.slab("Core", sh.disc(10), -6, 6, dark),
        *sh.slab("Front", sh.disc(20), 6, 9, metal),
        *sh.slab("Rear", sh.disc(20), -9, -6, metal),
        *sh.slab("Rim", sh.disc(16), 9, 10, teal),
        *sh.slab("Bearing", sh.disc(10), 10, 12, dark),
        *sh.slab("Cap", sh.disc(14), -11, -9, teal),
        Box("Drive", (0, 14.5, 0), size=(5, 5, 5), paint=metal),
        Box("Key", (0, 14, 3), size=(2, 4, 1), paint=b.metal(COPPER)),
    ]
    for turn in range(4):
        parts = [Box("Pole", (0, 0, 6), size=(6, 12, 4), paint=teal)]
        for i in range(4):
            parts.append(Box("Winding", (0, 3 * i - 4.5, 6.5), size=(7, 3, 5), paint=b.metal(COPPER)))
        parts.append(Box("Pin", (0, 10.5, 7), size=(2, 1, 2), paint=b.amber_cap()))
        body.append(Node("Stator", rot=quat("y", turn * 90), children=parts))
    return Model([sh.standing("Motor", (0, 10, 0), "+Z", body)])


def cartridge():
    """Short plug-in cell with a pair of copper tabs and a recessed release clip."""
    dark, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    parts = [
        *rounded("Boot", 0, 0, 16, 12, 0, 3, dark),
        *rounded("Jacket", 0, 0, 14, 10, 3, 14, b.enamel()),
        *rounded("Rim", 0, 0, 16, 12, 14, 16, teal),
        *rounded("Neck", 0, 0, 12, 8, 16, 18, dark),
    ]
    for s in (-1, 1):
        parts += [
            Box("Terminal", (s * 3, 19.5, 0), size=(3, 3, 5), paint=b.metal(COPPER, 3)),
            Box("Bus", (0, 8.5, 5.5 * s), size=(8, 11, 1), paint=teal),
            Box("Latch", (0, 12, s * 6.5), size=(6, 4, 1), paint=b.amber_cap()),
            Box("Baffle", (s * 7.5, 8.5, 0), size=(1, 7, 6), paint=fins()),
        ]
        for x in (-2, 2):
            parts.append(Box("Contact", (x, 6.5, s * 6.5), size=(2, 5, 1), paint=b.metal(COPPER)))
    return Model(parts)


def bank(charge):
    """Two-sided field bank. The three cells are visible whichever way it is held."""
    dark, teal, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.enamel()
    parts = [
        *rounded("Heel", 0, 0, 20, 10, -8, -5, dark),
        *rounded("Lower", 0, 0, 20, 10, -5, -3, teal),
        *rounded("Case", 0, 0, 18, 8, -3, 13, dark),
        *rounded("Shoulder", 0, 0, 20, 10, 13, 17, white),
        *rounded("Lid", 0, 0, 18, 8, 17, 19, teal),
        Box("Switch", (0, 20, 0), size=(6, 2, 5), paint=b.amber_cap()),
    ]
    for s in (-1, 1):
        parts += [
            Box("Flank", (9 * s, 5, 0), size=(3, 16, 8), paint=white),
            Box("Grip", (11 * s, 5, 0), size=(1, 12, 6), paint=knurl()),
            Box("Stud", (6 * s, 19.5, 0), size=(3, 1, 4), paint=b.metal(COPPER, 3)),
            Box("Slot", (0, 15, 5.5 * s), size=(9, 2, 1), paint=dark),
            Box("Contact", (0, 15, 6 * s), size=(5, 1, 1), paint=b.plain(COPPER, 3)),
            Box("Latch", (0, -5.5, 5.5 * s), size=(7, 3, 1), paint=b.amber_cap()),
        ]
        for i in range(3):
            x = (i - 1) * 5
            parts += [
                cell("Reservoir", (x, 5, 5 * s), (4, 12, 2), charge, i),
                Box("Cap", (x, 11.5, 5 * s), size=(4, 1, 2), paint=teal),
                Box("Base", (x, -1.5, 5 * s), size=(4, 1, 2), paint=teal),
            ]
    # Hold the bank by its lower rim so the palm leaves all three columns in view.
    return handheld(parts, (0, 5, 1), quat("y", -18))


def utility_pack(charge):
    """Two tall cell stacks on a backplate. The suspenders wrap the torso and meet at a buckle."""
    dark, teal, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.enamel()
    body = [
        Box("Plate", (0, 0, -5), size=(20, 20, 3), paint=dark),
        *rounded("Case", 0, 0, 28, 12, -11, 11, teal, (3, 2, 1)),
        *rounded("Heel", 0, 0, 28, 14, -14, -11, dark, (3, 2, 1)),
        *rounded("Top", 0, 0, 28, 14, 11, 14, white, (3, 2, 1)),
        *rounded("Cap", 0, 0, 14, 10, 14, 16, teal),
        cell("Core", (0, 16.5, 0), (8, 1, 6), charge, 0),
        Box("Spine", (0, 0, 7), size=(6, 22, 2), paint=white),
        Box("Regulator", (0, 2, 8.5), size=(5, 14, 1), paint=fins()),
        Box("Clasp", (0, -8, 9), size=(6, 4, 2), paint=b.amber_cap()),
    ]
    harness = [
        Box("Strap", (0, -4, 11.5), size=(16, 4, 2), paint=knurl()),
        Box("Buckle", (0, -4, 13), size=(7, 5, 2), paint=b.amber_cap()),
    ]
    for s in (-1, 1):
        body += [
            Box("Bumper", (s * 12.75, 0, 4.3), size=(3, 22, 6), paint=white),
            Box("End", (s * 9, 11.75, 6.2), size=(5, 5, 4), paint=b.amber_cap()),
            Box("Vent", (s * 14.5, 0, -1), size=(1, 12, 6), paint=fins()),
            Box("Well", (s * 7, -1, 6.5), size=(8, 20, 1), paint=dark),
        ]
        for i in range(3):
            body.append(cell("Stack", (s * 7, -7 + 6 * i, 8), (6, 5, 2), charge, i))
        harness += [
            Box("Yoke", (s * 10, 12, -1), size=(4, 2, 26), paint=knurl()),
            Box("ChestStrap", (s * 10, 4.5, 11.5), size=(4, 13, 2), paint=knurl()),
            Box("Clip", (s * 10, 3, 13), size=(4, 4, 1), paint=teal),
            Box("Cinch", (s * 10, -4, 11.65), size=(4, 4, 2), paint=dark),
        ]
    # The chest socket replaces the root when equipped. Center the complete rig in the block grip.
    harness.append(Node("Racks", (0, -3, -16), rot=quat("y", 180), children=body))
    return Model([Node("Chest", (0, 18, 6), children=harness)], fmt="character")


def handheld(parts, offset=(0, -3, 0), rot=quat("y", 0)):
    pivot = Node("Origin_Item", offset, rot=rot, children=parts)
    return Model([Node("R-Attachment", children=[pivot])], fmt="character")


def handle(charge):
    """A clear palm grip above a replaceable cell with a gauge on each flank."""
    dark, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    parts = [
        *rounded("Grip", 0, 0, 6, 7, -6, 6, knurl(), (1,)),
        *rounded("Socket", 0, 0, 9, 10, -8, -6, teal),
        *rounded("Battery", 0, 0, 12, 14, -14, -8, b.enamel()),
        *rounded("Bumper", 0, 0, 12, 14, -16, -14, dark),
        Box("Eject", (0, -11, -7.5), size=(6, 4, 1), paint=b.amber_cap()),
        Box("Saddle", (0, 6, 0), size=(7, 2, 9), paint=teal),
    ]
    for sign in (-1, 1):
        parts.append(meter((6.5 * sign, -11, 0), 90 * sign, charge))
    return parts


def drill(charge):
    """A stepped tapered auger. Opposite ends of each flight trace two helices."""
    metal, teal, dark = b.metal(PEARL, 2), b.metal(DEEP_TEAL), b.metal(FRAME, 1)
    parts = handle(charge)
    motor = [
        *sh.slab("Heel", sh.disc(14), -7, -5, dark),
        *sh.slab("Motor", sh.rounded(16, 16, (4, 2, 1, 1)), -5, 10, b.enamel()),
        *sh.slab("Band", sh.disc(16), 10, 13, teal),
        *sh.slab("Stator", sh.disc(14), 13, 15, dark),
    ]
    parts += [
        sh.standing("Head", (0, 14, 0), "+Z", motor),
        meter((0, 14, -7.5), 180, charge),
        Box("Cradle", (0, 22.5, 1), size=(7, 1, 10), paint=dark),
        Box("Switch", (0, 24, 0), size=(5, 2, 6), paint=b.amber_cap()),
        Box("Light", (0, 21.5, 8), size=(6, 3, 4), paint=teal),
        cell("Pilot", (0, 23.5, 8), (4, 1, 3), charge, 0),
    ]
    for s in (-1, 1):
        parts += [
            Box("Grille", (8.5 * s, 14, 0), size=(1, 7, 9), paint=fins()),
            *[cell("StatorCell", (9 * s, 14, 3 * (i - 1)), (1, 4, 2), charge, i) for i in range(3)],
            Box("Catch", (8.5 * s, 14, 7), size=(1, 6, 4), paint=b.amber_cap()),
        ]
    spindle = [
        *sh.slab("Chuck", sh.disc(14), 15, 18, b.metal(AMBER)),
        *sh.slab("Bearing", sh.disc(10), 18, 20, dark),
        *sh.slab("Drum", sh.disc(8), 20, 27, dark),
        *sh.slab("Cone", sh.disc(6), 27, 31.8, dark),
        Box("PilotBit", (0, 33.5, 0), size=(3, 5, 3), paint=metal),
    ]
    for i in range(4):
        spindle.append(Box("Jaw", sh.turned((0, 16.5, 7.5), i * 90), rot=quat("y", i * 90),
                           size=(4, 3, 1), paint=dark))
    for i, reach in enumerate((7, 7, 6, 6, 5, 4, 3)):
        angle = 12 + i * 36
        width = min(reach - 1, 4)
        for s in (-1, 1):
            spindle.append(Box("Flight", sh.turned((s * (reach - width / 2), 21 + i * 2, 0), angle),
                               rot=quat("y", angle), size=(width, 2, 5), paint=metal))
    parts.append(sh.standing("Tip", (0, 14, 0), "+Z", spindle, spin="Spindle"))
    return handheld(parts)


def forestry(charge):
    """Opposed reciprocating tooth racks guided by a deep sill under a wraparound front grip."""
    dark, teal, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.enamel()
    parts = handle(charge)
    parts += [
        *rounded("Bed", 0, 4, 16, 22, 6, 9, dark, (3, 2, 1)),
        *rounded("Case", 0, 4, 18, 22, 9, 17, white, (3, 2, 1)),
        *rounded("Hood", 0, 3, 16, 20, 17, 19, b.metal(AMBER), (3, 2, 1)),
        Box("Panel", (0, 19.5, 0), size=(10, 1, 10), paint=dark),
        Box("Switch", (0, 21, -1), size=(6, 2, 5), paint=teal),
        meter((0, 13, -7.5), 180, charge),
        Box("Gearbox", (0, 12, 16.5), size=(10, 10, 3), paint=teal),
        Box("GripBar", (0, 24.5, 10), size=(19, 3, 4), paint=knurl()),
        Box("Guide", (0, 14.5, 30), size=(5, 5, 24), paint=dark),
        Box("Crown", (0, 17.5, 29), size=(5, 1, 22), paint=b.metal(AMBER)),
        Box("Stop", (0, 13.5, 42.5), size=(5, 7, 1), paint=b.metal(COPPER)),
    ]
    for s in (-1, 1):
        end = "Left" if s < 0 else "Right"
        parts += [
            Box("Grille", (9.5 * s, 13, 0), size=(1, 6, 7), paint=fins()),
            Box("Brace", (11 * s, 19, 10), size=(3, 14, 4), paint=teal),
            Box("Mount", (10 * s, 13, 10), size=(2, 4, 6), paint=dark),
            Box("Pin", (13 * s, 13, 10), size=(1, 4, 4), paint=b.amber_cap()),
            Box("Rail", (3 * s, 14.5, 30), size=(1, 5, 22), paint=b.metal(PEARL, 2)),
            Box("Groove", (3.5 * s, 14.5, 28), size=(1, 3, 12), paint=dark),
            *[cell("GuideCell", (4 * s, 14.5, 24 + i * 4), (1, 2, 3), charge, i) for i in range(3)],
        ]
        crank = [
            *sh.slab("Rotor", sh.disc(6), 0, 1, dark),
            Box("Axle", (0, 1.5, 0), size=(2, 1, 2), paint=b.metal(COPPER)),
            Box("Index", (-2 * s, 1.5, 0), size=(2, 1, 2), paint=b.metal(AMBER)),
        ]
        parts.append(sh.standing("Bearing", (3.5 * s, 14, 38), "-X" if s < 0 else "+X",
                                 crank, spin="Cam" + end))
        rack = [Box("Spine", (0, 10.5, 30), size=(2, 3, 20), paint=teal)]
        for n in range(5):
            rack.append(Box("Tooth", (0, 7.5, 22 + 4 * n), size=(2, 3, 3), paint=b.metal(PEARL, 2)))
            rack.append(Box("Point", (0, 5.5, 21.5 + 4 * n), size=(2, 1, 2), paint=dark))
        parts.append(Node("Rack" + end, (s, 0, 0), children=rack))
    return handheld(parts)


# Frames at 60 Hz. A single held interaction owns both the motor and the animation.
DURATION = {"Bore": 15, "Cut": 36, "Toggle": 12}
MOTOR_SOUNDS = {"Bore": "SFX_Circuitry_Drill", "Cut": "SFX_Circuitry_Forestry"}
# Frame, shoulder angles, elbow angle, wrist angles and, for the player's view, shoulder position.
GESTURES = {
    "Bore": (
        # Brace against torque, feeding the bit without dropping the arm between strokes.
        [(0, (-55, 13, -27), -41, (-9, -5, -3), (-36, -30, 66)),
         (4, (-57, 14, -25), -40, (-9, -5, -6), (-35, -29, 68)),
         (8, (-58, 14, -25), -39, (-10, -5, -3), (-34, -29, 70)),
         (11, (-56, 13, -26), -40, (-10, -5, -1), (-35, -30, 68))],
        [(0, (-46, 8, -6), -41, (-5, 1, 6)),
         (4, (-49, 8, -6), -39, (-4, 1, 4)),
         (8, (-51, 8, -6), -38, (-4, 1, 7)),
         (11, (-48, 8, -6), -40, (-5, 1, 8))],
    ),
    "Cut": (
        # Roll the guide into the cut, follow it down, then ease pressure on the return.
        [(0, (-52, 16, -29), -42, (-8, -7, 16), (-36, -30, 67)),
         (6, (-54, 17, -29), -42, (-10, -7, 17), (-35, -28, 69)),
         (12, (-55, 17, -27), -41, (-10, -7, 21), (-34, -28, 70)),
         (18, (-53, 18, -27), -41, (-9, -6, 22), (-33, -30, 71)),
         (24, (-51, 17, -28), -41, (-9, -6, 20), (-34, -32, 70)),
         (30, (-50, 16, -30), -42, (-8, -7, 17), (-35, -32, 68))],
        [(0, (-49, 9, -7), -41, (-5, 2, 19)),
         (6, (-52, 10, -8), -42, (-5, 2, 22)),
         (12, (-54, 10, -7), -40, (-6, 3, 25)),
         (18, (-52, 11, -6), -38, (-6, 4, 23)),
         (24, (-48, 10, -5), -38, (-5, 5, 20)),
         (30, (-47, 9, -6), -40, (-5, 3, 18))],
    ),
    "Toggle": (
        # Tilt the meter toward the wearer before pressing the spring-loaded selector.
        [(0, (-51, 12, -32), -41, (-10, -9, -6), (-41, -32, 61)),
         (3, (-53, 10, -28), -44, (-3, -7, 7), (-37, -29, 60)),
         (5, (-52, 9, -26), -42, (5, -6, 11), (-35, -30, 61)),
         (8, (-54, 10, -28), -44, (-5, -7, 6), (-37, -29, 60))],
        [(0, (-16, 2, -3), -30, (0, 0, 5)),
         (3, (-19, 4, -7), -53, (-7, -5, 15)),
         (5, (-25, 6, -9), -48, (5, -4, 20)),
         (8, (-22, 4, -8), -49, (-8, -6, 12))],
    ),
}


def turn_key(t, q, how="smooth"):
    return {"time": t, "delta": dict(zip("xyzw", q)), "interpolationType": how}


def angles(pitch, yaw, roll):
    return qmul(quat("z", roll), qmul(quat("y", yaw), quat("x", pitch)))


def mechanism(action):
    """One continuous spindle rotation or two crank pins driving opposite rack strokes."""
    end = DURATION[action]
    if action == "Toggle":
        return {"Switch": anim._track(position=[
            anim._offset(t, (0, y, 0)) for t, y in ((0, 0), (2, 0), (5, -1.2), (6, -1.2), (9, 0), (end, 0))
        ])}

    def spin(axis, sign):
        return anim._track(orientation=[turn_key(t, quat(axis, sign * a), "linear") for t, a in enumerate(degrees)])

    # Frame zero follows the final sample directly, one angular step apart.
    turns = 2 if action == "Bore" else 4
    degrees = [360 * turns * t / end for t in range(end)]
    if action == "Bore":
        return {"Spindle": spin("z", -1)}
    tracks = {}
    for side, sign in (("Left", -1), ("Right", 1)):
        tracks["Cam" + side] = spin("x", sign)
        tracks["Rack" + side] = anim._track(position=[
            anim._offset(t, (0, 0, sign * 1.5 * math.sin(math.radians(a)))) for t, a in enumerate(degrees)
        ])
    return tracks


def gesture(action, fps):
    duration = DURATION[action]
    poses = GESTURES[action][0 if fps else 1]
    looping = action in MOTOR_SOUNDS
    if not looping:
        poses = [*poses, (duration, *poses[0][1:])]
    reach = [dict(anim._offset(t, offset), interpolationType="smooth" if looping else "linear")
             for t, _, _, _, offset in poses] if fps else []
    tracks = {
        "R-Arm": anim._track(position=reach, orientation=[turn_key(p[0], angles(*p[1])) for p in poses]),
        "R-Forearm": anim._track(orientation=[turn_key(p[0], quat("x", p[2])) for p in poses]),
        "R-Hand": anim._track(orientation=[turn_key(p[0], angles(*p[3])) for p in poses]),
        "R-Attachment": anim._track(position=[anim._offset(0, (0, 0, 5) if fps else (2, -2, 2))]),
    }
    tracks.update(mechanism(action))
    return {"formatVersion": 1, "duration": duration, "holdLastKeyframe": False, "nodeAnimations": tracks}


def write_gestures():
    paths = {}
    for action in DURATION:
        base = f"Characters/Animations/Infinite/Circuitry/Equipment_{action}"
        paths[action] = {
            "FirstPerson": base + "_FPS.blockyanim", "ThirdPerson": base + ".blockyanim",
            "ThirdPersonMoving": base + ".blockyanim", "BlendingDuration": .03, "Looping": action in MOTOR_SOUNDS,
        }
        for view in ("FirstPerson", "ThirdPerson"):
            write_json(COMMON / paths[action][view], gesture(action, view == "FirstPerson"))
    for name, actions in ACTIONS.items():
        animations = {action: paths[action] for action in actions.values()}
        write_json(ROOT / f"Server/Item/Animations/Circuitry_{name}.json",
                   {"Parent": "Item", "Animations": animations})


ACTIONS = {
    DRILL: {"Primary": "Bore", "Secondary": "Toggle"},
    FORESTRY: {"Primary": "Cut", "Secondary": "Toggle"},
    BANK: {"Secondary": "Toggle"},
}


def interaction(action):
    seconds = DURATION[action] / 60
    effects = {"ItemAnimationId": action, "ClearAnimationOnFinish": True}
    if action == "Toggle":
        controls = {"RequireNewClick": True, "ClickQueuingTimeout": seconds}
        motion = {"Type": "Simple", "RunTime": seconds, "Effects": effects}
    else:
        # The server approves the press once and meters work during the hold. Releasing
        # exits directly, without paying again or waiting for a motor cycle to finish.
        controls = {"RequireNewClick": True, "ClickQueuingTimeout": 0, "Cooldown": {"Cooldown": seconds}}
        motion = {
            "Type": "CircuitryToolHold", "AllowIndefiniteHold": True, "DisplayProgress": False,
            # Charge bands can change item ID mid-loop. The server checks the actual hand every tick.
            "CancelOnOtherClick": True, "OnItemChangeBehavior": "Ignore",
            "Effects": {**effects, "WorldSoundEventId": MOTOR_SOUNDS[action], "ClearSoundEventOnFinish": True},
            "Next": {"0": {"Type": "Simple"}},
        }
    return {**controls, "Interactions": [{"Type": "CircuitryEquipment", "Next": motion}]}


def item(name, level):
    """The alternate lamps are neither separately craftable nor additional creative items."""
    key = "Circuitry_" + name
    material = name in (MOTOR, CELL)
    data = {
        "TranslationProperties": {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": f"Icons/ItemsGenerated/{key}{LEVELS[level]}.png",
        "IconProperties": {"Scale": .8 if material or name == BANK else .5,
                           "Rotation": [22.5, 45, 22.5], "Translation": [0, -4]},
        "Model": f"Items/Infinite/Circuitry/{name}_Held.blockymodel",
        "Texture": f"Items/Infinite/Circuitry/{name}{LEVELS[level]}_Held.png",
        "MaxStack": 100 if material else 1,
    }
    if level:
        data["Variant"] = True
    else:
        data["Categories"] = ["Infinite.Materials" if material else "Infinite.Tools"]
        data["Recipe"] = {
            "Input": [{"ItemId": k, "Quantity": n} for k, n in ingredients(name)],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    if material:
        data.update(PlayerAnimationsId="Item", Tags={"Type": ["Ingredient"]}, ItemSoundSetId="ISS_Items_Ingots",
                    DropOnDeath=True, ItemEntity={"ParticleSystemId": None})
    elif name == PACK:
        data.update(PlayerAnimationsId="Block", Tags={"Type": ["Armor"]},
                    Armor={"ArmorSlot": "Chest", "BaseDamageResistance": 0, "CosmeticsToHide": ["Overtop", "Cape"]},
                    Interactions={k: {"Interactions": [{"Type": "EquipItem"}]} for k in ("Primary", "Secondary")})
    else:
        data.update(PlayerAnimationsId=key,
                    Interactions={k: interaction(action) for k, action in ACTIONS[name].items()})
    return data


def item_mesh(model, data):
    """Worn armor binds its named roots to player bones. Their positions arrange the item in hand."""
    mesh = model.to_json()
    if "Armor" in data:
        assert mesh["format"] == "character"
        for socket in mesh["nodes"]:
            shape = socket["shape"]
            assert shape["type"] == "none" and socket["children"], socket["name"]
            shape["settings"]["isPiece"] = True
            shape["stretch"] = {"x": 1, "y": 1, "z": 1}
    return mesh


def build_gear(name, factory, yaw, pitch, tilt=0):
    component = name in (MOTOR, CELL)
    mesh = None
    for level, suffix in enumerate(LEVELS[:1] if component else LEVELS):
        # Preserve the same screw heads, highlights and UVs across every change of charge.
        b._made[0] = 63920
        model = devices.identify(factory() if component else factory(level))
        model.pack()
        key = "Circuitry_" + name + suffix
        data = item(name, level)
        b.write_report(key, model, RAMPS)
        encoded = item_mesh(model, data)
        if mesh is None:
            names = [node.name for node, _, _ in model._walk()]
            assert len(names) <= 143
            for action in ACTIONS.get(name, {}).values():
                assert all(names.count(node) == 1 for node in mechanism(action))
                check_motion(name, model, gesture(action, True), (2, 5, DURATION[action] // 2, DURATION[action] - 2))
            mesh = encoded
            b.write_small_json(COMMON / data["Model"], mesh)
        else:
            assert encoded == mesh, key
        icon = b.render_icon(model, yaw=yaw, pitch=pitch, margin=.04, model_rotation=b.tilt("x", tilt))
        save_png(icon, COMMON / data["Icon"])
        save_png(model.texture, COMMON / data["Texture"])
        write_json(ITEMS / f"{key}.json", data)


def build_equipment():
    seed = b._made[0]
    try:
        build_pad()
        charge_particles()
        write_gestures()
        build_gear(MOTOR, induction_motor, -46, 25)
        build_gear(CELL, cartridge, -36, 26)
        build_gear(DRILL, drill, -62, 16, -12)
        build_gear(FORESTRY, forestry, -63, 18, -12)
        build_gear(BANK, bank, -10, 18)
        build_gear(PACK, utility_pack, 158, 15)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_equipment()
