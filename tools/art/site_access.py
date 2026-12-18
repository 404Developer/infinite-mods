"""Climbable workshop fittings. Build these blocks alone with python tools/art/site_access.py."""
import architecture as a
import build as b
import worksite
from infinite_art.model import Box, Model

FINISHES = {**a.WORKSHOP, **worksite.SHOP}


def ladder(body, trim, accent):
    parts = []
    for i, side in enumerate((-1, 1)):
        x = side * 11
        parts += [
            Box(f"Stringer{i}", (x, 16, -12), size=(3, 32, 4), paint=b.metal(body)),
            Box(f"Liner{i}", (x, 16, -9.5), size=(1, 32, 1), paint=b.metal(accent)),
        ]
        for n, y in enumerate((4, 28)):
            parts += [
                Box(f"Flange{i}{n}", (x, y, -15), size=(7, 5, 2), paint=b.metal(trim)),
                Box(f"Bolt{i}{n}", (x + side * 2.5, y, -13.5), size=(1, 2, 1), paint=b.metal(accent)),
            ]
    for i, y in enumerate((4, 12, 20, 28)):
        parts += [
            Box(f"Rung{i}", (0, y, -12), size=(19, 2, 3), paint=b.metal(accent)),
            Box(f"Tread{i}", (0, y + 1.5, -12), size=(13, 1, 2), paint=b.metal(trim)),
        ]
    return Model(parts), [((-14.5, 0, -16), (14.5, 32, -9))]


def scaffold(body, trim, accent):
    parts, bounds = [], [((-16, 29, -16), (16, 32, 16))]
    for i, x in enumerate((-14, 14)):
        for j, z in enumerate((-14, 14)):
            parts += [
                Box(f"Post{i}{j}", (x, 16.5, z), size=(3, 25, 3), paint=b.metal(body)),
                Box(f"Shoe{i}{j}", (x, 2, z), size=(4, 4, 4), paint=b.metal(trim)),
                Box(f"Band{i}{j}", (x, 24, z), size=(4, 3, 4), paint=b.metal(accent)),
            ]
            bounds.append(((x - 2, 0, z - 2), (x + 2, 29, z + 2)))
        parts.append(Box(f"Rim{i}", (x, 30.5, 0), size=(4, 3, 32), paint=b.metal(body)))
        parts.append(Box(f"Cross{i}", (x, 9, 0), size=(2, 2, 25), paint=b.metal(trim)))
        for n, y in enumerate((6, 14, 22)):
            parts.append(Box(f"Step{i}{n}", (0, y, x), size=(25, 2, 2), paint=b.metal(accent)))
            bounds.append(((-12.5, y - 1, x - 1), (12.5, y + 1, x + 1)))
    for n, z in enumerate(range(-14, 15, 4)):
        parts.append(Box(f"Slat{n}", (0, 30.5, z), size=(24, 3, 3), paint=b.metal(accent if n in (0, 7) else trim)))
    return Model(parts), bounds


def build():
    seed = b._made[0]
    try:
        for n, (finish, (body, trim, accent, _)) in enumerate(FINISHES.items()):
            casing = f"Kinetic_{finish}_Casing"
            for i, (name, make, quantity) in enumerate((("Ladder", ladder, 6), ("Scaffold", scaffold, 4))):
                b._made[0] = 1010000 + 1000 * n + 200 * i
                key = f"Kinetic_{finish}_{name}"
                model, boxes = make(body, trim, accent)
                a.block(key, model, [(casing, 1), (a.IRON, 1 if i == 0 else 2)], quantity, boxes, building=True)

                def climb(block):
                    block["MovementSettings"] = {"IsClimbable": True}
                    if name == "Ladder":
                        block["PlacementSettings"] = {"RotationMode": "BlockNormal"}

                b.edit_item(b.KINETIC, key, climb)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
