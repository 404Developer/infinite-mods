"""Check the exported wearable items and rigs without launching a server or rebuilding art."""

import json
from pathlib import Path


MODS = Path(__file__).resolve().parents[3] / "mods"
BANDS = ("", "_Low", "_Half", "_Full")
HELMET = {"HeadAccessory", "EarAccessory", "Ear", "Haircut"}

# Each of these models uses independent top-level sockets. Keep this list independent
# of the generators so omitting a bone or changing the item slot cannot update the test.
CAPS = {"Kinetic_Conductor_Cap", "Kinetic_Stockkeeper_Cap"}
RIGS = {
    **{name: ("Head", {"Head"}, {"HeadAccessory", "EarAccessory", "Haircut"}) for name in sorted(CAPS)},
    "Kinetic_Cardboard_Helmet": ("Head", {"Head"}, HELMET),
    "Kinetic_Cardboard_Chestpiece": ("Chest", {"Chest"}, {"Cape", "Overtop"}),
    "Kinetic_Cardboard_Gloves": ("Hands", {"L-Hand", "R-Hand"}, {"Gloves"}),
    "Kinetic_Cardboard_Boots": ("Legs", {"L-Calf", "R-Calf", "L-Foot", "R-Foot"}, {"Shoes"}),
    "Kinetic_Engineer_Goggles": ("Head", {"Head"}, {"HeadAccessory", "EarAccessory"}),
    "Kinetic_Adamantite_Diving_Helmet": ("Head", {"Head"}, HELMET),
    **{"Kinetic_" + grade + "Diving_Boots": ("Legs", {"L-Calf", "R-Calf", "L-Foot", "R-Foot"}, {"Shoes"})
       for grade in ("", "Adamantite_")},
    **{"Kinetic_" + grade + "Diving_Gloves": ("Hands", {"L-Hand", "R-Hand"}, {"Gloves"})
       for grade in ("", "Adamantite_")},
    "Kinetic_Copper_Backtank": ("Chest", {"Chest"}, {"Cape", "Overtop"}),
    "Kinetic_Adamantite_Backtank": ("Chest", {"Chest"}, {"Cape", "Overtop"}),
    "Kinetic_Diving_Helmet": ("Head", {"Head"}, HELMET),
    "Circuitry_Utility_Pack": ("Chest", {"Chest"}, {"Cape", "Overtop"}),
    "Circuitry_Airframe_Helmet": ("Head", {"Head"}, HELMET),
    "Circuitry_Airframe_Harness": ("Chest", {"Chest", "Belly", "L-Arm", "R-Arm"}, {"Cape", "Overtop"}),
    "Circuitry_Airframe_Gloves": ("Hands", {"L-Forearm", "R-Forearm", "L-Hand", "R-Hand"}, {"Gloves"}),
    "Circuitry_Airframe_Greaves": (
        "Legs", {"Pelvis", "L-Thigh", "R-Thigh", "L-Calf", "R-Calf", "L-Foot", "R-Foot"},
        {"Pants", "Overpants", "Shoes"},
    ),
}
BONES = set().union(*(bones for _, bones, _ in RIGS.values()))
IDENTITY = {"x": 0, "y": 0, "z": 0, "w": 1}


def _check_descendants(node):
    for child in node.get("children", []):
        if child["name"] in BONES or child["shape"]["settings"].get("isPiece"):
            raise ValueError(f"unexpected nested attachment {child['name']} under {node['name']}")
        _check_descendants(child)


def _check_shell(root, goggles, cap):
    # The main shell uses axis-aligned boxes directly under the socket. Ignore moving
    # details and the socket's carry position when measuring the fit on the player.
    boxes = [
        n for n in root["children"] if n["shape"]["type"] == "box" and n["shape"]["visible"]
        and n["shape"]["textureLayout"] and n["orientation"] == IDENTITY
    ]
    bone = root["name"]
    if not boxes:
        raise ValueError(f"{bone} has no visible shell")
    # Each shell should straddle its socket within a block (32 units) in each direction.
    # The head needs full width and depth, but goggles cover just the eye band vertically.
    clearance = (15, 4 if goggles else 14, 14) if bone == "Head" else (2, 2, 2)
    for axis, margin in zip("xyz", clearance):
        low, high = float("inf"), -float("inf")
        for box in boxes:
            shape = box["shape"]
            center = box["position"][axis] + shape["offset"][axis]
            radius = shape["settings"]["size"][axis] * shape["stretch"][axis] / 2
            low, high = min(low, center - radius), max(high, center + radius)
        # A peaked cap covers the crown above the eyes. It must leave the face unobstructed.
        if cap and bone == "Head" and axis == "y":
            if not (3 <= low <= 8 and 17 <= high <= 26):
                raise ValueError(f"cap misses the crown, local span {low:g} to {high:g}")
            continue
        if not (-32 <= low <= -margin and margin <= high <= 32):
            raise ValueError(f"{bone} shell misses its socket on {axis}, local span {low:g} to {high:g}")
        if bone == "Head" and abs((low + high) / 2) > 4:
            raise ValueError(f"headgear is off center on {axis}, local span {low:g} to {high:g}")


def _check_rig(model, bones, goggles, cap=False):
    if model.get("format", "character") != "character":
        raise ValueError("expected a character model")
    names = [root["name"] for root in model["nodes"]]
    if sorted(names) != sorted(bones):
        raise ValueError(f"expected sockets {sorted(bones)}, found {names}")
    for root in model["nodes"]:
        bone, shape = root["name"], root["shape"]
        # A regular group named Head can capture the player's hair at the feet.
        if shape["type"] != "none" or shape["settings"].get("isPiece") is not True:
            raise ValueError(f"{bone} must be a shape of type none with settings.isPiece true")
        if not shape["visible"]:
            raise ValueError(f"{bone} hides the wearable")
        if shape["stretch"] != {"x": 1, "y": 1, "z": 1} or root["orientation"] != IDENTITY:
            raise ValueError(f"{bone} requires unit stretch and identity orientation")
        _check_descendants(root)
        _check_shell(root, goggles, cap)


def _check_item(base, slot, bones, hidden):
    mod = base.split("_", 1)[0].lower()
    resources = MODS / mod / "src/main/resources"
    common = resources / "Common"
    title = f"{mod}.items.{base}"
    items = resources / "Server/Item/Items/Infinite"
    model = None
    for suffix in BANDS if mod == "circuitry" else ("",):
        key = base + suffix
        item = json.loads((items / f"{key}.json").read_text(encoding="utf-8"))
        armor = item["Armor"]
        if armor["ArmorSlot"] != slot or set(armor["CosmeticsToHide"]) != hidden:
            raise ValueError(f"{key} needs slot {slot} and hidden cosmetics {sorted(hidden)}")
        text = item["TranslationProperties"]
        if text["Name"] != title + ".name" or text["Description"] != title + ".description":
            raise ValueError(f"{key} must keep the base title and description")
        if not (common / item["Texture"]).is_file():
            raise ValueError(f"{key} has a missing wearable texture")
        if not suffix:
            model = item["Model"]
            rig = json.loads((common / model).read_text(encoding="utf-8"))
            _check_rig(rig, bones, base == "Kinetic_Engineer_Goggles", base in CAPS)
        elif item["Model"] != model:
            raise ValueError(f"{key} must share its uncharged rig")


def check_wearables():
    """Check the on-disk items and all charge states, reporting each broken rig together."""
    errors = []
    for base, contract in RIGS.items():
        try:
            _check_item(base, *contract)
        except (KeyError, OSError, TypeError, ValueError) as error:
            errors.append(f"{base} - {error}")
    if errors:
        raise ValueError("Wearable asset checks failed\n" + "\n".join(errors))


if __name__ == "__main__":
    check_wearables()
    print(f"Checked {len(RIGS)} wearable rigs and their charge states.")
