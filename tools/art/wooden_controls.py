"""The wooden button and pressure plate: the ordinary shapes with planked tops.

    python tools/art/wooden_controls.py
"""

import json
from shutil import copyfile

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import write_json

ITEMS = b.SIGNALS / "Server/Item/Items/Infinite"


@b.spatial
def planks(face, w, h, where, seed, width):
    """Boards along X, each with its own shade, a dark joint between them and short grain marks."""
    x, _, z = where.transpose(2, 0, 1)
    if face != "top":
        return px.fill(w, h, px.HONEY, 2)
    board = np.floor((z + 64 * width) / width).astype(int)
    row = np.floor(z + 64 * width).astype(int) % width
    tone = np.where(board % 2 == 0, 4, 5)
    grain = (np.floor(x + 5 * board + 64).astype(int) % 11 < 4) & (row == width // 2)
    tone = np.where(grain, tone - 1, tone)
    tone = np.where(row == width - 1, 2, tone)
    return px.image(px.HONEY, tone)


def wooden_button(down):
    return b.signal_button(down, planks(4))


def wooden_plate(down):
    return b.signal_plate(down, planks(6))


def wooden(name):
    """Mark the part for the code and let it sound like what it is made of."""
    path = ITEMS / f"Signals_{name}.json"
    data = json.loads(path.read_text(encoding="utf-8"))
    block = data["BlockType"]
    block.update(BlockSoundSetId="Wood", BlockParticleSetId="Wood", ParticleColor="#947C5E")
    for part in ("InfiniteSignalPart", "InfiniteSignalLogic"):
        if part in block["BlockEntity"]["Components"]:
            block["BlockEntity"]["Components"][part]["Wooden"] = True
    return path, data


def build_wooden_controls():
    old, b._made[0] = b._made[0], 47200
    try:
        name = "Wooden_Button"
        copyfile(ITEMS / "Signals_Button.json", ITEMS / f"Signals_{name}.json")
        b.build_switch(name, wooden_button)
        path, data = wooden(name)
        text = json.dumps(data).replace("signals.items.Signals_Button.", f"signals.items.Signals_{name}.")
        data = json.loads(text)
        data.update(Icon=f"Icons/ItemsGenerated/Signals_{name}.png",
                    Model=f"Items/Infinite/Signals/{name}_Held.blockymodel", Texture=f"Items/Infinite/Signals/{name}_Held.png")
        data["Recipe"]["Input"] = [{"ItemId": "Ingredient_Stick", "Quantity": 2}, {"ItemId": "Ingredient_Crystal_Red", "Quantity": 1}]
        data["BlockType"]["HitboxType"] = f"Signals_{name}"
        write_json(path, data)
        b.edit_item_of_many_states(b.SIGNALS, f"Signals_{name}", lambda block: None)

        name = "Wooden_Pressure_Plate"
        rest, states = b.plate_states(name, wooden_plate, 28, True)
        b.logic_item(name, 3, wooden_plate(False), [((-14, 0, -14), (14, 4, 14))], rest, states,
                     [("Ingredient_Stick", 3), ("Ingredient_Crystal_Red", 1)])
        path, data = wooden(name)
        write_json(path, data)
        b.edit_item_of_many_states(b.SIGNALS, f"Signals_{name}", lambda block: None)
    finally:
        b._made[0] = old


if __name__ == "__main__":
    build_wooden_controls()
