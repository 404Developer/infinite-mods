"""A broad corner spans the bend and two approach rails on each side.

Five equal arcs share an 80 texel centre radius. Each segment is modelled in
its own block's local coordinates, including the mirrored exit approaches.
"""

import json
import math

import build as b
import railway as rail
import standard_rail
from infinite_art.model import quat, save_png, write_json
from infinite_art.pixel import COBALT, GRAPHITE, STEEL

RADIUS = 80
STEP = math.pi / 10


def sweep(distance, north=True, east=True, *, standard=False):
    sx, sz = 1 if east else -1, -1 if north else 1
    half_gauge = standard_rail.HALF_GAUGE if standard else rail.GAUGE / 2

    def local(t, radius):
        angle = (2 - distance + t) * STEP
        x = sx * (RADIUS - radius * math.cos(angle))
        z = sz * (RADIUS - radius * math.sin(angle) - 32 * distance)
        return x, z, -sx * sz * math.degrees(angle)

    parts = []
    for t in (.25, .75):
        # Standard's two-block sleeper fits in one piece. A seven-texel
        # depth leaves daylight even on the short inside radius. The wider
        # timber needs a narrower inner end to clear the next sleeper.
        timbers = ((0, standard_rail.TIE_WIDTH, 7),) if standard else ((-28, 32, 5), (16, 56, 8))
        for dr, width, depth in timbers:
            x, z, degrees = local(t, RADIUS + dr)
            tie = rail.part("Sleeper", (x, 1.0625, z), (width, 1.875, depth),
                            rail.COPPER, tone=1, top=rail.timber())
            tie.rot = quat("y", degrees)
            parts.append(tie)
        for side in (-1, 1):
            for offset in (-5, 5):
                parts.append(rail.clip(*local(t, RADIUS + side * half_gauge + offset)))

    if standard:
        # The double stripe stays visible when a straight becomes an approach.
        # Bridge the narrower space between radial sleepers on their top faces.
        x, z, degrees = local(.5, RADIUS)
        plate = rail.part("GaugePlate", (x, 2.4375, z), (16, .875, 8), COBALT, top=standard_rail.stamp())
        plate.rot = quat("y", degrees)
        parts.append(plate)

    # Tangent chords meet beyond the centre line at the edge of each cap.
    # Adjacent caps have a minute height offset so their laps never shimmer.
    for side in (-1, 1):
        radius = RADIUS + side * half_gauge
        # At Standard gauge these counts keep both tangent lengths close
        # to whole texels (three inside, four outside) with no narrow gaps.
        count = (6 if side < 0 else 8) if standard else 4
        for i in range(count):
            x, z, degrees = local((i + .5) / count, radius)
            # The exit is another mirrored approach, so its last cap touches
            # the last cap of the centre segment. Ease both outer seams too.
            lift = .03125 if (distance, i) in ((2, 0), (0, count - 1)) else (i % 2) * .0625
            for name, width, bottom, colour in (("Foot", 6, 2, GRAPHITE), ("Head", 4, 3, STEEL)):
                length = 2 * (radius + width / 2) * math.tan(STEP / (2 * count))
                bar = rail.part(name, (x, bottom + .5 + lift, z), (width, 1, length),
                                colour, tone=1, top=b.plain(colour, tone=2 if bottom == 2 else 3))
                bar.rot = quat("y", degrees)
                parts.append(bar)
    return rail.model(parts)


def variants(name, *, standard=False):
    if name == "Curved_Rail":
        states = [("Sweep", sweep(0, standard=standard))]
    elif name == "Rail":
        states = [(f"Sweep{along}{across}{d}", sweep(d, along == "N", across == "E", standard=standard))
                  for along in "NS" for across in "EW" for d in (1, 2)]
    else:
        raise ValueError(f"No sweep for {name}")
    prefix = "Standard_" if standard else "Wide_"
    definitions = {}
    for state, body in states:
        base = rail.FOLDER + prefix + name + "_" + state
        rail.check(f"Kinetic_{prefix}{name}_{state}", body)
        b.write_small_json(rail.COMMON / (base + ".blockymodel"), body.to_json())
        save_png(body.texture, rail.COMMON / (base + ".png"))
        definitions[state] = {"CustomModel": base + ".blockymodel", "CustomModelTexture": rail.skin(base)}
    return definitions


def standard_sweeps(name):
    """Let the Standard item writer include its own sweep definitions in one pass."""
    seed = b._made[0]
    try:
        b._made[0] = 93500 if name == "Curved_Rail" else 93600
        return variants(name, standard=True)
    finally:
        b._made[0] = seed


def build_rail_bends():
    seed = b._made[0]
    try:
        b._made[0] = 92500
        for name in ("Curved_Rail", "Rail"):
            path = rail.ITEMS / f"Items/Infinite/Kinetic_Wide_{name}.json"
            data = json.loads(path.read_text(encoding="utf8"))
            definitions = data["BlockType"].setdefault("State", {}).setdefault("Definitions", {})
            definitions.update(variants(name))
            write_json(path, data)
    finally:
        b._made[0] = seed
