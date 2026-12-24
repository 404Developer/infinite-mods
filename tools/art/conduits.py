"""Open frames, lined service ducts and sight glass on the workshop's standard cable and pipe connections."""
import json

import build as b
import fast_cables
import fluids
from infinite_art import pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.pixel import AMBER, DEEP_TEAL, FRAME, PEARL, TEAL


ROOT = b.CIRCUITRY
COMMON = ROOT / "Common"
ITEMS = ROOT / "Server/Item/Items/Infinite"
RECIPES = ROOT / "Server/Item/Recipes/Infinite/Circuitry/Conduits"
FOLDER = "Blocks/Infinite/Circuitry/Conduits"
OUT = COMMON / FOLDER
CASE = "Circuitry_Conduit_Case"
SIDES = b.cable_side_sets()
TIERS = (("Cable", None), ("Advanced_Cable", TEAL), ("Ultimate_Cable", AMBER))


def rails(duct, accent):
    """Leave space around the centre of all six faces for the socket, wrench and transfer bands."""
    b._made[0] = 87350
    pieces = []
    enamel = b.metal(accent, 2)
    pearl = b.metal(PEARL, 2)
    steel = b.metal(FRAME)
    for sx, sz in b.CORNERS:
        for y in (2, 30):
            pieces.append(Box("Boot", (14*sx, y, 14*sz), size=(4, 4, 4), paint=steel))
        pieces.append(Box("Post", (14*sx, 16, 14*sz), size=(3, 24, 3), paint=pearl))
    for d in (1, -1):
        for y in (2, 30):
            pieces.extend([Box("Runner", (14*d, y, 0), size=(3, 3, 24), paint=enamel),
                           Box("Clamp", (0, y, 14*d), size=(24, 3, 3), paint=enamel)])
    if duct:
        # Recessed liners with a central inspection window on each face.
        for letter, (axis, sign) in b.CABLE_SIDES.items():
            for side in (-1, 1):
                rim = tuple(sorted((side*7, side*12)))
                for ranges in ((rim, (-12, 12)), ((-7, 7), rim)):
                    pieces.append(b.cable_box("Liner_" + letter, axis, sign, (12, 15), ranges,
                                              b.metal(PEARL, 2), "io"))
    return pieces


@b.painter
def clear_wall(face, w, h, seed):
    """Open glass with a silver seam and a pair of highlights visible against dark material."""
    pixels = px.fill(w, h, TEAL, 2)
    pixels[1:-1, 1:-1, 3] = 0
    for n in range(1, min(4, w - 2, h - 2)):
        px.put(pixels, PEARL, 4 if n == 1 else 2, n, n)
        pixels[n, n, 3] = 1
    return pixels


def subset(whole, nodes):
    keep = {id(box) for box in nodes}
    result = Model(nodes)
    result.texture = whole.texture
    result.placed = [p for p in whole.placed if id(p.box) in keep]
    return result


def cable_models(metal, live, duct):
    b._made[0] = b.CABLE_SEEDS
    wire = fast_cables.cable_skin(metal, live) if metal else b.Cable(live)
    cage = rails(duct, metal or px.EMERALD)
    whole = Model(wire.whole.nodes + cage)
    whole.pack()
    return [subset(whole, wire.model(sides, signs=b.SIGNS).nodes + cage) for sides in SIDES]


def pipe_models(fluid, style):
    pipes = fluids.pipes() if fluid else b.item_pipes()
    glass = style == "Glass"
    cage = [] if glass else rails(style == "Duct", px.COBALT if fluid else DEEP_TEAL)
    whole = Model(pipes[-1].nodes + cage)
    if glass:
        for part in whole.nodes:
            if part.name.startswith(("Tube_", "Hub")):
                part.paint = clear_wall()
    whole.pack()
    return [subset(whole, pipe.nodes + cage) for pipe in pipes]


def textures(name):
    return [{"Texture": f"{FOLDER}/{name}.png", "Weight": 1}]


def save_models(label, models, duct, texture):
    last = models[-1]
    save_png(last.texture, OUT / f"{texture}.png")
    masks = (63,) if duct else range(64)
    if texture != label:
        # Every tier and powered skin reuses the basic geometry, including the packed UVs.
        for mask in masks:
            mesh = (OUT / f"{label}_{mask}.blockymodel").read_text(encoding="utf-8")
            assert mesh.strip() == json.dumps(models[mask].to_json(), separators=(",", ":")), (texture, mask)
        return
    for mask in masks:
        model = models[mask]
        assert len(list(model._walk())) <= 143
        b.write_small_json(OUT / f"{label}_{mask}.blockymodel", model.to_json())
    # Hidden signs occupy the same volume at different frames. Check the static structure separately.
    visible = subset(last, [node for node in last.nodes if not node.hidden])
    report = visible.report(px.CIRCUITRY + (TEAL, px.COBALT, px.COPPER))
    assert not report["stretched"] and not report["off_palette"], report
    bad = visible.seams()
    assert not bad[0] and not bad[1], (label, bad[0][:2], bad[1][:2])
    print(f"  {label}: {len(masks)} models, {len(last.nodes)} nodes, widest flat {report['widest_flat']}")


def item(base, style, label, texture, meshes):
    duct = style == "Duct"
    cable = base.endswith("Cable")
    variant = base + "_Duct" if duct else style + "_" + base
    item_id = "Circuitry_" + variant
    original = "Circuitry_" + base
    data = json.loads((ITEMS / f"{original}.json").read_text(encoding="utf-8"))
    data["TranslationProperties"] = {k: f"circuitry.items.{item_id}.{k.lower()}" for k in ("Name", "Description")}
    part = {"Duct": "Duct_Section", "Framed": "Duct_Frame", "Glass": "Enamel_Window"}[style]
    data["Recipe"]["Input"] = [{"ItemId": original, "Quantity": 1}, {"ItemId": "Circuitry_" + part, "Quantity": 1}]
    data["Recipe"]["OutputQuantity"] = 1
    bare = {"ItemId": original, "Quantity": 1}
    write_json(RECIPES / f"Circuitry_Strip_{variant}.json", {
        "Input": [{"ItemId": item_id, "Quantity": 1}],
        "PrimaryOutput": bare,
        "Output": [bare],
        "BenchRequirement": data["Recipe"]["BenchRequirement"],
        "TimeSeconds": 1,
    })
    data["Icon"] = f"Icons/ItemsGenerated/{item_id}.png"
    model = meshes[63 if duct else 48]
    grip = subset(model, [node for node in model.nodes if not node.hidden])
    data.update(b.held_item(ROOT, item_id, grip))
    save_png(b.render_icon(grip, yaw=-32, pitch=23), COMMON / data["Icon"])
    block = data["BlockType"]
    if cable:
        block["BlockEntity"]["Components"]["InfiniteCable"]["Network"] = original
    if style != "Glass":
        block["HitboxType"] = CASE
    block["CustomModel"] = f"{FOLDER}/{label}_{63 if duct else 48}.blockymodel"
    block["CustomModelTexture"] = textures(texture)
    block.pop("ConnectedBlockRuleSet", None)
    if style == "Glass":
        block["Opacity"] = "Transparent"
    # The server supplies the exact mask after a wrench change, including through a closed port.
    states = {}
    for state, old in block["State"]["Definitions"].items():
        if cable:
            letters = state.split("_")[-1]
            mask = SIDES.index("" if letters == "None" else letters)
        else:
            mask = int(state[4:])
        look = {"CustomModel": f"{FOLDER}/{label}_{63 if duct else mask}.blockymodel"}
        if state.startswith("Live"):
            look["CustomModelTexture"] = textures(texture + "_Live")
        if style == "Glass":
            look["HitboxType"] = old["HitboxType"]
        for key in ("CustomModelAnimation", "CustomModelAnimationSpeed", "Looping", "Light"):
            if key in old:
                look[key] = old[key]
        states[state] = look
    block["State"]["Definitions"] = {key: f"<{key}>" for key in states}
    text = json.dumps(data, indent=2)
    for key, look in states.items():
        text = text.replace(f'"<{key}>"', json.dumps(look))
    (ITEMS / f"{item_id}.json").write_text(text + "\n", encoding="utf-8", newline="\n")


def build():
    saved = b._made[0]
    try:
        write_json(ROOT / f"Server/Item/Block/Hitboxes/Infinite/{CASE}.json",
                   hitbox_json([((-16, 0, -16), (16, 32, 16))]))
        for style in ("Framed", "Duct"):
            duct = style == "Duct"
            for base, metal in TIERS:
                label = style + "_Cable"
                texture = style + "_" + base
                dark = cable_models(metal, False, duct)
                lit = cable_models(metal, True, duct)
                assert dark[-1].to_json() == lit[-1].to_json()
                save_models(label, dark, duct, texture)
                save_models(label, lit, duct, texture + "_Live")
                item(base, style, label, texture, dark)
            for fluid in (False, True):
                base = "Fluid_Pipe" if fluid else "Item_Pipe"
                label = style + "_" + base
                models = pipe_models(fluid, style)
                save_models(label, models, duct, label)
                item(base, style, label, label, models)
        glass = pipe_models(False, "Glass")
        label = "Glass_Item_Pipe"
        save_models(label, glass, False, label)
        item("Item_Pipe", "Glass", label, label, glass)
    finally:
        b._made[0] = saved


if __name__ == "__main__":
    build()
