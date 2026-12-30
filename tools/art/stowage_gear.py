"""Original brass-contact fittings. Each role carries its own raised tool mark."""
import numpy as np
from infinite_art.model import Model, save_png, write_json
from infinite_art.render import render_icon, render_preview
from build import write_report
import stowage as art

BLANK = "Stowage_Blank_Fitting"
GOLD = "Ingredient_Bar_Gold"
GLASS = "Ingredient_Crystal_Blue"
RECIPES = {
    "Infinite_Supply": ("Server-issued. Set aside one plain item and draw copies in Adventure with a survival grant.", []),
    "Creative_Supply": ("Operator fitting for Creative mode. Select one plain item in cargo to seed a private supply.", []),
    "Blank_Fitting": ("A brass contact plate for crafting fittings.", [(art.COPPER, 1), (art.FIBRE, 2)]),
    "Input_Filter": ("Limit incoming items by sample or existing stock.", [(BLANK, 1), (art.HIDE_ID, 1)]),
    "Output_Filter": ("Filter outgoing automation and supply transfers.", [(BLANK, 1), (art.STEEL, 1)]),
    "Magnet": ("Collect eligible nearby loose items. Choose samples in Fittings.", [(BLANK, 1), (art.STEEL, 3), (GLASS, 1)]),
    "Fibre_Bale": ("Four Fibre. Use a Compactor or a two-form compacting drawer to unpack it.", [(art.FIBRE, 4)]),
    "Pressed_Felt": ("Four fibre bales pressed into felt. This conversion is irreversible.", [("Stowage_Fibre_Bale", 4)]),
    "Reel_Player": ("Load one Field Reel from cargo and listen in Fittings. Right-click the reel to return it.",
                     [(BLANK, 1), (art.COPPER, 3), (GLASS, 1)]),
    "Advanced_Reel_Player": ("Load a playlist of twelve Field Reels. Choose shuffle, repeat or a starting slot.",
                              [("Stowage_Reel_Player", 1), (GOLD, 3), (GLASS, 3)]),
    "Field_Reel_Rain": ("Rain on Canvas. Select this reel in cargo with a Reel Player fitted.",
                        [(art.FIBRE, 2), (art.COPPER, 1), (GLASS, 1)]),
    "Field_Reel_Hearth": ("Hearth Embers. A reel of fire and crackling timber.",
                          [(art.FIBRE, 2), (art.COPPER, 1), (art.WOOD, 2)]),
    "Field_Reel_Shore": ("Pebble Shore. A reel of surf on small stones.",
                         [(art.FIBRE, 2), (art.COPPER, 1), (art.STEEL, 1)]),
    "Compression": ("Link consecutive cargo slots for reversible forms of one balance. Empty them to unlink.",
                    [(BLANK, 1), (art.STEEL, 2), (GLASS, 2), ("Stowage_Fibre_Bale", 1)]),
    "Compactor": ("Press reversible batches of four. Choose filters and hand or automatic input in Fittings.",
                  [(BLANK, 1), ("Stowage_Pressed_Felt", 1), (art.COPPER, 2)]),
    "Disposal": ("Discard selected new items after reviewing the rule. Disabled on installation.",
                 [(BLANK, 1), (art.STEEL, 3), (art.COPPER, 2)]),
    "Hopper": ("Pull from above and push below a store. Set the rate and batch in Transfer settings.",
               [(BLANK, 1), (art.STEEL, 4), (art.COPPER, 1)]),
    "Pump": ("Connect tanks, or fit a pack reservoir. Choose faces, held buckets or sources in Transfer settings.",
             [(BLANK, 1), (art.COPPER, 4), (art.STEEL, 2)]),
    "Reservoir": ("Trade nine pack slots for 8,000 mB. Select in Fittings, then click a container in cargo or inventory.",
                  [(BLANK, 1), (art.COPPER, 4), (GLASS, 2)]),
    "Advanced_Reservoir": ("Trade nine pack slots for 32,000 mB. Right-click cargo in Fittings to set the container slot.",
                           [("Stowage_Reservoir", 1), (GOLD, 4), (GLASS, 4)]),
    "Energy_Cell": ("Trade nine pack slots for 100,000 E. Accepts cables while placed. Click a tool in cargo or inventory to charge it.",
                    [(BLANK, 1), (art.STEEL, 4), (GLASS, 3)]),
    "Advanced_Energy_Cell": ("Trade nine pack slots for 500,000 E. Right-click cargo in Fittings to set the charging slot.",
                             [("Stowage_Energy_Cell", 1), (GOLD, 5), (GLASS, 5)]),
    "Tool_Selector": ("Aim and use Select Tool to swap a tool or weapon. Right-click cargo in Fittings for manual selection.",
                      [(BLANK, 1), (art.STEEL, 2), (art.HIDE_ID, 2)]),
    "Nesting": ("Carry one level of packs. Right-click a child to open it. Choose pickup order in Fittings.",
                [(BLANK, 1), (art.HIDE_ID, 4), (GOLD, 2)]),
    "Protection": ("Protect a dropped or placed pack. Removing this fitting restores normal handling.",
                   [(BLANK, 1), (art.STEEL, 3), ("Ingredient_Fire_Essence", 1)]),
}
FILTERS = ("Pickup", "Deposit", "Restock", "Refill", "Input_Filter", "Output_Filter", "Magnet", "Tool_Selector", "Hopper", "Pump", "Disposal", "Compactor")
for role in FILTERS:
    samples = {"Refill": "Twelve", "Tool_Selector": "Eight"}.get(role, "Sixteen")
    RECIPES["Advanced_" + role] = (
        f"{samples} samples and category, source, data, durability and tag matching. Configure in Fittings.",
        [("Stowage_" + role, 1), (GOLD, 1), (GLASS, 1)])

RECIPES["Advanced_Compactor"] = ("Press reversible batches, including registered recipes. Enable irreversible felt separately.",
                                 RECIPES["Advanced_Compactor"][1])
RECIPES["Advanced_Disposal"] = ("Review a nine-sample filter before enabling deletion. Disabled on installation.",
                                RECIPES["Advanced_Disposal"][1])

RECIPES["Advanced_Hopper"] = ("Control all six faces with separate filters and larger, faster batches.",
                              RECIPES["Advanced_Hopper"][1])
RECIPES["Advanced_Pump"] = ("Filter each face. New pack installations drain held containers. Set Hand and world to change this.",
                            RECIPES["Advanced_Pump"][1])
RECIPES["Advanced_Refill"] = ("Set twelve samples. Right-click a sample to choose its destination, including an empty hotbar slot.",
                              RECIPES["Advanced_Refill"][1])


# Number of brass leaves, enamel and material distinguish the stack fittings at icon size.
SCALES = {
    "1_5": ("1.5", "Packs", BLANK, art.FIBRE, 4, 1, art.LINEN),
    "2": ("2", "Stores and packs", BLANK, art.COPPER, 3, 2, art.OAK),
    "3": ("3", "Stores", "Stowage_Stack_2", art.STEEL, 2, 3, art.IRON),
    "4": ("4", "Stores and packs", "Stowage_Stack_2", art.STEEL, 4, 4, art.IRON),
    "8": ("8", "Stores and packs", "Stowage_Stack_4", GOLD, 4, 2, art.BRASS),
    "16": ("16", "Stores and packs", "Stowage_Stack_8", "Ingredient_Bar_Cobalt", 4, 3, art.TEAL),
    "32": ("32", "Stores", "Stowage_Stack_16", "Ingredient_Bar_Adamantite", 4, 4, art.PLUM),
    "Extreme": ("Extreme", "Stores and packs", "Stowage_Stack_32", GLASS, 8, 5, art.LINEN),
    "Divide_8": ("8", "Stores and packs", BLANK, "Stowage_Pressed_Felt", 1, 2, art.CEDAR),
    "Divide_16": ("16", "Stores and packs", "Stowage_Stack_Divide_8", GLASS, 1, 3, art.CEDAR),
    "Divide_32": ("32", "Stores and packs", "Stowage_Stack_Divide_16", GLASS, 2, 4, art.CEDAR),
}
TITLES = {}
for key, (amount, hosts, base, metal, cost, _, _) in SCALES.items():
    name = "Stack_" + key
    reduce = key.startswith("Divide")
    if key == "Extreme":
        TITLES[name], limit = "Extreme Stack", "Holds up to 2,147,483,647 items per stack."
    elif reduce:
        TITLES[name], limit = f"Stack Divider {amount}", f"Divide the stack limit by {amount}, rounded down to at least one."
    else:
        TITLES[name], limit = f"Stack x{amount}", f"Multiply the stack limit by {amount}, rounded down."
    RECIPES[name] = (f"{hosts}. {limit} Tools stay single. Empty excess before downsizing.", [(base, 1), (metal, cost)])


def shape(name):
    kind = name.removeprefix("Advanced_")
    box = art.part
    if kind.startswith("Field_Reel_"):
        enamel = {"Rain": art.TEAL, "Hearth": art.CEDAR, "Shore": art.LINEN}[kind.split("_")[-1]]
        reel = [box("Winding", 0, 11, 0, 14, 14, 6, art.PLUM)]
        for side in (-1, 1):
            reel.extend([box("Hub", 0, 11, 4*side, 19, 12, 2, enamel),
                         box("Upper", 0, 18.5, 4*side, 13, 3, 2, enamel),
                         box("Lower", 0, 3.5, 4*side, 13, 3, 2, enamel),
                         box("Axle", 0, 11, 6*side, 5, 5, 2, art.BRASS)])
            for x, y in ((-6,11), (6,11), (0,17), (0,5)):
                reel.append(box("Notch", x, y, 5.5*side, 3, 3, 1, art.DARK))
        return reel
    if kind == "Fibre_Bale":
        return [box("Spool", x, y, 0, 10, 9, 20, art.OAK, i % 2)
                for i, (x,y) in enumerate(((-5,6), (5,6), (-5,15), (5,15)))] + [
                box("Twine", 0, 10.5, z, 22, 20, 2, art.PLUM) for z in (-6,6)]
    if kind == "Pressed_Felt":
        return [box("Cloth", i-1, 3+3*i, 0, 22, 3, 18, art.PLUM, i % 2) for i in range(3)] + [
                box("Binding", -4, 6, 0, 4, 11, 20, art.TEAL), box("Clasp", -4, 12, 0, 6, 2, 7, art.BRASS)]
    if kind in ("Pickup", "Deposit", "Restock", "Refill"):
        parts = art.fitting(kind)
    else:
        parts = [box("Backplate", 0, 12, 0, 18, 18, 4, art.PLUM),
                 box("Window", 0, 12, 2.5, 16, 16, 1, art.DARK)]
        for x in (-6, -2, 2, 6):
            parts.append(box("Pin", x, 2, 0, 2, 2, 2, art.BRASS))
        def relief(label, x, y, w, h, ramp=art.BRASS, layer=0):
            parts.append(box(label, x, 12 + y, 4 + 2 * layer, w, h, 2, ramp))
        if kind.startswith("Stack_"):
            key = kind.removeprefix("Stack_")
            count, colour = SCALES[key][-2:]
            down = key.startswith("Divide")
            for i in range(count):
                y = -1 + 3*i - (count - 1)*1.5
                relief("Leaf", -3, y, 10, 2, colour)
                relief("Clasp", 0, y, 2, 2, art.BRASS, 1)
            sign = -1 if down else 1
            relief("Stem", 5, -sign, 2, 8, art.TEAL if down else art.LINEN)
            relief("Vane", 5, sign*4, 6, 2)
            relief("Point", 5, sign*6, 2, 2)
            if key == "Extreme":
                relief("Star", -4, -1, 4, 2, art.TEAL, 1)
                relief("Beam", -4, -1, 2, 6, art.TEAL, 2)
        elif kind == "Blank_Fitting":
            for x in (-5, 5):
                for y in (-5, 5):
                    relief("Post", x, y, 2, 2)
            relief("Spindle", 0, 0, 4, 4, art.IRON)
        elif kind.endswith("_Filter"):
            sign = 1 if kind == "Input_Filter" else -1
            metal = art.TEAL if sign > 0 else art.BRASS
            for i in range(3):
                relief("Sieve", 0, sign * (5 - 3 * i), 14 - 4 * i, 2, metal)
            relief("Drop", 0, -5 * sign, 3, 3, art.LINEN)
        elif kind == "Magnet":
            relief("Bridge", -4, 0, 4, 12, art.HIDE)
            for y in (-4, 4):
                relief("Pole", 0, y, 4, 4, art.HIDE)
                relief("Shoe", 4, y, 4, 4, art.LINEN)
            relief("Spark", 4, 0, 2, 2, art.TEAL)
        elif kind == "Nesting":
            relief("Satchel", -1, 1, 12, 12)
            relief("Pocket", -1, 1, 8, 8, art.HIDE, 1)
            relief("Inner", 3, -3, 8, 8, art.TEAL, 2)
            relief("Clasp", 3, -2, 2, 4, art.LINEN, 3)
        elif kind in ("Infinite_Supply", "Creative_Supply"):
            # Twin enamel loops joined under a raised brass keeper.
            glaze = art.TEAL if kind == "Infinite_Supply" else art.LINEN
            for sign in (-1,1):
                relief("Outside", sign*7, 0, 2, 4, glaze)
                for side in (-1,1):
                    relief("Shoulder", sign*5, side*3, 4, 2, glaze)
                    relief("Link", sign*2, side*2, 2, 2, glaze)
            relief("Keeper", 0, 0, 4, 2, art.BRASS, 1)
            if kind == "Creative_Supply":
                relief("Crown", 0, 5, 6, 2, art.BRASS)
                for x in (-3,0,3): relief("Tooth", x, 7, 2, 2, art.BRASS)
            else:
                relief("Pod", 0, -5, 4, 2, art.CEDAR)
                relief("Sprout", 0, -7, 2, 2, art.LINEN)
        elif kind == "Reel_Player":
            for x in (-4, 4):
                relief("Spool", x, 2, 6, 6, art.LINEN)
                relief("Spindle", x, 2, 2, 2, art.TEAL, 1)
            relief("Tape", 0, -3, 12, 2, art.BRASS)
            relief("Start", 0, -6, 4, 2, art.TEAL)
        elif kind == "Compression":
            relief("Pivot", 0, 0, 14, 2)
            for x, size, hue in ((-5, 2, art.LINEN), (0, 4, art.IRON), (5, 4, art.TEAL)):
                relief("Tile", x, 0, size, size, hue, 1)
                relief("Clip", x, 4, 2, 2)
                relief("Clip", x, -4, 2, 2)
        elif kind == "Compactor":
            relief("Piston", 0, 5, 4, 4, art.IRON)
            relief("Platen", 0, 2, 14, 2)
            for x in (-3,3):
                relief("Bale", x, -2, 4, 4, art.TEAL)
            relief("Base", 0, -6, 14, 2, art.IRON)
        elif kind == "Disposal":
            relief("Hinge", 0, 6, 6, 2)
            relief("Lid", 0, 4, 14, 2, art.IRON)
            relief("Bin", 0, -2, 10, 8, art.IRON)
            for x in (-2, 2):
                relief("Slot", x, -2, 2, 4, art.DARK, 1)
        elif kind == "Hopper":
            relief("Rim", 0, 5, 14, 2, art.BRASS)
            for i in range(3):
                relief("Chute", 0, 3-i*2, 12-4*i, 2, art.IRON)
            relief("Outlet", 0, -4, 4, 4, art.TEAL)
        elif kind == "Pump":
            relief("Pipe", 0, 0, 14, 4, art.IRON)
            relief("Rotor", 0, 0, 8, 8, art.BRASS, 1)
            relief("Hub", 0, 0, 4, 4, art.TEAL, 2)
            for sign in (-1, 1):
                relief("Valve", 6*sign, 0, 2, 6, art.LINEN, 1)
        elif kind == "Reservoir":
            relief("Vessel", 0, 0, 10, 12, art.fluids.GLASS)
            for y in (-6, 6):
                relief("Collar", 0, y, 12, 2, art.BRASS, 1)
            for y in (-3, 0, 3):
                relief("Mark", 3, y, 2, 1, art.LINEN, 1)
            relief("Reflection", -3, 1, 1, 6, art.TEAL, 1)
        elif kind == "Energy_Cell":
            relief("Battery", 0, -1, 10, 12, art.IRON)
            relief("Terminal", 0, 6, 6, 2, art.BRASS)
            relief("Core", 0, -1, 8, 10, art.DARK, 1)
            for i in range(3):
                relief("Charge", 0, 2-3*i, 6, 2, art.TEAL if i else art.LINEN, 2)
        elif kind == "Tool_Selector":
            relief("Handle", 0, -1, 3, 12, art.HIDE)
            relief("Pick", 0, 4, 12, 3, art.IRON, 1)
            relief("Heel", 5, 1, 2, 3, art.IRON, 1)
            relief("Wedge", -5, 1.5, 2, 2, art.LINEN, 1)
            relief("Grip", 0, -5, 4, 3, art.TEAL, 1)
            relief("Pin", 0, 4, 2, 2, art.BRASS, 2)
        elif kind == "Protection":
            relief("Shield", 0, 2, 12, 8, art.IRON)
            relief("Heel", 0, -3.5, 8, 3, art.IRON)
            relief("Point", 0, -6, 4, 2, art.IRON)
            relief("Ridge", 0, -0.5, 3, 7, art.BRASS, 1)
            relief("Brow", 0, 4, 10, 2, art.BRASS, 1)
        else:
            raise ValueError(kind)
    if name.startswith("Advanced_"):
        parts.extend([box("Gold rail", 0, 22, 1, 20, 2, 5, art.BRASS),
                      box("Glass stud", 0, 22, 4.5, 6, 3, 2, art.TEAL)])
        for x in (-9, 9):
            parts.append(box("Shoulder", x, 19, 1, 2, 4, 5, art.BRASS))
    return parts


def generate(res, renders):
    common = res / "Common"
    renders.mkdir(parents=True, exist_ok=True)
    lang = ["# Infinite Stowage fittings"]
    shortcuts = [
            ("Open_Pack", "I", "Open Pack", "Open the held, worn or first carried Stowage pack."),
            ("Select_Tool", "Y", "Select Tool", "Use a fitted pack to select a tool or weapon for the target."),
            ("Toggle_Fitting", "L", "Toggle Fitting 1", "Pause or enable the first fitting of your active pack.")]
    for slot in range(2, 8):
        shortcuts.append((f"Toggle_Fitting_{slot}", None, f"Toggle Fitting {slot}",
                          f"Pause or enable the fitting in socket {slot} of your active pack."))
    for key, code, title, help_text in shortcuts:
        entry = "shortcuts." + key
        lang.extend([f"{entry}.name = {title}", f"{entry}.help = {help_text}"])
        # Keep the original letters and leave the extra controls free for players to bind.
        action = dict(Name=f"server.stowagegear.{entry}.name", Description=f"server.stowagegear.{entry}.help")
        if code:
            action["Keycode"] = code
        write_json(res / f"Server/InputActions/Stowage_{key}.json", action)
    for name, (description, bill) in RECIPES.items():
        key = "Stowage_" + name
        stem = "Items/Infinite/Stowage/" + name
        icon = f"Icons/ItemsGenerated/{key}.png"
        model = Model(shape(name))
        model.pack()
        write_report(key, model, art.RAMPS + (art.fluids.GLASS,))
        write_json(common / (stem + ".blockymodel"), model.to_json())
        height, width = model.texture.shape[:2]
        save_png(np.pad(model.texture, ((0, -height % 32), (0, -width % 32), (0, 0))), common / (stem + ".png"))
        save_png(render_icon(model, yaw=-22, pitch=14), common / icon)
        render_preview(model, 320, -22, 20, background="#172030", supersample=2).save(renders / (name + ".png"))
        lang.extend([f"items.{key}.name = {TITLES.get(name, name.replace('_', ' '))}", f"items.{key}.description = {description}"])
        data = dict(TranslationProperties=dict(Name=f"stowagegear.items.{key}.name", Description=f"stowagegear.items.{key}.description"),
                    Categories=["Infinite.Tools"], Icon=icon, Model=stem + ".blockymodel", Texture=stem + ".png",
                    IconProperties=dict(Scale=1, Rotation=[22.5, 45, 22.5], Translation=[0, -3]),
                    MaxStack=16 if name == "Blank_Fitting" else 64 if name in ("Fibre_Bale", "Pressed_Felt") else 1,
                    PlayerAnimationsId="Item",
                    ItemSoundSetId="ISS_Items_Ingots", DropOnDeath=True)
        if key != BLANK and not name.startswith("Field_Reel_") and name not in ("Fibre_Bale", "Pressed_Felt"):
            data["Interactions"] = dict(Secondary=dict(RequireNewClick=True, Interactions=[dict(Type="StowageUseFitting")]))
        if bill:
            ingredients = [{("ResourceTypeId" if item == art.WOOD else "ItemId"): item, "Quantity": n} for item, n in bill]
            bench = dict(Type="Crafting", Id="Workbench", Categories=["Workbench_Tinkering"])
            data["Recipe"] = dict(Input=ingredients, OutputQuantity=1, BenchRequirement=[bench])
        write_json(res / f"Server/Item/Items/Infinite/{key}.json", data)
    (res / "Server/Languages/en-US/stowagegear.lang").write_text("\n".join(lang) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    generate(art.RES, art.RENDERS)
