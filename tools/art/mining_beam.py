"""A continuous light ribbon for the Mining Laser and a short burst where it meets rock."""

import numpy as np

import build as b
from infinite_art.model import save_png, write_json
from infinite_art.particles import span, spawner
from infinite_art.pixel import CERAMIC, TEAL, grid

BEAM = "Circuitry_Mining_Beam"
IMPACT = "Circuitry_Mining_Impact"
BLUE, CYAN, ICE, WHITE = TEAL(1), TEAL(2), TEAL(3), CERAMIC(5)


def ribbon():
    """U runs along the beam. Every column has the same hot core, even at a tile boundary."""
    _, y = grid(32, 32)
    radius = abs(y - 15.5)
    pixels = np.zeros((32, 32, 4))
    for width, colour, opacity in (
        (15, BLUE, .08), (13, BLUE, .18), (11, BLUE, .34), (9, CYAN, .54),
        (8, CYAN, .74), (7, CYAN, .95), (6, ICE, 1), (4, CERAMIC(4), 1), (3, WHITE, 1),
    ):
        pixels[radius < width] = [*colour, opacity]
    return pixels


def flare():
    """A tight blue halo and white diffraction rays at the exact point of contact."""
    x, y = grid(32, 32)
    u, v = abs(x - 15.5), abs(y - 15.5)
    radius = np.hypot(u, v)
    pixels = np.zeros((32, 32, 4))
    pixels[radius < 15] = [*BLUE, .09]
    pixels[radius < 11] = [*CYAN, .23]
    pixels[radius < 8] = [*CYAN, .48]
    pixels[(abs(u - v) <= 1) & (u + v < 18)] = [*CYAN, .76]
    rays = np.maximum(u, v) + 3 * np.minimum(u, v)
    pixels[rays <= 16] = [*CYAN, 1]
    pixels[rays <= 13] = [*ICE, 1]
    pixels[(rays <= 10) | (radius < 4)] = [*WHITE, 1]
    return pixels


def fleck():
    """A slanted, faceted fragment with a white leading edge."""
    x, y = grid(32, 32)
    cut = abs(x - 15.5 + (y - 15.5) * .45) * 1.7 + abs(y - 15.5)
    pixels = np.zeros((32, 32, 4))
    pixels[cut < 15] = [*BLUE, .36]
    pixels[cut < 12] = [*CYAN, 1]
    pixels[cut < 9] = [*ICE, 1]
    pixels[(cut < 6) | ((cut < 8) & (y < 14))] = [*WHITE, 1]
    return pixels


def build_mining_beam():
    common = b.CIRCUITRY / "Common"
    server = b.CIRCUITRY / "Server"
    texture = f"Trails/Infinite/{BEAM}.png"
    save_png(ribbon(), common / texture)
    write_json(server / f"Entity/Beams/Infinite/{BEAM}.json", {"TexturePath": texture})

    # The ray itself costs no particles. Only the contact point emits, five times a second.
    folder = server / "Particles/Infinite/Circuitry"
    entries = []
    for suffix, pixels, count, size, speed, gravity in (
        ("Flare", flare(), 1, (.33, .4), (0, 0), 0),
        ("Fleck", fleck(), 5, (.115, .18), (1.35, 2.5), -6),
    ):
        name = f"Circuitry_Mining_{suffix}"
        effect = spawner(
            name + ".png", light=0, life=(.15, .2), count=(count, count), frames=(0, 0),
            start={"Scale": {"X": span(*size)}, "Opacity": 1},
            animation={
                "0": {"Opacity": 1},
                "55": {"Opacity": .96},
                "100": {"Opacity": 0, "Scale": {"X": span(.32, .48)}},
            },
            attractor={"LinearAcceleration": {"X": 0, "Y": gravity, "Z": 0}},
            speed=speed, pitch=(-40, 75), spread=0,
        )
        effect["SpawnBurst"] = True
        save_png(pixels, common / effect["Particle"]["Texture"])
        write_json(folder / f"Spawners/{name}.particlespawner", effect)
        entries.append({"SpawnerId": name, "FixedRotation": True})
    write_json(folder / f"{IMPACT}.particlesystem",
               {"Spawners": entries, "LifeSpan": .3, "CullDistance": 130, "BoundingRadius": 1})


if __name__ == "__main__":
    build_mining_beam()
