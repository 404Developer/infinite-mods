"""Regression checks on assembled models, after the source geometry has been fitted."""

import json
from pathlib import Path
import tempfile
import unittest

import numpy as np

import build as b
import machine_layouts
import preview
import transmission
from infinite_art.model import Box, Model, Node


class FittingTest(unittest.TestCase):
    def block(self, name):
        path = b.CIRCUITRY / "Server/Item/Items/Infinite" / f"Circuitry_{name}.json"
        return json.loads(path.read_bytes())["BlockType"]

    def test_workshop_and_archive_surfaces(self):
        """Inspect the exported boxes so rounding, stretch and omitted faces count in the seam check."""
        def part(node):
            shape = node["shape"]
            attrs = dict(name=node["name"], pos=tuple(node["position"][k] for k in "xyz"),
                         rot=tuple(node["orientation"][k] for k in "xyzw"),
                         children=[part(child) for child in node["children"]])
            if shape["type"] == "none":
                return Node(**attrs)
            self.assertEqual(shape["type"], "box")
            self.assertFalse(any(shape["offset"].values()))
            self.assertTrue(shape["visible"])
            return Box(**attrs, faces=tuple(shape["textureLayout"]),
                       size=tuple(shape["settings"]["size"][k] for k in "xyz"),
                       stretch=tuple(shape["stretch"][k] for k in "xyz"))

        for name in ("Module_Splicer", "Tainted_Refinery", "Archive", "Grand_Archive"):
            states = self.block(name)["State"]["Definitions"]
            for phase in ("Built", "Working"):
                with self.subTest(machine=name, phase=phase):
                    path = b.CIRCUITRY / "Common" / states[phase]["CustomModel"]
                    mesh = Model([part(node) for node in json.loads(path.read_bytes())["nodes"]])
                    self.assertEqual(mesh.seams(), ([], []))
                    if name == "Archive":
                        # Only the scanner can meet the block boundary. Its bevel sits below it.
                        top = [box.name for box, axes, pos in mesh._boxes()
                               if pos[1] + abs(axes[1]) @ box.extent / 2 >= 32]
                        self.assertEqual(top, ["Scanner"])

    def test_reactor_window(self):
        """Even fully opaque surfaces must leave clear sightlines through the exported glass."""
        block = self.block("Reactor_Window")
        self.assertEqual(block["Opacity"], "Transparent")
        self.assertFalse(block.get("RequiresAlphaBlending"))
        common = b.CIRCUITRY / "Common"
        sides = {"North": (2, -1), "South": (2, 1), "West": (0, -1), "East": (0, 1),
                 "Down": (1, -1), "Up": (1, 1)}
        states = {"default": block, **block["State"]["Definitions"]}
        self.assertEqual(set(states), {"default", "Unfold"} |
                         {stage+side for side in sides for stage in ("Mounted", "Unfold")})
        # Project the actual quads onto a grid of viewing rays, without reading any texture alpha.
        u, v = np.meshgrid(np.arange(-15.75, 16, .5), np.arange(-15.75, 16, .5))
        for key, state in states.items():
            mesh = preview.load(common / state["CustomModel"], common / state["CustomModelTexture"][0]["Texture"])
            corners = np.array([p.corners for p in mesh.placed]) - [0, 16, 0]
            for side, (axis, sign) in sides.items():
                fitted = key not in ("default", "Unfold")
                if fitted and not key.endswith(side):
                    continue
                with self.subTest(state=key, face=side):
                    if fitted:
                        self.assertGreaterEqual((corners[:, :, axis]*sign).min(), 13.99)
                        self.assertLessEqual((corners[:, :, axis]*sign).max(), 16.01)
                    covered = np.zeros_like(u, dtype=bool)
                    for quad in np.delete(corners, axis, 2):
                        x, y = quad[0]
                        a, by = quad[1] - quad[0]
                        c, d = quad[3] - quad[0]
                        det = a*d - by*c
                        if abs(det) < 1e-4:
                            continue
                        s = ((u-x)*d - (v-y)*c)/det
                        t = ((v-y)*a - (u-x)*by)/det
                        covered |= (s >= 0) & (s < 1) & (t >= 0) & (t < 1)
                    self.assertFalse(covered[22:42, 22:42].any())
                    self.assertTrue(covered[:3].all() and covered[-3:].all())
                    self.assertTrue(covered[:, :3].all() and covered[:, -3:].all())
                    # A bright double glint at each corner, with over 70% of the full tile open.
                    self.assertGreater(np.count_nonzero(covered[6:-6, 6:-6]), 60)
                    self.assertLess(covered.mean(), .30)

    def test_fission_motion(self):
        """Fitted windows, all four ports and pressure plates seat once. Only live machines keep turning."""
        def tracks(name, key, loop=False):
            state = self.block(name)["State"]["Definitions"][key]
            common = b.CIRCUITRY / "Common"
            clip = json.loads((common / state["CustomModelAnimation"]).read_bytes())
            self.assertEqual(state["Looping"], loop)
            self.assertEqual(clip["holdLastKeyframe"], not loop)
            if not loop:
                self.assertEqual(clip["duration"], 84)
            data = clip["nodeAnimations"]
            def walk(nodes):
                for n in nodes:
                    yield n["name"]
                    yield from walk(n["children"])
            nodes = list(walk(json.loads((common / state["CustomModel"]).read_bytes())["nodes"]))
            self.assertTrue(data and all(nodes.count(name) == 1 for name in data))
            return data

        plates = tracks("Reactor_Wall", "Unfold")
        self.assertEqual(len(plates), 8)
        for drive in plates.values():
            sizes = [tuple(f["delta"].values()) for f in drive["shapeStretch"]]
            self.assertEqual(sizes[0], (1, 1, 1))
            self.assertIn((.5, .5, .5), sizes)
            self.assertEqual(sizes[-1], sizes[0])
            self.assertEqual(drive["position"][-1]["delta"], dict(x=0, y=0, z=0))
        for key in self.block("Reactor_Window")["State"]["Definitions"]:
            if key.startswith("Mounted"):
                continue
            jaws = tracks("Reactor_Window", key)
            self.assertEqual(len(jaws), 24 if key == "Unfold" else 6)
            for jaw in jaws.values():
                shown = [f["delta"] for f in jaw["shapeVisible"]]
                self.assertFalse(shown[0] or shown[-1])
                self.assertIn(True, shown)
                self.assertNotEqual(jaw["position"][0]["delta"], jaw["position"][-1]["delta"])
        for name in ("Reactor_Fuel_Port", "Reactor_Coolant_Port", "Reactor_Outlet", "Reactor_Monitor"):
            badges = tracks(name, "Unfold")
            self.assertEqual(len(badges), 6)
            self.assertTrue(all(len(t["orientation"]) >= 8 for t in badges.values()))
        for name, count in (("Reactor_Rod", 1), ("Reactor_Double_Rod", 2), ("Reactor_Quad_Rod", 4)):
            motion = tracks(name, "Working", True)
            self.assertGreater(len(motion["Collectors"]["orientation"]), 3)
            self.assertEqual(sum(bool(t["shapeUvOffset"]) for t in motion.values()), count)
            working = self.block(name)["State"]["Definitions"]["Working"]
            parts = json.loads((b.CIRCUITRY / "Common" / working["CustomModel"]).read_bytes())["nodes"]
            rotor = next(n for n in parts if n["name"] == "Collectors")
            self.assertEqual(sum(n["name"].startswith("Collar") for n in rotor["children"]), 2)
        for key in ("Sealed", "Working", "Warning", "Cooling"):
            motion = tracks("Fission_Reactor", key, key != "Sealed")
            self.assertEqual(sum(bool(t["orientation"]) for t in motion.values()), 6)
            self.assertTrue(any(t["position"] for t in motion.values()))


    def test_boiler_pipe_contacts(self):
        """The visible end of every socket meets the centre of a pipe at the cell boundary."""
        block = self.block("Steam_Boiler")
        common = b.CIRCUITRY / "Common"
        for state in (block, block["State"]["Definitions"]["Working"]):
            mesh = preview.load(common / state["CustomModel"], common / state["CustomModelTexture"][0]["Texture"])
            for axis, sign in ((0, -1), (0, 1), (1, 1), (2, -1), (2, 1)):
                with self.subTest(model=state["CustomModel"], axis=axis, sign=sign):
                    target = np.array([0, 16, 0])
                    target[axis] += sign * 16
                    self.assertTrue(any(np.allclose(face.corners[:, axis], target[axis], atol=1e-4)
                                        and np.allclose(face.corners.mean(axis=0), target, atol=1e-4)
                                        and np.count_nonzero(np.ptp(face.corners, axis=0) >= 7.99) == 2
                                        for face in mesh.placed))

    def test_hangar_clearance(self):
        """Check both resting meshes and subframes so a walkable opening cannot hide a raised leaf."""
        block = self.block("Hangar_Door")
        common = b.CIRCUITRY / "Common"
        for name, start, end in (("Open", 96, 1), ("Closed", 1, 96)):
            with self.subTest(state=name):
                state = block["State"]["Definitions"][name]
                mesh = common / state.get("CustomModel", block["CustomModel"])
                nodes = json.loads(mesh.read_bytes())["nodes"]
                clip = json.loads((common / state["CustomModelAnimation"]).read_bytes())
                self.assertTrue(clip["holdLastKeyframe"])
                times = np.arange(0, clip["duration"] - 1 + .125, .125)

                def height(keys, default):
                    if not keys:
                        return default
                    return np.interp(times, [p["time"] for p in keys], [p["delta"]["y"] for p in keys])

                top = np.zeros_like(times)
                resting = 0
                for node in nodes:
                    shape = node["shape"]
                    mid = node["position"]["y"] + shape["offset"]["y"]
                    half = shape["settings"]["size"]["y"] / 2
                    visible = shape["visible"]
                    if visible:
                        resting = max(resting, mid + half)
                    track = clip["nodeAnimations"].get(node["name"])
                    if track:
                        mid += height(track["position"], 0)
                        half *= height(track["shapeStretch"], 1)
                        for key in track["shapeVisible"]:
                            visible = np.where(times >= key["time"], key["delta"], visible)
                    self.assertTrue(np.all(mid - half >= -.001), node["name"])
                    top = np.maximum(top, np.where(visible, mid + half, 0))
                self.assertAlmostEqual(top[0], start, places=3)
                self.assertAlmostEqual(top[-1], end, places=3)
                self.assertEqual(resting, end)
                self.assertTrue(np.all(np.diff(top) * np.sign(end - start) >= -.001))


class DroneStationTest(unittest.TestCase):
    def setUp(self):
        self.seed = b._made[0]

    def tearDown(self):
        b._made[0] = self.seed

    def test_mirrored_faces(self):
        """Every exposed face must keep its painted rectangle, even on one-sided shells."""
        station = transmission.STATION
        item = json.loads((transmission.ITEMS / f"Circuitry_{station}.json").read_bytes())
        states = item["BlockType"]["State"]["Definitions"]
        models = {state["CustomModel"] for state in states.values()}
        for model in [*sorted(models), item["Model"]]:
            path = transmission.COMMON / model
            state = path.stem.removeprefix(station).lstrip("_") or "Built"
            with self.subTest(state=state):
                b._made[0] = transmission.SEED
                source = transmission.station("Built" if state in ("Fit", "Held") else state)
                source.pack()
                if state == "Fit":
                    source, _ = transmission.fitting(station, source)
                    source.pack()
                self.check_model(source, path, state == "Held")

    def check_model(self, source, path, carried):
        # Assembly reveals hidden pieces in stages. Include every one in the comparison.
        data = json.loads(path.read_bytes())
        for node in machine_layouts.walk(data["nodes"]):
            node["shape"]["visible"] = True
        with tempfile.TemporaryDirectory() as folder:
            mesh = Path(folder) / path.name
            mesh.write_text(json.dumps(data), encoding="utf8")
            result = preview.load(mesh, path.with_suffix(".png"))
        by_face = {(p.box.name, p.face): p for p in result.placed}
        self.assertEqual(len(by_face), len(source.placed))
        swap = {"left": "right", "right": "left"}
        shift = None
        for p in source.placed:
            key = p.box.name, swap.get(p.face, p.face)
            self.assertIn(key, by_face)
            q = by_face[key]
            self.assertEqual((q.x + q.w, q.y, -q.w, q.h), (p.x, p.y, p.w, p.h), key)
            self.assertTrue(0 <= q.x + q.w < q.x <= result.texture.shape[1], key)
            self.assertTrue(0 <= q.y < q.y + q.h <= result.texture.shape[0], key)
            # Reflection swaps the two columns of vertices. The carried model also
            # translates as a unit to centre the miniature on the player's hand.
            corners = p.corners[[1, 0, 3, 2]] * (-1, 1, 1)
            if shift is None:
                shift = q.corners[0] - corners[0] if carried else np.zeros(3)
            self.assertTrue(np.allclose(q.corners, corners + shift, atol=1e-4), key)


if __name__ == "__main__":
    unittest.main()
