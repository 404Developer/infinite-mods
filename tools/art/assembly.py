"""Run python tools/art/assembly.py to build the production machines and their workpieces."""

import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

COMMON = b.KINETIC / "Common"
ITEMS = b.KINETIC / "Server/Item"
FOLDER = "Blocks/Infinite/Kinetic/Assembly"
CENTRE = (0, 16, 0)
CORNERS = ((1, 1), (-1, 1), (-1, -1), (1, -1))


def drive(crafter):
    """Both gears share the small cogwheel's pitch, tooth profile and 32-texel spacing."""
    facing = "+Z" if crafter else "+Y"
    frame = b.Frame(CENTRE, sh.FACING[facing])
    wheel = sh.disc(b.COG_RIM)
    side = b.gear_face(b.Outline(wheel, frame), 5, 0, rim_w=3)
    ends = b.bar_end(frame)
    lo, hi = (-16, -4) if crafter else (4, 16)
    parts = [
        *sh.slab("Wheel", wheel, -4, 4, {"top": side, "bottom": side, "*": b.brass_wall(frame, -4, 4)}),
        *sh.teeth("Tooth", b.COG_TEETH, b.COG_TOOTH, b.TEETH),
        *sh.slab("Axle", b.SHAFT, lo, hi, {"top": ends, "bottom": ends, "*": b.shaft_wall(frame)}),
    ]
    return sh.standing("Rotor", CENTRE, facing, parts, spin="Rotor")


def case(name, width, lo, hi, ramp, steps=(2, 1), hole=0):
    mask = sh.square_ring(width, hole, steps) if hole else sh.rounded(width, width, steps)
    outline = b.Outline(mask)
    paint = b.metal(ramp)
    if ramp in (COBALT, RED):
        edge = width / 2 - steps[0]
        paint["top"] = b.enamel_top(ramp, outline)
        paint["*"] = b.enamel_wall(ramp, b.MODEL, lo, hi, corner=(edge, edge), shaded_top=False)
    if ramp == BRASS:
        paint["top"] = b.brass_face(outline, lit=True)
        paint["*"] = b.brass_wall(b.MODEL, lo, hi)
    return sh.slab(name, mask, lo, hi, paint)


@b.painter
def slats(face, w, h, seed):
    img = px.fill(w, h, STEEL, 1)
    px.inset(img, GRAPHITE, 0, 0, w - 1, h - 1)
    for y in range(1, h - 1, 2):
        px.rect(img, COPPER, 3, 1, y, w - 2, y)
        px.rect(img, COPPER, 1, 2, y, 3, y)
    return img


@b.painter
def hinge(face, w, h, seed):
    img = px.fill(w, h, BRASS, 2)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 4, 1)
    px.rect(img, GRAPHITE, 0, 1, 1, w - 2, h - 2)
    px.rivet(img, w // 2 - 1, h // 2 - 1, STEEL)
    return img


def gripper():
    """The palm runs on two nested slides. The opposing fingers close on the last part of the stroke."""
    pivot = {"front": hinge(), "back": hinge(), "*": b.plain(BRASS)}
    palm = [
        Box("Ram", (0, 8, 0), size=(5, 18, 5), paint=b.metal(STEEL)),
        *case("Cuff", 10, -1, 0, BRASS, (1,)),
        Box("Palm", (0, -2, 0), size=(16, 2, 10), paint=b.metal(RED)),
        Box("PressPad", (0, -3.5, 0), size=(8, 1, 6), paint=b.metal(IVORY)),
    ]
    for sign, tag in ((-1, "Left"), (1, "Right")):
        x = 9.5 * sign
        palm.append(Node(tag, children=[
            Box(tag + "Knuckle", (x, -4.25, 0), size=(4, 4, 12), paint=pivot),
            Box(tag + "Finger", (x, -7.5, 0), size=(3, 3, 8), paint=b.metal(BRASS)),
            Box(tag + "Claw", (x - sign, -10, 0), size=(4, 2, 8), paint=b.metal(BRASS)),
            Box(tag + "Grip", (x - sign, -11.5, 0), size=(4, 1, 6), paint=b.metal(STEEL, 1)),
        ]))
    return Node("Head", children=palm)


def deployer():
    b._made[0] = 36700
    vents = {"front": slats(), "*": b.plain(STEEL, 1)}
    parts = [
        drive(False),
        *case("Guide", 14, 0, 2, STEEL),
        *case("Belly", 14, 2, 8, RED),
        # A depot's four post collars reach eight texels up into this block.
        *case("Foot", 30, 8, 10, BRASS, (3, 2, 1)),
        *case("Underlay", 28, 10, 11, STEEL),
        Box("Spindle", (0, 11.5, 0), size=(10, 1, 10), paint=b.metal(GRAPHITE)),
        *case("Bearing", 16, 20, 21, STEEL, hole=10),
        *case("Housing", 26, 21, 27, RED, (3, 2, 1), hole=10),
        *case("Cap", 28, 27, 29, BRASS, (3, 2, 1), hole=10),
        *case("Crown", 24, 29, 30, RED, hole=10),
        *case("Race", 16, 30, 31, BRASS, (3, 2, 1), hole=10),
        Node("Sleeve", children=[
            Box("OuterSlide", (0, 10, 0), size=(8, 18, 8), paint={"*": b.rack_wall(b.MODEL)}),
            Box("Band", (0, 1, 0), size=(10, 2, 10), paint=b.metal(COPPER)),
        ]),
        gripper(),
    ]
    for i in range(4):
        parts.append(Node(f"Case{i}", rot=quat("y", i * 90), children=[
            Box(f"Vent{i}", (0, 24, 13.5), size=(12, 4, 1), paint=vents),
            Box(f"Buckle{i}", (0, 5, 7.5), size=(8, 4, 1), paint=b.plate(BRASS)),
            Box(f"Bolt{i}", (9, 30.5, 9), size=(3, 1, 3), paint=b.plate(STEEL)),
        ]))
    return Model(parts)


@b.spatial
def directions(face, w, h, where, seed, side, active):
    """Paint a single outward arrow on the selected edge of the square work face."""
    x, y, _ = b.ROTOR.local(where)
    ax, ay = np.abs(x), np.abs(y)
    d = np.maximum(ax, ay)
    shade = COBALT.key + px.tiles(x, y, seed, tw=3, th=2, p=.28)
    img = px.image(COBALT, np.where(d > 14, 1, shade))
    trim = (d > 15) | (d < 10)
    img[trim, :3] = BRASS.map(np.where(y > x, 4, 2))[trim]
    for i, (u, v) in enumerate(((x, -y), (y, x), (-x, y), (-y, -x))):
        panel = (np.abs(u) < 7) & (v >= 9) & (v < 16)
        width = np.abs(u)
        img[panel, :3] = GRAPHITE(1)
        img[panel & (v < 10), :3] = GRAPHITE(0)
        img[panel & (v > 15), :3] = GRAPHITE(3)
        if side == i:
            enamel = TEAL if active else RED
            img[panel & (width < 6), :3] = enamel(0)
            img[panel & (width < 5), :3] = enamel(1)
            img[panel & (width < 6) & (v < 10), :3] = enamel(2)
            arrow = (width < 1) | ((v > 11) & (width < 17 - v))
            img[panel & arrow, :3] = IVORY(3)
        else:
            for line in (11, 13):
                slot = (width < 4) & (v > line) & (v < line + 1)
                img[slot, :3] = TEAL(3) if active else STEEL(2)
                img[slot & (u < -2), :3] = TEAL(1) if active else STEEL(0)
            rivets = (width > 5) & (width < 6) & (v > 11) & (v < 14)
            img[rivets, :3] = BRASS(2)
            img[rivets & (v < 12), :3] = BRASS(4)
    return img


@b.painter
def bed(face, w, h, seed):
    """Inlaid copper rails round a recessed, brushed steel platen."""
    x, y = px.grid(w, h)
    d = np.maximum(abs(x - w / 2 + .5), abs(y - h / 2 + .5))
    img = px.image(STEEL, 1 + px.tiles(x, y, seed, tw=4, th=2, p=.32))
    img[d > 7, :3] = GRAPHITE(0)
    img[(d < 7) & (d > 6), :3] = COPPER(2)
    img[(d < 6) & ((x % 5 == 0) | (y % 5 == 0)), :3] = GRAPHITE(3)
    for x0 in (2, w - 4):
        for y0 in (2, h - 4):
            px.rivet(img, x0, y0, BRASS)
    return img


def crafter(side=0, active=False):
    """A rear input and a front platen. The toothed rim is clear on all four edges."""
    b._made[0] = 36900
    frame = [
        *sh.slab("BackPlate", sh.square_ring(26, 10, (3, 2, 1)), -13, -6, b.metal(COBALT)),
        *sh.slab("RearBead", sh.square_ring(28, 10), -14, -13, b.metal(BRASS)),
        *sh.slab("RearBearing", sh.square_ring(16, 10), -6, -4, b.metal(STEEL)),
        *sh.slab("Boss", sh.disc(12), 4, 6, b.metal(STEEL)),
        *sh.slab("Shoe", sh.rounded(28, 28, (3, 2, 1)), 6, 8, b.metal(BRASS)),
        *sh.slab("Tray", sh.rounded(30, 30), 8, 10, b.metal(COBALT)),
        *sh.slab("Bezel", sh.square_ring(32, 18, (2, 1)), 10, 14, {**b.metal(COBALT), "top": directions(side, active)}),
    ]
    head = Node("Head", children=[
        Box("Slide", (0, 16, 9.5), size=(12, 12, 3), paint=b.metal(GRAPHITE, 1)),
        Box("Platen", (0, 16, 11), size=(16, 16, 2), paint={"front": bed(), "*": b.plain(BRASS)}),
    ])
    parts = [drive(True), sh.standing("Housing", CENTRE, "+Z", frame), head]
    for i, (sx, sy) in enumerate(CORNERS):
        parts.append(Node(f"Clamp{i}", children=[
            Box(f"Lug{i}", (sx * 11.5, 16 + sy * 11.5, 14.5), size=(5, 5, 1), paint=b.plate(BRASS)),
            Box(f"Pin{i}", (sx * 11.5, 16 + sy * 11.5, 15.5), size=(3, 3, 1), paint=b.plate(STEEL)),
        ]))
    return Model(parts)


def drive_part(stage):
    """A bare toothed wheel gains a shaft, then a pressed red bearing and recessed cap."""
    wheel = sh.disc(20)
    face = b.gear_face(b.Outline(wheel), 4, 0, rim_w=3)
    parts = [
        *sh.slab("Disc", wheel, 0, 4, {"top": face, "bottom": face, "*": b.brass_wall(b.MODEL, 0, 4)}),
        *sh.teeth("Teeth", 8, [(9, 12, 5, 3), (12, 14, 3, 2)], b.TEETH, y=2),
        Box("Bore", (0, 4.5, 0), size=(6, 1, 6), paint=b.metal(GRAPHITE)),
    ]
    if stage:
        cap = b.bar_end(b.MODEL)
        parts += sh.slab("Drive", b.SHAFT, 5, 13 if stage == 1 else 9,
                         {"top": cap, "bottom": cap, "*": b.shaft_wall(b.MODEL)})
    if stage == 3:
        parts += sh.slab("Unseated", sh.ring(18, 12), 4, 6, b.metal(COPPER))
        parts += sh.slab("Shim", sh.square_ring(12, 8, (2, 1)), 5, 7, b.metal(STEEL))
    if stage == 2:
        parts += sh.slab("Seat", sh.ring(18, 12), 4, 6, b.metal(RED))
        parts += sh.slab("Race", sh.square_ring(12, 8, (2, 1)), 5, 8, b.metal(BRASS))
        for i, (sx, sz) in enumerate(CORNERS):
            parts.append(Box(f"Pin{i}", (5 * sx, 6.5, 5 * sz), size=(2, 1, 2), paint=b.metal(IVORY)))
    return Model(parts)


@b.painter
def traces(face, w, h, seed):
    """Paired gold traces with individual solder pads on a cobalt substrate."""
    img = px.fill(w, h, COBALT, 1)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for _ in range(2):
        for i, (y, stop) in enumerate(((2, 8), (5, 6), (9, 4), (12, 7))):
            px.rect(img, BRASS, 3, 1, y, stop, y)
            dest = y + (2 if i < 2 else -2)
            px.rect(img, BRASS, 2, stop, min(dest, y), stop, max(dest, y))
            px.rivet(img, stop, dest, COPPER)
            px.rivet(img, 1, y, BRASS)
        img = np.rot90(img, 2)
    return img


@b.painter
def crystal(face, w, h, seed):
    img = px.fill(w, h, TEAL, 2)
    px.raised(img, TEAL, 0, 0, w - 1, h - 1)
    for i in range(1, h - 1):
        px.put(img, TEAL, 3, w - 1 - i, i)
    px.put(img, IVORY, 3, 1, 1)
    return img


def circuit_part(stage):
    parts = [
        *case("Copper", 22, 0, 2, COPPER),
        Box("Tracks", (0, 2.5, 0), size=(20, 1, 16), paint={"top": traces(), "*": b.solid(COBALT, 1)}),
    ]
    if stage:
        parts += [
            *case("Seat", 10, 3, 4, BRASS, (1,)),
            *case("Lens", 8, 4, 6, TEAL, (1,)),
            Box("Crystal", (0, 6.5, 0), size=(6, 1, 6), paint=crystal(), shading="fullbright"),
        ]
    if stage == 2:
        for i, s in enumerate((-1, 1)):
            parts += [
                Box(f"Band{i}", (0, 3, 9 * s), size=(18, 2, 2), paint=b.metal(BRASS)),
                Box(f"Clamp{i}", (8 * s, 4, 0), size=(3, 2, 8), paint=b.metal(STEEL)),
                Box(f"Coil{i}", (8 * s, 5.5, 0), size=(3, 1, 5), paint=b.metal(RED)),
            ]
    return Model(parts)


@b.painter
def beam(face, w, h, seed):
    """Hammered channels pressed into the iron, with recessed pins at either end."""
    img = px.fill(w, h, STEEL, 3)
    across = w > h
    if across:
        img = np.rot90(img)
        w, h = h, w
    px.raised(img, STEEL, 0, 0, w - 1, h - 1)
    px.rect(img, STEEL, 2, 1, 2, w - 2, h - 3)
    px.rect(img, STEEL, 1, w - 2, 2, w - 2, h - 3)
    for y in (1, h - 3):
        px.rivet(img, w // 2 - 1, y, GRAPHITE)
    return np.rot90(img, -1) if across else img


def frame_part(stage):
    """The two braces fold around a square opening and take corner rivets on the final press."""
    steel = {**b.metal(STEEL, 3), "top": beam()}
    if stage == 0:
        return Model([*case("Blank", 22, 0, 2, STEEL),
                      Box("Bar", (0, 3.5, 0), size=(6, 3, 20), paint=steel)])
    parts = [Box("Bridge", (0, 2, -9), size=(24, 4, 6), paint=steel)]
    for i, sign in enumerate((-1, 1)):
        parts.append(Box(f"Strut{i}", (9 * sign, 2, 3), size=(6, 4, 18), paint=steel))
    if stage == 2:
        parts.append(Box("Bar", (0, 5.5, 8), size=(24, 3, 5), paint={**b.metal(STEEL, 1), "top": b.plate(STEEL)}))
    if stage == 3:
        parts += [
            Box("Tie", (0, 2, 9), size=(12, 4, 6), paint=steel),
            *case("Inner", 16, 4, 5, RED, hole=12),
        ]
        for i, (sx, sz) in enumerate(CORNERS):
            parts.append(Box(f"Brace{i}", (9.5 * sx, 5, 9.5 * sz), size=(5, 2, 5),
                             paint={"top": hinge(), "*": b.plain(BRASS)}))
    return Model(parts)


def sheet_part(stage):
    """A hot stone core is folded once, then sealed in a double rim."""
    parts = [*case("Core", (18, 22, 24)[stage], 0, (7, 5, 3)[stage], GRAPHITE)]
    if stage == 0:
        parts += case("Seam", 16, 7, 8, RED)
        parts += case("Glow", 10, 8, 9, COPPER)
        for index, (sx, sz) in enumerate(CORNERS):
            parts.append(Box(f"Scale{index}", (6 * sx, 8.5, 6 * sz), size=(3, 1, 3), paint=b.metal(GRAPHITE)))
    elif stage == 1:
        parts += case("Seam", 20, 5, 6, COPPER)
        for index, sign in enumerate((-1, 1)):
            parts.append(Box(f"Fold{index}", (6 * sign, 7, 0), size=(8, 2, 18), paint=b.metal(GRAPHITE)))
    else:
        parts += case("Rim", 22, 3, 4, STEEL, hole=18)
        parts += case("Seal", 14, 3, 4, BRASS, hole=12)
        for index, (sx, sz) in enumerate(CORNERS):
            parts.append(Box(f"Rivet{index}", (9 * sx, 4.5, 9 * sz), size=(2, 1, 2), paint=b.metal(BRASS)))
    return Model(parts)


def rail_blank(stage):
    """Untrimmed brass straps over the split steel frame of a small bogie."""
    parts = [*case("Sole", 22, 2, 5, GRAPHITE, hole=12), *case("Bed", 20, 5, 10, STEEL, hole=12)]
    for i, end in enumerate((-1, 1)):
        parts.append(Box(f"Band{i}", (6 * end, 11, 0), size=(4, 2, 24), paint=b.metal(BRASS)))
        parts.append(Box(f"Axle{i}", (0, 3, 6 * end), size=(26, 3, 3), paint=b.metal(GRAPHITE)))
    for i, (sx, sz) in enumerate(CORNERS):
        parts.append(Box(f"Wheel{i}", (12.5 * sx, 4, 6 * sz), size=(4, 8, 8), paint=b.metal(STEEL)))
        parts.append(Box(f"Bolt{i}", (6 * sx, 12.5, 8 * sz), size=(2, 1, 2), paint=b.metal(GRAPHITE)))
    return Model(parts)


STAGES = (
    (drive_part, ("Toothed_Disc", "Drive_Core", "Precision_Drive", "Unfinished_Drive")),
    (circuit_part, ("Traced_Plate", "Crystal_Board", "Control_Circuit")),
    (frame_part, ("Braced_Plate", "Half_Frame", "Braced_Frame", "Rugged_Frame")),
    (sheet_part, ("Molten_Blank", "Folded_Blank", "Tempered_Sheet")),
    (rail_blank, ("Unfinished_Train_Casing",)),
)


def labels(key):
    return {"TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
            "Icon": f"Icons/ItemsGenerated/{key}.png"}


def materials(only=None):
    for series, (make, names) in enumerate(STAGES):
        for stage, name in enumerate(names):
            if only is not None and name != only:
                continue
            b._made[0] = 37000 + series * 200
            key = "Kinetic_" + name
            body = make(stage)
            body.pack()
            b.write_report(key, body, px.KINETIC)
            base = "Items/Infinite/Kinetic/Assembly/" + name
            item = {
                **labels(key), "Categories": ["Infinite.Materials"],
                "IconProperties": {"Scale": 1, "Rotation": [22.5, 45, 22.5], "Translation": [0, -3]},
                "Model": base + ".blockymodel", "Texture": base + ".png",
                "PlayerAnimationsId": "Item", "Tags": {"Type": ["Ingredient"]},
                "ItemEntity": {"ParticleSystemId": None}, "ItemSoundSetId": "ISS_Items_Ingots",
                "MaxStack": 100, "DropOnDeath": True,
            }
            b.write_small_json(COMMON / item["Model"], body.to_json())
            save_png(body.texture, COMMON / item["Texture"])
            save_png(b.render_icon(body, yaw=-24, pitch=52, margin=.06), COMMON / item["Icon"])
            write_json(ITEMS / f"Items/Infinite/Assembly/{key}.json", item)


def arm_tracks():
    """Match the displayed supply's cubic descent and hold from half to two thirds of a stroke."""
    reach = 25
    travel = [(time, (0, -reach * (time / 48) ** 3, 0)) for time in range(0, 49, 4)]
    travel += [(64, (0, -reach, 0)), (96, (0, 0, 0))]
    tracks = {"Head": travel, "Sleeve": [(t, (0, delta[1] / 2, 0)) for t, delta in travel]}
    for name, sign in (("Left", 1), ("Right", -1)):
        tracks[name] = [(t, (dx * sign, 0, 0)) for t, dx in ((0, 0), (8, .8), (48, .8), (56, 0), (96, 0))]
    return tracks


def arm_animation(reverse):
    tracks = arm_tracks()
    result = anim.striking("Head", tracks["Head"], "y", b.STROKE_IDLE_TURNS, b.STROKE_SPAN, reverse)
    # Each of the sixty starting phases keeps the gear in step with its neighbour.
    for node, movement in tracks.items():
        if node == "Head":
            continue
        positions = [anim._offset(0, (0, 0, 0))]
        for i in range(60):
            start = 60 * b.STROKE_IDLE_TURNS + i * b.STROKE_SPAN
            positions.extend(anim._offset(start + time, delta) for time, delta in movement)
        result["nodeAnimations"][node] = anim._track(position=positions)
    return result


def wall_animation(active):
    """One repeating turn in either direction. The four clamps move only while crafting."""
    motion = anim.turns({"Rotor": ("z", 1)})
    if active:
        cycle = [(0, 0), (6, .12), (17, .82), (23, 1), (36, 1), (42, .82), (53, .12), (59, 0)]
        targets = {"Head": (0, 0, 1.5)}
        for i, (sx, sy) in enumerate(CORNERS):
            targets[f"Clamp{i}"] = (-2.5 * sx, -2.5 * sy, 0)
        for node, travel in targets.items():
            positions = [anim._offset(t, tuple(s * x for x in travel)) for t, s in cycle]
            motion["nodeAnimations"][node] = anim._track(position=positions)
    return motion


def bounds(wall):
    # Selection stays on the machine while the gripper travels through the clear space below.
    if wall:
        return [
            ((-4, 12, -16), (4, 20, -14)), ((-14, 2, -14), (14, 30, -6)),
            ((-16, 0, -4), (16, 32, 4)), ((-8, 8, -6), (8, 24, 6)),
            ((-15, 1, 6), (15, 31, 10)), ((-16, 0, 10), (16, 32, 14)),
            *[((x * 11.5 - 2.5, y * 11.5 + 13.5, 14), (x * 11.5 + 2.5, y * 11.5 + 18.5, 16))
              for x, y in CORNERS],
        ]
    return [
        ((-7, 0, -7), (7, 8, 7)), ((-15, 8, -15), (15, 11, 15)),
        ((-16, 12, -16), (16, 20, 16)), ((-8, 11, -8), (8, 21, 8)),
        ((-14, 21, -14), (14, 29, 14)), ((-12, 29, -12), (12, 31, 12)),
        ((-4, 31, -4), (4, 32, 4)),
    ]


def machine(wall):
    name = "Mechanical_Crafter" if wall else "Deployer"
    key = "Kinetic_" + name
    root = f"{FOLDER}/{name}"
    body = crafter() if wall else deployer()
    body.pack()
    assert len(list(body._walk())) <= 143
    b.write_report(key, body, px.KINETIC, b.spin_poses({"Rotor": ("z" if wall else "y", 1)}))
    b.write_small_json(COMMON / f"{root}.blockymodel", body.to_json())
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds(wall)))

    def skin(mesh, variant=""):
        path = root + ("_" + variant if variant else "") + ".png"
        save_png(mesh.texture, COMMON / path)
        return [{"Texture": path, "Weight": 1}]

    def animate(variant, motion):
        path = f"{root}_{variant}.blockyanim"
        b.write_small_json(COMMON / path, motion)
        return path

    drive_data = {"Shape": "Back_Cog" if wall else "Face_Cog", "Axis": "Z" if wall else "Y",
                  "Teeth": b.COG_TEETH, "Impact": 2 if wall else 4}
    states = {}
    if wall:
        # The wall owns its arrow states. Signed speed plays the whole turn backwards when needed.
        default = animate("Spin", wall_animation(False))
        working = animate("Work", wall_animation(True))
        for side, direction in enumerate(("Down", "Right", "Up", "Left")):
            for active in (False, True):
                if not side and not active:
                    continue
                variant = ("Active" if active else "") + direction
                model = crafter(side, active)
                model.pack()
                assert model.to_json() == body.to_json()
                b.write_report(key + "_" + variant, model, px.KINETIC)
                states[variant] = {"CustomModelTexture": skin(model, variant)}
                if active:
                    states[variant]["CustomModelAnimation"] = working
        inputs = [{"ItemId": "Kinetic_Cogwheel", "Quantity": 1}, {"ItemId": "Kinetic_Plate_Copper", "Quantity": 2},
                  {"ItemId": "Kinetic_Brass_Billet", "Quantity": 1}, {"ResourceTypeId": "Wood_Planks", "Quantity": 4}]
    else:
        drive_data.update(Overhead=True, DirectionalWork=True, Stroke=b.STROKE_FRAMES / 60)
        default = animate("Spin", arm_animation(False))
        states["Reverse"] = {"CustomModelAnimation": animate("Reverse", arm_animation(True))}
        inputs = [{"ItemId": "Kinetic_Cogwheel", "Quantity": 1}, {"ItemId": "Kinetic_Shaft", "Quantity": 1},
                  {"ItemId": "Kinetic_Brass_Ferrule", "Quantity": 2}, {"ItemId": "Kinetic_Plate_Iron", "Quantity": 2}]
    drive_data.update(Sound="SFX_Kinetic_Gears", SoundBySpeed="Bands", SoundEvery=b.MACHINE_SOUND_EVERY)
    action = "Crafter" if wall else "Deployer"
    item = {
        **labels(key), "Categories": ["Infinite.Machines"], "Tags": {"Infinite": ["ItemPort"]},
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, body, miniature=True),
        "Recipe": {
            "Input": inputs, "OutputQuantity": 3 if wall else 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": root + ".blockymodel", "CustomModelTexture": skin(body),
            "CustomModelAnimation": default, "CustomModelAnimationSpeed": 0, "Looping": True,
            "HitboxType": key, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "ParticleColor": "#123D8F" if wall else "#B21E1E",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"InfiniteKinetic": drive_data, "Kinetic" + name.replace("_", ""): {}}},
            "State": {"Definitions": states},
            "InteractionHint": "kinetic.interactionHints." + action.lower(),
            "Interactions": {"Use": {"Interactions": [{"Type": "Kinetic_Use" + action}]}},
        },
    }
    item["BlockType"]["VariantRotation"] = "NESW" if wall else "Pipe"
    if not wall:
        item["BlockType"]["Interactions"]["Use"]["RequireNewClick"] = True
    save_png(b.render_icon(body, yaw=-32 if wall else -38, pitch=21 if wall else 14, margin=.045),
             COMMON / item["Icon"])
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)


def build_assembly():
    seed = b._made[0]
    try:
        materials()
        machine(False)
        machine(True)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_assembly()
