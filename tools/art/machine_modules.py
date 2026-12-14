"""Build the two machine modules with python tools/art/machine_modules.py."""

import math

import numpy as np

import build as b
import power
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL


@b.painter
def badge(face, w, h, seed, speed, on):
    """A pair of amber chevrons or an emerald leaf with a stepped vein."""
    tile = px.fill(w, h, FRAME, 0)
    px.border(tile, DEEP_TEAL, 0, 0, w - 1, h - 1, 1, 1, 3, 2)
    if speed:
        for y in range(10):
            offset = min(y, 9 - y)
            for root in (1, 7):
                x = root + offset
                px.rect(tile, AMBER, 3 if on else 2, x, y + 1, x + 2, y + 1)
                px.put(tile, AMBER, 4 if on else 3, x + 2, y + 1)
                px.put(tile, AMBER, 2 if on else 1, x, y + 1)
    else:
        ends = (6, 4, 2, 1, 1, 0, 0, 0, 0, 0)
        for y, left in enumerate(ends):
            for x in range(left, 10 - ends[-1 - y]):
                if x + y == 9 and 2 <= y <= 8:
                    continue
                tone = 2 if x + y < 10 else 1
                if x == left or y == 0:
                    tone = 3
                px.put(tile, EMERALD, tone + int(on), x + 2, y + 2)
        for i in range(3):
            px.put(tile, EMERALD, 4 if on else 2, 1 + i, 12 - i)
    return tile


def panel(speed, on):
    """The same flush contact on all four walls, with room for a seal behind it."""
    w, h = (16, 12) if speed else (14, 14)
    return Box("Indicator", (0, 14, 15.5), size=(w, h, 1),
               paint={"front": badge(speed, on), "*": b.solid(FRAME, 1)},
               shading="fullbright" if on else "standard")


@b.spatial
def intake(face, w, h, where, seed):
    """The motor bed and radial slots underneath the blades."""
    x, z = where[..., 0], where[..., 2]
    r = x * x + z * z
    grill = px.fill(w, h, FRAME, 0)
    grill[(r >= 32) & (r < 44), :3] = FRAME(2)
    grill[(r >= 76) & (r < 90), :3] = DEEP_TEAL(2)
    grill[(abs(x) < 1) | (abs(z) < 1) | (abs(abs(x) - abs(z)) < 1), :3] = FRAME(1)
    return grill


def impeller():
    """The eight blades sweep a radius of just over nine inside the stationary shroud."""
    rotor = [
        *sh.slab("Hub", sh.disc(8), 0, 1, b.metal(FRAME)),
        Box("Axle", (0, 1.5, 0), size=(4, 1, 4), paint=b.metal(FRAME)),
        Box("Nut", (0, 3, 0), size=(5, 2, 5), paint=b.amber_cap()),
    ]
    for i in range(8):
        rotor.append(Node(f"Vane{i}", rot=quat("y", 45 * i), children=[
            Box("Root", (0, 1.5, 4.5), size=(2, 1, 3), paint=b.metal(PEARL, 2)),
            Box("Blade", (0.5, 1.5, 7.5), size=(3, 1, 3), paint=b.metal(AMBER)),
        ]))
    return Node("Impeller", (0, 28, 0), children=rotor)


def speed_module(on=False):
    """Square cooling jacket, four corner lugs and a recessed turbine."""
    parts = power.body([
        ("Foot", 30, 0, 2, FRAME), ("Plinth", 32, 2, 5, PEARL), ("Seal", 30, 5, 6, DEEP_TEAL),
        ("Shoulder", 32, 22, 24, FRAME), ("Cover", 30, 24, 26, PEARL),
    ])
    parts += [
        Box("Motor", (0, 14, 0), size=(20, 16, 20), paint=b.metal(FRAME)),
        *sh.slab("Bed", sh.rounded(26, 26, (5, 4, 3, 2, 1)), 26, 27,
                 {"top": intake(), "*": b.solid(DEEP_TEAL, 2)}),
        *sh.slab("Shroud", sh.ring(26, 22), 27, 30, b.metal(FRAME)),
        Box("Drive", (0, 27.5, 0), size=(4, 1, 4), paint=b.metal(FRAME)),
        impeller(),
    ]
    for i, (u, v) in enumerate(b.CORNERS):
        parts += [
            power.post(13 * u, 13 * v, 6, 22, 6),
            Box(f"Mount{i}", (12.5 * u, 27, 12.5 * v), size=(5, 2, 5), paint=b.metal(DEEP_TEAL)),
            Box(f"Clip{i}", (12.5 * u, 30, 12.5 * v), size=(5, 4, 5), paint=b.amber_cap()),
        ]
    for side, angle in b.SIDE_TAGS:
        parts.append(Node("Wall_" + side, rot=quat("y", angle), children=[
            Box("Housing", (0, 14, 12), size=(20, 16, 4), paint=b.metal(FRAME)),
            Box("Seal", (0, 14, 14.5), size=(18, 14, 1), paint=b.metal(DEEP_TEAL)),
            Box("Lip", (0, 21.5, 15), size=(18, 1, 2), paint=b.metal(PEARL)),
            Box("Sill", (0, 6.5, 15), size=(18, 1, 2), paint=b.metal(PEARL)),
            panel(True, on),
        ]))
    return Model(parts)


@b.painter
def glass(face, w, h, seed, on):
    """One heat recovery tube, with a bright vertical reflection and darker ends."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    for x, tone in enumerate((0, 2, 3, 2, 1)):
        px.rect(img, EMERALD, tone if on else max(0, tone - 1), x, 1, x, h - 2)
    for y in (2, h - 4):
        px.put(img, EMERALD, 4 if on else 3, 2, y)
        px.put(img, EMERALD, 3 if on else 2, 1, y + 1)
    return img


@b.painter
def core(face, w, h, seed, on):
    """A stepped emerald window over the regulator."""
    x, y = px.grid(w, h)
    dx, dy = abs(x - (w - 1) / 2), abs(y - (h - 1) / 2)
    panel = px.fill(w, h, FRAME, 0)
    panel[dx + dy <= 6, :3] = DEEP_TEAL(2)
    panel[dx + dy <= 5, :3] = EMERALD(1 if on else 0)
    panel[dx + dy <= 3, :3] = EMERALD(3 if on else 2)
    panel[dx + dy <= 1, :3] = EMERALD(4 if on else 3)
    return panel


def efficiency_module(on=False):
    """Narrow heat exchanger with four glass columns and a telescoping crown."""
    light = "fullbright" if on else "standard"
    parts = power.body([
        ("Foot", 28, 0, 2, FRAME), ("Base", 30, 2, 4, PEARL), ("Collar", 26, 4, 6, DEEP_TEAL),
        ("Shoulder", 28, 22, 24, PEARL), ("Seat", 24, 24, 25, FRAME),
    ])
    parts += [
        Box("Tank", (0, 14, 0), size=(16, 16, 16), paint=b.metal(FRAME)),
        *sh.slab("Guide", sh.ring(20, 14), 25, 28, b.metal(DEEP_TEAL)),
        Node("Regulator", (0, 25, 0), children=[
            Box("Stem", (0, 1.5, 0), size=(10, 3, 10), paint=b.shell(EMERALD, 2 if on else 0), shading=light),
            *sh.slab("Crown", sh.disc(18), 3, 4, b.metal(PEARL)),
            Box("Jewel", (0, 4.5, 0), size=(10, 1, 10), shading=light,
                paint={"top": core(on), "*": b.solid(FRAME, 1)}),
        ]),
    ]
    for i, (u, v) in enumerate(b.CORNERS):
        parts += [
            Box(f"Socket{i}", (12 * u, 7, 12 * v), size=(6, 2, 6), paint=b.metal(FRAME)),
            Box(f"Cell{i}", (12.5 * u, 14, 12.5 * v), size=(5, 12, 5), shading=light,
                paint={"top": b.solid(FRAME, 0), "bottom": b.solid(FRAME, 0), "*": glass(on)}),
            Box(f"Clamp{i}", (12 * u, 21, 12 * v), size=(6, 2, 6), paint=b.metal(FRAME)),
            Box(f"Stud{i}", (11 * u, 25.5, 11 * v), size=(4, 3, 4), paint=b.amber_cap()),
        ]
    for side, angle in b.SIDE_TAGS:
        parts.append(Node("Wall_" + side, rot=quat("y", angle), children=[
            Box("Fin", (0, 14, 10), size=(16, 16, 4), paint=b.metal(FRAME)),
            Box("Bezel", (0, 14, 13.5), size=(16, 16, 3), paint=b.metal(DEEP_TEAL)),
            power.post(-9, 13, 8, 20, 2), power.post(9, 13, 8, 20, 2),
            panel(False, on),
        ]))
    return Model(parts)


def module(name, factory, poses, animation, recipe):
    # All four side contacts meet the cell boundary. Use the same full hitbox as the capacitor.
    idle = power.asset(name, factory, False)
    active = power.asset(name + "_On", factory, True, poses=poses)
    power.save_block(name, idle)
    power.save_block(name + "_On", active)
    write_json(power.OUT / f"{name}_On.blockyanim", animation)
    data = storage.template("Capacitor", name, 1, recipe)
    data.update(b.held_item(b.CIRCUITRY, "Circuitry_" + name, idle))
    save_png(b.render_icon(idle, yaw=-33, pitch=28), b.CIRCUITRY / "Common" / data["Icon"])
    on = {"CustomModel": power.BASE + name + "_On.blockymodel", "CustomModelTexture": power.texture(name + "_On"),
          "CustomModelAnimation": power.BASE + name + "_On.blockyanim", "Looping": True}
    data["BlockType"].update(CustomModel=power.BASE + name + ".blockymodel", CustomModelTexture=power.texture(name),
                             State={"Definitions": {"On": on}})
    write_json(power.ITEMS / f"Circuitry_{name}.json", data)


def build_machine_modules():
    frame = ("Circuitry_Machine_Frame", 1)
    cable = ("Circuitry_Cable", 2)
    module("Speed_Module", speed_module,
           ({"Impeller": quat("y", a)} for a in range(0, 360, 10)),
           anim.spin(node="Impeller", frames=96),
           [frame, ("Circuitry_Piston", 2), cable, ("Ingredient_Crystal_Yellow", 1)])
    # The regulator starts at the bottom of a two-texel stroke and rises flush with the block top.
    module("Efficiency_Module", efficiency_module,
           ({"Regulator": (0, 1 - math.cos(math.radians(a)), 0)} for a in range(0, 360, 15)),
           anim.machine({}, strokes={"Regulator": ((0, 1, 0), 1, -.25)}, frames=144),
           [frame, ("Circuitry_Heating_Coil", 1), cable, ("Ingredient_Crystal_Cyan", 2)])


if __name__ == "__main__":
    build_machine_modules()
