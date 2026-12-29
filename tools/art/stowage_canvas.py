"""Dye the fabric of a wearable pack. The straps, hardware, roll and attachment joints stay intact."""
from functools import partial
import json

import numpy as np
import stowage as art
from infinite_art.model import save_png, write_json
from infinite_art.render import render_icon, render_preview

DYES = {"Red": ("Madder", "bc4042"), "Yellow": ("Saffron", "e6a332"), "Blue": ("Indigo", "436fb7"),
        "Orange": ("Amber", "e96d30"), "Green": ("Fern", "42845b"), "Violet": ("Heather", "8d589e")}


def generate(res, renders):
    common = res / "Common"
    items = res / "Server/Item/Items/Infinite"
    renders.mkdir(parents=True, exist_ok=True)
    lang = ["# Stowage canvas colours"]
    for tier, (slots, sockets) in art.packs.TIERS.items():
        original = (items / f"Stowage_{tier}_Pack.json").read_text(encoding="utf-8")
        for colour, (label, dust) in DYES.items():
            name = f"{tier}_{colour}_Pack"
            key = "Stowage_" + name
            ramp = art.lacquer.RAMPS[colour]
            model = art.packs.wearable(tier, partial(art.pack, canvas=ramp), art.part,
                                       art.HIDE, art.BRASS, art.IRON, art.LINEN)
            model.pack()
            ground = art.packs.placed(model)
            ground.pack()
            data = json.loads(original)
            data.pop("Recipe", None)
            block = data["BlockType"]
            # Reuse each tier's two meshes only if all texture coordinates are identical.
            assert art.packs.encode(model) == json.loads((common / data["Model"]).read_text(encoding="utf-8"))
            assert ground.to_json() == json.loads((common / block["CustomModel"]).read_text(encoding="utf-8"))
            data["Texture"] = f"Items/Infinite/Stowage/{name}.png"
            data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
            data["TranslationProperties"] = dict(Name=f"stowagecanvas.items.{key}.name",
                                                 Description=f"stowagecanvas.items.{key}.description")
            block["BlockEntity"]["Components"]["StowagePlacedPack"]["Kind"] = key
            block["ParticleColor"] = "#" + dust
            texture = f"Blocks/Infinite/Stowage/{name}.png"
            block["CustomModelTexture"][0]["Texture"] = texture
            height, width = model.texture.shape[:2]
            save_png(np.pad(model.texture, ((0, -height % 32), (0, -width % 32), (0, 0))), common / data["Texture"])
            save_png(ground.texture, common / texture)
            save_png(render_icon(model, yaw=148, pitch=14), common / data["Icon"])
            render_preview(model, 320, 148, 20, background="#172030", supersample=2).save(renders / (name + ".png"))
            write_json(items / (key + ".json"), data)
            lang += [f"items.{key}.name = {tier} {label} Pack",
                     f"items.{key}.description = {slots} slots and {sockets} socket{'s' if sockets != 1 else ''}. "
                     "Primary places it. Secondary opens it. Use Fittings to change the canvas or wash with Fibre."]
    (res / "Server/Languages/en-US/stowagecanvas.lang").write_text("\n".join(lang)+"\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate(art.RES, art.RENDERS)
