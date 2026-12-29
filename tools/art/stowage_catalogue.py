"""Write the Stowage development checklist from the registered assets. No game install required."""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "mods/stowage/src/main/resources"
OUTPUT = ROOT / "docs/stowage/variants.md"
GROUPS = {
    "Column_Case": "S05, F02",
    "Bedroll": "B08", "Creature_Carrier": "B09",
    "Linking_Tool": "N02", "Range_Fitting": "N02", "Store_Connector": "N01", "Wall_Link": "N01",
    "Store_Input": "N03", "Store_Output": "N03", "Store_IO": "N03", "Store_Access": "N03",
    "Link_Key": "N05", "Echo_Drawer": "F05",
    "Hopper": "U06", "Pump": "U10", "Disposal": "U04",
    "Creative_Supply": "U11", "Infinite_Supply": "U11",
    "Reel_Player": "U08", "Field_Reel": "U08",
    "Crafting_Grid": "U07", "Stonecutter": "U07", "Furnace": "U07", "Smoker": "U07",
    "Stack_": "U09", "Compression": "U06",
    "Feeding": "U03", "Consumable": "U03", "Portable_Anvil": "B07", "Portable_Smithy": "B07",
    "Compactor": "U05", "Fibre_Bale": "U05", "Pressed_Felt": "U05",
    "Reservoir": "B06", "Energy_Cell": "B06",
    "Tool_Selector": "B05", "Blank_Fitting": "U01", "Input_Filter": "U02", "Output_Filter": "U02", "Magnet": "U02",
    "Nesting": "B03", "Protection": "B04", "Obsidian": "F08", "Bundle": "F04", "Crate": "F04",
    **{"Drawer_" + suffix: "F08" for suffix in ("Collector", "Pusher", "Puller", "Signal", "Overflow",
                                                  "Provider", "Spring", "Drip", "Obsidian")},
    "Compacting_Drawer": "F04", "Armoury": "F06", "Capacity_": "F07",
    "Field_Kit": "S06", "Store_Card": "C02", "Finishing_Bench": "S07", "Brush": "S07",
    "Chest": "S01", "Limited_Barrel": "S03", "Barrel": "S02", "Travel_Trunk": "S04",
    "Cistern": "S05", "Kit": "S06 · B01", "Tape": "S06", "Fluid_Drawer": "F02",
    "Drawer": "F01", "Pack": "B01", "Pickup": "U02", "Deposit": "B02", "Restock": "B02",
    "Refill": "B02", "Store_Controller": "N01 · N03 · N04", "Return_Tag": "N06",
}


def recipe(key, data, entries):
    if "Recipe" not in data:
        if key == "Stowage_Column_Case":
            return "Pack column with one tape per cistern or fluid drawer"
        if key == "Stowage_Creative_Supply":
            return "Operator issue only · Creative"
        if key == "Stowage_Infinite_Supply":
            return "Server issue only · Adventure grant required · recipe disabled"
        if key.endswith("_Pack") and len(key.split("_")) == 4:
            _, tier, shade, _ = key.split("_")
            dyes = {"Red": "Red", "Yellow": "Yellow", "Blue": "Blue", "Orange": "Red + Yellow",
                    "Green": "Blue + Yellow", "Violet": "Red + Blue"}
            return f"Fittings → Canvas on a {tier} Pack. Common flowers × 1 each ({dyes[shade]})"
        kit = key.removesuffix("_Pack") + "_Kit"
        if not key.endswith("_Pack") or kit not in entries:
            raise ValueError(f"No acquisition route for {key}")
        return f"Apply 1 × {kit} to a lower pack"
    spec = data["Recipe"]
    bench = spec["BenchRequirement"]
    if not any(b["Id"] == "Workbench" and "Workbench_Tinkering" in b["Categories"] for b in bench):
        raise ValueError(f"Unexpected station for {key}")
    parts = [f"{i['Quantity']} × {i.get('ItemId') or i.get('ResourceTypeId')}" for i in spec["Input"]]
    quantity = spec["OutputQuantity"]
    return ", ".join(parts) + (f" → {quantity}" if quantity != 1 else "")


def render():
    labels = {}
    for file in sorted((ASSETS / "Server/Languages/en-US").glob("*.lang")):
        for line in file.read_text(encoding="utf-8").splitlines():
            if " = " in line:
                key, value = line.split(" = ", 1)
                labels[file.stem + "." + key] = value
    files = sorted((ASSETS / "Server/Item/Items/Infinite").glob("Stowage_*.json"))
    entries = {file.stem: json.loads(file.read_text(encoding="utf-8")) for file in files}
    recipes = sum("Recipe" in item for item in entries.values())
    placeable = sum("BlockType" in item for item in entries.values())
    lines = [
        "# Stowage · registered items and recipes",
        "",
        "[Gameplay groups and reference revisions](coverage.md#reference-snapshots) · "
        "[Controls and test evidence](development.md) · "
        "[Field Guide](https://github.com/404Developer/infinite-docs/blob/feature/stowage/Stowage.md)",
        "",
        f"**{len(entries)} items · {placeable} placeable · {recipes} Workbench recipes**",
        "",
        "Each row is an open gameplay check. The item link opens its actual definition. "
        "Use Tinkering at the Workbench unless the row names another route, such as an upgrade or server issue. "
        "The output is one item unless shown otherwise. A recipe in the jar still needs a crafting trial.",
        "",
        "Regenerate with `python tools/art/stowage_catalogue.py" + chr(96)
        + " after changing the assets. Add `--check` to verify this list.",
        "",
        "| Icon | Item ID | Group | Ingredients or upgrade | Expected behaviour |",
        "| --- | --- | --- | --- | --- |",
    ]
    for file in files:
        key = file.stem
        item = entries[key]
        group = next(value for name, value in GROUPS.items() if "_" + name in key)
        lang = item["TranslationProperties"]
        icon = ASSETS / "Common" / item["Icon"]
        if not icon.is_file():
            raise FileNotFoundError(icon)
        lines.append(f"| ![{labels[lang['Name']]}](../../{icon.relative_to(ROOT).as_posix()}) "
                     f"| [{key}](../../{file.relative_to(ROOT).as_posix()}) | {group} "
                     f"| {recipe(key, item, entries)} | {labels[lang['Description']]} |")
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    text = render()
    if args.check:
        if OUTPUT.read_text(encoding="utf-8") != text:
            raise SystemExit("Stowage variants are stale. Run python tools/art/stowage_catalogue.py")
    else:
        OUTPUT.write_text(text, encoding="utf-8", newline="\n")
    print(text.splitlines()[4])
