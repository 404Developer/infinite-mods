"""Hold the complete sleeper bed upright, with its running faces turned towards the hand camera."""

import copy

import numpy as np

import build as b
from infinite_art.model import Node, qmatrix, qmul, quat, save_png


def held_track(key, body):
    """Rotate the packed rail as one rigid piece and centre it in the block grip."""
    # Compact track runs lengthwise. The long sleepers on both freight gauges
    # run across the block. Turn the longer axis up, keeping the rails on top.
    broad = key.startswith(("Kinetic_Standard_", "Kinetic_Wide_"))
    across, tilt = (13, 55) if broad else (67, 61)
    if key.endswith("Curved_Rail"):
        # The inner plate projects past the sleepers on the broad curves.
        across, tilt = (-34, 61) if broad else (60, 61)
    elif key.endswith("Ramp_Rail"):
        # The rising end of the trestle already contributes to the height.
        across, tilt = (13, 50) if broad else (53, 5)
    elif key in ("Kinetic_Rail_Signal", "Kinetic_Rail_Stop"):
        # Keep the lamp and the station arch above the sleepers.
        across, tilt = 112, 33
    elif key == "Kinetic_Cart_Assembler":
        across, tilt = 53, 56
    turn = qmul(quat("y", -25), qmul(quat("z", -tilt), quat("y", across)))
    rotation = qmatrix(turn)
    corners = np.concatenate([f.corners for f in body.placed if not f.box.hidden]) @ rotation.T
    lo, hi = corners.min(axis=0), corners.max(axis=0)
    span = float(max(32, max(hi - lo)))
    # Keep the pivot on the hand. Move the original roots by one common
    # offset in their own coordinates, preserving all child poses and UVs.
    shift = np.linalg.solve(rotation, (0, span / 2, 0) - (lo + hi) / 2)
    carried = copy.copy(body)
    carried.nodes = [Node("Carry", rot=turn)]
    mesh = carried.to_json()
    pivot = mesh["nodes"][0]
    pivot["id"] = str(1 + sum(1 for _ in body._walk()))
    pivot["children"] = body.to_json()["nodes"]
    for part in pivot["children"]:
        for axis, delta in zip("xyz", shift):
            part["position"][axis] = round(part["position"][axis] + float(delta), 6)
    base = f"Items/Infinite/Kinetic/{key.removeprefix('Kinetic_')}_Held"
    common = b.KINETIC / "Common"
    b.write_small_json(common / f"{base}.blockymodel", mesh)
    save_png(body.texture, common / f"{base}.png")
    return {"Model": f"{base}.blockymodel", "Texture": f"{base}.png", "Scale": round(32 / span, 6)}
