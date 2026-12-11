"""Block animations in Hytale's .blockyanim format."""

from __future__ import annotations

import math

from .model import quat

ROTOR = "Rotor"
FRAMES = 60
STEPS = 12


def _track(orientation=(), visible=(), position=(), slide=()) -> dict:
    return {
        "position": list(position),
        "orientation": list(orientation),
        "shapeStretch": [],
        "shapeVisible": list(visible),
        "shapeUvOffset": list(slide),
    }


def _turning(axis: str, turns: float, frames: int) -> list[dict]:
    """Keys turning a node `turns` times about `axis` every `frames` frames.

    Keys sit a twelfth of the loop apart, or closer for a node that turns more than three times a
    loop: as long as a step is at most a quarter turn, the interpolation can only go one way round,
    and blending between two keys keeps an even speed. Meshed gears need that: their teeth pass a
    texel apart.
    """
    steps = _steps(turns, frames)
    keys = []
    for i in range(steps):
        q = quat(axis, 360.0 * turns * i / steps)
        keys.append({"time": i * frames // steps, "delta": {"x": q[0], "y": q[1], "z": q[2], "w": q[3]}, "interpolationType": "linear"})
    return keys


def _steps(turns: float, frames: int) -> int:
    """How many keys a loop: STEPS, or more if each would be over a quarter turn from the last; as
    many as go evenly into the loop's frames."""
    for steps in range(max(STEPS, math.ceil(4 * abs(turns))), frames + 1):
        if frames % steps == 0:
            return steps
    raise ValueError(f"{turns} turns are too many for a loop of {frames} frames")


def turns(nodes: dict[str, tuple[str, float]], reverse: bool = False, frames: int = FRAMES) -> dict:
    """Each named node turning about its axis ("x", "y" or "z") a whole number of times a loop,
    counterclockwise seen from the axis's + end (negative turns go the other way). The nodes should
    rest unturned, so a turn means the same whether the game adds it to the node's own or not."""
    sign = -1 if reverse else 1
    for name, (_, n) in nodes.items():
        assert float(n).is_integer(), f"{name}: whole turns only"
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": False,
        "nodeAnimations": {name: _track(orientation=_turning(axis, sign * n, frames)) for name, (axis, n) in nodes.items()},
    }


def spin(reverse: bool = False, node: str = ROTOR, frames: int = FRAMES) -> dict:
    """One full turn of a node about its +Y every `frames` frames, looping."""
    return turns({node: ("y", 1)}, reverse, frames)


def sliding(slides: dict[str, tuple[int, int]], spins: dict[str, tuple[str, float]], reverse: bool = False, frames: int = FRAMES) -> dict:
    """A belt going round: the picture on each of a named node's faces slides down the face, `far`
    texels a loop, where it repeats itself every `period`: {name: (far, period)}. A whole number of
    repeats goes by each loop, and the face's picture goes on for `period` texels above it
    (Box.slides). Each in `spins` turns meanwhile (see turns)."""
    sign = -1 if reverse else 1
    tracks = {name: _track(orientation=_turning(axis, sign * n, frames)) for name, (axis, n) in spins.items()}
    for name, (far, period) in slides.items():
        assert far % period == 0, f"{name}: {far} texels a loop, which isn't a whole number of repeats of {period}"
        keys = []
        for t in range(frames):
            by = math.floor(sign * far * t / frames) % period
            if not keys or keys[-1]["delta"]["y"] != by:
                keys.append({"time": t, "delta": {"x": 0, "y": by}})
        tracks[name] = _track(slide=keys)
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": False,
        "nodeAnimations": tracks,
    }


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


def striking(arm: str, stroke: list[tuple[int, tuple]], axis: str, idle: int, span: int, reverse: bool = False, frames: int = FRAMES) -> dict:
    """The animation of a block with an arm that strikes now and then, its rotor turning about
    `axis` all through it (backwards if `reverse`): first `idle` turns with the arm at rest; then
    its stroke, made once starting from each frame of a turn, `span` frames apart, which is a frame
    more than some whole turns (KineticAnimation.strokeFrame). `stroke` says how far the arm is from
    its rest, as (x, y, z), so many frames into it."""
    assert span % frames == 1 and stroke[0] == (0, (0, 0, 0)) and stroke[-1][0] < span and stroke[-1][1] == (0, 0, 0)
    start = idle * frames
    duration = start + frames * span
    step = frames // GAUGE_KEYS_PER_TURN
    sign = -1 if reverse else 1
    rotor = []
    for time in range(0, duration, step):
        x, y, z, w = (round(float(v), 5) for v in quat(axis, sign * 360.0 * time / frames))
        rotor.append({"time": time, "delta": {"x": x, "y": y, "z": z, "w": w}, "interpolationType": "linear"})
    reach = [_offset(0, (0, 0, 0))]
    for began in range(frames):
        reach += [_offset(start + began * span + time, by) for time, by in stroke]
    return {
        "formatVersion": 1,
        "duration": duration,
        "holdLastKeyframe": False,
        "nodeAnimations": {ROTOR: _track(orientation=rotor), arm: _track(position=reach)},
    }


READING_FRAMES = 3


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


def _seen(keys: list[tuple[int, bool]], frames: int) -> list[dict]:
    """Keys that show a node or don't, from each frame that `keys` gives to the frame before the
    next: nothing in between the two."""
    held = []
    for i, (time, on) in enumerate(keys):
        held.append({"time": time, "delta": on})
        end = (keys[i + 1][0] if i + 1 < len(keys) else frames) - 1
        if len(keys) > 1 and end > time:
            held.append({"time": end, "delta": on})
    return held


def _offset(time: float, by) -> dict:
    """A key that moves a node by so much from where it rests."""
    x, y, z = (round(float(v), 4) for v in by)
    return {"time": int(round(time)), "delta": {"x": x, "y": y, "z": z}, "interpolationType": "linear"}


def stroke_start(phase: float) -> float:
    """How far along its stroke, from -1 to 1, a part starts that goes to and fro."""
    return math.sin(2 * math.pi * phase)


def _stroke(reach, times: int, phase: float, frames: int) -> list[dict]:
    """Keys that move a node to and fro, so many times a loop, `reach` either way of the middle of
    its stroke; it rests where it starts, a share `phase` of the way through one (stroke_start)."""
    steps = STEPS * times
    along = [math.sin(2 * math.pi * (i / STEPS + phase)) - stroke_start(phase) for i in range(steps)]
    return [_offset(i * frames / steps, [r * a for r in reach]) for i, a in enumerate(along)]


def machine(
    shown: dict[str, list[tuple[int, bool]]],
    spins: dict[str, tuple[str, float]] | None = None,
    frames: int = FRAMES,
    strokes: dict[str, tuple] | None = None,
    moves: dict[str, list[tuple]] | None = None,
) -> dict:
    """What a machine does, looping: each named node seen or not from the frames its list gives,
    each in `spins` turning about its axis a whole number of times a loop (see turns), each in
    `strokes` going to and fro: how far (x, y, z), how many times a loop, and where it starts; and
    each in `moves` going from place to place: at which frames it's where, from where it rests."""
    tracks = {}
    for name, (axis, n) in (spins or {}).items():
        assert float(n).is_integer() and abs(n) <= 3, f"{name}: whole turns only, at most three a loop"
        tracks[name] = _track(orientation=_turning(axis, n, frames))
    for name, (reach, times, phase) in (strokes or {}).items():
        tracks[name] = _track(position=_stroke(reach, times, phase, frames))
    for name, keys in (moves or {}).items():
        tracks[name] = _track(position=[_offset(time, by) for time, by in keys])
    for name, keys in shown.items():
        assert name not in tracks, f"{name} both moves and flickers"
        tracks[name] = _track(visible=_seen(keys, frames))
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": False,
        "nodeAnimations": tracks,
    }


# How a part moves from one place to another, by how much of the time has gone.
EASES = {"out": lambda f: 1 - (1 - f) ** 2.4, "in": lambda f: f**2, "line": lambda f: f}


def unfolding(moves: dict[str, list[tuple]], shown: dict[str, list[tuple[int, bool]]], frames: int) -> dict:
    """What a machine does once, as it unfolds. Each node in `moves` goes as its steps say: each the
    frames it starts and ends at, where from and where to, as (x, y, z) from where it rests, and how
    it goes there (EASES; "out", slower and slower, if it doesn't say). It starts where its first
    step does, and stays where a step leaves it. Each in `shown` is seen or not (see machine)."""
    tracks = {}
    for name, steps in moves.items():
        keys = []
        for start, end, *places in steps:
            here, there, *how = places
            ease = EASES[how[0] if how else "out"]
            count = max(2, round((end - start) / 3))
            for i in range(count + 1):
                f = i / count
                keys.append(_offset(start + (end - start) * f, [a + (b - a) * ease(f) for a, b in zip(here, there)]))
        if keys[0]["time"] > 0:
            keys.insert(0, {**keys[0], "time": 0})
        tracks[name] = _track(position=[key for i, key in enumerate(keys) if i == 0 or key["time"] > keys[i - 1]["time"]])
    for name, keys in shown.items():
        tracks.setdefault(name, _track())["shapeVisible"] = _seen(keys, frames)
    return {
        "formatVersion": 1,
        "duration": frames,
        "holdLastKeyframe": True,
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
