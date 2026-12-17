"""Build the sight glass and six-way junction with python tools/art/cased_pipes.py."""

import json
from itertools import product

import numpy as np

import build as b
import kinetic_pipes as pipes
from industrial_fluids import ACCENTS
from industry_liquids import LIQUIDS
from infinite_art import anim, pixel as px, shapes as sh
from infinite_art.model import Box, Model, Placed, face_corners, hitbox_json, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL

GLASS = "Kinetic_Glass_Fluid_Pipe"
CASE = "Kinetic_Encased_Fluid_Pipe"
FOLDER = pipes.FOLDER + "/Cased"
OUT = pipes.COMMON / FOLDER
# The four faces unwrap to a complete block tile, one texel per unit.
SIDES = ("front", "right", "back", "left")
TILE, HEIGHT = 32, 20
EDGE = (TILE - HEIGHT) // 2
# Each entry pairs the source fluid's effect with its visual flow speed.
STOCK = {
    "Water": ("Water", 1), "Lava": ("Lava", .5), "Poison": ("Lava", .75),
    "Slime": ("Slime", .6), "Slime_Red": ("Slime", .6),
    "Tar": ("Slime", .45), "Tar_Void": ("Slime", .45),
}
SPEEDS = {"CrudeOil": .65, "HeavyOil": .45, "Naphtha": 1.1, "Diesel": .8, "Biofuel": .85, "Steam": 1.25}
INDUSTRIAL = {name: (effect, SPEEDS.get(name, 1)) for name, (effect, *_) in LIQUIDS.items()}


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


def glass(closed=0):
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
    build_glass()
    add_fittings()


def brace(closed, wood=False):
    """A pair of brass straps and steel lugs hold the copper tube clear of side branches."""
    body = glass(closed)
    body.nodes.pop()  # Keep both port collars, replacing the glass tube.
    body.nodes.extend(sh.slab("CopperRun", sh.rounded(8, 8, (1,)), 6, 26, b.metal(COPPER)))
    for low in (10, 19):
        body.nodes.extend(sh.slab("Strap", sh.rounded(14, 14, (3, 1)), low, low + 3, b.metal(BRASS)))
    for x in (-6, 6):
        material = b.timber_grain(COPPER, BRASS) if wood else b.metal(STEEL)
        body.nodes.append(Box("Brace", (x, 16, 0), size=(3, 6, 10), paint=material))
        for z in (-5.5, 5.5):
            body.nodes.append(Box("Pin", (x, 16, z), size=(2, 2, 1), paint=b.metal(BRASS)))
    return body


def add_fittings():
    """A fitted pipe keeps the same item, drops and saved component."""
    states = {}
    for key, prefix in ((GLASS, ""), (CASE, "Cased")):
        path = pipes.SERVER / f"Items/Infinite/{key}.json"
        ref = json.loads(path.read_text(encoding="utf-8"))["BlockType"]
        defaults = {field: ref[field] for field in ("CustomModel", "CustomModelTexture", "HitboxType")}
        if key == GLASS:
            states["Window"] = defaults
        for label, definition in ref["State"]["Definitions"].items():
            name = prefix + label[4:] if key == CASE else label
            states[name] = {**defaults, **definition}
    base = pack("Brace0", brace(0))
    mesh = save_model("Brace", base)
    for closed in range(4):
        name = f"Brace{closed}"
        if closed:
            pack(name, brace(closed), base)
        states[name] = {**mesh, **texture(name), "HitboxType": GLASS}
    wood = pack("WoodBrace0", brace(0, True))
    mesh = save_model("WoodBrace", wood)
    for closed in range(4):
        name = f"WoodBrace{closed}"
        if closed:
            pack(name, brace(closed, True), wood)
        states[name] = {**mesh, **texture(name), "HitboxType": GLASS}
    b.edit_item_of_many_states(b.KINETIC, pipes.PIPE, lambda block: block["State"]["Definitions"].update(states))


def neutral_tile():
    """The unlabelled liquid used only when the fluid has no block texture."""
    x, y = px.grid(TILE, TILE)
    u, v = x * (2 * np.pi / TILE), y * (2 * np.pi / TILE)
    wave = np.sin(2 * u + np.cos(v) + .6 * np.sin(3 * v)) + .45 * np.cos(3 * v - u)
    ripple = np.cos(4 * u + v + wave) + .6 * np.cos(3 * u - 3 * v)
    tile = px.fill(TILE, TILE, STEEL, 1)
    tile[:, :, :3] = STEEL.map(np.digitize(wave + .55 * ripple, [-.95, -.25, .6, 1.4]))
    assert px.largest_flat(tile)[0] <= px.FLAT_MAX
    return tile


def fluid_core(shading="standard"):
    """One 8 × 20 × 8 column. The sleeve closes the two open ends at the collars."""
    core = Model([])
    # The fallback is also our 32 × 32 layout template. Named fluids bind their own tile at runtime.
    core.texture = neutral_tile()
    for row in range(HEIGHT):
        box = Box(f"Row{row}", (0, TILE - EDGE - row - .5, 0), size=(8, 1, 8),
                  faces=SIDES, shading=shading)
        core.nodes.append(box)
        for i, side in enumerate(SIDES):
            corners = face_corners(box.size, side) + box.pos
            core.placed.append(Placed(box, side, 8 * i, EDGE + row, 8, 1, corners))
    return core


def fallback(core):
    """Pack the neutral tile below the glass for the two states with no separate sleeve."""
    shell = glass()
    shell.pack()
    y = shell.texture.shape[0]
    shell.texture = np.pad(shell.texture, ((0, TILE), (0, 0), (0, 0)))
    shell.texture[y:, :TILE] = core.texture
    shell.nodes.extend(core.nodes)
    for p in core.placed:
        shell.placed.append(Placed(p.box, p.face, p.x, y + p.y, p.w, p.h, p.corners))
    b.write_report("OtherFlow", shell, px.KINETIC)
    return shell


def flow_animation(core, reverse):
    """Wrap each source row separately so every UV stays inside the original block tile."""
    travel = {box.name: (TILE, TILE) for box in core.nodes}
    clip = anim.sliding(travel, {}, frames=2 * TILE)
    for row, box in enumerate(core.nodes):
        base = EDGE + row
        for key in clip["nodeAnimations"][box.name]["shapeUvOffset"]:
            # Positive UV offsets sample above the base. Forward travels up the pipe toward +Y.
            step = key["delta"]["y"]
            source = (base - step if reverse else base + step) % TILE
            key["delta"]["y"] = base - source
    return clip


def build_glass():
    glass_body = pack("Glass", glass())
    pipes.check_ports(glass_body, 3, "Mouth")
    look = {**save_model("Glass", glass_body), **texture("Glass"), "VariantRotation": "DoublePipe"}
    states = {}
    for n, key in enumerate(("BackClosed", "FrontClosed", "BothClosed"), 1):
        pack(key, glass(closed=n), glass_body)
        states[key] = texture(key)
    core = fluid_core()
    flow = save_model("Flow", core)
    molten = save_model("LavaFlow", fluid_core("fullbright"))
    water = save_model("WaterFlow", fluid_core("flat"))
    unknown = fallback(core)
    other = save_model("OtherFlow", unknown)
    for direction in ("Forward", "Reverse"):
        animation = f"{FOLDER}/{direction}.blockyanim"
        b.write_small_json(pipes.COMMON / animation, flow_animation(core, direction == "Reverse"))
        moving = {"CustomModelAnimation": animation, "Looping": True}
        for fluid, (effect, speed) in {**STOCK, **INDUSTRIAL}.items():
            folder = "BlockTextures" if fluid in STOCK else "BlockTextures/Infinite"
            path = f"{folder}/Fluid_{fluid}.png"
            model = {"Water": water, "Lava": molten}.get(fluid, flow)
            state = {**model, "CustomModelTexture": [{"Texture": path, "Weight": 1}],
                     "Textures": [{"All": path, "Weight": 1}], **moving, "CustomModelAnimationSpeed": speed}
            if effect:
                state["Effect"] = [effect]
            if fluid == "Water":
                # Custom models sample the pale water tile without the world's water colour.
                state.update(Tint=["#1983D9"], BiomeTint=0)
            states[fluid + direction] = state
        key = "Other" + direction
        save_png(unknown.texture, OUT / f"{key}.png")
        states[key] = {**other, **texture(key), **moving, "CustomModelAnimationSpeed": 1}
    write_json(pipes.HITBOXES / f"{GLASS}.json", hitbox_json([
        ((-7, 0, -7), (7, 6, 7)), ((-5, 6, -5), (5, 26, 5)), ((-7, 26, -7), (7, 32, 7)),
    ]))
    item(GLASS, glass_body, look, {"Glass": True}, states, ("Ingredient_Crystal_Cyan",))


if __name__ == "__main__":
    build_pipes()
