"""Generate Circuitry world sources, currents and the six extra liquid tiles."""

import numpy as np

import build as b
import industry_liquids as tiles
from infinite_art import pixel as px
from infinite_art.model import save_png, write_json
from infinite_art.pixel import AMBER, BRASS, CERAMIC, COPPER, DEEP_TEAL, EMERALD, PEARL, SCARLET, STEEL, VIOLET

# These use the same periodic eddies as the API's six stationary sight glasses.
EXTRA = {
    "Turbofuel": ("Water", 687, (6, 4),
                  (COPPER(1), AMBER(0), AMBER(1), AMBER(2), SCARLET(5), AMBER(4))),
    "SulfuricAcid": ("Water", 760, (5, 4),
                     (EMERALD(0), EMERALD(1), EMERALD(2), BRASS(4), AMBER(4), EMERALD(4))),
    "SiliconWash": ("Water", 833, (5, 3),
                    (DEEP_TEAL(2), DEEP_TEAL(4), CERAMIC(2), CERAMIC(3), PEARL(3), CERAMIC(5))),
    "MineralSlurry": ("Slime", 906, (5, 3),
                      (STEEL(0), BRASS(1), COPPER(2), STEEL(2), COPPER(3), BRASS(4))),
    "SheolFire": ("Lava", 979, (6, 4),
                  (SCARLET(1), SCARLET(2), SCARLET(4), AMBER(1), AMBER(2), AMBER(4))),
    "StrangeMatter": ("Slime", 1052, (6, 4),
                      (DEEP_TEAL(0), *VIOLET.colours, EMERALD(3))),
}
LIGHT = {"SheolFire": "#f72", "StrangeMatter": "#427"}
SPEED = {"CrudeOil": .75, "Turbofuel": .95, "Biofuel": .9, "HeavyOil": .55,
         "Diesel": .9, "Naphtha": 1.05, "SulfuricAcid": .7, "SiliconWash": .85,
         "MineralSlurry": .5, "SheolFire": .35}


def build_world_liquids():
    root = b.CIRCUITRY / "Server/Item/Block/Fluids"
    x, y = px.grid(tiles.SIZE, tiles.SIZE)
    for name, definition in (tiles.LIQUIDS | EXTRA).items():
        effect, _, _, palette = definition
        texture = f"BlockTextures/Infinite/Fluid_{name}.png"
        if name in EXTRA:
            texture = f"BlockTextures/Infinite/Circuitry/Fluid_{name}.png"
            pixels = tiles.liquid(name, x, y, definition)
            assert px.largest_flat(np.tile(pixels, (2, 2, 1)))[0] <= px.FLAT_MAX, name
            save_png(pixels, b.CIRCUITRY / "Common" / texture)
        else:
            assert (b.API / "Common" / texture).exists()
        sound = {"Slime": "Mud", "Lava": "Lava"}.get(effect, "Water")
        ticker = {"Type": "CircuitryFlow", "SpreadFluid": name,
                  "FlowRate": .15 if name == "Steam" else .25}
        source = {
            "MaxFluidLevel": 1,
            "Opacity": "Transparent",
            "Textures": [{"Weight": 1, "All": texture}],
            "ParticleColor": "#" + "".join(f"{round(c * 255):02x}" for c in palette[2]),
            "BlockParticleSetId": "Lava" if effect == "Lava" else "Water",
            "BlockSoundSetId": sound,
            "FluidFXId": sound,
            "Ticker": {**ticker, "CanDemote": False},
            "Tags": {"Fluid": [name]},
        }
        if effect:
            source["Effect"] = [effect]
        if name in LIGHT:
            source["Light"] = {"Color": LIGHT[name]}
        write_json(root / f"{name}_Source.json", source)
        write_json(root / f"{name}.json", {
            "Parent": f"{name}_Source",
            "MaxFluidLevel": 8,
            "Ticker": {**ticker, "CanDemote": True, "SupportedBy": f"{name}_Source"},
        })
        if name in SPEED:
            # Short, renewable movement effects let the client predict swimming speed.
            write_json(b.CIRCUITRY / f"Server/Entity/Effects/Infinite/Circuitry_Current_{name}.json", {
                "Duration": .2, "OverlapBehavior": "Overwrite",
                "ApplicationEffects": {"HorizontalSpeedMultiplier": SPEED[name]},
            })


if __name__ == "__main__":
    build_world_liquids()
