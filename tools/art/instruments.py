"""Build Kinetic radio controls and workshop readouts with python tools/art/instruments.py."""

import math

import numpy as np

import build as b
from assembly import drive
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Node, hitbox_json, qmul, quat, save_png, write_json
from infinite_art.pixel import AMBER, BRASS, CABLE_RED, COBALT, COPPER, EMERALD, GRAPHITE, IVORY, RED, STEEL, TEAL


COMMON = b.KINETIC / "Common"
SERVER = b.KINETIC / "Server/Item"
BASE = "Blocks/Infinite/Kinetic/Instruments"
RAMPS = px.KINETIC + (CABLE_RED, AMBER, EMERALD)

RADIO = "Wireless_Link"
REMOTE = "Remote_Control"
OBSERVER = "Smart_Observer"
LINK = "Display_Link"
BOARD = "Display_Board"
TUBE = "Number_Tube"
LAMP = "Indicator_Lamp"
CLOCK = "Clock"
SIGN = "Workshop_Sign"
PLACARD = "Item_Placard"
STAND = "Control_Stand"
OUTFIT = "Outfit_Stand"
PRESS_FRAMES = 12
PRESS_SECONDS = PRESS_FRAMES / 60
KEY_TRAVEL = 1.35
KEY_DOWN = 4
KEY_RELEASE = 7
PRESS_PATH = "Characters/Animations/Infinite/Kinetic/Remote_Press"


@b.painter
def feed(face, w, h, seed, live):
    img = px.fill(w, h, GRAPHITE, 1)
    px.rect(img, CABLE_RED if live else COPPER, 5 if live else 2, 1, 0, w - 2, h - 1)
    return img


def base(width, depth, ports=(-1,), live=False):
    """Six high, with copper input contacts at -Z and brass output contacts at +Z."""
    rim = sh.rounded(width, depth, (3, 2, 1))
    lid = sh.rounded(width - 2, depth - 2)
    rivets = [(x * (width // 2 - 4), z * (depth // 2 - 4)) for x, z in b.CORNERS]
    parts = [
        *sh.slab("Foot", rim, 0, 2, b.metal(STEEL, 1)),
        *sh.slab("Band", rim, 2, 3, b.metal(BRASS)),
        *sh.slab("Case", lid, 3, 6, {**b.metal(COBALT), "top": b.enamel_top(COBALT, b.Outline(lid), rivets)}),
    ]
    for side in ports:
        reach = depth // 2
        end = "Front" if side > 0 else "Rear"
        # A lamp or observer may light because of an inventory or radio reading.
        # Only its output is known to be carrying power in those states.
        powered = live and (side == 1 or len(ports) == 1)
        parts += [
            Box("Lead" + end, (0, 1, side * (16 + reach) / 2), size=(6, 2, 16 - reach),
                paint={"top": feed(powered), "*": b.shell(GRAPHITE, 2)}, shading="fullbright"),
            Box("Terminal" + end, (0, 4.5, side * (reach - .5)), size=(10 if side > 0 else 6, 3, 1),
                paint=b.metal(BRASS if side > 0 else COPPER)),
            Box("Strip" + end, (0, 4.5, side * (reach + .5)), size=(8 if side > 0 else 4, 1, 1),
                shading="fullbright", paint=b.solid(CABLE_RED if powered else COPPER, 5 if powered else 1)),
        ]
    return parts


@b.painter
def glass(face, w, h, seed, ramp):
    """Deep edges, a reflected window in the upper left and a short glint at the foot."""
    x, y = px.grid(w, h)
    edge = np.minimum(np.minimum(x, w - x - 1), np.minimum(y, h - y - 1))
    t = np.where(edge == 0, 0, np.where(edge == 1, 1, 2))
    t += (y < 2 * h // 3) & (x < w // 2)
    t += ((x + y // 2) % 8 == 0) & (edge > 1)
    img = px.image(ramp, t)
    if min(w, h) >= 4:
        px.rect(img, ramp, ramp.top, 1, 1, w // 2, 1)
        px.rect(img, ramp, ramp.top, 1, 1, 1, h // 2)
        px.put(img, ramp, ramp.top - 1, w - 2, h - 2)
        if ramp != GRAPHITE:
            px.put(img, IVORY, 3, 1, 1)
    return img


@b.painter
def vents(face, w, h, seed):
    img = px.fill(w, h, COBALT, 2)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for x in (1, w - 3):
        for y in (1, h - 3):
            px.rivet(img, x, y)
    for y in range(2, h - 2, 3):
        px.rect(img, COBALT, 0, 4, y, w - 5, y)
        px.rect(img, COBALT, 4, 4, y + 1, w - 5, y + 1)
    return img


@b.painter
def direction(face, w, h, seed, receive, on):
    """Up from the aerial to send, down to the terminal to receive."""
    img = px.fill(w, h, COBALT, 0)
    px.inset(img, COBALT, 0, 0, w - 1, h - 1)
    for i, half in enumerate((1, 2, 3, 4, 5, 2, 2, 2)):
        px.rect(img, IVORY, 3, 6 - half, 1 + i, 5 + half, 1 + i)
    px.rect(img, TEAL if receive else CABLE_RED, 3 if on else 1, 2, 10, 9, 10)
    return img[::-1] if receive else img


def wireless(state):
    receive = state.startswith("Receive")
    on = state.endswith("On")
    color = TEAL if receive else CABLE_RED
    parts = base(26, 24, (1,) if receive else (-1,), on)
    # The polished paddles sweep a circle clear of both side coils and the arrow.
    parts += [
        *sh.slab("Mount", sh.disc(10), 6, 9, b.metal(BRASS), (0, -3)),
        Box("Mast", (0, 16, -3), size=(4, 10, 4), paint=b.metal(STEEL)),
        Box("Socket", (0, 24, -3), size=(7, 2, 7), paint=b.metal(BRASS)),
        *sh.slab("Beacon", sh.rounded(8, 8), 25, 30, glass(color if on else GRAPHITE),
                 (0, -3), shading="fullbright"),
        Box("Crown", (0, 30.5, -3), size=(4, 1, 4), paint=b.shell(color if on else GRAPHITE, 3),
            shading="fullbright"),
        Box("Sign", (0, 13, 7), size=(14, 14, 4), paint=b.metal(BRASS if not receive else STEEL)),
        Box("Arrow", (0, 13, 9.5), size=(12, 12, 1), shading="fullbright",
            paint={"front": direction(receive, on), "*": b.shell(COBALT, 1)}),
    ]
    for i in range(3):
        parts += sh.slab(f"Turn{i}", sh.disc(8), 9 + 3 * i, 11 + 3 * i, b.metal(COPPER), (0, -3))
    paddles = [Box("Beam", size=(16, 2, 3), paint=b.metal(BRASS))]
    for side, x in (("Left", -1), ("Right", 1)):
        parts.extend([
            Box("Insulator" + side, (9 * x, 10, -3), size=(4, 8, 6), paint=b.metal(COBALT)),
            Box("Ring" + side, (9 * x, 14.5, -3), size=(5, 1, 7), paint=b.metal(BRASS)),
            Box("Crystal" + side, (9 * x, 16, -3), size=(4, 2, 5), paint=b.shell(color, 3 if on else 1),
                shading="fullbright"),
        ])
        paddles.append(Box("Paddle" + side, (9 * x, 0, 0), size=(2, 3, 5), paint=b.metal(RED)))
    parts.append(Node("Scanner", (0, 22, -3), children=paddles))
    return parts


def remote():
    """A thumb key, a smaller tuning wheel and a stub aerial in a fluted brass case."""
    parts = [
        *sh.slab("Heel", sh.rounded(14, 8), 0, 2, b.metal(BRASS)),
        *sh.slab("Grip", sh.rounded(12, 6, (1,)), 2, 10, b.metal(COBALT)),
        *sh.slab("Collar", sh.rounded(16, 8), 10, 12, b.metal(BRASS)),
        *sh.slab("Radio", sh.rounded(16, 8), 12, 23, b.metal(COBALT)),
        *sh.slab("Lip", sh.rounded(16, 8), 23, 24, b.metal(BRASS)),
        Box("Aerial", (-4, 27, 0), size=(2, 6, 2), paint=b.metal(STEEL)),
        Box("Ferrule", (-4, 25, 0), size=(4, 2, 4), paint=b.metal(BRASS)),
        Box("Tip", (-4, 31, 0), size=(3, 2, 3), paint=b.metal(RED)),
        Box("Dial", (4, 25, 0), size=(5, 2, 5), paint=b.metal(BRASS)),
        Box("Index", (4, 26.5, 0), size=(1, 1, 5), paint=b.metal(IVORY)),
        Box("Bezel", (0, 17, 4.5), size=(10, 9, 1), paint=b.metal(BRASS)),
        Box("Key", (0, 17, 6), size=(8, 7, 2), paint=glass(CABLE_RED)),
        Box("Pilot", (0, 22, 4.5), size=(6, 1, 1), shading="fullbright", paint=b.plain(TEAL)),
        Box("Cover", (0, 17, -4.5), size=(12, 10, 1), paint={"back": vents(), "*": b.plain(STEEL)}),
    ]
    for i in range(3):
        parts += sh.slab(f"Rib{i}", sh.rounded(14, 8, (1,)), 3 + 2 * i, 4 + 2 * i, b.metal(STEEL, 1))
    return parts


def rotation(pitch, yaw, roll):
    return qmul(quat("z", roll), qmul(quat("y", yaw), quat("x", pitch)))


@b.painter
def transmitting(face, w, h, seed):
    img = px.fill(w, h, CABLE_RED, 4)
    px.rect(img, CABLE_RED, 5, 1, 0, w - 2, h - 2)
    px.rect(img, CABLE_RED, 3, 0, h - 1, w - 1, h - 1)
    px.put(img, IVORY, 2, 1, 1)
    return img


def handset(parts):
    """Seat the fluted grip in the right palm, with the thumb key facing the player."""
    # A half-texel halo clears the enamel on every face and stays out of the inventory icon.
    tip = next(part for part in parts if part.name == "Tip")
    flash = Box("TipLit", tip.pos, size=(4, 3, 4), paint=transmitting(), shading="fullbright", hidden=True)
    handle = Node("Handle", (0, -6, 0), children=[*parts, flash])
    origin = Node("Origin_Item", rot=rotation(-20, 150, 0), children=[handle])
    return Model([Node("R-Attachment", children=[origin])], fmt="character")


def press(first_person):
    """Lift the handset, thumb the key, then let the wrist and spring settle together."""
    def turn(*poses):
        return [{"time": frame, "delta": dict(zip("xyzw", rotation(*angles))), "interpolationType": "smooth"}
                for frame, angles in zip((0, 3, 5, 8, PRESS_FRAMES), (*poses, poses[0]), strict=True)]

    if first_person:
        # Keep the handset to the right of the reticle throughout the press.
        shoulder = turn((-52, 12, -33), (-61, 11, -28), (-58, 9, -25), (-56, 11, -30))
        elbow = turn((-42, 0, 0), (-46, 0, 0), (-40, 0, 0), (-45, 0, 0))
        wrist = turn((-9, -11, -7), (-15, -4, 0), (4, -6, -2), (-12, -9, -5))
        reach = [anim._offset(t, pos) for t, pos in (
            (0, (-40, -31, 63)), (3, (-35, -28, 62)), (5, (-32, -30, 66)),
            (8, (-36, -29, 63)), (PRESS_FRAMES, (-40, -31, 63)))]
        grip = (0, 0, 4)
    else:
        # Raised elbow and a larger wrist flick read from a distance. Leave locomotion alone.
        shoulder = turn((-14, 4, -7), (-28, 4, -9), (-34, 7, -8), (-23, 5, -7))
        elbow = turn((-29, 0, 0), (-52, 0, 0), (-44, 0, 0), (-42, 0, 0))
        wrist = turn((-2, 0, 4), (-15, -8, 6), (9, -4, 2), (-7, -3, 4))
        reach = []
        grip = (1, -1, 2)
    travel = [(0, 0), (2, 0), (KEY_DOWN, KEY_TRAVEL), (KEY_RELEASE - 1, KEY_TRAVEL), (9, 0), (PRESS_FRAMES, 0)]
    light = [(0, False), (KEY_DOWN, True), (KEY_RELEASE, False)]
    tracks = {
        "R-Arm": anim._track(position=reach, orientation=shoulder),
        "R-Forearm": anim._track(orientation=elbow),
        "R-Hand": anim._track(orientation=wrist),
        "R-Attachment": anim._track(position=[anim._offset(0, grip)]),
        "Key": anim._track(position=[anim._offset(t, (0, 0, -depth)) for t, depth in travel]),
        "TipLit": anim._track(visible=anim._seen(light, PRESS_FRAMES + 1)),
    }
    return {"formatVersion": 1, "duration": PRESS_FRAMES, "holdLastKeyframe": False, "nodeAnimations": tracks}


@b.painter
def iris(face, w, h, seed, on):
    """A dark pupil inside an enamel and cut glass objective."""
    x, y = px.grid(w, h)
    r = np.hypot(x - (w - 1) / 2, y - (h - 1) / 2)
    panel = px.image(COBALT, np.where(r > 5, 1, 3))
    panel[r < 5, :3] = TEAL(3 if on else 1)
    panel[r < 4, :3] = TEAL(2 if on else 0)
    panel[r < (2 if on else 3), :3] = GRAPHITE(0)
    panel[r > 6, :3] = GRAPHITE(0)
    px.rect(panel, IVORY, 3, 3, 2, 5, 3)
    px.put(panel, IVORY, 3, 2, 4)
    px.put(panel, TEAL, 3, 8, 8)
    return panel


def observer(state):
    """The optical barrel ends flush with the block to read. A separate red port faces out."""
    on = bool(state)
    parts = base(24, 20, (-1, 1), on)
    frame = [
        *sh.slab("Housing", sh.rounded(22, 20, (5, 3, 2, 1, 1)), -8, 6, b.metal(COBALT)),
        *sh.slab("Rim", sh.disc(20), 6, 8, b.metal(BRASS)),
        *sh.slab("Panel", sh.disc(18), 8, 9, b.metal(RED)),
        *sh.slab("Choke", sh.disc(18), -10, -8, b.metal(BRASS)),
        *sh.slab("Hood", sh.disc(16), -14, -10, b.metal(GRAPHITE)),
        *sh.slab("LensMount", sh.disc(18), -15, -14, b.metal(BRASS)),
    ]
    parts += [
        sh.standing("Barrel", (0, 16, 0), "+Z", frame),
        Box("Objective", (0, 16, -15.5), size=(12, 12, 1), shading="fullbright",
            paint={"back": iris(on), "*": b.plain(STEEL)}),
        Box("Seal", (0, 16, 9.5), size=(14, 10, 1), paint=b.metal(GRAPHITE)),
        Box("Porthole", (0, 16, 10.5), size=(12, 8, 1), paint=b.metal(BRASS)),
        Box("Signal", (0, 16, 12), size=(10, 6, 2), shading="fullbright",
            paint=glass(CABLE_RED if on else GRAPHITE)),
        Box("Clip", (0, 27, -2), size=(10, 2, 8), paint=b.metal(BRASS)),
        Box("Finder", (0, 28.5, -2), size=(8, 1, 6), shading="fullbright",
            paint=glass(TEAL if on else GRAPHITE)),
    ]
    for side in (-1, 1):
        parts.extend([
            Box(f"Shutter{side}", (11.5 * side, 16, -1), size=(1, 10, 10),
                paint={"right": vents(), "left": vents(), "*": b.plain(BRASS)}),
            Box(f"Window{side}", (12.5 * side, 22, -1), size=(3, 2, 10), shading="fullbright",
                paint=b.shell(CABLE_RED if on else GRAPHITE, 3 if on else 1)),
        ])
    return parts


@b.painter
def reader(face, w, h, seed):
    panel = px.fill(w, h, GRAPHITE, 0)
    px.inset(panel, STEEL, 0, 0, w - 1, h - 1)
    for i in range(4):
        x = 2 + 3 * i
        px.rect(panel, COPPER, 2, x, 2, x + 1, h - 3)
        px.rect(panel, BRASS, 4, x, 2, x, h - 4)
    return panel


@b.painter
def bars(face, w, h, seed, on):
    panel = px.fill(w, h, GRAPHITE, 0)
    for i in range(4):
        x = 1 + 3 * i
        px.rect(panel, TEAL if on else GRAPHITE, 2 if on else 3, x, h - 3 - i, x + 1, h - 2)
        px.rect(panel, TEAL if on else GRAPHITE, 3 if on else 4, x, h - 3 - i, x + 1, h - 3 - i)
    return panel


def display_link(state):
    """A rear pick-up feeds a pair of exposed copper windings and a central pilot bulb."""
    on = bool(state)
    parts = base(22, 20)
    parts += [
        Box("PickUp", (0, 15, -15.5), size=(14, 14, 1), paint={"back": reader(), "*": b.plain(STEEL)}),
        Box("Collar", (0, 15, -13), size=(18, 18, 4), paint=b.metal(BRASS)),
        Box("Bus", (0, 15, -8), size=(16, 14, 6), paint=b.metal(COBALT)),
        Box("Core", (0, 11, 1), size=(16, 10, 12), paint=b.metal(COBALT)),
        Box("Bezel", (0, 11, 7.5), size=(15, 9, 1), paint=b.metal(BRASS)),
        Box("Bars", (0, 11, 8.5), size=(13, 7, 1), shading="fullbright",
            paint={"front": bars(on), "*": b.plain(STEEL)}),
        *sh.slab("Seat", sh.disc(12), 16, 18, b.metal(BRASS), (0, 1)),
        *sh.slab("Seal", sh.disc(10), 18, 19, b.metal(GRAPHITE), (0, 1)),
    ]
    for index, (d, y0, y1) in enumerate(((8, 19, 21), (12, 21, 27), (10, 27, 29), (6, 29, 30))):
        parts += sh.slab(f"Bulb{index}", sh.rounded(d, d), y0, y1,
                         glass(TEAL if on else GRAPHITE), (0, 1), shading="fullbright")
    for side in (-1, 1):
        x = side * 9
        parts += [
            Box(f"Post{side}", (x, 13, 1), size=(2, 14, 4), paint=b.metal(STEEL)),
            Box(f"End{side}", (x, 21, 1), size=(4, 2, 6), paint=b.metal(BRASS)),
        ]
        for i in range(3):
            parts.append(Box(f"Winding{side}_{i}", (x, 10 + 3 * i, 1), size=(4, 2, 6), paint=b.metal(COPPER)))
    return parts


# Segments clockwise from the top, followed by the crossbar.
SEGMENTS = ("abcdef", "bc", "abdeg", "abcdg", "bcfg", "acdfg", "acdefg", "abc", "abcdefg", "abcdfg")


def digit(img, value, centre, width, height, ramp):
    """The outer corner of each filament is clipped by one texel."""
    x = int(centre - width // 2)
    y = (len(img) - height) // 2
    panel = img[y:y + height, x:x + width]
    mid = height // 2
    lit = SEGMENTS[int(value)] if value else ""
    for letter, patch in (
        ("a", panel[:2, 2:-2]), ("g", panel[mid - 1:mid + 1, 2:-2]), ("d", panel[-2:, 2:-2]),
        ("f", panel[1:mid - 1, :3]), ("b", panel[1:mid - 1, -3:]),
        ("e", panel[mid + 1:-1, :3]), ("c", panel[mid + 1:-1, -3:]),
    ):
        if letter in lit:
            patch[..., :3] = ramp(ramp.top)
            if len(patch) == 2:
                patch[-1, :, :3] = ramp(ramp.top - 1)
            else:
                patch[:, -1, :3] = ramp(ramp.top - 1)
        else:
            patch[..., :3] = GRAPHITE(2)
    for corner in (panel, panel[::-1], panel[:, ::-1], panel[::-1, ::-1]):
        corner[1, 0, :3] = GRAPHITE(0)
    # Continuous vertical strokes keep a lone one legible at inventory scale.
    for pair, span in (("bc", slice(-3, -1)), ("ef", slice(1, 3))):
        if all(segment in lit for segment in pair):
            panel[mid - 1:mid + 1, span, :3] = ramp(ramp.top)


@b.painter
def readout(face, w, h, seed, value, tube):
    panel = px.fill(w, h, GRAPHITE, 0)
    if tube:
        px.border(panel, COBALT, 0, 0, w - 1, h - 1, 1, 2, 0, 1)
        px.rect(panel, STEEL, 2, 1, 1, 1, 6)
        px.rect(panel, IVORY, 2, 2, 1, 4, 1)
        px.rect(panel, STEEL, 1, w - 2, h - 6, w - 2, h - 2)
        if value in ("Red", "Amber", "Green"):
            for i, (aspect, colour) in enumerate((("Red", CABLE_RED), ("Amber", AMBER), ("Green", EMERALD))):
                x, y = px.grid(w, h)
                r = (x - (w - 1) / 2) ** 2 + (y - 4.5 - i * 5.5) ** 2
                panel[r < 7, :3] = colour(colour.top) if aspect == value else GRAPHITE(2)
                if aspect == value:
                    panel[(r < 4) & (x < w / 2), :3] = IVORY(3)
        elif len(value) == 2:
            for i, symbol in enumerate(value):
                digit(panel, symbol, 5 + i * 8, 7, 14, AMBER)
        else:
            digit(panel, value, w / 2, 12, 16, AMBER)
    else:
        for i in range(2):
            x = i * 16
            px.rect(panel, GRAPHITE, 1, x + 1, 1, x + 14, h // 2 - 1)
            px.rect(panel, GRAPHITE, 3, x + 2, 0, x + 13, 0)
            digit(panel, value[i] if value else "", x + 8, 12, 18, TEAL)
            for pin in (x, x + 14):
                px.rivet(panel, pin, h // 2 - 1, BRASS)
    return panel


# The split flap covers the two number slots for messages. A pair of digits
# gives one x,y point on a 7 by 7 grid. A comma lifts the pen between strokes.
GLYPHS = {
    "A": "06 02 20 40 62 66,04 64",
    "B": "00 06 56 65 64 53 03,00 50 61 62 53",
    "C": "61 50 10 01 05 16 56 65",
    "D": "00 06 46 64 62 40 00",
    "E": "60 00 06 66,03 43",
    "F": "60 00 06,03 43",
    "G": "61 50 10 01 05 16 56 65 63 43",
    "H": "00 06,03 63,60 66",
    "I": "10 50,30 36,16 56",
    "J": "30 60 65 56 16 05 04",
    "K": "00 06,04 60,23 66",
    "L": "00 06 66",
    "M": "06 00 33 60 66",
    "N": "06 00 66 60",
    "O": "10 50 61 65 56 16 05 01 10",
    "P": "06 00 50 61 62 53 03",
    "Q": "10 40 51 55 46 16 05 01 10,34 66",
    "R": "06 00 50 61 62 53 03,33 66",
    "S": "61 50 10 01 02 13 53 64 65 56 16 05",
    "T": "00 60,30 36",
    "U": "00 05 16 56 65 60",
    "V": "00 02 36 62 60",
    "W": "00 06 33 66 60",
    "X": "00 66,06 60",
    "Y": "00 33 60,33 36",
    "Z": "00 60 06 66",
    "0": "10 50 61 65 56 16 05 01 10,05 61",
    "1": "12 30 36,16 56",
    "2": "01 10 50 61 62 05 06 66",
    "3": "00 50 61 62 53 23,53 64 65 56 06",
    "4": "56 50 40 04 64",
    "5": "60 00 03 53 64 65 56 06",
    "6": "50 20 02 05 16 56 65 64 53 03",
    "7": "00 60 26",
    "8": "13 02 01 10 50 61 62 53 13 04 05 16 56 65 64 53",
    "9": "16 46 64 61 50 10 01 02 13 63",
    "Dot": "36",
    "Comma": "35 26",
    "Colon": "32,35",
    "Minus": "03 63",
    "Plus": "03 63,30 36",
    "Slash": "06 60",
    "Question": "01 10 50 61 62 33 34,36",
    "Bang": "30 34,36",
    "Percent": "06 60,10 01 12 21 10,54 45 56 65 54",
    "Hash": "02 62,04 64,20 16,50 46",
    "Arrow": "03 63,30 63 36",
    "Equal": "02 62,04 64",
    "Star": "30 36,01 65,05 61",
}


@b.painter
def message(face, w, h, seed, glyph):
    """Wide luminous strokes, enamel pivots and a shadow beneath the flap joint."""
    panel = px.fill(w, h, GRAPHITE, 0)
    px.rect(panel, GRAPHITE, 1, 1, 2, w - 2, h // 2 - 2)
    px.rect(panel, GRAPHITE, 3, 2, 0, w - 3, 0)
    px.rect(panel, GRAPHITE, 2, 1, 1, w - 2, 1)
    px.rect(panel, GRAPHITE, 2, 1, h // 2, w - 2, h // 2)
    px.rect(panel, GRAPHITE, 1, 1, h - 2, w - 2, h - 2)
    for x in (0, w - 2):
        px.rivet(panel, x, h // 2 - 1, BRASS)

    x, y = px.grid(w, h)
    lit = np.zeros((h, w), dtype=bool)
    for stroke in GLYPHS[glyph].split(","):
        points = [((w - 1) / 2 + (int(a) - 3) * 8 / 3, (h - 1) / 2 + (int(b) - 3) * 8 / 3)
                  for a, b in stroke.split()]
        if len(points) == 1:
            cx, cy = points[0]
            lit |= (x - cx) ** 2 + (y - cy) ** 2 <= 5
        for (ax, ay), (bx, by) in zip(points, points[1:]):
            dx, dy = bx - ax, by - ay
            t = np.clip(((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy), 0, 1)
            lit |= (x - ax - t * dx) ** 2 + (y - ay - t * dy) ** 2 <= 1.9 ** 2
    shade = ~np.roll(lit, -1, axis=0) | ~np.roll(lit, -1, axis=1) | (y == h // 2)
    panel[lit, :3] = TEAL(3)
    panel[lit & shade, :3] = TEAL(2)
    return panel


def control_stand(state):
    """A short bolted column carries a handset cradle and a two-colour pilot light."""
    parts = [
        Box("Foot", (0, 1, 0), size=(22, 2, 18), paint=b.metal(STEEL)),
        Box("Plinth", (0, 3, 0), size=(18, 2, 16), paint=b.metal(COBALT)),
        Box("Socket", (0, 5, 0), size=(12, 2, 12), paint=b.metal(BRASS)),
        Box("Column", (0, 13, 0), size=(10, 14, 10), paint=b.metal(COBALT)),
        Box("Inlay", (0, 13, 5.5), size=(6, 12, 1), paint=b.metal(COPPER)),
        Box("Band", (0, 21, 0), size=(12, 2, 12), paint=b.metal(BRASS)),
        Box("Console", (0, 23.5, 0), size=(24, 3, 18), paint=b.metal(COBALT)),
        Box("Pad", (0, 25.5, 0), size=(16, 1, 16), paint=b.metal(GRAPHITE, 1)),
        Box("Lamp", (0, 23.5, 9.5), size=(10, 1, 1),
            paint=b.shell(EMERALD if state == "On" else AMBER, 4 if state else 1), shading="fullbright"),
    ]
    for i, side in enumerate((-1, 1)):
        parts += [
            Box(f"Cradle{i}", (9 * side, 26, 0), size=(2, 2, 14), paint=b.metal(COPPER)),
            Box(f"Bar{i}", (5.5 * side, 13, 0), size=(1, 12, 4), paint=b.metal(STEEL)),
            Box(f"Stop{i}", (0, 26, 8 * side), size=(12, 2, 2), paint=b.metal(BRASS)),
        ]
        for j, end in enumerate((-1, 1)):
            parts.append(Box(f"Rivet{i}{j}", (10 * side, 25.5, 8 * end), size=(2, 1, 2), paint=b.metal(STEEL)))
    return parts


def outfit_stand(state):
    """A blue enamel valet with a crown, saddle and four copper pegs."""
    parts = [
        Box("Shoe", (0, 1, 0), size=(24, 2, 14), paint=b.metal(STEEL)),
        Box("Plinth", (0, 2.5, 0), size=(20, 1, 12), paint=b.metal(BRASS)),
        Box("Stem", (0, 14, -2), size=(4, 22, 4), paint=b.metal(COBALT)),
        Box("Belt", (0, 11, 0), size=(12, 2, 6), paint=b.metal(COPPER)),
        Box("Buckle", (0, 11, 3.5), size=(4, 3, 1), paint=b.metal(BRASS)),
        Box("Shoulders", (0, 21, 0), size=(20, 4, 6), paint=b.metal(COBALT)),
        Box("Lapels", (0, 20, 3.5), size=(8, 2, 1), paint=b.metal(IVORY)),
        Box("Neck", (0, 24, 0), size=(5, 2, 5), paint=b.metal(COPPER)),
        Box("Crown", (0, 27, 0), size=(8, 4, 8), paint=b.metal(COBALT)),
        Box("Cap", (0, 30, 0), size=(6, 2, 6), paint=b.metal(BRASS)),
    ]
    for i, s in enumerate((-1, 1)):
        parts += [
            Box(f"Epaulet{i}", (10 * s, 21, 0), size=(4, 3, 7), paint=b.metal(BRASS)),
            Box(f"Sleeve{i}", (10 * s, 18, 0), size=(3, 4, 4), paint=b.metal(COBALT)),
            Box(f"Cuff{i}", (10 * s, 15, 1), size=(4, 2, 6), paint=b.metal(COPPER)),
            Box(f"Leg{i}", (4 * s, 6.5, 0), size=(3, 7, 4), paint=b.metal(COBALT)),
            Box(f"Pin{i}", (4 * s, 5, 3), size=(2, 2, 4), paint=b.metal(COPPER)),
            Box(f"Hinge{i}", (6 * s, 21, 3.5), size=(2, 2, 1), paint=b.metal(STEEL)),
        ]
    return parts


def item_placard(state):
    """A square enamel sample tray with brass retaining clips and a status light."""
    active = state == "On"
    parts = [
        Box("Mount", (0, 16, -15), size=(20, 20, 2), paint=b.metal(COPPER, 1)),
        Box("Tray", (0, 16, -13), size=(24, 24, 2), paint=b.metal(COBALT)),
        Box("Felt", (0, 16, -11.5), size=(20, 20, 1), paint=b.metal(GRAPHITE, 1)),
        Box("Lamp", (0, 5, -9.5), size=(8, 2, 1), paint=b.shell(EMERALD if active else RED, 4 if active else 1),
            shading="fullbright"),
    ]
    for i, a in enumerate((-1, 1)):
        parts.extend([
            Box(f"Rail{i}", (0, 16 + 11 * a, -11), size=(24, 2, 2), paint=b.metal(BRASS)),
            Box(f"Trim{i}", (11 * a, 16, -11), size=(2, 20, 2), paint=b.metal(BRASS)),
            Box(f"Clip{i}", (9 * a, 16, -9), size=(4, 6, 2), paint=b.metal(STEEL)),
        ])
        for j, corner in enumerate((-1, 1)):
            parts.append(Box(f"Pin{i}{j}", (10 * a, 16 + 10 * corner, -9.5), size=(2, 2, 1), paint=b.metal(COPPER)))
    return parts


def workshop_sign(state):
    """The central blackboard is recessed between four brass cleats."""
    parts = [
        Box("Back", (0, 16, -15), size=(30, 22, 2), paint=b.metal(COPPER, 1)),
        Box("Case", (0, 16, -13), size=(32, 24, 2), paint=b.metal(COBALT)),
        Box("Slate", (0, 16, -11.5), size=(28, 18, 1), paint=b.metal(GRAPHITE, 0)),
    ]
    for i, side in enumerate((-1, 1)):
        parts += [
            Box(f"Rim{i}", (0, 16 + 10 * side, -11), size=(30, 2, 2), paint=b.metal(BRASS)),
            Box(f"Trim{i}", (15 * side, 16, -11.5), size=(2, 18, 1), paint=b.metal(COPPER)),
            Box(f"Grip{i}", (0, 16 + 11.5 * side, -11), size=(8, 1, 2), paint=b.metal(STEEL)),
        ]
        for j, end in enumerate((-1, 1)):
            parts.append(Box(f"Pin{i}{j}", (13 * side, 16 + 10 * end, -9.5), size=(2, 2, 1),
                             paint=b.metal(STEEL)))
    return parts


def board(state):
    """Keep centres sixteen apart across the joint between any two modules."""
    shell = [
        *sh.slab("Bearing", sh.disc(14), 4, 6, b.metal(STEEL)),
        *sh.slab("Back", sh.rounded(30, 30, (3, 2, 1)), 6, 8, b.metal(BRASS)),
        *sh.slab("Frame", sh.rounded(32, 32), 8, 13, b.metal(COBALT)),
    ]
    parts = [
        drive(True),
        sh.standing("Body", (0, 16, 0), "+Z", shell),
        Box("Readout", (0, 16, 14), size=(32, 22, 2), shading="fullbright",
            paint={"front": message(state[5:]) if state.startswith("Glyph") else readout(state[5:], False),
                   "*": b.plain(GRAPHITE)}),
    ]
    for i, side in enumerate((-1, 1)):
        parts += [
            Box(f"Rail{i}", (0, 16 + side * 12, 14.5), size=(30, 2, 3), paint=b.metal(BRASS)),
            Box(f"Enamel{i}", (0, 16 + side * 14, 14), size=(28, 2, 2), paint=b.metal(COBALT)),
            Box(f"Clip{i}", (0, 16 + side * 14, 15.5), size=(6, 2, 1), paint=b.metal(STEEL)),
        ]
    return parts


@b.painter
def filament(face, w, h, seed, glyph, ink=None):
    """Two independent letters fit behind the copper pins of one tube."""
    panel = px.fill(w, h, GRAPHITE, 0)
    x, y = px.grid(w, h)
    for stroke in GLYPHS[glyph].split(","):
        points = [(.5 + int(a), 1.5 + int(c)*2) for a, c in stroke.split()]
        for (ax, ay), (bx, by) in zip(points, points[1:] or points):
            dx, dy = bx - ax, by - ay
            t = np.clip(((x - ax) * dx + (y - ay) * dy) / max(1, dx * dx + dy * dy), 0, 1)
            distance = (x - ax - t * dx) ** 2 + (y - ay - t * dy) ** 2
            panel[distance < .75, :3] = AMBER(AMBER.top) if ink is None else ink(3)
    return panel


def display_inks(name, looks):
    """Pack 20 wool inks into each character sheet. Select the colour with one shared UV layout per ink."""
    from power_colours import WOOL, material
    seed = b._made[0]
    glowing = name == TUBE
    for glyph in GLYPHS:
        sheet = []
        for i, (wool, code) in enumerate(WOOL.items()):
            ink = material(wool, code)
            model = Model([Box("Letter", (0, 16, 0), size=(8, 16, 1), shading="fullbright" if glowing else "standard",
                               paint={"front": filament(glyph, ink), "*": b.plain(GRAPHITE)})])
            model.pack()
            h, w, _ = model.texture.shape
            assert (w, h) == (32, 16)
            sheet.append(model.texture)
            colour = wool.replace("_", "")
            mesh_id = f"{BASE}/{'Lit' if glowing else 'Matte'}_{colour}.blockymodel"
            if glyph == "A":
                mesh = model.to_json()
                for layout in mesh["nodes"][0]["shape"]["textureLayout"].values():
                    layout["offset"]["x"] += (i % 4) * w
                    layout["offset"]["y"] += (i // 4) * h
                b.write_small_json(COMMON / mesh_id, mesh)
            texture = f"{BASE}/Ink_{glyph}.png"
            looks[f"Ink{colour}Glyph{glyph}"] = {"CustomModel": mesh_id,
                "CustomModelTexture": [{"Texture": texture, "Weight": 1}]}
        if glowing:
            assert len(sheet) == 20
            save_png(np.vstack([np.hstack(sheet[i:i+4]) for i in range(0, 20, 4)]), COMMON / texture)
    b._made[0] = seed


def tube(state):
    """Amber filaments in a tall, shouldered glass bottle with brass pin sockets."""
    if state.startswith("Glyph"):
        return [Box("Filament", (0, 16, 0), size=(8, 16, 1), shading="fullbright",
                    paint={"front": filament(state[5:]), "*": b.plain(GRAPHITE)})]
    parts = base(26, 20)
    parts += [
        *sh.slab("Socket", sh.rounded(24, 16), 6, 8, b.metal(BRASS)),
        *sh.slab("Glass", sh.rounded(22, 14, (4, 2, 1)), 8, 28, b.metal(COBALT, 1)),
        *sh.slab("Shoulder", sh.rounded(20, 12), 28, 29, b.metal(COBALT, 2)),
        *sh.slab("Top", sh.rounded(16, 10), 29, 30, b.metal(BRASS)),
        Box("Tip", (0, 31, 0), size=(6, 2, 4), paint=b.metal(COPPER)),
        Box("Digit", (0, 18, 7.5), size=(18, 20, 1), shading="fullbright",
            paint={"front": readout(state[5:], True), "*": b.plain(COBALT)}),
        Box("Rear", (0, 18, -7.5), size=(14, 16, 1),
            paint={"back": vents(), "*": b.plain(BRASS)}),
    ]
    for x in (-1, 1):
        parts += [
            Box(f"Pin{x}", (11.5 * x, 17, 0), size=(1, 18, 4), paint=b.metal(COPPER)),
            Box(f"Cap{x}", (11.5 * x, 26.5, 0), size=(1, 1, 6), paint=b.metal(BRASS)),
        ]
    return parts


LENSES = {
    "": (GRAPHITE, None), "Red": (CABLE_RED, "#F32"), "Amber": (AMBER, "#FB4"),
    "Green": (EMERALD, "#3E7"), "Blue": (COBALT, "#48F"),
}


@b.spatial
def fresnel(face, w, h, where, seed, ramp):
    """Bright flutes wrap all the way round the beacon with a glint above each rib."""
    u, y = sh.wall_coords(face, where)
    row = np.floor(y - 9).astype(int) % 5
    tones = np.choose(row, [0, 1, 2, 3, 2]) + (np.floor(u) % 6 == 1)
    img = px.image(ramp, np.minimum(tones, 2) if ramp == GRAPHITE else tones + 1)
    if ramp != GRAPHITE:
        img[(row == 3) & (np.floor(u) % 6 == 1), :3] = IVORY(3)
        if ramp == COBALT:
            img[(row == 3) & (np.floor(u) % 6 != 1), :3] = TEAL(2)
    return img


def lamp(state):
    ramp = LENSES[state][0]
    parts = base(24, 24, (-1, 1), bool(state))
    lobe = sh.rounded(20, 20, (6, 4, 3, 2, 1, 1))
    lip = sh.rounded(22, 22, (6, 4, 3, 2, 1, 1))
    parts += [
        *sh.slab("Flange", lip, 6, 8, b.metal(BRASS)),
        *sh.slab("Seat", lobe, 8, 9, b.metal(GRAPHITE)),
        *sh.slab("Lens", lobe, 9, 24, {"top": glass(ramp), "bottom": glass(ramp),
                                        "*": fresnel(ramp)}, shading="fullbright"),
        *sh.slab("Cap", lip, 24, 26, b.metal(BRASS)),
        *sh.slab("Lid", sh.disc(18), 26, 28, b.metal(COBALT)),
        *sh.slab("Rim", sh.disc(12), 28, 29, b.metal(BRASS)),
        *sh.slab("Jewel", sh.rounded(10, 10), 29, 31, glass(ramp), shading="fullbright"),
    ]
    for i, (x, z) in enumerate(b.CORNERS):
        parts.append(Box(f"Guard{i}", (8 * x, 16, 8 * z), size=(2, 16, 2), paint=b.metal(BRASS, 2)))
    return parts


@b.spatial
def hours(face, w, h, where, seed):
    """Twelve inlaid hour marks on a midnight blue field. The quarter hours have long batons."""
    x, y, _ = where.transpose(2, 0, 1)
    y = y - 20
    radius = np.hypot(x, y)
    img = px.image(COBALT, np.where(radius > 9.2, 0, np.where(radius < 6.5, 2, 1)))
    for i in range(12):
        theta = math.pi * i / 6
        u = x * math.cos(theta) - y * math.sin(theta)
        v = x * math.sin(theta) + y * math.cos(theta)
        quarter = i % 3 == 0
        stroke = (abs(u) < (.8 if quarter else .7)) & (v >= (7 if quarter else 7.5)) & (v < 10)
        img[stroke, :3] = IVORY(3) if quarter else BRASS(4)
    return img


SONGBIRDS = {"Sunfinch": 0, "Moonowl": 6}


def songbird(night):
    plumage, bib = (TEAL, IVORY) if night else (RED, AMBER)
    parts = [
        Box("Belly", (0, 0, 0), size=(6, 5, 4), paint=b.metal(plumage)),
        Box("Breast", (0, -.5, 2.5), size=(4, 4, 1), paint=b.metal(bib)),
        Box("Head", (0, 4.5, .5), size=(8 if night else 6, 4, 5), paint=b.metal(plumage)),
        Box("Bill", (0, 3.5, 3.5), size=(2, 1, 3), paint=b.metal(BRASS)),
        Box("Perch", (0, -4, 0), size=(14, 1, 4), paint=b.metal(BRASS)),
        Box("Slide", (0, -4, -4), size=(6, 1, 4), paint=b.metal(STEEL)),
    ]
    for side in (-1, 1):
        parts += [
            Box(f"Claw{side}", (side * 1.5, -3, 1), size=(1, 1, 3), paint=b.metal(COPPER)),
            Box(f"Wing{side}", (side * 4, 0, 0), size=(2, 4, 3), paint=b.metal(COBALT if night else COPPER)),
            Box(f"Mask{side}", (side * 2, 5, 3.5), size=(2, 2, 1), paint=b.metal(IVORY)),
            Box(f"Eye{side}", (side * 1.5, 4.5, 4.5), size=(1, 1, 1),
                paint=b.solid(AMBER if night else GRAPHITE, 3), shading="fullbright"),
        ]
        if night:
            parts.append(Box(f"Tuft{side}", (side * 3, 7, 0), size=(2, 1, 2), paint=b.metal(TEAL)))
    return Node("Singer", (0, 21, 13), children=parts)


def clock(state):
    hour = SONGBIRDS[state] if state in SONGBIRDS else int(state[4:]) if state else 0
    frame = b.Frame((0, 16, 0), sh.FACING["+Z"])
    end = b.bar_end(frame)
    axle = sh.slab("Spindle", b.SHAFT, -16, -9, {"top": end, "bottom": end, "*": b.shaft_wall(frame)})
    case = [
        *sh.slab("Back", sh.disc(22), -5, -3, b.metal(BRASS)),
        *sh.slab("Shell", sh.disc(24), -3, 5, b.metal(COBALT)),
        *sh.slab("Bezel", sh.disc(24), 5, 7, b.metal(BRASS)),
        *sh.slab("Face", sh.disc(20), 7, 8, {"top": hours(), "*": b.plain(COBALT)}, shading="fullbright"),
    ]
    pendulum = [
        Box("Rod", (0, -2, 0), size=(2, 4, 2), paint=b.metal(STEEL)),
        Box("Bob", (0, -5.5, 0), size=(5, 3, 3), paint=b.metal(BRASS)),
        Box("Stone", (0, -5.5, 2), size=(3, 2, 1), paint=b.metal(RED)),
    ]
    parts = [
        sh.standing("Rotor", (0, 16, 0), "+Z", axle, spin="Rotor"),
        sh.standing("Socket", (0, 16, 0), "+Z", [
            *sh.slab("Seat", sh.disc(12), -9, -6, b.metal(BRASS)),
            *sh.slab("Lip", sh.disc(14), -6, -5, b.metal(STEEL)),
        ]),
        sh.standing("Drum", (0, 20, 0), "+Z", case),
        Node("Hour", (0, 20, 8.5), rot=quat("z", -hour * 30), children=[
            Box("Arm", (0, 3, 0), size=(2, 6, 1), paint=b.shell(BRASS, 4), shading="fullbright"),
            Box("Tip", (0, 6.5, 0), size=(2, 1, 1), paint=b.solid(IVORY, 3), shading="fullbright"),
        ]),
        Box("Pin", (0, 20, 9.5), size=(4, 4, 1), paint=b.metal(BRASS)),
        Box("Cabochon", (0, 20, 10.5), size=(2, 2, 1), paint=b.metal(RED)),
        Box("Hook", (0, 9.5, 8.5), size=(4, 2, 3), paint=b.metal(BRASS)),
        Node("Pendulum", (0, 10.5, 11), children=pendulum),
        *sh.slab("Sole", sh.rounded(26, 18), 1, 2, b.metal(BRASS)),
        *sh.slab("Plinth", sh.rounded(24, 16), 2, 3, b.metal(COBALT)),
        Box("Output", (0, .5, 0), size=(8, 1, 16), paint=b.metal(RED)),
    ]
    for side in (-1, 1):
        parts += [
            Box(f"Foot{side}", (9 * side, .5, 0), size=(6, 1, 14), paint=b.metal(STEEL)),
            Box(f"Pier{side}", (8.5 * side, 9, 0), size=(4, 12, 8), paint=b.metal(COBALT)),
            Box(f"Cuff{side}", (9 * side, 5, 0), size=(6, 2, 10), paint=b.metal(BRASS)),
            Box(f"Inlay{side}", (9 * side, 9, 4.5), size=(2, 6, 1), paint=b.metal(BRASS)),
        ]
    if state in SONGBIRDS:
        parts.append(songbird(state == "Moonowl"))
    return parts


# Display rows keep a constant pitch. Only the board's turning teeth need the clearance
# past the block edge that the other small cogwheels use. Its hitbox stays inside.
BOUNDS = {
    STAND: [((-11, 0, -9), (11, 5, 9)), ((-6, 5, -6), (6, 22, 6)), ((-12, 22, -10), (12, 27, 10))],
    OUTFIT: [((-12, 0, -7), (12, 3, 7)), ((-6, 3, -4), (6, 14, 5)),
             ((-12, 14, -4), (12, 23, 5)), ((-4, 23, -4), (4, 31, 4))],
    PLACARD: [((-12, 4, -16), (12, 28, -9))],
    SIGN: [((-16, 4, -16), (16, 28, -10)), ((-14, 5, -10), (14, 7, -9)), ((-14, 25, -10), (14, 27, -9))],
    RADIO: [((-13, 0, -12), (13, 6, 12)), ((-11, 6, -8), (11, 20, 10)),
            ((-10, 20, -12), (10, 24, 7)), ((-4, 24, -7), (4, 31, 1))],
    OBSERVER: [((-12, 0, -10), (12, 6, 10)), ((-3, 0, -16), (3, 2, 16)),
               ((-9, 7, -16), (9, 25, -8)), ((-12, 6, -8), (12, 26, 9)),
               ((-14, 21, -6), (14, 23, 4)), ((-7, 11, 9), (7, 21, 13)), ((-5, 26, -6), (5, 29, 2))],
    LINK: [((-11, 0, -10), (11, 6, 10)), ((-3, 0, -16), (3, 2, -10)), ((-9, 6, -16), (9, 24, -5)),
           ((-11, 6, -5), (11, 22, 9)), ((-6, 22, -5), (6, 30, 7))],
    BOARD: [((-4, 12, -16), (4, 20, -4)), ((-16, 0, -4), (16, 32, 4)),
            ((-7, 9, 4), (7, 23, 6)), ((-16, 0, 6), (16, 32, 16))],
    TUBE: [((-13, 0, -10), (13, 6, 10)), ((-3, 0, -16), (3, 2, -10)),
           ((-12, 6, -8), (12, 28, 8)), ((-10, 28, -6), (10, 30, 6)), ((-3, 30, -2), (3, 32, 2))],
    LAMP: [((-12, 0, -12), (12, 6, 12)), ((-3, 0, -16), (3, 2, 16)),
           ((-11, 6, -11), (11, 26, 11)), ((-9, 26, -9), (9, 28, 9)), ((-6, 28, -6), (6, 31, 6))],
    CLOCK: [((-13, 0, -9), (13, 3, 9)), ((-11, 3, -5), (11, 12, 5)),
            ((-5, 3, 5), (5, 11, 14)), ((-12, 10, -5), (12, 30, 9)),
            ((-6, 30, -3), (6, 32, 7)), ((-2, 18, 9), (2, 22, 11)),
            ((-7, 9, -9), (7, 23, -5)), ((-4, 12, -16), (4, 20, -9))],
}

# Workbench, Tinkering. A single craft makes a pair of links or boards, or a row of four tubes.
RECIPES = {
    STAND: (1, [("Kinetic_Plate_Bronze", 2), ("Kinetic_Shaft", 1), ("Ingredient_Bar_Iron", 1)]),
    OUTFIT: (1, [("Kinetic_Plate_Bronze", 1), ("Ingredient_Stick", 4), ("Ingredient_Bar_Iron", 1)]),
    PLACARD: (2, [("Kinetic_Plate_Bronze", 1), ("Ingredient_Stick", 2), ("Ingredient_Crystal_Red", 1)]),
    SIGN: (2, [("Kinetic_Plate_Copper", 1), ("Ingredient_Stick", 2), ("Ingredient_Charcoal", 1)]),
    RADIO: (2, [("Kinetic_Plate_Bronze", 1), ("Ingredient_Bar_Copper", 2), ("Ingredient_Crystal_Red", 1)]),
    REMOTE: (1, [("Kinetic_Wireless_Link", 1), ("Kinetic_Plate_Iron", 1), ("Ingredient_Stick", 2)]),
    OBSERVER: (1, [("Kinetic_Plate_Bronze", 1), ("Ingredient_Crystal_Cyan", 1), ("Ingredient_Crystal_Red", 1)]),
    LINK: (1, [("Kinetic_Wireless_Link", 1), ("Kinetic_Control_Circuit", 1), ("Kinetic_Plate_Bronze", 1)]),
    BOARD: (2, [("Kinetic_Cogwheel", 2), ("Kinetic_Plate_Iron", 2), ("Kinetic_Control_Circuit", 1)]),
    TUBE: (4, [("Ingredient_Crystal_Yellow", 2), ("Ingredient_Bar_Copper", 2)]),
    LAMP: (1, [("Kinetic_Plate_Copper", 1), ("Ingredient_Crystal_Red", 1), ("Ingredient_Crystal_Yellow", 1)]),
    CLOCK: (1, [("Kinetic_Timer", 1), ("Kinetic_Shaft", 1), ("Kinetic_Plate_Bronze", 1)]),
}

# Builder, additional states and the static reading to show in hand and in inventory.
BLOCKS = {
    RADIO: (wireless, ["On", "Receive", "ReceiveOn"], "On"),
    OBSERVER: (observer, ["On"], "On"),
    LINK: (display_link, ["On"], "On"),
    BOARD: (board, [f"Value{i:02d}" for i in range(100)] + ["Glyph" + key for key in GLYPHS], "Value24"),
    TUBE: (tube, [f"Value{i}" for i in range(10)] + [f"Value{i:02d}" for i in range(100)]
           + ["ValueRed", "ValueAmber", "ValueGreen"] + ["Glyph" + key for key in GLYPHS], "Value7"),
    LAMP: (lamp, list(LENSES)[1:], "Amber"),
    CLOCK: (clock, [f"Hour{i}" for i in range(1, 12)] + list(SONGBIRDS), "Hour2"),
    SIGN: (workshop_sign, [], ""),
    PLACARD: (item_placard, ["On"], "On"),
    STAND: (control_stand, ["On"], ""),
    OUTFIT: (outfit_stand, [], ""),
}
DRIVES = {
    CLOCK: {"Shape": "Back", "Axis": "Z", "Impact": 1},
    BOARD: {"Shape": "Back_Cog", "Axis": "Z", "Teeth": b.COG_TEETH},
}


def swing(degrees):
    return quat("z", 28 * math.sin(math.radians(degrees)))


def movement(name):
    if name == RADIO:
        return anim.turns({"Scanner": ("y", 1)}, frames=72)
    motion = anim.turns({"Rotor": ("z", 1)})
    if name == CLOCK:
        keys = [{"time": frame, "delta": dict(zip("xyzw", swing(frame * 6))), "interpolationType": "linear"}
                for frame in range(0, 60, 3)]
        motion["nodeAnimations"]["Pendulum"] = anim._track(orientation=keys)
    return motion


def poses(name):
    for angle in (10, 22.5, 40, 90, 270):
        if name == RADIO:
            yield {"Scanner": quat("y", angle)}
        elif name == BOARD:
            yield {"Rotor": quat("z", angle)}
        elif name == CLOCK:
            yield {"Rotor": quat("z", angle), "Pendulum": swing(angle)}


def interaction(action):
    return {"RequireNewClick": True, "Interactions": [{"Type": action}]}


def item(name, carried, icon_model=None):
    key = "Kinetic_" + name
    portable = name == REMOTE
    icon = f"Icons/ItemsGenerated/{key}.png"
    count, materials = RECIPES[name]
    key_poses = [{"Key": (0, 0, -d)} for d in (.5, 1, KEY_TRAVEL)] if portable else ()
    b.write_report(key + "_Held", carried, RAMPS, key_poses)
    save_png(b.render_icon(icon_model or carried, yaw=-28, pitch=19, margin=.05), COMMON / icon)
    return {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Tools" if portable else "Infinite.Signals"],
        "Icon": icon,
        "IconProperties": {"Scale": .8 if portable else .6, "Rotation": [22.5, 45, 22.5],
                           "Translation": [0, -4 if portable else -12]},
        "PlayerAnimationsId": key if portable else "Block",
        **b.held_item(b.KINETIC, key, carried, miniature=name == BOARD),
        "Recipe": {
            "Input": [{"ItemId": material, "Quantity": n} for material, n in materials],
            "OutputQuantity": count,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
    }


def build_block(name):
    key = "Kinetic_" + name
    make, variants, example = BLOCKS[name]
    looks = {}
    models = {}
    carried = None
    clock_texture = None
    path = f"{BASE}/{name}_Spin.blockyanim"
    if name == RADIO or name in DRIVES:
        write_json(COMMON / path, movement(name))
    for state in ["", *variants]:
        # A change in the readout must never change a rivet or a highlight on the casing.
        b._made[0] = 41000 + list(BLOCKS).index(name) * 200
        model = Model(make(state))
        model.pack()
        label = name + ("_" + state if state else "")
        if state == example:
            carried = model
        mesh = model.to_json()
        # Only the wireless port and the clock hand change position between states.
        geometry = label if name == CLOCK else name
        if name == TUBE and state.startswith("Glyph"):
            geometry = name + "_Filament"
        if name == RADIO and state.startswith("Receive"):
            geometry = name + "_Receive"
        if geometry not in models:
            if name == RADIO or name in DRIVES:
                assert sh.count_nodes(model.nodes) <= 143, label
            models[geometry] = mesh
            b.write_small_json(COMMON / f"{BASE}/{geometry}.blockymodel", mesh)
        else:
            assert models[geometry] == mesh, label
        b.write_report(label, model, RAMPS, poses(name) if state in ("", "Receive") else ())
        singer = name == CLOCK and state in SONGBIRDS
        skin = name if name == CLOCK and not singer else label
        if name != CLOCK or not state or singer:
            save_png(model.texture, COMMON / f"{BASE}/{skin}.png")
            if name == CLOCK and not state:
                clock_texture = model.texture
        else:
            assert np.array_equal(clock_texture, model.texture)
        look = {"CustomModelTexture": [{"Texture": f"{BASE}/{skin}.png", "Weight": 1}]}
        if not state or geometry != name:
            look["CustomModel"] = f"{BASE}/{geometry}.blockymodel"
        if singer:
            chirp = f"{BASE}/Clock_Chime.blockyanim"
            motion = movement(CLOCK)
            motion["nodeAnimations"]["Singer"] = anim._track(position=[
                anim._offset(t, (0, height, 0)) for t, height in ((0, 0), (10, 2), (18, 0), (24, 1), (30, 0), (52, 0))])
            write_json(COMMON / chirp, motion)
            look.update(CustomModelAnimation=chirp, CustomModelAnimationSpeed=0, Looping=True)
        if name == RADIO and state.endswith("On"):
            look.update(CustomModelAnimation=path, Looping=True)
        if name == RADIO and state.startswith("Receive"):
            look["HitboxType"] = key + "_Receive"
        if name in DRIVES and not state:
            look.update(CustomModelAnimation=path, CustomModelAnimationSpeed=0, Looping=True)
        if name == LAMP and state:
            look["Light"] = {"Color": LENSES[state][1]}
        looks[state] = look

    assert carried is not None, (name, example)
    data = item(name, carried)
    components = {"KineticInstrument": {}}
    if name in DRIVES:
        components["InfiniteKinetic"] = DRIVES[name]
    data["BlockType"] = {
        "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "DoublePipe" if name in (RADIO, OBSERVER, SIGN, PLACARD) else "NESW",
        **looks.pop(""), "HitboxType": key, "State": {"Definitions": looks},
        "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#123D8F",
        "Gathering": {"Breaking": {"GatherType": "Benches"}}, "BlockEntity": {"Components": components},
        "InteractionHint": "kinetic.interactionHints.instrument", "Interactions": {"Use": interaction("KineticInstrument")},
    }
    if name in (TUBE, BOARD):
        display_inks(name, looks)
    if name == OUTFIT:
        data["Categories"] = ["Infinite.Building"]
        data["BlockType"]["InteractionHint"] = "kinetic.interactionHints.outfit"
    if name == STAND:
        data["BlockType"]["InteractionHint"] = "kinetic.interactionHints.stand"
    if name == PLACARD:
        data["BlockType"]["InteractionHint"] = "kinetic.interactionHints.placard"
    if name == SIGN:
        data["BlockType"]["InteractionHint"] = "kinetic.interactionHints.sign"
    bounds = BOUNDS[name]
    if name == RADIO:
        receiver = [*bounds, ((-3, 0, 12), (3, 2, 16))]
        write_json(SERVER / f"Block/Hitboxes/Infinite/{key}_Receive.json", hitbox_json(receiver))
        bounds = [*bounds, ((-3, 0, -16), (3, 2, -12))]
    write_json(SERVER / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
    write_json(SERVER / f"Items/Infinite/{key}.json", data)
    if name == CLOCK:
        # On the bench a different view of the same mechanism distinguishes the one-shot version.
        key = "Kinetic_Surprise_Clock"
        data["TranslationProperties"] = {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")}
        data["Recipe"]["Input"] = [{"ItemId": "Kinetic_Clock", "Quantity": 1},
                                   {"ItemId": "Ingredient_Fire_Essence", "Quantity": 1}]
        data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
        save_png(b.render_icon(carried, yaw=28, pitch=19, margin=.05), COMMON / data["Icon"])
        write_json(SERVER / f"Items/Infinite/{key}.json", data)


def build_remote_control():
    seed = b._made[0]
    try:
        b._made[0] = 43000
        icon = Model(remote())
        icon.pack()
        carried = handset(icon.nodes)
        carried.pack()
        data = item(REMOTE, carried, icon)
        first = PRESS_PATH + "_FPS.blockyanim"
        third = PRESS_PATH + ".blockyanim"
        write_json(COMMON / first, press(True))
        write_json(COMMON / third, press(False))
        animations = {"Parent": "Item", "Animations": {"Press": {
            "FirstPerson": first, "ThirdPerson": third, "ThirdPersonMoving": third,
            "BlendingDuration": .03, "Looping": False,
        }}}
        write_json(SERVER / f"Animations/Kinetic_{REMOTE}.json", animations)
        # Only a successful server-side pulse starts the gesture. Tuning never triggers it.
        primary = interaction("KineticRemote")
        primary["ClickQueuingTimeout"] = PRESS_SECONDS
        primary["Interactions"][0]["Next"] = {
            "Type": "Simple", "RunTime": PRESS_SECONDS,
            "Effects": {"ItemAnimationId": "Press", "ClearAnimationOnFinish": True},
        }
        data.update(MaxStack=1, Interactions={"Primary": primary, "Secondary": interaction("KineticRemoteTune")})
        write_json(SERVER / f"Items/Infinite/Kinetic_{REMOTE}.json", data)
    finally:
        b._made[0] = seed


def build_instruments():
    seed = b._made[0]
    try:
        from infinite_art.sign_screen import build_screen
        build_screen()
        build_remote_control()
        for name in BLOCKS:
            build_block(name)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_instruments()
