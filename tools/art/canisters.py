"""Silver canisters shared by the machines. Run python tools/art/canisters.py."""

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, save_png, write_json
from infinite_art.pixel import AMBER, COBALT, FRAME, PEARL, RED, STEEL, TEAL

from industrial_fluids import PORTABLE as LIQUIDS

RAMPS = px.KINETIC + px.CIRCUITRY


@b.painter
def chrome(face, w, h, seed):
    """A narrow white glint across the bright side of a pressed steel fitting."""
    x, y = px.grid(w, h)
    glint = (x + y // 3 + seed) % 9
    img = px.image(STEEL, np.where(glint <= 2, 4, np.where(glint == 3, 1, 3)))
    img[glint == 1, :3] = PEARL(4)
    img[0, :, :3] = PEARL(3)
    if h > 1:
        img[-1, :, :3] = FRAME(2)
    return img


@b.painter
def window(face, w, h, seed, fill):
    """A recessed gauge with meniscus, corner reflections and three short measuring ticks."""
    x, y = px.grid(w, h)
    edge = np.minimum(np.minimum(x, w - x - 1), np.minimum(y, h - y - 1))
    img = px.image(FRAME, np.where(edge > 1, 3, 1))
    img[(x + y) % 10 < 2, :3] = STEEL(3)
    img[(edge == 0), :3] = FRAME(0)
    img[(edge == 1) & (y > 1), :3] = STEEL(1)
    if fill:
        water = fill == "Water"
        rim, liquid = LIQUIDS.get(fill, (COBALT, TEAL) if water else (RED, AMBER))
        surface = 3 + ((x // 3) % 2)
        wet = (edge > 0) & (y >= surface)
        img[wet, :3] = rim(3)
        img[wet & (edge == 1), :3] = rim(1)
        img[wet & (y == surface), :3] = liquid(3 if water else 4)
        img[wet & (y == surface + 1), :3] = liquid(1 if water else 2)
        if fill in LIQUIDS:
            img[wet & (edge >= 2) & ((x * 2 + y) % 7 < 3), :3] = rim(2)
            px.rect(img, liquid, 3, 6, 7, 7, 7)
        elif water:
            px.put(img, TEAL, 2, 5, 8)
            px.put(img, TEAL, 3, 7, 6)
        else:
            img[wet & (edge >= 2) & ((x * 2 + y) % 7 < 3), :3] = AMBER(1)
            px.rect(img, AMBER, 3, 6, 7, 7, 7)
    for row in (4, 7, 10):
        px.rect(img, PEARL, 3, w - (4 if row == 7 else 3), row, w - 2, row)
    px.rect(img, PEARL, 4, 2, 2, 2, 6)
    px.put(img, PEARL, 4, 3, 2)
    px.put(img, PEARL, 2, 2, 8)
    return img


@b.painter
def cap(face, w, h, seed, ramp):
    img = px.fill(w, h, FRAME, 0)
    for x in range(w):
        px.rect(img, STEEL, 4 if x % 2 == 0 else 1, x, 0, x, h - 2)
    px.rect(img, ramp, 2, 0, h - 1, w - 1, h - 1)
    return img


def canister(fill):
    """A folded handle beside the knurled cap leaves the view through either face clear."""
    b._made[0] = 3080
    steel = {**b.metal(STEEL), "*": chrome()}
    graphite = b.metal(FRAME, 1)
    accent = LIQUIDS[fill][0] if fill in LIQUIDS else {"": STEEL, "Water": COBALT, "Lava": AMBER}[fill]
    body = sh.rounded(16, 8, (1,))
    band = sh.rounded(18, 10, (2, 1))
    parts = [
        *sh.slab("Boot", body, 0, 1, graphite),
        *sh.slab("LowerRim", band, 1, 3, steel),
        *sh.slab("Flask", body, 3, 17, steel),
        *sh.slab("UpperRim", band, 17, 19, steel),
        *sh.slab("Shoulder", body, 19, 20, b.metal(PEARL, 2)),
        Box("Neck", (-4, 20.5, 0), size=(6, 1, 6), paint=graphite),
        Box("Cap", (-4, 22.5, 0), size=(7, 3, 7), paint={**steel, "*": cap(accent)}),
        Box("Seal", (-4, 24.5, 0), size=(5, 1, 5), paint=b.metal(accent)),
        Box("Grip", (4, 25, 0), size=(8, 2, 4), paint=graphite),
    ]
    for x in (1, 7):
        parts.append(Box("Lug", (x, 22, 0), size=(2, 4, 4), paint=steel))
    lens = window(fill)
    for sign in (-1, 1):
        parts += [
            Box("Bezel", (0, 10, 4.5 * sign), size=(14, 14, 1), paint=graphite),
            Box("Glass", (0, 10, 5.5 * sign), size=(12, 12, 1),
                paint={**graphite, "front": lens, "back": lens}),
            Box("Latch", (8.5 * sign, 10, 0), size=(1, 10, 4), paint=graphite),
            Box("Catch", (9.5 * sign, 11, 0), size=(1, 6, 2), paint=b.metal(accent)),
        ]
    return Model(parts)


def build_canisters():
    seed = b._made[0]
    try:
        mesh = None
        for fill in ("", "Water", "Lava", *LIQUIDS):
            part = "Canister" + ("_" + fill if fill else "")
            key = "Infinite_" + part
            model = canister(fill)
            model.pack()
            b.write_report(key, model, RAMPS)
            if mesh is None:
                mesh = model.to_json()
                b.write_small_json(b.API / "Common/Items/Infinite/Canister.blockymodel", mesh)
            else:
                assert model.to_json() == mesh, key
            item = {
                "TranslationProperties": {"Name": f"infinite.items.{key}.name", "Description": f"infinite.items.{key}.description"},
                "Categories": ["Infinite.Tools"],
                "Icon": f"Icons/ItemsGenerated/{key}.png",
                "IconProperties": {"Scale": .9, "Rotation": [22.5, 45, 22.5], "Translation": [0, -4]},
                "Model": "Items/Infinite/Canister.blockymodel",
                "Texture": f"Items/Infinite/{part}.png",
                "PlayerAnimationsId": "Item",
                "MaxStack": 16,
                "Interactions": {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "Infinite_CanisterUse"}]}},
            }
            if not fill:
                item["Recipe"] = {
                    "Input": [{"ItemId": "Ingredient_Bar_Iron", "Quantity": 2},
                              {"ItemId": "Ingredient_Bar_Copper", "Quantity": 1}],
                    "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tools"]}],
                }
            save_png(model.texture, b.API / "Common" / item["Texture"])
            save_png(b.render_icon(model, yaw=-25, pitch=16, margin=.045), b.API / "Common" / item["Icon"])
            write_json(b.API / f"Server/Item/Items/Infinite/{key}.json", item)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_canisters()
