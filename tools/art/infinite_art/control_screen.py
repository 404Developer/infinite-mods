"""The two drive controls. All dimensions below are half the size in the game's UI."""

from pathlib import Path

import numpy as np

from . import motor_screen as motor
from . import pixel as px
from .pixel import BRASS, COBALT, GRAPHITE, RED, STEEL, TEAL
from .screen import LOOKS, box, clear, disc, paste, relief, save, tiled, well

SEQUENCE = "Kinetic_Sequenced_Gearshift"
CONTROLLER = "Kinetic_Rotation_Speed_Controller"
SIZES = {SEQUENCE: (328, 241), CONTROLLER: (276, 226)}
KEYS = {
    "Action": (49, 19, BRASS), "Rate": (43, 19, COBALT), "Small": (21, 19, BRASS),
    "Go": (53, 21, TEAL), "Stop": (53, 21, RED), "Swap": (53, 21, COBALT),
}


def plate(w, h, ramp, seed, base=2, cut=2):
    return relief(box(w, h, cut), ramp, tiled(w, h, seed, base, tw=8, th=4, p=0.16),
                  light=4, dark=1, rim=(ramp, 0))


def inset(w, h):
    return well(w, h, GRAPHITE, 1, (GRAPHITE, 0), (STEEL, 3), 2)


def key(kind, look):
    w, h, ramp = KEYS[kind]
    pressed = look == "Pressed"
    base = (3 if ramp == BRASS else 2) + (look == "Hovered") - pressed
    shade = np.minimum(tiled(w, h, 701 + w, base, p=0.1), 3 if ramp == TEAL else 4)
    return relief(box(w, h, 2), ramp, shade, light=0 if pressed else 3 if ramp == TEAL else 4,
                  dark=3 if pressed else 1, rim=(ramp, 0))


def front(name):
    w, h = SIZES[name]
    img = clear(w, h)
    paste(img, plate(w - 18, h - 13, COBALT, 709, cut=4), 9, 5)
    paste(img, plate(w, 12, STEEL, 719, cut=3), 0, h - 12)
    for x, seed in ((5, 727), (w - 5 - motor.PILLAR, 733)):
        paste(img, motor._pillar(h - 40, seed), x, 28)
        px.bolt(img, x + 6, h - 8, STEEL)
    paste(img, plate(w - 8, 26, COBALT, 739, cut=4), 4, 2)
    paste(img, plate(w - 4, 6, BRASS, 743, base=3, cut=1), 2, 25)
    for x in range(10, w - 10, 25):
        px.rivet(img, x, 27, BRASS)
    paste(img, plate(170, 17, BRASS, 751, base=3), w // 2 - 85, 6)
    for x in (w // 2 - 80, w // 2 + 77):
        px.screw(img, x, 13, BRASS)
    paste(img, motor._lamp(), 16, 10)
    if name == SEQUENCE:
        paste(img, inset(280, 120), 24, 47)
        paste(img, inset(278, 23), 25, 171)
        for i in range(24):
            paste(img, relief(box(10, 5), GRAPHITE, 1, light=2, dark=0), 32 + i * 11, 186)
        paste(img, inset(161, 23), 25, 198)
    else:
        for x in (27, 186):
            paste(img, relief(disc(65), GRAPHITE, 1, light=0, dark=3), x - 1, 36)
            paste(img, inset(70, 16), x - 4, 103)
        paste(img, plate(90, 61, BRASS, 757, base=3), 93, 40)
        paste(img, inset(84, 55), 96, 43)
        for x in (100, 172):
            for y in (47, 91):
                px.rivet(img, x, y, BRASS)
        paste(img, inset(224, 80), 26, 124)
        paste(img, plate(230, 5, BRASS, 761, base=3, cut=1), 23, 121)
    return img


# Draw the layout alongside the artwork so the clickable areas always match the keys.
def anchor(x, y, w, h):
    return f"Anchor: (Left: {x*2}, Top: {y*2}, Width: {w*2}, Height: {h*2});"


def label(text, x, y, w, h, size=15, colour="#fff1d5", element=""):
    value = (text if text.startswith("%") else f'"{text}"')
    return f"""Label{element} {{
      {anchor(x, y, w, h)}
      Style: (FontSize: {size}, RenderBold: true, TextColor: {colour}, HorizontalAlignment: Center, VerticalAlignment: Center);
      Text: {value};
    }}"""


def button(name, kind, text, x, y, dynamic=False, hidden=False, width=None):
    w, h, ramp = KEYS[kind]
    if width is not None:
        w = width
    path = "Kinetic_Controls/" + kind
    word = label(text, 0, -1, w, h, 15, "#3a2205" if ramp == BRASS else "#061e30" if ramp == TEAL else "#fffaec",
                 f" #{name}Text" if dynamic else "")
    visibility = "\n      Visible: false;" if hidden else ""
    return f"""Button #{name} {{
      {anchor(x, y, w, h)}{visibility}
      Style: (
        Default: (Background: "{path}.png"),
        Hovered: (Background: "{path}Hovered.png"),
        Pressed: (Background: "{path}Pressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {word}
    }}"""


def lamp(name, picture, x, y, w, h):
    return f"""Group #{name} {{
      {anchor(x, y, w, h)}
      Background: "Kinetic_Controls/{picture}.png";
      Visible: false;
    }}"""


def sequencer():
    for text, x, w in (("step", 36, 17), ("action", 54, 49), ("amount", 110, 144), ("speed", 256, 43)):
        yield label("%kinetic.customUI.drive." + text, x, 31, w, 16, 13)
    for i in range(5):
        y = 51 + i * 23
        yield f"""Group #Step{i} {{
      {anchor(29, y, 23, 19)}
      LayoutMode: Full;
      Visible: false;
      Group {{
        {anchor(0, 5, 9, 9)}
        Background: "Kinetic_Controls/Socket.png";
      }}
      {label(str(i + 1), 9, 0, 14, 19)}
    }}"""
        yield lamp(f"Active{i}", "Light", 29, y + 5, 9, 9)
        yield button(f"Mode{i}", "Action", "", 54, y, True, hidden=True)
        yield lamp(f"Display{i}", "Display", 155, y, 54, 19)
        yield label("", 155, y, 54, 19, 16, "#83f1dc", f" #Value{i}")
        for kind, x, text in (("Less", 107, "<<"), ("Minus", 131, "-"), ("Plus", 212, "+"), ("More", 236, ">>")):
            yield button(f"{kind}{i}", "Small", text, x, y, hidden=True)
        yield button(f"Rate{i}", "Rate", "", 259, y, True, hidden=True)
    yield label("", 28, 171, 272, 15, 15, "#ffdf9e", " #Status")
    for i in range(24):
        yield lamp(f"Progress{i}", "Segment", 32 + 11 * i, 186, 10, 5)
    yield label("", 26, 198, 159, 23, 14, "#feecca", " #Help")
    yield button("Pulse", "Go", "", 191, 199, True, hidden=True)
    yield button("Stop", "Stop", "%kinetic.customUI.drive.stop", 250, 199, hidden=True)


def controller():
    for side, x in (("Shaft", 27), ("Cog", 186)):
        yield lamp(side + "Still", "Still", x, 37, 63, 63)
        for direction, texture in (("Forward", "Cog_Back"), ("Reverse", "Cog")):
            for band, pace in enumerate((8, 16, 32, 56)):
                yield f"""Group #{side}{direction}{band} {{
      {anchor(x, 37, 63, 63)}
      LayoutMode: Full;
      Visible: false;
      Sprite {{
        Anchor: (Width: 126, Height: 126);
        TexturePath: "Kinetic_Motor_Speed/{texture}.png";
        Frame: (Width: 126, Height: 126, PerRow: 6, Count: 18);
        FramesPerSecond: {pace};
      }}
    }}"""
        yield label("", x - 4, 102, 70, 17, 14, "#fff1d5", f" #{side}Speed")
    yield label("%kinetic.customUI.drive.target", 102, 46, 72, 13, 14)
    yield label("", 98, 57, 80, 26, 40, "#83f1dc", " #Target")
    yield label("%kinetic.customUI.desk.mode4", 102, 81, 72, 13, 14)
    yield label("", 28, 126, 220, 19, 15, "#ffdf9e", " #Status")
    for i, by in enumerate((-32, -8, -1, 1, 8, 32)):
        name = ("Minus" if by < 0 else "Plus") + str(abs(by))
        left = 32 + i * 36
        yield f"""Button #{name} {{
      {anchor(left, 147, 28, 19)}
      Style: (
        Default: (Background: "Kinetic_Motor_Speed/Step.png"),
        Hovered: (Background: "Kinetic_Motor_Speed/StepHovered.png"),
        Pressed: (Background: "Kinetic_Motor_Speed/StepPressed.png"),
        Sounds: $C.@ButtonSounds
      );
      {label(f"{by:+d}", 0, -1, 28, 19, 16, "#3a2205")}
    }}"""
    yield button("Reset", "Go", "%kinetic.customUI.drive.reset", 44, 174)
    yield button("Reverse", "Swap", "%kinetic.customUI.drive.reverse", 111, 174)
    yield button("Stop", "Stop", "%kinetic.customUI.drive.stop", 178, 174)


def save_all(folder: Path):
    parts = folder / "Kinetic_Controls"
    for kind in KEYS:
        for look in LOOKS:
            save(key(kind, look), parts / f"{kind}{look}@2x.png")
    save(motor._lamp(), parts / "Light@2x.png")
    save(relief(disc(9), STEEL, 1, light=2, dark=0), parts / "Socket@2x.png")
    save(well(54, 19, GRAPHITE, 0, (GRAPHITE, 0), (STEEL, 2), 2), parts / "Display@2x.png")
    save(relief(box(10, 5), TEAL, 2, light=3, dark=0), parts / "Segment@2x.png")
    save(motor.cog(0), parts / "Still@2x.png")
    for name, controls, title_key in ((SEQUENCE, sequencer, "sequencer"), (CONTROLLER, controller, "controller")):
        w, h = SIZES[name]
        save(front(name), parts / f"{name}@2x.png")
        title = label(f"%kinetic.customUI.{title_key}.title", w // 2 - 78, 6, 156, 16, 17, "#3a2205")
        rows = "\n\n    ".join(controls())
        layout = f"""// tools/art/infinite_art/control_screen.py
$C = "../../Common.ui";

$C.@PageOverlay {{
  LayoutMode: Middle;

  Group {{
    LayoutMode: Full;
    Anchor: (Width: {2*w}, Height: {2*h});
    Background: "Kinetic_Controls/{name}.png";

    {title}

    {rows}

    Button #Close {{
      {anchor(w-32, 7, 15, 15)}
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
