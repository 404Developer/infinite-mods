"""Build just the Signal Source and Signal Display with python tools/art/signal_indicators.py."""

import json

import numpy as np

from build import (SIGNALS, Box, Model, held_item, hitbox_json, painter, px, render_icon, save_png,
                   sh, solid, spatial, write_json, write_report, write_small_json)
from infinite_art.model import SIDES
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC


BLOCKS = "Blocks/Infinite/Signals"
OUT = SIGNALS / "Common" / BLOCKS
ITEMS = SIGNALS / "Server/Item/Items/Infinite"


@spatial
def source_panel(face, w, h, where, seed):
    """Continuous four-texel traces meet a recessed, always-lit centre on each face."""
    y, x = np.indices((h, w))
    u, v = np.minimum(x, w - 1 - x), np.minimum(y, h - 1 - y)
    edge = np.minimum(u, v)
    near = np.maximum(u, v)
    light = {"top": 2, "front": 1, "left": 1}.get(face, 0)
    panel = px.fill(w, h, CARBON, 2)
    panel[edge < 2, :3] = CARBON(1)
    panel[(edge == 1) & (u + v >= 4), :3] = CARBON(2 + light)
    # Porcelain corner plates with bevelled tips around the central socket.
    corner = (edge >= 3) & (near < 12) & (u + v <= 18)
    panel[corner, :3] = CERAMIC(light + 1)
    panel[corner & (edge == 3), :3] = CERAMIC(light + 2)
    panel[(near == 12) & (edge < 8), :3] = CARBON(0)
    panel[near == 13, :3] = CARBON(2)
    panel[near >= 14, :3] = CABLE_RED(4)
    panel[(edge >= 10) & (u + v >= 23), :3] = CARBON(0)
    panel[(edge >= 12) & (u + v >= 25), :3] = CABLE_RED(5)
    return panel


def source():
    return Model([Box("Source", (0, 16, 0), size=(32, 32, 32), paint=source_panel(), shading="fullbright")])


# A narrow one keeps the two-digit readings centred.
DIGITS = (
    ("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
    ("010", "110", "010", "010", "010", "010", "111"),
    ("11110", "00001", "00001", "01110", "10000", "10000", "11111"),
    ("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
    ("10010", "10010", "10010", "11111", "00010", "00010", "00010"),
    ("11111", "10000", "10000", "11110", "00001", "00001", "11110"),
    ("01110", "10000", "10000", "11110", "10001", "10001", "01110"),
    ("11111", "00001", "00010", "00100", "00100", "00100", "00100"),
    ("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
    ("01110", "10001", "10001", "01111", "00001", "00001", "01110"),
)


def numeral(digit):
    """Double each stroke and join diagonal corners with a single step."""
    cells = np.array([list(row) for row in DIGITS[digit]]) == "1"
    mask = cells.repeat(2, axis=0).repeat(2, axis=1)
    for y in range(2, mask.shape[0], 2):
        for x in range(2, mask.shape[1], 2):
            corner = mask[y-1:y+1, x-1:x+1]
            if (corner[0, 0] and corner[1, 1]) or (corner[1, 0] and corner[0, 1]):
                corner[:] = True
    return mask


@painter
def readout(face, w, h, seed, level, top=False):
    """Centre the number without a leading zero. The top scale reads in groups of five."""
    panel = px.fill(w, h, CARBON, 0)
    panel[:, :4, :3] = panel[:, -4:, :3] = CARBON(1)
    px.border(panel, CARBON, 0, 0, w - 1, h - 1, 2)
    digits = [numeral(int(d)) for d in str(level)]
    width = sum(d.shape[1] for d in digits) + 2 * (len(digits) - 1)
    x, y = (w - width) // 2, 3 if top else (h - 14) // 2
    for digit in digits:
        panel[y:y+14, x:x+digit.shape[1], :3][digit] = CABLE_RED(5)
        x += digit.shape[1] + 2
    if top:
        for i in range(15):
            x = (w - 17) // 2 + i + i // 5
            panel[19:21, x, :3] = CABLE_RED(4) if i < level else CARBON(4)
    return panel


def display(level):
    # The foot meets a wire at floor height, keeping the four screens clear above it.
    body = solid(CARBON, 2)
    ceramic = solid(CERAMIC, 3)
    return Model([
        *sh.slab("Foot", sh.rounded(32, 32, (4, 3, 2, 1)), 0, 2, body),
        *sh.slab("Seat", sh.rounded(28, 28), 2, 3, ceramic),
        Box("Sides", (0, 12, 0), size=(26, 18, 26), faces=SIDES, paint=readout(level), shading="fullbright"),
        *sh.slab("Rim", sh.rounded(28, 28), 21, 22, ceramic),
        Box("Top", (0, 22.5, 0), size=(24, 1, 24),
            paint={"top": readout(level, top=True), "*": body}, shading="fullbright"),
    ])


def texture(name):
    return {"CustomModelTexture": [{"Texture": f"{BLOCKS}/{name}.png", "Weight": 1}]}


def item(name, model, ingredients, states=None, boxes=None):
    key = "Signals_" + name
    if model.texture is None:
        model.pack()
    write_report(key, model, px.SIGNALS)
    write_small_json(OUT / f"{name}.blockymodel", model.to_json())
    save_png(model.texture, OUT / f"{name}.png")
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(model, yaw=-32, pitch=32), SIGNALS / "Common" / icon)

    data = json.loads((ITEMS / "Signals_Lamp.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {k: f"signals.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    data.update(Icon=icon, **held_item(SIGNALS, key, model))
    data["Recipe"]["Input"] = [{"ItemId": k, "Quantity": qty} for k, qty in ingredients]
    data["Recipe"]["OutputQuantity"] = 1
    block = data["BlockType"]
    block.update(CustomModel=f"{BLOCKS}/{name}.blockymodel", **texture(name),
                 BlockEntity={"Components": {"InfiniteSignalTimer": {}}})
    del block["State"]
    if states:
        block["State"] = {"Definitions": states}
        block["VariantRotation"] = "NESW"
    if boxes:
        write_json(SIGNALS / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
        block["HitboxType"] = key
    write_json(ITEMS / f"{key}.json", data)


def build_indicators():
    item("Constant", source(), [("Ingredient_Bar_Copper", 1), ("Ingredient_Crystal_Red", 1), ("Signals_Wire", 4)])
    idle = display(0)
    idle.pack()
    states = {}
    for level in range(1, 16):
        model = display(level)
        model.pack()
        assert model.to_json() == idle.to_json()
        label = f"Display_Level{level}"
        write_report(label, model, px.SIGNALS)
        save_png(model.texture, OUT / f"{label}.png")
        states[f"Level{level}"] = texture(label)
    item("Display", idle, [("Ingredient_Bar_Iron", 1), ("Signals_Wire", 2), ("Ingredient_Crystal_Red", 1)],
         states, [((-16, 0, -16), (16, 2, 16)), ((-14, 2, -14), (14, 23, 14))])


if __name__ == "__main__":
    build_indicators()
