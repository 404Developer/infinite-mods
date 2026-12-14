"""Generate a two-sided valve with an independent tap indicator and through shaft."""

import json

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmul, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from kinetic_pipes import socket, tube_wall

KEY = "Kinetic_Fluid_Valve"
ROOT = "Blocks/Infinite/Kinetic/Fluids/"
STEPS = 8
SPIN = {"Rotor": ("y", 1)}


@b.painter
def enamel(face, w, h, seed):
    img = px.image(COBALT, 2 + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=.35))
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for x in (1, w - 3):
        for y in (1, h - 3):
            px.rivet(img, x, y, BRASS)
    return img


def union(tag, sign):
    """Match the tube, union and socket on a pressure pipe."""
    parts = [
        *sh.slab(tag + "Tube", sh.rounded(8, 8, (1,)), 9, 12, {**b.metal(COPPER), "*": tube_wall()}),
        *sh.slab(tag + "Cuff", sh.rounded(10, 10, (1,)), 12, 13, b.metal(COBALT)),
        *sh.slab(tag + "Nut", sh.rounded(12, 12), 13, 15, b.metal(BRASS, 2)),
        Box(tag + "Gasket", (0, 15.5, 0), size=(10, 1, 10), paint={"top": socket(), "*": b.solid(GRAPHITE, 1)}),
    ]
    return Node(tag + "Socket", rot=quat("z", -90 * sign), children=parts)


def dial(tag, sign, passing, step, housing):
    """A raised bar lies across a closed pipe and in line with an open one."""
    finish = TEAL if passing else RED
    facing = quat("x", sign * 90)
    frame = b.Frame((0, 16, 0), qmul(housing, facing))
    rim, recess = sh.disc(18), sh.disc(14)
    rivets = [(x * 5 - 1, z * 5 - 1) for x, z in b.CORNERS]
    ring = b.brass_face(b.Outline(rim, frame, hole=b.hole_of(18, recess)), lit=True, rivets=rivets)
    face = b.enamel_top(GRAPHITE, b.Outline(recess, frame, hole=b.hole_of(14, sh.disc(8))))
    parts = [
        *sh.slab(tag + "Ring", rim, 7, 9, {**b.metal(BRASS, 2), "top": ring}),
        *sh.slab(tag + "Recess", recess, 9, 10, {**b.metal(GRAPHITE, 1), "top": face}),
    ]
    for idx, side in enumerate((-1, 1)):
        parts.append(Box(tag + "OpenStop" + str(idx), (side * 7.5, 9.5, 0),
                         size=(1, 1, 4), paint=b.metal(TEAL)))
        parts.append(Box(tag + "ClosedStop" + str(idx), (0, 9.5, side * 7.5),
                         size=(4, 1, 1), paint=b.metal(RED)))
    handle = [
        Box(tag + "Lever", (0, 11, 0), size=(4, 2, 14), paint=b.metal(finish)),
        Box(tag + "Stripe", (0, 12.5, 0), size=(2, 1, 12), paint=b.lamp_glass(finish), shading="fullbright"),
        Box(tag + "Boss", (0, 12, 0), size=(6, 3, 6), paint=b.metal(BRASS)),
        Box(tag + "Bolt", (0, 14, 0), size=(4, 1, 4), paint=b.metal(STEEL)),
        Box(tag + "Index", (0, 15, 0), size=(2, 1, 4), paint=b.metal(IVORY)),
    ]
    parts.append(Node(tag + "Bar", rot=quat("y", -90 * step / STEPS), children=handle))
    return Node(tag + "Tap", rot=facing, children=parts)


def valve(passing=False, step=0, across=False):
    b._made[0] = 27300
    housing = quat("y", 90 if across else 0)
    case = [Box("Body", size=(18, 18, 14), paint=enamel())]
    rotor = []
    for tag, sign in (("A", 1), ("B", -1)):
        case.append(union(tag, sign))
        case.append(dial(tag, sign, passing, step, housing))
        low, high = sorted((sign * 9, sign * 11))
        case.extend(sh.slab(tag + "Flange", sh.rounded(14, 14), low, high, b.metal(BRASS, 2)))
        low, high = sorted((sign * 11, sign * 12))
        case.extend(sh.slab(tag + "Seal", sh.disc(12), low, high, b.metal(GRAPHITE)))
        low, high = sorted((sign * 12, sign * 16))
        rotor.extend(b.shaft_parts(low, high, name=tag + "Shaft"))
    return Model([b.rotor(*rotor), Node("Housing", (0, 16, 0), rot=housing, children=case)])


def hitboxes(across):
    boxes = [((-9, 7, -10), (9, 25, 10)), ((-7, 9, -15.5), (7, 23, 15.5)),
             ((-7, 4, -7), (7, 28, 7)), ((-4, 0, -4), (4, 32, 4)),
             ((-12, 12, -4), (12, 20, 4)), ((-16, 10, -6), (-12, 22, 6)), ((12, 10, -6), (16, 22, 6))]
    if across:
        boxes = [((z, y, x), (z1, y1, x1)) for (x, y, z), (x1, y1, z1) in boxes]
    return hitbox_json(boxes)


def build_valve():
    common = b.KINETIC / "Common"
    server = b.KINETIC / "Server/Item"
    items = server / "Items/Infinite"
    item = json.loads((items / "Kinetic_Shaft.json").read_text(encoding="utf-8"))
    item["TranslationProperties"] = {k: f"kinetic.items.{KEY}.{k.lower()}" for k in ("Name", "Description")}
    item["Categories"] = ["Infinite.Logistics"]
    item["Icon"] = f"Icons/ItemsGenerated/{KEY}.png"
    item["Recipe"].update(OutputQuantity=1, Input=[
        {"ItemId": "Kinetic_Fluid_Pipe", "Quantity": 1}, {"ItemId": "Kinetic_Plate_Iron", "Quantity": 1}])
    block = item["BlockType"]
    block.update(VariantRotation="DoublePipe", ParticleColor="#123D8F", BlockEntity={
        "Components": {"InfiniteKinetic": {"Shape": "Shaft"}, "KineticFluidValve": {}}})
    reverse = {"CustomModelAnimation": "Blocks/Infinite/Rotor_Spin_Reverse.blockyanim"}
    states = {}
    closed, opened = valve(), valve(True)
    for model, name in [(closed, "Shut"), (opened, "Open")]:
        model.pack()
        save_png(model.texture, common / f"{ROOT}Valve_{name}.png")
    assert closed.to_json() == opened.to_json()
    item.update(b.held_item(b.KINETIC, KEY, closed, miniature=True))
    save_png(b.render_icon(closed, yaw=-32, pitch=24), common / item["Icon"])
    for across in (False, True):
        prefix = "Across" if across else ""
        hitbox = KEY + ("_Across" if across else "")
        write_json(server / f"Block/Hitboxes/Infinite/{hitbox}.json", hitboxes(across))
        for step in range(STEPS + 1):
            model = valve(step=step, across=across)
            model.pack()
            name = f"Valve_{prefix}{step}"
            path = f"{ROOT}{name}.blockymodel"
            b.write_report(name, model, px.KINETIC, b.spin_poses(SPIN))
            b.write_small_json(common / path, model.to_json())
            for passing in (False, True):
                if passing and step == 0 or not passing and step == STEPS:
                    continue
                status = "Open" if passing else "Shut"
                state = "Open" if step == STEPS else "" if step == 0 else ("Passing" if passing else "Shut") + str(step)
                states[prefix + state] = {
                    "CustomModel": path, "HitboxType": hitbox,
                    "CustomModelTexture": [{"Texture": f"{ROOT}Valve_{status}.png", "Weight": 1}],
                }
                states["Reverse" + prefix + state] = {**states[prefix + state], **reverse}
    block.update(states.pop(""))
    write_json(items / f"{KEY}.json", item)
    b.edit_item_of_many_states(b.KINETIC, KEY, lambda block: block.update(State={"Definitions": states}))


if __name__ == "__main__":
    build_valve()
