"""A crank-loaded garden launcher, with a split brass shroud and a pressure reservoir."""

import build as b
from infinite_art import pixel as px, shapes as sh
from infinite_art.model import Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from diving import rune
from steam_devices import identify
from workshop_kit import COMMON, GREEN, ITEMS, PALETTE, RECIPES, ROOT, binding, carried, enamel, item, part, shell

# Projectile profile, jacket, width, height, muzzle velocity and number of leaves.
ROUNDS = {
    "Potato": (COPPER, 9, 10, 31, 0), "Carrot": (COPPER, 6, 14, 40, 2),
    "Pumpkin": (COPPER, 16, 14, 18, 1), "Chilli": (RED, 5, 11, 30, 1),
    "Tomato": (RED, 9, 8, 29, 3), "Corn": (BRASS, 5, 8, 32, 0),
    "Aubergine": (COBALT, 8, 12, 27, 2), "Cauliflower": (IVORY, 12, 10, 22, 3),
    "Cotton": (IVORY, 6, 5, 26, 1), "Lettuce": (GREEN, 11, 8, 25, 3),
    "Onion": (BRASS, 8, 8, 32, 1), "Rice": (IVORY, 4, 6, 34, 0),
    "Turnip": (IVORY, 9, 9, 33, 2), "Wheat": (BRASS, 4, 9, 31, 1),
    "Apple": (RED, 9, 10, 33, 1), "Azure": (COBALT, 7, 9, 32, 1),
    "Berries_Red": (RED, 5, 5, 26, 1), "Coconut": (COPPER, 13, 14, 22, 0),
    "Mango": (BRASS, 8, 11, 30, 2), "Pinkberry": (RED, 6, 6, 29, 1),
    "Poison": (GREEN, 8, 9, 28, 1), "Spiral": (TEAL, 7, 11, 33, 2),
    "Windwillow": (TEAL, 6, 7, 37, 3), "Egg": (IVORY, 7, 10, 28, 0),
}


def launcher():
    core = [
        *shell("Handle", 6, 8, -8, 7, GRAPHITE, steps=(1,), front=binding(COPPER), back=binding(COPPER)),
        *shell("Pommel", 8, 10, -10, -8, BRASS),
        *shell("Frame", 11, 23, 5.75, 9.75, COPPER, z=-2),
        part("Trip", (0, 3, 6), (2, 6, 2), RED),
        part("Guard", (0, 0, 8), (3, 1, 10), BRASS),
        part("Bow", (0, 3, 12), (3, 5, 1), BRASS),
        part("Breech", (0, 14, -4), (15, 13, 16), GRAPHITE),
        part("Back", (0, 14, -13), (12, 11, 2), BRASS),
        part("Bumper", (0, 14, -15), (8, 7, 2), RED),
        *shell("Hopper", 11, 12, 20, 24, GREEN, z=-4, front=enamel(GREEN)),
        *sh.slab("Lip", sh.square_ring(14, 10), 24, 26, b.metal(BRASS), centre=(0, -4)),
        part("Chamber", (0, 18, 15), (4, 1, 22), STEEL),
        part("Sight", (0, 23, 29), (3, 5, 3), RED),
    ]
    barrel = [
        *sh.slab("Collar", sh.disc(16), 3, 8, b.metal(BRASS)),
        *sh.slab("Jacket", sh.disc(14), 8, 24, b.metal(GREEN)),
        *sh.slab("Seal", sh.disc(15), 12, 14, b.metal(COPPER)),
        *sh.slab("Bore", sh.disc(13), 24, 25, b.metal(GRAPHITE)),
        *sh.slab("Muzzle", sh.ring(16, 10), 25, 31, b.metal(BRASS)),
        *sh.slab("FlashRing", sh.ring(18, 11), 31, 33, b.metal(COPPER)),
    ]
    core.append(Node("Barrel", (0, 14, 0), quat("x", 90), children=barrel))
    for s in (-1, 1):
        core.extend([
            part("Strut", (s * 6, 7, 10), (2, 3, 20), BRASS),
            part("Bolt", (s * 7, 14, -4), (3, 7, 7), COPPER),
            part("Dial", (s * 9, 14, -4), (1, 5, 5), IVORY),
            part("Pointer", (s * 10, 15, -3.5), (1, 3, 1), RED),
        ])
    reservoir = [*sh.slab("Receiver", sh.disc(8), -11, 10, b.metal(COBALT))]
    for v in (-10, 6):
        reservoir.extend(sh.slab("Clip", sh.disc(10), v, v + 3, b.metal(STEEL)))
    core.append(Node("Reservoir", (0, -1, 19), quat("x", 90), children=reservoir))
    return identify(carried(core))


def shot(name, color, width, height, speed, leaves):
    key = "Kinetic_Shot_" + name
    cuts = (2, 1) if width >= 8 else (1,)
    h = height / 2
    pieces = [
        *shell("Skin", width, width, -h + 1, h - 1, color, steps=cuts),
        part("Base", (0, .5 - h, 0), (width - 2, 1, width - 2), color),
        part("Cap", (0, h - .5, 0), (width - 2, 1, width - 2), color),
    ]
    if leaves:
        pieces.append(part("Stem", (0, h + 1, 0), (2, 2, 2), GREEN))
        for s in (1, -1)[:leaves - 1]:
            pieces.append(part("Leaf", (s * 2.5, h + 1.5, 0), (3, 1, 3), GREEN))
    if name == "Melon":
        pieces = melon_mesh(.5, -6)
    if name in ("Potato", "Coconut"):
        for i in (-1, 1):
            pieces.append(part("Eye", (i, i, width / 2), (1, 1, 1), GRAPHITE))
    mesh = identify(Model(pieces, fmt="character"))
    mesh.pack()
    b.write_report(key, mesh, PALETTE)
    path = "Items/Infinite/Kinetic/Produce/" + name
    b.write_small_json(COMMON / (path + ".blockymodel"), mesh.to_json())
    save_png(mesh.texture, COMMON / (path + ".png"))
    r = round(width / 64, 4)
    write_json(ROOT / f"Server/Models/Infinite/{key}.json", {
        "Model": path + ".blockymodel", "Texture": path + ".png",
        "HitBox": {"Max": {axis: r for axis in "XYZ"}, "Min": {axis: -r for axis in "XYZ"}},
        "MinScale": 1, "MaxScale": 1,
    })
    write_json(ROOT / f"Server/ProjectileConfigs/Infinite/{key}.json", {
        "Model": key, "LaunchForce": speed,
        "Physics": {"Type": "Standard", "Gravity": 12, "TerminalVelocityAir": 56, "TerminalVelocityWater": 9,
                    "RotationMode": "VelocityDamped", "Bounciness": 0},
        "Interactions": {action: {"Interactions": [{"Type": "KineticProduceImpact"}, "Common_Projectile_Despawn"]}
                         for action in ("ProjectileHit", "ProjectileMiss")},
    })


@b.painter
def rind(face, w, h, seed):
    x, y = px.grid(w, h)
    band = (x + ((y + seed) // 4) % 2) % max(4, min(7, w))
    sun = (y < h // 4) & (band > 1)
    tone = 2 + px.tiles(x, y, seed, 3, 2, .6) + sun - (y >= h * 3 // 4)
    image = px.image(GREEN, tone)
    image[band == 0, :3] = TEAL(1)
    image[(band == 1) & (px.hash2(x, y, seed + 11) > .28), :3] = TEAL(2)
    image[(band == 3) & (px.hash2(x, y, seed + 31) > .73), :3] = GREEN(4)
    return image


def melon_mesh(scale, base):
    pieces = []
    for i, (width, low, high) in enumerate(((16, 0, 2), (22, 2, 6), (26, 6, 18), (22, 18, 22), (16, 22, 24))):
        span = round(width * scale)
        edge = (4, 2, 1, 1) if span >= 16 else (2, 1)
        pieces.extend(sh.slab(f"Rind{i}", sh.rounded(span, span, edge), base + low * scale, base + high * scale,
                              rind(), bottom=i < 3, top=i >= 2))
    pieces.append(part("Stalk", (0, base + 26 * scale, 0), (4 * scale, 4 * scale, 4 * scale), BRASS, tone=1))
    pieces.append(part("Curl", (2 * scale, base + 29 * scale, 0), (6 * scale, 2 * scale, 2 * scale), GREEN))
    pieces.append(part("Leaf", (-5 * scale, base + 25 * scale, 0), (6 * scale, 2 * scale, 4 * scale), TEAL, tone=3))
    return pieces


def melon():
    b._made[0] = 76880
    key = "Kinetic_Melon"
    path = "Blocks/Infinite/Kinetic/Garden/Melon"
    model = Model(melon_mesh(1, 0))
    model.pack()
    b.write_report(key, model, PALETTE)
    b.write_small_json(COMMON / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (path + ".png"))
    icon = "Icons/ItemsGenerated/" + key + ".png"
    save_png(b.render_icon(model, yaw=-28, pitch=18), COMMON / icon)
    write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json([
        ((-11, 0, -11), (11, 24, 11)), ((-13, 6, -10), (13, 18, 10)), ((-10, 6, -13), (10, 18, 13)),
    ]))
    write_json(ITEMS / f"{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Materials"], "Icon": icon,
        "IconProperties": {"Scale": .75, "Rotation": [22.5, 45, 22.5], "Translation": [0, -10]},
        "PlayerAnimationsId": "Block", **b.held_item(ROOT, key, model, miniature=True),
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
            "HitboxType": key, "BlockSoundSetId": "Wood", "BlockParticleSetId": "Wood", "ParticleColor": "#719939",
            "Gathering": {"Breaking": {"GatherType": "SoftBlocks"}},
        },
    })
    shot("Melon", GREEN, 13, 12, 24, 1)


def build():
    seed = b._made[0]
    try:
        b._made[0] = 76150
        name = "Potato_Cannon"
        RECIPES[name] = [("Kinetic_Precision_Drive", 1), ("Kinetic_Plate_Brass", 3),
                         ("Kinetic_Fluid_Pipe", 2), ("Ingredient_Leather_Light", 1)]
        data = item(name, launcher(), "Tools", -63, 18)
        data.update(MaxDurability=100, PlayerAnimationsId="Item",
                    Interactions={action: {"RequireNewClick": True, "Interactions": [{"Type": "KineticCannon"}]}
                                  for action in ("Primary", "Secondary")})
        write_json(ITEMS / f"Kinetic_{name}.json", data)
        for kind, spec in ROUNDS.items():
            shot(kind, *spec)
        for name, crystal, colour in (
            ("Power", "Red", RED), ("Punch", "Cyan", TEAL),
            ("Recovery", "Green", GREEN), ("Looting", "Purple", GRAPHITE),
        ):
            rune(name + "_Rune", crystal, colour)
        melon()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
