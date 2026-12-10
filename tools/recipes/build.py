"""Generates the Infinite machines' recipes.

    python tools/recipes/build.py

Each is an ordinary Hytale recipe whose bench is the machine's name (docs/standard.md), so packs can
add to them or replace them by file name. They are generated because there are many alike: one for
every flower, say. The output is committed, so building the mods doesn't need Python.
"""

from __future__ import annotations

import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
KINETIC = ROOT / "mods/kinetic/src/main/resources/Server/Item/Recipes/Infinite/Kinetic"


def recipe(machine: str, item: str, count: int, made: str, made_count: int, seconds: float) -> dict:
    out = {"ItemId": made, "Quantity": made_count}
    return {
        "Input": [{"ItemId": item, "Quantity": count}],
        "PrimaryOutput": out,
        "Output": [out],
        "BenchRequirement": [{"Type": "Processing", "Id": machine}],
        "TimeSeconds": seconds,
    }


# --- Kinetic: the millstone ---------------------------------------------------------------------

# (what it's called, how many of what, how many of what it makes, seconds)
MILLING = [
    # Wheat takes ten to make a flour by hand.
    ("Wheat", 5, "Plant_Crop_Wheat_Item", 1, "Ingredient_Flour", 5),
    ("Salt", 1, "Rock_Salt", 10, "Ingredient_Salt", 5),
    ("Stone", 1, "Rock_Stone", 1, "Soil_Gravel", 4),
    ("Cobblestone", 1, "Rock_Stone_Cobble", 1, "Soil_Gravel", 4),
    ("Gravel", 1, "Soil_Gravel", 1, "Soil_Sand", 4),
    ("Sandstone", 1, "Rock_Sandstone", 1, "Soil_Sand", 4),
    ("Sandstone_Cobble", 1, "Rock_Sandstone_Cobble", 1, "Soil_Sand", 4),
    ("Sandstone_Red", 1, "Rock_Sandstone_Red", 1, "Soil_Sand_Red", 4),
    ("Sandstone_Red_Cobble", 1, "Rock_Sandstone_Red_Cobble", 1, "Soil_Sand_Red", 4),
    ("Sandstone_White", 1, "Rock_Sandstone_White", 1, "Soil_Sand_White", 4),
    ("Sandstone_White_Cobble", 1, "Rock_Sandstone_White_Cobble", 1, "Soil_Sand_White", 4),
]

# The petals each flower grinds to: the ones it's salvaged for, but six of them where a Salvager's
# Workbench gets four.
PETALS = 6
PETAL_SECONDS = 2
FLOWERS = {
    "Black": ["Orchid_Poisoned"],
    "Blue": ["Common_Blue", "Common_Blue2", "Flax_Blue", "Orchid_Blue", "Tall_Blue", "Water_Blue"],
    "Cyan": ["Common_Cyan", "Common_Cyan2", "Orchid_Cyan"],
    "Green": ["Common_Lime", "Common_Lime2", "Hemlock", "Water_Duckweed", "Water_Green"],
    "Orange": ["Common_Orange", "Common_Orange2", "Flax_Orange", "Orchid_Orange", "Poisoned_Orange"],
    "Pink": ["Common_Pink", "Common_Pink2", "Common_Poisoned2", "Flax_Pink", "Orchid_Pink", "Tall_Pink"],
    "Purple": ["Common_Purple", "Common_Purple2", "Common_Violet", "Common_Violet2", "Flax_Purple", "Orchid_Purple", "Tall_Purple", "Water_Purple"],
    "Red": ["Common_Grey2", "Common_Poisoned", "Common_Red", "Common_Red2", "Orchid_Red", "Tall_Red", "Water_Red"],
    "White": ["Common_Grey", "Common_White", "Common_White2", "Flax_White", "Orchid_White", "Water_White"],
    "Yellow": ["Common_Yellow", "Common_Yellow2", "Flax_Yellow", "Orchid_Yellow", "Tall_Yellow"],
}


def milling() -> dict[str, dict]:
    out = {}
    for name, count, item, made_count, made, seconds in MILLING:
        out[f"Milling/Kinetic_Milling_{name}"] = recipe("Kinetic_Millstone", item, count, made, made_count, seconds)
    for colour, flowers in FLOWERS.items():
        for flower in flowers:
            out[f"Milling/Flowers/Kinetic_Milling_Flower_{flower}"] = recipe(
                "Kinetic_Millstone", f"Plant_Flower_{flower}", 1, f"Plant_Petals_{colour}", PETALS, PETAL_SECONDS
            )
    return out


def write(folder: Path, recipes: dict[str, dict]) -> None:
    """Writes the recipes, and takes away any from before that aren't among them."""
    wanted = {folder / f"{name}.json" for name in recipes}
    for old in folder.rglob("*.json"):
        if old not in wanted:
            old.unlink()
    for name, data in recipes.items():
        path = folder / f"{name}.json"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(f"{folder.relative_to(ROOT)}: {len(recipes)} recipes")


if __name__ == "__main__":
    write(KINETIC, milling())
