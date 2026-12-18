"""The survey scroll, drafting carriage and twin tracing mirror."""

import numpy as np

import build as b
from infinite_art import anim, outline, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmul, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from infinite_art.render import render_icon

FOLDER = "Blocks/Infinite/Kinetic/Blueprints/"
PLAN = "Blueprint"
PRINTER = "Blueprint_Printer"
MIRROR = "Symmetry_Mirror"
COSTS = {
    PLAN: [("Ingredient_Fibre", 4), ("Ingredient_Stick", 2), ("Kinetic_Plate_Copper", 1)],
    PRINTER: [("Kinetic_Item_Vault", 1), ("Kinetic_Cogwheel", 2), ("Kinetic_Plate_Bronze", 2),
              ("Ingredient_Crystal_Cyan", 1)],
    MIRROR: [("Kinetic_Blueprint_Printer", 1), ("Kinetic_Plate_Gold", 2), ("Ingredient_Crystal_Cyan", 2)],
}


def part(name, pos, size, ramp, **faces):
    return Box(name, pos, size=size, paint={**b.metal(ramp), **faces})


@b.painter
def drawing(face, w, h, seed, twin=False):
    """A stairwell, courtyard and two bays in chalk on a blue ruled sheet."""
    u, v = px.grid(w, h)
    img = px.image(COBALT, np.where((u + 1) % 4 * ((v + 1) % 4) == 0, 3, 2))
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    px.border(img, TEAL, 1, 1, w - 2, h - 2, 2)
    mid = w // 2
    px.border(img, IVORY, 3, 3, mid + 1, h - 4, 3)
    px.rect(img, IVORY, 3, 3, h // 2, mid, h // 2)
    px.rect(img, IVORY, 3, mid - 2, h // 2, mid - 2, h - 4)
    px.rect(img, COBALT, 2, mid - 1, h - 4, mid, h - 4)
    for y in range(5, h // 2, 2):
        px.rect(img, TEAL, 3, 4, y, 6, y)
    if twin:
        img[:, mid:] = img[:, :mid][:, ::-1]
        px.rect(img, BRASS, 4, mid, 2, mid, h - 3)
    else:
        px.border(img, IVORY, mid + 1, 5, w - 4, h - 6, 3)
        px.rect(img, COBALT, 2, mid + 1, 6, mid + 1, 7)
        px.rect(img, BRASS, 4, w - 6, 3, w - 4, 3)
        px.rect(img, BRASS, 4, w - 4, 3, w - 4, 5)
    return img


@b.painter
def ruler(face, w, h, seed):
    img = px.fill(w, h, BRASS, 3)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1)
    for x in range(1, w - 1, 2):
        px.rect(img, BRASS, 0, x, 0, x, int(x % 4 == 1))
    return img


def scroll():
    sheet = drawing()
    nodes = [part("Plan", (0, 14, 0), (18, 18, 1), COBALT, front=sheet, back=sheet)]
    for i, y in enumerate((3, 25)):
        nodes.extend([
            part(f"Roll{i}", (0, y, 0), (18, 4, 4), IVORY),
            part(f"Wrap{i}", (0, y, 2.5), (18, 2, 1), COBALT),
            part(f"Fold{i}", (0, y, -2.5), (18, 2, 1), COBALT),
        ])
        for j, sign in enumerate((-1, 1)):
            nodes.extend([
                part(f"Ferrule{i}{j}", (10 * sign, y, 0), (2, 6, 6), BRASS),
                part(f"Nut{i}{j}", (11.5 * sign, y, 0), (1, 4, 4), RED),
            ])
    for i, sign in enumerate((-1, 1)):
        nodes.append(part(f"Slide{i}", (10 * sign, 14, 0), (1, 16, 2), STEEL))
    cursor = Node("Cursor", (0, 8, 0))
    cursor.add(part("Straightedge", (0, 0, 1.5), (19, 2, 1), BRASS, front=ruler()),
               part("Index", (5, .5, 2.5), (3, 3, 1), RED),
               part("Crystal", (5, 1, 3.5), (1, 2, 1), TEAL))
    for i, sign in enumerate((-1, 1)):
        cursor.add(part(f"Latch{i}", (10.5 * sign, 0, 2.5), (2, 3, 3), BRASS))
    return Model([*nodes, cursor])


def survey_pose(first_person):
    """Raise the plan and sweep its sliding rule once across the sheet."""
    def turn(axis, angles):
        return [dict(time=t, delta=dict(zip("xyzw", quat(axis, a))), interpolationType="smooth")
                for t, a in zip((0, 5, 11, 18), angles)]

    shoulder = ((-49, 10, -30), (-55, 8, -25), (-53, 8, -22), (-49, 10, -30)) if first_person else (
        (-16, 2, -3), (-27, 5, -8), (-30, 7, -9), (-16, 2, -3))
    reach = [anim._offset(t, pos) for t, pos in (
        (0, (-41, -32, 61)), (5, (-36, -28, 64)), (11, (-35, -28, 66)), (18, (-41, -32, 61)),
    )] if first_person else []
    arm = []
    for t, (pitch, yaw, roll) in zip((0, 5, 11, 18), shoulder):
        q = qmul(quat("z", roll), qmul(quat("y", yaw), quat("x", pitch)))
        arm.append(dict(time=t, delta=dict(zip("xyzw", q)), interpolationType="smooth"))
    tracks = {
        "R-Arm": anim._track(position=reach, orientation=arm),
        "R-Forearm": anim._track(orientation=turn("x", (-40, -46, -45, -40) if first_person else (-32, -50, -48, -32))),
        "R-Hand": anim._track(orientation=turn("z", (-6, 6, 9, -6))),
        "R-Attachment": anim._track(position=[anim._offset(0, (0, 0, 5) if first_person else (2, -2, 2))]),
        "Cursor": anim._track(position=[anim._offset(t, (0, y, 0))
                                        for t, y in ((0, 0), (3, 0), (10, 12), (12, 12), (17, 0), (18, 0))]),
    }
    return {"formatVersion": 1, "duration": 18, "holdLastKeyframe": False, "nodeAnimations": tracks}


def target_outline():
    """Slim cyan corner brackets leave the site visible through a stack of outlines."""
    name = "Kinetic_Blueprint_Outline"
    texture = f"Particles/Textures/Infinite/{name}.png"
    img = np.zeros((32, 32, 4))
    x, y = px.grid(32, 32)
    x, y = np.minimum(x, 31 - x), np.minimum(y, 31 - y)
    img[np.minimum(x, y) == 0] = (*TEAL(2), .55)
    img[(np.minimum(x, y) < 2) & (np.maximum(x, y) < 6)] = (*TEAL(3), .95)
    img[(np.minimum(x, y) < 3) & (np.maximum(x, y) == 15)] = (*TEAL(2), .9)
    save_png(img, b.KINETIC / "Common" / texture)
    folder = b.KINETIC / "Server/Particles/Infinite/Kinetic"
    for suffix, flat in (("", False), ("_Flat", True)):
        spawner = outline._spawner(texture, 1.02, flat)
        spawner["ParticleLifeSpan"] = {"Min": 1.4, "Max": 1.4}
        write_json(folder / f"Spawners/{name}{suffix}.particlespawner", spawner)
    faces = []
    for d in (-.51, .51):
        faces.append({"SpawnerId": name, "PositionOffset": {"X": 0, "Y": 0, "Z": d}})
        faces.append({"SpawnerId": name, "PositionOffset": {"X": d, "Y": 0, "Z": 0},
                      "RotationOffset": {"Yaw": 90}})
    faces.append({"SpawnerId": name + "_Flat", "PositionOffset": {"X": 0, "Y": .51, "Z": 0}})
    write_json(folder / f"{name}.particlesystem",
               {"Spawners": faces, "LifeSpan": 1.9, "BoundingRadius": 2, "IsImportant": True})


@b.painter
def vent(face, w, h, seed, ramp):
    img = px.fill(w, h, ramp, 2)
    px.raised(img, ramp, 0, 0, w - 1, h - 1)
    for x in range(4, w - 4, 2):
        px.rect(img, GRAPHITE, 0, x, 1, x, h - 3)
        px.put(img, ramp, 4, x, h - 2)
    for x in (1, w - 3):
        px.rivet(img, x, 2, BRASS)
    return img


@b.painter
def silver(face, w, h, seed, running):
    """Cold silvered glass, crossed by two diagonal highlights and a split reflection."""
    u, v = px.grid(w, h)
    band = u + v // 2
    img = px.image(TEAL, np.where((band % 10) < 4, 2, 1))
    img[(band % 10 == 1) | (band % 10 == 3), :3] = TEAL(3)
    px.inset(img, TEAL, 0, 0, w - 1, h - 1, 0, 3)
    mid = w // 2
    px.rect(img, BRASS, 4 if running else 2, mid - 1, 1, mid, h - 2)
    for i in range(4):
        for x in (mid - 4 - i, mid + 3 + i):
            px.rect(img, IVORY, 3 if running else 2, x, h // 2 - i, x, h // 2 + i)
    return img


def bed(twin, running):
    body = RED if twin else COBALT
    nodes = []
    for name, w, d, low, high, metal in (
        ("Sole", 30, 26, 0, 2, STEEL), ("Inlay", 30, 26, 2, 3, BRASS),
        ("Body", 28, 24, 3, 9, body), ("Bead", 30, 26, 9, 10, BRASS),
        ("Deck", 30, 26, 10, 11, body),
    ):
        paint = b.metal(metal)
        if name == "Body":
            paint["left"] = paint["right"] = paint["front"] = paint["back"] = vent(body)
        nodes.extend(sh.slab(name, sh.rounded(w, d), low, high, paint))
    nodes += [
        part("Drawer", (0, 6, 12.5), (18, 6, 1), STEEL),
        part("Handle", (0, 6, 13.5), (10, 2, 1), BRASS),
        part("Bed", (0, 11.5, 1), (20, 1, 16), COBALT, top=drawing(twin)),
        part("Scale", (0, 11.5, 11), (20, 1, 2), BRASS, top=ruler()),
    ]
    light = TEAL if running else BRASS
    for i, sign in enumerate((-1, 1)):
        x = sign * 12
        nodes += [
            part(f"Case{i}", (x, 18.5, -3), (4, 11, 8), body),
            part(f"Shoe{i}", (x, 12, -2.5), (4, 2, 9), BRASS),
            part(f"Rod{i}", (x, 18.5, 1.5), (2, 11, 1), STEEL),
            part(f"Cap{i}", (x, 25, -3), (5, 2, 10), BRASS),
            part(f"Top{i}", (x, 27, -3), (4, 2, 8), body),
            part(f"Jewel{i}", (x, 28.5, -3), (2, 1, 4), light),
            part(f"Window{i}", (x, 6, 12.5), (3, 4, 1), light),
            part(f"Brake{i}", (x, 12, 7), (4, 2, 5), STEEL),
            part(f"Lock{i}", (x, 14, 7), (2, 2, 3), BRASS),
        ]
    nodes += [
        part("Guide", (0, 22, -4), (20, 4, 4), STEEL),
        part("Rail", (0, 22, -1.5), (20, 2, 1), BRASS, front=ruler()),
        part("Cable", (0, 18, -5), (20, 1, 2), COPPER),
        part("Paper", (0, 13, 7), (20, 2, 2), IVORY),
    ]
    return nodes


def reflector(running):
    glass = silver(running)
    return [
        part("Pedestal", (0, 12, -10), (20, 2, 6), BRASS),
        part("Mirror", (0, 21, -10), (18, 16, 3), TEAL, front=glass, back=glass),
        part("Crown", (0, 30, -10), (18, 2, 4), BRASS),
        part("Keystone", (0, 31.5, -10), (12, 1, 4), RED),
        *[part(f"Bezel{i}", (10 * s, 21, -10), (2, 16, 4), BRASS)
          for i, s in enumerate((-1, 1))],
    ]


def spool():
    roller = Node("Roller", (0, 19, -10))
    roller.add(part("Reel", (0, 0, 0), (16, 4, 4), IVORY),
               part("Seam", (0, 2.5, 0), (16, 1, 2), COBALT))
    posts = []
    for i, s in enumerate((-1, 1)):
        roller.add(part(f"Hub{i}", (9 * s, 0, 0), (2, 5, 5), COPPER))
        posts += [
            part(f"Bearing{i}", (11 * s, 16, -10), (2, 10, 5), COBALT),
            part(f"Boss{i}", (12.5 * s, 19, -10), (1, 3, 3), BRASS),
        ]
    return [roller, *posts]


def tracer(i, twin, running):
    x = -7 if i == 0 else 7
    body = COBALT if twin else RED
    trace = Node(f"Tracer{i}", (x, 22, 1))
    trace.add(part(f"Housing{i}", (0, 0, 0), (5, 6, 4), body),
              part(f"Foot{i}", (0, -3.5, .5), (5, 1, 5), BRASS),
              part(f"Hood{i}", (0, 3.5, .5), (5, 1, 5), BRASS),
              part(f"Crest{i}", (0, 5, .5), (3, 2, 3), body),
              part(f"Light{i}", (0, 0, 2.5), (3, 4, 1), TEAL if running else STEEL))
    pen = Node(f"Pen{i}")
    pen.add(part(f"PenShaft{i}", (0, -4, 0), (2, 4, 2), STEEL),
            part(f"Nib{i}", (0, -6.5, 0), (3, 1, 3), COPPER),
            part(f"Tip{i}", (0, -7.5, 0), (1, 1, 1), TEAL if running else IVORY))
    trace.add(pen)
    return trace


def station(twin, running=False):
    b._made[0] = 42800
    nodes = bed(twin, running)
    nodes.extend(reflector(running) if twin else spool())
    nodes.extend(tracer(i, twin, running) for i in range(2 if twin else 1))
    return Model(nodes)


def motion(twin):
    """The pen lifts at each end, traverses the sheet in half a second and returns."""
    tracks = {} if twin else anim.turns({"Roller": ("x", -1)})["nodeAnimations"]
    for i in range(2 if twin else 1):
        travel = (4 if i == 0 else -4) if twin else 14
        tracks[f"Tracer{i}"] = anim._track(position=[
            anim._offset(t, (x, 0, 0)) for t, x in ((0, 0), (4, 0), (26, travel), (34, travel), (56, 0))
        ])
        tracks[f"Pen{i}"] = anim._track(position=[
            anim._offset(t, (0, y, 0)) for t, y in ((0, 0), (4, -2), (26, -2), (30, 0), (34, -2), (56, -2), (60, 0))
        ])
    return {"formatVersion": 1, "duration": 60, "holdLastKeyframe": False, "nodeAnimations": tracks}


def bounds(twin):
    """Fixed support along the tool's swept path. Leave both sides of the carriage open."""
    boxes = [
        ((-9, 3, 12), (9, 9, 13)), ((-5, 5, 13), (5, 7, 14)),
        ((-10, 11, -7), (10, 12, 9)), ((-10, 11, 10), (10, 12, 12)),
        ((-10, 12, 6), (10, 14, 8)),
        ((-10, 20, -6), (10, 24, -1)), ((-10, 17.5, -6), (10, 18.5, -4)),
    ]
    for y0, y1, width in ((0, 3, 15), (3, 9, 14), (9, 11, 15)):
        for step in range(3):
            w, d = width - step, width - 4 + step
            boxes.append(((-w, y0, -d), (w, y1, d)))
    for lo, hi in (((-7, -3), (3, 7)) if twin else ((-7, 7),)):
        boxes += [
            ((lo - 2.5, 18, -1), (hi + 2.5, 26, 4)),
            ((lo - 1.5, 26, 0), (hi + 1.5, 28, 3)),
            ((lo - 1.5, 12, -.5), (hi + 1.5, 18, 2.5)),
        ]
    for x in (-12, 12):
        boxes += [
            ((x - 1.5, 4, 12), (x + 1.5, 8, 13)),
            ((x - 2, 11, -7), (x + 2, 24, 2)),
            ((x - 2.5, 24, -8), (x + 2.5, 26, 2)), ((x - 2, 26, -7), (x + 2, 28, 1)),
            ((x - 1, 28, -5), (x + 1, 29, -1)),
            ((x - 2, 11, 4.5), (x + 2, 13, 9.5)), ((x - 1, 13, 5.5), (x + 1, 15, 8.5)),
        ]
    if twin:
        boxes += [((-10, 11, -13), (10, 13, -7)), ((-9, 13, -11.5), (9, 29, -8.5)),
                  ((-11, 13, -12), (-9, 29, -8)), ((9, 13, -12), (11, 29, -8)),
                  ((-9, 29, -12), (9, 31, -8)), ((-6, 31, -12), (6, 32, -8))]
    else:
        boxes.append(((-10, 15.45, -13.55), (10, 22.55, -6.45)))
        for x in (-11, 11):
            boxes.append(((x - 1, 11, -12.5), (x + 1, 21, -7.5)))
            boxes.append(((x - 2, 17.5, -11.5), (x + 2, 20.5, -8.5)))
    return boxes


def survey_action():
    base = "Characters/Animations/Infinite/Kinetic/Blueprint_Survey"
    gesture = {
        "FirstPerson": base + "_FPS.blockyanim", "ThirdPerson": base + ".blockyanim",
        "ThirdPersonMoving": base + ".blockyanim", "BlendingDuration": .03, "Looping": False,
    }
    for key in ("FirstPerson", "ThirdPerson"):
        write_json(b.KINETIC / "Common" / gesture[key], survey_pose(key == "FirstPerson"))
    write_json(b.KINETIC / "Server/Item/Animations/Kinetic_Blueprint.json",
               {"Parent": "Item", "Animations": {"Survey": gesture}})
    sweep = {"Type": "Simple", "RunTime": .3, "Effects": {"ItemAnimationId": "Survey", "ClearAnimationOnFinish": True}}
    return {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_Survey", "Next": sweep}]}


def machine(key, name, held):
    common = b.KINETIC / "Common"
    twin = name == MIRROR
    base = FOLDER + name
    clip = motion(twin)
    assert all(held.find(node) for node in clip["nodeAnimations"])
    assert sh.count_nodes(held.nodes) < 143
    working = station(twin, True)
    working.pack()
    assert held.to_json() == working.to_json()
    pose = ({"Tracer0": (4, 0, 0), "Tracer1": (-4, 0, 0), "Pen0": (0, -2, 0), "Pen1": (0, -2, 0)}
            if twin else {"Tracer0": (14, 0, 0), "Pen0": (0, -2, 0), "Roller": quat("x", 45)})
    b.write_report(key + "_Working", working, px.KINETIC, [pose])
    b.write_small_json(common / (base + ".blockymodel"), held.to_json())
    b.write_small_json(common / (base + ".blockyanim"), clip)
    save_png(held.texture, common / (base + ".png"))
    save_png(working.texture, common / (base + "_Working.png"))
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds(twin)))
    return {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
        "CustomModel": base + ".blockymodel", "CustomModelTexture": [{"Texture": base + ".png", "Weight": 1}],
        "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#B21E1E" if twin else "#123D8F",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": {"KineticBlueprint": {"Symmetry": True} if twin else {}}},
        "InteractionHint": "kinetic.interactionHints.blueprint",
        "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [
            {"Type": "OpenCustomUI", "Page": {"Id": "Kinetic_Blueprint"}},
        ]}},
        "State": {"Definitions": {"Working": {
            "CustomModelTexture": [{"Texture": base + "_Working.png", "Weight": 1}],
            "CustomModelAnimation": base + ".blockyanim", "CustomModelAnimationSpeed": 1, "Looping": True,
        }}},
    }


def item(name):
    key = "Kinetic_" + name
    hand = name == PLAN
    held = scroll() if hand else station(name == MIRROR)
    held.pack()
    b.write_report(key, held, px.KINETIC, [{"Cursor": (0, 12, 0)}] if hand else [])
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(held, yaw=-24 if hand else -34, pitch=14 if hand else 26), b.KINETIC / "Common" / icon)
    data = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Tools" if hand else "Infinite.Building"],
        "Icon": icon, "IconProperties": {"Scale": .8 if hand else .6, "Rotation": [22.5, 45, 22.5],
                                       "Translation": [0, -4 if hand else -12]},
        "PlayerAnimationsId": key if hand else "Block",
        **b.held_item(b.KINETIC, key, held),
        "Recipe": {
            "Input": [{"ItemId": part_id, "Quantity": count} for part_id, count in COSTS[name]],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }
    if hand:
        data.update(MaxStack=1, Interactions={
            "Primary": {"RequireNewClick": True, "Interactions": [{"Type": "KineticWorkshopUse"}]},
            "Secondary": survey_action(),
        })
    else:
        data["Tags"] = {"Infinite": ["ItemPort"]}
        data["BlockType"] = machine(key, name, held)
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", data)


def compass():
    key = "Kinetic_Symmetry_Compass"
    b._made[0] = 42710
    # Brass sighting ring on a turned handle. The crossed needles denote the two mirror axes.
    nodes = [
        part("Handle", (0, 5, 0), (4, 14, 4), GRAPHITE),
        part("Pommel", (0, -1, 0), (6, 3, 6), BRASS),
        part("Collar", (0, 11, 0), (6, 4, 6), COPPER),
        part("Glass", (0, 22, 0), (16, 16, 2), COBALT, front=drawing(True)),
        part("Latch", (0, 22, 2), (6, 6, 4), BRASS),
        part("Jewel", (0, 22, 5), (4, 4, 2), TEAL),
    ]
    for i, sign in enumerate((-1, 1)):
        nodes.extend([
            part(f"Pillar{i}", (10 * sign, 22, 0), (4, 16, 4), BRASS),
            part(f"Arc{i}", (0, 22 + 10 * sign, 0), (16, 4, 4), BRASS),
            part(f"Vertical{i}", (0, 22 + 6 * sign, 2), (2, 6, 2), IVORY),
            part(f"Horizontal{i}", (6 * sign, 22, 2), (6, 2, 2), RED),
            part(f"Mark{i}", (10 * sign, 22, 3), (4, 4, 2), STEEL),
            part(f"Band{i}", (0, 5 + 2 * sign, 0), (5, 2, 5), TEAL),
        ])
        for j, end in enumerate((-1, 1)):
            nodes.append(part(f"Rivet{i}{j}", (8 * sign, 22 + 8 * end, 0), (4, 4, 6), COPPER))
    held = Model(nodes)
    held.pack()
    b.write_report(key, held, px.KINETIC)
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(held, yaw=-28, pitch=9), b.KINETIC / "Common" / icon)
    use = {"RequireNewClick": True, "ClickQueuingTimeout": 0, "Cooldown": {"Cooldown": .3},
           "Interactions": [{"Type": "KineticWorkshopUse", "Next": {"Type": "Simple", "RunTime": .3,
                             "Effects": {"ItemAnimationId": "Survey", "ClearAnimationOnFinish": True}}}]}
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Tools"], "MaxStack": 1,
        "Icon": icon, "PlayerAnimationsId": "Kinetic_Blueprint",
        **b.held_item(b.KINETIC, key, held),
        "Recipe": {
            "Input": [{"ItemId": "Kinetic_Blueprint", "Quantity": 1}, {"ItemId": "Kinetic_Plate_Gold", "Quantity": 2},
                      {"ItemId": "Ingredient_Crystal_Cyan", "Quantity": 1}],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "Interactions": {"Primary": use, "Secondary": use},
    })


def drafting_table():
    """A blue flat file on two trestles, with a rolled survey and a sliding brass square."""
    key = "Kinetic_Drafting_Table"
    base = FOLDER + "Drafting_Table"
    b._made[0] = 42740
    nodes = []
    for i, x in enumerate((-11, 11)):
        nodes += [part(f"Foot{i}", (x, 1, 0), (6, 2, 26), GRAPHITE),
                  part(f"Shoe{i}", (x, 2.5, 0), (6, 1, 24), BRASS)]
        for j, z in enumerate((-9, 9)):
            nodes += [part(f"Leg{i}{j}", (x, 9, z), (4, 12, 4), COPPER),
                      part(f"Collar{i}{j}", (x, 16, z), (6, 2, 6), STEEL)]
        nodes.append(part(f"Trestle{i}", (x, 18, 0), (6, 2, 26), GRAPHITE))
    nodes += [part("Brace", (0, 7, -9), (18, 4, 2), STEEL),
              part("Case", (0, 22, 0), (28, 6, 24), COBALT),
              part("Lip", (0, 25.5, 0), (32, 1, 28), BRASS),
              part("Desk", (0, 27, 0), (32, 2, 28), COPPER),
              part("Survey", (-2, 28.5, 1), (22, 1, 20), COBALT, top=drawing()),
              part("Roll", (-2, 30, -11), (16, 4, 4), IVORY),
              part("Tee", (12, 29, 0), (4, 2, 24), BRASS),
              part("Rule", (1, 30.5, 4), (24, 1, 2), BRASS, top=ruler()),
              part("Guide", (12, 31.5, 4), (2, 1, 4), TEAL)]
    for i, x in enumerate((-7, 7)):
        nodes += [part(f"Drawer{i}", (x, 22, 12.5), (12, 4, 1), GRAPHITE),
                  part(f"Handle{i}", (x, 22, 13.5), (6, 2, 1), BRASS)]
    for i, x in enumerate((-11, 7)):
        nodes.append(part(f"Band{i}", (x, 30, -11), (2, 4, 4), TEAL))
    held = Model(nodes)
    held.pack()
    b.write_report(key, held, px.KINETIC)
    common = b.KINETIC / "Common"
    b.write_small_json(common / (base + ".blockymodel"), held.to_json())
    save_png(held.texture, common / (base + ".png"))
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(held, yaw=-28, pitch=33), common / icon)
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json",
               hitbox_json([((-16, 17, -14), (16, 31, 14)), ((-14, 0, -13), (-8, 17, 13)),
                            ((8, 0, -13), (14, 17, 13))]))
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Building"], "Icon": icon, "PlayerAnimationsId": "Block",
        **b.held_item(b.KINETIC, key, held, miniature=True, center_height=True),
        "Recipe": {
            "Input": [{"ResourceTypeId": "Wood_Planks", "Quantity": 4}, {"ItemId": "Kinetic_Paper", "Quantity": 2},
                      {"ItemId": "Kinetic_Plate_Copper", "Quantity": 2}],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
            "CustomModel": base + ".blockymodel", "CustomModelTexture": [{"Texture": base + ".png", "Weight": 1}],
            "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#244D8F",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "InteractionHint": "kinetic.interactionHints.draftingTable",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticDraftingTable"}]}},
        },
    })


def crafting_plan():
    key = "Kinetic_Crafting_Plan"
    base = FOLDER + "Crafting_Plan"
    b._made[0] = 42680
    nodes = [
        part("Back", (0, 16, -15), (30, 30, 2), GRAPHITE),
        part("Paper", (0, 16, -13), (26, 26, 2), COBALT, front=drawing()),
        part("Roll", (0, 30, -12), (26, 2, 4), IVORY),
        part("Weight", (0, 2, -12), (26, 2, 4), COPPER),
        part("Clip", (0, 30, -9), (8, 4, 2), BRASS),
        part("Tab", (0, 30, -7.5), (4, 2, 1), STEEL),
    ]
    for i, x in enumerate((-14, 14)):
        nodes.append(part(f"Edge{i}", (x, 16, -12), (2, 26, 4), STEEL))
        for j, y in enumerate((2, 30)):
            nodes.append(part(f"Cap{i}{j}", (x, y, -12), (4, 4, 6), BRASS))
            nodes.append(part(f"Pin{i}{j}", (x, y, -8.5), (2, 2, 1), GRAPHITE))
    held = Model(nodes)
    held.pack()
    b.write_report(key, held, px.KINETIC)
    common = b.KINETIC / "Common"
    b.write_small_json(common / (base + ".blockymodel"), held.to_json())
    save_png(held.texture, common / (base + ".png"))
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(held, yaw=-20, pitch=10), common / icon)
    write_json(b.KINETIC / f"Server/Item/Block/Hitboxes/Infinite/{key}.json",
               hitbox_json([((-16, 0, -16), (16, 32, -8))]))
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Building"],
        "Icon": icon, "PlayerAnimationsId": "Block",
        **b.held_item(b.KINETIC, key, held, miniature=True, center_height=True),
        "Recipe": {
            "Input": [{"ItemId": "Kinetic_Paper", "Quantity": 4}, {"ItemId": "Kinetic_Plate_Copper", "Quantity": 1},
                      {"ItemId": "Ingredient_Crystal_Cyan", "Quantity": 1}],
            "OutputQuantity": 4,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "DoublePipe",
            "CustomModel": base + ".blockymodel", "CustomModelTexture": [{"Texture": base + ".png", "Weight": 1}],
            "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#244D8F",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticCraftingPlan": {}}},
            "InteractionHint": "kinetic.interactionHints.craftingPlan",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticCraftingPlanUse"}]}},
        },
    })


def launcher():
    """A short tapered print head on a brass gimbal, aimed along the item's forward axis."""
    key = "Kinetic_Print_Head"
    b._made[0] = 42960
    tube = []
    for label, mask, low, high, metal in (
        ("Collar", sh.disc(10), -4, -2, STEEL),
        ("Breech", sh.disc(12), -2, 2, COBALT),
        ("Clamp", sh.disc(12), 2, 3, BRASS),
        ("Sleeve", sh.disc(10), 3, 9, COPPER),
        ("Throat", sh.disc(8), 9, 12, GRAPHITE),
        ("Lens", sh.disc(6), 12, 13, TEAL),
        ("Lip", sh.ring(10, 6), 12, 15, BRASS),
    ):
        tube.extend(sh.slab(label, mask, low, high, b.metal(metal)))
    for side, sign in enumerate((-1, 1)):
        tube += [
            part(f"Pivot{side}", (6.5 * sign, 0, 0), (1, 4, 4), BRASS),
            part(f"Pin{side}", (7.5 * sign, 0, 0), (1, 2, 2), TEAL),
            part(f"Stripe{side}", (5.5 * sign, 6, 0), (1, 6, 2), GRAPHITE),
        ]
    body = Model([Node("Nozzle", rot=sh.FACING["-Z"], children=tube)])
    body.pack()
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", {
        "TranslationProperties": {"Name": "kinetic.items.Kinetic_Blueprint_Printer.name"},
        "Icon": "Icons/ItemsGenerated/Kinetic_Blueprint_Printer.png",
        "Variant": True,
        **b.held_item(b.KINETIC, key, body),
        "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
    })


def build_blueprints():
    from infinite_art.blueprint_screen import build_screen

    saved = b._made[0]
    try:
        b._made[0] = 42600
        for name in COSTS:
            item(name)
        target_outline()
        crafting_plan()
        drafting_table()
        compass()
        launcher()
        build_screen()
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build_blueprints()
