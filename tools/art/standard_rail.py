"""Standard freight track. A 44-texel gauge on two-block oak sleepers."""

import math

import build as b
import rail_fittings as fittings
import railway as rail
from infinite_art import pixel as px
from infinite_art.model import Node, quat
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, STEEL
from railway import PIVOT, SIGNS, TIES, part

HALF_GAUGE = 22
TIE_WIDTH = 64


@b.painter
def stamp(face, w, h, seed):
    """Two white bars on cobalt between the clips mark the two-block sleeper."""
    img = px.fill(w, h, COBALT, 2)
    px.raised(img, BRASS, 0, 0, w - 1, h - 1, 3, 1)
    for x in (2, w - 4):
        px.rivet(img, x, h // 2 - 1, STEEL)
    for x in (w // 2 - 3, w // 2 + 1):
        px.rect(img, IVORY, 3, x, 2, x + 1, h - 3)
    return img


def corner():
    """Radial timbers taper towards the pivot to keep the inside ends apart."""
    out = []
    for degrees in range(9, 90, 18):
        c, s = math.cos(math.radians(degrees)), math.sin(math.radians(degrees))

        def at(radius):
            return PIVOT - radius * c, -PIVOT + radius * s

        out.append(rail.sleeper(*at(37), 22, degrees))
        x, z = at(20)
        neck = part("Sleeper", (x, 1.0625, z), (12, 1.875, 4), COPPER, tone=1, top=rail.timber())
        neck.rot = quat("y", degrees)
        out.append(neck)
        out.extend(rail.clip(*at(PIVOT + HALF_GAUGE + d), degrees) for d in (-5, 5))
    out.extend([
        part("Pivot", (4, 1.125, -4), (24, 2.25, 24), GRAPHITE, top=rail.diverter(True)),
        part("Anchor", (14, 2.75, -14), (6, 1, 6), BRASS, top=rail.chair()),
    ])
    return out


def sleepers(kind):
    if kind == 1:
        return corner()
    out = []
    for z in TIES:
        # The switch has an eastbound leg. Support the right hand rail on its
        # own stringer, clear of the perpendicular ties of the next block.
        out.append(rail.sleeper(-8, z, 48) if kind == 2 else rail.sleeper(0, z, TIE_WIDTH))
        for side in (-1,) if kind == 2 else SIGNS:
            out.extend(rail.clip(side * (HALF_GAUGE + d), z) for d in (-5, 5))
    if kind == 0:
        out.append(part("GaugePlate", (0, 1.0625, 0), (16, 1.875, 8), COBALT, top=stamp()))
    elif kind == 2:
        out.append(part("Stringer", (HALF_GAUGE, 1, 0), (6, 2, 31.75), COPPER, top=rail.timber()))
        out.extend(part("Link", (17.5625, 1.09375, z), (3.125, 2.0625, 4), GRAPHITE, top=rail.chair())
                   for z in TIES)
    # Put the towers outside the wagon envelope. Iron pads fasten them to the
    # sleeper ends without changing the timber length or claiming side cells.
    for side in {2: (-1,), 3: (1,), 4: (1,), 5: SIGNS, 6: SIGNS}.get(kind, ()):
        width = 8 if kind == 5 else 6
        for z in TIES:
            out.append(part("Pad", (side * (32 + width / 2), 1.03125, z),
                            (width, 1.9375, 8), GRAPHITE, top=rail.chair()))
    return out


def track_bed(kind, turn):
    return sleepers(kind) + rail.rails(kind, turn, half_gauge=HALF_GAUGE, frog_span=16, movable_points=True)


def signal(out, state):
    """Paint the same aspect on the sliding indicator and both faces of the posts."""
    row = ("", "Approach", "Clear").index(state)
    colour = fittings.ASPECTS[row]
    marker = fittings.aspect(row)
    travel = fittings.LAMP_STOPS[0] - fittings.LAMP_STOPS[row]
    out.extend([
        part("Cabinet", (0, 3, -3), (24, 2, 14), COBALT),
        part("Direction", (0, 3, 9), (6, 2, 10), COBALT, top=fittings.direction()),
        part("Guide", (0, 4.5, -6.5), (21, 1, 5), GRAPHITE, top=fittings.slide_guide()),
        Node("Shoe", (fittings.LAMP_STOPS[row], 5.5, -6.5), children=[
            part("Repeater", (0, 0, 0), (5, 1, 5), colour, top=marker, lit=True),
        ]),
    ])
    for i, x in enumerate(fittings.LAMP_STOPS):
        on = i == row
        out.extend([
            part("Rim", (x, 4.5, -.5), (7, 1, 7), BRASS if on else GRAPHITE),
            part("Lens", (x, 5.5, -.5), (5, 1, 5), colour if on else GRAPHITE,
                 top=marker if on else fittings.aspect(None), lit=on),
        ])
    for side in SIGNS:
        x = side * 35
        out.extend([
            part("Footing", (x, 3.03125, 0), (6, 2.0625, 20), STEEL),
            part("Plinth", (x, 5.03125, 0), (6, 1.9375, 10), BRASS),
            part("Standard", (x, 9, 0), (4, 6, 4), COBALT),
            part("Bezel", (x, 12.5, 0), (7, 1, 7), BRASS),
            part("Lantern", (x, 16.5, 0), (7, 7, 5), GRAPHITE),
            part("Hood", (x, 20.5, 0), (8, 1, 10), COBALT),
            part("Crown", (x, 21.5, 0), (5, 1, 5), colour, top=marker, lit=True),
        ])
        for end in SIGNS:
            out.append(part("Lamp", (x, 16.5, end * 3), (5, 5, 1), colour,
                            front=marker, back=marker, lit=True))
    return fittings.motion({"Shoe": (travel, 0, 0)}, 6) if travel else None


def surfaces(kind, body):
    boxes = rail.surfaces(kind, body)
    if kind == 6:
        boxes.extend([
            ((-12, 2, -10), (12, 4, 4)), ((-3, 2, 4), (3, 4, 14)),
            ((-10.5, 4, -9), (10.5, 6, 3)),
        ])
    return boxes


def build_standard_rail():
    seed = b._made[0]
    try:
        for kind, (name, states) in enumerate(rail.TRACKS):
            rail.save_track(kind, name, states, standard=True)
        rail.save_track(6, "Rail_Signal", ("Approach", "Clear"), standard=True)
        rail.save_track(9, "Crossing_Rail", (), standard=True)
        rail.save_track(10, "Controller_Rail", ("Active", "Reverse", "ReverseActive"), standard=True)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_standard_rail()
