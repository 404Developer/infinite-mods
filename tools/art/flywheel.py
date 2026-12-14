"""Build the flywheel, its static miniature and its icon with python tools/art/flywheel.py."""

import json

import numpy as np

import build as art
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, IVORY, RED, STEEL


ITEM = "Kinetic_Flywheel"
RIM, BORE = 64, 50


@art.spatial
def running_surface(face, w, h, where, seed):
    """A wide barrel of polished brass. Two turned grooves leave a narrow lip on each side."""
    x, y, z = art.ROTOR.local(where)
    u = art.wall_u(face, x, z)
    r = np.hypot(x, z)
    angle = np.arctan2(z, x)
    arc = np.floor(RIM / 2 * angle).astype(int)
    strip = px.hash2(arc // 4, 0, seed)
    t = np.where(strip < .22, 1, np.where(strip < .72, 2, 3))
    t = t + px.tiles(u, y, seed, tw=3, th=3, p=.3)
    t = np.where(np.abs(y) < 2, np.maximum(t, 2), t)
    t = np.where(np.abs(y) > 4, 1, t)
    t = np.where(np.abs(y) > 5, np.where(y > 0, 4, 3), t)
    t = np.where(r < BORE / 2 + 1, np.maximum(0, t - 2), t)
    img = px.image(BRASS, np.clip(t, 0, BRASS.top))
    # A single enamel index strap is easy to follow at low RPM.
    strap = (z < -RIM / 2 + 1) & (np.abs(x) < 4)
    img[strap, :3] = RED.map(np.clip(t, 0, RED.top))[strap]
    img[strap & (np.abs(x) < 1), :3] = IVORY(2)
    return img


@art.spatial
def cheek(face, w, h, where, seed, outline):
    """A stepped highlight, a recessed inner lip and eight steel fixings on each face."""
    edge, inside, x, _, z = outline.at(where)
    t = 3 + px.tiles(x, z, seed, tw=3, th=3, p=.4, up=.35)
    t = np.where(edge == 0, 4, np.where(edge == 1, 2, t))
    t = np.where(inside == 0, 0, np.where(inside == 1, 2, t))
    img = px.image(BRASS, t)
    strap = (z < 0) & (np.abs(x) < 4)
    img[strap, :3] = RED.map(np.minimum(RED.top, t))[strap]
    img[strap & (np.abs(x) < 1) & (inside > 0), :3] = IVORY(2)
    for side in (-1, 1):
        for sign in (-1, 1):
            for a, b in ((11, 26), (26, 11)):
                art.stamp(img, x, z, side * a - 1, sign * b - 1, art.rivet_pattern(STEEL))
    return img


@art.painter
def spoke(face, w, h, seed):
    """Bevels run along the cast arms, with shadow under the shoes and at the hub."""
    x, y = px.grid(w, h)
    t = 2 + px.tiles(x, y, seed, tw=5, th=2, p=.25)
    if face in ("front", "back"):
        t -= 1
    t[0, :], t[-1, :] = 3, 0
    t[:, 4], t[:, -5] = 0, 0
    return px.image(RED, np.clip(t, 0, RED.top))


@art.painter
def shoe(face, w, h, seed):
    """The spoke widens into a riveted shoe where it meets the inner wall."""
    t = np.full((h, w), 2 if face in ("top", "bottom") else 1)
    t[0, :], t[-1, :] = 3, 0
    t[:, 0], t[:, -1] = 3, 0
    img = px.image(RED, t)
    if face in ("top", "bottom"):
        for (a, b), colour in art.bolt_pattern(BRASS).items():
            img[2 + b, 1 + a, :3] = colour
    return img


def wheel():
    rim = sh.ring(RIM, BORE)
    lip = art.Outline(rim, art.ROTOR, hole=art.hole_of(RIM, sh.disc(BORE)))
    face = cheek(lip)
    hub = sh.disc(20)
    end = art.enamel_top(RED, art.Outline(hub, art.ROTOR, hole=art.hole_of(20, sh.disc(14))),
                         rivets=[(i * 6 - 1, j * 6 - 1) for i, j in art.CORNERS])
    bearing = sh.disc(14)
    seal = art.brass_face(art.Outline(bearing, art.ROTOR, hole=art.hole_of(14, art.SHAFT)), lip=0)
    parts = [
        *art.shaft_parts(shadows=((-11, 0), (10, 0))),
        *sh.slab("Rim", rim, -6, 6, {"top": face, "bottom": face, "*": running_surface()}),
        *sh.slab("Hub", hub, -7, 7, {"top": end, "bottom": end,
                 "*": art.enamel_wall(RED, art.ROTOR, -7, 7, shaded_top=False)}),
        *sh.slab("Collar", bearing, -10, 10, {"top": seal, "bottom": seal,
                 "*": art.steel_wall(art.ROTOR, -10, 10, dark=False)}),
        *sh.bars("Spoke", 8, 26, 5, 6, spoke()),
    ]
    clamp = shoe()
    for i in range(8):
        angle = 45 * i
        parts.append(Box(f"Shoe_{i}", pos=sh.turned((23.5, 0, 0), angle), rot=quat("y", angle),
                         size=(5, 8, 7), paint=clamp))
    return Model([art.rotor(*parts)])


def main():
    art._made[0] = 1874
    model = wheel()
    model.pack()
    common = art.KINETIC / "Common"
    server = art.KINETIC / "Server/Item"
    path = "Blocks/Infinite/Kinetic/Flywheel"
    # The rotor stays in the protected three by three sweep, one block deep along the shaft.
    corners = np.concatenate([face.corners for face in model.placed])
    assert np.max(np.hypot(corners[:, 0], corners[:, 2])) < 48
    assert corners[:, 1].min() == 0 and corners[:, 1].max() == 32
    poses = art.spin_poses({"Rotor": ("y", 1)}, [i / 60 for i in range(1, 60)])
    art.write_report(ITEM, model, px.KINETIC, poses)
    art.write_small_json(common / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, common / (path + ".png"))
    # Leave the surrounding cells free of fillers. Match the stepped hub inside the centre cell.
    hit = [((-16, 12, -16), (16, 20, 16)), ((-10, 9, -10), (10, 23, 10)),
           ((-7, 6, -7), (7, 26, 7)), ((-4, 0, -4), (4, 32, 4))]
    write_json(server / f"Block/Hitboxes/Infinite/{ITEM}.json", hitbox_json(hit))

    icon = f"Icons/ItemsGenerated/{ITEM}.png"
    save_png(art.render_icon(model, yaw=-52, pitch=23, model_rotation=art.tilt("z", -90)), common / icon)
    model.nodes[0].name = "Flywheel"
    items = server / "Items/Infinite"
    data = json.loads((items / "Kinetic_Shaft.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {k: f"kinetic.items.{ITEM}.{k.lower()}" for k in ("Name", "Description")}
    data.update(Icon=icon, **art.held_item(art.KINETIC, ITEM, model, miniature=True))
    data["Recipe"].update(OutputQuantity=1, Input=[{"ItemId": "Kinetic_Shaft", "Quantity": 1},
                                                  {"ItemId": "Ingredient_Bar_Bronze", "Quantity": 8}])
    block = data["BlockType"]
    block.update(CustomModel=path + ".blockymodel", HitboxType=ITEM, ParticleColor="#D4AF37")
    block["CustomModelTexture"][0]["Texture"] = path + ".png"
    block["BlockEntity"]["Components"]["InfiniteKinetic"].update(Wide=True, SweepsCorners=True)
    write_json(items / f"{ITEM}.json", data)


if __name__ == "__main__":
    main()
