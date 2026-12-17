"""Compile extra arm poses into short seekable Hytale animations on the existing linkage.

Use python tools/art/arm_reaches.py to update just the arm animations and state references.
"""

import json
import math
import sys

from infinite_art import anim
from infinite_art.model import quat, write_json

# The first eight positions keep their original clips and saved bit masks.
LEGACY = {(-d, 0, 0) for d in (-2, -1, 1, 2)} | {(0, 0, d) for d in (-2, -1, 1, 2)}
GROUP = 16
STRIDE = 32


def targets():
    # Keep this ordering in sync with ArmReach in the server.
    for y in range(-4, 5):
        for z in range(-4, 5):
            for x in range(-4, 5):
                if 0 < x*x + y*y + z*z < 25 and (x, y, z) not in LEGACY:
                    yield x, y, z


def sample(arm_pose, t, x, y, z):
    yaw = math.degrees(math.atan2(x, z))
    pose = arm_pose(t, yaw, math.hypot(x, z), y)
    # Keep the sleeves rigid. After the normal stroke the slide and inner rod share the extra length.
    over = max(0, pose["LowerPiston"][1] - 20)
    for part in ("Lower", "Upper"):
        for end, size in (("Slide", 13), ("Piston", 14)):
            node = part + end
            pose[node] = (0, pose[node][1] - over / 4, 0)
            pose[node + "Stretch"] = (1, 1 + over / (2 * size), 1)
    pose["Drive"] = quat("z", 6 * t)
    pose["Follower"] = quat("z", -6 * t)
    return pose


def compact(keys, tolerance):
    """Keep a key where the interpolated pose first exceeds the linkage tolerance."""
    def split(a, b):
        if a + 1 >= b:
            return
        error, middle = max((math.dist(keys[i], [p + (q - p) * ((i - a) / (b - a))
                                                  for p, q in zip(keys[a], keys[b])]), i)
                            for i in range(a + 1, b))
        if error > tolerance:
            yield from split(a, middle)
            yield middle
            yield from split(middle, b)

    yield 0
    yield from split(0, len(keys) - 1)
    yield len(keys) - 1


def piece(arm_pose, step, offsets):
    channels = {}
    for slot, point in enumerate(offsets):
        poses = [sample(arm_pose, t, *point) for t in range(step + 1)]
        # Check the wrist and jaw against the exact selected target, in model units.
        x, y, z = point
        palm = poses[-1]["Palm"]
        assert math.dist(palm, (0, y * 32, math.hypot(x, z) * 32)) < .001, point
        for name in poses[0]:
            values = [p[name] for p in poses]
            node = name.removesuffix("Stretch")
            channel = "shapeStretch" if name != node else "orientation" if len(values[0]) == 4 else "position"
            if channel == "orientation":
                # The shortest path between quaternions must not cross the antipodal representation.
                for index in range(1, len(values)):
                    if sum(a*b for a, b in zip(values[index - 1], values[index])) < 0:
                        values[index] = tuple(-n for n in values[index])
            tolerance = {"orientation": .00065, "shapeStretch": .006, "position": .09}[channel]
            frames = channels.setdefault((node, channel), [])
            for t in compact(values, tolerance):
                key = slot * STRIDE + t
                if channel == "position":
                    frames.append(anim._offset(key, values[t]))
                else:
                    value = dict(zip("xyzw", [round(n, 6) for n in values[t]]))
                    frames.append({"time": key, "delta": value, "interpolationType": "linear"})
    tracks = {}
    for (name, channel), frames in channels.items():
        if any(key["delta"] != frames[0]["delta"] for key in frames):
            tracks.setdefault(name, anim._track())[channel] = frames
    return {"formatVersion": 1, "duration": STRIDE * len(offsets), "holdLastKeyframe": False, "nodeAnimations": tracks}


def clips(arm_pose, duration):
    assert duration == 60
    points = list(targets())
    assert len(points) == 476 and len(set(points)) == len(points)
    for start in range(0, len(points), GROUP):
        yield f"Reach{start // GROUP}", piece(arm_pose, duration // 2, points[start:start + GROUP])


def check_motion(linkage):
    """Inspect subframes of every distinct elevation and radius before writing the clips."""
    peak = 0
    _, _, _, _, rest = linkage(0, 1)
    for radius, height in {(math.hypot(x, z), y) for x, y, z in targets()}:
        elbow, hand, *_, length = linkage(0, radius, height)
        assert abs(length - rest) < .0001 and hand == (0, 30, 0)
        previous = None
        for sub in range(241):
            elbow, hand, a, b, length = linkage(sub / 8, radius, height)
            assert rest - .0001 <= length <= 92
            assert abs(math.hypot(hand[1] - elbow[1], hand[2] - 8 - elbow[2]) - length) < 1e-6
            # The end of each nested rod remains inside the next metal part.
            e = length - rest
            over = max(0, e - 20)
            slide = 7.75 + e / 2 - over / 4
            piston = 8.5 + e - over / 4
            assert slide - (13 + over / 2) / 2 <= 14
            assert piston - (14 + over / 2) / 2 <= slide + (13 + over / 2) / 2
            assert piston + (14 + over / 2) / 2 >= length - 2
            if previous is not None:
                rate = max(abs((u - v + 180) % 360 - 180) * 8 for u, v in zip(previous, (a, b)))
                peak = max(peak, rate)
                assert rate <= 17, (radius, height, sub / 8, rate)
            previous = (a, b)
    return peak


def main():
    from handling import ARM, COMMON, SERVER, REACH, BASE, arm_pose, b, linkage
    print(f"Peak hinge travel {check_motion(linkage):.2f} degrees per frame")
    item = SERVER / f"Items/Infinite/Kinetic_{ARM}.json"
    data = json.loads(item.read_text(encoding="utf8"))
    states = data["BlockType"]["State"]["Definitions"]
    total = 0
    for state, clip in clips(arm_pose, REACH):
        path = f"{BASE}/{ARM}_{state}.blockyanim"
        states[state] = dict(states["West"], CustomModelAnimation=path)
        if "--check" not in sys.argv:
            b.write_small_json(COMMON / path, clip)
        total += len(json.dumps(clip, separators=(",", ":")))
    if "--check" not in sys.argv:
        write_json(item, data)
    print(f"{len(list(targets()))} articulated reaches, {len(states)} total states, {total:,} animation bytes")


if __name__ == "__main__":
    main()
