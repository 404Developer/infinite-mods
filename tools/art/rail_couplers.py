"""Sliding railway drawbars, swivel pins and crosshead latches."""

import math

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from rail_fittings import display
from railway import SIGNS, part


def clearance(parts, inset=7 / 64, axes=(0, 1, 2)):
    """Relieve whole-texel planes where the latch slides through the frame.

    Shift each half towards the shaft as one piece, narrowing only boxes which
    cross the centre. Mating faces stay together and the pivot stays put.
    """
    for box in parts:
        pos, size = list(box.pos), list(box.size)
        for i in axes:
            if abs(pos[i]) >= size[i] / 2:
                pos[i] -= math.copysign(inset, pos[i])
            else:
                size[i] -= 2 * inset
        box.pos, box.size = tuple(pos), tuple(size)
    return parts


@b.painter
def fluting(face, w, h, seed, sleeve):
    """A ground steel slide and an oil groove, with a brass guide on the outer tube."""
    x, y = px.grid(w, h)
    step = np.minimum(x, w - x - 1)
    tones = np.array([4, 3, 1, 0] if not sleeve else [4, 2, 1, 0, 3, 0])
    img = px.image(STEEL, np.clip(tones[y] + px.tiles(x, y, seed, 4, 1, .35), 0, 4))
    if sleeve:
        img[(y == 2) & (step >= 2), :3] = GRAPHITE(0)
        img[(y == 3) & (step >= 2), :3] = BRASS(2)
        for u in (1, w - 3):
            px.rivet(img, u, 2, BRASS)
    return img


@b.painter
def slide_top(face, w, h, seed, sleeve):
    img = fluting_image(w, h, STEEL, seed)
    if sleeve:
        px.rect(img, GRAPHITE, 1, 1, 1, w - 2, h - 2)
        for i in (1, 4):
            for col in range(1, w - 1):
                row = i + min(col - 1, w - col - 2)
                for y in (row, h - 1 - row):
                    px.put(img, BRASS, 4 if col < w // 2 else 2, col, y)
    return img


def fluting_image(w, h, metal, seed):
    x, y = px.grid(w, h)
    img = px.image(metal, metal.key + px.tiles(x, y, seed, 2, 4, .43))
    return px.raised(img, metal, 0, 0, w - 1, h - 1)


def drawbar(sleeve=False):
    """Both travel along Z, each centered on its own half of the connection."""
    side = fluting(sleeve)
    top = slide_top(sleeve)
    # Keep the steel and brass faces inside the whole-texel planes of the sockets
    # as they pass through a raised lock or turn at a hinge.
    width = (6 if sleeve else 4) - 3 / 32
    shoulder = width + 3 / 64
    pieces = [
        part("OuterTube" if sleeve else "Slide", (0, 0, 0), (width, width, 14), STEEL,
             left=side, right=side, top=top),
    ]
    for s in SIGNS:
        pieces.extend([
            part("Guide", (0, 0, s * 7.5), (shoulder, shoulder, 1), GRAPHITE),
            part("Gland", (0, 0, s * 8.5), (shoulder, shoulder, 1), BRASS if sleeve else COPPER),
            part("Tongue", (0, 0, s * 10), (shoulder - 1, shoulder - 1, 2), STEEL, tone=1),
        ])
    return clearance(pieces, 5 / 64, (2,))


@b.painter
def end_plate(face, w, h, seed):
    """Square bearing in the cheeks of the swivel and lock."""
    img = fluting_image(w, h, STEEL, seed)
    px.rect(img, GRAPHITE, 0, 1, 1, w - 2, h - 2)
    px.inset(img, GRAPHITE, 1, 1, w - 2, h - 2)
    return img


@b.painter
def pivot(face, w, h, seed):
    """A slotted steel pin and a small turquoise keeper."""
    img = fluting_image(w, h, GRAPHITE, seed)
    px.rect(img, STEEL, 2, 1, 1, w - 2, h - 2)
    px.raised(img, STEEL, 1, 1, w - 2, h - 2)
    for i in range(1, min(w, h) - 1):
        px.put(img, GRAPHITE, 0, i, h - 1 - i)
    px.rivet(img, w // 2 - 1, h // 2 - 1, TEAL)
    return img


@b.painter
def striker(face, w, h, seed):
    img = fluting_image(w, h, RED, seed)
    px.rect(img, IVORY, 2, w // 2 - 1, 0, w // 2, h - 1)
    return img


@b.painter
def strap(face, w, h, seed):
    img = fluting_image(w, h, BRASS, seed)
    for u in (0, w - 2):
        px.screw(img, u, h // 2 - 1, BRASS)
    return img


@b.painter
def swivel(face, w, h, seed):
    img = fluting_image(w, h, COBALT, seed)
    px.rivet(img, 1, 1, BRASS)
    return img


def joint():
    """Short, upright kingpin on every intermediate pivot."""
    plate = end_plate()
    pieces = [part("Knuckle", (0, 0, 0), (6, 4, 8), GRAPHITE)]
    for s in SIGNS:
        pieces.extend([
            part("Seat", (0, 0, 4.5 * s), (7, 6, 1), STEEL, front=plate, back=plate),
            part("Band", (s * 3.5, 0, 0), (1, 5, 4), COBALT, left=swivel(), right=swivel()),
            part("Washer", (0, s * 2.5, 0), (6, 1, 6.25), BRASS),
            part("Bearing", (0, s * 3.5, 0), (4, 1, 4), STEEL, top=pivot()),
        ])
    return clearance(pieces)


def hook():
    """Hooked brass dog with a hard copper nose and a transverse pivot three pixels aft."""
    cap = pivot()
    parts = [
        part("Pivot", (0, 0, 3), (3, 4, 4), STEEL, left=cap, right=cap),
        part("Spine", (0, 2.5, .5), (2, 1, 7), BRASS, tone=3),
        part("Web", (0, 1.5, 0), (2, 1, 2), BRASS),
        part("Nose", (0, .5, -4), (2, 5, 2), COPPER, tone=3),
        part("Talon", (0, -2.5, -3), (2, 1, 4), BRASS, tone=3),
        part("Catch", (0, -1.5, -1.5), (2, 1, 1), STEEL),
    ]
    return clearance(parts, 3 / 64)


@b.painter
def crosshead(face, w, h, seed):
    """A long inspection slot in each beam, with a pair of brass fasteners."""
    x, y = px.grid(w, h)
    img = px.image(STEEL, 2 + px.tiles(x, y, seed, 3, 1, .5))
    px.rect(img, GRAPHITE, 1, 0, h - 1, w - 1, h - 1)
    for u in (2, w - 4):
        px.rivet(img, u, 0, BRASS)
    return img


def jaw(s, edge):
    """The latch is read from either side, even when the drawbar is hidden beneath a seat."""
    def x(inset):
        return s * (edge - inset)

    cap = pivot()
    # Outside the broad decks, notch the lower cheeks for the loading drums
    # and shorten the levers to clear the station visors when raised.
    side = edge > 6
    depth = 6 if side else 8
    parts = [
        part("Bail", (x(2), 1 if side else 0, 0), (2, 4 if side else 6, 10), BRASS,
             left=strap(), right=strap()),
        part("LockPin", (x(.5), 0, 0), (1, 4, 6), GRAPHITE, left=cap, right=cap),
        part("PinHead", (x(.5), 2.5, 0), (1, 1, 4), STEEL),
        part("PinFoot", (x(.5), -2.5, 0), (1, 1, 4), GRAPHITE, tone=1),
        part("Heel", (x(2), -3.5, 0), (2, 1, depth), COPPER),
        part("Lever", (x(2), 3.5, 0), (2, 1, depth), BRASS),
    ]
    if side:
        parts.extend([
            part("Chin", (x(2), -2, 0), (2, 2, 6), BRASS),
            part("Backplate", (x(4), 0, 0), (2, 8, 6), COBALT),
            part("LiftTab", (x(3), 4.5, 0), (4, 1, 6), RED, top=striker()),
            part("Return", (x(3), -4.5, 0), (2, 1, 4), GRAPHITE),
        ])
    return parts


def lock(reach=0):
    """A sliding lock with side catches carried just beyond the two adjacent decks."""
    plate = end_plate()
    pieces = [
        part("Housing", (0, 0, 0), (6, 8, 8), COBALT),
        part("Lift", (0, 4.5, 0), (6, 1, 4), RED, top=striker()),
        part("Keeper", (0, -4.5, 0), (4, 1, 4), GRAPHITE),
    ]
    for s in SIGNS:
        pieces.append(part("Bearing", (0, 0, 4.5 * s), (6, 7, 1), STEEL, front=plate, back=plate))
        if reach:
            # Narrow enough to sit between two buffer beams at one-block pitch.
            tie = crosshead()
            pieces.extend([
                part("Tie", (s * (reach - 1) / 2, 0, 0), (reach - 7, 2, 2), STEEL, front=tie, back=tie),
                part("Cleat", (s * (reach - 2), 0, 0), (4, 3, 4), BRASS),
            ])
        pieces.extend(jaw(s, reach + 5 if reach else 6))
    return clearance(pieces)


def build_rail_couplers():
    """Each hidden item has its pivot at the center of the shaft, with no held-item fitting."""
    previous = b._made[0]
    try:
        b._made[0] = 219000
        display("Coupler_Bar", drawbar(), "Train_Bogie")
        display("Coupler_Sleeve", drawbar(True), "Train_Bogie")
        display("Coupler_Joint", joint(), "Train_Bogie")
        display("Coupler_Lock", lock(), "Train_Bogie")
        display("Standard_Coupler_Lock", lock(30), "Train_Bogie")
        display("Wide_Coupler_Lock", lock(40), "Train_Bogie")
        display("Coupler_Hook", hook(), "Train_Bogie")
    finally:
        b._made[0] = previous


if __name__ == "__main__":
    build_rail_couplers()
