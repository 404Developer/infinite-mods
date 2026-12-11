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
# Keys a sixth of a turn apart in a gauge's animation: still well under half a turn, so the rotor
# can only go one way round, and the file stays small for all its stretches.
GAUGE_KEYS_PER_TURN = 6


def gauge(levels: int, sweep: float, turns: int, reverse: bool = False, needles=NEEDLES, frames: int = FRAMES) -> dict:
    """The animation every gauge plays: for each reading from 0 to `levels`, a stretch of `turns`
    turns of the rotor about its +Y (backwards if `reverse`), one stretch after the other, with each
    needle held `reading` steps of `levels` round its `sweep`, clockwise from where the model points
    it, all through its stretch.

    A block plays one animation, and its rotor needs that clock; so the game is sent a frame in the
    stretch of the reading the gauge shows, as far into it as the rotor's angle says, and the needle
    moves by being sent into another stretch (KineticAnimation.frame). A second dial, on the back of
    a block, has its needle under Needle_Back, turned with its dial so it too reads clockwise.
    """
    span = turns * frames
    keys = turns * GAUGE_KEYS_PER_TURN
    sign = -1 if reverse else 1
    rotor, needle = [], []
    for level in range(levels + 1):
        start = level * span
        for i in range(keys):
            q = quat("y", sign * 360.0 * turns * i / keys)
            rotor.append({"time": start + i * span // keys, "delta": {"x": q[0], "y": q[1], "z": q[2], "w": q[3]}, "interpolationType": "linear"})
        q = quat("z", -sweep * level / levels)
        held = {"x": q[0], "y": q[1], "z": q[2], "w": q[3]}
        needle += [{"time": t, "delta": held, "interpolationType": "linear"} for t in (start, start + span - 1)]
    tracks = {ROTOR: _track(orientation=rotor)}
    for name in needles:
        tracks[name] = _track(orientation=[dict(key) for key in needle])
    return {
        "formatVersion": 1,
        "duration": (levels + 1) * span,
        "holdLastKeyframe": False,
        "nodeAnimations": tracks,
    }


READING_FRAMES = 4


def readings(shown: dict[str, list[bool]], frames: int = READING_FRAMES) -> dict:
    """Shows one of many readings: each, from 0, has a stretch of a few frames, in which each named
    node is seen or not, as its list has it for that reading. A block has the game hold it still at
    a frame in the middle of the stretch of the reading it shows (BlockFrames)."""
    (count,) = {len(seen) for seen in shown.values()}
    tracks = {}
    for name, seen in shown.items():
        keys = []
        for i, on in enumerate(seen):
            if i == 0 or on != seen[i - 1]:
                if i:
                    keys.append({"time": i * frames - 1, "delta": seen[i - 1]})
                keys.append({"time": i * frames, "delta": on})
        tracks[name] = _track(visible=keys)
    return {
        "formatVersion": 1,
        "duration": count * frames,
        "holdLastKeyframe": False,
        "nodeAnimations": tracks,
    }


def machine(shown: dict[str, list[tuple[int, bool]]], spins: dict[str, tuple[str, float]] | None = None, frames: int = FRAMES) -> dict:
    """What a machine does, looping: each named node seen or not from the frames its list gives, and
    each in `spins` turning about its axis a whole number of times a loop (see turns)."""
    tracks = {}
    for name, (axis, n) in (spins or {}).items():
        assert float(n).is_integer() and abs(n) <= 3, f"{name}: whole turns only, at most three a loop"
        tracks[name] = _track(orientation=_turning(axis, n, frames))
    for name, keys in shown.items():
        assert name not in tracks, f"{name} both turns and flickers"
        held = []
        for i, (time, on) in enumerate(keys):
            # Held to the frame before the next: nothing in between the two.
            held.append({"time": time, "delta": on})
            end = (keys[i + 1][0] if i + 1 < len(keys) else frames) - 1
            if len(keys) > 1 and end > time:
                held.append({"time": end, "delta": on})
        tracks[name] = _track(visible=held)
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": False,
        "nodeAnimations": tracks,
    }


def visibility(shown: dict[str, bool], frames: int = FRAMES) -> dict:
    """Shows or hides each named node, and holds it so: a reading made of parts that light up."""
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": True,
        "nodeAnimations": {name: _track(visible=[{"time": 0, "delta": bool(v)}]) for name, v in shown.items()},
    }
