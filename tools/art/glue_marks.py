"""Fixed, translucent edge strokes for the glue tool's existing bonds and selection."""

from pathlib import Path

import numpy as np

from infinite_art.model import save_png, write_json
from infinite_art.particles import FOLDER, TEXTURES, span
from infinite_art.pixel import AMBER, EMERALD


ROOT = Path(__file__).resolve().parents[2] / "mods/kinetic/src/main/resources"
WIDTH = 1 / 32
LIFE = 1.25  # Refreshed once a second while visible.


def _stroke(ramp, selected):
    """One block of the stroke. The bright tips meet to mark each block in a long run."""
    img = np.empty((32, 32, 4))
    img[:] = (*ramp(0), .42)
    img[4:28] = (*ramp(2), .74)
    img[10:22] = (*ramp(3), .84)
    # The double tick on a selection also distinguishes the strokes without colour.
    if selected:
        img[:, 4:6] = img[:, -6:-4] = (*ramp(4), .92)
    img[:, :2] = img[:, -2:] = (*ramp(3), .88)
    img[5:27, :1] = img[5:27, -1:] = (*ramp(4), .94)
    return img


def _ribbon(texture, image, x, y):
    return {
        "RenderMode": "BlendLinear",
        "ParticleRotationInfluence": "None",
        "ParticleRotateWithSpawner": True,
        "LinearFiltering": False,
        "LightInfluence": 0,
        "MaxConcurrentParticles": 1,
        "TotalParticles": span(1, 1),
        "SpawnRate": span(100, 100),
        "ParticleLifeSpan": span(LIFE, LIFE),
        "Particle": {
            "Texture": texture,
            "FrameSize": {"Width": image.shape[1], "Height": image.shape[0]},
            "ScaleRatioConstraint": "None",
            "UVOption": "None",
            "SoftParticles": "Disable",
            # The replacement arrives at 80% of this stroke's life. Cross-fade
            # the overlapping quarter second so a steady joint doesn't pulse.
            "Animation": {
                "0": {"Opacity": .2},
                "5": {"Opacity": .62},
                "10": {"Opacity": .8},
                "20": {"Opacity": 1},
                "75": {"Opacity": 1},
                "80": {"Opacity": .96},
                "85": {"Opacity": .78},
                "90": {"Opacity": .52},
                "100": {"Opacity": 0},
            },
            "InitialAnimationFrame": {
                "Scale": {"X": span(x, x), "Y": span(y, y)},
                "Opacity": 1,
            },
        },
    }


def build_glue_marks():
    folder = ROOT / FOLDER
    for kind, ramp in (("Bond", EMERALD), ("Select", AMBER)):
        tile = _stroke(ramp, kind == "Select")
        for blocks in (1, 4, 16):
            suffix = "" if blocks == 1 else f"_{blocks}"
            # Reach past the 1/64-block lift off each face so corners meet.
            length = blocks + .04
            stroke = np.tile(tile, (1, blocks, 1))
            base = f"Kinetic_Glue_{kind}_"
            horizontal, vertical = base + "H" + suffix, base + "V" + suffix
            for key, image, x, y in ((horizontal, stroke, length, WIDTH),
                                     (vertical, stroke.transpose(1, 0, 2), WIDTH, length)):
                texture = f"{TEXTURES}{key}.png"
                save_png(image, ROOT / "Common" / texture)
                write_json(folder / "Spawners" / f"{key}.particlespawner", _ribbon(texture, image, x, y))

            # Cross two fixed planes along the same centreline. Each orientation
            # needs at most one quarter turn from the original XY plane.
            front = {"SpawnerId": horizontal}
            upright = {"SpawnerId": vertical}
            sides = {
                "X": [front, dict(front, RotationOffset={"Pitch": 90})],
                "Y": [upright, dict(upright, RotationOffset={"Yaw": 90})],
                "Z": [dict(front, RotationOffset={"Yaw": 90}), dict(upright, RotationOffset={"Pitch": 90})],
            }
            for axis, spawners in sides.items():
                write_json(folder / f"{base}{axis}{suffix}.particlesystem", {
                    "Spawners": spawners,
                    "LifeSpan": LIFE + .25,
                    "BoundingRadius": blocks // 2 + 1,
                    "CullDistance": 48,
                    "IsImportant": True,
                })


if __name__ == "__main__":
    build_glue_marks()
