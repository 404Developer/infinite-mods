"""Long wheelbase trucks for railway bogies that have room for two full-size axles."""

import math

import numpy as np

import build as b
import rail_fittings as fittings
import railway as rail
from infinite_art import pixel as px, shapes as sh
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL
from railway import SIGNS, part


@b.painter
def casting(face, w, h, seed, offset, width, depth):
    """A bronze spider, polished tread, enamel timing mark and cast counterbalance."""
    x, row = px.grid(w, h)
    u = offset + ((x + .5) / w - .5) * width
    v = ((row + .5) / h - .5) * depth
    r = np.hypot(u, v)
    angle = np.arctan2(u, v)
    spokes = np.cos(8 * angle)
    faceplate = px.image(GRAPHITE, np.where(v > 0, 0, 1))
    faceplate[spokes > -.08, :3] = COPPER(2)
    faceplate[spokes > .44, :3] = BRASS(3)
    faceplate[(spokes > .8) & (v < 3), :3] = BRASS(4)
    faceplate[(v > 4) & (r < 10), :3] = RED(2)
    faceplate[(v > 4) & (r < 8), :3] = RED(3)
    faceplate[r > 9, :3] = GRAPHITE(1)
    faceplate[r > 9.6, :3] = BRASS(3)
    faceplate[r > 10.6, :3] = STEEL(2)
    faceplate[r > 11.5, :3] = STEEL(4)
    faceplate[(np.abs(u) < 1.1) & (v < -9), :3] = IVORY(3)
    faceplate[r < 4.6, :3] = COBALT(3)
    faceplate[r < 3.75, :3] = GRAPHITE(1)
    return faceplate


def profile(radius):
    """A stepped circle bounded by the *corners* throughout a revolution."""
    for i in range(1, radius + 1):
        edge = i if i < radius else i - .05
        diameter = 2 * math.sqrt(radius**2 - edge**2)
        # Keep the outer corners inside the drum, preserving the atlas texel pitch.
        height = min(diameter, math.floor(diameter + .24) + .24)
        yield edge, height / 2


def wheelset(standard):
    """The axle midpoint is the origin. The wheel flanges run inside the rail heads."""
    gauge = 22 if standard else 31
    inside = gauge - 2.5
    outside = gauge + 2.5
    pieces = [part("Axle", (0, 0, 0), (2 * (inside - 2), 4, 4), STEEL)]
    for sign in SIGNS:
        pieces.append(sh.standing("Driver", (0, 0, 0), "+X" if sign > 0 else "-X", [
            *fittings.wheel_band("GuideRim", inside - 2, inside, profile(14)),
            *fittings.wheel_band("Tyre", inside, outside, profile(13), spokes=casting),
            part("Hub", (0, outside + .5, 0), (6, 1, 6), BRASS),
            part("AxleNut", (0, outside + 1.5, 0), (4, 1, 4), STEEL),
            part("Balance", (0, outside + .5, 6), (10, 1, 3), RED),
            part("Crank", (0, outside + .5, -6), (4, 1, 4), COPPER),
            part("Pin", (0, outside + 1.5, -6), (2, 1, 2), IVORY),
        ]))
    return pieces


@b.painter
def turntable(face, w, h, seed):
    """Concentric wear tracks and a hexagonal pattern of hold-down bolts."""
    x, y = px.grid(w, h)
    r = np.hypot(x + .5 - w / 2, y + .5 - h / 2)
    img = px.image(GRAPHITE, 1 + px.tiles(x, y, seed, 2, 2, .35))
    for edge, colour, tone in ((13, STEEL, 3), (12, STEEL, 1), (11, BRASS, 3), (10, COPPER, 1),
                               (9, COBALT, 2), (7, GRAPHITE, 0), (6, STEEL, 3), (5, STEEL, 1),
                               (4, BRASS, 3), (3, COPPER, 1)):
        img[r < edge, :3] = colour(tone)
    for i in range(6):
        angle = i * math.pi / 3
        px.rivet(img, round(w / 2 - 1 + 8 * math.sin(angle)), round(h / 2 - 1 + 8 * math.cos(angle)), IVORY)
    for i in (1, w - 3):
        for j in (1, h - 3):
            px.rivet(img, i, j, BRASS)
    return img


@b.painter
def wing(face, w, h, seed):
    """Gold and ivory wing on a recessed blue panel."""
    img = px.fill(w, h, COBALT, 2)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1)
    for x in range(3, w - 3):
        i = int(abs(x + .5 - w / 2))
        y = 1 + max(0, 4 - i)
        px.put(img, BRASS, 3, x, y)
        px.put(img, IVORY, 2, x, y + 1)
    for x in (1, w - 3):
        px.rivet(img, x, 3)
    return img


def frame(standard):
    """The centre bolster pivots under the deck. Both ends taper around journal boxes."""
    half = 28 if standard else 36
    journal = 13 if standard else 22
    # This model's origin is eight units above the rail block's floor.
    parts = [
        part("Chassis", (0, 11, 0), (14, 8, 46), GRAPHITE),
        part("Crosshead", (0, 10, 0), (2 * half - 14, 10, 23), STEEL),
        part("Bolster", (0, 16, 0), (2 * half - 6, 2, 30), BRASS),
        *sh.slab("Deck", sh.rounded(2 * half, 32, (8, 6, 4, 2)), 17, 20, b.metal(COBALT, 3)),
        part("BearingPlate", (0, 21, 0), (32, 2, 30), GRAPHITE),
        part("Kingpin", (0, 23, 0), (28, 2, 28), STEEL, top=turntable()),
    ]
    badge = wing()
    for side in SIGNS:
        # Aligned leaves have progressively shorter spans and sit between two brass stirrups.
        parts.extend([
            part("EndPlate", (side * (half - 5), 11, 0), (4, 8, 24), COBALT),
            part("Medallion", (side * (half - 2.5), 11, 0), (1, 8, 20), COBALT, left=badge, right=badge),
            part("SeatRail", (side * (half - 4.5), 6, 0), (5, 2, 28), GRAPHITE),
            part("SpringStrap", (side * (half - 5), 2.5, 0), (7, 5, 4), COPPER),
            part("RunningBoard", (side * (half + 14) / 2, 21, 0), (half - 18, 2, 22), COPPER,
                 top=rail.planking()),
            part("RubStrip", (side * (half - 1), 21, 0), (2, 2, 16), BRASS),
        ])
        for j, length in enumerate((22, 17, 12)):
            parts.append(part("Leaf", (side * (half - 5), 4.5 - j, 0), (5, 1, length), STEEL, tone=3 - j))
        for end in SIGNS:
            parts.append(part("Shackle", (side * (half - 5), 4, end * 12), (6, 2, 2), BRASS))

    for end in SIGNS:
        lamp = IVORY if end > 0 else RED
        light = rail.glass(lamp)
        parts.extend([
            part("PivotArm", (0, 15.5, end * 31), (12, 5, 16), COBALT),
            part("CableDuct", (0, 19, end * 27), (6, 2, 22), STEEL),
            part("Yoke", (0, 14, end * 32), (2 * journal + 6, 4, 12), GRAPHITE),
            part("BufferBeam", (0, 13, end * 41), (24, 7, 4), COBALT),
            part("Cantrail", (0, 17, end * 41), (20, 1, 4), BRASS),
            part("DrawSocket", (0, 13, end * 44.5), (8, 5, 3), GRAPHITE),
            part("Lock", (0, 16, end * 44), (4, 1, 2), BRASS),
        ])
        for side in SIGNS:
            x = side * journal
            parts += [
                part("Solebar", (x, 15, end * 21), (6, 4, 10), COBALT),
                part("BrakeLine", (x, 17.5, end * 27), (2, 1, 22), COPPER),
                part("AxleBox", (x, 5, end * 32), (6, 2, 12), STEEL),
                part("Fender", (x, 16.5, end * 32), (6, 1, 12), COBALT),
                part("LampCase", (side * 8, 13, end * 43.5), (5, 5, 1), GRAPHITE),
                part("Lens", (side * 8, 13, end * 44.5), (3, 3, 1), lamp,
                     front=light, back=light, lit=True),
            ]
            for j in (-4.5, 4.5):
                parts.append(part("HornGuide", (x, 9, end * 32 + j), (6, 6, 3), BRASS))
    return parts


def build_long_bogies():
    seed = b._made[0]
    try:
        for standard in (True, False):
            b._made[0] = 97100 if standard else 97800
            name = ("Standard" if standard else "Wide") + "_Long_Bogie_"
            fittings.display(name + "Frame", frame(standard), "Train_Bogie")
            fittings.display(name + "Wheel", wheelset(standard), "Train_Bogie")
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_long_bogies()
