"""The glowing outlines that show where a machine's parts go: each a cube of light a block across,
made of five flat pictures, with a drawing of the part on each.

The pictures are particles, so a player can be shown one that others can't see. They last a little
longer than it is until they're sent again, and fade in and out, so that each takes over from the
one before it.
"""

from __future__ import annotations

from pathlib import Path

import numpy as np

from . import pixel as px
from .model import save_png, write_json
from .pixel import Ramp

SIZE = 32
"""How big a picture is: a block's side, at the models' own density."""

LIFE = 1.5
"""How long each lasts, in seconds: 0.3 more than the 36 ticks after which it's sent again."""
FADE = 0.2
"""How much of that it fades in and out for, as a share."""

DRAWINGS = {
    "Frame": (
        "####......####",
        "#..########..#",
        "#..#......#..#",
        "####......####",
        ".##........##.",
        ".##........##.",
        ".##........##.",
        ".##........##.",
        ".##........##.",
        ".##........##.",
        "####......####",
        "#..#......#..#",
        "#..########..#",
        "####......####",
    ),
    "Coil": (
        "##..........##",
        "##..........##",
        "##############",
        "##.##.##.##.##",
        "##..........##",
        "##..........##",
        "##############",
        "##.##.##.##.##",
        "##..........##",
        "##..........##",
        "##############",
        "##.##.##.##.##",
        "##..........##",
        "##..........##",
    ),
    "Piston": (
        ".############.",
        ".############.",
        ".#..........#.",
        ".############.",
        ".#..........#.",
        ".############.",
        ".....####.....",
        ".....####.....",
        ".....####.....",
        ".....####.....",
        "....######....",
        "....##..##....",
        "....##..##....",
        "....######....",
    ),
    "Chimney": (
        "....##..###...",
        "...####.###...",
        "....##........",
        "......##......",
        "..............",
        "...########...",
        "...########...",
        "....######....",
        "....#....#....",
        "....######....",
        "....######....",
        "....######....",
        "..##########..",
        "..##########..",
    ),
    "Shaft": (
        "..##......##..",
        ".####....####.",
        ".####....####.",
        ".############.",
        ".############.",
        ".####....####.",
        ".####....####.",
        "..##......##..",
    ),
    "Battery_Cell": (
        "..###....###..",
        "..###....###..",
        "##############",
        "#............#",
        "#.....##.....#",
        "#.....##.....#",
        "#...######...#",
        "#...######...#",
        "#.....##.....#",
        "#.....##.....#",
        "#............#",
        "#...######...#",
        "#............#",
        "##############",
    ),
    "Solar_Cell": (
        "##############",
        "#...#....#...#",
        "#...#....#...#",
        "#...#....#...#",
        "##############",
        "#...#....#...#",
        "#...#....#...#",
        "#...#....#...#",
        "##############",
        ".....#..#.....",
        ".....#..#.....",
        ".....#..#.....",
        "..##########..",
        "..##########..",
    ),
    "In_The_Way": (
        "##..........##",
        "###........###",
        ".###......###.",
        "..###....###..",
        "...###..###...",
        "....######....",
        ".....####.....",
        ".....####.....",
        "....######....",
        "...###..###...",
        "..###....###..",
        ".###......###.",
        "###........###",
        "##..........##",
    ),
}


def picture(drawing: str, ramp: Ramp, bright: int) -> np.ndarray:
    """One side of an outline: bright corners, a fine line between them, a drawing in the middle,
    and over it all a faint glow."""
    n = SIZE
    xx, yy = px.grid(n, n)
    img = np.zeros((n, n, 4))

    def paint(mask, tone: int, alpha: float) -> None:
        img[mask, :3] = ramp(tone)
        img[mask, 3] = alpha

    edge = np.minimum(np.minimum(xx, n - 1 - xx), np.minimum(yy, n - 1 - yy))
    across, up = np.minimum(xx, n - 1 - xx), np.minimum(yy, n - 1 - yy)
    glow = yy % 4 < 2
    paint(glow, bright - 1, 0.17)
    paint(~glow, bright - 1, 0.1)
    paint(edge == 0, bright, 0.5)
    paint((edge < 2) & (across < 8) & (up < 8), bright, 1)
    paint((edge == 0) & (across < 3) & (up < 3), min(bright + 1, ramp.top), 1)

    mark = np.array([[c == "#" for c in row] for row in DRAWINGS[drawing]])
    h, w = mark.shape
    at = np.zeros((n, n), dtype=bool)
    at[(n - h) // 2 : (n + h) // 2, (n - w) // 2 : (n + w) // 2] = mark
    under = np.zeros_like(at)
    under[1:, :] = at[:-1, :]
    paint(under & ~at, 0, 0.6)
    paint(at, bright, 0.95)
    return img


def _spawner(texture: str, size: float, flat: bool) -> dict:
    def exactly(v):
        return {"Min": v, "Max": v}

    first = {"Scale": {"X": exactly(size), "Y": exactly(size)}, "Opacity": 1}
    if flat:
        first["Rotation"] = {"X": exactly(90)}
    fade = round(FADE * 100)
    return {
        "RenderMode": "BlendLinear",
        "ParticleRotationInfluence": "None",
        "ParticleRotateWithSpawner": True,
        "LinearFiltering": False,
        "LightInfluence": 0,
        "MaxConcurrentParticles": 1,
        "TotalParticles": exactly(1),
        "SpawnRate": exactly(100),
        "ParticleLifeSpan": exactly(LIFE),
        "Particle": {
            "Texture": texture,
            "FrameSize": {"Width": SIZE, "Height": SIZE},
            "ScaleRatioConstraint": "OneToOne",
            "UVOption": "None",
            "SoftParticles": "Disable",
            "Animation": {
                "0": {"Opacity": 0},
                str(fade): {"Opacity": 1},
                str(100 - fade): {"Opacity": 1},
                "100": {"Opacity": 0},
            },
            "InitialAnimationFrame": first,
        },
    }


def save(out: Path, folder: str, name: str, drawing: str, ramp: Ramp, bright: int, size: float = 0.96) -> None:
    """Writes the particle system called `name`: its picture, and the files that make it five sides
    of a cube `size` of a block across, with nothing underneath."""
    save_png(picture(drawing, ramp, bright), out / f"Common/Particles/Textures/Infinite/{name}.png")
    particles = out / f"Server/Particles/Infinite{folder}"
    texture = f"Particles/Textures/Infinite/{name}.png"
    for suffix, flat in (("", False), ("_Flat", True)):
        write_json(particles / f"Spawners/{name}{suffix}.particlespawner", _spawner(texture, size, flat))
    half = round(size / 2, 3)
    write_json(
        particles / f"{name}.particlesystem",
        {
            "Spawners": [
                {"SpawnerId": name, "PositionOffset": {"X": 0, "Y": 0, "Z": half}},
                {"SpawnerId": name, "PositionOffset": {"X": 0, "Y": 0, "Z": -half}},
                {"SpawnerId": name, "PositionOffset": {"X": half, "Y": 0, "Z": 0}, "RotationOffset": {"Yaw": 90}},
                {"SpawnerId": name, "PositionOffset": {"X": -half, "Y": 0, "Z": 0}, "RotationOffset": {"Yaw": 90}},
                {"SpawnerId": f"{name}_Flat", "PositionOffset": {"X": 0, "Y": half, "Z": 0}},
            ],
            "LifeSpan": LIFE + 0.5,
            "BoundingRadius": 2,
            "IsImportant": True,
        },
    )
