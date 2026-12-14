"""Build the Machine Reader with python tools/art/machine_reader.py."""

import build as art
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, CABLE_RED, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from infinite_art.render import render_icon

NAME = "Circuitry_Machine_Reader"
FOLDER = "Blocks/Infinite/Circuitry/Reader"
OUT = art.CIRCUITRY / "Common" / FOLDER
RAMPS = px.CIRCUITRY + (TEAL, CABLE_RED)
INK = {"Items": AMBER, "Fluid": TEAL, "Energy": EMERALD, "Activity": VIOLET, "": FRAME}


@art.painter
def display(face, w, h, seed, mode, level):
    """A pictogram above four bars, readable even where the case turns on its side."""
    assert (w, h) == (18, 16)
    img = px.fill(w, h, DEEP_TEAL, 0)
    px.inset(img, FRAME, 0, 0, w - 1, h - 1, 0, 3)
    ink = INK[mode]
    if mode == "Items":
        # The seam across the lid and the clasp distinguish a crate from a solid bar.
        px.rect(img, ink, 3, 4, 2, 13, 4)
        px.rect(img, ink, 2, 4, 6, 13, 9)
        px.rect(img, ink, 1, 5, 8, 12, 9)
        px.rect(img, ink, 0, 7, 4, 10, 7)
        px.rect(img, PEARL, 4, 8, 4, 9, 6)
    elif mode == "Fluid":
        for y, half in enumerate((1, 1, 2, 3, 4, 4, 3, 2), 2):
            px.rect(img, ink, 2, 9 - half, y, 8 + half, y)
            px.put(img, ink, 3, 9 - half, y)
        px.rect(img, PEARL, 4, 6, 6, 6, 7)
        px.put(img, TEAL, 3, 7, 8)
    elif mode == "Energy":
        for y, (a, b) in enumerate(((9, 12), (8, 11), (7, 10), (5, 13),
                                    (4, 12), (8, 11), (7, 9), (6, 7)), 2):
            px.rect(img, ink, 3, a, y, b, y)
            px.put(img, ink, 2, b, y)
    elif mode == "Activity":
        for segment in ((2, 5, 5, 6), (5, 4, 8, 4), (6, 2, 7, 3), (8, 5, 9, 6),
                        (9, 7, 12, 7), (10, 8, 11, 9), (12, 5, 15, 6)):
            px.rect(img, ink, 3, *segment)
    else:
        # Empty focus brackets mark a reader that has no measurement.
        for a, b, end in ((4, 7, 4), (10, 13, 13)):
            px.rect(img, ink, 4, a, 2, b, 3)
            px.rect(img, ink, 4, a, 8, b, 9)
            px.rect(img, ink, 4, end, 4, end, 7)

    for i, x in enumerate((1, 5, 10, 14)):
        ramp = ink if i < level else FRAME
        px.rect(img, ramp, 2, x, 11, x + 2, 13)
        px.rect(img, ramp, 3, x, 11, x + 2, 11)
    return img


@art.painter
def sensor(face, w, h, seed):
    """A green crystal in a concentric socket on the measuring end."""
    img = px.fill(w, h, FRAME, 1)
    px.raised(img, FRAME, 0, 0, 13, 13)
    px.border(img, DEEP_TEAL, 2, 2, 11, 11, 2, 3, 1, 1)
    px.rect(img, EMERALD, 1, 4, 4, 9, 9)
    px.raised(img, EMERALD, 4, 4, 9, 9, 2, 0)
    px.rect(img, EMERALD, 3, 5, 5, 8, 8)
    px.rect(img, EMERALD, 4, 5, 5, 6, 6)
    return img


@art.painter
def contact(face, w, h, seed, active):
    img = px.fill(w, h, FRAME, 0)
    if face == "bottom":
        track = (1, 0, 4, 4) if w == 6 else (0, 1, 4, 4)
    else:
        track = (1, 1, 4, 2)
    px.rect(img, CABLE_RED, 4 if active else 1, *track)
    return img


def reader(mode="", level=0, held=False):
    # +Y seats against the machine. The four contacts on the -Y end meet surface
    # wire at floor level whichever of the four possible edges is down.
    art._made[0] = 11500
    screen = display(mode, level)
    edge = art.solid(FRAME, 1)
    parts = [
        Box("Readout", (0, .5, 0), size=(18, 1, 16), shading="fullbright",
            paint={"bottom": screen, "*": edge}),
        *sh.slab("Seat", sh.rounded(22, 22), 1, 3, art.metal(FRAME, 1)),
        *sh.slab("Outer", sh.rounded(26, 26), 3, 6, art.metal(PEARL)),
        *sh.slab("LowerTrim", sh.rounded(24, 24), 6, 7, art.shell(DEEP_TEAL, 2)),
        *sh.slab("Chassis", sh.rounded(22, 22), 7, 23, art.metal(DEEP_TEAL, 1)),
        *sh.slab("UpperTrim", sh.rounded(24, 24), 23, 24, art.shell(DEEP_TEAL, 2)),
        *sh.slab("Cover", sh.rounded(26, 26), 24, 28, art.metal(PEARL)),
        *sh.slab("Seal", sh.rounded(22, 22), 28, 29, art.metal(DEEP_TEAL)),
        *sh.slab("Mount", sh.rounded(18, 18), 29, 31, art.metal(FRAME)),
        Box("Eye", (0, 31.5, 0), size=(14, 1, 14), shading="fullbright",
            paint={"top": sensor(), "*": edge}),
    ]
    if mode and not held:
        # The contact reaches a recessed machine face. Keep its ends clear of whole
        # texel planes on neighbouring cases, and the hitbox within the reader's cell.
        parts += [
            Box("Collar", (0, 32.85, 0), size=(12, 2, 12), paint=art.shell(DEEP_TEAL, 2)),
            Box("Contact", (0, 35.85, 0), size=(10, 4, 10), paint=art.metal(FRAME)),
        ]
    pad = contact(level > 0 and not held)
    for letter in "NESW":
        axis, sign = art.CABLE_SIDES[letter]
        outer = art.AXIS_FACES[axis][int(sign > 0)]
        for name, span, width, low, high, image in (
                ("Screen", (11, 12), 18, 7, 23, screen), ("Pin", (11, 16), 6, 0, 3, pad)):
            across = ((-width // 2, width // 2), (low - 16, high - 16))
            paint = {outer: image, "*": edge}
            if name == "Pin":
                paint["bottom"] = pad
            parts.append(art.cable_box(name + letter, axis, sign, span,
                                      across if axis == 2 else across[::-1], paint, "io", "fullbright"))
    for i, (u, v) in enumerate(art.CORNERS):
        x, z = 11 * u, 11 * v
        parts += [
            Box(f"Foot_{i}", (x, 8, z), size=(4, 2, 4), paint=art.metal(FRAME)),
            Box(f"Grip_{i}", (11.5 * u, 14, 11.5 * v), size=(5, 10, 5), paint=art.metal(PEARL, 2)),
            Box(f"Band_{i}", (x, 19.5, z), size=(4, 1, 4), paint=edge),
            Box(f"Clip_{i}", (11.5 * u, 21, 11.5 * v), size=(5, 2, 5), paint=art.amber_cap()),
            Box(f"Cap_{i}", (x, 22.5, z), size=(4, 1, 4), paint=edge),
        ]
    return Model(parts)


def texture(name):
    return {"CustomModelTexture": [{"Texture": f"{FOLDER}/{name}.png", "Weight": 1}]}


def build_reader():
    base = reader()
    base.pack()
    art.write_report(NAME, base, RAMPS)
    art.write_small_json(OUT / "Reader.blockymodel", base.to_json())
    save_png(base.texture, OUT / "Reader.png")
    states = {}
    linked = None
    for mode in ("Items", "Fluid", "Energy", "Activity"):
        for level in range(5):
            key = f"{mode}{level}"
            model = reader(mode, level)
            model.pack()
            if linked is None:
                linked = model.to_json()
                art.write_small_json(OUT / "Linked.blockymodel", linked)
            assert model.to_json() == linked, key
            art.write_report(key, model, RAMPS)
            save_png(model.texture, OUT / f"{key}.png")
            states[key] = {"CustomModel": f"{FOLDER}/Linked.blockymodel", **texture(key)}

    held = reader("Items", 3, held=True)
    held.pack()
    art.write_report(NAME + "_Held", held, RAMPS)
    data = {
        **art.held_item(art.CIRCUITRY, NAME, held),
        "TranslationProperties": {"Name": f"circuitry.items.{NAME}.name", "Description": f"circuitry.items.{NAME}.description"},
        "Categories": ["Infinite.Machines"],
        "Icon": f"Icons/ItemsGenerated/{NAME}.png",
        "IconProperties": {"Scale": 0.58823, "Rotation": [22.5, 45, 22.5], "Translation": [0, -14]},
        "PlayerAnimationsId": "Block",
        "Recipe": {
            "Input": [{"ItemId": "Ingredient_Bar_Copper", "Quantity": 2},
                      {"ItemId": "Ingredient_Crystal_Cyan", "Quantity": 1},
                      {"ItemId": "Ingredient_Bar_Iron", "Quantity": 1}],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": f"{FOLDER}/Reader.blockymodel", **texture("Reader"),
            "HitboxType": NAME, "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal",
            "ParticleColor": "#3a4046", "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"CircuitryMachineReader": {}}},
            "VariantRotation": "DoublePipe",
            "InteractionHint": "circuitry.interactionHints.reader",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": NAME}]}},
        },
    }
    boxes = [((-11, 0, -11), (11, 3, 11)), ((-16, 0, -3), (16, 3, 3)), ((-3, 0, -16), (3, 3, 16)),
             ((-14, 3, -14), (14, 28, 14)), ((-11, 28, -11), (11, 29, 11)), ((-9, 29, -9), (9, 32, 9))]
    root = art.CIRCUITRY / "Server/Item"
    save_png(render_icon(held), art.CIRCUITRY / "Common" / data["Icon"])
    write_json(root / f"Block/Hitboxes/Infinite/{NAME}.json", hitbox_json(boxes))
    write_json(root / f"Items/Infinite/{NAME}.json", data)
    art.edit_item_of_many_states(art.CIRCUITRY, NAME, lambda b: b.update(State={"Definitions": states}))


if __name__ == "__main__":
    build_reader()
