"""A single, paged block screen. All item and permission decisions live on the server."""
import numpy as np
from infinite_art.model import save_png
from infinite_art import pixel as px


def layout(folder):
    folder.mkdir(parents=True, exist_ok=True)
    patch = np.ones((44, 44, 4))
    for pad, colour in enumerate(["#916842", "#3e2b2e", "#181b25", "#23232f"]):
        patch[pad:44-pad, pad:44-pad, :3] = px.rgb(colour)
    patch[1:2, 2:42, :3] = px.rgb("#bd9358")
    save_png(patch, folder / "Stowage_Slot.png")
    lines = ['$C = "../../Common.ui";', '', '$C.@PageOverlay {', '  LayoutMode: Middle;',
             '  Group {', '    LayoutMode: Full;', '    Anchor: (Width: 894, Height: 638);']
    write = lines.append

    def rect(x, y, w, h):
        return f"Anchor: (Left: {x}, Top: {y}, Width: {w}, Height: {h});"

    def panel(x, y, w, h, colour):
        write(f'    Group {{ {rect(x,y,w,h)} Background: #{colour}; }}')

    def text(name, x, y, w, h=26, size=15, value="", colour="f2e9d6", centre=False):
        label = f" #{name}" if name else ""
        align = "HorizontalAlignment: Center, " if centre else ""
        write(f'    Label{label} {{ {rect(x,y,w,h)}')
        if name == "KitHint":
            write('      Visible: false;')
        write(f'      Style: (FontSize: {size}, RenderBold: true, TextColor: #{colour}, {align}VerticalAlignment: Center);')
        write(f'      Text: "{value}";')
        write('    }')

    def button(name, x, y, w, title="", accent=False):
        normal, hover = ("236268", "2b8187") if accent else ("593858", "835175")
        optional = name in {"Pair", "Half", "Rotate", "Timber", "Profile", "Lock", "Display", "Readout",
                            "Upgrade", "PackStore", "Sort", "Matches", "Order", "Lift", "Settings"} or name.startswith("Front")
        write(f'    Button #{name} {{ {rect(x,y,w,34)}')
        if optional:
            write('      Visible: false;')
        write(f'      Style: (Default: (Background: #{normal}), Hovered: (Background: #{hover}),')
        write('              Pressed: (Background: #372139), Sounds: $C.@ButtonSounds);')
        text("" if title else name+"Text", 0, 0, w, 34, 15, title, centre=True)
        write('    }')

    def grid(name, x, y, columns, rows, step=48):
        write(f'    ItemGrid #{name} {{ {rect(x,y,columns*step-4,rows*step-4)}')
        write(f'      SlotsPerRow: {columns}; AreItemsDraggable: false; RenderEmptySlots: true;')
        write('      RenderItemQualityBackground: false; ShowScrollbar: false;')
        write(f'      Style: (SlotSize: {step-4}, SlotIconSize: {step-10}, SlotSpacing: 4, SlotBackground: "Stowage_Slot.png");')
        write('    }')

    panel(0, 0, 894, 638, "191720")
    panel(3, 3, 888, 632, "b77d3f")
    panel(6, 6, 882, 626, "2d2933")
    panel(12, 12, 870, 50, "43283e")
    panel(12, 12, 6, 50, "e4ae52")
    text("Title", 30, 12, 294, 50, 21, colour="ffdb89")
    text("Summary", 329, 12, 457, 50, 15)
    button("Close", 798, 20, 72, "Close")
    panel(16, 72, 452, 194, "191b25")
    text("Shelf", 28, 77, 307, 34, 16, colour="ffdb89")
    button("Back", 344, 77, 52, "<")
    button("Next", 402, 77, 52, ">")
    grid("Cargo", 28, 118, 9, 3)
    for i in range(27):
        x, y = 31 + i%9*48, 118 + i//9*48
        write(f'    Group #Guard{i} {{ {rect(x,y,38,3)} Background: #ffb02e; Visible: false; }}')
    text("", 29, 269, 230, 32, 15, "INVENTORY", "ffdb89")
    button("Settings", 326, 267, 128, "Settings")
    grid("Pockets", 28, 303, 9, 4)
    panel(22, 501, 440, 56, "54394c")
    grid("Belt", 28, 507, 9, 1)
    panel(478, 72, 400, 485, "211e29")
    text("SideTitle", 493, 78, 372, 32, 17, colour="ffdb89")
    text("Modules", 493, 112, 365, 28, 14, colour="7cd9d7")
    grid("List", 493, 149, 9, 1, 41)
    write('    Group #Preferences { LayoutMode: Full; Visible: false;')
    write(f'    TextField #PresetName {{ {rect(493,150,244,34)} Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 24; }')
    button("SettingsBack", 743, 150, 120, "Back", True)
    for i, name in enumerate(("SortChoice", "Destination", "KeepSearch", "KeepTab")):
        button(name, 493, 195+i*43, 370)
    button("UseHere", 493, 370, 181, accent=True)
    button("UseDefaults", 681, 370, 182, "Use defaults")
    button("SetDefault", 493, 413, 370, "Set my default")
    text("CardInfo", 493, 456, 370, 34, 14, colour="ffdb89")
    button("WriteCard", 493, 500, 181)
    button("ReadCard", 681, 500, 182, "Read card")
    write('    }')
    write('    Group #Edit { LayoutMode: Full; Visible: false;')
    button("Move", 493, 204, 114, "Move")
    button("ListMode", 615, 204, 122, "Set list", True)
    button("Guard", 745, 204, 118, "Protect")
    text("Selection", 493, 246, 370, 31, 15)
    for i, (name, caption) in enumerate([("Less", "-1"), ("More", "+1"), ("Sixteen", "16"), ("Max", "Max"), ("Clear", "Clear")]):
        button(name, 493+i*75, 283, 69, caption)
    text("", 493, 335, 220, 26, 15, "FITTINGS", "ffdb89")
    grid("Sockets", 493, 367, 7, 1)
    text("", 493, 418, 371, 25, 14, "Click a fitting to install or remove.")
    text("KitHint", 493, 447, 371, 25, 14, "Click a higher kit to enlarge your pack.")
    button("Lift", 493, 442, 370, "Lift pack into inventory")
    text("", 493, 476, 371, 25, 14, "Protect keeps slots out of automatic transfers.")
    button("Refill", 493, 508, 370, "Refill matching hotbar stacks", True)
    write('    }')
    write('    Group #Transfer { LayoutMode: Full; Visible: false;')
    button("Bind", 493, 201, 228)
    button("Controls", 728, 201, 135, "Controls")
    for i, mode in enumerate(["Stow", "Restock", "Both"]):
        button(mode, 493+i*125, 246, 120, mode, True)
    text("Preview", 493, 289, 370, 27, 15, colour="ffdb89")
    for i in range(5):
        text("Line"+str(i), 493, 321+i*28, 370, 27, 14)
    text("Result", 493, 464, 370, 28, 14, colour="7cd9d7")
    button("Earlier", 493, 505, 55, "<")
    button("Later", 555, 505, 55, ">")
    button("Confirm", 618, 505, 245, "Confirm transfer", True)
    write('    }')
    write('    Group #Manage { LayoutMode: Full; Visible: false;')
    write('    Group #Filter { LayoutMode: Full; Visible: false;')
    panel(490, 144, 378, 49, "211e29")
    write(f'    TextField #Find {{ {rect(493,149,244,35)} Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 40; }')
    button("Reset", 743, 149, 120, "Clear search")
    write('    }')
    button("Return", 493, 201, 116, "Transfers", True)
    button("Sort", 616, 201, 120, "Sort")
    button("Matches", 743, 201, 120, "Stow like")
    write(f'    TextField #Draft {{ {rect(493,245,244,34)} Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 28; }')
    button("Rename", 743, 245, 120, "Name")
    button("Face", 493, 289, 116)
    button("Flow", 616, 289, 247)
    button("Upgrade", 493, 333, 181, "Apply held kit", True)
    button("PackStore", 681, 333, 182, "Pack up")
    button("Pair", 493, 377, 181)
    button("Half", 681, 377, 182, "Other half")
    button("Rotate", 493, 377, 116, "Turn")
    button("Timber", 616, 377, 120)
    button("Profile", 743, 377, 120)
    button("Order", 493, 420, 370)
    button("Lock", 493, 377, 116)
    button("Display", 616, 377, 120)
    button("Readout", 743, 377, 120)
    for i in range(4):
        button("Front"+str(i), 493+i*94, 420, 88, "Front "+str(i+1))
    text("Detail", 493, 463, 370, 29, 14, colour="ffdb89")
    text("Gauge", 493, 495, 370, 29, 15, colour="7cd9d7")
    write('    Group #Meter { LayoutMode: Full; Visible: false;')
    for i in range(20):
        write(f'    Group #Fill{i} {{ {rect(493+i*18,532,16,7)} Background: #493846; }}')
    write('    }')
    write('    }')
    write('    Group #Transit { LayoutMode: Full; Visible: false;')
    text("", 493, 218, 370, 26, 15, "TRAVEL TRUNK", "ffdb89")
    text("", 493, 259, 370, 26, 14, "Click a stack to move it, right-click for one.")
    text("", 493, 290, 370, 26, 14, "Place this trunk to attach pipes or upgrade.")
    text("", 493, 321, 370, 26, 14, "Breaking the trunk keeps your cargo inside.")
    write('    }')
    write('    Group #Single { LayoutMode: Full; Visible: false;')
    text("", 493, 211, 366, 30, 16, "TRANSFER ONE STACK", "ffdb89")
    text("", 493, 250, 366, 26, 14, "Stow into a matching inventory with Deposit.")
    text("", 493, 281, 366, 26, 14, "Restock from this face with Restock.")
    text("", 493, 312, 366, 26, 14, "Your tag stays bound to its controller.")
    text("Offer", 493, 382, 370, 34, 16, colour="7cd9d7")
    button("Send", 493, 473, 370, "Confirm transfer", True)
    write('    }')
    panel(16, 570, 862, 50, "171a22")
    text("Notice", 29, 570, 835, 50, 15, colour="ffdc9f")
    lines.extend(['  }', '}'])
    (folder / "Stowage.ui").write_text("\n".join(lines)+"\n", encoding="utf-8", newline="\n")

    lines[:] = lines[:5] + ['    LayoutMode: Full;', '    Anchor: (Width: 598, Height: 504);']
    panel(0, 0, 598, 504, "b77d3f")
    panel(3, 3, 592, 498, "2d2933")
    panel(12, 12, 574, 54, "43283e")
    text("", 30, 12, 422, 54, 21, "Convert a small chest", "ffdb89")
    button("Close", 492, 22, 76, "Close")
    text("Detail", 14, 74, 570, 32, 15, centre=True)
    grid("Contents", 85, 111, 9, 3)
    panel(34, 271, 530, 69, "211e29")
    grid("Result", 64, 284, 1, 1)
    text("Destination", 136, 284, 415, 44, 18, colour="ffdb89")
    button("Chest", 34, 356, 130, "Chest")
    button("Barrel", 172, 356, 130, "Barrel")
    button("Convert", 310, 356, 254, "Confirm conversion", True)
    text("", 12, 398, 574, 32, 15, "Items stay in the same slots. The old shell is consumed.", centre=True)
    panel(12, 437, 574, 54, "171a22")
    text("Notice", 20, 437, 558, 54, 14, colour="ffdc9f", centre=True)
    lines.extend(['  }', '}'])
    (folder / "Stowage_Convert.ui").write_text("\n".join(lines)+"\n", encoding="utf-8", newline="\n")
