"""Build the Threshold Switch with python tools/art/threshold.py."""

import json

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, RED, STEEL, TEAL


NAME = "Threshold_Switch"
KEY = "Kinetic_" + NAME
BASE = "Blocks/Infinite/Kinetic/" + NAME


@b.painter
def cells(face, w, h, seed, level, reverse=False):
    """Five separate glass cells. The readout follows the contents even when the relay is inverted."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.border(img, GRAPHITE, 0, 0, w - 1, h - 1, 1, 1, 4, 3)
    for i in range(5):
        x = (w - 14) // 2 + 3 * i
        glass = TEAL if i < level else GRAPHITE
        px.rect(img, glass, 2, x, 2, x + 1, h - 3)
        px.rect(img, glass, 3, x, 2, x + 1, 2)
        px.rect(img, glass, 1, x, h - 3, x + 1, h - 3)
    return img[:, ::-1] if reverse else img


@b.painter
def lens(face, w, h, seed, on):
    lamp = RED if on else GRAPHITE
    img = px.fill(w, h, lamp, 2 if on else 1)
    px.border(img, lamp, 0, 0, w - 1, h - 1, 3 if on else 2, 2, 1, 1)
    px.rect(img, lamp, 4 if on else 3, 1, 1, 3, 1)
    px.rect(img, lamp, 3 if on else 2, 1, 2, 1, 3)
    return img


@b.painter
def pickups(face, w, h, seed):
    """The brass sensor contacts sit flush against the inventory."""
    img = px.fill(w, h, GRAPHITE, 1)
    px.border(img, STEEL, 0, 0, w - 1, h - 1, 0, 0, 3, 3)
    for x in (2, 6, 10):
        for y in (2, 8):
            px.rect(img, BRASS, 2, x, y, x + 1, y + 3)
            px.rect(img, BRASS, 4, x, y, x + 1, y)
    return img


def faceplate(level, on):
    # A two-position brass contact. A level change alone must never throw the switch.
    knob = -1 if on else -7
    return [
        Box("Bezel", (0, 5, 0.5), size=(20, 11, 1), paint=b.metal(BRASS)),
        Box("Glass", (0, 5, 1.5), size=(18, 9, 1), shading="fullbright",
            paint={"front": cells(level), "*": b.plain(STEEL)}),
        Box("Rail", (-4, -5.5, 0.5), size=(12, 8, 1), paint=b.metal(STEEL)),
        Box("Slot", (-4, -5.5, 1.5), size=(10, 6, 1), paint=b.shell(GRAPHITE, 1)),
        Box("Slider", (knob, -5.5, 2.5), size=(4, 6, 1), paint=b.metal(BRASS)),
        Box("Grip", (knob, -5.5, 4), size=(4, 4, 2), paint=b.metal(BRASS)),
        Box("Stripe", (knob, -5.5, 5.5), size=(2, 4, 1), paint=b.metal(RED)),
        Box("Socket", (6.5, -5.5, 1), size=(7, 8, 2), paint=b.metal(BRASS)),
        Box("Lamp", (6.5, -5.5, 3), size=(5, 6, 2), shading="fullbright",
            paint={"front": lens(on), "*": b.shell(RED if on else GRAPHITE, 1)}),
    ]


def switch(level, on, held=False):
    seed = b._made[0]
    b._made[0] = 15500
    parts = []
    # Local +Y plugs into storage. The controls and signal output face -Y.
    for name, width, low, high, paint in (
            ("Latch", 20, 30, 31, b.metal(STEEL)),
            ("Collar", 26, 27, 30, b.metal(BRASS)),
            ("Case", 24, 10, 27, b.metal(COBALT)),
            ("Trim", 26, 8, 10, b.metal(BRASS)),
            ("Panel", 24, 6, 8, {**b.metal(COBALT), "bottom": b.metal_side(COBALT, 2, 2, 2)})):
        parts += sh.slab(name, sh.rounded(width, width), low, high, paint)
    parts.append(Box("Contacts", (0, 31.5, 0), size=(14, 1, 14),
                     paint={"top": pickups(), "*": b.plain(STEEL)}))
    # Mirror two windows so the bars fill left to right on the lid and bottom to top on both sides.
    windows = [{"front": cells(level, reverse), "*": b.plain(STEEL)} for reverse in (False, True)]
    contact = b.shell(RED if on else GRAPHITE, 2)
    for i in range(4):
        parts.append(Node("Side", rot=quat("y", 90 * i), children=[
            Box("Rim", (0, 20, 12.5), size=(18, 10, 1), paint=b.metal(BRASS)),
            Box("Window", (0, 20, 13.5), size=(16, 8, 1), shading="fullbright",
                paint=windows[i in (1, 2)]),
            Box("Contact", (0, 12.5, 12.5), size=(12, 3, 1), shading="fullbright",
                paint=contact),
            Box("Post", (10.5, 18.5, 10.5), size=(4, 17, 4), paint=b.metal(COBALT)),
            Box("Clip", (10.5, 13, 10.5), size=(5, 4, 5), paint=b.metal(BRASS)),
        ]))
    parts.append(Node("Controls", (0, 6, 0), rot=quat("x", 90), children=faceplate(level, on)))
    if held:
        # Face the readout towards the player and keep it still in hand and on belts.
        parts = [Node("Display", (0, 16, 0), rot=quat("x", -90), children=[
            Node("Centre", (0, -16, 0), children=parts)])]
    b._made[0] = seed
    return Model(parts)


def build_threshold():
    common = b.KINETIC / "Common"
    items = b.KINETIC / "Server/Item/Items/Infinite"
    bounds = [((-14, 6, -14), (14, 30, 14)), ((-10, 30, -10), (10, 32, 10)),
              ((-10, 0, -10), (10, 6, 10))]
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{KEY}.json", hitbox_json(bounds))
    states = {}
    for on in (False, True):
        model = BASE + ("_On" if on else "") + ".blockymodel"
        for level in range(6):
            state = "On" if on else "Off"
            if level:
                state = ("On" if on else "Level") + str(level)
            variant = switch(level, on)
            variant.pack()
            if level == 0:
                geometry = variant.to_json()
                b.write_small_json(common / model, geometry)
            else:
                assert variant.to_json() == geometry
            b.write_report(KEY + "_" + state, variant, px.KINETIC)
            texture = BASE + ("_" + state if level or on else "") + ".png"
            save_png(variant.texture, common / texture)
            states[state] = {"CustomModel": model, "CustomModelTexture": [{"Texture": texture, "Weight": 1}]}

    carried = switch(3, False, held=True)
    carried.pack()
    b.write_report(KEY + "_Held", carried, px.KINETIC)
    save_png(b.render_icon(carried, yaw=-30, pitch=24), common / f"Icons/ItemsGenerated/{KEY}.png")
    item = json.loads((items / "Kinetic_Chute.json").read_text(encoding="utf-8"))
    item["TranslationProperties"] = {k: f"kinetic.items.{KEY}.{k.lower()}" for k in ("Name", "Description")}
    item.update(Icon=f"Icons/ItemsGenerated/{KEY}.png", **b.held_item(b.KINETIC, KEY, carried))
    ingredients = ("Kinetic_Plate_Bronze", "Ingredient_Bar_Copper", "Ingredient_Crystal_Red")
    item["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": k, "Quantity": 1} for k in ingredients])
    block = item["BlockType"]
    block.pop("Supporting", None)
    block.update(states.pop("Off"), HitboxType=KEY, ParticleColor="#123D8F", VariantRotation="DoublePipe",
                 BlockEntity={"Components": {"KineticThresholdSwitch": {}}},
                 InteractionHint="kinetic.interactionHints.threshold", State={"Definitions": states},
                 Interactions={"Use": {"RequireNewClick": True, "Interactions": [
                     {"Type": "OpenCustomUI", "Page": {"Id": KEY}}]}})
    write_json(items / f"{KEY}.json", item)


if __name__ == "__main__":
    build_threshold()
