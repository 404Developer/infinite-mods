"""Build the power source, large battery and solar panel with python tools/art/power.py."""

import json
import math

import build as b
from infinite_art import anim, outline, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET

BASE = "Blocks/Infinite/Circuitry/Power/"
OUT = b.CIRCUITRY / "Common" / BASE
ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite"
FULL = [((-16, 0, -16), (16, 32, 16))]
CREATIVE = "Creative_Power_Source"
BATTERY = "High_Capacity_Battery"
SOLAR = "Solar_Panel"


def body(layers):
    parts = []
    for name, width, low, high, ramp in layers:
        parts += sh.slab(name, sh.rounded(width, width), low, high, b.metal(ramp))
    return parts


def post(x, z, low, high, width):
    paint = b.pearl_wall(b.MODEL, low, high, seams=(5, high - low - 5), screws=(2, high - low - 3))
    return Box("Post", (x, (low + high) / 2, z), size=(width, high - low, width),
               paint={"*": paint, "top": b.plain(PEARL), "bottom": b.plain(FRAME)})


@b.painter
def tubes(face, w, h, seed, live):
    """A bank of three vertical cells, eight rows high. Keep the glass visible at empty."""
    img = px.fill(w, h, DEEP_TEAL, 0)
    for x in (1, 7, 13):
        glass = EMERALD if live else FRAME
        for i, tone in enumerate((1, 3, 2, 1)):
            px.rect(img, glass, tone, x + i, 0, x + i, h - 1)
        if live:
            px.put(img, EMERALD, 4, x + 1, 0)
        else:
            for y in range(1, h, 2):
                px.rect(img, FRAME, 0, x, y, x + 3, y)
    return img


@b.painter
def terminal(face, w, h, seed):
    """A core under the glass of each of the paired terminals."""
    img = px.fill(w, h, EMERALD, 1)
    px.border(img, EMERALD, 0, 0, w - 1, h - 1, 2, 2, 0, 0)
    px.rect(img, EMERALD, 2, 1, 1, 3, 8)
    px.rect(img, EMERALD, 3, 2, 2, 2, 7)
    px.rect(img, EMERALD, 3, 1, 4, 3, 5)
    px.rect(img, EMERALD, 4, 2, 4, 2, 5)
    return img


def battery():
    parts = body([
        ("Foot", 30, 0, 2, FRAME), ("Plinth", 32, 2, 4, PEARL),
        ("Seal", 30, 4, 5, DEEP_TEAL), ("Pack", 26, 5, 25, FRAME),
        ("Shoulder", 30, 25, 27, FRAME), ("Crown", 28, 27, 29, PEARL),
        ("Socket", 20, 29, 30, DEEP_TEAL),
    ])
    for x, z in b.CORNERS:
        parts += [
            post(x * 12, z * 12, 7, 25, 6),
            Box("Boot", (12 * x, 6, 12 * z), size=(7, 2, 7), paint=b.metal(FRAME)),
            Box("Cap", (12 * x, 27, 12 * z), size=(5, 6, 5), paint=b.amber_cap()),
        ]
    for x in (-5, 5):
        parts += [
            Box("Terminal", (x, 30.5, 0), size=(9, 1, 14), paint=b.metal(FRAME)),
            Box("Cathode", (x, 31.5, 0), size=(5, 1, 10), shading="fullbright",
                paint={"top": terminal(), "*": b.solid(EMERALD, 1)}),
        ]
    dark = {"front": tubes(False), "*": b.solid(DEEP_TEAL, 1)}
    lit = {"front": tubes(True), "*": b.solid(DEEP_TEAL, 1)}
    for side, angle in b.SIDE_TAGS:
        bank = [
            Box("Window", (0, 15, 13.5), size=(18, 16, 1), paint=dark),
            Box("Bar", (0, 24.5, 14), size=(18, 1, 2), paint=b.metal(DEEP_TEAL)),
            Box("UpperBand", (0, 23.5, 14), size=(18, 1, 2), paint=b.metal(PEARL)),
            Box("Sill", (0, 6, 14), size=(18, 2, 2), paint=b.metal(FRAME)),
            Box("Meter", (0, 6, 15.5), size=(8, 2, 1), paint=b.shell(VIOLET, 1), shading="fullbright"),
        ]
        for row in range(8):
            bank.append(Box(f"Row_{side}_{row}", (0, 8 + 2 * row, 14.5),
                            size=(18, 2, 1), paint=lit, shading="fullbright"))
        parts.append(Node("Bank_" + side, rot=quat("y", angle), children=bank))
    return Model(parts)


@b.painter
def facet(face, w, h, seed, active):
    glass = EMERALD if active else DEEP_TEAL
    img = px.fill(w, h, glass, 1 if active else 0)
    for i in range(w):
        dist = min(i, w - 1 - i)
        px.rect(img, glass, min(3 if active else 2, dist), i, 0, i, h - 1)
    px.rect(img, glass, 4 if active else 3, w // 2 - 1, 0, w // 2, 0)
    return img


@b.painter
def spark(face, w, h, seed, active):
    """A lightning bolt under a raised cover."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, DEEP_TEAL, 0, 0, w - 1, h - 1, 3, 2, 0, 0)
    for y, (x, stop) in enumerate(((7, 9), (6, 8), (5, 7), (4, 10), (3, 9), (6, 8), (5, 7), (4, 6)), 3):
        px.rect(img, EMERALD if active else DEEP_TEAL, 3, x, y, stop, y)
    return img


def source(active):
    parts = body([
        ("Base", 30, 0, 2, FRAME), ("Foot", 28, 2, 5, PEARL),
        ("Anode", 24, 5, 6, DEEP_TEAL), ("Plate", 24, 26, 27, DEEP_TEAL),
        ("Cap", 28, 27, 30, PEARL), ("Cover", 24, 30, 31, FRAME),
    ])
    light = b.shell(EMERALD if active else DEEP_TEAL, 2)
    for y in (6.5, 25.5):
        parts.append(Box("Pad", (0, y, 0), size=(12, 1, 12), paint=light, shading="fullbright"))
    for x, z in b.CORNERS:
        parts += [
            post(x * 12, z * 12, 7, 25, 5),
            Box("FootClip", (12 * x, 6, 12 * z), size=(6, 2, 6), paint=b.metal(FRAME)),
            Box("Jaw", (12 * x, 26, 12 * z), size=(6, 2, 6), paint=b.metal(FRAME)),
            Box("Pin", (11 * x, 31, 11 * z), size=(4, 2, 4), paint=b.amber_cap()),
        ]
    for side, angle in b.SIDE_TAGS:
        parts.append(Node("Rail_" + side, rot=quat("y", angle), children=[
            Box("Bus", (0, 16, 14.5), size=(26, 2, 1), paint=b.metal(DEEP_TEAL)),
            Box("Pulse", (0, 16, 15.5), size=(12, 2, 1), paint=light, shading="fullbright"),
            Box("Seat", (0, 28, 14.5), size=(12, 2, 1), paint=b.metal(FRAME)),
        ]))
    parts.append(Box("Insignia", (0, 31.5, 0), size=(14, 1, 14), shading="fullbright",
                     paint={"top": spark(active), "*": b.solid(FRAME, 1)}))
    crystal = []
    for i, span in enumerate((2, 6, 10, 14, 10, 6, 2)):
        crystal.append(Box("Cut", (0, 2 * i - 6, 0), size=(span, 2, span),
                           paint=facet(active), shading="fullbright"))
    parts.append(Node("Float", (0, 16, 0), children=[Node("Spin", children=crystal)]))
    return Model(parts)


@b.painter
def wafers(face, w, h, seed, active):
    """Sixteen photovoltaic cells with clipped corners and fine silver bus bars."""
    img = px.fill(w, h, FRAME, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 3, 2, 1, 1)
    for x in range(2, 29, 7):
        for y in range(2, 29, 7):
            px.rect(img, DEEP_TEAL, 1, x + 1, y, x + 4, y + 5)
            px.rect(img, DEEP_TEAL, 1, x, y + 1, x + 5, y + 4)
            px.rect(img, DEEP_TEAL, 3 if active else 2, x + 1, y, x + 4, y)
            px.rect(img, DEEP_TEAL, 2 if active else 0, x, y + 2, x + 5, y + 2)
            px.rect(img, FRAME, 4 if active else 2, x, y + 3, x + 5, y + 3)
            px.rect(img, DEEP_TEAL, 2 if active else 1, x + 1, y + 1, x + 3, y + 1)
            px.put(img, DEEP_TEAL, 4 if active else 2, x, y + 1)
            px.put(img, DEEP_TEAL, 3 if active else 2, x + 1, y + 1)
    for i in (8, 15, 22):
        px.rect(img, FRAME, 3, i, 2, i, 28)
    for edge in (img, img[::-1, ::-1]):
        px.rect(edge, EMERALD if active else FRAME, 3, 10, 0, 20, 0)
        px.rect(edge, EMERALD if active else FRAME, 3, 0, 10, 0, 20)
        for x in (0, 29):
            px.rect(edge, AMBER, 2, x, 0, x + 1, 1)
            px.put(edge, AMBER, 4, x, 0)
    return img


def panel(active):
    parts = body([
        ("Foot", 26, 0, 3, FRAME), ("Mount", 22, 3, 6, PEARL),
        ("Hub", 18, 6, 20, DEEP_TEAL), ("Tray", 28, 20, 22, FRAME),
        ("Rim", 32, 22, 25, PEARL),
    ])
    parts.append(Box("Array", (0, 25.5, 0), size=(31, 1, 31), shading="fullbright",
                     paint={"top": wafers(active), "*": b.plain(FRAME)}))
    for x, z in b.CORNERS:
        parts += [
            Box("Leg", (8 * x, 13, 8 * z), size=(4, 14, 4), paint=b.metal(PEARL)),
            Box("FootClip", (8 * x, 7, 8 * z), size=(5, 2, 5), paint=b.metal(FRAME)),
            Box("Clamp", (13.5 * x, 20.5, 13.5 * z), size=(4, 3, 4), paint=b.amber_cap()),
        ]
    light = b.shell(EMERALD if active else FRAME, 2)
    for side, angle in b.SIDE_TAGS:
        parts.append(Node("Output_" + side, rot=quat("y", angle), children=[
            Box("Port", (0, 15, 11), size=(12, 10, 4), paint=b.metal(FRAME)),
            Box("Cuff", (0, 16, 14), size=(10, 8, 2), paint=b.metal(PEARL)),
            Box("Jack", (0, 16, 15.5), size=(8, 6, 1), paint=b.socket_face()),
            Box("Status", (0, 21, 14.5), size=(12, 2, 1), paint=light, shading="fullbright"),
        ]))
    return Model(parts)


def source_poses():
    for step in range(24):
        lift = math.sin(2 * math.pi * step / 24)
        yield {"Spin": quat("y", step * 15), "Float": (0, lift, 0)}


def asset(name, factory, *args, poses=()):
    seed = b._made[0]
    try:
        b._made[0] = 17500
        model = factory(*args)
    finally:
        b._made[0] = seed
    model.pack()
    b.write_report(name, model, px.CIRCUITRY, poses)
    return model


def save_block(name, model):
    b.write_small_json(OUT / f"{name}.blockymodel", model.to_json())
    save_png(model.texture, OUT / f"{name}.png")


def texture(name):
    return [{"Texture": BASE + name + ".png", "Weight": 1}]


def item(name, held, bounds, ingredients):
    key = "Circuitry_" + name
    file = json.loads((ITEMS / "Circuitry_Battery.json").read_text(encoding="utf-8"))
    file["TranslationProperties"] = {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    file.update(Icon=f"Icons/ItemsGenerated/{key}.png", **b.held_item(b.CIRCUITRY, key, held, miniature=name == SOLAR))
    save_png(b.render_icon(held, yaw=-36, pitch=24 if name == SOLAR else 27), b.CIRCUITRY / "Common" / file["Icon"])
    write_json(b.CIRCUITRY / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
    if ingredients:
        file["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": k, "Quantity": n} for k, n in ingredients])
    else:
        del file["Recipe"]
    block = file["BlockType"]
    block.update(CustomModel=BASE + name + ".blockymodel", CustomModelTexture=texture(name), HitboxType=key)
    if name != BATTERY:
        for field in ("CustomModelAnimation", "Looping", "Interactions", "InteractionHint", "VariantRotation"):
            block.pop(field, None)
    return file


def build_battery():
    model = asset(BATTERY, battery)
    save_block(BATTERY, model)
    ingredients = [("Circuitry_Battery", 3), ("Circuitry_Ingot_Steel", 2),
                   ("Circuitry_Ingot_Electrum", 2), ("Circuitry_Machine_Frame", 1)]
    data = item(BATTERY, model, FULL, ingredients)
    block = data["BlockType"]
    storage = block["BlockEntity"]["Components"]["CircuitryBattery"]
    storage.update(Capacity=1_000_000, MaxTransfer=10_000, Portable=True)
    states = {}
    for level in range(9):
        shown = {f"Row_{side}_{row}": row < level for side, _ in b.SIDE_TAGS for row in range(8)}
        path = f"{BATTERY}_Charge_{level}.blockyanim"
        write_json(OUT / path, anim.visibility(shown))
        if level == 0:
            block["CustomModelAnimation"] = BASE + path
        else:
            states[f"Charge_{level}"] = {"CustomModelAnimation": BASE + path}
    block["State"] = {"Definitions": states}
    write_json(ITEMS / f"Circuitry_{BATTERY}.json", data)


def build_generator(name, factory, component, bounds, ingredients):
    resting = asset(name, factory, False)
    save_block(name, resting)
    lit = asset(name + "_On", factory, True, poses=source_poses() if name == CREATIVE else ())
    assert lit.to_json() == resting.to_json()
    save_png(lit.texture, OUT / f"{name}_On.png")
    data = item(name, lit, bounds, ingredients)
    block = data["BlockType"]
    block["BlockEntity"]["Components"] = {component: {}}
    on = {"CustomModelTexture": texture(name + "_On")}
    if name == CREATIVE:
        block.update(InteractionHint="circuitry.interactionHints.battery",
                     Interactions={"Use": {"RequireNewClick": True, "Interactions": [
                         {"Type": "OpenCustomUI", "Page": {"Id": "Circuitry_Creative_Power_Source"}}]}})
        path = name + "_On.blockyanim"
        movement = anim.machine({}, spins={"Spin": ("y", 1)}, strokes={"Float": ((0, 1, 0), 1, 0)}, frames=144)
        write_json(OUT / path, movement)
        on.update(CustomModelAnimation=BASE + path, Looping=True)
    block["State"] = {"Definitions": {"On": on}}
    write_json(ITEMS / f"Circuitry_{name}.json", data)


def solar_cell():
    """One racked tile, the same height as the array in its raised position."""
    parts = body([
        ("Base", 28, 0, 2, FRAME), ("Rail", 24, 2, 4, DEEP_TEAL),
        ("Backing", 29, 21, 23, FRAME), ("Trim", 31, 23, 25, PEARL),
    ])
    for x, z in b.CORNERS:
        parts.extend([
            Box("Pillar", (10 * x, 13, 10 * z), size=(3, 10, 3), paint=b.metal(PEARL)),
            Box("Clip", (10 * x, 6, 10 * z), size=(5, 4, 5), paint=b.metal(FRAME)),
            Box("Pin", (10 * x, 19.5, 10 * z), size=(4, 3, 4), paint=b.amber_cap()),
        ])
    parts.append(Box("Cell", (0, 25.5, 0), size=(31, 1, 31),
                     paint={"top": wafers(True), "*": b.plain(FRAME)}))
    return Model(parts)


def build_solar_cell():
    name = "Solar_Cell"
    key = "Circuitry_" + name
    model = asset(name, solar_cell)
    save_block(name, model)
    data = json.loads((ITEMS / "Circuitry_Machine_Frame.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    data.update(Icon=f"Icons/ItemsGenerated/{key}.png", **b.held_item(b.CIRCUITRY, key, model))
    save_png(b.render_icon(model, yaw=-36, pitch=43), b.CIRCUITRY / "Common" / data["Icon"])
    data["Recipe"].update(OutputQuantity=3, Input=[
        {"ItemId": "Ingredient_Crystal_Cyan", "Quantity": 3},
        {"ItemId": "Ingredient_Bar_Copper", "Quantity": 2},
        {"ItemId": "Circuitry_Ingot_Electrum", "Quantity": 1},
    ])
    block = data["BlockType"]
    block.update(CustomModel=BASE + name + ".blockymodel", CustomModelTexture=texture(name))
    effect = "Circuitry_Outline_Solar_Cell"
    block["BlockEntity"]["Components"]["InfinitePart"]["Outline"] = effect
    write_json(ITEMS / f"{key}.json", data)
    outline.save(b.CIRCUITRY, "/Circuitry", effect, name, EMERALD, 3)


def build_solar_panel():
    from solar_array import array, build_array

    build_solar_cell()
    resting = asset(SOLAR, panel, False)
    save_block(SOLAR, resting)
    lit = asset(SOLAR + "_Held", array, True)
    ingredients = [("Circuitry_Fuel_Generator", 1), ("Circuitry_Battery", 1),
                   ("Ingredient_Crystal_Cyan", 5), ("Circuitry_Ingot_Electrum", 2)]
    data = item(SOLAR, lit, FULL, ingredients)
    block = data["BlockType"]
    block.update(VariantRotation="NESW", InteractionHint="circuitry.interactionHints.unbuilt",
                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Infinite_Assembly"}]}})
    block["BlockEntity"]["Components"] = {
        "CircuitrySolar": {},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame", "P": "Circuitry_Piston", "S": "Circuitry_Solar_Cell"},
            "Layers": [["FPF", " * ", "FPF"], ["SSS", "SSS", "SSS"]],
              "FitTime": 1.6,
              "UnfoldTime": 4.0,
              "Sound": "SFX_Circuitry_Unfold_Solar",
            "Screen": "Circuitry_Solar_Panel",
        },
    }
    states = build_array()
    for definition in states.values():
        definition["InteractionHint"] = "circuitry.interactionHints.machine"
    block["State"] = {"Definitions": states}
    write_json(ITEMS / f"Circuitry_{SOLAR}.json", data)


def build_power():
    build_battery()
    build_generator(CREATIVE, source, "CircuitryCreativePower", FULL, [])
    build_solar_panel()


if __name__ == "__main__":
    build_power()
