"""Crossing castings and handed points for the three track gauges."""

from copy import deepcopy
import json

import numpy as np

import build as b
from infinite_art import shapes as sh
from infinite_art.model import write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, STEEL


def crossing(standard=False, wide=False, junction=False):
    """Unite both running faces before tessellation. Give the gauge marks one shared tie plate."""
    import railway as rail
    import compact_rail as small

    b._made[0] = 180000 + 500 * (1 if standard else 2 if wide else 0)
    broad = standard or wide
    half = 22 if standard else 31 if wide else 5
    extent = 32 if standard else 44 if wide else 16
    x, z = np.mgrid[-extent + .5:extent, -extent + .5:extent]
    ax, az = np.abs(x), np.abs(z)
    ties = ((ax < 16) & (az < 16))
    if broad:
        # Two solid oak saddles support the wide rails outside the middle block.
        ties |= (np.abs(ax - 8) < 4) | (np.abs(az - 8) < 4)
    else:
        ties &= ((ax.astype(int) % 8 >= 2) & (ax.astype(int) % 8 < 6)
                 | (az.astype(int) % 8 >= 2) & (az.astype(int) % 8 < 6))
    wood = b.metal(COPPER, 1)
    wood["top"] = rail.timber() if broad else small.timber()
    parts = sh.slab("Sleeper", ties, .125 if broad else 0, 2, wood)

    def strip(axis, along, head):
        if not broad and head:
            return small.on_head(axis - half)
        r = (2 if head else 3) if broad else 2
        # The width of a broad gauge puts each running intersection beyond the
        # root cell. Cast the ends all the way to the joint, not four loose plates.
        return (np.abs(axis - half) < r) & (along < (half + 3 if broad else 16))

    for name, base, ramp, head in (("Foot", 2, GRAPHITE, False), ("Head", 3, STEEL, True)):
        steel = b.metal(ramp, 1)
        mask = strip(ax, az, head) | strip(az, ax, head)
        lift = .0625 if broad else 0
        members = sh.slab(name, mask, base + (lift if head else 0), base + 1 + lift, steel)
        if broad:
            # Stagger the cap and side planes from adjoining straight rail ends.
            scale = 1 + .125 / half
            for member in members:
                x, y, z = member.pos
                w, h, d = member.size
                member.pos = x * scale, y, z * scale
                member.size = w * scale, h, d * scale
        parts.extend(members)

    # The four broad running intersections lie over the ends of the adjacent sleepers.
    if broad:
        for sx in (-1, 1):
            for sz in (-1, 1):
                parts.append(rail.part("Frog", (half * sx, 4.5625, half * sz), (6, 1, 6), STEEL,
                                       top=rail.chair()))
    span = 12 if broad else 4
    parts.append(rail.part("Spike", (0, 2.5, 0), (span, 1, span), COBALT, top=rail.chair()))
    for side in (-1, 1):
        for sign in (-1, 1):
            point = 11 if broad else 9
            parts.append(rail.part("Spike", (point * side, 2.5, point * sign), (2, 1, 2), BRASS))
    if junction:
        # Four brass direction marks around the blue pivot, inside the same interaction footprint.
        collar = 8 if broad else 3
        ring = np.maximum(ax, az)
        marks = (ring < collar) & (ring >= collar - 2) & (np.minimum(ax, az) < (3 if broad else 1))
        parts.extend(sh.slab("Direction", marks, 4, 5, b.metal(BRASS, 1)))
        parts.append(rail.part("PivotCap", (0, 3.5, 0), (collar * 2, 1, collar * 2), COBALT,
                               top=rail.chair()))
    return rail.model(parts)


def mirror(part):
    """Reflect in local X. The throw lever's animation runs only along Z."""
    part["position"]["x"] *= -1
    for axis in ("y", "z"):
        part["orientation"][axis] *= -1
    offset = part.get("shape", {}).get("offset")
    if offset:
        offset["x"] *= -1
    for child in part.get("children", ()):
        mirror(child)


def handed(common, items, key, base, definitions):
    """Use the same painted castings, reflected mesh and a mirrored static interaction shape."""
    hitbox = json.loads((items / f"Block/Hitboxes/Infinite/{key}.json").read_text())
    for box in hitbox["Boxes"]:
        lo, hi = box["Min"], box["Max"]
        lo["X"], hi["X"] = round(1 - hi["X"], 6), round(1 - lo["X"], 6)
    write_json(items / f"Block/Hitboxes/Infinite/{key}_Left.json", hitbox)
    for state in ("Left", "LeftTurn"):
        variant = deepcopy(definitions["Turn"]) if state == "LeftTurn" else {}
        source = variant.get("CustomModel", base + ".blockymodel")
        mesh = json.loads((common / source).read_text())
        for part in mesh["nodes"]:
            mirror(part)
        name = base + "_" + state + ".blockymodel"
        b.write_small_json(common / name, mesh)
        variant.update(CustomModel=name, HitboxType=key + "_Left", InteractionHitboxType=key + "_Left")
        definitions[state] = variant


if __name__ == "__main__":
    import railway as rail

    for prefix in ("", "Standard_", "Wide_"):
        name = prefix + "Switch_Rail"
        key = "Kinetic_" + name
        path = rail.ITEMS / f"Items/Infinite/{key}.json"
        data = json.loads(path.read_text())
        handed(rail.COMMON, rail.ITEMS, key, rail.FOLDER + name, data["BlockType"]["State"]["Definitions"])
        write_json(path, data)
        rail.save_track(9, "Crossing_Rail", (), standard=prefix == "Standard_", wide=prefix == "Wide_")
