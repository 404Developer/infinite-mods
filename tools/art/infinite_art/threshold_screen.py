"""The threshold switch face. Run python -m tools.art.infinite_art.threshold_screen."""

from pathlib import Path

from . import motor_screen as motor, pixel as px
from .control_screen import anchor, button, inset, label, lamp, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, RED, STEEL, TEAL
from .screen import box, clear, disc, paste, relief, save

NAME = "Kinetic_Threshold_Switch"
WORDS = "%kinetic.customUI.threshold."
W, H = 302, 249
ROWS = (("High", 123), ("Low", 151))


def header(frame):
    """Two copper windings close a pair of brass contacts. Light travels in along the rods."""
    img = clear(256, 24)
    paste(img, plate(214, 8, STEEL, 2811), 21, 16)
    paste(img, plate(124, 14, COBALT, 2813), 66, 9)
    paste(img, inset(88, 11), 84, 10)
    for x in (38, 170):
        paste(img, plate(48, 16, GRAPHITE, 2815), x, 4)
        for i in range(9):
            col = x + 6 + i * 4
            paste(img, plate(4, 16, COPPER, 2817 + i, 2, 1), col, 4)
            px.rect(img, COPPER, 4, col + 1, 7, col + 2, 8)
        for col in (x, x + 42):
            paste(img, plate(6, 22, BRASS, 2833, 3, 1), col, 1)
            px.rivet(img, col + 2, 11, STEEL)
    for x in (26, 218):
        paste(img, plate(12, 14, RED, 2837), x, 8)
        px.bolt(img, x + 4, 13)
    extension = 35 if frame else 27
    for x in (86, 170 - extension):
        paste(img, plate(extension, 7, STEEL, 2843, 2, 1), x, 11)
    for x in (86 + extension, 163 - extension):
        paste(img, plate(7, 13, BRASS, 2849, 3, 1), x, 8)
        px.rivet(img, x + 2, 13, STEEL)
    if frame:
        for i in range(16):
            phase = (frame - i - 1) % 16
            for x in (87 + 2 * i, 167 - 2 * i):
                px.rect(img, TEAL, 3 - min(phase, 3), x, 13, x + 1, 15)
    return img


def cell(on):
    ramp = TEAL if on else GRAPHITE
    img = relief(box(10, 10, 1), ramp, 2, light=3, dark=0)
    px.rect(img, ramp, 3 if on else 1, 1, 2, 8, 3)
    return img


def panel():
    img = clear(W, H)
    paste(img, plate(W - 16, 220, COBALT, 2861, cut=4), 8, 21)
    paste(img, plate(W, 12, STEEL, 2863, cut=3), 0, H - 12)
    for x in (5, W - 5 - motor.PILLAR):
        paste(img, motor._pillar(188, 2867 + x), x, 49)
        px.bolt(img, x + 6, H - 8)
    paste(img, plate(W - 6, 26, COBALT, 2879, cut=4), 3, 22)
    paste(img, plate(170, 17, BRASS, 2887, base=3), 66, 27)
    for x in (71, 229):
        px.screw(img, x, 34, BRASS)
    paste(img, motor._lamp(), 17, 31)
    for y in (46, 110):
        paste(img, plate(W, 6, BRASS, 2897 + y, base=3, cut=1), 0, y)
        for x in range(12, 298, 25):
            px.rivet(img, x, y + 2)

    # The glass, its unlit cells and the tick marks at each quarter.
    paste(img, inset(254, 50), 24, 56)
    paste(img, inset(82, 25), 110, 59)
    paste(img, relief(disc(9), STEEL, 1, light=2, dark=0), 200, 67)
    for i in range(20):
        paste(img, cell(False), 41 + 11 * i, 88)
    for x in (40, 95, 150, 205, 260):
        px.rect(img, BRASS, 3, x, 99, x + 1, 102)

    paste(img, inset(254, 57), 24, 118)
    for _, y in ROWS:
        paste(img, inset(51, 21), 163, y - 1)
    px.rect(img, STEEL, 0, 30, 146, 271, 146)
    paste(img, inset(254, 54), 24, 179)
    paste(img, relief(disc(9), STEEL, 1, light=2, dark=0), 130, 190)
    paste(img, inset(244, 19), 29, 210)
    return img


def indicator(name, texture, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "{NAME}/{texture}.png";
      Visible: false;
    }}"""


def controls():
    for frame in range(17):
        name = f"Top{frame or 'Idle'}"
        yield indicator(name, name, 23, 0, 256, 24)
    yield label(WORDS + "title", 73, 27, 156, 16, 17, "#3a2205")
    yield label("", 30, 59, 76, 24, 17, "#fff1d5", " #Reading")
    yield label("", 111, 59, 80, 24, 23, "#83f1dc", " #Percent")
    yield lamp("Lit", "Light", 200, 67, 9, 9)
    yield label("", 210, 59, 61, 24, 17, "#ffdf9e", " #Output")
    for i in range(20):
        yield indicator(f"Fill{i + 1}", "Cell", 41 + 11 * i, 88, 10, 10)

    for row, y in ROWS:
        yield label("", 28, y, 81, 19, 16, "#fff1d5", f" #{row}Rule")
        for key, x, text in (("Less", 112, "-10"), ("Minus", 138, "-"), ("Plus", 218, "+"), ("More", 244, "+10")):
            yield button(row + key, "Small", text, x, y)
        yield label("", 164, y - 1, 49, 20, 17, "#83f1dc", f" #{row}")
    yield label(WORDS + "measure", 27, 184, 44, 21)
    yield button("Kind", "Action", "", 73, 185, True)
    yield lamp("Reversed", "Light", 130, 190, 9, 9)
    yield button("Invert", "Swap", "", 143, 184, True)
    yield button("Reset", "Action", WORDS + "reset", 216, 185)
    yield label("", 30, 210, 242, 18, 14, "#ffdf9e", " #Status")

    yield button("Units", "Swap", "", 32, 251, True)
    yield button("Step", "Action", "", 94, 252, True)
    yield button("Sample", "Go", WORDS + "sample", 152, 251)
    yield button("Clear", "Action", WORDS + "clear", 214, 252)
    yield label("", 26, 273, 250, 16, 15, "#ffdf9e", " #SampleName")


def save_all(folder):
    parts = folder / NAME
    save(panel(), parts / "Panel@2x.png")
    save(cell(True), parts / "Cell@2x.png")
    for i in range(17):
        save(header(i), parts / f"Top{i or 'Idle'}@2x.png")
    write_layout(folder)


def write_layout(folder):
    rows = "\n\n    ".join(controls())
    layout = f"""// tools/art/infinite_art/threshold_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {W*2}, Height: {(H+48)*2});
    Group {{
      {anchor(17, H-12, W-34, 56)}
      Background: #233143;
    }}
    Group {{
      {anchor(0, 0, W, H)}
      Background: "{NAME}/Panel.png";
    }}

    {rows}

    Button #Close {{
      {anchor(W-32, 28, 15, 15)}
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
    (folder / f"{NAME}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    save_all(Path(__file__).resolve().parents[3] / "mods/kinetic/src/main/resources/Common/UI/Custom/Pages/Infinite")
