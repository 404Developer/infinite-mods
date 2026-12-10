"""Renders any .blockymodel with its texture, from a few angles, into one PNG: for reviewing models.

    python tools/art/preview.py MODEL.blockymodel TEXTURE.png OUT.png [--size 384] [--angles -45:30,45:30,-135:20,0:90]

Reads boxes and quads (with their offset, stretch and the face layout's offset and mirror), so it
shows the game's own models as well as ours. Only for looking at: it writes nothing anywhere else.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image

sys.path.insert(0, str(Path(__file__).resolve().parent))

from infinite_art.model import Box, Model, Placed, face_corners, face_size, qmatrix  # noqa: E402
from infinite_art.render import render_icon  # noqa: E402

QUAD_FACE = {"+Z": "front", "-Z": "back", "+X": "right", "-X": "left", "+Y": "top", "-Y": "bottom"}


def _vec(v, default=0.0):
    return np.array([v.get("x", default), v.get("y", default), v.get("z", default)], dtype=float)


def load(model_path: Path, texture_path: Path) -> Model:
    data = json.loads(model_path.read_text(encoding="utf-8"))
    tex = np.asarray(Image.open(texture_path).convert("RGBA")).astype(float) / 255
    placed: list[Placed] = []

    def walk(node: dict, parent_m: np.ndarray, parent_o: np.ndarray) -> None:
        o = node.get("orientation", {})
        m = parent_m @ qmatrix((o.get("x", 0), o.get("y", 0), o.get("z", 0), o.get("w", 1)))
        origin = parent_o + parent_m @ _vec(node.get("position", {}))
        shape = node.get("shape") or {}
        kind = shape.get("type")
        if kind in ("box", "quad") and shape.get("visible", True):
            settings = shape.get("settings", {})
            size = _vec(settings.get("size", {}))
            stretch = _vec(shape.get("stretch", {}), 1.0)
            offset = _vec(shape.get("offset", {}))
            double = bool(shape.get("doubleSided"))
            if kind == "quad":
                faces = [QUAD_FACE.get(settings.get("normal", "+Z"), "front")]
                normal = settings.get("normal", "+Z")
                # A quad is a box face with no depth: lay its size out across the normal's plane.
                w, h = size[0], size[1]
                size = {"Z": (w, h, 0), "X": (0, h, w), "Y": (w, 0, h)}[normal[1]]
                size = np.array(size, dtype=float)
            else:
                faces = list(shape.get("textureLayout", {}).keys())
            layout = shape.get("textureLayout", {})
            box = Box(node.get("name", ""), size=tuple(size), double_sided=double or kind == "quad")
            for face in faces:
                if face not in layout:
                    continue
                fw, fh = face_size(tuple(size), face)
                if face in ("front", "back") and kind == "quad" and fh == 0:
                    fw, fh = size[0], size[1]
                corners = face_corners(tuple(size * stretch), face) + offset
                corners = np.array([origin + m @ c for c in corners])
                spec = layout[face]
                mirror = spec.get("mirror", {})
                angle = int(spec.get("angle", 0)) % 360
                # Texture order is top-left, top-right, bottom-right, bottom-left; mirroring and
                # turning the picture change which corner of it lands on which corner of the face.
                order = [0, 1, 2, 3]
                if mirror.get("x"):
                    order = [order[1], order[0], order[3], order[2]]
                if mirror.get("y"):
                    order = [order[3], order[2], order[1], order[0]]
                turns = angle // 90
                order = order[turns:] + order[:turns]
                tw, th = (fh, fw) if turns % 2 else (fw, fh)
                p = Placed(box, face, int(spec["offset"]["x"]), int(spec["offset"]["y"]), int(round(tw)), int(round(th)), corners[order])
                if p.w > 0 and p.h > 0:
                    placed.append(p)
        for child in node.get("children", []):
            walk(child, m, origin)

    for n in data.get("nodes", []):
        walk(n, np.eye(3), np.zeros(3))
    model = Model([])
    model.placed = placed
    model.texture = tex
    return model


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("model", type=Path)
    ap.add_argument("texture", type=Path)
    ap.add_argument("out", type=Path)
    ap.add_argument("--size", type=int, default=384)
    ap.add_argument("--angles", default="-45:30,45:30,-135:20,0:90")
    ap.add_argument("--background", default="#1a2430")
    args = ap.parse_args()
    model = load(args.model, args.texture)
    views = []
    for spec in args.angles.split(","):
        yaw, pitch = (float(v) for v in spec.split(":"))
        views.append(render_icon(model, size=args.size, supersample=2, yaw=yaw, pitch=pitch, margin=0.06))
    bg = np.array(Image.new("RGB", (1, 1), args.background)).astype(float)[0, 0] / 255
    sheet = np.concatenate(views, axis=1)
    a = sheet[..., 3:4]
    rgb = sheet[..., :3] * a + bg * (1 - a)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray((np.clip(rgb, 0, 1) * 255).astype(np.uint8), "RGB").save(args.out)
    print(f"{args.out}: {len(views)} views of {len(model.placed)} faces")


if __name__ == "__main__":
    main()
