"""Oil processing towers and cold stage. Run python tools/art/oil_processing.py."""

import json

import numpy as np

import build as b
from fluid_generators import poses
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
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
    """The same cabinet remains under the moving mechanism in every state."""
    dark, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    cold = name == COLD
    wall = housing()
    vent = b.vent_panel()
    case = {**teal, "*": wall, "left": vent, "right": vent, "back": vent, "top": socket(cold)}
    parts = [
        Box("Shell", (0, 17, 0), size=(30, 30, 30), paint=case),
        Box("Skid", (0, 2, 0), size=(32, 4, 32), paint=dark),
        Box("Sill", (0, 5, 0), size=(31, 2, 31), paint=teal),
        Box("Cuff", (0, 27, 0), size=(31, 4, 31), paint=teal),
        Box("Display", (0, 16, 15.5), size=(22, 16, 1), paint={**dark, "front": instrument(name, live)}),
    ]
    for x, z in b.CORNERS:
        parts.append(Box("Fastener", (x * 13, 28, z * 13), size=(6, 6, 6), paint=b.amber_cap()))
    for x in (-13, 13):
        parts.append(Box("Post", (x, 15.5, 15.5), size=(3, 19, 1), paint=b.metal(PEARL)))
    return parts


@b.painter
def glass(face, w, h, seed, cold, live):
    """Vertical glass pipes. The charge climbs one complete period under fixed reflections."""
    x, y = px.grid(w, h)
    y %= 16
    edge = np.minimum(x, w - 1 - x)
    color = TEAL if cold else AMBER
    dark = COBALT if cold else COPPER
    img = px.image(dark, 1 + live + px.tiles(x, y, seed))
    stripe = (x + 2 * y) % 16
    img[stripe < 3, :3] = color(1 + live)
    img[(stripe == 0) | (stripe == 1), :3] = color(2 + live)
    img[edge == 0, :3] = FRAME(0)
    img[x == 1, :3] = color(3 + live)
    for u, v in ((4, 6), (8, 3), (6, 12)):
        img[(x == u) & (y == v), :3] = color(4)
    return img


def charge(tag, at, size, cold, live):
    return Box(tag, at, size=size, paint=glass(cold, live), slides=16,
               shading="fullbright" if live else "standard")


def jacket(tag, live, high=False):
    """An insulated boiler with two sight glasses and braces round the four corners."""
    dark, teal, white = b.metal(FRAME), b.metal(DEEP_TEAL), b.metal(PEARL, 2)
    parts = [
        Box("Sole", (0, 2, 0), size=(28, 4, 28), paint=dark),
        Box("Boiler", (0, 16, 0), size=(22, 24, 22), paint={**teal, "left": b.vent_panel(), "right": b.vent_panel()}),
        Box("Rim", (0, 29, 0), size=(28, 2, 28), paint=white),
        Box("Seal", (0, 31, 0), size=(24, 2, 24), paint={**dark, "top": socket(False)}),
    ]
    brace = {**white, "*": housing()}
    for x, z in b.CORNERS:
        parts.append(Box("Stay", (11 * x, 16, 11 * z), size=(5, 24, 5), paint=brace))
    for side, z in (("In", -12), ("Out", 12)):
        parts.append(charge(tag + side, (0, 16, z), (14, 22, 2), False, live))
    if high:
        parts.append(Box(tag + "Band", (0, 16, 0), size=(29, 4, 29), paint=b.metal(COPPER, 3)))
    else:
        for y in (8, 24):
            parts.append(Box("Band", (0, y, 0), size=(29, 3, 29), paint=teal))
    return parts


def radiator():
    """Ribbed heat exchanger, with a service grille on the pipe side."""
    parts = [
        Box("Jacket", (0, 16, 0), size=(25, 30, 25), paint={**b.metal(PEARL), "*": housing()}),
        Box("Duct", (0, 16, 0), size=(26, 20, 26), paint=b.vent_panel()),
    ]
    rail, fin = b.metal(DEEP_TEAL), b.metal(FRAME, 2)
    for y in (2, 30):
        parts.append(Box("Rail", (0, y, 0), size=(29, 4, 29), paint=rail))
    for y in (8, 13, 18, 23):
        parts.append(Box("Fin", (0, y, 0), size=(28, 2, 28), paint=fin))
    return parts


def copper_coil():
    """A winding running around an enamel riser, broken by a dark union at each end."""
    parts = [
        Box("Body", (0, 16, 0), size=(21, 24, 21), paint=b.metal(DEEP_TEAL)),
        Box("Low", (0, 2, 0), size=(26, 4, 26), paint=b.metal(FRAME)),
        Box("High", (0, 30, 0), size=(26, 4, 26), paint={**b.metal(FRAME), "top": b.vent_panel()}),
    ]
    copper = b.metal(COPPER, 3)
    for y in (6, 11, 16, 21, 26):
        parts.append(Box("Loop", (0, y, 0), size=(25, 3, 25), paint=copper))
    for x in (-12.5, 12.5):
        parts.append(Box("Tie", (x, 16, 0), size=(3, 25, 5), paint=b.metal(PEARL, 2)))
    return parts


def column(tag, live):
    """Faceted distillation drum. Four glass pipes meet the copper end flanges."""
    parts = []
    for i, (lo, hi) in enumerate(((0, 5), (27, 30))):
        parts += sh.slab(f"Flange{i}", sh.rounded(28, 28, (3, 3, 3)), lo, hi, b.metal(PEARL))
    parts.append(Box("Gasket", (0, 31, 0), size=(21, 2, 21), paint={**b.metal(DEEP_TEAL), "top": socket(False)}))
    parts.append(Box("Drum", (0, 16, 0), size=(17, 22, 17), paint=b.metal(FRAME)))
    for side, angle in b.SIDE_TAGS:
        parts.append(Node("Upright", rot=quat("y", angle), children=[
            charge(tag + side, (0, 16, 11), (12, 22, 5), False, live),
            Box("Strut", (8, 16, 9), size=(4, 22, 4), paint=b.metal(DEEP_TEAL)),
        ]))
    for i, y in enumerate((6.5, 25.5)):
        parts.append(Box(f"Hoop{i}", (0, y, 0), size=(29, 3, 29), paint=b.metal(COPPER, 3)))
    return parts


def blower(live):
    """A four-bladed impeller running between a pair of cold traps."""
    bright = b.metal(TEAL if live else COBALT)
    blades = [
        Box("Spindle", (0, 0, 0), size=(5, 5, 4), paint=b.metal(DEEP_TEAL)),
        Box("Bolt", (0, 0, 2.5), size=(3, 3, 1), paint=b.amber_cap()),
    ]
    for side, angle in b.SIDE_TAGS:
        blades.append(Node("Blade" + side, rot=quat("z", angle), children=[
            Box("Scoop", (1, 5, 0), size=(6, 5, 2), paint=b.metal(PEARL, 3)),
            Box("Tip", (1.5, 8.5, 0), size=(5, 2, 2), paint=bright),
        ]))
    return Node("Blower", (0, 16, 12.5), children=blades)


def cooler(live):
    """Two blue cold traps with a front impeller, radiator fins and an external drive socket."""
    white, teal, dark = b.metal(PEARL, 2), b.metal(DEEP_TEAL), b.metal(FRAME)
    parts = [
        Box("Plinth", (0, 2, 0), size=(30, 4, 30), paint=dark),
        Box("Skirt", (0, 5, 0), size=(29, 2, 29), paint=teal),
        Box("Bed", (0, 16, -1), size=(23, 20, 21), paint={**dark, "back": b.vent_panel()}),
        Box("Grid", (0, 16, 10), size=(22, 20, 1), paint=b.vent_panel()),
        Box("Plate", (14, 16, 0), size=(4, 16, 16), paint={**teal, "right": drive()}),
        Box("Roof", (0, 27, 0), size=(29, 2, 28), paint=white),
        blower(live),
    ]
    for side, x in (("Port", -12), ("Starboard", 12)):
        parts.append(charge(side, (x, 16, 11), (5, 20, 6), True, live))
        parts.append(Box("Brace", (x, 16, -12), size=(5, 20, 5), paint=white))
        for y in (6, 26):
            parts.append(Box("Foot", (x, y, 11), size=(6, 3, 8), paint=teal))
        parts.append(charge(side + "Rail", (x, 29.5, 0), (5, 3, 22), True, live))
        for z in (-12, 12):
            parts.append(Box("Clamp", (x, 30, z), size=(6, 4, 5), paint=teal))
    parts.append(Box("Radiator", (0, 28.5, 0), size=(18, 1, 27), paint=dark))
    for i, z in enumerate(range(-12, 13, 4)):
        parts.append(Box(f"Louvre{i}", (0, 30, z), size=(17, 2, 2), paint=white))
    for x in (-10, 10):
        parts.append(charge("Evaporator" + str(x), (x, 16, -11), (7, 19, 5), True, live))
    return parts


def module(name, x, y, z, live):
    if name == COLD:
        return cooler(live)
    if z == 0:
        if x == 0:
            return column("Glass", live)
        if name == CHAMBER or y == 0:
            return jacket("Primary", live, high=True)
        return copper_coil()
    if z == -1 and x == 0:
        return copper_coil() if y or name == CHAMBER else radiator()
    if z == -2 and x == 0:
        return radiator()
    if z == -2 and (name == CHAMBER or y):
        return column("Rear", live)
    if z == -1 and (name == CHAMBER or y):
        return jacket("Middle", live, high=True)
    return radiator() if z == -1 else jacket("Back", live)


def machine(name, live=False):
    parts = controller(name, live)
    for i, (x, y, z) in enumerate(positions(name)):
        cell = module(name, x, y, z, live)
        for j, part in enumerate(cell):
            if isinstance(part, Box) and part.pos[1] + part.size[1] / 2 == 32:
                part.name = f"Lock{i}_{j}"
        # Feed each branch from the preceding vessel. Keep pipes inside the occupied plan.
        if z:
            cell.append(Box(f"Pipe{i}", (0, 6.87, 16), size=(8, 4, 12), paint=b.metal(DEEP_TEAL)))
        elif x:
            cell.append(Box(f"Pipe{i}", (-16, 6.87, 0), size=(12, 4, 8), paint=b.metal(FRAME)))
        parts.append(Node(f"Unit{i}", (32 * x, 32 * y, 32 * z), children=cell))
    return Model(parts)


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
    """Slide across the front before extending to the rear, keeping the corner clear."""
    moves = {}
    for i, (x, y, z) in enumerate(positions(name)):
        d = .046 * (i + 1)
        stowed = (-32 * x - d, -32 * y + d, -32 * z + d)
        across = (-d, -32 * y + d, -32 * z + d)
        back = (-d, -32 * y + d, d)
        steps = [(3, 32, stowed, across), (36, 68, across, back)]
        if y:
            steps.append((72, 104, back, (-d, d, d), "line"))
        steps.append((106, 116, steps[-1][3], REST))
        moves[f"Unit{i}"] = [(4, 68, stowed, across, "line"), (72, 92, across, REST)] if name == COLD else steps
        if x or z:
            park = (0, 0, -10) if z else (10, 0, 0)
            moves[f"Pipe{i}"] = [(97 if y else 68, 115 if y else 93, park, REST)]
    # Lids clear the cabinet while stowed, then seat against the next level.
    for part, _, _ in model._walk():
        if part.name.startswith("Lock"):
            moves[part.name] = [(106, 116, (0, -.48, 0), REST)]
    if name == COLD:
        moves["Blower"] = [(69, 110, (0, 0, -5.55), REST)]
        moves["Plate"] = [(61, 100, (-2.23, 0, 0), REST)]
        for i in range(7):
            moves[f"Louvre{i}"] = [(55 + i * 5, 85 + i * 5, (0, -3.2, 0), REST)]
    up = motion(moves, RISE)
    down = motion(moves, RISE)
    for track in down["nodeAnimations"].values():
        keys = track["position"]
        track["position"] = [dict(keys[-1], time=0)] + [
            dict(k, time=RISE - k["time"]) for k in reversed(keys[1:])
        ]
    return up, down


def running(model, name):
    """The sight glasses fill while the pressure bands cycle, or the cold fan spins."""
    spins, strokes = {}, {}
    if name == COLD:
        spins["Blower"] = ("z", -3)
    else:
        strokes["PrimaryBand"] = ((0, 5, 0), 2, 0)
        strokes["MiddleBand"] = ((0, -4, 0), 2, 0)
    cycle = anim.machine({}, spins, frames=CYCLE, strokes=strokes)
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
    save(name, full, poses(up, (0, 16, 30, 43, 57, 72, 83, 95, 110)))
    b.save_animation("Processing/" + name + "_Unfold", full, up)
    b.save_animation("Processing/" + name + "_Fold", full, down)

    b._made[0] = 28200
    lit = machine(name, live=True)
    cycle = running(lit, name)
    times = (3, 15, 25, 39, 47)
    checks = list(poses(cycle, times))
    if name == COLD:
        for time, pose in zip(times, checks):
            pose["Blower"] = quat("z", -9 * time)
    save(name + "_On", lit, checks)
    b.save_animation("Processing/" + name + "_On", lit, cycle)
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
