"""Check the exported animations or the release JAR supplied in GLYPH_ASSET_JAR."""

from collections import Counter, defaultdict
import json
import math
import os
from pathlib import Path
import unittest
from zipfile import ZipFile


RES = Path(__file__).resolve().parents[2] / "mods/glyph/src/main/resources"


def objects(value):
    if isinstance(value, list):
        for child in value:
            yield from objects(child)
    elif isinstance(value, dict):
        yield value
        for child in value.values():
            yield from objects(child)


def nodes(parts):
    for part in parts:
        yield part["name"]
        yield from nodes(part.get("children", []))


class AnimationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = os.environ.get("GLYPH_ASSET_JAR")
        if source:
            archive = ZipFile(source)
            cls.addClassCleanup(archive.close)
            paths = archive.namelist()
            read = archive.read
        else:
            paths = [p.relative_to(RES).as_posix() for p in RES.rglob("*") if p.is_file()]
            read = lambda key: (RES / key).read_bytes()

        cls.clips = {}
        cls.bindings = Counter()
        cls.targets = defaultdict(set)
        for name in paths:
            if name.endswith(".blockyanim"):
                cls.clips[name] = json.loads(read(name))
            if name.startswith("Server/Item/Items/") and name.endswith(".json"):
                for state in objects(json.loads(read(name))):
                    if state.get("CustomModelAnimation"):
                        clip = "Common/" + state["CustomModelAnimation"]
                        model = "Common/" + state["CustomModel"]
                        cls.targets[clip].add(model)
                        cls.bindings[clip, model] += 1

        cls.parts = {
            model: Counter(nodes(json.loads(read(model))["nodes"]))
            for _, model in cls.bindings
        }

    def test_every_animation_is_used(self):
        self.assertEqual(self.targets.keys(), self.clips.keys())
        self.assertGreaterEqual(len(self.clips), 20)
        self.assertGreaterEqual(len(self.parts), 52)
        self.assertGreaterEqual(sum(self.bindings.values()), 2263)

    def test_target_on_every_bound_model(self):
        for clip, models in self.targets.items():
            tracks = self.clips[clip]["nodeAnimations"]
            self.assertTrue(tracks, clip)
            for model in models:
                with self.subTest(clip=clip, model=model):
                    counts = self.parts[model]
                    self.assertEqual({node: counts[node] for node in tracks if counts[node] != 1}, {})

    def test_keyframes(self):
        for name, clip in self.clips.items():
            duration = clip["duration"]
            self.assertGreater(duration, 0)
            for part, track in clip["nodeAnimations"].items():
                animated = False
                for channel, frames in track.items():
                    if not frames:
                        continue
                    with self.subTest(clip=name, part=part, channel=channel):
                        previous = -1
                        for frame in frames:
                            time = frame["time"]
                            self.assertTrue(0 <= time <= duration and previous < time, time)
                            previous = time
                            delta = frame["delta"]
                            if delta != frames[0]["delta"]:
                                animated = True
                            if channel == "shapeVisible":
                                self.assertIsInstance(delta, bool)
                            else:
                                self.assertTrue(all(math.isfinite(v) for v in delta.values()))
                                if channel == "orientation":
                                    self.assertEqual(delta.keys(), {"x", "y", "z", "w"})
                                    self.assertAlmostEqual(sum(v * v for v in delta.values()), 1, delta=.002)
                                elif channel == "position":
                                    self.assertEqual(delta.keys(), {"x", "y", "z"})
                self.assertTrue(animated, (name, part))


if __name__ == "__main__":
    unittest.main()
