"""Compile interchangeable tread materials for each of the installed belt shapes."""
import build as b
from power_colours import WOOL, material
from infinite_art.model import save_png


def slope_guard(name, model, panel, metal, enamel, base):
    """Extend the two rails in the same local frame as the tread, clearing the end hubs."""
    half = b.SLOPE_RUN / 2
    lo = name == "Slope_Low"
    hi = name == "Slope_High"
    start, end = (0 if lo else -half), (0 if hi else half)
    centre, length = (start + end) / 2, end - start
    run = [b.Box("Skid", pos=(0, -11.5, centre), size=(30, 3, length), paint=base)]
    level = []
    for side, sign, _ in b.BELT_SIDES:
        def part(tag, x, y, z, w, h, d, paint, nodes=run):
            nodes.append(b.Box("Guard" + tag + side, pos=(sign * x, y, z), size=(w, h, d), paint=paint))

        part("Sill", 13.5, -10, centre, 5, 4, length, enamel)
        part("Lip", 13.5, 10.5, centre, 5, 3, length, enamel)
        part("Edge", 15.25, 12, centre, 1, 1, length, metal)
        if name == "Slope_Middle":
            part("Panel", 14.75, .5, centre, 2.5, 17, length, panel)
        else:
            if not hi:
                part("Forward", 14.75, .5, half - 5, 2.5, 17, 10, panel)
            if not lo:
                part("Aft", 14.75, .5, 5 - half, 2.5, 17, 10, panel)
            if lo or hi:
                way = -1 if lo else 1
                part("End", 14.75, 0, 13.75 * way, 2.5, 22, 4, enamel, level)
                part("Cap", 13.5, 10.5, 8 * way, 5, 3, 16, enamel, level)
                part("Trim", 15.25, 12, 8 * way, 1, 1, 16, metal, level)
    model.nodes.extend(b.belt_runs("Housing", level, run))


def cover_bare(name, block):
    """An enclosed end has the same foot and journal however the shaft is mounted."""
    head = name.removesuffix("_Bare")
    states = block["State"]["Definitions"]
    for colour in {"": None, **WOOL}:
        for style in styles():
            path = f"Blocks/Infinite/Kinetic/Colours/Guarded_{head}_{style}_{colour or 'Plain'}.png"
            paint = WOOL.get(colour, "2b2e33")
            skin = {"CustomModel": f"Blocks/Infinite/Kinetic/Colours/Guarded_Belt_{head}.blockymodel",
                    "CustomModelTexture": [{"Texture": path, "Weight": 1}],
                    "HitboxType": "Kinetic_Belt_Cased", "ParticleColor": "#" + paint}
            key = "Tint" + colour.replace("_", "") + "Case" + style
            states[key] = skin
            states["Reverse" + key] = dict(states["Reverse"], **skin)


def styles():
    from architecture import WORKSHOP
    from worksite import SHOP
    return {**WORKSHOP, **SHOP}


def housing(name, make, seed, block):
    """Guard rails leave the moving centre and both axle sockets clear."""
    from architecture import casing
    inclined = name.startswith("Slope_")
    common = b.KINETIC / "Common"
    states = block["State"]["Definitions"]
    shell = f"Blocks/Infinite/Kinetic/Colours/Guarded_Belt_{name}.blockymodel"
    geometry = None
    for style, (body, trim, band, _) in styles().items():
        for tint, code in {"": None, **WOOL}.items():
            b._made[0] = seed
            b.BELT_SURFACE = b.GRAPHITE if not tint else material(tint, code)
            model = make()
            panel = casing(body, trim, band, style)
            metal = b.plain(band)
            enamel = b.plain(body)
            base = b.plain(trim, tone=1)
            if inclined:
                slope_guard(name, model, panel, metal, enamel, base)
            else:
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
                    "HitboxType": "Kinetic_Belt_" + name if inclined else "Kinetic_Belt_Cased",
                    "ParticleColor": "#" + (code or "2b2e33")}
            for variant in (["Case", "Auto"] if not inclined and style in ("Riveted", "Gilt") else ["Case"]):
                state = key + variant + style
                states[state] = skin
                states["Reverse" + state] = dict(states["Reverse"], **skin)


def belts(extensions_only=False):
    b.write_json(b.KINETIC / "Server/Item/Block/Hitboxes/Infinite/Kinetic_Belt_Cased.json",
                 b.hitbox_json([((-16, 0, -16), (16, 22, 16)), ((-14, 22, -16), (14, 25, 16))]))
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
                if extensions_only:
                    if name.endswith("_Bare"):
                        cover_bare(name, block)
                    elif name.startswith("Slope_"):
                        housing(name, make, seed, block)
                    return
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

                if name.endswith("_Bare"):
                    cover_bare(name, block)
                else:
                    housing(name, make, seed, block)

            if not extensions_only or name.endswith("_Bare") or name.startswith("Slope_"):
                b.edit_item_of_many_states(b.KINETIC, f"Belts/Kinetic_Belt_{name}", paint)
            b._made[0] = following
    finally:
        b._made[0], b.BELT_SURFACE = start, surface


if __name__ == "__main__":
    belts()
