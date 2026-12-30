"""Regenerate the Stowage workshop, carried items, recipes and inspection renders."""
from functools import lru_cache, partial
from pathlib import Path

import numpy as np
from build import write_report
from infinite_art import pixel as px
from infinite_art.states import visual_states
from infinite_art.model import Box, Model, hitbox_json, save_png, write_json
from infinite_art.render import render_icon, render_preview
from stowage_ui import layout
import stowage_network as network
import stowage_packs as packs
import stowage_fluids as fluids
import stowage_finish as lacquer
import stowage_bulk as bulk
import stowage_fronts as fronts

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
CEDAR = px.Ramp("Smoked cedar", "1E1423 382031 5B3040 834041 AD6250 DB9170".split(), 3)
RAMPS = (OAK, CEDAR, PLUM, HIDE, LINEN, BRASS, IRON, DARK, TEAL)
TRIM = {"Field": PLUM, "Iron": IRON, **packs.METALS}
TIERS = ("Field", "Copper", "Iron", "Gold", "Cobalt", "Adamantite")
SIZES = (27, 45, 54, 81, 108, 132)
LIMITS = ((32, 53, 64, 96, 128, 160), (16, 27, 32, 48, 64, 80),
          (10, 17, 20, 30, 40, 50), (8, 13, 16, 24, 32, 40))


@lru_cache(None)
def finish(ramp, shade=0):
    def paint(face, w, h):
        x, y = px.grid(w, h)
        key = ramp.key + shade
        grain = ramp in (OAK, CEDAR, HIDE) or ramp in lacquer.TIMBERS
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
    paint.shade = shade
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


def chest(tier, join=0):
    metal = TRIM[tier]
    grade = TIERS.index(tier)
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
        parts.append(part("Binding", 7*s, 27.5, 0, 4, 1, 21, metal, 1))
        for t in (-1,1):
            parts.extend([part("Turn", 7*s, 26.5, 11*t, 4, 3, 1, metal, 1),
                          part("Band", 7*s, 14, 11.5*t, 4, 22, 1, metal),
                          part("Loop", 7*s, 18, 12.5*t, 4, 3, 1, metal, 1)])
    for s in (-1, 1):
        if grade >= 1:
            parts.append(part("Shoe", s*11, 2, 11, 6, 2, 2, metal))
        if grade >= 2:
            parts.append(part("Lid guard", s*11.5, 24, 11.5, 5, 2, 1, metal, 1))
        if grade >= 3:
            parts.append(part("Side handle", s*14.5, 15, 0, 1, 4, 10, metal))
        if grade >= 4:
            parts.append(part("Keeper", s*9, 9, 12.5, 6, 3, 1, metal, 1))
        if grade >= 5:
            parts.append(part("Inlay", s*7, 13.5, 12.5, 2, 5, 1, TEAL))
    if join:
        parts.extend([part("Joining boards", 15*join, 12, 0, 2, 11, 22, OAK),
                      part("Paired lid", 15*join, 21.5, 0, 2, 4, 21, OAK, 1)])
        for s in (-1, 1):
            parts.extend([part("Joining strap", 14*join, 12, s*11.5, 4, 3, 1, metal),
                          part("Paired stud", 13*join, 12, s*12.5, 2, 2, 1, BRASS)])
    return parts + [part("Hasp", 0, 17, 11.5, 6, 10, 1, HIDE, -1)] + tag(16, 13)


def pack(iron, canvas=PLUM):
    parts = [part("Body", 0, 11, 0, 18, 19, 12, canvas),
             part("Base", 0, 1, 0, 19, 2, 13, HIDE),
             part("Flap", 0, 18, 7, 20, 6, 2, canvas, 1),
             part("Hem", 0, 14.5, 7, 18, 1, 2, canvas, 2),
             part("Pad", 0, 12, 7, 8, 4, 2, HIDE, -1)]
    for s in (-1,1):
        parts.extend([part("Pocket", 11.5*s, 7, 0, 5, 10, 10, canvas),
                      part("Pocket flap", 12*s, 12.5, 0, 6, 3, 11, canvas, 1),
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


def barrel(tier, wood=OAK, flat=False):
    """Coopered shell. Real steps on all four sides give the hoops an octagonal silhouette."""
    metal = TRIM[tier]
    parts = [part("Staves", 0, 15.5, 0, 26, 29, 26, wood),
             part("Head", 0, 31 if flat else 30, 0, 20 if flat else 24, 2 if flat else 1, 26 if flat else 24, wood if flat else HIDE)]
    for s in (-1, 1):
        for i in range(-2, 3):
            parts.extend([part("Stave", i*4, 16, s*13.5, 4, 30, 1, wood, i%2),
                          part("Stave", s*13.5, 16, i*4, 1, 30, 4, wood, i%2)])
    for y, h in [(2,4), (16,2), (30,4)]:
        for s in (-1, 1):
            parts.extend([part("Hoop", 0, y, s*14.5, 22, h, 1, metal),
                          part("Hoop", s*14.5, y, 0, 1, h, 22, metal)])
            for t in (-1, 1):
                parts.append(part("Clinch", s*12, y, t*12, 4, h, 4, metal, 1))
    if flat:
        for side in (-1, 1):
            parts.append(part("End board", 11.5*side, 31, 0, 3, 2, 20, wood))
    else:
        parts.append(part("Bung", 5, 30.5, -4, 5, 1, 5, BRASS))
    parts.append(part("Badge", 0, 17, 15, 10, 13, 1, HIDE, -1))
    return parts + tag(16, 16)


def trunk(tier):
    metal = TRIM[tier]
    parts = [part("Case", 0, 11, 0, 28, 20, 22, PLUM),
             part("Lower lip", 0, 2.5, 0, 30, 4, 24, HIDE),
             part("Cap", 0, 21, 0, 30, 6, 24, HIDE, 1),
             part("Handle", 0, 27, 0, 12, 2, 4, OAK),
             part("Rail", 0, 17, 0, 30, 2, 24, metal)]
    for s in (-1, 1):
        parts.extend([part("Bail", 6*s, 25.5, 0, 3, 3, 3, metal),
                      part("Strap", s*10, 24.5, 0, 4, 1, 24, metal)])
        for t in (-1, 1):
            parts.extend([part("Binding", s*10, 12.5, t*12, 4, 23, 1, metal),
                          part("Latch", s*10, 16, t*13, 5, 5, 1, BRASS),
                          part("Stud", s*10, 16, t*14, 2, 2, 1, DARK)])
            for y in (2.5, 21):
                parts.append(part("Reinforcement", s*14, y, t*10, 4, 5, 6, metal, 1))
    return parts + tag(10, 12)


def drawer(count, tier=None):
    """+X is on the viewer's left. Keep the centres in step with Fronts.java."""
    wood, rim = (OAK, OAK) if tier is None else (HIDE, TRIM[tier])
    parts = [part("Cabinet", 0, 16, -1 if tier else -1.5, 30 if tier else 32, 32, 28 if tier else 29, wood),
             part("Recess", 0, 16, 13.5, 28, 28, 1, DARK)]
    for s in (-1, 1):
        parts.extend([part("Rail", 0, 16+s*15, 14.5, 32, 2, 3, rim, 1),
                      part("Stile", 15*s, 16, 14.5, 2, 28, 3, rim)])
        if tier is not None:
            for y in (3, 29):
                parts.append(part("Hoop", s*15.5, y, -1, 1, 3, 28, rim))
                if s == 1:
                    parts.append(part("Hoop", 0, y, -15.5, 32, 3, 1, rim))
        for t in (-1, 1):
            parts.append(part("Rivet", s*14, 16+t*14, 16, 2, 2, 1, BRASS, 1))
    for i in range(count):
        wide = count == 1 or (count == 3 and i == 2)
        x, w = (0, 26) if wide else (7 - 14*(i%2), 12)
        y, h = (16, 26) if count < 3 else (23 - 14*(i//2), 12)
        parts.extend([part("Front", x, y, 14.5, w, h, 1, OAK, -1 if tier is None else 0),
                      part("Pull", x, y-h//2+2, 15.5, 10 if wide else 6, 2, 1, BRASS if tier is None else rim, 1)])
        if tier is not None:
            for sign in (-1, 1):
                parts.append(part("End cap", x+sign*(w//2-1), y, 15.5, 2, h, 1, rim))
    return parts


def tape(strong):
    colour = TEAL if strong else LINEN
    parts = [part("End", 9, 6, 0, 12, 2, 7, colour),
             part("Tab", 16, 4, 0, 2, 6, 7, HIDE)]
    for s in (-1, 1):
        parts.extend([part("Roll", 0, 13+s*7, 0, 14, 5, 8, colour),
                      part("Roll", s*7, 13, 0, 5, 9, 8, colour, 1),
                      part("Core", s*4, 13, 0, 1, 7, 8, OAK),
                      part("Core", 0, 13+s*4, 0, 9, 1, 8, OAK)])
        if strong:
            parts.extend([part("Band", s*10, 13, 0, 1, 9, 3, IRON),
                          part("Band", 0, 13+s*10, 0, 14, 1, 3, IRON)])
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
    if kind == "Column_Case":
        return fluids.case(part, OAK, DARK, TEAL, BRASS, LINEN)
    special = network.fitting(kind, part, OAK, PLUM, IRON, BRASS, DARK, TEAL)
    if special:
        return special
    hardware = bulk.item(kind, part, TRIM, OAK, PLUM, BRASS, IRON, DARK, TEAL)
    if hardware:
        return hardware
    if kind == "Finishing_Brush":
        return lacquer.brush(part, PLUM, BRASS, LINEN)
    if kind == "Store_Card":
        return [part("Sleeve", 0, 12, 0, 16, 21, 2, HIDE),
                part("Ledger", 0, 13, 1.5, 14, 17, 1, LINEN),
                part("Clip", -2, 22, 2, 8, 3, 2, BRASS),
                part("Seal", 5, 6, 2.5, 5, 5, 1, TEAL)] + [
                part("Ink", -1, y, 2.5, 10, 1, 1, PLUM) for y in (17, 14, 11)]
    if kind == "Return_Tag":
        return tag(9, 0, 14, 4) + [part("Tab", 0, 18, 0, 6, 4, 2, HIDE),
            part("Cord", 0, 23, 0, 8, 2, 2, HIDE)] + [
            part("Loop", s*4, 21, 0, 2, 2, 2, HIDE) for s in (-1,1)]
    if kind.endswith("_Tape"):
        return tape(kind == "Reinforced_Tape")
    if kind.endswith("_Kit"):
        metal = OAK if kind == "Field_Kit" else TRIM[kind.removesuffix("_Kit")]
        return [part("Case", 0, 9, 0, 18, 14, 10, PLUM),
                part("Lid", 0, 17, 0, 20, 2, 12, metal)] + [
                part("Bar", s*6, 9, 5.5, 3, 14, 1, metal, 1) for s in (-1,1)] + tag(9,7)
    parts = [part("Cassette", 0, 12, 0, 18, 18, 4, PLUM),
             part("Inset", 0, 12, 2.5, 16, 16, 1, DARK)]
    for x in (-6,-2,2,6):
        parts.append(part("Contact", x, 2, 0, 2, 2, 2, BRASS))
    if kind == "Refill":
        parts.extend(packs.refill(part, BRASS, TEAL))
    elif kind == "Pickup":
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
    "Finishing_Bench": ("Hold a Finishing Brush here to design a body and trim or wash a finish.",
                        [(WOOD, 8), (COPPER, 2), (FIBRE, 3)]),
    "Finishing_Brush": ("Save a design at the Finishing Bench. Secondary previews the cost on a store or controller.",
                        [("Ingredient_Stick", 2), (FIBRE, 3), (COPPER, 1)]),
    "Store_Controller": ("Place beside chests and drawers. Use with a Return Tag to preview your trip.", [(WOOD, 4), (STEEL, 2), (COPPER, 2)]),
    **packs.supplies(),
    "Field_Kit": ("Use Secondary on a closed small chest to convert it into a Field Chest or Barrel.",
                  [(WOOD, 4), (FIBRE, 2)]),
    "Store_Card": ("Hold in a store's Settings to write or read a named preset. Carries no inventory.",
                   [(WOOD, 1), (FIBRE, 2), (COPPER, 1)]),
    "Column_Case": ("A sealed stack of liquid stores. Secondary on a solid base previews the whole placement.", []),
    "Packing_Tape": ("Hold and choose Pack in a store's controls to keep its stock and settings.", [(FIBRE, 3), (HIDE_ID, 1)]),
    "Reinforced_Tape": ("Makes four seals for packing loaded stores. Hold, then choose Pack.", [(FIBRE, 6), (STEEL, 1), (HIDE_ID, 2)]),
    "Return_Tag": ("Primary opens your worn or carried pack. Use a controller to bind and preview. Secondary on other inventories previews one stack.", [(COPPER, 2), (FIBRE, 1)]),
    "Pickup": ("Collect matching supplies into a carried pack. Seed it or add a packing list entry.", [(STEEL, 2), (FIBRE, 2)]),
    "Deposit": ("Stow surplus in matching stores. Your packing list sets the reserve.", [(COPPER, 1), (HIDE_ID, 1)]),
    "Restock": ("Collect missing supplies up to the packing list targets.", [(STEEL, 1), (HIDE_ID, 1)]),
}
BLOCKS = {"Store_Controller": controller, "Finishing_Bench": partial(lacquer.bench, part, OAK, PLUM, BRASS, IRON, LINEN)}
for i, tier in enumerate(TIERS):
    kit = tier + "_Kit"
    if i:
        ITEMS[kit] = (f"Upgrade to {tier}. Primary selects a carried box or pack. Secondary previews a placed store or small chest. Pairs need two kits.",
                      [("Ingredient_Bar_" + tier, 4), (HIDE_ID, 2)])
    cost = [("Stowage_" + kit, 1)] if i else []
    for suffix, builder, bill, hint in [
        ("Chest", chest, [(WOOD, 8), (FIBRE, 2)], "Join a neighbouring matching chest in Controls."),
        ("Barrel", barrel, [(WOOD, 7), (COPPER, 1)], "Turn the barrel in Controls. No lid clearance needed."),
        ("Travel_Trunk", trunk, [(WOOD, 6), (HIDE_ID, 4)], "Primary to open while held. Keeps contents on break.")]:
        key = tier + "_" + suffix
        BLOCKS[key] = partial(builder, tier)
        ITEMS[key] = (f"{SIZES[i]} slots. {hint}", bill + cost)
    for n, limits in enumerate(LIMITS, 1):
        key = f"{tier}_Limited_Barrel_{n}"
        BLOCKS[key] = partial(drawer, n, tier)
        ITEMS[key] = (f"{limits[i]} stacks per compartment. Aim at a front or select one in Controls. Crouch + Use to store a stack, empty hand to take. Aim at the pull for one.",
                      [(WOOD, 7), (COPPER, n), (FIBRE, 2)] + cost)
        if not i:
            key = "Drawer" if n == 1 else f"Drawer_{n}"
            BLOCKS[key] = partial(drawer, n)
            ITEMS[key] = (f"{limits[i]} stacks per front. Lock a sample to remember it when empty. Crouch + Use to store a stack, empty hand to take. Aim at the pull for one.",
                          [(WOOD, 6), (COPPER, n)])


bulk.register(ITEMS, BLOCKS, part, drawer, OAK, PLUM, IRON, BRASS, DARK, TEAL)
network.register(ITEMS, BLOCKS, part, OAK, PLUM, IRON, BRASS, DARK, TEAL)
VESSELS = fluids.register(ITEMS, BLOCKS, part, {tier: TRIM[tier] for tier in TIERS}, OAK, DARK, BRASS, LINEN)


def finishes(name, base, model, atlas):
    """Keep the same physical ID, hitbox and inventory for all cosmetic states."""
    tier = name.split("_")[0]
    if name.endswith("_Barrel"):
        variants = {"Flat": barrel(tier, OAK, True), "Cedar": barrel(tier, CEDAR),
                    "CedarFlat": barrel(tier, CEDAR, True)}
    elif name.endswith("_Chest"):
        variants = {"JoinEast": chest(tier, 1), "JoinWest": chest(tier, -1)}
    elif name == "Finishing_Bench":
        return None
    else:
        variants = {}
    definitions = {}
    atlas.add(definitions, name, "Default", model)
    if name == "Drawer":
        fronts.install(definitions, COMMON)
    for state, parts in variants.items():
        path = base + "_" + state
        model = Model(parts)
        model.pack()
        write_report(name + "_" + state, model, RAMPS + tuple(packs.METALS.values()))
        write_json(COMMON / (path + ".blockymodel"), model.to_json())
        save_png(model.texture, COMMON / (path + ".png"))
        definitions[state] = dict(CustomModel=path + ".blockymodel",
                                  CustomModelTexture=[dict(Texture=path + ".png", Weight=1)])
        atlas.add(definitions, name, state, model)
    return visual_states("Stowage_" + name, definitions)


def generate():
    RENDERS.mkdir(parents=True, exist_ok=True)
    layout(COMMON / "UI/Custom/Pages/Infinite")
    fluids.layout(COMMON / "UI/Custom/Pages/Infinite")
    lacquer.layout(COMMON / "UI/Custom/Pages/Infinite")
    network.layout(COMMON / "UI/Custom/Pages/Infinite")
    atlas = lacquer.Atlas()
    tanks = lacquer.Atlas(lacquer.FOLDER + "/Liquid")
    language = ["# Infinite Stowage", "interactionHints.open = Press [{key}] to open", ""]
    for name, (description, bill) in ITEMS.items():
        key = "Stowage_" + name
        block = name in BLOCKS
        bag = name.endswith("_Pack")
        if bag:
            model = packs.wearable(name.removesuffix("_Pack"), pack, part, HIDE, BRASS, IRON, LINEN)
        else:
            model = Model(BLOCKS[name]() if block else fitting(name))
        model.pack()
        write_report(key, model, RAMPS + tuple(packs.METALS.values()) + (fluids.GLASS,) + tuple(lacquer.RAMPS.values()))
        base = ("Blocks" if block else "Items") + "/Infinite/Stowage/" + name
        icon = f"Icons/ItemsGenerated/{key}.png"
        write_json(COMMON / (base+".blockymodel"), packs.encode(model) if bag else model.to_json())
        image = model.texture
        if not block:
            height, width = image.shape[:2]
            image = np.pad(image, ((0, -height % 32), (0, -width % 32), (0, 0)))
        save_png(image, COMMON / (base+".png"))
        yaw = 148 if bag else -32 if block else -22
        save_png(render_icon(model, yaw=yaw, pitch=22 if block else 14), COMMON / icon)
        render_preview(model, 320, yaw, 20, background="#172030", supersample=2).save(RENDERS / (name+".png"))
        language += [f"items.{key}.name = {name.replace('_', ' ')}", f"items.{key}.description = {description}"]
        data = dict(TranslationProperties=dict(Name=f"stowage.items.{key}.name", Description=f"stowage.items.{key}.description"),
                    Categories=["Infinite.Logistics" if block else "Infinite.Tools"], Icon=icon,
                    IconProperties=dict(Scale=.58823 if block else 1, Rotation=[22.5,45,22.5], Translation=[0,-14 if block else -3]),
                    MaxStack=1 if name.endswith("_Trunk") else 64 if block or name == "Obsidian" or name.endswith(("_Bundle", "_Crate"))
                        else 16 if name.endswith(("_Kit", "_Tape")) or name.startswith(("Capacity_", "Drawer_")) else 1,
                    PlayerAnimationsId="Block" if block else "Item")
        if bill:
            ingredients = [{("ResourceTypeId" if item == WOOD else "ItemId"):item, "Quantity":count} for item, count in bill]
            bench = dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])
            data["Recipe"] = dict(Input=ingredients, OutputQuantity=4 if name == "Reinforced_Tape" else 1, BenchRequirement=[bench])
        if block:
            bounds = [((-15, 0, -13), (15, 28, 14))] if name.endswith("_Chest") else [((-16, 0, -16), (16, 32, 16))]
            if name == "Wall_Link":
                bounds = [((-12, 5, -16), (12, 27, -7))]
            write_json(RES / f"Server/Item/Block/Hitboxes/Infinite/{key}.json", hitbox_json(bounds))
            use = dict(Type="OpenCustomUI", Page=dict(Id="StowageStore"))
            data.update(Tags=dict(Infinite=["ItemPort"]), BlockType=dict(
                Material="Solid", DrawType="Model", Opacity="Transparent", CustomModel=base+".blockymodel",
                CustomModelTexture=[dict(Texture=base+".png", Weight=1)], VariantRotation="NESW",
                BlockSoundSetId="Wood", BlockParticleSetId="Wood", ParticleColor="#B87333",
                Gathering=dict(Breaking=dict(GatherType="Benches")), HitboxType=key, InteractionHitboxType=key,
                BlockEntity=dict(Components=dict(StowageCabinet=dict(Kind=key))), InteractionHint="stowage.interactionHints.open",
                Interactions=dict(Use=dict(RequireNewClick=True, Interactions=[use]))))
            states = finishes(name, base, model, tanks if name.endswith("_Cistern") else atlas)
            if states:
                data["BlockType"]["State"] = states
            if name in ("Store_Controller", "Store_Input", "Store_Output", "Store_IO", "Store_Access"):
                data["Tags"]["Infinite"].append("FluidPort")
            if name in network.NODES:
                if name in ("Store_Connector", "Wall_Link"):
                    data.pop("Tags")
                if name != "Store_Access":
                    use["Page"]["Id"] = "StowageNetwork"
            elif name not in ("Store_Controller", "Finishing_Bench"):
                data["BlockType"]["Gathering"]["Breaking"]["DropList"] = "Empty"
            if name == "Finishing_Bench":
                data.pop("Tags")
                use["Page"]["Id"] = "StowageFinishing"
                data["BlockType"]["BlockEntity"]["Components"] = dict(StowageFinishingTable={})
            if name in VESSELS:
                data["Tags"] = dict(Infinite=["FluidPort"])
                data["MaxStack"] = 1
                use["Page"]["Id"] = "StowageCistern"
                data["BlockType"]["BlockEntity"]["Components"] = dict(StowageCistern=dict(Kind=key))
                if name.endswith("_Cistern"):
                    data["BlockType"].update(BlockSoundSetId="Metal", BlockParticleSetId="Metal", ParticleColor="#175174")
            if name.endswith("_Barrel") or "Drawer" in name or "_Limited_Barrel_" in name:
                data["BlockType"]["VariantRotation"] = "All"
            if name.endswith("_Trunk"):
                data["Tags"]["Infinite"].append("PortableStorage")
                data["Interactions"] = dict(Primary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageOpenTrunk")]))
        else:
            data.update(Model=base+".blockymodel", Texture=base+".png", ItemSoundSetId="ISS_Items_Ingots", DropOnDeath=True)
            if name == "Column_Case":
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageDeployColumn")]))
            if name in ("Linking_Tool", "Link_Key"):
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageLink")]))
            if name == "Range_Fitting":
                data["MaxStack"] = 16
            if name.endswith("_Kit"):
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageConvert")]))
            if bag:
                packs.equip(data)
                ground = packs.placed(model)
                ground.pack()
                write_report(key + "_Placed", ground, RAMPS + tuple(packs.METALS.values()))
                path = "Blocks/Infinite/Stowage/" + name
                write_json(COMMON / (path + ".blockymodel"), ground.to_json())
                save_png(ground.texture, COMMON / (path + ".png"))
                write_json(RES / f"Server/Item/Block/Hitboxes/Infinite/{key}.json",
                           hitbox_json([((-15, 0, -6), (15, 21, 11)), ((-12, 21, -5), (12, 31, 7))]))
                data["BlockType"] = dict(Material="Solid", DrawType="Model", Opacity="Transparent",
                    CustomModel=path + ".blockymodel", CustomModelTexture=[dict(Texture=path + ".png", Weight=1)],
                    VariantRotation="NESW", BlockSoundSetId="Wood", BlockParticleSetId="Wood", ParticleColor="#593858",
                    Gathering=dict(Breaking=dict(GatherType="Benches", DropList="Empty")),
                    HitboxType=key, InteractionHitboxType=key,
                    BlockEntity=dict(Components=dict(StowagePlacedPack=dict(Kind=key))),
                    InteractionHint="stowage.interactionHints.open",
                    Interactions=dict(Use=dict(RequireNewClick=True, Interactions=[
                        dict(Type="OpenCustomUI", Page=dict(Id="StowageStore"))])))
            elif name in ("Pickup", "Deposit", "Restock", "Refill"):
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseFitting")]))
            elif name == "Finishing_Brush":
                data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseBrush")]))
            elif name == "Return_Tag":
                data["Interactions"] = dict(Primary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageOpenPack")]),
                                            Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseTag")]))
        write_json(RES / f"Server/Item/Items/Infinite/{key}.json", data)
    tanks.write(COMMON, RENDERS, finish, RAMPS + tuple(packs.METALS.values()) + (fluids.GLASS,))
    atlas.write(COMMON, RENDERS, finish, RAMPS + tuple(packs.METALS.values()) + (fluids.GLASS,))
    path = RES / "Server/Languages/en-US/stowage.lang"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(language)+"\n", encoding="utf-8", newline="\n")
    from stowage_gear import generate as gear
    gear(RES, RENDERS)
    from stowage_canvas import generate as canvas
    canvas(RES, RENDERS)
    from stowage_wilds import generate as wilds
    wilds(RES, RENDERS)
    from stowage_services import generate as services
    services(RES, RENDERS)
    from stowage_processing import generate as processing
    processing(RES, RENDERS)
    from stowage_refit import interactions
    interactions(RES)


if __name__ == "__main__":
    generate()
