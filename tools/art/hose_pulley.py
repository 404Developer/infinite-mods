"""Build a winch with a continuous hose, an intake cage and a separate still carried model."""

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

ROOT = b.KINETIC
NAME = "Hose_Pulley"
KEY = "Kinetic_" + NAME
BASE = "Blocks/Infinite/Kinetic/" + NAME
REACH = 128
FRAMES = 8
SPAN = 8


@b.painter
def windings(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    for row in range(0, h, 4):
        for offset, shade in enumerate((3, 2, 1, 0)):
            px.rect(img, GRAPHITE, shade, 0, row + offset, w - 1, row + offset)
        px.glints(img, STEEL, row, seed + row)
    return img


@b.painter
def hose(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 1)
    if face not in ("top", "bottom"):
        # Longitudinal reflections stay the same width as each span feeds out of the drum.
        for i, shade in enumerate((0, 3, 2, 0)):
            px.rect(img, GRAPHITE, shade, i, 0, i, h - 1)
    return img


@b.painter
def socket(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    px.inset(img, COPPER, 0, 0, w - 1, h - 1)
    px.rect(img, TEAL, 1, 2, 3, 5, 5)
    px.rect(img, TEAL, 2, 3, 1, 4, 4)
    px.put(img, IVORY, 3, 3, 3)
    return img


def drum():
    pieces = sh.slab("Coil", sh.disc(16), -8, 8, {"*": windings(), "top": b.plain(STEEL), "bottom": b.plain(STEEL)})
    for sign in (-1, 1):
        pieces += sh.slab("Lip", sh.disc(20), 9 * sign - 1, 9 * sign + 1, b.metal(BRASS))
    pieces += sh.slab("Pin", b.SHAFT, -16, -10, b.metal(STEEL))
    return Node("Rotor", (0, 16, 0), children=[Node("Axle", rot=quat("x", 90), children=pieces)])


def storage(i):
    # Park hidden spans separately so their surfaces never share a plane in the resting mesh.
    return (i % 4 * 7 - 10.5, -8 - SPAN * 16, i // 4 * 7 - 10.5)


def reel(length=0, animated=True):
    b._made[0] = 38100
    pieces = [drum()]
    for sign in (-1, 1):
        pieces += [
            Box("Foot", (13 * sign, 4, 0), size=(6, 4, 28), paint=b.metal(RED)),
            Box("Step", (13 * sign, 1, 0), size=(6, 2, 30), paint=b.metal(STEEL)),
            Box("Arch", (13 * sign, 27, 0), size=(4, 4, 22), paint=b.metal(RED)),
            Box("Rod", (15.5 * sign, 27, 0), size=(1, 2, 20), paint=b.metal(BRASS)),
            Box("Shield", (0, 16, 11.5 * sign), size=(22, 18, 3), paint=b.metal(RED)),
            Box("Crown", (0, 27, 11.5 * sign), size=(22, 4, 3), paint=b.metal(RED)),
            Box("Rim", (0, 29.5, 11.5 * sign), size=(26, 1, 4), paint=b.metal(BRASS)),
            Box("Sill", (0, 5, 11.5 * sign), size=(20, 4, 3), paint=b.metal(COBALT)),
            Box("Latch", (0, 5, 13.5 * sign), size=(10, 2, 1), paint=b.metal(BRASS)),
        ]
        for zsign in (-1, 1):
            pieces += [
                Box("Post", (13 * sign, 15.5, 12 * zsign), size=(4, 19, 4), paint=b.metal(COBALT)),
                Box("Rivet", (13 * sign, 16, 14.5 * zsign), size=(2, 10, 1), paint=b.metal(BRASS)),
                Box("Cap", (13 * sign, 27, 13 * zsign), size=(6, 4, 4), paint=b.metal(BRASS)),
                Box("Stud", (11 * sign, 31, 11 * zsign), size=(3, 2, 3), paint=b.metal(BRASS)),
            ]
    pieces += [
        Node("BrassPort", (0, 16, 0), rot=quat("x", 90), children=[
            *sh.slab("Collar", sh.disc(16), 13, 14, b.metal(COPPER)),
            *sh.slab("Socket", sh.square_ring(12, 8), 14, 16, b.metal(BRASS)),
            Box("Mouth", (0, 14.5, 0), size=(8, 1, 8), paint={"top": socket(), "*": b.plain(GRAPHITE)}),
            *sh.slab("Bearing", sh.ring(14, 10), -15, -13, b.metal(BRASS)),
        ]),
        Node("Intake", (0, -length, 0), children=[
            *sh.slab("Plate", sh.rounded(10, 10), 0, 1, b.metal(STEEL)),
            Box("Filter", (0, 2.5, 0), size=(8, 3, 8), paint=b.metal(GRAPHITE)),
            *[Box("Bar", (x, 2.5, z), size=(2, 3, 2), paint=b.metal(BRASS))
              for x in (-3.5, 3.5) for z in (-3.5, 3.5)],
            *sh.slab("Hood", sh.rounded(10, 10), 4, 6, b.metal(BRASS)),
        ]),
    ]
    line = hose()
    if animated:
        for i in range(REACH // SPAN):
            pieces.append(Box(f"Hose{i}", storage(i), size=(4, SPAN * 32, 4), paint=line, hidden=True))
    if length:
        pieces.append(Box("Line", (0, 6 - length / 2, 0), size=(4, length, 4), paint=line))
    pieces.append(Box("Guide", (0, 6.5, 0), size=(6, 1, 6), paint=b.metal(STEEL)))
    return Model(pieces)


def animation():
    # One held frame per eighth block. Each short span extends only after the previous one is taut.
    end = REACH * FRAMES
    tracks = {"Intake": anim._track(position=[anim._offset(0, (0, 0, 0)), anim._offset(end, (0, -32 * REACH, 0))])}
    turns = []
    for frame in range(0, end + 1, FRAMES // 2):
        q = quat("z", frame / FRAMES * 360 * 512 / 1200)
        turns.append({"time": frame, "delta": dict(zip("xyzw", q)), "interpolationType": "linear"})
    tracks["Rotor"] = anim._track(orientation=turns)
    for i in range(REACH // SPAN):
        start = i * SPAN * FRAMES
        stop = start + SPAN * FRAMES
        positions, stretch = [], []
        for time in sorted({0, start + 1, stop, end}):
            f = max(1, min(stop - start, time - start)) / (stop - start)
            x, y, z = storage(i)
            positions.append(anim._offset(time, (-x, 6 - y - f * SPAN * 16 - 32 * SPAN * i, -z)))
            stretch.append({"time": time, "delta": {"x": 1, "y": f, "z": 1}, "interpolationType": "linear"})
        tracks[f"Hose{i}"] = dict(anim._track(position=positions, visible=anim._seen([(0, False), (start + 1, True)], end + 1)),
                                  shapeStretch=stretch)
    return {"formatVersion": 1, "duration": end + 1, "holdLastKeyframe": True, "nodeAnimations": tracks}


def build():
    body = reel()
    bounds = [((-16, 0, -15), (16, 30, 15))]
    poses = [{"Rotor": quat("z", deg), "Intake": (0, -deg, 0)} for deg in range(15, 360, 15)]
    b.block(ROOT, "Kinetic", NAME, KEY, body, bounds, px.KINETIC, poses=poses)
    b.write_small_json(ROOT / "Common" / (BASE + ".blockyanim"), animation())

    held = reel(8, animated=False)
    held.pack()
    b.write_report(KEY + "_Held", held, px.KINETIC)
    icon = f"Icons/ItemsGenerated/{KEY}.png"
    save_png(b.render_icon(held, yaw=-60, pitch=20), ROOT / "Common" / icon)
    item = {
        "TranslationProperties": {k: f"kinetic.items.{KEY}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics"], "Tags": {"Infinite": ["FluidPort"]},
        "Icon": icon, "IconProperties": {"Scale": 0.6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(ROOT, KEY, held, miniature=True),
        "Recipe": {
            "Input": [{"ItemId": k, "Quantity": n} for k, n in
                      (("Kinetic_Shaft", 1), ("Kinetic_Fluid_Pipe", 1), ("Kinetic_Plate_Copper", 2))],
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
            "CustomModel": BASE + ".blockymodel", "CustomModelTexture": [{"Texture": BASE + ".png", "Weight": 1}],
            "CustomModelAnimation": BASE + ".blockyanim", "CustomModelAnimationSpeed": 0, "Looping": False,
            "HitboxType": KEY, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#B21E1E",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {
                "InfiniteKinetic": {"Shape": "Back", "Axis": "Z", "Impact": 4,
                                    "Sound": "SFX_Kinetic_Crank", "SoundBySpeed": "Fixed", "SoundEvery": 0.46875,
                                    "SoundWhen": "Working"},
                "KineticHosePulley": {},
            }},
        },
    }
    write_json(ROOT / f"Server/Item/Items/Infinite/{KEY}.json", item)


if __name__ == "__main__":
    build()
