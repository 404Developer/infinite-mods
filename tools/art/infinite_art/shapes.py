"""Chunky, stepped parts built from boxes.

A part's outline is drawn on the texel grid as a mask (a pixel circle, a ring, a rectangle with its
corners cut in steps), then cut into as few boxes as fill it, column by column. The boxes don't
overlap, so no two faces ever lie on each other, and each box shows only the faces that nothing
next to it hides. Round parts keep their voxel steps: there are no smooth cylinders.

Masks are indexed [x, z]: x across the part, z along its depth. A part is built lying round its
local Y axis (its "top" faces +Y); a node turned to face another way stands it up.
"""

from __future__ import annotations

import dataclasses
import math

import numpy as np

from .model import SIDES, Box, Node, qmatrix, qmul, quat


def disc(d: int) -> np.ndarray:
    """A pixel circle d texels across."""
    r = d / 2
    c = np.arange(d) + 0.5 - r
    xx, zz = np.meshgrid(c, c, indexing="ij")
    return xx * xx + zz * zz <= r * r + 0.3 * r


def ring(d: int, hole: int) -> np.ndarray:
    """A pixel circle d across with a round hole `hole` across in its middle."""
    m = disc(d)
    if hole > 0:
        o = (d - hole) // 2
        m[o : o + hole, o : o + hole] &= ~disc(hole)
    return m


def square_ring(d: int, hole: int, steps=(1,)) -> np.ndarray:
    m = rounded(d, d, steps)
    o = (d - hole) // 2
    m[o : o + hole, o : o + hole] = False
    return m


def rounded(w: int, d: int, steps=(2, 1)) -> np.ndarray:
    """A w x d rectangle with its corners cut in steps: the outermost column loses steps[0] texels
    at each end, the next steps[1], and so on."""
    m = np.ones((w, d), dtype=bool)
    i = np.minimum(np.arange(w), w - 1 - np.arange(w))
    j = np.minimum(np.arange(d), d - 1 - np.arange(d))
    for k, cut in enumerate(steps):
        m[np.ix_(i == k, j < cut)] = False
    return m


def _runs(col: np.ndarray) -> tuple:
    out, j, n = [], 0, len(col)
    while j < n:
        if col[j]:
            k = j
            while k < n and col[k]:
                k += 1
            out.append((j, k))
            j = k
        else:
            j += 1
    return tuple(out)


def rects(mask: np.ndarray) -> list[tuple[int, int, int, int]]:
    """The mask cut into boxes (i0, i1, j0, j1), half-open, column runs merged where they match."""
    out = []
    w = mask.shape[0]
    i = 0
    while i < w:
        r = _runs(mask[i])
        k = i + 1
        while k < w and _runs(mask[k]) == r:
            k += 1
        out.extend((i, k, j0, j1) for j0, j1 in r)
        i = k
    return out


def _covered(spans, lo, hi) -> bool:
    at = lo
    for a, b in sorted(spans):
        if a > at:
            return False
        at = max(at, b)
        if at >= hi:
            return True
    return at >= hi


def visible_sides(all_rects, k) -> list[str]:
    """The sides of box k that no neighbour in the same part covers whole."""
    i0, i1, j0, j1 = all_rects[k]
    others = [r for n, r in enumerate(all_rects) if n != k]
    out = []
    if not _covered([(r[2], r[3]) for r in others if r[0] == i1], j0, j1):
        out.append("right")
    if not _covered([(r[2], r[3]) for r in others if r[1] == i0], j0, j1):
        out.append("left")
    if not _covered([(r[0], r[1]) for r in others if r[2] == j1], i0, i1):
        out.append("front")
    if not _covered([(r[0], r[1]) for r in others if r[3] == j0], i0, i1):
        out.append("back")
    return out


def slab(name: str, mask: np.ndarray, y0: float, y1: float, paint, centre=(0.0, 0.0), top=True, bottom=True, sides=True, shading="standard") -> list[Box]:
    """A part from y0 to y1 whose outline is the mask, centred on centre (x, z)."""
    w, d = mask.shape
    parts = rects(mask)
    boxes = []
    for k, (i0, i1, j0, j1) in enumerate(parts):
        faces = visible_sides(parts, k) if sides else []
        if top:
            faces.append("top")
        if bottom:
            faces.append("bottom")
        if not faces:
            continue
        x0, x1 = centre[0] + i0 - w / 2, centre[0] + i1 - w / 2
        z0, z1 = centre[1] + j0 - d / 2, centre[1] + j1 - d / 2
        boxes.append(
            Box(
                f"{name}_{k}",
                pos=((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2),
                size=(x1 - x0, y1 - y0, z1 - z0),
                paint=paint,
                faces=tuple(faces),
                shading=shading,
            )
        )
    return boxes


def turned(v, degrees: float) -> tuple[float, float, float]:
    """v turned about +Y, as a node with rot=quat("y", degrees) would turn it."""
    return tuple(float(c) for c in qmatrix(quat("y", degrees)) @ np.array(v, dtype=float))


def teeth(name: str, count: int, parts, paint, phase: float = 0.0, y: float = 0.0, faces=("right", "front", "back", "top", "bottom")) -> list[Box]:
    """Gear teeth round the local Y axis, the first along +X turned by `phase` degrees. Each tooth is
    a stack of boxes (r0, r1, width, thickness) outward: a broad root and a narrower tip."""
    out = []
    for k in range(count):
        a = phase + 360.0 * k / count
        for n, (r0, r1, width, thick) in enumerate(parts):
            out.append(
                Box(
                    f"{name}_{k}_{n}",
                    pos=turned(((r0 + r1) / 2, y, 0), a),
                    rot=quat("y", a),
                    size=(r1 - r0, thick, width),
                    paint=paint,
                    faces=faces,
                )
            )
    return out


def bars(name: str, count: int, reach: float, width: float, thick: float, paint, phase: float = 0.0, y: float = 0.0) -> list[Box]:
    """Gear teeth round the local Y axis in opposite pairs, each pair one bar through the centre,
    reaching `reach` out either way: half the nodes of teeth(). The gear's body must hide each bar's
    middle. The first tooth lies along +X turned by `phase` degrees."""
    if count % 2:
        raise ValueError(f"{name}: {count} teeth do not pair up")
    return [
        Box(f"{name}_{k}", pos=(0.0, y, 0.0), rot=quat("y", phase + 360.0 * k / count), size=(2 * reach, thick, width), paint=paint)
        for k in range(count // 2)
    ]


FACING = {
    "+Y": quat("y", 0),
    "-Y": quat("x", 180),
    "+Z": quat("x", 90),
    "-Z": quat("x", -90),
    "+X": quat("z", -90),
    "-X": quat("z", 90),
}
"""How a part built round its local Y axis is turned to face each way."""


def standing(name: str, pos, facing: str, children: list[Node], spin: str | None = None) -> Node:
    """Stands a part built round its local Y axis so that its top faces `facing` (+X, -X, +Z, -Z, +Y
    or -Y), at pos. With `spin`, an unturned node of that name holds it, for an animation to turn
    about the facing axis whatever the game makes of the node's own orientation."""
    rot = FACING[facing]
    if spin:
        # The turn goes into each part, so the node an animation turns holds them all directly.
        return Node(spin, pos=pos, children=[turned_node(child, rot) for child in children])
    return Node(name, pos=pos, rot=rot, children=children)


def turned_node(node: Node, rot) -> Node:
    """The node as it would be in a parent turned by rot, standing in that parent's place."""
    pos = tuple(float(c) for c in qmatrix(rot) @ np.array(node.pos, dtype=float))
    return dataclasses.replace(node, pos=pos, rot=qmul(rot, node.rot))


def wall_coords(face: str, where: np.ndarray, centre=(0.0, 0.0, 0.0)) -> tuple[np.ndarray, np.ndarray]:
    """For a side face, each texel's place along the wall (u, rising to the right as you face it)
    and its height (y), in model units from `centre`."""
    x, y, z = (where[..., i] - centre[i] for i in range(3))
    u = {"front": x, "back": -x, "right": -z, "left": z}.get(face, x)
    return u, y


def polar(where: np.ndarray, centre, axis: str = "y") -> tuple[np.ndarray, np.ndarray]:
    """Radius and angle (degrees, counterclockwise seen from the axis's + end) of each texel about an
    axis through centre."""
    x, y, z = (where[..., i] - centre[i] for i in range(3))
    if axis == "y":
        a, b = x, -z
    elif axis == "z":
        a, b = x, y
    else:
        a, b = -z, y
    return np.hypot(a, b), np.degrees(np.arctan2(b, a)) % 360


def count_nodes(nodes) -> int:
    n = 0
    stack = list(nodes)
    while stack:
        node = stack.pop()
        n += 1
        stack.extend(node.children)
    return n


def fits(mask: np.ndarray) -> str:
    """The mask as text, for looking at in a terminal."""
    return "\n".join("".join("#" if v else "." for v in mask[:, j]) for j in range(mask.shape[1]))


__all__ = [
    "disc",
    "ring",
    "square_ring",
    "rounded",
    "rects",
    "visible_sides",
    "slab",
    "turned",
    "teeth",
    "standing",
    "FACING",
    "wall_coords",
    "polar",
    "count_nodes",
    "fits",
    "SIDES",
    "math",
]
