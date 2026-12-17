"""A honey house with a comb gauge, and a copper pot with four visible fill heights."""
import build as b
from filling import COMMON, ITEMS, FOLDER, plate, liquid
from industrial_fluids import ACCENTS
from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL


def hive(full):
    b._made[0] = 157000
    parts = plate("Base", 26, 0, 3, GRAPHITE)
    parts += plate("Tray", 28, 3, 5, BRASS)
    for i in range(3):
        y = 5 + 6 * i
        parts += plate("Frame" + str(i), 22, y, y + 5, IVORY if i != 1 else COPPER)
        parts += plate("Band" + str(i), 24, y + 5, y + 6, GRAPHITE)
    parts += plate("Eaves", 28, 23, 25, BRASS)
    for i in range(3):
        parts += plate("Roof" + str(i), 26 - 6 * i, 25 + 2 * i, 27 + 2 * i, COBALT)
    parts += plate("Crown", 8, 31, 32, COPPER)
    for i in range(4):
        tag = f"Face{i}"
        parts.append(Node(tag, rot=quat("y", 90 * i), children=[
            Box(tag + "Slit", (0, 7.5, 11.5), size=(10, 3, 1), paint=b.metal(GRAPHITE)),
            Box(tag + "Shelf", (0, 5.5, 13.5), size=(12, 1, 5), paint=b.metal(COPPER)),
            Box(tag + "Latch", (0, 13.5, 11.5), size=(6, 3, 1), paint=b.metal(BRASS)),
            Box(tag + "Window", (0, 19.5, 11.5), size=(10, 3, 1), paint=b.metal(GRAPHITE)),
            Box(tag + "Honey", (0, 19.5, 12.5), size=(8, 2, 1),
                paint=b.metal(BRASS, 4) if full else b.metal(STEEL, 1)),
        ]))
    return parts


def kettle(fluid, level):
    b._made[0] = 158000
    parts = []
    for i in range(4):
        parts.append(Node(f"Corner{i}", rot=quat("y", 90 * i), children=[
            Box(f"Foot{i}", (7, 2, 7), size=(5, 4, 5), paint=b.metal(GRAPHITE)),
            Box(f"Lug{i}", (0, 15, 13.5), size=(6, 5, 1), paint=b.metal(BRASS)),
            Box(f"Tap{i}", (0, 15, 15), size=(4, 3, 2), paint=b.metal(GRAPHITE)),
        ]))
    parts += plate("Base", 24, 4, 7, GRAPHITE)
    parts += plate("Band", 26, 7, 10, BRASS, hole=20)
    parts += plate("Bowl", 26, 10, 20, COPPER, hole=20)
    parts += plate("Lip", 28, 20, 22, GRAPHITE, hole=20)
    parts += plate("Trim", 28, 22, 23, BRASS, hole=20)
    if level:
        parts.append(Box("Liquid", (0, 7 + level * 3 - .5, 0), size=(20, 1, 20),
                         paint={"*": b.plain(TEAL), "top": liquid(fluid, 0)}))
    return parts


def vessel(apiary):
    name = "Apiary" if apiary else "Cauldron"
    key = "Kinetic_" + name
    base = f"{FOLDER}/{name}"
    states = {}

    def mesh(state="", fluid="", level=0):
        path = base + ("_" + state if state else "")
        model = Model(hive(bool(state)) if apiary else kettle(fluid, level))
        model.pack()
        b.write_report(key + state, model, px.KINETIC + ACCENTS)
        shape = (base if apiary else base + ("_" + str(level) if level else "")) + ".blockymodel"
        if not state or fluid == "Water":
            b.write_small_json(COMMON / shape, model.to_json())
        save_png(model.texture, COMMON / (path + ".png"))
        data = {"CustomModel": shape, "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}]}
        if fluid == "Lava":
            data["Light"] = {"Color": ("#421", "#732", "#a43", "#e64")[level - 1]}
        if state:
            states[state] = data
        return model, data

    model, empty = mesh()
    if apiary:
        mesh("Ready")
        inputs = [("Deco_Hive", 1), ("Ingredient_Fibre", 4), ("Ingredient_Bar_Copper", 2)]
        boxes = [((-12, 0, -12), (12, 23, 12)), ((-14, 23, -14), (14, 27, 14)), ((-10, 27, -10), (10, 32, 10))]
    else:
        for level in range(1, 5):
            for fluid in ("Water", "Lava", "Chocolate", "Honey", "Other"):
                mesh(fluid + str(level), fluid, level)
        inputs = [("Ingredient_Bar_Iron", 3), ("Ingredient_Bar_Copper", 2)]
        boxes = [((-12, 0, -12), (12, 7, 12)), ((-14, 7, -14), (14, 23, 14))]
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json(boxes))
    item = {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Logistics"], "Tags": {"Infinite": ["FluidPort"]},
        "Icon": f"Icons/ItemsGenerated/{key}.png",
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, model, miniature=True),
        "Recipe": {
            "Input": [{"ItemId": material, "Quantity": count} for material, count in inputs],
            "OutputQuantity": 1,
            "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
        },
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **empty, "HitboxType": key,
            "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#B87333",
            "Gathering": {"Breaking": {"GatherType": "Benches"}},
            "BlockEntity": {"Components": {"KineticGardenVessel": {"Apiary": apiary}}},
            "InteractionHint": "kinetic.interactionHints.tank",
            "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticTankUse"}]}},
            "State": {"Definitions": states},
        },
    }
    save_png(b.render_icon(model, yaw=-36, pitch=29), COMMON / item["Icon"])
    write_json(ITEMS / f"Items/Infinite/{key}.json", item)


@b.painter
def amber(face, w, h, seed):
    x, y = px.grid(w, h)
    m = (x + (y // 6 % 2) * 4) % 8
    n = y % 6
    edge = (x < 2) | (y < 2) | (x >= w - 2) | (y >= h - 2)
    seam = (m == 0) | ((n == 0) & (m > 1) & (m < 7)) | ((n == 1) & ((m == 1) | (m == 7)))
    light = ((x + y) % 19 < 3) & ~edge
    img = px.image(BRASS, 2 + px.tiles(x, y, seed, 3, 2, .7) + light - seam)
    img[edge, :3] = COPPER(2)
    img[(y == 0) | (x == 0), :3] = BRASS(4)
    img[(y == h - 1) | (x == w - 1), :3] = COPPER(1)
    img[px.hash2(x, y, seed + 17) > .88, :3] = BRASS(3)
    return img


def honey_block():
    b._made[0] = 159000
    key = "Kinetic_Honey_Block"
    path = FOLDER + "/Honey_Block"
    model = Model([Box("Comb", (0, 16, 0), size=(32, 32, 32), paint=amber())])
    model.pack()
    b.write_report(key, model, px.KINETIC)
    b.write_small_json(COMMON / (path + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / (path + ".png"))
    icon = "Icons/ItemsGenerated/" + key + ".png"
    save_png(b.render_icon(model, yaw=-36, pitch=29), COMMON / icon)
    write_json(ITEMS / f"Block/Hitboxes/Infinite/{key}.json", hitbox_json([((-16, 0, -16), (16, 32, 16))]))
    write_json(ITEMS / f"Items/Infinite/{key}.json", {
        "TranslationProperties": {k: f"kinetic.items.{key}.{k.lower()}" for k in ("Name", "Description")},
        "Categories": ["Infinite.Materials"], "Icon": icon,
        "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -12]},
        "PlayerAnimationsId": "Block", **b.held_item(b.KINETIC, key, model, miniature=True),
        "BlockType": {
            "Material": "Solid", "DrawType": "Model", "Opacity": "Solid",
            "CustomModel": path + ".blockymodel", "CustomModelTexture": [{"Texture": path + ".png", "Weight": 1}],
            "HitboxType": key, "BlockSoundSetId": "Wood", "BlockParticleSetId": "Wood", "ParticleColor": "#D4AF37",
            "Gathering": {"Breaking": {"GatherType": "SoftBlocks"}},
        },
    })


def build_garden_vessels():
    seed = b._made[0]
    try:
        vessel(True)
        vessel(False)
        honey_block()
    finally:
        b._made[0] = seed


if __name__ == "__main__":
    build_garden_vessels()
