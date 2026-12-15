"""Oil processing towers and cold stage. Run python tools/art/oil_processing.py."""

import copy
import json
import math

import numpy as np

import build as b
from fluid_generators import poses
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from oil_products import build_oil_products

BASE = "Blocks/Infinite/Circuitry/Processing/"
COMMON = b.CIRCUITRY / "Common"
ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite"
RAMPS = px.CIRCUITRY + (TEAL, COBALT, COPPER)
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
def housing(face, w, h, seed):
    x, y = px.grid(w, h)
    t = 2 + px.tiles(x, y, seed, tw=4, th=3, p=.38)
    u = np.minimum(x, w - 1 - x)
    t = np.where((u == 1) | (y == 1), 4, np.where((u == 0) | (y == h - 1), 0, t))
    img = px.image(PEARL, t)
    for row in (4, h - 5):
        px.rect(img, FRAME, 1, 0, row, w - 1, row)
        px.rect(img, PEARL, 4, 0, row + 1, w - 1, row + 1)
        for col in (2, w - 4):
            px.rect(img, FRAME, 2, col, row - 3, col + 1, row - 2)
            px.put(img, FRAME, 4, col, row - 3)
    return img


@b.painter
def instrument(face, w, h, seed, name, live):
    """Different gauge layouts for condensate, fraction outlets and cooling."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 3, 3, 1, 1)
    px.border(img, FRAME, 1, 1, w - 2, h - 2, 2, 1, 0, 0)
    if name == COLD:
        for i in range(-5, 6):
            for x, y in ((i, 0), (0, i), (i, i), (-i, i)):
                if abs(x) + abs(y) <= 8:
                    px.put(img, TEAL, 3 if i else 1, x + 8, y + 8)
        for x in (5, 11):
            for y in (7, 9):
                px.put(img, TEAL, 2, x, y)
    else:
        count = 3 if name == TOWER else 2
        for i in range(count):
            x = 3 + 4 * i
            px.rect(img, FRAME, 3, x, 3, x + 2, 12)
            px.rect(img, AMBER, 1, x, 5 + i * 2, x + 2, 12)
            px.rect(img, AMBER, 3 + live, x, 5 + i * 2, x + 2, 5 + i * 2)
    for x, rise in enumerate((2, 3, 2, 4, 2), 15):
        px.rect(img, VIOLET, 1 + live, x, 8 - rise, x, 7)
        px.put(img, VIOLET, 3, x, 8 - rise)
    px.rect(img, EMERALD if live else FRAME, 3, 15, 10, 19, 12)
    return img


@b.painter
def socket(face, w, h, seed, cold):
    """Machined concentric flanges surround the recessed seat."""
    x, y = px.grid(w, h)
    d = np.hypot(x + .5 - w / 2, y + .5 - h / 2)
    img = px.image(FRAME, np.where(d < 11, 0, 2 + px.tiles(x, y, seed)))
    for radius, ramp, tone in ((13, PEARL, 2), (12, FRAME, 0), (10, DEEP_TEAL, 3),
                               (9, FRAME, 0), (6, TEAL if cold else AMBER, 2), (4, FRAME, 1)):
        img[d < radius, :3] = ramp(tone)
    for i in (2, w - 4):
        for j in (2, h - 4):
            px.rect(img, FRAME, 0, i, j, i + 1, j + 1)
            px.put(img, PEARL, 1, i, j)
    return img


@b.painter
def drive(face, w, h, seed):
    """Plug for a drive module, with four guide slots and a brass spindle."""
    x, y = px.grid(w, h)
    u, v = np.abs(x - (w - 1) / 2), np.abs(y - (h - 1) / 2)
    d = np.hypot(u, v)
    img = px.image(DEEP_TEAL, 2 + px.tiles(x, y, seed))
    img[d < 8, :3] = PEARL(2)
    img[d < 7, :3] = FRAME(0)
    img[(np.minimum(u, v) < 1) & (d > 4), :3] = FRAME(2)
    img[d < 5, :3] = TEAL(2)
    img[d < 4, :3] = FRAME(1)
    img[d < 3, :3] = AMBER(2)
    img[d < 1, :3] = FRAME(1)
    return img


def controller(name, live=False):
    """Placement controller and the body that receives the folding frames."""
    dark, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    cold = name == COLD
    wall = housing()
    vent = b.vent_panel()
    case = {**teal, "*": wall, "left": vent, "right": vent, "back": vent, "top": socket(cold)}
    parts = [
        Box("Shell", (0, 18, 0), size=(30, 28, 30), paint=case),
        *sh.slab("Skid", sh.rounded(32, 32), 0, 4, dark),
        Box("Sill", (0, 5, 0), size=(31, 2, 31), paint=teal),
        *sh.slab("Cuff", sh.rounded(31, 31, (2, 2)), 25, 29, teal),
        Box("Display", (0, 16, 15.5), size=(22, 16, 1), paint={**dark, "front": instrument(name, live)}),
    ]
    for x, z in b.CORNERS:
        parts.append(Box("Fastener", (x * 11.65, 27.75, z * 11.65), rot=quat("y", 45), size=(6, 6, 6), paint=b.amber_cap()))
    for x in (-13, 13):
        parts.append(Box("Post", (x, 15.5, 15.5), size=(3, 19, 1), paint=b.metal(PEARL)))
    return parts


@b.painter
def fluid(face, w, h, seed, cold, live, offset=None):
    """A moving meniscus, small bubbles and a stationary vertical reflection."""
    x, y = px.grid(w, h)
    y %= 16
    if offset is not None:
        x = x + offset
        w = 40
    u = np.minimum(x, w - 1 - x)
    glass, light = (COBALT, TEAL) if cold else (COPPER, AMBER)
    ripple = (y + (x // 3) % 3) % 16
    fleck = px.tiles(x, y, seed, tw=3, th=2, p=.48)
    img = px.image(glass, np.clip(1 + live + fleck, 0, 3))
    img[(ripple < 5) & (fleck >= 0), :3] = light(live + 1)
    img[(ripple == 1) & (fleck != -1), :3] = light(live + 2)
    if offset is not None:
        img = px.image(COPPER, np.where(fleck > 0, 1, 0))
        img[(ripple < 7) & (fleck > -1), :3] = AMBER(0) if live else COPPER(1)
        img[(ripple < 4) & (fleck > -1), :3] = AMBER(1) if live else COPPER(2)
        img[(x == 9) | (x == 30), :3] = AMBER(2 + live)
        img[(x == 10) & (y <= 9), :3] = PEARL(3) if live else AMBER(2)
    else:
        img[u == 0, :3] = glass(0)
        img[x == 1, :3] = light(live + 2)
        img[(x == 2) & (y < 5), :3] = PEARL(3) if live else light(3)
    for i, j in ((5, 4), (13, 12), (16, 7), (22, 2), (27, 10), (34, 5)):
        bubble = (x - i) ** 2 + (y - j) ** 2
        img[bubble <= 2, :3] = light(live + 2)
        img[(bubble == 0) | ((x == i + 2) & (y == j - 3)), :3] = light(4)
    return img


@b.painter
def dial(face, w, h, seed):
    """Enamel pressure gauge under a copper bezel."""
    x, y = px.grid(w, h)
    x, y = x - (w - 1) / 2, (h - 1) / 2 - y
    d = np.hypot(x, y)
    img = px.image(FRAME, np.where(d > 7, 0, 2))
    img[d <= 7, :3] = COPPER(3)
    img[d <= 6, :3] = FRAME(0)
    img[d <= 5, :3] = PEARL(3)
    tick = (np.abs(x) < 1) | (np.abs(y) < 1) | (np.abs(np.abs(x) - y) < .5)
    img[tick & (d >= 4) & (d <= 5) & (y > -1), :3] = DEEP_TEAL(1)
    img[(x > 2) & (y >= 1) & (d <= 5), :3] = COPPER(2)
    return img


@b.painter
def rib(face, w, h, seed):
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    img = px.image(FRAME, 1 + px.tiles(x, y, seed))
    img[edge == 0, :3] = FRAME(3)
    img[(edge >= 2) & (y > 4) & (y < h - 2), :3] = DEEP_TEAL(3)
    return img


def trim(tag, w, d, low, high, z, paint, steps=(5, 5, 2, 2, 2), x=16):
    """Recess the corners of each lip so the posts sit inside the outline."""
    return sh.slab(tag, sh.rounded(w, d, steps), low, high, paint, centre=(x, z))


def plinth(cold):
    """One service cabinet spanning the front, with the stepped sills of the Foundry."""
    depth, z = (32, 0) if cold else (64, -16)
    white, grey, rail = b.enamel(), b.metal(FRAME, 2), b.metal(DEEP_TEAL)
    vent, bolt, post = b.vent_panel(), b.amber_cap(), rib()
    end = 22 if cold else 20
    parts = [
        *trim("Skid", 62, depth - 2, 0, 3, z, grey),
        *trim("Cabinet", 58, depth - 6, 3, end, z, white, (3, 3, 3)),
        Box("Back", (16, 12, z - depth / 2 + 2.5), size=(42, 12, 1), paint={**grey, "back": vent}),
        *trim("Coping", 62, depth - 2, end, end + 2, z, grey),
    ]
    for sx, sz in b.CORNERS:
        x, p = 16 + sx * 26.6, z + sz * (depth / 2 - 5.4)
        turn = quat("y", 45 * sx * sz)
        parts += [
            Box("Stay", (x, (end + 2) / 2, p), rot=turn, size=(7, end - 4, 5), paint=post),
            Box("Lock", (x, end - 3, p), rot=turn, size=(6, 5, 6), paint=bolt),
        ]
    if not cold:
        for x in (-13.5, 45.5):
            parts.append(Box("Intake", (x, 12, z), size=(1, 12, 39),
                             paint={**rail, "left": vent, "right": vent}))
        parts.append(Box("Console", (16, 12.5, 13.8), size=(46, 13, 2), paint=rail))
        for x in (2, 30):
            parts.append(Box("Burner", (x, 12.5, 15.3), size=(16, 9, 1),
                             paint={**grey, "front": vent}))
        parts += [
            Box("Gauge", (16, 12.5, 14), size=(15, 15, 2), paint={**grey, "front": dial()}),
            Node("Pointer", (16, 12.5, 15.5), children=[
                Box("Arm", (0, 2, 0), size=(1, 5, 1), paint=b.metal(FRAME, 0)),
                Box("Hub", (0, 0, 0), size=(2, 2, .77), paint=b.metal(DEEP_TEAL, 1)),
            ]),
        ]
    return parts


def flange(tag, d, lo, hi, paint, steps=(10, 10, 10, 6, 6, 6, 3, 3, 3, 3)):
    """Cut continuous rings in the same stepped profile as the tank glass."""
    return sh.slab(tag, sh.rounded(d, d, steps), lo, hi, paint, centre=(16, -16))


def winding(start, finish):
    """A raised, continuous helix. The two ends enter the return line behind the vessel."""
    metal = b.metal(COPPER, 3)
    radius, count = 22, 14
    rise = (finish - start) / count
    pitch = math.degrees(math.atan2(rise, 2 * radius * math.tan(math.pi / count)))
    parts = []
    for i in range(count):
        angle = 180 + (i + .5) * 360 / count
        t = math.radians(angle)
        at = (16 + radius * math.sin(t), start + (i + .5) * rise, -16 + radius * math.cos(t))
        parts.append(Box("Coil", at, rot=qmul(quat("y", angle), quat("z", pitch)),
                         size=(11, 3, 3), paint=metal))
    return parts


def condenser(tower, live, stacked):
    """The off-centre heat exchanger fits the narrow tail of the base. Decks add a side outlet."""
    h = 64 if tower else 32
    grey, teal, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.metal(PEARL)
    copper, amber = b.metal(COPPER, 3), b.amber_cap()
    vent = b.vent_panel()
    y0 = 19 if tower else 2
    parts = []
    if tower:
        parts += [
            *trim("ReturnFoot", 30, 33, 0, 3, -63.5, grey, (3, 3, 3), 32),
            Box("ReturnCase", (32, 11.5, -62.5), size=(26, 17, 30), paint=b.enamel()),
            Box("ReturnGate", (32, 11, -78.5), size=(22, 12, 2), paint={**teal, "back": vent}),
        ]
    else:
        parts += [
            *trim("OutletSill", 60, 30, 0, 3, -64, grey),
            *trim("Separator", 24, 24, 3, 23, -64, white, (5, 3, 2, 2, 1), 0),
            Box("SeparatorVent", (-12.5, 13, -64), size=(1, 14, 13), paint=vent),
            *trim("OutCap", 26, 26, 23, 25, -64, teal, (4, 4, 2, 2), 0),
            Box("Sleeve", (0, 14, -76.5), size=(20, 16, 1), paint={**teal, "back": socket(False)}),
            Box("Takeoff", (0, 14, -78.5), size=(11, 11, 3), paint=copper),
            Box("Hose", (0, 25, -64), size=(9, 6, 9), paint=copper),
            Box("Elbow", (10, 26.5, -64), size=(28, 6, 7), paint=copper),
            Box("Ferrule", (0, 27, -64), size=(10, 8, 10), paint=teal),
            Box("Outlet", (0, 31, -64), size=(6, 2, 6), paint=amber),
        ]
    # All the transfer risers use the same centreline from base to last chamber.
    height = h if stacked else h - 1
    parts += [
        Box("Chimney", (32, (height + y0) / 2, -64), size=(22, height - y0, 22),
            paint={**grey, "left": vent, "right": vent}),
        Box("Coolant", (32, (h + y0 - 3) / 2, -75.5), size=(14, h - y0 - 5, 1),
            paint=fluid(False, live), slides=16),
        Box("Pipe", (32, y0 + 5.5, -45), size=(8, 8, 24), paint=copper),
        Box("Backbone", (16, (h + y0 - 3) / 2, -41), size=(6, h - y0 - 3, 7), paint=copper),
        Box("Crossfeed", (24, y0 + 4, -42), size=(23, 6, 6), paint=copper),
        *trim("ReturnCollar", 29, 29, y0, y0 + 5, -64, teal, (3, 3, 3), 32),
    ]
    for y in range(y0 + 8, h - 6, 9):
        parts.append(Box("Fin", (32, y, -64), size=(25, 2, 25), paint=b.metal(FRAME, 3)))
    for x in (21, 43):
        parts.append(Box("Conduit", (x, (h + y0 - 2) / 2, -76.25), size=(4, h - y0 - 4, 4), paint=white))
    if not stacked:
        parts += [
            *trim("Cowl", 28, 28, h - 7, h - 2, -64, white, (4, 4, 2, 2), 32),
            Box("Exhaust", (32, h - 1, -64), size=(19, 2, 19), paint={**grey, "top": vent}),
        ]
    return parts


def column(tower, live, stacked):
    """One boiler with a common shoulder and a crown only on the last connected level."""
    h, y0 = (64, 22) if tower else (32, 0)
    white, dark, teal = b.metal(PEARL), b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    stud, copper = b.amber_cap(), b.metal(COPPER, 3)
    base = plinth(False) if tower else []
    base += flange("Seat", 49, y0, y0 + 3, teal)
    base += flange("Flange", 46, y0 + 3, y0 + 5, white)
    end = h - 3 if stacked else h - 10
    boiler = flange("Amber", 40, y0 + 5, end, fluid(False, live), (12, 12, 7, 7, 5, 4, 4, 2, 2, 2, 2, 2))
    for panel in boiler:
        x, _, z = panel.pos
        dx, _, dz = panel.size
        front = fluid(False, live, int(x + 4 - dx / 2))
        side = fluid(False, live, int(z + 36 - dz / 2))
        panel.paint = {"*": front, "left": side, "right": side}
        panel.slides = 16
        panel.shading = "fullbright" if live else "standard"
    boiler += winding(y0 + 7, h - 12)
    if stacked:
        boiler += flange("Seal", 44, h - 3, h, dark)
    brackets = []
    for sx in (-1, 1):
        x = 16 + sx * 27
        brackets += [
            Box("Riser", (x, (h + y0 - 1) / 2, -16), size=(5, h - y0 - 7, 8), paint=dark),
            Box("Sheath", (x, y0 + 6.5, -16), size=(8, 11, 11), paint=white),
            Box("Link", (x, y0 + 2.5, -16), size=(9, 4, 12), paint=teal),
            Box("Tube", (x, (h + y0 + 1) / 2, -11.5), size=(3, h - y0 - 11, 1), paint=copper),
        ]
        if stacked:
            brackets.append(Box("Joint", (x, h - 4, -16), size=(8, 8, 11), paint=white))
    if not stacked:
        cap = flange("Gasket", 45, h - 10, h - 8, dark, (9, 9, 9, 9, 4, 4, 4, 4, 4))
        cap += flange("Shoulder", 49, h - 8, h - 4, white)
        cap += flange("Lip", 38, h - 4, h - 2, teal)
        cap += flange("Hatch", 26, h - 2, h - 1, white, (6, 6, 3, 3, 2, 2))
        cap += [
            Box("Manhole", (16, h - .5, -16), size=(16, 1, 16), paint={**dark, "top": drive()}),
            Box("Spine", (24, h - 7.25, -40), size=(23, 5, 6), paint=copper),
            Box("Return", (32, h - 6.125, -47), size=(7, 7, 21), paint=copper),
            Box("Coupler", (32, h - 7, -40), size=(9, 9, 9), paint=teal),
        ]
        for sx in (-1, 1):
            cap += [
                Box("Catch", (16 + sx * 26, h - 5.5, -16), size=(10, 7, 11), paint=teal),
                Box("Pin", (16 + sx * 26, h - 2, -16), size=(6, 4, 7), paint=stud),
            ]
        base.append(Node("Crown", children=cap))
    base += [
        Node("Still", children=boiler),
        Node("Clamps", children=brackets),
        Node("Cooler", children=condenser(tower, live, stacked)),
    ]
    return base


@b.painter
def frost(face, w, h, seed, live):
    """A lit snowflake on a single square identification plate."""
    x, y = px.grid(w, h)
    u, v = np.abs(x - w // 2), np.abs(y - h // 2)
    img = px.image(DEEP_TEAL, np.where(np.maximum(u, v) > 5, 3, 0))
    img[(u == 5) | (v == 5), :3] = FRAME(0)
    ice = (np.minimum(u, v) == 0) | ((u == v) & (u <= 3)) | ((u + v == 4) & (np.minimum(u, v) == 1))
    img[ice & (np.maximum(u, v) <= 4), :3] = PEARL(4) if live else TEAL(3)
    img[(u == 0) & (v == 0), :3] = COBALT(3)
    return img


def impeller(tag, x, sign, live):
    """Reversed blade pitch gives the counter-rotating fans the same downdraft."""
    dark, white, teal = b.metal(FRAME, 1), b.metal(PEARL), b.metal(DEEP_TEAL)
    well = (5, 5, 3, 2, 2)
    parts = sh.slab(tag + "Rim", sh.rounded(26, 26, well), 25, 27, teal, centre=(x, 0))
    parts += sh.slab(tag + "Well", sh.rounded(24, 24, well), 27, 28, dark, centre=(x, 0))
    blades = []
    for n in range(6):
        theta = n * 60
        a = math.radians(theta)
        place = (7.5 * math.sin(a), 0, 7.5 * math.cos(a))
        rotation = qmul(quat("y", theta + sign * 19), quat("z", sign * 15))
        blades.append(Box("Vane", place, rot=rotation, size=(4, 1, 7), paint=white))
    parts += [
        Node(tag, (x, 29.25, 0), children=blades),
        Box("Bush", (x, 29.5, 0), size=(8, 3, 8), paint=teal),
        Box("Spindle", (x, 31.5, 0), size=(5, 1, 5), paint=b.metal(EMERALD, 3) if live else b.amber_cap()),
    ]
    return Node(tag + "Bed", children=parts)


def cooler(live):
    """A continuous cold plate and full-width louvres underneath two recessed rotors."""
    grey, white, teal = b.metal(FRAME, 1), b.metal(PEARL), b.metal(DEEP_TEAL)
    body = plinth(True)
    body += [
        Box("Radiator", (-14, 13, 0), size=(2, 14, 16), paint={**teal, "left": b.vent_panel()}),
        Node("Socket", (45, 15.75, 0), rot=quat("z", -90), children=[
            *sh.slab("Outer", sh.rounded(17, 17, (3, 2, 1)), 0, 1.85, grey),
            Box("Drive", (0, 2.4, 0), size=(13, 1.2, 13), paint={**teal, "top": drive()}),
        ]),
        Box("Bezel", (16, 13, 13.5), size=(45, 16, 1), paint=teal),
        Box("Coolant", (16, 13, 14.5), size=(41, 14, 1), paint=fluid(True, live),
            shading="fullbright" if live else "standard", slides=16),
        Box("Medallion", (16, 13, 15.5), size=(13, 13, 1), paint={**grey, "front": frost(live)}),
        *trim("Deck", 60, 29, 24, 25, 0, white, (5, 4, 3, 2, 1)),
    ]
    for i in range(4):
        body.append(Box(f"Slat{i}", (16, 8.5 + i * 3, 15.25), size=(43, 1, 1), paint=b.metal(FRAME, 3)))
    for s in (-1, 1):
        body += trim("EndRail", 3, 18, 25, 27, 0, teal, (2,), 16 + s * 28.5)
    body += [impeller("FanA", 2, 1, live), impeller("FanB", 30, -1, live)]
    return body


def machine(name, live=False, stacked=False):
    model = Model(cooler(live) if name == COLD else column(name == TOWER, live, stacked))
    # Each part telescopes from its own local origin during assembly.
    seen = {}
    for part, _, _ in model._walk():
        n = seen.get(part.name, 0)
        seen[part.name] = n + 1
        if n:
            part.name += f"_{n}"
    return model


@b.painter
def post(face, w, h, seed):
    """An amber cap at each end of the continuous upright."""
    x, y = px.grid(w, h)
    end = np.minimum(y, h - 1 - y)
    img = px.image(FRAME, np.where((x == 1) | (end == 6), 2, 1))
    img[end < 6, :3] = AMBER(2)
    img[(end == 5) | (end == 0), :3] = AMBER(1)
    img[((end == 1) | (x == 1)) & (end < 5), :3] = AMBER(3)
    return img


def cage():
    """Condense the open frame for the fit animation. Nine have to move at once."""
    paint = {"*": post(), "top": b.amber_cap(), "bottom": b.amber_cap()}
    frame = [Box("Corner", (12 * sx, 16, 12 * sz), size=(5, 30, 5), paint=paint)
             for sx, sz in b.CORNERS]
    for y, ramp in ((4, FRAME), (28, PEARL)):
        for s in (-12, 12):
            frame.append(Box("Rail", (s, y, 0), size=(4, 4, 19), paint=b.metal(ramp)))
            frame.append(Box("Rail", (0, y, s), size=(19, 4, 4), paint=b.metal(ramp)))
    plate = {**b.metal(DEEP_TEAL), "front": b.amber_cap(), "back": b.amber_cap()}
    frame.append(Box("Panel", (0, 13.5, 0), size=(24, 9, 24), paint=plate))
    return frame


def motion(moves, frames):
    """Keep straight runs at constant speed, even when a sampled key falls between frames."""
    data = anim.unfolding(moves, {}, frames)
    for name, steps in moves.items():
        track = data["nodeAnimations"][name]
        for step in steps:
            if step[-1] == "line":
                start, end = step[:2]
                track["position"] = [k for k in track["position"] if not start < k["time"] < end]
    return data


def fitting(name):
    """The ribs telescope down before the rear frames slide forward into the controller."""
    parts = controller(name)
    moves = {}
    for i, (x, y, z) in enumerate(positions(name)):
        tag = f"Unit{i}"
        parts.append(Node(tag, (32 * x, 32 * y, 32 * z), children=cage()))
        # Separate the travelling panels slightly until they are behind the cabinet.
        d = .046 * (i + 1)
        lowered = (-d, -32 * y + d, d)
        forward = (-d, -32 * y + d, -32 * z + d)
        home = (-32 * x - d, -32 * y + d, -32 * z + d)
        if name == COLD:
            moves[tag] = [(1, 6, REST, lowered), (7, 55, lowered, home, "in")]
        else:
            moves[tag] = [(0, 5, REST, (-d, d, d)), (6, 22, (-d, d, d), lowered, "line"),
                          (23, 39, lowered, forward, "line"), (40, 56, forward, home, "line")]
    return Model(parts), motion(moves, FIT)


def extension(name, model):
    """Open the compact chassis, then lift the moving parts out of it and seat the trim."""
    if name == COLD:
        moves = {
            "FanABed": [(41, 82, (0, -8.78, -.32), REST)],
            "FanBBed": [(53, 94, (0, -8.78, .32), REST)],
            "Socket": [(49, 92, (-3.74, 0, 0), REST)],
            "Medallion": [(89, 117, (0, 0, -3.2), REST)],
        }
        for i in range(4):
            moves[f"Slat{i}"] = [(52 + 8 * i, 86 + 8 * i, (0, 0, -2.12), REST)]
    else:
        tower = name == TOWER
        slide = 17.82 if tower else 4.6
        moves = {
            "Still": [(42, 96, (.17, -slide, .21), REST)],
            "Crown": [(40, 96, (.24, -slide, .28), (0, -.33, 0)), (98, 114, (0, -.33, 0), REST)],
        }
        if tower:
            moves["Clamps"] = [(65, 104, (.13, -3.67, -.12), REST)]
        else:
            moves["Outlet"] = [(80, 117, (0, -4.22, 0), REST)]
    up = motion(moves, RISE)
    tracks = up["nodeAnimations"]
    # Scale around the controller first. Move the tail to the right before passing
    # the rear edge of the front four cells so the unused corner stays clear.
    if name == COLD:
        stages = [(0, .5, (-8, 0, 0)), (21, .86, (-2.24, 0, 0)), (38, 1, REST)]
    else:
        stages = [(0, .32, (-5.12, 0, 10.88)), (17, .62, (6.08, 0, 6.08)),
                  (30, .92, (1.28, 0, 1.28)), (38, 1, REST)]

    def open_parts(nodes, root):
        for part in nodes:
            tag = part.name
            track = tracks.setdefault(tag, anim._track())
            keys = track["position"]
            start = tuple(keys[0]["delta"].values()) if keys else REST
            distance = np.array(part.pos) + start
            offsets = []
            for t, scale, shift in stages:
                offset = start + distance * (scale - 1)
                offsets.append(anim._offset(t, offset + shift if root else offset))
                if isinstance(part, Box):
                    track["shapeStretch"].append({"time": t, "delta": dict.fromkeys("xyz", scale),
                                                  "interpolationType": "linear"})
            track["position"] = offsets + keys[1:]
            open_parts(part.children, False)

    open_parts(model.nodes, True)
    down = copy.deepcopy(up)
    for track in down["nodeAnimations"].values():
        for field in ("position", "shapeStretch"):
            keys = track[field]
            if keys:
                track[field] = [dict(keys[-1], time=0)] + [
                    dict(k, time=RISE - k["time"]) for k in reversed(keys)
                ]
    return up, down


def needle_angle(t):
    return -22 + 29 * math.sin(t * math.pi / 30) + 6 * math.sin(t * math.pi / 10)


def running(model, name):
    spins = {"FanA": ("y", 3), "FanB": ("y", -3)} if name == COLD else {}
    strokes = {}
    if name == COLD:
        strokes = {f"Slat{i}": ((0, .65, 0), 1, i / 4) for i in range(4)}
    cycle = anim.machine({}, spins, frames=CYCLE, strokes=strokes)
    if name == TOWER:
        pointer = cycle["nodeAnimations"].setdefault("Pointer", anim._track())
        for t in range(0, CYCLE, 5):
            angle = needle_angle(t)
            pointer["orientation"].append({"time": t, "delta": dict(zip("xyzw", quat("z", angle))),
                                           "interpolationType": "linear"})
    slides = {n.name: (32 if name == COLD else -16, 16) for n, _, _ in model._boxes() if n.slides}
    cycle["nodeAnimations"].update(anim.sliding(slides, {}, frames=CYCLE)["nodeAnimations"])
    return cycle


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
    data.update(b.held_item(b.CIRCUITRY, key, full, miniature=True))
    save_png(b.render_icon(full, yaw=-33, pitch=24, margin=.04), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def save(label, model, checks=()):
    model.pack()
    assert len(list(model._walk())) <= 143
    b.write_report(label, model, RAMPS, checks)
    b.write_small_json(COMMON / BASE / f"{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / BASE / f"{label}.png")


def build_one(name):
    b._made[0] = 28200
    save(name + "_Base", Model(controller(name)))
    b._made[0] = 28200
    fit, contraction = fitting(name)
    save(name + "_Fit", fit, poses(contraction, (6, 13, 18, 29, 42, 52, 60)))
    b.save_animation("Processing/" + name + "_Fit", fit, contraction)

    b._made[0] = 28200
    full = machine(name)
    up, down = extension(name, full)
    # All parts retain the same relative pose under the uniform scale up to frame 38.
    save(name, full, poses(up, (38, 43, 50, 57, 65, 72, 83, 95, 110)))
    b.save_animation("Processing/" + name + "_Unfold", full, up)
    b.save_animation("Processing/" + name + "_Fold", full, down)

    b._made[0] = 28200
    lit = machine(name, live=True)
    cycle = running(lit, name)
    times = (3, 15, 25, 39, 47)
    checks = list(poses(cycle, times))
    if name == COLD:
        for time, pose in zip(times, checks):
            pose["FanA"] = quat("y", 9 * time)
            pose["FanB"] = quat("y", -9 * time)
    elif name == TOWER:
        for time, pose in zip(times, checks):
            pose["Pointer"] = quat("z", needle_angle(time))
    save(name + "_On", lit, checks)
    b.save_animation("Processing/" + name + "_On", lit, cycle)
    if name != COLD:
        for live, suffix in ((False, "_Stack"), (True, "_Stack_On")):
            b._made[0] = 28200
            stack = machine(name, live, stacked=True)
            if live:
                assert running(stack, name) == cycle
            save(name + suffix, stack, checks if live else ())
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
