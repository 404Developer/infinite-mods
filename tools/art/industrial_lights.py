"""Industrial fixtures, mounted with local +Y facing away from the supporting surface."""
import numpy as np

import build as b
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, RED

ROOT = b.CIRCUITRY
DIR = "Blocks/Infinite/Circuitry/Lights/"
OUT = ROOT / "Common" / DIR
PALETTE = px.CIRCUITRY + (RED,)

PANEL = "Industrial_Light"
WARNING = "Warning_Beacon"
STATUS = "Status_Beacon"
COLOURS = {"White": "#FFF", "Flashing": "#E81", "Green": "#2D7", "Amber": "#FB2", "Red": "#E12"}
BANDS = (("Green", EMERALD), ("Amber", AMBER), ("Red", RED))


@b.painter
def cap(face, w, h, seed):
    image = px.fill(w, h, PEARL, 2)
    px.border(image, PEARL, 0, 0, w - 1, h - 1, 4, 3, 0, 1)
    for x in (1, w - 2):
        px.put(image, FRAME, 1, x, 1)
    px.rect(image, DEEP_TEAL, 1, 4, 1, w - 5, 1)
    return image


@b.painter
def diffuser(face, w, h, seed, on):
    # Two luminous strips behind one ribbed cover, separated by a narrow centre seam.
    image = px.fill(w, h, PEARL if on else FRAME, 3)
    image[1::4, :, :3] = (PEARL if on else FRAME)(2)
    image[:, 1::4, :3] = PEARL(4 if on else 0)
    image[:, 2::4, :3] = PEARL(4) if on else FRAME(4)
    image[:, (0, w - 1), :3] = PEARL(1) if on else FRAME(1)
    image[(0, h - 1), :, :3] = FRAME(3)
    return image


def panel(on):
    parts = sh.slab("Back", sh.rounded(12, 32, (1,)), 0, 1, b.metal(FRAME, 1))
    parts += sh.slab("Seal", sh.rounded(12, 32, (1,)), 1, 2, b.metal(DEEP_TEAL, 2))
    for suffix, sign in (("A", 1), ("B", -1)):
        parts.append(Box("Rail" + suffix, (5 * sign, 2.5, 0), size=(2, 1, 26), paint=b.shell(PEARL, 2)))
        parts.append(Box("End" + suffix, (0, 3, 14.5 * sign), size=(10, 2, 3),
                         paint={"top": cap(), "*": b.shell(PEARL, 2)}))
    parts.append(Box("Lens", (0, 3, 0), size=(8, 2, 26), shading="fullbright" if on else "standard",
                     paint={"top": diffuser(on), "*": b.solid(PEARL if on else FRAME, 2)}))
    return Model(parts)


@b.spatial
def glass(face, w, h, where, seed, ramp, on, low):
    # Grooves land on a single height all the way around a stepped lens.
    x, y, z = where.transpose(2, 0, 1)
    u = x if face in ("front", "back", "top", "bottom") else z
    stripe = np.floor(y - low).astype(int)
    rim = (stripe == 0) | (stripe == 5)
    glint = (u >= -3) & (u < -1)
    if on:
        tone = 2 + (stripe % 3 == 1) + glint - rim
        image = px.image(ramp, tone)
        image[glint & (stripe % 3 == 1), :3] = PEARL(4)
    else:
        image = px.image(FRAME, 1 + (stripe % 3 == 1) + glint)
        image[(stripe == 2) | (glint & ~rim), :3] = ramp(0)
    return image


def ring(name, size, low, high, colour, tone=2, steps=(2, 1)):
    return sh.slab(name, sh.rounded(size, size, steps), low, high, b.metal(colour, tone))


def base(width):
    parts = ring("Foot", width, 0, 2, FRAME, 1)
    parts += ring("Gasket", width - 2, 2, 3, DEEP_TEAL)
    parts += ring("Body", width, 3, 5, PEARL)
    parts += ring("Bezel", width - 2, 5, 6, FRAME)
    for k, (x, z) in enumerate(b.CORNERS):
        parts.append(Box("Lock" + str(k), (x * (width // 2 - 2.5), 6.5, z * (width // 2 - 3.5)),
                         size=(1, 1, 1), paint=b.solid(AMBER, 2)))
    return parts


def warning(on, held=False):
    parts = base(22)
    parts += ring("Lower", 18, 6, 7, DEEP_TEAL, 1)
    shape = sh.rounded(16, 16, (4, 3, 3, 1))
    if on and not held:
        # Both halves are mutually exclusive on every frame. The shaped lens never moves.
        dim = sh.slab("Dim", shape, 7, 17, glass(AMBER, False, 7))
        for node in dim:
            node.hidden = node.fleeting = True
        parts += dim
    parts += sh.slab("Lens", shape, 7, 17, glass(AMBER, on, 7),
                     shading="fullbright" if on else "standard")
    for k, (x, z) in enumerate(b.CORNERS):
        parts.append(Box("Guard" + str(k), (6 * x, 12, 6 * z), size=(2, 10, 2), paint=b.metal(FRAME, 2)))
    parts += ring("Upper", 18, 17, 18, DEEP_TEAL)
    parts += ring("Cap", 16, 18, 20, PEARL)
    parts += ring("Crown", 12, 20, 21, FRAME)
    parts += ring("Seal", 10, 21, 22, DEEP_TEAL, 1, (1,))
    parts.append(Box("Aperture", (0, 22.5, 0), size=(6, 1, 6),
                     paint=b.metal(AMBER if on else FRAME), shading="fullbright" if on else "standard"))
    return Model(parts)


def status(active):
    parts = base(18)
    for i, (name, ramp) in enumerate(BANDS):
        low = 7 + 7 * i
        on = name == active
        parts += ring("Divider" + name, 14, low - 1, low, DEEP_TEAL if i == 0 else FRAME, 1)
        parts += sh.slab(name, sh.rounded(12, 12, (3, 1, 1)), low, low + 6, glass(ramp, on, low),
                         shading="fullbright" if on else "standard")
    parts += ring("Collar", 14, 27, 28, DEEP_TEAL)
    parts += ring("Cap", 14, 28, 30, PEARL)
    parts += ring("Crown", 10, 30, 31, FRAME, 1, (1,))
    for i, (name, ramp) in enumerate(BANDS):
        on = name == active
        parts.append(Box("Index" + name, (0, 31.5, 3 * (i - 1)), size=(6, 1, 2),
                         paint=b.shell(ramp, 3 if on else 0), shading="fullbright" if on else "standard"))
    return Model(parts)


def flash(model):
    timing = [(0, True), (12, False), (21, True), (33, False)]
    tracks = {}
    for part in model.nodes:
        if part.name.startswith(("Lens_", "Dim_")):
            tracks[part.name] = [(t, lit != part.hidden) for t, lit in timing]
    return anim.machine(tracks, frames=72)


def fixture(name, pictures, carried, ingredients, count, bounds):
    item = "Circuitry_" + name
    states = {}
    for mode, model in pictures.items():
        label = name + ("_" + mode if mode else "")
        model.pack()
        b.write_report(label, model, PALETTE)
        model.save(OUT / (label + ".blockymodel"), OUT / (label + ".png"))
        view = {"CustomModel": DIR + label + ".blockymodel",
                "CustomModelTexture": [{"Texture": DIR + label + ".png", "Weight": 1}]}
        if mode:
            view["Light"] = {"Color": COLOURS[mode]}
        if mode == "Flashing":
            write_json(OUT / (name + ".blockyanim"), flash(model))
            view.update(CustomModelAnimation=DIR + name + ".blockyanim", Looping=True)
        states[mode] = view
    carried.pack()
    b.write_report(item + "_Held", carried, PALETTE)
    icon = "Icons/ItemsGenerated/" + item + ".png"
    save_png(b.render_icon(carried, yaw=-32, pitch=43 if name == PANEL else 25), ROOT / "Common" / icon)
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{item}.json", hitbox_json(bounds))
    data = {
        **b.held_item(ROOT, item, carried),
        "TranslationProperties": {key: f"circuitry.items.{item}.{key.lower()}" for key in ("Name", "Description")},
        "Categories": ["Infinite.Machines"], "Icon": icon, "PlayerAnimationsId": "Block",
        "IconProperties": {"Scale": .58, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "Recipe": {"Input": [{"ItemId": key, "Quantity": qty} for key, qty in ingredients],
                   "OutputQuantity": count,
                   "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "Pipe",
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#3A4046",
            "HitboxType": item, "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"CircuitryLight": {}}},
            **states.pop(""), "State": {"Definitions": states},
        },
    }
    write_json(ROOT / f"Server/Item/Items/Infinite/{item}.json", data)


def build_industrial_lights():
    seed = b._made[0]
    try:
        b._made[0] = 36100
        fixture(PANEL, {"": panel(False), "White": panel(True)}, panel(True),
                [("Ingredient_Bar_Iron", 6), ("Ingredient_Crystal_White", 3), ("Circuitry_Plastic", 1)], 6,
                [((-6, 0, -16), (6, 4, 16))])
        fixture(WARNING, {"": warning(False), "Flashing": warning(True)}, warning(True, held=True),
                [("Circuitry_Industrial_Light", 1), ("Ingredient_Crystal_Yellow", 1), ("Circuitry_Silicon", 1)], 1,
                [((-11, 0, -11), (11, 6, 11)), ((-9, 6, -9), (9, 20, 9)), ((-6, 20, -6), (6, 23, 6))])
        fixture(STATUS, {mode: status(mode) for mode in ("", "Red", "Amber", "Green")}, status("Green"),
                [("Circuitry_Industrial_Light", 3), ("Circuitry_Silicon", 1),
                 ("Ingredient_Crystal_Red", 1), ("Ingredient_Crystal_Yellow", 1), ("Ingredient_Crystal_Green", 1)], 1,
                [((-9, 0, -9), (9, 6, 9)), ((-7, 6, -7), (7, 30, 7)), ((-5, 30, -5), (5, 32, 5))])
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_industrial_lights()
