"""Block animations in Hytale's .blockyanim format."""

from __future__ import annotations

from .model import quat

ROTOR = "Rotor"
FRAMES = 60


def spin(reverse: bool = False, node: str = ROTOR, frames: int = FRAMES) -> dict:
    """One full turn of a node about its +Y every `frames` frames, looping.

    Keys sit a third of a turn apart, so each step is shorter than half a turn and the
    interpolation can only go one way round.
    """
    sign = -1 if reverse else 1
    keys = []
    for i, angle in enumerate((0, 120, -120)):
        q = quat("y", sign * angle)
        keys.append(
            {
                "time": i * frames // 3,
                "delta": {"x": q[0], "y": q[1], "z": q[2], "w": q[3]},
                "interpolationType": "linear",
            }
        )
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": False,
        "nodeAnimations": {
            node: {
                "position": [],
                "orientation": keys,
                "shapeStretch": [],
                "shapeVisible": [],
                "shapeUvOffset": [],
            }
        },
    }
