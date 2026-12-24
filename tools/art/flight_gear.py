"""Build only the lighter turbine packs, glider wings and sprint rig."""
import build as b
import equipment as gear
import powered_suit as suit
from infinite_art.model import Box, Node, quat, save_png, write_json
from infinite_art.pixel import COPPER, VIOLET, EMERALD, DEEP_TEAL

PULSE, VECTOR, ION, RUNNERS = ("Airframe_" + key for key in ("Pulse", "Vector", "Ion", "Runners"))


def pack(colors, trim, glider):
    colors.teal = b.metal(trim, 2)
    roots = suit.harness(colors)
    chest = roots[0].children
    if glider:
        # Keep the front meter. The wing mounts replace the rear access cover and side locks.
        chest[:] = [n for n in chest if n.name not in {"Readout", "Handle", "Baffle", "Lock", "Pin"}]
    for side in (-1, 1):
        # Two distinct swept fins and a brass mounting pin sit behind each turbine.
        if glider:
            chest.append(Node("Glide", (side * 19, 3, -26), rot=quat("z", -22 * side), children=[
                Box("Spar", (side * 10, 4, 0), size=(24, 3, 3), paint=colors.steel),
                Box("Panel", (side * 10, -1, 0), size=(20, 8, 2), paint=colors.teal),
                Box("Edge", (side * 9, -6, 0), size=(14, 3, 2), paint=colors.white),
                Box("Tip", (side * 21, 1, 0), size=(3, 8, 3), paint=colors.gold),
                colors.light("Beacon", (side * 21, 2, -2), (2, 4, 1), 1),
            ]))
        else:
            chest.append(Box("Shield", (side * 13, 0, -30), size=(8, 13, 2), paint=colors.teal))
    return roots


def runners(colors):
    colors.teal = b.metal(EMERALD, 2)
    roots = suit.greaves(colors)
    for node in roots:
        if node.name.endswith("-Calf"):
            node.children.append(Box("Flywheel", (0, 0, -9), size=(8, 14, 3), paint=colors.teal))
    return roots


def build_flight_gear():
    models = {
        PULSE: (lambda p: pack(p, COPPER, False), 146, 23),
        VECTOR: (lambda p: pack(p, DEEP_TEAL, True), 161, 19),
        ION: (lambda p: pack(p, VIOLET, True), 161, 19),
        RUNNERS: (runners, -29, 17),
    }
    suit.MODELS.update(models)
    suit.RECIPES.update({
        PULSE: [("Lift_Impeller", 1), ("Cell_Cartridge", 1), ("Carbon_Sheet", 2)],
        VECTOR: [("Lift_Impeller", 1), ("Cell_Cartridge", 1), ("Carbon_Lattice", 2), ("Servo_Joint", 2)],
        ION: [("Lift_Impeller", 2), ("Power_Pack", 2), ("Carbon_Lattice", 2), ("Quantum_Core", 1)],
        RUNNERS: [("Servo_Joint", 4), ("Ingot_Spring_Steel", 2), ("Ingot_Arc_Alloy", 2), ("Carbon_Sheet", 2)],
    })
    common = b.CIRCUITRY / "Common"
    for name, (_, yaw, pitch) in models.items():
        suit.ARMOR[name] = suit.ARMOR[suit.GREAVES if name == RUNNERS else suit.HARNESS]
        mesh = None
        for level, suffix in enumerate(gear.LEVELS):
            data = suit.item(name, suffix)
            model = suit.model_for(name, level)
            assert len(list(model._walk())) <= 143, name
            geometry = gear.item_mesh(model, data)
            if mesh is None:
                mesh = geometry
                b.write_small_json(common / data["Model"], mesh)
            assert geometry == mesh
            save_png(model.texture, common / data["Texture"])
            save_png(b.render_icon(model, yaw=yaw, pitch=pitch, margin=.045), common / data["Icon"])
            write_json(b.CIRCUITRY / f"Server/Item/Items/Infinite/Circuitry_{name}{suffix}.json", data)


if __name__ == "__main__":
    build_flight_gear()
