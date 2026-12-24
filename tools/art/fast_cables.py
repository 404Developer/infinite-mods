"""Build the Advanced and Ultimate cables after the basic cable in build.py."""

import json

import numpy as np

import build as art
from infinite_art import pixel as px


FOLDER = "Blocks/Infinite/Circuitry/Cable"
COMMON = art.CIRCUITRY / "Common"
ITEMS = art.CIRCUITRY / "Server/Item/Items/Infinite"


@art.spatial
def jacket(face, w, h, where, seed, axis, start, metal):
    """Enamel rails with a charcoal gasket at each end and one or two white bands."""
    r, c, n = art.cable_place(face, where, axis)
    if n.max() < art.CABLE_THIN - 0.5 or face in ("top", "bottom"):
        t = np.full(r.shape, 2 if face == "top" else 0)
    else:
        t = np.where(c > 0, 3, 1)
    img = px.image(metal, t)
    row = np.floor(r).astype(int)
    band = row == 7 if metal is px.TEAL else (row == 6) | (row == 9)
    img[band] = px.image(px.PEARL, t + 1)[band]
    img[(r > art.CABLE_CONDUIT - 1) | (r < start + 1), :3] = px.FRAME(0)
    return img


@art.spatial
def collar(face, w, h, where, seed, axis, metal):
    """White cuffs with an enamel band by the centre seam and a recessed screw."""
    r, c, _ = art.cable_place(face, where, axis)
    row = np.floor(art.CABLE_COUPLING - r).astype(int)
    if face in ("top", "bottom"):
        t = np.full(r.shape, 2 if face == "top" else 0)
    else:
        t = np.where(c > 0, 3, 1)
    img = px.image(metal, t)
    img[row == 2] = px.image(px.PEARL, t + 1)[row == 2]
    img[(row == 0) | ((row == 1) & (c == 0)), :3] = px.FRAME(1)
    return img


@art.spatial
def junction(face, w, h, where, seed, metal):
    """A coloured bezel around each lens. Visible even on an isolated block."""
    u, v, m = art.square_place(face, where)
    n = np.abs((where - np.array([0, 16, 0]))[..., art.FACE_AXIS[face]])
    tones = art.edge_tones(face, u, v, 1.5, 3, 2, 1, 0)
    if n.max() < art.CABLE_BOX - 0.5:
        return px.image(px.FRAME, tones)
    img = px.image(metal, tones)
    img[m < 1.5, :3] = px.FRAME(0)
    return img


def cable_skin(metal, live):
    """Keep the exact layout of the core, connectors and animated wrench markers."""
    art._made[0] = art.CABLE_SEEDS
    cable = art.Cable(live)
    for part in cable.junction:
        part.paint = junction(metal)
    for group, start in ((cable.arms, art.CABLE_ARM), (cable.runs, -art.CABLE_CONDUIT)):
        for ends, parts in group.items():
            axis = art.CABLE_SIDES[ends[0]][0]
            for rail in parts[:-1]:
                rail.paint = jacket(axis, start, metal)
    for side, parts in cable.couplings.items():
        wall = collar(art.CABLE_SIDES[side][0], metal)
        for part in parts:
            part.paint["*"] = wall
    cable.whole.pack()
    report = cable.whole.report(px.CIRCUITRY + (px.TEAL,))
    assert not report["off_palette"] and not report["stretched"] and report["widest_flat"] <= px.FLAT_MAX, report
    return cable


def build_tier(tier, metal, rate, previous, ingot, extra):
    key = f"Circuitry_{tier}_Cable"
    dark = cable_skin(metal, False)
    lit = cable_skin(metal, True)
    # All placed shapes, hitboxes and animations belong to the basic cable. Guard
    # against a change to the painters that would silently move the texture maps.
    for cable in (dark, lit):
        default = (COMMON / FOLDER / "Cable.blockymodel").read_text(encoding="utf-8")
        assert cable.model("WE", plugs=False).to_json() == json.loads(default)
        for sides in art.cable_side_sets():
            for signed in ((False, True) if sides else (False,)):
                model = cable.model(sides, signs=art.SIGNS if signed else ())
                filename = f"Cable_{'Flow_' if signed else ''}{sides or 'None'}.blockymodel"
                assert model.to_json() == json.loads((COMMON / FOLDER / filename).read_text(encoding="utf-8")), filename

    item = json.loads((ITEMS / "Circuitry_Cable.json").read_text(encoding="utf-8"))
    item["TranslationProperties"] = {
        "Name": f"circuitry.items.{key}.name",
        "Description": f"circuitry.items.{key}.description",
    }
    item["Recipe"]["Input"] = [
        {"ItemId": previous, "Quantity": 4},
        {"ItemId": ingot, "Quantity": 1},
        {"ItemId": extra, "Quantity": 1},
    ]
    item["Recipe"]["OutputQuantity"] = 4
    item["Icon"] = f"Icons/ItemsGenerated/{key}.png"
    art.save_png(art.render_icon(lit.model("NS", plugs=False)), COMMON / item["Icon"])
    item.update(art.held_item(art.CIRCUITRY, key, dark.model("WE", plugs=False)))

    block = item["BlockType"]
    block["BlockEntity"]["Components"]["InfiniteCable"]["MaxTransfer"] = rate
    block["ParticleColor"] = metal.hex[2]
    idle = f"{FOLDER}/{tier}.png"
    live = f"{FOLDER}/{tier}_Live.png"
    art.save_png(dark.whole.texture, COMMON / idle)
    art.save_png(lit.whole.texture, COMMON / live)
    block["CustomModelTexture"][0]["Texture"] = idle
    states = block.pop("State")
    for state, look in states["Definitions"].items():
        if state.startswith("Live"):
            look["CustomModelTexture"][0]["Texture"] = live
    art.write_json(ITEMS / f"{key}.json", item)
    art.edit_item_of_many_states(art.CIRCUITRY, key, lambda b: b.update(State=states))
    print(f"{key} {rate:,} E per transfer, {len(states['Definitions'])} states")


if __name__ == "__main__":
    build_tier("Advanced", px.TEAL, 100_000, "Circuitry_Cable", "Circuitry_Ingot_Steel", "Ingredient_Crystal_Cyan")
    build_tier(
        "Ultimate", px.AMBER, 4_194_304, "Circuitry_Advanced_Cable", "Circuitry_Ingot_Electrum", "Circuitry_Carbon_Fibre"
    )
