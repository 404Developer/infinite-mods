"""Cartridges, compact material blocks and the two new industrial fixtures."""
from pathlib import Path
import json
import sys

import numpy as np

import architecture as a
import build as b
from industrial_door import clipped, strip_track
import industrial_lights as lamps
from infinite_art import pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, RED, STEEL, VIOLET

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "recipes"))
from factory_stock import STOCK

ROOT = b.CIRCUITRY
ITEMS = ROOT / "Server/Item/Items/Infinite"
RAMPS = px.CIRCUITRY + (COBALT, COPPER, RED, STEEL, px.BRASS, px.TEAL, px.CARBON, px.IVORY)
BANDS = {
    "Steel": (STEEL, PEARL), "Spring_Steel": (STEEL, AMBER), "Tool_Steel": (STEEL, DEEP_TEAL),
    "Carbide": (FRAME, EMERALD), "Cerametal": (PEARL, VIOLET), "Arc_Alloy": (DEEP_TEAL, PEARL),
    "Electrum": (px.BRASS, VIOLET), "Mirror_Alloy": (PEARL, px.TEAL), "Rose_Gold": (COPPER, px.IVORY),
    "Silvered_Adamantite": (RED, PEARL), "Starsteel": (VIOLET, PEARL), "Biomass": (EMERALD, DEEP_TEAL),
    "Plastic": (PEARL, FRAME), "Silicon": (px.CARBON, STEEL), "Phase_Crystal": (VIOLET, EMERALD),
    "Raw_Cobalt": (COBALT, STEEL), "Raw_Silver": (PEARL, STEEL), "Raw_Uranium": (DEEP_TEAL, EMERALD),
    "Uranium_Dust": (EMERALD, AMBER), "Plutonium_Dust": (AMBER, EMERALD),
    "Cobalt": (COBALT, PEARL), "Silver": (PEARL, COBALT), "Prism_Dust": (px.TEAL, VIOLET),
    "Copper": (COPPER, DEEP_TEAL), "Iron": (STEEL, COPPER),
}
PAINTS = {
    "Glacier": (px.TEAL, PEARL, "Ingredient_Crystal_Cyan"),
    "Scarlet": (RED, COPPER, "Ingredient_Crystal_Red"),
    "Amber": (AMBER, px.BRASS, "Ingredient_Crystal_Yellow"),
    "Woodland": (DEEP_TEAL, EMERALD, "Circuitry_Biomass"),
    "Amethyst": (VIOLET, PEARL, "Circuitry_Phase_Crystal"),
    "Chalk": (PEARL, STEEL, "Ingredient_Crystal_White"),
    "Industrial": (STEEL, AMBER, "Circuitry_Ingot_Steel"),
    "Graphite": (px.CARBON, FRAME, "Circuitry_Carbon_Dust"),
    "Lagoon": (COBALT, EMERALD, "Circuitry_Silicon"),
}


@b.painter
def packed(face, w, h, seed, metal, band, ore):
    x, y = px.grid(w, h)
    edge = np.minimum(np.minimum(x, w - x - 1), np.minimum(y, h - y - 1))
    grain = px.tiles(x, y, seed, tw=3, th=2, p=.53)
    body = px.image(metal, 2 + grain + (face == "top") - (face == "bottom"))
    if ore:
        mask = ((x + y // 3 + grain) % 11 <= 3) & ((y - x // 4) % 9 <= 5)
        body[mask, :3] = band.map((2 + grain)[mask])
    else:
        body[(y - 1) % 10 == 0, :3] = metal(0)
        body[(y - 2) % 10 == 0, :3] = metal(3)
        body[(x + ((y - 1) // 10 % 2) * 6) % 16 == 0, :3] = metal(1)
    body[edge == 0, :3] = FRAME(0)
    body[edge == 1, :3] = metal(3)
    for pos in (6, 25):
        strip = np.abs(x - pos)
        body[strip == 2, :3] = FRAME(0)
        body[strip < 2, :3] = band.map((2 + grain)[strip < 2])
        body[(strip <= 1) & (np.abs(y - 15) <= 2), :3] = FRAME(1)
        body[(strip == 0) & (y == 15), :3] = PEARL(3)
    return body


def storage(name, source):
    body, band = BANDS[name]
    box = Box("Wrapped", (0, 16, 0), paint=packed(body, band, name.startswith("Raw_") or "Dust" in name))
    a.block("Circuitry_" + name + "_Block", Model([box]), [(source, 9)], turn=None, building=True, ramps=RAMPS)


def cartridge(name, paint, trim, reagent):
    key = "Circuitry_Paint_" + name
    parts = []
    for tag, size, low, high, metal in (("Boot", 12, 1, 3, FRAME), ("Drum", 12, 3, 18, paint),
            ("Band", 12, 18, 21, trim), ("Cap", 12, 21, 23, PEARL), ("Neck", 6, 23, 26, FRAME),
            ("Switch", 6, 26, 29, paint)):
        parts += a.plate(tag, size, low, high, metal)
    parts += [a.shape("Spout", (0, 27, 4), (4, 2, 2), FRAME),
              a.shape("Label", (0, 11, 6.5), (6, 8, 1), PEARL),
              a.shape("Swatch", (0, 11, 7.5), (4, 4, 1), paint)]
    model = Model(parts)
    model.pack()
    b.write_report(key, model, RAMPS)
    icon = "Icons/ItemsGenerated/" + key + ".png"
    save_png(b.render_icon(model, yaw=-27, pitch=20, margin=.045), ROOT / "Common" / icon)
    item = {**b.held_item(ROOT, key, model),
            "TranslationProperties": {t: f"circuitry.items.{key}.{t.lower()}" for t in ("Name", "Description")},
            "Categories": ["Infinite.Tools"], "Icon": icon, "PlayerAnimationsId": "Item", "MaxStack": 32,
            "Interactions": {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "Circuitry_Paint"}]}},
            "Recipe": {"Input": [{"ItemId": "Circuitry_Plastic", "Quantity": 1}, {"ItemId": reagent, "Quantity": 1}],
                       "OutputQuantity": 4,
                       "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]}}
    write_json(ITEMS / (key + ".json"), item)


def pendant(lit):
    parts = []
    for tag, width, lo, hi, ramp in (("Canopy", 12, 0, 3, FRAME), ("Collar", 8, 3, 5, DEEP_TEAL),
            ("Cord", 4, 5, 14, FRAME), ("Socket", 8, 14, 16, AMBER), ("Bowl", 14, 16, 19, DEEP_TEAL),
            ("Hood", 20, 19, 22, PEARL), ("Lip", 24, 22, 24, FRAME)):
        parts += lamps.ring(tag, width, lo, hi, ramp, 2, (1,))
    parts += lamps.sh.slab("Bulb", lamps.sh.rounded(14, 14, (3, 1, 1)), 24, 30,
                          lamps.glass(PEARL, lit, 24), shading="fullbright" if lit else "standard")
    for x in (-8, 8):
        parts.append(a.shape(f"Wire{x}", (x, 27, 0), (2, 6, 2), FRAME))
    parts.append(a.shape("Guard", (0, 31, 0), (18, 2, 2), FRAME))
    return Model(parts)


def retract(parts, opened):
    """Withdraw the panels into the support. Clip them at the sill on every mounting axis."""
    travel = [95 * (.5 - .5 * np.cos(np.pi * t / 28)) for t in range(29)] + [95, 95]
    if not opened:
        travel.reverse()
    tracks = {}
    for part in parts:
        if part.name == "Sill":
            continue
        # The same local-Y animation works on a floor, wall or ceiling. No part
        # crosses through the support, even if the other side of it is visible.
        y, half = part.pos[1] - 1, part.size[1] / 2
        poses = [clipped(y - half, y + half, -distance, 95) for distance in travel]
        tracks[part.name] = strip_track(poses)
        assert not tracks[part.name]["shapeVisible"][-1 if opened else 0]["delta"]
    return {"formatVersion": 1, "duration": len(travel), "holdLastKeyframe": True, "nodeAnimations": tracks}


def hatch():
    key = "Circuitry_Hangar_Door"
    folder = "Blocks/Infinite/Circuitry/Fittings/"
    parts = [a.shape("Sill", (0, .5, 0), (32, 1, 16), FRAME),
             a.shape("Rail", (0, 3.5, 0), (32, 5, 12), FRAME),
             a.shape("Motor", (0, 3, 0), (20, 4, 14), DEEP_TEAL),
             a.shape("Badge", (0, 3, 0), (8, 2, 16), AMBER)]
    for i in range(5):
        z = i * 2 - 4
        ypos = 15 + i * 18
        for name, y, height, ramp in (("Leaf", ypos - 1, 16, PEARL if i % 2 == 0 else DEEP_TEAL),
                                      ("Lip", ypos + 8, 2, AMBER if i == 4 else FRAME)):
            tag = name + str(i)
            parts.append(a.shape(tag, (0, y, z), (32, height, 2), ramp))
    states = {}
    for state in ("Open", "Closed"):
        path = folder + "Hangar_Door_" + state + ".blockyanim"
        write_json(ROOT / "Common" / path, retract(parts, state == "Open"))
        states[state] = {"CustomModelAnimation": path, "CustomModelAnimationSpeed": 1, "Looping": False}
    rail = key + "_Rail"
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{rail}.json", hitbox_json([((-16, 0, -8), (16, 1, 8))]))
    opened = folder + "Hangar_Door_Open.blockymodel"
    states["Open"].update(Material="Empty", InteractionHitboxType=rail, CustomModel=opened)
    model = Model(parts)
    a.block(key, model, [("Circuitry_Industrial_Door", 1), ("Circuitry_Ingot_Steel", 2)], 1,
            [((-16, 0, -6), (16, 96, 6))], states=states, turn="Pipe", component="CircuitryHangar", building=True)
    # A client entering an already-open bay can see the resting mesh before the clip arrives.
    folded = model.to_json()
    for node in folded["nodes"]:
        node["shape"]["visible"] = node["name"] == "Sill"
    b.write_small_json(ROOT / "Common" / opened, folded)


def build():
    saved = b._made[0]
    try:
        for i, (name, source) in enumerate(STOCK.items()):
            b._made[0] = 850000 + i * 200
            storage(name, source)
        for i, (name, recipe) in enumerate(PAINTS.items()):
            b._made[0] = 855000 + i * 200
            cartridge(name, *recipe)
        b._made[0] = 858000
        lamps.fixture("Hanging_Light", {"": pendant(False), "White": pendant(True)}, pendant(True),
                      [("Circuitry_Industrial_Light", 1), (a.COPPER_BAR, 1)], 1,
                      [((-6, 0, -6), (6, 16, 6)), ((-12, 16, -12), (12, 32, 12))])
        hatch()
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build()
