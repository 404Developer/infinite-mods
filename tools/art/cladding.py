"""Workshop cladding frames. The second mesh projects the fitted material at one texel per unit."""
import json

import numpy as np

import architecture as a
import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, write_json
from infinite_art.pixel import BRASS, COBALT, GRAPHITE, STEEL


@b.painter
def frame(face, w, h, seed):
    x, y = px.grid(w, h)
    u, v = np.minimum(x, w - x - 1), np.minimum(y, h - y - 1)
    d = np.minimum(u, v)
    grain = px.tiles(x, y, seed, tw=3, th=2, p=.4)
    light = (face == "top") - (face == "bottom")
    # Rolled cobalt rail with a dark pocket, a brass slide at each corner and a steel centre catch.
    img = px.image(COBALT, 2 + grain + light - (y % 6 == 5))
    img[(d == 0) & ((x == 0) | (y == 0)), :3] = COBALT(4)
    img[(x == w - 1) | (y == h - 1), :3] = COBALT(0)
    if min(w, h) >= 12:
        inset = d >= 3
        img[inset, :3] = GRAPHITE.map((1 + grain + (x % 5 == 2) - (x % 5 == 1))[inset])
        img[(d == 3) | (d == 4) & (y < 6), :3] = GRAPHITE(0)
        img[(u <= 3) & (v <= 3), :3] = BRASS(2)
        img[(u <= 2) & (v == 1), :3] = BRASS(4)
        img[(u == 2) & (v == 2), :3] = GRAPHITE(0)
        r = np.abs(x - w / 2 + .5) + np.abs(y - h / 2 + .5)
        img[r <= 5, :3] = GRAPHITE(0)
        img[r <= 4, :3] = STEEL(2)
        img[(r == 4) & (y < h / 2), :3] = STEEL(4)
        img[r < 3, :3] = BRASS(2)
        img[(r < 3) & (x == w // 2), :3] = GRAPHITE(1)
    else:
        img[(u == 1) & (v == 1), :3] = BRASS(4)
    return img


def profiles():
    yield "Block", 2, [((-16, 0, -16), (16, 32, 16))]
    yield "Step", 4, [((-16, 0, 0), (16, 16, 16))]
    yield "Panel", 8, [((-16, 0, 12), (16, 32, 16))]
    rails = [((-16, y, -2), (16, y + 4, 2)) for y in (0, 28)]
    rails.extend(((x, 4, -2), (x + 4, 28, 2)) for x in range(-14, 11, 8))
    yield "Bars", 6, rails


def project(body, boxes):
    mesh = body.to_json()
    for node, ((x, y, z), (xx, yy, zz)) in zip(mesh["nodes"], boxes, strict=True):
        offsets = {"front": (16 + x, 32 - yy), "back": (16 - xx, 32 - yy),
                   "left": (16 + z, 32 - yy), "right": (16 - zz, 32 - yy),
                   "top": (16 + x, 16 + z), "bottom": (16 + x, 16 - zz)}
        for face, uv in node["shape"]["textureLayout"].items():
            u, v = offsets[face]
            width = zz - z if face in ("left", "right") else xx - x
            height = zz - z if face in ("top", "bottom") else yy - y
            assert 0 <= u <= 32 - width and 0 <= v <= 32 - height
            uv.update(offset={"x": u, "y": v}, angle=0)
    return mesh


def build():
    saved = b._made[0]
    try:
        for i, (kind, count, boxes) in enumerate(profiles()):
            b._made[0] = 267000 + i * 100
            key = "Kinetic_Cladding_" + kind
            parts = []
            for n, (lo, hi) in enumerate(boxes):
                middle = tuple((a + b) / 2 for a, b in zip(lo, hi))
                size = tuple(b - a for a, b in zip(lo, hi))
                parts.append(Box("Frame" + str(n), middle, size=size, paint=frame()))
            model = Model(parts)
            a.block(key, model, [("Kinetic_Plate_Brass", 1), ("Kinetic_Riveted_Casing", 1)], count,
                    boxes, component="KineticCladding", building=True)
            path = b.KINETIC / f"Server/Item/Items/Infinite/{key}.json"
            data = json.loads(path.read_text())
            block = data["BlockType"]
            block.update(InteractionHint="kinetic.interactionHints.cladding",
                         Interactions={"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticCladding"}]}})
            write_json(path, data)
            covered = block["CustomModel"].replace(".blockymodel", "_Covered.blockymodel")
            b.write_small_json(b.KINETIC / "Common" / covered, project(model, boxes))
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build()
