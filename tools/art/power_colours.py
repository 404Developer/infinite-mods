"""Compile the standard cloth and enamel models with each wool colour as a material."""
import build as b
from infinite_art.model import save_png
from infinite_art.pixel import Ramp

WOOL = {
    "Black": "34343e", "Blue": "335aab", "Blue_Light": "76b6ed", "Cyan": "169995",
    "Cyan_Light": "7adfdf", "Gray": "777783", "Gray_Light": "b8bbc3", "Green": "438044",
    "Green_Light": "9cd957", "Orange": "ed7926", "Orange_Light": "ffb369", "Pink": "df4e93",
    "Pink_Light": "ff9dc9", "Purple": "753fa2", "Purple_Light": "be8aef", "Red": "ba2d35",
    "Red_Light": "fa766f", "White": "eeeee2", "Yellow": "edbb2d", "Yellow_Light": "ffe697",
}


PLANKS = {
    "Blackwood": "403743", "Darkwood": "633d2b", "Deadwood": "80736d", "Drywood": "ad7952",
    "Goldenwood": "d6943d", "Greenwood": "7c8754", "Hardwood": "925335", "Lightwood": "dcc396",
    "Redwood": "a44532", "Softwood": "c28c59", "Tropicalwood": "ba643c",
}


def material(name, code):
    rgb = bytes.fromhex(code)

    def tone(light):
        values = [round(v * (1 + light) if light < 0 else v + (255 - v) * light) for v in rgb]
        return "#" + bytes(values).hex()

    return Ramp(name, [tone(level) for level in (-.46, -.21, 0, .19, .38)], 2)


def definitions(block, prefix, make, seed, reverse=False, palette=WOOL, state_prefix="Tint"):
    states = block["State"]["Definitions"]
    old = b._made[0]
    try:
        for name, code in palette.items():
            b._made[0] = seed
            model = make(material(name, code))
            model.pack()
            path = f"Blocks/Infinite/Kinetic/Colours/{prefix}_{name}.png"
            save_png(model.texture, b.KINETIC / "Common" / path)
            key = state_prefix + name.replace("_", "")
            skin = {"CustomModelTexture": [{"Texture": path, "Weight": 1}], "ParticleColor": "#" + code}
            states[key] = skin
            if reverse:
                states["Reverse" + key] = dict(states["Reverse"], **skin)
    finally:
        b._made[0] = old


def sails():
    def paint(block):
        block["InteractionHint"] = "kinetic.interactionHints.canvas"
        block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticCanvas"}]}}
        definitions(block, "Sail", lambda ramp: b.sail_model(True, hub=True, marks=True, fabric=ramp),
                    b.WINDMILL_SEEDS + 60)
    b.edit_item_of_many_states(b.KINETIC, "Kinetic_Sail", paint)


def paddles(block, prefix, model, seed):
    block["InteractionHint"] = "kinetic.interactionHints.paddles"
    block["Interactions"] = {"Use": {"RequireNewClick": True, "Interactions": [{"Type": "KineticCanvas"}]}}
    definitions(block, prefix, model, seed, True, PLANKS)


def speed_bands(block):
    bands = {"Slow": "439864", "Moderate": "208bc4", "Fast": "f09028"}
    definitions(block, "Gauge", b.gauge_model, 14, True, bands, "Band")


def handles(wheel):
    b.edit_item(b.KINETIC, "Kinetic_Valve_Handle", lambda block: definitions(block, "Valve", wheel, 14, True))


if __name__ == "__main__":
    from valve import wheel
    sails()
    handles(wheel)
