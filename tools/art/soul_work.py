"""Soul equipment, eight-stage crop, cage and a 32-cell archive with a cross-shaped crown."""

import json
import build as b
import arcane_devices as devices
import steam_devices as steam
from infinite_art import shapes as sh
from infinite_art.model import Box, Node, Model, hitbox_json, quat, save_png, write_json
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET

BASE = b.CIRCUITRY
COMMON = BASE / "Common"
ITEMS = BASE / "Server/Item/Items/Infinite"
PAGES = COMMON / "UI/Custom/Pages/Infinite"
CAULDRON, INFUSER, BEACON = "Soul_Crucible", "Rune_Infuser", "Brood_Beacon"
BLOOM, CAGE, VAULT = "Soul_Bloom", "Cage_Frame", "Grand_Archive"
CONTAINER, RESULT = "Mob_Container", "Unholy_Intelligence"
BOOK = "Rune_Book"
BLOCKS = {CAULDRON: "CRUCIBLE", INFUSER: "INFUSER", BEACON: "BEACON", BLOOM: "BLOOM"}
MATERIALS = {
    CAULDRON: [("Machine_Frame", 1), ("Rune_Crystal", 4), ("Ingot_Arc_Alloy", 3), ("Carbon_Sheet", 2)],
    INFUSER: [("Rune_Loom", 1), ("Rune_Crystal", 2), ("Field_Winding", 2), ("Processor", 1)],
    BEACON: [("Hatchery", 1), ("Rune_Crystal", 4), ("Mob_Container", 1), ("Phase_Processor", 1)],
    CAGE: [("Ingot_Steel", 2), ("Field_Winding", 1), ("Rune_Crystal", 1)],
    VAULT: [("Machine_Frame", 16), ("Ingot_Starsteel", 8), ("Quantum_Core", 1), ("Phase_Crystal", 4)],
    BLOOM: [("Ingredient_Fibre", 4), ("Rune_Crystal", 1), ("Tool_Fertilizer", 1)],
    CONTAINER: [("Carbon_Fibre", 2), ("Rune_Crystal", 2), ("Ingot_Mirror_Alloy", 1)],
    BOOK: [("Ingredient_Fibre", 4), ("Carbon_Sheet", 1), ("Rune_Crystal", 1)],
}


def alloy(name, pos, size, color, angle=0, glow=False):
    return Box(name, pos, size=size, rot=quat("y", angle), paint=b.metal(color, 2),
               shading="fullbright" if glow else "standard")


def emit(name, model):
    model = steam.identify(model)
    model.pack()
    assert len(list(model._walk())) <= 143
    b.write_small_json(COMMON / steam.BASE / (name + ".blockymodel"), model.to_json())
    save_png(model.texture, COMMON / steam.BASE / (name + ".png"))
    return model


def lantern(live=False):
    parts = [
        alloy("Foot", (0, 2, 0), (13, 4, 13), DEEP_TEAL),
        alloy("Glass", (0, 11, 0), (9, 15, 9), VIOLET if live else TEAL, glow=live),
        alloy("Stopper", (0, 19, 0), (13, 3, 13), COPPER if live else PEARL),
        alloy("Plug", (0, 22, 0), (7, 3, 7), AMBER),
    ]
    for a in range(0, 360, 90):
        parts.append(alloy("Post", sh.turned((5, 11, 5), a), (2, 14, 2), DEEP_TEAL, a))
        if live:
            parts.append(alloy("Flare", sh.turned((0, 11, 6), a), (4, 4, 2), AMBER, a, True))
    return parts


def flower(stage):
    h = 3 + stage * 3
    parts = [alloy("Stem", (0, h / 2, 0), (2, h, 2), DEEP_TEAL)]
    for i in range(stage + 1):
        a = 45 + i * 135
        size = 4 + (i % 3) * 2
        parts.append(alloy("Leaf", sh.turned((0, 2 + i * 2, size / 2), a), (4, 1, size), EMERALD, a))
    if stage > 2:
        for i in range(6):
            a = i * 60
            r = stage - 2
            parts.append(alloy("Petal", sh.turned((0, h, r), a), (r, 4, r + 1),
                               VIOLET if i % 2 else TEAL, a, stage == 7))
        parts.append(alloy("Heart", (0, h + 2, 0), (5, 4, 5), AMBER if stage == 7 else VIOLET, glow=stage == 7))
    return Model(parts)


def cage():
    parts = []
    for a in range(0, 360, 90):
        for y in (1.5, 30.5):
            parts.append(alloy("Brace", sh.turned((0, y, 14), a), (26, 3, 4), DEEP_TEAL, a))
            parts.append(alloy("Clasp", sh.turned((13, y, 13), a), (6, 3, 6), COPPER, a))
        for x in (-13, -7, 0, 7):
            parts.append(alloy("Rib", sh.turned((x, 16, 13), a), (2, 26, 2), FRAME, a))
        parts.append(alloy("Thread", sh.turned((0, 16, 14), a), (26, 2, 1), VIOLET, a, True))
    return Model(parts)


def vault(on):
    # The sampling plate sits two blocks above the controller, at the centre of the crown.
    lamp = EMERALD if on else VIOLET
    parts = [alloy("Plinth", (0, -60, 0), (94, 8, 94), FRAME),
             alloy("Toe", (0, -54, 0), (89, 4, 89), COPPER),
             alloy("Body", (0, -14, 0), (84, 78, 84), DEEP_TEAL),
             alloy("Shoulder", (0, 27, 0), (94, 8, 94), PEARL),
             alloy("Lip", (0, 31, 0), (90, 2, 90), FRAME),
             alloy("Lens", (0, 46, 0), (30, 28, 30), DEEP_TEAL),
             alloy("Target", (0, 61, 0), (32, 4, 32), AMBER),
             alloy("Plate", (0, 62.5, 0), (26, 2, 26), FRAME)]
    for a in range(0, 360, 90):
        wall = [alloy("Tower", (39, -14, 39), (14, 82, 14), PEARL),
                alloy("Light", (39, -14, 47), (6, 68, 2), lamp, glow=on),
                alloy("Gate", (0, -13, 42), (62, 72, 4), FRAME),
                alloy("Cap", (0, 35, 31), (30, 6, 30), COPPER),
                alloy("Arm", (0, 44, 30), (26, 16, 30), VIOLET),
                alloy("Fin", (0, 55, 30), (30, 6, 30), PEARL),
                alloy("Latch", (0, 59, 32), (18, 4, 22), FRAME),
                alloy("Line", (0, 61, 32), (6, 2, 16), lamp, glow=on),
                alloy("Focus", (0, 63, 10), (16, 2, 4), EMERALD if on else AMBER, glow=on)]
        for y in (-37, -13, 11):
            for x in (-15, 15):
                wall.extend([alloy("Vault", (x, y, 44), (28, 22, 4), PEARL),
                             alloy("Seam", (x, y, 46), (20, 8, 2), DEEP_TEAL),
                             alloy("Bar", (x, y, 47), (12, 4, 2), EMERALD if on else AMBER, glow=on)])
        parts.append(Node("Panel", rot=quat("y", a), children=wall))
    return Model(parts, density=.5)


def worker(name, on):
    parts = devices.console(devices.LOOM, 12, on)
    glow = VIOLET if on else DEEP_TEAL
    if name == CAULDRON:
        for low, high, outer, inner, color in ((12, 15, 18, 10, FRAME), (15, 18, 22, 14, PEARL),
                                                (18, 23, 26, 20, DEEP_TEAL), (23, 25, 28, 21, COPPER)):
            parts += sh.slab("Bowl", sh.square_ring(outer, inner, (2, 1)), low, high, b.metal(color))
        parts += sh.slab("Mist", sh.disc(20), 19, 21, b.metal(glow))
        for i in range(5):
            a = i * 72
            parts.append(alloy("Soul", sh.turned((0, 23 + (i * 5) % 7, 6), a), (3, 4, 3), EMERALD, a, on))
    elif name == BEACON:
        parts += [alloy("Stalk", (0, 19, 0), (6, 14, 6), DEEP_TEAL),
                  alloy("Light", (0, 26, 0), (9, 10, 9), glow, 45, on)]
        for a in range(0, 360, 90):
            parts.append(alloy("Corner", sh.turned((10, 21, 10), a), (4, 17, 4), PEARL, a))
            parts.append(alloy("Bridge", sh.turned((0, 28, 10), a), (19, 4, 4), COPPER, a))
    else:
        for a in (0, 180):
            parts += [alloy("Stand", sh.turned((11, 20, 0), a), (4, 16, 19), PEARL, a),
                      alloy("Coil", sh.turned((8, 20, 0), a), (3, 12, 14), COPPER, a)]
            for y in range(16, 27, 4):
                parts.append(alloy("Pole", sh.turned((6, y, 0), a), (2, 2, 10), glow, a, on))
        parts += [alloy("Gem", (0, 22, 0), (7, 10, 7), EMERALD, 45, on),
                  alloy("Cap", (0, 28, 0), (4, 2, 4), AMBER, 45)]
    return Model(parts)


def data_for(name, source):
    data = json.loads((ITEMS / f"Circuitry_{source}.json").read_bytes())
    key = "Circuitry_" + name
    data["TranslationProperties"] = {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")}
    data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    if name in MATERIALS:
        data["Recipe"]["OutputQuantity"] = {CAGE: 8, BLOOM: 2}.get(name, 1)
        data["Recipe"]["Input"] = [{"ItemId": k if k.startswith(("Ingredient_", "Tool_")) else "Circuitry_" + k,
                                    "Quantity": n} for k, n in MATERIALS[name]]
    else:
        data.pop("Recipe", None)
    return data


def publish(name, model, data):
    key = "Circuitry_" + name
    data.update(b.held_item(BASE, key, model, miniature=name == VAULT, center_height=name == VAULT))
    save_png(b.render_icon(model, yaw=-38, pitch=27, margin=.05), COMMON / data["Icon"])
    write_json(ITEMS / f"{key}.json", data)


def archive_crown(data, key):
    # The engine reserves a rectangular volume for native fillers. Fit the five
    # cells above the body individually so cables can pass through the corners.
    name = key + "_Crown"
    hidden = {"CustomModel": "Blocks/Infinite/Circuitry/Built_Part.blockymodel",
              "CustomModelTexture": [{"Texture": "Blocks/Infinite/Circuitry/Built_Part.png", "Weight": 1}]}
    crown = {"Variant": True, "Icon": data["Icon"], "TranslationProperties": data["TranslationProperties"],
             "PlayerAnimationsId": "Block",
             "BlockType": {"Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", **hidden,
                           "BlockEntity": {"Components": {"InfinitePart": {"Integral": True}}},
                           "State": {"Definitions": {"Built": hidden}},
                           "InteractionHint": "circuitry.interactionHints.machine",
                           "Interactions": {"Use": {"RequireNewClick": True, "Interactions": [
                               {"Type": "OpenCustomUI", "Page": {"Id": key}}]}}}}
    write_json(ITEMS / f"{name}.json", crown)
    return {"Key": {"C": name}, "Layers": [["   ", " * ", "   "], [" C ", "CCC", " C "]]}


def block(name):
    data = data_for(name, "Rune_Loom")
    key = "Circuitry_" + name
    block = data["BlockType"]
    blocks = {"CircuitrySouls": {"Kind": BLOCKS[name]}} if name in BLOCKS else {}
    definitions = {}
    hit = [((-15, 0, -15), (15, 12, 15)), ((-13, 12, -13), (13, 29, 13))]
    action = {"Type": "OpenCustomUI", "Page": {"Id": "CircuitrySouls"}}
    if name == BLOOM:
        model = emit(name, flower(0))
        for i in range(1, 8):
            label = name + f"_{i}"
            stage = emit(label, flower(i))
            definitions[f"Stage{i}"] = steam.look(label)
            if i == 7:
                definitions[f"Stage{i}"]["Light"] = {"Color": "#315"}
        model = stage
        hit = [((-6, 0, -6), (6, 15, 6))]
        action = {"Type": "CircuitryPickBloom"}
        data["Categories"] = ["Infinite.Materials"]
        data["MaxStack"] = 64
        data.pop("Tags", None)
        block["Material"] = "Empty"
        block["BlockSoundSetId"] = "Grass"
        block["InteractionHint"] = "circuitry.interactionHints.bloom"
    elif name == CAGE:
        model = emit(name, cage())
        hit = [((-16, 0, -16), (16, 32, 16))]
        action = None
        data["MaxStack"] = 64
        data.pop("Tags", None)
    else:
        def factory(active):
            if name != VAULT:
                return worker(name, active)
            # Keep the metal grain fixed while the indicators switch. Leave later
            # painters at the same point in the shared sequence as before.
            previous = b._made[0]
            b._made[0] = 63400
            try:
                return vault(active)
            finally:
                b._made[0] += previous - 63400
        model = emit(name, factory(False))
        active = emit(name + "_On", factory(True))
        definitions["Working"] = {**steam.look(name + "_On"), "Light": {"Color": "#315"}}
        if name != BEACON:
            blocks["InfiniteSides"] = {"Energy": dict.fromkeys(("Down", "Up", "North", "South", "West", "East"), "Import")}
        if name == VAULT:
            for label, mesh in ((name, model), (name + "_On", active)):
                b.write_report(label, mesh, b.px.CIRCUITRY + (TEAL, COPPER))
            blocks["InfiniteSides"]["Energy"]["Down"] = "Export"
            blocks["CircuitryArcane"] = {"Kind": "VAULT"}
            action = {"Type": "OpenCustomUI", "Page": {"Id": key}}
            blocks["InfiniteAssembly"] = archive_crown(data, key)
            definitions["Built"] = steam.look(name)
            hit = [((-48, -64, -48), (48, 32, 48))]
    if action:
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [action]}}
    else:
        block.pop("Interactions", None)
        block.pop("InteractionHint", None)
    if blocks:
        block["BlockEntity"] = {"Components": blocks}
    else:
        block.pop("BlockEntity", None)
    if definitions:
        block["State"] = {"Definitions": definitions}
    else:
        block.pop("State", None)
    block.update(steam.look(name), HitboxType=key, InteractionHitboxType=key)
    write_json(BASE / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(hit))
    publish(name, model, data)


def book():
    covers = [
        alloy("Pages", (0, 11, 0), (15, 18, 5), PEARL),
        alloy("Spine", (-8, 11, 0), (3, 20, 8), DEEP_TEAL),
        alloy("Marker", (4, 2, 0), (2, 4, 6), VIOLET),
        alloy("Clasp", (8, 11, 0), (3, 4, 8), COPPER),
    ]
    for y in (4, 18):
        covers.append(alloy("Band", (-8, y, 0), (4, 2, 9), COPPER))
    for side in (-1, 1):
        covers += [
            alloy("Binding", (0, 11, 3 * side), (17, 20, 2), TEAL),
            alloy("Socket", (0, 11, 4 * side), (7, 8, 1), DEEP_TEAL),
            alloy("Gem", (0, 11, 5 * side), (4, 4, 2), VIOLET, glow=True),
        ]
        for y in (4, 18):
            covers.append(alloy("Gilding", (0, y, 4 * side), (11, 1, 1), AMBER))
        for y in (7, 15):
            covers.append(alloy("Pin", (0, y, 4 * side), (3, 2, 1), AMBER))
    data = data_for(BOOK, "Rune_Crystal")
    data["Categories"] = ["Infinite.Tools"]
    data["MaxStack"] = 1
    model = steam.identify(Model(covers))
    model.pack()
    publish(BOOK, model, data)


def generate():
    book()
    for name in (*BLOCKS, CAGE, VAULT):
        block(name)
    for name in (CONTAINER, RESULT):
        data = data_for(name, "Rune_Crystal")
        data["MaxStack"] = 16 if name == CONTAINER else 1
        model = steam.identify(Model(lantern(name == RESULT)))
        model.pack()
        if name == CONTAINER:
            data["Categories"] = ["Infinite.Tools"]
            data["Interactions"] = {"Secondary": {"RequireNewClick": True, "Interactions": [{"Type": "CircuitryCaptureMob"}]}}
        publish(name, model, data)
    page = (PAGES / "Circuitry_Rune_Loom.ui").read_text(encoding="utf-8")
    page = page.replace("arcane.loom.title", "soul.title").replace("infinite_art/instrument_screen.py", "soul_work.py")
    (PAGES / "Circuitry_Soul_Work.ui").write_text(page, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate()
