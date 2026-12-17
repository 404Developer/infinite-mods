"""Kinetic diving gear. The same twin cylinders clip into a filling stand or a chest harness."""

import build as b
from infinite_art.model import Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from steam_devices import identify
from workshop_kit import (BLOCKS, COMMON, HELMET, ITEMS, RECIPES, ROOT, enamel, helmet, item, part, shell,
                          vent, write_action)


class Rig(Model):
    def __init__(self, nodes):
        super().__init__(nodes, fmt="character")

    def to_json(self):
        mesh = super().to_json()
        for root in mesh["nodes"]:
            root["shape"]["settings"]["isPiece"] = True
            root["shape"]["stretch"] = {"x": 1, "y": 1, "z": 1}
        return mesh


def bottles(metal, trim):
    parts = [
        part("Spine", (0, 0, -6.5), (20, 21, 2), GRAPHITE),
        part("Manifold", (0, 10, 0), (16, 3, 3), trim),
        part("Regulator", (0, 5, 6), (7, 8, 3), GRAPHITE),
        part("Dial", (0, 5, 8), (5, 6, 1), IVORY),
        part("Needle", (1, 6, 9), (1, 3, 1), RED),
        part("Vent", (0, -4, 6.5), (6, 7, 2), trim, front=vent()),
        part("Foot", (0, -13, 0), (24, 2, 14), GRAPHITE),
    ]
    for s in (-1, 1):
        x = s * 7
        parts.extend([
            *shell("Vessel", 12, 12, -12, 7, metal, x=x, steps=(2,), front=enamel(metal)),
            *shell("Cap", 10, 10, 8, 10, trim, x=x, steps=(1,)),
            part("Valve", (x, 11, 0), (6, 2, 6), RED),
            part("Stud", (x, 12.5, 0), (2, 1, 2), STEEL),
            part("Stripe", (x, 0, 6), (3, 14, 1), TEAL),
        ])
        for h in (-9, 7):
            parts += shell("Ring", 14, 14, h - 1, h + 1, trim, x=x, steps=(2,))
    return parts


def harness(metal, trim):
    parts = [
        Node("Bottles", (0, -4, -17), quat("y", 180), children=bottles(metal, trim)),
        part("Belt", (0, -6, 11), (24, 4, 2), GRAPHITE),
        part("Buckle", (0, -6, 13), (8, 6, 2), trim),
        part("Lock", (0, -6, 14.5), (4, 2, 1), RED),
    ]
    for s in (-1, 1):
        x = 10 * s
        parts.extend([
            part("Shoulder", (x, 12, -1), (5, 2, 26), GRAPHITE),
            part("Brace", (x, 3, 11.25), (5, 16, 2), GRAPHITE),
            part("Clasp", (x, 4, 12), (6, 6, 2), metal),
            part("Clip", (x, 4, 13.5), (3, 2, 1), IVORY),
            part("Support", (x, 5, -11.25), (3, 13, 2), GRAPHITE),
        ])
    return Rig([Node("Chest", (0, 18, 6), children=parts)])


def armour(data, slot, hide, resistance, durability):
    resist = [{"Amount": resistance, "CalculationType": "Percent"}]
    data.update(Tags={"Type": ["Armor"]}, MaxDurability=durability,
                Armor={"ArmorSlot": slot, "BaseDamageResistance": 0, "CosmeticsToHide": hide,
                       "DamageResistance": {"Physical": resist, "Projectile": resist}},
                Interactions={k: {"Interactions": [{"Type": "EquipItem"}]} for k in ("Primary", "Secondary")})


def tanks():
    b._made[0] = 73800
    for advanced, name, metal, trim, stock in (
        (False, "Copper_Backtank", COPPER, BRASS, "Kinetic_Plate_Copper"),
        (True, "Adamantite_Backtank", GRAPHITE, COBALT, "Ingredient_Bar_Adamantite"),
    ):
        RECIPES[name] = [(stock, 4), ("Kinetic_Fluid_Pipe", 2), ("Kinetic_Shaft", 1),
                         ("Ingredient_Leather_Light", 2)]
        data = item(name, identify(harness(metal, trim)), "Tools", 150, 19)
        armour(data, "Chest", ["Overtop", "Cape"], .20 if advanced else .10, (37 if advanced else 7) * 16)
        data["Interactions"]["Secondary"] = {"RequireNewClick": True, "Interactions": [{"Type": "KineticWorkshopUse"}]}
        write_json(ITEMS / f"Kinetic_{name}.json", data)
        stand = "Mounted_" + name
        key = "Kinetic_" + stand
        model = identify(Model([
            Node("Reservoir", (0, 14, 0), children=bottles(metal, trim)),
            part("Coupling", (0, 26, 0), (8, 4, 8), trim),
            part("Shaft", (0, 30, 0), (6, 4, 6), STEEL),
        ]))
        data = item(stand, model, "Tools", -27, 22, box=True)
        del data["Categories"]
        data["Variant"] = True
        path = BLOCKS + stand
        b.write_small_json(COMMON / (path + ".blockymodel"), model.to_json())
        save_png(model.texture, COMMON / (path + ".png"))
        write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json([
            ((-14, 0, -7), (14, 24, 8)), ((-10, 24, -4), (10, 27, 4)), ((-3, 27, -3), (3, 32, 3))
        ]))
        data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": metal.hex[2],
            "HitboxType": key, "InteractionHitboxType": key,
            "Gathering": {"Breaking": {"GatherType": "Benches", "DropList": "Empty"}},
            "InteractionHint": "kinetic.interactionHints.backtank",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticBacktankUse"}]}},
            "BlockEntity": {"Components": {"KineticBacktank": {}, "InfiniteKinetic": {"Shape": "Face", "Impact": 4}}},
        }
        write_json(ITEMS / f"{key}.json", data)


def gloves(metal, trim):
    hands = []
    for s, side in ((-1, "R"), (1, "L")):
        grip = [
            *shell("Seal", 12, 16, -6, 5, GRAPHITE),
            *shell("Cuff", 14, 18, 4, 8, metal),
            *shell("Rim", 15, 19, 6, 7, trim),
            part("Knuckles", (s * 6.25, -1, 0), (2, 7, 11), metal),
            part("PressureStud", (s * 7.5, 0, 0), (1, 3, 4), IVORY),
            part("Thumb", (-s * 5, 0, 6), (4, 7, 6), trim),
        ]
        for i in range(4):
            grip.append(part("Pad", (s * 1.75, -6, (i - 1.5) * 3.75), (9, 2, 3), trim))
        hands.append(Node(side + "-Hand", (s * 10, 12, 0), children=grip))
    return Rig(hands)


def boots(metal, trim):
    legs = []
    for s, side in ((-1, "R"), (1, "L")):
        legs.append(Node(side + "-Calf", (s * 8, 20, 0), children=[
            *shell("Gaiter", 13, 16, -10, 10, GRAPHITE),
            *shell("ShinGuard", 14, 17, -7, 7, metal),
            *shell("Band", 15, 18, 5, 8, trim),
            *shell("Brace", 15, 18, -9, -6, trim),
            part("Latch", (0, 6, 9.5), (6, 5, 2), STEEL),
            part("Stripe", (0, -1, 8.75), (4, 9, 1), IVORY),
            part("Weight", (s * 7, -1, 0), (3, 9, 10), GRAPHITE),
            part("Pin", (s * 9, -1, 0), (1, 3, 4), trim),
        ]))
        foot = [
            *shell("Shoe", 14, 22, -2, 4, GRAPHITE),
            *shell("Cap", 15, 12, 0, 5, metal, z=6),
            *shell("Ballast", 15, 24, -4, -2, trim),
            part("Heel", (0, 1, -10), (9, 5, 4), metal),
        ]
        for i in range(-2, 3):
            foot.append(part("Tread", (0, -4.5, i * 4), (12, 1, 2), GRAPHITE))
        legs.append(Node(side + "-Foot", (s * 8, 5, 2), children=foot))
    return Rig(legs)


def suits():
    b._made[0] = 73910
    name = "Adamantite_Diving_Helmet"
    RECIPES[name] = [("Kinetic_Polished_Lens", 1), ("Ingredient_Bar_Adamantite", 5),
                     ("Kinetic_Fluid_Pipe", 2), ("Kinetic_Shaft", 1)]
    model = identify(helmet(GRAPHITE, COBALT))
    data = item(name, model, "Tools", -34, 17)
    armour(data, "Head", ["HeadAccessory", "EarAccessory", "Haircut", "Ear"], .1, 37 * 11)
    write_action(data, HELMET, model)
    write_json(ITEMS / f"Kinetic_{name}.json", data)
    for prefix, metal, trim, stock, factor in (
        ("", COPPER, BRASS, "Kinetic_Plate_Copper", 7),
        ("Adamantite_", GRAPHITE, COBALT, "Ingredient_Bar_Adamantite", 37),
    ):
        for piece, factory, slot, hidden, n, life, protection in (
            ("Boots", boots, "Legs", ["Shoes"], 4, 15, .075),
            ("Gloves", gloves, "Hands", ["Gloves"], 2, 13, .025),
        ):
            name = prefix + "Diving_" + piece
            RECIPES[name] = [(stock, n), ("Ingredient_Leather_Light", 2), ("Ingredient_Fibre", 2)]
            data = item(name, identify(factory(metal, trim)), "Tools", -37, 21)
            armour(data, slot, hidden, protection * (2 if prefix else 1), factor * life)
            write_json(ITEMS / f"Kinetic_{name}.json", data)


def rune(name="Capacity_Rune", crystal="Blue", colour=COBALT):
    b._made[0] = 73880
    RECIPES[name] = [("Kinetic_Plate_Gold", 1), ("Ingredient_Crystal_" + crystal, 1), ("Kinetic_Polished_Lens", 1)]
    parts = [
        *shell("Blank", 18, 18, 3, 6, BRASS, steps=(3, 1)),
        *shell("Face", 16, 16, 6, 7, colour, steps=(3, 1)),
        part("Stem", (0, 7.5, 0), (2, 1, 6), IVORY),
        part("Base", (0, 7.5, 4), (10, 1, 2), TEAL),
        part("Bar", (0, 7.5, -4), (6, 1, 2), IVORY),
    ]
    for s in (-1, 1):
        parts += [part("Wing", (s * 4, 7.5, -2), (2, 1, 2), IVORY),
                  part("Dot", (s * 5, 7.5, 1), (2, 1, 2), TEAL)]
    data = item(name, identify(Model(parts)), "Materials", -24, 61)
    data.update(MaxStack=16, PlayerAnimationsId="Item", Tags={"Type": ["Ingredient"]})
    write_json(ITEMS / f"Kinetic_{name}.json", data)


def build():
    seed = b._made[0]
    try:
        tanks()
        rune()
        suits()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
