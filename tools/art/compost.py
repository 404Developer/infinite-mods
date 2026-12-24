"""Open compost hopper with a rising bed, eight-segment gauge and a ready sprout."""
import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import FRAME, DEEP_TEAL, EMERALD, AMBER, COPPER, PEARL

NAME = "Circuitry_Compost_Bin"
DIR = "Blocks/Infinite/Circuitry/Compost/"


@b.painter
def vent(face, w, h, seed):
    panel = px.fill(w, h, DEEP_TEAL, 2)
    px.border(panel, DEEP_TEAL, 0, 0, w - 1, h - 1, 3, 3, 0, 1)
    for y in range(3, h - 1, 4):
        px.rect(panel, FRAME, 0, 3, y, w - 4, y)
        px.rect(panel, DEEP_TEAL, 3, 3, y + 1, w - 4, y + 1)
    for x in (1, w - 2):
        px.put(panel, PEARL, 2, x, 1)
        px.put(panel, PEARL, 1, x, h - 2)
    return panel


@b.painter
def earth(face, w, h, seed, ripe):
    x, y = px.grid(w, h)
    grain = px.tiles(x, y, seed, tw=3, th=2, p=.64)
    image = px.image(COPPER, grain + (0 if ripe else 1))
    image[(x + 7 * y + grain) % 13 == 3, :3] = EMERALD(1 if ripe else 2)
    image[(3 * x + y + grain) % 17 == 0, :3] = AMBER(1)
    return image


def bin_model(stage):
    parts = [Box("Base", (0, 2, 0), size=(28, 4, 28), paint=b.metal(FRAME, 1))]
    skin = {"front": vent(), "back": vent(), "left": vent(), "right": vent(), "*": b.shell(DEEP_TEAL, 2)}
    for key, sign in (("A", -1), ("B", 1)):
        parts.append(Box("Wall" + key, (0, 15, 12 * sign), size=(22, 22, 2), paint=skin))
        parts.append(Box("Side" + key, (12 * sign, 15, 0), size=(2, 22, 22), paint=skin))
        for suffix, x in (("L", -1), ("R", 1)):
            parts.append(Box("Stay" + key + suffix, (13 * x, 15, 13 * sign), size=(4, 22, 4), paint=b.metal(FRAME)))
        parts.append(Box("Rim" + key, (0, 27.5, 13 * sign), size=(30, 3, 4), paint=b.metal(COPPER, 3)))
        parts.append(Box("Lip" + key, (13 * sign, 27.5, 0), size=(4, 3, 22), paint=b.metal(COPPER, 3)))
        parts.append(Box("Gauge" + key, (0, 15, 14 * sign), size=(8, 20, 2), paint=b.shell(FRAME, 1)))
        for i in range(8):
            tone = (EMERALD if stage == 8 else AMBER) if i < stage else DEEP_TEAL
            parts.append(Box(f"Mark{key}{i}", (0, 8 + 2 * i, 15.5 * sign), size=(4, 1, 1), paint=b.solid(tone, 3 if i < stage else 1)))
    if stage:
        h = 3 * min(stage, 7)
        parts.append(Box("Bed", (0, 4 + h / 2, 0), size=(22, h, 22), paint=earth(stage == 8)))
    if stage == 8:
        parts.append(Box("Stem", (0, 27.5, 0), size=(2, 5, 2), paint=b.solid(EMERALD, 1)))
        parts.append(Box("LeftLeaf", (-4, 29, 0), size=(6, 2, 4), paint=b.shell(EMERALD, 2)))
        parts.append(Box("RightLeaf", (4, 30, 0), size=(6, 2, 4), paint=b.shell(EMERALD, 3)))
    return Model(parts)


def build_compost():
    seed = b._made[0]
    try:
        root = b.CIRCUITRY
        states = {}
        for stage in range(9):
            b._made[0] = 36500
            model = bin_model(stage)
            model.pack()
            label = "Compost_" + str(stage)
            b.write_report(label, model, px.CIRCUITRY + (COPPER,))
            model.save(root / "Common" / DIR / (label + ".blockymodel"), root / "Common" / DIR / (label + ".png"))
            states["Stage" + str(stage)] = {"CustomModel": DIR + label + ".blockymodel",
                "CustomModelTexture": [{"Texture": DIR + label + ".png", "Weight": 1}]}
        icon = "Icons/ItemsGenerated/" + NAME + ".png"
        save_png(b.render_icon(model, yaw=-31, pitch=35), root / "Common" / icon)
        write_json(root / f"Server/Item/Block/Hitboxes/Infinite/{NAME}.json", hitbox_json([((-15, 0, -15), (15, 29, 15))]))
        data = {
            **b.held_item(root, NAME, model),
            "TranslationProperties": {key: f"circuitry.items.{NAME}.{key.lower()}" for key in ("Name", "Description")},
            "Categories": ["Infinite.Machines"], "Icon": icon, "PlayerAnimationsId": "Block",
            "IconProperties": {"Scale": .56, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
            "Recipe": {"Input": [{"ResourceTypeId": "Wood_Planks", "Quantity": 6},
                {"ItemId": "Ingredient_Bar_Copper", "Quantity": 2}, {"ItemId": "Ingredient_Fibre", "Quantity": 4}],
                "OutputQuantity": 1, "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
            "BlockType": {
                "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent",
                "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#368572",
                "HitboxType": NAME, "Gathering": {"Breaking": {"GatherType": "Benches"}},
                "BlockEntity": {"Components": {"CircuitryCompostBin": {}}},
                "InteractionHint": "circuitry.interactionHints.compost",
                "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryCompostUse"}]}},
                **states.pop("Stage0"), "State": {"Definitions": states},
            },
        }
        write_json(root / f"Server/Item/Items/Infinite/{NAME}.json", data)
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_compost()
