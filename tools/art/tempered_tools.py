"""Rune Loom gathering tools. The native item supplies the tool and its hand animations."""

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, qmatrix, quat, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, METALS, PEARL, TEAL
from steam_devices import identify

ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite/Tempered"
SUFFIX = "_Circuitry_Tempered"
MATERIALS = {
    "Crude": FRAME,
    "Wood": METALS["Bronze"],
    "Scrap": METALS["Iron"],
    **{name: METALS[name] for name in (
        "Copper", "Iron", "Thorium", "Cobalt", "Adamantite", "Mithril", "Onyxium",
    )},
}
TOOLS = {
    "Pickaxe": tuple(MATERIALS),
    "Hatchet": tuple(m for m in MATERIALS if m != "Scrap"),
    "Shovel": ("Crude", "Copper", "Iron", "Thorium", "Cobalt"),
}
PALETTE = (*px.CIRCUITRY, TEAL, *MATERIALS.values())

# Each row describes a different casting. Each step gives the span, bottom and
# top of the metal, measured from the centre of the socket. Right is the toe.
PICKS = {
    "Crude": (
        ((4, -3, 3), (3, -4, 2), (3, -6, 0), (2, -7, -3)),
        ((3, -3, 4), (4, -4, 3), (2, -5, 1), (3, -7, -1), (1, -9, -4)),
    ),
    "Wood": (
        ((5, -2, 3), (2, -2, 2), (2, -4, 1)),
        ((5, -2, 3), (2, -3, 2), (3, -5, 1), (2, -6, -2)),
    ),
    "Scrap": (
        ((3, -3, 3), (3, -4, 2), (3, -4, 4)),
        ((4, -2, 3), (4, -4, 2), (2, -5, 2), (3, -7, -1), (1, -8, -4)),
    ),
    "Copper": (
        ((4, -2, 3), (4, -3, 3), (2, -4, 2), (2, -5, 0)),
        ((5, -3, 3), (3, -4, 2), (2, -5, 1), (2, -7, -1), (2, -9, -4)),
    ),
    "Iron": (
        ((4, -2, 4), (4, -3, 3), (3, -5, 2), (2, -7, 0), (1, -8, -3)),
        ((4, -2, 4), (3, -3, 3), (3, -5, 2), (2, -6, 0), (2, -9, -3), (1, -10, -6)),
    ),
    "Thorium": (
        ((3, -3, 4), (3, -3, 5), (3, -4, 4), (3, -5, 2), (2, -7, -1)),
        ((3, -3, 4), (4, -4, 5), (3, -5, 3), (2, -7, 1), (2, -9, -2), (1, -11, -5)),
    ),
    "Cobalt": (
        ((3, -2, 3), (3, -3, 4), (2, -3, 5), (2, -4, 4), (3, -5, 2)),
        ((5, -3, 4), (3, -5, 3), (3, -7, 2), (2, -9, 0), (2, -11, -3), (1, -12, -7)),
    ),
    "Adamantite": (
        ((3, -4, 4), (4, -5, 3), (3, -7, 1), (2, -9, -1), (2, -10, -5)),
        ((3, -4, 4), (4, -5, 4), (4, -7, 2), (2, -9, 0), (2, -11, -3), (1, -12, -7)),
    ),
    "Mithril": (
        ((4, -1, 3), (3, 0, 5), (3, 2, 6), (2, 3, 6), (2, 4, 6)),
        ((5, -2, 3), (4, -3, 2), (3, -4, 1), (2, -6, 0), (2, -8, -3), (1, -10, -6)),
    ),
    "Onyxium": (
        ((4, -3, 4), (4, -5, 4), (3, -7, 2), (2, -9, 0), (2, -11, -3), (1, -12, -7)),
        ((4, -3, 4), (4, -5, 4), (3, -7, 2), (2, -9, 0), (2, -11, -3), (1, -12, -7)),
    ),
}


@b.painter
def binding(face, w, h, seed):
    """Braided bands between the two metal stops."""
    u, v = px.grid(w, h)
    row = (v + u // 2) % 5
    img = px.image(FRAME, np.array([3, 2, 2, 1, 0])[row])
    img[(row == 0) & (v < 5), :3] = DEEP_TEAL(4)
    img[u == 0, :3] = FRAME(0)
    return img


@b.painter
def fillet(face, w, h, seed, ramp):
    """Bright filed arrises, a shaded lower chamfer and a few alloy facets."""
    x, y = px.grid(w, h)
    k = 2 + px.tiles(x, y, seed, 3, 2, .43)
    k[y == h - 1] = 0
    k[(y == h - 2) & (h > 3)] = 1
    k[y == 0] = 4
    art = px.image(ramp, k)
    art[(x == 0) & (y == 0), :3] = PEARL(4)
    return art


@b.painter
def sigil(face, w, h, seed):
    """A luminous stone held between stepped brass claws."""
    x, y = px.grid(w, h)
    d = abs(x - w // 2) + abs(y - h // 2)
    art = px.image(FRAME, np.where(y < h / 2, 2, 0))
    art[d == 4, :3] = AMBER(2)
    art[d == 3, :3] = DEEP_TEAL(0)
    art[d == 2, :3] = EMERALD(1)
    art[d <= 1, :3] = EMERALD(3)
    art[d == 0, :3] = EMERALD(4)
    return art


@b.painter
def channel(face, w, h, seed):
    x, y = px.grid(w, h)
    metal = px.image(DEEP_TEAL, np.where(x == 0, 3, 0))
    path = (x == w // 2) & (y < h - 1) & (y > 0)
    metal[path, :3] = EMERALD(2)
    metal[path & ((y < 3) | (y == h - 2)), :3] = EMERALD(4)
    return metal


def metal(name, pos, size, ramp, tone=None):
    return Box(name, pos, size=size, paint=b.metal(ramp, tone))


def casting(name, pos, size, ramp):
    edge = fillet(ramp)
    return Box(name, pos, size=size, paint={**b.metal(ramp), "left": edge, "right": edge})


def stem(material, top):
    """The inlaid light channel stops above the player's palm."""
    ramp = MATERIALS[material]
    length = top - 15
    body = [
        metal("EndCap", (0, -10, 0), (6, 2, 6), ramp),
        metal("Heel", (0, -8, 0), (5, 2, 5), DEEP_TEAL),
        Box("Wrap", (0, .5, 0), size=(4, 15, 4), paint=binding()),
        metal("Collar", (0, 9, 0), (6, 2, 6), AMBER),
        metal("Stem", (0, 10 + length / 2, 0), (4, length, 4), ramp),
        metal("Joint", (0, top - 4.5, 0), (6, 1, 6), FRAME),
        metal("Housing", (0, top, 0), (7, 8, 8), DEEP_TEAL),
    ]
    for s in (-1, 1):
        body += [
            Box("Trace", (s * 2.5, 10 + length / 2, 0), size=(1, length, 3), paint=channel()),
            Box("Stone", (s * 4, top, 0), size=(1, 7, 7), paint=sigil(), shading="fullbright"),
        ]
    return body


def crown(material, top):
    """Socket finishes read at inventory scale even with similar alloy colours."""
    ramp = MATERIALS[material]
    # Width, height and depth of the fitted cap and its raised central stud.
    w, height, d = {
        "Crude": (6, 1, 6), "Wood": (5, 2, 5), "Scrap": (7, 1, 7),
        "Copper": (6, 2, 8), "Iron": (7, 1, 8), "Thorium": (6, 3, 5),
        "Cobalt": (6, 2, 7), "Adamantite": (7, 2, 8), "Mithril": (5, 1, 7), "Onyxium": (7, 3, 6),
    }[material]
    return [
        metal("Cap", (0, top + 4 + height / 2, 0), (w, height, d), ramp),
        Box("Pilot", (0, top + 4.5 + height, 0), size=(3, 1, 3),
            paint=b.lamp(True), shading="fullbright"),
    ]


def pick(material):
    top = 26
    ramp = MATERIALS[material]
    parts = stem(material, top) + crown(material, top)
    for sign, profile in zip((-1, 1), PICKS[material]):
        at = 4
        for i, (width, low, high) in enumerate(profile):
            thickness = 5 if i == 0 else (3 if i == len(profile) - 1 else 4)
            pos = (0, top + (low + high) / 2, sign * (at + width / 2))
            # The salvaged head has a copper sleeve around a dark steel patch
            # and a bright replacement tooth. The heel carries its two rivets.
            finish = ramp
            if material == "Scrap":
                if i == 1:
                    finish = MATERIALS["Copper"]
                elif i == 2:
                    finish = FRAME
                    if sign < 0:
                        for s in (-1, 1):
                            for dy in (-2, 2):
                                pin = (s * (thickness + 1) / 2, top + dy, pos[2])
                                parts.append(metal("Pin", pin, (1, 2, 2), AMBER))
            parts.append(casting("Bow", pos, (thickness, high - low, width), finish))
            if not i:
                # Paired metal cheeks with a cool inset, visible on both sides.
                for s in (-1, 1):
                    parts += [
                        metal("Brace", (s * 3, pos[1], pos[2]), (1, high - low, width), PEARL, 2),
                        metal("Inset", (s * 4, pos[1], pos[2]), (1, 2, width - 1), DEEP_TEAL),
                    ]
            at += width
    return parts


def hatchet(material):
    """A short forestry handle with a broad flared cheek and a square timber stamp."""
    top = 21
    ramp = MATERIALS[material]
    parts = stem(material, top) + crown(material, top)
    depth, rise, heel, poll = {
        "Wood": (9, 5, 7, 4), "Crude": (9, 6, 8, 5), "Copper": (10, 6, 9, 4),
        "Iron": (11, 7, 9, 4), "Thorium": (10, 8, 11, 5), "Cobalt": (12, 7, 10, 3),
        "Adamantite": (11, 9, 11, 6), "Mithril": (12, 8, 8, 3), "Onyxium": (12, 8, 12, 5),
    }[material]
    parts += [
        metal("Poll", (0, top, -4 - poll / 2), (5, 5, poll), ramp),
        metal("Stamp", (0, top, -5 - poll), (6, 7, 2), PEARL, 2),
    ]
    at = 4
    for width, low, high, thickness in (
        (3, -3, 4, 5), (2, -4, 5, 4), (depth - 7, 3 - heel, rise - 1, 4),
        (1, 1 - heel, rise, 3), (1, -heel, rise, 2),
    ):
        parts.append(casting("Cheek", (0, top + (low + high) / 2, at + width / 2),
                             (thickness, high - low, width), ramp))
        at += width
    for s in (-1, 1):
        parts.append(metal("Band", (3 * s, top, 5.5), (1, 7, 3), AMBER))
        parts.append(metal("Rivet", (2.5 * s, top + 1, 9), (1, 2, 2), DEEP_TEAL))
    return parts


@b.painter
def trough(face, w, h, seed, ramp):
    x, y = px.grid(w, h)
    tones = 2 + px.tiles(x, y, seed, 2, 3)
    tones[x == 0] = 4
    tones[x == w - 1] = 1
    tones[y == h - 1] = 0
    art = px.image(ramp, tones)
    art[(y == 0) & (x <= w // 2), :3] = PEARL(4)
    return art


def shovel(material):
    """A reinforced scoop. The iron and copper models have broad foot rests."""
    top = 22
    parts = stem(material, top)
    ramp = MATERIALS[material]
    width, height, shoulder = {
        "Crude": (14, 10, 1), "Copper": (16, 11, 2), "Iron": (18, 12, 2),
        "Thorium": (16, 14, 1), "Cobalt": (18, 13, 1),
    }[material]
    at = top + 4
    for span, length in ((width, height), (width - 2, 2), (width - 6, 2), (width - 10, 1)):
        parts.append(Box("Scoop", (0, at + length / 2, 0), size=(span, length, 2),
                         paint={**b.metal(ramp), "front": trough(ramp), "back": trough(ramp)}))
        at += length
    parts.append(metal("Spine", (0, top + 4 + height / 2, -1.5), (4, height, 1), PEARL, 2))
    parts.append(Box("Enamel", (0, top + 4 + height / 2, 1.5), size=(4, height, 1), paint=channel()))
    for s in (-1, 1):
        parts += [
            metal("Rail", (s * (width / 2 - 1), top + 4 + height / 2, 1.5),
                  (2, height, 1), DEEP_TEAL),
            metal("Tread", (s * (width / 4 + 2.5), top + 4 - shoulder / 2, 0),
                  (width / 2 - 4, shoulder, 5), AMBER),
        ]
    return parts


def held(family, material):
    """Keep the palm fixed when the item and projectile sockets are composed."""
    factory = {"Pickaxe": pick, "Hatchet": hatchet, "Shovel": shovel}[family]
    pitch = {"Pickaxe": 60, "Hatchet": 45, "Shovel": 0}[family]
    axis = quat("x", pitch)
    # Separate the item's centre from the player's grip. The two socket rotations
    # cancel, leaving the shaft on +Y and the working face towards +Z.
    centre = np.array([0, 15 if family == "Shovel" else 10, 0])
    anchor = np.array([0, 42, 14])
    grip = Node("Binding", tuple(-centre), children=factory(material))
    item = Node("Origin_Item", tuple(qmatrix(quat("x", -pitch)) @ (centre - anchor)),
                rot=quat("x", -pitch), children=[grip])
    origin = Node("Origin_Projectile", tuple(anchor), rot=axis, children=[item])
    return identify(Model([Node("R-Attachment", (0, 13, 0), children=[origin])], fmt="character"))


def publish(family, material):
    parent = f"Tool_{family}_{material}"
    key = parent + SUFFIX
    path = f"Items/Infinite/Circuitry/Tempered/{family}_{material}"
    item = {
        "Parent": parent,
        "Variant": True,
        "Model": path + ".blockymodel",
        "Texture": path + ".png",
        "Icon": f"Icons/ItemsGenerated/{key}.png",
    }
    model = held(family, material)
    model.pack()
    b.write_report(key, model, PALETTE)
    mesh = model.to_json()
    node = mesh["nodes"][0]
    for socket in ("R-Attachment", "Origin_Projectile", "Origin_Item"):
        assert node["name"] == socket and node["shape"]["type"] == "none"
        node["shape"]["settings"]["isPiece"] = socket != "Origin_Item"
        node["shape"]["stretch"] = {"x": 1, "y": 1, "z": 1}
        node = node["children"][0]
    # A diagonal grip fills the square icon while leaving both ends unobscured.
    view = b.tilt("z", -39) @ b.tilt("y", 16 if family == "Shovel" else 75)
    icon = b.render_icon(model, yaw=0, pitch=10, margin=.04, model_rotation=view)
    b.write_small_json(COMMON / item["Model"], mesh)
    save_png(model.texture, COMMON / item["Texture"])
    save_png(icon, COMMON / item["Icon"])
    write_json(ITEMS / f"{key}.json", item)


def save_all():
    seed = b._made[0]
    try:
        for family, materials in TOOLS.items():
            for material in materials:
                b._made[0] = 72800
                publish(family, material)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    save_all()
