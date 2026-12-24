"""Survey instruments, charged weapons and late-game hand tools. Run with python tools/art/field_instruments.py."""

import build as b
import equipment as gear
import mining
from infinite_art.model import Box, Node, Model, quat, save_png, write_json
from infinite_art.pixel import AMBER, COPPER, DEEP_TEAL, EMERALD, FRAME, PEARL, TEAL, VIOLET
from steam_devices import identify

SCANNERS = {
    "Crystal_Resonator": (VIOLET, "Rune_Crystal"),
    "Silver_Resonator": (PEARL, "Ingot_Electrum"),
    "Deep_Resonator": (COPPER, "Ingot_Carbide"),
    "Oil_Resonator": (AMBER, "Carbon_Dust"),
    "Node_Resonator": (EMERALD, "Prospector_Module"),
}
PARTS = {
    "Pulse_Railgun": [("Superconductor", 4), ("Power_Pack", 2), ("Phase_Processor", 1), ("Ingot_Starsteel", 4)],
    "Storm_Mace": [("Field_Winding", 4), ("Power_Pack", 1), ("Ingot_Arc_Alloy", 4), ("Ingot_Carbide", 2)],
    "Starsteel_Pickaxe": [("Carbon_Lattice", 2), ("Phase_Crystal", 1), ("Ingot_Starsteel", 3)],
    "Starsteel_Axe": [("Carbon_Lattice", 2), ("Phase_Crystal", 1), ("Ingot_Starsteel", 3), ("Servo_Joint", 1)],
    "Weed_Killer": [("Carbon_Dust", 1), ("Tool_Fertilizer", 1), ("Ingot_Steel", 1)],
}
POWER = {*SCANNERS, "Pulse_Railgun", "Storm_Mace"}
SWINGS = {
    "Starsteel_Pickaxe": ("Pickaxe", "Mine", "SFX_Pickaxe_T1_Swing_Down_Local", .15),
    "Starsteel_Axe": ("Hatchet", "Chop", "SFX_Hatchet_T1_Swing_RL_Local", .30),
}


def survey(ramp, level):
    model = mining.prospector()
    for part, _, _ in list(model._walk()):
        if part.name in ("Winding", "Return", "Shell", "Ferrule", "Switch"):
            part.paint = b.metal(ramp, 2)
        if part.name == "Prospector":
            for side in (-1, 1):
                part.children.append(gear.meter((11, side * 5.2, side * 4), 0 if side == 1 else 180, level))
    return identify(model)


def mounted(name, parts):
    body = Node(name, (0, -22, 0), (-.5, -.5, .5, .5), children=parts)
    hand = Node("Origin_Item", (0, -30.41, 7.78), (-.383, 0, 0, .924), children=[body])
    joint = Node("Origin_Projectile", (0, 49, 16), (.383, 0, 0, .924), children=[hand])
    return identify(Model([Node("R-Attachment", (0, 13, 0), children=[joint])], fmt="character"))


def instrument(name, level):
    if name in SCANNERS:
        return survey(SCANNERS[name][0], level)
    metal, rim, grip = b.metal(PEARL), b.metal(DEEP_TEAL), b.metal(FRAME)
    trim = b.metal(EMERALD if name == "Weed_Killer" else VIOLET, 2)
    parts = [Box("Handle", (0, 0, 0), size=(17, 4, 4), paint=grip),
             Box("Foot", (-9, 0, 0), size=(3, 5, 5), paint=rim)]
    parts += [Box("Knurl", (x, 0, 0), size=(1, 5, 5), paint=b.metal(COPPER if x == 6 else FRAME, 3))
              for x in (-6, -3, 0, 3, 6)]
    if name == "Pulse_Railgun":
        parts += [Box("Stock", (6, -8, 0), size=(13, 23, 7), paint=rim),
                  Box("Cheek", (6, -19, 0), size=(15, 3, 8), paint=grip),
                  Box("Core", (11, 13, 0), size=(4, 36, 4), paint=trim, shading="fullbright"),
                  Box("Housing", (11, 0, 0), size=(13, 18, 10), paint=metal),
                  Box("Sight", (19, 0, 0), size=(4, 10, 4), paint=rim)]
        for side in (-1, 1):
            parts += [Box("Rail", (11, 22, side * 3), size=(8, 31, 3), paint=rim),
                      Box("Prong", (11, 36, side * 3), size=(9, 4, 4), paint=b.metal(COPPER)),
                      gear.meter((11, 0, side * 5.5), 0 if side == 1 else 180, level)]
        for i in range(4):
            parts += [Box("Rib", (11, 12 + i * 5, 0), size=(10, 2, 10), paint=grip)]
    elif name == "Weed_Killer":
        parts += [Box("Tank", (7, 0, 0), size=(13, 9, 9), paint=trim),
                  Box("Label", (7, 0, 0), size=(6, 10, 10), paint=metal),
                  Box("Shoulder", (14, 0, 0), size=(4, 7, 7), paint=rim),
                  Box("Spout", (17, 3, 0), size=(4, 11, 4), paint=grip),
                  Box("Mist", (17, 9, 0), size=(6, 3, 6), paint=b.metal(AMBER))]
    else:
        parts += [Box("Haft", (18, 0, 0), size=(20, 4, 4), paint=rim),
                  Box("Pommel", (28, 0, 0), size=(6, 6, 6), paint=trim),
                  Box("Inlay", (17, 0, 0), size=(17, 2, 5), paint=trim, shading="fullbright")]
        if name == "Storm_Mace":
            parts += [Box("Capacitor", (29, 0, 0), size=(12, 19, 12), paint=rim)]
            for side in (-1, 1):
                parts += [Box("Hammer", (29, side * 10, 0), size=(15, 6, 15), paint=metal),
                          Box("Contact", (29, side * 13, 0), size=(12, 2, 12), paint=b.metal(COPPER)),
                          gear.meter((29, 0, side * 6.5), 0 if side == 1 else 180, level)]
        else:
            parts += [Box("Socket", (28, 0, 0), size=(8, 9, 7), paint=grip)]
            for side in (-1, 1):
                if name == "Starsteel_Axe" and side == 1:
                    parts += [Box("Cheek", (26, 8, 0), size=(13, 9, 5), paint=metal),
                              Box("Edge", (25, 14, 0), size=(18, 5, 3), paint=trim, rot=quat("z", 8)),
                              Box("Blade", (25, 17, 0), size=(20, 2, 1), paint=metal, rot=quat("z", 8))]
                else:
                    parts += [Box("Arm", (28, side * 8, 0), size=(6, 10, 5), paint=metal),
                              Box("Bevel", (26, side * 15, 0), size=(4, 8, 4), paint=trim, rot=quat("z", side * 33)),
                              Box("Tip", (22, side * 19, 0), size=(3, 6, 2), paint=metal, rot=quat("z", side * 53))]
    return mounted(name, parts)


def generate():
    for name, (_, focus) in SCANNERS.items():
        PARTS[name] = [("Prospector", 1), ("Cell_Cartridge", 1), ("Field_Winding", 1), (focus, 1)]
    for name, recipe in PARTS.items():
        key = "Circuitry_" + name
        mesh = None
        for level, suffix in enumerate(gear.LEVELS if name in POWER else [""]):
            actions = ["Secondary"] if name in SCANNERS or name == "Weed_Killer" else ["Primary"]
            if name in ("Starsteel_Pickaxe", "Pulse_Railgun"):
                actions += ["Secondary"]
            interactions = {}
            for action in actions:
                events = [{"Type": "Circuitry_Prospect" if name in SCANNERS else "CircuitryFieldTool"}]
                rail = action == "Primary" and name == "Pulse_Railgun"
                if rail:
                    events[0]["Next"] = {"Type": "CircuitryToolHold", "AllowIndefiniteHold": True,
                                         "DisplayProgress": False, "CancelOnOtherClick": True,
                                         "OnItemChangeBehavior": "Ignore", "Next": {"0": {"Type": "Simple"}}}
                elif action == "Primary" and name in SWINGS:
                    # Keep the actual cut on the server. The client starts the matching swing
                    # immediately, then the head contacts the target after the short wind-up.
                    _, clip, sound, recovery = SWINGS[name]
                    events.insert(0, {"Type": "Simple", "RunTime": .1, "Effects": {
                        "ItemAnimationId": clip, "WorldSoundEventId": "SFX_Tool_T1_Swing",
                        "LocalSoundEventId": sound}})
                    events.append({"Type": "Simple", "RunTime": recovery})
                elif action == "Primary":
                    events.append({"Type": "Simple", "RunTime": .25})
                interactions[action] = {"RequireNewClick": rail or action != "Primary", "Interactions": events}
            data = {
                "TranslationProperties": {k: f"circuitry.items.{key}.{k.lower()}" for k in ("Name", "Description")},
                "Icon": f"Icons/ItemsGenerated/{key}{suffix}.png",
                "IconProperties": {"Scale": .64, "Rotation": [22.5, 45, 22.5], "Translation": [0, -4]},
                "Model": f"Items/Infinite/Circuitry/{name}_Held.blockymodel",
                "Texture": f"Items/Infinite/Circuitry/{name}{suffix}_Held.png",
                "MaxStack": 20 if name == "Weed_Killer" else 1,
                "PlayerAnimationsId": SWINGS[name][0] if name in SWINGS else "Item",
                "Interactions": interactions,
            }
            if level:
                data["Variant"] = True
            else:
                data["Categories"] = ["Infinite.Tools"]
                data["Recipe"] = {
                    "Input": [{"ItemId": part if part.startswith("Tool_") else "Circuitry_" + part, "Quantity": n}
                              for part, n in recipe],
                    "OutputQuantity": 4 if name == "Weed_Killer" else 1,
                    "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}],
                }
            model = instrument(name, level)
            model.pack()
            assert len(list(model._walk())) <= 255
            if mesh is None:
                mesh = model.to_json()
                b.write_small_json(gear.COMMON / data["Model"], mesh)
            assert model.to_json() == mesh
            save_png(model.texture, gear.COMMON / data["Texture"])
            save_png(b.render_icon(model, yaw=-76, pitch=4, margin=.05,
                                   model_rotation=b.tilt("x", -40)), gear.COMMON / data["Icon"])
            write_json(gear.ITEMS / f"{key}{suffix}.json", data)


if __name__ == "__main__":
    generate()
