"""The standing control desk. The operator looks along +Z, with +X on the left."""

import numpy as np

import build as b
import rail_fittings as fit
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Node
from infinite_art.pixel import BRASS, COBALT, COPPER, EMERALD, GRAPHITE, IVORY, RED, STEEL, TEAL
from railway import SIGNS, model, part

# Label, enamel, centre X/Z, upper surface, width and depth in 32nds of a block.
SWITCHES = (
    ("Reverse", RED, 10, -2, 30, 8, 12),
    ("Brake", BRASS, 0, -2, 30, 8, 12),
    ("Ahead", EMERALD, -10, -2, 30, 8, 12),
    ("Horn", IVORY, 0, 10, 32, 10, 8),
)
STROKE = 2


@b.painter
def legend(face, w, h, seed, name, colour, pressed):
    """Paint in the operator's view. Top-face UVs start at the opposite corner."""
    x, y = px.grid(w, h)
    tone = 1 if name == "Ahead" else colour.key
    img = px.fill(w, h, colour, tone)
    px.raised(img, colour, 0, 0, w - 1, h - 1, colour.top if pressed else tone + 1, 0)
    if name == "Horn":
        # Narrow mouthpiece, flared bell and sound waves.
        px.rect(img, COBALT, 1, 1, 3, 3, 4)
        for i in range(3):
            px.rect(img, COBALT, 1, 3 + i, 3 - i, 3 + i, 4 + i)
        for row in (1, 6):
            px.put(img, COBALT, 2, 7, row)
        px.rect(img, COBALT, 2, 7, 3, 8, 4)
    elif name == "Brake":
        # The brake shoes leave a broad strip of bright gold between them.
        for at in (1, 5):
            px.rect(img, GRAPHITE, 0, at, 3, at + 1, 8)
            px.rect(img, GRAPHITE, 3, at, 3, at + 1, 3)
            px.rect(img, BRASS, 4, at, 9, at + 1, 9)
        px.rect(img, BRASS, 4, 1, 1, 6, 1)
    else:
        # Two high-contrast arrows point along the rails, independent of the livery.
        for row in (1, 6):
            d = np.minimum(np.abs(x - 3), np.abs(x - 4))
            tip = row + d
            ink = (x >= 1) & (x <= 6)
            if name == "Reverse":
                tip = h - 1 - tip - 1
            img[ink & (y == tip + 2), :3] = GRAPHITE(1)
            img[ink & ((y == tip) | (y == tip + 1)), :3] = IVORY(3)
    if pressed:
        px.raised(img, TEAL, 0, 0, w - 1, h - 1, 3, 2)
    return img[::-1, ::-1]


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
    """Small windows on the operator side repeat the active position at eye level."""
    img = px.fill(w, h, GRAPHITE, 0)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 3, 1)
    px.rect(img, colour, colour.top if pressed else 1, 2, 1, w - 3, 3)
    px.rect(img, IVORY if pressed else colour, 3, 2, 1, w - 3, 1)
    return img


@b.spatial
def switchplate(face, w, h, where, seed):
    x, z = where[..., 0], where[..., 2]
    img = px.image(GRAPHITE, 2 + px.tiles(x, z, seed, 3, 2, .25))
    edge = np.minimum(16 - abs(x), 12 - abs(z - 2))
    img[edge < 1, :3] = BRASS(3)
    img[(edge < 1) & (z < -9), :3] = BRASS(4)
    divider = (abs(abs(x) - 5) < 1) & (z < 5) & (z > -9)
    img[divider, :3] = STEEL(2)
    img[divider & (abs(z + 2) > 5), :3] = BRASS(3)
    return img


@b.spatial
def instruments(face, w, h, where, seed, command):
    """Twin inset gauges flanking the horn. One indicates travel and one shows horn pressure."""
    x, z = where[..., 0], where[..., 2]
    u, v = np.sign(x) * 9.5 - x, 9.5 - z
    radius = np.hypot(u, v)
    img = px.image(COBALT, 2 + px.tiles(x, z, seed, 2, 3, .25))
    img[radius < 4.3, :3] = GRAPHITE(0)
    img[radius < 3.85, :3] = BRASS(2)
    img[(radius < 3.85) & (u + v < 0), :3] = BRASS(4)
    img[radius < 3, :3] = GRAPHITE(0)
    img[(abs(u) == 2) & (v == 0), :3] = STEEL(3)
    img[(u == 0) & (v == -2), :3] = BRASS(4)
    travel = {"Reverse": -1, "Ahead": 1}.get(command, 0)
    direction = np.where(x > 0, travel, 1 if command == "Horn" else -1)
    img[(u == direction) & (v == -1), :3] = IVORY(3)
    img[(u == 2 * direction) & (v == -2), :3] = IVORY(3)
    img[(u == 0) & (v == 0), :3] = COPPER(4)
    return img


def guide(width, depth, center, y0, y1, paint):
    """Bore matching slots through each layer so keys stay captured for the entire stroke."""
    mask = sh.rounded(width, depth)
    x = np.arange(width)[:, None] + .5 - width / 2
    z = np.arange(depth)[None, :] + .5 - depth / 2 + center
    for _, _, cx, cz, _, w, d in SWITCHES:
        mask &= ~((abs(x - cx) < (w - 4) / 2) & (abs(z - cz) < (d - 4) / 2))
    return sh.slab("Guide", mask, y0, y1, paint, centre=(0, center))


def housing(command):
    lip = {**b.metal(BRASS), "top": switchplate()}
    parts = [
        *sh.slab("Tray", sh.rounded(30, 22), 18, 19, b.metal(BRASS), centre=(0, 2)),
        part("Bed", (0, 20, 2), (30, 2, 22), COBALT),
        *guide(30, 22, 2, 21, 24, b.metal(COBALT)),
        *guide(32, 24, 2, 24, 25, lip),
        *guide(28, 9, 9.5, 25, 26, {**b.metal(COBALT), "top": instruments(command)}),
        part("Apron", (0, 21.5, 13.5), (26, 5, 1), COBALT, front=bolted()),
    ]
    for s in SIGNS:
        parts += [
            part("Vent", (s * 15.5, 21.5, 2), (1, 5, 18), COBALT, left=cooling(), right=cooling()),
            part("Divider", (s * 5, 21.5, -9.5), (2, 5, 1), STEEL),
        ]
    for name, colour, x, _, _, w, _ in SWITCHES:
        if name != "Horn":
            parts.append(part("Lamp", (x, 21.5, -9.5), (w, 5, 1), GRAPHITE,
                              back=telltale(colour, command == name), lit=command == name))
    return parts


def console(state):
    """The stationary hitboxes include key travel. The model also works as a static moving prop."""
    b._made[0] = 89400
    parts = pedestal(state) + housing(state)
    hit = [
        ((-12, 0, -5), (12, 3, 11)),
        ((-9, 3, -3), (9, 18, 9)),
        ((-16, 18, -10), (16, 25, 14)),
        ((-14, 25, 5), (14, 26, 14)),
    ]
    moves = {}
    for name, colour, x, z, top, w, d in SWITCHES:
        pressed = name == state
        if pressed:
            moves[name] = (0, STROKE, 0)
        cap = top - 3 - (STROKE if pressed else 0)
        parts.append(Node(name, (x, cap, z), children=[
            part("Plunger", (0, -2, 0), (w - 4, 4, d - 4), STEEL),
            part("Band", (0, .5, 0), (w, 1, d), TEAL if pressed else GRAPHITE, lit=pressed),
            part("Key", (0, 2, 0), (w, 2, d), colour, top=legend(name, colour, pressed), lit=pressed),
        ]))
        bottom = 26 if name == "Horn" else 25
        hit.append(((x - w // 2, bottom, z - d // 2), (x + w // 2, top, z + d // 2)))
    return model(parts), hit, fit.motion(moves, 4) if moves else None


def build_train_controls():
    saved = b._made[0]
    try:
        # Old saves can refer to Occupied. Share the neutral mesh and texture for that state.
        states = tuple(row[0] for row in SWITCHES) + ("Occupied",)
        fit.block("Train_Controls", states, console, "controls", yaw=-155, pitch=42)
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build_train_controls()
