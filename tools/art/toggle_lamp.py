"""The Toggle Lamp: a caged round lens that each pulse switches on or off. Its red band shows the input.

    python tools/art/toggle_lamp.py
"""

import json

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, write_json

ITEM = "Signals_Toggle_Lamp"
OUT = b.SIGNALS / "Common/Blocks/Infinite/Signals"
ITEMS = b.SIGNALS / "Server/Item/Items/Infinite"
# Lit or not, then powered or not. The names are what a saved block keeps.
STATES = {"default": (False, False), "On": (True, False), "High": (False, True), "OnHigh": (True, True)}


def lens(u, v, live, reach):
    """A round pane with a dark rim, a heavy ring round the middle and light that gathers in the centre."""
    r = np.hypot(u, v)
    if live:
        tone = np.select([r > reach - 2, r > reach - 4, r > reach - 6], [7, 8, 10], default=11)
    else:
        tone = np.select([r > reach - 2, r > reach - 4, r > reach - 6], [2, 3, 4], default=5)
        tone = tone + ((u + v < -3) & (r < reach - 2)).astype(int)
    img = px.image(px.HONEY, tone)
    img[(abs(r - reach * .52) < .6), :3] = px.HONEY(9 if live else 1)
    glint = (abs(u + reach * .42) < 2) & (abs(v + reach * .5) < 1)
    img[glint, :3] = px.HONEY(11 if live else 8)
    img[r > reach, :3] = px.CARBON(1)
    return img


@b.spatial
def core(face, w, h, where, seed, live):
    x, y, z = where.transpose(2, 0, 1)
    if face in ("top", "bottom"):
        return px.fill(w, h, px.CARBON, 1)
    side = x if face in ("front", "back") else z
    return lens(side, 16 - y, live, 10)


@b.spatial
def cap(face, w, h, where, seed, live, high):
    """Ceramic lid and foot. A band on every side turns bright red while the lamp is powered."""
    x, y, z = where.transpose(2, 0, 1)
    if face in ("top", "bottom"):
        edge = 16 - np.maximum(abs(x), abs(z))
        tone = np.select([edge < 1, edge < 2, edge < 5], [2, 4, 3], default=1)
        tone[(edge > 2) & (edge < 5) & (abs(abs(x) - abs(z)) < 1)] = 1
        tone[(edge > 2) & (edge < 5) & ((abs(x) < .6) | (abs(z) < .6))] = 2
        img = px.image(px.CERAMIC, tone)
        inner = np.maximum(abs(x), abs(z)) < 11
        img[inner] = lens(x, z, live, 10.4)[inner]
        return img
    side = x if face in ("front", "back") else z
    upper = y.mean() > 16
    row = y - 26 if upper else y
    tone = np.select([row > 5, row < 1], [4, 1], default=3)
    tone[(abs(abs(side) - 10) < .6)] = 1
    tone[(abs(abs(side) - 9) < .6) & (row > 1) & (row < 5)] = 4
    tone[(abs(abs(side) - 13) < 1) & (abs(row - 3) < 1)] = 1
    img = px.image(px.CERAMIC, tone)
    if upper:
        band = (abs(side) < 7) & (row > 1) & (row < 5)
        img[band, :3] = px.CARBON(1)
        light = (abs(side) < 6) & (row > 2) & (row < 4)
        glow = np.where(abs(side) < 3, 5, 4) if high else np.where(abs(side) < 3, 1, 0)
        img[light] = px.image(px.SCARLET, glow)[light]
    return img


@b.spatial
def post(face, w, h, where, seed):
    x, y, z = where.transpose(2, 0, 1)
    side = abs(x) if face in ("front", "back") else abs(z)
    tone = np.where(side > 15, 4, np.where(side < 12, 1, 3))
    tone[(np.floor(y).astype(int) % 6 == 2) & (side < 15)] = 2
    return px.image(px.CERAMIC, tone)


def toggle_lamp(live, high):
    lid = cap(live, high)
    parts = [Box("Core", (0, 16, 0), size=(26, 20, 26), paint=core(live), faces=("front", "back", "left", "right"),
                 shading="fullbright" if live else "standard"),
             Box("Foot", (0, 3, 0), size=(32, 6, 32), paint=lid), Box("Lid", (0, 29, 0), size=(32, 6, 32), paint=lid)]
    parts += [Box("Post", (13 * i, 16, 13 * k), size=(6, 20, 6), paint=post(), faces=("front", "back", "left", "right"))
              for i in (-1, 1) for k in (-1, 1)]
    return Model(parts)


def build_toggle_lamp():
    old, b._made[0] = b._made[0], 47300
    try:
        looks = {}
        for state, (live, high) in STATES.items():
            name = "Toggle_Lamp" + ("" if state == "default" else "_" + state)
            model = toggle_lamp(live, high)
            model.pack()
            b.write_report(name, model, px.SIGNALS)
            model.save(OUT / f"{name}.blockymodel", OUT / f"{name}.png")
            if state == "On":
                b.save_png(b.render_icon(model), b.SIGNALS / f"Common/Icons/ItemsGenerated/{ITEM}.png")
            looks[state] = {
                "CustomModel": f"Blocks/Infinite/Signals/{name}.blockymodel",
                "CustomModelTexture": [{"Texture": f"Blocks/Infinite/Signals/{name}.png", "Weight": 1}],
                **({"Light": {"Color": "#FEB"}} if live else {}),
            }
        data = json.loads((ITEMS / "Signals_Lamp.json").read_text(encoding="utf-8"))
        data["TranslationProperties"] = {k: f"signals.items.{ITEM}.{k.lower()}" for k in ("Name", "Description")}
        data["Icon"] = f"Icons/ItemsGenerated/{ITEM}.png"
        data["Recipe"]["Input"] = [{"ItemId": "Ingredient_Bar_Copper", "Quantity": 6},
                                   {"ItemId": "Ingredient_Crystal_Red", "Quantity": 1},
                                   {"ItemId": "Ingredient_Crystal_Yellow", "Quantity": 1}]
        data["Recipe"]["OutputQuantity"] = 2
        block = data["BlockType"]
        block.update(looks.pop("default"))
        block["State"] = {"Definitions": looks}
        write_json(ITEMS / f"{ITEM}.json", data)
    finally:
        b._made[0] = old


if __name__ == "__main__":
    build_toggle_lamp()
