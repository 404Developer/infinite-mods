"""One 22-texel meniscus for the Basin. The world supplies height and liquid colour."""

from pathlib import Path

import numpy as np

from infinite_art.model import save_png, write_json
from infinite_art.particles import span
from infinite_art.shapes import disc


def build_basin_surface():
    root = Path(__file__).resolve().parents[2] / "mods/kinetic/src/main/resources"
    name = "Kinetic_Basin_Surface"
    texture = f"Particles/Textures/Infinite/{name}.png"
    systems = root / "Server/Particles/Infinite/Kinetic"

    # Match the stepped inside of the bowl. A dark contact edge, two arcs
    # and broken reflections take the same tint as the drops above them.
    img = np.zeros((32, 32, 4))
    bowl = disc(22)
    for y in range(5, 27):
        for x in range(5, 27):
            r = np.hypot(x - 15.5, y - 15.5)
            if not bowl[x - 5, y - 5]:
                continue
            light = .75 if (x // 4 + y // 3) % 2 else .70
            if r > 10:
                light = .36
            elif r > 9:
                light = .95 if x + y < 26 else .52
            elif 6 < r < 7 and (x < 12 or y > 20):
                light = .90
            elif (x + y) % 13 == 2 and y < 16:
                light = .83
            img[y, x] = (light, light, light, 1)
    for x, y, width in ((9, 11, 3), (12, 10, 2), (10, 13, 1), (16, 16, 4), (20, 18, 2), (11, 21, 3)):
        img[y, x:x + width] = (1, 1, 1, 1)
    save_png(img, root / "Common" / texture)
    write_json(systems / f"Spawners/{name}.particlespawner", {
        "RenderMode": "BlendLinear",
        "ParticleRotationInfluence": "None",
        "ParticleRotateWithSpawner": True,
        "LinearFiltering": False,
        "LightInfluence": 1,
        "MaxConcurrentParticles": 1,
        "TotalParticles": span(1, 1),
        "SpawnRate": span(100, 100),
        "ParticleLifeSpan": span(.35, .35),
        "Particle": {
            "Texture": texture,
            "FrameSize": {"Width": 32, "Height": 32},
            "ScaleRatioConstraint": "OneToOne",
            "UVOption": "None",
            "SoftParticles": "Disable",
            "Animation": {"0": {"Opacity": 1}, "85": {"Opacity": 1}, "100": {"Opacity": 0}},
            "InitialAnimationFrame": {
                "Scale": {"X": span(1, 1), "Y": span(1, 1)},
                "Opacity": 1, "Rotation": {"X": span(90, 90)},
            },
        },
    })
    write_json(systems / f"{name}.particlesystem", {
        "Spawners": [{"SpawnerId": name}],
        "LifeSpan": .5,
        "BoundingRadius": 1,
    })


if __name__ == "__main__":
    build_basin_surface()
