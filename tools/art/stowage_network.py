"""Independent original Stowage routing fittings, endpoints and survey screen."""
from functools import partial


NODES = {
    "Store_Connector": ("Carry a connected wall across one empty block in a straight line.", "00100 00100 11111 00100 00100"),
    "Wall_Link": ("Use the Linking Tool to join a separate group of connected stores.", "01110 10001 00100 10001 01110"),
    "Store_Input": ("Insert only. Mark this port with the Linking Tool.", "00100 00100 10101 01110 00100"),
    "Store_Output": ("Extract only. Mark this port with the Linking Tool.", "00100 01110 10101 00100 00100"),
    "Store_IO": ("Two-way automation port. Mark with the Linking Tool.", "01000 11100 01010 00111 00010"),
    "Store_Access": ("Use this linked entrance in person with your controller's Return Tag.", "11111 10001 10101 10001 11111"),
}


def block(key, p, oak, plum, iron, brass, dark, teal):
    if key == "Store_Connector":
        parts = [p("Case", 0, 16, 0, 18, 18, 18, oak)]
        for side in (-1, 1):
            for axis in range(3):
                mid = [0, 16, 0]
                mid[axis] += 12.5 * side
                size = [10, 10, 10]
                size[axis] = 7
                parts.append(p("Rail", *mid, *size, iron))
                mid[axis] += side
                size = [12, 12, 12]
                size[axis] = 2
                parts.append(p("Socket", *mid, *size, brass))
        return parts
    plate = key == "Wall_Link"
    depth, height = (5, 22) if plate else (24, 30)
    centre = -16 + depth/2 if plate else -2
    width = 24 if plate else 30
    front = centre + depth/2
    parts = [p("Case", 0, 16, centre, width, height, depth, oak),
             p("Panel", 0, 16, front+1, 20, 20, 2, plum),
             p("Glass", 0, 16, front+2.5, 17, 17, 1, dark)]
    for side in (-1, 1):
        parts.append(p("Stile", side*(width-1)/2, 16, front+.5, 2, height+2 if plate else height, 5, iron))
        if not plate:
            parts.extend([p("Rail", 0, 16+side*14, centre, 32, 4, depth+2, iron),
                          p("Bar", 0, 16+side*11, front+1, 18, 2, 2, brass)])
    tint = brass if key in ("Store_Output", "Wall_Link") else teal
    for y, row in enumerate(NODES[key][1].split()):
        for x, dot in enumerate(row):
            if dot == "1":
                parts.append(p("Pixel", (x-2)*3, 22-y*3, front+3.5, 3, 3, 1, tint))
    return parts


def echo(p, oak, plum, iron, brass, dark, teal):
    parts = [p("Case", 0, 16, -1.5, 32, 32, 29, oak), p("Recess", 0, 16, 13.5, 28, 28, 1, dark),
             p("Face", 0, 16, 14.5, 26, 26, 1, plum), p("Well", 0, 14, 15.5, 16, 16, 1, dark),
             p("Eye", 0, 26, 15.5, 8, 2, 1, brass), p("Lens", 0, 26, 16.5, 4, 3, 1, teal)]
    for sign in (-1, 1):
        parts.extend([p("Rail", 0, 16+sign*15, 14.5, 32, 2, 3, iron),
                      p("Stile", sign*15, 16, 14.5, 2, 28, 3, iron),
                      p("Inner", sign*9, 14, 15.5, 2, 9, 1, brass),
                      p("Pulse", sign*12, 14, 15.5, 2, 15, 1, teal)])
        for alt in (-1, 1):
            parts.append(p("End", sign*11, 14+8*alt, 15.5, 2, 1, 1, teal))
    return parts


def register(items, blocks, p, oak, plum, iron, brass, dark, teal):
    wood, cu, fe = "Wood_Planks", "Ingredient_Bar_Copper", "Ingredient_Bar_Iron"
    items["Link_Key"] = ("Use Secondary on matching empty chests, barrels, drawers or placed packs to share a tray.",
                         [(wood, 1), (fe, 1), ("Ingredient_Bar_Gold", 2)])
    items["Echo_Drawer"] = ("Hold the Linking Tool and open this drawer to create or copy a private frequency.",
                            [("Stowage_Drawer", 1), ("Ingredient_Bar_Gold", 2), (cu, 6)])
    blocks["Echo_Drawer"] = partial(echo, p, oak, plum, iron, brass, dark, teal)
    items["Linking_Tool"] = ("Secondary on a controller to select it, then on a target to link or inspect.",
                             [(wood, 2), (cu, 2), (fe, 1)])
    items["Range_Fitting"] = ("Add eight blocks to marked drawer range. Fit on a controller with the Linking Tool.",
                              [(cu, 4), (fe, 2), ("Ingredient_Bar_Gold", 1)])
    for i, (key, (tip, _)) in enumerate(NODES.items()):
        items[key] = (tip, [(wood, 3+i), (cu, 2+i%3), (fe, 1+i//2)])
        blocks[key] = partial(block, key, p, oak, plum, iron, brass, dark, teal)


def fitting(name, p, oak, plum, iron, brass, dark, teal):
    if name == "Link_Key":
        return [p("Bow", 0, 22, 0, 13, 10, 4, brass), p("Enamel", 0, 22, 2.5, 9, 6, 1, plum),
                p("Pearl", 0, 22, 3.5, 3, 3, 1, teal), p("Neck", 0, 11, 0, 4, 16, 3, iron),
                p("Ring", 0, 16, 0, 8, 2, 5, brass), p("Bit", 4.5, 5, 0, 5, 3, 3, brass),
                p("Ward", 4, 10, 0, 4, 2, 3, brass)]
    if name == "Range_Fitting":
        parts = [p("Dial", 0, 11, 0, 18, 18, 3, dark), p("Face", 0, 11, 2, 15, 15, 1, iron)]
        for i in range(3):
            for side in (-1, 1):
                parts.append(p("Wave", (i+1)*side*2, 11, 3, 1, 4+i*3, 1, brass))
        return parts
    if name != "Linking_Tool":
        return None
    parts = [p("Grip", 0, 8, 0, 5, 14, 5, plum), p("Ring", 0, 3, 0, 7, 2, 7, brass),
             p("Collar", 0, 15, 0, 13, 4, 8, iron), p("Window", 0, 15, 4.5, 7, 2, 1, teal)]
    for side in (-1, 1):
        parts.extend([p("Tine", side*5, 22, 0, 3, 10, 4, brass),
                      p("Tip", side*5, 28, 0, 4, 2, 5, teal)])
    return parts


def layout(folder):
    lines = ['$C = "../../Common.ui";', '$C.@PageOverlay { LayoutMode: Middle;',
             ' Group { Anchor: (Width: 802, Height: 596); Background: #b77d3f;',
             '  Group { Anchor: (Left: 3, Right: 3, Top: 3, Bottom: 3); Background: #211e29; }',
             '  Group { Anchor: (Left: 12, Top: 12, Width: 778, Height: 50); Background: #43283e; }']

    def label(key, x, y, width, h=30, caption="", size=15, tint="f2e9d6", centre=False):
        name = " #"+key if key else ""
        align = "HorizontalAlignment: Center," if centre else ""
        lines.append(f'  Label{name} {{ Anchor: (Left: {x}, Top: {y}, Width: {width}, Height: {h}); '
                     f'Style: (FontSize: {size}, TextColor: #{tint}, RenderBold: true, {align} VerticalAlignment: Center); '
                     f'Text: "{caption}"; }}')

    def button(key, x, y, w, caption="", accent=False):
        shade, hover = ("236268", "2b8187") if accent else ("593858", "835175")
        lines.append(f'  Button #{key} {{ Anchor: (Left: {x}, Top: {y}, Width: {w}, Height: 36); '
                     f'Style: (Default: (Background: #{shade}), Hovered: (Background: #{hover}), '
                     'Pressed: (Background: #372139), Sounds: $C.@ButtonSounds);')
        if key != "Close":
            lines.append("    Visible: false;")
        label("" if caption else key+"Text", 0, 0, w, 36, caption, 15, centre=True)
        lines.append("  }")

    label("Title", 30, 12, 600, 50, size=20, tint="ffdb89")
    button("Close", 694, 19, 78, "Close")
    for i, key in enumerate(("Selection", "Binding", "Detail", "Fittings")):
        label(key, 30, 73+i*29, 742, tint="ffdb89" if i == 0 else "f2e9d6")
    lines.append('  Group { Anchor: (Left: 16, Top: 197, Width: 770, Height: 148); Background: #191a22; }')
    for key, title, col, row in (("Select", "Select controller", 0, 0), ("Inspect", "Inspect", 3, 0),
             ("Connected", "", 1, 0), ("RangeUp", "Fit range", 0, 1), ("RangeDown", "Recover range", 1, 1),
             ("Prune", "Prune missing links", 2, 1), ("Add", "Link", 0, 0), ("Remove", "Unlink", 1, 0),
             ("Auto", "", 2, 0), ("Recover", "Clear orphan", 2, 0), ("First", "First corner", 0, 1),
             ("AddBox", "Link region", 1, 1), ("RemoveBox", "Unlink region", 2, 1), ("NextCell", "", 0, 2),
             ("Lock", "Toggle sample lock", 1, 2), ("ClearMark", "Clear selection", 2, 0),
             ("Face", "", 2, 2), ("Flow", "", 3, 2)):
        button(key, 27+col*189, 208+row*45, 181, title, row == 0)
    for i, key in enumerate(("Counts", "Samples", "Locks", "Tiers", "Upgrades", "Fill")):
        button(key, 27+i%3*252, 365+i//3*45, 244)
    label("", 30, 466, 742, caption="Direct links stay with their placement. Use Inspect to highlight selected stores.", tint="cdbca5")
    lines.append('  Group { Anchor: (Left: 16, Top: 515, Width: 770, Height: 60); Background: #171a22; }')
    label("Notice", 27, 515, 748, 60, tint="ffdc9f", centre=True)
    lines += [" }", "}"]
    (folder / "Stowage_Network.ui").write_text("\n".join(lines)+"\n", encoding="utf-8", newline="\n")

    # Shared inventory uses the same nine-column pitch as the pack and cabinet screens.
    lines = lines[:2]
    lines.extend([' Group { Anchor: (Width: 866, Height: 638); Background: #b77d3f;',
                  '  Group { Anchor: (Left: 3, Right: 3, Top: 3, Bottom: 3); Background: #211e29; }',
                  '  Group { Anchor: (Left: 12, Top: 12, Width: 842, Height: 50); Background: #43283e; }',
                  '  Group { Anchor: (Left: 470, Top: 74, Width: 380, Height: 472); Background: #191a22; }'])

    def grid(name, top, rows):
        lines.append(f'  ItemGrid #{name} {{ Anchor: (Left: 26, Top: {top}, Width: 428, Height: {48*rows-4}); '
                     'SlotsPerRow: 9; AreItemsDraggable: false; RenderEmptySlots: true; '
                     'RenderItemQualityBackground: false; ShowScrollbar: false; '
                     'Style: (SlotSize: 44, SlotIconSize: 38, SlotSpacing: 4, SlotBackground: "Stowage_Slot.png"); }')

    label("Title", 26, 12, 430, 50, size=20, tint="ffdb89")
    label("Status", 474, 12, 265, 50)
    button("Close", 758, 19, 78, "Close")
    label("Shelf", 26, 74, 275, 36, size=16)
    button("Back", 315, 74, 65, "<")
    button("Next", 387, 74, 65, ">")
    grid("Cargo", 118, 3)
    label("", 26, 268, 425, 30, "YOUR INVENTORY", tint="ffdb89")
    grid("Pockets", 303, 4)
    grid("Belt", 505, 1)
    label("Code", 491, 90, 345, 33, size=19, tint="ffdb89")
    label("Tool", 491, 126, 345)
    for name, caption, i, j in (("Create", "New primary", 0, 0), ("Join", "Join", 1, 0), ("Copy", "Copy code", 0, 0),
                              ("Clear", "Clear tool", 1, 1), ("Leave", "Detach", 0, 1), ("Reset", "Reset channel", 0, 2),
                              ("Forget", "Clear retired", 0, 2), ("Lift", "Lift pack", 1, 2),
                              ("Lock", "Sample lock", 0, 3), ("Front", "Next front", 1, 3)):
        button(name, 488+i*176, 180+j*47, 168, caption, j == 0)
    for i, caption in enumerate(("1   Create a primary on an empty store.", "2   Copy the code with your tool.",
                                "3   Join from a matching empty store.", "Only the owner can change the group.")):
        label("", 489, 390+i*33, 350, caption=caption, size=14, tint="cdbca5")
    label("Notice", 27, 565, 812, 50, tint="ffdc9f", centre=True)
    lines += [" }", "}"]
    (folder / "Stowage_Channel.ui").write_text("\n".join(lines)+"\n", encoding="utf-8", newline="\n")
