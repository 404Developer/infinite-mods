"""The refinery's solid products. Run python tools/art/oil_products.py."""

import json

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, quat, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET

ITEMS = b.CIRCUITRY / "Server/Item/Items/Infinite/Refining"
MATERIALS = b.CIRCUITRY / "Common/Items/Infinite"


@b.painter
def weave(face, w, h, seed):
    x, y = px.grid(w, h)
    cross = (x // 2 + y // 2) % 2 == 0
    lit = np.where(cross, x % 2, y % 2) == 0
    ridge = (x + y > 11) & (x + y < 19)
    img = px.image(FRAME, np.where(lit, 2 + ridge, 0 + ridge))
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 4, 3, 1, 0)
    for x in (2, w - 4):
        for y in (2, h - 4):
            px.rect(img, DEEP_TEAL, 1, x, y, x + 1, y + 1)
            px.put(img, EMERALD, 2, x, y)
    return img


def carbon():
    """Two sheets of cross-woven carbon with brass edge clamps."""
    sheet = {**b.metal(FRAME, 2), "top": weave(), "bottom": weave()}
    return Model([
        Box("Lower", (0, 1, 0), rot=quat("y", -12), size=(24, 2, 18), paint=sheet),
        Box("Upper", (0, 3, 0), size=(24, 2, 18), paint=sheet),
        *[Box("Clip", (10 * s, 4.5, 0), size=(3, 1, 6), paint=b.metal(AMBER)) for s in (-1, 1)],
    ])


@b.painter
def wafer(face, w, h, seed):
    """Diced blue silicon with saw lines and a shifting violet reflection."""
    x, y = px.grid(w, h)
    edge = (x % 5 == 0) | (y % 5 == 0)
    img = px.image(COBALT, np.where(edge, 0, 2 + ((x + y) // 5) % 3))
    img[(~edge) & (x + y >= 16) & (x + y <= 21), :3] = VIOLET(1)
    img[(~edge) & ((x + y == 13) | (x + y == 23)), :3] = TEAL(3)
    return img


def silicon():
    """A pair of octagonal wafers with an alignment flat and a silver edge."""
    parts = []
    for i, x in enumerate((-2, 2)):
        mask = sh.rounded(22, 22, (6, 4, 3, 2, 1, 1))
        mask[:, :2] = False
        parts += sh.slab(f"Die_{i}", mask, i * 3, i * 3 + 2, b.metal(PEARL, 1), (x, -x))
        parts.append(Box("Wafer", (x, i * 3 + 2.5, 1 - x), size=(18, 1, 16),
                         paint={**b.metal(COBALT, 1), "top": wafer()}))
    return Model(parts)


@b.painter
def polymer(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(PEARL, np.where((x + y) % 11 < 3, 4, 2))
    px.border(img, PEARL, 0, 0, w - 1, h - 1, 4, 4, 1, 0)
    for u in range(3, w - 2, 4):
        px.rect(img, PEARL, 1, u, 3, u, h - 4)
        px.rect(img, PEARL, 3, u + 1, 3, u + 1, h - 4)
    return img


def plastic():
    """A compact stack of milky moulded blanks with two teal packing bands."""
    parts = []
    coat = {**b.metal(PEARL, 2), "top": polymer()}
    for i in range(3):
        parts += sh.slab(f"Blank_{i}", sh.rounded(24, 14, (1,)), 3 * i, 3 * i + 3, coat)
    for x in (-6, 6):
        for z in (-7.5, 7.5):
            parts.append(Box("Band", (x, 4.5, z), size=(3, 9, 1), paint=b.metal(DEEP_TEAL)))
        parts.append(Box("Loop", (x, 9.5, 0), size=(3, 1, 16), paint=b.metal(EMERALD)))
    return Model(parts)


def build_oil_products():
    seed = b._made[0]
    try:
        for name, factory, pitch in (("Carbon_Sheet", carbon, 46), ("Silicon", silicon, 47), ("Plastic", plastic, 31)):
            b._made[0] = 28100
            key = "Circuitry_" + name
            model = factory()
            model.pack()
            b.write_report(key, model, px.CIRCUITRY + (COBALT, TEAL))
            b.write_small_json(MATERIALS / f"{name}.blockymodel", model.to_json())
            save_png(model.texture, MATERIALS / f"{name}.png")
            data = json.loads((ITEMS / "Circuitry_Ingot_Electrum.json").read_text(encoding="utf8"))
            data["TranslationProperties"] = {"Name": f"circuitry.items.{key}.name",
                                             "Description": f"circuitry.items.{key}.description"}
            data["Model"] = f"Items/Infinite/{name}.blockymodel"
            data["Texture"] = f"Items/Infinite/{name}.png"
            data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
            save_png(b.render_icon(model, yaw=-28, pitch=pitch, margin=.045), b.CIRCUITRY / "Common" / data["Icon"])
            write_json(ITEMS / f"{key}.json", data)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_oil_products()
