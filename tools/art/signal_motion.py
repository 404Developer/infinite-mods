"""Six-way signal pistons, their collision heads and two kinds of adhesive."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import CARBON, CERAMIC, SCARLET


FOLDER = "Blocks/Infinite/Signals/Motion/"
JADE = px.Ramp("Bonding gel", ["#094338", "#0E6952", "#10986A", "#1DBA74", "#53DA81",
                               "#8BE698", "#B3F8AE", "#E2FFCF"], 3)
AMBER = px.Ramp("Resin", ["#702913", "#A43D14", "#CA5610", "#E77712", "#FF9F19",
                          "#FFC445", "#FFDF80", "#FFF3BD"], 3)
MATERIALS = px.SIGNALS + (JADE, AMBER)
# The two stages move together. Their ends stay inside the next bore even at full travel.
STROKE = (0, 3, 11, 21, 29, 32)
TRAVEL = {"Sleeve": 16, "Ram": 32}


@b.painter
def adhesive(face, w, h, seed, tint):
    """Glass-smooth edges around interlocked squares or bubbles of amber resin."""
    x, y = px.grid(w, h)
    edge = np.minimum.reduce([x, y, w - 1 - x, h - 1 - y])
    light = (x + 2 * y < 34).astype(int)
    img = px.image(tint, 3 + light - (x + 2 * y > 64))
    if tint is JADE:
        # Two partially embedded square links. The lower one catches the light from above.
        for dx, dy in ((9, 9), (14, 14)):
            px.border(img, tint, dx, dy, dx + 8, dy + 8, 2, 2, 5, 4)
            px.border(img, tint, dx + 1, dy + 1, dx + 7, dy + 7, 6, 5, 3, 3)
        px.rect(img, tint, 2, 14, 16, 14, 19)
        px.rect(img, tint, 5, 15, 16, 15, 19)
    else:
        for u, v, radius in ((12, 17, 5), (19, 11, 3), (21, 21, 2)):
            r = np.maximum(abs(x - u), abs(y - v)) + np.minimum(abs(x - u), abs(y - v)) // 2
            img[(r == radius) & (y <= v), :3] = tint(2)
            img[(r == radius) & (y > v), :3] = tint(5)
            img[(r < radius) & (x + y < u + v - radius // 2), :3] = tint(5)
            img[(r < radius) & (x + y >= u + v), :3] = tint(3)
            px.put(img, tint, 6, u - 1, v - radius + 1)
    px.border(img, tint, 0, 0, 31, 31, 1, 1, 0, 0)
    px.border(img, tint, 1, 1, 30, 30, 6, 5, 2, 2)
    px.border(img, tint, 2, 2, 29, 29, 4, 4, 5, 3)
    img[(edge == 3) & ((x + y) % 13 < 8), :3] = tint(3)
    for u, v in ((5, 6), (6, 5), (7, 4), (6, 9), (7, 8), (8, 7), (9, 6), (25, 25), (24, 26)):
        px.put(img, tint, 6, u, v)
    for u, v in ((11, 5), (24, 7), (6, 21), (13, 25), (26, 17)):
        px.put(img, tint, 2, u, v)
        px.put(img, tint, 5, u, v + 1)
    px.rect(img, tint, 7, 4, 1, 10, 1)
    px.rect(img, tint, 7, 1, 4, 1, 7)
    return img


@b.spatial
def foot(face, w, h, where, seed):
    """A four-wide insulated contact follows the centre of the rear face."""
    x, _, z = np.abs(where).transpose(2, 0, 1)
    span, line = np.maximum(x, z), np.minimum(x, z)
    img = px.image(CARBON, np.where(span > 13, 4, np.where(span > 11, 1, 2)))
    img[(line < 3) & (span > 5), :3] = CARBON(0)
    img[(line < 2) & (span > 5), :3] = SCARLET(2)
    img[span < 6, :3] = CARBON(5)
    img[span < 5, :3] = CARBON(0)
    img[span < 3, :3] = SCARLET(3)
    img[(abs(x - 10) < 1) & (abs(z - 10) < 1), :3] = CERAMIC(1)
    return img


@b.spatial
def trim(face, w, h, where, seed, light):
    x, _, z = where.transpose(2, 0, 1)
    radius = np.maximum(abs(x), abs(z))
    tone = np.where(x + z < 0, 3, 2)
    tone = np.where(radius >= 14, tone + 1, tone)
    img = px.image(CERAMIC if light else CARBON, tone)
    if light:
        img[(np.minimum(abs(x), abs(z)) < 3) & (radius > 12), :3] = SCARLET(3)
        img[(abs(abs(x) - 12) < 1) & (abs(abs(z) - 12) < 1), :3] = CARBON(1)
    else:
        img[(radius < 8) & (radius >= 7), :3] = CARBON(5)
        img[radius < 7, :3] = CARBON(0)
    return img


@b.spatial
def rim(face, w, h, where, seed, sticky):
    # Side tabs identify a sticky face even when a load covers the pad.
    u, y = sh.wall_coords(face, where)
    img = px.image(CERAMIC, np.where(y % 32 > 30, 4, 2))
    img[(abs(u) >= 6) & (abs(u) < 10), :3] = JADE(3) if sticky else CARBON(4)
    return img


@b.painter
def direction(face, w, h, seed):
    """A recessed porcelain chevron points at the moving end on all four sides."""
    img = px.fill(w, h, CARBON, 1)
    px.inset(img, CARBON, 0, 0, w - 1, h - 1, 0, 4)
    for i in range(5):
        for u in (7 - i, 8 + i):
            px.rect(img, CERAMIC, 2, u, 2 + i, u, 4 + i)
            px.put(img, CERAMIC, 4, u, 2 + i)
    return img


@b.painter
def slide(face, w, h, seed, outer):
    """Longitudinal polish, depth graduations and a red wiper seal."""
    x, y = px.grid(w, h)
    ramp = CERAMIC if outer else CARBON
    img = px.image(ramp, np.where(x == 1, 4, np.where(x == 0, 1, 2)))
    img[:, -1, :3] = ramp(1)
    if w >= 8:
        img[(x == w - 3) | (x == 2), :3] = ramp(3)
        if outer:
            img[(y % 4 == 1) & (x >= w - 4) & (x < w - 1), :3] = CARBON(3)
        else:
            img[:, 1, :3] = CERAMIC(1)
            img[:, 2, :3] = CERAMIC(3)
    img[0, :, :3] = CARBON(1)
    img[1, :, :3] = SCARLET(3) if outer else CARBON(5)
    img[2, :, :3] = CARBON(2)
    return img


@b.spatial
def pad(face, w, h, where, seed, sticky):
    x, _, z = where.transpose(2, 0, 1)
    radius = np.maximum(abs(x), abs(z))
    if sticky:
        # The same green compound and link pattern as the Bonding Block.
        gel = adhesive(JADE)("top", 32, 32)
        img = gel[np.floor(z + 16).astype(int), np.floor(x + 16).astype(int)]
        img[radius >= 9, :3] = JADE(1)
        rim = (radius < 9) & (radius >= 8)
        img[rim, :3] = JADE.map(np.where(x[rim] + z[rim] < 0, 6, 4))
        return img
    img = px.image(CARBON, np.where((x + z) % 5 < 2, 2, 3))
    img[radius >= 9, :3] = CARBON(1)
    img[(radius < 9) & (radius >= 8), :3] = CARBON(5)
    img[radius < 5, :3] = CARBON(1)
    img[radius < 4, :3] = CERAMIC(2)
    img[radius < 3, :3] = CERAMIC(4)
    return img


def housing(out):
    dark = trim(False)
    edge = b.shell(CARBON, 3)
    parts = [
        *sh.slab("Foot", sh.rounded(30, 30, (3, 2, 1)), 0, 3,
                 {"*": edge, "top": dark, "bottom": foot()}),
        *sh.slab("Barrel", sh.square_ring(26, 12, (2, 1)), 3, 19, b.shell(CARBON, 2)),
        *sh.slab("Flange", sh.square_ring(30, 12, (3, 2, 1)), 19, 22,
                 {"*": edge, "top": dark, "bottom": dark}),
        *sh.slab("Seal", sh.square_ring(24, 12, (3, 2, 1)), 22, 24,
                 {"*": b.shell(CARBON, 1), "top": dark}),
    ]
    rails = b.shell(CARBON, 4)
    badge = {"*": b.solid(CARBON, 1), "front": direction()}
    for i in range(4):
        face = [
            Box("Arrow", (0, 12, 13.5), size=(16, 10, 1), paint=badge),
            Box("Power", (0, 5, 13.5), size=(8, 2, 1), paint=b.solid(SCARLET, 4 if out else 1),
                shading="fullbright" if out else "standard"),
            Box("Left", (-10, 11, 14), size=(2, 16, 2), paint=rails),
            Box("Right", (10, 11, 14), size=(2, 16, 2), paint=rails),
        ]
        for panel in face:
            panel.name += str(i)
            part = sh.turned_node(panel, quat("y", i * 90))
            part.pos = tuple(round(v, 3) for v in part.pos)
            parts.append(part)
    return parts


def piston(sticky, out, head_only=False):
    # A square 8-wide rod slides through the 12-wide hollow sleeve. At full
    # reach three texels of rod and four of sleeve still sit inside their guides.
    bottom, top = (0, 8) if head_only else (4, 24)
    sleeve = sh.slab("Collar", sh.square_ring(12, 8, ()), bottom, top,
                     {"*": slide(True), "top": b.solid(CARBON, 4), "bottom": b.solid(CARBON, 0)})
    graphite = b.shell(CARBON, 2)
    ram = [
        Box("Rod", (0, 14.5, 0), size=(8, 19, 8),
            paint={"*": slide(False), "top": graphite, "bottom": graphite}),
        *sh.slab("Shoulder", sh.rounded(18, 18), 24, 26, graphite),
        *sh.slab("Shoe", sh.rounded(30, 30, (3, 2, 1)), 26, 29,
                 {"*": graphite, "bottom": trim(False)}),
        *sh.slab("Rim", sh.rounded(30, 30, (3, 2, 1)), 29, 31,
                 {"*": rim(sticky), "top": trim(True), "bottom": graphite}),
        *sh.slab("Grip", sh.rounded(20, 20, (3, 2, 1)), 31, 32,
                 {"*": b.solid(JADE if sticky else CARBON, 2), "bottom": graphite, "top": pad(sticky)}),
    ]
    if head_only:
        return Model(sleeve + ram)
    return Model([*housing(out),
                  Node("Sleeve", (0, TRAVEL["Sleeve"] if out else 0, 0), children=sleeve),
                  Node("Ram", (0, TRAVEL["Ram"] if out else 0, 0), children=ram)])


def stroke(out):
    # Position deltas end at zero on both clips. A model loaded at rest therefore
    # looks the same as the last frame, even when no animation is playing.
    moves = {}
    for part, distance in TRAVEL.items():
        sign = -1 if out else 1
        moves[part] = [(frame, (0, sign * distance * fraction / 32, 0))
                       for frame, fraction in enumerate(reversed(STROKE))]
    clip = anim.machine({}, frames=len(STROKE), moves=moves)
    clip["holdLastKeyframe"] = True
    return clip


def shape(name, model):
    model.pack()
    b.write_report(name, model, MATERIALS)
    folder = b.SIGNALS / "Common" / FOLDER
    b.write_small_json(folder / f"{name}.blockymodel", model.to_json())
    save_png(model.texture, folder / f"{name}.png")
    return {"CustomModel": FOLDER + name + ".blockymodel",
            "CustomModelTexture": [{"Texture": FOLDER + name + ".png", "Weight": 1}]}


def bounds(name, sections):
    boxes = [((-r, lo, -r), (r, hi, r)) for lo, hi, r in sections]
    write_json(b.SIGNALS / f"Server/Item/Block/Hitboxes/Infinite/Signals_{name}.json", hitbox_json(boxes))


def item(name, model, block, inputs, count=1):
    key = "Signals_" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(model, yaw=-32, pitch=28), b.SIGNALS / "Common" / icon)
    data = {
        "TranslationProperties": {k: f"signals.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon, "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        **b.held_item(b.SIGNALS, key, model), "PlayerAnimationsId": "Block",
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": CARBON.hex[4],
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            **block,
        },
    }
    if inputs:
        data["Categories"] = ["Infinite.Signals"]
        data["Recipe"] = {
            "Input": [{"ItemId": part, "Quantity": qty} for part, qty in inputs],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        }
    else:
        data["Variant"] = True
    write_json(b.SIGNALS / f"Server/Item/Items/Infinite/{key}.json", data)


def build_piston(sticky):
    name = "Sticky_Piston" if sticky else "Piston"
    body = piston(sticky, False)
    placed = shape(name, body)
    extended = shape(name + "_Extended", piston(sticky, True))
    mounting = {"VariantRotation": "DoublePipe", "BlockEntity": {"Components": {"InfiniteSignalPiston": {}}}}
    states = {}
    for label in ("Extended", "Retracted"):
        states[label] = {"CustomModelAnimation": FOLDER + f"Piston_{label}.blockyanim",
                         "CustomModelAnimationSpeed": 1, "Looping": False}
    states["Extended"].update(extended, HitboxType="Signals_Piston_Extended")
    inputs = ([("Signals_Piston", 1), ("Signals_Bonding_Block", 1)] if sticky else
              [("Ingredient_Stick", 3), ("Rock_Stone_Cobble", 4), ("Ingredient_Bar_Iron", 1), ("Signals_Wire", 1)])
    item(name, body, {**mounting, **placed, "HitboxType": "Signals_Piston", "State": {"Definitions": states}}, inputs)

    # One continuous mechanism is drawn from the base. The far cell supplies
    # collision and a break target without drawing a second plate during motion.
    head = piston(sticky, False, head_only=True)
    head.pack()
    b.write_report(name + "_Head", head, MATERIALS)
    item(name + "_Head", head, {
        **mounting, "DrawType": "Empty", "HitboxType": "Signals_Piston_Head",
        "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
    }, [])


def build_signal_motion():
    seed = b._made[0]
    try:
        b._made[0] = 38700
        # Match the near and far colliders at the cell boundary, including when vertical.
        fixed = [(0, 22, 15), (22, 24, 12)]
        plate = [(24, 26, 9), (26, 31, 15), (31, 32, 10)]
        bounds("Piston", fixed + plate)
        bounds("Piston_Extended", fixed + [(24, 32, 6)])
        bounds("Piston_Head", [(0, 8, 6), (8, 24, 4)] + plate)
        for out, label in ((True, "Extended"), (False, "Retracted")):
            write_json(b.SIGNALS / "Common" / FOLDER / f"Piston_{label}.blockyanim", stroke(out))
        for sticky in (False, True):
            build_piston(sticky)
        for name, tint, crystal, binder in (("Bonding_Block", JADE, "Green", "Fibre"),
                                             ("Resin_Block", AMBER, "Yellow", "Stick")):
            body = Model([Box("Block", (0, 16, 0), paint=adhesive(tint))])
            item(name, body, {
                **shape(name, body), "Opacity": "Solid", "HitboxType": "Full",
                "BlockSoundSetId": "Soft", "BlockParticleSetId": "Crystal", "ParticleColor": tint.hex[4],
            }, [("Ingredient_Tree_Sap", 2), ("Ingredient_" + binder, 1), ("Ingredient_Crystal_" + crystal, 1)], 4)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_signal_motion()
