"""Kinetic diving gear. The same twin cylinders clip into a filling stand or a chest harness."""

import build as b
from infinite_art.model import Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from steam_devices import identify
from workshop_kit import BLOCKS, COMMON, ITEMS, RECIPES, ROOT, enamel, item, part, shell, vent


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
            "BlockEntity": {"Components": {"KineticBacktank": {}, "InfiniteKinetic": {"Shape": "Face", "Impact": 4}}},
        }
        write_json(ITEMS / f"{key}.json", data)


def build():
    seed = b._made[0]
    try:
        tanks()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build()
