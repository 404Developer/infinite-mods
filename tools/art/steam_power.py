"""Build the tank-mounted steam engine, tunable whistle and boiler gauge."""

import math

import numpy as np

import build as b
from infinite_art import anim, particles, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, PEARL, RED, STEEL, TEAL

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
BASE = "Blocks/Infinite/Kinetic/Steam/"
CENTRE = (0, 16, 0)
FACING = sh.FACING["+Z"]
THROW = 3.75
ROD = 8.5


def casting(tag, mask, lo, hi, ramp, pos=(0, 0, 0), front=False, surface=None):
    """A continuous painted surface across the stepped outline of a casting."""
    frame = b.Frame(pos, FACING if front else None)
    paint = b.metal(ramp)
    outline = b.Outline(mask, frame)
    if ramp in (RED, COBALT, TEAL):
        paint["top"] = b.enamel_top(ramp, outline)
        paint["*"] = b.enamel_wall(ramp, frame, lo, hi, shaded_top=False)
    elif ramp == BRASS:
        paint["top"] = b.brass_face(outline, lit=True)
        paint["*"] = b.brass_wall(frame, lo, hi)
    elif ramp == STEEL:
        paint["top"] = b.plinth_top(outline)
        paint["*"] = b.steel_wall(frame, lo, hi, dark=False)
    if surface:
        paint["top"] = surface
    blocks = sh.slab(tag, mask, lo, hi, paint)
    if front:
        blocks = [sh.turned_node(block, FACING) for block in blocks]
    for block in blocks:
        block.pos = tuple(v + p for v, p in zip(block.pos, pos))
    return blocks


def face(tag, mask, lo, hi, ramp, surface=None):
    return casting(tag, mask, lo, hi, ramp, CENTRE, True, surface)


@b.painter
def striped(face, w, h, seed, metal):
    """The glint along the crown of a pipe, with dark seams at its ends."""
    x, y = px.grid(w, h)
    u, v, width, length = (x, y, w, h) if h >= w else (y, x, h, w)
    t = np.where((u == 0) | (u == width - 1), 1, 2)
    t = np.where(u == 1, 4, t)
    t = np.where((v == 0) | (v == length - 1), t - 1, t)
    return px.image(metal, t)


@b.painter
def bolt(face, w, h, seed, rim=BRASS):
    img = px.fill(w, h, rim, 2)
    px.raised(img, rim, 0, 0, w - 1, h - 1, rim.top, 0)
    if w >= 4 and h >= 4:
        px.rivet(img, w // 2 - 1, h // 2 - 1, STEEL)
    return img


def crank(angle):
    """The wrist slides vertically. Its distance to the orbiting crank pin stays constant."""
    x, y = THROW * math.cos(angle), THROW * math.sin(angle)
    wrist = y + math.sqrt(ROD * ROD - x * x)
    lean = math.degrees(math.asin(x / ROD))
    return x, y, wrist, lean


def linkage(frame, reverse=False):
    angle = (-1 if reverse else 1) * 360 * frame / anim.FRAMES
    _, _, rest, tilt = crank(0)
    x, y, wrist, lean = crank(math.radians(angle))
    return {
        "Rotor": quat("z", angle),
        "BigEnd": (x - THROW, y, 0),
        "Rod": quat("z", lean - tilt),
        "Piston": (0, wrist - rest, 0),
    }


def engine_motion(reverse):
    motion = anim.turns({"Rotor": ("z", 1)}, reverse)
    frames = [linkage(i, reverse) for i in range(anim.FRAMES)]
    for node in ("BigEnd", "Piston"):
        motion["nodeAnimations"][node] = anim._track(position=[
            anim._offset(i, sample[node]) for i, sample in enumerate(frames)
        ])
    motion["nodeAnimations"]["Rod"] = anim._track(orientation=[
        {"time": i, "delta": dict(zip("xyzw", sample["Rod"])), "interpolationType": "linear"}
        for i, sample in enumerate(frames)
    ])
    return motion


def rotor():
    """The flywheel carries the back of the pin. A counterweighted cheek drives the output end."""
    frame = b.Frame(CENTRE, FACING)
    rim = sh.ring(22, 16)
    crown = b.brass_face(b.Outline(rim, frame, hole=b.hole_of(22, sh.disc(16))))
    axle = b.bar_end(frame)
    wheel = [
        *sh.slab("Rim", rim, -6, -2,
                 {"top": crown, "bottom": crown, "*": b.brass_wall(frame, -6, -2)}),
        *sh.bars("Spoke", 6, 9, 3, 3, b.plate(RED), y=-4),
        *sh.slab("Boss", sh.disc(10), -7, -1, b.metal(STEEL)),
        *sh.slab("Axle", b.SHAFT, 9, 16,
                 {"top": axle, "bottom": axle, "*": b.shaft_wall(frame)}),
    ]
    turning = sh.standing("Rotor", CENTRE, "+Z", wheel, spin="Rotor")
    turning.add(
        Box("Crankpin", (THROW, 0, 3), size=(3, 3, 8), paint=striped(STEEL)),
        Box("Web", (0, 0, 8), size=(12, 5, 2), paint=b.plate(RED)),
        Box("Counterweight", (-6, 0, 8), size=(4, 8, 3), paint=b.plate(BRASS)),
        Box("Counterbolt", (-6, 0, 10), size=(2, 3, 1), paint=b.metal(STEEL)),
        Box("PinCap", (5, 0, 9.5), size=(2, 3, 1), paint=b.metal(BRASS)),
    )
    return turning


def piston():
    _, _, rest, tilt = crank(0)
    link = Node("BigEnd", (THROW, 16, 0), children=[
        Node("Rod", children=[Node("Lean", rot=quat("z", tilt), children=[
            Box("Shank", (0, ROD / 2, 3.5), size=(2, 8, 2), paint=striped(STEEL)),
            Box("CrankEye", (0, 0, 3.5), size=(4, 4, 4), paint=bolt()),
            Box("WristEye", (0, ROD, 3.5), size=(3, 3, 3), paint=bolt(RED)),
        ])]),
    ])
    ram = Node("Piston", (0, 16 + rest, 0), children=[
        Box("Crosshead", (0, 0, .5), size=(10, 3, 3), paint=b.plate(BRASS)),
        Box("Gasket", (0, 0, 2.5), size=(9, 1, 1), paint=b.metal(STEEL)),
        Box("Wrist", (0, 0, 5.5), size=(2, 2, 1), paint=b.metal(BRASS)),
    ])
    return [link, ram]


def engine():
    b._made[0] = 48100
    lid = sh.rounded(18, 18)
    top = b.enamel_top(COBALT, b.Outline(lid, b.Frame((0, 0, -3))),
                       rivets=[(x - 1, z - 1) for x in (-6, 6) for z in (-6, 6)])
    parts = [
        *face("Mount", sh.rounded(26, 28), -16, -13, COBALT),
        *face("Lip", sh.rounded(24, 26), -13, -12, BRASS),
        *face("Back", sh.rounded(22, 24, (1,)), -12, -9, COBALT),
        *face("RearBush", sh.disc(10), -9, -7, BRASS),
        *casting("Plinth", sh.rounded(26, 28), 0, 1, STEEL),
        *casting("Foot", sh.rounded(24, 26), 1, 3, COBALT),
        *casting("Bead", sh.rounded(22, 24, (1,)), 3, 4, BRASS),
        rotor(), *piston(),
        Box("Pedestal", (0, 7.25, 12.5), size=(8, 6, 3), paint=b.metal(COBALT)),
        Box("PedestalFoot", (0, 4.5, 12), size=(14, 2, 6), paint=b.plate(BRASS)),
        Box("Keel", (0, 7.5, 14.5), size=(4, 4, 1), paint=b.plate(BRASS)),
        *face("OutputBearing", sh.ring(14, 10), 10.8, 13.8, BRASS),
        *casting("Lid", sh.rounded(20, 20), 30, 31, BRASS, (0, 0, -3)),
        *casting("Crown", lid, 31, 32, COBALT, (0, 0, -3), surface=top),
    ]
    for side, tag in ((-1, "L"), (1, "R")):
        x = side * 7
        parts.extend([
            Box("Guide" + tag, (x, 25, 2), size=(4, 10, 7), paint=b.metal(COBALT)),
            Box("Rail" + tag, (side * 5.5, 25, 6), size=(1, 10, 1), paint=striped(STEEL)),
            Box("Shoe" + tag, (side * 8, 20, 2), size=(5, 2, 8), paint=b.plate(BRASS)),
            Box("Band" + tag, (side * 8, 28, 2), size=(5, 2, 8), paint=b.plate(BRASS)),
            Box("Inlet" + tag, (side * 13.5, 18, -9), size=(3, 19, 3), paint=striped(COPPER)),
            Box("Feed" + tag, (side * 12, 8, -11), size=(4, 3, 5), paint=striped(COPPER)),
            Box("Union" + tag, (side * 13.5, 8, -9), size=(5, 5, 5), paint=bolt()),
            Box("Elbow" + tag, (side * 13.5, 27, -9), size=(5, 5, 5), paint=bolt()),
            Box("Branch" + tag, (side * 12, 27, -3), size=(4, 3, 13), paint=striped(COPPER)),
            Box("Chest" + tag, (side * 11.25, 26, 3.75), size=(5, 7, 5), paint=b.plate(RED)),
            Box("Valve" + tag, (side * 11.25, 26, 6.75), size=(3, 5, 1), paint=bolt()),
            Box("Anchor" + tag, (side * 9, 5, 9), size=(3, 2, 3), paint=bolt(STEEL)),
        ])
    return Model(parts)


# Pressure, water and heat. The symbols remain distinct without colour.
BANDS = {"Level": BRASS, "Water": TEAL, "Heat": RED}
SYMBOLS = {
    "Level": (".#..#.", "#..#..", "#..#..", ".#..#.", "..#..#", ".#..#."),
    "Water": ("..##..", "..##..", ".####.", "##.###", "######", ".####."),
    "Heat": ("...#..", ".#.##.", ".###..", "######", "##..##", ".####."),
}


@b.spatial
def instrument(face, w, h, where, seed, mode):
    """A 270 degree sweep, long marks each quarter and a mode symbol below the pivot."""
    x, y = where[..., 0], where[..., 1] - 16
    radius = np.hypot(x, y)
    tone = np.where((radius > 10.25) & (y - x > 0), 1, 2)
    tone = np.where((radius > 7) & (radius < 9) & (y - x > 8), 3, tone)
    img = px.image(IVORY, tone)
    sweep = (225 - np.degrees(np.arctan2(y, x))) % 360
    band = BANDS[mode]
    arc = (radius >= 10) & (radius <= 11.5) & (sweep <= 270)
    img[arc, :3] = band(2)
    if mode == "Level":
        img[arc & (sweep > 230), :3] = RED(2)
    for k in range(17):
        a = math.radians(225 - k * 270 / 16)
        for r in [9.4, 8.45, 7.45][:3 if k % 4 == 0 else 2 if k % 2 == 0 else 1]:
            b.stamp(img, x, y, math.floor(r * math.cos(a)), math.floor(r * math.sin(a)),
                    {(0, 0): GRAPHITE(0)})
    img[(np.abs(x) < 4) & (y < -3) & (y > -11), :3] = band(0)
    symbol = {(i, -j): band(band.top) for j, line in enumerate(SYMBOLS[mode])
              for i, cell in enumerate(line) if cell == "#"}
    b.stamp(img, x, y, -3, -5, symbol)
    return img


def gauge(level=0, mode="Level"):
    b._made[0] = 48200
    rim = sh.ring(30, 24)
    crown = b.brass_face(b.Outline(rim, b.Frame(CENTRE, FACING), hole=b.hole_of(30, sh.disc(24))),
                         lit=True, rivets=[(9, 7), (7, -11), (-11, -9), (-9, 9)])
    pointer = Node("Needle", (0, 16, 5.5), rot=quat("z", 135 - level * 270 / 16), children=[
        Box("Pointer", (0, 3, 0), size=(2, 9, 1), paint=b.needle_paint()),
        Box("Point", (0, 8, 0), size=(1, 1, 1), paint=b.metal(RED)),
    ])
    return Model([
        *face("Saddle", sh.rounded(18, 22), -16, -14, STEEL),
        *face("SaddleCap", sh.rounded(16, 20), -14, -12, COBALT),
        *face("Neck", sh.disc(12), -12, -7, COPPER),
        *face("Back", sh.disc(24), -7, -5, BRASS),
        *face("Housing", sh.disc(28), -5, 1, COBALT),
        *face("Band", sh.disc(28), 1, 3, BANDS[mode]),
        *face("Bezel", rim, 3, 8, BRASS, crown),
        *face("Dial", sh.disc(24), 3, 5, IVORY, instrument(mode)),
        pointer,
        Box("Axle", (0, 16, 6.5), size=(4, 4, 1), paint=b.metal(GRAPHITE)),
        Box("Pin", (0, 16, 7.5), size=(2, 2, 1), paint=b.needle_paint("cap")),
        Box("Feed", (0, 6, -9.5), size=(6, 4, 5), paint=striped(COPPER)),
        Box("Tap", (0, 5.5, -7), size=(9, 6, 3), paint=b.plate(BRASS)),
        Box("Terminal", (0, 2, -1), size=(9, 4, 7), paint=b.plate(COBALT)),
        Box("Contact", (0, 1, 3.5), size=(5, 2, 2), paint=b.plate(RED)),
    ])


@b.painter
def tuning_marks(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 1)
    for k in range(13):
        px.rect(img, IVORY if k % 3 == 0 else STEEL, 2, 0, k + 1, 2 if k % 3 == 0 else 0, k + 1)
    return img


def whistle(note=1, blowing=False):
    """The mouth and pointer slide a texel per semitone up the fixed thirteen-mark scale."""
    b._made[0] = 48300
    h = 28 - note
    stem = sh.disc(8)
    lip = sh.ring(14, 8)
    seat = sh.ring(12, 8)
    light = TEAL if blowing else RED
    lid = b.brass_face(b.Outline(lip, hole=b.hole_of(14, stem)), lit=True, lip=1)
    valve = Node("Valve", children=[
        Box("ValveStem", (-10, 13.5, 0), size=(2, 8, 2), paint=striped(STEEL)),
        Box("Tappet", (-10, 17, 0), size=(4, 2, 4), paint=b.metal(BRASS)),
        Box("Button", (-10, 19, 0), size=(5, 2, 5), paint=b.plate(light)),
    ])
    return Model([
        *face("Saddle", sh.rounded(16, 22), -16, -14, COBALT),
        *face("Strap", sh.rounded(14, 20), -14, -13, BRASS),
        *casting("Joint", sh.disc(10), -13, -10, BRASS, (0, 11, 0), True),
        Box("SteamIn", (0, 11, -8), size=(5, 6, 5), paint=striped(COPPER)),
        *casting("Sump", sh.disc(10), 1, 3, COBALT),
        *casting("Union", sh.disc(14), 3, 5, BRASS),
        *casting("Barrel", seat, 5, 13, COBALT),
        *casting("Seat", lip, 13, 15, BRASS),
        Box("ValveBracket", (-7, 9.5, .25), size=(4, 5, 6), paint=b.plate(BRASS)),
        Box("RackBracket", (7, 9.5, .25), size=(4, 5, 6), paint=b.plate(BRASS)),
        Box("Tag", (0, 9.5, 6.5), size=(8, 5, 1), paint=b.plate(COPPER)),
        Box("TellTale", (0, 9.5, 7.5), size=(3, 3, 1), paint=bolt(light), shading="fullbright"),
        Box("ValveChest", (-10, 10, 0), size=(6, 7, 7), paint=b.plate(COBALT)),
        Box("Packing", (-10, 14, 0), size=(4, 1, 5), paint=b.metal(BRASS)),
        valve,
        Box("RackMount", (10, 10, 0), size=(6, 7, 7), paint=b.plate(COBALT)),
        Box("RackScrew", (10, 10, 4), size=(4, 4, 1), paint=bolt()),
        Box("ValveScrew", (-10, 10, 4), size=(4, 4, 1), paint=bolt()),
        Box("Rail", (10, 21, .5), size=(4, 17, 3), paint=b.metal(BRASS)),
        Box("Scale", (10, 22, 2.5), size=(4, 14, 1),
            paint={"front": tuning_marks(), "*": b.plain(STEEL)}),
        Box("Finial", (10, 30, .5), size=(5, 2, 4), paint=b.metal(RED)),
        *sh.slab("Slide", stem, h - 12, h, {"*": striped(BRASS)}),
        *casting("Collar", sh.disc(12), h, h + 1, COPPER),
        *sh.slab("Vent", stem, h + 1, h + 2, b.metal(TEAL if blowing else GRAPHITE, 1)),
        *casting("Flare", seat, h + 2, h + 3, COPPER),
        *casting("Mouth", lip, h + 3, h + 5, BRASS, surface=lid),
        *sh.slab("Throat", stem, h + 2, h + 3, b.metal(GRAPHITE, 0)),
        Box("Tongue", (7, h + .5, 2), size=(2, 1, 2), paint=b.metal(COPPER)),
        Box("Pointer", (8, h + .5, 3.5), size=(3, 1, 1), paint=b.solid(light, 3)),
        Node("Jet", (0, h + 5, 0)),
    ])


def blowing_motion():
    press = [(0, -.65), (3, -1.25), (7, -1.4), (11, -.55), (16, -.4), (19, -.65)]
    move = [anim._offset(t, (0, y, 0)) for t, y in press]
    return {"formatVersion": 1, "duration": 20, "holdLastKeyframe": False,
            "nodeAnimations": {"Valve": anim._track(position=move)}}


JET = "Kinetic_Whistle_Steam"


def steam_picture():
    """Four frames of a white curl that breaks up as it rises."""
    picture = np.zeros((32, 32, 4))
    y, x = np.indices((16, 16))
    for i in range(4):
        view = picture[(i // 2) * 16: (i // 2 + 1) * 16, (i % 2) * 16: (i % 2 + 1) * 16]
        for cx, cy, radius in ((5 - i, 9, 3), (10 + i, 8 - i, 3), (7, 6 - i, 4), (9, 10 + i, 3)):
            inside = (x - cx) ** 2 + (y - cy) ** 2 <= (radius - i * .42) ** 2
            view[inside, :3] = PEARL(2)
            view[inside, 3] = 1
            view[inside & (y < cy + 1), :3] = PEARL(4)
    return np.repeat(np.repeat(picture, 2, axis=0), 2, axis=1)


def steam_jet():
    """Continuous only in the blowing state, with an outlet that follows the tuning slide."""
    filename = JET + ".png"
    save_png(steam_picture(), COMMON / particles.TEXTURES / filename)
    span = particles.span
    emitter = particles.spawner(
        filename, .85, (1.05, 1.05), (1, 3), (0, 0),
        start={"Scale": {"X": span(.6, .75)}, "Opacity": .9},
        animation={
            "0": {"Scale": {"X": span(.2, .25)}, "Opacity": .65},
            "15": {"Scale": {"X": span(.5, .6)}, "Opacity": 1},
            "35": {"FrameIndex": span(1, 1), "Opacity": .82},
            "60": {"FrameIndex": span(2, 2), "Scale": {"X": span(.85, .95)}, "Opacity": .56},
            "80": {"FrameIndex": span(3, 3), "Opacity": .35},
            "100": {"Scale": {"X": span(1, 1)}, "Opacity": 0},
        },
        attractor={"LinearImpulse": {"X": 0, "Y": 1.05, "Z": 0}},
        speed=(.06, .2), pitch=(45, 80), spread=.025,
    )
    emitter.pop("TotalParticles")
    # Each whistle beat is 0.4 seconds. Three curls can share the outlet during a sustained note.
    emitter["SpawnRate"] = span(2.5, 2.5)
    folder = b.KINETIC / particles.FOLDER
    write_json(folder / "Spawners" / (JET + ".particlespawner"), emitter)
    write_json(folder / (JET + ".particlesystem"), {"Spawners": [{"SpawnerId": JET}], "CullDistance": 48})


def geometry(name, mesh, poses=()):
    mesh.pack()
    assert len(list(mesh._walk())) <= 143
    b.write_report(name, mesh, px.KINETIC, poses)
    path = BASE + name + ".blockymodel"
    b.write_small_json(COMMON / path, mesh.to_json())
    return path


def skin(name, mesh):
    path = BASE + name + ".png"
    save_png(mesh.texture, COMMON / path)
    return [{"Texture": path, "Weight": 1}]


def animation(name, motion):
    path = BASE + name + ".blockyanim"
    b.write_small_json(COMMON / path, motion)
    return path


def bounds(name, boxes):
    key = "Kinetic_" + name
    write_json(ITEMS / "Block/Hitboxes/Infinite" / (key + ".json"), hitbox_json(boxes))
    return key


def item(name, mesh, inputs, look, states, yaw, pitch, drive=None):
    key = "Kinetic_" + name
    components = {"Kinetic" + name.replace("_", ""): {}}
    if drive:
        components.update(InfiniteKinetic=drive, InfiniteKineticSource={"Speed": 0})
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(mesh, yaw=yaw, pitch=pitch, margin=.045), COMMON / icon)
    data = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Machines"],
        "Icon": icon, "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, mesh, miniature=True),
        "Recipe": {
            "Input": [{"ItemId": k, "Quantity": n} for k, n in inputs],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "VariantRotation": "Pipe" if name in ("Steam_Engine", "Steam_Whistle", "Whistle_Extension") else "NESW",
            **look,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#C08922",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": components},
            "State": {"Definitions": states},
        },
    }
    if name == "Whistle_Extension":
        del data["BlockType"]["BlockEntity"]
    if name == "Steam_Whistle":
        data["BlockType"].update(InteractionHint="kinetic.interactionHints.whistle", Interactions={
            "Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticWhistleUse"}]},
        })
    write_json(ITEMS / "Items/Infinite" / (key + ".json"), data)


def build_engine():
    name = "Steam_Engine"
    mesh = engine()
    hit = bounds(name, [
        ((-13, 2, -16), (13, 30, -9)), ((-13, 0, -14), (13, 4, 14)),
        ((-12, 4, -7), (12, 28, -2)), ((-8, 8, -2), (8, 24, 10)),
        ((-7, 9, 10), (7, 23, 14)), ((-4, 12, 14), (4, 20, 16)),
        ((-7, 3, 9), (7, 10, 15)), ((-10, 20, -4), (10, 32, 7)),
        *[((x - 2.5, 5.5, -11.5), (x + 2.5, 29.5, -6.5)) for x in (-13.5, 13.5)],
        *[((x - 2.5, 22.5, -7), (x + 2.5, 29.5, 7.5)) for x in (-11.5, 11.5)],
    ])
    look = {
        "CustomModel": geometry(name, mesh, [linkage(k) for k in (6, 15, 26, 37, 45, 54)]),
        "CustomModelTexture": skin(name, mesh), "HitboxType": hit,
        "CustomModelAnimation": animation(name + "_Spin", engine_motion(False)),
        "CustomModelAnimationSpeed": 0, "Looping": True,
    }
    states = {"Reverse": {"CustomModelAnimation": animation(name + "_Reverse", engine_motion(True))}}
    item(name, mesh, [("Kinetic_Plate_Gold", 1), ("Kinetic_Plate_Copper", 4),
                      ("Kinetic_Shaft", 1), ("Kinetic_Precision_Drive", 1)],
         look, states, -32, 16, {"Shape": "Face", "Axis": "Z", "Capacity": 256, "Crank": True})


def build_extension():
    def pipe(short):
        b._made[0] = 48450
        h = 16 if short else 32
        mesh = Model([
            *casting("Cuff", sh.disc(12), 0, 2, COPPER),
            *casting("Foot", sh.disc(14), 2, 4, BRASS),
            *sh.slab("Tube", sh.disc(10), 4, h - 6, {"*": striped(COPPER if short else BRASS)}),
            *casting("Band", sh.disc(12), h - 6, h - 4, TEAL if short else COBALT),
            *casting("Flare", sh.ring(12, 8), h - 4, h - 2, COPPER),
            *sh.slab("Throat", sh.disc(8), h - 4, h - 3, b.metal(GRAPHITE, 0)),
            *casting("Mouth", sh.ring(14, 8), h - 2, h, BRASS),
        ])
        suffix = "Whistle_Extension" + ("_Short" if short else "")
        look = {"CustomModel": geometry(suffix, mesh), "CustomModelTexture": skin(suffix, mesh),
                "HitboxType": bounds(suffix, [((-7, 0, -7), (7, 4, 7)), ((-5, 4, -5), (5, h - 6, 5)),
                                              ((-7, h - 6, -7), (7, h, 7))])}
        return mesh, look
    mesh, look = pipe(False)
    item("Whistle_Extension", mesh, [("Kinetic_Plate_Copper", 1), ("Kinetic_Brass_Ferrule", 1)],
         look, {"Short": pipe(True)[1]}, -31, 25)


def build_whistle():
    name = "Steam_Whistle"
    steam_jet()
    motion = animation(name + "_Blow", blowing_motion())
    ringing = whistle(1, True)
    ringing.pack()
    b.write_report(name + "_Blowing", ringing, px.KINETIC, [{"Valve": (0, -1.4, 0)}])
    bright = skin(name + "_Blowing", ringing)
    states = {}
    for note in range(1, 14):
        suffix = "" if note == 1 else "_Note" + str(note)
        mesh = whistle(note)
        model = geometry(name + suffix, mesh)
        if note == 1:
            idle = mesh
            assert ringing.to_json() == idle.to_json()
        else:
            assert np.array_equal(mesh.texture, idle.texture)
        # Keep the bell selectable without an invisible column over the shorter notes.
        h = 28 - note
        hit = bounds(name + suffix, [
            ((-8, 5, -16), (8, 27, -13)), ((-5, 6, -13), (5, 16, -5)),
            ((-7, 1, -7), (7, 15, 7)), ((-13, 6.5, -3.5), (13, 13.5, 4.5)),
            ((-12.5, 13.5, -2.5), (-7.5, 20, 2.5)), ((8, 13.5, -1.5), (12, 31, 3)),
            ((-7, h, -7), (7, h + 5, 7)), ((-4, 7, 7), (4, 12, 8)),
        ] + ([((-4, 15, -4), (4, h, 4))] if h > 15 else []))
        look = {"CustomModel": model, "HitboxType": hit}
        if note == 1:
            default = dict(look, CustomModelTexture=skin(name, idle))
        else:
            states[f"Note{note}"] = dict(look, CustomModelTexture=default["CustomModelTexture"])
        states[f"Blowing{note}"] = {
            **look, "CustomModelTexture": bright,
            "CustomModelAnimation": motion, "CustomModelAnimationSpeed": 1, "Looping": True,
            "Particles": [{"SystemId": JET, "TargetNodeName": "Jet", "Scale": 1}],
        }
    item(name, idle, [("Kinetic_Plate_Gold", 1), ("Ingredient_Bar_Copper", 1)], default, states, -26, 20)


def build_gauge():
    name = "Boiler_Gauge"
    hit = bounds(name, [
        ((-9, 5, -16), (9, 27, -12)), ((-6, 4, -12), (6, 22, -7)),
        ((-12, 4, -7), (12, 28, 8)), ((-15, 10, -5), (15, 22, 8)),
        ((-6, 1, -5), (6, 31, 8)), ((-4.5, 0, -4.5), (4.5, 4, 4.5)),
    ])
    # Needle rotation is part of the state. It remains readable without an animation clock.
    states = {}
    skins = {}
    for mode in BANDS:
        mesh = gauge(0, mode)
        mesh.pack()
        if mode == "Level":
            idle = mesh
        else:
            assert mesh.to_json() == idle.to_json()
            b.write_report(name + "_" + mode, mesh, px.KINETIC)
        skins[mode] = skin(name if mode == "Level" else name + "_" + mode, mesh)
    for level in range(17):
        mesh = gauge(level)
        model = geometry(name + (f"_Level{level}" if level else ""), mesh)
        assert np.array_equal(mesh.texture, idle.texture)
        for mode, surface in skins.items():
            states[mode + str(level)] = {"CustomModel": model, "CustomModelTexture": surface}
    default = dict(states.pop("Level0"), HitboxType=hit)
    item(name, idle, [("Kinetic_Plate_Copper", 1), ("Kinetic_Plate_Bronze", 1), ("Ingredient_Bar_Iron", 1)],
         default, states, -24, 12)


def build_steam_power():
    seed = b._made[0]
    try:
        build_engine()
        build_whistle()
        build_extension()
        build_gauge()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_steam_power()
