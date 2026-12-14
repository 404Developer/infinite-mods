"""Build the daylight sensor and observer with python tools/art/input_sensors.py."""

import json

import numpy as np

from build import (SIGNALS, Box, Model, Node, held_item, hitbox_json, painter, px, quat, render_icon,
                   save_png, sh, solid, spatial, tilt, write_json, write_report, write_small_json)
from infinite_art.pixel import CABLE_RED, CARBON, CERAMIC, HONEY


COMMON = SIGNALS / "Common"
BLOCKS = "Blocks/Infinite/Signals"
ITEMS = SIGNALS / "Server/Item/Items/Infinite"


@painter
def sky(face, w, h, seed, level, inverted):
    """The two modes have different silhouettes even at zero output."""
    panel = px.fill(w, h, CARBON, 2)
    px.border(panel, CARBON, 0, 0, w - 1, h - 1, 0, 1, 4, 3)
    x, y = px.grid(w, h)
    x, y = x - w // 2, y - 9
    if inverted:
        # Cut a tilted crescent out of the disc. Two glints fill the open sky.
        moon = ((x + 1) ** 2 + y ** 2 <= 45) & ((x - 2) ** 2 + (y + 3) ** 2 > 33)
        panel[moon, :3] = CERAMIC(4)
        panel[moon & (y >= 5), :3] = CERAMIC(2)
        for u, v, r in ((4, -3, 2), (7, 0, 1)):
            panel[((x == u) & (abs(y - v) <= r)) | ((y == v) & (abs(x - u) <= r)), :3] = CERAMIC(3)
            panel[(x == u) & (y == v), :3] = CERAMIC(5)
    else:
        # Eight separate rays surround a warm glass sun.
        u, v = np.minimum(abs(x), abs(y)), np.maximum(abs(x), abs(y))
        rays = ((u <= 1) & (v >= 6) & (v <= 7)) | ((u >= 4) & (v <= 5))
        panel[rays, :3] = HONEY(7)
        disc = x * x + y * y <= 17
        panel[disc, :3] = HONEY(7)
        panel[disc & (x + y < -2), :3] = HONEY(9)
        panel[disc & (y >= 3), :3] = HONEY(6)

    # One texel per step, with a gap at each group of five as on the display.
    px.rect(panel, CARBON, 0, 3, 18, 21, 22)
    for i in range(15):
        column = 4 + i + i // 5
        panel[19:22, column, :3] = CABLE_RED(4) if i < level else CARBON(4)
    return panel


def daylight(level, inverted=False):
    porcelain = {"top": solid(CERAMIC, 4), "*": solid(CERAMIC, 2)}
    return Model([
        *sh.slab("Foot", sh.rounded(30, 30, (3, 2, 1)), 0, 2, solid(CARBON, 2)),
        *sh.slab("Bezel", sh.rounded(28, 28), 2, 4, porcelain),
        Box("Sky", (0, 4.5, 0), size=(25, 1, 25), shading="fullbright",
            paint={"top": sky(level, inverted), "*": solid(CARBON, 1)}),
    ])


@spatial
def lens(face, w, h, where, seed):
    """Paint one continuous iris across the stepped glass on the +Y end."""
    x, z = where[..., 0], where[..., 2]
    d = x * x + z * z
    glass = px.fill(w, h, CARBON, 1)
    glass[d < 85, :3] = CARBON(4)
    glass[d < 68, :3] = CARBON(0)
    glass[d < 52, :3] = HONEY(6)
    glass[(d < 52) & (x + z < -3), :3] = HONEY(8)
    glass[d < 30, :3] = CARBON(2)
    glass[d < 17, :3] = CARBON(0)
    glass[(d < 25) & (x + z > 4), :3] = CARBON(5)
    glass[(x + 3) ** 2 + (z + 3) ** 2 < 4, :3] = CERAMIC(5)
    glass[(x - 1) ** 2 + (z + 1) ** 2 < 1, :3] = CERAMIC(3)
    return glass


@painter
def direction(face, w, h, seed):
    """The side arrows point from the lens towards the output, even on a wall or ceiling."""
    panel = px.fill(w, h, CERAMIC, 3)
    px.rect(panel, CERAMIC, 4, 0, 0, w - 1, 0)
    px.rect(panel, CERAMIC, 2, 0, h - 1, w - 1, h - 1)
    if w >= 16:
        x, y = px.grid(w, h)
        dx = abs(x - (w - 1) / 2)
        arrow = ((dx < 2) & (y >= 3) & (y < 7)) | ((y >= 7) & (y + dx < 13))
        panel[arrow, :3] = CARBON(2)
    return panel


@painter
def pulse(face, w, h, seed, on):
    """The pulse remains visible at the sides when the output touches another block."""
    trim = px.fill(w, h, CARBON, 2)
    px.rect(trim, CARBON, 0, 0, h - 1, w - 1, h - 1)
    if w >= 16:
        px.rect(trim, CARBON, 0, w // 2 - 7, 0, w // 2 + 6, h - 1)
        px.rect(trim, CABLE_RED, 4 if on else 1, w // 2 - 6, 1, w // 2 + 5, h - 2)
        px.rect(trim, CABLE_RED, 5 if on else 2, w // 2 - 6, 1, w // 2 + 5, 1)
    return trim


@spatial
def socket(face, w, h, where, seed):
    """A square recessed contact with a broken porcelain frame, opposite the round lens."""
    x, z = abs(where[..., 0]), abs(where[..., 2])
    edge, along = np.maximum(x, z), np.minimum(x, z)
    panel = px.fill(w, h, CARBON, 1)
    panel[edge < 10, :3] = CARBON(0)
    panel[(edge >= 9) & (edge < 11) & (along < 8), :3] = CARBON(4)
    panel[(edge >= 9) & (edge < 11) & (along < 5), :3] = CERAMIC(2)
    return panel


@spatial
def emitter(face, w, h, where, seed, on):
    x, z = where[..., 0], where[..., 2]
    edge = np.maximum(abs(x), abs(z))
    panel = px.fill(w, h, CABLE_RED, 3 if on else 0)
    panel[edge < 6, :3] = CABLE_RED(4 if on else 1)
    panel[(edge < 5) & (x + z >= -5), :3] = CABLE_RED(5 if on else 2)
    panel[(z > 4) & (abs(x) < 4), :3] = px.SCARLET(5 if on else 2)
    return panel


def observer(on=False):
    edge = solid(CARBON, 1)
    porcelain = solid(CERAMIC, 4)
    # The -Y contact reaches the boundary, as does the glass at the opposite end.
    return Model([
        *sh.slab("Emitter", sh.rounded(14, 14), 0, 2,
                 {"bottom": emitter(on), "*": solid(CABLE_RED, 4 if on else 1)}, shading="fullbright"),
        *sh.slab("Output", sh.rounded(26, 26, (3, 2, 1)), 2, 7,
                 {"top": edge, "bottom": socket(), "*": pulse(on)}, shading="fullbright"),
        *sh.slab("Case", sh.rounded(24, 24), 7, 22,
                 {"top": porcelain, "bottom": porcelain, "*": direction()}),
        *sh.slab("Rim", sh.rounded(26, 26, (3, 2, 1)), 22, 24,
                 {"top": porcelain, "bottom": edge, "*": solid(CERAMIC, 2)}),
        *sh.slab("Mount", sh.disc(22), 24, 27, edge),
        *sh.slab("Focus", sh.disc(22), 27, 28, solid(CARBON, 5)),
        *sh.slab("Lens", sh.disc(20), 28, 32, {"top": lens(), "*": solid(CARBON, 2)}),
    ])


def daylight_states():
    for inverted in (False, True):
        for level in range(16):
            state = f"Inverted{level}" if inverted else f"Level{level}" if level else "default"
            hint = "inverted" if inverted else "daylight"
            yield state, daylight(level, inverted), {"InteractionHint": f"signals.interactionHints.{hint}"}


def item(name, kind, variants, carried, bounds, ingredients):
    key = "Signals_" + name
    # All levels share one mesh and UV layout. Only the panel texture changes.
    states = {}
    for state, model, extra in variants:
        label = name if state == "default" else name + "_" + state
        model.pack()
        write_report(label, model, px.SIGNALS)
        if state == "default":
            mesh = model.to_json()
            write_small_json(COMMON / BLOCKS / f"{name}.blockymodel", mesh)
        else:
            assert model.to_json() == mesh, label
        save_png(model.texture, COMMON / BLOCKS / f"{label}.png")
        states[state] = {"CustomModel": f"{BLOCKS}/{name}.blockymodel",
                         "CustomModelTexture": [{"Texture": f"{BLOCKS}/{label}.png", "Weight": 1}], **extra}

    # Point the lens forward in hand and on belts. Tilt the flat plate like the gates.
    carried.pack()
    icon = f"Icons/ItemsGenerated/{key}.png"
    if name == "Observer":
        image = render_icon(carried, yaw=-33, pitch=26, model_rotation=tilt("x", 90))
        carried.nodes = [Node("Carried", (0, 16, 0), rot=quat("x", 90), children=[
            Node("Centre", (0, -16, 0), children=carried.nodes)])]
    else:
        image = render_icon(carried, yaw=-25, pitch=48)
        carried.nodes = [Node("Carried", (0, 9, 0), rot=quat("x", 26), children=carried.nodes)]
    write_report(key + "_Held", carried, px.SIGNALS)
    save_png(image, COMMON / icon)
    write_json(SIGNALS / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))

    data = json.loads((ITEMS / "Signals_Lamp.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {k: f"signals.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    data.update(Icon=icon, **held_item(SIGNALS, key, carried))
    data["Recipe"].update(Input=[{"ItemId": k, "Quantity": qty} for k, qty in ingredients], OutputQuantity=1)
    block = data["BlockType"]
    block.update(states.pop("default"), HitboxType=key,
                 BlockEntity={"Components": {"InfiniteSignalLogic": {"Kind": kind}}},
                 State={"Definitions": states})
    if name == "Observer":
        block["VariantRotation"] = "DoublePipe"
    else:
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Signals_Switch"}]}}
    write_json(ITEMS / f"{key}.json", data)


def build_input_sensors():
    item("Daylight_Sensor", 10, daylight_states(), daylight(11),
         [((-15, 0, -15), (15, 2, 15)), ((-14, 2, -14), (14, 5, 14))],
         [("Ingredient_Bar_Iron", 1), ("Signals_Wire", 2), ("Ingredient_Crystal_Yellow", 1)])
    item("Observer", 11, [("default", observer(), {}), ("On", observer(True), {"Light": {"Color": "#A12"}})],
         observer(), [((-7, 0, -7), (7, 2, 7)), ((-13, 2, -13), (13, 24, 13)),
                      ((-11, 24, -11), (11, 32, 11))],
         [("Ingredient_Bar_Iron", 1), ("Signals_Repeater", 1), ("Ingredient_Crystal_Red", 1)])


if __name__ == "__main__":
    build_input_sensors()
