"""Centered display items for glass fittings around the fluid rendered by the block."""

import json

import build as b
from infinite_art.model import qmatrix, qmul, write_json
from infinite_art.shapes import FACING


FOLDER = "Items/Infinite/Kinetic/GlassSleeves"


def sleeve(glass, axis):
    """Rotate the original pipe around its centre, preserving its faces and packed UVs."""
    turn = FACING["+" + axis]
    basis = qmatrix(turn).round().astype(int)
    nodes = []
    for node in glass["nodes"]:
        # Block coordinates start at the floor. The entity stands at the cell centre.
        x, y, z = (node["position"][key] for key in "xyz")
        position = basis @ (x, y - 16, z)
        rest = tuple(node["orientation"][key] for key in "xyzw")
        orientation = qmul(turn, rest)
        nodes.append({**node, "position": dict(zip("xyz", position.tolist())),
                      "orientation": dict(zip("xyzw", orientation))})
    return {**glass, "nodes": nodes}


def build_glass_shells():
    # The empty glass is the one source of the shell for every named liquid.
    source = b.KINETIC / "Common/Blocks/Infinite/Kinetic/Fluids/Cased"
    glass = json.loads((source / "Glass.blockymodel").read_text(encoding="utf-8"))
    # The carried glass has the same UVs and whole 32-pixel tiles for the entity texture atlas.
    texture = "Items/Infinite/Kinetic/Glass_Fluid_Pipe_Held.png"
    assert (b.KINETIC / "Common" / texture).is_file()
    out = b.KINETIC / "Common" / FOLDER
    out.mkdir(parents=True, exist_ok=True)
    assert all(node["name"].split("_")[0] in {"Glass", "Mouth", "Lip", "Trim", "Ferrule"} for node in glass["nodes"])
    for axis in "XYZ":
        mesh = f"Sleeve_{axis}.blockymodel"
        b.write_small_json(out / mesh, sleeve(glass, axis))
        # Hidden variants keep the orientation in the mesh so the item has no pitch or roll.
        write_json(b.KINETIC / f"Server/Item/Items/Infinite/Kinetic_Glass_Sleeve_{axis}.json", {
            "TranslationProperties": {"Name": "kinetic.items.Kinetic_Glass_Fluid_Pipe.name"},
            "Icon": "Icons/ItemsGenerated/Kinetic_Glass_Fluid_Pipe.png",
            "Variant": True,
            "Model": f"{FOLDER}/{mesh}",
            "Texture": texture,
            "ItemEntity": {"ParticleSystemId": None, "ShowItemParticles": False},
        })


if __name__ == "__main__":
    build_glass_shells()
