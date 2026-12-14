"""Generate the assembled solar array with python tools/art/solar_array.py."""

import math

import build as b
import power
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, Node, quat, save_png
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL

BASE = "Blocks/Infinite/Circuitry/"
NAME = "Solar_Array"
OUT = b.CIRCUITRY / "Common" / BASE
FIT_FRAMES = 96
UNFOLD_FRAMES = 144
TRAVEL_FRAMES = 120
PARKED, RAISED = 39, 57
ANGLE = 76
STRUT_LENGTH = math.hypot(25, RAISED - 24)
STRUT_ANGLE = math.degrees(math.atan2(RAISED - 24, 25))
SIDES = ((-1, "L"), (1, "R"))
ENDS = ((-1, "N"), (1, "S"))


@b.painter
def solar_glass(face, w, h, seed, lit, half):
    """Keep the same cell pitch on the two folding halves and the fixed centre."""
    glass = power.wafers(lit)("top", 31, 31)
    if half:
        glass = glass[:, :15] if half < 0 else glass[:, -15:]
        glass[:, -1 if half < 0 else 0, :3] = FRAME(2)
    return glass


@b.painter
def backing(face, w, h, seed):
    """Inset bracing and rivets on the back of each panel."""
    img = px.fill(w, h, FRAME, 1)
    px.border(img, PEARL, 0, 0, w - 1, h - 1, 3, 2, 1, 1)
    px.border(img, DEEP_TEAL, 2, 2, w - 3, h - 3, 3, 2, 1, 1)
    for y in (4, 14, 24):
        px.rect(img, FRAME, 3, 1, y, w - 2, y + 2)
        px.rect(img, FRAME, 4, 1, y, w - 2, y)
        for x in (3, w - 5):
            px.rect(img, FRAME, 0, x, y, x + 1, y + 1)
    return img


@b.painter
def trim(face, w, h, seed, lit):
    img = px.fill(w, h, PEARL, 2)
    px.rect(img, FRAME, 1, 0, h - 1, w - 1, h - 1)
    for edge in (img, img[:, ::-1]):
        px.rect(edge, AMBER, 2, 0, 0, 1, h - 1)
        px.put(edge, AMBER, 4, 0, 0)
    px.rect(img, EMERALD if lit else DEEP_TEAL, 2, w // 2 - 2, 0, w // 2 + 2, 0)
    return img


def deck(lit):
    frame, back = trim(lit), backing()
    glass = {i: {"top": solar_glass(lit, i), "bottom": back, "*": frame} for i in (-1, 0, 1)}

    def strip(x, y, half):
        return [Box("Panel", (x, y, z), size=(15 if half else 31, 3, 31), paint=glass[half])
                for z in (-31, 0, 31)]

    # Each hinge sits at the meeting plane of its leaves. The second folds in the
    # opposite direction, around the underside, so the metal backs clear each other.
    parts = strip(0, -1.5, 0)
    parts.append(Box("Keel", (0, -4.5, 0), size=(10, 3, 90), paint=b.metal(DEEP_TEAL)))
    for sign, tag in SIDES:
        leaf = strip(sign * 7.75, -1.5, -sign)
        leaf.append(Node("Tip" + tag, (sign * 15.5, -3, 0),
                         children=strip(sign * 7.75, 1.5, sign)))
        for end, _ in ENDS:
            parts.append(Box("RootPin", (sign * 16, 0, end * 47), size=(5, 5, 1), paint=b.amber_cap()))
            leaf.append(Box("Pin", (sign * 15.5, -3, end * 47), size=(5, 5, 1), paint=b.amber_cap()))
        parts.append(Node("Wing" + tag, (sign * 16, 0, 0), children=leaf))
    for end, _ in ENDS:
        z = end * 31
        parts += [
            Box("Saddle", (0, -7, z), size=(24, 2, 14), paint=b.metal(PEARL)),
            Box("Beam", (0, -9, z), size=(12, 2, 8), paint=b.metal(DEEP_TEAL)),
            Box("Ram", (0, -18, z), size=(8, 16, 8), paint=b.metal(PEARL)),
        ]
        for sign, _ in SIDES:
            parts.append(Box("Fork", (9 * sign, -10, z), size=(6, 4, 7), paint=b.metal(FRAME)))
            parts.append(Box("Trunnion", (9 * sign, -10, z + end * 4), size=(4, 4, 1), paint=b.amber_cap()))
    return Node("Deck", (0, RAISED, 0), children=parts)


def foot(sign, tag, end, lamp):
    # Keep all the steelwork at |Z| >= 16. The two cable bays remain open.
    pieces = [
        Box("Shoe", (0, 2, 0), size=(22, 4, 26), paint=b.metal(FRAME)),
        Box("Plinth", (0, 6, 0), size=(20, 4, 22), paint=b.metal(PEARL)),
        Box("Lock", (0, 9, 0), size=(16, 2, 16), paint=b.metal(DEEP_TEAL)),
        Box("Status" + tag, (0, 6, 11.5 * end), size=(10, 2, 1), paint=lamp, shading="fullbright"),
        Box("Pivot", (0, 14, 0), size=(11, 8, 10), paint=b.metal(FRAME)),
    ]
    for side in (-1, 1):
        pieces.append(Box("Ear", (0, 14, side * 6), size=(10, 8, 2), paint=b.metal(PEARL)))
        pieces.append(Box("Bolt", (0, 14, side * 8), size=(6, 6, 2), paint=b.amber_cap()))
    # An outer cylinder and a chrome ram. Ram travel follows the actual diagonal.
    piston = [
        Box("Cylinder", (-11 * sign, 0, 0), size=(22, 6, 6), paint=b.metal(PEARL)),
        Box("Collar", (-21 * sign, 0, 0), size=(4, 7, 7), paint=b.metal(DEEP_TEAL)),
        Box("Cuff", (-23.5 * sign, 0, 0), size=(1, 7, 7), paint=b.metal(AMBER)),
        Box("Rod" + tag, ((10.5 - STRUT_LENGTH) * sign, 0, 0), size=(21, 3, 3), paint=b.metal(PEARL, 1)),
    ]
    elbow = Node("Elbow", rot=quat("z", -sign * STRUT_ANGLE), children=piston)
    pieces.append(Node("Strut" + tag, (0, 14, 0), children=[elbow]))
    return Node("Foot" + tag, (sign * 34, 0, end * 31), children=pieces)


def array(lit, fitting=False):
    seed = b._made[0]
    b._made[0] = 20400
    lamp = b.shell(AMBER if fitting else EMERALD if lit else DEEP_TEAL, 2)
    socket = b.socket_face()
    parts = [
        Box("Jack", (0, 1, 0), size=(12, 2, 12), paint=socket),
        Box("Base", (0, 4, 0), size=(28, 4, 28), paint=b.metal(FRAME)),
        Box("Controller", (0, 16, 0), size=(24, 20, 24),
            paint={**b.metal(PEARL), "*": b.pearl_wall(b.MODEL, 6, 26, seams=(5, 14), screws=(2, 17))}),
        Box("Gasket", (0, 27, 0), size=(26, 2, 26), paint=b.metal(DEEP_TEAL)),
        Box("Crown", (0, 29, 0), size=(28, 2, 28), paint=b.metal(FRAME)),
        Box("Core", (0, 30.5, 0), size=(12, 1, 12), paint=lamp, shading="fullbright"),
    ]
    for sign, _ in SIDES:
        parts += [
            Box("Port", (13 * sign, 16, 0), size=(2, 16, 16), paint=b.metal(DEEP_TEAL)),
            Box("Plug", (15 * sign, 16, 0), size=(2, 10, 10), paint=socket),
        ]
    for end, tag in ENDS:
        z = end * 31
        parts += [
            Box("Conduit", (0, 15, end * 16), size=(14, 10, 8), paint=b.metal(DEEP_TEAL)),
            Box("Anchor", (0, 2, z), size=(24, 4, 24), paint=b.metal(FRAME)),
            Box("Piston", (0, 12.5, z), size=(20, 17, 22),
                paint={**b.metal(PEARL), "*": b.pearl_wall(b.MODEL, 4, 21, seams=(4, 12), screws=(1, 14))}),
            Box("Seal", (0, 22, z), size=(22, 2, 23), paint=b.metal(FRAME)),
            Box("Light" + tag, (0, 12, end * 42.5), size=(12, 3, 1), paint=lamp, shading="fullbright"),
            Node("Sleeve" + tag, (0, 0, z), children=[
                Box("Barrel", (0, 25.5, 0), size=(14, 15, 14), paint=b.metal(DEEP_TEAL)),
                Box("Lip", (0, 34, 0), size=(16, 2, 16), paint=b.metal(FRAME)),
            ]),
        ]
        for sign, side in SIDES:
            parts.append(Box("Brace", (18.5 * sign, 6, z), size=(17, 3, 12), paint=b.metal(FRAME)))
            parts.append(foot(sign, side + tag, end, lamp))
    parts.append(deck(lit))
    b._made[0] = seed
    return Model(parts)


def ease(t, start, end):
    p = min(1, max(0, (t - start) / (end - start)))
    return p * p * (3 - 2 * p)


def pose(t):
    """One position of the lift. Every strut terminates at its pin, even as the stance widens."""
    height = PARKED + (RAISED - PARKED) * ease(t, 12, 120)
    spread = 0
    delta = height - RAISED
    moves = {"Deck": (0, delta, 0)}
    run, rise = 25 + spread, height - 24
    angle = math.degrees(math.atan2(rise, run))
    length = math.hypot(run, rise)
    for sign, side in SIDES:
        fold = ANGLE * (1 - ease(t, 0, 108))
        moves["Wing" + side] = quat("z", sign * fold)
        moves["Tip" + side] = quat("z", -sign * 2 * fold)
        for _, end in ENDS:
            tag = side + end
            moves["Sleeve" + end] = (0, delta / 2, 0)
            moves["Foot" + tag] = (sign * spread, 0, 0)
            moves["Strut" + tag] = quat("z", sign * (STRUT_ANGLE - angle))
            moves["Rod" + tag] = (sign * (STRUT_LENGTH - length), 0, 0)
    return moves


def set_pose(model, moves):
    for key, delta in moves.items():
        part = model.find(key)
        if len(delta) == 3:
            part.pos = tuple(a + b for a, b in zip(part.pos, delta))
        else:
            part.rot = delta


def movement(frames, reverse=False):
    tracks = {}
    for frame in range(0, frames + 1, 3):
        for name, delta in pose(frames - frame if reverse else frame).items():
            track = tracks.setdefault(name, anim._track())
            if len(delta) == 3:
                track["position"].append(anim._offset(frame, delta))
            else:
                key = {"time": frame, "delta": dict(zip("xyzw", delta)), "interpolationType": "linear"}
                track["orientation"].append(key)
    return {"formatVersion": 1, "duration": frames, "holdLastKeyframe": True, "nodeAnimations": tracks}



STOWED = 26
ROWS = ((-1, "N"), (0, "M"), (1, "S"))
REST = (0, 0, 0)


def stowage(rise):
    """The folded spine is three tiles long. Its top and plugs travel under the glass."""
    moves = {"Controller": (0, -3.75 * rise, 0), "Gasket": (0, -7 * rise, 0),
             "Crown": (0, -7 * rise, 0), "Core": (0, -9 * rise, 0)}
    for sign, side in SIDES:
        moves["Port" + side] = (-sign * .15 * rise, -2 * rise, 0)
    return moves


def assembly_body():
    """Common case and hydraulic supports. These appear in both halves of the assembly."""
    model = array(False, fitting=True)
    for sign, side in SIDES:
        for name in ("Port", "Plug"):
            next(n for n in model.nodes if n.name == name and n.pos[0] * sign > 0).name += side
    for end, tag in ENDS:
        for name in ("Conduit", "Anchor", "Piston", "Seal"):
            next(n for n in model.nodes if n.name == name and n.pos[2] * end > 0).name += tag
        for sign, side in SIDES:
            next(n for n in model.nodes if n.name == "Brace" and n.pos[2] * end > 0
                 and n.pos[0] * sign > 0).name += side + tag
            model.nodes.append(Box("Door" + side + tag, (14 * sign, 12, end * 31),
                                   size=(2, 15, 21), paint=b.metal(PEARL)))
        model.nodes.append(Box("Apron" + tag, (0, 12, end * 45), size=(19, 15, 2),
                               paint={"*": b.vent_panel()}))
    return model


@b.painter
def beam(face, w, h, seed, upper):
    """The ends of a frame rail carry its two brass corners."""
    if w < 12:
        return b.amber_cap()(face, w, h)
    img = b.metal(PEARL if upper else FRAME)["*"](face, w, h)
    cap = b.amber_cap()(face, 6, h)
    img[:, :6] = cap
    img[:, -6:] = cap
    return img


@b.painter
def rack_leg(face, w, h, seed):
    img = px.fill(w, h, PEARL, 2)
    px.rect(img, PEARL, 0, w - 1, 0, w - 1, h - 1)
    if h > 10:
        px.rect(img, AMBER, 2, 0, 0, w - 1, 3)
        px.rect(img, AMBER, 4, 0, 0, w - 1, 0)
        px.rect(img, DEEP_TEAL, 1, 0, h - 5, w - 1, h - 1)
    return img


def fit_model():
    """The actual blueprint at placement. Fold the outriggers onto a narrow service case."""
    model = assembly_body()
    model.nodes = [n for n in model.nodes if isinstance(n, Box)
                   and not n.name.startswith(("Brace", "Light", "Core"))]
    graphite = b.metal(FRAME)
    controls = [Box("Turntable", (0, 24, 0), size=(31, 2, 31), paint=b.metal(PEARL)),
                Box("Hub", (0, 13, 0), size=(18, 14, 18), paint=b.metal(DEEP_TEAL)),
                Box("Cell", (0, 25.5, 0), size=(31, 1, 31), paint={"*": b.plain(FRAME), "top": power.wafers(False)}),
                Box("Ring", (0, 21.5, 0), size=(27, 3, 27), paint=graphite)]
    for sign, side in SIDES:
        controls.append(Box("Pedestal" + side, (8 * sign, 13, 8 * sign), size=(4, 13, 4), paint=b.metal(PEARL)))
    model.nodes += controls
    for end, tag in ENDS:
        z = end * 32
        shell = b.cylinder_paints()
        model.nodes += [
            Box("Socket" + tag, (0, 10.5, z), size=(18, 15, 18), paint=shell["barrel"]),
            Box("Gland" + tag, (0, 19, z), size=(12, 2, 12), paint=shell["gland"]),
            Box("Stem" + tag, (0, 20, z), size=(6, 12, 6), paint=b.metal(PEARL)),
            Box("Head" + tag, (0, 29, z), size=(14, 6, 14), paint=shell["head"]),
        ]
        for sign, side in SIDES:
            key = side + tag
            rails = []
            for factor, letter in ENDS:
                for high, level in enumerate(("Bottom", "Top")):
                    rails.append(Box(level + letter + key, (0, 3 + 26 * high, factor * 13),
                                     size=(32, 6, 6), paint=beam(high)))
                rails.append(Box("Post" + letter + key, (sign * 13, 16, factor * 13),
                                 size=(4, 20, 4), paint=graphite))
            rails += [Box("Cross" + key, (sign * 13, 29, 0), size=(4, 4, 20), paint=b.metal(PEARL)),
                      Box("Plate" + key, (sign * 12, 13.5, 0), size=(2, 9, 22), paint=b.metal(DEEP_TEAL))]
            model.nodes.append(Node("Frame" + key, (32 * sign, 0, z), children=rails))

    glass = {i: {"top": solar_glass(False, i), "bottom": backing(), "*": trim(False)} for i in (-1, 0, 1)}
    for row, tag in ROWS:
        model.nodes.append(Box("Lift" + tag, (0, 25.5, row * 31), size=(11, 13, 11), paint=b.metal(PEARL)))
        if row:
            for sign, side in SIDES:
                model.nodes.append(Box("RootPin" + side + tag, (sign * 16, STOWED, row * 47),
                                       size=(5, 5, 1), paint=b.amber_cap()))
        tiles = [Box("Centre" + tag, (0, -1.5, 0), size=(31, 3, 31), paint=glass[0])]
        for sign, side in SIDES:
            key = side + tag
            outer = Box("Outer" + key, (sign * 7.75, 1.5, 0), size=(15, 3, 31), paint=glass[sign])
            hinge = Node("Joint" + key, (sign * 15.5, -3, 0), children=[outer])
            inner = Box("Inner" + key, (sign * 7.75, -1.5, 0), size=(15, 3, 31), paint=glass[-sign])
            tiles.append(Node("Fold" + key, (16 * sign, 0, 0), children=[inner, hinge]))
            # Two opposing pivots for each rack swing its posts flat onto the base.
            legs = [Box("Leg" + key + lane, (32 * x + sign * 10, 10.5, 0), size=(4, 21, 4), paint=rack_leg())
                    for x, lane in ROWS]
            model.nodes.append(Node("Rack" + key, (0, 34, 32 * row - sign * 9.75), children=legs))
        model.nodes.append(Node("Bank" + tag, (0, 58, 32 * row), children=tiles))
        for x, lane in ROWS:
            model.nodes.append(Box("Rail" + tag + lane, (32 * x, 33, 32 * row), size=(27, 2, 27), paint=graphite))
    return model


def fit_pose(t):
    """Lower the glass on its own trestles, then fold each pair of leaves onto the centre tile."""
    moves = {key: delta for key, delta in stowage(1).items() if key != "Core"}
    sink = ease(t, 5, 28)
    for name in ("Cell", "Turntable", "Ring"):
        moves[name] = (0, -13 * sink, 0)
    for row, tag in ROWS:
        lag = (row + 1) * 6
        angle = 90 * ease(t, lag, lag + 12)
        height = 37 + 21 * math.cos(math.radians(angle)) + 2 * math.sin(math.radians(angle))
        lower = ease(t, 63 + lag / 2, 83 + lag / 2)
        height += .25 - 13.25 * lower
        moves["Lift" + tag] = (0, -13 * lower - (7 if not row else 0) * (1 - ease(t, 0, 14)), 0)
        moves["Bank" + tag] = (0, height - 58, -row * ease(t, 25, 45))
        for sign, side in SIDES:
            key = side + tag
            fold = 180 * ease(t, 20 + lag, 58 + lag)
            moves["Fold" + key] = quat("z", sign * fold)
            moves["Joint" + key] = quat("z", -sign * fold)
            moves["Rack" + key] = (0, .25 - 13.25 * lower, 0) + quat("x", sign * angle)
        gather = ease(t, 22 + lag, 52 + lag)
        for x, lane in ROWS:
            dx = -x * 32 * gather
            for sign, side in SIDES:
                moves["Leg" + side + tag + lane] = (dx, .45 * x * gather, sign * abs(x) * (.085 + x * .035) * gather)
            seat = .042 * (1 + x) * ease(t, 12 + lag, 22 + lag) - 13.36 * lower
            moves["Rail" + tag + lane] = (dx, seat, .27 * x * gather)

    for end, tag in ENDS:
        lag = 4 if end > 0 else 0
        for name in ("Head", "Stem"):
            moves[name + tag] = (0, -13 * ease(t, 10 + lag, 32 + lag), 0)
        for sign, side in SIDES:
            key = side + tag
            travel = ease(t, 20 + lag, 46 + lag)
            angle = 90 * ease(t, 10 + lag, 34 + lag)
            r = math.radians(angle)
            post = (-10 * sign * math.sin(r), 10 * (math.cos(r) - 1), 0)
            for factor, label in ENDS:
                tuck = -factor * (.5 + sign * .25) * travel
                moves["Post" + label + key] = (*post[:2], tuck) + quat("z", angle * sign)
                moves["Top" + label + key] = (0, post[1] * 1.8, tuck)
                moves["Bottom" + label + key] = (0, 0, tuck)
            moves["Cross" + key] = (0, post[1] * 1.8, 0)
            moves["Plate" + key] = (-sign * 3 * sink, -7 * sink, 0)
            moves["RootPin" + key] = (-5 * sign * (1 - ease(t, 82, 94)), 0, -.75 * end * (1 - ease(t, 82, 94)))
            moves["Frame" + key] = (-sign * 32 * travel, (.35 + sign * .2) * travel, 0)
            moves["Door" + key] = (-6 * sign * (1 - ease(t, 31, 50)), 0, 0)
        moves["Apron" + tag] = (0, 0, -6 * end * (1 - ease(t, 31, 50)))
        moves["Seal" + tag] = (.25, 0, 0)
    return moves


def fit_visibility(model):
    visible = {}
    for box, _, _ in model._boxes():
        key = box.name
        if key.startswith(("Post", "Plate", "Top", "Cross", "Bottom")):
            stop = 46 if key.endswith("N") else 50
            visible[key] = [(0, True), (stop, False)]
        elif key.startswith(("Stem", "Head", "Socket", "Gland")):
            visible[key] = [(0, True), (36 if key.endswith("S") else 32, False)]
        elif key in ("Cell", "Turntable", "Hub", "Ring", "PedestalL", "PedestalR"):
            visible[key] = [(0, True), (28, False)]
        elif key.startswith(("Rail", "Leg")):
            lag = 3 * "NMS".index(key[-2])
            stop = 52 + 2 * lag if key[-1] != "M" else 83 + lag
            visible[key] = [(0, True), (stop, False)]
        elif key.startswith("RootPin"):
            visible[key] = [(0, False), (82, True)]
        elif key.startswith("Lift"):
            visible[key] = [(0, True), (83 + 3 * "NMS".index(key[-1]), False)]
        elif key.startswith(("Door", "Apron", "Piston", "Seal")):
            visible[key] = [(0, False), (27, True)]
        elif key in ("Controller", "Crown", "Gasket", "ConduitN", "ConduitS"):
            visible[key] = [(0, False), (22, True)]
    return visible


def unfold_model():
    """Give the moving pins and nested arms independent tracks during assembly only."""
    model = assembly_body()
    for sign, side in SIDES:
        for end, tag in ENDS:
            for p in model.find("Wing" + side).children:
                if p.name == "Pin" and p.pos[2] * end > 0:
                    p.name += side + tag
            for p in model.find("Deck").children:
                if p.name == "RootPin" and p.pos[2] * end > 0 and p.pos[0] * sign > 0:
                    p.name += side + tag
            foot = model.find("Foot" + side + tag)
            for n, _, _ in Model([foot])._boxes():
                if n.name in ("Ear", "Bolt"):
                    n.name += "I" if n.pos[2] < 0 else "O"
                if not n.name.startswith(("Status", "Rod")):
                    n.name += side + tag
    for p in model.find("Deck").children:
        if p.name == "Ram":
            p.name += "N" if p.pos[2] < 0 else "S"
    return model


def unfold_pose(t):
    """Slide the four shoes out of their doors, raise the rams and tip each bank to park."""
    lift = ease(t, 32, 84)
    height = STOWED + 16 * lift - 3 * ease(t, 101, 128)
    moves = stowage(1 - lift)
    moves["Deck"] = (0, height - RAISED, 0)
    for sign, side in SIDES:
        start = 61 if sign < 0 else 72
        fold = ease(t, start, start + 52)
        moves["Wing" + side] = quat("z", sign * (180 - (180 - ANGLE) * fold))
        moves["Tip" + side] = quat("z", -sign * (180 - (180 - 2 * ANGLE) * fold))
        for end, tag in ENDS:
            key = side + tag
            lag = 0 if end < 0 else 10
            open_door = ease(t, 0, 12.5)
            slide = ease(t, 4 + lag, 27 + lag)
            x = 34 * slide
            y = (.15 if sign < 0 else .35) * (1 - slide)
            moves["Door" + key] = (-6 * sign * open_door, 0, 0)
            moves["Apron" + tag] = (0, 0, -6 * end * open_door)
            moves["Foot" + key] = (sign * (x - 34), y, sign * .3 * (1 - lift))
            moves["Ram" + tag] = (0, .25 * (1 - lift), end * .25 * (1 - lift))
            moves["Seal" + tag] = (.25 * (1 - lift), 0, 0)
            moves["Brace" + key] = (sign * (x - 34) / 2, 0, 0)
            # The cylinders slide out horizontally before following their four attachment pins.
            run, rise = 25, height - 24
            angle = math.degrees(math.atan2(rise, run))
            length = math.hypot(run, rise)
            moves["Strut" + key] = quat("z", sign * (STRUT_ANGLE - angle))
            moves["Rod" + key] = (sign * (STRUT_LENGTH - length), 0, 0)
            moves["Sleeve" + tag] = (0, (height - RAISED) / 2, 0)
    return moves


def unfold_visibility(model):
    shown = {"Core": [(0, False), (79, True)]}
    for box, _, _ in model._boxes():
        key = box.name
        lag = 0 if key.endswith("N") else 10
        if key.startswith(("Apron", "Door")):
            shown[key] = [(0, True), (13, False)]
        elif key.startswith(("Ear", "Bolt", "Pivot", "Plinth", "Shoe", "Lock", "Brace")):
            shown[key] = [(0, False), (5 + lag, True)]
        elif key.startswith(("Cylinder", "Collar", "Cuff", "Rod")):
            shown[key] = [(0, False), (15 + lag, True)]
        elif key.startswith("Pin"):
            shown[key] = [(0, False), (76 if key[3] == "L" else 87, True)]
        elif key.startswith(("Status", "Light")):
            start = (9 if key.startswith("Light") else 24) + lag
            shown[key] = [(0, False), (start, True), (start + 7, False),
                          (130, True), (135, False), (140, True), (143, False)]
    return shown


def assembly_animation(model, sample, visibility, frames):
    """Sample rigid joints. Discard stationary keys between holds and drive sliding shutters."""
    tracks = {}
    for frame in range(frames + 1):
        # Sample the fast rotation of each trestle closely to keep it against the glass.
        if frame % 2 and (frames != FIT_FRAMES or frame > 24):
            continue
        for name, delta in sample(frame).items():
            track = tracks.setdefault(name, anim._track())
            if len(delta) in (3, 7):
                track["position"].append(anim._offset(frame, delta[:3]))
            if len(delta) in (4, 7):
                key = {"time": frame, "delta": dict(zip("xyzw", delta[-4:])), "interpolationType": "linear"}
                track["orientation"].append(key)
    for track in tracks.values():
        for channel in ("position", "orientation"):
            keys = track[channel]
            track[channel] = [v for i, v in enumerate(keys) if i in (0, len(keys) - 1)
                              or keys[i-1]["delta"] != v["delta"] or v["delta"] != keys[i+1]["delta"]]
    for name, blink in visibility(model).items():
        tracks.setdefault(name, anim._track())["shapeVisible"] = anim._seen(blink, frames)
        box = model.find(name)
        box.fleeting = True
        box.hidden = not blink[-1][1]
    return {"formatVersion": 1, "duration": frames, "holdLastKeyframe": True, "nodeAnimations": tracks}


def build_array():
    """Write the assembly, both directions of travel and the two matching rest poses."""
    seed = b._made[0]
    try:
        b._made[0] = 20500
        return _write_states()
    finally:
        b._made[0] = seed


def _write_states():
    states = {}

    def state(label, mesh, texture, animation=None):
        look = {"CustomModel": BASE + mesh + ".blockymodel",
                "CustomModelTexture": [{"Texture": BASE + texture + ".png", "Weight": 1}]}
        if animation:
            model, data = animation
            name = NAME + "_" + label
            b.save_animation(name, model, data)
            look.update(CustomModelAnimation=BASE + name + ".blockyanim", Looping=False)
        states[label] = look

    for label, make, sample, shown, duration in (
        ("Fit", fit_model, fit_pose, fit_visibility, FIT_FRAMES),
        ("Unfold", unfold_model, unfold_pose, unfold_visibility, UNFOLD_FRAMES),
    ):
        model = make()
        name = NAME + "_" + label
        data = assembly_animation(model, sample, shown, duration)
        model.pack()
        assert len(list(model._walk())) <= 143
        b.write_report(name, model, px.CIRCUITRY)
        b.write_small_json(OUT / f"{name}.blockymodel", model.to_json())
        save_png(model.texture, OUT / f"{name}.png")
        state(label, name, name, (model, data))

    off = array(False)
    off.pack()
    checks = [pose(t) for t in range(0, TRAVEL_FRAMES + 1, 6)]
    b.write_report(NAME, off, px.CIRCUITRY, checks)
    b.write_small_json(OUT / f"{NAME}.blockymodel", off.to_json())
    save_png(off.texture, OUT / f"{NAME}.png")

    lit = array(True)
    lit.pack()
    assert lit.to_json() == off.to_json()
    b.write_report(NAME + "_On", lit, px.CIRCUITRY)
    save_png(lit.texture, OUT / f"{NAME}_On.png")

    parked = array(False)
    set_pose(parked, pose(0))
    parked.pack()
    assert (parked.texture == off.texture).all()
    b.write_report(NAME + "_Built", parked, px.CIRCUITRY)
    b.write_small_json(OUT / f"{NAME}_Built.blockymodel", parked.to_json())

    state("Built", NAME + "_Built", NAME)
    state("Opening", NAME, NAME, (off, movement(TRAVEL_FRAMES)))
    state("On", NAME, NAME + "_On")
    state("Closing", NAME, NAME, (off, movement(TRAVEL_FRAMES, reverse=True)))
    return states


if __name__ == "__main__":
    build_array()
