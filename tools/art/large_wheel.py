"""Build the one-block and three-block paddle wheels."""

import json
import math

import numpy as np

import build as art
from infinite_art import pixel as px
from power_colours import paddles
from infinite_art.model import Box, Model, quat, write_json


ITEM = "Kinetic_Large_Water_Wheel"
NAME = "Large_Water_Wheel"
PADDLES = 16


@art.painter
def rim(face, w, h, seed, boards):
    """Red enamel, a shaded inner bead and a stepped brass edge, with two studs per board."""
    y, x = np.indices((h, w))
    t = 2 + px.tiles(x, y, seed, tw=3, th=2, p=.42)
    img = px.image(boards, t)
    img[:, :2, :3] = [px.BRASS(1), px.BRASS(3)]
    img[:, 2, :3] = boards(0)
    img[:, -4:, :3] = [boards(0), px.BRASS(2), px.BRASS(3), px.BRASS(4)]
    for row in (h // 4, h - h // 4 - 1):
        for (a, b), colour in art.bolt_pattern(px.BRASS).items():
            img[row + b - 1, w // 2 - 2 + a, :3] = colour
    return img


@art.painter
def bucket(face, w, h, seed, boards):
    """Four red slats under a brass wear strip. Reverse the plank across the back face."""
    y, x = np.indices((h, w))
    t = np.where((y + 1) % 7 == 0, 1, 2 + ((y + 1) // 7) % 2)
    if boards is not px.RED:
        t = np.where((y + 1) % 7 == 0, 1, 2 + px.tiles(x, y, seed, tw=6, th=1, p=.6))
    t = np.where(x < 10, np.minimum(1, t), t)
    img = px.image(boards, t)
    img[:, -5:, :3] = [boards(0), px.BRASS(1), px.BRASS(3), px.BRASS(2), px.BRASS(4)]
    img[0, :, :3] = img[-1, :, :3] = px.BRASS(2)
    return img[:, ::-1] if face == "back" else img


def wheel(boards=px.RED) -> Model:
    """Twin shrouds on eight steel spokes each. A paddle tip clears the next block by two texels."""
    sh = art.sh
    inner, outer = 27, 37
    span = math.ceil(2 * outer * math.tan(math.pi / PADDLES))
    plate = sh.rounded(26, 26, (3, 2, 1))
    face = art.brass_face(art.Outline(plate, art.ROTOR, hole=art.hole_of(26, art.SHAFT)),
                          bolts=[(x, z) for x in (-9, 6) for z in (-9, 6)])
    parts = [
        *art.shaft_parts(shadows=((14.5, 1), (-15.5, 0))),
        *sh.slab("Hub", sh.disc(18), -11, 11, {"*": art.brass_wall(art.ROTOR, -11, 11, tone=1)},
                 top=False, bottom=False),
    ]
    trim = art.spoke_paint(px.BRASS)
    board = {"top": rim(boards), "bottom": rim(boards), "*": trim}
    steel = art.spoke_paint()
    clamp, brace = art.clamp_paint(), art.clamp_paint(px.BRASS)
    paddle = {"front": bucket(boards), "back": bucket(boards), "top": bucket(boards), "bottom": bucket(boards),
              "right": trim, "left": art.spoke_paint(boards)}

    for side, sign in (("A", 1), ("B", -1)):
        y = sign * 12.5
        lo, hi = sorted((sign * 10.5, sign * 14.5))
        parts += sh.slab(f"Plate_{side}", plate, lo, hi,
                         {"top": face, "bottom": face, "*": art.brass_wall(art.ROTOR, lo, hi)})
        for i in range(PADDLES):
            a = 360 * i / PADDLES
            b = a + 180 / PADDLES
            # The faceted boards overlap. Recess alternating boards just enough to separate faces.
            recess = 2 * art.PROUD if i % 2 else 0
            parts.append(Box(f"Board_{side}_{i}", pos=sh.turned(((inner + outer) / 2, y, 0), b),
                             rot=quat("y", b), size=(outer - inner, 3 - recess, span), paint=board))
            parts.append(Box(f"Clamp_{side}_{i}", pos=sh.turned((outer, y, 0), a),
                             rot=quat("y", a), size=(7, 5, 7), paint=clamp))
            if i % 2 == 0:
                parts.append(Box(f"Arm_{side}_{i}", pos=sh.turned((19, y - sign * .2, 0), a),
                                 rot=quat("y", a), size=(24, 2, 5), paint=steel))
                parts.append(Box(f"Brace_{side}_{i}", pos=sh.turned((22, y, 0), a),
                                 rot=quat("y", a), size=(6, 4, 6), paint=brace))
            if sign == 1:
                parts.append(Box(f"Paddle_{i}", pos=sh.turned((37, 0, 0), a),
                                 rot=quat("y", a), size=(18, 27, 4), paint=paddle))
    return Model([art.rotor(*parts)])


def small_wheel():
    saved = art._made[0]
    art._made[0] = 1760
    try:
        model = art.water_wheel_model()
        hit = [((-14, 2, -14), (14, 30, 14)), ((-4, 0, -4), (4, 32, 4))]
        art.block(art.KINETIC, "Kinetic", "Water_Wheel", "Kinetic_Water_Wheel", model, hit, px.KINETIC,
                  icon_rotation=art.tilt("z", -90), poses=art.spin_poses({art.anim.ROTOR: ("y", 1)}))

        def wheel_item(block):
            block["ParticleColor"] = "#b21e1e"
            drive = block["BlockEntity"]["Components"]["InfiniteKinetic"]
            drive.update(Wide=False, SweepsCorners=False, Paddles=True, Sound="SFX_Kinetic_Water_Wheel",
                         SoundBySpeed="Pitch", SoundEvery=1.4)
            block["State"] = {"Definitions": {"Reverse": {
                "CustomModelAnimation": "Blocks/Infinite/Rotor_Spin_Reverse.blockyanim"}}}

            paddles(block, "Wheel", art.water_wheel_model, 1760)

        art.edit_item(art.KINETIC, "Kinetic_Water_Wheel", wheel_item)
    finally:
        art._made[0] = saved


def main():
    art._made[0] = 1820
    model = wheel()
    # The hitbox is the centre. Water and air occupy the sweep protected by kinetic placement.
    hit = [((-16, 2, -16), (16, 30, 16)), ((-4, 0, -4), (4, 32, 4))]
    art.block(art.KINETIC, "Kinetic", NAME, ITEM, model, hit, px.KINETIC,
              icon_rotation=art.tilt("z", -90), poses=art.spin_poses({art.anim.ROTOR: ("y", 1)}))
    items = art.KINETIC / "Server/Item/Items/Infinite"
    data = json.loads((items / "Kinetic_Water_Wheel.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {"Name": f"kinetic.items.{ITEM}.name", "Description": f"kinetic.items.{ITEM}.description"}
    data["Icon"] = f"Icons/ItemsGenerated/{ITEM}.png"
    data["Recipe"]["Input"] = [{"ItemId": "Kinetic_Water_Wheel", "Quantity": 1},
                               {"ResourceTypeId": "Wood_Planks", "Quantity": 8}]
    data.update(art.held_item(art.KINETIC, ITEM, model, miniature=True))
    block = data["BlockType"]
    block["HitboxType"] = ITEM
    block["CustomModel"] = f"Blocks/Infinite/Kinetic/{NAME}.blockymodel"
    block["CustomModelTexture"][0]["Texture"] = f"Blocks/Infinite/Kinetic/{NAME}.png"
    components = block["BlockEntity"]["Components"]
    components["InfiniteKinetic"].update(Capacity=128, Wide=True, SweepsCorners=True, SweepRadius=1, Paddles=True)
    components["KineticWaterWheel"]["Speed"] = 4
    paddles(block, "LargeWheel", wheel, 1820)
    write_json(items / f"{ITEM}.json", data)


if __name__ == "__main__":
    small_wheel()
    main()
