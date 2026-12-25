"""Signals soldering station, including native bench categories and bulk production recipes."""
import json
from shutil import copyfile

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, write_json
from infinite_art.pixel import CARBON, CERAMIC, HONEY, SCARLET
from signal_channels import NAMES, PALETTE, STRIPES

ROOT = b.SIGNALS
ITEMS = ROOT / "Server/Item/Items/Infinite"
ID = "Signals_Soldering_Bench"
BENCH = "Signals_Soldering"
ART = "Blocks/Infinite/Signals/Soldering_Bench"
TRACE = STRIPES[9]
CATEGORIES = {
    "Cables": ("Bundled_Wire", [
        "Wire", *("Insulated_" + colour for colour in NAMES), "Bundled_Wire", "Channel_Tap",
        "Ribbon_Display", "Crossing", "Junction",
    ]),
    "Logic": ("AND", [
        "Diode", "NOT", "AND", "NAND", "OR", "NOR", "XOR", "XNOR", "AND3", "NAND3", "OR3", "NOR3",
        "Multiplexer", "Latch", "Toggle_Gate", "Data_Latch", "Data_Register", "Bundled_Gate",
    ]),
    "Controls": ("Timer", [
        "Lever", "Button", "Wooden_Button", "Pressure_Plate", "Wooden_Pressure_Plate", "Constant", "Torch", "Lamp", "Toggle_Lamp", "Display",
        "Observer", "Daylight_Sensor", "Repeater", "Comparator", "Pulse_Gate", "Pulse_Extender", "Timer",
    ]),
}


@b.painter
def scope(face, w, h, seed):
    image = px.fill(w, h, CARBON, 0)
    image[1::3, 1::3, :3] = CARBON(3)
    px.rect(image, TRACE, 1, 0, 5, w - 1, 5)
    for x0, y0, x1, y1 in [(0, 4, 2, 4), (2, 1, 2, 4), (3, 1, 6, 1), (6, 2, 6, 4),
                           (7, 4, 9, 4), (9, 1, 9, 4), (10, 1, w - 1, 1)]:
        px.rect(image, TRACE, 4, x0, y0, x1, y1)
    return image


@b.painter
def cutting_mat(face, w, h, seed):
    image = px.fill(w, h, CARBON, 2)
    image[1::4, :, :3] = CARBON(3)
    image[:, 1::4, :3] = CARBON(3)
    image[1::4, 1::4, :3] = CARBON(5)
    px.border(image, CARBON, 0, 0, w - 1, h - 1, 1, 1, 4, 4)
    for x in range(2, w - 1, 2):
        px.rect(image, CERAMIC, 2, x, h - (1 if x % 4 else 2), x, h - 1)
    return image


@b.painter
def circuit(face, w, h, seed):
    # Paired pads under the moving tip, silk screen and a small chip.
    image = px.fill(w, h, TRACE, 0)
    px.border(image, TRACE, 0, 0, w - 1, h - 1, 1, 1, 1, 1)
    for x in (1, 4, 9, 12):
        px.rect(image, HONEY, 6, x, 1, x, 8)
        for y in (1, 4, 8):
            px.put(image, CERAMIC, 5, x, y)
    for x in (4, 9):
        px.rect(image, HONEY, 8, x - 1, 4, x, 5)
    for y in (2, 4, 6):
        px.rect(image, CERAMIC, 2, 5, y, 8, y)
    px.rect(image, CARBON, 0, 6, 2, 7, 6)
    px.put(image, SCARLET, 4, 6, 2)
    return image


@b.painter
def copper(face, w, h, seed):
    image = px.fill(w, h, SCARLET, 2)
    image[::2, :, :3] = SCARLET(4)
    image[:, 1:2, :3] = SCARLET(5)
    return image


def bench_model():
    parts = []
    graphite = b.metal(CARBON, 3)
    dark = b.metal(CARBON, 1)
    bright = b.metal(CERAMIC, 2)
    accent = b.metal(SCARLET, 3)
    # Cantilevered, clear under the front edge. The flush tray carries a graduated mat.
    for side, x in (("L", -12), ("R", 12)):
        parts.append(Box("Foot" + side, (x, 1, 0), size=(5, 2, 25), paint=dark))
        parts.append(Box("Leg" + side, (x, 8.5, -6), size=(4, 13, 9), paint=graphite))
        parts.append(Box("Rail" + side, (x, 8.5, -1), size=(3, 13, 1), paint=bright))
        parts.append(Box("Trim" + side, (x, 11, 0), size=(3, 2, 1), paint=accent))
    parts.append(Box("Stay", (0, 6, -9), size=(20, 4, 2), paint=dark))
    parts.append(Box("Frame", (0, 16, 0), size=(28, 2, 24), paint=dark))
    parts.append(Box("Drawer", (0, 14, 4), size=(18, 2, 15), paint=graphite))
    parts.append(Box("Grip", (0, 14, 12), size=(10, 1, 1), paint=bright))
    rim = sh.rounded(32, 28, (1,))
    parts.extend(sh.slab("Ceramic", rim, 17, 19, b.shell(CERAMIC, 3)))
    parts.extend(sh.slab("Top", rim, 19, 20, b.shell(CARBON, 3)))
    parts.append(Box("Mat", (-2, 20.5, 4), size=(24, 1, 17),
                     paint={"top": cutting_mat(), "*": b.solid(CARBON, 1)}))
    parts.append(Box("Board", (1, 21.5, 5), size=(14, 1, 10),
                     paint={"top": circuit(), "bottom": b.solid(CARBON, 1), "*": b.solid(TRACE, 1)}))
    # A small oscilloscope and a wire spool in the back tool well.
    parts.append(Box("Stand", (-7, 21, -9), size=(12, 2, 5), paint=dark))
    parts.append(Box("Scope", (-7, 26, -9), size=(14, 8, 5), paint=graphite))
    parts.append(Box("Glass", (-7, 26, -6), size=(12, 6, 1),
                     paint={"*": b.solid(CARBON, 1), "front": scope()}, shading="fullbright"))
    parts.append(Box("LED", (-7, 21, -6), size=(4, 1, 1), paint=b.solid(SCARLET, 4), shading="fullbright"))
    for name, w, y0, y1, paint in (("Rim", 8, 20, 21, dark), ("Turns", 6, 21, 26, copper()),
                                    ("Flange", 8, 26, 27, dark), ("Pin", 2, 27, 28, bright)):
        parts.extend(sh.slab(name, sh.rounded(w, w, (1,) if w > 2 else ()), y0, y1, paint, centre=(6, -9)))
    # The head slides on the front of the bridge. Only its narrow iron descends.
    parts.append(Box("Post", (13, 25, 2), size=(4, 10, 5), paint=graphite))
    parts.append(Box("Cap", (13, 30.5, 2), size=(4, 1, 5), paint=accent))
    parts.append(Box("Bridge", (3, 29.5, 2), size=(16, 3, 3), paint=bright))
    parts.append(Box("Race", (3, 29.5, 4), size=(16, 1, 1), paint=dark))
    iron = Node("Iron", children=[
        Box("Plunger", (0, 29, 5.5), size=(1, 2, 1), paint=bright),
        Box("Heater", (0, 27, 5.5), size=(2, 2, 2), paint=accent),
        Box("Tip", (0, 25, 5.5), size=(1, 2, 1), paint=b.solid(HONEY, 6)),
        Box("Glow", (0, 25, 5.5), size=(2, 1, 2), paint=b.solid(HONEY, 10),
            shading="fullbright", hidden=True),
    ])
    parts.append(Node("Carriage", (6, 0, 0), children=[
        Box("Housing", (0, 30, 6), size=(5, 4, 3), paint=graphite),
        Box("Status", (0, 30, 8), size=(3, 2, 1), paint=b.solid(SCARLET, 4), shading="fullbright"), iron,
    ]))
    return Model(parts)


def solder():
    # Visit the two solder pads. The iron clears the board before traversing to the next one.
    return anim.machine({"Glow": [(0, False), (8, True), (12, False), (20, True), (24, False)]},
        frames=30, moves={
            "Carriage": [(0, (0, 0, 0)), (5, (-3, 0, 0)), (14, (-3, 0, 0)),
                         (18, (-8, 0, 0)), (25, (-8, 0, 0)), (29, (0, 0, 0))],
            "Iron": [(0, (0, 0, 0)), (5, (0, 0, 0)), (8, (0, -2, 0)), (11, (0, -2, 0)),
                     (14, (0, 0, 0)), (18, (0, 0, 0)), (20, (0, -2, 0)), (23, (0, -2, 0)),
                     (25, (0, 0, 0)), (29, (0, 0, 0))],
        })


def recipe(name, category):
    # Keep the progression and every input of the ordinary recipe. A full soldering run
    # makes three sets for the price of two, or six cables instead of four.
    item = "Signals_" + name
    base = json.loads((ITEMS / f"{item}.json").read_text(encoding="utf-8"))["Recipe"]
    count = base.get("OutputQuantity", 1)
    factor = 1 if count >= 4 else 2
    inputs = [{**req, "Quantity": req["Quantity"] * factor} for req in base["Input"]]
    made = {"ItemId": item, "Quantity": count * factor * 3 // 2}
    return {"Input": inputs, "PrimaryOutput": made, "Output": [made], "OutputQuantity": made["Quantity"],
            "TimeSeconds": 1.0, "BenchRequirement": [{"Type": "Crafting", "Id": BENCH, "Categories": [category]}]}


def build_soldering():
    seed = b._made[0]
    try:
        b._made[0] = 35700
        model = bench_model()
        bounds = [((-16, 13, -14), (16, 20, 14)), ((-14, 20, -12), (10, 30, -5)),
                  ((-5, 28, 0), (15, 32, 8)), ((11, 20, -1), (15, 28, 5)),
                  ((-14, 20, -4), (10, 21, 12))]
        for x in (-12, 12):
            bounds.extend([((x - 2.5, 0, -12.5), (x + 2.5, 2, 12.5)),
                           ((x - 2, 2, -10.5), (x + 2, 13, .5))])
        poses = [{"Carriage": (dx, 0, 0), "Iron": (0, dy, 0)}
                 for dx, dy in ((-3, -2), (-5, 0), (-8, -1), (-8, -2))]
        b.block(ROOT, "Signals", "Soldering_Bench", ID, model, bounds, PALETTE, poses=poses)
        motion = solder()
        write_json(ROOT / f"Common/{ART}.blockyanim", motion)
        categories = []
        for group, (icon, names) in CATEGORIES.items():
            category = "Signals_" + group
            # Native bench tabs use their own atlas, even when they share the item artwork.
            tab = f"Icons/CraftingCategories/Infinite/{category}.png"
            (ROOT / "Common" / tab).parent.mkdir(parents=True, exist_ok=True)
            copyfile(ROOT / f"Common/Icons/ItemsGenerated/Signals_{icon}.png", ROOT / "Common" / tab)
            categories.append({"Id": category, "Icon": tab,
                               "Name": "signals.bench." + group.lower()})
            for name in names:
                write_json(ROOT / f"Server/Item/Recipes/Infinite/Soldering/Signals_Soldering_{name}.json",
                           recipe(name, category))
        crafting = {"Type": "Crafting", "Id": BENCH, "Categories": categories,
                    "LocalOpenSoundEventId": "SFX_Signals_Press", "LocalCloseSoundEventId": "SFX_Signals_Release",
                    "CompletedSoundEventId": "SFX_Signals_On"}
        animated = {"CustomModelAnimation": ART + ".blockyanim"}
        item = {
            "TranslationProperties": {key: f"signals.items.{ID}.{key.lower()}" for key in ("Name", "Description")},
            "Categories": ["Infinite.Signals"], "Icon": f"Icons/ItemsGenerated/{ID}.png",
            "PlayerAnimationsId": "Block", "MaxStack": 1, "Tags": {"Type": ["Bench"]},
            **b.held_item(ROOT, ID, model),
            "IconProperties": {"Scale": .57, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
            "Recipe": {"Input": [{"ItemId": "Ingredient_Bar_Iron", "Quantity": 6},
                                 {"ItemId": "Ingredient_Bar_Copper", "Quantity": 3},
                                 {"ItemId": "Signals_Wire", "Quantity": 8},
                                 {"ItemId": "Signals_Diode", "Quantity": 2}],
                       "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench",
                                             "Categories": ["Workbench_Tinkering"]}]},
            "BlockType": {
                "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
                "VariantRotation": "NESW", "BlockSoundSetId": "Metal",
                "BlockParticleSetId": "Metal", "ParticleColor": "#3A4B60",
                "Gathering": {"Breaking": {"GatherType": "Benches"}},
                "Bench": crafting, "BlockEntity": {"Components": {"BenchBlock": {}}},
                "HitboxType": ID, "CustomModel": ART + ".blockymodel",
                "CustomModelTexture": [{"Texture": ART + ".png", "Weight": 1}],
                "State": {"Definitions": {"CraftCompleted": {**animated, "Looping": True},
                                          "CraftCompletedInstant": animated}},
            },
        }
        write_json(ITEMS / f"{ID}.json", item)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_soldering()
