"""Generates the item files that there are many alike of: a dust of every metal, say.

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


def dusts() -> dict[str, dict]:
    out = {}
    for kind in ("Dust", "Dust_Small"):
        for metal in ORES:
            item = f"Circuitry_{kind}_{metal}"
            out[item] = material("circuitry", item, f"Circuitry_{kind}", kind, f"{kind}_{metal}", "ISS_Blocks_Gravel")
    return out


def plates() -> dict[str, dict]:
    return {
        f"Kinetic_Plate_{metal}": material("kinetic", f"Kinetic_Plate_{metal}", "Kinetic_Plate", "Plate", f"Plate_{metal}", "ISS_Items_Ingots")
        for metal in PLATES
    }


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
    write(CIRCUITRY / "Dusts", dusts())
