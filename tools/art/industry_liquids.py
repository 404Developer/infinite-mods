"""Build the six industrial source textures and their stationary fluid definitions."""

from itertools import product

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import save_png, write_json
from infinite_art.pixel import AMBER, BRASS, COPPER, EMERALD, GRAPHITE, IVORY, PEARL, STEEL, VIOLET

SIZE = 32
ONYX = px.METALS["Onyxium"]

# Separate seeds keep each pattern stable when another liquid is added.
# Effect, seed, cells across and down, colours from the deepest pool to the glint.
LIQUIDS = {
    "CrudeOil": ("Slime", 149, (5, 3), (*GRAPHITE.colours, STEEL(1))),
    "HeavyOil": ("Slime", 222, (4, 3), (*ONYX.colours, VIOLET(1))),
    "Naphtha": ("Water", 295, (6, 4),
                (BRASS(2), BRASS(3), BRASS(4), AMBER(4), IVORY(2), IVORY(3))),
    "Diesel": ("Water", 368, (5, 3), (COPPER(1), *AMBER.colours)),
    "Biofuel": ("Water", 441, (6, 4), (*EMERALD.colours, IVORY(2), IVORY(3))),
    "Steam": (None, 514, (4, 5),
              (STEEL(1), STEEL(2), STEEL(3), STEEL(4), PEARL(2), PEARL(3), PEARL(4))),
}


def currents(x, y, cells, seed):
    """Bend the liquid around eddies whose centres repeat at the borders of the tile."""
    u, v = x * (2 * np.pi / SIZE), y * (2 * np.pi / SIZE)
    wave = np.sin(2 * u - v + seed) + .6 * np.sin(u + 3 * v) + .35 * np.cos(5 * u + 2 * v)
    swirl = np.cos(u + 2 * v + seed) + .55 * np.sin(3 * u - 3 * v) + .35 * np.cos(4 * u - v)
    nx, ny = cells
    fx = x * nx / SIZE + .27 * wave
    fy = y * ny / SIZE + .25 * swirl
    ix, iy = np.floor(fx).astype(int), np.floor(fy).astype(int)
    distances = []
    for dx, dy in product((-1, 0, 1), repeat=2):
        i, j = ix + dx, iy + dy
        cx = i + .15 + .7 * px.hash2(i % nx, j % ny, seed)
        cy = j + .15 + .7 * px.hash2(i % nx, j % ny, seed + 1)
        distances.append(np.hypot(fx - cx, fy - cy))
    near, second = np.partition(distances, 1, axis=0)[:2]
    return near, second - near, wave + .6 * swirl


def liquid(name, x, y, definition=None):
    """Paint one continuous surface around all four faces of a sight glass."""
    _, seed, cells, colours = LIQUIDS[name] if definition is None else definition
    centre, ridge, wave = currents(x, y, cells, seed)
    if name == "Steam":
        # Rounded banks of condensate with pale, curling crests.
        density = .76 - centre + .16 * wave
        shade = np.digitize(density, [-.24, -.06, .2, .43, .62, .88])
    else:
        # A few broken highlights follow the lines where two currents meet.
        depth = .43 * wave + centre - .6 * ridge
        shade = np.digitize(depth, [-.62, -.04, .48, 1.15])
        glint = np.where(wave > .6, len(colours) - 1, len(colours) - 2)
        shade = np.where((ridge < .075) & (wave > -.4), glint, shade)
    pixels = np.ones(shade.shape + (4,))
    pixels[:, :, :3] = np.asarray(colours)[shade]
    return pixels


def build_industry_liquids():
    x, y = px.grid(SIZE, SIZE)
    for name, (effect, *_) in LIQUIDS.items():
        texture = f"BlockTextures/Infinite/Fluid_{name}.png"
        pixels = liquid(name, x, y)
        assert px.largest_flat(np.tile(pixels, (2, 2, 1)))[0] <= px.FLAT_MAX, name
        save_png(pixels, b.API / "Common" / texture)
        fluid = {
            "MaxFluidLevel": 1,
            "Opacity": "Transparent",
            "Textures": [{"Weight": 1, "All": texture}],
        }
        if effect:
            fluid["Effect"] = [effect]
        write_json(b.API / f"Server/Item/Block/Fluids/Infinite_{name}.json", fluid)


if __name__ == "__main__":
    build_industry_liquids()
