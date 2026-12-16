"""Fixed strokes for the glue tool's saved perimeter, internal seams and pending selection."""

from pathlib import Path

import numpy as np

from infinite_art.model import save_png, write_json
from infinite_art.particles import FOLDER, TEXTURES, span
from infinite_art.pixel import AMBER, BRASS, DEEP_TEAL, EMERALD, HONEY


ROOT = Path(__file__).resolve().parents[2] / "mods/kinetic/src/main/resources"
# GlueLines lifts exposed edges 1/32 of a block off each face. At a corner
# both strokes must extend at least that far beyond the original block.
CAP = .04
WIDTHS = {"Bond": 1 / 32, "Rim": 1 / 16, "Select": 1 / 16}
LIFE = 1.25  # Refreshed once a second while visible.


def _stroke(kind):
    """A fine uninterrupted seam, or a bright edge with a dark keyline against grass and snow."""
    img = np.empty((32, 32, 4))
    if kind == "Bond":
        # Bright terminal ticks on every internal join overwhelm small grids.
        img[:] = (*DEEP_TEAL(1), .36)
        img[5:27] = (*EMERALD(2), .50)
        img[11:21] = (*EMERALD(3), .57)
        return img

    selected = kind == "Select"
    if selected:
        ink, edge, core, tip = BRASS(0), AMBER(2), HONEY(6), HONEY(9)
    else:
        ink, edge, core, tip = DEEP_TEAL(1), EMERALD(2), EMERALD(3), EMERALD(4)
    img[:] = (*ink, .85)
    img[4:28] = (*edge, .97)
    img[9:23] = (*core, .98)
    # Keep the square ends filled to the last texel. A pair of pale bands
    # distinguishes an active selection even without the colour change.
    img[5:27, :2] = img[5:27, -2:] = (*tip, .98)
    if selected:
        img[2:30, 12:14] = img[2:30, 18:20] = (*tip, .98)
    return img


def _ribbon(texture, image, x, y, seam):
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
            # Renewal starts at 80% of the lifetime. The translucent seams
            # fade faster to avoid a flash as the two strokes overlap.
            "Animation": {
                "0": {"Opacity": .2},
                "5": {"Opacity": .62},
                "10": {"Opacity": .8},
                "15": {"Opacity": .94},
                "20": {"Opacity": 1},
                "75": {"Opacity": 1},
                "80": {"Opacity": .90 if seam else .98},
                "85": {"Opacity": .59 if seam else .89},
                "90": {"Opacity": .4 if seam else .76},
                "95": {"Opacity": .12 if seam else .45},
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
    for kind, width in WIDTHS.items():
        tile = _stroke(kind)
        for blocks in (1, 4, 16):
            suffix = "" if blocks == 1 else f"_{blocks}"
            length = blocks + 2 * CAP
            stroke = np.tile(tile, (1, blocks, 1))
            base = f"Kinetic_Glue_{kind}_"
            horizontal, vertical = base + "H" + suffix, base + "V" + suffix
            for key, image, x, y in ((horizontal, stroke, length, width),
                                     (vertical, stroke.transpose(1, 0, 2), width, length)):
                texture = f"{TEXTURES}{key}.png"
                save_png(image, ROOT / "Common" / texture)
                write_json(folder / "Spawners" / f"{key}.particlespawner", _ribbon(texture, image, x, y, kind == "Bond"))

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
