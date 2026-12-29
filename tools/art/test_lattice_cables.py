"""A covered cable's mesh and collision arm must end behind its plate."""
import json
import unittest
from pathlib import Path

from lattice import BLOCKS, COMMON, COVERED, FACES, HITBOX, RES


def read(p):
    return json.loads(p.read_text(encoding="utf-8"))


class CableGeometry(unittest.TestCase):
    def test_panel_join(self):
        # Test the generated geometry rather than trusting a nominal model
        # size. Each point on the outside surface should be covered once.
        panels = sorted((COMMON/"Items/Infinite/Lattice").glob("Facade*.blockymodel"))
        self.assertEqual(6,len(panels))
        for path in panels:
            with self.subTest(finish=path.stem):
                nodes = read(path)["nodes"]
                for face,sign in (("front",1),("back",-1)):
                    grid = set()
                    for node in nodes:
                        shape = node["shape"]
                        size = shape["settings"]["size"]
                        x,y,z = (node["position"][axis] for axis in "xyz")
                        w,h,d = (size[a]*shape["stretch"][a] for a in "xyz")
                        sides = shape["textureLayout"]
                        if "left" in sides or "right" in sides:
                            self.assertLess(abs(x)+w/2,16)
                            self.assertEqual(h,32)
                        if "top" in sides or "bottom" in sides:
                            self.assertLess(abs(y)+h/2,16)
                            self.assertEqual(w,32)
                        if face not in sides:
                            continue
                        self.assertEqual(sign*z+d/2,1)
                        for i in range(int(16+x-w/2),int(16+x+w/2)):
                            for j in range(int(16+y-h/2),int(16+y+h/2)):
                                self.assertNotIn((i,j),grid)
                                grid.add((i,j))
                    self.assertEqual(grid,{(i,j) for i in range(32) for j in range(32)})

    def test_flush_contact(self):
        for key in COVERED:
            for prefix in ("Lattice_Shell_","Lattice_Dense_Shell_"):
                boxes = read(HITBOX/(prefix+str(key)+".json"))["Boxes"]
                for i,v in enumerate(FACES):
                    if not key & (64<<i):
                        continue
                    axis = next(j for j,t in enumerate(v) if t)
                    point = tuple(1 if t>0 else 0 if t<0 else .5 for t in v)
                    at_face = [box for box in boxes if all(box["Min"][a]<=u<=box["Max"][a]
                                                            for a,u in zip("XYZ",point))]
                    self.assertEqual(len(at_face),1)
                    for j,a in enumerate("XYZ"):
                        size = at_face[0]["Max"][a]-at_face[0]["Min"][a]
                        self.assertEqual(size,2/32 if j==axis else 1)

    def test_recessed_ends(self):
        seen = set()
        for name in ("Glass_Cable", "Covered_Cable", "Smart_Cable", "Covered_Dense_Cable", "Smart_Dense_Cable"):
            base = RES/"Server/Item/Items/Infinite"/f"Lattice_{name}.json"
            states = read(base)["BlockType"]["State"]["Definitions"]
            for key in COVERED:
                caps, arms = divmod(key, 64)
                model = BLOCKS+f"{name}_Shell_{key}.blockymodel"
                self.assertNotIn(model, seen)
                seen.add(model)
                for colour in range(17):
                    label = (f"C{colour}" if colour else "")+f"Shell{key}"
                    for suffix in ("", "Rung"):
                        state = states[label+suffix]
                        self.assertEqual(model, state["CustomModel"])
                        self.assertEqual(state["HitboxType"], state["InteractionHitboxType"])
                nodes = read(COMMON/model)["nodes"]
                boxes = read(HITBOX/(state["HitboxType"]+".json"))["Boxes"]
                self.assertEqual(1+arms.bit_count()+caps.bit_count(), len(boxes))
                for side, direction in enumerate(FACES):
                    axis = next(i for i, value in enumerate(direction) if value)
                    coord = "xyz"[axis]
                    sign = direction[axis]
                    plate = caps & 1 << side
                    present = arms & 1 << side
                    def end(node):
                        shape = node["shape"]
                        centre = node["position"][coord] - (16 if axis==1 else 0)
                        half = shape["settings"]["size"][coord]*shape["stretch"][coord]/2
                        return sign*centre + half
                    cap = [n for n in nodes if n["name"]==f"Cap{side}"]
                    self.assertEqual(int(bool(present)), len(cap))
                    if not present:
                        continue
                    tip = max(map(end, nodes))
                    self.assertAlmostEqual(13.25 if plate else 16, tip, places=4)
                    if plate:
                        link = next(n for n in nodes if n["name"]==f"Link{side}")
                        self.assertLess(end(link), end(cap[0]))
                        self.assertLess(tip, 14)
                        arm = boxes[1+(arms & ((1<<side)-1)).bit_count()]
                        extent = (arm["Max" if sign>0 else "Min"][coord.upper()]-.5)*sign
                        self.assertAlmostEqual(extent, 14/32, places=4)
        self.assertEqual(235, len(seen))


if __name__ == "__main__":
    unittest.main()
