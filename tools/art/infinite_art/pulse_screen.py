"""Draw the four configurable signal controls. Run python -m tools.art.infinite_art.pulse_screen."""

from math import cos, pi, sin
from pathlib import Path

from . import motor_screen as motor, pixel as px
from .control_screen import anchor, button, inset, label, plate
from .pixel import BRASS, COBALT, COPPER, GRAPHITE, RED, STEEL, TEAL
from .screen import box, clear, disc, paste, relief, save

NAME = "Kinetic_Pulse_Control"
W, H = 282, 204
WORDS = "%kinetic.customUI.pulse."


def escapement(frame):
    """Two flywheels turn a brass indicator along a graduated steel rod."""
    img = clear(224, 32)
    paste(img, plate(214, 11, STEEL, 4111), 5, 21)
    paste(img, plate(178, 20, COBALT, 4113), 23, 11)
    paste(img, inset(142, 15), 41, 13)
    paste(img, plate(140, 4, STEEL, 4117, cut=1), 42, 18)
    for i in range(17):
        x = 48 + i * 8
        px.rect(img, BRASS, 4 if i % 4 == 0 else 2, x, 23, x, 25 if i % 4 == 0 else 24)
    angle = 2 * pi * (frame - 1) / 16 if frame else 0
    slide = 112 - round(64 * cos(angle))
    for x in (slide - 7, slide + 3):
        paste(img, plate(5, 16, BRASS, 4119, cut=1), x, 11)
    paste(img, plate(19, 9, COPPER, 4121), slide - 9, 15)
    paste(img, plate(13, 5, TEAL if frame else GRAPHITE, 4123, cut=1), slide - 6, 17)
    for x, direction in ((23, 1), (200, -1)):
        paste(img, plate(37, 17, RED, 4127 + x), x - 18, 13)
        paste(img, relief(disc(29), BRASS, 3, light=4, dark=1), x - 14, 0)
        paste(img, relief(disc(23), GRAPHITE, 1, light=0, dark=3), x - 11, 3)
        for i in range(4):
            turn = direction * angle + i * pi / 2
            for radius in range(3, 10):
                u = x + round(radius * cos(turn))
                v = 14 + round(radius * sin(turn))
                px.rect(img, COPPER, 2 + (i == 0), u - 1, v - 1, u + 1, v + 1)
            px.rivet(img, u - 1, v - 1, TEAL if frame and i == 0 else BRASS)
        paste(img, relief(disc(9), BRASS, 2, light=4, dark=1), x - 4, 10)
        px.bolt(img, x - 2, 12, STEEL)
    return img


def cell(on):
    ramp = TEAL if on else GRAPHITE
    img = relief(box(8, 8, 1), ramp, 2 if on else 1, light=3 if on else 2, dark=0)
    px.rect(img, ramp, 3 if on else 1, 1, 2, 6, 3)
    return img


def panel():
    img = clear(W, H)
    paste(img, plate(W - 16, H - 32, COBALT, 4133, cut=4), 8, 28)
    paste(img, plate(W, 12, STEEL, 4137, cut=3), 0, H - 12)
    for x in (5, W - 5 - motor.PILLAR):
        paste(img, motor._pillar(H - 69, 4141 + x), x, 57)
        px.bolt(img, x + 6, H - 8)
    paste(img, plate(W - 6, 26, COBALT, 4147, cut=4), 3, 30)
    paste(img, plate(162, 17, BRASS, 4151, base=3), 60, 35)
    for x in (65, 215):
        px.screw(img, x, 42, BRASS)
    paste(img, motor._lamp(), 17, 39)
    for y in (54, 155):
        paste(img, plate(W, 6, BRASS, 4153 + y, base=3, cut=1), 0, y)
        for x in range(12, 277, 25):
            px.rivet(img, x, y + 2)
    paste(img, inset(234, 87), 24, 64)
    paste(img, inset(92, 30), 95, 84)
    paste(img, inset(234, 23), 24, 165)
    for i in range(15):
        paste(img, cell(False), 97 + 10 * i, 172)
    return img


def light(name, texture, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "{NAME}/{texture}.png";
      Visible: false;
    }}"""


def controls():
    for frame in range(17):
        name = f"Top{frame or 'Idle'}"
        yield light(name, name, 29, 0, 224, 32)
    yield label("", 68, 35, 146, 16, 18, "#3a2205", " #Title")
    yield label("", 27, 65, 228, 18, 15, "#ffdf9e", " #Hint")
    yield label("", 96, 84, 90, 29, 27, "#83f1dc", " #Setting")
    yield button("Less", "Small", "", 37, 89, True)
    yield button("Minus", "Small", "-", 65, 89)
    yield button("Plus", "Small", "+", 196, 89)
    yield button("More", "Small", "", 224, 89, True)
    for i, name in enumerate(("Short", "Medium", "Long")):
        yield button(name, "Action", "", 32 + 56 * i, 122, True)
    yield button("Reset", "Swap", WORDS + "reset", 197, 121)
    yield label("", 27, 165, 66, 22, 16, "#fff1d5", " #Output")
    for i in range(15):
        yield light(f"Level{i + 1}", "Cell", 97 + 10 * i, 172, 8, 8)


def save_all(folder):
    parts = folder / NAME
    save(panel(), parts / "Panel@2x.png")
    save(cell(True), parts / "Cell@2x.png")
    for i in range(17):
        save(escapement(i), parts / f"Top{i or 'Idle'}@2x.png")
    rows = "\n\n    ".join(controls())
    extra = "\n      ".join((
        button("BackMinute", "Rate", "-1 m", 4, 4),
        button("Minute", "Rate", "+1 m", 51, 4),
        button("Hour", "Rate", "1 h", 98, 4),
        button("Invert", "Go", "", 145, 3, True),
        button("Queue", "Go", "", 202, 3, True),
    ))
    layout = f"""// tools/art/infinite_art/pulse_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;
  Group {{
    LayoutMode: Full;
    Anchor: (Width: {W*2}, Height: {H*2 + 54});
    Group {{
      LayoutMode: Full;
      {anchor(0, 0, W, H)}
      Background: "{NAME}/Panel.png";

    {rows}

    Button #Close {{
      {anchor(W-32, 36, 15, 15)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Close.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/CloseHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/ClosePressed.png"),
        Sounds: $C.@ButtonsCancel
      );
    }}
    }}
    Group #Timing {{
      LayoutMode: Full;
      {anchor(11, H, 259, 27)}
      Background: #112b45;
      {extra}
    }}
  }}
}}
"""
    (folder / f"{NAME}.ui").write_text(layout, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    save_all(Path(__file__).resolve().parents[3] / "mods/kinetic/src/main/resources/Common/UI/Custom/Pages/Infinite")
