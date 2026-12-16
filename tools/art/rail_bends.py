"""A broad corner spans the bend and two approach rails on each side.

Five equal arcs share an 80 texel centre radius. Each segment is modelled in
its own block's local coordinates, including the mirrored exit approaches.
"""

import json
import math

import build as b
import railway as rail
from infinite_art.model import quat, save_png, write_json
from infinite_art.pixel import GRAPHITE, STEEL

RADIUS = 80
STEP = math.pi / 10


def sweep(distance, north=True, east=True):
    sx, sz = 1 if east else -1, -1 if north else 1

    def local(t, radius):
        angle = (2 - distance + t) * STEP
        x = sx * (RADIUS - radius * math.cos(angle))
        z = sz * (RADIUS - radius * math.sin(angle) - 32 * distance)
        return x, z, -sx * sz * math.degrees(angle)

    parts = []
    for t in (.25, .75):
        # Split the timber: the inside end travels less than half the
        # distance of the outer end. Keep the brass shoes clear of the head.
        for dr, width, depth in ((-28, 32, 5), (16, 56, 8)):
            x, z, degrees = local(t, RADIUS + dr)
            tie = rail.part("Sleeper", (x, 1.0625, z), (width, 1.875, depth),
                            rail.COPPER, tone=1, top=rail.timber())
            tie.rot = quat("y", degrees)
            parts.append(tie)
        for side in (-1, 1):
            for offset in (-5, 5):
                parts.append(rail.clip(*local(t, RADIUS + side * rail.GAUGE / 2 + offset)))

    # Tangent chords meet beyond the centre line at the edge of each cap.
    # Adjacent caps have a minute height offset so their laps never shimmer.
    for side in (-1, 1):
        radius = RADIUS + side * rail.GAUGE / 2
        for i in range(4):
            x, z, degrees = local((i + .5) / 4, radius)
            # The exit is another mirrored approach, so its last cap touches
            # the last cap of the centre segment. Ease both outer seams too.
            lift = .03125 if (distance, i) in ((2, 0), (0, 3)) else (i % 2) * .0625
            for name, width, bottom, colour in (("Foot", 6, 2, GRAPHITE), ("Head", 4, 3, STEEL)):
                length = 2 * (radius + width / 2) * math.tan(STEP / 8)
                bar = rail.part(name, (x, bottom + .5 + lift, z), (width, 1, length),
                                colour, tone=1, top=b.plain(colour, tone=2 if bottom == 2 else 3))
                bar.rot = quat("y", degrees)
                parts.append(bar)
    return rail.model(parts)


def variants(name, states):
    key = "Kinetic_Wide_" + name
    path = rail.ITEMS / f"Items/Infinite/{key}.json"
    data = json.loads(path.read_text(encoding="utf8"))
    definitions = data["BlockType"].setdefault("State", {}).setdefault("Definitions", {})
    for state, body in states:
        base = rail.FOLDER + "Wide_" + name + "_" + state
        rail.check(key + "_" + state, body)
        b.write_small_json(rail.COMMON / (base + ".blockymodel"), body.to_json())
        save_png(body.texture, rail.COMMON / (base + ".png"))
        definitions[state] = {"CustomModel": base + ".blockymodel", "CustomModelTexture": rail.skin(base)}
    write_json(path, data)


def build_rail_bends():
    seed = b._made[0]
    try:
        b._made[0] = 92500
        variants("Curved_Rail", [("Sweep", sweep(0))])
        variants("Rail", [(f"Sweep{along}{across}{d}", sweep(d, along == "N", across == "E"))
                          for along in "NS" for across in "EW" for d in (1, 2)])
    finally:
        b._made[0] = seed
