"""Air manifold, treatment screens and bakery ingredients for the Kinetic workshop."""

from __future__ import annotations

from math import cos, sin, tau

import numpy as np

import build as b
from infinite_art import anim, particles, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
BASE = "Blocks/Infinite/Kinetic/Air/"
CENTRE = (0, 16, 0)
CORNERS = ((1, 1), (-1, 1), (-1, -1), (1, -1))


def casting(tag, mask, lo, hi, ramp):
    """Roll a highlight around a stepped casting without interrupting it at each box."""
    outline = b.Outline(mask)
    paint = b.metal(ramp)
    if ramp in (RED, COBALT, TEAL):
        paint.update(top=b.enamel_top(ramp, outline))
        paint["*"] = b.enamel_wall(ramp, b.MODEL, lo, hi, shaded_top=False)
    elif ramp == BRASS:
        paint.update(top=b.brass_face(outline, lit=True))
        paint["*"] = b.brass_wall(b.MODEL, lo, hi)
    elif ramp == STEEL:
        paint.update(top=b.plinth_top(outline))
        paint["*"] = b.steel_wall(b.MODEL, lo, hi, dark=False)
    return sh.slab(tag, mask, lo, hi, paint)


@b.painter
def live(face, w, h, seed, cold):
    """A white-hot heart under an irregular crust, or a pool of cold blue light."""
    u, v = px.grid(w, h)
    edge = np.minimum(np.minimum(u, w - u - 1), np.minimum(v, h - v - 1))
    grain = px.tiles(u, v, seed, tw=2, th=2, p=.55)
    img = px.image(TEAL if cold else RED, np.clip(1 + edge + grain, 0, 3))
    if not cold:
        glow = (edge + grain) > 0
        img[glow] = px.image(BRASS, np.clip(2 + edge + grain, 2, 4))[glow]
    img[(edge + grain) >= 3, :3] = IVORY.colours[2]
    return img


def moving(pose, *, period=60, spacing=3):
    """Rotate and translate separate nodes from the same poses used in the seam checks."""
    tracks = {}
    for tick in range(0, period, spacing):
        for node, delta in pose(tick / period).items():
            track = tracks.setdefault(node, anim._track())
            if len(delta) == 3:
                track["position"].append(anim._offset(tick, delta))
            else:
                q = {k: round(float(v), 7) for k, v in zip("xyzw", delta)}
                track["orientation"].append({"time": tick, "delta": q, "interpolationType": "linear"})
    return {"formatVersion": 1, "duration": period, "holdLastKeyframe": False, "nodeAnimations": tracks}


def save_block(name, mesh, inputs, boxes, colour, loops, *, light=None, ambient=None, slides=None):
    key = "Kinetic_" + name
    mesh.pack()
    names = [n.name for n, _, _ in mesh._walk()]
    assert len(names) == len(set(names)) and len(names) < 144
    samples = [pose(t / 60) for pose in loops.values() for t in (0, 9, 18, 30, 45, 57)]
    b.write_report(key, mesh, px.KINETIC, samples)
    path = BASE + name
    b.write_small_json(COMMON / (path + ".blockymodel"), mesh.to_json())
    save_png(mesh.texture, COMMON / (path + ".png"))
    write_json(ITEMS / "Block/Hitboxes/Infinite" / f"{key}.json", hitbox_json(boxes))
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(mesh, yaw=-32, pitch=22, margin=.043), COMMON / icon)
    block = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
        "CustomModel": path + ".blockymodel",
        "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
        "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": colour.hex[2], "Gathering": {"Breaking": {"GatherType": "Benches"}},
    }
    if light:
        block["Light"] = {"Color": light}
    if ambient:
        block["AmbientSoundEventId"] = ambient
    for state, pose in loops.items():
        motion = moving(pose)
        if slides:
            motion["nodeAnimations"].update(anim.sliding(slides, {})["nodeAnimations"])
        assert set(motion["nodeAnimations"]).issubset(names)
        file = path + ("_" + state if state else "") + ".blockyanim"
        b.write_small_json(COMMON / file, motion)
        look = {"CustomModelAnimation": file, "CustomModelAnimationSpeed": 1, "Looping": True}
        if state:
            block.setdefault("State", {"Definitions": {}})["Definitions"][state] = look
        else:
            block.update(look)
    if name == "Fan_Nozzle":
        block["BlockEntity"] = {"Components": {"KineticFanNozzle": {}}}
    write_json(ITEMS / "Items/Infinite" / f"{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Machines"], "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, mesh, miniature=True, center_height=True),
        "Recipe": {
            "Input": [{"ItemId": k, "Quantity": n} for k, n in inputs],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": block,
    })


@b.painter
def blade(face, w, h, seed):
    img = px.image(STEEL, 2 + px.tiles(*px.grid(w, h), seed))
    img[0, :, :3] = STEEL.colours[4]
    img[:, 0, :3] = BRASS.colours[2]
    img[:, -1, :3] = BRASS.colours[1]
    return img


def vent_pose(t, direction):
    # A travelling wave of louvers. Intake tips toward the duct, exhaust away from it.
    return {f"Vane{face}_{i}": quat("x", direction * (40 + 23 * sin(tau * (t * 2 - i / 6))))
            for face in range(6) for i in range(4)}


def nozzle():
    body = [
        *casting("Body", sh.rounded(22, 22, (3, 2, 1)), 6, 26, RED),
        *casting("Crown", sh.rounded(20, 20), 26, 27, RED),
        *casting("Base", sh.rounded(20, 20), 5, 6, RED),
    ]
    # Build every barrel from the same turned section. The moving fins are centred over a
    # recessed graphite grate and don't cross the block boundary during either stroke.
    louvre = blade()
    for face, rot in enumerate(sh.FACING.values()):
        barrel = [
            *sh.slab("Flange" + str(face), sh.rounded(18, 18, (3, 2, 1)), 11, 12, b.metal(BRASS, 2)),
            *sh.slab("Neck" + str(face), sh.rounded(16, 16), 12, 13, b.metal(COBALT)),
            Box(f"Throat{face}", (0, 13.15, 0), size=(12, 1, 12), paint=b.metal(GRAPHITE, 0)),
        ]
        for i in range(4):
            barrel.append(Box(f"Vane{face}_{i}", (0, 14.85, (i - 1.5) * 3), size=(10, 1, 2), paint=louvre))
        body.append(Node(f"Port{face}", CENTRE, rot, barrel))
    save_block("Fan_Nozzle", Model(body),
               [("Kinetic_Fluid_Pipe", 1), ("Kinetic_Plate_Iron", 2), ("Ingredient_Bar_Bronze", 1)],
               [((-11, 5, -11), (11, 27, 11)), ((-9, 0, -9), (9, 32, 9)),
                ((-16, 7, -9), (16, 25, 9)), ((-9, 7, -16), (9, 25, 16))],
               RED, {"Blow": lambda t: vent_pose(t, 1), "Draw": lambda t: vent_pose(t, -1)})


def tray(colour):
    parts = [
        *casting("Foot", sh.rounded(24, 24, (3, 2, 1)), 0, 2, GRAPHITE),
        *casting("Lip", sh.rounded(26, 26, (4, 2, 1, 1)), 2, 3, BRASS),
        *casting("Body", sh.rounded(24, 24, (3, 2, 1)), 3, 7, colour),
        *casting("Bezel", sh.rounded(22, 22, (3, 2, 1)), 7, 8, STEEL),
        *casting("Bed", sh.disc(18), 8, 9, GRAPHITE),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        parts.append(Box(f"Stud{i}", (sx * 8, 8.5, sz * 8), size=(3, 1, 3), paint=b.metal(BRASS)))
    return parts


TRAY = ((-13, 0, -13), (13, 8, 13))


@b.painter
def jet(face, w, h, seed, phase):
    x, y = px.grid(w, h)
    v = (y + 3 * x + phase) % 8
    img = px.image(TEAL, np.where(v == 0, 3, np.where(v < 5, 2, 1)))
    img[(v == 2) & (x == 0), :3] = IVORY.colours[3]
    return img


def mist():
    parts = tray(COBALT)
    parts += sh.slab("Basin", sh.disc(16), 9, 10, b.metal(TEAL))
    # Suspended shower head. Each jet has an eight-texel repeating texture, staggered in
    # phase and speed so the curtain doesn't just blink in unison.
    slides = {}
    for i, (sx, sz) in enumerate(CORNERS):
        x, z = sx * 8, sz * 8
        parts += [
            Box(f"Riser{i}", (x, 17, z), size=(2, 16, 2), paint=b.metal(COPPER)),
            Box(f"Seal{i}", (x, 24, z), size=(3, 2, 3), paint=b.metal(BRASS, 2)),
            Box(f"Ferrule{i}", (x, 10, z), size=(3, 2, 3), paint=b.metal(COBALT)),
        ]
    for i in range(8):
        angle = 45 * i
        name = f"Jet{i}"
        slides[name] = (32 if i % 2 else 40, 8)
        parts.append(Box(name, sh.turned((0, 17, 5), angle), rot=quat("y", angle),
                         size=(2, 14, 2), paint=jet(i * 3), slides=8))
    parts += [
        *casting("Spray", sh.disc(16), 24, 25, STEEL),
        *casting("Head", sh.rounded(22, 22, (3, 2, 1)), 25, 27, COBALT),
        *casting("Rim", sh.disc(18), 27, 28, BRASS),
        *casting("Cap", sh.disc(14), 28, 29, GRAPHITE),
        *casting("Sight", sh.disc(12), 29, 30, TEAL),
        Node("Rotor", (0, 30.5, 0), children=[
            Box("Cross", size=(10, 1, 2), paint=b.metal(IVORY)),
            Box("Pin", (0, .65, 0), size=(3, 1, 3), paint=b.metal(BRASS)),
        ]),
    ]
    save_block("Mist_Screen", Model(parts),
               [("Kinetic_Fluid_Pipe", 1), ("Kinetic_Plate_Copper", 2), ("Ingredient_Crystal_Blue", 1)],
               [TRAY, ((-11, 8, -11), (11, 27, 11)), ((-9, 27, -9), (9, 31.65, 9))],
               COBALT, {"": lambda t: {"Rotor": quat("y", 360 * t)}}, slides=slides)


def hearth(t):
    cycle = tau * t
    return {
        "Bellows": (0, .76 * sin(cycle), 0),
        **{f"Coal{i}": (0, .44 * sin(2 * cycle + i) + .22 * sin(5 * cycle - i), 0) for i in range(9)},
        **{f"Cinder{i}": (0, 2 * sin(2 * cycle + i) + .65 * cos(cycle + i), 0) for i in range(5)},
    }


def ember():
    parts = tray(RED)
    parts += [
        *casting("Blower", sh.rounded(16, 16, (4, 3, 2, 1)), 9, 14, GRAPHITE),
        *casting("LowerRib", sh.rounded(18, 18, (4, 3, 2, 1)), 10, 11, COPPER),
        Node("Bellows", children=sh.slab("UpperRib", sh.rounded(18, 18, (4, 3, 2, 1)), 12, 13, b.metal(COPPER))),
        *casting("Bowl", sh.disc(22), 14, 16, RED),
        *casting("BowlRim", sh.rounded(24, 24, (6, 5, 4, 3, 2, 1)), 16, 17, BRASS),
        *sh.slab("Coals", sh.rounded(20, 20, (4, 3, 2, 1)), 17, 18, live(False), shading="fullbright"),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        x, z = 8 * sx, 8 * sz
        parts.append(Box(f"Post{i}", (x, 11.5, z), size=(2, 5, 2), paint=b.metal(STEEL)))
    for i in range(9):
        x, z = (i % 3 - 1) * 5, (i // 3 - 1) * 5
        parts.append(Node(f"Coal{i}", (x, 18.25, z), children=[
            Box(f"Bed{i}", size=(4, 2, 4), paint=live(False), shading="fullbright"),
            Box(f"Ash{i}", (0, 1.5, 0), size=(3, 1, 3), paint=b.metal(GRAPHITE, 1)),
        ]))
    for i in range(5):
        parts.append(Box(f"Cinder{i}", sh.turned((0, 24 + i % 3, 6), i * 72),
                         rot=quat("z", 45), size=(1, 1, 1), paint=b.solid(BRASS, 4), shading="fullbright"))
    save_block("Ember_Screen", Model(parts),
               [("Kinetic_Plate_Iron", 2), ("Ingredient_Charcoal", 4), ("Ingredient_Bar_Copper", 1)],
               [TRAY, ((-10, 8, -10), (10, 14, 10)), ((-12, 14, -12), (12, 20, 12))],
               RED, {"": hearth}, light="#741")


def kiln():
    parts = tray(RED)
    parts += [
        *casting("Liner", sh.disc(20), 9, 11, GRAPHITE),
        *sh.slab("Heat", sh.rounded(12, 12), 11, 25, live(False), shading="fullbright"),
        *casting("BlackIron", sh.disc(16), 17, 19, GRAPHITE),
        *casting("Lid", sh.disc(20), 25, 27, GRAPHITE),
        *casting("Seal", sh.disc(18), 27, 29, COPPER),
        *casting("Crown", sh.disc(16), 29, 30, RED),
        *sh.slab("Eye", sh.disc(10), 30, 31, live(False), shading="fullbright"),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        x, z = 8 * sx, 8 * sz
        parts += [
            Box(f"Guard{i}", (x, 17.5, z), size=(2, 17, 2), paint=b.metal(COPPER)),
            Box(f"Buckle{i}", (x, 18, z), size=(3, 4, 3), paint=b.metal(BRASS, 2)),
            Box(f"Cap{i}", (x, 26.25, z), size=(3, 2, 3), paint=b.metal(RED)),
        ]
    for tag, y in (("Lower", 14), ("Upper", 22)):
        parts.append(Node(tag, (0, y, 0), children=sh.teeth(
            tag + "Grate", 8, [(7.8, 9.8, 2, 6)], b.metal(STEEL, 1),
            faces=("right", "left", "top", "bottom", "front", "back"))))
    save_block("Kiln_Screen", Model(parts),
               [("Kinetic_Plate_Iron", 2), ("Ingredient_Bar_Bronze", 2),
                ("Rock_Magma_Cooled", 2), ("Ingredient_Crystal_Red", 1)],
               [TRAY, ((-10, 8, -10), (10, 31, 10))],
               COPPER, {"": lambda t: {"Lower": quat("y", 360 * t), "Upper": quat("y", -360 * t)}}, light="#B51")


def flicker(t):
    centre = tau * t
    shifts = {"Corona": quat("y", 360 * t), "Heart": (0, sin(centre * 3) * 1.3, 0)}
    for i in range(8):
        # Keep the foot of each tongue inside the wick over its full range of travel.
        y = sin(centre * 3 + 5 * i) + .48 * sin(centre * 5 + 2 * i)
        shifts[f"Flare{i}"] = (0, y, 0)
    return shifts


def veil():
    parts = tray(COBALT)
    parts += [
        *casting("Neck", sh.disc(14), 9, 12, COPPER),
        *casting("Wick", sh.disc(18), 12, 14, GRAPHITE),
        *casting("Rim", sh.disc(22), 14, 15, BRASS),
        *sh.slab("Well", sh.disc(18), 15, 16, live(True), shading="fullbright"),
    ]
    for i, (sx, sz) in enumerate(CORNERS):
        x, z = sx * 8, sz * 8
        parts += [
            Box(f"Claw{i}", (x, 13, z), size=(3, 8, 3), paint=b.metal(COBALT)),
            Box(f"Tip{i}", (x, 18, z), size=(2, 2, 2), paint=b.metal(BRASS, 2)),
        ]
    parts.append(Node("Heart", (0, 20, 0), children=[
        Box("HeartBase", (0, -1, 0), size=(6, 9, 6), paint=live(True), shading="fullbright"),
        Box("HeartMid", (0, 5.5, 0), size=(4, 4, 4), paint=live(True), shading="fullbright"),
        Box("HeartTip", (0, 9, 0), size=(2, 3, 2), paint=b.lamp_glass(TEAL), shading="fullbright"),
    ]))
    # Eight separate tongues flicker around the heart. Each base stays buried in the wick.
    for i, h in enumerate((10, 8, 12, 9, 14, 9, 11, 7)):
        parts.append(Node(f"Flare{i}", sh.turned((0, 14, 6), i * 45), rot=quat("y", 45 * i), children=[
            Box(f"Flame{i}", (0, h / 2 + .15, 0), size=(3, h, 3), paint=live(True), shading="fullbright"),
            Box(f"Spark{i}", (.36, h + 1.15, -.28), size=(2, 2, 2), paint=b.lamp_glass(TEAL), shading="fullbright"),
        ]))
    parts.append(Node("Corona", (0, 23, 0), children=[
        Box(f"Mote{i}", sh.turned((0, i - 1, 10), 90 * i), rot=quat("z", 45),
            size=(1, 1, 1), paint=b.solid(TEAL, 3), shading="fullbright") for i in range(4)]))
    save_block("Veil_Brazier", Model(parts),
               [("Kinetic_Plate_Copper", 2), ("Ingredient_Charcoal", 2),
                ("Ingredient_Crystal_Cyan", 1), ("Ingredient_Crystal_Purple", 1)],
               [TRAY, ((-11, 8, -11), (11, 19, 11))],
               COBALT, {"": flicker}, light="#269", ambient="SFX_Kinetic_Veil_Flame")


def veil_particles():
    folder = b.KINETIC / particles.FOLDER

    def system(name, data, *extras):
        write_json(folder / "Spawners" / f"{name}.particlespawner", data)
        write_json(folder / f"{name}.particlesystem", {
            "Spawners": [{"SpawnerId": each, "FixedRotation": True} for each in (name, *extras)],
            "CullDistance": 60})

    look = dict(color=(TEAL.hex[3], COBALT.hex[1]), opacity=.8, light=0, frames=((0, 2),) * 3)
    for way in particles.WAYS:
        for pace in particles.PACES:
            system(f"Kinetic_Veil_Wisp_{way}_{pace}", particles.wisp(way, pace, look), f"Kinetic_Fan_Soot_{way}")
    span = particles.span
    system("Kinetic_Veil_Puff", particles.spawner(
        "Kinetic_Smoke.png", 0, (.45, .75), (1, 2), (0, 3),
        start={"Scale": {"X": span(.16, .22)}, "Opacity": .85, "Color": TEAL.hex[3]},
        animation={"0": {"Opacity": 0, "Color": TEAL.hex[3]}, "15": {"Opacity": 1},
                   "60": {"Opacity": .85, "Color": TEAL.hex[1]},
                   "100": {"Opacity": 0, "Color": COBALT.hex[0], "Scale": {"X": span(1.3, 1.5)}}},
        attractor={"LinearImpulse": {"X": 0, "Y": 1.1, "Z": 0}}))


@b.painter
def flour(face, w, h, seed, ramp, tone):
    x, y = px.grid(w, h)
    return px.image(ramp, np.clip(tone + px.tiles(x, y, seed, tw=2, th=1, p=.42), 0, ramp.top))


@b.painter
def patch(face, w, h, seed, colour, kind):
    cloth = px.image(colour, 2 + px.tiles(*px.grid(w, h), seed, tw=2, th=3))
    px.raised(cloth, colour, 0, 0, w - 1, h - 1)
    if w >= 8 and h >= 8:
        stamps = (
            (" ## ", "####", "####", "####", " ## ", " ## "),
            ("   #", "  ##", "# # ", "### ", " ## ", " #  "),
            ("    ", " ###", "####", "# ##", "### ", "    "),
        )
        for y, row in enumerate(stamps[kind]):
            for x, cell in enumerate(row):
                if cell != " ":
                    px.rect(cloth, IVORY, 2, x + 2, y + 1, x + 2, y + 1)
    return cloth


def sack(colour, grain, tone, kind):
    powder = flour(grain, tone)
    return Model([
        *sh.slab("Base", sh.rounded(14, 12), 0, 2, b.metal(COPPER, 1)),
        *sh.slab("Bag", sh.rounded(16, 14), 2, 12, flour(IVORY, 1)),
        *sh.slab("Twine", sh.rounded(14, 12), 12, 14, b.metal(colour)),
        *sh.slab("Rim", sh.rounded(16, 14), 14, 16, b.metal(IVORY, 1)),
        *sh.slab("Meal", sh.rounded(14, 12), 16, 17, powder),
        *sh.slab("Mound", sh.rounded(10, 8), 17, 18, powder),
        Box("Top", (1, 18.5, 0), size=(5, 1, 4), paint=powder),
        Box("Patch", (0, 7, 7.5), size=(8, 8, 1), paint=patch(colour, kind)),
        Box("Back", (0, 7, -7.5), size=(8, 8, 1), paint=patch(colour, kind)),
    ])


def kernels():
    parts = [
        *sh.slab("Foot", sh.disc(10), 0, 2, b.metal(COPPER)),
        *sh.slab("Basket", sh.disc(14), 2, 5, b.metal(RED)),
        *sh.slab("Lip", sh.disc(16), 5, 6, b.metal(IVORY)),
        *sh.slab("Pile", sh.disc(14), 6, 7, flour(BRASS, 3)),
    ]
    for i in range(9):
        parts.append(Box(f"Kernel{i}", ((i % 3 - 1) * 4, 7 + (2 if i == 4 else i % 2), (i // 3 - 1) * 4),
                         size=(3, 3, 3), paint=b.metal(BRASS, 3, dark=1)))
    return Model(parts)


def pie(flavour):
    dough = flour(IVORY, 2)
    parts = [
        *sh.slab("Base", sh.disc(18), 0, 1, b.metal(GRAPHITE)),
        *sh.slab("Tray", sh.disc(20), 1, 4, b.metal(STEEL)),
        *sh.slab("Pastry", sh.disc(22), 4, 5, flour(COPPER, 3)),
        *sh.slab("Rim", sh.ring(22, 16), 5, 7, dough),
    ]
    for i in range(16):
        parts.append(Box(f"Crimp{i}", sh.turned((0, 7.5, 9.4), 22.5 * i), rot=quat("y", 22.5 * i),
                         size=(2, 1, 2), paint=flour(IVORY, 1)))
    if flavour:
        tint, tone = {"Apple": (RED, 3), "Pumpkin": (COPPER, 2), "Meat": (RED, 1)}[flavour]
        parts += sh.slab("Filling", sh.disc(16), 5, 7, flour(tint, tone))
        if flavour == "Apple":
            for i in range(3):
                length = 14 if i == 1 else 12
                parts.append(Box(f"Strip{i}", ((i - 1) * 4, 7.5, 0), size=(2, 1, length), paint=dough))
                parts.append(Box(f"Cross{i}", (0, 8.5, (i - 1) * 4), size=(length, 1, 2), paint=dough))
        elif flavour == "Pumpkin":
            parts.extend(sh.slab("Centre", sh.disc(6), 7, 8, dough))
            parts.append(Box("Peak", (0, 8.5, 0), size=(3, 1, 3), paint=dough))
        else:
            parts.extend(sh.slab("Lid", sh.disc(14), 7, 8, flour(IVORY, 1)))
            for i in range(3):
                parts.append(Box(f"Slit{i}", (0, 8.15, (i - 1) * 3), size=(6, 1, 1), paint=flour(COPPER, 1)))
    return Model(parts)


def ingredient(name, mesh, pitch):
    key = "Kinetic_" + name
    path = "Items/Infinite/Kinetic/Bakery/" + name
    icon = f"Icons/ItemsGenerated/{key}.png"
    mesh.pack()
    b.write_report(key, mesh, px.KINETIC)
    b.write_small_json(COMMON / (path + ".blockymodel"), mesh.to_json())
    save_png(mesh.texture, COMMON / (path + ".png"))
    save_png(b.render_icon(mesh, yaw=-24, pitch=pitch, margin=.05), COMMON / icon)
    write_json(ITEMS / "Items/Infinite/Bakery" / f"{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon, "Categories": ["Infinite.Materials"],
        "IconProperties": {"Scale": 1, "Rotation": [22.5, 45, 22.5], "Translation": [0, -3]},
        "Model": path + ".blockymodel", "Texture": path + ".png", "PlayerAnimationsId": "Item",
        "Tags": {"Type": ["Ingredient"]}, "ItemEntity": {"ParticleSystemId": None},
        "MaxStack": 25, "DropOnDeath": True,
    })


def bakery():
    ingredient("Cornmeal", sack(RED, BRASS, 4, 0), 25)
    ingredient("Rice_Flour", sack(COBALT, IVORY, 3, 1), 25)
    ingredient("Potato_Starch", sack(TEAL, IVORY, 2, 2), 25)
    ingredient("Corn_Kernels", kernels(), 32)
    ingredient("Pie_Crust", pie(None), 41)
    for flavour in ("Apple", "Pumpkin", "Meat"):
        ingredient(f"Raw_{flavour}_Pie", pie(flavour), 41)


def build_fan_parts():
    seed = b._made[0]
    try:
        b._made[0] = 44220
        nozzle()
        mist()
        ember()
        kiln()
        veil()
        veil_particles()
        bakery()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_fan_parts()
