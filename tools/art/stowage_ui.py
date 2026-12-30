"""A single, paged block screen. All item and permission decisions live on the server."""

# Texture-backed slot backgrounds can appear as missing sprites on the client.
# Draw wells below the grids using native panels, leaving hit testing to ItemGrid.
WELL = """@Well = Group {
  @X = 0;
  @Y = 0;
  @Side = 44;
  Anchor: (Left: @X, Top: @Y, Width: @Side, Height: @Side);
  LayoutMode: Full;
  Background: #916842;
  Group { Anchor: (Left: 2, Top: 2, Right: 2, Bottom: 2); Background: #23232f; }
  Group { Anchor: (Left: 2, Top: 1, Right: 2, Height: 1); Background: #bd9358; }
  Group { Anchor: (Left: 2, Bottom: 2, Right: 2, Height: 2); Background: #181b25; }
};"""


def draw_grid(lines, name, x, y, columns, rows, step=48):
    variable = name in {"Sockets", "RigSockets", "WildSockets", "RigSamples", "RigReviewSamples",
                        "ReelSlots", "ServiceBill", "List"}
    for index in range(columns * rows):
        left = x + index % columns * step
        top = y + index // columns * step
        selector = f" #{name}Well{index}" if variable else ""
        hidden = " Visible: false;" if variable else ""
        lines.append(f'    @Well{selector} {{ @X = {left}; @Y = {top}; @Side = {step-4};{hidden} }}')
    lines.append(f'    ItemGrid #{name} {{ Anchor: (Left: {x}, Top: {y}, Width: {columns*step-4}, Height: {rows*step-4});')
    lines.append(f'      SlotsPerRow: {columns}; AreItemsDraggable: false; RenderEmptySlots: false;')
    lines.append('      RenderItemQualityBackground: false; ShowScrollbar: false;')
    lines.append(f'      Style: (SlotSize: {step-4}, SlotIconSize: {step-10}, SlotSpacing: 4);')
    lines.append('    }')


def layout(folder):
    folder.mkdir(parents=True, exist_ok=True)
    lines = ['$C = "../../Common.ui";', WELL, '$C.@PageOverlay {', '  LayoutMode: Middle;',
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
        if name in {"KitHint", "WorkSearch", "ServiceHelp", "ServicePrompt"}:
            write('      Visible: false;')
        write(f'      Style: (FontSize: {size}, RenderBold: true, TextColor: #{colour}, {align}VerticalAlignment: Center);')
        write(f'      Text: "{value}";')
        write('    }')

    def button(name, x, y, w, title="", accent=False):
        normal, hover = ("236268", "2b8187") if accent else ("593858", "835175")
        # BlockScreen sends a visibility change for optional controls first when
        # they become visible. Their initial state must match the first draw.
        optional = (name.startswith("Work") and name not in {"WorkExit", "WorkReset"}
                    or name.startswith(("Front", "Rack"))
                    or name in {"Back", "Next", "Earlier", "Later", "Confirm", "Send", "Rig", "ParentPack", "Wilds",
                                "WildRecover", "WildRetire", "RigPrev", "RigNext", "RigPause", "RigOrder",
                                "RigOption0", "RigOption1", "RigOption2", "RigOption3", "RigOption4",
                                "RigConfig", "RigSave", "RigDye", "RigApply", "SupplyOne", "SupplyStack",
                                "SupplyReturn", "ReelNext", "ReelShuffle", "ServiceOpen", "ServiceMinus",
                                "ServicePlus", "ServiceAuto", "StowHand", "StowPockets", "Pair", "Half",
                                "Rotate", "Timber", "Profile", "Lock", "Display", "Readout", "Upgrade",
                                "PackStore", "Sort", "Matches", "Order", "Lift", "Settings", "Arrange"})
        write(f'    Button #{name} {{ {rect(x,y,w,34)}')
        if optional:
            write('      Visible: false;')
        write(f'      Style: (Default: (Background: #{normal}), Hovered: (Background: #{hover}),')
        write('              Pressed: (Background: #372139), Sounds: $C.@ButtonSounds);')
        text("" if title else name+"Text", 0, 0, w, 34, 15, title, centre=True)
        write('    }')

    def grid(name, x, y, columns, rows, step=48):
        draw_grid(lines, name, x, y, columns, rows, step)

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
    # Slim gauges either side of the tray. Fitted packs leave the last two thirds
    # of the top line free for amounts. Other inventories keep the full summary.
    for key, left, start, ink in [("Liquid", 18, 497, "68e2e1"), ("Power", 459, 644, "ffd266")]:
        write(f'    Group #Pack{key}Gauge {{ LayoutMode: Full; Visible: false;')
        panel(start, 24, 142, 26, "271d2c")
        panel(start, 24, 3, 26, ink)
        text("Pack"+key, start+7, 24, 131, 26, 15, colour=ink, centre=True)
        panel(left, 118, 7, 140, "816343")
        panel(left, 121, 7, 134, "130f1b")
        for unit in range(10):
            write(f'      Group #Pack{key}{unit} {{ {rect(left+1,241-13*unit,5,11)} Background: #{ink}; Visible: false; }}')
        write('    }')
    for i in range(27):
        x, y = 31 + i%9*48, 118 + i//9*48
        write(f'    Group #Guard{i} {{ {rect(x,y,38,3)} Background: #ffb02e; Visible: false; }}')
        write(f'    Group #Pinned{i} {{ {rect(x,y+41,38,3)} Background: #ff8566; Visible: false; }}')
        write(f'    Group #Memo{i} {{ {rect(x-2,y+4,3,36)} Background: #67e0ce; Visible: false; }}')
        write(f'    Group #Chosen{i} {{ {rect(x+37,y+4,4,36)} Background: #fff5b9; Visible: false; }}')
    text("", 29, 269, 230, 32, 15, "INVENTORY", "ffdb89")
    button("Rig", 201, 267, 118, "Fittings", True)
    button("ParentPack", 326, 267, 128, "Outer pack")
    button("Settings", 326, 267, 128, "Settings")
    grid("Pockets", 28, 303, 9, 4)
    panel(22, 501, 440, 56, "54394c")
    grid("Belt", 28, 507, 9, 1)
    panel(478, 72, 400, 485, "211e29")
    text("SideTitle", 493, 78, 372, 32, 17, colour="ffdb89")
    text("Modules", 493, 112, 365, 28, 14, colour="7cd9d7")
    write('    Group #ListRow { LayoutMode: Full; Visible: false;')
    grid("List", 493, 149, 9, 1, 41)
    write('    }')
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
    write('    Group #Amounts { LayoutMode: Full; Visible: false;')
    for i, (name, caption) in enumerate([("Less", "-1"), ("More", "+1"), ("Sixteen", "16"), ("Max", "Max"), ("Clear", "Clear")]):
        button(name, 493+i*75, 283, 69, caption)
    write('    }')
    text("", 493, 335, 220, 26, 15, "FITTINGS", "ffdb89")
    grid("Sockets", 493, 367, 7, 1)
    text("", 493, 418, 371, 25, 14, "Click a fitting to install or remove.")
    text("KitHint", 493, 447, 371, 25, 14, "Click a higher kit to enlarge your pack.")
    button("Lift", 493, 442, 370, "Lift pack into inventory")
    text("", 493, 476, 371, 25, 14, "Protect keeps slots out of automatic transfers.")
    button("Refill", 493, 508, 181, "Refill hotbar", True)
    button("Wilds", 681, 508, 182, "Field kit")
    write('    }')
    write('    Group #WildPanel { LayoutMode: Full; Visible: false;')
    grid("WildSockets", 493, 149, 7, 1)
    text("WildLoad", 493, 201, 370, 24, 14, colour="ffdb89")
    button("WildCamp", 493, 230, 181)
    button("WildCarrier", 681, 230, 182, accent=True)
    text("WildStatus", 493, 266, 370, 28, 14)
    button("WildPrev", 493, 299, 54, "<")
    text("WildSlot", 550, 302, 252, 26, 15, colour="ffdb89", centre=True)
    button("WildNext", 809, 299, 54, ">")
    write(f'    TextField #WildName {{ {rect(493,342,370,34)} Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      MaxLength: 20; Style: (FontSize: 16, TextColor: #f2e9d6); }')
    button("WildSave", 493, 384, 181, "Save list + guards")
    button("WildApply", 681, 384, 182, "Apply template", True)
    text("WildID", 493, 423, 370, 28, 14)
    button("WildRecover", 493, 458, 181, "Recover drop")
    button("WildRetire", 681, 458, 182, "Rescue animal")
    button("WildExit", 493, 506, 370, "Back", True)
    write('    }')
    write('    Group #RigPanel { LayoutMode: Full; Visible: false;')
    grid("RigSockets", 493, 149, 7, 1)
    write('    Group #RigEmpty { LayoutMode: Full; Visible: false;')
    panel(493, 215, 370, 103, "2d2933")
    panel(493, 215, 4, 103, "e4ae52")
    text("", 511, 224, 337, 26, 15, "INSTALL A FITTING", "ffdb89")
    text("", 511, 251, 337, 26, 14, "Click a fitting in your inventory or hotbar.")
    text("", 511, 277, 337, 26, 14, "Select it above to adjust its settings.")
    write('    }')
    button("RigPrev", 493, 202, 88, "<")
    button("RigPause", 587, 202, 182, accent=True)
    button("RigNext", 775, 202, 88, ">")
    button("RigOrder", 493, 246, 370)
    write('    Group #RigSupply { LayoutMode: Full; Visible: false;')
    grid("SupplyItem", 493, 246, 1, 1, 52)
    text("SupplyMode", 556, 252, 304, 32, 16, colour="ffdb89")
    text("SupplyHint", 493, 301, 370, 25, 14)
    button("SupplyOne", 493, 330, 182, "Take one")
    button("SupplyStack", 681, 330, 182, "Take stack", True)
    button("SupplyReturn", 493, 374, 370, "Return seed to cargo")
    write('    }')
    write('    Group #RigDeck { LayoutMode: Full; Visible: false;')
    grid("ReelSlots", 493, 244, 6, 2, 38)
    text("ReelTrack", 728, 245, 135, 23, 15, colour="ffdb89")
    text("ReelPlaying", 728, 270, 135, 23, 14)
    text("ReelHint", 728, 295, 135, 23, 13)
    for i, (control, label) in enumerate((("Play", ""), ("Stop", "Stop"), ("Next", "Skip"),
                                          ("Repeat", ""), ("Replay", "Restart"), ("Shuffle", ""))):
        button("Reel" + control, 493+(i%3)*125, 327+(i//3)*44, 120, label, i == 0)
    write('    }')
    write('    Group #RigOptions { LayoutMode: Full; Visible: false;')
    for n in range(6):
        button("RigOption"+str(n), 493+(n%2)*188, 246+(n//2)*43, 182)
    write('    Group #RigReview { LayoutMode: Full; Visible: false;')
    text("RigReviewRule", 493, 246, 370, 32, 15, colour="ffdb89")
    grid("RigReviewSamples", 493, 288, 9, 1, 41)
    write('    }')
    text("RigOptionHint", 493, 374, 370, 35, 14, colour="ffdb89")
    write('    }')
    button("RigConfig", 493, 427, 370)
    write('    Group #RigUnit { LayoutMode: Full; Visible: false;')
    text("RigGauge", 493, 246, 370, 30, 16, colour="ffdb89")
    button("RigUnitFlow", 493, 284, 182)
    button("RigUnitSide", 681, 284, 182)
    button("RigUnitAuto", 493, 328, 370)
    text("RigUnitHint", 493, 367, 370, 40, 14)
    write('    }')
    write('    Group #RigFilters { LayoutMode: Full; Visible: false;')
    button("RigMode", 493, 246, 244)
    button("RigDeny", 743, 246, 120)
    grid("RigSamples", 493, 292, 9, 1, 41)
    text("RigHint", 493, 334, 370, 28, 14, colour="ffdb89")
    button("RigClear", 493, 371, 370, "Restore default filter")
    write('    }')
    write(f'    TextField #RigName {{ {rect(493,427,244,34)} Visible: false; Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 32; }')
    button("RigSave", 743, 427, 120, "Rename")
    button("RigDye", 493, 467, 244)
    button("RigApply", 743, 467, 120, accent=True)
    button("RigExit", 493, 506, 181, "Back", True)
    button("ServiceOpen", 681, 506, 182, accent=True)
    button("WorkOpen", 681, 506, 182, "Recipes", True)
    write('    }')
    write('    Group #WorkPanel { LayoutMode: Full; Visible: false;')
    text("WorkSearch", 493, 149, 52, 34, 15, "Find")
    write(f'    TextField #WorkFind {{ {rect(541,149,214,34)} Visible: false; Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      MaxLength: 42; Style: (FontSize: 16, TextColor: #f2e9d6); }')
    button("WorkPrev", 762, 149, 47, "<")
    button("WorkNext", 816, 149, 47, ">")
    text("WorkRecipe", 493, 188, 370, 27, 15, colour="ffdb89")
    grid("WorkGrid", 493, 220, 3, 3, 46)
    text("WorkYield", 649, 220, 214, 25, 14, "PRODUCTS  +  RETURNS", "ffdb89")
    grid("WorkOutputs", 649, 248, 5, 2, 43)
    text("WorkBench", 649, 332, 214, 24, 14)
    text("WorkCost", 493, 359, 370, 25, 14)
    text("WorkStatus", 493, 386, 370, 25, 14, colour="ffdb89")
    button("WorkSave", 493, 420, 116, "Keep grid")
    button("WorkList", 616, 420, 120, "Add to list")
    button("WorkPack", 743, 420, 120)
    button("WorkRun", 493, 463, 181, accent=True)
    button("WorkRepeat", 681, 463, 182, accent=True)
    button("WorkExit", 493, 506, 181, "Fittings")
    button("WorkReset", 681, 506, 182)
    write('    }')
    write('    Group #ServicePanel { LayoutMode: Full; Visible: false;')
    button("ServiceMode", 493, 149, 370, accent=True)
    text("ServiceHelp", 493, 193, 370, 34, 14)
    text("ServicePrompt", 493, 193, 67, 34, 15)
    write(f'    TextField #ServiceField {{ {rect(560,193,198,34)} Visible: false; Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      MaxLength: 28; Style: (FontSize: 16, TextColor: #f2e9d6); }')
    button("ServiceMinus", 764, 193, 46, "-")
    button("ServicePlus", 817, 193, 46, "+")
    button("ServiceFirst", 493, 238, 181)
    button("ServiceAuto", 681, 238, 182)
    text("ServiceResult", 493, 285, 370, 28, 14, colour="ffdb89")
    grid("ServiceBill", 493, 320, 8, 1, 46)
    text("ServiceDetails", 493, 371, 370, 28, 14)
    text("ServiceStatus", 493, 418, 370, 28, 14, colour="ffdb89")
    button("ServiceExit", 493, 506, 181, "Fittings")
    button("ServiceUse", 681, 506, 182, accent=True)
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
    write('    Group #ArrangePanel { LayoutMode: Full; Visible: false;')
    button("DoneSlots", 493, 147, 370, "Back to controls")
    text("", 493, 187, 369, 24, 13, "POCKET TRANSFERS", "ffdb89")
    for i, (action, label) in enumerate((("StowAll", "Stow all"), ("TakeAll", "Take all"),
                                         ("StowLike", "Stow matching"), ("TakeLike", "Take matching"))):
        button(action, 493+i%2*188, 215+i//2*42, 181, label, True)
    write('    Group #RackBox { LayoutMode: Full; Visible: false;')
    text("", 493, 298, 370, 28, 14, "CAPACITY   /   Click a fitting to recover it", "ffdb89")
    for i in range(4):
        button("Rack"+str(i), 493+i*94, 330, 88)
    button("FitCapacity", 493, 372, 370, "Fit held capacity upgrade", True)
    for i, key in enumerate(("Fit", "Run", "Face", "Rate", "Cell", "Pulse")):
        button("Utility"+key, 493+i%2*188, 414+i//2*42, 181, accent=i in (0, 5))
    write('    }')
    write('    Group #Rules { LayoutMode: Full; Visible: false;')
    text("SlotName", 493, 301, 371, 26, 15, colour="ffdb89")
    for i, action in enumerate(("Reserve", "Remember", "Exclude", "Exhibit")):
        button(action, 493+i%2*188, 337+i//2*42, 181)
    button("TurnIcon", 493, 421, 370)
    text("", 493, 464, 370, 24, 13, "Empty slots can use a held sample.")
    text("", 493, 492, 370, 24, 13, "Reserved slots keep their position during sorting.")
    text("", 493, 520, 370, 24, 13, "A remembered sample holds no stock.")
    write('    }')
    write('    }')
    write('    Group #Manage { LayoutMode: Full; Visible: false;')
    write('    Group #Filter { LayoutMode: Full; Visible: false;')
    panel(490, 144, 378, 49, "211e29")
    write(f'    TextField #Find {{ {rect(493,149,244,35)} Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 40; }')
    button("Reset", 743, 149, 120, "Clear search")
    write('    }')
    button("Return", 493, 201, 78, "Back", True)
    button("Sort", 577, 201, 60, "Sort")
    button("Matches", 643, 201, 88, "Stow like")
    button("Arrange", 737, 201, 126, accent=True)
    write(f'    TextField #Draft {{ {rect(493,245,244,34)} Padding: (Left: 8, Right: 8); Background: #352f40;')
    write('      Style: (FontSize: 15, TextColor: #ffefca); MaxLength: 28; }')
    button("Rename", 743, 245, 120, "Name")
    button("Face", 493, 289, 116)
    button("Flow", 616, 289, 247)
    button("Upgrade", 493, 333, 181, "Apply held kit", True)
    button("PackStore", 681, 333, 182, "Pack up")
    button("StowHand", 493, 377, 181, "Stow held", True)
    button("StowPockets", 681, 377, 182, "Stow matches")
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
