"""Compile interchangeable tread materials for each of the installed belt shapes."""
import build as b
from power_colours import WOOL, material
from infinite_art.model import save_png


def belts():
    start, surface = b._made[0], b.BELT_SURFACE
    try:
        b._made[0] = b.BELT_SEEDS + 10
        for name, make in b.BELT_MODELS.items():
            seed = b._made[0]
            b.BELT_SURFACE = surface
            reference = make()
            reference.pack()
            geometry = reference.to_json()
            following = b._made[0]

            def paint(block):
                states = block["State"]["Definitions"]
                for tint, code in WOOL.items():
                    b._made[0] = seed
                    b.BELT_SURFACE = material(tint, code)
                    model = make()
                    model.pack()
                    assert geometry == model.to_json(), (name, tint)
                    path = f"Blocks/Infinite/Kinetic/Colours/Belt_{name}_{tint}.png"
                    save_png(model.texture, b.KINETIC / "Common" / path)
                    key = "Tint" + tint.replace("_", "")
                    skin = {"CustomModelTexture": [{"Texture": path, "Weight": 1}], "ParticleColor": "#" + code}
                    states[key] = skin
                    states["Reverse" + key] = dict(states["Reverse"], **skin)

            b.edit_item_of_many_states(b.KINETIC, f"Belts/Kinetic_Belt_{name}", paint)
            b._made[0] = following
    finally:
        b._made[0], b.BELT_SURFACE = start, surface


if __name__ == "__main__":
    belts()
