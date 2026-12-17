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


def bracket(wood, center):
    """A fixed square journal with a clear 12-texel bore around the axle."""
    body = b.timber_grain(px.COPPER, px.BRASS) if wood else b.metal(px.STEEL)
    band = b.metal(px.BRASS if wood else px.GRAPHITE)
    parts = []
    for s in (-1, 1):
        parts.append(Box(f"Cheek{s}", (s * 8, center, 0), size=(4, 6, 12), paint=body))
        parts.append(Box(f"Crossbar{s}", (0, center, s * 8), size=(20, 6, 4), paint=body))
        parts.append(Box(f"Foot{s}", (0, center, s * 12), size=(8, 4, 4), paint=band))
        parts.append(Box(f"Plate{s}", (0, center, s * 15), size=(16, 6, 2), paint=body))
        for a in (-1, 1):
            parts.append(Box(f"Stud{s}_{a}", (a * 7, center + 3.5, s * 8), size=(2, 1, 2), paint=band))
            parts.append(Box(f"Bolt{s}_{a}", (a * 7, center - 3.5, s * 8), size=(2, 1, 2), paint=band))
    boxes = [((-10, center - 3, -10), (10, center + 3, 10)), ((-8, center - 3, -16), (8, center + 3, 16))]
    return parts, boxes


def brackets():
    old = b._made[0]
    try:
        for name in ("Wooden", "Metal"):
            wood = name == "Wooden"
            b._made[0] = 22960
            parts, boxes = bracket(wood, 16)
            costs = [("Wood_Hardwood_Planks", 1), ("Ingredient_Stick", 2)] if wood else [
                ("Kinetic_Plate_Iron", 1), ("Kinetic_Plate_Bronze", 1)]
            architecture.block(f"Kinetic_{name}_Bracket", Model(parts), costs, 2, boxes, turn="Pipe", building=True)
            for part, core in (("Shaft", b.shaft_parts), ("Cogwheel", b.cog_parts), ("Large_Cogwheel", b.large_cog_parts)):
                b._made[0] = 22960
                trim, boxes = bracket(wood, 16 if part == "Shaft" else 5)
                boxes.append(((-6, 0, -6), (6, 32, 6)))
                if part != "Shaft":
                    boxes.append(((-16, 12, -16), (16, 20, 16)))
                model = Model([b.rotor(*core()), *trim])
                def apply(block):
                    add(block, "FittedBracket_" + name, part + "_Bracket_" + name,
                        "Kinetic_Bracket_" + part, model, boxes)
                b.edit_item(b.KINETIC, "Kinetic_" + part, apply)
    finally:
        b._made[0] = old


if __name__ == "__main__":
    girders()
    brackets()
