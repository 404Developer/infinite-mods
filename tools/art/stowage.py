"""Regenerate the Stowage workshop, carried items, recipes and inspection renders."""
from functools import lru_cache
from pathlib import Path

import numpy as np
from build import write_report
from infinite_art import pixel as px
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.render import render_icon, render_preview
from stowage_ui import layout

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "mods/stowage/src/main/resources"
COMMON = RES / "Common"
RENDERS = ROOT / "build/stowage/previews"

OAK = px.Ramp("Oiled oak", "432119 73391F 995024 B87333 DF9645 F8C568".split(), 3)
PLUM = px.Ramp("Plum canvas", "241628 41213D 593858 803E65 A35677 D68796".split(), 2)
HIDE = px.Ramp("Russet leather", "30171A 5B2B1C 8F4125 BE6032 E38B4B".split(), 2)
LINEN = px.Ramp("Linen", "70402D AB7447 DAA568 F2D5A1 F2E9D6".split(), 3)
BRASS = px.Ramp("Tag brass", "65300F A96812 D4AF37 FFCE50 FFF199".split(), 2)
IRON = px.STEEL
DARK = px.GRAPHITE
TEAL = px.TEAL
RAMPS = (OAK, PLUM, HIDE, LINEN, BRASS, IRON, DARK, TEAL)


@lru_cache(None)
def finish(ramp, shade=0):
    def paint(face, w, h):
        x, y = px.grid(w, h)
        key = ramp.key + shade
        grain = ramp in (OAK, HIDE)
        t = key + px.tiles(x, y, 31, tw=6 if grain else 3, th=2, p=.24).astype(int)
        if grain:
            t[((x + y*7) % 19 < 4) & (y % 3 == 1)] -= 1
        # Staggered stitches and grain breaks prevent broad uniform patches in the shadows.
        t[((x + (y//4)*5) % 7 == 0) & (y % 5 == 0)] = key + 1
        image = px.image(ramp, t)
        if min(w, h) >= 2:
            px.border(image, ramp, 0, 0, w-1, h-1, key+1, key, key-1, key-1)
        if ramp in (BRASS, IRON, TEAL) or min(w, h) > 3:
            image[0, :min(2,w), :3] = ramp(key+2)
        return image
    return paint


def part(name, x, y, z, w, h, d, ramp, shade=0):
    return Box(name, (x, y, z), size=(w, h, d), paint=finish(ramp, shade),
               shading="fullbright" if ramp == TEAL else "standard")


def tag(y, z, width=8, hole=2):
    """Clipped shoulders and an actual square hole, even on the little buckles."""
    bar = (width-hole)//2
    return [part("Foot", 0, y-hole/2-bar/2, z, width, bar, 2, BRASS),
            part("Shoulder", 0, y+hole/2+1, z, width, 2, 2, BRASS),
            part("Bevel", 0, y+hole/2+2.5, z, width-2, 1, 2, BRASS, 1),
            part("Neck", 0, y+hole/2+4, z, width-4, 2, 2, BRASS)] + [
            part("Cheek", s*(bar+hole)/2, y, z, bar, hole, 2, BRASS, 1) for s in (-1,1)]


def chest():
    parts = [part("Dark seam", 0, 15, 0, 27, 21, 21, HIDE, -1),
             part("Cap", 0, 26, 0, 25, 2, 19, OAK, 1)]
    for i, y in enumerate([5.5, 10.5, 15.5, 22]):
        parts.append(part("Oak board", 0, y, 0, 28, 5 if i < 3 else 6, 22, OAK, i % 2))
    for s in (-1, 1):
        for t in (-1, 1):
            parts.append(part("Foot", 11*s, 1.5, 8*t, 5, 3, 5, OAK))
            for y in (5,21):
                parts.extend([part("Corner", 14.5*s, y, 9*t, 1, 4, 6, DARK, 1),
                              part("Plate", 12*s, y, 11.5*t, 4, 4, 1, DARK, 1),
                              part("Pin", 12*s, y, 12.5*t, 2, 2, 1, IRON)])
        parts.append(part("Binding", 7*s, 27.5, 0, 4, 1, 21, PLUM, 1))
        for t in (-1,1):
            parts.extend([part("Turn", 7*s, 26.5, 11*t, 4, 3, 1, PLUM, 1),
                          part("Band", 7*s, 14, 11.5*t, 4, 22, 1, PLUM),
                          part("Loop", 7*s, 18, 12.5*t, 4, 3, 1, PLUM, 1)])
    return parts + [part("Hasp", 0, 17, 11.5, 6, 10, 1, HIDE, -1)] + tag(16, 13)


def pack(iron):
    parts = [part("Body", 0, 11, 0, 18, 19, 12, PLUM),
             part("Base", 0, 1, 0, 19, 2, 13, HIDE),
             part("Flap", 0, 18, 7, 20, 6, 2, PLUM, 1),
             part("Hem", 0, 14.5, 7, 18, 1, 2, PLUM, 2),
             part("Pad", 0, 12, 7, 8, 4, 2, HIDE, -1)]
    for s in (-1,1):
        parts.extend([part("Pocket", 11.5*s, 7, 0, 5, 10, 10, PLUM),
                      part("Pocket flap", 12*s, 12.5, 0, 6, 3, 11, PLUM, 1),
                      part("Latch", 12*s, 9.5, 5.5, 3, 3, 1, HIDE),
                      part("Stud", 12*s, 10, 6.5, 2, 2, 1, IRON if iron else BRASS),
                      part("Strap", 6*s, 8, 7, 3, 12, 2, HIDE),
                      part("Flap strap", 6*s, 19.5, 8.5, 3, 4, 1, HIDE, 1),
                      part("Buckle", 6*s, 16.5, 9, 3, 2, 2, IRON if iron else HIDE, 1),
                      part("Shoulder loop", 6*s, 12, -10, 3, 16, 2, HIDE),
                      part("Upper loop", 6*s, 19, -7.5, 3, 3, 3, HIDE),
                      part("Lower loop", 6*s, 5, -7.5, 3, 2, 3, HIDE)])
        if iron:
            parts.extend([part("Shoe", 7*s, 2, 8.5, 5, 4, 1, IRON),
                          part("Brace", 8*s, 7, 8.5, 1, 6, 1, IRON),
                          part("Rivet", 7*s, 3, 9.5, 1, 1, 1, LINEN)])
    for x, width, material in [(0,9,LINEN),(-6,3,HIDE),(6,3,HIDE),(-9,3,LINEN),(9,3,LINEN)]:
        for y, height, depth in [(26,6,10),(22,2,8),(30,2,8)]:
            parts.append(part("Roll", x, y, 0, width, height, depth, material))
    for s in (-1,1):
        parts.extend([part("Fold", 11*s, 26, 0, 1, 5, 6, LINEN, -1),
                      part("Fold end", 12*s, 26, 0, 1, 3, 4, LINEN),
                      part("Tie", 6*s, 22, 6, 3, 2, 2, HIDE)])
    return parts + tag(12, 9)


def drawer():
    parts = [part("Cabinet", 0, 16, -1.5, 32, 32, 29, OAK),
             part("Recess", 0, 16, 13.5, 28, 28, 1, HIDE, -2),
             part("Front", 0, 16, 14.5, 26, 26, 1, OAK, -1),
             part("Pull", 0, 7, 15.5, 10, 3, 1, BRASS, 1)]
    for s in (-1,1):
        parts.extend([part("Rail", 0, 16+s*15, 14.5, 32, 2, 3, OAK, 1),
                      part("Stile", 15*s, 16, 14.5, 2, 28, 3, OAK),
                      part("Pin", 7*s, 7, 15.5, 2, 2, 1, BRASS)])
    return parts


def controller():
    parts = [part("Cabinet", 0, 16, -1, 30, 30, 28, OAK),
             part("Enamel", 0, 16, 13.5, 26, 26, 1, PLUM),
             part("Branch", 0, 17, 14.5, 17, 1, 1, BRASS, 1),
             part("Stem", 0, 15.5, 14.5, 1, 2, 1, BRASS)]
    for s in (-1,1):
        parts.extend([part("Rail", 0, 16+s*14.5, 0, 26, 3, 32, DARK, 1),
                      part("Pillar", 14.5*s, 16, 14, 3, 32, 4, DARK, 1),
                      part("Post", 14.5*s, 16, -14, 3, 32, 4, DARK, 1)])
        for t in (-1,1):
            parts.append(part("Rim", 14.5*s, 16+t*14.5, 0, 3, 3, 24, DARK, 1))
    for x in (-8,0,8):
        parts.extend([part("Channel", x, 19, 14.5, 1, 3, 1, BRASS),
                      part("Lamp", x, 23.5, 14.5, 6, 6, 1, DARK),
                      part("Lens", x, 23.5, 15.5, 4, 4, 1, TEAL)])
    return parts + tag(9, 15)


def fitting(kind):
    if kind == "Return_Tag":
        return tag(9, 0, 14, 4) + [part("Tab", 0, 18, 0, 6, 4, 2, HIDE),
            part("Cord", 0, 23, 0, 8, 2, 2, HIDE)] + [
            part("Loop", s*4, 21, 0, 2, 2, 2, HIDE) for s in (-1,1)]
    if kind == "Iron_Kit":
        return [part("Case", 0, 9, 0, 18, 14, 10, PLUM),
                part("Lid", 0, 17, 0, 20, 2, 12, IRON)] + [
                part("Bar", s*6, 9, 5.5, 3, 14, 1, IRON, 1) for s in (-1,1)] + tag(9,7)
    parts = [part("Cassette", 0, 12, 0, 18, 18, 4, PLUM),
             part("Inset", 0, 12, 2.5, 16, 16, 1, DARK)]
    for x in (-6,-2,2,6):
        parts.append(part("Contact", x, 2, 0, 2, 2, 2, BRASS))
    if kind == "Pickup":
        parts.append(part("Yoke", 0, 8, 4, 12, 4, 2, HIDE, 1))
        for s in (-1,1):
            parts.extend([part("Pole", 4*s, 12, 4, 4, 4, 2, HIDE, 1),
                          part("Cap", 4*s, 16, 4, 4, 4, 2, IRON, 1)])
    else:
        sign = 1 if kind == "Restock" else -1
        ramp = TEAL if sign == 1 else BRASS
        parts.append(part("Shaft", 0, 12-3*sign, 4, 4, 6, 2, ramp))
        for i in range(3):
            parts.append(part("Point", 0, 12+(2*i+1)*sign, 4, 12-4*i, 2, 2, ramp))
    return parts


WOOD = "Wood_Planks"
COPPER = "Ingredient_Bar_Copper"
STEEL = "Ingredient_Bar_Iron"
FIBRE = "Ingredient_Fibre"
HIDE_ID = "Ingredient_Leather_Light"
ITEMS = {
    "Field_Chest": ("Store 27 stacks. Use to open and transfer supplies.", [(WOOD, 8), (FIBRE, 2)]),
    "Drawer": ("Store 32 stacks of one variant. Lock the sample to remember it when empty.", [(WOOD, 6), (COPPER, 1)]),
    "Store_Controller": ("Place beside chests and drawers. Use with a Return Tag to preview your trip.", [(WOOD, 4), (STEEL, 2), (COPPER, 2)]),
    "Field_Pack": ("Secondary opens 27 slots. Fit one module or apply an Iron Kit.", [(HIDE_ID, 4), (FIBRE, 6)]),
    "Iron_Pack": ("Secondary opens 54 slots and two sockets. Upgrade a Field Pack with an Iron Kit.", []),
    "Iron_Kit": ("Open a Field Pack and click this kit to reinforce it without unpacking.", [(STEEL, 4), (HIDE_ID, 2)]),
    "Return_Tag": ("Use a Store Controller to bind and preview. Secondary on other inventories previews one stack.", [(COPPER, 2), (FIBRE, 1)]),
    "Pickup": ("Collect matching supplies into a carried pack. Seed it or add a packing list entry.", [(STEEL, 2), (FIBRE, 2)]),
    "Deposit": ("Stow surplus in matching stores. Your packing list sets the reserve.", [(COPPER, 1), (HIDE_ID, 1)]),
    "Restock": ("Collect missing supplies up to the packing list targets.", [(STEEL, 1), (HIDE_ID, 1)]),
}
BLOCKS = {"Field_Chest": chest, "Drawer": drawer, "Store_Controller": controller}


def generate():
    RENDERS.mkdir(parents=True, exist_ok=True)
    layout(COMMON / "UI/Custom/Pages/Infinite")
    language = ["# Infinite Stowage", "interactionHints.open = Press [{key}] to open", ""]
    for name, (description, bill) in ITEMS.items():
        key = "Stowage_" + name
        block = name in BLOCKS
        bag = name.endswith("_Pack")
        model = Model(BLOCKS[name]() if block else pack(name == "Iron_Pack") if bag else fitting(name))
        model.pack()
        write_report(key, model, RAMPS)
        base = ("Blocks" if block else "Items") + "/Infinite/Stowage/" + name
        icon = f"Icons/ItemsGenerated/{key}.png"
        write_json(COMMON / (base+".blockymodel"), model.to_json())
        image = model.texture
        if not block:
            height, width = image.shape[:2]
            image = np.pad(image, ((0, -height % 32), (0, -width % 32), (0, 0)))
        save_png(image, COMMON / (base+".png"))
        yaw = -32 if block or bag else -22
        save_png(render_icon(model, yaw=yaw, pitch=22 if block else 14), COMMON / icon)
        render_preview(model, 320, yaw, 20, background="#172030", supersample=2).save(RENDERS / (name+".png"))
        language += [f"items.{key}.name = {name.replace('_', ' ')}", f"items.{key}.description = {description}"]
        data = dict(TranslationProperties=dict(Name=f"stowage.items.{key}.name", Description=f"stowage.items.{key}.description"),
                    Categories=["Infinite.Logistics" if block else "Infinite.Tools"], Icon=icon,
                    IconProperties=dict(Scale=.58823 if block else 1, Rotation=[22.5,45,22.5], Translation=[0,-14 if block else -3]),
                    MaxStack=64 if block else 1, PlayerAnimationsId="Block" if block else "Item")
        if bill:
            ingredients = [{("ResourceTypeId" if item == WOOD else "ItemId"):item, "Quantity":count} for item, count in bill]
            bench = dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])
            data["Recipe"] = dict(Input=ingredients, OutputQuantity=1, BenchRequirement=[bench])
        if block:
            bounds = [((-15, 0, -13), (15, 28, 14))] if name == "Field_Chest" else [((-16, 0, -16), (16, 32, 16))]
            write_json(RES / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
            use = dict(Type="OpenCustomUI", Page=dict(Id="StowageStore"))
            data.update(Tags=dict(Infinite=["ItemPort"]), BlockType=dict(
                Material="Solid", DrawType="Model", Opacity="Transparent", CustomModel=base+".blockymodel",
                CustomModelTexture=[dict(Texture=base+".png", Weight=1)], VariantRotation="NESW",
                BlockSoundSetId="Wood", BlockParticleSetId="Wood", ParticleColor="#B87333",
                Gathering=dict(Breaking=dict(GatherType="Benches")), HitboxType=key, InteractionHitboxType=key,
                BlockEntity=dict(Components=dict(StowageCabinet=dict(Kind=key))), InteractionHint="stowage.interactionHints.open",
                Interactions=dict(Use=dict(RequireNewClick=True, Interactions=[use]))))
        else:
            data.update(Model=base+".blockymodel", Texture=base+".png", ItemSoundSetId="ISS_Items_Ingots", DropOnDeath=True)
            if bag:
                data["Tags"] = dict(Infinite=["PortableStorage"])
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageOpenPack")]))
            elif name == "Return_Tag":
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseTag")]))
        write_json(RES / f"Server/Item/Items/Infinite/{key}.json", data)
    path = RES / "Server/Languages/en-US/stowage.lang"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(language)+"\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate()
