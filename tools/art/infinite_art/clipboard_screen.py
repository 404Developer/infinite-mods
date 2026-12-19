"""Portable workshop notebook. The snap, page edges and ruled lines are drawn in half UI units."""

from . import pixel as px
from .blueprint_screen import hidden
from .control_screen import anchor, button, inset, label, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, IVORY, RED, STEEL, TEAL
from .screen import LOOKS, clear, paste, save, symbol

NAME = "Kinetic_Work_Clipboard"
KEY = "%kinetic.customUI.clipboard."
W, H = 352, 278
INK = "#252e42"


def front():
    img = clear(W, H)
    paste(img, plate(W-8, H-17, COPPER, 63, 2, 7), 4, 17)
    paste(img, plate(W-16, H-25, COBALT, 71, 2, 5), 8, 21)
    # Stacked leaves and a red binding margin under the tick boxes.
    for i in (4, 2, 0):
        paste(img, plate(318, 128, IVORY, 83+i, 3 if not i else 2, 3), 14+i, 66+i)
    for i in range(5):
        y = 68 + 25*i
        px.rect(img, IVORY, 1, 18, y+23, 327, y+23)
    for x in (65, 67):
        px.rect(img, COPPER, 2, x, 69, x, 191)
    for y in range(75, 188, 25):
        paste(img, plate(9, 7, STEEL, 85+y, 3, 1), 10, y)
        px.rivet(img, 13, y+2, BRASS)
    # Brass clamp and rolled steel jaw.
    paste(img, plate(112, 24, STEEL, 91, 2, 4), 120, 0)
    paste(img, inset(62, 9), 145, 4)
    paste(img, plate(191, 22, BRASS, 98, 3, 4), 80, 15)
    for x in (87, 260):
        px.screw(img, x, 24, BRASS)
    for x in (66, 274):
        paste(img, plate(12, 21, STEEL, 100+x, 2, 3), x, 15)
        px.bolt(img, x+5, 22, BRASS)
    for x in (8, 331):
        for y in (37, 244):
            paste(img, plate(13, 19, BRASS, 137+x+y, 2, 2), x, y)
            px.bolt(img, x+5, y+7, BRASS)
    paste(img, inset(312, 21), 20, 201)
    paste(img, inset(307, 16), 22, 249)
    return img


def style(name):
    return f"""Style: (
        Default: (Background: "{NAME}/{name}.png"),
        Hovered: (Background: "{NAME}/{name}Hovered.png"),
        Pressed: (Background: "{NAME}/{name}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );"""


def row(i):
    yield hidden(f"Selected{i}", 0, 1, 4, 20, picture=NAME + "/Marker")
    yield label("", 5, 0, 16, 22, 14, INK, f" #Number{i}")
    yield f"""Button #Check{i} {{
      {anchor(22, 1, 19, 19)}
      Visible: false;
      {style("Check")}
      {hidden(f"Checked{i}", 2, 2, 15, 15, picture=NAME + "/Tick")}
    }}"""
    yield f"""Button #Row{i} {{
      {anchor(49, 0, 256, 22)}
      {style("Row")}
      {label("", 3, 0, 250, 22, 16, INK, f" #Note{i}")}
      {label("", 3, 0, 250, 11, 14, INK, f" #Upper{i}")}
      {label("", 3, 11, 250, 11, 14, INK, f" #Lower{i}")}
    }}"""


def editor():
    yield f"""TextField #Draft {{
      {anchor(0, 0, 307, 18)}
      Padding: (Left: 10, Right: 35);
      Decoration: (Default: (
        ClearButtonStyle: (
          Texture: (TexturePath: "Kinetic_Motor_Speed/Close.png"),
          HoveredTexture: (TexturePath: "Kinetic_Motor_Speed/CloseHovered.png"),
          PressedTexture: (TexturePath: "Kinetic_Motor_Speed/ClosePressed.png"),
          Width: 22, Height: 22, Side: Right, Offset: 6
        )
      ));
      Style: (FontSize: 16, TextColor: #fff1db);
      PlaceholderStyle: (FontSize: 15, TextColor: #a3c6c5);
      PlaceholderText: {KEY}draft;
      MaxLength: 72;
    }}"""
    for name, kind, x in (("Add", "Go", 0), ("Write", "Action", 56), ("Up", "Rate", 108), ("Down", "Rate", 154)):
        yield button(name, kind, KEY+name.lower(), x, 23)


def elements():
    yield label("", 94, 16, 164, 19, 19, "#3a2205", " #Title")
    for name, x in (("Notes", 48), ("Supplies", 149), ("Settings", 250)):
        yield button(name, "Action", KEY+name.lower(), x, 41)
    for i in range(4):
        yield hidden(f"Line{i}", 21, 69+i*25, 306, 22, "\n      ".join(row(i)))
    yield label("", 36, 105, 278, 22, 17, INK, " #Empty").replace("Style:", "Visible: false;\n      Style:")
    yield button("Live", "Action", KEY+"live", 30, 171, hidden=True)
    yield button("Previous", "Small", "<", 108, 171)
    yield label("", 130, 171, 91, 19, 15, INK, " #Page")
    yield button("Next", "Small", ">", 222, 171)
    yield button("ClearDone", "Stop", KEY+"clear", 267, 171, hidden=True)
    yield hidden("Editors", 22, 203, 308, 44, "\n      ".join(editor()))
    yield hidden("PasteTip", 22, 203, 308, 18, label(KEY+"paste", 0, 0, 308, 18, 14))
    yield button("Remove", "Stop", KEY+"remove", 221, 226)
    yield button("Share", "Go", KEY+"share", 277, 226)
    yield label("", 23, 249, 305, 16, 15, "#9ce7e9", " #Hint")
    yield f"""Button #Close {{
      {anchor(310, 28, 15, 15)}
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
    folder = root / NAME
    save(front(), folder / "Front@2x.png")
    for look in LOOKS:
        tone = 3 if look == "Hovered" else 1 if look == "Pressed" else 2
        save(plate(19, 19, IVORY, 300, tone), folder / f"Check{look}@2x.png")
        strip = clear(256, 22)
        if look:
            px.rect(strip, TEAL if look == "Hovered" else RED, 1, 1, 20, 254, 21)
        else:
            px.rect(strip, IVORY, 2, 250, 10, 252, 12)
        # Pixel primitives alter RGB only. Keep the surrounding ruled paper visible.
        strip[:, :, 3] = strip[:, :, :3].any(axis=2)
        save(strip, folder / f"Row{look}@2x.png")
    tick = symbol(("............###", "...........####", "..........####.", ".........####..",
                   "........####...", ".......####....", "###...####.....", "####.####......",
                   ".#######.......", "..#####........", "...###........."), TEAL, (3, 1, 0))
    save(paste(clear(15, 15), tick, 0, 2), folder / "Tick@2x.png")
    save(plate(4, 20, RED, 107, 3, 1), folder / "Marker@2x.png")
    body = "\n\n    ".join(elements())
    page = f"""// tools/art/infinite_art/clipboard_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {2*W}, Height: {2*H});
    Background: "{NAME}/Front.png";

    {body}
  }}
}}
"""
    (root / f"{NAME}.ui").write_text(page, encoding="utf-8", newline="\n")
