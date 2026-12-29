"""Dyed fleece for the Lattice applicator and cannon."""
from pathlib import Path

import numpy as np

from infinite_art.model import Model, Node, save_png, write_json
from infinite_art.pixel import PEARL
from lattice_catalog import PALETTE
from lattice_models import box


def lamb_coat():
    # Use the lamb's animation pivots so the ruff follows its head when grazing.
    ruff = Node("Neck", (0, 2, 0)).add(box("Ruff", (0, 3, 0), (28, 15, 21), PEARL))
    chest = Node("Chest", (0, 2, 0)).add(ruff)
    belly = Node("Belly", (0, 1.05, 4.05)).add(chest)
    coat = Node("Pelvis", (0, 21, 0)).add(
        belly, box("Coat", (0, 0, 0), (29, 21, 29), PEARL),
        box("Withers", (0, 10, -3), (24, 3, 20), PEARL),
        box("Fringe", (0, -10, -1), (26, 3, 23), PEARL))
    model = Model([Node("Origin").add(coat)], fmt="character")
    model.pack()
    return model


def wool(width, height):
    """Staggered curls with a dark underside, soft ridges and two-pixel fibres."""
    rng = np.random.default_rng(71543)
    y, x = np.indices((height, width))
    grain = rng.uniform(-.028, .028, (height // 2, width // 2))[y // 2, x // 2]
    rows = y // 6
    u = x + (rows % 2) * 4
    edge = np.array([0, 1, 1, 2, 2, 2, 1, 0])[u % 8]
    v = (y - edge) % 6
    fleck = rng.uniform(-.085, .085, (height // 6 + 1, width // 8 + 1))
    ridge = np.array([-.084, .023, .063, .048, -.011, -.095])[v]
    return .93 + grain + ridge + fleck[(y - edge) // 6, u // 8]


def generate(root: Path):
    folder = root / "Common/NPC/Infinite/Lattice/Fleece"
    folder.mkdir(parents=True, exist_ok=True)
    lamb = lamb_coat()
    write_json(folder / "Lamb.blockymodel", lamb.to_json())
    # The adult uses the game's changing wool attachment. A procedural swatch
    # covers every UV used by both the adult and the smaller lamb coat.
    h, w = lamb.texture.shape[:2]
    values = wool(max(192, w), max(96, h))[..., None]
    for name, (hex_rgb, *_) in PALETTE.items():
        if name == "White":
            continue
        rgb = np.array(tuple(bytes.fromhex(hex_rgb))) / 255
        texel = rgb * values + np.maximum(values - .98, 0) * (1 - rgb) * .74
        save_png(np.concatenate((texel, np.ones_like(values)), axis=-1), folder / (name + ".png"))
