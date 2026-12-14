"""Build the sight glass and six-way junction with python tools/art/cased_pipes.py."""

from itertools import product

import build as b
import kinetic_pipes as pipes
from industrial_fluids import ACCENTS, LIQUIDS
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

GLASS = "Kinetic_Glass_Fluid_Pipe"
CASE = "Kinetic_Encased_Fluid_Pipe"
FOLDER = pipes.FOLDER + "/Cased"
OUT = pipes.COMMON / FOLDER
PERIOD = 12
COLOURS = {"Water": (TEAL, IVORY), "Lava": (RED, BRASS), **LIQUIDS, "Other": (COBALT, IVORY)}


@b.painter
def panel(face, w, h, seed, connected):
    """Raised brass band and recessed copper socket on a cobalt access panel."""
    img = px.fill(w, h, BRASS, 2)
    px.raised(img, BRASS, 0, 0, 23, 23)
    px.inset(img, BRASS, 1, 1, 22, 22)
    px.rect(img, COBALT, 2, 2, 2, 21, 21)
    px.raised(img, COBALT, 2, 2, 21, 21)
    for x, y in product((3, 19), repeat=2):
        px.rivet(img, x, y, STEEL)
    for x in (5, 17):
        px.rect(img, COBALT, 1, x, 3, x + 1, 20)
        px.rect(img, COBALT, 3, x, 3, x, 14)
    for i in range(16):
        edge = min(i, 15 - i)
        cut = max(0, 4 - edge)
        top = 4 + i
        px.rect(img, GRAPHITE, 0, 4 + cut, top, 19 - cut, top)
        if edge > 0:
            px.rect(img, COPPER, 4 if i <= 2 else 2 if i <= 12 else 1, 5 + cut, top, 18 - cut, top)
    if connected:
        px.rect(img, GRAPHITE, 1, 6, 6, 17, 17)
        px.inset(img, BRASS, 6, 6, 17, 17)
        img[7:17, 7:17] = pipes.socket()("top", 10, 10)
    else:
        img[6:18, 6:18] = pipes.manifold()("top", 12, 12)
    return img


def casing(mask):
    b._made[0] = 37400
    parts = [Box("Casting", (0, 16, 0), size=(30, 30, 30), paint=b.metal(COPPER))]
    for x, y, z in product((-14, 14), repeat=3):
        parts.append(Box("Boot", (x, 16 + y, z), size=(4, 4, 4), paint=b.metal(BRASS)))
    for i, side in enumerate(pipes.FACES):
        paint = {"top": panel(mask & (1 << i)), "*": b.plain(GRAPHITE, 1)}
        parts += pipes.orient([Box("Socket" + str(i), (0, 15.5, 0), size=(24, 1, 24), paint=paint)], side)
    return Model(parts)


@b.painter
def glass_face(face, w, h, seed):
    """A clear centre framed by a thin blue edge and paired reflections."""
    img = px.fill(w, h, TEAL, 1)
    img[:, 1:-1, 3] = 0
    for y in range(h):
        px.put(img, TEAL, 3 if y % 9 < 5 else 2, 0, y)
        px.put(img, STEEL, 1 if y % 8 < 6 else 2, w - 1, y)
    for x, y in ((1, 2), (2, 1), (1, 7), (2, 6), (3, 5), (7, 16), (8, 15), (8, 19)):
        px.put(img, IVORY if y % 2 else TEAL, 3, x, y)
        img[y, x, 3] = 1
    return img


@b.painter
def stream(face, w, h, seed, fluid, reverse):
    """A repeating chevron travels along all four faces of the liquid column."""
    colour, sheen = COLOURS[fluid]
    img = px.fill(w, h, colour, 1)
    for y in range(h):
        row = (PERIOD - 1 - y if reverse else y) % PERIOD
        px.rect(img, colour, 2, 1, y, w - 3, y)
        px.put(img, colour, 0, w - 1, y)
        px.put(img, colour, 3, 1, y)
        for x in range(1, w - 1):
            slope = min(x - 1, w - 2 - x)
            if row + slope in (5, 6):
                px.put(img, IVORY, 3, x, y)
            elif row + slope in (4, 7):
                px.put(img, GRAPHITE, 0, x, y)
        if row == 10:
            px.put(img, sheen, 3, 5, y)
    return img


def glass(fluid="", reverse=False, closed=0):
    b._made[0] = 37500
    parts = []
    for bit, side in enumerate(("-Y", "+Y")):
        shut = closed & (1 << bit)
        collar = RED if shut else COBALT
        parts += pipes.orient([
            *sh.slab("Ferrule", sh.rounded(12, 12, (2, 1)), 10, 12, b.metal(COPPER)),
            *sh.slab("Trim", sh.rounded(14, 14, (2, 1)), 12, 14, b.metal(collar)),
            *sh.slab("Lip", sh.rounded(12, 12, (2, 1)), 14, 15, b.metal(BRASS)),
            Box("Mouth", (0, 15.5, 0), size=(10, 1, 10),
                paint={"top": b.plain(RED) if shut else pipes.socket(), "*": b.solid(GRAPHITE, 1)}),
        ], side)
    wall = dict.fromkeys(b.SIDES, glass_face())
    parts.append(Box("Glass", (0, 16, 0), size=(10, 20, 10), paint={**wall, "*": b.solid(STEEL, 0)}))
    if fluid:
        liquid = dict.fromkeys(b.SIDES, stream(fluid, reverse))
        parts.append(Box("Stream", (0, 16, 0), size=(8, 20, 8),
                         paint={**liquid, "*": b.solid(GRAPHITE, 0)}, slides=PERIOD))
    return Model(parts)


def texture(name):
    return {"CustomModelTexture": [{"Texture": f"{FOLDER}/{name}.png", "Weight": 1}]}


def item(key, body, look, settings, states, extra):
    data = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics"],
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": 0.6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        **b.held_item(b.KINETIC, key, body),
        "PlayerAnimationsId": "Block",
        "Recipe": {
            "Input": [{"ItemId": part, "Quantity": 1} for part in (pipes.PIPE, *extra)],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **look,
            "HitboxType": key,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#B87333",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticFluidPipe": settings}},
        },
    }
    save_png(b.render_icon(body, yaw=-36, pitch=26), pipes.COMMON / data["Icon"])
    write_json(pipes.SERVER / f"Items/Infinite/{key}.json", data)
    b.edit_item_of_many_states(b.KINETIC, key, lambda block: block.update(State={"Definitions": states}))


def pack(label, body, expected=None):
    body.pack()
    b.write_report(label, body, px.KINETIC + ACCENTS)
    if expected is not None:
        assert body.to_json() == expected.to_json(), label
    save_png(body.texture, OUT / f"{label}.png")
    return body


def save_model(name, body):
    path = f"{FOLDER}/{name}.blockymodel"
    b.write_small_json(pipes.COMMON / path, body.to_json())
    return {"CustomModel": path}


def build_pipes():
    base = pack("Case0", casing(0))
    look = {**save_model("Case", base), **texture("Case0")}
    states = {"Pipe0": texture("Case0")}
    for mask in range(1, 64):
        pack(f"Case{mask}", casing(mask), base)
        states[f"Pipe{mask}"] = texture(f"Case{mask}")
    write_json(pipes.HITBOXES / f"{CASE}.json", hitbox_json([((-16, 0, -16), (16, 32, 16))]))
    item(CASE, base, look, {"Encased": True}, states, ("Kinetic_Plate_Copper", "Kinetic_Plate_Bronze"))

    glass_body = pack("Glass", glass())
    look = {**save_model("Glass", glass_body), **texture("Glass"), "VariantRotation": "DoublePipe"}
    states = {}
    for n, key in enumerate(("BackClosed", "FrontClosed", "BothClosed"), 1):
        pack(key, glass(closed=n), glass_body)
        states[key] = texture(key)
    column = None
    for reverse, direction in enumerate(("Forward", "Reverse")):
        animation = f"{FOLDER}/{direction}.blockyanim"
        # The texture's rows run from top to bottom. Forward moves toward local +Y.
        b.write_small_json(pipes.COMMON / animation, anim.sliding({"Stream": (2 * PERIOD, PERIOD)}, {},
                                                                   reverse=not reverse, frames=60))
        for fluid in COLOURS:
            key = fluid + direction
            body = pack(key, glass(fluid, reverse), column)
            if column is None:
                column = body
                flowing = save_model("Flow", column)
            states[key] = {**flowing, **texture(key), "CustomModelAnimation": animation, "Looping": True}
    write_json(pipes.HITBOXES / f"{GLASS}.json", hitbox_json([
        ((-7, 0, -7), (7, 6, 7)), ((-5, 6, -5), (5, 26, 5)), ((-7, 26, -7), (7, 32, 7)),
    ]))
    item(GLASS, glass_body, look, {"Glass": True}, states, ("Ingredient_Crystal_Cyan",))


if __name__ == "__main__":
    build_pipes()
