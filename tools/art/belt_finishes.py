"""Compile interchangeable tread materials for each of the installed belt shapes."""
import build as b
from power_colours import WOOL, material
from infinite_art.model import save_png


def housing(name, make, seed, block):
    """A level guard rail at each edge leaves the moving centre and both axle sockets clear."""
    from architecture import WORKSHOP, casing
    from worksite import SHOP
    common = b.KINETIC / "Common"
    states = block["State"]["Definitions"]
    shell = f"Blocks/Infinite/Kinetic/Colours/Guarded_Belt_{name}.blockymodel"
    geometry = None
    for style, (body, trim, band, _) in {**WORKSHOP, **SHOP}.items():
        for tint, code in {"": None, **WOOL}.items():
            b._made[0] = seed
            b.BELT_SURFACE = b.GRAPHITE if not tint else material(tint, code)
            model = make()
            panel = casing(body, trim, band, style)
            metal = b.plain(band)
            enamel = b.plain(body)
            base = b.plain(trim, tone=1)
            model.nodes.append(b.Box("Plinth", pos=(0, 2.5, 0), size=(32, 5, 32), paint=base))
            for side, sign, _ in b.BELT_SIDES:
                def part(tag, x, y, z, w, h, d, paint):
                    model.nodes.append(b.Box(tag + side, pos=(sign * x, y, z), size=(w, h, d), paint=paint))
                part("Runner", 13.5, 28.9, 0, 5, 5.8, 32, enamel)
                part("Brass", 11.75, 31.5, 0, 1, 1, 32, metal)
                if name == "Middle":
                    part("Plate", 14.75, 15.5, 0, 2.5, 21, 32, panel)
                else:
                    for end in (-1, 1):
                        part("Post" + ("Front" if end > 0 else "Back"), 14.75, 15.5, end * 13, 2.5, 21, 6, enamel)
                    part("Collar", 14.75, 25.5, 0, 2.5, 1, 20, metal)
                    part("Foot", 14.75, 6, 0, 2.5, 2, 20, metal)
            model.pack()
            if geometry is None:
                geometry = model.to_json()
                b.write_small_json(common / shell, geometry)
            assert geometry == model.to_json(), (name, style, tint)
            path = f"Blocks/Infinite/Kinetic/Colours/Guarded_{name}_{style}_{tint or 'Plain'}.png"
            save_png(model.texture, common / path)
            key = "Tint" + tint.replace("_", "")
            skin = {"CustomModel": shell, "CustomModelTexture": [{"Texture": path, "Weight": 1}],
                    "HitboxType": "Kinetic_Belt_Cased", "ParticleColor": "#" + (code or "2b2e33")}
            for variant in (["Case", "Auto"] if style in ("Riveted", "Gilt") else ["Case"]):
                state = key + variant + style
                states[state] = skin
                states["Reverse" + state] = dict(states["Reverse"], **skin)


def belts():
    b.write_json(b.KINETIC / "Server/Item/Block/Hitboxes/Infinite/Kinetic_Belt_Cased.json",
                 b.hitbox_json([((-16, 0, -16), (16, 32, 16))]))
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

                if name in ("Start", "End", "Middle", "Pulley"):
                    housing(name, make, seed, block)

            b.edit_item_of_many_states(b.KINETIC, f"Belts/Kinetic_Belt_{name}", paint)
            b._made[0] = following
    finally:
        b._made[0], b.BELT_SURFACE = start, surface


if __name__ == "__main__":
    belts()
