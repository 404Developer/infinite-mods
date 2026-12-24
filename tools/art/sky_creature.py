"""An enamel flower and an incubating seed whose rings light as water enters."""
import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, EMERALD, FRAME, PEARL, VIOLET

ROOT = b.CIRCUITRY
DIR = "Blocks/Infinite/Circuitry/Sky/"
EGG = "Circuitry_Sky_Cocoon"
FLOWER = "Circuitry_Gilded_Blossom"


def part(name, pos, size, colour, light=2):
    return Box(name, pos, size=size, paint=b.shell(colour, light))


def flower():
    parts = [
        part("Stem", (0, 8, 0), (2, 16, 2), DEEP_TEAL),
        part("Grip", (0, 4, 0), (4, 4, 4), AMBER),
        part("LeafA", (-3, 7, 0), (4, 2, 2), EMERALD),
        part("LeafTipA", (-6, 9, 0), (4, 2, 2), DEEP_TEAL),
        part("LeafB", (3, 8, 0), (4, 2, 2), DEEP_TEAL),
        part("LeafTipB", (6, 10, 0), (4, 2, 2), EMERALD),
        part("Disk", (0, 20, 0), (8, 8, 5), AMBER),
        part("Jewel", (0, 20, 0), (6, 6, 7), EMERALD),
        part("Pollen", (0, 20, 0), (2, 2, 9), PEARL, 3),
    ]
    for index, (x, y, w, h) in enumerate(((0, 7, 6, 6), (0, -7, 6, 6), (-7, 0, 6, 6), (7, 0, 6, 6),
                                         (-6, 6, 4, 4), (-6, -6, 4, 4), (6, 6, 4, 4), (6, -6, 4, 4))):
        parts.append(part("Petal" + str(index), (x, 20 + y, 0), (w, h, 4), AMBER, 3 if index < 4 else 2))
    return Model(parts)


def cocoon(stage):
    parts = [part("Stand", (0, 2, 0), (20, 4, 20), FRAME),
             part("Neck", (0, 5, 0), (14, 2, 14), AMBER),
             part("Lid", (0, 26, 0), (10, 4, 10), DEEP_TEAL),
             part("Cap", (0, 29, 0), (6, 2, 6), AMBER),
             part("Bud", (0, 31, 0), (4, 2, 4), PEARL if stage == 4 else VIOLET)]
    for i, width in enumerate((18, 22, 20, 16)):
        y = 6 + i * 4
        parts += [part("Pod" + str(i), (0, y + 1, 0), (width, 2, width), DEEP_TEAL),
                  part("Band" + str(i), (0, y + 3, 0), (width + 2, 2, width + 2),
                       EMERALD if stage > i else FRAME, 3 if stage > i else 1)]
    parts.append(part("Collar", (0, 23, 0), (14, 2, 14), AMBER))
    for side in (-1, 1):
        parts += [part("Latch" + str(side), (0, 14, side * 12.5), (6, 8, 1), AMBER),
                  part("Inlay" + str(side), (0, 14, side * 13.5), (4, 4, 1), PEARL if stage else VIOLET)]
    return Model(parts)


def held(name, model, tool):
    path = "Icons/ItemsGenerated/" + name + ".png"
    save_png(b.render_icon(model, yaw=-18 if tool else -30, pitch=18 if tool else 32), ROOT / "Common" / path)
    return {
        **b.held_item(ROOT, name, model),
        "TranslationProperties": {key: f"circuitry.items.{name}.{key.lower()}" for key in ("Name", "Description")},
        "Categories": ["Infinite.Tools" if tool else "Infinite.Machines"], "Icon": path,
        "PlayerAnimationsId": "Item" if tool else "Block", "MaxStack": 16,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -10]},
    }


def build():
    saved = b._made[0]
    try:
        b._made[0] = 37800
        bloom = flower()
        bloom.pack()
        b.write_report(FLOWER, bloom, px.CIRCUITRY)
        tool = held(FLOWER, bloom, True)
        tool["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryBlossomUse"}]}}
        write_json(ROOT / f"Server/Item/Items/Infinite/{FLOWER}.json", tool)
        stages = {}
        for stage in range(5):
            b._made[0] = 38200
            model = cocoon(stage)
            model.pack()
            name = "Cocoon_" + str(stage)
            b.write_report(name, model, px.CIRCUITRY)
            model.save(ROOT / "Common" / DIR / (name + ".blockymodel"), ROOT / "Common" / DIR / (name + ".png"))
            stages["Stage" + str(stage)] = {"CustomModel": DIR + name + ".blockymodel",
                "CustomModelTexture": [{"Texture": DIR + name + ".png", "Weight": 1}]}
        write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{EGG}.json",
                   hitbox_json([((-12, 0, -12), (12, 28, 12)), ((-4, 28, -4), (4, 32, 4))]))
        data = held(EGG, model, False)
        data["BlockType"] = {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#217D78",
            "HitboxType": EGG, "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"CircuitrySkyCocoon": {}}},
            "InteractionHint": "circuitry.interactionHints.cocoon",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryCocoonUse"}]}},
            **stages.pop("Stage0"), "State": {"Definitions": stages},
        }
        write_json(ROOT / f"Server/Item/Items/Infinite/{EGG}.json", data)
        write_json(ROOT / "Server/Entity/MovementConfig/Circuitry_Sky_Mount.json", {"Parent": "Mount", "Fly": "Forced"})
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build()
