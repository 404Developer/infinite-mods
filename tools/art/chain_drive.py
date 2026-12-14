"""Build the chain drives with python tools/art/chain_drive.py."""

import json

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, RED, STEEL, TEAL


MODELS = "Blocks/Infinite/Kinetic/"
SPIN = {"Rotor": ("y", 1)}
# Eight links of pitch eight per turn. A bright pin marks each second link.
PITCH = 8
PERIOD = 2 * PITCH
RUNS = {"Outbound": 1, "Return": -1}


@b.painter
def links(face, w, h, seed):
    tile = px.fill(w, PERIOD, GRAPHITE, 0)
    # A pair of pins share one waisted side plate. The next roller passes behind it.
    px.rect(tile, GRAPHITE, 3, 2, 0, 5, 15)
    px.rect(tile, STEEL, 2, 2, 4, 5, 11)
    px.rect(tile, STEEL, 4, 5, 4, 5, 11)
    px.rect(tile, STEEL, 1, 2, 4, 2, 11)
    for y, pin in ((0, BRASS), (PITCH, STEEL)):
        px.rect(tile, STEEL, 3, 2, y + 1, 5, y + 6)
        px.rect(tile, STEEL, 4, 6, y + 2, 6, y + 5)
        px.rect(tile, STEEL, 1, 1, y + 2, 1, y + 5)
        px.rect(tile, GRAPHITE, 1, 2, y + 2, 5, y + 5)
        px.rivet(tile, 3, y + 3, pin)
    return tile[np.arange(h) % PERIOD]


@b.painter
def ports(face, w, h, seed):
    """Two roller slots and brass fittings on each mating end."""
    img = px.fill(w, h, COBALT, 2)
    px.border(img, COBALT, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    for x in (1, w - 6):
        px.rect(img, GRAPHITE, 0, x, 1, x + 4, h - 2)
        px.rect(img, STEEL, 2, x + 1, 2, x + 3, h - 3)
        px.rect(img, STEEL, 4, x + 1, 2, x + 1, h - 3)
        for y in (4, 7):
            px.rect(img, GRAPHITE, 1, x + 1, y, x + 3, y)
    for x in (7, w - 9):
        for y in (2, h - 4):
            px.rivet(img, x, y)
    px.rect(img, BRASS, 1, 10, 0, 13, 11)
    px.rect(img, BRASS, 3, 11, 0, 12, 11)
    return img


@b.painter
def arrow(face, w, h, seed, sign):
    img = px.fill(w, h, GRAPHITE, 1)
    for y in range(h):
        x = min(y, h - 1 - y)
        for dx, tone in ((0, 4), (-1, 2)):
            if x + dx >= 0:
                px.put(img, BRASS, tone, x + dx if sign > 0 else w - 1 - x - dx, y)
    return img


def sprockets():
    parts = []
    wheel, hub = sh.disc(18), sh.disc(12)
    spokes = b.gear_face(b.Outline(wheel, b.ROTOR), 5, 0, rim_w=1)
    boss = b.brass_face(b.Outline(hub, b.ROTOR, hole=b.hole_of(12, b.SHAFT)))
    for tag, s in (("Upper", 1), ("Lower", -1)):
        parts.extend(b.shaft_parts(*sorted((s * 11, s * 16)), name=tag + "Shaft"))
        lo, hi = sorted((s * 8, s * 12))
        parts.extend(sh.slab(tag + "Wheel", wheel, lo, hi,
                             {"top": spokes, "bottom": spokes, "*": b.brass_wall(b.ROTOR, lo, hi, tone=2)}))
        parts.extend(sh.teeth(tag + "Tooth", 8, [(7.5, 11.5, 4, 3)], b.TEETH, y=s * 10))
        lo, hi = sorted((s * 12, s * 14))
        parts.extend(sh.slab(tag + "Boss", hub, lo, hi,
                             {"top": boss, "bottom": boss, "*": b.metal_side(GRAPHITE, 2, 1, 1)}))
        parts.append(Box(tag + "Key", (0, s * 12, 7.5), size=(2, 1, 2), paint=b.metal(RED)))
    return parts


def selector(tag, s, shifted):
    """One sliding brass contact and a glass lamp on each side of the adjustable drive."""
    x = (4 if shifted else -4) * s
    return [
        Box(tag + "Console", (0, s * 7, s * 13.5), size=(18, 5, 3), paint=b.metal(RED)),
        Box(tag + "Track", (0, s * 9.5, s * 13.5), size=(13, 1, 2), paint=b.metal(GRAPHITE)),
        Box(tag + "Switch", (x, s * 10.5, s * 13.5), size=(4, 2, 3), paint=b.metal(BRASS)),
        Box(tag + "Rim", (0, s * 7, s * 15), size=(10, 4, 1), paint=b.metal(BRASS)),
        Box(tag + "Lamp", (0, s * 7, s * 15.5), size=(8, 2, 1),
            paint=b.lamp_glass(TEAL) if shifted else b.plain(GRAPHITE, 1),
            shading="fullbright" if shifted else "standard"),
    ]


def drive(adjustable, shifted):
    shell = [Box("Core", size=(28, 8, 20), paint=b.metal(GRAPHITE))]
    rim, lid = sh.rounded(28, 28), sh.rounded(26, 26)
    band = b.brass_face(b.Outline(rim, b.ROTOR))
    face = b.enamel_top(COBALT, b.Outline(lid, b.ROTOR),
                        rivets=[(x * 10 - 1, z * 10 - 1) for x, z in b.CORNERS])
    for tag, s in (("Top", 1), ("Base", -1)):
        lo, hi = sorted((s * 4, s * 6))
        shell.extend(sh.slab(tag + "Band", rim, lo, hi,
                             {"top": band, "bottom": band, "*": b.metal_side(BRASS, 2, 2, 1)}))
        lo, hi = sorted((s * 6, s * 8))
        shell.extend(sh.slab(tag + "Lid", lid, lo, hi,
                             {"top": face, "bottom": face, "*": b.metal_side(COBALT, 2, 2, 1)}))
        shell.append(Box(tag + "Port", (s * 15, 0, 0), size=(2, 12, 24),
                         paint={**b.metal(COBALT), "right" if s > 0 else "left": ports()}))
        for label, side in (("Left", -1), ("Right", 1)):
            shell.append(Box(tag + label + "Arrow", (side * 14, s * 7.5, 0), size=(4, 3, 8),
                             paint={**b.metal(BRASS), "top": arrow(side), "bottom": arrow(side)}))
        if adjustable:
            shell.extend(selector(tag, s, shifted))
    for i, (x, z) in enumerate(b.CORNERS):
        shell.append(Box(f"Guide{i}", (x * 12.5, 0, z * 12), size=(3, 8, 4), paint=b.metal(COBALT)))
    for name, s in RUNS.items():
        # The UVs travel down local Y. Opposite quarter turns make the return run travel back.
        shell.append(Box(name, (0, 0, s * 11.5), rot=quat("z", s * 90), size=(8, 26, 3),
                         faces=("front" if s > 0 else "back",), paint=links(), slides=PERIOD))
    return Model([b.rotor(*sprockets()), Node("Housing", (0, 16, 0), children=shell)])


def clip(reverse):
    return MODELS + "Chain_Drive_Spin" + ("_Reverse" if reverse else "") + ".blockyanim"


def build(adjustable):
    part = "Adjustable_Chain_Drive" if adjustable else "Chain_Drive"
    key = "Kinetic_" + part
    items = b.KINETIC / "Server/Item/Items/Infinite"
    common = b.KINETIC / "Common"
    item = json.loads((items / "Kinetic_Shaft.json").read_text(encoding="utf-8"))
    item["TranslationProperties"] = {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    recipe = ([("Kinetic_Chain_Drive", 1), ("Ingredient_Crystal_Red", 1), ("Kinetic_Plate_Bronze", 1)]
              if adjustable else [("Kinetic_Cogwheel", 1), ("Kinetic_Plate_Iron", 2)])
    item["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": k, "Quantity": n} for k, n in recipe])
    kinetic = {"Shape": "Adjustable_Chain" if adjustable else "Chain", "Sound": "SFX_Kinetic_Gearshift",
               "SoundBySpeed": "Bands", "SoundEvery": 0.34}
    # The same cross catches the ports in either orientation, leaving the corners open.
    reach = 10 if adjustable else 7
    boxes = [((-14, 8, -14), (14, 24, 14)), ((-11, 4, -11), (11, 28, 11)),
             ((-5, 0, -5), (5, 32, 5)), ((-16, 16 - reach, -12), (16, 16 + reach, 12)),
             ((-12, 16 - reach, -16), (12, 16 + reach, 16))]
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
    states = {}
    block = item["BlockType"]
    block.update(HitboxType=key, VariantRotation="DoublePipe", ParticleColor="#123d8f",
                 BlockEntity={"Components": {"InfiniteKinetic": kinetic, "InfiniteChain": {}}},
                 State={"Definitions": states})
    for shifted in ([False, True] if adjustable else [False]):
        seed = b._made[0]
        b._made[0] = 26100
        model = drive(adjustable, shifted)
        b._made[0] = seed
        model.pack()
        texture = MODELS + part + ("_Shifted" if shifted else "") + ".png"
        save_png(model.texture, common / texture)
        if not shifted:
            item.update(b.held_item(b.KINETIC, key, model, miniature=True))
            save_png(b.render_icon(model, yaw=-31, pitch=33), common / item["Icon"])
        for across in (False, True):
            state = ("Across" if across else "") + ("Shifted" if shifted else "")
            suffix = "_" + state if state else ""
            path = MODELS + part + suffix + ".blockymodel"
            # Keep the shaft phase and atlas fixed while turning just the chain housing.
            if across:
                model.find("Housing").rot = quat("y", 90)
            b.write_report(key + suffix, model, px.KINETIC, b.spin_poses(SPIN))
            b.write_small_json(common / path, model.to_json())
            assets = {"CustomModel": path, "CustomModelTexture": [{"Texture": texture, "Weight": 1}]}
            states[state] = {**assets, "CustomModelAnimation": clip(False)}
            states["Reverse" + state] = {**assets, "CustomModelAnimation": clip(True)}
    block.update(states.pop(""))
    write_json(items / f"{key}.json", item)


def build_chain_drives():
    for reverse in (False, True):
        slides = {name: (8 * PITCH, PERIOD) for name in RUNS}
        b.write_small_json(b.KINETIC / "Common" / clip(reverse), anim.sliding(slides, SPIN, reverse))
    for adjustable in (False, True):
        build(adjustable)


if __name__ == "__main__":
    build_chain_drives()
