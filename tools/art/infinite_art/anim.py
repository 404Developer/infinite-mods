"""Block animations in Hytale's .blockyanim format."""

from __future__ import annotations

from .model import quat

ROTOR = "Rotor"
FRAMES = 60
STEPS = 12


def _track(orientation=(), visible=()) -> dict:
    return {
        "position": [],
        "orientation": list(orientation),
        "shapeStretch": [],
        "shapeVisible": list(visible),
        "shapeUvOffset": [],
    }


def _turning(axis: str, turns: float, frames: int) -> list[dict]:
    """Keys turning a node `turns` times about `axis` every `frames` frames.

    Keys sit a twelfth of the loop apart: as long as a step is well under half a turn (three turns
    a loop make a quarter turn a step), the interpolation can only go one way round, and blending
    between two keys keeps an even speed. Meshed gears need that: their teeth pass a texel apart.
    """
    keys = []
    for i in range(STEPS):
        q = quat(axis, 360.0 * turns * i / STEPS)
        keys.append({"time": i * frames // STEPS, "delta": {"x": q[0], "y": q[1], "z": q[2], "w": q[3]}, "interpolationType": "linear"})
    return keys


def turns(nodes: dict[str, tuple[str, float]], reverse: bool = False, frames: int = FRAMES) -> dict:
    """Each named node turning about its axis ("x", "y" or "z") a whole number of times a loop,
    counterclockwise seen from the axis's + end (negative turns go the other way). The nodes should
    rest unturned, so a turn means the same whether the game adds it to the node's own or not."""
    sign = -1 if reverse else 1
    for name, (_, n) in nodes.items():
        assert float(n).is_integer() and abs(n) <= 3, f"{name}: whole turns only, at most three a loop"
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": False,
        "nodeAnimations": {name: _track(orientation=_turning(axis, sign * n, frames)) for name, (axis, n) in nodes.items()},
    }


def spin(reverse: bool = False, node: str = ROTOR, frames: int = FRAMES) -> dict:
    """One full turn of a node about its +Y every `frames` frames, looping."""
    return turns({node: ("y", 1)}, reverse, frames)


NEEDLES = ("Needle", "Needle_Back")


def gauge_spin(level: int, levels: int, sweep: float, reverse: bool = False, needles=NEEDLES) -> dict:
    """spin(), with each gauge needle held `level` steps of `levels` round its sweep, clockwise from
    where the model points it.

    A block plays one animation at a time, and its rotor needs that clock; so each reading of the
    gauge is an animation of its own, picked by the block's state. A second dial, on the back of a
    block, has its needle under Needle_Back, turned with its dial so it too reads clockwise.
    """
    animation = spin(reverse)
    q = quat("z", -sweep * level / levels)
    key = {"x": q[0], "y": q[1], "z": q[2], "w": q[3]}
    for needle in needles:
        animation["nodeAnimations"][needle] = _track(
            orientation=[{"time": t, "delta": key, "interpolationType": "linear"} for t in (0, FRAMES // 2)]
        )
    return animation


def visibility(shown: dict[str, bool], frames: int = FRAMES) -> dict:
    """Shows or hides each named node, and holds it so: a reading made of parts that light up."""
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": True,
        "nodeAnimations": {name: _track(visible=[{"time": 0, "delta": bool(v)}]) for name, v in shown.items()},
    }
