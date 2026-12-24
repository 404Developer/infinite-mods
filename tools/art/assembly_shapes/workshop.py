"""Collision for the induction press and refining workshop in controller-local texels."""

from math import hypot, sqrt

import numpy as np

from advanced_workshop import operation, press


def _spin(at, half, pivot):
    # The outside corners of each turning part sweep a cylinder. Step its rim so
    # sight lines and the small gaps around the reel stay open.
    radius = hypot(abs(at[0] - pivot[0]) + half[0], abs(at[2] - pivot[2]) + half[2])
    edges = (0, .32, .6, .8, .95, 1)
    for left, a in zip(edges, edges[1:]):
        b = sqrt(1 - left ** 2)
        x, z = radius * a, radius * b
        yield (pivot[0] - x, at[1] - half[1], pivot[2] - z), (pivot[0] + x, at[1] + half[1], pivot[2] + z)


def bounds(item):
    name = item.removeprefix("Circuitry_")
    model = press(name)
    animations = operation(name == "Module_Splicer")["nodeAnimations"]
    pivots = {}
    tracks = {}
    for node, _, pivot in model._walk():
        if node.name in ("LeftDrum", "RightDrum", "Catalyst"):
            for child in node.children:
                pivots[id(child)] = pivot
        if node.name in ("Ram", "LeftJaw", "RightJaw"):
            moves = animations[node.name]["position"]
            path = np.array([[step["delta"][a] for a in "xyz"] for step in moves])
            for child in node.children:
                tracks[id(child)] = path.min(axis=0), path.max(axis=0)
    for part, rot, at in model._boxes():
        half = np.abs(rot) @ (np.asarray(part.extent) / 2)
        if id(part) in pivots:
            yield from _spin(at, half, pivots[id(part)])
        else:
            low, high = tracks.get(id(part), (0, 0))
            yield at - half + low, at + half + high
