"""Build the pump, fluid pipes and carried models with python tools/art/kinetic_pipes.py."""

import numpy as np

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, qmatrix, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

PIPE = "Kinetic_Fluid_Pipe"
PUMP = "Kinetic_Mechanical_Pump"
COMMON = b.KINETIC / "Common"
SERVER = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Fluids"
HITBOXES = SERVER / "Block/Hitboxes/Infinite"
# FluidPipe state masks are local to the model. Use the same bit order for
# meshes and hitboxes. The placed block turns them both into world space.
PORTS = tuple(b.CABLE_SIDES[side] for side in "DUNSWE")
FACES = tuple(("-" if sign < 0 else "+") + "XYZ"[axis] for axis, sign in PORTS)


def skin(name):
    return [{"Texture": f"{FOLDER}/{name}.png", "Weight": 1}]


def write_item(key, held, look, components, states, ingredients, count, icon):
    """Keep the carried copy still and in the item atlas, even for a moving block."""
    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics" if key == PIPE else "Infinite.Machines"],
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": 0.6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        **b.held_item(b.KINETIC, key, held),
        "PlayerAnimationsId": "Block",
        "Recipe": {
            "Input": [{"ItemId": part, "Quantity": number} for part, number in ingredients],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **look,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#B87333",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": components},
        },
    }
    save_png(icon, COMMON / item["Icon"])
    write_json(SERVER / f"Items/Infinite/{key}.json", item)
    b.edit_item_of_many_states(b.KINETIC, key, lambda block: block.update(State={"Definitions": states}))


@b.painter
def manifold(face, w, h, seed):
    """Blind faces have a blue enamel plate with a glazed drop in the centre."""
    img = px.fill(w, h, BRASS, 2)
    px.raised(img, BRASS, 0, 0, 11, 11)
    px.rect(img, COBALT, 2, 1, 1, 10, 10)
    px.raised(img, COBALT, 1, 1, 10, 10)
    for x in (1, 9):
        for y in (1, 9):
            px.rivet(img, x, y)
    px.rect(img, COBALT, 0, 3, 3, 8, 9)
    for y, radius in enumerate((1, 1, 2, 3, 3, 2), 3):
        px.rect(img, TEAL, 1 if y == 8 else 2, 6 - radius, y, 5 + radius, y)
        px.put(img, TEAL, 3, 6 - radius, y)
    px.put(img, IVORY, 3, 4, 6)
    return img


@b.painter
def tube_wall(face, w, h, seed):
    """Paint streaks along the copper and shadow the two joints."""
    x, y = px.grid(w, h)
    t = 2 + px.tiles(x, y, seed, tw=2, th=5, p=.23)
    if w <= 2:
        t[:] = 1
    else:
        t[:, 0], t[:, 1], t[:, -1] = 2, 3, 1
        t[1:min(5, h - 1), 1] = 4
    t[[0, -1], :] = 0
    return px.image(COPPER, np.clip(t, 0, COPPER.top))


@b.painter
def socket(face, w, h, seed):
    """The open end shows a lip of copper and a deep bore."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.raised(img, STEEL, 0, 0, w - 1, h - 1, 2, 0)
    px.raised(img, COPPER, 1, 1, w - 2, h - 2)
    px.inset(img, COPPER, 2, 2, w - 3, h - 3, 0, 2)
    px.inset(img, GRAPHITE, 3, 3, w - 4, h - 4, 0, 2)
    return img


def orient(parts, face):
    """Build every arm pointing up, then put it on one of the six model faces."""
    nodes = []
    for part in parts:
        node = sh.turned_node(part, sh.FACING[face])
        x, y, z = node.pos
        node.pos = (x, y + 16, z)
        nodes.append(node)
    return nodes


def check_ports(model, mask, suffix="Gasket"):
    """Each connected face must end flush, centred, with the socket pointing out."""
    actual = 0
    for box in model.nodes:
        if not box.name.endswith(suffix):
            continue
        normal = qmatrix(box.rot)[:, 1]
        axis = int(np.argmax(np.abs(normal)))
        sign = int(round(normal[axis]))
        bit = PORTS.index((axis, sign))
        outward = np.zeros(3)
        outward[axis] = sign
        assert np.allclose(normal, outward, atol=.0001), (mask, box.name, normal)
        end = np.array(box.pos) + normal * box.extent[1] / 2
        assert np.allclose(end, (0, 16, 0) + 16 * outward, atol=.0001), (mask, box.name, end)
        assert not actual & (1 << bit), (mask, box.name)
        actual |= 1 << bit
    assert actual == mask, (mask, actual)


def bounds(mask, straight):
    boxes = [] if straight else [((-6, 10, -6), (6, 22, 6))]
    for bit, (axis, sign) in enumerate(PORTS):
        if mask & (1 << bit):
            for start, end, radius in ((0 if straight else 6, 12, 4), (12, 16, 6)):
                lo, hi = [-radius] * 3, [radius] * 3
                lo[axis], hi[axis] = sorted((sign * start, sign * end))
                lo[1] += 16
                hi[1] += 16
                boxes.append((tuple(lo), tuple(hi)))
    return boxes


def pipes():
    """All 64 local face masks share an atlas. Straight runs omit the junction box."""
    b._made[0] = 21500
    hub = Box("Manifold", (0, 16, 0), size=(12, 12, 12), paint=manifold())
    copper = {**b.metal(COPPER), "*": tube_wall()}
    clamp = b.metal(BRASS, 2)
    band = b.metal(COBALT)
    end = {"top": socket(), "*": b.solid(GRAPHITE, 1)}
    cross = sh.rounded(8, 8, (1,))
    stems, joints, runs = {}, {}, {}
    for bit, face in enumerate(FACES):
        name = "Port" + str(bit)
        stems[bit] = orient(sh.slab(name + "Tube", cross, 6, 12, copper), face)
        joints[bit] = orient([
            *sh.slab(name + "Cuff", sh.rounded(10, 10, (1,)), 12, 13, band),
            *sh.slab(name + "Union", sh.rounded(12, 12, (2, 1)), 13, 15, clamp),
            Box(name + "Gasket", (0, 15.5, 0), size=(10, 1, 10), paint=end),
        ], face)
        if bit % 2:
            runs[3 << (bit - 1)] = orient(sh.slab(name + "Run", cross, -12, 12, copper), face)

    whole = Model([hub] + [part for group in (stems, joints, runs) for side in group.values() for part in side])
    whole.pack()
    models = []
    for mask in range(64):
        nodes = list(runs.get(mask, [hub]))
        for bit in range(6):
            if mask & (1 << bit):
                if mask not in runs:
                    nodes.extend(stems[bit])
                nodes.extend(joints[bit])
        visible = {id(n) for n in nodes}
        model = Model(nodes)
        model.placed = [p for p in whole.placed if id(p.box) in visible]
        model.texture = whole.texture
        models.append(model)
    return models


def build_pipes():
    models = pipes()
    b.write_report(PIPE, models[63], px.KINETIC)
    b.write_report(PIPE + "_Straight", models[3], px.KINETIC)
    b.write_report(PIPE + "_Held", models[48], px.KINETIC)
    save_png(models[0].texture, COMMON / FOLDER / "Pipe.png")
    states = {}
    for mask, model in enumerate(models):
        name = f"Pipe{mask}"
        check_ports(model, mask)
        assert model.seams() == ([], []), name
        path = f"{FOLDER}/{name}.blockymodel"
        b.write_small_json(COMMON / path, model.to_json())
        key = f"{PIPE}_{mask}"
        write_json(HITBOXES / f"{key}.json", hitbox_json(bounds(mask, mask in (3, 12, 48))))
        states[name] = {"CustomModel": path, "HitboxType": key}
    held = models[48]
    look = {**states["Pipe0"], "CustomModelTexture": skin("Pipe")}
    write_item(PIPE, held, look, {"KineticFluidPipe": {}}, states,
               [("Kinetic_Plate_Copper", 2), ("Ingredient_Bar_Copper", 1)], 4,
               b.render_icon(held, yaw=-35, pitch=28))


@b.spatial
def arrow_wall(face, w, h, where, seed, ramp, y0, reverse):
    """Repeat the flow arrow around each housing so it reads from every side of a pipe."""
    x, y, z = b.MODEL.local(where)
    u = b.wall_u(face, x, z)
    row = np.floor(y - y0 + 1e-6).astype(int)
    t = ramp.key + px.tiles(u, y, seed, tw=3, th=2, p=.27)
    t = np.where(row == 0, 0, np.where(row == 7, ramp.key + 1, t))
    img = px.image(ramp, t)
    brass = px.image(BRASS, np.where(row == 0, 0, np.where(row == 7, 4, 2)))
    corner = np.abs(u) > 7
    img[corner] = brass[corner]
    for left in (-7, 5):
        for top in (1, 5):
            b.stamp(img, u, row, left, top, b.rivet_pattern())
    height = 7 - row if reverse else row
    radius = np.array([0, 1, 1, 1, 4, 3, 2, 1])[height]
    img[np.abs(u) < radius + 1, :3] = ramp(0)
    img[np.abs(u) < radius, :3] = IVORY(3)
    img[(np.abs(u) < radius) & (height == 4), :3] = IVORY(2)
    return img


def pump(reverse=False):
    """Two fixed sockets with a narrow pin driving the cog between them."""
    b._made[0] = 21600
    gear = [p for p in b.cog_parts() if not p.name.startswith("Shaft_")]
    gear.extend(b.shaft_parts(-5, 5, name="Pin"))
    nodes = [b.rotor(*gear)]
    body = sh.rounded(20, 20, (3, 2, 1))
    flange = sh.rounded(16, 16, (2, 1))
    lip_outline = b.Outline(flange, hole=b.hole_of(16, np.ones((10, 10), dtype=bool)))
    rivets = [(x, z) for x in (-7, 5) for z in (-7, 5)]
    lip_face = b.brass_face(lip_outline, lit=True, rivets=rivets)
    lip_paint = {**b.metal(BRASS), "top": lip_face, "bottom": lip_face}
    collar = sh.disc(14)
    for upper in (False, True):
        name = "Upper" if upper else "Lower"
        y0, seal, lip, end = (22, 21, 30, 31) if upper else (2, 10, 1, 0)
        ramp = RED if upper != reverse else COBALT
        cap = b.enamel_top(ramp, b.Outline(body, hole=b.hole_of(20, flange)))
        paint = {"top": cap, "bottom": cap, "*": arrow_wall(ramp, y0, reverse)}
        bore = {"top" if upper else "bottom": socket(), "*": b.solid(GRAPHITE, 1)}
        nodes.extend([
            *sh.slab(name + "Bearing", collar, seal, seal + 1, b.metal(STEEL)),
            *sh.slab(name + "Case", body, y0, y0 + 8, paint),
            *sh.slab(name + "Lip", flange, lip, lip + 1, lip_paint),
            Box(name + "Mouth", (0, end + .5, 0), size=(10, 1, 10), paint=bore),
        ])
    return Model(nodes)


def build_pump():
    forward, backward = pump(), pump(True)
    forward.pack()
    backward.pack()
    assert forward.to_json() == backward.to_json()
    poses = b.spin_poses({"Rotor": ("y", 1)}, [n / 60 for n in range(1, 60)])
    b.write_report(PUMP, forward, px.KINETIC, poses)
    b.write_report(PUMP + "_Back", backward, px.KINETIC)
    mesh = f"{FOLDER}/Mechanical_Pump.blockymodel"
    b.write_small_json(COMMON / mesh, forward.to_json())
    save_png(forward.texture, COMMON / FOLDER / "Mechanical_Pump.png")
    save_png(backward.texture, COMMON / FOLDER / "Mechanical_Pump_Back.png")
    write_json(HITBOXES / f"{PUMP}.json", hitbox_json([
        ((-5, 0, -5), (5, 32, 5)),
        ((-8, 1, -8), (8, 2, 8)),
        ((-10, 2, -10), (10, 10, 10)),
        ((-7, 10, -7), (7, 22, 7)),
        ((-16, 12, -16), (16, 20, 16)),
        ((-10, 22, -10), (10, 30, 10)),
        ((-8, 30, -8), (8, 31, 8)),
    ]))
    look = {
        "CustomModel": mesh, "CustomModelTexture": skin("Mechanical_Pump"),
        "CustomModelAnimation": "Blocks/Infinite/Rotor_Spin.blockyanim",
        "CustomModelAnimationSpeed": 0, "Looping": True,
        "VariantRotation": "DoublePipe", "HitboxType": PUMP,
    }
    # Either reversing the drive or flipping the ports changes the outlet. Doing both restores it.
    reverse = {"CustomModelAnimation": "Blocks/Infinite/Rotor_Spin_Reverse.blockyanim"}
    flipped = {"CustomModelTexture": skin("Mechanical_Pump_Back")}
    states = {"Reverse": {**reverse, **flipped}, "Flipped": flipped, "ReverseFlipped": reverse}
    components = {
        "InfiniteKinetic": {
            "Shape": "Cog", "Teeth": b.COG_TEETH, "Impact": 4, "Sound": "SFX_Kinetic_Gears",
            "SoundBySpeed": "Bands", "SoundEvery": b.MACHINE_SOUND_EVERY,
        },
        "KineticMechanicalPump": {},
    }
    write_item(PUMP, forward, look, components, states, [(PIPE, 1), ("Kinetic_Cogwheel", 1)], 1,
               b.render_icon(forward, yaw=-44, pitch=23, model_rotation=b.tilt("z", -90)))


def build_kinetic_pipes():
    seed = b._made[0]
    try:
        build_pipes()
        build_pump()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_kinetic_pipes()
