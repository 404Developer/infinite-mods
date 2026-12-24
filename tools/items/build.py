"""Generates the item files that there are many alike of: a dust of every metal, say, or the
blocks a belt is made of.

    python tools/items/build.py

What they look like is drawn by tools/art/build.py, and what makes them is in tools/recipes/build.py.
The output is committed, so building the mods doesn't need Python.
"""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
KINETIC = ROOT / "mods/kinetic/src/main/resources/Server/Item/Items/Infinite"
CIRCUITRY = ROOT / "mods/circuitry/src/main/resources/Server/Item/Items/Infinite"

# The metals that the game has ores of.
ORES = ("Adamantite", "Cobalt", "Copper", "Gold", "Iron", "Mithril", "Onyxium", "Prisma", "Silver", "Thorium")
# The metals that a press flattens the bars of.
PLATES = ("Bronze", "Copper", "Gold", "Iron")


def material(mod: str, item: str, kind: str, model: str, texture: str, sound: str) -> dict:
    """An item that things are made of. All those of its `kind` say the same of themselves."""
    return {
        "TranslationProperties": {"Name": f"{mod}.items.{item}.name", "Description": f"{mod}.items.{kind}.description"},
        "Categories": ["Infinite.Materials"],
        "Icon": f"Icons/ItemsGenerated/{item}.png",
        "IconProperties": {"Scale": 1, "Rotation": [22.5, 45, 22.5], "Translation": [0, -3]},
        "Model": f"Items/Infinite/{model}.blockymodel",
        "Texture": f"Items/Infinite/{texture}.png",
        "PlayerAnimationsId": "Item",
        "Tags": {"Type": ["Ingredient"]},
        "ItemEntity": {"ParticleSystemId": None},
        "ItemSoundSetId": sound,
        "MaxStack": 100,
        "DropOnDeath": True,
    }


def stripped() -> dict[str, dict]:
    out = {}
    for wood in ("Blackwood", "Darkwood", "Deadwood", "Drywood", "Goldenwood", "Greenwood", "Hardwood", "Lightwood", "Redwood", "Softwood", "Tropicalwood"):
        name = f"Kinetic_Stripped_{wood}"
        out[name] = material("kinetic", name, "Kinetic_Stripped", "Stripped", f"Stripped_{wood}", "ISS_Blocks_Wood")
    return out


def dusts() -> dict[str, dict]:
    out = {}
    for kind in ("Dust", "Dust_Small"):
        for metal in ORES:
            item = f"Circuitry_{kind}_{metal}"
            out[item] = material("circuitry", item, f"Circuitry_{kind}", kind, f"{kind}_{metal}", "ISS_Blocks_Gravel")
    return out


def nuggets() -> dict[str, dict]:
    return {
        f"Circuitry_Nugget_{metal}": material("circuitry", f"Circuitry_Nugget_{metal}", "Circuitry_Nugget",
                                             "Nugget", f"Nugget_{metal}", "ISS_Items_Ingots")
        for metal in ORES
    }


ALLOYS = ("Steel", "Spring_Steel", "Tool_Steel", "Carbide", "Cerametal", "Arc_Alloy", "Electrum",
          "Mirror_Alloy", "Rose_Gold", "Silvered_Adamantite", "Starsteel")


def alloy_dusts() -> dict[str, dict]:
    out = {
        f"Circuitry_Dust_{alloy}": material("circuitry", f"Circuitry_Dust_{alloy}", "Circuitry_Alloy_Dust",
                                           "Dust", f"Dust_{alloy}", "ISS_Blocks_Gravel")
        for alloy in ALLOYS
    }
    out["Circuitry_Quartz_Dust"] = material("circuitry", "Circuitry_Quartz_Dust", "Circuitry_Quartz_Dust",
                                           "Dust", "Quartz_Dust", "ISS_Blocks_Gravel")
    return out


def reagents() -> dict[str, dict]:
    out = {
        f"Circuitry_{name}": material("circuitry", f"Circuitry_{name}", f"Circuitry_{name}", name, name, sound)
        for name, sound in (("Catalyst_Bead", "ISS_Blocks_Gravel"), ("Phase_Anchor", "ISS_Items_Ingots"),
                            ("Packed_Wheat", "ISS_Items_Foliage"), ("Raw_Resin", "ISS_Items_Foliage"),
                            ("Raw_Silicon", "ISS_Blocks_Stone"), ("Ember_Rod", "ISS_Items_Gems"),
                            ("Ember_Charge", "ISS_Items_Gems"), ("Igniter", "ISS_Items_Ingots"))
    }
    for id_ in ("Circuitry_Ember_Charge", "Circuitry_Igniter"):
        tool = out[id_]
        del tool["Tags"]
        tool["Categories"] = ["Infinite.Tools"]
        tool["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryIgnite"}]}}
    out["Circuitry_Igniter"].update(MaxStack=1, MaxDurability=64)
    return out


def refinery() -> dict[str, dict]:
    out = {}
    for metal in ORES:
        key = "Circuitry_Crystal_" + metal
        out[key] = material("circuitry", key, "Circuitry_Crystal", "Crystal", "Crystal_" + metal, "ISS_Items_Ingots")
    for name in ("Ingot_Steel", "Ingot_Electrum", "Carbon_Dust", "Carbon_Fibre"):
        key = "Circuitry_" + name
        model = "Alloy" if name.startswith("Ingot") else "Dust" if name == "Carbon_Dust" else name
        sound = "ISS_Items_Ingots" if model == "Alloy" else "ISS_Blocks_Gravel"
        out[key] = material("circuitry", key, key, model, name, sound)
    return out


def plates() -> dict[str, dict]:
    return {
        f"Kinetic_Plate_{metal}": material("kinetic", f"Kinetic_Plate_{metal}", "Kinetic_Plate", "Plate", f"Plate_{metal}", "ISS_Items_Ingots")
        for metal in PLATES
    }


# The blocks a belt is made of: which part of it each is, whether it's on a slope, and where the
# blocks before and after it are, in its model.
BELT_PARTS = {
    "Middle": ("Middle", False, ["0 0 1", "0 0 -1"]),
    "Pulley": ("Pulley", False, ["0 0 1", "0 0 -1"]),
    "Start": ("Start", False, ["0 0 1"]),
    "Start_Bare": ("Start", False, ["0 0 1"]),
    "End": ("End", False, ["0 0 -1"]),
    "End_Bare": ("End", False, ["0 0 -1"]),
    "Slope_Middle": ("Middle", True, ["0 1 1", "0 -1 -1"]),
    "Slope_Pulley": ("Pulley", True, ["0 1 1", "0 -1 -1"]),
    "Slope_Low": ("Start", True, ["0 1 1"]),
    "Slope_High": ("End", True, ["0 -1 -1"]),
}


def belt_part(name: str, kind: str, slope: bool, links: list[str]) -> dict:
    """A block of a belt. Nobody places one: a belt puts them up (BeltBuilder), so they're none of
    the creative library's. Where a shaft runs through one, breaking it gives that back."""
    shaft = kind != "Middle"
    model = f"Blocks/Infinite/Kinetic/Belt_{name}"
    turning = f"{model}_Spin.blockyanim"
    drop = {"Type": "Single", "Item": {"ItemId": "Kinetic_Belt"}}
    drops = {"DropList": {"Container": {"Type": "Multiple", "Containers": [drop, {"Type": "Single", "Item": {"ItemId": "Kinetic_Shaft"}}]}}} if shaft else {"ItemId": "Kinetic_Belt"}
    belt = {"Kind": kind, "Slope": True} if slope else {"Kind": kind}
    return {
        "TranslationProperties": {"Name": "kinetic.items.Kinetic_Belt.name", "Description": "kinetic.items.Kinetic_Belt.description"},
        "Icon": "Icons/ItemsGenerated/Kinetic_Belt.png",
        "Variant": True,
        "PlayerAnimationsId": "Block",
        "BlockType": {
            "Material": "Solid",
            "DrawType": "Model",
            "Opacity": "Transparent",
            "CustomModel": f"{model}.blockymodel",
            "CustomModelTexture": [{"Texture": f"{model}.png", "Weight": 1}],
            "CustomModelAnimation": turning,
            "CustomModelAnimationSpeed": 0,
            "Looping": True,
            "VariantRotation": "All",
            "HitboxType": f"Kinetic_Belt_{name}",
            "BlockSoundSetId": "Metal",
            "BlockParticleSetId": "Metal",
            "ParticleColor": "#2b2e33",
            "Gathering": {"Breaking": {"GatherType": "Benches", **drops}},
            "BlockEntity": {"Components": {"InfiniteKinetic": {"Axis": "X", "Shape": "Shaft" if shaft else "None", "Links": links}, "KineticBelt": belt}},
            "State": {"Definitions": {"Reverse": {"CustomModelAnimation": turning.replace(".blockyanim", "_Reverse.blockyanim")}}},
            "InteractionHint": "kinetic.interactionHints.belt",
            "Interactions": {"Use": {"Interactions": [{"Type": "Kinetic_Belt_Use"}]}},
        },
    }


def belts() -> dict[str, dict]:
    return {f"Kinetic_Belt_{name}": belt_part(name, *part) for name, part in BELT_PARTS.items()}


def write(folder: Path, items: dict[str, dict]) -> None:
    """Writes the items, and takes away any from before that aren't among them."""
    wanted = {folder / f"{name}.json" for name in items}
    for old in folder.rglob("*.json"):
        if old not in wanted:
            old.unlink()
    folder.mkdir(parents=True, exist_ok=True)
    for name, data in items.items():
        (folder / f"{name}.json").write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"{folder.relative_to(ROOT).as_posix()}: {len(items)} items")


if __name__ == "__main__":
    write(KINETIC / "Plates", plates())
    write(KINETIC / "Stripped", stripped())
    write(KINETIC / "Belts", belts())
    write(CIRCUITRY / "Dusts", dusts())
    write(CIRCUITRY / "Nuggets", nuggets())
    write(CIRCUITRY / "Reagents", reagents())
    write(CIRCUITRY / "AlloyDusts", alloy_dusts())
    write(CIRCUITRY / "Refining", refinery())
