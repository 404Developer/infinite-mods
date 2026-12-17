"""Rigid supports with an open channel through the middle for a turning shaft."""
import architecture
import worksite
import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, hitbox_json, save_png, write_json

FINISHES = {**architecture.WORKSHOP, **worksite.SHOP}
FOLDER = "Blocks/Infinite/Kinetic/Supports/"
POSES = b.spin_poses({"Rotor": ("y", 1)})


def axes(up, x, y, z):
    return (x, y, z) if up == "Z" else (z, y, x)


def girder(up, name):
    enamel, web, band, _ = FINISHES[name]
    fixed, boxes = [], []

    def beam(tag, width, length, height, center, paint):
        fixed.append(Box(tag, axes(up, 0, 0, center), size=axes(up, width, length, height), paint=paint))
        boxes.append((axes(up, -width // 2, 16 - length // 2, center - height // 2),
                      axes(up, width // 2, 16 + length // 2, center + height // 2)))

    for s in (-1, 1):
        beam("Flange" + str(s), 18, 32, 4, 12 * s, architecture.casing(enamel, web, band, name))
        beam("Web" + str(s), 4, 32, 4, 8 * s, b.metal(web))
        for a in (-1, 1):
            fixed.append(Box(f"Rib{s}_{a}", axes(up, a * 3, 0, s * 8), size=axes(up, 2, 6, 4), paint=b.metal(band)))
    boxes.append(((-6, 0, -6), (6, 32, 6)))
    turning = b.rotor(*b.shaft_parts(shadows=((11, 1), (4, 0), (-5, 1), (-12, 0))))
    return Model([turning, Node("Girder", (0, 16, 0), children=fixed)]), boxes


def add(block, state, key, housing, model, boxes):
    model.pack()
    b.write_report(key, model, px.KINETIC, POSES)
    path = FOLDER + key
    b.write_small_json(b.KINETIC / "Common" / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, b.KINETIC / "Common" / (path + ".png"))
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{housing}.json", hitbox_json(boxes))
    states = block["State"]["Definitions"]
    states[state] = {"CustomModel": path + ".blockymodel", "HitboxType": housing,
                     "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}]}
    states["Reverse" + state] = {**states[state], **states["Reverse"]}


def girders():
    def build(block):
        old = b._made[0]
        try:
            for finish in FINISHES:
                for axis in ("X", "Z"):
                    b._made[0] = 22910
                    key = "Girder_" + finish + "_" + axis
                    add(block, "Fitted" + key, key, "Kinetic_Girder_Shaft_" + axis, *girder(axis, finish))
        finally:
            b._made[0] = old
    b.edit_item(b.KINETIC, "Kinetic_Shaft", build)


if __name__ == "__main__":
    girders()
