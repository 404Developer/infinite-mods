"""Generates every model, texture, animation, icon and hitbox of the Infinite mods.

    python tools/art/build.py

The output is committed, so building the mods doesn't need Python. Art is made here, in code,
so it stays consistent across the family and anyone can restyle it in one place.
"""

from __future__ import annotations

import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))

from infinite_art import anim, glyph  # noqa: E402
from infinite_art import paint as p  # noqa: E402
from infinite_art.model import SIDES, Box, Model, Node, hitbox_json, quat, save_png, write_json  # noqa: E402
from infinite_art.render import render_icon  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
API = ROOT / "api/src/main/resources"
KINETIC = ROOT / "mods/kinetic/src/main/resources"
CIRCUITRY = ROOT / "mods/circuitry/src/main/resources"


# --- painters --------------------------------------------------------------------------------


def seeded(fn):
    """Gives each painted face its own stable seed, from the box and face it paints."""
    counter = {"n": 0}

    def wrapper(*args, **kwargs):
        def painter(face, w, h):
            counter["n"] += 1
            return fn(face, w, h, 1000 + counter["n"] * 17, *args, **kwargs)

        return painter

    return wrapper


@seeded
def metal(face, w, h, seed, material=p.IRON, rivets=False, edge=True):
    img = p.surface(w, h, material, seed)
    if edge:
        img = p.bevel(img, 0.16, 0.30)
    if rivets and w >= 8 and h >= 8:
        img = p.rivet_corners(img, 1, p.BRONZE)
    return img


@seeded
def rod(face, w, h, seed):
    """A steel shaft; one side carries a bronze inlay so its turning is easy to see."""
    img = p.surface(w, h, p.STEEL, seed)
    img = p.bevel(img, 0.20, 0.32)
    if face == "front":
        mid = w // 2
        img[:, mid - 1 : mid + 1] = p.bevel(p.surface(2, h, p.BRONZE, seed + 1), 0.1, 0.1)
    return img


@seeded
def coupling(face, w, h, seed):
    """Bronze collar where shafts meet: a groove round its middle, bolt heads on its faces."""
    img = p.surface(w, h, p.BRONZE, seed)
    img = p.bevel(img, 0.20, 0.35)
    if face in ("top", "bottom"):
        img = p.inset(img, w // 2 - 3, h // 2 - 3, w // 2 + 2, h // 2 + 2, depth=0.35, fill=-0.15)
        img[h // 2 - 2 : h // 2 + 2, w // 2 - 2 : w // 2 + 2] = p.surface(4, 4, p.STEEL, seed + 2)
        img = p.rivet(img, 1, 1, p.BRASS_DARK)
        img = p.rivet(img, w - 3, h - 3, p.BRASS_DARK)
    elif h >= 3:
        img[h // 2] = p.shade(img[h // 2 : h // 2 + 1], -0.25)[0]
    return img


@seeded
def cog_disc(face, w, h, seed):
    img = p.surface(w, h, p.BRONZE, seed)
    img = p.patina(img, seed + 5, coverage=0.30)
    if face in ("top", "bottom"):
        img = p.inset(img, 3, 3, w - 4, h - 4, depth=0.20, fill=-0.05)
    return p.bevel(img, 0.15, 0.30)


@seeded
def cog_tooth(face, w, h, seed):
    img = p.surface(w, h, p.BRONZE, seed)
    img = p.bevel(img, 0.25, 0.30)
    if face in ("front", "back", "top", "bottom") and w > 12:
        # Brighter, worn tips at both ends of the bar: the parts that mesh.
        img[:, :3] = p.shade(img[:, :3], 0.18)
        img[:, -3:] = p.shade(img[:, -3:], 0.18)
    return img


@seeded
def hub(face, w, h, seed):
    img = p.surface(w, h, p.IRON, seed)
    img = p.bevel(img, 0.18, 0.30)
    if face in ("top", "bottom") and w >= 8:
        img = p.rivet_corners(img, 2, p.BRONZE)
    return img


@seeded
def casing_side(face, w, h, seed, glow=True):
    """The motor body: dark plates, a bronze strap, and slots showing the bright core."""
    img = p.surface(w, h, p.CASING, seed)
    img = p.inset(img, 2, 2, w - 3, h - 3, depth=0.18, fill=-0.04)
    if glow and w >= 14 and h >= 12:
        gap = 3
        slot_w = 2
        count = 4
        total = count * slot_w + (count - 1) * gap
        x = (w - total) // 2
        rects = []
        for i in range(count):
            rects.append((x + i * (slot_w + gap), 5, x + i * (slot_w + gap) + slot_w - 1, h - 6))
        img = p.glow_slots(img, rects, seed + 9)
    img = p.rivet_corners(img, 3, p.BRONZE)
    return p.rim(img, 0.4)


@seeded
def plate(face, w, h, seed, material=p.IRON, rivets=True):
    img = p.surface(w, h, material, seed)
    img = p.bevel(img, 0.18, 0.32)
    if rivets and face in ("top", "bottom") and w >= 10 and h >= 10:
        img = p.rivet_corners(img, 2, p.BRONZE)
    return img


@seeded
def pillar(face, w, h, seed):
    img = p.surface(w, h, p.BRONZE, seed)
    img = p.patina(img, seed + 1, coverage=0.25)
    img = p.bevel(img, 0.22, 0.32)
    for y in range(3, h - 2, 6):
        img = p.rivet(img, max(0, w // 2 - 1), y, p.BRASS_DARK)
    return img


@seeded
def coil(face, w, h, seed):
    """Copper windings: tight horizontal turns with dark gaps."""
    img = p.surface(w, h, p.COPPER, seed)
    for y in range(h):
        if y % 2 == 1:
            img[y] = p.shade(img[y : y + 1], -0.30)[0]
        else:
            img[y] = p.shade(img[y : y + 1], 0.08)[0]
    img = p.bevel(img, 0.10, 0.25)
    return img


@seeded
def strap(face, w, h, seed):
    img = p.surface(w, h, p.IRON, seed)
    img = p.bevel(img, 0.2, 0.35)
    for y in range(2, h - 1, 5):
        img = p.rivet(img, max(0, w // 2 - 1), y, p.STEEL)
    return img


@seeded
def glow(face, w, h, seed):
    img = p.surface(w, h, p.GLOW, seed)
    return p.bevel(img, 0.25, 0.15)


@seeded
def battery_side(face, w, h, seed):
    """A window onto stacked cells, framed in dark steel."""
    img = p.surface(w, h, p.CASING, seed)
    img = p.bevel(img, 0.14, 0.30)
    x0, x1 = 5, w - 6
    y0, y1 = 5, h - 6
    img = p.inset(img, x0 - 1, y0 - 1, x1 + 1, y1 + 1, depth=0.4, fill=0.0)
    cells = p.surface(x1 - x0 + 1, y1 - y0 + 1, p.GLOW, seed + 3)
    cells = p.shade(cells, -0.35)
    for cy in range(0, cells.shape[0], 5):
        cells[cy] = p.shade(cells[cy : cy + 1], -0.55)[0]
    img[y0 : y1 + 1, x0 : x1 + 1] = cells
    img = p.rivet_corners(img, 1, p.BRONZE)
    return p.rim(img, 0.4)


@seeded
def timber(face, w, h, seed):
    vertical = face in ("left", "right", "front", "back") and h > w
    img = p.wood_planks(w, h, seed, plank=max(3, min(w, h) // 2 + 1), vertical=vertical)
    return p.bevel(img, 0.12, 0.25)


# --- shared parts ----------------------------------------------------------------------------


def shaft_parts(length_top: float = 16, length_bottom: float = 16, top_coupling=True, bottom_coupling=True) -> list[Box]:
    """A turning shaft along +Y through the rotor's pivot, with couplings at its ends."""
    parts = []
    lo = -length_bottom + (3 if bottom_coupling else 0)
    hi = length_top - (3 if top_coupling else 0)
    parts.append(Box("Shaft", pos=(0, (lo + hi) / 2, 0), size=(6, int(hi - lo), 6), paint=rod(), faces=SIDES))
    if top_coupling:
        parts.append(Box("Coupling_Top", pos=(0, length_top - 1.5, 0), size=(10, 3, 10), paint=coupling()))
    if bottom_coupling:
        parts.append(Box("Coupling_Bottom", pos=(0, -length_bottom + 1.5, 0), size=(10, 3, 10), paint=coupling()))
    return parts


def rotor(*children: Box) -> Node:
    """The node every Infinite spin animation turns: it must be named Rotor and sit on the axis."""
    return Node(anim.ROTOR, pos=(0, 16, 0), children=list(children))


def octagon(name: str, y: float, width: int, height: int, painter, painter45=None) -> list[Box]:
    return [
        Box(f"{name}_A", pos=(0, y, 0), size=(width, height, width), paint=painter),
        Box(f"{name}_B", pos=(0, y, 0), size=(width, height, width), rot=quat("y", 45), paint=painter45 or painter),
    ]


# --- writers ---------------------------------------------------------------------------------


def block(out: Path, mod: str, name: str, item_id: str, model: Model, hitbox, icon_rotation=None):
    model.pack()
    model.save(out / f"Common/Blocks/Infinite/{mod}/{name}.blockymodel", out / f"Common/Blocks/Infinite/{mod}/{name}.png")
    save_png(render_icon(model, model_rotation=icon_rotation), out / f"Common/Icons/ItemsGenerated/{item_id}.png")
    write_json(out / f"Server/Item/Block/Hitboxes/Infinite/{item_id}.json", hitbox_json(hitbox))
    print(f"  {item_id}: texture {model.texture.shape[1]}x{model.texture.shape[0]}")


def tilt(axis: str, degrees: float) -> np.ndarray:
    from infinite_art.model import qmatrix

    return qmatrix(quat(axis, degrees))


# --- the API -----------------------------------------------------------------------------------


def build_api():
    print("API")
    write_json(API / "Common/Blocks/Infinite/Rotor_Spin.blockyanim", anim.spin(False))
    write_json(API / "Common/Blocks/Infinite/Rotor_Spin_Reverse.blockyanim", anim.spin(True))

    icons = API / "Common/Icons/ItemCategories"
    save_png(glyph.infinity(), icons / "Infinite.png")
    save_png(glyph.bolt(), icons / "Infinite-Power.png")
    save_png(glyph.gear(), icons / "Infinite-Transmission.png")
    save_png(glyph.press(), icons / "Infinite-Machines.png")
    save_png(glyph.crate(), icons / "Infinite-Logistics.png")
    save_png(glyph.ingot(), icons / "Infinite-Materials.png")
    save_png(glyph.probe(), icons / "Infinite-Tools.png")

    # The probe: held like a tool, using the same attachment points as the game's own tools.
    head = Node(
        "Probe",
        pos=(0, -22, 0),
        rot=(-0.5, -0.5, 0.5, 0.5),
        children=[
            Box("Grip", pos=(-4, 0, 0), size=(16, 5, 5), paint=timber()),
            Box("Ferrule", pos=(5, 0, 0), size=(3, 6, 6), paint=metal(material=p.BRONZE)),
            Box("Stem", pos=(11, 0, 0), size=(10, 3, 3), paint=metal(material=p.STEEL)),
            Box("Cage", pos=(18, 0, 0), size=(5, 8, 8), paint=metal(material=p.BRONZE)),
            Box("Crystal", pos=(21, 0, 0), size=(5, 5, 5), rot=quat("x", 45), paint=glow()),
        ],
    )
    origin_item = Node("Origin_Item", pos=(0, -30.41, 7.78), rot=(-0.383, 0, 0, 0.924), children=[head])
    origin_projectile = Node("Origin_Projectile", pos=(0, 49, 16), rot=(0.383, 0, 0, 0.924), children=[origin_item])
    probe = Model([Node("R-Attachment", pos=(0, 13, 0), children=[origin_projectile])], fmt="character")
    probe.pack()
    probe.save(API / "Common/Items/Infinite/Probe.blockymodel", API / "Common/Items/Infinite/Probe.png")
    save_png(render_icon(probe, yaw=-90, pitch=0, model_rotation=tilt("x", -40)), API / "Common/Icons/ItemsGenerated/Infinite_Probe.png")
    print(f"  Infinite_Probe: texture {probe.texture.shape[1]}x{probe.texture.shape[0]}")


# --- Kinetic -----------------------------------------------------------------------------------


def build_kinetic():
    print("Kinetic")
    shaft = Model([rotor(*shaft_parts())])
    block(KINETIC, "Kinetic", "Shaft", "Kinetic_Shaft", shaft, [((-6, 0, -6), (6, 32, 6))], icon_rotation=tilt("z", -60))

    cog = Model(
        [
            rotor(
                *shaft_parts(),
                *octagon("Hub", 0, 12, 10, hub()),
                *octagon("Disc", 0, 20, 6, cog_disc()),
                *[
                    Box(f"Teeth_{i}", pos=(0, 0, 0), size=(32, 5, 4), rot=quat("y", 45 * i), paint=cog_tooth())
                    for i in range(4)
                ],
            )
        ]
    )
    block(
        KINETIC,
        "Kinetic",
        "Cogwheel",
        "Kinetic_Cogwheel",
        cog,
        [((-16, 12.5, -16), (16, 19.5, 16)), ((-6, 0, -6), (6, 32, 6))],
        icon_rotation=tilt("x", 55),
    )

    motor = Model(
        [
            Box("Base", pos=(0, 2, 0), size=(32, 4, 32), paint=plate(material=p.IRON)),
            Box("Body", pos=(0, 15, 0), size=(26, 22, 26), paint={"*": casing_side(), "top": plate(), "bottom": plate()}),
            *[
                Box(f"Pillar_{i}", pos=(sx * 13, 15, sz * 13), size=(4, 22, 4), paint=pillar())
                for i, (sx, sz) in enumerate(((-1, -1), (1, -1), (-1, 1), (1, 1)))
            ],
            Box("Cap", pos=(0, 27, 0), size=(30, 2, 30), paint=plate(material=p.IRON)),
            Box("Collar", pos=(0, 29, 0), size=(12, 2, 12), paint=metal(material=p.BRONZE)),
            rotor(Box("Coupling", pos=(0, 14.5, 0), size=(10, 3, 10), paint=coupling())),
        ]
    )
    block(KINETIC, "Kinetic", "Creative_Motor", "Kinetic_Creative_Motor", motor, [((-16, 0, -16), (16, 32, 16))])


# --- Circuitry ---------------------------------------------------------------------------------


def build_circuitry():
    print("Circuitry")
    dynamo = Model(
        [
            Box("Base", pos=(0, 2, 0), size=(32, 4, 32), paint=plate(material=p.IRON)),
            *octagon("Coil", 15, 22, 20, coil()),
            *[
                Box(f"Strap_{i}", pos=(sx * 11.5, 15, sz * 11.5), size=(3, 22, 3), paint=strap())
                for i, (sx, sz) in enumerate(((-1, -1), (1, -1), (-1, 1), (1, 1)))
            ],
            Box("Terminal_Front", pos=(0, 8, 12.5), size=(6, 4, 3), paint=glow()),
            Box("Terminal_Back", pos=(0, 8, -12.5), size=(6, 4, 3), paint=glow()),
            Box("Cap", pos=(0, 26.5, 0), size=(28, 3, 28), paint=plate(material=p.IRON)),
            Box("Collar", pos=(0, 29, 0), size=(12, 2, 12), paint=metal(material=p.BRONZE)),
            rotor(Box("Coupling", pos=(0, 14.5, 0), size=(10, 3, 10), paint=coupling())),
        ]
    )
    block(CIRCUITRY, "Circuitry", "Dynamo", "Circuitry_Dynamo", dynamo, [((-16, 0, -16), (16, 32, 16))])

    battery = Model(
        [
            Box("Frame", pos=(0, 15, 0), size=(30, 26, 30), paint={"*": battery_side(), "top": plate(), "bottom": plate()}),
            Box("Base", pos=(0, 1, 0), size=(32, 2, 32), paint=plate(material=p.IRON, rivets=False)),
            Box("Lid", pos=(0, 29, 0), size=(32, 2, 32), paint=plate(material=p.IRON)),
            Box("Terminal_A", pos=(-8, 31, 0), size=(5, 2, 5), paint=metal(material=p.COPPER)),
            Box("Terminal_B", pos=(8, 31, 0), size=(5, 2, 5), paint=metal(material=p.BRONZE)),
        ]
    )
    block(CIRCUITRY, "Circuitry", "Battery", "Circuitry_Battery", battery, [((-16, 0, -16), (16, 32, 16))])


if __name__ == "__main__":
    build_api()
    build_kinetic()
    build_circuitry()
