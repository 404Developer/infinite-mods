"""Workshop transmission, drone freight and structural duct fittings."""

import copy

import numpy as np

import build as b
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from oil_processing import carry, check_motion, corner_bar, rounded, snapshot
from steam_devices import FIT, RISE, REST, identify


ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
BASE = "Blocks/Infinite/Circuitry/Transmission/"
CARRY = "Items/Infinite/Circuitry/Transmission/"
RAMPS = px.CIRCUITRY + (TEAL, COPPER)
POLE, TERMINAL = "Transmission_Pole", "Transmission_Terminal"
TOOL, STATION = "Link_Tool", "Drone_Station"
LAYERS = {POLE: [["F*F"]], STATION: [["FFF", "FFF", "F*F"], ["   ", "  F", "FF "]]}
SPANS = (1, 2, 4, 8, 16, 32, 64)
FACES = ("Down", "Up", "North", "South", "West", "East")
CORNERS = (9, 5, 3, 1)
JAW_TRAVEL = 17
STORED, HOVER = (0, -25.6, 0), (0, 4.6, 0)
ROTOR_CENTRES = [(16 * x, 10, 14 * z) for x, z in b.CORNERS]
SEED = 49700


def pack(label, model):
    model.pack()
    assert len(list(model._walk())) <= 143, label
    b.write_report(label, model, RAMPS)


def save(label, model):
    pack(label, model)
    b.write_small_json(COMMON / f"{BASE}{label}.blockymodel", model.to_json())
    save_png(model.texture, COMMON / f"{BASE}{label}.png")


def animation(label, model, motion, times):
    check_motion(label, model, motion, times)
    b.save_animation("Transmission/" + label, model, motion)


def look(label, motion=None, loop=False, color=None):
    data = {"CustomModel": BASE + label + ".blockymodel",
            "CustomModelTexture": [{"Texture": BASE + label + ".png", "Weight": 1}]}
    if motion:
        data.update(CustomModelAnimation=BASE + motion + ".blockyanim", Looping=loop)
    if color:
        data["Light"] = {"Color": color}
    return data


def hitbox(name, bounds):
    key = "Circuitry_" + name
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
    return key


def publish(name, data, model, yaw=-36, pitch=27, miniature=False):
    key = "Circuitry_" + name
    if name == STATION:
        data.update(carry(name, model))
    else:
        data.update(b.held_item(ROOT, key, model, miniature=miniature, center_height=miniature))
    save_png(b.render_icon(model, yaw=yaw, pitch=pitch, margin=.04), COMMON / data["Icon"])
    write_json(ITEMS / (key + ".json"), data)


def display(name, source, model):
    """Stationary entity items, with origins on the moving joints, never loose cargo."""
    pack(name, model)
    path = CARRY + name
    b.write_small_json(COMMON / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (path + ".png"))
    write_json(ITEMS / f"Circuitry_{name}.json", {
        "TranslationProperties": {"Name": f"circuitry.items.Circuitry_{source}.name"},
        "Icon": f"Icons/ItemsGenerated/Circuitry_{source}.png",
        "Variant": True, "Model": path + ".blockymodel", "Texture": path + ".png",
        "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
    })


@b.painter
def lens(face, w, h, seed, ramp):
    """Prismatic safety glass, with a bright cut along the top edge."""
    x, y = px.grid(w, h)
    tone = np.where((x + y) % 8 < 2, 3, 2)
    tone[(y == h - 1) & (y != 0)] = 1
    tone[(y == 0) | (x == 1)] = 3
    tone[(y == 0) & (x == 1)] = 4
    return px.image(ramp, tone)


def light(tag, pos, size, ramp):
    return Box(tag, pos, size=size, paint=lens(ramp) if ramp else b.metal(DEEP_TEAL, 0),
               shading="fullbright" if ramp else "standard")


@b.painter
def monitor(face, w, h, seed, ramp):
    """Route display. Two luminous pins and a stepped flight path on dark glass."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 1, 1, 4, 3)
    px.rect(img, VIOLET, 0, 2, 2, w - 3, h - 3)
    for x in range(3, w - 3):
        y = max(3, h - 4 - (x - 3) // 2)
        px.put(img, VIOLET, 2, x, y)
        if x in (3, w - 4):
            px.rect(img, ramp or PEARL, 3, x - 1, y - 1, x, y)
    return img


@b.painter
def conductor(face, w, h, seed):
    """A continuous graphite jacket. Copper ferrules mark each splice in the line."""
    u, v = px.grid(w, h)
    s, r = (u, v) if w > h else (v, u)
    img = px.image(FRAME, np.where(r == 0, 3, np.where(r == 1, 1, 0)))
    img[(s == 1) | (s == 2), :3] = DEEP_TEAL.map(3 - r)[(s == 1) | (s == 2)]
    img[s == 0, :3] = COPPER.map(3 - r)[s == 0]
    return img


def zipline():
    """Paired rollers and an insulated grip. The native passenger pivot is at the rider's feet."""
    b._made[0] = SEED + 39
    parts = [Box("Grip", (0, 61, 0), size=(23, 2, 3), paint=b.metal(DEEP_TEAL)),
             Box("Bridge", (0, 72, 0), size=(9, 2, 13), paint=b.metal(PEARL))]
    for side in (-1, 1):
        parts.extend([
            Box("Jaw", (side * 3.5, 66, 0), size=(2, 10, 12), paint=b.metal(AMBER)),
            Box("Roller", (0, 70, 4 * side), size=(5, 2, 3), paint=b.metal(FRAME)),
            Box("End", (side * 10, 61, 0), size=(2, 4, 5), paint=b.metal(AMBER)),
        ])
    display("Zipline_Handle", POLE, Model(parts))


def spans():
    """Share a one-block UV strip along Z, without stretching it across a long span."""
    paint = {"*": conductor(), "front": b.plain(FRAME, 1), "back": b.plain(FRAME, 1)}
    for length in SPANS:
        parts = [Box(f"Line{i}", (0, 0, (i + .5 - length / 2) * 32), size=(3.2, 3.2, 32),
                     paint=paint) for i in range(length)]
        display("Transmission_Span_" + str(length), POLE, Model(parts))


@b.painter
def grip(face, w, h, seed):
    x, y = px.grid(w, h)
    return px.image(FRAME, np.where(x % 3 == 0, 0, np.where((y == 0) | (x % 3 == 1), 3, 1)))


def linker():
    """A handheld terminal with open binding jaws, a ceramic insulator and a route display."""
    dark, trim, copper = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.metal(COPPER)
    parts = [
        Box("Bumper", (-11, 0, 0), size=(2, 6, 6), paint=trim),
        Box("Grip", (-4, 0, 0), size=(12, 5, 5), paint=grip()),
        Box("Collar", (2, 0, 0), size=(2, 7, 7), paint=b.metal(AMBER)),
        Box("Housing", (7, 0, 0), size=(8, 11, 7), paint=b.enamel()),
        Box("Guard", (7, 0, 0), size=(6, 12, 8), paint=trim),
        Box("Glass", (7, 0, 0), size=(7, 10, 9),
            paint={**dark, "front": monitor(EMERALD), "back": monitor(EMERALD)}),
        Box("Neck", (12, 0, 0), size=(2, 9, 6), paint=dark),
        Box("Contact", (13.5, 0, 0), size=(1, 5, 4), paint=copper),
        light("Finder", (14.5, 0, 0), (1, 3, 3), EMERALD),
    ]
    for s in (-1, 1):
        parts.extend([
            Box("Jaw", (15, s * 4.5, 0), size=(4, 3, 5), paint=b.metal(PEARL, 2)),
            Box("Point", (18, s * 4, 0), size=(2, 4, 4), paint=b.metal(AMBER)),
            Box("Probe", (19.5, s * 3, 0), size=(1, 2, 3), paint=copper),
            light("Indicator", (7, s * 6.5, 0), (4, 1, 3), TEAL),
        ])
    head = Node("Locator", (0, -22, 0), (-.5, -.5, .5, .5), parts)
    held = Node("Origin_Item", (0, -30.41, 7.78), (-.383, 0, 0, .924), [head])
    origin = Node("Origin_Projectile", (0, 49, 16), (.383, 0, 0, .924), [held])
    tool = identify(Model([Node("R-Attachment", (0, 13, 0), children=[origin])], fmt="character"))
    pack(TOOL, tool)
    data = storage.template("Machine_Frame", TOOL, 1, [
        ("Circuitry_Processor", 3), ("Circuitry_Plastic", 1),
        ("Circuitry_Ingot_Electrum", 1), ("Circuitry_Ingot_Steel", 2)])
    del data["BlockType"]
    data.update(Categories=["Infinite.Tools"], MaxStack=1, PlayerAnimationsId="Item",
                Interactions={"Primary": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryLinkMark"}]},
                              "Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryLink"}]}},
                Model=CARRY + TOOL + ".blockymodel", Texture=CARRY + TOOL + ".png")
    data["IconProperties"].update(Scale=.8, Translation=[0, -4])
    data["Recipe"]["BenchRequirement"][0]["Categories"] = ["Workbench_Tools"]
    b.write_small_json(COMMON / data["Model"], tool.to_json())
    save_png(tool.texture, COMMON / data["Texture"])
    icon = b.render_icon(tool, yaw=-90, pitch=0, model_rotation=b.tilt("x", -40), margin=.04)
    save_png(icon, COMMON / data["Icon"])
    write_json(ITEMS / "Circuitry_Link_Tool.json", data)


@b.painter
def blade(face, w, h, seed):
    """White leading edge, amber tips and a graphite trailing edge on a thin airfoil."""
    x, y = px.grid(w, h)
    edge = np.minimum(x, w - 1 - x)
    tone = np.where(y == 0, 4, np.where(y == 1, 2, 1))
    img = px.image(FRAME, tone)
    img[edge < 2, :3] = AMBER.map(3 - y)[edge < 2]
    img[(edge == 2) & (y == 0), :3] = PEARL(4)
    return img


@b.painter
def visor(face, w, h, seed):
    """Two short navigation lamps under a continuous dark windshield."""
    x, y = px.grid(w, h)
    d = np.minimum(x, w - 1 - x)
    img = px.image(FRAME, np.where(y == 0, 2, 0))
    img[(d >= 2) & (d <= 4) & (y == 1), :3] = TEAL(3)
    img[(d == 3) & (y == 2), :3] = TEAL(2)
    return img


def rotor():
    """Centre of rotation exactly at the cap of the motor shaft."""
    foil = blade()
    return [
        Box("Airfoil", REST, size=(20, 1, 3), paint={**b.metal(FRAME, 1), "top": foil, "bottom": foil,
                                                      "front": foil, "back": foil}),
        Box("Boss", REST, size=(4, 2, 4), paint=b.metal(DEEP_TEAL)),
        Box("Nut", (0, 1.5, 0), size=(2, 1, 2), paint=b.metal(AMBER)),
    ]


def drone(docked=False):
    """Pearl quadcopter. Two open skids leave a clear sling below the body."""
    dark, white, teal = b.metal(FRAME, 1), b.metal(PEARL, 2), b.metal(DEEP_TEAL)
    parts = [
        *rounded("Keel", 0, 0, 18, 21, 2, 4, dark, (3, 1)),
        *rounded("Hull", 0, 0, 16, 22, 4, 8, white, (3, 1)),
        *rounded("Canopy", 0, 0, 13, 16, 8, 10, teal, (2,)),
        light("FlightCell", (0, 10.5, -1), (6, 1, 10), EMERALD),
        Box("Windscreen", (0, 6, 10.5), size=(13, 4.2, 4), paint={**dark, "front": visor()},
            shading="fullbright"),
        Box("Grille", (0, 6, -11), size=(10, 3, 2), paint=b.vent_panel()),
    ]
    for sign in (-1, 1):
        parts += [
            Box("Brace", (sign * 9, -1.5, 0), size=(3, 9, 12), paint=b.metal(AMBER)),
            Box("Skid", (sign * 9, -7, 0), size=(4, 2, 21), paint=dark),
            Box("Pad", (sign * 9, -5.5, 8), size=(3, 1, 4), paint=white),
            Box("Socket", (sign * 9, 3.34, 0), size=(4, 3, 14), paint=teal),
            Box("Loop", (sign * 10.75, -1, 0), size=(1, 4, 7), paint=dark),
        ]
    for i, (x, y, z) in enumerate(ROTOR_CENTRES):
        sx, sz = np.sign(x), np.sign(z)
        parts += [
            Box("Boom", (sx * 11, 5, sz * 9), rot=quat("y", -45 * sx * sz),
                size=(14, 3, 4), paint=teal),
            Box("Pod", (x, 5.5, z), size=(7, 5, 7), paint=white),
            Box("Spindle", (x, 8.5, z), size=(5, 1, 5), paint=dark),
            light("Nav", (x, 2.5, z), (4, 1, 4), TEAL if z > 0 else AMBER),
        ]
        if docked:
            parts.append(Node(f"Rotor{i}", (x, y, z), children=rotor()))
    return Node("Drone", (0, 40, -32) if docked else REST, children=parts)


def flight():
    display("Cargo_Drone", STATION, identify(Model([drone()])))
    display("Drone_Rotor", STATION, Model(rotor()))


@b.spatial
def landing(face, w, h, where, seed, ramp):
    """Register all four shutter leaves with the fixed marks on the rim."""
    x, z = where[..., 0], where[..., 2] + 32
    a, c = np.abs(x), np.abs(z)
    r = np.sqrt(a * a + c * c)
    large, small = np.maximum(a, c), np.minimum(a, c)
    grain = px.tiles(x, z, seed, tw=4, th=2, p=.29)
    img = px.image(FRAME, 2 + grain)
    # Four removable plates under the lift. Dark gaskets face the sliding doors.
    img[large < 30, :3] = DEEP_TEAL.map(1 + grain)[large < 30]
    img[small < 1, :3] = FRAME(0)
    img[(a < 13) & (c < 13), :3] = FRAME.map(1 + grain)[(a < 13) & (c < 13)]
    img[(a > 6) & (a < 12) & (c < 12), :3] = FRAME(0)
    img[(a > 8) & (a < 10) & (c < 10), :3] = AMBER(2)
    # Concentric beacons broken at the guide tracks and each diagonal expansion joint.
    for low, high, metal in ((14, 16, AMBER), (18, 21, ramp), (24, 28, PEARL), (29, 30, DEEP_TEAL)):
        arc = (r >= low) & (r < high) & (small > 4) & (large - small > 1.5)
        tones = np.where(r < low + .9, 4, np.where(r >= high - 1, 1, 2))
        img[arc, :3] = metal.map(tones)[arc]
    track = (large < 37) & (large > 13) & (small < 4)
    img[track, :3] = FRAME(0)
    img[track & (small > 3), :3] = PEARL(1)
    img[track & (large > 17) & (large < 33) & ((large + small) % 6 < 2), :3] = ramp(3)
    for j in (32, 40):
        edge = (large >= j) & (large < j + 1)
        img[edge, :3] = DEEP_TEAL(3) if j == 32 else FRAME(0)
    img[(large > 34) & (large < 38) & (small > 6) & (small < 19) & (small % 3 < 2), :3] = FRAME(0)
    img[(large > 40) & (large < 42) & (small < 23), :3] = PEARL(2)
    for u, v in ((30, 30), (30, 7), (39, 21), (39, 30)):
        pin = (abs(large - max(u, v)) < 1) & (abs(small - min(u, v)) < 1)
        img[pin, :3] = FRAME(0)
        img[pin & (z % 2 < 1), :3] = PEARL(1)
    # Rubber gaskets and brass alignment pins on the sliding edges.
    lip = ((a < 1) | (abs(a - 14) < 1) | (a > 27)) & (a < 28) & (c < 27)
    img[lip | ((a < 28) & (c > 26) & (c < 27)), :3] = FRAME(0)
    img[lip & (c > 20) & (c < 23), :3] = AMBER(3)
    return img


@b.spatial
def cradle(face, w, h, where, seed):
    """Rubber recess, stepped skid guides and contact pads at the bottom of the lift."""
    x, z = abs(where[..., 0]), abs(where[..., 2] + 32)
    img = px.image(FRAME, 1 + px.tiles(x, z, seed, tw=3, th=4, p=.18))
    well = (x < 28) & (z < 27)
    img[well, :3] = FRAME(0)
    img[well & ((x > 24) | (z > 23)), :3] = DEEP_TEAL(1)
    img[well & (x > 23) & (z % 7 < 2), :3] = TEAL(2)
    img[well & (z > 22) & (x % 7 < 3), :3] = AMBER(2)
    img[(x > 5) & (x < 13) & (z < 15), :3] = FRAME(2)
    img[(x > 6) & (x < 12) & (z < 13), :3] = DEEP_TEAL(0)
    img[(x > 7) & (x < 11) & (z > 6) & (z < 10), :3] = COPPER(3)
    img[(x < 4) & (z < 10) & (z % 3 < 1), :3] = FRAME(1)
    return img


@b.painter
def service(face, w, h, seed):
    """A deep cable socket flanked by recessed cooling slots."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 1, 0, 3, 4)
    for x in (2, w - 12):
        px.vent(img, FRAME, x, 2, x + 9, h - 3)
    u = w // 2
    px.rect(img, DEEP_TEAL, 2, u - 8, 1, u + 7, 16)
    px.rect(img, FRAME, 1, u - 7, 2, u + 6, 15)
    px.rect(img, AMBER, 2, u - 5, 4, u + 4, 13)
    px.rect(img, AMBER, 4, u - 5, 4, u + 4, 4)
    px.rect(img, FRAME, 0, u - 3, 6, u + 2, 11)
    px.rect(img, COPPER, 2, u - 2, 7, u + 1, 10)
    return img


def surround(tag, width, steps, slot, low, high, paint):
    """Pierce the casting through to the bay, widening the track between the wall and roof."""
    mask = sh.rounded(width, width, steps)
    mid = width // 2
    x, z = slot
    mask[mid - x:mid + x, mid - z:mid + z] = False
    return sh.slab(tag, mask, low, high, paint, centre=(0, -32), bottom=tag != "Wall")


def platform():
    """The lower casting stays assembled from the last frame of fitting to the end of folding."""
    dark = b.metal(FRAME, 1)
    parts = [
        *rounded("Skirt", 0, -32, 94, 94, 0, 5, {**dark, "top": cradle()}, CORNERS),
        *surround("Wall", 88, (7, 4, 2), (28, 27), 5, 25, b.enamel()),
    ]
    for x, z in b.CORNERS:
        parts.append(Box("Buffer", (40.25 * x, 15, -32 + 40.25 * z), rot=quat("y", x * z * 45),
                         size=(12, 19.8, 6), paint={**dark, "*": corner_bar()}))
    for side, angle in b.SIDE_TAGS:
        center = (0, 15, -32) + b.tilt("y", angle) @ np.array((0, 0, 45))
        parts.append(Box("Socket" + side, tuple(center), rot=quat("y", angle),
                         size=(44, 18, 2), paint={**dark, "front": service()}))
    return Node("Platform", children=parts)


@b.painter
def ribbon(face, w, h, seed, linked):
    """Paired light bars with inward chevrons, separated by a black keeper."""
    x, y = px.grid(w, h)
    dist = abs(x - (w - 1) / 2)
    img = px.image(EMERALD if linked else DEEP_TEAL, np.where(y == 0, 4, 2) if linked else (y == 0))
    img[(dist < 1) | (dist > 29) | ((dist - abs(y - 1.5)) % 12 == 10), :3] = FRAME(0)
    return img


def station(state="Built"):
    # Consume one painter seed per lamp in both states, keeping all surrounding paint fixed.
    def lamp(tag, pos, size, ramp):
        if ramp:
            return light(tag, pos, size, ramp)
        return Box(tag, pos, size=size, paint=b.metal_side(DEEP_TEAL, 0, 1, 0))

    base = platform()
    linked = state not in ("Built", "Retrieving")
    parked = state in ("Built", "Stowing", "Retrieving")
    signal = EMERALD if linked else None
    beacon = {"Working": TEAL, "Paused": AMBER, "Full": AMBER}.get(state, signal)
    dark, white, trim = b.metal(FRAME, 1), b.enamel(), b.metal(DEEP_TEAL)
    surface = {**dark, "top": landing(beacon or DEEP_TEAL)}
    deck = [
        *surround("Seal", 92, (7, 3), (43, 28), 25, 30, trim),
        *surround("Platen", 94, CORNERS, (28, 27), 30, 32, surface),
    ]
    for side, sign in enumerate((-1, 1)):
        for leaf, x in (("Inner", 7), ("Outer", 21)):
            deck.append(Box(leaf + str(side), (sign * x, 31.5, -32), size=(14, 1, 54), paint=surface))
    for sx, sz in b.CORNERS:
        deck.append(Box("Lock", (sx * 39, 29.5, -32 + sz * 39), size=(8, 6, 8), paint=b.amber_cap()))
    for side, angle in b.SIDE_TAGS:
        center = (0, 27.5, -32) + b.tilt("y", angle) @ np.array((0, 0, 46.5))
        deck.append(Box("Link" + side, tuple(center), rot=quat("y", angle), size=(60, 4, 1),
                        paint=ribbon(linked), shading="fullbright" if linked else "standard"))
    top = [Node("Deck", children=deck)]
    for i, (x, z) in enumerate(((-34, 4), (36, -42))):
        # The dark spindle carries the cap even when the warning light is blinking.
        top.extend([
            Box("Plinth", (x, 34, z), size=(13, 4, 13), paint=trim),
            Box("Jacket", (x, 40, z), size=(9, 8, 9), paint=white),
            Box("Rail", (x, 50.5, z), size=(6, 22, 6), paint=dark),
            Box(f"Lantern{i}", (x, 51, z), size=(12, 4, 12), paint=trim),
            lamp(f"Beacon{i}", (x, 57, z), (10, 8, 10), beacon),
            Box(f"Bonnet{i}", (x, 62, z), size=(12, 2, 12), paint=white),
        ])
    top.append(Node("Navigator", children=[
        Box("Counter", (0, 33.5, 6), size=(23, 3, 14), paint=trim),
        Box("Console", (0, 38, 5), size=(20, 7, 10), paint=white),
        Box("Radar", (0, 39, 11), rot=quat("x", -23), size=(16, 9, 2),
            paint={**dark, "front": monitor(beacon)}, shading="fullbright"),
        Box("Brow", (0, 42, 4.5), size=(22, 2, 11), paint=dark),
        lamp("Panel", (0, 43.5, 5), (16, 1, 6), signal),
    ]))
    for side, sign in enumerate((-1, 1)):
        reach = 0 if parked else JAW_TRAVEL
        top += [
            Box(f"Clamp{side}", (sign * (20 + reach), 33, -32), size=(17, 2, 5), paint=b.amber_cap()),
            lamp(f"Guide{side}", (sign * (15 + reach), 34.5, -32), (5, 1, 4), beacon),
        ]
    if parked:
        top.append(drone(True))
    elif state in ("Working", "Receiving"):
        for i, (sx, sz) in enumerate(b.CORNERS):
            for j, distance in enumerate((29, 34, 39)):
                top.append(light(f"Approach{i}_{j}", (sx * 19, 32.5, -32 + sz * distance),
                                 (7, 1, 3), beacon))
    return identify(Model([base, *top]))


@b.painter
def coils(face, w, h, seed):
    """Bright wire with a one-texel shadow between windings."""
    x, y = px.grid(w, h)
    return px.image(COPPER, np.where(y % 3 == 2, 0, np.where((x + y) % 4 < 2, 3, 2)))


def terminal_post(i, x, ramp):
    """Stacked insulator skirts under a split copper lug. Wire exits at y=27.2."""
    teal, porcelain, copper = b.metal(DEEP_TEAL), b.metal(PEARL, 2), b.metal(COPPER, 3)
    parts = [
        *rounded("Saddle", 0, 0, 17, 18, 10, 13, teal, (3,)),
        Box("Coil", (0, 17.93, 0), size=(10, 11, 10), paint=coils()),
        Box("Gasket", (0, 23, 0), size=(11, 2, 11), paint=b.metal(FRAME, 1)),
        *rounded("Tap", 0, 0, 9, 9, 24, 30, copper, (1,)),
        Box("Cap", (0, 30.5, 0), size=(11, 1, 11), paint=teal),
        light(f"Crown{i}", (0, 31.5, 0), (7, 1, 7), ramp),
    ]
    # A small lip keeps the sliding skirts just inside the saddle during extension.
    for p in parts:
        if p.name.startswith("Saddle"):
            p.size = (*p.size[:2], p.size[2] + .18)
    for j, y in enumerate((14, 17, 20)):
        parts += rounded("Skirt", 0, 0, 16 - 2 * j, 16 - 2 * j, y, y + 2, porcelain, (2,) if j != 1 else ())
    band = []
    for s in (-1, 1):
        band += [
            Box("Jaw", (s * 5.17, 26.5, 0), size=(2, 5, 5), paint=b.amber_cap()),
            light("Contact", (0, 24.5, s * 5.14), (6, 1, 2), ramp),
        ]
    parts.extend(band)
    return Node(f"Insulator{i}", (x, 0, 0), children=parts)


def dial(name, pos, ramp, radius):
    """A contact wheel with four sliding brushes travelling on a commutator."""
    parts = []
    for i, (x, z) in enumerate(b.CORNERS):
        angle = quat("y", 45 * x * z)
        center = (radius * x, 0, radius * z)
        cap = light(f"Trace{i}", (center[0], 1.5, center[2]), (4, 1, 2), ramp)
        cap.rot = angle
        parts.extend([Box("Brush", center, rot=angle, size=(7, 2, 3), paint=b.metal(DEEP_TEAL)), cap])
    return Node(name, pos, children=parts)


def power(terminal=False, state="Built"):
    """Low arched crossarm on a three-block base or a single cable termination."""
    dark, white, teal = b.metal(FRAME, 1), b.enamel(), b.metal(DEEP_TEAL)
    ramp = {"Built": None, "Working": EMERALD, "Linked": TEAL, "Paused": AMBER}[state]
    if terminal:
        parts = [
            *rounded("Sole", 0, 0, 30, 30, 0, 3, dark, (6, 4, 3, 2, 1, 1)),
            *rounded("Wall", 0, 0, 28, 28, 3, 8, white, (5, 3, 2, 1, 1)),
            *rounded("Ring", 0, 0, 30, 30, 8, 10, dark, (6, 4, 3, 2, 1, 1)),
            Box("Window", (0, 5.5, 14), size=(14, 5, 2), paint=teal),
            light("Bar", (0, 5.5, 15.5), (10, 3, 1), ramp),
            terminal_post(0, 0, ramp),
            dial("Brushes", (0, 11, 0), ramp, 9.5),
        ]
        for x, z in b.CORNERS:
            parts.append(Box("Brace", (x * 11, 5.5, z * 11), size=(5, 5, 5), paint=b.amber_cap()))
        return identify(Model(parts))
    base = [
        *rounded("Bed", 0, 0, 92, 22, 0, 3, dark, (4, 2)),
        *rounded("Foot", 0, 0, 32, 30, 1, 4, teal, (3, 1)),
        *rounded("Cabinet", 0, 0, 28, 28, 4, 13, white, (3, 1)),
        *rounded("Girdle", 0, 0, 31, 29, 13, 15, dark, (3, 1)),
        Box("Window", (0, 8.5, 14.5), size=(16, 8, 1), paint=monitor(ramp), shading="fullbright"),
        Box("Exhaust", (0, 8.5, -14.5), size=(16, 8, 1), paint=b.vent_panel()),
    ]
    moving = []
    for i, side in enumerate((-1, 1)):
        x = side * 32
        base.extend([
            *rounded("Seat", x, 0, 22, 19, 3, 6, teal, (3,)),
            Box("Strut", (x, 7, 0), size=(14.2, 4, 13), paint=coils()),
            Box("Bolt", (side * 42, 4, 0), size=(5, 3, 9), paint=b.amber_cap()),
        ])
        arm = [
            *rounded("Yoke", x, 0, 25, 22, 7, 10, white, (3, 1)),
            Box("Bridge", (side * 18, 10, 0), size=(14, 5, 11), paint=dark),
            Box("Plate", (side * 18.5, 13, 0), size=(12, 2, 8), paint=b.metal(PEARL)),
            Box("Stud", (side * 21, 14.5, 0), size=(5, 1, 6), paint=b.metal(AMBER)),
        ]
        for s in (-1, 1):
            arm += [
                Box("Bus", (side * 20.75, 9, s * 7), size=(17, 3, 3), paint=b.metal(COPPER)),
                Box("Truss", (side * 20, 6.5, s * 6), rot=quat("z", 20 * side),
                    size=(15, 3, 3), paint=teal),
            ]
        moving += [Node(f"Arm{i}", children=arm), terminal_post(i, x, ramp)]
    rotor = dial("Brushes", (0, 16, 0), ramp, 8.5)
    tower = [
        *rounded("Bearing", 0, 0, 16, 16, 15, 18, teal, (2,)),
        *rounded("Windings", 0, 0, 12, 12, 18, 26, coils(), (2,)),
        *rounded("Cap", 0, 0, 17, 17, 26, 29, white, (3, 1)),
        *rounded("Lid", 0, 0, 13, 13, 29, 31, dark, (2,)),
        light("Heart", (0, 31.5, 0), (8, 1, 8), ramp),
    ]
    for x, z in b.CORNERS:
        tower.append(Box("Post", (x * 6, 22, z * 6), size=(4, 8, 4), paint=dark))
    for i, (x, z) in enumerate(((0, 1), (0, -1), (1, 0), (-1, 0))):
        tower += [
            Box("CoilGlass", (7 * x, 22, 7 * z), size=(3 if x else 6, 8, 6 if x else 3), paint=teal),
            light(f"Signal{i}", (9 * x, 22, 9 * z), (1 if x else 4, 6, 4 if x else 1), ramp),
        ]
    return identify(Model([Node("Platform", children=base), *moving, rotor, Node("Tower", children=tower)]))

def controller(name):
    """A workshop case with two contacts or the alignment mark of the full deck."""
    dark, teal = b.metal(FRAME, 1), b.metal(DEEP_TEAL)
    parts = [
        *rounded("Sill", 0, 0, 30, 30, 0, 3, dark, (3,)),
        Box("Liner", (0, 9, 0), size=(26, 12, 26), paint=teal),
        *rounded("Cabin", 0, 0, 28, 28, 14, 25, b.enamel(), (2,)),
        *rounded("Cover", 0, 0, 30, 30, 25, 29, dark, (3,)),
        Box("Route", (0, 19.5, 14.5), size=(16, 9, 1), paint=monitor(TEAL), shading="fullbright"),
    ]
    for sx, sz in b.CORNERS:
        parts.append(Box("Leg", (sx * 12.5, 19.61, sz * 12.5), size=(4, 11, 4),
                         paint={**dark, "*": corner_bar()}))
    if name == STATION:
        parts.append(Box("Pad", (0, 30.5, 0), size=(21, 3, 21), paint={**teal, "top": pad_mark()}))
    else:
        for x in (-7, 7):
            parts += [
                Box("Coil", (x, 30, 0), size=(9, 2, 12), paint=coils()),
                Box("Tip", (x, 31.5, 0), size=(6, 1, 8), paint=b.amber_cap()),
            ]
    return identify(Model(parts))


@b.painter
def pad_mark(face, w, h, seed):
    x, y = px.grid(w, h)
    a, c = abs(x + .5 - w / 2), abs(y + .5 - h / 2)
    r = a * a + c * c
    img = px.image(FRAME, 1 + px.tiles(x, y, seed))
    img[(r > 42) & (r < 70) & (np.minimum(a, c) > 1), :3] = PEARL(3)
    img[(a < 2) & (c < 2), :3] = EMERALD(3)
    img[(a < 1) ^ (c < 1), :3] = AMBER(2)
    return img


def site(name):
    """The same back-to-front grid used by the assembly controller."""
    grid = LAYERS[name]
    cx, cz = next((row.index("*"), z) for z, row in enumerate(grid[0]) if "*" in row)
    for y, layer in enumerate(grid):
        for z, row in enumerate(layer):
            for x, tile in enumerate(row):
                if tile == "F":
                    yield (x - cx, y, z - cz)


def housing(name, full):
    platform = copy.deepcopy(full.nodes[0])
    if name == STATION:
        platform.children = [p for p in platform.children if p.name.startswith(("Skirt_", "Wall_"))]
    return platform


def fitting(name, full):
    """Nest each frame into its foot. Upper frames ride down on the lower shoulders."""
    transient, shown, moves = [], {}, {}
    drop = (0, -10.6 if name == STATION else -13.55, 0)
    retract = [(3, 32, REST, drop, "in")]
    travel = [*retract, (32, 50, drop, (0, -31.86, 0), "in")]
    seat = [*travel, (50, 54, (0, -31.86, 0), (0, -38.69, 0), "in")]

    def temporary(part, label, motion=None, end=33):
        part.name = label
        part.fleeting = part.hidden = True
        transient.append(part)
        shown[label] = [(0, True), (end, False)]
        if motion:
            moves[label] = motion

    for p in controller(name).nodes:
        motion = [(3, 32, REST, (0, -10.6, 0), "in")] if p.pos[1] > 14 else None
        temporary(p, "Control_" + p.name, motion)
    low = {"*": corner_bar(False), "bottom": b.amber_cap(), "top": b.metal_top(FRAME, 1)}
    high = {"*": corner_bar(True), "top": b.amber_cap(), "bottom": b.metal_top(FRAME, 1)}
    solid = {"*": corner_bar(), "top": b.amber_cap(), "bottom": b.amber_cap()}
    for i, (x, y, z) in enumerate(site(name)):
        dx, dz = x * 32, z * 32
        for j, (sx, sz) in enumerate(b.CORNERS):
            u, v = dx + 13 * sx, dz + 13 * sz
            tag = f"F{i}Leg{j}"
            if y:
                temporary(Box(tag, (u, 44.5, v), size=(5.8, 25, 5.8), paint=solid), tag, travel, 51)
            else:
                temporary(Box(tag, (u, 8.5, v), size=(5.75, 17, 5.75), paint=low), tag)
                temporary(Box(tag, (u, 23.5, v), size=(6, 17, 6), paint=high), tag + "Slide", retract)
        # Place the cross ties on the exposed sides first.
        along = abs(x) == 1 and z == -1
        for j, side in enumerate((-1, 1)):
            for k in range(2 if y else 1):
                across = along != bool(k)
                level = 60 if y else 29
                loc = (dx + side * 13, level, dz) if across else (dx, level, dz + side * 13)
                if y:
                    size = (5, 6, 20) if across else (31, 6, 6)
                else:
                    size = (4, 4, 20.2) if across else (20.2, 4, 4)
                part = Box("Rail", loc, size=size, paint=b.metal(PEARL, 2))
                temporary(part, f"F{i}Rail{j}_{k}", seat if y else retract, 55 if y else 33)
    case = housing(name, full)
    for p, _, _ in Model([case])._boxes():
        shown[p.name] = [(0, False), (33, True)]
    return Model([case, *transient]), anim.unfolding(moves, shown, FIT)


def reverse(motion):
    """Reverse the drive and its discrete light switches, holding the exact end poses."""
    down = copy.deepcopy(motion)
    end = down["duration"] - 1
    for track in down["nodeAnimations"].values():
        for field, keys in track.items():
            if not keys:
                continue
            if field == "shapeVisible":
                changes = [(0, keys[-1]["delta"])]
                for a, bkey in zip(keys[1:][::-1], keys[:-1][::-1]):
                    if a["delta"] != bkey["delta"]:
                        changes.append((end + 1 - a["time"], bkey["delta"]))
                track[field] = anim._seen(changes, end + 1)
            else:
                if keys[-1]["time"] < end:
                    keys.append(dict(keys[-1], time=end))
                track[field] = [dict(k, time=end - k["time"]) for k in reversed(keys)]
    return down


def hatch(moves, start, end, close=None):
    """Drop the leaves on two separate tracks before nesting them under the fixed rim."""
    for side, sign in enumerate((-1, 1)):
        for leaf, y, travel in (("Inner", -3.5, 28.4), ("Outer", -2.25, 14.4)):
            down = (0, y, 0)
            half = (sign * travel / 2, y, 0)
            tucked = (sign * travel, y, 0)
            unlock = start + round((end - start) / 4)
            middle = (unlock + end) // 2
            steps = [(start, unlock, REST, down),
                     (unlock, middle, down, half, "in"), (middle, end, half, tucked)]
            if close:
                a, b = close
                lock = b - round((b - a) / 4)
                middle = (a + lock) // 2
                steps += [(a, middle, tucked, half, "in"), (middle, lock, half, down), (lock, b, down, REST)]
            moves[leaf + str(side)] = steps


def spool(motion, start):
    """Spin opposite pairs together, easing through run-up, lift and the final freewheel."""
    angles = [(0, 0), (4, 16), (8, 64), (12, 144)]
    angles += [(12 + 3 * i, 144 + 72 * i) for i in range(1, 22)]
    angles += [(79, 1736), (83, 1784), (87, 1800)]
    for i, (x, _, z) in enumerate(ROTOR_CENTRES):
        sign = 1 if x * z > 0 else -1
        keys = [(start + t, quat("y", sign * a)) for t, a in angles]
        if start:
            keys.insert(0, (0, quat("y", 0)))
        b.turn_joint(motion, f"Rotor{i}", keys)
    return motion


def deployment(name, full):
    """Stage a lifting mechanism, a short test stroke and a lamp check before parking."""
    moves, visible = {}, {}
    start = {p.name for p, _, _ in Model([housing(name, full)])._boxes()}

    def reveal(group, time):
        for p, _, _ in Model([group])._boxes():
            if p.name not in start:
                visible[p.name] = [(0, False), (time, True)]

    for part in full.nodes:
        reveal(part, 2)
    if name == POLE:
        for i in range(2):
            arm, socket = f"Arm{i}", f"Insulator{i}"
            moves[arm] = [(2, 28, (-3.12 if i else 3.12, -2.15, 0), REST)]
            post = full.find(socket)
            reveal(post, 28)
            moves[socket] = [(28, 49, (0, -4.42, 0), REST)]
            for part in post.children:
                if part.name.startswith("Saddle"):
                    continue
                if part.name.startswith("Skirt"):
                    distance = part.pos[1] - 12.65
                elif part.name.startswith("Coil"):
                    distance = 5.8
                else:
                    distance = 14.07
                moves[part.name] = [(29, 68, (0, -distance, 0), REST)]
        moves["Tower"] = [(10, 54, (0, -13.21, 0), REST)]
        reveal(full.find("Tower"), 10)
        reveal(full.find("Brushes"), 55)
        for tag in ("Heart", "Crown0", "Crown1"):
            visible[tag] += [(86, False), (91, True), (96, False), (103, True)]
        motion = anim.unfolding(moves, visible, RISE)
        b.turn_joint(motion, "Brushes", [(t, quat("y", a)) for t, a in
                                        ((0, 0), (55, 0), (68, 36), (74, 96), (80, 171),
                                         (86, 246), (92, 310), (100, 350), (111, 360))])
        return motion

    moves["Deck"] = [(2, 22, (0, -4.78, 0), REST)]
    for part in full.nodes[0].children:
        if part.name.startswith(("Buffer", "Socket")):
            moves[part.name] = moves["Deck"]
    reveal(full.find("Navigator"), 22)
    moves["Navigator"] = [(22, 50, (0, -11.8, 0), REST)]
    for p in full.nodes:
        if p.name.startswith(("Jacket", "Rail", "Plinth", "Lantern", "Beacon", "Bonnet")):
            reveal(p, 22)
            if p.name.startswith(("Rail", "Lantern", "Beacon", "Bonnet")):
                moves[p.name] = [(22, 43, (0, -31.15, 0), (0, -5.7, 0)), (44, 65, (0, -5.7, 0), REST)]
            else:
                moves[p.name] = [(22, 43, (0, -12.62, 0), REST)]
    for i, sign in enumerate((-1, 1)):
        offset = sign * JAW_TRAVEL
        for tag in (f"Guide{i}", f"Clamp{i}"):
            moves[tag] = [(22, 37, (offset, -3.25, 0), (offset, 0, 0)), (96, 114, (offset, 0, 0), REST)]
            reveal(full.find(tag), 22)
    reveal(full.find("Drone"), 22)
    hatch(moves, 23, 43, (69, 90))
    moves["Drone"] = [(43, 55, STORED, (0, -10, 0), "in"),
                      (55, 68, (0, -10, 0), HOVER), (69, 89, HOVER, (0, 3.9, 0)),
                      (90, 98, (0, 3.9, 0), (0, 1.5, 0), "in"), (98, 107, (0, 1.5, 0), REST)]
    return spool(anim.unfolding(moves, visible, RISE), 29)


def bay_motion(state):
    """The server positions the hangar at a specific frame, including pauses and reversal."""
    if state == "Full":
        blink = [(0, True), (9, False), (15, True), (24, False), (67, True)]
        return anim.machine({p: blink for p in ("Beacon0", "Beacon1", "Guide0", "Guide1")}, frames=72)
    moves = {}
    if state in ("Working", "Receiving"):
        hatch(moves, 0, 30)
        # Lead the eye away from the opening at take-off and towards it on approach.
        lights = {}
        for j in range(3):
            threshold = (j if state == "Working" else 2 - j) * 10
            for i in range(4):
                lights[f"Approach{i}_{j}"] = [(0, True)] if not threshold else [(0, False), (threshold, True)]
        return anim.unfolding(moves, lights, 31)
    # A newly linked pair stores its parked aircraft. On unlink play the same keys backwards.
    for i, sign in enumerate((-1, 1)):
        for tag in (f"Clamp{i}", f"Guide{i}"):
            moves[tag] = [(0, 12, REST, (sign * JAW_TRAVEL, 0, 0))]
    hatch(moves, 14, 34, (69, 94))
    moves["Drone"] = [(7, 14, REST, (0, 2, 0), "in"), (14, 23, (0, 2, 0), HOVER),
                      (24, 37, HOVER, (0, 4, 0)), (37, 50, (0, 4, 0), (0, -10, 0), "in"),
                      (50, 66, (0, -10, 0), STORED)]
    return spool(anim.unfolding(moves, {}, 97), 0)


def operation(name, state):
    if name == STATION:
        return bay_motion(state)
    shown = {f"Trace{i}": [(0, True), (8 + i * 12, False), (14 + i * 12, True)] for i in range(4)}
    if name == POLE:
        for i in range(4):
            shown[f"Signal{i}"] = [(0, True), (10 + i * 12, False), (20 + i * 12, True)]
    return anim.machine(shown, {"Brushes": ("y", 1)}, frames=60)


def arrival():
    """A low radial wash and a handful of rising parcel glints when the skids settle."""
    folder = ROOT / "Server/Particles/Infinite/Circuitry"
    spawners = []
    for cargo in (False, True):
        label = "Circuitry_Drone_" + ("Cargo" if cargo else "Wash")
        # Four hard-edged sprite frames, each with an independent silhouette.
        tex = np.zeros((32, 128, 4))
        x, y = px.grid(32, 32)
        a, c = abs(x - 15.5), abs(y - 15.5)
        for j in range(4):
            frame = tex[:, 32 * j:32 * (j + 1)]
            if cargo:
                ring = a + c if j % 2 else np.maximum(a, c)
                r = (9, 13, 7, 10)[j]
                frame[(ring < r) & (ring >= r - 3)] = [*EMERALD(3), 1]
                frame[(ring <= r - 5)] = [*PEARL(4), 1]
            else:
                path = c + .5 * np.floor(a / 4)
                frame[(path < 3 + j % 2) & (a < 15 - j)] = [*TEAL(3), 1]
                frame[(path < 2) & (a < 8 + j)] = [*PEARL(4), 1]
        texture = f"Particles/Textures/Infinite/{label}.png"
        save_png(tex, COMMON / texture)
        n = 6 if cargo else 12
        spawner = {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
            "LinearFiltering": False, "LightInfluence": 0 if cargo else .65,
            "ParticleRotateWithSpawner": False, "SpawnBurst": True,
            "SpawnRate": {"Min": n, "Max": n}, "TotalParticles": {"Min": n, "Max": n},
            "MaxConcurrentParticles": n, "ParticleLifeSpan": {"Min": .29, "Max": .57 if cargo else .39},
            "EmitOffset": {"X": {"Min": 0, "Max": .22}, "Y": {"Min": .05, "Max": .13},
                           "Z": {"Min": 0, "Max": .22}},
            "InitialVelocity": {
                "Yaw": {"Min": -180, "Max": 180},
                "Pitch": {"Min": 42, "Max": 80} if cargo else {"Min": 0, "Max": 13},
                "Speed": {"Min": 1.3, "Max": 1.9} if cargo else {"Min": 1.7, "Max": 3.2},
            },
            "Particle": {
                "Texture": texture, "FrameSize": {"Width": 32, "Height": 32},
                "ScaleRatioConstraint": "OneToOne", "UVOption": "RandomFlipUV",
                "InitialAnimationFrame": {"Scale": {"X": {"Min": .1, "Max": .16} if cargo else
                                                    {"Min": .16, "Max": .24}},
                                          "Opacity": 1, "FrameIndex": {"Min": 0, "Max": 3}},
                "Animation": {
                    "0": {"Opacity": 1 if cargo else .8, "FrameIndex": {"Min": 0, "Max": 3}},
                    "50": {"Opacity": .95 if cargo else .45},
                    "100": {"Opacity": 0, "Scale": {"X": {"Min": .25, "Max": .4} if cargo else
                                                        {"Min": 1.3, "Max": 1.6}}},
                },
            },
        }
        if cargo:
            spawner["Attractors"] = [{"LinearAcceleration": {"X": 0, "Y": -3.8, "Z": 0}}]
        write_json(folder / f"Spawners/{label}.particlespawner", spawner)
        spawners.append({"SpawnerId": label})
    write_json(folder / "Circuitry_Drone_Land.particlesystem",
               {"Spawners": spawners, "LifeSpan": 1, "CullDistance": 60, "BoundingRadius": 2})


def assembly(name, model):
    """Check the exact handoffs between the three independently packed scenes."""
    def pose(mesh):
        return {n.name: (n.extent, tuple(at.round(5)), tuple(rot.round(5).flat)) for n, rot, at in mesh._boxes()}

    base = name + "_Base"
    fit, place = fitting(name, model)
    lift = deployment(name, model)
    fold = reverse(lift)
    save(base, controller(name))
    save(name + "_Fit", fit)
    assert pose(snapshot(fit, place, FIT - 1)) == pose(snapshot(model, lift, 0))
    assert pose(snapshot(model, lift, RISE - 1)) == pose(model) == pose(snapshot(model, fold, 0))
    assert pose(snapshot(model, fold, RISE - 1)) == pose(snapshot(model, lift, 0))
    animation(name + "_Fit", fit, place, (0, 17, 32, 35, 44, 53, 59))
    animation(name + "_Unfold", model, lift, (0, 8, 20, 29, 35, 48, 57, 73, 90, 112, 119))
    animation(name + "_Fold", model, fold, (0, 28, 54, 82, 109, 119))
    return {
        "Fit": look(name + "_Fit", name + "_Fit"),
        "Unfold": look(name, name + "_Unfold"),
        "Built": look(name),
        "Fold": look(name, name + "_Fold"),
    }


def machine(name):
    station_block = name == STATION
    terminal = name == TERMINAL
    key = "Circuitry_" + name
    recipes = {
        POLE: [("Circuitry_Field_Winding", 2), ("Circuitry_Ingot_Electrum", 2),
               ("Circuitry_Power_Pack", 1), ("Circuitry_Carbon_Fibre", 3)],
        TERMINAL: [("Circuitry_Field_Winding", 1), ("Circuitry_Ingot_Electrum", 1),
                   ("Circuitry_Insulated_Sleeve", 1), ("Circuitry_Ingot_Steel", 2)],
        STATION: [("Circuitry_Logic_Array", 2), ("Circuitry_Processor", 1),
                  ("Circuitry_Servo_Motor", 2), ("Circuitry_Superconductor", 1), ("Circuitry_Carbon_Sheet", 3)],
    }
    data = storage.template("Machine_Frame", name, 1, recipes[name])
    data["Categories"] = ["Infinite.Machines" if station_block else "Infinite.Power"]
    data["Tags"] = {"Infinite": ["Energy", "ItemPort"] if station_block else ["Energy"]}
    block = data["BlockType"]
    block.update(VariantRotation="NESW", **look(name if terminal else name + "_Base"))
    energy = dict.fromkeys(FACES, "Import")
    if not station_block:
        energy.update(Up="Export", South="Export")
    components = {"InfiniteSides": {"Energy": energy}}
    if station_block:
        components["CircuitryDroneStation"] = {}
    else:
        components["CircuitryTransmission"] = {"Terminal": True} if terminal else {}
    block["BlockEntity"] = {"Components": components}
    b._made[0] = SEED
    body = station() if station_block else power(terminal)
    save(name, body)
    if terminal:
        states = {}
        block.pop("State")
        block["InteractionHint"] = "circuitry.interactionHints.transmission"
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [
            {"Type": "OpenCustomUI", "Page": {"Id": key}}]}}
        block["HitboxType"] = hitbox(name, [
            ((-15, 0, -15), (15, 10, 15)), ((-7, 3, 14), (7, 8, 16)),
            ((-9, 10, -9), (9, 16, 9)), ((-7, 16, -7), (7, 22, 7)),
            ((-6, 22, -6), (6, 32, 6)),
        ])
    else:
        states = assembly(name, body)
        components["InfiniteAssembly"] = {
            "Key": {"F": "Circuitry_Machine_Frame"}, "Layers": LAYERS[name],
            "FitTime": FIT / 60, "UnfoldTime": (FIT + RISE) / 60,
            "Sound": "SFX_Circuitry_Unfold_Large", "Particles": "Circuitry_Unfold_Steam",
        }
        components["InfiniteAssembly"]["Screen"] = key
        block["InteractionHint"] = "circuitry.interactionHints.unbuilt"
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Infinite_Assembly"}]}}
    variants = ("Linked", "Working", "Paused")
    if station_block:
        variants += ("Stowing", "Receiving", "Full")
        states["Retrieving"] = dict(look(name, name + "_Stowing"), CustomModelAnimationSpeed=0)
    for state in variants:
        b._made[0] = SEED
        variant = station(state) if station_block else power(terminal, state)
        label = name + "_" + state
        save(label, variant)
        driven = station_block and state in ("Stowing", "Working", "Receiving")
        loop = not driven and state in ("Working", "Full")
        if driven or loop:
            times = (0, 7, 14, 23, 33, 46, 57)
            if driven:
                times = (0, 13, 21, 33, 44, 55, 68, 82, 96) if state == "Stowing" else (0, 8, 19, 30)
            animation(label, variant, operation(name, state), times)
        color = {"Working": "#156" if station_block else "#164", "Receiving": "#164",
                 "Full": "#641", "Linked": "#164" if station_block else "#134", "Stowing": "#164"}.get(state)
        states[state] = look(label, label if driven or loop else None, loop, color)
        if driven:
            states[state]["CustomModelAnimationSpeed"] = 0
    if name == POLE:
        states["Working"]["Particles"] = [{"SystemId": "Circuitry_Transmission_Arc", "TargetNodeName": "Heart"}]
    if not terminal:
        for state, props in states.items():
            hint = "unbuilt" if state == "Fold" else ("machine" if station_block else "transmission")
            props["InteractionHint"] = "circuitry.interactionHints." + hint
    block["State"] = {"Definitions": states}
    publish(name, data, body, yaw=-27 if not terminal else -39, pitch=32 if station_block else 24,
            miniature=not terminal)


def arc():
    """Two small star sparks per second over an active transformer crown."""
    label = "Circuitry_Transmission_Arc"
    folder = ROOT / "Server/Particles/Infinite/Circuitry"
    texture = "Particles/Textures/Infinite/" + label + ".png"
    image = np.zeros((32, 32, 4))
    x, y = px.grid(32, 32)
    x, y = abs(x - 15.5), abs(y - 15.5)
    image[(x + y < 9) | ((np.minimum(x, y) < 2) & (x + y < 15))] = [*TEAL(3), 1]
    image[(x + y < 5) | ((np.minimum(x, y) < 1) & (x + y < 9))] = [*EMERALD(4), 1]
    save_png(image, COMMON / texture)
    write_json(folder / f"Spawners/{label}.particlespawner", {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LinearFiltering": False,
        "LightInfluence": 0, "ParticleRotateWithSpawner": False, "MaxConcurrentParticles": 2,
        "SpawnRate": {"Min": 2, "Max": 2}, "TotalParticles": {"Min": -1, "Max": -1},
        "ParticleLifeSpan": {"Min": .17, "Max": .28},
        "InitialVelocity": {"Speed": {"Min": .15, "Max": .15}, "Yaw": {"Min": -180, "Max": 180},
                            "Pitch": {"Min": -10, "Max": 90}},
        "EmitOffset": {"X": {"Min": 0, "Max": .4}, "Z": {"Min": 0, "Max": .4},
                       "Y": {"Min": 0, "Max": .14}},
        "Particle": {
            "Texture": texture, "FrameSize": {"Width": 32, "Height": 32}, "ScaleRatioConstraint": "OneToOne",
            "InitialAnimationFrame": {"Scale": {"X": {"Min": .08, "Max": .14}}, "Opacity": 1},
            "Animation": {"0": {"Opacity": 1}, "55": {"Opacity": .85},
                          "100": {"Opacity": 0, "Scale": {"X": {"Min": .25, "Max": .35}}}},
        },
    })
    write_json(folder / f"{label}.particlesystem",
               {"Spawners": [{"SpawnerId": label, "FixedRotation": True}], "CullDistance": 60})


def duct_frame(closed):
    """Straight open trusses or fully lined sections sharing a 22-unit bore."""
    dark, trim, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.metal(PEARL, 2)
    parts, bounds = [], []
    for y in (2, 30):
        parts += sh.slab("Collar", sh.square_ring(30, 22, (3, 2, 1)), y - 2, y + 2, dark)
        for s in (-1, 1):
            parts += [
                Box("Flange", (s * 15.5, y, 0), size=(1, 2, 20), paint=white),
                Box("Flange", (0, y, s * 15.5), size=(20, 2, 1), paint=white),
            ]
            x = s * 13.5
            bounds += [((x - 2.5, y - 2, -14), (x + 2.5, y + 2, 14)),
                       ((-11, y - 2, x - 2.5), (11, y + 2, x + 2.5))]
    for sx, sz in b.CORNERS:
        x, z = sx * 12, sz * 12
        parts.append(Box("Corner", (x, 16, z), size=(5, 18, 5), paint=trim))
        bounds.append(((x - 2.5, 4, z - 2.5), (x + 2.5, 28, z + 2.5)))
        for y in (6.5, 25.5):
            parts.append(Box("Dog", (x, y, z), size=(6, 5, 6), paint=b.amber_cap()))
    for tag, angle in b.SIDE_TAGS:
        if closed:
            side = [
                Box("Lining", (0, 16, 12.5), size=(21, 24, 3), paint=b.enamel()),
                Box("Rib", (0, 16, 14.5), size=(19, 4, 1), paint=trim),
                Box("Latch", (0, 16, 15.5), size=(6, 4, 1), paint=b.amber_cap()),
            ]
        else:
            side = [
                Box("Truss", (0, 16, 12), rot=quat("z", 45), size=(30, 3, 3), paint=white),
                Box("Web", (0, 16, 12), rot=quat("z", -45), size=(30, 3, 2), paint=trim),
                Box("Plate", (0, 16, 13), size=(6, 6, 3), paint=dark),
                Box("Pin", (0, 16, 15), size=(3, 3, 1), paint=b.metal(AMBER)),
            ]
        parts.append(Node("Side" + tag, rot=quat("y", angle), children=side))
    for s in (-1, 1):
        low, high = sorted((11 * s, 16 * s))
        if closed:
            bounds += [((low, 4, -10), (high, 28, 10)), ((-10, 4, low), (10, 28, high))]
        else:
            for j in (-1, 0, 1):
                x0, x1 = j * 7 - 4, j * 7 + 4
                for y in (16 - j * 7, 16 + j * 7) if j else (16,):
                    bounds += [((low, y - 4, x0), (high, y + 4, x1)),
                               ((x0, y - 4, low), (x1, y + 4, high))]
    return identify(Model(parts)), bounds


def duct_cover(fan):
    """A thin wall, floor or ceiling grille. The fan runs under a fixed guard."""
    dark, trim, white = b.metal(FRAME, 1), b.metal(DEEP_TEAL), b.metal(PEARL, 2)
    parts = [
        *rounded("Back", 0, 0, 32, 32, 0, 2, dark, (4, 2, 1, 1)),
        *sh.slab("Curb", sh.square_ring(30, 24, (3, 2, 1)), 2, 4, white),
        Box("Well", (0, 2.5, 0), size=(24, 1, 24), paint=b.metal(FRAME, 0)),
    ]
    for x, z in b.CORNERS:
        parts.append(Box("Clip", (x * 12.7, 3.5, z * 12.7), size=(4, 3, 4), paint=b.amber_cap()))
    if not fan:
        for z in range(-10, 11, 4):
            parts += [
                Box("Slat", (0, 4, z), rot=quat("x", 28), size=(23, 1, 3), paint=trim),
                Box("Lip", (0, 4.7, z - 1.34), size=(21, 1, 1), paint=white),
            ]
        parts.append(Box("Spine", (0, 4, 0), size=(3, 3, 23), paint=b.metal(FRAME)))
        for s in (-1, 1):
            parts.append(Box("Stud", (0, 6, s * 9), size=(2, 1, 2), paint=b.metal(PEARL)))
    else:
        parts += [
            *sh.slab("Mantle", sh.ring(28, 22), 4, 7, trim),
            *sh.slab("Race", sh.ring(24, 22), 3, 4, dark),
            Box("Bearing", (0, 5, 0), size=(6, 4, 6), paint=b.metal(COPPER)),
        ]
        blades = []
        for i in range(6):
            blades.append(Node("Paddle", rot=quat("y", 60 * i), children=[
                Box("Root", (4, 0, 0), size=(4, 1, 2), paint=white),
                Box("Blade", (7.5, 0, 1), rot=quat("x", 20), size=(5, 1, 4), paint=white),
            ]))
        parts.append(Node("Fan", (0, 5, 0), children=blades))
        for s in (-1, 1):
            parts.append(Box("Guard", (0, 7.5, 0), rot=quat("y", 45 * s), size=(26, 1, 1), paint=dark))
        parts += [
            Box("Axle", (0, 8, 0), size=(7, 2, 7), paint=trim),
            light("Jewel", (0, 9.5, 0), (4, 1, 4), EMERALD),
        ]
    bounds = [((-16, 0, -16), (16, 4, 16)), ((-14, 4, -14), (14, 8 if fan else 6.5, 14))]
    if fan:
        bounds.append(((-3.5, 8, -3.5), (3.5, 10, 3.5)))
    return identify(Model(parts)), bounds


def duct_kit():
    """Decorative fittings only. All four pieces point along the placement face."""
    iron = "Ingredient_Bar_Iron"
    for name, count, recipe, factory, variant in (
        ("Duct_Frame", 4, [(iron, 3), ("Circuitry_Ingot_Steel", 2)], duct_frame, False),
        ("Duct_Section", 4, [("Circuitry_Duct_Frame", 4), ("Circuitry_Enamel_Casing", 2)], duct_frame, True),
        ("Duct_Cover", 4, [("Circuitry_Duct_Frame", 1), ("Circuitry_Graphite_Casing", 1), (iron, 1)], duct_cover, False),
        ("Duct_Fan", 2, [("Circuitry_Duct_Cover", 2), ("Circuitry_Servo_Motor", 1)], duct_cover, True),
    ):
        b._made[0] = SEED
        model, bounds = factory(variant)
        save(name, model)
        data = storage.template("Machine_Frame", name, count, recipe)
        data["Categories"] = ["Infinite.Building"]
        block = data["BlockType"]
        del block["State"], block["BlockEntity"]
        block.update(VariantRotation="Pipe", HitboxType=hitbox(name, bounds), **look(name))
        if name == "Duct_Fan":
            animation(name, model, anim.spin(node="Fan", frames=48), (0, 1, 3, 5, 7))
            block.update(look(name, name, True))
        if factory == duct_frame:
            publish(name, data, model)
        else:
            key = "Circuitry_" + name
            data.update(storage.held_fitting(key, model))
            icon = b.render_icon(model, yaw=-32, pitch=22, model_rotation=b.tilt("x", 90))
            save_png(icon, COMMON / data["Icon"])
            write_json(ITEMS / (key + ".json"), data)


def build_transmission():
    previous = b._made[0]
    try:
        b._made[0] = SEED
        linker()
        zipline()
        spans()
        flight()
        arrival()
        arc()
        for name in (TERMINAL, POLE, STATION):
            machine(name)
        duct_kit()
    finally:
        b._made[0] = previous


if __name__ == "__main__":
    build_transmission()
