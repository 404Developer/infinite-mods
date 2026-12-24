"""Native connected shapes for Circuitry structural steel and glazing."""
import json

import architecture as a
import building_glass
import building_links
import build as b
import worksite
from infinite_art import pixel as px
from infinite_art.model import Box, Model, hitbox_json, write_json

ROOT = b.CIRCUITRY
FOLDER = "Blocks/Infinite/Circuitry/Fittings/"
JOINS = dict(building_links.JOINS, Straight=("Block", "EW"), End=("End", "E"), Pier=("default", ""),
             Middle=("Post", "UD"), Head=("Topper", "D"), Foot=("Foot", "U"))
TAGS = {"FactorySupports": ("Pillar", "Girder"), "FactoryGlass": ("Window", "Pane")}


def stack(kind, ends, body, trim, edge):
    """Only the exposed top and foot carry end plates or glazing bars."""
    pieces = []
    if kind == "Pillar":
        low, high = (0 if "D" in ends else 5), (32 if "U" in ends else 27)
        pieces += a.plate("Column", 18, low, high, body)
        if low:
            pieces += a.plate("Foot", 24, 0, 3, trim) + a.plate("Socket", 22, 3, 5, edge)
        if high != 32:
            pieces += a.plate("Head", 24, 29, 32, trim) + a.plate("Collar", 22, 27, 29, edge)
        for sign in (-1, 1):
            for n, (x, z) in enumerate(((0, 10 * sign), (10 * sign, 0))):
                pieces.append(a.shape(f"Flute{n}_{sign}", (x, (low + high) * .5, z), (2, high - low, 2), trim))
        return Model(pieces), [((-11, 0, -11), (11, 32, 11))]
    depth = 4 if kind == "Pane" else 12
    low, high = (0 if "D" in ends else 4), (32 if "U" in ends else 28)
    for sign in (-1, 1):
        pieces.append(a.shape(f"Post{sign}", (sign * 14, 16, 0), (4, 32, depth), body))
        pieces.append(a.shape(f"Band{sign}", (sign * 11, (low + high) * .5, 0), (2, high - low, depth - 1), edge))
    if low:
        pieces.append(a.shape("Sill", (0, 2, 0), (24, 4, depth), trim))
    if high != 32:
        pieces.append(a.shape("Lintel", (0, 30, 0), (24, 4, depth), trim))
    pieces.append(Box("Glazing", (0, (low + high) * .5, 0), size=(20, high - low, 1),
                      paint=building_glass.glints(edge, ("front", "back"))))
    return Model(pieces), [((-16, 0, -depth / 2), (16, 32, depth / 2))]


def profile(kind, arms, body, trim, edge):
    if "U" in arms or "D" in arms:
        return stack(kind, arms, body, trim, edge)
    pillar = kind == "Pillar"
    glass = kind in ("Window", "Pane")
    radius = (5 if kind == "Window" else 2) if glass else (11 if pillar else 9)
    pieces = []
    boxes = []

    def solid(name, y, width, height, metal):
        pieces.append(a.shape(name, (0, y, 0), (width, height, width), metal))

    if glass:
        solid("Post", 16, radius * 2, 24, trim)
        solid("Top", 30, 2 * radius + 2, 4, body)
        solid("Shoe", 2, 2 * radius + 2, 4, body)
    elif pillar:
        for name, low, high, width, metal in (("Foot", 0, 3, 24, trim), ("Socket", 3, 5, 22, edge),
                ("Column", 5, 27, 18, body), ("Collar", 27, 29, 22, edge), ("Head", 29, 32, 24, trim)):
            pieces += a.plate(name, width, low, high, metal)
    else:
        solid("Web", 16, 7, 22, trim)
        solid("Bottom", 3.5, 18, 3, body)
        solid("Top", 28.5, 18, 3, body)
        solid("Pin", 16, 9, 3, edge)
    boxes.append(((-radius, 0, -radius), (radius, 32, radius)))

    for side in arms:
        across = side in "EW"
        sign = 1 if side in "ES" else -1
        faces = ("front", "back") if across else ("left", "right")

        def rail(name, inset, y, height, width, paint):
            mid = (16 + inset) * .5 * sign
            length = 16 - inset
            at = (mid, y, 0) if across else (0, y, mid)
            size = (length, height, width) if across else (width, height, length)
            pieces.append(Box(side + name, at, size=size, paint=paint))

        if glass:
            depth = radius * 2
            rail("Sill", radius + 1, 2, 4, depth, b.metal(body))
            rail("Head", radius + 1, 30, 4, depth, b.metal(body))
            if kind == "Window":
                rail("Upper", radius, 22.5, 11, 1, building_glass.glints(edge, faces))
                rail("Lower", radius, 9.5, 11, 1, building_glass.glints(edge, faces))
                rail("Mullion", radius, 16, 2, 4, b.metal(edge))
            else:
                rail("Crystal", radius, 16, 24, 1, building_glass.glints(edge, faces))
            half = radius
        else:
            # Webs reach the centre of the joint. Flanges meet at the square collars.
            for n, y in enumerate((11.5, 20.5) if pillar else (10, 22)):
                rail(f"Web{n}", 9 if pillar else 3, y, 7 if pillar else 10, 4, b.metal(trim))
            for n, y in enumerate((6.5, 25.5) if pillar else (3.5, 28.5)):
                rail(f"Flange{n}", 9, y, 3, 18, b.metal(body))
            rail("Stripe", 9 if pillar else 5, 16, 2, 6, b.metal(edge))
            half = 9
        lo, hi = sorted((radius * sign, 16 * sign))
        boxes.append(((lo, 0, -half), (hi, 32, half)) if across else ((-half, 0, lo), (half, 32, hi)))
    return Model(pieces), boxes


def attach(theme, kind, tag, palette, emit):
    name = f"{theme}_{kind}"
    item = ROOT / f"Server/Item/Items/Infinite/Circuitry_{name}.json"
    data = json.loads(item.read_bytes())
    block = data["BlockType"]
    models = {}
    states = {}
    for label, (state, arms) in JOINS.items():
        if kind == "Girder" and ("U" in arms or "D" in arms):
            models[label] = {"State": "default"}
            continue
        models[label] = {"State": state}
        if not arms:
            continue
        shape = kind + "_" + state
        model, boxes = profile(kind, arms, *palette)
        model.pack()
        b.write_report(name + "_" + state, model, px.CIRCUITRY)
        texture = FOLDER + name + "_" + state + ".png"
        path = FOLDER + shape + ".blockymodel"
        # Geometry and UVs are identical for all six finishes.
        if emit:
            b.write_small_json(ROOT / "Common" / path, model.to_json())
            write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/Circuitry_{shape}.json", hitbox_json(boxes))
        else:
            assert json.loads((ROOT / "Common" / path).read_bytes()) == model.to_json()
        a.save_png(model.texture, ROOT / "Common" / texture)
        states[state] = {"CustomModel": path, "CustomModelTexture": [{"Texture": texture, "Weight": 1}],
                         "HitboxType": "Circuitry_" + shape, "VariantRotation": "NESW"}
    block["State"] = {"Definitions": states}
    block["ConnectedBlockRuleSet"] = {"Type": "Patterned", "RuleSetId": "Circuitry_" + tag, "TemplatedShapes": models}
    data["Tags"] = {"Infinite": [tag]}
    write_json(item, data)


def build():
    saved = b._made[0]
    try:
        for tag, kinds in TAGS.items():
            building_links.rules("Circuitry_" + tag, tag, JOINS, ROOT)
            for i, (theme, (body, trim, edge, _)) in enumerate((a.FACTORY | worksite.SITE).items()):
                b._made[0] = 860000
                for kind in kinds:
                    attach(theme, kind, tag, (body, trim, edge), i == 0)
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build()
