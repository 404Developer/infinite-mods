"""The operator's side of the printer and the tracing mirror, measured in pairs of UI units."""

from . import motor_screen as motor, pixel as px
from .control_screen import anchor, button, inset, label, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from .routing_screen import grid
from .screen import box, clear, paste, relief, save

WIDTH, HEIGHT = 536, 350
PAPER = "Kinetic_Blueprint"
MIRROR = "Kinetic_Symmetry_Mirror"
KEY = "%kinetic.customUI.blueprint."
GOLD = "#eecb6a"
AQUA = "#9ce7e9"


def header(twin, frame):
    """A rack in front of a sheet of ruled paper, with one or two sliding pens."""
    img = clear(256, 28)
    case, ink = (RED, COBALT) if twin else (COBALT, RED)
    paste(img, plate(204, 9, COBALT, 128, 2, 1), 26, 19)
    for x in range(30, 227, 6):
        px.rect(img, COBALT, 3, x, 20, x, 26)
    paste(img, plate(204, 6, STEEL, 132, 2, 1), 26, 6)
    px.rect(img, BRASS, 3, 28, 12, 227, 13)
    for x in range(30, 227, 4):
        px.rect(img, BRASS, 0, x, 12, x, 12 + int(x % 8 == 6))
    for x in (15, 220):
        paste(img, plate(21, 23, case, 148), x, 5)
        paste(img, plate(23, 6, BRASS, 166, 3, 1), x - 1, 3)
        paste(img, plate(13, 5, case, 161), x + 4, 0)
        paste(img, plate(11, 15, STEEL, 158), x + 5, 11)
        for y in (13, 21):
            px.bolt(img, x + 8, y, BRASS)
    step = 0 if not frame else 8 - abs(9 - frame)
    x = 50 + step * (8 if twin else 19)
    if twin:
        paste(img, plate(6, 24, BRASS, 157), 125, 4)
        paste(img, plate(2, 19, TEAL, 154, 2, 0), 127, 6)
    for center in (x, 255 - x) if twin else (x,):
        depth = 2 if frame and step not in (0, 8) else 0
        if frame:
            left, right = (center, 205) if center > 128 and twin else (50, center)
            px.rect(img, IVORY, 2, left, 24, right, 24)
        paste(img, plate(6, 6, COPPER, 167, 2, 1), center - 3, 14 + depth)
        px.rect(img, BRASS, 4, center - 1, 20 + depth, center, 21 + depth)
        paste(img, plate(17, 14, ink, 170), center - 8, 3)
        for y in (1, 15):
            paste(img, plate(21, 4, BRASS, 172, 3, 1), center - 10, y)
        paste(img, plate(9, 8, TEAL if frame else STEEL, 178), center - 4, 6)
        if depth:
            px.rect(img, TEAL, 3, center - 2, 24, center + 2, 24)
    return img


def fascia(twin):
    case = RED if twin else COBALT
    img = clear(WIDTH, HEIGHT)
    paste(img, plate(WIDTH - 14, HEIGHT - 39, case, 313, cut=5), 7, 30)
    paste(img, plate(WIDTH, 12, STEEL, 317, cut=3), 0, HEIGHT - 12)
    for x in (1, 227, WIDTH - motor.PILLAR - 1):
        paste(img, motor._pillar(290, 325 + x), x, 50)
        px.bolt(img, x + 5, 342, STEEL)
    paste(img, plate(WIDTH - 4, 26, case, 347, cut=4), 2, 26)
    paste(img, plate(172, 17, BRASS, 336, 3), 182, 30)
    for x in (187, 345):
        px.screw(img, x, 37, BRASS)
    # Ivory measuring strips flank the brass nameplate.
    for x in (35, 367):
        paste(img, plate(128, 10, IVORY, 345, 2, 1), x, 33)
        for i in range(31):
            xx = x + 4 + 4 * i
            px.rect(img, GRAPHITE, 1, xx, 35, xx, 39 if i % 5 == 0 else 37)
    paste(img, motor._lamp(), 15, 34)
    for x, y, width in ((0, 49, WIDTH), (237, 155, 292)):
        paste(img, plate(width, 6, BRASS, 351, 3, 1), x, y)
        for k in range(x + 10, x + width - 2, 23):
            px.rivet(img, k, y + 2, BRASS)
    for x, y, w, h in (
        (18, 60, 208, 94), (18, 160, 208, 174),
        (242, 60, 276, 46), (242, 108, 276, 18), (410, 128, 108, 24),
        (242, 164, 276, 137), (242, 303, 276, 31),
    ):
        paste(img, inset(w, h), x, y)
    for y in (103, 176, 207, 238, 269, 300):
        px.rect(img, GRAPHITE, 3, 23, y, 220, y)
        px.rect(img, GRAPHITE, 0, 23, y + 1, 220, y + 1)
    px.rect(img, GRAPHITE, 3, 154, 166, 154, 298)
    for i in range(16):
        paste(img, relief(box(5, 4), GRAPHITE, 2, light=3, dark=0), 416 + 6 * i, 145)
    return img


def diagram():
    """Two survey brackets enclose an arch on the empty drawing board."""
    img = plate(198, 164, COBALT, 701, 1, 4)
    paste(img, inset(190, 156), 4, 4)
    for x in (9, 185):
        for y in (9, 151):
            px.screw(img, x, y, BRASS)
    for x in range(37, 165, 8):
        px.rect(img, COBALT, 1, x, 31, x, 103)
    for y in range(31, 104, 8):
        px.rect(img, COBALT, 1, 37, y, 159, y)
    for x, y in ((35, 29), (145, 91)):
        px.border(img, TEAL, x, y, x + 13, y + 13, 3)
        px.border(img, TEAL, x + 1, y + 1, x + 12, y + 12, 2)
    for x in (58, 122):
        for y in (64, 76, 88):
            paste(img, plate(16, 12, STEEL, 711 + y), x, y)
        paste(img, plate(20, 6, BRASS, 721, 3, 1), x - 2, 59)
    for i, y in enumerate((49, 41, 36, 41, 49)):
        paste(img, plate(16, 18, BRASS if i == 2 else IVORY, 743 + i), 58 + 16 * i, y)
    return img


def hidden(name, x, y, w, h, contents="", picture=""):
    image = f'\n      Background: "{picture}.png";' if picture else ""
    children = "\n      " + contents if contents else ""
    return f"""Group #{name} {{
      LayoutMode: Full;
      {anchor(x, y, w, h)}
      Visible: false;{image}{children}
    }}"""


def drafting():
    yield label(KEY + "plan", 4, 1, 32, 12, 14, GOLD)
    yield grid("Plan", 6, 13)
    yield label("", 37, 2, 78, 17, 15, AQUA, " #Dimensions")
    yield label("", 115, 2, 89, 17, 15, AQUA, " #Transform")
    yield button("Rotate", "Action", KEY + "rotate", 52, 21)
    yield button("Mirror", "Action", KEY + "mirror", 134, 21)
    yield label(KEY + "offset", 4, 46, 58, 17, 15, GOLD)
    yield label("", 64, 46, 138, 17, 16, AQUA, " #Offset")
    for i, axis in enumerate("XYZ"):
        x = 7 + 66 * i
        yield button(axis + "Minus", "Small", "-", x, 67)
        yield label(axis, x + 21, 67, 17, 18, 15)
        yield button(axis + "Plus", "Small", "+", x + 38, 67)


def recipe_board():
    yield label(KEY + "recipes", 6, 0, 88, 13, 15, GOLD)
    yield f"""TextField #Search {{
      {anchor(96, 0, 106, 13)}
      Padding: (Left: 6, Right: 6);
      Background: #0d1b26;
      Style: (FontSize: 14, TextColor: {AQUA});
      PlaceholderStyle: (FontSize: 14, TextColor: #adbdc9);
      PlaceholderText: {KEY}search;
      MaxLength: 48;
    }}"""
    yield grid("Output", 6, 14)
    yield label("", 35, 13, 169, 15, 16, AQUA, " #Product")
    yield label("", 35, 28, 169, 14, 14, "#fffaec", " #Saved")
    for name, text, x in (("BackFive", "-5", 6), ("BackOne", "<", 30),
                          ("NextOne", ">", 157), ("NextFive", "+5", 181)):
        yield button(name, "Small", text, x, 46)
    yield label("", 52, 46, 104, 19, 16, AQUA, " #RecipeIndex")
    for i in range(4):
        yield button(f"Board{i+1}", "Small", str(i+1), 6 + 19*i, 68, width=17)
    yield button("Save", "Action", "", 82, 68, dynamic=True, width=41)
    yield button("Craft", "Go", KEY + "craft", 125, 67, width=38)
    yield button("Batch", "Go", KEY + "batch", 165, 67, width=38)


def setup():
    yield label(KEY+"origin", 1, 0, 140, 17, 14, GOLD)
    yield button("Units", "Swap", "", 146, 0, dynamic=True)
    yield f"""TextField #Origin {{
      {anchor(6, 22, 130, 21)}
      Padding: (Left: 8, Right: 8);
      Style: (FontSize: 16, TextColor: {AQUA});
      PlaceholderStyle: (FontSize: 15, TextColor: #adbdc9);
      PlaceholderText: {KEY}xyz;
      MaxLength: 42;
    }}"""
    yield button("SetOrigin", "Go", KEY+"set", 146, 21)
    for i, name in enumerate(("Feed", "Missing", "Obstructions")):
        y = 52 + 31 * i
        yield label(KEY+name.lower(), 2, y, 132, 20, 14, GOLD)
        yield button(name, "Swap", "", 146, y, dynamic=True)
    # BlueprintPage exposes this extra row when the player selects a destructive operation.
    equipment = label(KEY+"equipment", 2, 0, 132, 20, 14, GOLD)
    dismantle = button("Dismantle", "Swap", "", 146, 0, dynamic=True)
    group = hidden("EmptyEquipment", 0, 141, 208, 21, equipment + "\n" + dismantle)
    lines, depth = [], 0
    for line in map(str.strip, group.splitlines()):
        if line.startswith(("}", ")")):
            depth -= 1
        lines.append("  " * depth + line)
        if line.endswith(("{", "(")):
            depth += 1
    yield "\n      ".join(lines)


def archive():
    yield label(KEY+"shelf", 1, 1, 140, 16, 14, GOLD)
    yield button("Shelf", "Swap", "", 146, 0, dynamic=True)
    yield button("PrevFile", "Small", "<", 28, 22)
    yield label("", 51, 22, 106, 20, 16, AQUA, " #File")
    yield button("NextFile", "Small", ">", 159, 22)
    yield label(KEY+"export", 2, 53, 132, 20, 14, GOLD)
    yield button("Export", "Go", "", 146, 52, dynamic=True, hidden=True)
    yield label(KEY+"import", 2, 84, 132, 20, 14, GOLD)
    yield button("Import", "Action", KEY+"loadFile", 148, 84)
    yield label("", 2, 106, 205, 12, 15, "#fffaec", " #FileTitle")
    yield label("", 2, 118, 205, 11, 14, GOLD, " #FileDetail")
    yield label(KEY+"blank", 2, 131, 205, 12, 14, AQUA)


def controls(folder):
    mirror = folder == MIRROR
    for i in range(17):
        name = f"Top{i or 'Idle'}"
        # The return stroke visits the same seven positions in reverse. Keep the timing and
        # individual UI nodes while reusing the identical textures in the combined atlas.
        picture = name if i <= 9 else f"Top{18 - i}"
        yield hidden(name, 140, 0, 256, 28, picture=folder + "/" + picture)
    title = KEY + ("mirrorTitle" if mirror else "printerTitle")
    yield label(title, 193, 30, 150, 16, 18, "#3a2205")
    yield button("Jobs", "Swap", "", 69, 28, dynamic=True)
    yield button("Pause", "Stop", "", 405, 28, dynamic=True, hidden=True)
    yield button("Recipes", "Swap", "", 21, 5, dynamic=True)
    yield hidden("Setup", 18, 160, 208, 174, "\n      ".join(setup()))
    yield hidden("Archive", 18, 160, 208, 174, "\n      ".join(archive()))
    yield button("Files", "Go", "", 96, 306, dynamic=True, hidden=True)
    yield button("Stock", "Go", KEY + "load", 78, 5)
    yield hidden("MirrorTools", 405, 5, 110, 21, "\n      ".join((
        button("Link", "Go", "", 0, 0, dynamic=True),
        button("Diagonal", "Swap", "", 57, 0, dynamic=True))))
    yield hidden("Draft", 18, 60, 208, 94, "\n      ".join(drafting()))
    yield hidden("Board", 18, 60, 208, 94, "\n      ".join(recipe_board()))

    fields = [label(KEY + "material", 4, 3, 131, 13, 14, GOLD),
              label(KEY + "counts", 137, 3, 68, 13, 14, GOLD)]
    for i in range(4):
        row = [grid(f"Icon{i}", 0, 0), label("", 29, 0, 101, 28, 15, "#fffaec", f" #Item{i}"),
               label("", 134, 0, 53, 28, 15, AQUA, f" #Count{i}"),
               hidden(f"Short{i}", 189, 10, 8, 8, picture=PAPER + "/Short"),
               hidden(f"Enough{i}", 189, 10, 8, 8, picture=PAPER + "/Enough")]
        fields.append(hidden(f"Row{i}", 5, 18 + i * 31, 198, 28, "\n      ".join(row)))
    fields.extend((button("Previous", "Small", "<", 41, 148),
                   label("", 62, 148, 82, 19, 16, AQUA, " #Page"),
                   button("Next", "Small", ">", 144, 148)))
    yield hidden("Materials", 18, 160, 208, 174, "\n      ".join(fields))
    empty = [label(KEY + k, 6, y, 186, 15, size, tone) for k, y, size, tone in (
        ("empty", 13, 17, AQUA), ("corners", 110, 15, "#fff1d5"), ("insert", 129, 15, "#fff1d5"))]
    yield hidden("Empty", 23, 165, 198, 164, "\n      ".join(empty), PAPER + "/Empty")

    yield label(KEY + "stock", 246, 61, 79, 13, 14, GOLD)
    yield label(KEY + "previewTip", 326, 61, 189, 13, 13, element=" #PreviewTip")
    yield hidden("StockTip", 326, 61, 189, 13, label(KEY + "stockTip", 0, 0, 189, 13, 13))
    for i in range(9):
        yield grid(f"Supply{i}", 246 + i * 30, 75)
    yield label("", 245, 108, 270, 18, 16, "#fff1d5", " #Status")
    yield hidden("Ingredients", 242, 130, 109, 21, label(KEY + "ingredients", 0, 0, 109, 21, 15, GOLD))
    for i, (name, style) in enumerate((("Preview", "Swap"), ("Print", "Go"), ("Stop", "Stop"))):
        yield button(name, style, KEY + name.lower(), 242 + i * 56, 130)
    yield label("", 413, 129, 102, 15, 15, AQUA, " #Progress")
    for i in range(16):
        yield hidden(f"Fill{i}", 416 + 6 * i, 145, 5, 4, picture=PAPER + "/Fill")
    yield label(KEY + "inventory", 246, 165, 79, 13, 14, GOLD)
    yield label(KEY + "transfer", 326, 165, 189, 13, 13, element=" #TransferTip")
    yield hidden("BagTip", 326, 165, 189, 13, label(KEY + "bagTip", 0, 0, 189, 13, 13))
    yield grid("Storage", 246, 180, 9, 118)
    yield grid("Hotbar", 246, 305, 9)
    yield f"""Button #Close {{
      {anchor(506, 31, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}"""


def build_screen():
    import build as b

    root = b.KINETIC / "Common/UI/Custom/Pages/Infinite"
    save(diagram(), root / PAPER / "Empty@2x.png")
    save(relief(box(5, 4), TEAL, 2, light=3, dark=0), root / PAPER / "Fill@2x.png")
    for name, ramp in (("Enough", TEAL), ("Short", BRASS)):
        mark = plate(8, 8, ramp, 410, 3, 1)
        if name == "Short":
            px.rect(mark, GRAPHITE, 1, 3, 2, 4, 3)
            px.rect(mark, GRAPHITE, 1, 3, 5, 4, 5)
        else:
            for x, y in enumerate((3, 4, 3, 2)):
                px.rect(mark, GRAPHITE, 1, x + 2, y, x + 2, y + 1)
        save(mark, root / PAPER / f"{name}@2x.png")
    for folder in (PAPER, MIRROR):
        save(fascia(folder == MIRROR), root / folder / "Front@2x.png")
        for i in range(10):
            save(header(folder == MIRROR, i), root / folder / f"Top{i or 'Idle'}@2x.png")
        elements = "\n\n    ".join(controls(folder))
        page = f"""// tools/art/infinite_art/blueprint_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {WIDTH * 2}, Height: {HEIGHT * 2});
    Background: "{folder}/Front.png";

    {elements}
  }}
}}
"""
        (root / f"{folder}.ui").write_text(page, encoding="utf-8", newline="\n")
