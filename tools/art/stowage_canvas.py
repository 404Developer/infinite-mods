"""Two paid colour channels on one native pack. Original shells keep their existing item IDs and meshes."""
from functools import lru_cache, partial
import json

import numpy as np
import stowage as art
from infinite_art.model import save_png, write_json
from infinite_art.render import render_icon, render_preview

DYES = {"Red": ("Madder", "bc4042"), "Yellow": ("Saffron", "e6a332"), "Blue": ("Indigo", "436fb7"),
        "Orange": ("Amber", "e96d30"), "Green": ("Fern", "42845b"), "Violet": ("Heather", "8d589e")}


def save_skin(model, target):
    height, width = model.texture.shape[:2]
    save_png(np.pad(model.texture, ((0, -height % 32), (0, -width % 32), (0, 0))), target)


def folded_block(block, base, state, mesh, texture):
    # Hytale may resolve Item.State's enclosed block before its parent item's
    # BlockType exists. Use the built-in base and explicitly supply every placed
    # pack field, including its non-air group, paid identity and interaction.
    return dict(block, Parent="Empty", CustomModel=mesh,
                CustomModelTexture=[dict(Texture=texture, Weight=1)],
                BlockEntity=dict(Components=dict(StowagePlacedPack=dict(Kind=f"*{base}_State_{state}"))))


def accents(common, renders, lang, item, model, ground, tier, base, label):
    # Folded and worn use the same cloth. Only the deployed geometry needs a new UV map, once per tier.
    fabric = {id(node) for node in ground.nodes}
    ground.placed = [p for p in model.placed if id(p.box) in fabric]
    ground.texture = model.texture
    mesh = f"Blocks/Infinite/Stowage/{tier}_Pack_Folded.blockymodel"
    if base == f"Stowage_{tier}_Pack":
        write_json(common / mesh, ground.to_json())
    else:
        assert ground.to_json() == json.loads((common / mesh).read_text(encoding="utf-8"))

    @lru_cache(None)
    def accent(shade):
        # A distinct painter preserves the UVs even if the trim and canvas take the same dye.
        def paint(face, w, h):
            return art.finish(art.lacquer.RAMPS[colour], shade)(face, w, h)
        return paint

    decorated = set()
    for p in model.placed:
        if id(p.box) in decorated:
            continue
        original = p.box.paint
        if original is art.finish(art.HIDE, original.shade):
            p.box.paint = accent(original.shade)
            decorated.add(id(p.box))
    assert decorated & fabric and decorated - fabric  # Satchel and chest harness
    original = art.packs.encode(model)
    initial = model.texture.copy()
    item["State"] = {}
    for colour, (title, _) in DYES.items():
        model.pack()
        assert art.packs.encode(model) == original
        # The item and folded UVs are shared. Dye only the straps and binding, including
        # the attachment worn on the player, even if both dyes match one another.
        changed = np.any(model.texture != initial, axis=2)
        assert np.array_equal(model.texture[:, :, 3], initial[:, :, 3])
        for p in model.placed:
            painted = changed[p.y:p.y+p.h, p.x:p.x+p.w].any()
            assert painted == (id(p.box) in decorated), (base, colour, p.box.name, p.face)
        state = "Trim" + colour
        key = f"{base}_{state}"
        texture = f"Items/Infinite/Stowage/Canvas/{key}.png"
        icon = f"Icons/ItemsGenerated/Canvas/{key}.png"
        save_skin(model, common / texture)
        save_png(render_icon(model, yaw=148, pitch=14), common / icon)
        if tier == "Iron" and colour in ("Red", "Blue") and label in ("", "Madder"):
            ground.texture = model.texture
            render_preview(ground, 320, -32, 20, background="#172030", supersample=2).save(renders / (key + ".png"))
        # The worn attachment and input bindings belong to the parent item.
        item["State"][state] = dict(Variant=True, Recipe=None, Texture=texture, Icon=icon,
            TranslationProperties=dict(Name=f"stowagecanvas.items.{key}.name"),
            BlockType=folded_block(item["BlockType"], base, state, mesh, texture))
        name = f"{tier} {label} Pack" if label else f"{tier} Pack"
        lang.append(f"items.{key}.name = {name} / {title} trim")


def generate(res, renders):
    common = res / "Common"
    items = res / "Server/Item/Items/Infinite"
    renders.mkdir(parents=True, exist_ok=True)
    lang = ["# Stowage canvas colours"]
    for tier, (slots, sockets) in art.packs.TIERS.items():
        original = (items / f"Stowage_{tier}_Pack.json").read_text(encoding="utf-8")
        images = {"Texture": set(), "Icon": set()}
        for colour, (label, dust) in {"": ("", ""), **DYES}.items():
            name = f"{tier}_{colour}_Pack" if colour else f"{tier}_Pack"
            key = "Stowage_" + name
            ramp = art.lacquer.RAMPS[colour] if colour else art.PLUM
            model = art.packs.wearable(tier, partial(art.pack, canvas=ramp), art.part,
                                       art.HIDE, art.BRASS, art.IRON, art.LINEN)
            model.pack()
            ground = art.packs.placed(model)
            ground.pack()
            data = json.loads(original)
            block = data["BlockType"]
            block["Group"] = "StowagePack"
            assert art.packs.encode(model) == json.loads((common / data["Model"]).read_text(encoding="utf-8"))
            assert ground.to_json() == json.loads((common / block["CustomModel"]).read_text(encoding="utf-8"))
            if colour:
                data.pop("Recipe", None)
                data["Texture"] = f"Items/Infinite/Stowage/{name}.png"
                data["Icon"] = f"Icons/ItemsGenerated/{key}.png"
                data["TranslationProperties"] = dict(Name=f"stowagecanvas.items.{key}.name",
                                                     Description=f"stowagecanvas.items.{key}.description")
                block["BlockEntity"]["Components"]["StowagePlacedPack"]["Kind"] = key
                block["ParticleColor"] = "#" + dust
                texture = f"Blocks/Infinite/Stowage/{name}.png"
                block["CustomModelTexture"][0]["Texture"] = texture
                save_skin(model, common / data["Texture"])
                save_png(ground.texture, common / texture)
                save_png(render_icon(model, yaw=148, pitch=14), common / data["Icon"])
                render_preview(model, 320, 148, 20, background="#172030", supersample=2).save(renders / (name + ".png"))
                lang += [f"items.{key}.name = {tier} {label} Pack",
                         f"items.{key}.description = {slots} slots and {sockets} socket{'s' if sockets != 1 else ''}. "
                         "Primary places it. Secondary opens it. Use Fittings for body and trim dyes or wash with Fibre."]
            accents(common, renders, lang, data, model, ground, tier, key, label)
            write_json(items / (key + ".json"), data)
            for variant in (data, *data["State"].values()):
                for field, unique in images.items():
                    unique.add((common / variant[field]).read_bytes())
        assert all(len(files) == (1 + len(DYES)) ** 2 for files in images.values()), tier
    (res / "Server/Languages/en-US/stowagecanvas.lang").write_text("\n".join(lang)+"\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate(art.RES, art.RENDERS)
