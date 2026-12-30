"""Original workshop metalwork. The brass triangles identify reversible drawers."""
from functools import partial


# Each enamel badge has a five by five punched brass symbol.
TOOLS = {
    "Collector": ("10101 00100 10001 10001 01110", "Gather loose items in the adjacent block."),
    "Pusher": ("00100 01110 10101 00100 00100", "Push from one front to the selected side."),
    "Puller": ("00100 00100 10101 01110 00100", "Pull from the selected side into one front."),
    "Signal": ("00001 00001 00101 00101 10101", "Send the fill level of one front to signal readers."),
    "Overflow": ("01110 10001 01010 00100 00100", "Confirm disposal of held surplus at a full locked item front."),
    "Provider": ("00100 00100 11111 00100 00100", "Creative operators can supply a stack or authorise machine copies of a locked item or liquid."),
    "Spring": ("00100 01110 11111 10111 01110", "Grow water in a liquid drawer beside a water source."),
    "Drip": ("00100 00100 00000 00100 01110", "Drip lava into a liquid drawer beside a lava source."),
    "Obsidian": ("00010 01110 11011 10011 01110", "Grow volcanic glass between water and lava sources."),
}


def arm(p, oak, plum, iron, brass, dark):
    parts = [p("Cabinet", 0, 16, -2.5, 30, 32, 25, oak),
             p("Recess", 0, 16, 11, 26, 30, 2, dark),
             p("Seam", 0, 16, 13, 2, 26, 2, iron)]
    for side in (-1, 1):
        parts.extend([p("Rail", 0, 16+side*14.5, 13, 32, 3, 6, iron),
                      p("Stile", side*14, 16, 13, 4, 26, 6, iron),
                      p("Front", side*6.5, 16, 13, 10, 25, 2, plum),
                      p("Blade", side*6.5, 18, 14.5, 3, 14, 1, iron, 1),
                      p("Tip", side*6.5, 26, 14.5, 1, 2, 1, iron, 1),
                      p("Guard", side*6.5, 10, 15, 9, 2, 2, brass),
                      p("Hilt", side*6.5, 7.5, 14.5, 2, 3, 1, dark),
                      p("Pommel", side*6.5, 5, 15, 4, 2, 2, brass)])
        for end in (-1, 1):
            parts.append(p("Pin", side*14, 16+end*11, 16, 2, 2, 1, brass))
    return parts


def press(drawer, n, p, brass, teal):
    parts = drawer(n, "Iron")
    for side in (-1, 1):
        for step in range(3):
            parts.append(p("Arrow", side*15, 14+step*2, 16.5, 1, 2, 1, teal if step == 1 else brass))
        for y in (3, 29):
            parts.append(p("Bind", side*8, y, -16, 3, 2, 1, brass))
    return parts


def register(items, blocks, p, drawer, oak, plum, iron, brass, dark, teal):
    wood, steel, copper = "Wood_Planks", "Ingredient_Bar_Iron", "Ingredient_Bar_Copper"
    items["Obsidian"] = ("Dark volcanic glass for high-capacity fittings.", [("Rock_Basalt", 2), ("Rock_Volcanic", 2)])
    for i, (name, (_, tip)) in enumerate(TOOLS.items()):
        tier = ("Copper", "Iron", "Gold", "Cobalt", "Adamantite")[i % 5]
        items["Drawer_"+name] = (tip + " Fit in the utility socket.",
                                 [(wood, 2+i//5), ("Ingredient_Bar_"+tier, 2+i//5)])
    blocks["Armoury"] = partial(arm, p, oak, plum, iron, brass, dark)
    items["Armoury"] = ("4,096 single tools, weapons and armour pieces. Keeps their individual condition and details.",
                        [(wood, 12), (steel, 8), ("Ingredient_Leather_Light", 4)])
    for n in (2, 3):
        key = f"Compacting_Drawer_{n}"
        blocks[key] = partial(press, drawer, n, p, brass, teal)
        items[key] = (f"{n} reversible forms share one balance. Start with copper, iron or gold bars.",
                      [(wood, 8), (steel, n*2), (copper, n)])
    for metal in ("Copper", "Iron", "Gold"):
        items[metal+"_Bundle"] = ("Nine bars. Use a compacting drawer to recover them.", [("Ingredient_Bar_"+metal, 9)])
        items[metal+"_Crate"] = ("Nine bundles. Use a three-form compacting drawer to recover them.",
                                [("Stowage_"+metal+"_Bundle", 9)])
    for i, size in enumerate(("8", "16", "24", "32", "Max", "Single")):
        text = "One stack or 1,000 mB per cell" if size == "Single" else (
               "Maximum capacity" if size == "Max" else f"Multiplies capacity by {size}")
        tier = ("Copper", "Iron", "Gold", "Cobalt", "Adamantite", "Copper")[i]
        items["Capacity_"+size] = (text + ". Hold and fit in the drawer controls.",
                                   [(wood, 1 if i == 5 else 3), ("Ingredient_Bar_"+tier, 1 if i == 5 else 4+i)])
    items["Capacity_Max"][1].append(("Stowage_Obsidian", 2))


def item(key, p, trims, oak, plum, brass, iron, dark, teal):
    if key == "Obsidian":
        parts = [p("Shard", 0, 9, 0, 12, 17, 11, dark, -1), p("Tip", 1, 20, 0, 7, 5, 7, plum, -1),
                 p("Glint", 3, 12, 6, 2, 8, 1, plum, 1), p("Facet", -2, 7, 6, 5, 11, 1, plum, -1)]
        for s in (-1, 1):
            parts.append(p("Flake", s*8, 6+s, 0, 4, 11+s*2, 8, plum, -1))
        return parts
    if key.startswith("Drawer_") and key[7:] in TOOLS:
        name = key[7:]
        tint = teal if name in ("Collector", "Puller", "Spring") else (
            trims["Copper"] if name in ("Pusher", "Drip", "Overflow") else brass)
        parts = [p("Base", 0, 12, 0, 18, 18, 4, iron), p("Enamel", 0, 12, 2.5, 16, 16, 1, dark)]
        for side in (-1, 1):
            parts.extend([p("Prong", side*4, 1, 0, 3, 4, 2, brass),
                          p("Clip", side*10, 12, 0, 2, 10, 3, tint)])
        for y, row in enumerate(TOOLS[name][0].split()):
            for x, dot in enumerate(row):
                if dot == "1":
                    parts.append(p("Pin", (x-2)*3, 18-y*3, 3.5, 3, 3, 1, tint))
        return parts
    if key.endswith(("_Bundle", "_Crate")):
        metal = trims[key.split("_")[0]]
        if key.endswith("_Crate"):
            parts = [p("Case", 0, 11, 0, 22, 20, 16, oak)]
            for s in (-1, 1):
                parts.extend([p("Strap", s*7, 11, 0, 3, 22, 18, metal),
                              p("Band", 0, 11+s*9, 9, 11, 2, 2, dark)])
            return parts + [p("Stamp", 0, 11, 9, 8, 8, 2, metal),
                            p("Bolt", 0, 11, 10.5, 3, 3, 1, brass)]
        return [p("Ingot", 0, 4+5*i, (j-1)*5, 23, 5, 5, metal, (i+j)%2)
                for i in range(3) for j in range(3)] + [
                p("Wire", side*6, 9, 0, 2, 17, 17, plum) for side in (-1, 1)]
    if key.startswith("Capacity_"):
        grade = ("8", "16", "24", "32", "Max", "Single").index(key.split("_")[1])
        metal = trims[("Copper", "Iron", "Gold", "Cobalt", "Adamantite", "Field")[grade]]
        parts = [p("Card", 0, 12, 0, 19, 20, 3, dark), p("Field", 0, 12, 2, 15, 17, 1, plum)]
        for s in (-1, 1):
            parts.extend([p("Edge", s*9, 12, 2, 2, 21, 2, metal),
                          p("Rim", 0, 12+s*10, 2, 16, 1, 2, metal)])
        for i in range(1 if grade == 5 else grade+1):
            parts.append(p("Step", 0, 6+i*3, 3, 12-i, 2, 1, metal, 1))
        return parts
    return None
