"""The two routing drawers share a belt, rollers and a tray for the player's inventory."""

from . import motor_screen as motor, pixel as px
from .control_screen import anchor, button, inset, label, plate
from .pixel import BRASS, COBALT, GRAPHITE, RED, STEEL, TEAL
from .screen import LOOKS, box, clear, disc, paste, relief, save, well


def header(frame):
    img = clear(256, 20)
    paste(img, plate(192, 7, STEEL, 817), 32, 13)
    for i in range(20):
        paste(img, relief(disc(5), GRAPHITE, 2, light=3, dark=0), 49 + i * 8, 14)
    step = max(0, frame - 1)
    for i in range(18):
        x = 48 + i * 8 + (2 * step % 8)
        px.rect(img, BRASS, 3, x, 12, x + 5, 13)
    for i in range(5):
        x = 40 + i * 32 + 2 * step
        paste(img, plate(14, 11, RED, 801), x, 1)
        px.rect(img, BRASS, 3, x + 5, 2, x + 8, 10)
        px.rect(img, BRASS, 4, x + 5, 2, x + 5, 9)
        px.rivet(img, x + 6, 7, STEEL)
    for x in (30, 186):
        paste(img, plate(40, 20, BRASS, 829, 3, 4), x, 0)
        paste(img, plate(34, 17, COBALT, 813), x + 3, 3)
        for i in range(3):
            paste(img, relief(box(4, 9), TEAL if frame and i == step // 2 % 3 else GRAPHITE,
                              2, light=3, dark=0), x + 11 + 7 * i, 7)
    return img


def case(funnel):
    img = clear(300, 372)
    paste(img, plate(292, 341, COBALT, 911, cut=4), 4, 22)
    paste(img, plate(300, 12, STEEL, 919, cut=3), 0, 360)
    for x in (4, 280):
        paste(img, motor._pillar(150, 921 + x), x, 46)
        px.bolt(img, x + 6, 364)
    paste(img, plate(296, 26, COBALT, 927, cut=4), 2, 20)
    for y in (43, 194):
        paste(img, plate(300, 6, BRASS, 929, base=3, cut=1), 0, y)
        for x in range(12, 298, 25):
            px.rivet(img, x, y + 2)
    paste(img, plate(170, 17, BRASS, 931, base=3), 65, 24)
    for x in (70, 228):
        px.screw(img, x, 31, BRASS)
    paste(img, motor._lamp(), 14, 28)
    paste(img, inset(256, 111), 22, 55)
    paste(img, inset(252, 20), 24, 170)
    if funnel:
        paste(img, inset(52, 23), 133, 127)
        for x in (44, 102, 200, 252):
            px.rivet(img, x, 112, STEEL)
        px.rect(img, STEEL, 0, 36, 107, 263, 107)
    else:
        for i in range(4):
            paste(img, relief(disc(9), STEEL, 1, light=2, dark=0), 31 + 62 * i, 81)
    for y, h in ((202, 122), (324, 32)):
        paste(img, inset(272, h), 14, y)
    return img


def grid(name, x, y, cols=1, h=28):
    sample = cols == 1
    return f"""ItemGrid #{name} {{
      {anchor(x, y, cols * 30 - 2, h)}
      SlotsPerRow: {cols};
      AreItemsDraggable: false;
      RenderItemQualityBackground: false;
      RenderEmptySlots: true;
      ShowScrollbar: false;
      Style: (
        SlotSize: 56,
        SlotIconSize: 48,
        SlotSpacing: {0 if sample else 4},
        SlotBackground: "Kinetic_Routing/{'Sample' if sample else 'Slot'}.png"
      );
    }}"""


def wide(name, x, y):
    return f"""Button #{name} {{
      {anchor(x, y, 146, 21)}
      Style: (
        Default: (Background: "Kinetic_Routing/Key.png"),
        Hovered: (Background: "Kinetic_Routing/KeyHovered.png"),
        Pressed: (Background: "Kinetic_Routing/KeyPressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {label("", 0, -1, 146, 21, 16, "#3a2205", " #" + name + "Text")}
    }}"""


def controls(funnel):
    for i in range(17):
        name = f"Top{i or 'Idle'}"
        yield f"""Group #{name} {{
      {anchor(22, 0, 256, 20)}
      Background: "Kinetic_Routing/{name}.png";
      Visible: false;
    }}"""
    yield label("%kinetic.gate." + ("funnel" if funnel else "tunnel"), 72, 24, 156, 16, 17, "#3a2205")
    if funnel:
        yield grid("Sample0", 34, 67)
        yield wide("Flow", 69, 71)
        yield button("Auto", "Swap", "%kinetic.customUI.threshold.auto", 218, 71)
        yield button("Limit", "Action", "", 29, 129, True)
        for name, x, text in (("Less", 83, "-8"), ("Minus", 108, "-"), ("Plus", 189, "+"), ("More", 214, "+8")):
            yield button(name, "Small", text, x, 129)
        yield label("", 134, 127, 50, 22, 18, "#7cfbe3", " #Amount")
        yield label("%kinetic.customUI.tools.items", 237, 129, 34, 19)
    else:
        for i in range(4):
            x = 30 + i * 62
            yield grid(f"Sample{i}", x + 13, 65)
            yield f"""Group #Lit{i} {{
      {anchor(x + 1, 81, 9, 9)}
      Background: "Kinetic_Controls/Light.png";
      Visible: false;
    }}"""
            yield button(f"Pick{i}", "Swap", "", x, 97, True)
        yield button("Previous", "Small", "<", 50, 132)
        yield wide("Mode", 77, 131)
        yield button("Next", "Small", ">", 229, 132)
    yield label("", 26, 170, 248, 19, 14, "#fff1d5", " #Hint")
    yield grid("Storage", 16, 204, 9, 118)
    yield grid("Hotbar", 16, 326, 9)


def save_all(folder):
    parts = folder / "Kinetic_Routing"
    for look, shade in zip(LOOKS, (3, 4, 2)):
        save(relief(box(146, 21, 2), BRASS, shade, light=4, dark=1, rim=(BRASS, 0)), parts / f"Key{look}@2x.png")
    for name, ramp in (("Sample", BRASS), ("Slot", STEEL)):
        save(well(28, 28, GRAPHITE, 2, (ramp, 1), (ramp, 4), 2), parts / f"{name}@2x.png")
    for i in range(17):
        save(header(i), parts / f"Top{i or 'Idle'}@2x.png")
    for name, funnel in (("Kinetic_Filtered_Funnel", True), ("Kinetic_Sorting_Tunnel", False)):
        save(case(funnel), parts / f"{name}@2x.png")
        rows = "\n\n    ".join(controls(funnel))
        layout = f"""// tools/art/infinite_art/routing_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: 600, Height: 744);
    Background: "Kinetic_Routing/{name}.png";

    {rows}

    Button #Close {{
      {anchor(270, 25, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}
  }}
}}
"""
        (folder / f"{name}.ui").write_text(layout, encoding="utf-8", newline="\n")
