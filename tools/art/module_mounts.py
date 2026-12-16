"""Deck clamps for modules fitted to the open upper row of a workshop machine.

Build after the normal module models. The local +Y axis points out from the
machine and +Z runs down the wall. Only the installed block gets the clamp.
Its moving parts, texture atlas and model-space origins stay exactly as drawn.
"""

from copy import deepcopy
import json

from PIL import Image

import build as b
import power
from infinite_art.model import FACES, NUDGE, face_size
from infinite_art.pixel import PEARL


# The two rails sit inside the machine's reserved space. Only the raised strap
# and rivet heads project into the selectable part of the module's own cell.
BRACE_BOXES = [
    ((-5, 0, 8), (5, 2, 16)),
    ((-4, 2, 14.5), (-2, 3, 15.5)),
    ((2, 2, 14.5), (4, 3, 15.5)),
]
_FIELD_ONLY = {"Range_Module", "Cultivation_Module", "Irrigation_Module", "Harvest_Module"}


def names():
    """The capacitor has no powered state. Farm-only fittings never sit above a deck."""
    modules = {path.stem for path in power.OUT.glob("*_Module.blockymodel")}
    return tuple(sorted((modules - _FIELD_ONLY) | {"Capacitor"}))


def _parts(capacitor):
    # A short contact stops before the centrifuge baskets and the assembler
    # slide. Two steel cheeks and an insulated feed run down to the fixed rim.
    yield "Boss", "teal", (-5, -3, -4), (5, -2, 4)
    for x, side in ((-4, "Left"), (4, "Right")):
        yield "Rail" + side, "steel", (x - 1.5, -2.125, 7), (x + 1.5, -.125, 19)
    yield "Feed", "teal", (-1.5, -1.75, 7), (1.5, -.75, 19)
    if not capacitor:
        # On the capacitor the broad back plate already fills this space.
        yield "Strap", "teal", (-5, -.125, 8), (5, 1.875, 14.125)
    yield "Latch", "steel", (-5, -.125, 14.125), (5, 1.875, 16)
    for x, side in ((-3, "Left"), (3, "Right")):
        yield "Stud" + side, "pearl", (x - 1, 1.875, 14.5), (x + 1, 2.875, 15.5)
    # The heel grips the 25..28 and 23..26 high decks. Keep the return inside
    # the machine, ending two texels before the seat of any lower fitting.
    yield "Heel", "steel", (-6, -3.25, 19), (6, -.25, 23)
    yield "Jaw", "teal", (-5, -5.25, 19.625), (5, -3.25, 22.625)


def _stud(atlas):
    """Find a two-texel enamel highlight in this fitting's own packed atlas."""
    tones = {tuple(round(c * 255) for c in PEARL(i)) for i in (2, 3, 4)}
    pixels = atlas.load()
    for y in range(atlas.height):
        for x in range(atlas.width - 1):
            if pixels[x, y][:3] in tones and pixels[x + 1, y][:3] in tones:
                return x, y
    raise ValueError("Missing enamel swatch on module")


def _box(donor, index, name, lo, hi, stud=None):
    # Crop the module's own graphite and teal end plates at the original texel
    # density. All six faces stay closed. No second texture or UV repack needed.
    node = deepcopy(donor)
    node["id"] = str(index)
    node["name"] = "Mount" + name
    node["position"] = {key: (a + b) / 2 for key, a, b in zip("xyz", lo, hi)}
    extent = tuple(b - a for a, b in zip(lo, hi))
    size = tuple(round(d) for d in extent)
    assert min(size) >= 1 and all(abs(s - d) <= NUDGE for s, d in zip(size, extent))
    shape = node["shape"]
    span = shape["settings"]["size"]["x"]
    shape["settings"]["size"] = dict(zip("xyz", size))
    shape["stretch"] = {key: d / s for key, d, s in zip("xyz", extent, size)}
    layout = shape["textureLayout"]
    for face in FACES:
        w, h = face_size(size, face)
        if stud is not None:
            assert w <= 2 and h == 1
            x, y = stud
        else:
            assert max(w, h) <= span
            shadow = face in ("back", "bottom", "left")
            origin = donor["shape"]["textureLayout"]["bottom" if shadow else "top"]["offset"]
            x = origin["x"] + (span - w if shadow else 0)
            y = origin["y"] + (span - h if shadow else 0)
        layout[face]["offset"] = {"x": x, "y": y}
    return node


def _fitted(path):
    model = json.loads(path.read_text(encoding="utf-8"))
    nodes = model["nodes"]
    seat, plug = nodes[-2:]
    assert (seat["name"], plug["name"]) == ("Seat", "Plug"), path
    nodes.pop()  # Replace the deep straight plug with the short boss and clamp.
    with Image.open(path.with_suffix(".png")) as atlas:
        stud = _stud(atlas)
    index = int(plug["id"])
    for name, material, lo, hi in _parts(path.stem == "Capacitor"):
        donor = plug if material == "teal" else seat
        nodes.append(_box(donor, index, name, lo, hi, stud if material == "pearl" else None))
        index += 1
    if index - 1 > 255:
        raise ValueError(f"Too many nodes in {path.name}")
    return model


def build_models():
    for name in names():
        for suffix in ("",) if name == "Capacitor" else ("", "_On"):
            stem = name + suffix
            model = _fitted(power.OUT / f"{stem}.blockymodel")
            b.write_small_json(power.OUT / f"{stem}_Braced.blockymodel", model)


if __name__ == "__main__":
    build_models()
