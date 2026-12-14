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
UNFOLD_FRAMES = 180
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


def pose(t, fitting=False):
    """One position of the lift. Every strut terminates at its pin, even as the stance widens."""
    if fitting:
        height = 58 - 20 * ease(t, 20, 132) + ease(t, 134, 170)
        spread = 4 * (ease(t, 0, 34) - 1)
    else:
        height = PARKED + (RAISED - PARKED) * ease(t, 12, 120)
        spread = 0
    delta = height - RAISED
    moves = {"Deck": (0, delta, 0)}
    run, rise = 25 + spread, height - 24
    angle = math.degrees(math.atan2(rise, run))
    length = math.hypot(run, rise)
    for sign, side in SIDES:
        delay = 10 if sign > 0 else 0
        if fitting:
            fold = ANGLE * ease(t, 44 + delay, 153 + delay)
        else:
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


def movement(frames, fitting=False, reverse=False):
    tracks = {}
    for frame in range(0, frames + 1, 3):
        for name, delta in pose(frames - frame if reverse else frame, fitting).items():
            track = tracks.setdefault(name, anim._track())
            if len(delta) == 3:
                track["position"].append(anim._offset(frame, delta))
            else:
                key = {"time": frame, "delta": dict(zip("xyzw", delta)), "interpolationType": "linear"}
                track["orientation"].append(key)
    if fitting:
        # The two drives wake first. The amber shoe lights follow their own hinge.
        starts = {"LightN": 7, "LightS": 7, "StatusLN": 24, "StatusLS": 24, "StatusRN": 34, "StatusRS": 34}
        for name, start in starts.items():
            blink = [(0, False), (start, True), (start + 9, False), (start + 15, True),
                     (149, False), (157, True), (166, False), (172, True)]
            tracks[name] = anim._track(visible=anim._seen(blink, frames))
    return {"formatVersion": 1, "duration": frames, "holdLastKeyframe": True, "nodeAnimations": tracks}


def build_array():
    """Write the assembled machine and return the five block state definitions."""
    off = array(False)
    off.pack()
    checks = [pose(t, True) for t in range(0, UNFOLD_FRAMES + 1, 6)]
    checks += [pose(t) for t in range(0, TRAVEL_FRAMES + 1, 6)]
    b.write_report(NAME, off, px.CIRCUITRY, checks)
    b.write_small_json(OUT / f"{NAME}.blockymodel", off.to_json())
    save_png(off.texture, OUT / f"{NAME}.png")

    for suffix, lit in (("On", True), ("Unfold", False)):
        variant = array(lit, fitting=not lit)
        variant.pack()
        assert variant.to_json() == off.to_json()
        b.write_report(NAME + "_" + suffix, variant, px.CIRCUITRY)
        save_png(variant.texture, OUT / f"{NAME}_{suffix}.png")

    parked = array(False)
    set_pose(parked, pose(0))
    parked.pack()
    assert (parked.texture == off.texture).all()
    b.write_report(NAME + "_Built", parked, px.CIRCUITRY)
    b.write_small_json(OUT / f"{NAME}_Built.blockymodel", parked.to_json())

    animations = {"Unfold": movement(UNFOLD_FRAMES, fitting=True),
                  "Opening": movement(TRAVEL_FRAMES), "Closing": movement(TRAVEL_FRAMES, reverse=True)}
    states = {}
    for state in ("Unfold", "Built", "Opening", "On", "Closing"):
        mesh = NAME + "_Built" if state == "Built" else NAME
        skin = NAME + "_" + state if state in ("On", "Unfold") else NAME
        look = {"CustomModel": BASE + mesh + ".blockymodel",
                "CustomModelTexture": [{"Texture": BASE + skin + ".png", "Weight": 1}]}
        if state in animations:
            name = NAME + "_" + state
            b.save_animation(name, off, animations[state])
            look.update(CustomModelAnimation=BASE + name + ".blockyanim", Looping=False)
        states[state] = look
    return states


if __name__ == "__main__":
    build_array()
