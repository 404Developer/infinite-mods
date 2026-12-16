"""The standing control desk. The operator looks along +Z, with +X on the left."""

import numpy as np

import build as b
import rail_fittings as fit
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Node, quat
from infinite_art.pixel import BRASS, COBALT, COPPER, EMERALD, GRAPHITE, IVORY, RED, STEEL, TEAL
from railway import SIGNS, model, part

# The drive switches sit inside metal surrounds. Include those in the target so
# the operator can use the whole rocker, including the rim, from either side.
DRIVE = (("Reverse", RED, 10), ("Brake", BRASS, 0), ("Ahead", EMERALD, -10))
STROKE = 1
COMMANDS = tuple(row[0] for row in DRIVE) + ("Horn",)
SOLIDS = (
    ((-12, 0, -5), (12, 3, 11)),             # foot
    ((-9, 3, -3), (9, 18, 9)),               # column
    ((-16, 18, -10), (16, 25, 14)),          # case
    ((-14, 25, 3), (14, 26, 14)),            # instrument shelf
    *[((x - 4, 25, -8), (x + 4, 29, 2)) for _, _, x in DRIVE],
    ((-6, 26, 4), (6, 32, 14)),              # horn
    ((7, 26, 4), (14, 30, 13)),              # pressure gauge
    ((-14, 26, 4), (-7, 32, 13)),            # regulator
)


@b.painter
def legend(face, w, h, seed, name, colour, pressed):
    """White direction arrows and a pair of dark brake shoes viewed from the aisle."""
    x, y = px.grid(w, h)
    tone = 1 if name == "Ahead" else colour.key
    img = px.fill(w, h, colour, tone)
    px.raised(img, colour, 0, 0, w - 1, h - 1, colour.top if pressed else tone + 1, 0)
    if name == "Brake":
        for col in (1, 4):
            px.rect(img, GRAPHITE, 0, col, 2, col, 5)
            px.rect(img, BRASS, 4, col, 6, col, 6)
    else:
        center = abs(x - 2.5) < 1
        arrow = (center & (y >= 1) & (y <= 6)) | (y == 3) | ((y == 2) & (abs(x - 2.5) < 2))
        img[np.roll(arrow, 1, axis=0), :3] = GRAPHITE(0)
        img[arrow, :3] = IVORY(3)
        if name == "Reverse":
            img = img[::-1]
    # The top UV starts at the operator's near right corner.
    return img[::-1, ::-1]


@b.spatial
def horn_legend(face, w, h, where, seed, pressed):
    """One dark blue trumpet and two curved sound lines across the stepped ivory button."""
    x = np.floor(6 - where[..., 0]).astype(int)
    y = np.floor(14 - where[..., 2]).astype(int)
    height = abs(y - 4.5)
    edge = ((x == 0) | (x == 11) | (y == 0) | (y == 9))
    img = px.image(IVORY, np.where(edge, np.where(y < 5, 3, 1), 2))
    speaker = ((x >= 1) & (x <= 3) & (height < 1)) | ((x >= 3) & (x <= 5) & (height < x - 2))
    waves = ((x == 7) & (height < 2)) | ((x == 10) & (height < 2))
    waves |= ((x == 9) & (height == 2.5)) | ((x == 8) & (height == 3.5))
    img[speaker, :3] = COBALT(1)
    img[waves, :3] = TEAL(1) if pressed else COBALT(2)
    if pressed:
        img[edge, :3] = TEAL(3)
    return img


@b.painter
def dial(face, w, h, seed, command):
    """A brass-bezelled direction indicator set in the column below the keys."""
    x, y = px.grid(w, h)
    u, v = x + .5 - w / 2, y + .5 - h / 2
    radius = np.hypot(u, v)
    img = px.fill(w, h, GRAPHITE, 0)
    img[radius < 5.45, :3] = BRASS(1)
    img[(radius < 5.45) & (u + v < 0), :3] = BRASS(4)
    img[radius < 4.35, :3] = GRAPHITE(2)
    img[radius < 3.8, :3] = IVORY(2)
    for offset, ink in ((-3, RED), (0, GRAPHITE), (3, EMERALD)):
        px.put(img, ink, 2, 5 + offset, 2 + abs(offset) // 2)
    d = {"Reverse": -1, "Ahead": 1}.get(command, 0)
    for tick in ((2, 5), (3, 3), (7, 3), (8, 5), (3, 7), (7, 7)):
        px.put(img, STEEL, 1, *tick)
    for i in range(3):
        px.put(img, GRAPHITE, 0, 5 + d * i, 5 - i + (abs(d) * i // 2))
    px.put(img, RED, 2, 5, 5)
    for i in (1, 9):
        for j in (1, 9):
            px.put(img, BRASS, 3, i, j)
    return img


@b.painter
def wing(face, w, h, seed):
    """Ivory wings flank a brass bearing on the forward face of the cast stand."""
    img = px.fill(w, h, COBALT, 1)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for i in range(3):
        px.rect(img, IVORY, 3 - i // 2, 1 + i, 2 + i * 2, w - 2 - i, 2 + i * 2)
    for i in range(6):
        k = abs(i - 2.5)
        px.rect(img, BRASS, 3 if i < 3 else 2, i + 4, int(k) + 1, i + 4, h - 2 - int(k))
    px.rivet(img, 6, 4, STEEL)
    return img


@b.painter
def cooling(face, w, h, seed):
    """Braced ventilator slots in the cobalt side cheeks."""
    img = px.fill(w, h, COBALT, 2)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for x in range(4, w - 4, 2):
        px.rect(img, GRAPHITE, 0, x, 1, x, 3)
        px.rect(img, COBALT, 3, x + 1, 2, x + 1, 3)
    for x in (1, w - 3):
        px.rivet(img, x, 1)
    return img


@b.painter
def bolted(face, w, h, seed):
    img = px.image(COBALT, 2 + px.tiles(*px.grid(w, h), seed, 3, 2, .3))
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for x in (1, w - 3):
        px.rivet(img, x, 1)
    for y in (1, 3):
        px.rect(img, BRASS, 4 if y == 1 else 2, 4, y, w - 5, y)
    return img


@b.painter
def heel(face, w, h, seed):
    img = px.fill(w, h, STEEL, 2)
    px.raised(img, STEEL, 0, 0, w - 1, h - 1)
    for x in (1, w - 3):
        px.rivet(img, x, 1)
    px.rect(img, GRAPHITE, 1, 1, 4, w - 2, 4)
    return img


def pedestal(command):
    parts = [
        *sh.slab("Foot", sh.rounded(24, 16, (3, 1)), 0, 2, b.metal(GRAPHITE), centre=(0, 3)),
        # Flush floor trim reaches the second pad on a compact wagon without blocking the aisle.
        part("Heel", (0, .5, -8), (8, 1, 6), STEEL, top=heel()),
        *sh.slab("Flange", sh.rounded(22, 14), 2, 3, b.metal(BRASS), centre=(0, 3)),
        part("Socket", (0, 4, 3), (18, 2, 12), STEEL),
        part("Column", (0, 10.5, 3), (14, 11, 10), COBALT),
        part("Direction", (0, 10.5, -2.5), (11, 11, 1), BRASS, back=dial(command)),
        part("Badge", (0, 10.5, 8.5), (14, 11, 1), COBALT, front=wing()),
        part("Shoulder", (0, 17, 3), (18, 2, 12), BRASS),
    ]
    for side in SIGNS:
        for z in (0, 6):
            parts += [
                part("Ferrule", (8 * side, 6, z), (2, 2, 4), BRASS),
                part("Return", (8 * side, 10.5, z), (2, 7, 2), COPPER),
                part("Bush", (8 * side, 15, z), (2, 2, 4), BRASS),
            ]
    return parts


@b.painter
def telltale(face, w, h, seed, colour, pressed):
    """Jewelled pilot lights and the screwed escutcheons holding them."""
    x, y = px.grid(w, h)
    r = np.hypot(x + .5 - w / 2, y + .5 - h / 2)
    img = px.fill(w, h, COBALT, 1)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    img[r < 2.4, :3] = BRASS(3)
    img[r < 1.65, :3] = colour(3 if pressed else 1)
    img[(r < 1.65) & (y == 1), :3] = IVORY(3) if pressed else colour(3)
    for at in (0, w - 1):
        px.put(img, STEEL, 3, at, 2)
    return img


@b.spatial
def switchplate(face, w, h, where, seed):
    """Brushed steel switch panel with rolled brass edges."""
    x, z = where[..., 0], where[..., 2]
    edge = np.minimum(16 - abs(x), 12 - abs(z - 2))
    img = px.image(STEEL, 1 + px.tiles(x, z, seed, 4, 2, .35))
    img[edge < 1, :3] = BRASS(3)
    img[(edge < 1) & (z < -9), :3] = BRASS(4)
    seam = (abs(x - 5) < 1) | (abs(x + 5) < 1)
    img[seam & (z > -9) & (z < 3), :3] = GRAPHITE(1)
    img[seam & ((abs(z + 7) < 1) | (abs(z - 1) < 1)), :3] = BRASS(3)
    return img


def housing(command):
    parts = [
        *sh.slab("Tray", sh.rounded(30, 22), 18, 19, b.metal(BRASS), centre=(0, 2)),
        *sh.slab("Casting", sh.rounded(30, 22), 19, 24, b.metal(COBALT), centre=(0, 2)),
        *sh.slab("Panel", sh.rounded(32, 24), 24, 25,
                 {**b.metal(BRASS), "top": switchplate()}, centre=(0, 2)),
        *sh.slab("Shelf", sh.rounded(28, 11, (1,)), 25, 26, b.metal(GRAPHITE), centre=(0, 8.5)),
        part("Apron", (0, 21.5, 13.5), (26, 5, 1), COBALT, front=bolted()),
    ]
    for s in SIGNS:
        parts += [
            part("Vent", (s * 15.5, 21.5, 2), (1, 5, 18), COBALT, left=cooling(), right=cooling()),
            part("Divider", (s * 5, 21.5, -9.5), (2, 5, 1), STEEL),
        ]
    for name, colour, x in DRIVE:
        parts.append(part("Lamp", (x, 21.5, -9.5), (8, 5, 1), COBALT,
                          back=telltale(colour, command == name), lit=command == name))
    return parts


@b.painter
def guard(face, w, h, seed, pressed):
    img = px.fill(w, h, GRAPHITE, 1)
    px.rect(img, TEAL if pressed else STEEL, 2, 0, 1, 0, h - 2)
    for y in (1, h - 2):
        px.put(img, BRASS, 4, 0, y)
    return img


def rocker(name, colour, x, pressed):
    """Tilt each rocker toward the operator. The slot clears both ends throughout its stroke."""
    parts = []
    for side in SIGNS:
        parts += [
            part("Cheek", (x + side * 3.5, 26, -3), (1, 2, 10), GRAPHITE,
                 top=guard(pressed), lit=pressed),
            part("Pin", (x + side * 3.5, 27.5, -3), (1, 1, 2), BRASS),
            part("Stop", (x, 25.5, -3 + side * 4.5), (6, 1, 1),
                 TEAL if pressed else GRAPHITE, lit=pressed),
        ]
    cap = part("Key", (0, 0, 0), (6, 2, 7.75), colour,
               top=legend(name, colour, pressed), lit=pressed)
    cap.rot = quat("x", -7.25)
    parts.append(Node(name, (x, 27.5 - (STROKE if pressed else 0), -3), children=[cap]))
    return parts


def horn(pressed):
    """An ivory push button on a sprung brass collar, with room for a gloved hand."""
    collar = sh.rounded(12, 10)
    collar[2:-2, 2:-2] = False
    enamel = {**b.metal(IVORY), "top": horn_legend(pressed)}
    return [
        *sh.slab("BellSeat", collar, 26, 28, b.metal(BRASS), centre=(0, 9)),
        Node("Horn", (0, 29 - (STROKE if pressed else 0), 9), children=[
            part("Plunger", (0, -1, 0), (8, 2, 6), STEEL),
            *sh.slab("BellBand", sh.rounded(12, 10), 0, 1, b.metal(TEAL if pressed else GRAPHITE),
                     shading="fullbright" if pressed else "standard"),
            *sh.slab("BellCap", sh.rounded(12, 10), 1, 3, enamel,
                     shading="fullbright" if pressed else "standard"),
        ]),
    ]


@b.spatial
def manometer(face, w, h, where, seed, blowing):
    x, y = 10.5 - where[..., 0], 8.5 - where[..., 2]
    radius = np.hypot(x, y)
    img = px.image(BRASS, np.where(x + y < 0, 4, 2))
    img[radius < 3, :3] = GRAPHITE(0)
    img[(abs(x) == 2) & (y == 0), :3] = STEEL(2)
    img[(x == -1) & (y == -2), :3] = RED(3)
    hand = -1 if blowing else 1
    img[(x == -y * hand) & (y < 0) & (y >= -2), :3] = IVORY(3)
    img[radius < 1, :3] = RED(2)
    return img


def gauge(blowing):
    """An inset air gauge above the reverse key."""
    return [
        part("GaugeFoot", (10.5, 26.5, 8.5), (7, 1, 9), GRAPHITE),
        *sh.slab("Gauge", sh.rounded(7, 7, (2, 1)), 27, 30,
                 {**b.metal(BRASS), "top": manometer(blowing)}, centre=(10.5, 8.5)),
    ]


@b.painter
def notches(face, w, h, seed):
    img = px.fill(w, h, GRAPHITE, 0)
    for y in (1, 3, 5, 7):
        px.rect(img, STEEL, 2, 0, y, w - 1, y)
    px.rect(img, GRAPHITE, 1, 2, 0, 4, 8)
    for y, metal in ((2, RED), (4, BRASS), (6, EMERALD)):
        for x in (1, 5):
            px.put(img, metal, 3, x, y)
    return img


@b.painter
def scale(face, w, h, seed):
    """Colour-code the three throttle detents along the slot."""
    img = px.fill(w, h, GRAPHITE, 0)
    for row in (1, 3, 5, 7):
        px.put(img, STEEL, 3, 0, row)
    for row, ramp in ((2, RED), (4, BRASS), (6, EMERALD)):
        px.put(img, ramp, 3, 0, row)
    return img


@b.painter
def knurl(face, w, h, seed):
    x, y = px.grid(w, h)
    img = px.image(COPPER, 1 + (x % 2) + (y == 0))
    px.rect(img, IVORY, 2, 2, 0, 2, h - 1)
    return img


def regulator(travel):
    """The lever follows the selected direction along its notched slide."""
    parts = [
        part("Quadrant", (-10.5, 26.5, 8.5), (7, 1, 9), COBALT, top=notches()),
        Node("Throttle", (-10.5, 27, 8.5 + travel), children=[
            part("Stem", (0, 1.5, 0), (2, 3, 2), STEEL),
            part("Grip", (0, 4, 0), (5, 2, 3), COPPER, top=knurl(), back=knurl(), front=knurl()),
            *[part("Ferrule", (s * 3, 4, 0), (1, 2, 3), BRASS) for s in SIGNS],
        ]),
    ]
    for s in SIGNS:
        parts += [
            part("Rail", (-10.5 + 3 * s, 28.5, 8.5), (1, 3, 9), STEEL, top=scale()),
            # The fixed end stops keep the desk at full height even when the horn is down.
            part("Buffer", (-10.5, 28, 8.5 + 4 * s), (5, 2, 1), GRAPHITE),
            *[part("StopPin", (-10.5 + side * 3, 31, 8.5 + 4 * s), (1, 2, 1), BRASS)
              for side in SIGNS],
        ]
    return parts


def console(state):
    """Each animated model also has a static, fully depressed pose for train displays."""
    b._made[0] = 89400
    travel = {"Reverse": -2, "Ahead": 2}.get(state, 0)
    parts = pedestal(state) + housing(state)
    for name, colour, x in DRIVE:
        parts.extend(rocker(name, colour, x, name == state))
    parts.extend(horn(state == "Horn"))
    parts.extend(gauge(state == "Horn"))
    parts.extend(regulator(travel))
    moves = {}
    if state in COMMANDS:
        moves[state] = (0, STROKE, 0)
        if travel:
            moves["Throttle"] = (0, 0, -travel)
    body = model(parts)
    # A command changes the moving pieces only. Never let the display's reference bounds shift.
    assert np.allclose(body.bounds(), ((-16, 0, -11), (16, 32, 14)))
    assert sh.count_nodes(body.nodes) <= 143
    return body, SOLIDS, fit.motion(moves, 4) if moves else None


def build_train_controls():
    saved = b._made[0]
    try:
        # Old saves can refer to Occupied. Share the neutral mesh and texture for that state.
        fit.block("Train_Controls", COMMANDS + ("Occupied",), console, "controls", yaw=-155, pitch=42)
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build_train_controls()
