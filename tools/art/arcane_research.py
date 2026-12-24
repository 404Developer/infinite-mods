"""A violet crystal spectroscope with the standard laboratory footprint and animation rig."""
import json
from unittest.mock import patch

import augmentations as lab
import build as b
from infinite_art.model import save_png, write_json
from infinite_art.pixel import VIOLET, AMBER, METALS
from infinite_art.upgrade_lab_screen import stock_panel

NAME = "Arcane_Research_Station"
ITEM = "Circuitry_" + NAME


def build_arcane_station():
    # The same casing gives both instruments exactly the same attachment points and targets.
    data = json.loads((lab.ITEMS / "Circuitry_Research_Station.json").read_bytes())
    data["TranslationProperties"] = {k: f"circuitry.items.{ITEM}.{k.lower()}" for k in ("Name", "Description")}
    data["Recipe"]["Input"] = [
        {"ItemId": "Circuitry_" + part, "Quantity": 1}
        for part in ("Machine_Frame", "Optic_Lens", "Rune_Crystal", "Prism_Cell")
    ]
    block = data["BlockType"]
    components = block["BlockEntity"]["Components"]
    components["CircuitryLab"]["Arcane"] = True
    components["InfiniteAssembly"]["Screen"] = ITEM
    states = block["State"]["Definitions"]
    states["Working"]["Light"] = {"Color": "#727"}
    data["Icon"] = f"Icons/ItemsGenerated/{ITEM}.png"
    initial = b._made[0]
    try:
        with patch.multiple(lab, TEAL=VIOLET, DEEP_TEAL=VIOLET, AMBER=METALS["Gold"], EMERALD=AMBER):
            b._made[0] = 54000
            full = lab.research(False)
            b._made[0] = 54000
            live = lab.research(True)
            seated, _ = lab.fit(lab.RESEARCH, full.nodes[0])
            for suffix, model in (("", full), ("_Fit", seated), ("_Base", lab.controller(lab.RESEARCH)), ("_On", live)):
                model.pack()
                stem = lab.FOLDER + NAME + suffix
                b.write_small_json(lab.COMMON / (stem + ".blockymodel"), model.to_json())
                save_png(model.texture, lab.COMMON / (stem + ".png"))
            for item in (block, *states.values()):
                item["CustomModel"] = item["CustomModel"].replace(lab.RESEARCH, NAME)
                for texture in item["CustomModelTexture"]:
                    texture["Texture"] = texture["Texture"].replace(lab.RESEARCH, NAME)
            data.update(b.held_item(lab.ROOT, ITEM, full, miniature=True, center_height=True))
            save_png(b.render_icon(full, yaw=-31, pitch=21, margin=.035), lab.COMMON / data["Icon"])
    finally:
        b._made[0] = initial
    write_json(lab.ITEMS / (ITEM + ".json"), data)
    pages = lab.COMMON / "UI/Custom/Pages/Infinite"
    layout = (pages / "Circuitry_Research_Station.ui").read_text(encoding="utf8")
    stock = stock_panel(False).replace("\n", "\n  ")
    layout = layout.replace("Label #Capacity {", stock + "\n      Label #Capacity {")
    (pages / (ITEM + ".ui")).write_text(layout.replace("lab.research.title", "lab.arcane.title"), encoding="utf8")


if __name__ == "__main__":
    build_arcane_station()
