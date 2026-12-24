"""Moving pressure plates, window carriages and face drives for the variable-size reactor."""

import itertools
from dataclasses import replace

import numpy as np

import build as b
from infinite_art import anim, pixel as px
from infinite_art.model import Box, Model, Node, face_corners, quat
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL
from steam_devices import identify

# Each layer begins the same one-shot clip as the assembly wave reaches it.
SEAT = 84
ZERO = (0, 0, 0)
MOUNTS = {"South": quat("y", 0), "North": quat("y", 180),
          "East": quat("y", 90), "West": quat("y", -90),
          "Up": quat("x", -90), "Down": quat("x", 90)}


@b.painter
def rail(face, w, h, seed):
    """Recessed rubber gasket with a fine blue edge and steel clips."""
    x, y = px.grid(w, h)
    along, cross = (x, y) if w > h else (y, x)
    end = np.minimum(along, max(w, h) - 1 - along)
    art = px.image(FRAME, (cross == 0).astype(int))
    art[(cross == 0) & (end >= 3), :3] = TEAL(2)
    art[(cross == 0) & (end >= 7) & (end < 12), :3] = TEAL(3)
    art[(cross == 1) & (end <= 3), :3] = PEARL(1)
    art[(end == 2) & (cross == 1), :3] = PEARL(3)
    return art


@b.painter
def reflection(face, w, h, seed):
    x, y = px.grid(w, h)
    d = np.minimum(x+y, w+h-2-x-y)
    return px.image(TEAL, 2 + (d > 0).astype(int) + (d > 1))


def window():
    """The pane is suggested by bright reflected slashes. Nothing spans its viewing aperture.

    The client can render every texel fully opaque and the sightline will still be clear. Opposite
    glints line up straight on. A solid block hitbox is emitted separately from the visual mesh.
    """
    parts = []
    rim, glint = rail(), reflection()
    for axis in range(3):
        a, b = (axis+1) % 3, (axis+2) % 3
        for left, right in itertools.product((-1, 1), repeat=2):
            mid = [0, 16, 0]
            mid[a] += left*15
            mid[b] += right*15
            size = [2, 2, 2]
            size[axis] = 32 if axis == 1 else 28
            parts.append(Box("Bead", tuple(mid), size=tuple(size), paint=rim))
        turn = quat("xyz"[axis], 45)
        for sign, corner in itertools.product((-1, 1), repeat=2):
            for length, shift in ((8, 8.5), (4, 6.9)):
                center = [0., 16., 0.]
                center[axis] += sign * 15
                center[a] -= corner * shift
                center[b] += corner * shift
                size = [1, 1, 1]
                size[a] = length
                parts.append(Box("Glint", tuple(center), rot=turn, size=tuple(size), paint=glint))
    return identify(Model(parts))


def carriages(plain):
    """Four jaws race around each pane, dock at the corners and retract into the edge seals."""
    parts = list(plain.nodes)
    moves, shown = {}, {}
    metal = b.metal(TEAL, 3)
    for axis in range(3):
        for sign in (-1, 1):
            for side in (-1, 1):
                for lane in (1, 2):
                    radial = (axis+lane) % 3
                    tangent = 3 - axis - radial
                    center = np.array([0., 16., 0.])
                    center[axis] += 15.5 * sign
                    center[radial] += 13 * side
                    dims = [1, 1, 1]
                    dims[radial], dims[tangent] = 2, 5
                    key = f"Clamp{len(parts)}"
                    parts.append(Box(key, tuple(center), size=tuple(dims), paint=metal,
                                     shading="fullbright", hidden=True, fleeting=True))
                    throw = np.zeros(3)
                    throw[tangent] = 9 * sign * side * (1 if lane == 1 else -1)
                    start = 3 if lane == 1 else 10
                    moves[key] = [(start, start+22, -throw, ZERO), (35, 59, ZERO, throw, "in")]
                    shown[key] = [(0, False), (start, True), (68, False)]
    return Model(parts), anim.unfolding(moves, shown, SEAT)


def fitted_window(plain, moving):
    """One outward face on a finished wall so the sides of adjacent panes never fill the view."""
    model, clip = carriages(plain) if moving else (plain, None)
    front = [replace(p, pos=(p.pos[0], p.pos[1]-16, p.pos[2]))
             for p in model.nodes if p.pos[2] >= 15 and p.size[2] <= 2]
    if clip:
        tracks = clip["nodeAnimations"]
        clip["nodeAnimations"] = {p.name: tracks[p.name] for p in front if p.name in tracks}
        # Two narrow reflections rise inside the edge seal. Keep the centre clear even in motion.
        for sign, key in ((-1, "LeftFlash"), (1, "RightFlash")):
            front.append(Box(key, (sign*9.5, 0, 13), size=(8, 1, 1), paint=reflection(),
                             shading="fullbright", hidden=True, fleeting=True))
            flash = anim.unfolding({key: [(9, 62, (0, -13, 0), (0, 13, 0))]},
                                   {key: [(0, False), (8, True), (64, False)]}, SEAT)
            clip["nodeAnimations"].update(flash["nodeAnimations"])
    return Model([Node("Frame", (0, 16, 0), children=front)]), clip


@b.painter
def exchanger(face, w, h, seed):
    """A coolant manifold revealed briefly behind each pressure plate."""
    x, y = px.grid(w, h)
    u, v = abs(x-w//2), abs(y-h//2)
    r = np.maximum(u, v)
    art = px.image(DEEP_TEAL, 1 + ((x+y) % 5 == 0).astype(int))
    art[np.minimum(u, v) < 3, :3] = TEAL(2)
    art[np.minimum(u, v) == 0, :3] = TEAL(4)
    art[r <= 6, :3] = FRAME(2)
    art[r == 5, :3] = TEAL(3)
    art[(r == 5) & (np.minimum(u, v) >= 4), :3] = AMBER(3)
    art[u+v <= 3, :3] = TEAL(2)
    art[u+v <= 2, :3] = TEAL(4)
    return art


def pressure_plates(plain):
    """Separate a wall into eight pistons and lock them back around the illuminated manifold.

    Sample the original wall by its local coordinates so the last frame and the resting block
    match, including the original tile grain in all six directions.
    """
    source = {p.face: plain.texture[p.y:p.y+p.h, p.x:p.x+p.w] for p in plain.placed}

    @b.spatial
    def skin(face, w, h, pts, seed):
        tl, tr, _, bl = face_corners((32, 32, 32), face)
        dp = pts - (tl + [0, 16, 0])
        u = np.floor(dp @ ((tr-tl) / 32)).astype(int)
        v = np.floor(dp @ ((bl-tl) / 32)).astype(int)
        return source[face][v, u]

    inside = b.metal(DEEP_TEAL)
    original = skin()
    manifold = Box("Manifold", (0, 16, 0), size=(25, 25, 25), paint=exchanger(), shading="fullbright")
    nodes = [manifold]
    clip = anim.unfolding({}, {}, SEAT)
    for signs in itertools.product((-1, 1), repeat=3):
        name = f"Shield{len(nodes)}"
        outer = ["right" if signs[0]>0 else "left", "top" if signs[1]>0 else "bottom",
                 "front" if signs[2]>0 else "back"]
        texture = {**inside, **dict.fromkeys(outer, original)}
        nodes.append(Box(name, tuple(8*np.array(signs)+[0, 16, 0]), size=(16, 16, 16), paint=texture))
        pairs = [(0, (1, 1, 1)), (12, (.5, 1, .5)), (24, (.5, .5, .5)),
                 (33, (.5, .5, .5)), (49, (1, .5, .5)), (60, (1, .5, 1)), (72, (1, 1, 1))]
        track = anim._track()
        for t, size in pairs:
            # The outermost corner stays fixed to the voxel through every interpolated pose.
            track["position"].append(anim._offset(t, (1-np.array(size)) * np.array(signs) * 8))
            track["shapeStretch"].append(anim._offset(t, size))
        clip["nodeAnimations"][name] = track
    return Model(nodes), clip


def bearings(model):
    """Yield each interface badge, its rotation axis and its exposed normal."""
    for box, _, center in model._boxes():
        if box.name.startswith("Badge"):
            axis = box.size.index(1)
            sign = 1 if center[axis] > (16 if axis == 1 else 0) else -1
            yield box.name, "xyz"[axis], sign


def lock_badges(model, clip):
    for key, axis, sign in bearings(model):
        b.turn_joint(clip, key, [(t, quat(axis, sign*angle)) for t, angle in (
            (0, 0), (8, -18), (18, 40), (25, 108), (32, 180), (39, 252),
            (46, 320), (57, 369), (67, 360))])


def collectors(collars):
    """Two illuminated induction shoes circle the hot rods inside the stack's end plates."""
    arms = list(collars)
    for sign in (-1, 1):
        # The inner edge of a lead clears the diagonal of the quad-rod seals (9 * sqrt(2)).
        arms.extend([
            Box("Bearing", (sign*12, sign*11, 0), size=(4, 2, 4), paint=b.metal(FRAME)),
            Box("Lead", (sign*13.4, sign*7, 0), size=(1, 8, 2), paint=b.metal(AMBER)),
            Box("Brush", (sign*13, sign*2, 0), size=(2, 3, 6), paint=b.metal(DEEP_TEAL)),
            Box("Pulse", (sign*14.5, sign*2, 0), size=(1, 2, 4), paint=b.metal(EMERALD, 3), shading="fullbright"),
        ])
    return Node("Collectors", (0, 16, 0), children=arms)
