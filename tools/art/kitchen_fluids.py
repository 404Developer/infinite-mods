"""Syrup and cocoa surfaces for poured sources and their flowing forms."""

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import write_json, save_png


def build_kitchen_fluids():
    for name, ramp, tint, delay, depth in (("Honey", px.AMBER, "#d78a16", 25, 4),
                                            ("Chocolate", px.COPPER, "#824126", 14, 6)):
        x, y = px.grid(32, 32)
        fold = np.sin((x + 2 * y) * np.pi / 16) + .6 * np.sin((3 * x - y) * np.pi / 16)
        base = 2 if name == "Honey" else -1
        rough = px.hash2(x // 2, y // 2, 28402)
        surface = px.image(ramp, base + np.rint(fold + .7 * (rough - .4)))
        surface[fold > 1.45, :3] = px.BRASS(4) if name == "Honey" else ramp(2)
        tile = f"BlockTextures/Infinite/Kinetic/Fluid_{name}.png"
        save_png(surface, b.KINETIC / "Common" / tile)
        source = name + "_Source"
        root = b.KINETIC / "Server/Item/Block/Fluids/Infinite"
        write_json(root / (source + ".json"), {
            "MaxFluidLevel": 1, "Effect": ["Slime"], "Opacity": "Transparent",
            "Textures": [{"Weight": 1, "All": tile}],
            "ParticleColor": tint, "BlockParticleSetId": "Water", "BlockSoundSetId": "Mud", "FluidFXId": "Mud",
            "Ticker": {"CanDemote": False, "SpreadFluid": name, "FlowRate": delay, "Collisions": {
                "Lava": {"BlockToPlace": "Rock_Calcite" if name == "Honey" else "Rock_Volcanic",
                         "SoundEvent": "SFX_Flame_Break"},
                "Lava_Source": {"BlockToPlace": "Rock_Magma_Cooled", "SoundEvent": "SFX_Flame_Break"},
            }},
            "Tags": {"Fluid": [name]},
        })
        write_json(root / (name + ".json"), {
            "Parent": source, "MaxFluidLevel": depth,
            "Ticker": {"CanDemote": True, "SupportedBy": source, "FlowRate": delay},
        })


if __name__ == "__main__":
    build_kitchen_fluids()
