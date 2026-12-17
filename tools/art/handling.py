"""Generate Kinetic item handling equipment with python tools/art/handling.py."""

import math

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL


COMMON = b.KINETIC / "Common"
SERVER = b.KINETIC / "Server/Item"
BASE = "Blocks/Infinite/Kinetic/Handling"

ARM = "Mechanical_Arm"
EJECTOR = "Weighted_Ejector"
HATCH = "Item_Hatch"
FILTER = "Item_Filter"
ATTRIBUTE = "Attribute_Filter"
WAND = "Routing_Wand"
TABLE = "Belt_Side_Table"
ARCH = "Inspection_Arch"
RACK = "Workshop_Rack"
DIRECTIONS = {"West": -90, "East": 90, "North": 180, "South": 0}
REACH = 60
SNAP = 24


def motion(poses, duration, spinning=()):
    """Encode turns and offsets from neutral poses. Each pivot has a single degree of freedom."""
    tracks = {}
    for name, first in poses[0].items():
        values = [pose[name] for pose in poses]
        times = range(len(poses))
        if all(v == first for v in values):
            continue
        if len(first) == 3:
            tracks[name] = anim._track(position=[anim._offset(t, v) for t, v in zip(times, values)])
        else:
            tracks[name] = anim._track(orientation=[
                {"time": t, "delta": dict(zip("xyzw", v)), "interpolationType": "linear"}
                for t, v in zip(times, values)])
    for name, axis, turns in spinning:
        tracks[name] = anim._track(orientation=anim._turning(axis, turns, duration))
    return {"formatVersion": 1, "duration": duration, "holdLastKeyframe": False, "nodeAnimations": tracks}


@b.painter
def lamp(face, w, h, seed, lit):
    ramp = TEAL if lit else GRAPHITE
    img = px.fill(w, h, ramp, 2 if lit else 1)
    px.raised(img, ramp, 0, 0, w - 1, h - 1)
    px.put(img, IVORY if lit else STEEL, 3 if lit else 0, 1, 1)
    return img


@b.painter
def fluted(face, w, h, seed, enamel):
    """Inset vertical grooves with a brass stud at each corner."""
    img = px.fill(w, h, enamel, 2)
    px.raised(img, enamel, 0, 0, w - 1, h - 1)
    for x in range(4, w - 4, 4):
        px.rect(img, enamel, 0, x, 2, x, h - 3)
        px.rect(img, enamel, 3, x + 1, 2, x + 1, h - 3)
    if w > 8 and h >= 6:
        for x in (1, w - 3):
            px.rivet(img, x, 2)
    return img


def raised_plate(name, width, depth, bottom, top, enamel):
    edge = sh.rounded(width, depth, (3, 1, 1))
    studs = [(sx * (width // 2 - 4), sz * (depth // 2 - 4)) for sx, sz in b.CORNERS]
    paint = {**b.metal(enamel), "top": b.enamel_top(enamel, b.Outline(edge), studs)}
    return sh.slab(name, edge, bottom, top, paint)


# The steel slide and brass piston nest inside each enamel cylinder. Give them independent
# travel along the member's own axis so even the long reaches use the original texel density.
def cylinder(name, colour, tilt):
    depth = 5 if name == "Upper" else 7
    parts = [
        Box(name + "Sleeve", (0, 8, 0), size=(8, 12, depth), paint=b.metal(colour)),
        Box(name + "Band", (0, 12.5, 0), size=(9, 2, depth + 1), paint=b.metal(BRASS)),
        Box(name + "Slide", (0, 7.75, 0), size=(5, 13, depth - 2), paint=b.metal(STEEL)),
        Box(name + "Piston", (0, 8.5, 0), size=(3, 14, 2), paint=b.metal(BRASS)),
    ]
    for side, sign in (("A", -1), ("B", 1)):
        parts.append(Box(name + "Runner" + side, (sign * 4.5, 8, 0), size=(1, 6, 3), paint=b.metal(COPPER)))
    return Node(name, children=[Node(name + "Incline", rot=quat("x", tilt), children=parts)])


def knuckle(name):
    """A red hinge with brass bearing caps and a dark axle opening on each side."""
    pivot = sh.standing(name, (0, 0, 0), "+X", sh.slab(name + "Case", sh.disc(9), -5, 5, b.metal(RED)))
    for side, start in (("A", -6), ("B", 5)):
        pivot.add(*sh.slab(name + "Cap" + side, sh.disc(7), start, start + 1, b.metal(BRASS)))
    pivot.add(Box(name + "Pin", size=(3, 13, 3), paint=b.metal(GRAPHITE)))
    return pivot


def gripper(lit):
    """Parallel jaws on a transverse slide, with inward-facing rubber pads."""
    parts = [
        Box("Wrist", (0, 0, -6.5), size=(11, 6, 6), paint=b.metal(RED)),
        Box("Crosshead", (0, 0, -1), size=(16, 5, 7), paint=b.metal(COBALT)),
        Box("Brace", (0, 2.5, -1), size=(12, 2, 8), paint=b.metal(BRASS)),
        Box("Sight", (0, 0, 3), size=(10, 4, 1), paint=b.metal(BRASS)),
        Box("Pilot", (0, 0, 4), size=(8, 2, 1), paint=lamp(lit), shading="fullbright"),
        Box("JawRail", (0, -3.5, 0), size=(15, 2, 4), paint=b.metal(STEEL)),
    ]
    for label, sign in (("Left", -1), ("Right", 1)):
        parts.append(Box(label + "Knob", (sign * 6, 0, -7.5), size=(1, 3, 3), paint=b.metal(BRASS)))
        parts.append(Node(label + "Jaw", (sign * 7, -4, 0), children=[
            Box(label + "Yoke", size=(4, 5, 6), paint=b.metal(RED)),
            Box(label + "Stud", (0, 0, 3.5), size=(2, 2, 1), paint=b.metal(BRASS)),
            Box(label + "Finger", (sign * .5, -5, 0), size=(3, 5, 5), paint=b.metal(BRASS)),
            Box(label + "Pad", (-sign * 2, -5.5, 0), size=(2, 4, 4), paint=b.metal(GRAPHITE)),
            Box(label + "Toe", (0, -8.5, 0), size=(4, 2, 5), paint=b.metal(BRASS)),
        ]))
    return parts


def linkage(frame, distance, height=0):
    """Resolve the elbow behind and above the midpoint between shoulder and wrist.

    Both cylinders extend equally. The wrist stays level behind the grip.
    The underside of the item is one block high at either end and arcs up twelve units.
    """
    t = 2 * min(frame, REACH - frame) / REACH
    s = max(0, (t - .2) / .8)
    reach = s * s * (3 - 2 * s)
    radius = 32 * distance * reach
    vertical = reach ** 1.4 if height < 0 else reach
    rise = 12 * math.sin(math.pi * t) ** 2 + 32 * height * vertical
    if height < 0:
        # Swing around the base before reaching below it. MechanicalArm uses the same path for the load.
        radius += (-38 if distance == 0 else 38) * (1 - distance / 5) * math.sin(math.pi * reach)
    y, z = 30 + rise, radius - 8
    span = math.hypot(y, z)
    bend = 6 + 14 * reach
    if height < 0:
        # Fold the elbow out at close range so neither telescopic section collapses into the hinge.
        fold = math.sin(math.pi * min(.5, 2 * reach))
        bend = math.sqrt(bend**2 + 240 * math.exp(-span**2 / 800) * fold**2)
    bow = bend / max(.00001, span)
    ey, ez = y / 2 + bow * z, z / 2 - bow * y
    lower = math.degrees(math.atan2(ez, ey))
    upper = math.degrees(math.atan2(z - ez, y - ey))
    return (0, ey, ez), (0, y, radius), lower, upper, math.hypot(ey, ez)


def arm_pose(frame, direction, distance, height=0):
    elbow0, hand0, lower0, upper0, rest = linkage(0, 1)
    elbow, hand, lower, upper, length = linkage(frame, distance, height)
    turn = min(1, min(frame, REACH - frame) / 6)
    yaw = direction * turn * turn * (3 - 2 * turn)
    extension = length - rest
    # Leave space for the corners of a square stack while the jaws turn around it.
    angle = math.radians(yaw)
    slack = 4 * (abs(math.cos(angle)) + abs(math.sin(angle)) - 1)
    jaw = max(0, slack, 2.5 - .5 * abs(abs(frame - REACH / 2) - 6))
    return {
        "Swivel": quat("y", yaw),
        "Lower": quat("x", lower - lower0),
        "Upper": quat("x", upper - upper0),
        "Elbow": (0, elbow[1] - elbow0[1], elbow[2] - elbow0[2]),
        "Palm": (0, hand[1] - hand0[1], hand[2]),
        "LeftJaw": (-jaw, 0, 0),
        "RightJaw": (jaw, 0, 0),
        "LowerSlide": (0, extension / 2, 0),
        "UpperSlide": (0, extension / 2, 0),
        "LowerPiston": (0, extension, 0),
        "UpperPiston": (0, extension, 0),
    }


def spectacles():
    """Folded copper arms and twin glass lenses follow the gripper through every pose."""
    parts = [Box("Bridge", (0, .5, 5.75), size=(4, 1, 1), paint=b.metal(COPPER))]
    for side, s in (("Left", -1), ("Right", 1)):
        parts.extend([
            Box(side + "Temple", (s * 8.5, .5, 1), size=(1, 2, 9), paint=b.metal(COPPER)),
            Box(side + "Rim", (s * 4.5, .5, 5), size=(7, 7, 2), paint=b.metal(BRASS)),
            Box(side + "Glass", (s * 4.5, .5, 6.5), size=(5, 5, 1), paint=b.metal(TEAL), shading="fullbright"),
            Box(side + "Glint", (s * 4.5 - 1, 1.5, 7.25), size=(2, 1, 1), paint=b.metal(IVORY), shading="fullbright"),
        ])
    return parts


def arm(lit=False, goggles=False):
    elbow, palm, lower, upper, _ = linkage(0, 1)
    # The 8-tooth pinions sit half a pitch apart on the exposed front of the saddle.
    parts = [
        *b.shaft_parts(0, 3, name="Input"),
        *sh.slab("Boot", sh.rounded(28, 22, (3, 1, 1)), 2, 4, b.metal(STEEL, 1)),
        *sh.slab("Lip", sh.rounded(28, 22), 4, 5, b.metal(BRASS)),
        *raised_plate("Casing", 26, 20, 5, 10, COBALT),
        Box("Bed", (0, 8, 10.5), size=(22, 6, 1), paint=b.metal(COBALT)),
        Box("Rear", (0, 8, -10.5), size=(16, 6, 1), paint=fluted(COBALT)),
        Box("SpindleLeft", (-6.25, 6.75, 11), size=(3, 3, 1), paint=b.metal(STEEL)),
        Box("SpindleRight", (6.25, 6.75, 11), size=(3, 3, 1), paint=b.metal(STEEL)),
        b.face_gear("Drive", (-6.25, 6.75, 11.25), "+Z", 8, 9, 3, 2, reach=2, rim_w=1),
        b.face_gear("Follower", (6.25, 6.75, 11.25), "+Z", 8, 9, 3, 2, phase=22.5, reach=2, rim_w=1),
        *sh.slab("Table", sh.disc(17), 10, 12, b.metal(BRASS)),
        Node("Swivel", (0, 16, 0), children=[
            *sh.slab("Race", sh.disc(14), -4, -2, b.metal(STEEL)),
            knuckle("Shoulder"),
            cylinder("Lower", COBALT, lower),
            Node("Elbow", elbow, children=[knuckle("Joint"), cylinder("Upper", RED, upper)]),
            Node("Palm", palm, children=gripper(lit) + (spectacles() if goggles else [])),
        ]),
    ]
    return Model(parts)


@b.painter
def runway(face, w, h, seed):
    """Twin chevrons point down the launch plate towards its hinge and the receiving port."""
    img = px.fill(w, h, RED, 2)
    px.raised(img, RED, 0, 0, w - 1, h - 1)
    px.inset(img, RED, 2, 2, w - 3, h - 3)
    for x in range(-5, 6):
        for y in (9, 16):
            apex = y - abs(x)
            px.rect(img, RED, 0, w // 2 + x, apex, w // 2 + x, apex + 2)
            px.rect(img, IVORY, 3, w // 2 + x, apex, w // 2 + x, apex + 1)
    for x in (1, w - 3):
        for y in (1, h - 3):
            px.rivet(img, x, y)
    return img


def thrust(degrees):
    """Each strut joins a fixed trunnion to the underside of the moving plate."""
    angle = math.radians(degrees)
    y = 13 + 16 * math.sin(angle)
    z = 20 - 16 * math.cos(angle)
    return math.degrees(math.atan2(z, y)), math.hypot(y, z)


def launch_pose(frame):
    # Catch the underside of the departing stack without overtaking its lowest corner.
    if frame <= 8:
        degrees = (0, 10, 21, 31, 42, 53, 63, 68, 70)[frame]
    else:
        degrees = 35 * (1 + math.cos(math.pi * (frame - 8) / (SNAP - 8)))
    tilt0, length0 = thrust(0)
    tilt, length = thrust(degrees)
    pose = {
        "Tray": quat("x", degrees),
        "Springs": quat("x", tilt - tilt0),
        "DriveShaft": quat("x", -degrees * 3),
        "CamLeft": quat("x", -degrees * 3),
        "CamRight": quat("x", -degrees * 3),
    }
    for side in ("Left", "Right"):
        pose["Chrome" + side] = (0, (length - length0) / 2, 0)
        pose["Push" + side] = (0, length - length0, 0)
    return pose


def ejector(lit=False):
    pivot = (0, 17, 11)
    tray = [
        Box("Pan", (0, 1, -11), size=(19, 2, 24), paint=b.metal(BRASS)),
        Box("Mark", (0, 2.5, -11), size=(17, 1, 22), paint={"top": runway(), "*": b.plain(RED)}),
        Box("WristPin", (0, 0, -16), size=(16, 2, 3), paint=b.metal(STEEL)),
    ]
    parts = [
        *b.plinth_parts(sh.rounded(28, 30, (3, 2, 1))),
        *raised_plate("Base", 26, 28, 2, 5, COBALT),
        Box("Front", (0, 10, 11), size=(24, 10, 5), paint=b.metal(RED)),
        Box("Prow", (0, 10, 14), size=(18, 7, 1), paint=b.metal(BRASS)),
        Box("Light", (0, 10, 15), size=(14, 3, 1), paint=lamp(lit), shading="fullbright"),
        Box("Back", (0, 9.5, -12.5), size=(24, 9, 2), paint={**b.metal(RED), "back": fluted(RED)}),
        Box("Latch", (0, 15, -11.5), size=(18, 2, 4), paint=b.metal(BRASS)),
        sh.standing("Hinge", pivot, "+X", sh.slab("Pin", sh.disc(3), -13, 13, b.metal(STEEL))),
        Node("Tray", pivot, children=tray),
    ]
    springs = []
    ends = []
    for label, sign in (("Left", -1), ("Right", 1)):
        # The end caps rotate with the cams. The clear space between them lets the pan rise.
        parts.extend([
            Box("Rail" + label, (sign * 11, 10.5, -1.5), size=(2, 11, 20), paint=b.metal(COBALT)),
            Box("Trim" + label, (sign * 11, 16.5, -1.5), size=(2, 1, 20), paint=b.metal(BRASS)),
            Box("Mount" + label, (sign * 11, 17, 11), size=(2, 4, 5), paint=b.metal(BRASS)),
            Box("Rivet" + label, (sign * 13.5, 17, 11), size=(1, 3, 3), paint=b.metal(COPPER)),
            b.face_gear("Cam" + label, (sign * 12, 16, 0), "-X" if sign < 0 else "+X",
                        8, 12, 8, thick=2, reach=2),
        ])
        axis = b.Frame((0, 16, 0), sh.FACING["+X"])
        ends += sh.slab("Stub" + label, b.SHAFT, min(15 * sign, 16 * sign), max(15 * sign, 16 * sign),
                        {"top": b.bar_end(axis), "bottom": b.bar_end(axis), "*": b.shaft_wall(axis)})
        x = sign * 5
        springs.extend([
            Box("Barrel" + label, (x, 6, 0), size=(5, 12, 5), paint=b.metal(RED)),
            Box("Chrome" + label, (x, 6.5, 0), size=(3, 12, 3), paint=b.metal(STEEL)),
            Box("Push" + label, (x, 6.65, 0), size=(2, 12, 2), paint=b.metal(BRASS)),
        ])
        for n in range(4):
            springs.append(Box(f"Coil{label}{n}", (x, 4 + 2 * n, 0), size=(6, 1, 6), paint=b.metal(COPPER)))
    parts += [
        sh.standing("DriveShaft", (0, 16, 0), "+X", ends, spin="DriveShaft"),
        Node("Springs", (0, 4, -9), children=[Node("SpringSeat", rot=quat("x", thrust(0)[0]), children=springs)]),
    ]
    return Model(parts)


@b.painter
def posting(face, w, h, seed):
    """Ivory down arrow entering a brass tray, with a shadow on the enamel."""
    img = px.fill(w, h, COBALT, 2)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    px.inset(img, COBALT, 1, 1, w - 2, h - 2)
    for x in (2, w - 4):
        px.rivet(img, x, 2)
    mid = w // 2
    px.rect(img, IVORY, 3, mid - 1, 3, mid + 1, 7)
    for i in range(4):
        px.rect(img, IVORY, 3, mid - 3 + i, 6 + i, mid + 3 - i, 6 + i)
    for x in (mid - 6, mid + 5):
        px.rect(img, BRASS, 4, x, 8, x + 1, 11)
    px.rect(img, BRASS, 3, mid - 6, 11, mid + 6, 12)
    px.rect(img, COBALT, 0, mid - 6, 13, mid + 6, 13)
    return img


def hatch_pose(frame):
    # Lift the flap, leave the dark throat visible, then seat it against the sill.
    fraction = min(1, frame / 6, (SNAP - frame) / 8)
    return {"Flap": quat("x", -81 * fraction * fraction * (3 - 2 * fraction))}


def hatch(lit=False):
    parts = [
        sh.standing("Rim", (0, 16, -15), "+Z", sh.slab("Flange", sh.rounded(29, 29, (4, 2, 1, 1)),
                                                       -1, 1, b.metal(STEEL))),
        Box("Throat", (0, 16, -13.5), size=(22, 20, 1), paint=b.metal(GRAPHITE, 1)),
        *sh.slab("Head", sh.rounded(26, 6), 26, 30, b.metal(COBALT), (0, -11)),
        *sh.slab("Crown", sh.rounded(22, 6), 30, 31, b.metal(BRASS), (0, -11)),
        *sh.slab("Foot", sh.rounded(26, 6), 2, 6, b.metal(COBALT), (0, -11)),
        *sh.slab("Skirt", sh.rounded(22, 6), 1, 2, b.metal(BRASS), (0, -11)),
        Box("Sill", (0, 7, -8), size=(22, 2, 10), paint=b.metal(BRASS)),
        Box("Seal", (0, 16, -12.5), size=(19, 10, 1), paint=fluted(GRAPHITE)),
        Box("Slot", (0, 28, -7.5), size=(12, 2, 1), paint=lamp(lit), shading="fullbright"),
        Node("Flap", (0, 25, -7), children=[
            Box("Pin", size=(25, 3, 3), paint=b.metal(COPPER)),
            Box("Gate", (0, -8.5, 0), size=(21, 16, 2), paint=b.metal(BRASS)),
            Box("Panel", (0, -8.5, 1.5), size=(19, 16, 1), paint={"front": posting(), "*": b.plain(COBALT)}),
        ]),
    ]
    for label, sign in (("Left", -1), ("Right", 1)):
        parts.extend([
            Box("Jamb" + label, (sign * 12, 16, -10), size=(2, 20, 8), paint=b.metal(RED)),
            Box("Pintle" + label, (sign * 12.5, 25, -7), size=(4, 5, 5), paint=b.metal(BRASS)),
            Box("Cap" + label, (sign * 15, 25, -7), size=(1, 3, 3), paint=b.metal(STEEL)),
            Box("Heel" + label, (sign * 12.5, 7.5, -8), size=(4, 5, 9), paint=b.metal(BRASS)),
            Box("Bolt" + label, (sign * 12.5, 7.5, -3), size=(2, 2, 1), paint=b.metal(STEEL)),
            Box("Stud" + label, (sign * 12.5, 25, -4), size=(2, 2, 1), paint=b.metal(STEEL)),
            Box("Button" + label, (sign * 8, 28, -7.5), size=(2, 2, 1), paint=b.metal(BRASS)),
        ])
    return Model(parts)


def grip(colour):
    """A fluted handle long enough for the palm, leaving the whole head visible."""
    parts = [
        *sh.slab("Heel", sh.rounded(9, 7, (1,)), 0, 2, b.metal(BRASS)),
        *sh.slab("Grip", sh.rounded(7, 5, (1,)), 2, 11, b.metal(colour)),
        *sh.slab("Ferrule", sh.rounded(9, 7, (1,)), 11, 13, b.metal(BRASS)),
    ]
    for i in range(3):
        parts += sh.slab(f"Band{i}", sh.rounded(8, 6, (1,)), 3 + 2 * i, 4 + 2 * i, b.metal(STEEL, 1))
    return parts


def item_filter():
    """Steel sample rack with nine individual enamel wells."""
    parts = [
        *grip(COBALT),
        sh.standing("Rack", (0, 22, 0), "+Z",
                    sh.slab("Frame", sh.rounded(20, 18), -2, 2, b.metal(STEEL))),
        Box("Inset", (0, 22, 2.5), size=(16, 16, 1), paint=b.metal(COBALT)),
        Box("Ribs", (0, 22, -2.5), size=(14, 12, 1), paint=fluted(COBALT)),
        Box("Catch", (0, 32, 0), size=(8, 2, 5), paint=b.metal(BRASS)),
    ]
    colours = (RED, TEAL, BRASS, IVORY, GRAPHITE, GRAPHITE, GRAPHITE, GRAPHITE, GRAPHITE)
    for i, ramp in enumerate(colours):
        x, y = 5 * (i % 3 - 1), 27 - 5 * (i // 3)
        parts.append(Box("Well" + str(i), (x, y, 3.5), size=(4, 4, 1), paint=b.metal(STEEL, 1)))
        parts.append(Box("Chip" + str(i), (x, y, 4.5), size=(3, 3, 1), paint=b.metal(ramp)))
    return parts


def attribute_filter():
    """A brass sorting wheel with six bright facets around a cut teal lens."""
    parts = [
        *grip(RED),
        sh.standing("Face", (0, 23, 0), "+Z", [
            *sh.slab("Bezel", sh.disc(20), -2, 2, b.metal(BRASS)),
            *sh.slab("Insert", sh.disc(16), 2, 3, b.metal(RED)),
            *sh.slab("Back", sh.disc(14), -3, -2, b.metal(RED)),
            *sh.slab("Boss", sh.disc(8), -4, -3, b.metal(COPPER)),
        ]),
        Node("Jewel", (0, 23, 3), rot=quat("z", 45), children=[
            Box("Socket", (0, 0, .5), size=(8, 8, 1), paint=b.metal(GRAPHITE)),
            Box("Cut", (0, 0, 1.5), size=(6, 6, 1), paint=b.metal(TEAL), shading="fullbright"),
            Box("Glass", (0, 0, 2.5), size=(4, 4, 1), paint=lamp(True), shading="fullbright"),
        ]),
    ]
    for i in range(6):
        parts.append(Node(f"Spoke{i}", (0, 23, 0), rot=quat("z", i * 60), children=[
            Box(f"Tooth{i}", (0, 7.5, 3.5), size=(3, 3, 1), paint=b.metal(BRASS)),
            Box(f"Inlay{i}", (0, 7.5, 4.5), size=(1, 2, 1), paint=b.metal(IVORY)),
        ]))
    return parts


def wand():
    """A notched locator with a suspended crystal between two asymmetrical aerials."""
    parts = [
        *grip(COBALT),
        *sh.slab("Bridge", sh.rounded(15, 7), 13, 17, b.metal(COBALT)),
        Box("Brace", (0, 17.5, 0), size=(14, 1, 6), paint=b.metal(BRASS)),
        Box("Pin", (0, 20, 0), size=(2, 4, 2), paint=b.metal(COPPER)),
        Box("Compass", (0, 23, 0), rot=quat("z", 45), size=(5, 5, 5), paint=b.metal(TEAL), shading="fullbright"),
        Box("Spark", (0, 23, 3), rot=quat("z", 45), size=(3, 3, 1), paint=lamp(True), shading="fullbright"),
        Box("Lock", (0, 15, 4), size=(6, 3, 1), paint=b.metal(BRASS)),
        Box("Catch", (0, 15, 5), size=(4, 2, 1), paint=b.metal(RED)),
    ]
    for label, sign, end, enamel in (("From", -1, 27, RED), ("To", 1, 30, TEAL)):
        x = sign * 6
        parts += [
            Box(label + "Aerial", (x, (end + 17) / 2, 0), size=(3, end - 17, 3), paint=b.metal(BRASS)),
            Box(label + "Insulator", (x, 19, 0), size=(4, 3, 4), paint=b.metal(STEEL)),
            Box(label + "Beacon", (x, end, 0), size=(4, 4, 4), paint=b.metal(enamel), shading="fullbright"),
            Box(label + "Cap", (x, end + 2.5, 0), size=(3, 1, 3), paint=b.metal(BRASS)),
        ]
    return parts


def in_hand(parts):
    # Tilt the indicator faces towards the player. The icon uses the unturned parts.
    grip_node = Node("Handle", (0, -6, 0), children=parts)
    tilt = Node("FaceUp", rot=quat("x", -20), children=[grip_node])
    origin = Node("Origin_Item", rot=quat("y", 150), children=[tilt])
    return Model([Node("R-Attachment", children=[origin])], fmt="character")


@b.painter
def drawing(face, w, h, seed):
    """An eight-tooth wheel laid out in chalk on a gridded engineering mat."""
    x, y = px.grid(w, h)
    a, b = x - w // 2, y - h // 2
    grid = (a % 4 == 0) | (b % 4 == 0)
    img = px.image(COBALT, 1 + grid)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for side in (-1, 1):
        px.rivet(img, w // 2 + side * 9, 1, STEEL)
    r2 = a * a + b * b
    teeth = (a == 0) | (b == 0) | (abs(a) == abs(b))
    img[((r2 >= 23) & (r2 < 35)) | ((r2 >= 4) & (r2 <= 8)), :3] = TEAL(3)
    img[teeth & (r2 > 23) & (r2 <= 51), :3] = IVORY(2)
    return img


def table():
    parts = [
        *sh.slab("Lip", sh.rounded(32, 24), 20, 22, b.metal(BRASS)),
        *raised_plate("Top", 32, 24, 22, 24, COBALT),
        Box("Mat", (0, 24.5, 0), size=(23, 1, 17), paint={"top": drawing(), "*": b.plain(COBALT)}),
        Box("Shelf", (0, 6, 0), size=(24, 2, 15), paint=b.metal(STEEL, 1)),
        Box("Drawer", (0, 16, 0), size=(19, 7, 18), paint=b.metal(RED)),
        Box("Rail", (0, 18.5, 0), size=(22, 3, 15), paint=b.metal(STEEL)),
        Box("Pull", (0, 16, 10), size=(8, 2, 2), paint=b.metal(BRASS)),
    ]
    for i, (sx, sz) in enumerate(b.CORNERS):
        x, z = 12 * sx, 8 * sz
        parts.extend([
            Box(f"Leg{i}", (x, 11, z), size=(4, 16, 4), paint=b.metal(COBALT)),
            Box(f"Boot{i}", (x, 1.5, z), size=(6, 3, 6), paint=b.metal(STEEL, 1)),
            Box(f"Shoe{i}", (x, 3.5, z), size=(5, 1, 5), paint=b.metal(BRASS)),
            Box(f"Brace{i}", (x, 18, z), size=(5, 4, 5), paint=b.metal(BRASS)),
        ])
    return Model(parts)


def arch():
    """Leave the centre open below the light for cargo and the gap between the belt rails."""
    parts = [
        *raised_plate("Bridge", 32, 10, 24, 28, COBALT),
        *sh.slab("Shade", sh.rounded(22, 12), 22, 24, b.metal(BRASS)),
        *sh.slab("Cover", sh.rounded(20, 10), 28, 30, b.metal(RED)),
        *sh.slab("Glass", sh.rounded(18, 10), 19, 22, b.metal(IVORY), shading="fullbright"),
        Box("Reflector", (0, 18.5, 0), size=(14, 1, 8), paint=b.metal(BRASS), shading="fullbright"),
        Box("Filament", (0, 18, 0), size=(12, 2, 6), paint=b.metal(IVORY), shading="fullbright"),
    ]
    for side, sign in (("Left", -1), ("Right", 1)):
        x = 14 * sign
        parts.extend([
            Box("Foot" + side, (x, 1.5, 0), size=(4, 3, 12), paint=b.metal(STEEL, 1)),
            Box("Post" + side, (x, 13, 0), size=(3, 20, 6), paint=b.metal(COBALT)),
            Box("Socket" + side, (x, 5, 0), size=(4, 4, 8), paint=b.metal(BRASS)),
            Box("Cap" + side, (x, 22, 0), size=(4, 4, 8), paint=b.metal(BRASS)),
            Box("Cable" + side, (x, 13.5, 3.5), size=(1, 13, 1), paint=b.metal(COPPER)),
            Box("Bolt" + side, (x, 22, 4.5), size=(2, 2, 1), paint=b.metal(STEEL)),
            Box("Band" + side, (6 * sign, 19.75, 0), size=(1, 5, 11), paint=b.metal(STEEL)),
        ])
    return Model(parts)


def rack():
    parts = [
        sh.standing("Board", (0, 17, -14), "+Z", [
            *sh.slab("Frame", sh.rounded(30, 26, (3, 1)), -2, 0, b.metal(BRASS)),
            *sh.slab("Back", sh.rounded(28, 24), 0, 2, b.metal(COBALT)),
        ]),
        Box("Shelf", (0, 6.5, -8.5), size=(29, 1, 7), paint=b.metal(STEEL)),
        Box("Lip", (0, 7.5, -5), size=(29, 1, 1), paint=b.metal(BRASS)),
        b.face_gear("Spare", (-5, 20, -12), "+Z", 8, 10, 4, thick=2, reach=2, rim_w=1),
        Box("Spanner", (7, 15.5, -10.5), size=(3, 10, 2), paint=b.metal(STEEL)),
        Box("Grip", (7, 13, -10.5), size=(4, 7, 3), paint=b.metal(RED)),
        Box("Jaw", (7, 22, -10.5), size=(8, 3, 2), paint=b.metal(STEEL)),
        Box("Hook", (7, 19, -10), size=(6, 2, 4), paint=b.metal(BRASS)),
        Box("Spool", (-5, 10, -8), size=(11, 4, 4), paint=b.metal(COPPER)),
    ]
    for label, sign in (("Left", -1), ("Right", 1)):
        parts += [
            Box("Prong" + label, (7 + sign * 3, 25, -10.5), size=(2, 3, 2), paint=b.metal(STEEL)),
            Box("Reel" + label, (-5 + sign * 5.5, 10, -8), size=(1, 6, 6), paint=b.metal(BRASS)),
        ]
    for n in range(5):
        parts.append(Box(f"Wire{n}", (-9 + n * 2, 10, -8), size=(1, 5, 5), paint=b.metal(COPPER)))
    return Model(parts)


MACHINES = {ARM: arm, EJECTOR: ejector, HATCH: hatch}
TOOLS = {FILTER: item_filter, ATTRIBUTE: attribute_filter, WAND: wand}
FITTINGS = {TABLE: table, ARCH: arch, RACK: rack}
DRIVES = {ARM: {"Shape": "Back_Cog", "Axis": "Y", "Impact": 2},
          EJECTOR: {"Shape": "Shaft", "Axis": "X", "Impact": 2}}
BOUNDS = {
    ARM: [((-4, 0, -4), (4, 2, 4)), ((-14, 2, -11), (14, 11, 14)),
          ((-8, 11, -8), (8, 20, 8)), ((-6, 20, -14), (6, 32, 1))],
    EJECTOR: [((-14, 0, -15), (14, 5, 15)), ((-12, 5, -14), (12, 20, 14)),
              ((-16, 12, -4), (-12, 20, 4)), ((12, 12, -4), (16, 20, 4))],
    HATCH: [((-14, 2, -16), (14, 30, -7)), ((-14, 5, -7), (14, 10, -3)),
            ((-11, 10, -7), (11, 26, -5)), ((-15, 23, -7), (15, 27, -4))],
    TABLE: [((-15, 0, -11), (15, 20, 11)), ((-16, 20, -12), (16, 25, 12))],
    ARCH: [((-16, 0, -5), (-12, 24, 5)), ((12, 0, -5), (16, 24, 5)),
           ((-16, 24, -5), (16, 28, 5)), ((-11, 17, -6), (11, 30, 6))],
    RACK: [((-15, 4, -16), (15, 30, -8)), ((-15, 5, -8), (15, 13, -5))],
}
RECIPES = {
    ARM: [("Kinetic_Precision_Drive", 1), ("Kinetic_Riveted_Casing", 1),
          ("Kinetic_Plate_Bronze", 3), ("Kinetic_Shaft", 1)],
    EJECTOR: [("Kinetic_Depot", 1), ("Kinetic_Cogwheel", 1), ("Kinetic_Plate_Gold", 1)],
    HATCH: [("Kinetic_Plate_Iron", 2), ("Ingredient_Bar_Copper", 1)],
    FILTER: [("Kinetic_Plate_Iron", 1), ("Ingredient_Fibre", 2)],
    ATTRIBUTE: [("Kinetic_Plate_Bronze", 1), ("Ingredient_Fibre", 2), ("Ingredient_Crystal_Cyan", 1)],
    WAND: [("Ingredient_Stick", 2), ("Ingredient_Bar_Copper", 1), ("Ingredient_Crystal_Cyan", 1)],
    TABLE: [("Kinetic_Riveted_Casing", 1), ("Ingredient_Bar_Iron", 1)],
    ARCH: [("Kinetic_Riveted_Casing", 1), ("Ingredient_Crystal_Yellow", 1), ("Ingredient_Bar_Copper", 1)],
    RACK: [("Kinetic_Riveted_Casing", 1), ("Kinetic_Cogwheel", 1), ("Ingredient_Bar_Copper", 1)],
}


def interaction(action):
    return {"RequireNewClick": True, "Interactions": [{"Type": action}]}


def item(name, icon_model, held, yaw, pitch):
    key = "Kinetic_" + name
    tool = name in TOOLS
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(b.render_icon(icon_model, yaw=yaw, pitch=pitch, margin=.045), COMMON / icon)
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Tools" if tool else "Infinite.Building" if name in FITTINGS else "Infinite.Logistics"],
        "Icon": icon,
        "IconProperties": {"Scale": .8 if tool else .6, "Rotation": [22.5, 45, 22.5],
                           "Translation": [0, -4 if tool else -12]},
        "PlayerAnimationsId": "Item" if tool else "Block",
        **b.held_item(b.KINETIC, key, held, miniature=not tool, center_height=True),
        "Recipe": {
            "Input": [{"ItemId": part, "Quantity": n} for part, n in RECIPES[name]],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def build_tool(name):
    key = "Kinetic_" + name
    icon = Model(TOOLS[name]())
    icon.pack()
    held = in_hand(icon.nodes)
    held.pack()
    b.write_report(key + "_Held", held, px.KINETIC)
    data = item(name, icon, held, -22, 14)
    primary, secondary = ("KineticRoute", "KineticRouteClear") if name == WAND else ("KineticFilter", "KineticFilterMode")
    data.update(MaxStack=1, Interactions={"Primary": interaction(primary), "Secondary": interaction(secondary)})
    write_json(SERVER / f"Items/Infinite/{key}.json", data)


def dance_pose(t):
    # Two short nods per side, then turn through the chest of the frame on the next downbeat.
    phase = math.tau * t / 96
    wave = .5 - .5 * math.cos(phase * 4)
    pose = arm_pose(6 + 10 * wave, 72 * math.sin(phase), .65, .10)
    pose["Swivel"] = quat("y", 72 * math.sin(phase))
    pose["LeftJaw"] = (-2 * wave, 0, 0)
    pose["RightJaw"] = (2 * wave, 0, 0)
    return pose


def animation_states(name):
    if name == ARM:
        for direction, yaw in DIRECTIONS.items():
            for distance in (1, 2):
                state = direction + ("2" if distance == 2 else "")
                poses = [arm_pose(t, yaw, distance) for t in range(REACH + 1)]
                yield state, motion(poses, REACH, [("Drive", "z", 1), ("Follower", "z", -1)])
        yield "Dance", motion([dance_pose(t) for t in range(97)], 96, [("Drive", "z", 2), ("Follower", "z", -2)])
        from arm_reaches import clips
        yield from clips(arm_pose, REACH)
    else:
        if name == EJECTOR:
            yield "Loaded", None
        state, pose = ("Launch", launch_pose) if name == EJECTOR else ("Open", hatch_pose)
        yield state, motion([pose(t) for t in range(SNAP + 1)], SNAP)


def trial_poses(name):
    if name == ARM:
        for t in range(0, 96, 6):
            yield dance_pose(t)
        for frame in (3, 10, 15, 24, 30):
            angle = frame * 360 / REACH
            yield {**arm_pose(frame, 90, 2), "Drive": quat("z", angle), "Follower": quat("z", -angle)}
    else:
        pose = launch_pose if name == EJECTOR else hatch_pose
        for frame in (1, 4, 6, 8, 18):
            yield pose(frame)


def texture(name):
    return [{"Texture": f"{BASE}/{name}.png", "Weight": 1}]


def build_station(name):
    key = "Kinetic_" + name
    seed = b._made[0]
    idle = FITTINGS[name]() if name in FITTINGS else MACHINES[name]()
    idle.pack()
    assert sh.count_nodes(idle.nodes) <= 143, name
    b.write_report(name, idle, px.KINETIC, trial_poses(name) if name in MACHINES else ())
    path = f"{BASE}/{name}.blockymodel"
    mesh = idle.to_json()
    b.write_small_json(COMMON / path, mesh)
    save_png(idle.texture, COMMON / f"{BASE}/{name}.png")

    angles = {ARM: (-40, 16), EJECTOR: (-32, 34), HATCH: (-28, 17),
              TABLE: (-32, 34), RACK: (-22, 18), ARCH: (-31, 17)}
    data = item(name, idle, idle, *angles[name])
    block = data["BlockType"] = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
        "CustomModel": path, "CustomModelTexture": texture(name), "HitboxType": key,
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
        "ParticleColor": "#B21E1E" if name == EJECTOR else "#123D8F",
        "Gathering": {"Breaking": {"GatherType": "Benches"}},
    }
    if name in MACHINES:
        components = {"KineticHandling": {"Batch": 6} if name == ARM else {}}
        if name in DRIVES:
            components["InfiniteKinetic"] = DRIVES[name]
        if name in (EJECTOR, HATCH):
            data["Tags"] = {"Infinite": ["ItemPort"]}
        block.update(BlockEntity={"Components": components}, State={"Definitions": working(name, seed, mesh)},
                     InteractionHint="kinetic.interactionHints.handling", Interactions={"Use": interaction("KineticHandling")})
    elif name == ARCH:
        block["Light"] = {"Color": "#FC8"}
    write_json(SERVER / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(BOUNDS[name]))
    write_json(SERVER / f"Items/Infinite/{key}.json", data)


def working(name, seed, mesh):
    # Only the light changes. Keep the same UVs, paint seed and linkage between states.
    b._made[0] = seed
    active = MACHINES[name](True)
    active.pack()
    assert active.to_json() == mesh
    save_png(active.texture, COMMON / f"{BASE}/{name}_Lit.png")
    states = {}
    for state, clip in animation_states(name):
        look = {"CustomModelTexture": texture(name + "_Lit")}
        if clip:
            animation = f"{BASE}/{name}_{state}.blockyanim"
            b.write_small_json(COMMON / animation, clip)
            look.update(CustomModelAnimation=animation, Looping=name == ARM,
                        CustomModelAnimationSpeed=0 if name == ARM and state != "Dance" else 1)
        states[state] = look
    if name == ARM:
        fitted = name + "_Goggles"
        path = f"{BASE}/{fitted}.blockymodel"
        for lit in (False, True):
            b._made[0] = seed
            model = arm(lit, goggles=True)
            model.pack()
            b.write_report(fitted, model, px.KINETIC, trial_poses(ARM))
            mesh = model.to_json()
            if lit:
                assert mesh == base
            else:
                base = mesh
                b.write_small_json(COMMON / path, base)
            save_png(model.texture, COMMON / f"{BASE}/{fitted}{'_Lit' if lit else ''}.png")
        # Keep the same frame offsets when putting on or removing goggles mid-trip.
        copies = {"Goggles" + state: {**props, "CustomModel": path, "CustomModelTexture": texture(fitted + "_Lit")}
                  for state, props in states.items()}
        states.update(copies)
        states["Goggles"] = {"CustomModel": path, "CustomModelTexture": texture(fitted)}
    return states


def build_handling():
    seed = b._made[0]
    try:
        for index, name in enumerate((*MACHINES, *TOOLS, *FITTINGS)):
            b._made[0] = 53000 + index * 500
            if name in TOOLS:
                build_tool(name)
            else:
                build_station(name)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_handling()
