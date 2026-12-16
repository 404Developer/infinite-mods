"""The prism line. Its green grains turn into a violet gel, a thin wafer and a woven core."""

import numpy as np

import build as b
from core_parts import GOLD, block, lit, material
from industry_parts import collar, plate
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Model
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET


@b.spatial
def grains(face, w, h, where, seed):
    x, y, z = np.floor(where).astype(int).transpose(2, 0, 1)
    flecks = (13*x + y + 17*z + x*z + seed) % 17
    img = px.image(EMERALD, 1 + (flecks % 4))
    img[flecks == 1, :3] = VIOLET(2)
    img[flecks == 5, :3] = TEAL(3)
    return img


def dust():
    """A shallow swaging pan with two grips, a loose peak and a few unbroken grains."""
    out = collar("Bowl", 22, 0, 0, 2, DEEP_TEAL)
    out += collar("Base", 24, 0, 2, 4, GOLD)
    out += collar("Lip", 26, 22, 4, 6, AMBER)
    for sign in (-1, 1):
        out += [block("Handle", (sign*13, 3, 0), (2, 2, 8), FRAME),
                block("Grip", (sign*14, 4.5, 0), (2, 1, 6), DEEP_TEAL)]
    paint = grains()
    for i, (d, low, high) in enumerate(((22, 4, 7), (17, 7, 10), (12, 10, 12), (7, 12, 14))):
        out += sh.slab("Pile"+str(i), sh.disc(d), low, high, paint)
    for x, y, z, ramp in ((-7, 10, 3, VIOLET), (0, 12, 4.5, TEAL), (1, 14, -1, EMERALD), (7, 10, -3, TEAL)):
        out.append(block("Shard", (x, y+1, z), (2, 2, 2), ramp, 1))
    return Model(out)


@b.spatial
def liquid(face, w, h, where, seed):
    x, y, z = np.floor(where).astype(int).transpose(2, 0, 1)
    band = (2*y + x - z) % 17
    img = px.image(VIOLET, np.where(band < 4, 3, np.where(band < 8, 2, 1)))
    img[(x + z) % 9 == 3, :3] = VIOLET(3)
    img[(y - x*z) % 23 == 2, :3] = EMERALD(3)
    img[band == 0, :3] = TEAL(3)
    return img


def gel():
    """A squat sample jar with a pair of gold retaining straps and a mint stopper."""
    out = plate("Boot", 16, 16, 0, 2, FRAME)
    out += plate("Seat", 20, 20, 2, 4, DEEP_TEAL)
    out += sh.slab("Glass", sh.rounded(18, 18), 4, 16, liquid())
    out += plate("Shoulder", 18, 18, 16, 18, TEAL)
    out += plate("Seal", 14, 14, 18, 20, FRAME)
    out += collar("Band", 14, 0, 20, 22, GOLD)
    out += collar("Stopper", 12, 0, 22, 24, DEEP_TEAL)
    out += collar("Stamp", 8, 0, 24, 25, EMERALD)
    for side in (-1, 1):
        out += [block("Clasp", (side*9.5, 11, 0), (1, 14, 4), GOLD),
                block("Fastener", (side*10.5, 14, 0), (1, 2, 2), PEARL),
                block("Label", (0, 10, side*9.5), (8, 6, 1), DEEP_TEAL),
                lit("Mark", (0, 10, side*10.5), (4, 2, 1), EMERALD, 3)]
    return Model(out)


@b.spatial
def lattice(face, w, h, where, seed):
    x, _, z = np.floor(where).astype(int).transpose(2, 0, 1)
    # Distance to the etched edge, measured from the four symmetry planes.
    u, v = np.abs(x*2 + 1), np.abs(z*2 + 1)
    radius = u + v
    img = px.image(DEEP_TEAL, 1 + (x + 2*z) % 2)
    img[(radius == 12) | (radius == 24), :3] = EMERALD(3)
    img[(radius == 16) | (radius == 20), :3] = VIOLET(1)
    img[(u < 3) | (v < 3), :3] = AMBER(3)
    img[(u == v) & (radius < 32), :3] = TEAL(3)
    return img


def wafer():
    out = collar("Backing", 26, 0, 0, 2, FRAME)
    out += collar("Rim", 28, 0, 2, 3, GOLD)
    out += collar("Plate", 26, 0, 3, 5, VIOLET, top=lattice())
    out += collar("Socket", 10, 0, 5, 6, DEEP_TEAL)
    out += collar("Iris", 8, 0, 6, 7, EMERALD)
    out.append(lit("Seed", (0, 7.5, 0), (4, 1, 4), VIOLET, 2))
    for side in (-1, 1):
        for axis in (0, 2):
            for delta in (-4, 0, 4):
                pos = (side*10, 5.5, delta)
                out.append(block("Contact", pos if axis == 0 else pos[::-1],
                                 (4, 1, 2) if axis == 0 else (2, 1, 4), GOLD))
    return Model(out)


def matrix():
    """A luminous central cube suspended from three orthogonal pairs of latticed plates."""
    out = [lit("Seed", (0, 12, 0), (10, 10, 10), EMERALD, 2)]
    for sign in (-1, 1):
        out += [block("Stem", (0, 12+sign*6, 0), (6, 2, 6), VIOLET),
                block("Pane", (0, 12+sign*8, 0), (14, 2, 14), DEEP_TEAL, top=lattice()),
                lit("Seal", (0, 12+sign*9.5, 0), (6, 1, 6), VIOLET, 2),
                block("Stem", (sign*6, 12, 0), (2, 6, 6), VIOLET),
                block("Stem", (0, 12, sign*6), (6, 6, 2), VIOLET),
                block("Pane", (sign*8, 12, 0), (2, 14, 14), DEEP_TEAL),
                block("Pane", (0, 12, sign*8), (14, 14, 2), DEEP_TEAL),
                lit("Lens", (sign*10, 12, 0), (2, 8, 8), VIOLET, 1),
                lit("Lens", (0, 12, sign*10), (8, 8, 2), VIOLET, 1),
                lit("Pin", (sign*11.5, 12, 0), (1, 4, 4), EMERALD, 3),
                lit("Pin", (0, 12, sign*11.5), (4, 4, 1), EMERALD, 3)]
    for u, v in b.CORNERS:
        x, y, z = 10*u, 12+10*v, 10*v
        out += [block("Frame", (x, 12, z), (2, 16, 2), GOLD),
                block("Frame", (x, y, 0), (2, 2, 16), GOLD),
                block("Frame", (0, y, 10*u), (16, 2, 2), GOLD)]
        for side in (-1, 1):
            out.append(block("Corner", (x, 12+10*side, z), (4, 4, 4), FRAME))
        out.append(lit("Jewel", (x, 24.5, z), (2, 1, 2), EMERALD, 2))
    return Model(out)


def build():
    seed = b._made[0]
    try:
        b._made[0] = 51600
        for name, model in (("Dust", dust), ("Gel", gel), ("Wafer", wafer), ("Matrix", matrix)):
            material("Prism_" + name, model())
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
