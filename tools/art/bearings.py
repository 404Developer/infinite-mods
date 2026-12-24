"""Kinetic vertical drives, radial chassis and one-item display. Run python tools/art/bearings.py."""

import numpy as np

import build as b
from assembly import case, labels
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL


COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Bearings"

# name, drive kind, enamel, iron, bronze, and the remaining components
PARTS = {
    "Mechanical_Bearing": ("Mechanical", RED, 2, 1, {"Cogwheel": 1, "Shaft": 1}),
    "Clockwork_Bearing": ("Clockwork", COBALT, 0, 0, {"Mechanical_Bearing": 1, "Plate_Gold": 1, "Clock": 1}),
    "Radial_Chassis": (None, RED, 2, 2, {"Shaft": 1}),
    "Turntable": ("Table", COBALT, 4, 0, {"Cogwheel": 1, "Shaft": 1, "Plate_Copper": 1}),
}


@b.spatial
def inlay(face, w, h, where, seed, kind):
    """A compass rose, split bronze cam, scroll, or four attachment lugs, cut into the entire face."""
    x, _, z = b.MODEL.local(where)
    r = np.hypot(x, z)
    a = np.arctan2(z, x)
    d = np.minimum(abs(x), abs(z))
    edge = np.maximum(abs(x), abs(z))
    wear = px.tiles(x, z, seed, tw=2, th=2, p=.43)
    base = COBALT if kind in ("Clockwork", "Table") else RED
    img = px.image(base, 2 + wear)

    def mark(mask, ramp, shade):
        img[mask, :3] = ramp.map(shade + wear)[mask]

    if kind == "Table":
        mark(r < 11.5, GRAPHITE, 1)
        mark((r < 10) & (r > 8), COBALT, 3)
        # Four curved, broken traces make the spinning rim visible even with a large item.
        arc = np.sin(4 * (a - r / 10))
        mark((r > 5) & (r < 11) & (arc > -.1), TEAL, 3)
        mark((r > 6) & (r < 11) & (arc > .75), IVORY, 3)
        mark((r < 6) & (r > 4), COPPER, 3)
        mark(r < 3, TEAL, 3)
    elif kind == "Clockwork":
        mark(r < 11, COBALT, 1)
        mark((r > 9.5) & (r < 11.5) & (np.cos(12 * a) > .1), IVORY, 3)
        mark((abs(x - z) <= 1) | (abs(x + z) <= 1), COBALT, 3)
        mark((np.abs(r - 6.5) < .9), BRASS, 3)
        mark(edge + d * 1.6 < 10, GRAPHITE, 1)
        mark(edge + d * 1.7 < 9, IVORY, 3)
        mark((edge + d * 1.7 < 9) & (x * z > 0), BRASS, 3)
    elif kind == "Mechanical":
        mark((edge < 11) & (r > 8.5), GRAPHITE, 1)
        mark((r > 9.5) & (d < 3), STEEL, 4)
        mark(r < 8, COPPER, 2)
        mark((r < 8) & (r > 5.2) & (d > .5), BRASS, 3)
        mark((r < 5.2) | (d < 1), GRAPHITE, 1)
    else:
        mark(edge > 10, GRAPHITE, 1)
        mark((d < 4) & (edge >= 5), BRASS, 3)
        mark((d < 3) & (edge > 6), STEEL, 2)
        mark((d < 1.1) & (edge > 7), IVORY, 3)
        mark(r < 8, GRAPHITE, 1)
        mark(r < 7, BRASS, 3)
        mark(r < 5, STEEL, 2)
        mark(edge < 3, GRAPHITE, 1)
    if kind not in ("Chassis", "Table"):
        mark(r < 3, BRASS, 3)
        mark(edge < 1.5, GRAPHITE, 2)
    if kind != "Chassis":
        mark(r > 11.4, BRASS, 3)
        mark(r > 12.7, BRASS, 4)
    return img


@b.painter
def faceplate(face, w, h, seed, base):
    img = px.image(base, 2 + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=.42))
    px.raised(img, base, 0, 0, w - 1, h - 1, 3, 0)
    for x in (1, w - 3):
        px.rivet(img, x, 1, BRASS)
    px.inset(img, GRAPHITE, 4, 1, w - 5, h - 2)
    for x in range(w // 2 - 3, w // 2 + 4, 2):
        px.rect(img, IVORY if x < w // 2 else TEAL, 3, x, 2, x, h - 3)
    return img


@b.painter
def coupling(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 1)
    px.raised(img, STEEL, 0, 0, w - 1, h - 1, 4, 0)
    px.raised(img, COPPER, 1, 1, w - 2, h - 2, 3, 1)
    px.rect(img, GRAPHITE, 1, 2, 2, w - 3, h - 3)
    for x in (3, w - 5):
        px.rect(img, BRASS, 3, x, 3, x + 1, h - 4)
    px.rect(img, RED, 2, w // 2 - 2, 3, w // 2 + 1, h - 4)
    px.rect(img, IVORY, 3, w // 2 - 1, 4, w // 2, h - 5)
    return img


def chassis():
    b._made[0] = 53080
    cap = b.metal(STEEL)
    cap["top"] = cap["bottom"] = inlay("Chassis")
    frame = sh.rounded(28, 28, (3, 2, 1))
    parts = [
        *sh.slab("Base", frame, 0, 2, cap),
        *case("Lower", 30, 2, 4, BRASS, (3, 2, 1)),
        *case("Core", 24, 4, 28, STEEL, (3, 2, 1)),
        *case("Upper", 30, 28, 30, BRASS, (3, 2, 1)),
        *sh.slab("Top", frame, 30, 32, cap),
    ]
    for i in range(4):
        tag = f"Mount{i}"
        parts.append(Node(tag, rot=quat("y", i * 90), children=[
            Box(tag + "Post", (11.5, 16, 11.5), size=(5, 24, 5), paint=b.metal(BRASS)),
            Box(tag + "Sleeve", (0, 16, 13), size=(18, 24, 2), paint=b.metal(RED)),
            Box(tag + "Socket", (0, 16, 15), size=(16, 14, 2),
                paint={"front": coupling(), "*": b.plain(STEEL, 2)}),
            Box(tag + "Guide", (0, 6, 14.5), size=(12, 2, 1), paint=b.metal(BRASS)),
            Box(tag + "Retainer", (0, 26, 14.5), size=(12, 2, 1), paint=b.metal(BRASS)),
        ]))
    return Model(parts)


def drive(kind, base):
    """The gear and shaft run at network speed. A spring clip kicks at each indexed landing."""
    table = kind == "Table"
    b._made[0] = {"Table": 53110, "Mechanical": 53170, "Clockwork": 53230}[kind]
    wheel = sh.disc(b.COG_RIM)
    side = b.gear_face(b.Outline(wheel, b.ROTOR), 5, 0, rim_w=3)
    ends = b.bar_end(b.ROTOR)
    deck = b.metal(BRASS)
    deck["top"] = inlay(kind)
    rotor = [
        *sh.slab("Wheel", wheel, -4, 4, {"top": side, "bottom": side, "*": b.brass_wall(b.ROTOR, -4, 4)}),
        *sh.teeth("Tooth", b.COG_TEETH, b.COG_TOOTH, b.TEETH),
        *sh.slab("Axle", b.SHAFT, -16, -4, {"top": ends, "bottom": ends, "*": b.shaft_wall(b.ROTOR)}),
        *sh.slab("Stem", sh.disc(10), 4, 10 if table else 14, b.metal(STEEL)),
        *sh.slab("Platter", sh.disc(28), 10 if table else 14, 12 if table else 16, deck),
    ]
    parts = [
        Node("Rotor", (0, 16, 0), children=rotor),
        *case("Socket", 18, 0, 2, STEEL, hole=12),
        *case("Foot", 26, 2, 4, BRASS, (3, 2, 1), hole=12),
        *case("Belly", 24, 4, 10, base, (3, 2, 1), hole=12),
        *case("Guide", 18, 10, 11, STEEL, hole=12),
        *case("Race", 18, 21, 22, STEEL, hole=12),
        *case("Bonnet", 24, 22, 25 if table else 28, base, (3, 2, 1), hole=12),
    ]
    tabs = []
    for i in range(4):
        tag = f"Clasp{i}"
        vent = Box(tag + "Vent", (0, 7, 12.5), size=(18, 6, 1),
                   paint={"front": faceplate(base), "*": b.plain(GRAPHITE, 1)})
        parts.append(sh.turned_node(vent, quat("y", i * 90)))
        if not table:
            tabs.extend(sh.turned_node(clip, quat("y", i * 90)) for clip in [
                Box(tag + "Band", (0, 24.5, 13), size=(14, 5, 2), paint=b.metal(BRASS)),
                Box(tag + "Key", (0, 24.5, 14.5), size=(8, 3, 1), paint=b.metal(STEEL)),
                Box(tag + "Stop", (0, 24.5, 15.5), size=(4, 3, 1), paint=b.metal(IVORY if base == RED else TEAL)),
            ])
    if not table:
        parts.extend([*case("Lip", 26, 28, 29, STEEL, (4, 3, 2, 1), hole=12), Node("Latch", children=tabs)])
    return Model(parts)


def bounds(kind):
    if not kind:
        return [((-14, 0, -14), (14, 32, 14)), ((-16, 9, -8), (16, 23, 8)), ((-8, 9, -16), (8, 23, 16))]
    return [
        ((-9, 0, -9), (9, 2, 9)), ((-13, 2, -13), (13, 10, 13)),
        ((-9, 10, -9), (9, 22, 9)), ((-16, 12, -16), (16, 20, 16)),
        ((-14, 22, -14), (14, 28 if kind == "Table" else 32, 14)),
    ]


def machine(name, kind, base, iron, bronze, components):
    key = "Kinetic_" + name
    path = f"{FOLDER}/{name}"
    body = drive(kind, base) if kind else chassis()
    body.pack()
    assert len(list(body._walk())) <= 143
    b.write_report(key, body, px.KINETIC, b.spin_poses({"Rotor": ("y", 1)}) if kind else ())
    b.write_small_json(COMMON / (path + ".blockymodel"), body.to_json())
    save_png(body.texture, COMMON / (path + ".png"))
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds(kind)))
    ingredients = {"Kinetic_" + k: v for k, v in components.items()}
    if iron:
        ingredients["Kinetic_Plate_Iron"] = iron
    if bronze:
        ingredients["Kinetic_Plate_Bronze"] = bronze
    inputs = [{"ItemId": k, "Quantity": v} for k, v in ingredients.items()]
    if not kind:
        inputs.append({"ResourceTypeId": "Wood_Planks", "Quantity": 4})
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
        "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#123D8F" if base == COBALT else "#B21E1E",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
    }
    item = {
        **labels(key), "Categories": ["Infinite.Machines"],
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, body, miniature=True, center_height=True),
        "Recipe": {"Input": inputs, "OutputQuantity": 1 if kind else 2,
                   "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
        "BlockType": block,
    }
    if kind:
        drive_data = {"Shape": "Back_Cog", "Axis": "Y", "Teeth": b.COG_TEETH, "Impact": 1 if kind == "Table" else 4,
                      "Sound": "SFX_Kinetic_Gears", "SoundBySpeed": "Bands", "SoundEvery": b.MACHINE_SOUND_EVERY}
        if kind == "Table":
            item["Tags"] = {"Infinite": ["ItemPort"]}
            path = "Blocks/Infinite/Rotor_Spin.blockyanim"
            hint = "turntable"
        else:
            path = f"{FOLDER}/Index.blockyanim"
            hint = "bearing"
            drive_data["Stroke"] = .2
            drive_data["AlignToShaft"] = True
        block.update({
            "BlockEntity": {"Components": {"InfiniteKinetic": drive_data, "KineticBearing": {"Kind": kind}}},
            "CustomModelAnimation": path, "CustomModelAnimationSpeed": 0, "Looping": True,
            "State": {"Definitions": b.spin_states(path)},
            "InteractionHint": "kinetic.interactionHints." + hint,
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_UseBearing"}]}},
        })
    else:
        block["State"] = {"Definitions": {"Sliding": {"DrawType": "Empty"}}}
        block["InteractionHint"] = "kinetic.interactionHints.chassis"
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "Kinetic_Chassis"}]}}
    save_png(b.render_icon(body, yaw=-38, pitch=30, margin=.045), COMMON / item["Icon"])
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)


def build_bearings():
    seed = b._made[0]
    try:
        stroke = [(0, (0, 0, 0)), (3, (0, 1, 0)), (6, (0, 1, 0)), (12, (0, 0, 0))]
        for reverse in (False, True):
            name = "Index_Reverse" if reverse else "Index"
            clip = anim.striking("Latch", stroke, "y", b.STROKE_IDLE_TURNS, b.STROKE_SPAN, reverse)
            b.write_small_json(COMMON / f"{FOLDER}/{name}.blockyanim", clip)
        for name, details in PARTS.items():
            machine(name, *details)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_bearings()
