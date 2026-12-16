"""Processor fittings and three cast alloys. Local +Y is the working face."""

import json

import numpy as np

import build as b
import industry_parts as parts
import machine_modules as mounts
import power
from core_parts import COPPER, COBALT, GOLD, SILVER, block, crystal, lit, material, pad, upgrade
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET


@b.painter
def trace(face, w, h, seed, on):
    """A two-height square wave behind the moving cursor."""
    x, y = px.grid(w, h)
    img = px.image(FRAME, ((x % 4 == 0) | (y % 4 == 0)).astype(int))
    high = (x >= 4) & (x < 10)
    run = (y == np.where(high, 2, 7)) | (y == np.where(high, 3, 8))
    edge = ((x == 4) | (x == 9)) & (y >= 2) & (y <= 8)
    img[run | edge, :3] = EMERALD(3 if on else 1)
    img[high & (y == 2), :3] = EMERALD(4 if on else 2)
    return img


def control(on):
    out = pad()
    out += sh.slab("Case", sh.rounded(22, 20, (3, 2, 1)), 6, 10, b.metal(DEEP_TEAL))
    light = 3 if on else 1
    out += [block("Glass", (0, 10.5, 0), (16, 1, 12), FRAME, top=trace(on)),
            Node("Cursor", (-6, 11, 0), children=[
                lit("Beam", (0, .5, 0), (1, 1, 12), AMBER, light, on),
                block("Carriage", (0, 1, 6.5), (3, 2, 1), PEARL),
            ])]
    for sign in (-1, 1):
        out += [block("Bezel", (0, 11, sign * 8), (16, 2, 2), PEARL),
                block("Rail", (sign * 9, 11.5, 0), (2, 3, 12), FRAME)]
        for z in (-4, 0, 4):
            out.append(lit("Jack", (sign * 9, 13.5, z), (2, 1, 2),
                           EMERALD if z == -4 else AMBER, light, on))
        for x in (-6, 6):
            out.append(block("Clip", (x, 12.5, sign * 8), (2, 1, 2), DEEP_TEAL))
    return Model(out)


@b.painter
def liquid(face, w, h, seed, on):
    x, y = px.grid(w, h)
    tones = np.where(x == 1, 3, np.where(x == 2, 2, 1)) + int(on)
    tones[(y % 4 == 1) & (x == 0)] = 4
    return px.image(DEEP_TEAL, tones)


def fluid(on):
    """Two metering glasses flank a four-vane pump in a circular shroud."""
    out = pad()
    out += sh.slab("Pump", sh.disc(14), 6, 9, b.metal(FRAME))
    out += sh.slab("Volute", sh.ring(14, 10), 9, 13, b.metal(DEEP_TEAL))
    out += sh.slab("Seal", sh.ring(14, 10), 13, 14, b.metal(PEARL))
    rotor = [block("Hub", (0, 2, 0), (4, 4, 4), FRAME),
             lit("Spindle", (0, 4.5, 0), (2, 1, 2), AMBER, 3 if on else 2, on)]
    for i in range(4):
        rotor.append(Node("Blade", rot=quat("y", 90 * i), children=[
            lit("Paddle", (.5, 2.5, 3), (2, 3, 2), EMERALD, 3 if on else 1, on),
        ]))
    out.append(Node("Impeller", (0, 9, 0), children=rotor))
    for sign in (-1, 1):
        x = sign * 9
        out += [block("Bed", (x, 7, 0), (4, 2, 18), DEEP_TEAL),
                block("Tube", (x, 10, 0), (4, 4, 12), FRAME, top=liquid(on)),
                block("Junction", (0, 8, sign * 9), (14, 4, 4), FRAME),
                lit("Tap", (0, 10.5, sign * 9), (8, 1, 2), EMERALD, 3 if on else 1, on)]
        for z in (-7.5, 7.5):
            out += [block("Cap", (x, 11, z), (4, 6, 3), PEARL),
                    Box("Fastener", (x, 14.5, z), size=(4, 1, 2), paint=b.amber_cap())]
    return Model(out)


def harvest(on):
    """A grain head held between two sliding green combs."""
    out = pad()
    out += sh.slab("Bed", sh.rounded(22, 20), 6, 9, b.metal(FRAME))
    out += [block("Stem", (0, 10, 1), (2, 2, 14), DEEP_TEAL),
            lit("Tip", (0, 11, -7), (2, 4, 2), AMBER, 3 if on else 2, on)]
    for sign in (-1, 1):
        out.append(block("Slide", (0, 10, sign * 9), (18, 2, 2), PEARL))
        jaw = [block("Back", (0, 1.5, 0), (3, 3, 14), EMERALD),
               block("Grip", (0, 3.5, 0), (3, 1, 8), PEARL)]
        for z in (-5, 0, 5):
            jaw.append(lit("Prong", (-sign * 2.5, 2, z), (2, 2, 2), EMERALD, 3 if on else 1, on))
        out.append(Node("Left" if sign < 0 else "Right", (sign * 9.5, 9, 0), children=jaw))
        for z in (-4, 0, 4):
            out += [block("Husk", (2 * sign, 10, z), (2, 2, 3), AMBER),
                    lit("Seed", (3.5 * sign, 11, z - 1), (1, 4, 2), AMBER, 3 if on else 2, on)]
    return Model(out)


@b.spatial
def mesh(face, w, h, where, seed):
    x, z = (np.floor(where[..., i]).astype(int) for i in (0, 2))
    return px.image(FRAME, np.where((x % 3 == 1) & (z % 3 == 1), 0, 2))


def recovery(on):
    """Ore chips travel around a perforated sieve under a fixed jewel."""
    out = pad()
    out += sh.slab("Sieve", sh.disc(22), 6, 8, {**b.metal(FRAME), "top": mesh()})
    out += sh.slab("Guard", sh.ring(22, 18), 8, 11, b.metal(PEARL))
    out += sh.slab("Core", sh.disc(8), 8, 12, b.metal(DEEP_TEAL))
    out += sh.slab("Crystal", sh.disc(6), 12, 15, crystal(VIOLET, on))
    out.append(lit("Crown", (0, 15.5, 0), (4, 1, 4), VIOLET, 3 if on else 2, on))
    chips = []
    for i in range(6):
        ramp = EMERALD if i % 2 else AMBER
        chips.append(Node("Tray", rot=quat("y", i * 60), children=[
            block("Pocket", (0, 1, 6.5), (4, 2, 3), DEEP_TEAL),
            lit("Chip", (0, 3, 6.5), (3, 2, 2), ramp, 3 if on else 1, on),
        ]))
    out.append(Node("Carousel", (0, 8, 0), children=chips))
    return Model(out)


def tandem(on):
    """Two independent carriages run in opposite directions on a pair of guides."""
    out = pad()
    out += sh.slab("Box", sh.rounded(22, 20), 6, 9, b.metal(DEEP_TEAL))
    for x in (-9, 0, 9):
        out += [block("Guide", (x, 11, 0), (2, 4, 18), PEARL),
                block("Groove", (x, 13.5, 0), (2, 1, 14), FRAME)]
    for sign in (-1, 1):
        x = sign * 4.5
        tint = EMERALD if sign < 0 else AMBER
        out.append(block("Track", (x, 9.5, 0), (7, 1, 16), FRAME))
        slider = [block("Piston", (0, 1.5, 0), (7, 3, 8), FRAME),
                  block("Crown", (0, 4, 0), (7, 2, 8), tint)]
        for z in (-2, 2):
            slider.append(lit("Window", (0, 5.5, z), (5, 1, 2), tint, 3 if on else 1, on))
        out.append(Node("One" if sign < 0 else "Two", (x, 10, 0), children=slider))
    return Model(out)


def alloys():
    """Cast identification marks into the same bevelled billets as the earlier alloys."""
    rose = parts.ingot(COPPER, GOLD, "")
    for x in (-6, 0, 6):
        rose.nodes += sh.slab("Contact", sh.disc(6), 8, 9, b.metal(GOLD), (x, 0))
        rose.nodes.append(block("Rivet", (x, 9.5, 0), (2, 1, 2), COPPER, 3))
    material("Ingot_Rose_Gold", rose)
    steel = parts.ingot(FRAME, COBALT, "")
    for sign in (-1, 1):
        steel.nodes += [block("Edge", (0, 8.5, sign * 3), (18, 1, 2), COBALT),
                        block("Tooth", (sign * 6, 9, 0), (3, 2, 4), PEARL)]
    material("Ingot_Tool_Steel", steel)
    mirror = parts.ingot(SILVER, VIOLET, "")
    mirror.nodes += sh.slab("Recess", sh.rounded(16, 8), 8, 9, b.metal(DEEP_TEAL))
    mirror.nodes += sh.slab("Mirror", sh.rounded(14, 6), 9, 10, crystal(VIOLET, True))
    material("Ingot_Mirror_Alloy", mirror)


def fitting(name, factory, animation, boxes, recipe=()):
    """Standard electrical mounting pad with a separate envelope for each moving head."""
    upgrade(name, factory, animation, [], recipe)
    key = f"Circuitry_{name}_Module"
    pad_boxes = [
        ((-8, 0, -8), (8, 2, 8)),
        ((-10, 2, -9), (10, 3, 9)), ((-8, 2, -10), (8, 3, 10)),
        ((-12, 3, -9), (12, 6, 9)), ((-11, 3, -11), (11, 6, 11)), ((-9, 3, -12), (9, 6, 12)),
    ]
    write_json(b.CIRCUITRY / f"Server/Item/Block/Hitboxes/Infinite/{key}.json",
               mounts.mounting_hitbox(pad_boxes + boxes))
    path = power.ITEMS / f"{key}.json"
    item = json.loads(path.read_text(encoding="utf-8"))
    item["BlockType"]["InteractionHitboxType"] = key
    if name == "Fluid":
        item["Tags"] = {"Infinite": ["FluidPort"]}
    elif name == "Harvest":
        action = {"Type": "OpenCustomUI", "Page": {"Id": key}}
        item["BlockType"]["InteractionHint"] = "circuitry.interactionHints.harvestFilter"
        item["BlockType"]["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
    write_json(path, item)


def build_production_addons():
    seed = b._made[0]
    try:
        b._made[0] = 47800
        alloys()
        frame = ("Circuitry_Machine_Frame", 1)
        servo = ("Circuitry_Servo_Motor", 1)
        cursor = [(0, (0, 0, 0)), (36, (12, 0, 0)), (48, (12, 0, 0)), (84, (0, 0, 0))]
        fitting("Control", control, anim.machine({}, moves={"Cursor": cursor}, frames=96),
                [((-11, 6, -8), (11, 10, 8)), ((-9, 6, -10), (9, 10, 10)),
                 ((-8, 10, -9), (8, 12, 9)), ((-8, 12, 6), (8, 13, 7)),
                 ((-10, 10, -6), (-8, 14, 6)), ((8, 10, -6), (10, 14, 6)),
                 *[((x - 1, 12, z - 1), (x + 1, 13, z + 1)) for x in (-6, 6) for z in (-8, 8)]],
                [frame, ("Circuitry_Logic_Board", 1), ("Circuitry_Power_Switch", 1), ("Circuitry_Cable", 2)])
        fitting("Fluid", fluid, anim.spin(node="Impeller", frames=60),
                [((-7, 6, -11), (7, 11, 11)), ((-7, 11, -5), (7, 14, 5)), ((-5, 11, -7), (5, 14, 7)),
                 *[((x - 2, 6, -9), (x + 2, 12, 9)) for x in (-9, 9)],
                 *[((x - 2, 12, z), (x + 2, 15, z + 3)) for x in (-9, 9) for z in (-9, 6)]],
                [frame, servo, ("Circuitry_Fluid_Pipe", 2), ("Circuitry_Plastic", 1)])
        combs = {name: [(t, (v * side, 0, 0)) for t, v in [(0, 0), (14, 1), (34, 1), (56, 0)]]
                 for name, side in (("Left", 1), ("Right", -1))}
        fitting("Harvest", harvest, anim.machine({}, moves=combs, frames=72),
                [((-11, 6, -9), (11, 9, 9)), ((-9, 6, -10), (9, 9, 10)),
                 ((-9, 9, -10), (9, 11, -8)), ((-9, 9, 8), (9, 11, 10)),
                 ((-11, 9, -7), (-5, 13, 7)), ((5, 9, -7), (11, 13, 7)),
                 ((-4, 9, -6), (4, 13, 6)), ((-1, 9, -8), (1, 13, -6)), ((-1, 9, 6), (1, 11, 8))],
                [frame, ("Circuitry_Ingot_Tool_Steel", 1), ("Circuitry_Optic_Lens", 1), servo])
        fitting("Recovery", recovery, anim.spin(node="Carousel", frames=108),
                [((-11, 6, -6), (11, 11, 6)), ((-6, 6, -11), (6, 11, 11)),
                 ((-9, 6, -9), (9, 11, 9)), ((-8, 11, -6), (8, 12, 6)), ((-6, 11, -8), (6, 12, 8)),
                 ((-3, 12, -3), (3, 15, 3)), ((-2, 15, -2), (2, 16, 2))])
        fitting("Tandem", tandem, anim.machine({}, strokes={"One": ((0, 0, 4), 1, 0),
                                                            "Two": ((0, 0, -4), 1, 0)}, frames=72),
                [((-11, 6, -9), (11, 9, 9)), ((-9, 6, -10), (9, 9, 10)),
                 *[((x - 1, 9, -9), (x + 1, 14, 9)) for x in (-9, 0, 9)],
                 ((-8, 9, -8), (-1, 16, 8)), ((1, 9, -8), (8, 16, 8))])
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_production_addons()
