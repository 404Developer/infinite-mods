"""A one-block rise on a riveted trestle. Run with python tools/art/rail_grades.py."""

from dataclasses import dataclass
from math import sqrt

import numpy as np

import build as b
import railway as rail
import standard_rail
from infinite_art import pixel as px
from infinite_art.model import Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, RED, STEEL
from infinite_art.render import render_icon

# Grade coordinates follow the top of the running rail. The uphill end is
# local north. A full block along Z takes sqrt(2) blocks of inclined steel.
DIAGONAL = 32 * sqrt(2)
TOP = 4


@dataclass(frozen=True)
class Grade:
    gauge: str
    seed: int
    centre: int
    width: int
    spacing: int


# Rail-foot centre, full sleeper width and trestle post offset, in texels.
COMPACT = Grade("", 79600, 5, 22, 5)
STANDARD = Grade("Standard", 79700, standard_rail.HALF_GAUGE, standard_rail.TIE_WIDTH, 12)
WIDE = Grade("Wide", 79800, rail.GAUGE // 2, rail.TIE_WIDTH, 12)


@b.spatial
def polished(face, w, h, where, seed, centre):
    """Keep the bright wheel path on the inner shoulder, including both end shoes."""
    x, z = where[..., 0], where[..., 2]
    distance = np.abs(x) - centre
    strip = np.select([distance < -1, distance > 1, distance > 0], [1, 2, 3], default=4)
    return px.image(STEEL, strip + px.tiles(x, z, seed, 2, 5, .3))


@b.painter
def timber(face, w, h, seed):
    board = rail.grain(w, h, seed)
    if w > 32:
        for x in (2, w - 4):
            px.rivet(board, x, h // 2 - 1, STEEL)
    return board


@b.painter
def fastener(face, w, h, seed):
    plate = px.fill(w, h, GRAPHITE, 1)
    px.raised(plate, STEEL, 0, 0, w - 1, h - 1, 2, 0)
    px.rivet(plate, w // 2 - 1, h // 2 - 1)
    return plate


@b.painter
def arrows(face, w, h, seed):
    """Brass inlay on blue enamel. Texture row zero faces uphill."""
    plate = px.fill(w, h, COBALT, 1)
    px.raised(plate, COBALT, 0, 0, w - 1, h - 1)
    for y in (1, h - 3):
        px.rivet(plate, w // 2 - 1, y, STEEL)
    margin = 1 if w > 6 else 0
    for i in (-1, 0, 1):
        y = (h - w // 2 - 2) // 2 + i * (w // 2 + 2)
        for x in range(margin, w - margin):
            tip = y + int(abs(x + .5 - w / 2))
            for row, tone in enumerate((4, 2, 0)):
                px.put(plate, BRASS, tone, x, tip + row)
    return plate


@b.painter
def girder(face, w, h, seed):
    img = px.fill(w, h, COBALT, 1)
    px.raised(img, COBALT, 0, 0, w - 1, h - 1, 3, 0)
    for x in range(2, w - 1, 6):
        px.put(img, STEEL, 3, x, 1)
        px.put(img, STEEL, 0, x + 1, 1)
    return img


@b.painter
def column(face, w, h, seed):
    img = px.fill(w, h, RED, 2)
    px.raised(img, RED, 0, 0, w - 1, h - 1, 3, 0)
    px.rect(img, RED, 1, 2, 3, 2, h - 4)
    for y in (1, h - 3):
        px.rivet(img, 1, y, STEEL)
    return img


def trestle(spacing):
    """Two low sills, a pair of upright posts and their bearing plates."""
    out = []
    for z in (-9, 7):
        out.append(rail.part("Sill", (0, 1, z), (2 * spacing + 6, 2, 6), STEEL))
        for side in rail.SIGNS:
            x = spacing * side
            out.append(rail.part("Shoe", (x, 3, z), (6, 2, 4), BRASS))
            if z < 0:
                out.extend([
                    rail.part("Post", (x, 11, z), (4, 14, 4), RED, **{"*": column()}),
                    rail.part("Bearing", (x, 19, z), (6, 2, 4), BRASS),
                ])
    return out


def running_rail(fixed, slope, side, grade):
    # Compact wheels run half a texel inside the centre of the foot.
    head = (grade.centre - .5 if grade == COMPACT else grade.centre) * side
    foot = grade.centre * side
    head_width, foot_width = (3, 4) if grade == COMPACT else (4, 6)
    polish = polished(grade.centre)
    # One texel of setback on each successive layer keeps the inclined
    # boxes inside the Z boundaries. The square end shoes mate to a flat,
    # a further ramp, or the opposite grade at a summit or in a valley.
    length = DIAGONAL - 1
    slope.extend([
        rail.part("Head", (head, -.5, .5), (head_width - .08, 1, length), STEEL, tone=1, top=polish),
        rail.part("Foot", (foot, -1.5, 1.5), (foot_width - .08, 1, length), GRAPHITE, tone=1),
    ])
    for end in rail.SIGNS:
        top = TOP + (32 if end < 0 else 0)
        z = end * 15.5
        depth = 2 if end < 0 else 1
        fixed.extend([
            rail.part("Joint", (head, top - .5, z), (head_width, 1, 1), STEEL, tone=1, top=polish),
            rail.part("Seat", (foot, top - 1 - depth / 2, z), (foot_width, depth, 1), GRAPHITE, tone=1),
        ])


def ramp(grade):
    b._made[0] = grade.seed
    fixed = trestle(grade.spacing)
    broad = grade != COMPACT
    slope = []
    for side in rail.SIGNS:
        running_rail(fixed, slope, side, grade)
        slope.append(rail.part("Stringer", (grade.spacing * side, -5.5, 2.25), (5, 3, 32),
                               COBALT, left=girder(), right=girder()))
    # Offset along the beam compensates for the pitch of each tie. Centres
    # in block space land on the same Z grid as the corresponding straight.
    depth = 8 if broad else 4
    for z in ((-8, 8) if broad else (-12, -4, 4, 12)):
        along = z * sqrt(2) + 3
        slope.append(rail.part("Sleeper", (0, -3, along), (grade.width, 2, depth), COPPER, tone=1, top=timber()))
        for side in rail.SIGNS:
            for x in ((grade.centre - 5, grade.centre + 5) if broad else (8,)):
                size = (4, 1, 5) if broad else (2, 1, 2)
                slope.append(rail.part("Spike", (x * side, -1.5, along), size, BRASS, top=fastener()))
    plate = (10, 1, 32) if broad else (6, 1, 22)
    slope.append(rail.part("Uphill", (0, -1.5, 3), plate, COBALT, top=arrows()))
    fixed.append(Node("Grade", (0, TOP + 16, 0), quat("x", 45), children=slope))
    return rail.model(fixed)


def surfaces(grade):
    # Thin steps follow the deck. Limit selection and collision to the host
    # cell so neither the high end nor the long ties reserve a neighbour.
    span = min(16, grade.width // 2)
    boxes = []
    for rise in range(0, 32, 4):
        z = 16 - rise
        boxes.append(((-span, max(0, rise - 5), z - 4), (span, min(32, rise + 6), z)))
    spacing = grade.spacing
    for z in (-9, 7):
        boxes.append(((-spacing - 3, 0, z - 3), (spacing + 3, 2, z + 3)))
        for side in rail.SIGNS:
            x = spacing * side
            boxes.append(((x - 3, 2, z - 2), (x + 3, 20 if z < 0 else 4, z + 2)))
    return hitbox_json(boxes)


def check_grade(body, grade):
    """Check the physical rail tops, including the compact head's inward lip."""
    extent = grade.width / 2
    lo, hi = body.bounds()
    assert np.allclose(lo, (-extent, 0, -16), atol=.0001)
    assert np.allclose(hi, (extent, TOP + 32, 16), atol=.0001)
    x = grade.centre - .5 if grade == COMPACT else grade.centre
    joints = set()
    heads = set()
    for box, rotation, origin in body._boxes():
        top = origin + rotation[:, 1] * box.extent[1] / 2
        if box.name.startswith("Joint"):
            z = top[2] + np.sign(top[2]) * box.extent[2] / 2
            joints.add((top[0], top[1], z))
        elif box.name.startswith("Head"):
            assert np.allclose(rotation[:, 1], (0, 1 / sqrt(2), 1 / sqrt(2)))
            assert np.isclose(top[1] + top[2], TOP + 16)
            heads.add(top[0])
    assert heads == {-x, x}
    assert joints == {(side, TOP + 16 - z, z) for side in heads for z in (-16, 16)}


def save(grade):
    prefix = grade.gauge + "_" if grade.gauge else ""
    name = prefix + "Ramp_Rail"
    key = "Kinetic_" + name
    base = rail.FOLDER + name
    body = ramp(grade)
    rail.check(key, body)
    check_grade(body, grade)
    b.write_small_json(rail.COMMON / (base + ".blockymodel"), body.to_json())
    save_png(body.texture, rail.COMMON / (base + ".png"))
    write_json(rail.ITEMS / f"Block/Hitboxes/Infinite/{key}.json", surfaces(grade))
    icon = f"Icons/ItemsGenerated/{key}.png"
    save_png(render_icon(body, pitch=24, yaw=-48), rail.COMMON / icon)
    component = {"Kind": 8}
    if grade.gauge:
        component[grade.gauge] = True
    write_json(rail.ITEMS / f"Items/Infinite/{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block",
        **b.held_item(b.KINETIC, key, body, miniature=True, center_height=True),
        "Categories": ["Infinite.Logistics"],
        "Recipe": {
            "Input": [{"ItemId": f"Kinetic_{prefix}Rail", "Quantity": 2}],
            "OutputQuantity": 2,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
            "CustomModel": base + ".blockymodel", "CustomModelTexture": rail.skin(base),
            "HitboxType": key, "InteractionHitboxType": key,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#8C8F94",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticRail": component}},
            "InteractionHint": "kinetic.interactionHints.rail",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticRailUse"}]}},
        },
    })


def build():
    seed = b._made[0]
    try:
        for grade in (COMPACT, STANDARD, WIDE):
            save(grade)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
