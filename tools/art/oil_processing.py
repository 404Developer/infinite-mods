"""Oil processing towers and cold stage. Run python tools/art/oil_processing.py."""

import copy
import json
import math

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, FACES, Model, Node, qmatrix, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from oil_products import build_oil_products

BASE = "Blocks/Infinite/Circuitry/Processing/"
COMMON = b.CIRCUITRY / "Common"
ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite"
RAMPS = px.CIRCUITRY + (TEAL,)
TOWER, CHAMBER, COLD = "Refinery", "Refinery_Chamber", "Industrial_Chiller"
PLANS = {
    TOWER: [[" F", "FF", "*F"], [" F", "FF", "FF"]],
    CHAMBER: [["FF", "FF", "*F"]],
    COLD: [["*F"]],
}
FIT, RISE, CYCLE = 60, 120, 120
REST = (0, 0, 0)


def positions(name):
    """The non-controller cells of the plan in controller space, a block apart."""
    plan = PLANS[name]
    for y, layer in enumerate(plan):
        for j, row in enumerate(layer):
            for x, cell in enumerate(row):
                if cell != " " and cell != "*":
                    yield x, y, j - len(layer) + 1


@b.painter
def inspection_glass(face, w, h, seed, ramp, live):
    """The fluid travels behind the two stationary highlights of a narrow tube."""
    x, y = px.grid(w, h)
    y %= 16
    specks = px.tiles(x, y, seed, tw=3, th=2, p=.36)
    image = px.image(ramp if live else DEEP_TEAL, np.clip((2 if live else 1) + specks, 0, 3))
    image[(x == 0) | (x == w - 1), :3] = FRAME(0)
    image[(x == 1) | (x == w - 2), :3] = ramp(1) if live else DEEP_TEAL(2)
    image[(x == 2) & (y < 10), :3] = ramp(3) if live else DEEP_TEAL(3)
    image[(x == 2) & (y < 4), :3] = PEARL(4) if live else FRAME(4)
    for bx, by in ((4, 10), (7, 3), (5, 6), (12, 11)):
        if live:
            image[(x == bx) & (y == by), :3] = ramp(4)
    return image


@b.painter
def sockets(face, w, h, seed):
    """Receiver for a module on the outboard end of the refrigeration motor."""
    x, y = px.grid(w, h)
    d = np.maximum(abs(x - (w - 1) / 2), abs(y - (h - 1) / 2))
    img = px.image(FRAME, np.where(d <= 5, 0, 3))
    img[(d <= 4) & (d >= 3), :3] = DEEP_TEAL(3)
    img[d <= 1, :3] = AMBER(3)
    return img


def cabinet(name):
    """Use the workshop controller with a different connection on top for each head."""
    parts = [n for n in b.workshop_base(False).nodes if not n.name.startswith(("Rail_", "Cell"))]
    if name == COLD:
        for x in (-6, 0, 6):
            parts.append(Box(f"Fin{x}", (x, 31, 0), size=(3, 2, 16), paint=b.metal(PEARL, 2)))
    else:
        count = 1 if name == TOWER else 2
        for i in range(count):
            x = 6 * (2 * i + 1 - count)
            parts += [
                Box(f"Seat{i}", (x, 30.5, 0), size=(10, 1, 12), paint=b.metal(FRAME)),
                Box(f"Pin{i}", (x, 31.5, 0), size=(6, 1, 8),
                    paint=b.lamp(True) if count == 1 else b.metal(AMBER), shading="fullbright"),
            ]
    return parts


def lamp(tag, pos, size, live=True):
    return Box(tag, pos, size=size, paint=b.lamp(live), shading="fullbright" if live else "standard")


def rounded(tag, x, z, w, d, y0, y1, paint, steps=(2, 1)):
    return sh.slab(tag, sh.rounded(w, d, steps), y0, y1, paint, centre=(x, z))


def bench(live):
    """The full-width workshop pedestal, with the rear inlet carried on the same deck."""
    white, metal, teal = b.enamel(), b.metal(FRAME), b.metal(DEEP_TEAL)
    body = []
    for piece in b.workbench(56):
        if piece.name.startswith(("Vent_", "Console_Lit", "Lights_Lit")):
            continue
        if piece.name.startswith(("Lights_", "Console_")):
            piece.paint = b.lamp(live)
            piece.shading = "fullbright" if live else "standard"
        if piece.name.startswith("Guard_") and not piece.name.endswith("_Bolt"):
            piece.paint = b.amber_cap()
        elif piece.name.endswith("_Bolt"):
            continue
        if piece.name.startswith("Post_"):
            x, y, z = piece.pos
            piece.pos = (x, y + .12, z)
        body.append(piece)
    for i, sign in enumerate((-1, 1)):
        body += [
            Box(f"Grille{i}", (28.5 * sign, 14, 8), size=(1, 15, 22), paint=b.vent_panel()),
            Box(f"Recess{i}", (28.5 * sign, 14, -14), size=(1, 15, 14), paint=teal),
        ]
        for k in range(3):
            body.append(lamp(f"Bank{i}_{k}", (29.25 * sign, 14, -18 + 4 * k), (1, 11, 2), live))
    body += [
        *rounded("Heel", 16, -46, 28, 34, 0, 3, metal, (3, 3, 3)),
        Box("Feed", (16, 14, -44), size=(26, 22, 34), paint=white),
        Box("Intake", (16, 14, -61.5), size=(19, 15, 1), paint=b.vent_panel()),
        *rounded("RearDeck", 16, -46, 28, 34, 25, 28, metal, (3, 3, 3)),
    ]
    return Node("Cabinet", (16, 0, -16), children=body)


def drum(live):
    """One horizontal evaporator. Six insulated flutes turn under the scraper."""
    cold, steel, dark = b.metal(TEAL, 2), b.metal(PEARL, 2), b.metal(FRAME)
    spine = [
        Box("Spindle", REST, size=(32, 5, 5), paint=dark),
        Box("Barrel", REST, size=(30, 10, 10), paint=b.metal(DEEP_TEAL)),
    ]
    for i in range(6):
        arm = [
            Box(f"Rib{i}", (0, 6, 0), size=(29 - .15 * (i % 2), 3, 6), paint=b.metal(DEEP_TEAL, 2)),
            Box(f"Frost{i}", (0, 7.75, 0), size=(25, 1, 3),
                paint=b.lamp_glass(TEAL) if live else cold, shading="fullbright" if live else "standard"),
        ]
        for j, x in enumerate((-13.87, 13.87)):
            arm.append(Box(f"Ring{i}_{j}", (x, 6.6, 0), size=(2, 2, 5), paint=steel))
        spine.append(Node(f"Flute{i}", rot=quat("x", 60 * i), children=arm))
    return Node("Roll", (16, 22, -1), children=spine)


def cold_bed(live):
    """A low casting allows room for the moving head under a one-block ceiling."""
    steel, white, rail, dark = b.metal(FRAME), b.enamel(), b.metal(DEEP_TEAL), b.metal(FRAME, 1)
    parts = [
        *rounded("Skid", 16, 0, 60, 30, 0, 2, steel),
        Box("Body", (16, 6.5, 0), size=(55, 9, 26), paint=white),
        *rounded("Deck", 16, 0, 60, 30, 11, 13, steel),
        Box("Back", (16, 6.5, -13.5), size=(34, 9, 1), paint=b.vent_panel()),
        Box("Panel", (16, 6.5, 13.5), size=(33, 9, 1), paint=dark),
        Box("Bay", (13, 6.5, 14), size=(18, 7, 1), paint=rail),
        Box("Tray", (13, 6.5, 14.75), size=(14, 4, 1), paint=b.dark_back()),
        Box("Lip", (13, 4.5, 15.25), size=(13, 1, 1), paint=b.metal(PEARL)),
        Box("Screen", (27, 7, 14.5), size=(6, 6, 1), paint=b.small_screen(), shading="fullbright"),
        lamp("Status", (13, 9, 15), (11, 1, 1), live),
    ]
    for i, (sx, sz) in enumerate(b.CORNERS):
        x, z = 16 + sx * 26, sz * 11
        parts += [
            Box(f"Post{i}", (x, 6.5, z), size=(5, 8.85, 6), paint=steel),
            Box(f"Stud{i}", (x, 8.26, z), size=(6.18, 5, 7), paint=b.amber_cap()),
        ]
    return Node("ColdBed", children=parts)


def cooler(live):
    dark, steel, pearl = b.metal(FRAME, 1), b.metal(FRAME), b.enamel()
    teal, amber = b.metal(DEEP_TEAL), b.amber_cap()
    parts = [cold_bed(live), drum(live)]
    for i, sign in enumerate((-1, 1)):
        tall = sign > 0
        x = 16 + sign * 22
        pedestal = [
            *rounded(f"Shoe{i}", 0, 0, 14, 22, 13, 15, teal),
            Box(f"Stem{i}", (0, 20, 0), size=(10, 10, 17), paint=pearl),
            Box(f"Bearing{i}", (0, 22, -1), size=(12, 10, 12), paint=steel),
            *rounded(f"Cuff{i}", 0, 0, 13, 20, 24, 27, teal, (2, 2)),
            *rounded(f"Bonnet{i}", 0, 0, 12, 18, 27, 30 if tall else 28, pearl, (3, 1)),
            Box(f"Latch{i}", (0, 22, 8.5), size=(6, 6, 4), paint=amber),
        ]
        if tall:
            pedestal += [
                Box("Crown", (0, 30.5, 0), size=(10, 1, 13), paint=dark),
                lamp("Cell", (0, 31.5, 0), (7, 1, 9)),
            ]
        else:
            for j in range(3):
                pedestal.append(Box(f"Blade{j}", (0, 29, -5 + 5 * j), size=(9, 2, 3), paint=steel))
        parts.append(Node(f"Mount{i}", (x, 0, -1), children=pedestal))
    parts += [
        Box("Socket", (45, 16, 0), size=(6, 13, 13), paint={**steel, "right": sockets()}),
        Box("EndVent", (-12.5, 20, -1), size=(2, 10, 13), paint=b.vent_panel()),
        Box("Coolant", (16, 15, -11), size=(39, 4, 4), paint=teal),
        Node("Knife", (16, 14.39, 10.5), children=[
            Box("BedPlate", REST, size=(30, 2, 6), paint=teal),
            Box("Edge", (0, 1.75, 0), size=(33, 2, 4), paint=b.metal(PEARL, 2)),
            Box("Runoff", (0, 1.5, 2.12), size=(29, 1, 1), paint=b.metal(TEAL, 2)),
        ]),
        Node("Collector", (16, 18.1, 10.1), children=[
            Box("Sled", REST, size=(8, 2, 5), paint=dark),
            Box("Gripper", (0, 2, 0), size=(6, 2, 4), paint=pearl),
            lamp("Lens", (0, 1, 2.5), (4, 2, 1), live),
        ]),
    ]
    return Model(parts)


def still(y, h, live, stacked):
    """The sight glass, twin guides and column run through adjoining separator stages."""
    white, rail, frame = b.enamel(), b.metal(DEEP_TEAL), b.metal(FRAME)
    top = h if stacked else h - 10
    centre = (top + y) / 2
    parts = [
        *rounded("Foot", 1, -14, 27, 29, y, y + 3, rail, (5, 2)),
        *rounded("Reactor", 1, -14, 23, 23, y + 3, top, white, (6, 3, 2)),
        Box("Sight", (1, centre + 1, -2.17), size=(15, top - y - 4, 4), paint=frame),
        Box("Liquid", (1, centre + 1, .32), size=(11, top - y - 6, 1),
            paint=inspection_glass(AMBER, live), slides=16, shading="fullbright" if live else "standard"),
        Box("Ruler", (-4, centre + 1, .86), size=(2, top - y - 7, 1), paint=b.metal(PEARL, 2)),
        Box("Duct", (1, centre, -27), size=(10, top - y - 2, 8), paint=frame),
    ]
    for i, x in enumerate((-10, 12)):
        parts += [
            Box(f"Guide{i}", (x, centre, -6), size=(3.23, top - y - 2, 4), paint=rail),
            Box(f"Clasp{i}", (x, y + 5, -6), size=(4.8, 5, 5), paint=b.amber_cap()),
        ]
    parts += [
        Node("Float", (1, centre + 1, 1.2), children=[
            Box("Reader", REST, size=(17, 4, 3), paint=rail),
            lamp("Tick", (0, 0, 1.75), (10, 2, 1), live),
        ]),
    ]
    if not stacked:
        parts += [Node("Crown", children=[
            *rounded("Seal", 1, -14, 27, 28, h - 10, h - 8, frame, (5, 2)),
            *rounded("Cover", 1, -14, 25, 26, h - 8, h - 4, white, (5, 2)),
            *rounded("Cuff", 1, -14, 18, 18, h - 4, h - 2, rail, (4, 4, 4, 4)),
            lamp("Cell", (1, h - 1, -14), (12, 2, 12)),
        ])]
    return Node("Still", children=parts)


def delivery(y, h, live, stacked):
    """The raised hot line turns twice, avoiding the notch behind the machine."""
    steel, rail, pearl = b.metal(FRAME), b.metal(DEEP_TEAL), b.enamel()
    top = h - (0 if stacked else 9)
    bank = [
        *rounded("Pad", 32, -62, 25, 26, y, y + 3, rail, (3, 3, 3)),
        Box("Cooler", (32, (top + y) / 2 + 1, -62), size=(20, top - y - 2, 21),
            paint={**pearl, "back": b.vent_panel(), "left": b.vent_panel()}),
        Box("Baffle", (42.5, (top + y) / 2 + 1, -62), size=(2, top - y - 6, 16), paint=steel),
        Box("Loop", (32, (top + y) / 2, -49), size=(6, top - y - 2, 6), paint=rail),
    ]
    for i, z in enumerate((-67, -62, -57)):
        bank.append(lamp(f"Strip{i}", (43.75, (top + y) / 2 + 1, z), (1, top - y - 9, 3), live))
    if not stacked:
        bank += [
            Box("Exhaust", (32, h - 8, -62), size=(24, 4, 24), paint=steel),
            Box("Shoulder", (32, h - 5, -62), size=(19, 3, 20), paint=pearl),
        ]
        for i, x in enumerate((26, 32, 38)):
            bank.append(Box(f"Fin{i}", (x, h - 3, -62), size=(3, 3, 17), paint=steel))
    return Node("Return", children=bank)


def crossover(h):
    """Two hollow elbows, an insulated bridge and its inspection slot."""
    rail, amber, white = b.metal(DEEP_TEAL), b.metal(AMBER), b.metal(PEARL, 2)
    return Node("Bridge", (0, h - 8, 0), children=[
        Box("Hot", (1, 0, -32), size=(7, 7, 15), paint=rail),
        Box("Spool", (16, 0, -39), size=(33, 6, 7), paint=white),
        Box("Stripe", (16, 3, -39), size=(23, 2, 3), paint=amber),
        Box("Cold", (32, 0, -46), size=(7, 7, 15), paint=rail),
        *[Box(f"Elbow{i}", (x, 0, -39), size=(10, 10, 10), paint=b.metal(FRAME))
          for i, x in enumerate((1, 32))],
        *[Box(f"Screw{i}", (x, 5, -39), size=(6, 2, 6), paint=b.amber_cap())
          for i, x in enumerate((1, 32))],
    ])


def rocker(live):
    """Paired lift pumps with a central trunnion and a rocking equalizer."""
    dark, teal, white, steel = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.enamel(), b.metal(PEARL, 2)
    parts = [
        Box("Floor", (31, 29.5, -14), size=(23, 3, 49), paint=teal),
        Box("PivotFoot", (31, 33, -14), size=(21, 4, 13), paint=white),
        Box("Pivot", (31, 50, -14), size=(24, 5, 5), paint=dark),
    ]
    for i, sign in enumerate((-1, 1)):
        x, z = 31 + 9 * sign, -14 + 16 * sign
        parts += [
            Box(f"Yoke{i}", (x, 43, -14), size=(5, 20, 9), paint=white),
            Box(f"Pin{i}", (x, 50, -14), size=(7, 10, 11), paint=teal),
            Box(f"Bolt{i}", (x + sign * 4, 50, -14), size=(3, 6, 6), paint=b.amber_cap()),
            Box(f"Ram{i}", (31, 36, z), size=(14, 10, 12), paint=white),
            Box(f"Gland{i}", (31, 40, z), size=(16, 4, 14), paint=dark),
            Box(f"Rod{i}", (31, 44, z), size=(6, 14, 6), paint=steel),
            lamp(f"Readout{i}", (31, 36, z + 6), (9, 3, 1), live),
        ]
    beam = [
        Box("Lever", REST, size=(9, 6, 38), paint=dark),
        Box("Cap", (0, 3, 0), size=(10, 3, 28), paint=white),
        Box("Runner", (0, 5, 0), size=(5, 1, 22), paint=teal),
        *[Box(f"Head{i}", (0, 0, z), size=(11, 8, 8), paint=b.metal(AMBER))
          for i, z in enumerate((-16, 16))],
    ]
    parts.append(Node("Beam", (31, 50, -14), children=beam))
    return Node("Pump", children=parts)


def tray(live):
    """Three suspended sample tubes draw successive cuts into the cooled rail."""
    white, teal, dark, steel = b.enamel(), b.metal(DEEP_TEAL), b.metal(FRAME, 1), b.metal(FRAME)
    parts = [
        *rounded("Tray", 30.5, -14, 31, 26, 0, 3, steel, (4, 2)),
        Box("Support", (14, 2.75, -15.25), size=(19, 3, 13), paint=steel),
        *rounded("Dish", 30, -14, 30, 22, 3, 5, teal, (3, 3, 3)),
        *rounded("Rack", 30, -14, 33, 24, 23, 27, white, (4, 2)),
        *rounded("Clamp", 30, -14, 29, 21, 27, 29, teal, (4, 4, 4, 4)),
        Box("Valve", (30, 30, -14), size=(20, 2, 9), paint=steel),
        lamp("State", (30, 31.5, -14), (14, 1, 5), live),
        Node("Hinge", (30, 4, -25), children=[
            Box("Rail", (0, 9, 0), size=(23, 20, 4), paint=dark),
            Box("RailWindow", (0, 9, -2.5), size=(18, 14, 1), paint=b.vent_panel()),
        ]),
        Box("FloorLine", (32, 3.55, -38), size=(9, 6, 28), paint=teal),
        Box("FeedLine", (32, 17, -37), size=(5, 6, 24), paint=steel),
        Box("Tube", (32, 20, -28), size=(9, 10, 9), paint=teal),
    ]
    for i, x in enumerate((20, 30, 40)):
        parts += [
            Box(f"Puck{i}", (x, 5.5, -11), size=(9, 2, 9), paint=white),
            Box(f"Stem{i}", (x, 21, -11), size=(5, 8, 5), paint=dark),
            Node(f"Sample{i}", (x, 14, -11), children=[
                Box(f"Jar{i}", REST, size=(7, 10, 7), paint=teal),
                Box(f"Lip{i}", (0, 5, 0), size=(8, 3, 8), paint=white),
                Box(f"Base{i}", (0, -4.25, 0), size=(8, 2, 8), paint=steel),
                Box(f"SampleOil{i}", (0, 0, 3.5), size=(5, 6, 1),
                    paint=b.lamp_glass((AMBER, EMERALD, TEAL)[i]) if live else b.lamp(False),
                    shading="fullbright" if live else "standard"),
            ]),
        ]
    for i, x in enumerate((17, 43)):
        parts += [
            Box(f"Rod{i}", (x, 13, -21), size=(3, 20, 4), paint=steel),
            Box(f"Stud{i}", (x, 24, -4), size=(6, 5, 5), paint=b.amber_cap()),
        ]
    return Node("Collector", children=parts)


def outlet(live):
    """A cantilever across the rear brings the separated liquid to the external tap."""
    steel, teal, white = b.metal(FRAME), b.metal(DEEP_TEAL), b.enamel()
    return Node("Tap", children=[
        Box("RailBack", (6, 3.5, -62), size=(35, 6, 10), paint=steel),
        *rounded("Saddle", 0, -62, 24, 25, 4, 7, teal, (4, 2)),
        *rounded("Separator", 0, -62, 21, 21, 7, 20, white, (5, 2)),
        Box("Port", (0, 13, -72), size=(15, 13, 6), paint=steel),
        Box("Flange", (0, 13, -75), size=(11, 11, 3), paint=b.metal(AMBER)),
        Box("Hole", (0, 13, -77), size=(7, 7, 2), paint=b.dark_back()),
        Box("Dome", (0, 21, -62), size=(17, 3, 17), paint=steel),
        Box("LineBack", (12, 15, -62), size=(26, 6, 7), paint=teal),
        Box("Drop", (0, 24, -62), size=(9, 4, 9), paint=teal),
        lamp("Signal", (0, 26, -62), (5, 2, 5), live),
    ])


def machine(name, live=False, stacked=False):
    if name == COLD:
        return cooler(live)
    tower = name == TOWER
    y, h = (28, 64) if tower else (0, 32)
    parts = [bench(live), rocker(live)] if tower else [tray(live), outlet(live)]
    parts.extend((still(y, h, live, stacked), delivery(y, h, live, stacked)))
    if not stacked:
        parts.append(crossover(h))
    else:
        # The covered stage carries the next tray on a fork tied into the cold return.
        parts += [
            Box("Tie", (32, h - 6, -43), size=(8, 8, 14), paint=b.metal(FRAME)),
            Box("BeamSeat", (32, h - 2, -40), size=(12, 4, 15), paint=b.metal(DEEP_TEAL)),
        ]
        if tower:
            for i, x in enumerate((21, 42)):
                parts += [
                    Box(f"Hanger{i}", (x, 44, -24), size=(4, 32, 4), paint=b.metal(FRAME)),
                    Box(f"Sleeve{i}", (x, 59, -24), size=(6, 10, 6), paint=b.enamel()),
                ]
    return Model(parts)


@b.painter
def corner_bar(face, w, h, seed, upper=None):
    """Expose one amber end on a telescoping sleeve or both ends on a fixed post."""
    x, y = px.grid(w, h)
    edge = np.minimum(y, h - y - 1) if upper is None else (y if upper else h - y - 1)
    img = px.image(FRAME, np.where(x == 1, 3, 1))
    img[edge < 6, :3] = AMBER(2)
    img[((edge == 0) | (edge == 5)) | ((x == 0) & (edge < 6)), :3] = AMBER(3)
    img[(edge >= 2) & (edge <= 3) & (x >= 2) & (x <= 3), :3] = FRAME(1)
    return img


def jacket(name, tag):
    """The case visible at the exact handoff from fitting to unfolding."""
    if name == CHAMBER:
        return tag.startswith(("Tray_", "Dish_", "Foot_", "Saddle_", "RailBack", "Support", "Pad_",
                               "FloorLine", "Reactor_", "Duct", "Guide", "Sight", "Cooler", "Loop"))
    return tag.startswith(("Skid_", "Deck_", "Chassis", "Casing", "Post", "Guard_", "Stud", "Heel_",
                           "RearDeck_", "Feed", "Body"))


def fitting(name, full):
    """Close the exposed rails, draw in the controller and lower each upper row in turn."""
    parts, moves, shown = [], {}, {}
    def transient(label, at, boxes, last):
        for box in boxes:
            box.name = label + "_" + box.name
            box.hidden = box.fleeting = True
            shown[box.name] = [(0, True), (last, False)]
        parts.append(Node(label, at, children=boxes))

    control = [p for p in cabinet(name) if not p.name.startswith(("Base_", "Step_", "Rim_", "Deck_"))]
    control += [
        Box("Skid", (0, 1.66, 0), size=(27, 3, 27), paint=b.metal(FRAME)),
        Box("Hatch", (0, 27.5, 0), size=(27, 5, 27), paint=b.metal(DEEP_TEAL)),
    ]
    if name == COLD:
        # Nest the controller and its four guides inside their lower sections.
        for part in list(control):
            if part.name == "Shell" or part.name.startswith("Post_"):
                x, _, z = part.pos
                w = part.size[0]
                part.pos = (x, 9, z)
                part.size = (w, 12, w)
                control.append(Box("Slide" + part.name, (x, 19.45, z),
                                   size=(w - .24, 11, w - .24), paint=part.paint))
    transient("Control", REST, control, 34)
    moves["Control"] = [(12, 34, REST, (0, 0, -.1), "in")]
    for part in control:
        if "Post_" in part.name:
            u, v, w = part.pos
            part.pos = (u * .9, v - .18, w * .9)
        if name == COLD:
            if part.pos[1] >= 27:
                moves[part.name] = [(4, 33, REST, (0, -13.74, 0), "in")]
            elif "Slide" in part.name or "Cap_" in part.name:
                moves[part.name] = [(9, 33, REST, (0, -10.47, 0), "in")]
            elif part.name in ("Control_Inset", "Control_Display"):
                moves[part.name] = [(10, 33, REST, (0, -5.23, 0), "in")]
        elif part.pos[1] >= 27:
            moves[part.name] = [(4, 23, REST, (0, -6.45, 0), "in")]

    occupied = set(positions(name)) | {(0, 0, 0)}
    edges = {"E": (1, 0), "W": (-1, 0), "N": (0, -1), "S": (0, 1)}
    caps = {"*": corner_bar(), "top": b.amber_cap(), "bottom": b.amber_cap()}
    upper = {"*": corner_bar(True), "top": b.amber_cap()}
    lower = {"*": corner_bar(False), "bottom": b.amber_cap()}
    for i, (x, y, z) in enumerate(positions(name)):
        tag = f"Frame{i}"
        bars = []
        for j, (sx, sz) in enumerate(b.CORNERS):
            u, w = sx * 12.75, sz * 12.75
            if name == TOWER:
                bars.append(Box(f"Post{j}", (u, 16, w), size=(6, 31, 6), paint=caps))
            else:
                bars += [
                    Box(f"Post{j}", (u, 8.5, w), size=(5.78, 16, 5.78), paint=lower),
                    Box(f"Sleeve{j}", (u, 23.5, w), size=(6, 16, 6), paint=upper),
                ]
        for part in b.frame_model().nodes:
            if not part.name.startswith(("Rail_", "Plate_")):
                continue
            dx, dz = edges[part.name.split("_")[1]]
            if (x + dx, y, z + dz) in occupied:
                continue
            part.faces = FACES
            bars.append(part)
        lag = abs(z) * 3 + x * 2
        end = 49 + lag if y else 34
        transient(tag, (x * 32, y * 32, z * 32), bars, end)
        # The back corner left out of the refinery must remain clear during the pull-in.
        dx = 1 if not x or (z == -2 and name == TOWER) else -1
        dz = 1 if z < 0 else -1
        inset = .053 * (i + 1)
        # Stagger the guides slightly as adjacent frames slide past one another.
        start = (dx * inset, (.38 if not y else -.38) * inset, dz * inset)
        shift = (dx * (1.63 + inset), start[1], dz * (1.47 + inset))
        if name == COLD:
            shift = (shift[0], shift[1], 0)
        elif name == TOWER and z == -2:
            start = shift = (.15 if y else -.15, start[1], .14 if y else .07)
        moves[tag] = [(4, 27, start, shift)]
        if y:
            moves[tag].append((27 + lag, end, shift, (shift[0], -30.34, shift[2]), "in"))
        for part in bars:
            if name != TOWER:
                if "Sleeve" in part.name or ("Rail_" in part.name and part.name.endswith("_1")):
                    depth = 13.28 if name == COLD else 11.28
                    moves[part.name] = [(9 if name == COLD else 7, 33, REST, (0, -depth, 0), "in")]
                elif "Plate" in part.name:
                    moves[part.name] = [(2 + lag, 16 + lag, REST, (0, 6.32, 0))]
                    shown[part.name] = [(0, True), (16 + lag, False)]
            elif "Plate" in part.name:
                moves[part.name] = [(2 + lag, 19 + lag, REST, (0, 7.35, 0))]
                if y:
                    shown[part.name] = [(0, True), (end - 5, False)]

    for box, orientation, at in full._boxes():
        if jacket(name, box.name):
            assert np.allclose(orientation, np.eye(3))
            p = copy.copy(box)
            p.pos = tuple(at)
            parts.append(p)
            start = 46 if box.name.startswith("Post_") else 34
            shown[box.name] = [(0, False), (start, True)]
            if box.name.startswith("Deck_"):
                moves[box.name] = [(start, 55, (0, 5.15 if name == COLD else 2.08, 0), REST, "in")]
    if name != CHAMBER:
        # The deck slides down over an internal sleeve until it reaches the case.
        center, size = ((16, 12.45, 0), (52, 8, 24)) if name == COLD else ((16, 24.37, -16), (54, 6, 51))
        parts.append(Box("Liner", center, size=size, paint=b.metal(DEEP_TEAL), hidden=True, fleeting=True))
        shown["Liner"] = [(0, False), (34, True), (55, False)]
        moves["Liner"] = [(34, 55, REST, (0, -5.15 if name == COLD else -2.08, 0), "in")]
    return Model(parts), anim.unfolding(moves, shown, FIT)


def beam_motion(data, angles):
    """Keep the two vertical pump rods beneath the pins as the beam rocks."""
    b.turn_joint(data, "Beam", [(t, quat("x", angle)) for t, angle in angles])
    for i, arm in enumerate((-16, 16)):
        keys = [anim._offset(t, (0, -arm * math.sin(math.radians(angle)), 0)) for t, angle in angles]
        data["nodeAnimations"].setdefault(f"Rod{i}", anim._track())["position"] = keys


def operating(model, name):
    if name == COLD:
        return anim.machine({}, {"Roll": ("x", 1)}, frames=CYCLE,
                            strokes={"Collector": ((11.5, 0, 0), 1, 0)})
    strokes = {"Float": ((0, 5, 0), 1, 0)}
    if name == CHAMBER:
        for i in range(3):
            strokes[f"Sample{i}"] = ((0, 1.85, 0), 1, i / 3)
    data = anim.machine({}, frames=CYCLE, strokes=strokes)
    if name == TOWER:
        beam_motion(data, [(t, 13 * math.sin(t * math.tau / CYCLE)) for t in range(0, CYCLE, 4)])
    slides = {p.name: (-16, 16) for p, _, _ in model._boxes() if p.slides}
    data["nodeAnimations"].update(anim.sliding(slides, {}, frames=CYCLE)["nodeAnimations"])
    return data


def extension(name, model):
    """Start with the seated case, deploy the mechanism and perform a short dry stroke."""
    moves, shown = {}, {}
    def lift(tag, start, end, drop):
        moves[tag] = [(start, end, (0, -drop, 0), REST)]

    def reveal(part, start):
        for box, _, _ in Model([model.find(part)])._boxes():
            if not jacket(name, box.name):
                shown[box.name] = [(0, False), (start, True)]

    for node in model.nodes:
        reveal(node.name, 1)
    if name == TOWER:
        lift("Return", 4, 53, 26.82)
        lift("Still", 10, 57, 25.67)
        lift("Bridge", 10, 57, 26.81)
        lift("Pump", 20, 70, 25.65)
        reveal("Pump", 20)
        reveal("Bridge", 10)
        reveal("Still", 10)
        reveal("Return", 4)
        lift("Crown", 36, 71, 5.23)
        lift("Float", 50, 74, 3.65)
        for i in range(3):
            lift(f"Fin{i}", 48 + i * 5, 64 + i * 5, 4.65)
        for i in range(2):
            moves[f"Grille{i}"] = [(13, 35, (2.82 * (1 - 2 * i), 0, 0), REST)]
    elif name == COLD:
        for i in range(2):
            tag = f"Mount{i}"
            lift(tag, 6 + i * 7, 47 + i * 7, 12.06)
            reveal(tag, 6 + i * 7)
        lift("Roll", 21, 64, 11.66)
        reveal("Roll", 21)
        moves["Socket"] = [(35, 60, (-3.64, 0, 0), REST)]
        reveal("Socket", 35)
        moves["EndVent"] = [(37, 55, (1.64, 0, 0), REST)]
        reveal("EndVent", 37)
        lift("Knife", 45, 69, 4.22)
        reveal("Knife", 45)
        lift("Collector", 52, 75, 8.85)
        reveal("Collector", 65)
        moves["Collector"].extend([(77, 93, REST, (11, 0, 0)), (94, 112, (11, 0, 0), REST, "in")])
        for i in range(3):
            lift(f"Blade{i}", 54 + i * 4, 70 + i * 4, 4.7)
    else:
        lift("Crown", 8, 51, 5.7)
        lift("Float", 34, 69, 5.65)
        lift("Bridge", 7, 54, 16.32)
        reveal("Bridge", 7)
        for tag in ("Exhaust", "Shoulder", "Fin0", "Fin1", "Fin2"):
            lift(tag, 11, 52, 8.14)
        lift("Port", 34, 62, 3.21)
        moves["Hole"] = [(54, 71, (0, 0, 6.72), REST)]
        moves["Flange"] = [(47, 65, (0, 0, 5.52), REST)]
        for tag in ("Dome", "Drop", "Signal"):
            lift(tag, 23, 65, 6.83)
        for node, _, _ in model._boxes():
            key = node.name
            if key.startswith(("Rack_", "Clamp_", "Valve", "State", "Stud")):
                lift(key, 27, 73, 16.86)
                reveal(key, 27)
            elif key.startswith(("Stem", "Rod")):
                reveal(key, 53)
        for i in range(3):
            tag = f"Sample{i}"
            reveal(tag, 54 + i * 5)
            t = 66 + i * 6
            moves[tag] = [(t, t + 15, (0, 2, 0), (0, -2, 0), "in"),
                          (t + 16, t + 31, (0, -2, 0), REST)]
    for box, _, _ in model._boxes():
        tag = box.name
        if tag in ("Panel", "Screen", "Bay", "Lip", "Chute", "Shelf", "Trim", "Status", "Tray") or tag.startswith(("Lights", "Console")):
            moves[tag] = [(6, 27, (0, 0, -3.52), REST)]
        if tag in ("Cell", "Screen", "State", "Signal"):
            first = shown[tag][1][0]
            shown[tag] += [(101, False), (105, True), (110, False), (114, True)]
            assert first < 101

    data = anim.unfolding(moves, shown, RISE)
    if name == TOWER:
        beam_motion(data, [(0, 0), (66, 0), (78, -11), (82, -12), (97, 12), (102, 11), (114, 0)])
    elif name == CHAMBER:
        b.turn_joint(data, "Hinge", [(t, quat("x", angle)) for t, angle in
                                     ((0, 88), (4, 88), (16, 75), (32, 19), (42, 1), (48, 0))])
    else:
        turns = [(0, 0), (51, 0), (59, 18), (68, 63), (79, 146), (90, 252), (102, 337), (112, 360)]
        b.turn_joint(data, "Roll", [(t, quat("x", angle)) for t, angle in turns])

    # Fold travels through the same poses, including which shutters are visible.
    reverse = copy.deepcopy(data)
    for track in reverse["nodeAnimations"].values():
        for field, keys in track.items():
            if keys:
                if keys[-1]["time"] < RISE - 1:
                    keys.append(dict(keys[-1], time=RISE - 1))
                track[field] = [dict(k, time=RISE - 1 - k["time"]) for k in reversed(keys)]
    return data, reverse


RECIPES = {
    TOWER: [("Circuitry_Refinery_Chamber", 3), ("Circuitry_Ingot_Steel", 2),
            ("Circuitry_Piston", 1), ("Circuitry_Heating_Coil", 1)],
    CHAMBER: [("Ingredient_Bar_Copper", 5), ("Circuitry_Machine_Frame", 1),
              ("Circuitry_Fluid_Tank", 1), ("Ingredient_Bar_Iron", 2)],
    COLD: [("Ingredient_Bar_Iron", 5), ("Circuitry_Piston", 1),
           ("Circuitry_Fluid_Tank", 1), ("Ingredient_Crystal_Cyan", 2)],
}


def appearance(model, animation=None):
    result = {
        "CustomModel": BASE + model + ".blockymodel",
        "CustomModelTexture": [{"Texture": BASE + model + ".png", "Weight": 1}],
    }
    if animation:
        result["CustomModelAnimation"] = BASE + animation + ".blockyanim"
    return result


def carry(name, full):
    """Tip a shallow assembly up as a single rigid object over the hand."""
    # Turn the long chamber across the palm before tipping up the collector.
    # The chiller is already wide, so roll it up and expose the cooling drum.
    if name == CHAMBER:
        turn = qmul(quat("z", -45), quat("y", -90))
    else:
        turn = qmul(quat("y", -10), quat("z", -52))
    rotation = qmatrix(turn)
    corners = np.concatenate([f.corners for f in full.placed if not f.box.hidden]) @ rotation.T
    lo, hi = corners.min(axis=0), corners.max(axis=0)
    span = float(max(hi - lo))
    # Centre the turned bounds in the block grip. Transform the common offset
    # back into child space to keep the carry pivot exactly at the origin.
    shift = np.linalg.solve(rotation, np.array((0, span / 2, 0)) - (lo + hi) / 2)
    held = copy.copy(full)
    held.nodes = [Node("Carry", rot=turn)]
    mesh = held.to_json()
    root = mesh["nodes"][0]
    root["id"] = str(1 + sum(1 for _ in full._walk()))
    root["children"] = full.to_json()["nodes"]
    for part in root["children"]:
        for axis, delta in zip("xyz", shift):
            part["position"][axis] = round(part["position"][axis] + float(delta), 6)
    base = f"Items/Infinite/Circuitry/{name}_Held"
    b.write_small_json(COMMON / f"{base}.blockymodel", mesh)
    save_png(full.texture, COMMON / f"{base}.png")
    return {"Model": f"{base}.blockymodel", "Texture": f"{base}.png", "Scale": round(32 / span, 6)}


def item(name, full):
    """Use standard per-part collision and assembly interactions, with a full held miniature."""
    key = "Circuitry_" + name
    data = json.loads((ITEMS / "Circuitry_Foundry.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {"Name": f"circuitry.items.{key}.name",
                                     "Description": f"circuitry.items.{key}.description"}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    data["Recipe"]["Input"] = [{"ItemId": ingredient, "Quantity": count} for ingredient, count in RECIPES[name]]
    data["Tags"]["Infinite"] = ["FluidPort"] if name == CHAMBER else ["Energy", "FluidPort", "ItemPort"]
    block = data["BlockType"]
    block.update(appearance(name + "_Base"))
    assembly = {
        "Key": {"F": "Circuitry_Machine_Frame"},
        "Layers": PLANS[name],
        "FitTime": FIT / 60,
        "UnfoldTime": (FIT + RISE) / 60,
        "Sound": "SFX_Circuitry_Unfold_Large",
        "Particles": "Circuitry_Unfold_Steam",
        "Screen": "Circuitry_Refinery" if name == CHAMBER else key,
    }
    if name == CHAMBER:
        components = {"CircuitryRefineryChamber": {}, "InfiniteAssembly": assembly}
    else:
        components = {
            "CircuitryFluidProcessor": {"Chiller": name == COLD},
            "InfiniteAssembly": assembly,
            "InfiniteSides": block["BlockEntity"]["Components"]["InfiniteSides"],
        }
    block["BlockEntity"]["Components"] = components
    states = {
        "Fit": appearance(name + "_Fit", name + "_Fit"),
        "Unfold": appearance(name, name + "_Unfold"),
        "Fold": appearance(name, name + "_Fold"),
        "Built": appearance(name),
        "Working": {
            **appearance(name + "_On", name + "_On"),
            "Looping": True,
            "Light": {"Color": "#159" if name == COLD else "#941"},
        },
    }
    if name != CHAMBER:
        states["Working"]["AmbientSoundEventId"] = "SFX_" + key
    if name != COLD:
        states["Stacked"] = appearance(name + "_Stack")
        states["StackedWorking"] = {**states["Working"], **appearance(name + "_Stack_On", name + "_On")}
    for state, properties in states.items():
        properties["InteractionHint"] = "circuitry.interactionHints." + ("unbuilt" if state == "Fold" else "machine")
    block["State"] = {"Definitions": states}
    data.update(carry(name, full) if name in (CHAMBER, COLD) else b.held_item(b.CIRCUITRY, key, full, miniature=True))
    save_png(b.render_icon(full, yaw=-33, pitch=24, margin=.04), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def save(label, model):
    model.pack()
    assert len(list(model._walk())) <= 143
    b.write_report(label, model, RAMPS)
    b.write_small_json(COMMON / BASE / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / BASE / f"{label}.png")


def snapshot(model, animation, t):
    """Check the same visible parts the client sees, including the temporary assembly pieces."""
    def sample(keys):
        if keys[-1]["time"] < t and not animation["holdLastKeyframe"]:
            keys = [*keys, dict(keys[0], time=animation["duration"])]
        keys = [(k["time"], np.array(tuple(k["delta"].values()))) for k in keys]
        for (start, a), (stop, c) in zip(keys, keys[1:]):
            if start <= t < stop:
                if len(a) == 4 and a @ c < 0:
                    c = -c
                return a + (c - a) * ((t - start) / (stop - start))
        return keys[-1][1] if keys[-1][0] <= t else keys[0][1]

    def visit(parts):
        for p in parts:
            node = copy.copy(p)
            track = animation["nodeAnimations"].get(node.name, {})
            if isinstance(node, Box):
                visible = not node.hidden
                for key in track.get("shapeVisible", ()):
                    if key["time"] <= t:
                        visible = key["delta"]
                if not visible:
                    continue
                node.hidden = node.fleeting = False
            if track.get("position"):
                node.pos = tuple(node.pos + sample(track["position"]))
            if track.get("orientation"):
                q = sample(track["orientation"])
                node.rot = tuple(q / np.linalg.norm(q))
            node.children = list(visit(node.children))
            yield node

    return Model(list(visit(model.nodes)))


def check_motion(name, model, animation, times):
    for t in times:
        pose = snapshot(model, animation, t)
        flicker, holes = pose.seams()
        assert not (flicker or holes), (name, t, flicker[:4], holes[:4])


def build_one(name):
    b._made[0] = 28200
    save(name + "_Base", Model(cabinet(name)))
    b._made[0] = 28200
    full = machine(name)
    fit, contraction = fitting(name, full)
    up, down = extension(name, full)
    seated = snapshot(fit, contraction, FIT - 1)
    start = snapshot(full, up, 0)
    # The case carries across the state boundary without a change of size or position.
    def layout(m):
        return {p.name: (p.extent, tuple(at)) for p, _, at in m._boxes()}
    assert layout(seated) == layout(start)
    assert layout(full) == layout(snapshot(full, up, RISE - 1))
    assert layout(full) == layout(snapshot(full, down, 0))
    check_motion(name, fit, contraction, (0, 15, 27, 36, 44, 59))
    check_motion(name, full, up, (0, 18, 28, 40, 55, 69, 83, 95, 109, 119))
    save(name + "_Fit", fit)
    save(name, full)
    for suffix, model, animation in (("_Fit", fit, contraction), ("_Unfold", full, up), ("_Fold", full, down)):
        b.save_animation("Processing/" + name + suffix, model, animation)

    b._made[0] = 28200
    lit = machine(name, live=True)
    cycle = operating(lit, name)
    times = (3, 15, 25, 39, 47, 60, 83, 107)
    check_motion(name, lit, cycle, times)
    save(name + "_On", lit)
    b.save_animation("Processing/" + name + "_On", lit, cycle)
    if name != COLD:
        for live, suffix in ((False, "_Stack"), (True, "_Stack_On")):
            b._made[0] = 28200
            stack = machine(name, live, stacked=True)
            if live:
                assert operating(stack, name) == cycle
                check_motion(name, stack, cycle, times)
            save(name + suffix, stack)
    item(name, full)


def build_oil_processing():
    seed = b._made[0]
    try:
        build_oil_products()
        for name in PLANS:
            build_one(name)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_oil_processing()
