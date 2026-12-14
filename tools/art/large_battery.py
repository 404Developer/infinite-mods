"""Generate the large battery, its stages of assembly and its charge gauge."""

from copy import deepcopy
import math

import build as b
from infinite_art import anim, pixel as px
from infinite_art.model import FACES as BOX_FACES, Box, Model, Node, quat, save_png
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL

BASE = "Blocks/Infinite/Circuitry/"
OUT = b.CIRCUITRY / "Common" / BASE
NAME = "Large_Battery"
ITEM = "Circuitry_" + NAME
FIT_FRAMES, UNFOLD_FRAMES = 90, 180
BANKS = ((-1, "L"), (1, "R"))
FACES = ((1, "F"), (-1, "B"))
WALLS = ("left", "right", "front", "back")


@b.painter
def tube(face, w, h, seed, bright, count=3):
    """Polished vertical glass in separate metal channels."""
    img = px.fill(w, h, FRAME, 0)
    glass = EMERALD if bright else DEEP_TEAL
    for i in range(count):
        x = w // 2 + (2 * i + 1 - count) * 3 - 2
        for d, tint in enumerate((1, 2, 3, 2, 0) if bright else (0, 1, 2, 1, 0)):
            px.rect(img, glass, tint, x + d, 0, x + d, h - 1)
        for y in range(0, h, 5):
            px.rect(img, glass, 0, x, y, x + 3, y)
            px.put(img, glass, 4 if bright else 2, x + 2, y)
            px.put(img, glass, 3 if bright else 1, x + 1, y)
    return img


def cell_model():
    """One charged cell, shared by the blueprint and the first assembly pose."""
    graphite, white = b.metal(FRAME), b.metal(PEARL)
    parts = [
        Box("Skid", (0, 1.5, 0), size=(30, 3, 30), paint=graphite),
        Box("Tank", (0, 14, 0), size=(22, 22, 22), paint=tube(True, 2), shading="fullbright"),
        Box("Lower", (0, 4.5, 0), size=(24, 3, 24), paint=graphite),
        Box("Upper", (0, 24, 0), size=(24, 2, 24), paint=b.metal(DEEP_TEAL)),
        Box("Lid", (0, 26, 0), size=(27, 2, 27), paint=white),
        Box("Rim", (0, 27.5, 0), size=(22, 1, 22), paint=graphite),
    ]
    for i, (x, z) in enumerate(b.CORNERS):
        parts += [
            Box("Pillar" + str(i), (10 * x, 14, 10 * z), size=(5, 22, 5), paint=white),
            Box("Cap" + str(i), (10 * x, 28, 10 * z), size=(4, 2, 4), paint=b.amber_cap()),
        ]
    for sign, side in BANKS:
        parts += [
            Box("Terminal" + side, (6 * sign, 29, 0), size=(8, 2, 10), paint=b.metal(DEEP_TEAL)),
            Box("Stud" + side, (6 * sign, 31, 0), size=(6, 2, 8), paint=b.amber_cap()),
        ]
    return Model(parts)


@b.painter
def badge(face, w, h, seed):
    img = px.fill(w, h, DEEP_TEAL, 0)
    px.border(img, FRAME, 0, 0, w - 1, h - 1, 3, 3, 1, 0)
    if face in ("front", "back"):
        for y, pattern in enumerate(("...####.", "..####..", "..###...", ".####...", ".#######",
                                     "#######.", "...###..", "..###...", "..##....", ".#......")):
            for x, ch in enumerate(pattern):
                if ch == "#":
                    px.put(img, AMBER, 4 if x + y < 7 else 2, x + 2, y + 2)
    return img


@b.painter
def band(face, w, h, seed):
    """Stepped ceramic rim with brass end bolts and a narrow inset."""
    img = px.image(PEARL, 3 + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=.35))
    px.border(img, PEARL, 0, 0, w - 1, h - 1, 4, 3, 1, 0)
    if face in ("top", "bottom"):
        return img
    px.rect(img, DEEP_TEAL, 1, w // 2 - 4, 1, w // 2 + 3, h - 2)
    for x in (2, w - 4):
        px.rect(img, FRAME, 1, x, 1, x + 1, 2)
        px.put(img, AMBER, 3, x, 1)
    return img


@b.painter
def jumper(face, w, h, seed):
    if w < 6:
        return b.amber_cap()(face, w, h)
    img = px.image(AMBER, 2 + px.tiles(*px.grid(w, h), seed, tw=3, th=2, p=.35))
    px.border(img, AMBER, 0, 0, w - 1, h - 1, 4, 3, 1, 0)
    for x in (1, w - 3):
        px.rect(img, FRAME, 1, x, 0, x + 1, h - 1)
        px.put(img, PEARL, 1, x, 0)
    return img


def controller():
    """The small unbuilt control block has the same lightning plate as the assembled machine."""
    steel, frame = b.metal(PEARL), b.metal(FRAME)
    parts = [
        Box("Sole", (0, 1.5, 0), size=(30, 3, 30), paint=frame),
        Box("Case", (0, 14.5, 0), size=(26, 23, 26), paint=steel),
        Box("Rim", (0, 28, 0), size=(30, 4, 30), paint=band()),
        Box("Deck", (0, 31, 0), size=(20, 2, 20), paint=b.metal(DEEP_TEAL)),
        Box("Trim", (0, 14, 13.5), size=(16, 18, 1), paint=frame),
        Box("Screen", (0, 14, 14.5), size=(12, 14, 1), paint=badge(), shading="fullbright"),
        Box("Socket", (0, 16, -14.5), size=(10, 10, 3), paint=b.socket_face()),
    ]
    for i, (x, z) in enumerate(b.CORNERS):
        parts += [
            Box("Corner" + str(i), (12 * x, 14.5, 12 * z), size=(5, 23, 5), paint=frame),
            Box("Pin" + str(i), (12 * x, 31, 12 * z), size=(4, 2, 4), paint=b.amber_cap()),
        ]
    parts.append(Box("Outlet", (-14.5, 16, 0), size=(3, 10, 10), paint=b.amber_cap()))
    return Model(parts)


def bank(sign, tag):
    """A vertical stack of eight storage segments on a sliding truck."""
    frame, teal = b.metal(FRAME), b.metal(DEEP_TEAL)
    parts = [
        Box("Shoe" + tag, (0, 1.5, 0), size=(28, 3, 28), paint=frame),
        Box("Plinth" + tag, (0, 5, 0), size=(30, 4, 30), paint=band()),
        Box("Seal" + tag, (0, 8, 0), size=(26.58, 2, 26.58), paint=teal),
        Box("Foot" + tag, (0, 10.5, 0), size=(26, 3, 26), paint=frame),
    ]
    dark, live = tube(False), tube(True)
    for i in range(8):
        key = tag + str(i)
        pos = (0, 14.5 + 5 * i, 0)
        parts.append(Box("Glass" + key, pos, size=(22 + .25 * (i % 2), 5, 22 + .25 * (i % 2)), paint=dark))
        parts.append(Box("Charge" + key, pos, size=(23, 5, 23), paint=live, faces=WALLS,
                         shading="fullbright", fleeting=True))
    # Each post has a graphite base, a ceramic sleeve and a smaller chromed sliding rod.
    for i, (x, z) in enumerate(b.CORNERS):
        key = tag + str(i)
        for label, y, width, height, colour in (
            ("Barrel", 18, 5, 12, FRAME), ("Sleeve", 31, 4, 14, PEARL), ("Rod", 45, 3, 14, PEARL),
        ):
            parts.append(Box(label + key, (11.5 * x, y, 11.5 * z), size=(width, height, width),
                             paint=b.metal(colour)))
    for z, side in FACES:
        for y, row in ((16, "Low"), (48, "High")):
            key = tag + side + row
            parts += [
                Box("Flange" + key, (0, y, 12.5 * z), size=(12, 10, 2), paint=b.metal(PEARL)),
                Box("Port" + key, (0, y, 14.5 * z), size=(8, 8, 2), paint=b.socket_face()),
            ]
    for y, row in ((16, "Low"), (48, "High")):
        # A brass collar marks the controller's default export socket on the outer left.
        collar = AMBER if sign < 0 and y == 16 else FRAME
        parts += [
            Box("Cuff" + tag + row, (13 * sign, y, 0), size=(3, 11, 12), paint=b.metal(collar)),
            Box("Jack" + tag + row, (15 * sign, y, 0), size=(1, 8, 8), paint=b.socket_face()),
        ]
    # The blade of each busbar swings on a vertical pin, docking at the centre.
    arm = Node("Hinge" + tag, (-sign * 3, 61, 0), children=[
        Box("Blade" + tag, (-sign * 6, 0, 0), size=(12, 3, 4), paint=jumper()),
        Box("Contact" + tag, (-sign * 8.5, 2, 0), size=(3, 1, 5), paint=frame),
    ])
    lid = [
        Box("Tray" + tag, (0, 53, 0), size=(28, 2, 28), paint=teal),
        Box("Rim" + tag, (0, 56, 0), size=(30, 4, 30), paint=band()),
        Box("Cap" + tag, (0, 58.5, 0), size=(26, 1, 26), paint=frame),
        Box("Bearing" + tag, (-sign * 3, 59.5, 0), size=(7, 1, 7), paint=teal),
        Box("Bolt" + tag, (-sign * 3, 63, 0), size=(5, 1, 5), paint=b.amber_cap()),
        Box("Terminal" + tag, (sign * 6, 60.5, 0), size=(9, 3, 13), paint=frame),
        Box("Gem" + tag, (sign * 6, 63, 0), size=(5, 2, 9), paint=b.lamp(True), shading="fullbright"),
        arm,
    ]
    for i, (x, z) in enumerate(b.CORNERS):
        lid.append(Box("Clip" + tag + str(i), (11.5 * x, 58.5, 11.5 * z),
                       size=(5, 5, 5), paint=b.amber_cap()))
    parts.append(Node("Head" + tag, children=lid))
    return Node("Truck" + tag, (16 + sign * 16, 0, 0), children=parts)


def battery():
    """Shared assembled geometry for deployment, the eight lit levels and the carried miniature."""
    frame, teal = b.metal(FRAME), b.metal(DEEP_TEAL)
    parts = [
        Box("Chassis", (16, 4, 0), size=(18, 7, 20), paint=frame),
        Box("Plinth", (16, 10, 0), size=(9, 5, 17), paint=teal),
        Box("Lift", (16, 19.5, 0), size=(7, 14, 15), paint=b.metal(PEARL)),
        Box("Stem", (16, 37, 0), size=(5, 21, 13), paint=teal),
        Box("Coupler", (16, 50, 0), size=(10, 5, 11), paint=frame),
        Box("Bridge", (16, 54.5, 0), size=(6, 4, 8), paint=teal),
        Box("Bus", (16, 60, 0), size=(2, 7, 5), paint=frame),
        Box("Catch", (16, 63.5, 0), size=(6, 1, 6), paint=b.amber_cap()),
    ]
    for z, side in FACES:
        parts += [
            Box("Guide" + side, (16, 32, 9 * z), size=(4, 18, 5), paint=frame),
            Box("Plate" + side, (16, 32, 13 * z), size=(15, 18, 3), paint=b.metal(PEARL)),
            Box("Mark" + side, (16, 32, 15 * z), size=(12, 14, 1), paint=badge(), shading="fullbright"),
        ]
    parts += [bank(sign, tag) for sign, tag in BANKS]
    return Model(parts)


def ease(t, start, end):
    phase = min(1, max(0, (t - start) / (end - start)))
    return phase * phase * (3 - 2 * phase)


def lift(t, index):
    """Height of the head above the first row. The second bank locks a little later."""
    return 35 * ease(t, 34 + index * 7, 89 + index * 15)


def extension(t, index):
    """At rest the two trucks are nested in a single case."""
    return ease(t, 3 + index * 9, 27 + index * 9)


def truck_position(sign, offset):
    # Offset the sliding metal sleeves on each axis while the two halves overlap.
    return (-16 * sign * offset, (.35 if sign > 0 else 0) * offset, sign * .095 * min(1, 4 * offset))


def deployment(t):
    moves = {}
    for index, (sign, tag) in enumerate(BANKS):
        h = lift(t, index)
        moves["Truck" + tag] = truck_position(sign, 1 - extension(t, index))
        moves["Head" + tag] = (0, h - 35, 0)
        turn = ease(t, 85 + index * 10, 113 + index * 10)
        moves["Hinge" + tag] = quat("y", 90 * (1 - turn))
        for i in range(1, 8):
            moves["Glass" + tag + str(i)] = (0, min(0, h - 5 * i), 0)
        for i in range(4):
            for label, depth in (("Barrel", 7), ("Sleeve", 21), ("Rod", 35)):
                moves[label + tag + str(i)] = (0, min(0, h - depth), 0)
        for z, side in FACES:
            lag = 0 if z > 0 else 9
            latch = 1 - ease(t, 107 + lag, 130 + lag)
            for row in ("Low", "High"):
                for label in ("Port", "Flange"):
                    moves[label + tag + side + row] = (0, 0, -5.21 * z * latch)
        for row in ("Low", "High"):
            for label in ("Jack", "Cuff"):
                moves[label + tag + row] = (-4.84 * sign * (1 - ease(t, 106, 124)), 0, 0)

    # The centre column rises out of the opening between the banks.
    moves["Lift"] = (0, -10 * (1 - ease(t, 30, 65)), 0)
    moves["Stem"] = (0, -25.25 * (1 - ease(t, 36, 83)), 0)
    for label in ("Coupler", "Bridge"):
        moves[label] = (.16 * (1 - ease(t, 36, 88)), -33.96 * (1 - ease(t, 36, 88)), 0)
    for label in ("Bus", "Catch"):
        moves[label] = (0, -8.25 * (1 - ease(t, 112, 124)), 0)
    for z, side in FACES:
        lag = 0 if z > 0 else 9
        for label in ("Guide", "Plate", "Mark"):
            moves[label + side] = (.16 * (1 - ease(t, 111 + lag, 125 + lag)),
                                   -19.65 * (1 - ease(t, 44, 90)),
                                   -3.98 * z * (1 - ease(t, 92.25 + lag, 125 + lag)))
    return moves


def opening_lights(model):
    shown = {"Bus": [(0, False), (112, True)], "Catch": [(0, False), (112, True)]}
    for box, _, _ in model._boxes():
        name = box.name
        if name.startswith(("Truck", "Glass", "Charge", "Flange", "Port", "Jack", "Cuff")):
            continue
        if name in ("Chassis", "Plinth", "Lift", "Stem", "Coupler", "Bridge"):
            shown[name] = [(0, False), (30 if name == "Bridge" else 13, True)]
        elif name.startswith(("Guide", "Mark", "Plate")):
            shown[name] = [(0, False), (29, True)]
        elif name.rstrip("0123").endswith("R"):
            shown[name] = [(0, False), (6, True)]
    for index, (_, tag) in enumerate(BANKS):
        if index:
            shown["GlassR0"] = [(0, False), (6, True)]
        for i in range(8):
            if i:
                # Each row follows the rising head only after it clears the preceding row.
                start = next(t for t in range(UNFOLD_FRAMES) if lift(t, index) > (i - 1) * 5)
                shown["Glass" + tag + str(i)] = [(0, False), (start, True)]
            t = 138 + 3 * i + index
            shown["Charge" + tag + str(i)] = [(0, False), (t, True), (t + 4, False),
                                                (167, True), (171, False), (175, True), (179, False)]
        for row in ("Low", "High"):
            for side in ("F", "B"):
                for label in ("Port", "Flange"):
                    shown[label + tag + side + row] = [(0, False), (107, True)]
            for label in ("Jack", "Cuff"):
                shown[label + tag + row] = [(0, False), (106, True)]
    return shown


def fit_model(source=None):
    """The four placed parts surround two compressed trucks that meet under their lids."""
    source = source or battery()
    parts = []
    for label, x, y, factory in (("Control", 0, 0, controller), ("Frame", 32, 0, b.frame_model),
                                 ("CellL", 0, 32, cell_model), ("CellR", 32, 32, cell_model)):
        group = factory()
        for box, _, _ in group._boxes():
            box.name = label + "_" + box.name
            box.faces = BOX_FACES
        parts.append(Node(label, (x, y, 0), children=group.nodes))
    for sign, tag in BANKS:
        truck = deepcopy(source.find("Truck" + tag))
        truck.children = [n for n in truck.children if not n.name.startswith(
            ("Charge", "Glass", "Port", "Flange", "Cuff", "Jack", "Rod", "Sleeve")) or n.name == "Glass" + tag + "0"]
        parts.append(truck)
    return Model(parts)


def fitting(t):
    moves = {}
    fold = 90 * ease(t, 9, 35)
    radians = math.radians(fold)
    rails = -18 * (1 - math.cos(radians))
    # Four corner rods pivot about their lower brass shoes.
    for i, (x, z) in enumerate(b.CORNERS):
        slide = ease(t, 9, 17)
        corner = (-x * 10 * math.sin(radians), rails / 1.8 + .15 * x * slide, -z * (.35 + .15 * x) * slide)
        moves[f"Frame_Post_{i}"] = corner + quat("z", x * fold)
        moves[f"Frame_Cap_{i}_1"] = (0, rails, 0)
        moves[f"Control_Pin{i}"] = (0, -12 * ease(t, 3, 27), 0)
    for side in "NESW":
        moves[f"Frame_Rail_{side}_1"] = (0, rails, 0)
        moves[f"Frame_Plate_{side}"] = (.25 * ease(t, 10, 32), -7 * ease(t, 10, 32), 0)
    for name in ("Rim", "Deck"):
        moves["Control_" + name] = (.26, -12 * ease(t, 3, 27), -.25)
    moves["Control_Case"] = (0, -.23 * ease(t, 2, 10), 0)
    for name in ("Trim", "Screen"):
        moves["Control_" + name] = (0, 0, -3.2 * ease(t, 0, 11))
    for index, (sign, tag) in enumerate(BANKS):
        slide = ease(t, 45 + index * 4, 71 + index * 4)
        dx = -16 * sign * slide
        down = (rails - 14 * ease(t, 34, 56)) if index else (
            -12 * ease(t, 3, 27) - 20 * ease(t, 24, 46))
        shift = ease(t, 1, 16)
        moves["Cell" + tag] = (dx - sign * .23 * shift, down, .25 * shift)
        for side in ("L", "R"):
            for label in ("Stud", "Terminal"):
                moves["Cell" + tag + "_" + label + side] = (0, -7 * ease(t, 1 + 6 * index, 12 + 6 * index), 0)
        x, y, z = truck_position(sign, slide)
        moves["Truck" + tag] = (x - .42 * sign * (1 - slide), y + (.35 + .15 * sign) * (1 - slide),
                                 sign * .095)
        moves["Head" + tag] = (0, -30 - 5 * ease(t, 36 + 10 * index, 46 + 10 * index), 0)
        moves["Hinge" + tag] = quat("y", 55 + 35 * ease(t, 65, 85))
        for i in range(4):
            moves["Barrel" + tag + str(i)] = (0, -7, 0)
    return moves


def fit_visibility(model):
    shown = {}
    for box, _, _ in model._boxes():
        name = box.name
        if name.startswith(("Control_", "Frame_")):
            shown[name] = [(0, True), (36 if name.startswith("Control_") else 42, False)]
        elif name.startswith("Cell"):
            shown[name] = [(0, True), (46 if name.startswith("CellL") else 56, False)]
        else:
            right = name.rstrip("0123").endswith("R")
            start = 38 if name.startswith(("Tray", "Rim", "Clip", "Cap", "Bearing", "Blade", "Contact",
                                           "Bolt", "Terminal", "Gem")) else 26
            shown[name] = [(0, False), (start + (10 if right else 0), True)]
            if right:
                shown[name].append((75, False))
    return shown


def animation(model, sample, visibility, frames):
    """Key only the moving portions of a rigid track. Keep one stationary key on either end."""
    tracks = {}
    names = {n.name for n, _, _ in model._walk()}
    for time in range(0, frames + 1, 2):
        for name, delta in sample(time).items():
            assert name in names, name
            track = tracks.setdefault(name, anim._track())
            if len(delta) in (3, 7):
                track["position"].append(anim._offset(time, delta[:3]))
            if len(delta) in (4, 7):
                key = {"time": time, "delta": dict(zip("xyzw", delta[-4:])), "interpolationType": "linear"}
                track["orientation"].append(key)
    for track in tracks.values():
        for channel in ("position", "orientation"):
            keys = track[channel]
            track[channel] = [v for i, v in enumerate(keys) if i in (0, len(keys) - 1)
                              or keys[i - 1]["delta"] != v["delta"] or v["delta"] != keys[i + 1]["delta"]]
    for name, keys in visibility(model).items():
        tracks.setdefault(name, anim._track())["shapeVisible"] = anim._seen(keys, frames)
    return {"formatVersion": 1, "duration": frames, "holdLastKeyframe": True, "nodeAnimations": tracks}


def build_large_battery():
    """Build the block and all charge levels without changing any other generators' seeds."""
    seed = b._made[0]
    try:
        b._made[0] = 25200
        return _build()
    finally:
        b._made[0] = seed


def _build():
    def write(label, model):
        model.pack()
        assert len(list(model._walk())) <= 143
        b.write_report(label, model, px.CIRCUITRY)
        b.write_small_json(OUT / (label + ".blockymodel"), model.to_json())
        save_png(model.texture, OUT / (label + ".png"))

    write(NAME + "_Base", controller())
    complete_model = battery()
    write(NAME, complete_model)
    held = b.held_item(b.CIRCUITRY, ITEM, complete_model, miniature=True)
    icon = b.render_icon(complete_model, yaw=30, pitch=17, margin=.055)
    save_png(icon, b.CIRCUITRY / "Common" / "Icons" / "ItemsGenerated" / (ITEM + ".png"))

    states = {}

    def state(key, mesh, model, clip, filename):
        b.save_animation(filename, model, clip)
        states[key] = {"CustomModel": BASE + mesh + ".blockymodel",
                       "CustomModelTexture": [{"Texture": BASE + mesh + ".png", "Weight": 1}],
                       "CustomModelAnimation": BASE + filename + ".blockyanim", "Looping": False}

    fit = fit_model(complete_model)
    data = animation(fit, fitting, fit_visibility, FIT_FRAMES)
    for box, _, _ in fit._boxes():
        # This model contains the four moving parts and their compressed replacements.
        box.fleeting = True
        box.hidden = not data["nodeAnimations"][box.name]["shapeVisible"][0]["delta"]
    write(NAME + "_Fit", fit)
    state("Fit", NAME + "_Fit", fit, data, NAME + "_Fit")
    unfold = animation(complete_model, deployment, opening_lights, UNFOLD_FRAMES)
    state("Unfold", NAME, complete_model, unfold, NAME + "_Unfold")
    for level in range(9):
        lamps = {f"Charge{tag}{i}": i < level for _, tag in BANKS for i in range(8)}
        state(f"Charge_{level}" if level else "Built", NAME, complete_model, anim.visibility(lamps),
              NAME + f"_Charge_{level}")
    return held, states


if __name__ == "__main__":
    build_large_battery()
