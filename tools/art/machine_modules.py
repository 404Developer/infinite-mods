"""Build the two face-mounted upgrades with python tools/art/machine_modules.py."""

import json
import math

import numpy as np

import build as b
import power
import storage
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL


def mount():
    """The contact is flush at Y=0. The shoulder steps out into the module's own cell."""
    return [
        Box("Contact", (0, 1, 0), size=(16, 2, 16), paint=b.metal(FRAME)),
        *sh.slab("Gasket", sh.rounded(20, 20), 2, 3, b.metal(DEEP_TEAL)),
    ]


@b.painter
def chevrons(face, w, h, seed, on):
    """Amber indicators on the four narrow edges of the turbine housing."""
    strip = px.fill(w, h, PEARL, 2)
    px.border(strip, PEARL, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    if w >= 16:
        cx = w // 2
        px.rect(strip, FRAME, 0, cx - 6, 0, cx + 5, 5)
        for y in range(h):
            tip = min(y, h - 1 - y)
            for start in (cx - 4, cx):
                px.put(strip, AMBER, 3 if on else 1, start + tip, y)
                px.put(strip, AMBER, 4 if on else 2, start + tip + 1, y)
        for x in (1, w - 3):
            px.rect(strip, PEARL, 0, x, 2, x + 1, 3)
            px.put(strip, FRAME, 2, x, 2)
    return strip


@b.spatial
def intake(face, w, h, where, seed):
    """Recessed vents under the turbine, with a pearl edge around the housing."""
    x, z = where[..., 0], where[..., 2]
    r = x * x + z * z
    grill = px.fill(w, h, FRAME, 0)
    grill[(r >= 30) & (r < 42), :3] = DEEP_TEAL(2)
    grill[(abs(x) < 1) | (abs(z) < 1) | (abs(abs(x) - abs(z)) < 1), :3] = FRAME(2)
    grill[r >= 98, :3] = PEARL(3)
    grill[r >= 110, :3] = PEARL(4)
    return grill


@b.painter
def vane(face, w, h, seed, on):
    img = px.fill(w, h, AMBER, 3 if on else 2)
    img[:, 0, :3] = AMBER(1 if on else 0)
    img[:, 1, :3] = AMBER(4 if on else 3)
    return img


def impeller(on):
    """The blade tips sweep a radius of sqrt(53) inside the eight-texel bore."""
    metal = {"top": vane(on), "*": b.metal_side(AMBER, 2, 1, 1)}
    swept = [
        *sh.slab("Hub", sh.disc(8), 0, 1, b.metal(FRAME)),
        Box("Rotor", (0, 2, 0), size=(4, 2, 4), paint=b.metal(DEEP_TEAL)),
        *sh.slab("Bearing", sh.disc(6), 3, 4, b.metal(PEARL)),
        Box("Axle", (0, 5, 0), size=(4, 2, 4), paint=b.metal(FRAME, 1)),
        Box("Nut", (0, 7, 0), size=(4, 2, 4), paint=b.amber_cap()),
    ]
    for i in range(8):
        swept.append(Node(f"Vane{i}", rot=quat("y", 45 * i), children=[
            Box("Root", (0, 2, 4), size=(2, 2, 2), paint=b.metal(AMBER, 1)),
            Box("Blade", (0.5, 2, 6), size=(3, 2, 2), paint=metal, shading="fullbright" if on else "standard"),
        ]))
    return Node("Impeller", (0, 10, 0), children=swept)


def speed_module(on=False):
    parts = mount() + [
        *sh.slab("Plate", sh.rounded(22, 22), 3, 9,
                 {"top": intake(), "bottom": b.solid(FRAME, 2), "*": chevrons(on)}),
        *sh.slab("Duct", sh.ring(20, 16), 9, 12, b.metal(DEEP_TEAL)),
        *sh.slab("Lip", sh.ring(20, 16), 12, 13, b.metal(FRAME)),
        Box("Motor", (0, 9.5, 0), size=(6, 1, 6), paint=b.metal(FRAME)),
        impeller(on),
    ]
    for i, (u, v) in enumerate(b.CORNERS):
        parts.append(Box(f"Clip{i}", (9 * u, 10.5, 9 * v), size=(4, 3, 4), paint=b.amber_cap()))
    return Model(parts)


@b.painter
def leaf(face, w, h, seed, on):
    panel = px.fill(w, h, FRAME, 0)
    px.border(panel, DEEP_TEAL, 0, 0, w - 1, h - 1, 1, 1, 3, 2)
    ends = (6, 4, 2, 1, 1, 0, 0, 0, 0, 0)
    for y, left in enumerate(ends):
        for x in range(left, 10 - ends[-1 - y]):
            if x + y == 9 and 2 <= y <= 8:
                continue
            tone = 2 if x + y < 10 else 1
            if x == left or y == 0:
                tone = 3
            px.put(panel, EMERALD, tone + int(on), x + 1, y + 1)
    for i in range(2):
        px.put(panel, EMERALD, 4 if on else 2, 1 + i, 10 - i)
    return panel


@b.painter
def glass(face, w, h, seed, on):
    """Long reflections and a pair of glints along the curved glass."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    if w == 1:
        return px.fill(w, h, EMERALD, 1 if on else 0)
    for x, tone in enumerate((1, 3, 2, 1)):
        px.rect(img, EMERALD, tone if on else max(0, tone - 1), x, 0, x, h - 1)
    for y in (2, h - 4):
        px.put(img, EMERALD, 4 if on else 3, 1, y)
        px.put(img, EMERALD, 3 if on else 1, 2, y + 1)
    return img


@b.painter
def clamp(face, w, h, seed):
    panel = px.fill(w, h, PEARL, 2)
    px.border(panel, PEARL, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    px.rect(panel, FRAME, 1, 1, 1, 4, 1)
    px.rect(panel, AMBER, 2, 2, 1, 3, 1)
    return panel


@b.painter
def vents(face, w, h, seed):
    panel = px.fill(w, h, PEARL, 2)
    px.border(panel, PEARL, 0, 0, w - 1, h - 1, 4, 4, 0, 0)
    if w >= 16:
        for i in (-5, -1, 3):
            px.rect(panel, DEEP_TEAL, 0, w // 2 + i, 1, w // 2 + i + 1, 1)
    return panel


def cylinder(x, on):
    """A six-texel glass tube running parallel to the mounting plate."""
    tube = sh.rounded(6, 6, (1,))
    paint = {"*": glass(on), "top": b.solid(FRAME, 1), "bottom": b.solid(FRAME, 1)}
    pieces = sh.slab("Glass", tube, -6, 6, paint, shading="fullbright" if on else "standard")
    for sign in (-1, 1):
        pieces += [
            Box("Seal", (0, 6.5 * sign, 0), size=(6, 1, 6), paint=b.solid(DEEP_TEAL, 0)),
            Box("Clamp", (0, 8.5 * sign, 0), size=(6, 3, 6), paint={**b.metal(PEARL), "back": clamp()}),
            Box("End", (0, 11 * sign, 0), size=(4, 2, 4), paint=b.metal(FRAME)),
        ]
    return Node("Cell", (x, 9, 0), rot=quat("x", 90), children=pieces)


def efficiency_module(on=False):
    light = "fullbright" if on else "standard"
    parts = mount() + [
        *sh.slab("Plate", sh.rounded(24, 24, (3, 2, 1)), 3, 6, {**b.metal(PEARL), "*": vents()}),
        Box("Seat", (0, 7, 0), size=(12, 2, 20), paint=b.metal(DEEP_TEAL)),
        *sh.slab("Guide", sh.square_ring(12, 8), 8, 12, b.metal(FRAME)),
        Node("Regulator", (0, 8, 0), children=[
            Box("Piston", (0, 2, 0), size=(8, 4, 8), paint=b.shell(EMERALD, 2 if on else 0), shading=light),
            Box("Rim", (0, 4.5, 0), size=(12, 1, 12), paint=b.metal(PEARL)),
            Box("Leaf", (0, 5.5, 0), size=(12, 1, 12), shading=light,
                paint={"top": leaf(on), "*": b.solid(DEEP_TEAL, 1)}),
        ]),
        cylinder(-9, on), cylinder(9, on),
    ]
    for sign in (-1, 1):
        parts += [
            Box("Rail", (0, 9.5, 8 * sign), size=(12, 3, 4), paint=b.metal(PEARL)),
            Box("Port", (0, 11.5, 8 * sign), size=(6, 1, 2), paint=b.solid(DEEP_TEAL, 0)),
            Box("Charge", (0, 12.5, 8 * sign), size=(4, 1, 2), paint=b.solid(EMERALD, 3 if on else 1), shading=light),
        ]
    return Model(parts)


def mounting_hitbox(boxes):
    """Preserve exact 1/32 steps, including the odd-width shoulders and the face at zero."""
    def point(x, y, z):
        return {"X": (x + 16) / 32, "Y": y / 32, "Z": (z + 16) / 32}

    return {"Boxes": [{"Min": point(*lo), "Max": point(*hi)} for lo, hi in boxes]}


def module(name, factory, boxes, poses, animation, recipe):
    key = "Circuitry_" + name
    idle = power.asset(name, factory, False)
    active = power.asset(name + "_On", factory, True, poses=poses)
    storage.save_fitting(name, idle)
    storage.save_fitting(name + "_On", active)
    write_json(power.OUT / f"{name}_On.blockyanim", animation)
    write_json(b.CIRCUITRY / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", mounting_hitbox(boxes))

    data = storage.template("Machine_Frame", name, 1, recipe)
    icon = b.render_icon(idle, yaw=-32, pitch=24, model_rotation=b.tilt("x", 90))
    save_png(icon, b.CIRCUITRY / "Common" / data["Icon"])
    data.update(storage.held_fitting(key, idle))
    on = {"CustomModel": power.BASE + name + "_On.blockymodel", "CustomModelTexture": power.texture(name + "_On"),
          "CustomModelAnimation": power.BASE + name + "_On.blockyanim", "Looping": True}
    data["BlockType"].update(CustomModel=power.BASE + name + ".blockymodel", CustomModelTexture=power.texture(name),
                             VariantRotation="Pipe", HitboxType=key, BlockEntity={"Components": {"CircuitryModule": {}}},
                             State={"Definitions": {"On": on}})
    write_json(power.ITEMS / f"{key}.json", data)


def build_machine_modules():
    frame = ("Circuitry_Machine_Frame", 1)
    cable = ("Circuitry_Cable", 2)
    pad = [((-8, 0, -8), (8, 2, 8)), ((-10, 2, -10), (10, 3, 10))]
    # The last two steps enclose the turning bearing and nut at every angle.
    speed = pad + [((-11, 3, -11), (11, 12, 11)), ((-10, 12, -10), (10, 13, 10)),
                   ((-4, 13, -4), (4, 14, 4)), ((-3, 14, -3), (3, 18, 3))]
    module("Speed_Module", speed_module, speed,
           ({"Impeller": quat("y", a)} for a in range(0, 360, 10)),
           anim.spin(node="Impeller", frames=96),
           [frame, ("Circuitry_Piston", 2), cable, ("Ingredient_Crystal_Yellow", 1)])
    # Only the centre advances to 16. The tube ends sit inboard of the clamps.
    efficiency = pad + [((-12, 3, -12), (12, 6, 12)), ((-12, 6, -10), (12, 12, 10)),
                        ((-6, 12, -6), (6, 16, 6))]
    for side in (-1, 1):
        z = side * 11
        efficiency += [((x - 2, 7, z - 1), (x + 2, 11, z + 1)) for x in (-9, 9)]
        efficiency.append(((-2, 12, side * 8 - 1), (2, 13, side * 8 + 1)))
    module("Efficiency_Module", efficiency_module, efficiency,
           ({"Regulator": (0, 1 - math.cos(math.radians(a)), 0)} for a in range(0, 360, 15)),
           anim.machine({}, strokes={"Regulator": ((0, 1, 0), 1, -.25)}, frames=144),
           [frame, ("Circuitry_Heating_Coil", 1), cable, ("Ingredient_Crystal_Cyan", 2)])


def support_states(names, brace_boxes):
    """Fit a deck clamp to upper open frames without changing the loose item or ordinary wall plug."""
    hitboxes = b.CIRCUITRY / "Server/Item/Block/Hitboxes/Infinite"
    for name in names:
        key = "Circuitry_" + name
        item_path = power.ITEMS / f"{key}.json"
        data = json.loads(item_path.read_text(encoding="utf-8"))
        block = data["BlockType"]
        shape = json.loads((hitboxes / f"{key}.json").read_text(encoding="utf-8"))
        # Only the exposed strap and studs belong to the fitting. The recessed foot
        # shares the deck's space and must never reserve the cell underneath.
        strap = mounting_hitbox(brace_boxes)["Boxes"]
        if name == "Capacitor":
            strap[0]["Min"]["Z"] = shape["Boxes"][0]["Max"]["Z"]
        shape["Boxes"].extend(strap)
        write_json(hitboxes / f"{key}_Braced.json", shape)

        states = block.setdefault("State", {}).setdefault("Definitions", {})
        for suffix, state in (("", "Braced"), ("_On", "BracedOn")):
            if suffix and "On" not in states:
                continue
            model = power.BASE + name + suffix + "_Braced.blockymodel"
            states[state] = dict(states["On"] if suffix else {}, CustomModel=model,
                                 HitboxType=key + "_Braced", InteractionHitboxType=key + "_Braced")
        write_json(item_path, data)


def build_supports():
    """Run after the individual module families have written their base models and assets."""
    import module_mounts
    module_mounts.build_models()
    support_states(module_mounts.names(), module_mounts.BRACE_BOXES)


if __name__ == "__main__":
    build_machine_modules()
