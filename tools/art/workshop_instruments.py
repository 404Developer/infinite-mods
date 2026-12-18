"""The swinging workshop bell and the three handheld building tools."""

import numpy as np

import build as b
import instruments as controls
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, BRASS, CABLE_RED, COBALT, COPPER, EMERALD, GRAPHITE, IVORY, RED, STEEL, TEAL


BELL = "Workshop_Bell"
VEIL = "Veil_Bell"
TERRAIN = "Terrain_Tool"
GUIDE = "Building_Guide"
PICKUP = "Pickup_Tool"
MATERIALS = {
    VEIL: [("Kinetic_Workshop_Bell", 1)],
    BELL: [("Kinetic_Plate_Bronze", 2), ("Kinetic_Shaft", 1), ("Kinetic_Plate_Iron", 1)],
    TERRAIN: [("Kinetic_Gearbox", 1), ("Kinetic_Plate_Iron", 2), ("Kinetic_Control_Circuit", 1)],
    GUIDE: [("Kinetic_Polished_Lens", 1), ("Kinetic_Plate_Bronze", 2), ("Kinetic_Control_Circuit", 1)],
    PICKUP: [("Kinetic_Fan", 1), ("Kinetic_Plate_Copper", 2), ("Kinetic_Item_Filter", 1)],
}


def item(name, carried, icon):
    key = "Kinetic_" + name
    image = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(icon, yaw=-28, pitch=18, margin=.05), b.KINETIC / "Common" / image)
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": image,
        "IconProperties": {"Scale": .74, "Rotation": [22.5, 45, 22.5], "Translation": [0, -6]},
        **b.held_item(b.KINETIC, key, carried),
        "Recipe": {
            "Input": [{"ItemId": material, "Quantity": n} for material, n in MATERIALS[name]],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def clip(duration, tracks):
    return {"formatVersion": 1, "duration": duration, "holdLastKeyframe": False, "nodeAnimations": tracks}


def rock(axis, keys, interpolation="smooth"):
    return anim._track(orientation=[
        {"time": t, "delta": dict(zip("xyzw", quat(axis, degrees))), "interpolationType": interpolation}
        for t, degrees in keys
    ])


# The armature kicks the crown. The hanging clapper trails it, then dies away a little later.
RING = [(0, 0, 0), (3, 17, -23.15), (7, -13, 20), (11, 8, -15), (15, -5, 10),
        (19, 2, -6), (22, -1, 3), (24, 0, 0)]
BELL_BOXES = [
    ((-14, 0, -13), (14, 6, 13)), ((-3, 0, -16), (3, 2, -13)),
    ((-4, 4, 13), (4, 5, 14)), ((-7, 6, -13), (7, 8, -7)),
    ((-6, 8, -14), (6, 25, -8)), ((-7, 25, -14), (7, 30, -6)),
    ((-4, 25, -6), (4, 29, 7)), ((-3, 30, -13), (3, 32, -7)),
    ((-5, 22, -2), (5, 25, 8)), ((-7, 16, -4), (7, 22, 10)),
    ((-10, 11, -7), (10, 16, 13)), ((-3, 7, 0), (3, 11, 6)),
]


@b.spatial
def cast(face, w, h, where, seed, radius, veil):
    bronze = TEAL if veil else BRASS
    """Broad highlights run down the casting, across the seams between voxel steps."""
    x, y, z = b.Frame((0, 27, 3)).local(where)
    r = np.hypot(x, z)
    if face == "bottom":
        return px.image(bronze, np.where(r > radius - .9, 1, 0))
    if face == "top":
        return px.image(bronze, np.where(r > radius - .95, 4, 2))
    across = b.wall_u(face, x, z) / radius
    t = np.where(across < -.65, 2, np.where(across < .25, 3, 2))
    t += ((across > -.5) & (across < -.24)) | ((across > .60) & (across < .78))
    t -= (across > .78)
    t[0] += 1
    t[-1] -= 1
    tones = np.where(r < radius - 1, 1, t)
    bowl = px.image(bronze, tones)
    if radius == 7:
        # Inlaid copper scroll around the shoulder.
        stripe = (y < -9) & (y > -10) & (r > 6)
        bowl[stripe, :3] = IVORY(3) if veil else COPPER(1)
    return bowl


def bell(live, veil=False):
    lens = (EMERALD if live else TEAL) if veil else (AMBER if live else RED)
    parts = controls.base(28, 26, (-1,), live)
    parts.extend([
        Box("Shoe", (0, 7, -10), size=(14, 2, 6), paint=b.metal(BRASS)),
        Box("Standard", (0, 16.5, -10.5), size=(10, 17, 5), paint=b.metal(GRAPHITE if veil else COBALT)),
        Box("Grille", (0, 16, -13.5), size=(8, 12, 1), paint={"back": controls.vents(), "*": b.plain(STEEL)}),
        Box("Crosshead", (0, 27, -10), size=(12, 4, 8), paint=b.metal(GRAPHITE if veil else COBALT)),
        Box("Cap", (0, 29.5, -10), size=(10, 1, 7), paint=b.metal(BRASS)),
        Box("Bushing", (0, 27, -4.5), size=(7, 4, 3), paint=b.metal(STEEL)),
        Box("Pin", (0, 27, -1), size=(3, 3, 4), paint=b.metal(BRASS)),
        *sh.slab("Pilot", sh.disc(6), 30, 32, controls.glass(lens), (0, -10),
                 shading="fullbright"),
        Box("Inlay", (0, 4.5, 12.5), size=(10, 3, 1), paint=b.metal(BRASS)),
        Box("Status", (0, 4.5, 13.5), size=(8, 1, 1), paint=b.solid(lens, 4 if live else 1),
            shading="fullbright"),
    ])
    for side, x in (("West", -1), ("East", 1)):
        parts += [
            Box("Rail" + side, (x * 5.5, 16.5, -10.5), size=(1, 17, 3), paint=b.metal(BRASS)),
            Box("Lug" + side, (x * 6.5, 27, -10), size=(1, 3, 4), paint=b.metal(COPPER)),
        ]
    shell = [
        Box("Bail", (0, -.5, 0), size=(5, 5, 4), paint=b.metal(TEAL if veil else RED)),
        Box("Boss", (0, 0, 2.5), size=(4, 4, 1), paint=b.metal(BRASS)),
        Box("Bolt", (0, 0, 3.5), size=(2, 2, 1), paint=b.metal(STEEL)),
    ]
    for name, d, opening, low, high in (
        ("Shoulder", 10, 0, -5, -3), ("Dome", 12, 8, -7, -5), ("Waist", 14, 10, -11, -7),
        ("Skirt", 16, 12, -13, -11), ("Lip", 20, 14, -16, -13),
    ):
        shell += sh.slab(name, sh.ring(d, opening), low, high, cast(d // 2, veil))
    shell.extend([
        Box("EyeFront", (0, -6, 1.5), size=(3, 2, 1), paint=b.metal(STEEL)),
        Box("EyeBack", (0, -6, -1.5), size=(3, 2, 1), paint=b.metal(STEEL)),
    ])
    shell.append(Node("Clapper", (0, -6, 0), children=[
        Box("Stem", (0, -4.5, 0), size=(2, 9, 2), paint=b.metal(GRAPHITE)),
        *sh.slab("Bead", sh.rounded(5, 5, (1,)), -13, -9, b.metal(TEAL if veil else RED)),
        Box("Stud", (0, -13.5, 0), size=(3, 1, 3), paint=b.metal(BRASS)),
    ]))
    return Model([*parts, Node("Bell", (0, 27, 3), children=shell)])


def build_bell(name=BELL):
    key = "Kinetic_" + name
    common = b.KINETIC / "Common"
    server = b.KINETIC / "Server/Item"
    path = controls.BASE + "/" + name
    for live in (False, True):
        b._made[0] = 73100
        model = bell(live, name == VEIL)
        model.pack()
        suffix = "_Ringing" if live else ""
        poses = [{"Bell": quat("z", a), "Clapper": quat("z", c)} for _, a, c in RING[1:-1]]
        b.write_report(key + suffix, model, controls.RAMPS, poses if live else ())
        assert sh.count_nodes(model.nodes) <= 143
        if not live:
            resting = model
            b.write_small_json(common / (path + ".blockymodel"), resting.to_json())
        else:
            assert model.to_json() == resting.to_json()
        save_png(model.texture, common / (path + suffix + ".png"))
    animation = path + "_Ring.blockyanim"
    write_json(common / animation, clip(RING[-1][0], {
        "Bell": rock("z", [(t, a) for t, a, _ in RING]),
        "Clapper": rock("z", [(t, c) for t, _, c in RING]),
    }))
    data = item(name, resting, resting)
    if name == VEIL:
        data.pop("Recipe")  # Imbued by a Fan over a Veil Brazier.
    data.update(Categories=["Infinite.Signals"], PlayerAnimationsId="Block", BlockType={
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "DoublePipe",
        "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
        "HitboxType": key, "State": {"Definitions": {"Ringing": {
            "CustomModelAnimation": animation, "Looping": False,
            "CustomModelTexture": [{"Texture": path + "_Ringing.png", "Weight": 1}],
        }}},
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#C08922",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
        "BlockEntity": {"Components": {"KineticInstrument": {}}},
        "Interactions": {"Use": controls.interaction("KineticInstrument")},
        "InteractionHint": "kinetic.interactionHints.instrument",
    })
    write_json(server / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(BELL_BOXES))
    write_json(server / f"Items/Infinite/{key}.json", data)


SIDES = (("Left", -1), ("Right", 1))


@b.painter
def scale_slots(face, w, h, seed, light):
    """The three rising slots sit on the side opposite the setting wheel."""
    panel = px.fill(w, h, GRAPHITE, 0)
    for i in range(3):
        px.rect(panel, light, 3, 1 + 3 * i, 2 - i, 2 + 3 * i, 2)
    return panel


def grip(colour, light):
    body = [
        *sh.slab("Pommel", sh.rounded(9, 8, (1,)), 0, 2, b.metal(BRASS)),
        *sh.slab("Ferrule", sh.rounded(14, 10), 10, 11, b.metal(BRASS)),
        *sh.slab("Control", sh.rounded(18, 10), 11, 16, b.metal(colour)),
        Box("Slots", (0, 13.5, -5.5), size=(10, 3, 1), paint={"back": scale_slots(light), "*": b.plain(BRASS)}),
        sh.standing("Wheel", (0, 13.5, 5), "+Z", [
            *sh.slab("Flange", sh.disc(6), 0, 1, b.metal(BRASS)),
            Box("Thumb", (0, 1.5, 0), size=(4, 1, 4), paint=b.metal(STEEL)),
            Box("Notch", (0, 2.5, -1), size=(2, 1, 2), paint=b.plain(IVORY)),
        ], spin="Selector"),
    ]
    for i in range(4):
        y = 2 + i * 2
        body += sh.slab(f"Wrap{i}", sh.rounded(7, 6, (1,)), y, y + (2 if i == 3 else 1), b.metal(GRAPHITE, 2))
        if i < 3:
            body += sh.slab(f"Rib{i}", sh.rounded(9, 8, (1,)), y + 1, y + 2, b.metal(colour))
    for side, sign in SIDES:
        body.extend([
            Box("Socket" + side, (sign * 6, 13.5, 5.5), size=(4, 3, 1), paint=b.metal(BRASS)),
            Box("Pilot" + side, (sign * 6, 13.5, 6.5), size=(2, 2, 1), paint=b.plain(light, 1)),
            Box("Flash" + side, (sign * 6, 13.5, 7.5), size=(3, 2, 1), paint=b.solid(light, light.top),
                shading="fullbright", hidden=True),
        ])
    return body


def landscape_staff():
    """A miniature terraced hillside under a brass survey arch."""
    parts = grip(TEAL, EMERALD)
    parts += sh.slab("Base", sh.rounded(24, 10), 16, 18, b.metal(BRASS))
    parts += sh.slab("Basin", sh.rounded(20, 10), 18, 19, b.metal(COBALT))
    for side, sign in SIDES:
        parts += [
            Box("Post" + side, (11 * sign, 24, 0), size=(2, 12, 4), paint=b.metal(BRASS)),
            Box("Collar" + side, (11 * sign, 31, 0), size=(4, 2, 6), paint=b.metal(TEAL)),
            Box("Shoulder" + side, (10 * sign, 33, 0), size=(4, 2, 4), paint=b.metal(BRASS)),
            Box("Arch" + side, (7 * sign, 35, 0), size=(6, 2, 4), paint=b.metal(BRASS)),
            Box("Gauge" + side, (11 * sign, 24, -2.5), size=(1, 8, 1), paint=b.plain(IVORY)),
        ]
    parts += sh.slab("Crown", sh.rounded(8, 6, (1,)), 34, 38, b.metal(TEAL))
    parts += [
        Box("Sight", (0, 36, -3.5), size=(4, 2, 1), paint=b.plain(AMBER, 1), shading="fullbright"),
        Box("Needle", (0, 32.5, 0), size=(2, 3, 2), paint=b.metal(STEEL)),
    ]
    for i, (x, z, height) in enumerate(((-6, 1, 3), (-2, 1, 6), (2, 1, 9), (6, 1, 5), (-2, -3, 2), (2, -3, 4))):
        parts += [
            Box(f"Cliff{i}", (x, 19 + height / 2, z), size=(4, height, 4), paint=b.metal(COPPER if height < 6 else STEEL)),
            Box(f"Summit{i}", (x, 19.5 + height, z), size=(4, 1, 4), paint=b.plain(IVORY if height == 9 else EMERALD, 1)),
        ]
    icon = Model(parts)
    icon.pack()
    icon.placed = [face for face in icon.placed if not face.box.hidden]
    handle = Node("Handle", (0, -6, 0), children=parts)
    origin = Node("Origin_Item", rot=controls.rotation(-20, 150, 0), children=[handle])
    carried = Model([Node("R-Attachment", children=[origin])], fmt="character")
    carried.pack()
    key = "Kinetic_Landscape_Staff"
    b.write_report(key, carried, controls.RAMPS)
    path = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(icon, yaw=-28, pitch=18, margin=.05), b.KINETIC / "Common" / path)
    data = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": path, "IconProperties": {"Scale": .74, "Rotation": [22.5, 45, 22.5], "Translation": [0, -6]},
        **b.held_item(b.KINETIC, key, carried),
        "Categories": ["Infinite.Tools"], "MaxStack": 1, "PlayerAnimationsId": "Item",
        "Interactions": {button: {
            "RequireNewClick": True, "ClickQueuingTimeout": 0, "Cooldown": {"Cooldown": .3},
            "Interactions": [{"Type": "KineticWorkshopUse"}],
        } for button in ("Primary", "Secondary")},
    }
    write_json(b.KINETIC / f"Server/Item/Items/Infinite/{key}.json", data)


def terrain_tool():
    """A suspended soil roller with raised cleats on a horizontal shaft."""
    body = grip(RED, AMBER)
    body += sh.slab("Bridge", sh.rounded(24, 8), 16, 18, b.metal(BRASS))
    for side, sign in SIDES:
        body.extend([
            Box("Fork" + side, (10.5 * sign, 23, 0), size=(3, 10, 4), paint=b.metal(RED)),
            Box("Axle" + side, (8.5 * sign, 25.5, 0), size=(1, 3, 3), paint=b.metal(STEEL)),
            Box("Hub" + side, (12.5 * sign, 25.5, 0), size=(1, 5, 5), paint=b.metal(BRASS)),
            Box("Nut" + side, (13.5 * sign, 25.5, 0), size=(1, 3, 3), paint=b.metal(STEEL)),
        ])
    drum = [
        *sh.slab("Roller", sh.disc(10), -6, 6, b.metal(STEEL)),
        *sh.slab("EndLeft", sh.disc(10), -8, -6, b.metal(BRASS)),
        *sh.slab("EndRight", sh.disc(10), 6, 8, b.metal(BRASS)),
    ]
    for i in range(4):
        drum.append(Node(f"Tread{i}", rot=quat("y", i * 90), children=[
            Box(f"Cleat{i}", (0, 0, 5.5), size=(2, 11, 1), paint=b.metal(RED if i == 0 else GRAPHITE)),
            Box(f"Key{i}", (0, 0, 6.5), size=(2, 3, 1), paint=b.metal(BRASS)),
        ]))
    body.append(sh.standing("Roll", (0, 25.5, 0), "+X", drum, spin="Drum"))
    return body


def building_guide():
    """A clear line of sight through a sighting ring between two sliding caliper jaws."""
    body = grip(COBALT, TEAL)
    body += [
        sh.standing("Aperture", (0, 24, 0), "+Z", [
            *sh.slab("Trim", sh.ring(16, 12), -2, 2, b.metal(BRASS)),
            *sh.slab("Lens", sh.ring(12, 8), -1, 1, controls.glass(TEAL), shading="fullbright"),
        ]),
        Box("Horizontal", (0, 24, 0), size=(8, 2, 1), paint=b.solid(TEAL, 2), shading="fullbright"),
        Box("Upper", (0, 26.5, 0), size=(2, 3, 1), paint=b.solid(TEAL, 2), shading="fullbright"),
        Box("Lower", (0, 21.5, 0), size=(2, 3, 1), paint=b.solid(TEAL, 2), shading="fullbright"),
        Box("Jewel", (0, 24, 1), size=(2, 2, 1), paint=b.metal(RED)),
    ]
    for side, sign in SIDES:
        body.extend([
            Box("Track" + side, (7.5 * sign, 16.5, 0), size=(3, 1, 6), paint=b.metal(STEEL)),
            Box("GuideFront" + side, (7.5 * sign, 17.5, 2), size=(3, 1, 1), paint=b.metal(BRASS)),
            Box("GuideBack" + side, (7.5 * sign, 17.5, -2), size=(3, 1, 1), paint=b.metal(BRASS)),
            Box("Top" + side, (7.5 * sign, 18.5, 0), size=(3, 1, 6), paint=b.metal(STEEL)),
            Node("Jaw" + side, (10.5 * sign, 23, 0), children=[
                Box("Rod" + side, (-3 * sign, -5.5, 0), size=(3, 1, 3), paint=b.metal(BRASS)),
                Box("Rule" + side, size=(3, 14, 4), paint=b.metal(COBALT)),
                Box("Spine" + side, (2 * sign, 0, 0), size=(1, 12, 2), paint=b.metal(BRASS)),
                Box("Tip" + side, (-.5 * sign, 8, 0), size=(4, 2, 6), paint=b.metal(IVORY)),
                Box("Glint" + side, (0, 8, 3.5), size=(2, 2, 1), paint=controls.glass(TEAL), shading="fullbright"),
            ]),
        ])
    return body


def pickup_tool():
    """A small intake turbine between copper windings. The loose flecks move into the rotor."""
    body = grip(COBALT, EMERALD)
    body += [
        *sh.slab("Arch", sh.rounded(24, 8), 16, 18, b.metal(RED)),
        Box("Brace", (0, 23.5, -3), size=(12, 3, 2), paint=b.metal(BRASS)),
        Box("Pin", (0, 23.5, -1.5), size=(2, 2, 1), paint=b.metal(STEEL)),
    ]
    for side, sign in SIDES:
        body.extend([
            Box("Coil" + side, (9.5 * sign, 27.5, 0), size=(5, 3, 7), paint=b.metal(RED)),
            Box("Pole" + side, (8.5 * sign, 30.5, 0), size=(7, 3, 7), paint=b.metal(STEEL)),
            Box("Contact" + side, (4.5 * sign, 30.5, 0), size=(1, 3, 5),
                paint=controls.glass(EMERALD), shading="fullbright"),
        ])
        for i in range(4):
            body.append(Box(f"Core{side}{i}", (9.5 * sign, 18.5 + 2 * i, 0), size=(5, 1, 7), paint=b.metal(RED)))
            body += sh.slab(f"Wire{side}{i}", sh.rounded(7, 9, (1,)), 19 + 2 * i, 20 + 2 * i,
                            b.metal(COPPER), (9.5 * sign, 0))
    blades = [
        Box("Spindle", size=(3, 3, 2), paint=b.metal(STEEL)),
        Box("Nut", (0, 0, 1.5), size=(3, 3, 1), paint=b.metal(BRASS)),
    ]
    for i in range(4):
        blades.append(Node(f"Vane{i}", rot=quat("z", i * 90), children=[
            Box(f"Blade{i}", (1.5, 3, 0), size=(3, 3, 2), paint=b.metal(IVORY)),
        ]))
    body.append(Node("Turbine", (0, 23.5, 0), children=blades))
    for i, colour in enumerate((AMBER, EMERALD, TEAL)):
        body.append(Box(f"Fleck{i}", (3 * (i - 1), 29, 4), size=(2, 2, 2),
                        shading="fullbright", paint=b.solid(colour, 3), hidden=True))
    return body


TOOLS = {TERRAIN: terrain_tool, GUIDE: building_guide, PICKUP: pickup_tool}
ADJUST = 15
APPLY = 18
ROLLER = [(0, 0), (3, 45), (6, 120), (9, 210), (12, 285), (15, 335), (APPLY, 360)]
JAWS = [(0, 0), (3, .5), (6, 2), (12, 2), (15, .5), (APPLY, 0)]
SELECTOR = [(0, 0), (3, 35), (6, 100), (10, 72), (ADJUST, 0)]


def hand(first, adjust):
    """Tip the selector into view, or present the working end toward the targeted block."""
    times = (0, 3, 6, 10, ADJUST) if adjust else (0, 4, 8, 13, APPLY)

    def turn(rest, lift, peak, settle):
        return anim._track(orientation=[
            {"time": frame, "delta": dict(zip("xyzw", controls.rotation(*angles))), "interpolationType": "smooth"}
            for frame, angles in zip(times, (rest, lift, peak, settle, rest), strict=True)
        ])

    if first:
        upper = turn((-52, 12, -33), (-57, 10, -31), (-61, 9, -27), (-56, 10, -31))
        forearm = turn((-42, 0, 0), (-46, 0, 0), (-50 if adjust else -35, 0, 0), (-41, 0, 0))
        wrist = (turn((-9, -11, -7), (-14, -6, 1), (-10, 4, 7), (-12, -7, -1)) if adjust else
                 turn((-9, -11, -7), (-13, -10, -4), (6, -7, -3), (1, -9, -6)))
        upper["position"] = [anim._offset(t, point) for t, point in zip(times, (
            (-40, -31, 63), (-37, -29, 62), (-35, -29, 61) if adjust else (-36, -32, 68),
            (-37, -31, 65), (-40, -31, 63)), strict=True)]
        grip_offset = (0, 0, 4)
    else:
        upper = turn((-14, 4, -7), (-28, 4, -9), (-39, 6, -8), (-25, 6, -8))
        forearm = turn((-29, 0, 0), (-45, 0, 0), (-62 if adjust else -31, 0, 0), (-42, 0, 0))
        wrist = (turn((-2, 0, 4), (-9, -7, 8), (-16, -11, 16), (-7, -3, 7)) if adjust else
                 turn((-2, 0, 4), (-11, -6, 5), (10, -5, 3), (3, 0, 3)))
        grip_offset = (1, -1, 2)
    return {
        "R-Arm": upper, "R-Forearm": forearm, "R-Hand": wrist,
        "R-Attachment": anim._track(position=[anim._offset(0, grip_offset)]),
    }


def illuminate(begin, end, duration):
    return anim._track(visible=anim._seen([(0, False), (begin, True), (end, False)], duration + 1))


def action(first, tool=None):
    adjust = tool is None
    tracks = hand(first, adjust)
    duration = ADJUST if adjust else APPLY
    for side, sign in SIDES:
        tracks["Flash" + side] = illuminate(3, duration - 3, duration)
        if tool == GUIDE:
            tracks["Jaw" + side] = anim._track(position=[anim._offset(t, (sign * dx, 0, 0)) for t, dx in JAWS])
    if adjust:
        tracks["Selector"] = rock("z", SELECTOR)
    elif tool == TERRAIN:
        tracks["Drum"] = rock("x", ROLLER, "linear")
    elif tool == PICKUP:
        tracks["Turbine"] = rock("z", ROLLER, "linear")
        for i, start in enumerate((1, 5, 9)):
            fleck = illuminate(start, start + 7, duration)
            fleck["position"] = [anim._offset(t, at) for t, at in (
                (0, (0, 0, 0)), (start, (0, 6, 0)), (start + 6, (3 * (1 - i), -5.5, 0)), (duration, (0, 0, 0)))]
            tracks[f"Fleck{i}"] = fleck
    return clip(duration, tracks)


def gesture(name, tool=None):
    path = "Characters/Animations/Infinite/Kinetic/" + name
    third = path + ".blockyanim"
    first = path + "_FPS.blockyanim"
    write_json(b.KINETIC / "Common" / first, action(True, tool))
    write_json(b.KINETIC / "Common" / third, action(False, tool))
    return {"FirstPerson": first, "ThirdPerson": third, "ThirdPersonMoving": third,
            "BlendingDuration": .03, "Looping": False}


def effect(animation, frames):
    return {
        "Type": "Simple", "RunTime": frames / 60,
        "Effects": {"ItemAnimationId": animation, "ClearAnimationOnFinish": True},
    }


def click(primary):
    # Adjusting the size or sampling material should never spin the roller or pull in flecks.
    event = controls.interaction("KineticGadgetAdjust" if primary else "KineticGadgetUse")
    event["ClickQueuingTimeout"] = (ADJUST if primary else APPLY) / 60
    adjust = effect("Adjust", ADJUST)
    event["Interactions"][0]["Next"] = adjust if primary else {
        "Type": "Condition", "Crouching": False, "Next": effect("Operate", APPLY), "Failed": adjust,
    }
    return event


def tool_poses(name):
    for _, angle in SELECTOR[1:-1]:
        yield {"Selector": quat("z", angle)}
    if name == GUIDE:
        for _, dx in JAWS[1:3]:
            yield {"JawLeft": (-dx, 0, 0), "JawRight": (dx, 0, 0)}
    else:
        for _, angle in ROLLER[1:-1]:
            yield {"Drum": quat("x", angle)} if name == TERRAIN else {"Turbine": quat("z", angle)}


def build_tool(name, make, adjust):
    key = "Kinetic_" + name
    server = b.KINETIC / "Server/Item"
    parts = make()
    # Pack the icon before applying the grip transform. Keep the grip between y=0 and y=10.
    icon = Model(parts)
    icon.pack()
    # The rasterizer draws every packed face, including the normally hidden flashes and flecks.
    icon.placed = [face for face in icon.placed if not face.box.hidden]
    handle = Node("Handle", (0, -6, 0), children=parts)
    origin = Node("Origin_Item", rot=controls.rotation(-20, 150, 0), children=[handle])
    carried = Model([Node("R-Attachment", children=[origin])], fmt="character")
    carried.pack()
    b.write_report(key, carried, controls.RAMPS, tool_poses(name))
    assert sh.count_nodes(carried.nodes) <= 143
    data = item(name, carried, icon)
    data.update(Categories=["Infinite.Tools"], MaxStack=1, PlayerAnimationsId=key, Interactions={
        "Primary": click(True), "Secondary": click(False),
    })
    write_json(server / f"Animations/{key}.json", {"Parent": "Item", "Animations": {
        "Adjust": adjust, "Operate": gesture(name + "_Operate", name),
    }})
    write_json(server / f"Items/Infinite/{key}.json", data)


def build_workshop_instruments():
    seed = b._made[0]
    try:
        build_bell()
        build_bell(VEIL)
        adjust = gesture("Gadget_Adjust")
        for i, (name, make) in enumerate(TOOLS.items()):
            b._made[0] = 73200 + 100 * i
            build_tool(name, make, adjust)
        b._made[0] = 73180
        landscape_staff()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_workshop_instruments()
