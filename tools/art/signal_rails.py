"""Three rails for the game's own carts: brass for the powered one, a sprung plate for the detector and a red rack
for the activator. Each has a flat and a sloping shape, and lights up while it is live.

    python tools/art/signal_rails.py
"""

import json

import numpy as np

import build as b
from infinite_art import pixel as px
from infinite_art.model import Box, Model, Node, quat, write_json

OUT = b.SIGNALS / "Common/Blocks/Infinite/Signals/Rails"
ITEMS = b.SIGNALS / "Server/Item/Items/Infinite"
TEMPLATE = "Signals_Rails"
# The game's carts and rails put the wheels three pixels above the ground and this far from the middle.
GAUGE, LINE = 9, 3.2
RUN = {False: 32, True: 45}


@b.painter
def bar(face, w, h, seed, ramp, shade):
    """A worn running surface with a dark flank. The joint is halfway along, where it reads as one length."""
    if face == "top":
        img = px.fill(w, h, ramp, shade + 2)
        img[:, 0, :3] = ramp(shade)
        img[:, -1, :3] = ramp(shade - 1)
        img[:, 2:w - 2, :3] = ramp(shade + 4)
        img[::7, 2:w - 2, :3] = ramp(shade + 3)
        img[h // 2, :, :3] = ramp(shade - 1)
        return img
    if face == "bottom":
        return px.fill(w, h, ramp, 1)
    rows = [shade + 3, shade - 1, shade - 1, shade]
    img = px.fill(w, h, ramp, shade)
    for y in range(h):
        img[y, :, :3] = ramp(max(0, rows[min(3, y * 4 // max(1, h))]))
    if w > 8:
        img[1:3, 4::9, :3] = ramp(shade + 1)
    return img


@b.painter
def sleeper(face, w, h, seed):
    """A dark tie with a bolted chair under each rail."""
    img = px.fill(w, h, px.CARBON, 3 if face == "top" else 1)
    if face != "top":
        img[0, :, :3] = px.CARBON(3)
        return img
    img[0, :, :3] = px.CARBON(5)
    img[-1, :, :3] = px.CARBON(1)
    img[:, 0, :3] = px.CARBON(4)
    img[:, -1, :3] = px.CARBON(2)
    for side in (1, w - 3):
        img[1:h - 1, side:side + 2, :3] = px.CERAMIC(3)
        img[h // 2, side, :3] = px.CERAMIC(1)
    img[2:h - 2, w // 2 - 1:w // 2 + 1, :3] = px.CARBON(2)
    return img


@b.painter
def conductor(face, w, h, seed, live):
    """The strip between brass rails: a dark trough with short red inlays."""
    img = px.fill(w, h, px.CARBON, 2 if face == "top" else 1)
    if face != "top":
        return img
    img[:, 0, :3] = px.CARBON(4)
    img[:, -1, :3] = px.CARBON(1)
    for y in range(1, h, 8):
        cut = slice(y, min(h, y + 5))
        img[cut, 1:w - 1, :3] = px.SCARLET(4 if live else 1)
        img[y:y + 1, 1:w - 1, :3] = px.SCARLET(6 if live else 2)
    return img


@b.painter
def plate(face, w, h, seed):
    """A pale ribbed treadle."""
    if face != "top":
        img = px.fill(w, h, px.CERAMIC, 2)
        img[0, :, :3] = px.CERAMIC(4)
        return img
    img = px.fill(w, h, px.CERAMIC, 3)
    img[0, :, :3] = img[:, 0, :3] = px.CERAMIC(5)
    img[-1, :, :3] = img[:, -1, :3] = px.CERAMIC(1)
    img[3:h - 3, 2:w - 2, :3] = px.CERAMIC(2)
    img[4:h - 4:3, 3:w - 3, :3] = px.CERAMIC(4)
    return img


@b.painter
def rung(face, w, h, seed, live):
    img = px.fill(w, h, px.SCARLET, (4 if live else 1) if face == "top" else (3 if live else 0))
    if face == "top":
        img[0, 1:w - 1, :3] = px.SCARLET(6 if live else 2)
        img[:, 0, :3] = img[:, -1, :3] = px.CARBON(4)
    return img


def rail(kind, live, slope):
    run = RUN[slope]
    ramp, shade = (px.HONEY, 4) if kind == "Powered" else (px.CERAMIC, 2) if kind == "Detector" else (px.CARBON, 3)
    glow = "fullbright" if live else "standard"
    ties = (-17, -6, 6, 17) if slope else (-11, 0, 11)
    parts = [Box("Sleeper", (0, 1.5, z), size=(30, 3, 6), paint=sleeper()) for z in ties]
    parts += [Box("Rail", (GAUGE * side, 2.5, 0), size=(6, 4, run), paint=bar(ramp, shade)) for side in (-1, 1)]
    if kind == "Powered":
        parts.append(Box("Strip", (0, 2.5, 0), size=(4, 3, run), paint=conductor(live), shading=glow))
    elif kind == "Detector":
        parts.append(Box("Treadle", (0, 3.5, 0), size=(10, 2, 16), paint=plate()))
        parts += [Box("Lamp", (0, 4.6, 6 * end), size=(4, 1, 2), paint=b.solid(px.SCARLET, 5 if live else 1), shading=glow)
                  for end in (-1, 1)]
        parts += [Box("Spring", (0, 2, 5 * end), size=(4, 2, 3), paint=b.solid(px.CARBON, 1)) for end in (-1, 1)]
    else:
        spine = [z for z in range(-(run // 2) + 4, run // 2 - 2, 6)]
        parts.append(Box("Spine", (0, 2, 0), size=(2, 3, run), paint=b.solid(px.CARBON, 2)))
        parts += [Box("Rung", (0, 3, z), size=(10, 3, 2), paint=rung(live), shading=glow) for z in spine]
    if not slope:
        return Model(parts)
    for part in parts:
        x, y, z = part.pos
        part.pos = (x, y - LINE, z)
    return Model([Node("Slope", (0, 16 + LINE, 0), rot=quat("x", 45), children=parts)])


RECIPES = {"Powered": [("Rail", 6), ("Ingredient_Bar_Gold", 2), ("Ingredient_Crystal_Red", 1)],
           "Detector": [("Rail", 6), ("Signals_Pressure_Plate", 1), ("Ingredient_Crystal_Red", 1)],
           "Activator": [("Rail", 6), ("Signals_Torch", 1), ("Ingredient_Bar_Iron", 2)]}


def faces(*ways):
    return {way: [{"FaceType": "Rail"}] for way in ways}


def path(low, high, climb):
    normal = {"X": 0, "Y": 1, "Z": 1 if climb else 0}
    return {"Points": [{"Point": {"X": .5, "Y": high, "Z": 0}, "Normal": normal},
                       {"Point": {"X": .5, "Y": low, "Z": 1}, "Normal": normal}]}


def joins(item, live):
    name = f"*{item}_State_Definitions_"
    return {"Type": "CustomTemplate", "TemplateShapeAssetId": TEMPLATE, "TemplateShapeBlockPatterns": {
        "Straight": name + "High" if live else item, "Slope": name + ("SlopeHigh" if live else "Slope")}}


def near(x, y, z, face, include):
    return {"Position": {"X": x, "Y": y, "Z": z}, "IncludeOrExclude": "Include" if include else "Exclude",
            "FaceTags": {face: ["RailConnection"]}}


def template():
    """Straight or sloping, and never a curve. A rail with neighbours only at its sides turns to meet them."""
    def side(x, face):
        return {"Type": "Custom", "RequireFaceTagsMatchingRoll": True, "TransformRulesToOrientation": True,
                "YawToApplyAddReplacedBlockType": "Ninety",
                "RulesToMatch": [near(x, 0, 0, face, True), near(0, 0, 1, "North", False), near(0, 0, -1, "South", False)]}
    return {"ConnectsToOtherMaterials": True, "DefaultShape": "Straight", "Shapes": {
        "Straight": {"FaceTags": {"North": ["RailConnection"], "South": ["RailConnection"]},
                     "PatternsToMatchAnyOf": [side(1, "West"), side(-1, "East")]},
        "Slope": {"FaceTags": {"South": ["RailConnection"]}, "PatternsToMatchAnyOf": [
            {"Type": "Custom", "AllowedPatternTransformations": {"MirrorZ": True}, "TransformRulesToOrientation": True,
             "RulesToMatch": [near(0, 1, -1, "South", True)]}]}}}


def build_rails():
    old, b._made[0] = b._made[0], 47400
    try:
        for kind, recipe in RECIPES.items():
            item, looks = f"Signals_{kind}_Rail", {}
            for slope in (False, True):
                for live in (False, True):
                    state = ("Slope" if slope else "") + ("High" if live else "")
                    name = f"{kind}_Rail" + (f"_{state}" if state else "")
                    model = rail(kind, live, slope)
                    model.pack()
                    b.write_report(name, model, px.SIGNALS)
                    model.save(OUT / f"{name}.blockymodel", OUT / f"{name}.png")
                    if not state:
                        b.save_png(b.render_icon(model), b.SIGNALS / f"Common/Icons/ItemsGenerated/{item}.png")
                        held = b.held_item(b.SIGNALS, item, model)
                    ground = {"Down": [{"FaceType": "Full"}]}
                    looks[state] = {
                        "CustomModel": f"Blocks/Infinite/Signals/Rails/{name}.blockymodel",
                        "CustomModelTexture": [{"Texture": f"Blocks/Infinite/Signals/Rails/{name}.png", "Weight": 1}],
                        "HitboxType": "Stairs" if slope else "Rail",
                        "Support": {**ground, **(faces("UpNorth", "South", "DownSouth") if slope
                                                 else faces("North", "DownNorth", "South", "DownSouth"))},
                        "Supporting": faces("UpNorth", "South", "DownSouth") if slope
                                      else faces("North", "DownNorth", "South", "DownSouth"),
                        "Rail": path(.1, 1.1 if slope else .1, slope),
                        "ConnectedBlockRuleSet": joins(item, live),
                        **({"Light": {"Color": "#611"}} if live else {}),
                    }
            write_json(ITEMS / f"{item}.json", {
                "TranslationProperties": {k: f"signals.items.{item}.{k.lower()}" for k in ("Name", "Description")},
                "Categories": ["Infinite.Signals"], "Icon": f"Icons/ItemsGenerated/{item}.png",
                "IconProperties": {"Scale": .6, "Rotation": [22.5, 45, 22.5], "Translation": [0, -8]},
                "PlayerAnimationsId": "Block", **held,
                "Recipe": {"Input": [{"ItemId": i, "Quantity": n} for i, n in recipe], "OutputQuantity": 6,
                           "BenchRequirement": [{"Type": "Crafting", "Id": "Workbench", "Categories": ["Workbench_Tinkering"]}]},
                "BlockType": {
                    "Material": "Solid", "DrawType": "Model", "Opacity": "Transparent", "VariantRotation": "NESW",
                    "BlockSoundSetId": "Metal", "BlockParticleSetId": "Metal", "ParticleColor": "#828282",
                    "Gathering": {"Breaking": {"GatherType": "Benches"}},
                    "BlockEntity": {"Components": {"InfiniteSignalSensor" if kind == "Detector" else "InfiniteSignalTimer": {}}},
                    **looks.pop(""), "State": {"Definitions": looks}},
                "Tags": {"Type": ["Rail"]}})
        write_json(b.SIGNALS / f"Server/Item/CustomConnectedBlockTemplates/{TEMPLATE}.json", template())
    finally:
        b._made[0] = old


if __name__ == "__main__":
    build_rails()
