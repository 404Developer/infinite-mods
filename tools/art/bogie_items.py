"""Workbench bogies shown as complete running gear, with the same wheelbase as on the rail."""

from copy import deepcopy

import numpy as np

import build as b
import compact_rail
import long_bogies
import rail_fittings as fit
import railway as rail
import standard_bogies
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Node, qmatrix, qmul, quat, write_json


def _profile(radius):
    """Merge shallow steps near the crown so four detailed drivers fit the item node budget."""
    sections = list(long_bogies.profile(radius))
    # Preserve the full diameter and all the steep steps around the outer edge.
    # The largest difference is under 0.6 texel before scaling to the hand.
    for start, end in ((0, 3), (3, 5), (5, 7)):
        yield sections[end - 1][0], sections[start][1]
    yield from sections[7:]


def _drivers(standard):
    wheels = long_bogies.wheelset(standard)
    for driver in wheels:
        if driver.name != "Driver":
            continue
        bands = []
        for name, radius, spokes in (("GuideRim", 14, None), ("Tyre", 13, long_bogies.casting)):
            strip = next(part for part in driver.children if part.name == name)
            y, half = strip.pos[1], strip.size[1] / 2
            bands.extend(fit.wheel_band(name, y - half, y + half, _profile(radius), spokes=spokes))
        driver.children = bands + [part for part in driver.children if part.name not in ("GuideRim", "Tyre")]
    return wheels


def _carry(key, body):
    """Stand the longest axis up while keeping the kingpin and wheel faces in view."""
    if key == "Kinetic_Train_Bogie":
        yaw, tilt, across = 65, 15, 45
    elif key.endswith("_Long_Bogie"):
        yaw, tilt, across = 0, -45, 90
    else:
        yaw, tilt, across = 20, -51, 30
    turn = qmul(quat("y", yaw), qmul(quat("z", tilt), quat("y", across)))
    rotation = qmatrix(turn)
    corners = np.concatenate([face.corners for face in body.placed]) @ rotation.T
    lo, hi = corners.min(axis=0), corners.max(axis=0)
    span = float(max(hi - lo))
    assert hi[1] - lo[1] >= span * .99
    shift = np.linalg.solve(rotation, (0, span / 2, 0) - (lo + hi) / 2)
    # The icon uses the level assembly. Only move the roots in the held copy.
    held = deepcopy(body)
    for node in held.nodes:
        node.pos = tuple(node.pos + shift)
    held.nodes = [Node("Carry", rot=turn, children=held.nodes)]
    return {**b.held_item(b.KINETIC, key, held), "Scale": round(32 / span, 6)}


def _item(name, frame, wheels, height, spacing, recipe, yaw):
    # WagonDisplays and LongBogies anchor each bare frame eight texels up from
    # the rail floor. Both axles share one casting and spin about the X axis.
    body = rail.model([
        *frame,
        Node("Leading", (0, height - 8, -spacing), children=wheels),
        Node("Trailing", (0, height - 8, spacing), children=deepcopy(wheels)),
    ])
    body.pack()
    b.write_report(name, body, px.KINETIC)
    assert sh.count_nodes(body.nodes) + 1 <= 255  # Include the Carry pivot.
    item = fit.public_item(name, body, 23, yaw, grip=_carry, recipe=recipe)
    item["MaxStack"] = 16
    write_json(fit.item_file(name), item)


def build_bogie_items():
    seed = b._made[0]
    try:
        compact = fit.RECIPES["Train_Bogie"]
        _item("Train_Bogie", compact_rail.frame(True), compact_rail.wheelset(), 8, 6, compact, -53)
        for gauge in ("Standard", "Wide"):
            standard = gauge == "Standard"
            short = gauge + "_Train_Bogie"
            recipe = (*compact, (f"Kinetic_{gauge}_Rail", 2))
            _item(short, standard_bogies.frame(True, standard), standard_bogies.wheelset(standard),
                  11, 8, recipe, -53 if standard else -38)
            b._made[0] = 97100 if standard else 97800
            upgrade = (1, ("Kinetic_" + short, 1), ("Kinetic_Shaft", 2),
                       ("Kinetic_Cogwheel", 2), ("Kinetic_Plate_Iron", 4))
            _item(gauge + "_Long_Bogie", long_bogies.frame(standard), _drivers(standard),
                  17, 32, upgrade, -64 if standard else -39)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_bogie_items()
