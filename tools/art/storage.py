"""Construction parts, capacitor modules and wiring for the large battery."""

import json

import build as b
import large_battery as bank
import power
from infinite_art import outline, pixel as px
from infinite_art.model import Box, Model, save_png, write_json
from infinite_art.pixel import DEEP_TEAL, EMERALD, FRAME, PEARL


def capacitor():
    """A pair of plates on each face around a bundle of four insulated coils."""
    parts = power.body([
        ("Foot", 28, 0, 2, FRAME), ("Cover", 30, 2, 5, PEARL),
        ("Collar", 26, 5, 7, DEEP_TEAL), ("Collar", 26, 25, 27, DEEP_TEAL),
        ("Cover", 30, 27, 30, PEARL), ("Cap", 28, 30, 32, FRAME),
    ])
    for i, (dx, dz) in enumerate(b.CORNERS):
        parts.extend([
            Box(f"Coil{i}", (6 * dx, 16, 6 * dz), size=(10, 18, 10),
                paint=bank.tube(True, 2), shading="fullbright"),
            Box(f"Post{i}", (12 * dx, 16, 12 * dz), size=(4, 20, 4), paint=b.metal(FRAME)),
            Box(f"Contact{i}", (12 * dx, 16, 12 * dz), size=(5, 4, 5), paint=b.amber_cap()),
        ])
    for j, (dx, dz) in enumerate(((0, 1), (0, -1), (1, 0), (-1, 0))):
        for y in (14, 18):
            parts.append(Box(f"Plate{j}_{y}", (13 * dx, y, 13 * dz),
                             size=(2 if dx else 14, 2, 2 if dx else 14), paint=b.metal(PEARL)))
        for y in (10, 22):
            parts.append(Box(f"Pin{j}_{y}", (13 * dx, y, 13 * dz),
                             size=(2, 6, 2), paint=b.metal(DEEP_TEAL)))
    return Model(parts)


def template(source, name, count, ingredients):
    data = json.loads((power.ITEMS / f"Circuitry_{source}.json").read_text(encoding="utf-8"))
    key = "Circuitry_" + name
    data["TranslationProperties"] = {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    data["Recipe"].update(OutputQuantity=count, Input=[{"ItemId": k, "Quantity": n} for k, n in ingredients])
    return data


def part(name, model, count, ingredients):
    key = "Circuitry_" + name
    model.pack()
    b.write_report(name, model, px.CIRCUITRY)
    power.save_block(name, model)
    data = template("Machine_Frame", name, count, ingredients)
    data.update(b.held_item(b.CIRCUITRY, key, model))
    save_png(b.render_icon(model, yaw=-33, pitch=24), b.CIRCUITRY / "Common" / data["Icon"])
    block = data["BlockType"]
    block.update(CustomModel=power.BASE + name + ".blockymodel", CustomModelTexture=power.texture(name))
    if name == "Battery_Cell":
        effect = "Circuitry_Outline_" + name
        block["BlockEntity"]["Components"]["InfinitePart"]["Outline"] = effect
        outline.save(b.CIRCUITRY, "/Circuitry", effect, name, EMERALD, 3)
    else:
        block["BlockEntity"] = {"Components": {"CircuitryModule": {}}}
        del block["State"]
    write_json(power.ITEMS / f"{key}.json", data)


def build_storage():
    seed = b._made[0]
    try:
        b._made[0] = 25251
        part("Battery_Cell", bank.cell_model(), 2, [
            ("Circuitry_Ingot_Steel", 4), ("Ingredient_Crystal_Cyan", 6),
            ("Circuitry_Ingot_Electrum", 2), ("Ingredient_Bar_Copper", 4)])
        b._made[0] = 25270
        part("Capacitor", capacitor(), 1, [
            ("Circuitry_Battery_Cell", 1), ("Ingredient_Bar_Copper", 4), ("Circuitry_Ingot_Electrum", 2)])
    finally:
        b._made[0] = seed

    held, states = bank.build_large_battery()
    data = template("Solar_Panel", bank.NAME, 1, [
        ("Circuitry_Machine_Frame", 2), ("Circuitry_Ingot_Steel", 6),
        ("Circuitry_Ingot_Electrum", 4), ("Ingredient_Crystal_Cyan", 8)])
    data.update(held, MaxStack=1)
    block = data["BlockType"]
    base = bank.BASE + bank.NAME + "_Base"
    block.update(CustomModel=base + ".blockymodel", HitboxType="Circuitry_Machine_Part",
                 CustomModelTexture=[{"Texture": base + ".png", "Weight": 1}])
    block["BlockEntity"]["Components"] = {
        "CircuitryBattery": {"Capacity": 20_000_000, "MaxTransfer": 25_000, "Large": True},
        "InfiniteSides": {"Energy": {side: "Export" if side == "West" else "Import"
                                      for side in ("Down", "Up", "North", "South", "West", "East")}},
        "InfiniteAssembly": {
            "Key": {"F": "Circuitry_Machine_Frame", "C": "Circuitry_Battery_Cell"},
            "Layers": [["*F"], ["CC"]],
            "FitTime": bank.FIT_FRAMES / 60,
            "UnfoldTime": (bank.FIT_FRAMES + bank.UNFOLD_FRAMES) / 60,
            "Sound": "SFX_Circuitry_Unfold_Large_Battery",
            "Screen": bank.ITEM,
        },
    }
    for state in states.values():
        state["InteractionHint"] = "circuitry.interactionHints.machine"
    block["State"] = {"Definitions": states}
    write_json(power.ITEMS / f"{bank.ITEM}.json", data)


if __name__ == "__main__":
    build_storage()
