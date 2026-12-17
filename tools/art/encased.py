"""Build the three enclosed drives with python tools/art/encased.py."""

import json

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, RED, STEEL


@b.spatial
def stripe(face, w, h, where, seed, enamel, half):
    """Brass corner straps and a pair of rivets along each enamel cheek."""
    x, y, z = b.ROTOR.local(where)
    u = np.abs(b.wall_u(face, x, z))
    row = np.floor(np.abs(y)).astype(int)
    tone = enamel.key + px.tiles(u, row, seed, tw=3, th=2, p=0.4)
    img = px.image(enamel, np.where(row == 8, enamel.top, tone))
    tint = np.where(u >= half - 1, 1, np.where(row == 8, 4, 2))
    band = u >= half - 3
    img[band, :3] = BRASS.map(tint)[band]
    stud = (np.floor(u) == half - 5) & (row == 9)
    img[stud, :3] = BRASS(4)
    return img


@b.painter
def lock(face, w, h, seed, enamel):
    """An enamel keeper with a wide slotted brass screw over a closed socket."""
    img = px.fill(w, h, enamel, 2)
    px.border(img, enamel, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    for x, y in b.CORNERS:
        px.rivet(img, 5 + x * 4, 5 + y * 4, STEEL)
    px.rect(img, GRAPHITE, 0, 2, 3, 9, 8)
    px.rect(img, GRAPHITE, 0, 3, 2, 8, 9)
    px.rect(img, BRASS, 3, 3, 3, 8, 8)
    px.rect(img, BRASS, 4, 4, 2, 7, 2)
    px.rect(img, BRASS, 1, 4, 9, 7, 9)
    for i in range(3, 9):
        px.put(img, BRASS, 0, i, 11 - i)
        px.put(img, BRASS, 1, i, 12 - i)
    return img


def housing(enamel, large, shaft, ends):
    """Two fixed bearing housings. The twelve-wide throat clears the turning axle at every angle."""
    parts = []
    lip, body, neck = (28, 26, 20) if large else (22, 20, 16)
    for tag, sign, exposed in (("Top", 1, ends[0]), ("Base", -1, ends[1])):
        # The narrowing shoulders also clear a large cog at a diagonal.
        for label, width, a, c, ramp in (("Flange", lip, 5 if shaft else 6, 8, BRASS),
                                         ("Enamel", body, 8, 10, enamel), ("Boss", neck, 10, 12, BRASS)):
            mask = sh.square_ring(width, 12, steps=(2,))
            outline = b.Outline(mask, b.ROTOR, hole=b.hole_of(width, np.ones((12, 12), dtype=bool)))
            if ramp == BRASS:
                face = b.brass_face(outline, lip=0)
                edge = b.metal_side(BRASS, 2, 2, 1)
            else:
                face = b.enamel_top(enamel, outline, rivets=[(i * 8 - 1, j * 8 - 1) for i, j in b.CORNERS])
                edge = stripe(enamel, width // 2)
            lo, hi = sorted((sign * a, sign * c))
            parts += sh.slab(tag + label, mask, lo, hi, {"top": face, "bottom": face, "*": edge})
        if not exposed:
            keeper = lock(enamel)
            parts.append(Box(tag + "Keeper", (0, sign * 13, 0), size=(12, 2, 12),
                             paint={"top": keeper, "bottom": keeper, "*": b.metal_side(enamel, 2, 1, 1)}))
    return parts


def big_wheel(lo, hi):
    """Relief spokes over a painted recess leave room in the animation budget for the housing."""
    plate, axle, hub = sh.disc(b.LARGE_RIM), sh.disc(b.LARGE_AXLE), sh.disc(b.LARGE_HUB)
    face = b.gear_face(b.Outline(plate, b.ROTOR), b.LARGE_HUB / 2, 0, rim_w=6, spokes=0)
    centre = b.brass_face(b.Outline(hub, b.ROTOR, hole=b.hole_of(b.LARGE_HUB, axle)))
    end = b.axle_end(b.Outline(axle, b.ROTOR))
    parts = [
        *sh.slab("Axle", axle, lo, hi, {"top": end, "bottom": end, "*": b.steel_wall(b.ROTOR, lo, hi, dark=False)}),
        *sh.slab("Hub", hub, -5, 5, {"top": centre, "bottom": centre, "*": b.brass_wall(b.ROTOR, -5, 5, tone=2)}),
        *sh.slab("Wheel", plate, -3, 3, {"top": face, "bottom": face, "*": b.brass_wall(b.ROTOR, -3, 3, tone=1)}),
        *sh.teeth("Tooth", b.LARGE_TEETH, [b.LARGE_TOOTH], b.TEETH, phase=180 / b.LARGE_TEETH),
    ]
    for k in range(4):
        parts.append(Box(f"Spoke{k}", rot=quat("y", 45 * k), size=(42, 8, 4), paint=b.spoke_paint()))
    return parts


def drive(name, ends, enamel=None):
    large, shaft = name == "Large_Cogwheel", name == "Shaft"
    enamel = enamel or (RED if name == "Cogwheel" else COBALT)
    shell = housing(enamel, large, shaft, ends)
    lo, hi = (-16 if ends[1] else -12), (16 if ends[0] else 12)
    if shaft:
        rotor = [*b.shaft_parts(shadows=((-13, 0), (12, 1))), *b.bearing_parts("Sleeve", 0)]
        # A red key makes even a slow turn of the collar easy to see.
        rotor.append(Box("Key", (0, 0, 7.5), size=(2, 2, 1), paint=b.metal(RED)))
        # Four windows expose the axle and turning collar between the two bearings.
        for i, (x, z) in enumerate(b.CORNERS):
            shell.extend([
                Box(f"Post{i}", (x * 8.5, 0, z * 8.5), size=(4, 10, 4), paint=b.metal(enamel)),
                Box(f"Clip{i}", (x * 8.5, 0, z * 8.5), size=(5, 2, 5), paint=b.metal(BRASS)),
            ])
    elif large:
        rotor = big_wheel(lo, hi)
    else:
        rotor = [p for p in b.cog_parts() if not p.name.startswith("Shaft_")]
        rotor.extend(b.shaft_parts(lo, hi))
    return Model([b.rotor(*rotor), Node("Housing", (0, 16, 0), children=shell)])


def build(name):
    base = "Kinetic_" + name
    part = "Encased_" + name
    key = "Kinetic_" + part
    items = b.KINETIC / "Server/Item/Items/Infinite"
    common = b.KINETIC / "Common"
    item = json.loads((items / f"{base}.json").read_text(encoding="utf-8"))
    item["TranslationProperties"] = {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    item["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": base, "Quantity": 1},
                                                 {"ItemId": "Kinetic_Plate_Iron", "Quantity": 2},
                                                 {"ItemId": "Kinetic_Plate_Bronze", "Quantity": 1}])
    block = item["BlockType"]
    large, shaft = name == "Large_Cogwheel", name == "Shaft"
    radius = 14 if large else 11
    boxes = [((-radius, 6, -radius), (radius, 26, radius)), ((-6, 0, -6), (6, 32, 6))]
    if not shaft:
        boxes.append(((-16, 12, -16), (16, 20, 16)))
        block["VariantRotation"] = "DoublePipe"
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
    block.update(HitboxType=key, ParticleColor="#b21e1e" if name == "Cogwheel" else "#123d8f")
    states = block["State"]["Definitions"]
    # Bare items may already carry decorative states from an earlier run.
    block["State"]["Definitions"] = states = {"Reverse": states["Reverse"]}
    poses = b.spin_poses({"Rotor": ("y", 1)})
    variants = {"": (True, True)} if shaft else {
        "": (False, False), "AxleFront": (True, False), "AxleBack": (False, True), "AxleBoth": (True, True)}
    for variant, ends in variants.items():
        suffix = "_" + variant if variant else ""
        path = f"Blocks/Infinite/Kinetic/{part}{suffix}"
        seed = b._made[0]
        b._made[0] = 22700
        model = drive(name, ends)
        b._made[0] = seed
        model.pack()
        b.write_report(key + suffix, model, px.KINETIC, poses)
        b.write_small_json(common / (path + ".blockymodel"), model.to_json())
        save_png(model.texture, common / (path + ".png"))
        assets = {"CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}]}
        if variant:
            states[variant] = assets
            states["Reverse" + variant] = {**assets, **states["Reverse"]}
        else:
            block.update(assets)
            item.update(b.held_item(b.KINETIC, key, model, miniature=True))
            save_png(b.render_icon(model, yaw=-35, pitch=29, model_rotation=b.tilt("z", -55) if shaft else None),
                     common / item["Icon"])
    write_json(items / f"{key}.json", item)
    fitted(name)


def fitted(name):
    """Reuse the enclosed geometry and both animations. Sockets are independent of the finish."""
    from architecture import WORKSHOP
    from worksite import SHOP
    common = b.KINETIC / "Common"
    shaft = name == "Shaft"
    variants = {"": (True, True)} if shaft else {
        "": (False, False), "AxleFront": (True, False), "AxleBack": (False, True), "AxleBoth": (True, True)}

    def fit(block):
        states = block["State"]["Definitions"]
        for finish, (enamel, _, _, _) in {**WORKSHOP, **SHOP}.items():
            prefix = "Fitted" + ("" if finish == "Riveted" else finish)
            for variant, ends in variants.items():
                suffix = "_" + variant if variant else ""
                base = f"Blocks/Infinite/Kinetic/Encased_{name}{suffix}"
                old = b._made[0]
                try:
                    b._made[0] = 22700
                    model = drive(name, ends, enamel)
                finally:
                    b._made[0] = old
                model.pack()
                shape = base + ".blockymodel"
                skin = f"Blocks/Infinite/Kinetic/Colours/{name}{suffix}_{finish}"
                if model.to_json() != json.loads((common / shape).read_text(encoding="utf-8")):
                    # A brass shell can share faces with the trim and change the texture layout.
                    shape = skin + ".blockymodel"
                    b.write_small_json(common / shape, model.to_json())
                texture = skin + ".png"
                if (finish == "Riveted" and name != "Cogwheel") or (finish == "Lacquer" and name == "Cogwheel"):
                    texture = base + ".png"
                else:
                    save_png(model.texture, common / texture)
                fitted = {"CustomModel": shape, "CustomModelTexture": [{"Texture": texture, "Weight": 1}],
                          "HitboxType": "Kinetic_Encased_" + name}
                states[prefix + variant] = fitted
                states["Reverse" + prefix + variant] = {**fitted, **states["Reverse"]}
    b.edit_item(b.KINETIC, "Kinetic_" + name, fit)


if __name__ == "__main__":
    for part in ("Shaft", "Cogwheel", "Large_Cogwheel"):
        build(part)
